#requires -Version 7.2
[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$envPath = Join-Path $projectRoot '.env.local'
if (Test-Path -LiteralPath $envPath) {
    Write-Host '.env.local already exists; left unchanged.'
    return
}

# .NET exports DER formats expected by JwtService; no OpenSSL required.
$key = [System.Security.Cryptography.ECDsa]::Create(
    [System.Security.Cryptography.ECCurve]::NamedCurves.nistP256)
try {
    $privateKey = [Convert]::ToBase64String($key.ExportPkcs8PrivateKey())
    $publicKey = [Convert]::ToBase64String($key.ExportSubjectPublicKeyInfo())
    $template = [System.IO.File]::ReadAllText((Join-Path $projectRoot '.env.example'))
    $content = $template.TrimEnd() + "`n`nWELL_EATER_JWT_PRIVATE_KEY=$privateKey`nWELL_EATER_JWT_PUBLIC_KEY=$publicKey`n"
    # CreateNew also prevents overwriting a file created concurrently.
    $stream = [System.IO.File]::Open($envPath, [System.IO.FileMode]::CreateNew,
        [System.IO.FileAccess]::Write, [System.IO.FileShare]::None)
    try {
        $bytes = [System.Text.UTF8Encoding]::new($false).GetBytes($content)
        $stream.Write($bytes, 0, $bytes.Length)
    } finally {
        $stream.Dispose()
    }
} finally {
    $key.Dispose()
}
Write-Host 'Created .env.local with a local EC key pair. Do not commit it.'
