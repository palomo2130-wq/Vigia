#!/usr/bin/env python3
"""
Vigía - Servidor local GRATIS para tu cámara CAM720 en casa.
Lee el video (RTSP o MJPEG), guarda clips en disco (rotación automática),
reconoce caras con MobileFaceNet (modelo local) y envía avisos a Telegram.

Instalación (una sola vez):
    pip install opencv-python-headless numpy requests

Uso:
    python vigia_server.py --cam "rtsp://USER:PASS@192.168.1.50:554/stream1"
    python vigia_server.py --cam "http://192.168.1.50:8080/video"

Opcional - avisos a Telegram (gratis):
    1. Crea un bot con @BotFather -> /newbot -> copia el token
    2. Escríbele al bot y obtén tu chat_id (https://api.telegram.org/botTOKEN/getUpdates)
    3. Pásalos aquí:
    python vigia_server.py --cam "..." --tg-token "123:ABC" --tg-chat "999999"

La app Android envía las personas a POST http://IP_DEL_PC:8765/personas
y los clips se pueden ver en http://IP_DEL_PC:8765/clips  (solo en tu WiFi / Tailscale).
"""

import argparse, json, os, time, datetime, threading, subprocess, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import cv2
import numpy as np
import requests
try:
    import mss
    import mss.tools
except ImportError:
    mss = None
try:
    import pygetwindow as gw
except ImportError:
    gw = None

BASE = Path(__file__).parent
CLIPS = BASE / "clips"
PERSONAS_FILE = BASE / "personas.json"
MODEL = BASE.parent / "app" / "src" / "main" / "assets" / "mobile_face_net.tflite"
CLIPS.mkdir(exist_ok=True)

personas = []
if PERSONAS_FILE.exists():
    personas = json.loads(PERSONAS_FILE.read_text(encoding="utf-8"))

cfg = {"cam": "", "ventana": "", "tg_token": "", "tg_chat": "", "umbral": 0.42, "dias": 7, "cooldown": 30}

def abrir_ventana(keyword):
    """Captura la ventana del visor CAM720 (ej. 'Balcón') en Windows."""
    if mss is None or gw is None:
        raise RuntimeError("Falta mss o pygetwindow (pip install -r requirements.txt)")
    keywords = [k.strip().lower() for k in keyword.split(",") if k.strip()]
    wins = [w for w in gw.getAllWindows() if any(k in (w.title or "").lower() for k in keywords)]
    if not wins:
        raise RuntimeError(f"No se encontró ninguna ventana con '{keyword}'. Abre el visor CAM720 y deja 'Balcón' visible.")
    w = wins[0]
    # coordenadas clientes aproximadas de la ventana
    left, top, width, height = w.left, w.top, max(w.width, 320), max(w.height, 240)
    return {"left": left, "top": top, "width": width, "height": height}

def leer_frame_ventana(mon, region):
    with mss.mss() as sct:
        img = sct.grab(region)
        arr = np.frombuffer(img.bgra, dtype=np.uint8).reshape(img.height, img.width, 4)
        return cv2.cvtColor(arr, cv2.COLOR_BGRA2BGR)
ultimo_aviso = {}
lock = threading.Lock()

def telegram(texto, foto_path=None):
    if not cfg["tg_token"] or not cfg["tg_chat"]:
        return
    api = f"https://api.telegram.org/bot{cfg['tg_token']}"
    try:
        if foto_path and os.path.exists(foto_path):
            with open(foto_path, "rb") as f:
                requests.post(f"{api}/sendPhoto", data={"chat_id": cfg["tg_chat"], "caption": texto}, files={"photo": f}, timeout=8)
        else:
            requests.post(f"{api}/sendMessage", data={"chat_id": cfg["tg_chat"], "text": texto}, timeout=8)
    except Exception as e:
        print("[Telegram]", e)

def rotar_clips():
    corte = time.time() - cfg["dias"] * 86400
    for f in CLIPS.glob("*.mp4"):
        if f.stat().st_mtime < corte:
            f.unlink()

def main_loop():
    global personas
    cap = None
    region = None
    if cfg["ventana"]:
        print("Modo ventana (CAM720):", cfg["ventana"])
        try:
            region = abrir_ventana(cfg["ventana"])
        except Exception as e:
            print("❌", e); return
    else:
        print("Abriendo cámara:", cfg["cam"])
        cap = cv2.VideoCapture(cfg["cam"])
        if not cap.isOpened():
            print("❌ No se pudo abrir la cámara. Usa --ventana Balcon con el visor CAM720 abierto.")
            return
    # Detector Haar incluido en OpenCV (rápido, sin descargas) para recortar el rostro
    cascade = cv2.CascadeClassifier(cv2.data.haarcascades + "haarcascade_frontalface_default.xml")
    try:
        import tflite_runtime.interpreter as tfl
        interp = tfl.Interpreter(model_path=str(MODEL))
        interp.allocate_tensors()
        det_in = interp.get_input_details()[0]["index"]
        det_out = interp.get_output_details()[0]["index"]
        usar_tfl = True
        print("✅ MobileFaceNet cargado (TFLite)")
    except Exception as e:
        usar_tfl = False
        print("⚠️ Sin tflite_runtime; se usa detección + comparación simple:", e)

    grabando = None
    frame_inicio = None
    while True:
        if cap is not None:
            ok, frame = cap.read()
        else:
            try:
                frame = leer_frame_ventana(None, region); ok = frame is not None
            except Exception:
                ok = False
        if not ok:
            time.sleep(0.5); continue
        gris = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
        caras = cascade.detectMultiScale(gris, 1.1, 4, minSize=(60, 60))
        nombre = "Desconocido"
        if len(caras) > 0 and usar_tfl and personas:
            x, y, w, h = max(caras, key=lambda c: c[2]*c[3])
            cara = cv2.resize(frame[y:y+h, x:x+w], (112, 112))
            rgb = cv2.cvtColor(cara, cv2.COLOR_BGR2RGB).astype(np.float32)
            interp.set_tensor(det_in, rgb.reshape(1, 112, 112, 3))
            interp.invoke()
            emb = interp.get_tensor(det_out)[0].astype(np.float32)
            n = np.linalg.norm(emb) + 1e-6
            emb /= n
            mejor, score = "Desconocido", 0.42
            for p in personas:
                v = np.array(p["embedding"], dtype=np.float32)
                v /= (np.linalg.norm(v) + 1e-6)
                s = float(np.dot(emb, v))
                if s > score:
                    score, mejor = s, p["nombre"]
            nombre = mejor

        ahora = time.time()
        key = nombre
        if nombre != "Desconocido" and ahora - ultimo_aviso.get(key, 0) > cfg["cooldown"]:
            ultimo_aviso[key] = ahora
            stamp = datetime.datetime.now().strftime("%Y%m%d_%H%M%S")
            foto = CLIPS / f"aviso_{nombre}_{stamp}.jpg"
            cv2.imwrite(str(foto), frame)
            telegram(f"✅ Vigía: detectado {nombre}\n{datetime.datetime.now():%Y-%m-%d %H:%M}", str(foto))
            print("Aviso:", nombre)

        # Graba clip continuo de 5 minutos rotativo (H264/MP4 si está disponible, si no AVI/MJPG)
        if grabando is None:
            stamp = datetime.datetime.now().strftime("%Y%m%d_%H%M%S")
            path = CLIPS / f"cam720_{stamp}.mp4"
            fourcc = cv2.VideoWriter_fourcc(*"mp4v")
            fps = (cap.get(cv2.CAP_PROP_FPS) or 15.0) if cap is not None else 12.0
            size = (int(cap.get(cv2.CAP_PROP_FRAME_WIDTH)), int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))) if cap is not None else (region["width"], region["height"])
            grabando = cv2.VideoWriter(str(path), fourcc, fps, size)
            frame_inicio = ahora
        grabando.write(frame)
        if ahora - frame_inicio > 300:
            grabando.release(); grabando = None
            rotar_clips()

class Handler(BaseHTTPRequestHandler):
    def _cors(self):
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")

    def do_OPTIONS(self):
        self.send_response(200); self._cors(); self.end_headers()

    def do_GET(self):
        if self.path.startswith("/clips"):
            archivos = sorted([f.name for f in CLIPS.glob("*")], reverse=True)
            data = json.dumps(archivos).encode()
            self.send_response(200); self._cors(); self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
        elif self.path.startswith("/video/"):
            nombre = os.path.basename(self.path)
            f = CLIPS / nombre
            if f.exists():
                self.send_response(200); self.send_header("Content-Type", "video/mp4")
                self.send_header("Content-Length", str(f.stat().st_size)); self.end_headers()
                with open(f, "rb") as fh: self.wfile.write(fh.read())
            else:
                self.send_response(404); self.end_headers()
        else:
            self.send_response(200); self._cors(); self.end_headers()
            self.wfile.write(b"Vigia OK - servidor local activo")

    def do_POST(self):
        global personas
        if self.path == "/personas":
            n = int(self.headers.get("Content-Length", 0))
            data = self.rfile.read(n)
            try:
                personas = json.loads(data.decode("utf-8"))
                PERSONAS_FILE.write_text(json.dumps(personas, ensure_ascii=False), encoding="utf-8")
                print(f"✅ {len(personas)} personas recibidas desde la app")
                self.send_response(200); self._cors(); self.end_headers()
                self.wfile.write(f"OK {len(personas)}".encode())
            except Exception as e:
                self.send_response(400); self.end_headers(); self.wfile.write(str(e).encode())
        else:
            self.send_response(404); self.end_headers()

    def log_message(self, *args): pass

if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--cam", default="", help="URL RTSP o MJPEG (opcional si usas --ventana)")
    ap.add_argument("--ventana", default="", help="Palabra del título de la ventana CAM720, ej. Balcon")
    ap.add_argument("--tg-token", default="")
    ap.add_argument("--tg-chat", default="")
    ap.add_argument("--puerto", type=int, default=8765)
    ap.add_argument("--dias", type=int, default=7)
    a = ap.parse_args()
    cfg.update(cam=a.cam, ventana=a.ventana, tg_token=a.tg_token, tg_chat=a.tg_chat, dias=a.dias)
    if not a.cam and not a.ventana:
        print("Debes indicar --ventana Balcon o --cam URL"); sys.exit(1)
    threading.Thread(target=main_loop, daemon=True).start()
    print(f"🌐 Servidor en http://0.0.0.0:{a.puerto}  (clips se borran tras {a.dias} días)")
    ThreadingHTTPServer(("0.0.0.0", a.puerto), Handler).serve_forever()
