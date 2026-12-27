# Refresh the bundled SDL_GameControllerDB, keeping only platform:Linux entries.
# The daemon reads the pad's Linux event stream, and the app resolves database indices with SDL's
# Linux walk; entries for other platforms number their controls differently and must not ship.
#
# Pin the upstream commit below and update third-party/gamecontrollerdb/NOTICE.md in the same change.
#Requires -Version 7.0
$ErrorActionPreference = 'Stop'
$UpstreamCommit = '92580540a27913da37a34cfcc006f973d471c081'
$source = "https://raw.githubusercontent.com/mdqinc/SDL_GameControllerDB/$UpstreamCommit/gamecontrollerdb.txt"
$target = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../android/data/src/main/assets/gamecontrollerdb.txt'))
$lines = (Invoke-WebRequest -UseBasicParsing $source).Content -split "`n"
$kept = @($lines | ForEach-Object { $_.TrimEnd("`r") } | Where-Object { $_ -match 'platform:Linux' })
if ($kept.Count -eq 0) { throw "No platform:Linux entries in $source; $target is unchanged." }
[System.IO.File]::WriteAllText($target, ($kept -join "`n") + "`n")
Write-Host "Pinned upstream $UpstreamCommit"
Write-Host "Kept $($kept.Count) Linux entries"
