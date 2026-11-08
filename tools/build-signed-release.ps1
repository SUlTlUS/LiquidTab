[CmdletBinding()]
param(
    [string[]]$Flavor,
    [string]$GradlePath,
    [string]$SdkPath = $env:ANDROID_HOME,
    [string]$KeystorePath = (Join-Path $env:USERPROFILE '.android/debug.keystore'),
    [string]$KeyAlias = 'androiddebugkey',
    [string]$ExpectedCertificateSha256 = 'c18894c788ecf87e43e37ad72b5d63786862661e85ac9ec4362a6635b2b5c8e9',
    [switch]$Offline,
    [switch]$Clean,
    [switch]$SkipBuild
)
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $repoRoot
try {
    if (-not $SdkPath) { $SdkPath = $env:ANDROID_SDK_ROOT }
    if (-not $SdkPath) { $SdkPath = Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
    $buildTools = Get-ChildItem -LiteralPath (Join-Path $SdkPath 'build-tools') -Directory |
        Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
        Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
    if (-not $buildTools) { throw 'Android SDK Build Tools not found.' }
    $apkSigner = Join-Path $buildTools.FullName 'apksigner.bat'
    $zipAlign = Join-Path $buildTools.FullName 'zipalign.exe'
    $aapt2 = Join-Path $buildTools.FullName 'aapt2.exe'
    if (-not (Test-Path -LiteralPath $KeystorePath)) { throw 'Signing keystore not found; do not generate a replacement.' }
    $adapters = @{}
    $buildMetadata = & python tools/adapter_metadata.py
    if ($LASTEXITCODE -ne 0) { throw 'Build metadata discovery failed.' }
    foreach ($entry in ($buildMetadata | ConvertFrom-Json).PSObject.Properties) {
        $metadata = @{}
        foreach ($property in $entry.Value.PSObject.Properties) { $metadata[$property.Name] = $property.Value }
        $adapters[$entry.Name] = $metadata
    }
    # Independent APKs are built only when explicitly requested with -Flavor.
    $selected = if ($Flavor) { @($Flavor | Sort-Object -Unique) } else { @('all') }
    if (-not $selected.Count) { throw 'No adapters found.' }
    foreach ($key in $selected) {
        if (-not $adapters.ContainsKey($key)) { throw "Unknown adapter: $key" }
    }
    & python tools/verify-adapter-workspaces.py
    if ($LASTEXITCODE -ne 0) { throw 'Adapter workspace verification failed.' }
    if (-not $SkipBuild) {
        if (-not $GradlePath) { $GradlePath = Join-Path $repoRoot 'gradlew.bat' }
        $gradleArguments = @('--console=plain', '--max-workers=2')
        if ($Offline) { $gradleArguments += '--offline' }
        if ($Clean) { $gradleArguments += ':app:clean' }
        foreach ($key in $selected) {
            $variant = [char]::ToUpperInvariant($key[0]) + $key.Substring(1)
            $gradleArguments += ":app:assemble${variant}Release"
        }
        & $GradlePath @gradleArguments
        if ($LASTEXITCODE -ne 0) { throw 'Release build failed.' }
    }
    $output = Join-Path $repoRoot ('dist/signed-release-' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
    New-Item -ItemType Directory -Path $output -ErrorAction Stop | Out-Null
    $checksums = @()
    # The historical local certificate uses Android's standard debug credentials.
    # Other certificates require environment-provided credentials, never CLI literals.
    $historicalKeystore = [IO.Path]::GetFullPath((Join-Path $env:USERPROFILE '.android/debug.keystore'))
    $standardKey = [IO.Path]::GetFullPath($KeystorePath) -eq $historicalKeystore -and $KeyAlias -eq 'androiddebugkey'
    $passwordArguments = if ($standardKey) {
        @('--ks-pass', 'pass:android', '--key-pass', 'pass:android')
    } else {
        if (-not $env:LIQUIDTAB_STORE_PASSWORD -or -not $env:LIQUIDTAB_KEY_PASSWORD) {
            throw 'Set LIQUIDTAB_STORE_PASSWORD and LIQUIDTAB_KEY_PASSWORD for a custom keystore.'
        }
        @('--ks-pass', 'env:LIQUIDTAB_STORE_PASSWORD', '--key-pass', 'env:LIQUIDTAB_KEY_PASSWORD')
    }
    foreach ($key in $selected) {
        $metadata = $adapters[$key]
        $variant = [char]::ToUpperInvariant($key[0]) + $key.Substring(1)
        $unsigned = Join-Path $repoRoot "app/build/outputs/apk/$key/release/app-$key-release-unsigned.apk"
        $signed = Join-Path $output "LiquidTab-$($metadata.versionName)-$key-release.apk"
        if (-not (Test-Path -LiteralPath $unsigned)) { throw "Release APK missing: $key" }
        & $zipAlign -c -P 16 4 $unsigned
        if ($LASTEXITCODE -ne 0) { throw "Alignment failed: $key" }
        & $apkSigner sign --ks $KeystorePath --ks-key-alias $KeyAlias @passwordArguments --out $signed $unsigned
        if ($LASTEXITCODE -ne 0) { throw "Signing failed: $key" }
        $report = & $apkSigner verify --verbose --print-certs $signed
        if ($LASTEXITCODE -ne 0) { throw "Signature verification failed: $key" }
        $certificate = ($report | Select-String 'certificate SHA-256 digest:').ToString().Split(':')[-1].Trim()
        if ($certificate -ne $ExpectedCertificateSha256.Replace(':', '').ToLowerInvariant()) {
            throw "Certificate mismatch: $key. Do not replace the historical signing certificate."
        }
        & $zipAlign -c -P 16 4 $signed
        if ($LASTEXITCODE -ne 0) { throw "Signed APK alignment failed: $key" }
        & python tools/verify-split-apks.py --aapt2 $aapt2 --flavor $key --apk $signed
        if ($LASTEXITCODE -ne 0) { throw "Signed APK isolation verification failed: $key" }
        if ($metadata.melox -eq 'true') {
            & python tools/verify-melox-apk-size.py --apk $signed
            if ($LASTEXITCODE -ne 0) { throw "MeloX Release font budget verification failed: $key" }
        }
        $mapping = Join-Path $repoRoot "app/build/outputs/mapping/${key}Release/mapping.txt"
        if (-not (Test-Path -LiteralPath $mapping)) { throw "R8 mapping missing: $key" }
        Copy-Item -LiteralPath $mapping -Destination (Join-Path $output "$key-mapping.txt")
        $checksums += (Get-FileHash -LiteralPath $signed -Algorithm SHA256).Hash.ToLowerInvariant() + '  ' + (Split-Path -Leaf $signed)
        Write-Output "PASS: $key signed Release, certificate, alignment, isolation and R8 mapping"
    }
    [IO.File]::WriteAllLines((Join-Path $output 'SHA256SUMS.txt'), [string[]]$checksums, [Text.UTF8Encoding]::new($false))
    [IO.File]::WriteAllText((Join-Path $output 'SUCCESS.txt'), "Verified signed Release APKs: $($selected -join ', ')`nReused existing build: $SkipBuild`n", [Text.UTF8Encoding]::new($false))
    Write-Output "Signed Release output: $output"
} finally {
    Pop-Location
}
