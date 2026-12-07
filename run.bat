@echo off
REM Chay nhanh FitShoes.
REM   run.bat         -> chay file jar da build (nhanh); chua co jar thi tu build
REM   run.bat build   -> build lai jar (sau khi sua code) roi chay
REM Ket noi MySQL lay tu file .env (DB_HOST, DB_PORT, DB_USERNAME, DB_PASSWORD...).
cd /d "%~dp0"
set "JAR=target\fitshoes-1.0.0.jar"

REM Maven: uu tien ban cai trong %USERPROFILE%\tools (may cu), neu khong co thi dung "mvn" trong PATH
set "MVN=%USERPROFILE%\tools\apache-maven-3.9.9\bin\mvn.cmd"
if not exist "%MVN%" set "MVN=mvn"

REM MySQL rieng cua du an (cong 3307) - chi co tren may cu. May moi: dung MySQL da cai, khai bao trong .env
set "MYSQL_INI=%USERPROFILE%\tools\mysql-fitshoes\my.ini"
if not exist "%MYSQL_INI%" goto mysql_done
netstat -ano | findstr /r /c:":3307 .*LISTENING" >nul
if errorlevel 1 (
  echo [1/2] Dang bat MySQL cong 3307...
  start "" /b "C:\AppServ\MySQL\bin\mysqld.exe" --defaults-file="%MYSQL_INI%"
  timeout /t 5 /nobreak >nul
) else (
  echo [1/2] MySQL cong 3307 da chay.
)
:mysql_done

if not exist ".env" (
  echo [!] Chua co file .env - hay sao chep .env.example thanh .env va dien DB_PASSWORD, JWT_SECRET.
  pause
  exit /b 1
)

if /i "%~1"=="build" goto build
if not exist "%JAR%" goto build
goto start

:build
echo Dang build jar...
call "%MVN%" -q clean package -DskipTests
if errorlevel 1 ( echo Build that bai. & pause & exit /b 1 )

:start
echo [2/2] Dang chay FitShoes tai http://localhost:8081 ...
start "" http://localhost:8081
java -jar "%JAR%"
pause
