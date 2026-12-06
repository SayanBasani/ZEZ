<#
.SYNOPSIS
    Securely verifies D:\AndroidSigning\zez-production.p12 and writes gitignored
    keystore.properties files for QuackyAndroid and Zez without echoing or
    exposing passwords in command-line arguments or logs.
#>
[CmdletBinding()]
param(
    [string]$KeystorePath = "D:\AndroidSigning\zez-production.p12",
    [string]$Alias = "zez-release"
)

$ErrorActionPreference = "Stop"

if (-not (Test-Path -LiteralPath $KeystorePath)) {
    throw "Keystore not found at '$KeystorePath'. Stopping without modifying configuration."
}

function ConvertFrom-SecureToPlain([System.Security.SecureString]$Secure) {
    $bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
    try {
        return [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
    } finally {
        [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}

$storeSecure = Read-Host -Prompt "Enter PKCS12 keystore password for $KeystorePath" -AsSecureString
$keySecure = Read-Host -Prompt "Enter key password for alias '$Alias' (press Enter if same as keystore password)" -AsSecureString

$storePlain = ""
$keyPlain = ""

try {
    $storePlain = ConvertFrom-SecureToPlain $storeSecure
    $keyPlain = ConvertFrom-SecureToPlain $keySecure
    if ([string]::IsNullOrEmpty($keyPlain)) {
        $keyPlain = $storePlain
    }
    if ([string]::IsNullOrEmpty($storePlain)) {
        throw "Keystore password cannot be empty."
    }

    $env:ZEZ_TEMP_STOREPASS = $storePlain
    Write-Host "`nVerifying keystore alias '$Alias' (public certificate metadata only)..." -ForegroundColor Cyan
    $certOut = & keytool -list -v -keystore $KeystorePath -storetype PKCS12 -alias $Alias -storepass:env ZEZ_TEMP_STOREPASS 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to open keystore or find alias '$Alias'. Check the password and alias."
    }

    $certOut | Select-String -Pattern "Alias name:|Owner:|Issuer:|Valid from:|SHA256:|Signature algorithm name:"

    $repoRoot = Split-Path -Parent $PSScriptRoot
    $escapedPath = $KeystorePath.Replace("\", "\\")
    $propsContent = @(
        "# Local release signing configuration (gitignored - NEVER commit)"
        "storeFile=$escapedPath"
        "storeType=PKCS12"
        "storePassword=$storePlain"
        "keyAlias=$Alias"
        "keyPassword=$keyPlain"
    ) -join "`n"

    foreach ($appDir in @("QuackyAndroid", "Zez")) {
        $target = Join-Path (Join-Path $repoRoot $appDir) "keystore.properties"
        [System.IO.File]::WriteAllText($target, $propsContent + "`n", (New-Object System.Text.UTF8Encoding($false)))
        Write-Host "Wrote gitignored signing config: $target" -ForegroundColor Green
    }

    Write-Host "`nLocal signing configured. You can now run:" -ForegroundColor Green
    Write-Host "  cd `"$repoRoot\QuackyAndroid`"; .\gradlew.bat assembleRelease --no-daemon"
    Write-Host "  cd `"$repoRoot\Zez`"; .\gradlew.bat assembleRelease --no-daemon"
} finally {
    Remove-Item Env:ZEZ_TEMP_STOREPASS -ErrorAction SilentlyContinue
    $storePlain = $null
    $keyPlain = $null
    [System.GC]::Collect()
}
