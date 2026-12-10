# Builds Blocked Rooms with Maven (JDK 25, see pom.xml) and copies the jar into the test network:
# servers/brooms1/plugins (the game server) and servers/proxy/plugins (the Velocity part).
# Stop those servers first: Windows keeps loaded jars locked.
# Usage: powershell -File tools\deploy.ps1 [-SkipTests] [-NoCopy]
param([switch]$SkipTests, [switch]$NoCopy)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent

# Velocity 4's API is Java 25 bytecode: compile with JDK 25 (output stays Java 21)
$jdk = Get-ChildItem 'C:\Program Files\Eclipse Adoptium\jdk-25*' -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
if (-not $jdk) { throw 'JDK 25 not found in C:\Program Files\Eclipse Adoptium.' }
$env:JAVA_HOME = $jdk

# Maven from PATH, else the copy bundled with IntelliJ IDEA
$mvn = (Get-Command mvn -ErrorAction SilentlyContinue).Source
if (-not $mvn) {
    $mvn = Get-ChildItem 'C:\Program Files\JetBrains\*\plugins\maven\lib\maven3\bin\mvn.cmd' -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $mvn) { throw 'Maven not found: install it or IntelliJ IDEA.' }

$mavenArgs = @('-B', '-q', 'package')
if ($SkipTests) { $mavenArgs += '-DskipTests' }
Push-Location $root
try {
    & $mvn @mavenArgs
    if ($LASTEXITCODE -ne 0) { throw "Maven build failed (exit $LASTEXITCODE)." }
} finally {
    Pop-Location
}

$jar = Get-ChildItem "$root\target\BlockedRooms-*.jar" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
Write-Output "Built $($jar.Name)"
if ($NoCopy) { return }
foreach ($server in 'brooms1', 'proxy') {
    $plugins = "$root\servers\$server\plugins"
    if (Test-Path "$root\servers\$server") {
        New-Item -ItemType Directory -Force $plugins | Out-Null
        Copy-Item $jar.FullName "$plugins\BlockedRooms.jar" -Force
        Write-Output "Deployed to servers\$server\plugins\BlockedRooms.jar"
    }
}
