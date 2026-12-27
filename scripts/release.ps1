# TideTV, 2026-12-27. Use the current Windows user's local signing key.
$ErrorActionPreference = 'Stop'
$signing = Join-Path $env:USERPROFILE '.android\TideTV'
$key = Join-Path $signing 'tide-release.p12'
$secretFile = Join-Path $signing 'password.dpapi'
if (!(Test-Path -LiteralPath $key) -or !(Test-Path -LiteralPath $secretFile)) {
    throw 'Missing TideTV local signing key. Use the standard Gradle signing options in README.md.'
}

Push-Location (Join-Path $PSScriptRoot '..')
try {
    $secure = Get-Content -LiteralPath $secretFile | ConvertTo-SecureString
    $env:TIDE_STORE_PASSWORD = [System.Net.NetworkCredential]::new('', $secure).Password
    $env:TIDE_KEY_PASSWORD = $env:TIDE_STORE_PASSWORD
    $env:TIDE_STORE_FILE = $key
    $env:TIDE_KEY_ALIAS = 'tidetv'
    & .\gradlew.bat :app:testDebugUnitTest :app:assembleRelease @args
    if ($LASTEXITCODE) { throw 'Release build failed' }
} finally {
    Remove-Item Env:TIDE_STORE_PASSWORD,Env:TIDE_KEY_PASSWORD,Env:TIDE_STORE_FILE,Env:TIDE_KEY_ALIAS -ErrorAction SilentlyContinue
    Pop-Location
}
