FROM eclipse-temurin:17-jre-jammy

RUN apt-get update && apt-get install -y --no-install-recommends python3 && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY vps-server/skirmish_vps.py /app/skirmish_vps.py
COPY vps-server/config.json /app/config.json
COPY server/build/libs/server-release.jar /app/server-release.jar

ENV MINDUSTRY_JAR=/app/server-release.jar
ENV MINDUSTRY_GAME_PORT=6567
ENV MINDUSTRY_API_PORT=8080

EXPOSE 6567/tcp 6567/udp 8080/tcp

CMD ["python3", "/app/skirmish_vps.py", "--config", "/app/config.json"]
