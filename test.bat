@echo off
REM Chay kiem thu hop trang FitShoes va in bao cao chi tiet (khong can MySQL, khong can bat web).
REM   test.bat                        -> chay toan bo
REM   test.bat OrderServiceTest       -> chay mot lop
REM   test.bat "OrderServiceTest#ao*" -> chay mot nhom ca theo ten
REM Logic nam trong scripts\test.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\test.ps1" "%~1"
exit /b %errorlevel%
