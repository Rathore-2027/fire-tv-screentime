@echo off
setlocal

if "%~1"=="" (
    echo Usage: setup.bat ^<FIRE_TV_IP^>
    echo Example: setup.bat 192.168.1.42
    echo ^(Find IP on Fire TV: Settings -^> My Fire TV -^> About -^> Network^)
    exit /b 1
)

set FIRE_TV_IP=%~1
set PKG=com.screentime.firetv
set APK_PATH=%~dp0ScreenTimeGuard.apk
if not exist "%APK_PATH%" set APK_PATH=%~dp0app\build\outputs\apk\release\app-release.apk

if not exist "%APK_PATH%" (
    echo Error: APK not found. Place ScreenTimeGuard.apk next to this script.
    exit /b 1
)

echo ==^> Connecting to Fire TV at %FIRE_TV_IP%:5555 ...
adb connect %FIRE_TV_IP%:5555
echo     ^(If a prompt appears on your TV screen, check "Always allow" and click OK!^)
timeout /t 2 /nobreak >nul

echo ==^> Installing ScreenTime Guard APK ...
adb -s %FIRE_TV_IP%:5555 install -r "%APK_PATH%"

echo ==^> Granting Usage Access ...
adb -s %FIRE_TV_IP%:5555 shell appops set %PKG% GET_USAGE_STATS allow

echo ==^> Granting Display Over Other Apps ...
adb -s %FIRE_TV_IP%:5555 shell appops set %PKG% SYSTEM_ALERT_WINDOW allow

echo ==^> Exempting from battery optimization ...
adb -s %FIRE_TV_IP%:5555 shell dumpsys deviceidle whitelist +%PKG% >nul 2>&1

echo ==^> Launching ScreenTime Guard ...
adb -s %FIRE_TV_IP%:5555 shell am start -n %PKG%/.ui.MainActivity

echo.
echo Done! Scan the QR code on your TV screen with your phone to finish pairing!
endlocal
