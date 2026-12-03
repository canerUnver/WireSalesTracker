@echo off
rem Stops the apps started by dev.cmd. Add -Docker to also stop PostgreSQL and Redis.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\stop.ps1" %*
