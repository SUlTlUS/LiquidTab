param([string]$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path)
$expected = @{ bilibili = 'tv.danmaku.bili'; netease = 'com.netease.cloudmusic' }
foreach ($flavor in $expected.Keys) {
    $root = Join-Path $RepoRoot "app/src/$flavor"
    $adapter = Join-Path $root "java/io/github/offlineglass/hook/adapters/$flavor"
    $spec = Get-Content -LiteralPath (Join-Path $adapter 'TargetSpec.kt') -Raw -Encoding utf8
    if ($spec -notmatch ('TargetSpec\("' + $flavor + '",\s*"' + [regex]::Escape($expected[$flavor]) + '"')) { throw "Wrong target: $flavor" }
    $registry = Get-Content -LiteralPath (Join-Path $root 'java/io/github/offlineglass/hook/adapters/AppAdaptation.kt') -Raw -Encoding utf8
    $other = if ($flavor -eq 'bilibili') { 'netease' } else { 'bilibili' }
    if ($registry -notmatch "adapters\.$flavor\.targetSpec" -or $registry -match "adapters\.$other\.") { throw "Registry isolation failed: $flavor" }
    foreach ($rel in @('assets/xposed_scope', 'resources/META-INF/xposed/scope.list')) {
        $packages = @(Get-Content -LiteralPath (Join-Path $root $rel) -Encoding utf8 | Where-Object { $_.Trim() })
        if ($packages.Count -ne 1 -or $packages[0] -ne $expected[$flavor]) { throw "Wrong scope: $flavor/$rel" }
    }
    [xml]$xml = Get-Content -LiteralPath (Join-Path $root 'res/values/adaptation.xml') -Raw -Encoding utf8
    $packages = @($xml.SelectNodes('/resources/array[@name="xposedscope"]/item') | ForEach-Object { $_.InnerText })
    if ($packages.Count -ne 1 -or $packages[0] -ne $expected[$flavor]) { throw "Wrong manifest scope: $flavor" }
    if (Test-Path -LiteralPath (Join-Path $root "java/io/github/offlineglass/hook/adapters/$other")) { throw "Opposite adapter source in $flavor" }
    Write-Output "PASS: $flavor registry and all scopes contain only $($expected[$flavor])."
}
$main = Join-Path $RepoRoot 'app/src/main'
if (Test-Path -LiteralPath (Join-Path $main 'assets/xposed_scope')) { throw 'Shared main scope must not exist.' }
if (@(Get-ChildItem -LiteralPath (Join-Path $main 'java/io/github/offlineglass/hook/adapters') -Recurse -Filter TargetSpec.kt).Count) { throw 'Application adapters must live in flavor source sets.' }
Write-Output 'PASS: no shared application adapters or shared scope.'
