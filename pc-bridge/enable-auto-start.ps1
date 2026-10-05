$ErrorActionPreference = 'Stop'
$nodeExecutable = (Get-Command node.exe -ErrorAction Stop).Source
$launcherPath = Join-Path $PSScriptRoot 'launcher.mjs'
$shortcutPath = Join-Path ([Environment]::GetFolderPath('Startup')) 'AgentMessenger Launcher.lnk'
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($shortcutPath)
$shortcut.TargetPath = Join-Path $env:WINDIR 'System32\wscript.exe'
$hiddenScript = Join-Path $PSScriptRoot 'launch-hidden.vbs'
$shortcut.Arguments = '"' + $hiddenScript + '" "' + $nodeExecutable + '" "' + $launcherPath + '"'
$shortcut.WorkingDirectory = $PSScriptRoot
$shortcut.WindowStyle = 7
$shortcut.Description = 'Starts the AgentMessenger PC bridge when the phone app connects over Tailscale.'
$shortcut.Save()
$existingLauncher = Get-CimInstance Win32_Process -Filter "Name = 'node.exe'" | Where-Object {
    $_.CommandLine -and $_.CommandLine.IndexOf($launcherPath, [StringComparison]::OrdinalIgnoreCase) -ge 0
}
if (-not $existingLauncher) {
    Start-Process -FilePath $nodeExecutable -ArgumentList ('"' + $launcherPath + '"') -WorkingDirectory $PSScriptRoot -WindowStyle Hidden
}
Write-Output 'AgentMessenger automatic launcher enabled for this Windows user and started in the background.'
