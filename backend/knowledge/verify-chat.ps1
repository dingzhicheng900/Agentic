# 实际 HTTP 调用，需要启动应用并提供支持工具调用的模型。
param([string] $BaseUrl = 'http://127.0.0.1:18120')
$ErrorActionPreference = 'Stop'
$session = [guid]::NewGuid().ToString()
$question = '周五晚上 7 点，六个人在人民广场商圈吃粤菜。人均参考价 100 元以内，要有包间、能停车，最好安静点。'

function Test-RestaurantTurn([string] $Message, [string] $Expected, [string] $Evidence) {
    $body = @{message=$Message; conversationId=$session} | ConvertTo-Json
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $reply = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/agent/chat" -ContentType 'application/json;charset=utf-8' -Body $body
    $ids = $reply.sources -join ','
    if ($ids -ne $Expected -or $reply.answer -notmatch $Evidence) {
        throw "预期 $Expected / $Evidence，实际 $ids / $($reply.answer)"
    }
    [pscustomobject]@{Message=$Message; Sources=$ids; Candidates=($reply.candidates -join ','); Milliseconds=$timer.ElapsedMilliseconds}
}

Test-RestaurantTurn $question '101' '500 元'
Test-RestaurantTurn '人均可以到 120' '101,103' '青禾东路店'
Test-RestaurantTurn '它呢' '' '哪一家'
Test-RestaurantTurn '第二家呢' '103' '青禾东路店'
Test-RestaurantTurn '上限改成 90 元' '' '包间情况待核实'
$session = [guid]::NewGuid().ToString()
Test-RestaurantTurn '第二家呢' '' '没有这个序号'
