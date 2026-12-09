param(
    [Parameter(Mandatory = $true)]
    [string]$PrivacyPolicyUrl,
    [string]$SigningDirectory = "$env:USERPROFILE/.android/devicepulse-upload"
)

$ErrorActionPreference = 'Stop'
$policyUri = [Uri]$PrivacyPolicyUrl
if (!$policyUri.IsAbsoluteUri -or $policyUri.Scheme -ne 'https') {
    throw 'Supply the published HTTPS privacy policy URL.'
}
$credentials = Import-Clixml -LiteralPath "$SigningDirectory/upload-password.clixml"
$savedEnvironment = @{}
$names = @('KEYSTORE_PATH', 'STORE_PASSWORD', 'KEY_PASSWORD', 'KEY_ALIAS', 'PRIVACY_POLICY_URL')
foreach ($name in $names) { $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
try {
    $env:KEYSTORE_PATH = "$SigningDirectory/devicepulse-upload.p12"
    $env:STORE_PASSWORD = $credentials.GetNetworkCredential().Password
    $env:KEY_PASSWORD = $env:STORE_PASSWORD
    $env:KEY_ALIAS = $credentials.UserName
    $env:PRIVACY_POLICY_URL = $PrivacyPolicyUrl
    Push-Location (Split-Path $PSScriptRoot -Parent)
    try {
        & ./gradlew.bat :app:bundleRelease :app:assembleRelease --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Signed release build failed.' }
    } finally { Pop-Location }
} finally {
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process') }
    $credentials = $null
}
