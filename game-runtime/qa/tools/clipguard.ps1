# R20-MATRIX guard: while this run's game lives (its command line has -Marker), checks the cursor clip twice a second. If the
# cursor is confined (a grab), frees it at once (ClipCursor(NULL)), logs it and ends this run's game: the owner's mouse is never
# left clipped. Ends by itself when the game is gone (or after 30 min).
param([Parameter(Mandatory)][string]$Marker, [Parameter(Mandatory)][string]$Log)
Add-Type @"
using System; using System.Runtime.InteropServices;
public static class Guard { [StructLayout(LayoutKind.Sequential)] public struct RECT { public int L, T, R, B; }
  [DllImport("user32.dll")] public static extern bool GetClipCursor(out RECT r);
  [DllImport("user32.dll")] public static extern bool ClipCursor(IntPtr r);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware(); }
"@
[void][Guard]::SetProcessDPIAware()
Add-Type -AssemblyName System.Windows.Forms
$end = (Get-Date).AddMinutes(30); $seen = $false; $id = $null
while ((Get-Date) -lt $end) {
  if (-not $id) {
    $p = Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" | Where-Object { $_.CommandLine -like "*$Marker*" } | Select-Object -First 1
    if ($p) { $id = $p.ProcessId; $seen = $true; "$(Get-Date -Format HH:mm:ss) watching pid $id" | Out-File $Log -Append -Encoding utf8 }
  } elseif (-not (Get-Process -Id $id -ErrorAction SilentlyContinue)) { break }
  if ($seen) {
    $s = [System.Windows.Forms.Screen]::AllScreens
    $vr = ($s | % { $_.Bounds.Right } | Measure -Max).Maximum; $vb = ($s | % { $_.Bounds.Bottom } | Measure -Max).Maximum
    $vx = ($s | % { $_.Bounds.Left } | Measure -Min).Minimum; $vy = ($s | % { $_.Bounds.Top } | Measure -Min).Minimum
    $r = New-Object Guard+RECT; [void][Guard]::GetClipCursor([ref]$r)
    $area = [double]($r.R - $r.L) * ($r.B - $r.T); $union = [double]($vr - $vx) * ($vb - $vy)
    if (-not ($r.L -le $vx -and $r.T -le $vy -and $area -ge 0.5 * $union)) {
      [void][Guard]::ClipCursor([IntPtr]::Zero)
      "$(Get-Date -Format HH:mm:ss.fff) CLIPPED $($r.L),$($r.T),$($r.R),$($r.B): freed; ending game $id" | Out-File $Log -Append -Encoding utf8
      if ($id) { Stop-Process -Id $id -Force -ErrorAction SilentlyContinue }
    }
  }
  Start-Sleep -Milliseconds 500
}
