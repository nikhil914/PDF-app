# Signs a copy of the Store package with a throwaway certificate, installs it and opens PDFs.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$out = New-Item -ItemType Directory -Force "$root/build/check"
$package = Get-ChildItem "$root/composeApp/build/compose/binaries/main/msix/*.msix" | Select-Object -First 1
$copy = "$out\check.msix"
Copy-Item $package.FullName $copy
$publisher = ([xml](Get-Content "$root/build/store/AppxManifest.xml")).Package.Identity.Publisher
$certificate = New-SelfSignedCertificate -Type CodeSigningCert -Subject $publisher -CertStoreLocation Cert:\CurrentUser\My
Export-Certificate -Cert $certificate -FilePath "$out\check.cer" | Out-Null
Import-Certificate "$out\check.cer" -CertStoreLocation Cert:\LocalMachine\TrustedPeople | Out-Null
$signtool = Get-ChildItem "${env:ProgramFiles(x86)}/Windows Kits/10/bin/10.*/x64/signtool.exe" | Sort-Object FullName | Select-Object -Last 1
& $signtool.FullName sign /fd SHA256 /sha1 $certificate.Thumbprint $copy
if ($LASTEXITCODE -ne 0) { throw 'signtool failed' }

Import-Module Appx -UseWindowsPowerShell -WarningAction SilentlyContinue
Add-AppxPackage $copy
$name = ([xml](Get-Content "$root/build/store/AppxManifest.xml")).Package.Identity.Name
$installed = Get-AppxPackage $name
"Installed $($installed.PackageFullName)"

function Wait-Title([string]$expected) {
    foreach ($attempt in 1..60) {
        if ((Get-Process 'PDF App' -ErrorAction SilentlyContinue).MainWindowTitle -contains $expected) { return }
        Start-Sleep 1
    }
    throw "No window named '$expected'. Found: $((Get-Process 'PDF App' -ErrorAction SilentlyContinue).MainWindowTitle)"
}

try {
    foreach ($file in 'Store first', 'Store second') {
        Copy-Item "$root/core/pdf-engine/src/jvmTest/resources/sample.pdf" "$out\$file.pdf"
        Start-Process "shell:AppsFolder\$($installed.PackageFamilyName)!App" -ArgumentList "`"$out\$file.pdf`""
        Wait-Title "$file.pdf - PDF App"
    }
    $windows = @(Get-Process 'PDF App' | Where-Object MainWindowTitle)
    if ($windows.Count -ne 1) { throw 'The second file opened its own window' }
    $windows[0].CloseMainWindow() | Out-Null
    foreach ($attempt in 1..20) { if (Get-Process 'PDF App' -ErrorAction SilentlyContinue) { Start-Sleep 1 } }
} finally {
    Get-Process 'PDF App' -ErrorAction SilentlyContinue | Stop-Process -Force
    Remove-AppxPackage $installed.PackageFullName
    Remove-Item $copy, "$out\check.cer"
}
'Installed the Store package and opened two files in one window.'
