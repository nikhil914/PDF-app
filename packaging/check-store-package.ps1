# Signs a copy of the Store package with a throwaway certificate, installs it and opens PDFs, one passed
# to the app and one the way Explorer does it through the file association.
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

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

[ComImport, Guid("2e941141-7f97-4756-ba1d-9decde894a3d"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
interface IApplicationActivationManager {
    void ActivateApplication([MarshalAs(UnmanagedType.LPWStr)] string app, [MarshalAs(UnmanagedType.LPWStr)] string arguments, int options, out uint process);
    void ActivateForFile([MarshalAs(UnmanagedType.LPWStr)] string app, IntPtr files, [MarshalAs(UnmanagedType.LPWStr)] string verb, out uint process);
}

public static class Association {
    [DllImport("shell32", CharSet = CharSet.Unicode, PreserveSig = false)]
    static extern void SHCreateItemFromParsingName(string path, IntPtr context, [In] ref Guid type, out IntPtr item);
    [DllImport("shell32", PreserveSig = false)]
    static extern void SHCreateShellItemArrayFromShellItem(IntPtr item, [In] ref Guid type, out IntPtr items);

    public static void Open(string app, string file) {
        var itemType = new Guid("43826d1e-e718-42ee-bc55-a1e261c37bfe");
        var arrayType = new Guid("b63ea76d-1f85-456f-a19c-48159efa858b");
        SHCreateItemFromParsingName(file, IntPtr.Zero, ref itemType, out var item);
        SHCreateShellItemArrayFromShellItem(item, ref arrayType, out var items);
        var manager = (IApplicationActivationManager)Activator.CreateInstance(Type.GetTypeFromCLSID(new Guid("45ba127d-10a8-46ea-8ab7-56ea9078943c")));
        manager.ActivateForFile(app, items, null, out _);
    }
}
'@

function Wait-Title([string]$expected) {
    foreach ($attempt in 1..60) {
        if ((Get-Process 'PDF App' -ErrorAction SilentlyContinue).MainWindowTitle -contains $expected) { return }
        Start-Sleep 1
    }
    throw "No window named '$expected'. Found: $((Get-Process 'PDF App' -ErrorAction SilentlyContinue).MainWindowTitle)"
}

try {
    $app = "$($installed.PackageFamilyName)!App"
    foreach ($file in 'Store first', 'Store second') { Copy-Item "$root/core/pdf-engine/src/jvmTest/resources/sample.pdf" "$out\$file.pdf" }
    Start-Process "shell:AppsFolder\$app" -ArgumentList "`"$out\Store first.pdf`""
    Wait-Title 'Store first.pdf - PDF App'
    [Association]::Open($app, "$out\Store second.pdf")
    Wait-Title 'Store second.pdf - PDF App'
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
