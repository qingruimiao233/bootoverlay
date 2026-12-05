<#
.SYNOPSIS
    Builds the BootOverlay runtime (dex jar + native helpers) and packages the module ZIP.

.DESCRIPTION
    Requirements:
      * JDK 17               (-JavaHome  or $env:JAVA_HOME)
      * android.jar          (-AndroidJar or $env:ANDROID_JAR, or ANDROID_SDK_ROOT/platforms/*)
      * d8.jar               (-D8Jar     or $env:D8_JAR,      or ANDROID_SDK_ROOT/build-tools/*/lib)
      * Android NDK          (-NdkHome   or $env:ANDROID_NDK_HOME), not needed with -NativeDir
      * Python 3             for tools/package.py

    Everything is resolved from the environment when the corresponding parameter is omitted.
    Use -NativeDir to package pre-built helper binaries instead of cross compiling them.

.EXAMPLE
    ./tools/build.ps1 -JavaHome C:\jdk17 -AndroidJar C:\sdk\platforms\android-34\android.jar `
                      -D8Jar C:\sdk\build-tools\34.0.0\lib\d8.jar -NdkHome C:\android-ndk-r27d
#>
[CmdletBinding()]
param(
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$AndroidJar = $env:ANDROID_JAR,
    [string]$D8Jar = $env:D8_JAR,
    [string]$NdkHome = $env:ANDROID_NDK_HOME,
    [string]$NativeDir = $env:BOOTOVERLAY_NATIVE_DIR,
    [string]$DistDir,
    [switch]$SkipTests,
    [switch]$KeepStage
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $PSScriptRoot
$ModuleDir = Join-Path $RepoRoot 'module'
$RuntimeSrc = Join-Path $RepoRoot 'runtime\src'
$TestsDir = Join-Path $PSScriptRoot 'tests'
$WorkRoot = Join-Path $RepoRoot 'build'
$ClassesDir = Join-Path $WorkRoot 'classes'
$TestClassesDir = Join-Path $WorkRoot 'test-classes'
$ArtifactsDir = Join-Path $WorkRoot 'artifacts'
$StageDir = Join-Path $WorkRoot 'stage'
$NativeOut = Join-Path $WorkRoot 'native'
$NativePrebuilt = Join-Path $WorkRoot 'native-prebuilt'

if (-not $DistDir) {
    $DistDir = Join-Path $RepoRoot 'dist'
}

function Write-Step([string]$Message) {
    Write-Host ''
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Note([string]$Message) {
    Write-Host "    $Message" -ForegroundColor DarkGray
}

function Fail([string]$Message) {
    Write-Host "error: $Message" -ForegroundColor Red
    exit 1
}

function Find-FirstExisting([string[]]$Candidates) {
    foreach ($candidate in $Candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }
    return $null
}

# ---------------------------------------------------------------- module metadata
$ModuleProp = Join-Path $ModuleDir 'module.prop'
if (-not (Test-Path -LiteralPath $ModuleProp)) {
    Fail "module.prop not found at $ModuleProp"
}
$Version = $null
$VersionCode = $null
foreach ($line in Get-Content -LiteralPath $ModuleProp) {
    if ($line -match '^\s*version\s*=\s*(.+)$') { $Version = $Matches[1].Trim() }
    if ($line -match '^\s*versionCode\s*=\s*(.+)$') { $VersionCode = $Matches[1].Trim() }
}
if (-not $Version) { Fail 'module.prop has no version=' }
if (-not $VersionCode) { Fail 'module.prop has no versionCode=' }

Write-Step "BootOverlay $Version (versionCode $VersionCode)"

# ---------------------------------------------------------------- locate the toolchain
Write-Step 'Locating the toolchain'

if (-not $JavaHome) { $JavaHome = $env:JAVA_HOME }
if ($JavaHome) { $JavaHome = (Resolve-Path -LiteralPath $JavaHome).Path }
if (-not $JavaHome -or -not (Test-Path -LiteralPath (Join-Path $JavaHome 'bin\javac.exe'))) {
    Fail 'JDK 17 not found. Pass -JavaHome or set JAVA_HOME.'
}
$Javac = Join-Path $JavaHome 'bin\javac.exe'
$Java = Join-Path $JavaHome 'bin\java.exe'
Write-Note "JDK: $JavaHome"

$SdkRoots = @()
foreach ($candidate in @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME)) {
    if ($candidate -and (Test-Path -LiteralPath $candidate)) {
        $SdkRoots += (Resolve-Path -LiteralPath $candidate).Path
    }
}

if (-not $AndroidJar) {
    $platformCandidates = @()
    foreach ($root in $SdkRoots) {
        $platforms = Join-Path $root 'platforms'
        if (Test-Path -LiteralPath $platforms) {
            $platformCandidates += Get-ChildItem -LiteralPath $platforms -Directory |
                Sort-Object Name -Descending |
                ForEach-Object { Join-Path $_.FullName 'android.jar' }
        }
    }
    $platformCandidates += Join-Path $RepoRoot '.toolchain\android.jar'
    $AndroidJar = Find-FirstExisting $platformCandidates
}
if (-not $AndroidJar -or -not (Test-Path -LiteralPath $AndroidJar)) {
    Fail 'android.jar not found. Pass -AndroidJar or set ANDROID_JAR/ANDROID_SDK_ROOT.'
}
$AndroidJar = (Resolve-Path -LiteralPath $AndroidJar).Path
Write-Note "android.jar: $AndroidJar"

if (-not $D8Jar) {
    $d8Candidates = @()
    foreach ($root in $SdkRoots) {
        $buildTools = Join-Path $root 'build-tools'
        if (Test-Path -LiteralPath $buildTools) {
            $d8Candidates += Get-ChildItem -LiteralPath $buildTools -Directory |
                Sort-Object Name -Descending |
                ForEach-Object { Join-Path $_.FullName 'lib\d8.jar' }
        }
    }
    $d8Candidates += Join-Path $RepoRoot '.toolchain\d8.jar'
    $D8Jar = Find-FirstExisting $d8Candidates
}
if (-not $D8Jar -or -not (Test-Path -LiteralPath $D8Jar)) {
    Fail 'd8.jar not found. Pass -D8Jar or set D8_JAR / ANDROID_SDK_ROOT.'
}
$D8Jar = (Resolve-Path -LiteralPath $D8Jar).Path
Write-Note "d8.jar: $D8Jar"

$NativeTargets = [ordered]@{
    'arm64-v8a'   = 'aarch64-linux-android26-clang.cmd'
    'armeabi-v7a' = 'armv7a-linux-androideabi26-clang.cmd'
    'x86_64'      = 'x86_64-linux-android26-clang.cmd'
    'x86'         = 'i686-linux-android26-clang.cmd'
}

$NdkBinDir = $null
if (-not $NativeDir) {
    $NdkCandidates = @()
    if ($NdkHome) { $NdkCandidates += $NdkHome }
    foreach ($candidate in @($env:ANDROID_NDK_HOME, $env:ANDROID_NDK_ROOT)) {
        if ($candidate) { $NdkCandidates += $candidate }
    }
    foreach ($root in $SdkRoots) {
        $ndkRoot = Join-Path $root 'ndk'
        if (Test-Path -LiteralPath $ndkRoot) {
            $NdkCandidates += Get-ChildItem -LiteralPath $ndkRoot -Directory |
                Sort-Object Name -Descending |
                ForEach-Object { $_.FullName }
        }
    }
    $NdkHome = Find-FirstExisting $NdkCandidates
    if ($NdkHome) {
        $prebuilt = Join-Path $NdkHome 'toolchains\llvm\prebuilt'
        if (Test-Path -LiteralPath $prebuilt) {
            $hostDir = Get-ChildItem -LiteralPath $prebuilt -Directory | Select-Object -First 1
            if ($hostDir) { $NdkBinDir = Join-Path $hostDir.FullName 'bin' }
        }
    }
    if (-not $NdkBinDir -or -not (Test-Path -LiteralPath $NdkBinDir)) {
        Fail 'Android NDK not found. Pass -NdkHome, set ANDROID_NDK_HOME, or use -NativeDir.'
    }
    Write-Note "NDK: $NdkHome"
} else {
    $NativeDir = (Resolve-Path -LiteralPath $NativeDir).Path
    Write-Note "native helpers: $NativeDir (prebuilt)"
}

# ---------------------------------------------------------------- prepare the work tree
Write-Step 'Preparing the work tree'
foreach ($directory in @($ClassesDir, $TestClassesDir, $ArtifactsDir, $NativeOut, $NativePrebuilt, $StageDir)) {
    if (Test-Path -LiteralPath $directory) {
        Remove-Item -LiteralPath $directory -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $directory | Out-Null
}

# ---------------------------------------------------------------- compile the runtime
Write-Step 'Compiling the Java runtime'
$javaFiles = Get-ChildItem -LiteralPath $RuntimeSrc -Recurse -Filter '*.java' |
    ForEach-Object { $_.FullName }
if (-not $javaFiles) { Fail "no Java sources under $RuntimeSrc" }
Write-Note "$($javaFiles.Count) source files"

& $Javac -source 8 -target 8 -bootclasspath $AndroidJar -encoding UTF-8 -Xlint:-options `
    -d $ClassesDir @javaFiles
if ($LASTEXITCODE -ne 0) { Fail 'javac failed' }

# ---------------------------------------------------------------- host side tests
if (-not $SkipTests) {
    Write-Step 'Running host side tests'
    & $Javac -encoding UTF-8 -classpath $ClassesDir -d $TestClassesDir `
        (Join-Path $TestsDir 'bootoverlay\HostTests.java')
    if ($LASTEXITCODE -ne 0) { Fail 'host test compilation failed' }
    $TestTmpDir = Join-Path $WorkRoot 'test-tmp'
    New-Item -ItemType Directory -Force -Path $TestTmpDir | Out-Null
    & $Java -cp "$ClassesDir;$TestClassesDir" bootoverlay.HostTests $TestTmpDir (Join-Path $ModuleDir 'config\overlay.conf')
    if ($LASTEXITCODE -ne 0) { Fail 'host side tests failed' }
}

# ---------------------------------------------------------------- dex
Write-Step 'Dexing the runtime with d8'
$RuntimeJar = Join-Path $ArtifactsDir 'overlay.jar'
$classFiles = Get-ChildItem -LiteralPath $ClassesDir -Recurse -Filter '*.class' |
    ForEach-Object { $_.FullName }
& $Java -Xmx1g -cp $D8Jar com.android.tools.r8.D8 --min-api 26 --release `
    --lib $AndroidJar --output $RuntimeJar @classFiles
if ($LASTEXITCODE -ne 0) { Fail 'd8 failed' }
if (-not (Test-Path -LiteralPath $RuntimeJar)) { Fail "d8 did not produce $RuntimeJar" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [System.IO.Compression.ZipFile]::OpenRead($RuntimeJar)
try {
    $dexEntry = $archive.Entries | Where-Object { $_.FullName -eq 'classes.dex' }
    if (-not $dexEntry) { Fail 'overlay.jar does not contain classes.dex' }
    Write-Note ("overlay.jar: {0:N0} bytes, classes.dex {1:N0} bytes" -f `
        (Get-Item -LiteralPath $RuntimeJar).Length, $dexEntry.Length)
} finally {
    $archive.Dispose()
}

# ---------------------------------------------------------------- native helpers
Write-Step 'Building the native helpers'
$NativeSource = Join-Path $RepoRoot 'native\daemonize.c'
$CompilerFlags = @(
    '-O2', '-Wall', '-Wextra', '-Werror', '-fPIE', '-pie',
    '-fstack-protector-strong', '-D_FORTIFY_SOURCE=2',
    # Android 15+ devices with 16 KB memory pages refuse 4 KB-aligned executables.
    '-Wl,-z,max-page-size=16384', '-Wl,-z,common-page-size=16384'
)
foreach ($abi in $NativeTargets.Keys) {
    if ($NativeDir) {
        if (-not (Test-Path -LiteralPath $NativePrebuilt)) {
            New-Item -ItemType Directory -Force -Path $NativePrebuilt | Out-Null
        }
        $destination = Join-Path $NativePrebuilt "daemonize.$abi"
        $source = Join-Path $NativeDir "daemonize.$abi"
        if (-not (Test-Path -LiteralPath $source)) { Fail "prebuilt helper missing: $source" }
        Copy-Item -LiteralPath $source -Destination $destination -Force
    } else {
        $destination = Join-Path $NativeOut "daemonize.$abi"
        $compiler = Join-Path $NdkBinDir $NativeTargets[$abi]
        if (-not (Test-Path -LiteralPath $compiler)) { Fail "NDK compiler missing: $compiler" }
        & $compiler @CompilerFlags -o $destination $NativeSource
        if ($LASTEXITCODE -ne 0) { Fail "native build failed for $abi" }
    }
    $size = (Get-Item -LiteralPath $destination).Length
    if ($size -lt 1024) { Fail "native helper looks wrong: $destination ($size bytes)" }
    Write-Note ("daemonize.{0}: {1:N0} bytes" -f $abi, $size)
}

# ---------------------------------------------------------------- stage the module
Write-Step 'Staging the module payload'
Copy-Item -Path (Join-Path $ModuleDir '*') -Destination $StageDir -Recurse -Force
$StagedRuntime = Join-Path $StageDir 'files\runtime'
$StagedBin = Join-Path $StageDir 'files\bin'
New-Item -ItemType Directory -Force -Path $StagedRuntime | Out-Null
New-Item -ItemType Directory -Force -Path $StagedBin | Out-Null
Copy-Item -LiteralPath $RuntimeJar -Destination (Join-Path $StagedRuntime 'overlay.jar')
# Cache busting for the WebUI: assets/app.js?v=<module version>
$StagedIndex = Join-Path $StageDir 'webroot\index.html'
if (Test-Path $StagedIndex) {
    $index = Get-Content -Raw $StagedIndex
    $index = $index.Replace('@VERSION@', $Version)
    Set-Content -Path $StagedIndex -Value $index -NoNewline
}
Copy-Item -Path (Join-Path $(if ($NativeDir) { $NativePrebuilt } else { $NativeOut }) 'daemonize.*') -Destination $StagedBin
Write-Note "staged at $StageDir"

# ---------------------------------------------------------------- package
Write-Step 'Packaging the flashable ZIP'
$Python = $null
foreach ($name in @('python', 'python3')) {
    $command = Get-Command $name -ErrorAction SilentlyContinue
    if ($command) { $Python = $command.Source; break }
}
if (-not $Python) { Fail 'Python 3 is required to package the module (tools/package.py)' }

if (-not (Test-Path -LiteralPath $DistDir)) {
    New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
}
$ZipPath = Join-Path $DistDir "BootOverlay-$Version.zip"
& $Python (Join-Path $PSScriptRoot 'package.py') --stage $StageDir --out $ZipPath `
    --expect-version $Version
if ($LASTEXITCODE -ne 0) { Fail 'packaging failed' }

if (-not $KeepStage) {
    Remove-Item -LiteralPath $StageDir -Recurse -Force
}

Write-Host ''
Write-Host "BootOverlay $Version built successfully" -ForegroundColor Green
Write-Host "  zip     : $ZipPath"
Write-Host "  runtime : $RuntimeJar"
Write-Host "  helpers : $(if ($NativeDir) { $NativePrebuilt } else { $NativeOut })"
Write-Host '  flash it with KernelSU / Magisk / APatch, then reboot.'
