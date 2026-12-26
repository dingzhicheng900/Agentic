#!/usr/bin/env bash
# 启动三个独立 A2A Agent（默认端口 18101 / 18111 / 18121，默认协议 0.2.5 / 0.3 / 1.0）。
# 可通过 ORDER_AGENT_PROTOCOL / EXPRESS_AGENT_PROTOCOL / MEETING_ROOM_AGENT_PROTOCOL 覆盖协议版本。
set -euo pipefail

cd "$(dirname "$0")"
mkdir -p logs

if [ ! -f order-agent/target/order-agent-1.0-SNAPSHOT.jar ] \
  || [ ! -f express-agent/target/express-agent-1.0-SNAPSHOT.jar ] \
  || [ ! -f meeting-room-agent/target/meeting-room-agent-1.0-SNAPSHOT.jar ]; then
  mvn -B -DskipTests package
fi

start_agent() {
  local name="$1"
  local jar="$2"
  local protocol="$3"
  local log="logs/${name}.log"
  nohup java -jar "$jar" --a2a.protocol="$protocol" > "$log" 2>&1 &
  echo $! > "logs/${name}.pid"
  echo "started ${name} protocol=${protocol} pid=$! log=${log}"
}

start_agent order-agent order-agent/target/order-agent-1.0-SNAPSHOT.jar "${ORDER_AGENT_PROTOCOL:-0.2.5}"
start_agent express-agent express-agent/target/express-agent-1.0-SNAPSHOT.jar "${EXPRESS_AGENT_PROTOCOL:-0.3}"
start_agent meeting-room-agent meeting-room-agent/target/meeting-room-agent-1.0-SNAPSHOT.jar "${MEETING_ROOM_AGENT_PROTOCOL:-1.0}"

echo "ports: order-agent=18101 express-agent=18111 meeting-room-agent=18121"
echo "stop with: ./stop-agents.sh"
