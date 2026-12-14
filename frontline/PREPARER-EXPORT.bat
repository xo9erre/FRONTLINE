@echo off
chcp 65001 >nul
title Preparer l export CurseForge
rem Glisser l export CurseForge (.zip) sur ce fichier. Aucun droit admin.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\preparer_export.ps1" "%~1"
echo.
pause
