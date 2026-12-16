param(
    [string]$DatabasePath,
    [switch]$Build
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$backendDir = Join-Path $repoRoot "backend"
$jarPath = Join-Path $backendDir "target\salary-management-0.0.1-SNAPSHOT.jar"

if ($Build -or -not (Test-Path $jarPath)) {
    Push-Location $backendDir
    try {
        & .\mvnw.cmd -q -DskipTests package
        if ($LASTEXITCODE -ne 0) {
            exit $LASTEXITCODE
        }
    } finally {
        Pop-Location
    }
}

$previousDbPath = $env:ACME_DB_PATH
$hadPreviousDbPath = Test-Path Env:ACME_DB_PATH
try {
    if ($DatabasePath) {
        $env:ACME_DB_PATH = $DatabasePath
    }
    Push-Location $backendDir
    try {
        & java -jar $jarPath --spring.profiles.active=demo,seed --spring.main.web-application-type=none
        exit $LASTEXITCODE
    } finally {
        Pop-Location
    }
} finally {
    if ($hadPreviousDbPath) {
        $env:ACME_DB_PATH = $previousDbPath
    } else {
        Remove-Item Env:ACME_DB_PATH -ErrorAction SilentlyContinue
    }
}
