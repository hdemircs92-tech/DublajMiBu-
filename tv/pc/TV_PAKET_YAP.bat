@echo off
chcp 65001 >nul
cd /d "%~dp0"
if exist "%LOCALAPPDATA%\DublajMiBu\python\python.exe" (
  "%LOCALAPPDATA%\DublajMiBu\python\python.exe" TV_PAKET_YAP.py
) else (
  py -3 TV_PAKET_YAP.py || python TV_PAKET_YAP.py
)
pause
