# Prints the exact JVM argument for the official Minecraft Launcher's installation settings.
# Same output as arbor-launcher-args.py (that one is unit-tested; this one is the no-Python
# version for Windows). Nothing is written or edited: launcher_profiles.json is never touched.
#
#   powershell -ExecutionPolicy Bypass -File .\arbor-launcher-args.ps1
#   powershell -ExecutionPolicy Bypass -File .\arbor-launcher-args.ps1 -GameDir "$env:APPDATA\.minecraft"
#
# -InstallFolder  where arbor-agent.jar is (default: this script's folder)
# -GameDir        the installation's "Game directory" (default <InstallFolder>\client-game)
param(
    [string]$InstallFolder = $PSScriptRoot,
    [string]$GameDir = ""
)
$install = $InstallFolder.TrimEnd('\', '/')
if (-not $GameDir) { $GameDir = Join-Path $install 'client-game' }
$jar = Join-Path $install 'arbor-agent.jar'
$mods = Join-Path ($GameDir.TrimEnd('\', '/')) 'mods'
foreach ($p in @($jar, $mods)) {
    if ($p.Contains('"')) { Write-Error "The path contains a quote: $p"; exit 2 }
}
if ($jar.Contains('=')) { Write-Error "The install folder path contains '=': $jar"; exit 2 }
if (-not (Test-Path -LiteralPath $jar)) { Write-Warning "arbor-agent.jar not found at $jar" }
$value = "-javaagent:$jar=$mods"
if ($value -match '\s') {
    Write-Output ('"' + $value + '"')
    Write-Warning "The path has a space; a path without spaces, such as C:\Arbor, is the safest choice."
} else {
    Write-Output $value
}
Write-Host "Mods folder (create it, put client mods in it): $mods"
Write-Host "arbor-bridge.jar must sit next to $jar"
