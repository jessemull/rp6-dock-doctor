$ErrorActionPreference = "Stop"

$Root = Resolve-Path (Join-Path $PSScriptRoot "..")
$NativeDir = Join-Path $Root "android/app/src/main/native"
# Every .c in the directory: the daemon is one binary split across a few translation units, so
# adding a module means dropping a file in, not editing this script.
$Sources = @(Get-ChildItem -Path $NativeDir -Filter *.c | ForEach-Object { $_.FullName })
if ($Sources.Count -eq 0) {
    throw "No .c sources found in $NativeDir"
}
$AssetDir = Join-Path $Root "android/app/src/main/assets/input_mirror"
$Output = Join-Path $AssetDir "input_mirror"

# Recorded NDK that produced the committed arm64 binary (see docs/TECHNICAL.md).
$ExpectedNdkRevision = "28.2.13676358"

if (-not $env:ANDROID_NDK_HOME) {
    $NdkRoot = "$env:LOCALAPPDATA\Android\Sdk\ndk"
    $Preferred = Join-Path $NdkRoot $ExpectedNdkRevision
    if (Test-Path $Preferred) {
        $env:ANDROID_NDK_HOME = $Preferred
        Write-Host "Using NDK $ExpectedNdkRevision"
    } else {
        $Candidate = Get-ChildItem $NdkRoot -Directory -ErrorAction SilentlyContinue |
            Sort-Object { try { [version]$_.Name } catch { [version]"0.0" } } -Descending | Select-Object -First 1
        if ($null -eq $Candidate) {
            throw "ANDROID_NDK_HOME is not set and no NDK was found under $NdkRoot"
        }
        $env:ANDROID_NDK_HOME = $Candidate.FullName
        Write-Host "Using NDK $($Candidate.Name)"
    }
}

$NdkBasename = Split-Path $env:ANDROID_NDK_HOME -Leaf
if ($NdkBasename -ne $ExpectedNdkRevision) {
    Write-Warning "NDK is $NdkBasename; committed daemon was built with $ExpectedNdkRevision (r28c). Set ANDROID_NDK_HOME to that revision for a matching hash."
}

$Clang = Join-Path $env:ANDROID_NDK_HOME "toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android23-clang.cmd"
if (-not (Test-Path $Clang)) {
    throw "Could not find clang at $Clang"
}

New-Item -ItemType Directory -Force -Path $AssetDir | Out-Null

# -Werror because the artifact this produces is COMMITTED: a warning introduced in a change is
# invisible to anyone who doesn't happen to run this script, so the build has to be the thing that
# refuses. The hardening flags are not optional for a process that runs as root holding an exclusive
# grab on the user's controller — stack canaries, fortified libc calls, and a relocation table that
# is read-only by the time main() starts.
$CFlags = @(
    "-O3", "-Wall", "-Wextra", "-Werror", "-std=c11", "-D_GNU_SOURCE",
    "-D_FORTIFY_SOURCE=2",
    "-fstack-protector-strong",
    "-fPIE",
    "-Wl,-pie",
    "-Wl,-z,relro",
    "-Wl,-z,now",
    "-Wl,-z,noexecstack"
)

& $Clang @CFlags @Sources -o $Output
if ($LASTEXITCODE -ne 0) {
    throw "NDK build failed with exit code $LASTEXITCODE"
}

# Recorded next to the binary so a reviewer can tell at a glance whether the committed artifact is
# the one these sources produce. Checked by scripts/check-input-mirror-sync.ps1.
$Hash = (Get-FileHash -Algorithm SHA256 -Path $Output).Hash.ToLower()
Set-Content -Path "$Output.sha256" -Value $Hash -Encoding ascii -NoNewline

# Content hash of native sources (mtime-independent) so sync checks work after a fresh clone.
# Matches scripts/build-input-mirror.sh: sha256 of sorted "hash  path" lines for *.c/*.h.
$SourceFiles = Get-ChildItem -Path $NativeDir -File |
    Where-Object { $_.Extension -in ".c", ".h" } |
    Sort-Object FullName
$SourceLines = foreach ($f in $SourceFiles) {
    $h = (Get-FileHash -Algorithm SHA256 -Path $f.FullName).Hash.ToLower()
    "$h  $($f.FullName)"
}
$Joined = ($SourceLines -join "`n") + "`n"
$Sha = [System.Security.Cryptography.SHA256]::Create()
try {
    $SourcesHash = ([BitConverter]::ToString($Sha.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Joined))) -replace "-", "").ToLower()
} finally {
    $Sha.Dispose()
}
Set-Content -Path "$Output.sources.sha256" -Value $SourcesHash -Encoding ascii -NoNewline

Write-Host "Built $Output"
Write-Host "  sha256 $Hash"
Write-Host "  sources $SourcesHash"
