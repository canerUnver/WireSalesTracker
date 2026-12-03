@echo off
rem Starts Docker (PostgreSQL + Redis), the backend and the web app. Options: see scripts\dev.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\dev.ps1" %*
