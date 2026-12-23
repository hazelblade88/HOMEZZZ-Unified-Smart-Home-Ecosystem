@echo off
rem Starts Jarvis Home. The first run creates a private Python environment and installs what it needs.
cd /d "%~dp0"

rem Find Python: the "py" launcher first, then "python". The Microsoft Store shortcut does not count.
set "PY="
py -3 --version >nul 2>nul && set "PY=py -3"
if not defined PY (
  python --version >nul 2>nul && set "PY=python"
)
if not defined PY (
  echo.
  echo Python is not installed, or Windows is only showing the Microsoft Store shortcut.
  echo.
  echo Fix: install Python 3.12 from https://www.python.org/downloads/
  echo      and tick "Add python.exe to PATH" on the first screen. Then run this file again.
  echo.
  pause
  exit /b 1
)

if not exist ".venv\Scripts\python.exe" (
  echo Setting up for the first time, this takes a minute...
  %PY% -m venv .venv
  if errorlevel 1 (
    echo Could not create the Python environment. Install Python 3.10 or newer and try again.
    pause
    exit /b 1
  )
)
".venv\Scripts\python.exe" -m pip install -q -r requirements.txt
if errorlevel 1 (
  echo Installing the packages failed. Check your internet connection and try again.
  pause
  exit /b 1
)
".venv\Scripts\python.exe" server.py
pause
