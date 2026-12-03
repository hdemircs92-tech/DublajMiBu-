@echo off
chcp 65001 >nul
cd /d "%~dp0"
if exist "%LOCALAPPDATA%\DublajMiBu\python\python.exe" (
  "%LOCALAPPDATA%\DublajMiBu\python\python.exe" PSN_HESAP_KIMLIGI.py
) else (
  py -3 PSN_HESAP_KIMLIGI.py || python PSN_HESAP_KIMLIGI.py
)
pause
