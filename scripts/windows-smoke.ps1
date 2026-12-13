# Opens the Windows build, keeps a screenshot of the home page and of Settings (reached with
# the command palette), and the app's output, in ./smoke. For CI on a Windows machine.
#   ./scripts/windows-smoke.ps1 -App path\to\dot-music.exe
param([Parameter(Mandatory)][string]$App)
$ErrorActionPreference = "Continue"
New-Item -ItemType Directory -Force -Path smoke | Out-Null
Add-Type -AssemblyName System.Windows.Forms, System.Drawing

function Shot([string]$Name) {
  $bounds = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
  $image = New-Object System.Drawing.Bitmap $bounds.Width, $bounds.Height
  [System.Drawing.Graphics]::FromImage($image).CopyFromScreen($bounds.Location, [System.Drawing.Point]::Empty, $bounds.Size)
  $image.Save("smoke\$Name.png")
}

$process = Start-Process -FilePath $App -PassThru -RedirectStandardOutput smoke\app.log -RedirectStandardError smoke\app-errors.log
Start-Sleep -Seconds 45
"running: $(-not $process.HasExited)" | Out-File smoke\state.txt
Shot "1-home"

# Ctrl+K opens the command palette; "Settings" and Enter open Settings.
$shell = New-Object -ComObject WScript.Shell
$null = $shell.AppActivate($process.Id)
Start-Sleep -Seconds 1
[System.Windows.Forms.SendKeys]::SendWait("^k")
Start-Sleep -Seconds 2
[System.Windows.Forms.SendKeys]::SendWait("Settings")
Start-Sleep -Seconds 1
[System.Windows.Forms.SendKeys]::SendWait("{ENTER}")
Start-Sleep -Seconds 5
Shot "2-settings"

Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
