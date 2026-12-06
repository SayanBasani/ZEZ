<#
.SYNOPSIS
    Securely verifies D:\AndroidSigning\zez-production.p12 and writes gitignored
    keystore.properties files for QuackyAndroid and Zez without echoing or
    exposing passwords in command-line arguments or logs.
#>
[CmdletBinding()]
param(
    [string]$KeystorePath = "D:\AndroidSigning\zez-production.p12",
    [string]$Alias = "zez-release",
    [switch]$GuiPrompt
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

function Show-MaskedKeystoreDialog([string]$KsPath, [string]$KeyAlias) {
    Add-Type -AssemblyName System.Windows.Forms
    Add-Type -AssemblyName System.Drawing

    $form = New-Object System.Windows.Forms.Form
    $form.Text = "Android Release Keystore Verification"
    $form.Size = New-Object System.Drawing.Size(460, 230)
    $form.StartPosition = "CenterScreen"
    $form.FormBorderStyle = "FixedDialog"
    $form.MaximizeBox = $false
    $form.MinimizeBox = $false
    $form.TopMost = $true

    $lblInfo = New-Object System.Windows.Forms.Label
    $lblInfo.Location = New-Object System.Drawing.Point(16, 14)
    $lblInfo.Size = New-Object System.Drawing.Size(415, 36)
    $lblInfo.Text = "Enter credentials for:`n$KsPath (alias: $KeyAlias)"
    $form.Controls.Add($lblInfo)

    $lblStore = New-Object System.Windows.Forms.Label
    $lblStore.Location = New-Object System.Drawing.Point(16, 62)
    $lblStore.Size = New-Object System.Drawing.Size(130, 22)
    $lblStore.Text = "Keystore password:"
    $form.Controls.Add($lblStore)

    $txtStore = New-Object System.Windows.Forms.TextBox
    $txtStore.Location = New-Object System.Drawing.Point(155, 60)
    $txtStore.Size = New-Object System.Drawing.Size(270, 22)
    $txtStore.UseSystemPasswordChar = $true
    $form.Controls.Add($txtStore)

    $lblKey = New-Object System.Windows.Forms.Label
    $lblKey.Location = New-Object System.Drawing.Point(16, 98)
    $lblKey.Size = New-Object System.Drawing.Size(130, 32)
    $lblKey.Text = "Key password:`n(blank = same)"
    $form.Controls.Add($lblKey)

    $txtKey = New-Object System.Windows.Forms.TextBox
    $txtKey.Location = New-Object System.Drawing.Point(155, 98)
    $txtKey.Size = New-Object System.Drawing.Size(270, 22)
    $txtKey.UseSystemPasswordChar = $true
    $form.Controls.Add($txtKey)

    $btnOk = New-Object System.Windows.Forms.Button
    $btnOk.Location = New-Object System.Drawing.Point(255, 145)
    $btnOk.Size = New-Object System.Drawing.Size(80, 28)
    $btnOk.Text = "Verify"
    $btnOk.DialogResult = [System.Windows.Forms.DialogResult]::OK
    $form.AcceptButton = $btnOk
    $form.Controls.Add($btnOk)

    $btnCancel = New-Object System.Windows.Forms.Button
    $btnCancel.Location = New-Object System.Drawing.Point(345, 145)
    $btnCancel.Size = New-Object System.Drawing.Size(80, 28)
    $btnCancel.Text = "Cancel"
    $btnCancel.DialogResult = [System.Windows.Forms.DialogResult]::Cancel
    $form.CancelButton = $btnCancel
    $form.Controls.Add($btnCancel)

    $form.Add_Shown({ $form.Activate(); $txtStore.Focus() })
    $result = $form.ShowDialog()
    if ($result -ne [System.Windows.Forms.DialogResult]::OK) {
        $form.Dispose()
        throw "Keystore verification cancelled by user."
    }
    $s1 = $txtStore.Text
    $s2 = $txtKey.Text
    $txtStore.Text = ""
    $txtKey.Text = ""
    $form.Dispose()
    return @($s1, $s2)
}

$storePlain = ""
$keyPlain = ""

try {
    if ($GuiPrompt) {
        $pair = Show-MaskedKeystoreDialog -KsPath $KeystorePath -KeyAlias $Alias
        $storePlain = $pair[0]
        $keyPlain = $pair[1]
    } else {
        $storeSecure = Read-Host -Prompt "Enter PKCS12 keystore password for $KeystorePath" -AsSecureString
        $keySecure = Read-Host -Prompt "Enter key password for alias '$Alias' (press Enter if same as keystore password)" -AsSecureString
        $storePlain = ConvertFrom-SecureToPlain $storeSecure
        $keyPlain = ConvertFrom-SecureToPlain $keySecure
    }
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
