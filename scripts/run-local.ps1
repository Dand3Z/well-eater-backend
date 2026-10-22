#requires -Version 7.2
[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$envPath = Join-Path $projectRoot '.env.local'
if (-not (Test-Path -LiteralPath $envPath -PathType Leaf)) {
    throw 'Run ./scripts/setup-local.ps1 first.'
}

# Parse data rather than execute the env file as PowerShell code.
$values = @{}
$lineNumber = 0
foreach ($line in [System.IO.File]::ReadAllLines($envPath)) {
    $lineNumber++
    $trimmed = $line.Trim()
    if ($trimmed.Length -eq 0 -or $trimmed.StartsWith('#')) { continue }
    if ($trimmed -notmatch '^([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
        throw "Invalid env assignment at line $lineNumber. Expected NAME=value."
    }
    $name = $Matches[1]
    $value = $Matches[2].Trim()
    if ($value.StartsWith("'") -or $value.StartsWith('"')) {
        $quote = $value.Substring(0, 1)
        if ($value.Length -lt 2 -or -not $value.EndsWith($quote)) {
            throw "Unclosed quoted value at line $lineNumber."
        }
        $value = $value.Substring(1, $value.Length - 2)
    }
    $values[$name] = $value
}
$values['SPRING_PROFILES_ACTIVE'] = 'local'
$previous = @{}
try {
    foreach ($name in $values.Keys) {
        $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, $values[$name], 'Process')
    }
    Push-Location $projectRoot
    try {
        & (Join-Path $projectRoot 'mvnw.cmd') 'spring-boot:run'
        if ($LASTEXITCODE -ne 0) { throw "Backend exited with code $LASTEXITCODE." }
    } finally {
        Pop-Location
    }
} finally {
    foreach ($name in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process')
    }
}
