@echo off
setlocal
set "GRADLE_VERSION=9.6.0"
set "BASE=%USERPROFILE%\.gradle\aetheris-gradle"
set "DIST=%BASE%\gradle-%GRADLE_VERSION%"
if exist "%DIST%\bin\gradle.bat" (
  call "%DIST%\bin\gradle.bat" %*
  exit /b %ERRORLEVEL%
)
if not exist "%BASE%" mkdir "%BASE%"
set "ZIP=%BASE%\gradle-%GRADLE_VERSION%-bin.zip"
powershell -NoProfile -ExecutionPolicy Bypass -Command "Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip' -OutFile '%ZIP%'"
if errorlevel 1 exit /b 1
powershell -NoProfile -ExecutionPolicy Bypass -Command "Expand-Archive -Path '%ZIP%' -DestinationPath '%BASE%' -Force"
if errorlevel 1 exit /b 1
call "%DIST%\bin\gradle.bat" %*
exit /b %ERRORLEVEL%
