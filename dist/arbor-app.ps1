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
# Testing options: -ProfilesPath, -InstallTo, -ShortcutDirs, -NoLaunch, -Quiet (no dialogs),
# -AssumeLauncherClosed (only with a copied -ProfilesPath: skips the running-launcher check).
param(
    [switch]$Install,
    [switch]$Uninstall,
    [string]$ProfilesPath = (Join-Path $env:APPDATA '.minecraft\launcher_profiles.json'),
    [string]$InstallTo = (Join-Path $env:LOCALAPPDATA 'Arbor'),
    [string[]]$ShortcutDirs = @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs')),
    [switch]$NoLaunch,
    [switch]$Quiet,
    [switch]$AssumeLauncherClosed
)
$ErrorActionPreference = 'Stop'
$ProfileKey = 'arbor'
$ProfileName = 'Arbor (Minecraft 26.3)'
$GameVersion = '26.3'
# The launcher's own default JVM arguments; used only when the Arbor installation is created.
$DefaultJavaArgs = '-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M'
$Utf8 = New-Object System.Text.UTF8Encoding $false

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

function Invoke-Launch([string]$appDir) {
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
                exit 3
            }
            if (-not (Close-Launcher)) {
                Say "The Minecraft Launcher did not close. Close it yourself, then click Arbor again." 'Warning'
                exit 3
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

try {
    if ($Install) {
        $src = $PSScriptRoot
        New-Item -ItemType Directory -Force -Path $InstallTo | Out-Null
        foreach ($f in @('arbor-agent.jar', 'arbor-bridge.jar', 'arbor-app.ps1', 'arbor.ico', 'arbor.png', 'README-INSTALL.md', 'LICENSE')) {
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
        Invoke-Launch $PSScriptRoot
    }
} catch {
    Say "Arbor could not start: $($_.Exception.Message)" 'Error'
    exit 1
}
