$ErrorActionPreference = 'Stop'
$out = New-Item -ItemType Directory -Force "$PWD\build\check"
$package = (Get-ChildItem msix -Recurse -Filter *.msix | Select-Object -First 1).FullName
$certificate = New-SelfSignedCertificate -Type CodeSigningCert -Subject 'CN=PDF App Test' -CertStoreLocation Cert:\CurrentUser\My
Export-Certificate -Cert $certificate -FilePath "$out\check.cer" | Out-Null
Import-Certificate "$out\check.cer" -CertStoreLocation Cert:\LocalMachine\TrustedPeople | Out-Null
$signtool = Get-ChildItem "${env:ProgramFiles(x86)}/Windows Kits/10/bin/10.*/x64/signtool.exe" | Sort-Object FullName | Select-Object -Last 1
& $signtool.FullName sign /fd SHA256 /sha1 $certificate.Thumbprint $package
Import-Module Appx -UseWindowsPowerShell -WarningAction SilentlyContinue
Add-AppxPackage $package
$family = (Get-AppxPackage 'PdfApp.Test').PackageFamilyName
Copy-Item core/pdf-engine/src/jvmTest/resources/sample.pdf "$out\a.pdf"
Copy-Item "$out\a.pdf" "$out\b.pdf"
foreach ($f in 'a', 'b') {
    Start-Process "shell:AppsFolder\$family!App" -ArgumentList "`"$out\$f.pdf`""
    Start-Sleep 20
    Get-Process 'PDF App' | Format-Table Id, MainWindowTitle | Out-String
}
foreach ($d in "$env:APPDATA\PDF App", "$env:LOCALAPPDATA\Packages\$family\LocalCache\Roaming\PDF App") {
    "== $d"; Get-ChildItem $d -ErrorAction SilentlyContinue | Format-Table Name, Length | Out-String
}
Get-Process 'PDF App' | Stop-Process -Force
$java = "$env:JAVA_HOME\bin\java.exe"
powershell -NoProfile -Command "Invoke-CommandInDesktopPackage -PackageFamilyName '$family' -AppId App -Command '$java' -Args '$PWD\packaging\probe\Probe.java $out\probe.txt'"
foreach ($i in 1..40) { if ((Get-Content "$out\probe.txt" -ErrorAction SilentlyContinue) -contains 'done') { break }; Start-Sleep 1 }
Get-Content "$out\probe.txt"
