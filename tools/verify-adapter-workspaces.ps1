param([string]$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path)
& python (Join-Path $PSScriptRoot 'verify-adapter-workspaces.py') --root $RepoRoot
if ($LASTEXITCODE -ne 0) { throw 'Adapter workspace verification failed.' }
