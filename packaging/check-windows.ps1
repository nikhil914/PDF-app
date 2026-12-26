# Installs the built MSI, opens PDFs with the installed app, then removes it.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$out = New-Item -ItemType Directory -Force "$root/build/check"
$msi = Get-ChildItem "$root/composeApp/build/compose/binaries/main/msi/*.msi" | Select-Object -First 1
$sample = "$root/core/pdf-engine/src/jvmTest/resources/sample.pdf"

function Invoke-Msi([string]$action, [string]$log) {
    $run = Start-Process msiexec -ArgumentList $action, "`"$($msi.FullName)`"", '/qn', '/l*v', "`"$out\$log`"" -Wait -PassThru
    if ($run.ExitCode -ne 0) { throw "msiexec $action ended with $($run.ExitCode)" }
}

function Save-Screen([string]$name) {
    Add-Type -AssemblyName System.Windows.Forms, System.Drawing
    $area = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
    $image = New-Object System.Drawing.Bitmap $area.Width, $area.Height
    [System.Drawing.Graphics]::FromImage($image).CopyFromScreen($area.Location, [System.Drawing.Point]::Empty, $area.Size)
    $image.Save("$out\$name.png")
}

function Get-AppWindow { Get-Process 'PDF App' -ErrorAction SilentlyContinue | Where-Object MainWindowTitle }

function Wait-Title([string]$expected) {
    foreach ($attempt in 1..60) {
        if ((Get-AppWindow).MainWindowTitle -contains $expected) { return }
        Start-Sleep 1
    }
    Save-Screen 'failed'
    throw "No window named '$expected'. Found: $((Get-AppWindow).MainWindowTitle)"
}

Invoke-Msi '/i' 'install.log'
$app = Get-ChildItem $env:LOCALAPPDATA, $env:ProgramFiles -Recurse -Filter 'PDF App.exe' -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $app) { throw 'The app was not installed' }
"Installed to $($app.FullName)"

$types = 'HKCU:\Software\Classes', 'HKLM:\Software\Classes' | ForEach-Object {
    Get-ChildItem "$_\.pdf\OpenWithProgids", "$_\.pdf" -ErrorAction SilentlyContinue
    Get-ItemProperty "$_\.pdf" -ErrorAction SilentlyContinue
}
$types | Out-String | Tee-Object "$out\association.txt"

Copy-Item $sample "$out\First file.pdf"
Copy-Item $sample "$out\Second file.pdf"
Start-Process $app.FullName -ArgumentList "`"$out\First file.pdf`""
Wait-Title 'First file.pdf - PDF App'
Start-Sleep 3
Save-Screen 'first'
Start-Process $app.FullName -ArgumentList "`"$out\Second file.pdf`""
Wait-Title 'Second file.pdf - PDF App'
Start-Sleep 3
Save-Screen 'second'
if (@(Get-AppWindow).Count -ne 1) { throw 'The second file opened its own window' }

(Get-AppWindow).CloseMainWindow() | Out-Null
foreach ($attempt in 1..20) { if (Get-Process 'PDF App' -ErrorAction SilentlyContinue) { Start-Sleep 1 } }
if (Get-Process 'PDF App' -ErrorAction SilentlyContinue) { throw 'The app did not close' }
Invoke-Msi '/x' 'remove.log'
if (Test-Path $app.FullName) { throw 'The app was not removed' }
'Installed, opened two files in one window, closed and removed.'
