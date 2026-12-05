@echo off
rem ===========================================================================
rem  deploy.bat - buduje AppUpdater jako aplikacje Windows (.exe) w paczce .zip
rem ===========================================================================
rem
rem  Wynik (X.Y.Z = wersja z pom.xml):
rem    target\release\AppUpdater\                 - gotowy folder aplikacji
rem        AppUpdater-X.Y.Z.exe                   - plik uruchomieniowy
rem        app\, runtime\                         - aplikacja + wbudowana Java
rem        appupdater.properties                  - opis dla AppUpdatera
rem    target\release\AppUpdater-X.Y.Z.zip        - paczka do rozpakowania
rem
rem  Zip zawiera folder AppUpdater\ - rozpakuj go np. do C:\Aplikacje\
rem  i uruchom AppUpdater-X.Y.Z.exe. Na docelowym komputerze NIE trzeba
rem  instalowac Javy (jest wbudowana w folder runtime\).
rem
rem  Wymagania (tylko na komputerze, na ktorym budujesz):
rem    - JDK 21+ z jpackage (JAVA_HOME albo jpackage w PATH)
rem    - Windows 10/11 (tar.exe do tworzenia zip)
rem
rem  Nowe wydanie: podnies <version> w pom.xml (tylko liczby X.Y.Z),
rem  uruchom deploy.bat, wgraj zip na serwer do /files/AppUpdater/.
rem ===========================================================================

setlocal EnableExtensions
cd /d "%~dp0"

set "APP_NAME=AppUpdater"
set "MAIN_MODULE=com.timeron.appupdater/com.timeron.appupdater.Launcher"
set "RELEASE_DIR=target\release"
set "TAR=%SystemRoot%\System32\tar.exe"

rem --- jpackage -------------------------------------------------------------
set "JPACKAGE=jpackage"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\jpackage.exe" set "JPACKAGE=%JAVA_HOME%\bin\jpackage.exe"
"%JPACKAGE%" --version >nul 2>&1
if errorlevel 1 (
    echo [BLAD] Nie znaleziono jpackage. Zainstaluj JDK 21+ i ustaw JAVA_HOME.
    goto :fail
)
if not exist "%TAR%" (
    echo [BLAD] Nie znaleziono %TAR% ^(wymagany Windows 10 lub nowszy^).
    goto :fail
)

rem --- wersja z pom.xml -----------------------------------------------------
set "VERSION="
for /f "usebackq delims=" %%v in (`powershell -NoProfile -Command "([xml](Get-Content -Raw 'pom.xml')).project.version"`) do set "VERSION=%%v"
if not defined VERSION (
    echo [BLAD] Nie udalo sie odczytac wersji z pom.xml.
    goto :fail
)
echo %VERSION%| findstr /r "^[0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*$" >nul
if errorlevel 1 (
    echo [BLAD] Wersja "%VERSION%" w pom.xml musi miec postac X.Y.Z ^(same liczby, np. 1.0.0^).
    goto :fail
)
set "EXE_NAME=%APP_NAME%-%VERSION%"
echo === Buduje %APP_NAME% %VERSION% ===

rem --- 1. kompilacja, testy, zaleznosci -------------------------------------
echo.
echo [1/4] Kompilacja i testy (Maven)...
call "%~dp0mvnw.cmd" -B -q clean package dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=target/libs
if errorlevel 1 (
    echo [BLAD] Budowanie Maven nie powiodlo sie.
    goto :fail
)

rem --- 2. jpackage: .exe + wbudowana Java -----------------------------------
echo.
echo [2/4] Tworzenie aplikacji .exe (jpackage)...
"%JPACKAGE%" --type app-image ^
    --name "%EXE_NAME%" ^
    --app-version "%VERSION%" ^
    --vendor "Timeron" ^
    --description "AppUpdater - aktualizacja aplikacji z serwera" ^
    --module-path "target\%APP_NAME%-%VERSION%.jar;target\libs" ^
    --module "%MAIN_MODULE%" ^
    --dest "target\jpackage"
if errorlevel 1 (
    echo [BLAD] jpackage nie powiodl sie.
    goto :fail
)

rem --- 3. folder wydania + appupdater.properties ----------------------------
echo.
echo [3/4] Przygotowanie folderu %RELEASE_DIR%\%APP_NAME% ...
if exist "%RELEASE_DIR%" rmdir /s /q "%RELEASE_DIR%"
mkdir "%RELEASE_DIR%"
move "target\jpackage\%EXE_NAME%" "%RELEASE_DIR%\%APP_NAME%" >nul
if errorlevel 1 (
    echo [BLAD] Nie udalo sie przeniesc folderu aplikacji.
    goto :fail
)
> "%RELEASE_DIR%\%APP_NAME%\appupdater.properties" (
    echo name=%APP_NAME%
    echo version=%VERSION%
    echo exe=%EXE_NAME%.exe
    echo preserve=
)

rem --- 4. zip ---------------------------------------------------------------
echo.
echo [4/4] Pakowanie do %RELEASE_DIR%\%EXE_NAME%.zip ...
"%TAR%" -a -c -f "%RELEASE_DIR%\%EXE_NAME%.zip" -C "%RELEASE_DIR%" "%APP_NAME%"
if errorlevel 1 (
    echo [BLAD] Tworzenie zip nie powiodlo sie.
    goto :fail
)

echo.
echo ===========================================================================
echo  Gotowe: %APP_NAME% %VERSION%
echo    Folder: %CD%\%RELEASE_DIR%\%APP_NAME%\%EXE_NAME%.exe
echo    Paczka: %CD%\%RELEASE_DIR%\%EXE_NAME%.zip
echo.
echo  Publikacja: wgraj zip przez SFTP do /files/%APP_NAME%/
echo ===========================================================================
endlocal
exit /b 0

:fail
echo.
echo Przerwano.
endlocal
exit /b 1
