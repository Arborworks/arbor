# The Arbor desktop app: one click opens the official Minecraft Launcher with the
# "Arbor (Minecraft 26.3)" installation selected, so the next click is Play.
# It uses your normal launcher and Microsoft login. It never touches game files or worlds.
#
# Install once, from the unzipped Arbor folder (copies Arbor to %LOCALAPPDATA%\Arbor and adds an
# "Arbor" shortcut to the desktop and the Start menu):
#   powershell -ExecutionPolicy Bypass -File .\arbor-app.ps1 -Install
# Then click the Arbor icon. Each click:
#   1. adds or updates the launcher installation "Arbor (Minecraft 26.3)" in launcher_profiles.json
#      (game directory <Arbor>\client-game, your other installations are left as they are, a backup
#      is kept next to it), and marks it as the last used one, so the launcher selects it;
#   2. opens the Minecraft Launcher. Press Play.
# The launcher rewrites launcher_profiles.json while it is open, so if the installation needs a change
# while the launcher is running, the app asks you to close the launcher first.
#
# Remove: powershell -ExecutionPolicy Bypass -File "$env:LOCALAPPDATA\Arbor\arbor-app.ps1" -Uninstall
# (deletes the launcher installation and the shortcuts; keeps %LOCALAPPDATA%\Arbor with its client-game
# folder, worlds and mod data, so you delete that yourself when you are sure).
#
# A normal start shows the Arbor window first (banner, versions, client mods, Play). Play does the two steps
# above. -NoSplash skips the window and does them straight away; so do -NoLaunch, -Quiet, -Install and
# -Uninstall. If the window cannot be built, the app logs one line and carries on without it.
#
# Safety rules (nothing the app changes is lost):
#   - before the app changes the launcher's installation list, replaces an Arbor file, or touches the mods folder,
#     it copies what it is about to change into <Arbor>\backups\<timestamp>\ (the newest 5 sets are kept);
#   - if a change fails or does not read back correctly, the backed-up file is put back automatically;
#   - nothing is ever deleted: -Uninstall removes only the installation entry and the shortcuts that
#     <Arbor>\install-record.json says Arbor wrote, and keeps every file you or a mod changed;
#   - -RestoreBackup puts back the launcher installation list from the newest backup (the current one is copied aside first).
# -FreshMachineTest plays a stranger's first run in a throwaway sandbox (never your real launcher or folders) and prints
# PASS/FAIL lines; exit code 5 if anything failed. -SandboxDir picks the sandbox folder.
# Testing options: -ProfilesPath, -InstallTo, -ShortcutDirs, -NoLaunch, -Quiet (no dialogs), -NoSplash,
# -AssumeLauncherClosed (only with a copied -ProfilesPath: skips the running-launcher check).
param(
    [switch]$Install,
    [switch]$Uninstall,
    [string]$ProfilesPath = (Join-Path $env:APPDATA '.minecraft\launcher_profiles.json'),
    [string]$InstallTo = (Join-Path $env:LOCALAPPDATA 'Arbor'),
    [string[]]$ShortcutDirs = @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs')),
    [switch]$NoLaunch,
    [switch]$Quiet,
    [switch]$NoSplash,
    [switch]$AssumeLauncherClosed,
    [switch]$RestoreBackup,
    [switch]$FreshMachineTest,
    [string]$SandboxDir
)
$ErrorActionPreference = 'Stop'
$ProfileKey = 'arbor'
$ProfileName = 'Arbor (Minecraft 26.3)'
$GameVersion = '26.3'
# The launcher's own default JVM arguments; used only when the Arbor installation is created.
$DefaultJavaArgs = '-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M'
$Utf8 = New-Object System.Text.UTF8Encoding $false
$script:LaunchExit = 0
$script:ProfileWritten = $false
$KeepBackupSets = 5
$script:BackupSet = $null

function Say([string]$text, [string]$kind = 'Information') {
    Write-Host $text
    if ($Quiet) { return }
    Add-Type -AssemblyName System.Windows.Forms
    [void][System.Windows.Forms.MessageBox]::Show($text, 'Arbor', 'OK', $kind)
}

# --- Backups, rollback and the install record ---------------------------------------------------------------

function Get-Sha256([string]$path) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    $stream = [IO.File]::OpenRead($path)
    try { return (($sha.ComputeHash($stream) | ForEach-Object { $_.ToString('x2') }) -join '') }
    finally { $stream.Dispose(); $sha.Dispose() }
}

# One backup set per app run that changes something: <app>\backups\<yyyyMMdd-HHmmss-fff>\. Created on first use,
# then the oldest sets beyond the newest $KeepBackupSets are removed (only backups are ever rotated away).
function Get-BackupSet([string]$appDir) {
    $root = Join-Path $appDir 'backups'
    if ($script:BackupSet -and $script:BackupSet.StartsWith($root) -and (Test-Path -LiteralPath $script:BackupSet)) { return $script:BackupSet }
    New-Item -ItemType Directory -Force -Path $root | Out-Null
    $set = Join-Path $root (Get-Date -Format 'yyyyMMdd-HHmmss-fff')
    New-Item -ItemType Directory -Force -Path $set | Out-Null
    $script:BackupSet = $set
    # The newest set that holds the launcher's installation list is never rotated away, however many mod-only sets
    # came after it, so -RestoreBackup always has a list to go back to.
    $sets = @(Get-ChildItem -LiteralPath $root -Directory | Sort-Object Name -Descending)
    $profilesSet = $sets | Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'launcher_profiles.json') } | Select-Object -First 1
    $old = @($sets | Select-Object -Skip $KeepBackupSets | Where-Object { -not $profilesSet -or $_.FullName -ne $profilesSet.FullName })
    foreach ($d in $old) { Remove-Item -LiteralPath $d.FullName -Recurse -Force -ErrorAction SilentlyContinue }
    return $set
}

# Copies a file into the current backup set under $label (a relative name). Returns the copy's path, or $null
# when there was nothing to copy.
function Backup-File([string]$appDir, [string]$file, [string]$label) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { return $null }
    $dest = Join-Path (Get-BackupSet $appDir) $label
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dest) | Out-Null
    Copy-Item -LiteralPath $file -Destination $dest -Force
    return $dest
}

# Copies every jar in the client mods folder into the backup set (mods are only ever copied or moved, never deleted).
function Backup-ClientMods([string]$appDir) {
    $dir = Join-Path $appDir 'client-game\mods'
    if (-not (Test-Path -LiteralPath $dir)) { return 0 }
    $n = 0
    foreach ($jar in @(Get-ChildItem -LiteralPath $dir -Filter '*.jar' -File -ErrorAction SilentlyContinue)) {
        [void](Backup-File $appDir $jar.FullName (Join-Path 'mods' $jar.Name)); $n++
    }
    return $n
}

function Get-InstallRecordPath([string]$appDir) { return (Join-Path $appDir 'install-record.json') }

function Read-InstallRecord([string]$appDir) {
    $f = Get-InstallRecordPath $appDir
    if (-not (Test-Path -LiteralPath $f)) { return $null }
    try { return ([IO.File]::ReadAllText($f, $Utf8) | ConvertFrom-Json) } catch { return $null }
}

# What the app wrote, so a later install or uninstall touches exactly that: files (path + sha256), shortcuts, and
# the launcher installation key. Written through a temp file and one rename.
function Write-InstallRecord([string]$appDir, [string[]]$files, [string[]]$shortcuts, [bool]$profileWritten) {
    $entries = @()
    foreach ($f in $files) {
        $full = Join-Path $appDir $f
        if (Test-Path -LiteralPath $full -PathType Leaf) { $entries += [pscustomobject]@{ path = $f; sha256 = (Get-Sha256 $full) } }
    }
    $record = [pscustomobject]@{
        schema = 1
        updated = (Get-Date).ToUniversalTime().ToString("yyyy-MM-dd'T'HH:mm:ss'Z'")
        files = $entries
        shortcuts = @($shortcuts)
        launcherProfileKey = $(if ($profileWritten) { $ProfileKey } else { $null })
    }
    $json = $record | ConvertTo-Json -Depth 8
    $null = $json | ConvertFrom-Json
    $dest = Get-InstallRecordPath $appDir
    $tmp = "$dest.tmp"
    [IO.File]::WriteAllText($tmp, $json, $Utf8)
    Move-Item -LiteralPath $tmp -Destination $dest -Force
}

# Puts the launcher installation list back from the newest backup (the current file is copied aside first).
function Restore-Profiles([string]$appDir, [string]$path) {
    $root = Join-Path $appDir 'backups'
    $set = $null
    if (Test-Path -LiteralPath $root) {
        $set = Get-ChildItem -LiteralPath $root -Directory | Sort-Object Name -Descending |
            Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'launcher_profiles.json') } | Select-Object -First 1
    }
    if (-not $set) { Say "There is no backup of the launcher's installation list in $root." 'Warning'; return $false }
    $source = Join-Path $set.FullName 'launcher_profiles.json'
    try { $null = [IO.File]::ReadAllText($source, $Utf8) | ConvertFrom-Json }
    catch { Say "The backup in $($set.Name) does not parse as JSON, so nothing was changed." 'Warning'; return $false }
    # The current list is copied aside first; an earlier .before-restore is never overwritten.
    $aside = "$path.before-restore"
    if (Test-Path -LiteralPath $aside) { $aside = "$path.before-restore-" + (Get-Date -Format 'yyyyMMdd-HHmmss') }
    if (Test-Path -LiteralPath $path) { Copy-Item -LiteralPath $path -Destination $aside -Force }
    # Through a temp file and one rename, so a crash never leaves the launcher's file half-written.
    $tmp = "$path.arbor-tmp"
    Copy-Item -LiteralPath $source -Destination $tmp -Force
    Move-Item -LiteralPath $tmp -Destination $path -Force
    Say "Restored the launcher's installation list from $($set.Name). The list as it was a moment ago is saved as $aside."
    return $true
}

function Get-AgentArg([string]$appDir) {
    $jar = Join-Path $appDir 'arbor-agent.jar'
    $mods = Join-Path $appDir 'client-game\mods'
    if ("$jar$mods".Contains('"') -or $jar.Contains('=')) { throw "The Arbor folder path cannot contain a quote or '=': $appDir" }
    $value = "-javaagent:$jar=$mods"
    if ($value -match '\s') { return '"' + $value + '"' }
    return $value
}

# The JVM arguments with any earlier Arbor agent argument removed and the current one appended.
function Merge-JavaArgs([string]$existing, [string]$agentArg) {
    if (-not $existing) { $existing = $DefaultJavaArgs }
    $kept = [regex]::Replace($existing, '("-javaagent:[^"]*arbor-agent\.jar[^"]*"|-javaagent:\S*arbor-agent\.jar\S*)', '')
    $kept = ($kept -replace '\s+', ' ').Trim()
    return ("$kept $agentArg").Trim()
}

function Read-Profiles([string]$path) {
    if (-not (Test-Path -LiteralPath $path)) {
        throw "No launcher_profiles.json at $path. Open the Minecraft Launcher once, close it, then try again."
    }
    $text = [IO.File]::ReadAllText($path, $Utf8)
    return ($text | ConvertFrom-Json)
}

function Write-Profiles([string]$path, $data, [string]$appDir = $null) {
    $json = $data | ConvertTo-Json -Depth 64
    $null = $json | ConvertFrom-Json   # refuse to write anything that does not parse back
    $tmp = "$path.arbor-tmp"
    [IO.File]::WriteAllText($tmp, $json, $Utf8)
    $pristine = "$path.before-arbor"
    if (-not (Test-Path -LiteralPath $pristine)) { Copy-Item -LiteralPath $path -Destination $pristine }
    $saved = $null
    if ($appDir) { $saved = Backup-File $appDir $path 'launcher_profiles.json' }
    try {
        [IO.File]::Replace($tmp, $path, "$path.arbor-backup")
        $null = [IO.File]::ReadAllText($path, $Utf8) | ConvertFrom-Json   # read it back
    } catch {
        # put the old list back and say so; the launcher's file is never left half-changed
        if ($saved) { Copy-Item -LiteralPath $saved -Destination $path -Force }
        elseif (Test-Path -LiteralPath "$path.arbor-backup") { Copy-Item -LiteralPath "$path.arbor-backup" -Destination $path -Force }
        throw "Could not update the launcher's installation list ($($_.Exception.Message)). The previous list was put back."
    }
}

function Test-ProfileCurrent($data, [string]$appDir) {
    $p = $data.profiles.$ProfileKey
    if (-not $p) { return $false }
    return ($p.lastVersionId -eq $GameVersion) -and ($p.gameDir -eq (Join-Path $appDir 'client-game')) -and
        ("$($p.javaArgs)".Contains((Get-AgentArg $appDir)))
}

function Set-ArborProfile($data, [string]$appDir) {
    $now = (Get-Date).ToUniversalTime().ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'")
    if (-not $data.profiles) { $data | Add-Member -NotePropertyName profiles -NotePropertyValue ([pscustomobject]@{}) }
    $p = $data.profiles.$ProfileKey
    if (-not $p) {
        $p = [pscustomobject]@{ name = $ProfileName; type = 'custom'; created = $now }
        $data.profiles | Add-Member -NotePropertyName $ProfileKey -NotePropertyValue $p
    }
    $icon = Join-Path $appDir 'arbor.png'
    $values = [ordered]@{
        lastVersionId = $GameVersion
        gameDir       = (Join-Path $appDir 'client-game')
        javaArgs      = (Merge-JavaArgs "$($p.javaArgs)" (Get-AgentArg $appDir))
        lastUsed      = $now
    }
    if (Test-Path -LiteralPath $icon) {
        $values.icon = 'data:image/png;base64,' + [Convert]::ToBase64String([IO.File]::ReadAllBytes($icon))
    }
    foreach ($k in $values.Keys) {
        if ($p.PSObject.Properties[$k]) { $p.$k = $values[$k] } else { $p | Add-Member -NotePropertyName $k -NotePropertyValue $values[$k] }
    }
}

function Ask([string]$text) {
    Write-Host $text
    if ($Quiet) { return $false }
    Add-Type -AssemblyName System.Windows.Forms
    return [System.Windows.Forms.MessageBox]::Show($text, 'Arbor', 'YesNo', 'Question') -eq 'Yes'
}

# Asks the launcher to close the way its own window's X does (it saves its files first), then waits.
function Close-Launcher([int]$timeoutSeconds = 20) {
    $procs = @(Get-Process -Name 'MinecraftLauncher' -ErrorAction SilentlyContinue)
    foreach ($p in $procs) { [void]$p.CloseMainWindow() }
    $deadline = (Get-Date).AddSeconds($timeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (-not (Get-Process -Name 'MinecraftLauncher' -ErrorAction SilentlyContinue)) { return $true }
        Start-Sleep -Milliseconds 500
    }
    return $false
}

function Test-LauncherRunning {
    if ($AssumeLauncherClosed) { return $false }
    return [bool](Get-Process -Name 'MinecraftLauncher' -ErrorAction SilentlyContinue)
}

function Start-Launcher {
    foreach ($exe in @(
            (Join-Path ${env:ProgramFiles(x86)} 'Minecraft Launcher\MinecraftLauncher.exe'),
            (Join-Path $env:ProgramFiles 'Minecraft Launcher\MinecraftLauncher.exe'))) {
        if ($exe -and (Test-Path -LiteralPath $exe)) { Start-Process -FilePath $exe; return }
    }
    $app = Get-StartApps -ErrorAction SilentlyContinue | Where-Object { $_.Name -eq 'Minecraft Launcher' } | Select-Object -First 1
    if ($app) { Start-Process "shell:AppsFolder\$($app.AppID)"; return }
    Say "The Arbor installation is ready, but the Minecraft Launcher was not found. Open it yourself and pick '$ProfileName'." 'Warning'
}

function New-Shortcut([string]$dir, [string]$appDir) {
    if (-not $dir) { return }
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $ps = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
    $shell = New-Object -ComObject WScript.Shell
    $lnk = $shell.CreateShortcut((Join-Path $dir 'Arbor.lnk'))
    $lnk.TargetPath = $ps
    $lnk.Arguments = "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$(Join-Path $appDir 'arbor-app.ps1')`""
    $lnk.WorkingDirectory = $appDir
    $lnk.IconLocation = (Join-Path $appDir 'arbor.ico') + ',0'
    $lnk.Description = 'Minecraft 26.3 with Arbor mods (opens the Minecraft Launcher)'
    $lnk.WindowStyle = 7
    $lnk.Save()
}

# Sets $script:LaunchExit to 3 when the launcher is open and the user keeps it open (nothing was changed).
function Invoke-Launch([string]$appDir, [string]$profilesPath = $ProfilesPath, [bool]$launch = (-not $NoLaunch)) {
    $script:LaunchExit = 0
    if (-not (Test-Path -LiteralPath (Join-Path $appDir 'arbor-agent.jar'))) { throw "arbor-agent.jar is missing in $appDir" }
    if (-not (Test-Path -LiteralPath (Join-Path $appDir 'arbor-bridge.jar'))) { throw "arbor-bridge.jar is missing in $appDir" }
    New-Item -ItemType Directory -Force -Path (Join-Path $appDir 'client-game\mods') | Out-Null
    $data = Read-Profiles $profilesPath
    $running = Test-LauncherRunning
    if ($running) {
        if (-not (Test-ProfileCurrent $data $appDir)) {
            $why = "The Minecraft Launcher is open. Arbor has to add '$ProfileName' while it is closed (the launcher overwrites its installation list while it runs)."
            if (-not (Ask "$why`n`nClose the Minecraft Launcher now and open it again with Arbor?")) {
                Say "Close the Minecraft Launcher, then click Arbor again." 'Warning'
                $script:LaunchExit = 3
                return
            }
            if (-not (Close-Launcher)) {
                Say "The Minecraft Launcher did not close. Close it yourself, then click Arbor again." 'Warning'
                $script:LaunchExit = 3
                return
            }
            $running = $false
            $data = Read-Profiles $profilesPath # the launcher saved its list on the way out
        }
    }
    if (-not $running) {
        Set-ArborProfile $data $appDir
        Write-Profiles $profilesPath $data $appDir
        $script:ProfileWritten = $true
    }
    if ($launch) { Start-Launcher }
}

# --- The Arbor window ----------------------------------------------------------------------------------
# WPF from XAML text (XamlReader.Parse); only framework assemblies are loaded, nothing is compiled.

function Get-ArborVersion([string]$appDir) {
    $f = Join-Path $appDir 'VERSION.txt'
    if (Test-Path -LiteralPath $f) { return ([IO.File]::ReadAllText($f, $Utf8)).Trim() }
    return 'unknown'
}

# "name version" for every jar in client-game\mods, from its arbor-mod.properties when that is readable,
# otherwise the file name. Never throws.
function Get-ClientMods([string]$appDir) {
    $dir = Join-Path $appDir 'client-game\mods'
    $lines = @()
    if (-not (Test-Path -LiteralPath $dir)) { return $lines }
    try { Add-Type -AssemblyName System.IO.Compression.FileSystem } catch { }
    foreach ($jar in @(Get-ChildItem -LiteralPath $dir -Filter '*.jar' -File -ErrorAction SilentlyContinue | Sort-Object Name)) {
        $label = $jar.Name
        try {
            $zip = [System.IO.Compression.ZipFile]::OpenRead($jar.FullName)
            try {
                $entry = $zip.GetEntry('arbor-mod.properties')
                if ($entry) {
                    $reader = New-Object System.IO.StreamReader($entry.Open(), $Utf8)
                    try {
                        $props = @{}
                        foreach ($line in ($reader.ReadToEnd() -split "`r?`n")) {
                            if ($line -match '^\s*(name|version|id)\s*[=:]\s*(.+?)\s*$') { $props[$Matches[1]] = $Matches[2] }
                        }
                    } finally { $reader.Dispose() }
                    $n = if ($props['name']) { $props['name'] } elseif ($props['id']) { $props['id'] } else { $null }
                    if ($n) { $label = if ($props['version']) { "$n $($props['version'])" } else { $n } }
                }
            } finally { $zip.Dispose() }
        } catch { }
        $lines += $label
    }
    return $lines
}

$SplashXaml = @'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
        xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
        Title="Arbor" Width="960" Height="540" WindowStartupLocation="CenterScreen"
        WindowStyle="None" ResizeMode="NoResize" ShowInTaskbar="True"
        UseLayoutRounding="True" SnapsToDevicePixels="True" TextOptions.TextFormattingMode="Display">
  <Window.Resources>
    <Style x:Key="Btn" TargetType="Button">
      <Setter Property="Foreground" Value="#F2F7EC"/>
      <Setter Property="Background" Value="#CC24402C"/>
      <Setter Property="BorderBrush" Value="#FF7FB069"/>
      <Setter Property="BorderThickness" Value="2"/>
      <Setter Property="FontSize" Value="15"/>
      <Setter Property="Cursor" Value="Hand"/>
      <Setter Property="FocusVisualStyle" Value="{x:Null}"/>
      <Setter Property="Template">
        <Setter.Value>
          <ControlTemplate TargetType="Button">
            <Border x:Name="bd" Background="{TemplateBinding Background}" BorderBrush="{TemplateBinding BorderBrush}"
                    BorderThickness="{TemplateBinding BorderThickness}">
              <ContentPresenter HorizontalAlignment="Center" VerticalAlignment="Center"/>
            </Border>
            <ControlTemplate.Triggers>
              <Trigger Property="IsMouseOver" Value="True"><Setter TargetName="bd" Property="BorderBrush" Value="#FFD8F0B8"/></Trigger>
              <Trigger Property="IsEnabled" Value="False"><Setter TargetName="bd" Property="Opacity" Value="0.45"/></Trigger>
            </ControlTemplate.Triggers>
          </ControlTemplate>
        </Setter.Value>
      </Setter>
    </Style>
  </Window.Resources>
  <Grid>
    <Grid.Background><ImageBrush x:Name="bgBrush" Stretch="UniformToFill"/></Grid.Background>
    <Grid.RowDefinitions><RowDefinition Height="240"/><RowDefinition Height="*"/></Grid.RowDefinitions>
    <Image x:Name="banner" Grid.Row="0" Stretch="UniformToFill" VerticalAlignment="Center"/>
    <Grid Grid.Row="1" Margin="28,8,28,20">
      <Grid.ColumnDefinitions><ColumnDefinition Width="*"/><ColumnDefinition Width="300"/></Grid.ColumnDefinitions>
      <Border Grid.Column="0" Background="#B00B1A12" BorderBrush="#807FB069" BorderThickness="1" Padding="14,10" Margin="0,0,20,0">
        <DockPanel>
          <TextBlock x:Name="versions" DockPanel.Dock="Top" Foreground="#FFF2F7EC" FontSize="18" FontWeight="SemiBold" Margin="0,0,0,6"/>
          <TextBlock x:Name="modsHeader" DockPanel.Dock="Top" Foreground="#FFB9D6A3" FontSize="13" Margin="0,0,0,4"/>
          <ScrollViewer VerticalScrollBarVisibility="Auto">
            <TextBlock x:Name="mods" Foreground="#FFE6F0DC" FontSize="14" TextWrapping="Wrap"/>
          </ScrollViewer>
        </DockPanel>
      </Border>
      <StackPanel Grid.Column="1" VerticalAlignment="Center">
        <Button x:Name="play" Style="{StaticResource Btn}" Content="Play" Height="76" FontSize="34" FontWeight="Bold"
                Background="#FF2F6B3A" BorderBrush="#FFB5E48C" AutomationProperties.Name="Play"/>
        <TextBlock x:Name="status" Foreground="#FFB9D6A3" FontSize="12" Height="20" Margin="0,6,0,2" TextAlignment="Center" TextWrapping="NoWrap"/>
        <UniformGrid Columns="2">
          <Button x:Name="folder" Style="{StaticResource Btn}" Content="Open mods folder" Height="36" Margin="0,0,4,0" FontSize="13"/>
          <Button x:Name="close" Style="{StaticResource Btn}" Content="Close" Height="36" Margin="4,0,0,0" FontSize="13"/>
        </UniformGrid>
      </StackPanel>
    </Grid>
  </Grid>
</Window>
'@

function New-BitmapImage([string]$path) {
    $bmp = New-Object System.Windows.Media.Imaging.BitmapImage
    $bmp.BeginInit()
    $bmp.CacheOption = [System.Windows.Media.Imaging.BitmapCacheOption]::OnLoad
    $bmp.UriSource = New-Object System.Uri($path, [System.UriKind]::Absolute)
    $bmp.EndInit()
    $bmp.Freeze()
    return $bmp
}

# Builds the window; returns $null (after one log line) when WPF or the XAML is unavailable.
function New-SplashWindow([string]$appDir) {
    try {
        if ([Threading.Thread]::CurrentThread.ApartmentState -ne 'STA') { throw 'the session is not STA' }
        Add-Type -AssemblyName PresentationFramework
        $win = [System.Windows.Markup.XamlReader]::Parse($SplashXaml)
        $ui = @{}
        foreach ($n in 'bgBrush', 'banner', 'versions', 'modsHeader', 'mods', 'play', 'status', 'folder', 'close') { $ui[$n] = $win.FindName($n) }
        $bg = Join-Path $appDir 'arbor_splash_bg.png'
        $banner = Join-Path $appDir 'arbor_splash_banner.png'
        # pixel art: sharp edges when scaled to the screen's DPI
        [System.Windows.Media.RenderOptions]::SetBitmapScalingMode($win, [System.Windows.Media.BitmapScalingMode]::NearestNeighbor)
        if (Test-Path -LiteralPath $bg) { $ui.bgBrush.ImageSource = New-BitmapImage $bg }
        if (Test-Path -LiteralPath $banner) { $ui.banner.Source = New-BitmapImage $banner }
        $ico = Join-Path $appDir 'arbor.png'
        if (Test-Path -LiteralPath $ico) { $win.Icon = New-BitmapImage $ico }
        $ui.versions.Text = "Arbor $(Get-ArborVersion $appDir)   |   Minecraft $GameVersion"
        $list = @(Get-ClientMods $appDir)
        $ui.modsHeader.Text = "Client mods ($($list.Count))"
        $ui.mods.Text = if ($list.Count) { $list -join "`n" } else { 'None yet. Put mod jars in the mods folder.' }
        return @{ Window = $win; Ui = $ui }
    } catch {
        Write-Host "Arbor: the window is not available ($($_.Exception.Message)); starting without it."
        return $null
    }
}

# Play (button or Enter): ensure the installation, open the launcher, then close the window.
# The handlers are plain script blocks reading $script:Splash (closures would not see this script's functions).
function Invoke-SplashPlay {
    $win = $script:Splash.Window
    $ui = $script:Splash.Ui
    $ui.play.IsEnabled = $false
    $ui.status.Text = 'Opening the Minecraft Launcher...'
    $win.Dispatcher.Invoke([Action]{}, [System.Windows.Threading.DispatcherPriority]::Render)
    try {
        Invoke-Launch $script:Splash.AppDir
    } catch {
        Say "Arbor could not start: $($_.Exception.Message)" 'Error'
        $script:LaunchExit = 1
    }
    if ($script:LaunchExit -eq 0) { $win.Close() }
    else { $ui.play.IsEnabled = $true; $ui.status.Text = 'Not started. Press Play to try again.' }
}

# Shows the window. Returns $false when it could not be built (the caller then launches directly).
function Show-Splash([string]$appDir) {
    $s = New-SplashWindow $appDir
    if (-not $s) { return $false }
    $script:Splash = @{ Window = $s.Window; Ui = $s.Ui; AppDir = $appDir }
    $win = $s.Window
    $s.Ui.play.Add_Click({ Invoke-SplashPlay })
    $s.Ui.close.Add_Click({ $script:Splash.Window.Close() })
    $s.Ui.folder.Add_Click({
        $dir = Join-Path $script:Splash.AppDir 'client-game\mods'
        New-Item -ItemType Directory -Force -Path $dir | Out-Null
        Start-Process -FilePath 'explorer.exe' -ArgumentList "`"$dir`""
    })
    $win.Add_PreviewKeyDown({
        param($sender, $e)
        if ($e.Key -eq 'Escape') { $e.Handled = $true; $script:Splash.Window.Close() }
        elseif ($e.Key -eq 'Return' -and $script:Splash.Ui.play.IsEnabled) { $e.Handled = $true; Invoke-SplashPlay }
    })
    $win.Add_MouseLeftButtonDown({ try { $script:Splash.Window.DragMove() } catch { } })
    $win.Add_ContentRendered({ [void]$script:Splash.Ui.play.Focus() })
    [void]$win.ShowDialog()
    return $true
}

# Copies Arbor into $installTo (backing up whatever it replaces), adds the shortcuts, sets up the launcher installation.
function Install-Arbor([string]$src, [string]$installTo, [string[]]$shortcutDirs, [string]$profilesPath, [bool]$launch) {
    New-Item -ItemType Directory -Force -Path $installTo | Out-Null
    $script:ProfileWritten = $false
    $appFiles = @('arbor-agent.jar', 'arbor-bridge.jar', 'arbor-app.ps1', 'arbor.ico', 'arbor.png', 'arbor_splash_banner.png', 'arbor_splash_bg.png', 'ART-LICENSE.txt', 'VERSION.txt', 'README-INSTALL.md', 'LICENSE')
    $replaced = @()   # files that existed before and were overwritten: @{ To; Saved }
    $written = @()
    try {
        foreach ($f in $appFiles) {
            $from = Join-Path $src $f
            if (Test-Path -LiteralPath $from) {
                $to = Join-Path (Convert-Path -LiteralPath $installTo) $f
                if ((Convert-Path -LiteralPath $from) -ne $to) {
                    if ((Test-Path -LiteralPath $to) -and ((Get-Sha256 $to) -ne (Get-Sha256 $from))) {
                        $replaced += @{ To = $to; Saved = (Backup-File $installTo $to (Join-Path 'app' $f)) }
                    }
                    Copy-Item -LiteralPath $from -Destination $installTo -Force
                }
                $written += $f
            } elseif ($f -like 'arbor-*.jar' -or $f -eq 'arbor-app.ps1') { throw "$f is missing in $src" }
        }
        [void](Backup-ClientMods $installTo)
        $links = @()
        foreach ($d in $shortcutDirs) { if ($d) { New-Shortcut $d $installTo; $links += (Join-Path $d 'Arbor.lnk') } }
        Write-Host "Arbor installed in $installTo. Client mods go in $(Join-Path $installTo 'client-game\mods')."
        Invoke-Launch $installTo $profilesPath $launch
        Write-InstallRecord $installTo $written $links $script:ProfileWritten
    } catch {
        $why = $_.Exception.Message
        foreach ($r in $replaced) { if ($r.Saved) { Copy-Item -LiteralPath $r.Saved -Destination $r.To -Force } }
        throw "$why (Files Arbor had replaced were put back from $($script:BackupSet).)"
    }
}

# Removes the launcher installation and the shortcuts the install record names. Never deletes app files, mods or worlds.
function Uninstall-Arbor([string]$installTo, [string[]]$shortcutDirs, [string]$profilesPath) {
    if (Test-Path -LiteralPath $profilesPath) {
        $data = Read-Profiles $profilesPath
        if ($data.profiles -and $data.profiles.PSObject.Properties[$ProfileKey]) {
            $data.profiles.PSObject.Properties.Remove($ProfileKey)
            Write-Profiles $profilesPath $data $installTo
        }
    }
    $rec = Read-InstallRecord $installTo
    $links = @()
    if ($rec -and $rec.shortcuts) { $links = @($rec.shortcuts) }
    else { foreach ($d in $shortcutDirs) { if ($d) { $links += (Join-Path $d 'Arbor.lnk') } } }
    # Only shortcuts: a hand-edited or damaged record can never make the uninstall delete anything else.
    foreach ($l in $links) { if ("$l" -like '*.lnk') { Remove-Item -LiteralPath $l -ErrorAction SilentlyContinue } }
}

# --- Fresh-machine test (-FreshMachineTest) ----------------------------------------------------------------
# Plays a stranger's first run in an empty sandbox (a temp folder: its own launcher_profiles.json, install folder
# and shortcut folder; the real launcher, %LOCALAPPDATA%\Arbor and desktop are never touched, nothing is launched).
# The sandbox path has spaces and brackets on purpose. States: clean (nothing installed), existing-launcher (many
# other installations that must stay as they are), many-mods (hundreds of files in the mods folder), no-launcher
# (the launcher was never opened: a plain message, not a stack trace). Prints PASS/FAIL lines; returns the number of FAILs.
function Invoke-FreshMachineTest([string]$src, [string]$sandboxRoot) {
    $fails = 0
    $check = {
        param([string]$name, [bool]$ok, [string]$detail = '')
        if ($ok) { Write-Host "PASS  $name" } else { Write-Host "FAIL  $name $detail"; $script:FreshFails++ }
    }
    $script:FreshFails = 0
    if (-not $sandboxRoot) { $sandboxRoot = Join-Path ([IO.Path]::GetTempPath()) ('arbor-fresh-' + [Guid]::NewGuid().ToString('N').Substring(0, 8)) }
    New-Item -ItemType Directory -Force -Path $sandboxRoot | Out-Null
    foreach ($state in 'clean', 'existing-launcher', 'many-mods', 'no-launcher') {
        Write-Host "== state: $state"
        $base = Join-Path $sandboxRoot "$state [first run]"
        $app = Join-Path $base 'Arbor Folder'
        $links = Join-Path $base 'shortcuts'
        $profiles = Join-Path $base 'launcher\launcher_profiles.json'
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $profiles), $links | Out-Null
        $others = [ordered]@{}
        if ($state -ne 'no-launcher') {
            $count = if ($state -eq 'existing-launcher') { 40 } else { 1 }
            for ($i = 0; $i -lt $count; $i++) { $others["other$i"] = [pscustomobject]@{ name = "Other $i"; type = 'custom'; lastVersionId = "1.$i"; javaArgs = '-Xmx1G' } }
            $doc = [pscustomobject]@{ profiles = [pscustomobject]$others; settings = [pscustomobject]@{ crashAssistance = $true }; version = 3 }
            [IO.File]::WriteAllText($profiles, ($doc | ConvertTo-Json -Depth 16), $Utf8)
        }
        if ($state -eq 'many-mods') {
            $mods = Join-Path $app 'client-game\mods'
            New-Item -ItemType Directory -Force -Path $mods | Out-Null
            1..300 | ForEach-Object { [IO.File]::WriteAllText((Join-Path $mods "data-$_.txt"), "x$_") }
            1..40 | ForEach-Object { [IO.File]::WriteAllBytes((Join-Path $mods "mod$_.jar"), [byte[]](1, 2, 3, $_)) }
        }
        $beforeOthers = if (Test-Path -LiteralPath $profiles) { ([IO.File]::ReadAllText($profiles, $Utf8) | ConvertFrom-Json).profiles | ConvertTo-Json -Depth 16 } else { $null }
        $failure = $null
        try { Install-Arbor $src $app @($links) $profiles $false } catch { $failure = $_.Exception.Message }
        if ($state -eq 'no-launcher') {
            & $check 'install says to open the launcher first (plain words)' ([bool]($failure -match 'Open the Minecraft Launcher once')) $failure
            & $check 'nothing but Arbor files created for a launcher that does not exist' (-not (Test-Path -LiteralPath $profiles))
            continue
        }
        & $check 'install finished without an error' (-not $failure) $failure
        if ($failure) { continue }
        $rec = Read-InstallRecord $app
        & $check 'install record exists and lists the agent and bridge' ([bool]($rec -and @($rec.files | Where-Object { $_.path -in 'arbor-agent.jar', 'arbor-bridge.jar' }).Count -eq 2))
        $bad = @($rec.files | Where-Object { (Get-Sha256 (Join-Path $app $_.path)) -ne $_.sha256 })
        & $check 'every recorded file matches its sha256' ($bad.Count -eq 0) ($bad.path -join ', ')
        $data = Read-Profiles $profiles
        $p = $data.profiles.$ProfileKey
        & $check 'launcher has the Arbor installation for 26.3' ([bool]($p -and $p.lastVersionId -eq $GameVersion))
        & $check 'its game folder is inside the Arbor folder' ([bool]($p -and $p.gameDir -eq (Join-Path $app 'client-game')))
        & $check 'its JVM arguments carry the agent, quoted because the path has spaces' ([bool]($p -and "$($p.javaArgs)".Contains('"-javaagent:') -and "$($p.javaArgs)".Contains('arbor-agent.jar')))
        $agentOk = $false
        if ($p -and "$($p.javaArgs)" -match '-javaagent:(.+?)arbor-agent\.jar=') { $agentOk = Test-Path -LiteralPath ($Matches[1] + 'arbor-agent.jar') }
        & $check 'the agent path in the arguments exists' $agentOk
        $now = $data.profiles | ConvertTo-Json -Depth 16
        $afterOthers = (($data.profiles.PSObject.Properties | Where-Object { $_.Name -ne $ProfileKey } | ForEach-Object { $_ }) | Measure-Object).Count
        & $check 'the launcher kept its other installations' ($afterOthers -eq $others.Count) "$afterOthers of $($others.Count)"
        $t0 = Get-Date
        $listed = @(Get-ClientMods $app)
        & $check 'the mod list reads fast and has one line per jar' (($listed.Count -eq $(if ($state -eq 'many-mods') { 40 } else { 0 })) -and (((Get-Date) - $t0).TotalSeconds -lt 20)) "$($listed.Count) lines"
        $shortcut = Join-Path $links 'Arbor.lnk'
        & $check 'the shortcut exists' (Test-Path -LiteralPath $shortcut)
        $again = $null
        try { Install-Arbor $src $app @($links) $profiles $false } catch { $again = $_.Exception.Message }
        & $check 'a second install changes nothing it should not (no error, still one Arbor installation)' (-not $again -and @((Read-Profiles $profiles).profiles.PSObject.Properties | Where-Object { $_.Name -eq $ProfileKey }).Count -eq 1) $again
        if ($state -eq 'many-mods') {
            & $check 'client mods were backed up (copy only, originals still there)' ((Test-Path -LiteralPath (Join-Path $app 'client-game\mods\mod1.jar')) -and @(Get-ChildItem -LiteralPath $app -Recurse -Filter 'mod1.jar' -File).Count -ge 2)
        }
        Uninstall-Arbor $app @($links) $profiles
        $after = (Read-Profiles $profiles).profiles
        & $check 'uninstall removed only the Arbor installation' (-not $after.PSObject.Properties[$ProfileKey] -and @($after.PSObject.Properties).Count -eq $others.Count)
        & $check 'uninstall removed the shortcut' (-not (Test-Path -LiteralPath $shortcut))
        & $check 'uninstall kept the Arbor folder and the mods' ((Test-Path -LiteralPath (Join-Path $app 'arbor-agent.jar')) -and (($state -ne 'many-mods') -or (Test-Path -LiteralPath (Join-Path $app 'client-game\mods\mod40.jar'))))
    }
    Write-Host "Sandbox: $sandboxRoot"
    if ($script:FreshFails -eq 0) { Write-Host 'FRESH MACHINE TEST: all checks passed' } else { Write-Host "FRESH MACHINE TEST: $($script:FreshFails) check(s) FAILED" }
    return $script:FreshFails
}

try {
    if ($FreshMachineTest) {
        $n = Invoke-FreshMachineTest $PSScriptRoot $SandboxDir
        if ($n -ne 0) { exit 5 }
    } elseif ($Install) {
        Install-Arbor $PSScriptRoot $InstallTo $ShortcutDirs $ProfilesPath (-not $NoLaunch)
    } elseif ($Uninstall) {
        if (Test-LauncherRunning) { Say 'Close the Minecraft Launcher first, then run the uninstall again.' 'Warning'; exit 3 }
        Uninstall-Arbor $InstallTo $ShortcutDirs $ProfilesPath
        Say "Arbor's launcher installation and shortcuts are removed. Your Arbor folder ($InstallTo, with its worlds and mod data) is kept; delete it yourself if you no longer want it."
    } elseif ($RestoreBackup) {
        if (Test-LauncherRunning) { Say 'Close the Minecraft Launcher first, then run the restore again.' 'Warning'; exit 3 }
        if (-not (Restore-Profiles $InstallTo $ProfilesPath)) { exit 4 }
    } else {
        $shown = $false
        if (-not ($NoSplash -or $NoLaunch -or $Quiet)) { $shown = Show-Splash $PSScriptRoot }
        if (-not $shown) { Invoke-Launch $PSScriptRoot }
    }
    if ($script:LaunchExit -ne 0) { exit $script:LaunchExit }
} catch {
    Say "Arbor could not start: $($_.Exception.Message)" 'Error'
    exit 1
}
