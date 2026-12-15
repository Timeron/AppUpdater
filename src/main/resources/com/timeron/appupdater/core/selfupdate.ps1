# selfupdate.ps1 - podmiana AppUpdatera na nową wersję po jego zamknięciu.
# Uruchamiany automatycznie przez AppUpdater (SelfUpdater.java); po zakończeniu usuwa sam siebie.
#
# 1. czeka, aż proces AppUpdatera (ProcessId) się zakończy, i zamyka agenta powiadomień z tego folderu,
# 2. przenosi bieżący folder (AppDir) do kopii zapasowej (BackupDir),
# 3. przenosi rozpakowaną nową wersję (NewDir) na miejsce AppDir,
# 4. uruchamia nową wersję (NewExe).
# W razie błędu przywraca poprzednią wersję, pokazuje komunikat i uruchamia starą wersję (OldExe).
# Przebieg zapisuje w LogFile.
param(
    [Parameter(Mandatory)] [int] $ProcessId,
    [Parameter(Mandatory)] [string] $AppDir,
    [Parameter(Mandatory)] [string] $NewDir,
    [Parameter(Mandatory)] [string] $BackupDir,
    [Parameter(Mandatory)] [string] $NewExe,
    [Parameter(Mandatory)] [string] $OldExe,
    [Parameter(Mandatory)] [string] $LogFile
)
$ErrorActionPreference = 'Stop'

# Ten sam format co AppLog w programie - wpisy trafiają do wspólnego appupdater.log.
function Write-Log([string] $Message, [string] $Level = 'INFO ') {
    $line = '{0:yyyy-MM-dd HH:mm:ss} {1} [samoaktualizacja] {2}' -f (Get-Date), $Level, $Message
    try {
        Add-Content -LiteralPath $LogFile -Value $line -Encoding UTF8
    } catch {
        # log zajęty przez inny proces - aktualizacja ważniejsza niż wpis
    }
}

# Pliki mogą być zwalniane przez system chwilę po zamknięciu procesu - ponawiamy.
function Invoke-WithRetry([scriptblock] $Action, [string] $What) {
    for ($i = 1; $i -le 40; $i++) {
        try {
            & $Action
            return
        } catch {
            if ($i -eq 40) {
                throw "$What nie powiodło się: $($_.Exception.Message)"
            }
            Start-Sleep -Milliseconds 500
        }
    }
}

$swapped = $false
try {
    Write-Log "Aktualizacja AppUpdatera. Czekam na zamknięcie procesu $ProcessId."
    $deadline = (Get-Date).AddSeconds(60)
    while (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue) {
        if ((Get-Date) -gt $deadline) {
            throw "AppUpdater (PID $ProcessId) nie zamknął się w ciągu 60 sekund."
        }
        Start-Sleep -Milliseconds 300
    }

    # Agent powiadomień (ten sam .exe z --agent) blokowałby folder. Nowa wersja uruchomi go ponownie.
    $prefix = $AppDir.TrimEnd('\') + '\'
    Get-CimInstance Win32_Process |
        Where-Object { $_.ExecutablePath -and $_.ExecutablePath.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase) } |
        ForEach-Object {
            Write-Log "Zamykam proces $($_.ProcessId) z folderu programu (agent powiadomień)"
            Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue
        }

    if (Test-Path -LiteralPath $BackupDir) {
        Write-Log "Usuwam poprzednią kopię zapasową $BackupDir"
        Remove-Item -LiteralPath $BackupDir -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $BackupDir) | Out-Null

    Write-Log "Przenoszę $AppDir -> $BackupDir"
    Invoke-WithRetry { Move-Item -LiteralPath $AppDir -Destination $BackupDir } 'Przeniesienie bieżącej wersji'
    try {
        Write-Log "Przenoszę $NewDir -> $AppDir"
        Invoke-WithRetry { Move-Item -LiteralPath $NewDir -Destination $AppDir } 'Przeniesienie nowej wersji'
    } catch {
        Write-Log "Przywracam poprzednią wersję po błędzie: $($_.Exception.Message)" 'BŁĄD '
        Move-Item -LiteralPath $BackupDir -Destination $AppDir
        throw
    }
    $swapped = $true

    Write-Log "Uruchamiam $NewExe"
    Start-Process -FilePath $NewExe -WorkingDirectory $AppDir
    Write-Log 'Aktualizacja zakończona.'
} catch {
    $message = $_.Exception.Message
    Write-Log $message 'BŁĄD '
    try {
        Add-Type -AssemblyName System.Windows.Forms
        [System.Windows.Forms.MessageBox]::Show(
            "Aktualizacja AppUpdatera nie powiodła się:`n$message`n`nSzczegóły: $LogFile",
            'AppUpdater', 'OK', 'Error') | Out-Null
    } catch {
        # brak interfejsu graficznego - wystarczy log
    }
    if (-not $swapped -and (Test-Path -LiteralPath $OldExe)) {
        Write-Log "Uruchamiam poprzednią wersję $OldExe"
        Start-Process -FilePath $OldExe -WorkingDirectory (Split-Path -Parent $OldExe)
    }
} finally {
    if (Test-Path -LiteralPath $NewDir) {
        Remove-Item -LiteralPath $NewDir -Recurse -Force -ErrorAction SilentlyContinue
    }
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
