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
    [switch]$AssumeLauncherClosed
)
$ErrorActionPreference = 'Stop'
$ProfileKey = 'arbor'
$ProfileName = 'Arbor (Minecraft 26.3)'
$GameVersion = '26.3'
# The launcher's own default JVM arguments; used only when the Arbor installation is created.
$DefaultJavaArgs = '-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M'
$Utf8 = New-Object System.Text.UTF8Encoding $false
$script:LaunchExit = 0

function Say([string]$text, [string]$kind = 'Information') {
    Write-Host $text
    if ($Quiet) { return }
    Add-Type -AssemblyName System.Windows.Forms
    [void][System.Windows.Forms.MessageBox]::Show($text, 'Arbor', 'OK', $kind)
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

function Write-Profiles([string]$path, $data) {
    $json = $data | ConvertTo-Json -Depth 64
    $null = $json | ConvertFrom-Json   # refuse to write anything that does not parse back
    $tmp = "$path.arbor-tmp"
    [IO.File]::WriteAllText($tmp, $json, $Utf8)
    $pristine = "$path.before-arbor"
    if (-not (Test-Path -LiteralPath $pristine)) { Copy-Item -LiteralPath $path -Destination $pristine }
    [IO.File]::Replace($tmp, $path, "$path.arbor-backup")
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
function Invoke-Launch([string]$appDir) {
    $script:LaunchExit = 0
    if (-not (Test-Path -LiteralPath (Join-Path $appDir 'arbor-agent.jar'))) { throw "arbor-agent.jar is missing in $appDir" }
    if (-not (Test-Path -LiteralPath (Join-Path $appDir 'arbor-bridge.jar'))) { throw "arbor-bridge.jar is missing in $appDir" }
    New-Item -ItemType Directory -Force -Path (Join-Path $appDir 'client-game\mods') | Out-Null
    $data = Read-Profiles $ProfilesPath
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
            $data = Read-Profiles $ProfilesPath # the launcher saved its list on the way out
        }
    }
    if (-not $running) {
        Set-ArborProfile $data $appDir
        Write-Profiles $ProfilesPath $data
    }
    if (-not $NoLaunch) { Start-Launcher }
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

try {
    if ($Install) {
        $src = $PSScriptRoot
        New-Item -ItemType Directory -Force -Path $InstallTo | Out-Null
        foreach ($f in @('arbor-agent.jar', 'arbor-bridge.jar', 'arbor-app.ps1', 'arbor.ico', 'arbor.png', 'arbor_splash_banner.png', 'arbor_splash_bg.png', 'ART-LICENSE.txt', 'VERSION.txt', 'README-INSTALL.md', 'LICENSE')) {
            $from = Join-Path $src $f
            if (Test-Path -LiteralPath $from) {
                if ((Resolve-Path -LiteralPath $from).Path -ne (Join-Path (Resolve-Path -LiteralPath $InstallTo).Path $f)) {
                    Copy-Item -LiteralPath $from -Destination $InstallTo -Force
                }
            } elseif ($f -like 'arbor-*.jar' -or $f -eq 'arbor-app.ps1') { throw "$f is missing in $src" }
        }
        foreach ($d in $ShortcutDirs) { New-Shortcut $d $InstallTo }
        Write-Host "Arbor installed in $InstallTo. Client mods go in $(Join-Path $InstallTo 'client-game\mods')."
        Invoke-Launch $InstallTo
    } elseif ($Uninstall) {
        if (Test-LauncherRunning) { Say 'Close the Minecraft Launcher first, then run the uninstall again.' 'Warning'; exit 3 }
        if (Test-Path -LiteralPath $ProfilesPath) {
            $data = Read-Profiles $ProfilesPath
            if ($data.profiles -and $data.profiles.PSObject.Properties[$ProfileKey]) {
                $data.profiles.PSObject.Properties.Remove($ProfileKey)
                Write-Profiles $ProfilesPath $data
            }
        }
        foreach ($d in $ShortcutDirs) { if ($d) { Remove-Item -LiteralPath (Join-Path $d 'Arbor.lnk') -ErrorAction SilentlyContinue } }
        Say "Arbor's launcher installation and shortcuts are removed. Your Arbor folder ($InstallTo, with its worlds and mod data) is kept; delete it yourself if you no longer want it."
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
