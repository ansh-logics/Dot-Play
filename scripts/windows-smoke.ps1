# Opens a built Windows app, waits for it to load, and keeps a screenshot and the app's log in
# ./smoke. For CI; no sign-in.
#   ./scripts/windows-smoke.ps1 -App path\to\dot-music.exe
param([Parameter(Mandatory = $true)][string]$App)
$ErrorActionPreference = "Continue"
New-Item -ItemType Directory -Force smoke | Out-Null
"$([Environment]::OSVersion.VersionString)" | Out-File smoke/system.txt

$process = Start-Process -FilePath $App -PassThru -RedirectStandardOutput smoke/app.log -RedirectStandardError smoke/app-errors.log
Start-Sleep -Seconds 45
if ($process.HasExited) {
  "the app exited within 45s (code $($process.ExitCode))" | Out-File -Append smoke/system.txt
  exit 1
}
"still running after 45s; window: '$($process.MainWindowTitle)'" | Out-File -Append smoke/system.txt

Add-Type -AssemblyName System.Windows.Forms, System.Drawing
$bounds = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
$image = New-Object System.Drawing.Bitmap $bounds.Width, $bounds.Height
$graphics = [System.Drawing.Graphics]::FromImage($image)
$graphics.CopyFromScreen($bounds.Location, [System.Drawing.Point]::Empty, $bounds.Size)
$image.Save("smoke/home.png", [System.Drawing.Imaging.ImageFormat]::Png)
$graphics.Dispose()
$image.Dispose()
Stop-Process -Id $process.Id -Force
