<#
.SYNOPSIS
    Builds a single self-contained Spring Boot JAR that embeds the Vite frontend.

.DESCRIPTION
    1. Runs npm ci + npm run build under ./frontend, producing ./frontend/dist.
       Skip with -SkipFrontend (the script then verifies that ./frontend/dist
       already exists so the JAR still contains a fresh UI).
    2. Runs mvn clean package from the repo root -DskipTests by default;
       pom.xml <resources> merges ./frontend/dist into classpath/static
       (excludes src/main/resources/static dev fallbacks so Vite output wins).
    3. Emits the resulting JAR under ./target/medevidence-<version>.jar.

    The script never writes into ./frontend/src or ./src/main/resources.
    Existing Maven incremental build cache is cleared by 'clean' on purpose
    so the embedded frontend/static resources cannot be stale.

.NOTES
    Preconditions: Node 20+, JDK 21+, Maven 3.9+ on PATH.
    Single-user private deployment - no auth is exposed intentionally.
#>
param(
    [switch]$SkipFrontend,
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
Push-Location $repoRoot
try {
    Write-Host "==> Repository root: $repoRoot" -ForegroundColor Cyan

    if (-not $SkipFrontend) {
        Write-Host '==> [1/2] Frontend npm ci + build' -ForegroundColor Cyan
        Push-Location (Join-Path $repoRoot 'frontend')
        try {
            $lock = Join-Path (Get-Location) 'package-lock.json'
            if (-not (Test-Path $lock)) {
                Write-Warning 'package-lock.json missing - falling back to npm install (no lock guarantee).'
                npm install --no-audit --no-fund --prefer-offline
                if ($LASTEXITCODE -ne 0) { throw "npm install fallback failed ($LASTEXITCODE)" }
            } else {
                Write-Host '    npm ci' -ForegroundColor DarkGray
                npm ci --no-audit --no-fund
                if ($LASTEXITCODE -ne 0) {
                    # Windows EPERM -4048 / ENOENT can happen when native .node
                    # binaries under node_modules are locked by an editor or AV.
                    Write-Warning "npm ci failed ($LASTEXITCODE); falling back to npm install."
                    npm install --no-audit --no-fund --prefer-offline
                    if ($LASTEXITCODE -ne 0) { throw "npm ci and npm install both failed." }
                }
            }
            Write-Host '    npm run build' -ForegroundColor DarkGray
            npm run build
            if ($LASTEXITCODE -ne 0) { throw "npm run build failed ($LASTEXITCODE)" }
        }
        finally { Pop-Location }
    } else {
        Write-Host '==> [1/2] Skipped frontend (-SkipFrontend)' -ForegroundColor Yellow
    }

    # Always verify dist exists so the produced JAR actually embeds UI.
    $distIndex = Join-Path $repoRoot 'frontend/dist/index.html'
    if (-not (Test-Path $distIndex)) {
        throw 'frontend/dist/index.html not found. Build the frontend first or omit -SkipFrontend.'
    }

    Write-Host '==> [2/2] Maven clean package' -ForegroundColor Cyan

    # Best-effort pre-clean from PowerShell. Windows often keeps a handle on
    # target/*.jar (Explorer preview, a Java process, AV) that Maven's
    # clean-plugin cannot clear. Retry with backoff before handing off.
    $targetDir = Join-Path $repoRoot 'target'
    if (Test-Path $targetDir) {
        foreach ($jarFile in (Get-ChildItem -Path $targetDir -Filter '*.jar')) {
            $tries = 0
            while ($tries -lt 5) {
                try {
                    Remove-Item $jarFile.FullName -Force -ErrorAction Stop
                    break
                }
                catch {
                    $tries++
                    if ($tries -eq 5) {
                        Write-Warning "Could not remove $($jarFile.Name) (locked). Continuing - Maven may fail repackage."
                    } else {
                        Start-Sleep -Milliseconds (300 * $tries)
                    }
                }
            }
        }
    }

    $mvnArgs = @('clean', 'package')
    if ($SkipTests) { $mvnArgs += '-DskipTests' }
    & mvn @mvnArgs
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "mvn clean package failed ($LASTEXITCODE); retrying without clean."
        $mvnArgs = @('package')
        if ($SkipTests) { $mvnArgs += '-DskipTests' }
        & mvn @mvnArgs
        if ($LASTEXITCODE -ne 0) { throw "mvn package failed after clean fallback ($LASTEXITCODE)" }
    }

    $jar = Get-ChildItem -Path (Join-Path $repoRoot 'target') -Filter 'medevidence-*.jar' |
        Where-Object { $_.Name -notlike '*-sources*' -and $_.Name -notlike '*-original*' } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1

    if (-not $jar) { throw 'No executable JAR produced under ./target.' }
    Write-Host "==> OK: $($jar.FullName)" -ForegroundColor Green
    Write-Host '    Run with: java -jar <path-to-jar>' -ForegroundColor DarkGray
}
finally {
    Pop-Location
}