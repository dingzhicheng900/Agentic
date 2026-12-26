#!/usr/bin/env bash
# 启动总控（默认端口 18090）。需先启动 backend/a2a-agents 下的三个 Agent。
# 远端地址与协议可通过 MASTERCONTROL_* 环境变量覆盖，见 src/main/resources/application.yml。
set -euo pipefail

cd "$(dirname "$0")"
mkdir -p logs

if [ ! -f target/mastercontrol-1.0-SNAPSHOT.jar ]; then
  mvn -B -DskipTests package
fi

nohup java -jar target/mastercontrol-1.0-SNAPSHOT.jar "$@" > logs/mastercontrol.log 2>&1 &
echo $! > logs/mastercontrol.pid
echo "started mastercontrol pid=$! port=18090 log=logs/mastercontrol.log"
