<#
  Windows implementation of the project scripts (Windows PowerShell 5.1 or PowerShell 7).

  Use it through the .cmd files next to it, which work from a double-click, cmd or PowerShell
  and need no change to the PowerShell execution policy:

    scripts\setup.cmd        one-time setup: JDK 17, Maven, JADE and the build, all inside .tools\
    scripts\run.cmd          start the system (runs setup and the build first when needed)
    scripts\demo.cmd         the guided demonstration (A2 section 12.5)
    scripts\test.cmd         the automated tests
    scripts\doctor.cmd       check the installation (changes nothing)
    scripts\replay.cmd DIR   replay a run's log
    scripts\experiments.cmd  the experiment matrix

  Or directly:  powershell -ExecutionPolicy Bypass -File scripts\snowplow.ps1 <command> [options]

  Every download is verified against its published SHA checksum (JDK, Maven) or comes over
  HTTPS from the official JADE repository. Nothing is installed outside the codebase folder.
#>

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'   # Invoke-WebRequest is very slow with a progress bar
$PSNativeCommandUseErrorActionPreference = $false   # PowerShell 7.3+: exit codes are checked explicitly
try { [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12 } catch { }
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }

$Root = Split-Path -Parent $PSScriptRoot
$Tools = Join-Path $Root '.tools'
Set-Location -LiteralPath $Root

$JdkFeature = 17
$MavenVersion = '3.9.16'
$JadeTilabVersion = '4.6.0'
$JadeGitlab = 'https://gitlab.com/jade-project/jade'
$JadeCommit = '165fec32'            # tag 2026.02 (pom-based build of 4.5.3)
$MainClass = 'ca.ucalgary.seng696.snowplow.bootstrap.Main'

$Command = 'run'
$Rest = @()
if ($args.Count -gt 0) { $Command = [string]$args[0] }
if ($args.Count -gt 1) { $Rest = @($args[1..($args.Count - 1)]) }

# ------------------------------------------------------------------ helpers

function Say([string]$Message) { Write-Host ''; Write-Host "==> $Message" -ForegroundColor Cyan }

function Fail([string]$Message) {
    Write-Host ''
    Write-Host "ERROR: $Message" -ForegroundColor Red
    Write-Host 'See GET_STARTED.md, section "Troubleshooting".'
    exit 1
}

function Use-LocalTools {
    $jdk = Join-Path $Tools 'jdk'
    if (Test-Path (Join-Path $jdk 'bin\java.exe')) {
        $env:JAVA_HOME = $jdk
        $env:Path = (Join-Path $jdk 'bin') + ';' + $env:Path
    }
    $mvn = Join-Path $Tools 'maven\bin'
    if (Test-Path (Join-Path $mvn 'mvn.cmd')) {
        $env:Path = $mvn + ';' + $env:Path
    }
}

function Get-JavaMajor([string]$Java = 'java') {
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'   # java -version writes to stderr
    try {
        $text = (& $Java -version 2>&1 | ForEach-Object { "$_" }) -join "`n"
    } catch {
        return 0
    } finally {
        $ErrorActionPreference = $old
    }
    if ($text -match 'version "(\d+)(?:\.(\d+))?') {
        $major = [int]$Matches[1]
        if ($major -eq 1 -and $Matches[2]) { $major = [int]$Matches[2] }
        return $major
    }
    return 0
}

function Test-Command([string]$Name) { return [bool](Get-Command $Name -ErrorAction SilentlyContinue) }

function Get-Download([string]$Url, [string]$OutFile) {
    $curl = Join-Path $env:SystemRoot 'System32\curl.exe'
    if (Test-Path $curl) {
        & $curl -fSL --retry 3 --retry-delay 2 --connect-timeout 30 -o $OutFile $Url
        if ($LASTEXITCODE -ne 0) { throw "download failed: $Url" }
    } else {
        Invoke-WebRequest -Uri $Url -OutFile $OutFile -UseBasicParsing
    }
}

# Downloads a small text file (JSON, checksum) and returns its content as a string.
function Get-Text([string]$Url) {
    $tmp = Join-Path $Tools 'download.txt'
    Get-Download $Url $tmp
    $text = [IO.File]::ReadAllText($tmp)
    Remove-Item -Force $tmp
    return $text
}

function Assert-Hash([string]$File, [string]$Algorithm, [string]$Expected) {
    $got = (Get-FileHash -Algorithm $Algorithm -LiteralPath $File).Hash.ToLowerInvariant()
    if ($got -ne $Expected.Trim().ToLowerInvariant()) {
        Remove-Item -Force -LiteralPath $File
        throw "checksum mismatch for $File (download corrupted or tampered with)"
    }
    Write-Host "    checksum OK ($Algorithm)"
}

# Extracts a .zip into $Dest, dropping the archive's single top-level folder.
function Expand-Tool([string]$Zip, [string]$Dest) {
    $tmp = "$Dest.unpack"
    if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
    New-Item -ItemType Directory -Path $tmp | Out-Null
    $tar = Join-Path $env:SystemRoot 'System32\tar.exe'   # bsdtar, Windows 10 1803+; much faster
    $done = $false
    if (Test-Path $tar) {
        & $tar -xf $Zip -C $tmp
        $done = ($LASTEXITCODE -eq 0)
    }
    if (-not $done) {
        Remove-Item -Recurse -Force $tmp; New-Item -ItemType Directory -Path $tmp | Out-Null
        Expand-Archive -LiteralPath $Zip -DestinationPath $tmp -Force
    }
    $inner = @(Get-ChildItem -LiteralPath $tmp)
    if (Test-Path $Dest) { Remove-Item -Recurse -Force $Dest }
    if ($inner.Count -eq 1 -and $inner[0].PSIsContainer) {
        Move-Item -LiteralPath $inner[0].FullName -Destination $Dest
        Remove-Item -Recurse -Force $tmp
    } else {
        Move-Item -LiteralPath $tmp -Destination $Dest
    }
}

# Runs Maven with its output on the console; returns $true on success.
function Invoke-Maven {
    & mvn @args | Out-Host
    return ($LASTEXITCODE -eq 0)
}

# ------------------------------------------------------------------ setup

function Install-Jdk {
    $local = Join-Path $Tools 'jdk\bin\java.exe'
    if ((Test-Path $local) -and (Get-JavaMajor $local) -ge $JdkFeature) { Say "JDK: using $Tools\jdk"; return }
    if ((Test-Command 'java') -and (Get-JavaMajor 'java') -ge $JdkFeature) {
        Say "JDK: using system java ($((Get-Command java).Source))"; return
    }
    Say "JDK: downloading Eclipse Temurin $JdkFeature (about 190 MB)"
    $arch = 'x64'
    if ($env:PROCESSOR_ARCHITECTURE -eq 'ARM64' -or $env:PROCESSOR_ARCHITEW6432 -eq 'ARM64') { $arch = 'aarch64' }
    $api = "https://api.adoptium.net/v3/assets/latest/$JdkFeature/hotspot?architecture=$arch&image_type=jdk&os=windows&vendor=eclipse"
    $meta = Get-Text $api | ConvertFrom-Json
    $package = @($meta)[0].binary.package
    $zip = Join-Path $Tools 'jdk.zip'
    Get-Download $package.link $zip
    Assert-Hash $zip 'SHA256' $package.checksum
    Expand-Tool $zip (Join-Path $Tools 'jdk')
    Remove-Item -Force $zip
}

function Install-Maven {
    if (Test-Path (Join-Path $Tools 'maven\bin\mvn.cmd')) { Say "Maven: using $Tools\maven"; return }
    Say "Maven: downloading $MavenVersion (about 9 MB)"
    $file = "apache-maven-$MavenVersion-bin.zip"
    $zip = Join-Path $Tools 'maven.zip'
    $ok = $false
    foreach ($base in @("https://dlcdn.apache.org/maven/maven-3/$MavenVersion/binaries",
                        "https://archive.apache.org/dist/maven/maven-3/$MavenVersion/binaries")) {
        try {
            Get-Download "$base/$file" $zip
            $sum = (Get-Text "$base/$file.sha512").Trim().Split(' ')[0]
            Assert-Hash $zip 'SHA512' $sum
            $ok = $true
            break
        } catch {
            Write-Host "    $base unavailable: $($_.Exception.Message)"
        }
    }
    if (-not $ok) { throw "could not download Maven $MavenVersion from the Apache mirrors" }
    Expand-Tool $zip (Join-Path $Tools 'maven')
    Remove-Item -Force $zip
}

function Install-Jade {
    $jar = Join-Path $Root 'lib\jade.jar'
    $versionFile = Join-Path $Root 'lib\JADE_VERSION'
    if (Test-Path $jar) { Say "JADE: lib\jade.jar already present"; return }
    Say 'JADE: trying the official tilab repository'
    $part = "$jar.part"
    try {
        Invoke-WebRequest -Uri "https://jade.tilab.com/maven/com/tilab/jade/jade/$JadeTilabVersion/jade-$JadeTilabVersion.jar" `
            -OutFile $part -UseBasicParsing -TimeoutSec 60
        if ((Get-Item $part).Length -gt 1000000) {
            Move-Item -Force $part $jar
            Set-Content -Path $versionFile -Value "$JadeTilabVersion (jade.tilab.com)"
            return
        }
    } catch { }
    if (Test-Path $part) { Remove-Item -Force $part }

    Say "JADE: tilab unreachable; building from the official source ($JadeGitlab @ $JadeCommit)"
    $src = Join-Path $Tools 'jade-src'
    if (-not (Test-Path (Join-Path $src 'pom.xml'))) {
        if (Test-Path $src) { Remove-Item -Recurse -Force $src }
        $zip = Join-Path $Tools 'jade-src.zip'
        try {
            Get-Download "$JadeGitlab/-/archive/$JadeCommit/jade-$JadeCommit.zip" $zip
            Expand-Tool $zip $src
            Remove-Item -Force $zip
        } catch {
            if (-not (Test-Command 'git')) {
                throw 'cannot download the JADE source. Download jade.jar (4.x) from https://jade.tilab.com and copy it to lib\jade.jar'
            }
            & git clone --quiet "$JadeGitlab.git" $src
            & git -C $src checkout --quiet $JadeCommit
            if ($LASTEXITCODE -ne 0) { throw 'git could not fetch the JADE source' }
        }
    }
    Write-Host '    compiling JADE (about a minute)'
    # every -D argument is quoted: PowerShell would otherwise split it at the dots
    $ok = Invoke-Maven -q -f (Join-Path $src 'pom.xml') '-DskipTests' '-Dmaven.javadoc.skip=true' `
        '-Dmaven.source.skip=true' '-Dmaven.compiler.source=8' '-Dmaven.compiler.target=8' package
    if (-not $ok) { throw 'the JADE build failed' }
    $built = Get-ChildItem (Join-Path $src 'target') -Filter 'jade-*.jar' |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1
    if (-not $built) { throw 'the JADE build produced no jar' }
    Copy-Item $built.FullName $jar
    $ver = $built.BaseName -replace '^jade-', ''
    Set-Content -Path $versionFile -Value "$ver (built from gitlab.com/jade-project/jade @ $JadeCommit)"
}

function Invoke-Setup {
    New-Item -ItemType Directory -Force -Path $Tools, (Join-Path $Root 'lib') | Out-Null
    $step = 'installing the JDK'
    try {
        Install-Jdk
        Use-LocalTools
        Write-Host "    Java $(Get-JavaMajor 'java')"
        $step = 'installing Maven'
        Install-Maven
        Use-LocalTools
        $step = 'installing JADE'
        Install-Jade
        Write-Host "    JADE $(Get-Content (Join-Path $Root 'lib\JADE_VERSION') -ErrorAction SilentlyContinue)"
        $step = 'building the project'
        Say 'Building the project (the first build downloads the libraries, about 40 MB)'
        if (-not (Invoke-Maven -q '-DskipTests' package)) { throw 'the build failed (Maven output above)' }
        Set-Content -Path (Join-Path $Root 'target\.build-stamp') -Value ''
    } catch {
        Write-Host ''
        Write-Host "Setup stopped while $step`: $($_.Exception.Message)" -ForegroundColor Red
        Write-Host 'Fix the problem above and run scripts\setup.cmd again: finished steps are skipped.'
        Write-Host 'See GET_STARTED.md, section "Troubleshooting".'
        exit 1
    }
    Say 'Setup complete.'
    Write-Host '    Start the system:        scripts\run.cmd'
    Write-Host '    Guided demonstration:    scripts\demo.cmd'
    Write-Host '    Check the installation:  scripts\doctor.cmd'
    Write-Host '    Run the tests:           scripts\test.cmd'
}

# ------------------------------------------------------------------ run

function Confirm-Setup {
    Use-LocalTools
    $ready = (Test-Path (Join-Path $Root 'lib\jade.jar')) -and (Test-Command 'mvn') -and ((Get-JavaMajor 'java') -ge $JdkFeature)
    if (-not $ready) {
        Write-Host 'First run: installing JDK 17, Maven and JADE into .tools\ (scripts\setup.cmd)...'
        Invoke-Setup
        Use-LocalTools
    }
}

function Confirm-Built {
    $stamp = Join-Path $Root 'target\.build-stamp'
    $need = -not (Test-Path $stamp) -or -not (Test-Path (Join-Path $Root 'target\lib'))
    if (-not $need) {
        $since = (Get-Item $stamp).LastWriteTimeUtc
        $newer = Get-ChildItem -Recurse -File (Join-Path $Root 'src') | Where-Object { $_.LastWriteTimeUtc -gt $since } |
            Select-Object -First 1
        $need = [bool]$newer -or ((Get-Item (Join-Path $Root 'pom.xml')).LastWriteTimeUtc -gt $since)
    }
    if ($need) {
        Write-Host 'Building (Maven)...'
        & cmd.exe /c 'mvn -q -o -DskipTests package >nul 2>&1'
        if ($LASTEXITCODE -ne 0) {
            if (-not (Invoke-Maven -q '-DskipTests' package)) { Fail 'the build failed (Maven output above)' }
        }
        Set-Content -Path $stamp -Value ''
    }
}

function Start-Java([string]$Main, [object[]]$AppArgs) {
    Confirm-Setup
    Confirm-Built
    $cp = 'target\classes;target\lib\*;lib\jade.jar'
    & java '-Dfile.encoding=UTF-8' '-Dsun.stdout.encoding=UTF-8' '-Dsun.stderr.encoding=UTF-8' -cp $cp $Main @AppArgs
    exit $LASTEXITCODE
}

function Invoke-Doctor {
    Use-LocalTools
    $script:fails = 0
    function Ok([string]$m) { Write-Host "  [ ok ]  $m" -ForegroundColor Green }
    function Warn([string]$m) { Write-Host "  [warn]  $m" -ForegroundColor Yellow }
    function Bad([string]$m) { Write-Host "  [FAIL]  $m" -ForegroundColor Red; $script:fails++ }

    Write-Host "Snow Plowing MAS: installation check ($Root)"
    Write-Host "  system: Windows $([Environment]::OSVersion.Version) $env:PROCESSOR_ARCHITECTURE, PowerShell $($PSVersionTable.PSVersion)"
    if (Test-Command 'java') {
        $major = Get-JavaMajor 'java'
        if ($major -ge $JdkFeature) { Ok "Java $major ($((Get-Command java).Source))" }
        else { Bad "Java $major is too old (17 or newer needed): run scripts\setup.cmd" }
    } else { Bad 'Java not found: run scripts\setup.cmd (installs JDK 17 into .tools\)' }
    if (Test-Command 'mvn') { Ok 'Maven found' } else { Bad 'Maven not found: run scripts\setup.cmd' }
    if (Test-Path 'lib\jade.jar') { Ok "JADE $(Get-Content 'lib\JADE_VERSION' -ErrorAction SilentlyContinue)" }
    else { Bad 'lib\jade.jar missing: run scripts\setup.cmd' }
    if ((Test-Path 'target\classes') -and (Test-Path 'target\lib')) { Ok 'project built (run.cmd rebuilds after changes)' }
    else { Warn 'not built yet: scripts\run.cmd (or setup.cmd) builds it' }
    $before = $script:fails
    foreach ($f in @('config\run.properties', 'data\calgary\beltline-district.json', 'data\calgary\storm-6h.json',
                     'data\sample\fleet-6.json')) {
        if (-not (Test-Path $f)) { Bad "missing input file $f (incomplete checkout?)" }
    }
    if ($script:fails -eq $before) { Ok 'configuration and sample inputs present' }
    try {
        New-Item -ItemType Directory -Force -Path 'output' | Out-Null
        $probe = Join-Path 'output' '.write-test'
        Set-Content -Path $probe -Value '' ; Remove-Item $probe
        Ok 'output\ is writable'
    } catch { Bad 'cannot write to output\: check the folder permissions (OneDrive or a read-only folder?)' }
    try {
        $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 1099)
        $listener.Start(); $listener.Stop()
        Ok 'JADE port 1099 is free'
    } catch { Warn 'port 1099 is in use (another run still open?): close it or start with --port 1199' }
    if ($Root.Length -gt 180) { Warn "the folder path is long ($($Root.Length) characters): move the project closer to C:\ if the build fails" }
    Write-Host ''
    if ($script:fails -eq 0) { Write-Host 'Everything needed is in place. Start with: scripts\run.cmd' }
    else { Write-Host "$($script:fails) problem(s) found. See GET_STARTED.md, section ""Troubleshooting""."; exit 1 }
}

# ------------------------------------------------------------------ dispatch

switch ($Command.ToLowerInvariant()) {
    'setup'       { Invoke-Setup; exit 0 }
    'run'         { Start-Java $MainClass $Rest }
    'demo'        {
        $demo = @('--no-dialog', '--network', 'data/calgary/beltline-district.json', '--scenario',
                  'data/calgary/storm-6h.json', '--fleet', 'data/sample/fleet-6.json', '--sniffer',
                  '--inspect', 'orchestrator') + $Rest
        Start-Java $MainClass $demo
    }
    'replay'      { Start-Java 'ca.ucalgary.seng696.snowplow.io.LogReplay' $Rest }
    'experiments' { Start-Java 'ca.ucalgary.seng696.snowplow.simulation.ExperimentRunner' $Rest }
    'test'        {
        Confirm-Setup
        if (-not (Invoke-Maven -o test @Rest)) {
            Write-Host 'Retrying with downloads allowed, in case a test library is missing from .tools\m2...'
            if (-not (Invoke-Maven test @Rest)) { exit 1 }
        }
        exit 0
    }
    'doctor'      { Invoke-Doctor; exit 0 }
    default       {
        Write-Host "Unknown command '$Command'. Commands: setup, run, demo, test, doctor, replay, experiments."
        exit 2
    }
}
