@echo off
REM ============================================================
REM  KryonAC - Release build (embeds the anti-tamper manifest)
REM
REM  Runs the standard Maven package, then bakes the SHA-256
REM  integrity manifest into the final shaded JAR so that shipped
REM  plugins self-verify against their exact deployed bytes.
REM
REM  Usage:  build-release.bat
REM ============================================================
setlocal
set "JAVA_HOME=C:\Program Files\Java\jdk-21"
set "MAVEN_OPTS=-Xmx768m -Xms128m -XX:MaxMetaspaceSize=192m"
set "JAVA=%JAVA_HOME%\bin\java.exe"
cd /d "%~dp0"

echo [KryonAC] Packaging...
call mvn clean package -DskipTests -q
if errorlevel 1 (
    echo [KryonAC] Maven package FAILED.
    exit /b 1
)

echo [KryonAC] Embedding tamper manifest...
for %%f in (target\KryonAC-*.jar) do (
    echo %%f | findstr /I /C:"original-" >nul
    if errorlevel 1 (
        "%JAVA%" -cp target\classes com.kryonac.kryonAC.security.TamperManifestBuilder "%%f"
        if errorlevel 1 (
            echo [KryonAC] Manifest embedding FAILED for %%f
            exit /b 1
        )
    )
)

echo.
echo [KryonAC] Release JAR ready: target\KryonAC-*.jar (manifest embedded)
endlocal
