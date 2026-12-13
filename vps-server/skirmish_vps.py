#!/usr/bin/env python3
"""
Mindustry RTS Skirmish — Dedicated VPS Server Orchestrator (Python 3 stdlib only).

Supervises Mindustry's headless Java game server (`server-release.jar`), optionally
exposes the game and HTTP API ports through a Bore TCP tunnel (`ekzhang/bore`),
auto-hosts RTS Skirmish matches, and exposes a JSON HTTP API for live status and control.
"""

from __future__ import annotations

import argparse
import collections
import json
import os
import re
import signal
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

DEFAULT_CONFIG: dict[str, Any] = {
    "jar_path": "../server/build/libs/server-release.jar",
    "java_bin": "java",
    "jvm_args": ["-Xms256m", "-Xmx1024m"],
    "game_port": 6567,
    "api_host": "0.0.0.0",
    "api_port": 8080,
    "api_token": "",
    "auto_host": True,
    "auto_restart": True,
    "default_map": "Skirmish_Crossroads",
    "default_ai_slots": 0,
    "default_difficulty": "hard",
    "default_playstyle": "balanced",
    "default_fog": True,
    "bore": {
        "enabled": False,
        "bin": "bore",
        "server": "",
        "secret": "",
        "game_remote_port": 6567,
        "api_remote_port": 8080,
    },
}

BORE_LISTEN_RE = re.compile(r"listening at ([^\s:]+):(\d+)")


class BoreTunnel:
    """Supervises a single `bore local` TCP tunnel and parses the assigned external port."""

    def __init__(self, name: str, bin_path: str, local_port: int, server: str, secret: str, remote_port: int):
        self.name = name
        self.bin_path = os.path.expanduser(bin_path)
        self.local_port = local_port
        self.server = server
        self.secret = secret
        self.remote_port = remote_port
        self.proc: subprocess.Popen[str] | None = None
        self.external_host: str | None = None
        self.external_port: int | None = None
        self.stopping = False
        self._thread: threading.Thread | None = None

    def start(self) -> None:
        self.stopping = False
        self._thread = threading.Thread(target=self._loop, daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self.stopping = True
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try:
                self.proc.wait(timeout=4)
            except Exception:
                self.proc.kill()
        self.proc = None

    def _loop(self) -> None:
        while not self.stopping:
            cmd = [self.bin_path, "local", str(self.local_port), "--to", self.server]
            if self.remote_port > 0:
                cmd.extend(["--port", str(self.remote_port)])
            if self.secret:
                cmd.extend(["--secret", self.secret])

            try:
                self.proc = subprocess.Popen(
                    cmd,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.STDOUT,
                    text=True,
                    bufsize=1,
                )
            except FileNotFoundError:
                print(f"[BORE:{self.name}] ERROR: binary '{self.bin_path}' not found.", flush=True)
                return

            port_already_in_use = False
            assert self.proc.stdout is not None
            for line in self.proc.stdout:
                cleaned = line.rstrip("\r\n")
                if not cleaned:
                    continue
                print(f"[BORE:{self.name}] {cleaned}", flush=True)
                if "port already in use" in cleaned.lower():
                    port_already_in_use = True
                m = BORE_LISTEN_RE.search(cleaned)
                if m:
                    self.external_host = m.group(1)
                    self.external_port = int(m.group(2))

            code = self.proc.wait()
            self.external_port = None
            if self.stopping:
                break
            if port_already_in_use and self.remote_port > 0:
                print(f"[BORE:{self.name}] Remote port {self.remote_port} in use; falling back to auto-assigned port.", flush=True)
                self.remote_port = 0
            print(f"[BORE:{self.name}] Exited with code {code}; reconnecting in 3s...", flush=True)
            time.sleep(3)


class MindustryServerManager:
    """Supervises the headless Java Mindustry server process and exposes thread-safe controls."""

    def __init__(self, cfg: dict[str, Any]):
        self.cfg = cfg
        self.lock = threading.Lock()
        self.proc: subprocess.Popen[str] | None = None
        self.started_at: float | None = None
        self.stopping = False
        self.logs: collections.deque[str] = collections.deque(maxlen=150)
        self.current_match: dict[str, Any] = {
            "map": cfg["default_map"],
            "ai_slots": cfg["default_ai_slots"],
            "difficulty": cfg["default_difficulty"],
            "playstyle": cfg["default_playstyle"],
            "fog": cfg["default_fog"],
        }
        self._supervisor_thread: threading.Thread | None = None
        self.tunnels: list[BoreTunnel] = []

    def start(self) -> None:
        self.stopping = False
        self._supervisor_thread = threading.Thread(target=self._supervise_loop, daemon=True)
        self._supervisor_thread.start()

        bore_cfg = self.cfg.get("bore", {})
        if bore_cfg.get("enabled") and bore_cfg.get("server"):
            game_tunnel = BoreTunnel(
                name="game",
                bin_path=str(bore_cfg.get("bin", "bore")),
                local_port=int(self.cfg["game_port"]),
                server=str(bore_cfg["server"]),
                secret=str(bore_cfg.get("secret", "")),
                remote_port=int(bore_cfg.get("game_remote_port", 6567)),
            )
            game_tunnel.start()
            self.tunnels.append(game_tunnel)

            api_rport = int(bore_cfg.get("api_remote_port", 0))
            if api_rport >= 0:
                api_tunnel = BoreTunnel(
                    name="api",
                    bin_path=str(bore_cfg.get("bin", "bore")),
                    local_port=int(self.cfg["api_port"]),
                    server=str(bore_cfg["server"]),
                    secret=str(bore_cfg.get("secret", "")),
                    remote_port=api_rport,
                )
                api_tunnel.start()
                self.tunnels.append(api_tunnel)

    def shutdown(self) -> None:
        self.stopping = True
        for t in self.tunnels:
            t.stop()
        with self.lock:
            if self.proc and self.proc.poll() is None:
                try:
                    self._write_line_unlocked("stop")
                    self._write_line_unlocked("exit")
                    self.proc.wait(timeout=8)
                except Exception:
                    self.proc.kill()
                self.proc = None

    def _resolve_jar(self) -> Path:
        raw = Path(self.cfg["jar_path"])
        if raw.is_absolute():
            return raw
        return (Path(__file__).resolve().parent / raw).resolve()

    def _supervise_loop(self) -> None:
        while not self.stopping:
            jar = self._resolve_jar()
            if not jar.exists():
                msg = f"[VPS] ERROR: Server JAR not found at {jar}. Build it with: ./gradlew :server:dist"
                print(msg, flush=True)
                self.logs.append(msg)
                time.sleep(5)
                continue

            cmd = [self.cfg["java_bin"], *self.cfg["jvm_args"], "-jar", str(jar)]
            self._log(f"[VPS] Launching headless server: {' '.join(cmd)}")

            with self.lock:
                self.proc = subprocess.Popen(
                    cmd,
                    stdin=subprocess.PIPE,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.STDOUT,
                    text=True,
                    bufsize=1,
                    cwd=str(jar.parent),
                )
                self.started_at = time.time()

            threading.Thread(target=self._post_boot_init, daemon=True).start()

            assert self.proc.stdout is not None
            for line in self.proc.stdout:
                cleaned = line.rstrip("\r\n")
                if cleaned:
                    self._log(cleaned)

            exit_code = self.proc.wait()
            self._log(f"[VPS] Headless server exited with code {exit_code}")

            if self.stopping or not self.cfg.get("auto_restart", True):
                break
            time.sleep(3)

    def _post_boot_init(self) -> None:
        time.sleep(2.5)
        self.send_command(f"config port {int(self.cfg['game_port'])}")
        if self.cfg.get("auto_host", True):
            m = self.current_match
            self.start_skirmish(
                map_name=m["map"],
                ai_slots=int(m["ai_slots"]),
                difficulty=str(m["difficulty"]),
                playstyle=str(m["playstyle"]),
                fog=bool(m["fog"]),
                stop_first=False,
            )

    def _log(self, msg: str) -> None:
        print(msg, flush=True)
        self.logs.append(msg)

    def _write_line_unlocked(self, command: str) -> bool:
        if self.proc is None or self.proc.poll() is not None or self.proc.stdin is None:
            return False
        self.proc.stdin.write(command + "\n")
        self.proc.stdin.flush()
        return True

    def send_command(self, command: str) -> bool:
        with self.lock:
            ok = self._write_line_unlocked(command)
        if ok:
            self._log(f"[VPS] > {command}")
        return ok

    def start_skirmish(
        self,
        map_name: str,
        ai_slots: int = 0,
        difficulty: str = "hard",
        playstyle: str = "balanced",
        fog: bool = True,
        stop_first: bool = True,
    ) -> bool:
        safe_map = map_name.strip().replace(" ", "_") or "Skirmish_Crossroads"
        safe_diff = difficulty.lower() if difficulty.lower() in {"easy", "medium", "hard", "brutal"} else "medium"
        safe_style = playstyle.lower() if playstyle.lower() in {"balanced", "rush", "turtle", "economic"} else "balanced"
        safe_ai = max(0, min(int(ai_slots), 8))
        safe_fog = "true" if fog else "false"

        self.current_match = {
            "map": safe_map,
            "ai_slots": safe_ai,
            "difficulty": safe_diff,
            "playstyle": safe_style,
            "fog": fog,
        }

        if stop_first:
            self.send_command("stop")
            time.sleep(0.6)

        return self.send_command(f"skirmish {safe_map} {safe_ai} {safe_diff} {safe_style} {safe_fog}")

    def status(self) -> dict[str, Any]:
        with self.lock:
            running = self.proc is not None and self.proc.poll() is None
            uptime = int(time.time() - self.started_at) if (running and self.started_at) else 0
            recent = list(self.logs)[-25:]

        external: dict[str, Any] = {}
        for t in self.tunnels:
            if t.external_host and t.external_port:
                external[t.name] = {
                    "host": t.external_host,
                    "port": t.external_port,
                    "address": f"{t.external_host}:{t.external_port}",
                }

        return {
            "running": running,
            "uptime_seconds": uptime,
            "game_port": int(self.cfg["game_port"]),
            "external": external,
            "match": self.current_match,
            "recent_logs": recent,
        }


def make_handler(manager: MindustryServerManager, api_token: str) -> type[BaseHTTPRequestHandler]:
    class Handler(BaseHTTPRequestHandler):
        def _send_json(self, code: int, payload: dict[str, Any]) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _authorized(self) -> bool:
            if not api_token:
                return True
            auth = self.headers.get("Authorization", "")
            return auth == f"Bearer {api_token}"

        def _read_json(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0"))
            if length <= 0:
                return {}
            raw = self.rfile.read(min(length, 65536))
            return json.loads(raw.decode("utf-8"))

        def do_GET(self) -> None:
            if self.path == "/health":
                self._send_json(200, {"ok": True})
            elif self.path == "/api/status":
                self._send_json(200, manager.status())
            else:
                self._send_json(404, {"error": "Not found"})

        def do_POST(self) -> None:
            if not self._authorized():
                self._send_json(401, {"error": "Unauthorized"})
                return

            try:
                body = self._read_json()
            except Exception as exc:
                self._send_json(400, {"error": f"Invalid JSON: {exc}"})
                return

            if self.path == "/api/start":
                ok = manager.start_skirmish(
                    map_name=str(body.get("map", manager.cfg["default_map"])),
                    ai_slots=int(body.get("ai_slots", manager.cfg["default_ai_slots"])),
                    difficulty=str(body.get("difficulty", manager.cfg["default_difficulty"])),
                    playstyle=str(body.get("playstyle", manager.cfg["default_playstyle"])),
                    fog=bool(body.get("fog", manager.cfg["default_fog"])),
                    stop_first=True,
                )
                self._send_json(200 if ok else 503, {"started": ok, "match": manager.current_match})
            elif self.path == "/api/stop":
                ok = manager.send_command("stop")
                self._send_json(200 if ok else 503, {"stopped": ok})
            elif self.path == "/api/command":
                cmd = str(body.get("command", "")).strip()
                if not cmd:
                    self._send_json(400, {"error": "Missing command"})
                    return
                ok = manager.send_command(cmd)
                self._send_json(200 if ok else 503, {"sent": ok, "command": cmd})
            else:
                self._send_json(404, {"error": "Not found"})

        def log_message(self, format: str, *args: Any) -> None:
            return

    return Handler


def load_config(path: Path) -> dict[str, Any]:
    cfg = dict(DEFAULT_CONFIG)
    if path.exists():
        with path.open("r", encoding="utf-8") as f:
            loaded = json.load(f)
            bore_merged = dict(DEFAULT_CONFIG["bore"])
            bore_merged.update(loaded.get("bore", {}))
            cfg.update(loaded)
            cfg["bore"] = bore_merged
    if os.environ.get("MINDUSTRY_GAME_PORT"):
        cfg["game_port"] = int(os.environ["MINDUSTRY_GAME_PORT"])
    if os.environ.get("MINDUSTRY_API_PORT"):
        cfg["api_port"] = int(os.environ["MINDUSTRY_API_PORT"])
    if os.environ.get("MINDUSTRY_API_TOKEN"):
        cfg["api_token"] = os.environ["MINDUSTRY_API_TOKEN"]
    if os.environ.get("MINDUSTRY_JAR"):
        cfg["jar_path"] = os.environ["MINDUSTRY_JAR"]
    if os.environ.get("BORE_SERVER"):
        cfg["bore"]["enabled"] = True
        cfg["bore"]["server"] = os.environ["BORE_SERVER"]
    if os.environ.get("BORE_SECRET"):
        cfg["bore"]["secret"] = os.environ["BORE_SECRET"]
    return cfg


def main() -> int:
    parser = argparse.ArgumentParser(description="Mindustry RTS Skirmish VPS Server Orchestrator")
    parser.add_argument("--config", default=str(Path(__file__).resolve().parent / "config.json"), help="Path to config.json")
    args = parser.parse_args()

    cfg = load_config(Path(args.config))
    manager = MindustryServerManager(cfg)
    manager.start()

    server = ThreadingHTTPServer((cfg["api_host"], int(cfg["api_port"])), make_handler(manager, str(cfg.get("api_token", ""))))

    def handle_signal(signum: int, _frame: Any) -> None:
        print(f"[VPS] Signal {signum} received, shutting down...", flush=True)
        manager.shutdown()
        threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGINT, handle_signal)
    signal.signal(signal.SIGTERM, handle_signal)

    print(
        f"[VPS] Control API listening on http://{cfg['api_host']}:{cfg['api_port']} "
        f"(Game port: {cfg['game_port']} TCP/UDP)",
        flush=True,
    )
    try:
        server.serve_forever()
    finally:
        manager.shutdown()
    return 0


if __name__ == "__main__":
    sys.exit(main())
