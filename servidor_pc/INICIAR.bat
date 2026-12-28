@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo ============================================
echo   VIGIA - Servidor local para CAM720
echo ============================================
echo.
if not exist venv (
    echo Creando entorno virtual...
    python -m venv venv
)
call venv\Scripts\activate.bat
pip install -q -r requirements.txt
echo.
set /p CAM="Pega la URL de tu CAM720 (ej. http://192.168.1.50:8080/video): "
python vigia_server.py --cam "%CAM%" --puerto 8765
pause
