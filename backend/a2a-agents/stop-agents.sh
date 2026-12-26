#!/usr/bin/env bash
# 停止由 start-agents.sh 启动的三个 Agent。
set -euo pipefail

cd "$(dirname "$0")"

for name in order-agent express-agent meeting-room-agent; do
  pid_file="logs/${name}.pid"
  if [ -f "$pid_file" ]; then
    pid="$(cat "$pid_file")"
    if kill -0 "$pid" 2>/dev/null; then
      kill "$pid"
      echo "stopped ${name} pid=${pid}"
    else
      echo "${name} pid=${pid} is not running"
    fi
    rm -f "$pid_file"
  else
    echo "${name} pid file not found"
  fi
done
