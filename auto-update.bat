@echo off
title Terrible Client updater
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0auto-update.ps1"
pause
