# Refresh the bundled SDL_GameControllerDB, keeping only platform:Linux entries.
# The daemon reads the pad's Linux event stream, and the app resolves database indices with SDL's
# Linux walk; entries for other platforms number their controls differently and must not ship.
#
# Pin the upstream commit below and update third-party/gamecontrollerdb/NOTICE.md in the same change.
$ErrorActionPreference = 'Stop'
$UpstreamCommit = '7593c5fe37f730b9a0dba7f60e1cb2d22ee6e4de'
$source = "https://raw.githubusercontent.com/mdqinc/SDL_GameControllerDB/$UpstreamCommit/gamecontrollerdb.txt"
$target = Join-Path $PSScriptRoot '..\android\data\src\main\assets\gamecontrollerdb.txt'
$lines = (Invoke-WebRequest -UseBasicParsing $source).Content -split "`n"
$kept = $lines | Where-Object { $_ -match '^#' -or $_ -match 'platform:Linux' }
Set-Content -Path $target -Value $kept -Encoding utf8NoBOM
Write-Host "Pinned upstream $UpstreamCommit"
Write-Host "Kept $(@($kept | Where-Object { $_ -notmatch '^#' }).Count) Linux entries"
