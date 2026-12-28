$d = [Environment]::GetFolderPath('Desktop')
$w = New-Object -ComObject WScript.Shell
$base = 'C:\Users\hh\Desktop\proyecto 1\Vigia\servidor_pc'

$s = $w.CreateShortcut((Join-Path $d 'CAM720 - Balcon.lnk'))
$s.TargetPath = Join-Path $base 'CAM720_1.0.0.4.exe'
$s.WorkingDirectory = $base
$s.Description = 'Visor oficial CAM720'
$s.Save()

$s2 = $w.CreateShortcut((Join-Path $d 'VIGIA - Balcon.lnk'))
$s2.TargetPath = Join-Path $base 'INICIAR.bat'
$s2.WorkingDirectory = $base
$s2.Description = 'Servidor Vigia para CAM720 Balcon'
$s2.Save()

$s3 = $w.CreateShortcut((Join-Path $d 'Balcon por USB (scrcpy).lnk'))
$s3.TargetPath = Join-Path $base '..\scrcpy\scrcpy-win64-v5.2\scrcpy.exe'
$s3.WorkingDirectory = Join-Path $base '..\scrcpy\scrcpy-win64-v5.2'
$s3.Description = 'Ver pantalla del celular (app CAM720) en Windows por USB'
$s3.Save()

Get-ChildItem $d -Filter '*.lnk' | Select-Object Name
