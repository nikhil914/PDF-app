# Packs the built app as an MSIX for the Microsoft Store, which signs it. The identity values come from
# Partner Center, see docs/microsoft-store.md. Without them the package is only good for testing.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$app = "$root/composeApp/build/compose/binaries/main/app/PDF App"
$out = New-Item -ItemType Directory -Force "$root/composeApp/build/compose/binaries/main/msix"
$arch = if ($env:PROCESSOR_ARCHITECTURE -eq 'ARM64') { 'arm64' } else { 'x64' }
$msi = Get-ChildItem "$root/composeApp/build/compose/binaries/main/msi/*.msi" | Select-Object -First 1
if ($msi.BaseName -notmatch '(\d+\.\d+\.\d+)$') { throw "No version in $($msi.Name)" }
$values = @{
    NAME = if ($env:STORE_NAME) { $env:STORE_NAME } else { 'PdfApp.Test' }
    PUBLISHER = if ($env:STORE_PUBLISHER) { $env:STORE_PUBLISHER } else { 'CN=PDF App Test' }
    PUBLISHER_NAME = if ($env:STORE_PUBLISHER_NAME) { $env:STORE_PUBLISHER_NAME } else { 'nikhil914' }
    APP_NAME = if ($env:STORE_APP_NAME) { $env:STORE_APP_NAME } else { 'PDF App' }
    VERSION = $Matches[1]
    ARCH = $arch
}

$content = "$root/build/store"
if (Test-Path $content) { Remove-Item $content -Recurse }
Copy-Item $app $content -Recurse
Copy-Item "$PSScriptRoot/store/images" "$content/images" -Recurse
$manifest = Get-Content "$PSScriptRoot/store/AppxManifest.xml" -Raw
foreach ($key in $values.Keys) { $manifest = $manifest.Replace("@$key@", [Security.SecurityElement]::Escape($values[$key])) }
[IO.File]::WriteAllText("$content/AppxManifest.xml", $manifest)

$makeappx = Get-ChildItem "${env:ProgramFiles(x86)}/Windows Kits/10/bin/10.*/x64/makeappx.exe" | Sort-Object FullName | Select-Object -Last 1
& $makeappx.FullName pack /o /d $content /p "$out/PDF App-$($values.VERSION)-$arch.msix"
if ($LASTEXITCODE -ne 0) { throw 'makeappx failed' }
