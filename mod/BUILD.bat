@echo off
setlocal
cd /d "%~dp0"
for /d %%J in ("%ProgramFiles%\Eclipse Adoptium\jdk-25*") do if exist "%%~fJ\bin\java.exe" set "JAVA_HOME=%%~fJ"
if not defined JAVA_HOME (
  for /d %%J in ("%ProgramFiles%\Eclipse Adoptium\jdk-21*") do if exist "%%~fJ\bin\java.exe" set "JAVA_HOME=%%~fJ"
)
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
where java >nul 2>nul
if errorlevel 1 (
  echo Java 21 or newer was not found. Install a JDK and add java to PATH.
  pause
  exit /b 1
)
for /f "tokens=3" %%V in ('java -version 2^>^&1 ^| findstr /i "version"') do set "JAVA_VERSION=%%~V"
for /f "tokens=1 delims=.-+" %%V in ("%JAVA_VERSION%") do set "JAVA_MAJOR=%%V"
if not defined JAVA_MAJOR (
  echo Could not determine the Java version. Install JDK 21 or newer.
  pause
  exit /b 1
)
if %JAVA_MAJOR% LSS 21 (
  echo Java 21 or newer is required. Detected Java %JAVA_VERSION%.
  pause
  exit /b 1
)
echo Building Rex Client with Java %JAVA_VERSION%...
call gradlew.bat build --no-configuration-cache
if errorlevel 1 (
  echo BUILD FAILED
  pause
  exit /b 1
)
if not exist "build\libs\rexclient-2.1.0.jar" (
  echo Could not find build\libs\rexclient-2.1.0.jar
  echo Check the Gradle build output above.
  pause
  exit /b 1
)
copy /y "build\libs\rexclient-2.1.0.jar" ".\rexclient-2.1.0.jar"
echo DONE: rexclient-2.1.0.jar
pause
endlocal
