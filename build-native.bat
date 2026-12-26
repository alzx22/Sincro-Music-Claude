@echo off
REM ============================================================
REM  Genera la app nativa de Windows (Reproductor.exe)
REM
REM  build-native.bat            -> carpeta portable  (target\native\Reproductor\Reproductor.exe)
REM  build-native.bat installer  -> instalador .exe   (requiere WiX Toolset instalado)
REM
REM  Opcional: pon un icono "app.ico" junto a este archivo.
REM  Requiere internet la primera vez (Maven descarga JavaFX y plugins).
REM ============================================================
setlocal
cd /d "%~dp0"

REM --- Ajusta estas rutas si cambian en tu equipo ---
REM Carpeta donde descomprimiste NetBeans (la que contiene "bin", "java", "platform"...)
set "NB=C:\Users\Alzx\Downloads\netbeans"
set "JDK=C:\Program Files\Java\jdk-25.0.4.1"
set "APP_NAME=Reproductor"
set "APP_VERSION=1.0"

REM Si se abrio con doble clic, esperar una tecla al final para poder leer los mensajes
set "DBL="
echo %cmdcmdline% | find /i "%~0" >nul && set "DBL=1"

REM --- Buscar el JDK (jpackage) ---
if exist "%JDK%\bin\jpackage.exe" goto :jdk_ok
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\jpackage.exe" set "JDK=%JAVA_HOME%"
if exist "%JDK%\bin\jpackage.exe" goto :jdk_ok
for /d %%D in ("C:\Program Files\Java\jdk-*") do if exist "%%~D\bin\jpackage.exe" set "JDK=%%~D"
if exist "%JDK%\bin\jpackage.exe" goto :jdk_ok
echo No encuentro jpackage. Instala un JDK 17 o superior o edita la variable JDK en este archivo.
goto :error
:jdk_ok
set "JAVA_HOME=%JDK%"
echo Usando JDK: %JDK%

REM --- Buscar Maven (el que trae NetBeans, o uno instalado en el PATH) ---
set "MVN="
if exist "%NB%\java\maven\bin\mvn.cmd" set "MVN=%NB%\java\maven\bin\mvn.cmd"
if not defined MVN if exist "%NB%\netbeans\java\maven\bin\mvn.cmd" set "MVN=%NB%\netbeans\java\maven\bin\mvn.cmd"
if not defined MVN where mvn >nul 2>&1 && set "MVN=mvn"
if not defined MVN goto :no_mvn
echo Usando Maven: %MVN%
goto :build

:no_mvn
echo No encuentro Maven. Busque en:
echo   %NB%\java\maven\bin\mvn.cmd
echo   %NB%\netbeans\java\maven\bin\mvn.cmd
echo Edita la variable NB de este archivo para que apunte a la carpeta de NetBeans
echo (la que contiene la carpeta "java"), o instala Maven y agregalo al PATH.
goto :error

:build
echo.
echo [1/3] Compilando y empaquetando el JAR...
call "%MVN%" -q clean package
if errorlevel 1 goto :error

echo [2/3] Preparando carpeta de entrada...
if exist target\dist rmdir /s /q target\dist
mkdir target\dist
copy /y target\reproductor.jar target\dist\ >nul
if errorlevel 1 goto :error

echo [3/3] Creando la app nativa con jpackage...
set "TYPE=app-image"
set "EXTRA="
if /i "%~1"=="installer" set "TYPE=exe"
if /i "%~1"=="installer" set "EXTRA=--win-menu --win-shortcut --win-dir-chooser"
set "ICON="
if exist app.ico set "ICON=--icon app.ico"

"%JDK%\bin\jpackage.exe" --type %TYPE% --name "%APP_NAME%" --app-version %APP_VERSION% ^
  --input target\dist --main-jar reproductor.jar --main-class Launcher ^
  --dest target\native ^
  --add-modules java.se,jdk.unsupported ^
  --java-options "--enable-native-access=ALL-UNNAMED" ^
  %ICON% %EXTRA%
if errorlevel 1 goto :error

echo.
echo Listo. Mira la carpeta target\native
if defined DBL pause
exit /b 0

:error
echo.
echo Algo fallo. Revisa los mensajes de arriba.
if defined DBL pause
exit /b 1
