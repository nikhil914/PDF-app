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
using System.ComponentModel;
using System.Runtime.InteropServices;

public static class Association {
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct Request {
        public int Size, Mask;
        public IntPtr Window;
        public string Verb, File, Parameters, Directory;
        public int Show;
        public IntPtr Instance, List;
        public string Class;
        public IntPtr Key;
        public int HotKey;
        public IntPtr Icon, Process;
    }

    [DllImport("shell32", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool ShellExecuteExW(ref Request request);

    const int ClassName = 1, NoErrorWindow = 0x400;

    public static void Open(string type, string file) {
        var request = new Request { Mask = ClassName | NoErrorWindow, Verb = "open", File = file, Class = type, Show = 1 };
        request.Size = Marshal.SizeOf(request);
        if (!ShellExecuteExW(ref request)) throw new Win32Exception();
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
    $classes = 'HKCU:\Software\Classes'
    $type = (Get-Item "$classes\.pdf\OpenWithProgids").Property | Where-Object {
        (Get-ItemProperty "$classes\$_\Application" -ErrorAction SilentlyContinue).AppUserModelID -eq $app
    }
    if (-not $type) { throw 'Windows does not offer the app for .pdf files' }
    [Association]::Open($type, "$out\Store second.pdf")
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
