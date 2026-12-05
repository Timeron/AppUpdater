# version.ps1 - odczyt i zmiana wersji AppUpdatera w pom.xml (uzywane przez deploy.bat)
#
#   powershell -File packaging\version.ps1              -> wypisuje biezaca wersje
#   powershell -File packaging\version.ps1 -Bump patch  -> 1.2.3 -> 1.2.4
#   powershell -File packaging\version.ps1 -Bump minor  -> 1.2.3 -> 1.3.0
#   powershell -File packaging\version.ps1 -Bump major  -> 1.2.3 -> 2.0.0
#   powershell -File packaging\version.ps1 -Bump 1.5.0  -> ustawia 1.5.0 (musi byc wyzsza)
#
# Zmienia tylko <version> projektu (zaraz po <artifactId>AppUpdater</artifactId>),
# zapisuje pom.xml jako UTF-8 bez BOM i wypisuje nowa wersje.
param([string] $Bump = '')
$ErrorActionPreference = 'Stop'

function Fail([string] $Message) {
    [Console]::Error.WriteLine("[BLAD] $Message")
    exit 1
}

$pom = Join-Path $PSScriptRoot '..\pom.xml'
$text = [IO.File]::ReadAllText($pom)
$current = ([xml]$text).project.version

if (-not $Bump) {
    Write-Output $current
    exit 0
}
if ($current -notmatch '^\d+\.\d+\.\d+$') {
    Fail "Wersja '$current' w pom.xml musi miec postac X.Y.Z (same liczby)."
}
$p = $current.Split('.') | ForEach-Object { [int]$_ }
switch -Regex ($Bump) {
    '^major$'          { $new = '{0}.0.0' -f ($p[0] + 1) }
    '^minor$'          { $new = '{0}.{1}.0' -f $p[0], ($p[1] + 1) }
    '^patch$'          { $new = '{0}.{1}.{2}' -f $p[0], $p[1], ($p[2] + 1) }
    '^\d+\.\d+\.\d+$'  { $new = $Bump }
    default            { Fail "Nieznany parametr '$Bump'. Uzyj: patch, minor, major albo X.Y.Z." }
}
if ([version]$new -le [version]$current) {
    Fail "Nowa wersja $new musi byc wyzsza niz obecna $current."
}

$regex = [regex]'(?s)(<artifactId>AppUpdater</artifactId>(?:\s|<!--.*?-->)*<version>)[^<]*(</version>)'
if (-not $regex.IsMatch($text)) {
    Fail 'Nie znaleziono <version> projektu w pom.xml.'
}
$text = $regex.Replace($text, "`${1}$new`${2}", 1)
[IO.File]::WriteAllText($pom, $text, (New-Object System.Text.UTF8Encoding $false))
Write-Output $new
