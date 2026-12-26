# 启动总控（默认端口 18090）。需先启动 backend/a2a-agents 下的三个 Agent。
# 远端地址与协议可通过 MASTERCONTROL_* 环境变量覆盖，见 src/main/resources/application.yml。
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force -Path logs | Out-Null

$jar = "target/mastercontrol-1.0-SNAPSHOT.jar"
if (-not (Test-Path $jar)) {
  mvn -B -DskipTests package
}

$log = Join-Path "logs" "mastercontrol.log"
$process = Start-Process -FilePath "java" `
  -ArgumentList @("-jar", $jar) `
  -RedirectStandardOutput $log `
  -RedirectStandardError "$log.err" `
  -PassThru -WindowStyle Hidden
Set-Content -Path (Join-Path "logs" "mastercontrol.pid") -Value $process.Id
Write-Host "started mastercontrol pid=$($process.Id) port=18090 log=$log"
