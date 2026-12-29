# 只重建本模块 Compose 实例内的模拟数据。
$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    docker compose up -d --wait
    if ($LASTEXITCODE) { throw "Database startup failed" }
    docker compose exec -T business psql -U postgres -d knowledge -v ON_ERROR_STOP=1 -1 -f /sql/schema.sql -f /sql/hours.sql -f /sql/seed.sql
    if ($LASTEXITCODE) { throw "Seed failed" }
    docker compose exec -T vector psql -U postgres -d vectors -v ON_ERROR_STOP=1 -1 -c "CREATE EXTENSION IF NOT EXISTS vector; DROP TABLE IF EXISTS restaurant_vectors;"
    if ($LASTEXITCODE) { throw "Vector reset failed" }
} finally {
    Pop-Location
}
