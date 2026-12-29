@echo off
setlocal
pushd "%~dp0" || exit /b 1
echo Building both desktop demos. See BuildDesktopDemos.log for details.
powershell.exe -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File ".\publish-desktop.ps1" >BuildDesktopDemos.log 2>&1
set "result=%ERRORLEVEL%"
if "%result%"=="0" (
    echo Build succeeded. Open the output folder for the two ZIP packages.
    start "" explorer.exe "%~dp0output"
) else (
    echo Build failed. Please check BuildDesktopDemos.log.
    start "" notepad.exe "%~dp0BuildDesktopDemos.log"
)
popd
pause
exit /b %result%
