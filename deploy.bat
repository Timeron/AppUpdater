@echo off
rem ===========================================================================
rem  deploy.bat - buduje AppUpdater jako aplikacje Windows (.exe) w paczce .zip
rem ===========================================================================
rem
rem  Uzycie:
rem    deploy.bat            buduje biezaca wersje z pom.xml
rem    deploy.bat patch      podnosi wersje 1.2.3 -> 1.2.4 i buduje
rem    deploy.bat minor      podnosi wersje 1.2.3 -> 1.3.0 i buduje
rem    deploy.bat major      podnosi wersje 1.2.3 -> 2.0.0 i buduje
rem    deploy.bat 1.5.0      ustawia wersje 1.5.0 (musi byc wyzsza) i buduje
rem
rem  Wynik (X.Y.Z = wersja z pom.xml):
rem    target\release\AppUpdater\                 - gotowy folder aplikacji
rem        AppUpdater.exe                         - plik uruchomieniowy (z ikona; bez wersji
rem                                                 w nazwie, wiec skroty dzialaja po aktualizacji)
rem        AppUpdaterAgent.exe                    - agent powiadomien (oszczedne ustawienia Javy,
rem                                                 packaging\AppUpdaterAgent.properties)
rem        app\, runtime\                         - aplikacja + wbudowana Java
rem        appupdater.properties                  - opis dla AppUpdatera
rem        appupdater\icon.png                    - ikona widoczna w AppUpdaterze
rem        appupdater\instrukcja.md               - instrukcja (przycisk "Instrukcja")
rem    target\release\AppUpdater-X.Y.Z.zip        - paczka do rozpakowania
rem    %RELEASES_DIR%\AppUpdater-X.Y.Z.zip        - kopia paczki we wspolnym folderze wydan
rem                                                 (domyslnie C:\__Programowanie\__Projekty\__Releases;
rem                                                 zmienna srodowiskowa RELEASES_DIR zmienia folder)
rem
rem  Zip zawiera folder AppUpdater\ - rozpakuj go np. do C:\Aplikacje\
rem  i uruchom AppUpdater.exe. Na docelowym komputerze NIE trzeba
rem  instalowac Javy (jest wbudowana w folder runtime\).
rem
rem  Publikacja: okno "Publikowanie" w AppUpdaterze (wskaz folder RELEASES_DIR)
rem  albo recznie przez SFTP do /files/AppUpdater/. Zainstalowane AppUpdatery
rem  zobacza nowa wersje i zaktualizuja sie same.
rem
rem  Wymagania (tylko na komputerze, na ktorym budujesz):
rem    - JDK 22+ z jpackage (JAVA_HOME albo jpackage w PATH)
rem    - Windows 10/11 (tar.exe do tworzenia zip)
rem ===========================================================================

setlocal EnableExtensions
cd /d "%~dp0"

set "APP_NAME=AppUpdater"
set "MAIN_MODULE=com.timeron.appupdater/com.timeron.appupdater.Launcher"
set "RELEASE_DIR=target\release"
set "ICON=packaging\AppUpdater.ico"
set "APP_ICON_PNG=src\main\resources\com\timeron\appupdater\icons\icon-256.png"
set "APP_MANUAL=packaging\instrukcja.md"
set "VERSION_PS1=%~dp0packaging\version.ps1"
set "TAR=%SystemRoot%\System32\tar.exe"
if not defined RELEASES_DIR set "RELEASES_DIR=C:\__Programowanie\__Projekty\__Releases"
set "BUMP=%~1"

if /i "%BUMP%"=="/?" goto :usage
if /i "%BUMP%"=="-h" goto :usage
if /i "%BUMP%"=="help" goto :usage

rem --- narzedzia ------------------------------------------------------------
set "JPACKAGE=jpackage"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\jpackage.exe" set "JPACKAGE=%JAVA_HOME%\bin\jpackage.exe"
"%JPACKAGE%" --version >nul 2>&1
if errorlevel 1 (
    echo [BLAD] Nie znaleziono jpackage. Zainstaluj JDK 22+ i ustaw JAVA_HOME.
    goto :fail
)
if not exist "%TAR%" (
    echo [BLAD] Nie znaleziono %TAR% ^(wymagany Windows 10 lub nowszy^).
    goto :fail
)
if not exist "%ICON%" (
    echo [BLAD] Brak ikony %ICON%. Wygeneruj ja: java skrypty\ikona\GenerujIkone.java
    goto :fail
)

rem --- 1. testy JUnit - przed zmiana wersji, zeby nieudany test jej nie zmienial
echo.
echo [1/6] Testy JUnit (Maven)...
call "%~dp0mvnw.cmd" -B -q clean test
if errorlevel 1 (
    echo.
    echo [BLAD] Testy nie przeszly - szczegoly powyzej i w target\surefire-reports.
    echo        Wersja w pom.xml nie zostala zmieniona.
    goto :fail
)
echo        Testy przeszly.

rem --- wersja ---------------------------------------------------------------
if "%BUMP%"=="" goto :read_version
echo Zmiana wersji w pom.xml: %BUMP%
powershell -NoProfile -ExecutionPolicy Bypass -File "%VERSION_PS1%" -Bump "%BUMP%" >nul
if errorlevel 1 goto :fail
set "BUMPED=1"

:read_version
set "VERSION="
for /f "usebackq delims=" %%v in (`powershell -NoProfile -ExecutionPolicy Bypass -File "%VERSION_PS1%"`) do set "VERSION=%%v"
if not defined VERSION (
    echo [BLAD] Nie udalo sie odczytac wersji z pom.xml.
    goto :fail
)
echo %VERSION%| findstr /r "^[0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*$" >nul
if errorlevel 1 (
    echo [BLAD] Wersja "%VERSION%" w pom.xml musi miec postac X.Y.Z ^(same liczby, np. 1.0.0^).
    goto :fail
)
rem nazwa paczki zawiera wersje (wymog serwera), nazwa .exe - nie (stale skroty)
set "PACKAGE_NAME=%APP_NAME%-%VERSION%"
echo === Buduje %APP_NAME% %VERSION% ===

rem --- 2. kompilacja i zaleznosci (testy juz przeszly w kroku 1) ---------------
echo.
echo [2/6] Kompilacja (Maven)...
call "%~dp0mvnw.cmd" -B -q clean package -DskipTests dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=target/libs
if errorlevel 1 (
    echo [BLAD] Budowanie Maven nie powiodlo sie.
    goto :fail
)

rem --- 3. jpackage: .exe + wbudowana Java + ikona ---------------------------
rem Opcje Javy okna (pomiar w 1.0.15: pamiec prywatna 196 -> 121 MB, 53 -> 36 watkow, CPU startu o polowe):
rem   SerialGC + -Xms16m -Xmx256m + Min/MaxHeapFreeRatio - mala sterta oddawana systemowi,
rem   TieredStopAtLevel=1 - tylko kompilator C1, -Xss512k - mniejsze stosy watkow.
rem Agent ma wlasne, jeszcze oszczedniejsze opcje w packaging\AppUpdaterAgent.properties.
echo.
echo [3/6] Tworzenie aplikacji .exe (jpackage)...
"%JPACKAGE%" --type app-image ^
    --name "%APP_NAME%" ^
    --app-version "%VERSION%" ^
    --vendor "Timeron" ^
    --description "AppUpdater - aktualizacja aplikacji z serwera" ^
    --icon "%ICON%" ^
    --java-options "--enable-native-access=com.timeron.appupdater" ^
    --java-options "-XX:+UseSerialGC -Xms16m -Xmx256m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:TieredStopAtLevel=1 -Xss512k" ^
    --module-path "target\%APP_NAME%-%VERSION%.jar;target\libs" ^
    --module "%MAIN_MODULE%" ^
    --add-launcher "AppUpdaterAgent=packaging\AppUpdaterAgent.properties" ^
    --dest "target\jpackage"
if errorlevel 1 (
    echo [BLAD] jpackage nie powiodl sie.
    goto :fail
)

rem --- 4. folder wydania + appupdater.properties ----------------------------
echo.
echo [4/6] Przygotowanie folderu %RELEASE_DIR%\%APP_NAME% ...
if exist "%RELEASE_DIR%" rmdir /s /q "%RELEASE_DIR%"
mkdir "%RELEASE_DIR%"
move "target\jpackage\%APP_NAME%" "%RELEASE_DIR%\%APP_NAME%" >nul
if errorlevel 1 (
    echo [BLAD] Nie udalo sie przeniesc folderu aplikacji.
    goto :fail
)
rem ikona dla AppUpdatera (lista aplikacji, Publikowanie) - osobny folder appupdater\
mkdir "%RELEASE_DIR%\%APP_NAME%\appupdater"
copy /y "%APP_ICON_PNG%" "%RELEASE_DIR%\%APP_NAME%\appupdater\icon.png" >nul
if errorlevel 1 (
    echo [BLAD] Nie udalo sie skopiowac ikony %APP_ICON_PNG%.
    goto :fail
)
copy /y "%APP_MANUAL%" "%RELEASE_DIR%\%APP_NAME%\appupdater\instrukcja.md" >nul
if errorlevel 1 (
    echo [BLAD] Nie udalo sie skopiowac instrukcji %APP_MANUAL%.
    goto :fail
)
> "%RELEASE_DIR%\%APP_NAME%\appupdater.properties" (
    echo name=%APP_NAME%
    echo version=%VERSION%
    echo exe=%APP_NAME%.exe
    echo icon=appupdater/icon.png
    echo manual=appupdater/instrukcja.md
    echo preserve=
)

rem --- 5. zip ---------------------------------------------------------------
echo.
echo [5/6] Pakowanie do %RELEASE_DIR%\%PACKAGE_NAME%.zip ...
"%TAR%" -a -c -f "%RELEASE_DIR%\%PACKAGE_NAME%.zip" -C "%RELEASE_DIR%" "%APP_NAME%"
if errorlevel 1 (
    echo [BLAD] Tworzenie zip nie powiodlo sie.
    goto :fail
)

rem --- 6. kopia do wspolnego folderu wydan ------------------------------------
echo.
echo [6/6] Kopiowanie paczki do %RELEASES_DIR% ...
if not exist "%RELEASES_DIR%" mkdir "%RELEASES_DIR%"
if not exist "%RELEASES_DIR%" (
    echo [BLAD] Nie udalo sie utworzyc folderu %RELEASES_DIR%.
    goto :fail
)
copy /y "%RELEASE_DIR%\%PACKAGE_NAME%.zip" "%RELEASES_DIR%\" >nul
if errorlevel 1 (
    echo [BLAD] Nie udalo sie skopiowac paczki do %RELEASES_DIR%.
    goto :fail
)

echo.
echo ===========================================================================
echo  Gotowe: %APP_NAME% %VERSION%
echo    Folder: %CD%\%RELEASE_DIR%\%APP_NAME%\%APP_NAME%.exe
echo    Paczka: %CD%\%RELEASE_DIR%\%PACKAGE_NAME%.zip
echo    Kopia:  %RELEASES_DIR%\%PACKAGE_NAME%.zip
echo.
echo  Publikacja: AppUpdater -^> Publikowanie (folder %RELEASES_DIR%)
echo              albo recznie przez SFTP do /files/%APP_NAME%/
if defined BUMPED echo  Pamietaj o commicie zmiany wersji w pom.xml.
echo ===========================================================================
endlocal
exit /b 0

:usage
echo Uzycie: deploy.bat [patch ^| minor ^| major ^| X.Y.Z]
echo   bez parametru - buduje biezaca wersje z pom.xml
echo   patch/minor/major - podnosi odpowiednia czesc wersji i buduje
echo   X.Y.Z - ustawia podana wersje (wyzsza niz obecna) i buduje
endlocal
exit /b 0

:fail
echo.
echo Przerwano.
if defined BUMPED echo Uwaga: wersja w pom.xml zostala juz zmieniona na %VERSION%.
endlocal
exit /b 1
