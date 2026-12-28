@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo ============================================
echo   VIGIA - CAM720 "Balcon" (servidor local gratis)
echo ============================================
echo.
echo 1) Abre el visor CAM720 (o "Balcon por USB (scrcpy)") y deja la camara "Balcon" visible.
echo 2) Luego pulsa una tecla para continuar...
pause >nul
if not exist venv (
    echo Creando entorno virtual...
    python -m venv venv
)
call venv\Scripts\activate.bat
pip install -q -r requirements.txt
echo.
python vigia_server.py --ventana "Balcon,scrcpy,CAM720" --puerto 8765
pause
