# Mindustry RTS Skirmish — Dedicated VPS Server

This folder provides a production-ready **Python 3 VPS Orchestrator** (`skirmish_vps.py`, zero external pip dependencies) that runs and supervises the fork's headless Java game server (`server-release.jar`) on any Linux/Windows VPS, plus a JSON HTTP Control API.

## 1. Build the Dedicated Server JAR
From the repository root:
```bash
./gradlew :server:dist
```
This outputs `server/build/libs/server-release.jar` (contains all Phase 1–4 RTS Skirmish logic, Territory Zones, Fog of War, SkirmishAI, and `Skirmish Crossroads`).

## 2. Deploy on a VPS
1. Copy `server/build/libs/server-release.jar` and the `vps-server/` folder to your VPS (requires **Java 17+** and **Python 3.8+**).
2. Open firewall ports on your VPS:
   - `6567/tcp` and `6567/udp` (Mindustry game traffic)
   - `8080/tcp` (optional HTTP control/status API)
   ```bash
   sudo ufw allow 6567/tcp
   sudo ufw allow 6567/udp
   sudo ufw allow 8080/tcp
   ```
3. Edit `vps-server/config.json` (set `default_ai_slots: 0` for pure human 1v1 PvP, or `1` to play vs AI; optionally set `api_token`).
4. Run directly:
   ```bash
   python3 vps-server/skirmish_vps.py
   ```
   Or install as a 24/7 `systemd` service (`mindustry-skirmish.service`) or build via Docker:
   ```bash
   docker build -f vps-server/Dockerfile -t mindustry-skirmish-vps .
   docker run -d -p 6567:6567/tcp -p 6567:6567/udp -p 8080:8080/tcp mindustry-skirmish-vps
   ```

## 3. Connect from Inside the Game
- **Settings → Game:** Set **VPS Server Host / IP** (e.g. `123.45.67.89`) and **VPS Game Port** (`6567`).
- **Play → Skirmish → Connect to VPS:** One-click connect directly to your VPS server! (If not configured yet, a quick popup lets you enter and save the VPS IP & port.)

## 4. HTTP Control API Examples
- **Status:** `curl http://<VPS_IP>:8080/api/status`
- **Start 1v1 Human PvP Skirmish:**
  ```bash
  curl -X POST http://<VPS_IP>:8080/api/start \
    -H "Content-Type: application/json" \
    -d '{"map":"Skirmish Crossroads","ai_slots":0,"fog":true}'
  ```
- **Start Solo/Co-op vs Hard Rush AI:**
  ```bash
  curl -X POST http://<VPS_IP>:8080/api/start \
    -H "Content-Type: application/json" \
    -d '{"map":"Skirmish Crossroads","ai_slots":1,"difficulty":"hard","playstyle":"rush","fog":true}'
  ```
