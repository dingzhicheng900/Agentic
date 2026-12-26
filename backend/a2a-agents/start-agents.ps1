# 启动三个独立 A2A Agent（默认端口 18101 / 18111 / 18121，默认协议 0.2.5 / 0.3 / 1.0）。
# 可通过 ORDER_AGENT_PROTOCOL / EXPRESS_AGENT_PROTOCOL / MEETING_ROOM_AGENT_PROTOCOL 覆盖协议版本。
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force -Path logs | Out-Null

$agents = @(
  @{ Name = "order-agent"; Jar = "order-agent/target/order-agent-1.0-SNAPSHOT.jar"; Protocol = $(if ($env:ORDER_AGENT_PROTOCOL) { $env:ORDER_AGENT_PROTOCOL } else { "0.2.5" }) },
  @{ Name = "express-agent"; Jar = "express-agent/target/express-agent-1.0-SNAPSHOT.jar"; Protocol = $(if ($env:EXPRESS_AGENT_PROTOCOL) { $env:EXPRESS_AGENT_PROTOCOL } else { "0.3" }) },
  @{ Name = "meeting-room-agent"; Jar = "meeting-room-agent/target/meeting-room-agent-1.0-SNAPSHOT.jar"; Protocol = $(if ($env:MEETING_ROOM_AGENT_PROTOCOL) { $env:MEETING_ROOM_AGENT_PROTOCOL } else { "1.0" }) }
)

foreach ($agent in $agents) {
  if (-not (Test-Path $agent.Jar)) {
    mvn -B -DskipTests package
    break
  }
}

foreach ($agent in $agents) {
  $log = Join-Path "logs" "$($agent.Name).log"
  $process = Start-Process -FilePath "java" `
    -ArgumentList @("-jar", $agent.Jar, "--a2a.protocol=$($agent.Protocol)") `
    -RedirectStandardOutput $log `
    -RedirectStandardError "$log.err" `
    -PassThru -WindowStyle Hidden
  Set-Content -Path (Join-Path "logs" "$($agent.Name).pid") -Value $process.Id
  Write-Host "started $($agent.Name) protocol=$($agent.Protocol) pid=$($process.Id) log=$log"
}

Write-Host "ports: order-agent=18101 express-agent=18111 meeting-room-agent=18121"
