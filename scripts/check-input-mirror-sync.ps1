# Verify the committed daemon binary matches its sources.
# Windows counterpart of check-input-mirror-sync.sh.
#
# Checks:
#   1. The binary matches its recorded .sha256.
#   2. Native *.c/*.h match the content-only digest in input_mirror.sources.sha256
#      (sorted SHA-256 hex lines of each file, then SHA-256 of that list — no paths).

$ErrorActionPreference = "Stop"

$Root = Resolve-Path (Join-Path $PSScriptRoot "..")
$NativeDir = Join-Path $Root "android/app/src/main/native"
$Binary = Join-Path $Root "android/app/src/main/assets/input_mirror/input_mirror"
$HashFile = "$Binary.sha256"
$SourcesHashFile = "$Binary.sources.sha256"

$problems = @()

function Get-NativeSourcesContentHash {
    $files = Get-ChildItem -Path $NativeDir -File |
        Where-Object { $_.Extension -in ".c", ".h" } |
        Sort-Object Name
    $lines = foreach ($f in $files) {
        (Get-FileHash -Algorithm SHA256 -Path $f.FullName).Hash.ToLower()
    }
    $joined = ($lines -join "`n") + "`n"
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($joined))) -replace "-", "").ToLower()
    } finally {
        $sha.Dispose()
    }
}

if (-not (Test-Path $Binary)) {
    $problems += "the daemon binary is missing: $Binary"
} elseif (-not (Test-Path $HashFile)) {
    $problems += "no recorded hash beside the binary. Run scripts/build-input-mirror.ps1."
} else {
    $recorded = (Get-Content $HashFile -Raw).Trim().ToLower()
    $actual = (Get-FileHash -Algorithm SHA256 -Path $Binary).Hash.ToLower()
    if ($recorded -ne $actual) {
        $problems += "the binary does not match its recorded hash.`n    recorded $recorded`n    actual   $actual"
    }
}

if (-not (Test-Path $SourcesHashFile)) {
    $problems += "no recorded sources hash beside the binary. Run scripts/build-input-mirror.ps1."
} else {
    $recordedSources = (Get-Content $SourcesHashFile -Raw).Trim().ToLower()
    $actualSources = Get-NativeSourcesContentHash
    if ($recordedSources -ne $actualSources) {
        $problems += "native sources do not match the recorded sources hash (rebuild required).`n    recorded $recordedSources`n    actual   $actualSources"
    }
}

if ($problems.Count -gt 0) {
    Write-Host "input_mirror is OUT OF SYNC with its sources:" -ForegroundColor Red
    foreach ($p in $problems) { Write-Host "  - $p" -ForegroundColor Red }
    Write-Host ""
    Write-Host "Rebuild and stage the result in the SAME commit as the source change:"
    Write-Host "  .\scripts\build-input-mirror.ps1"
    exit 1
}

Write-Host "input_mirror is in sync with its sources." -ForegroundColor Green
exit 0
