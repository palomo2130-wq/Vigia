# Vigía · CAM720

App Android + servidor local **gratis** para tu cámara **CAM720** en casa (uso personal).

- **Ver** el video de la cámara desde el móvil en tu WiFi (o fuera de casa con Tailscale, gratis).
- **Grabar** clips en tu propio PC (rotación automática a los 7 días → nube propia sin cuota).
- **Reconocer caras** localmente: registras a tu familia con consentimiento y el servidor avisa *«✅ Henry»* o *«⚠️ Desconocido»*.
- **Avisos opcionales a Telegram** (gratis) con foto cuando detecta a alguien registrado.
- **Sin pagar nubes**, sin cuentas obligatorias, sin subir plantillas faciales a terceros.

## Partes

| Carpeta | Qué es |
|---|---|
| `app/` | App Android (Kotlin + Compose + CameraX + ML Kit + MobileFaceNet) |
| `servidor_pc/` | Servidor Python que corre en tu PC y habla con la CAM720 |

## Tu cámara: CAM720 «Balcón» (192.168.1.13)

Esta cámara usa **protocolo P2P propietario** (JOOAN / QACloud): no expone RTSP ni MJPEG abierto en la LAN, pero **sí funciona** con el visor oficial gratuito de Windows.

### 1. Instala el visor oficial de CAM720 para Windows (gratis)
👉 https://use1upgrade.jooancloud.com/vms/rev/CAM720_PC_download.html  
(Página oficial: https://www.jooancam.com/pages/download-cam720app)

Inicia sesión con tu cuenta de la app CAM720 (o modo local) y deja la cámara **«Balcón»** mostrándose en pantalla.

### 2. Arranca el servidor en tu PC
Doble clic en `servidor_pc\INICIAR.bat`. Instala dependencias la primera vez y captura la ventana «Balcón» para **grabar clips, reconocer caras y enviar avisos a Telegram**. El servidor queda en `http://IP_DEL_PC:8765`.

> Si luego conectas otra cámara con URL directa: `python vigia_server.py --cam "http://IP:8080/video"`.

Opcional: avisos a Telegram:
```powershell
python vigia_server.py --ventana "Balcon" --tg-token "TOKEN" --tg-chat "CHAT_ID"
```

### 3. Configura la app
Instala el APK, ve a **Ajustes**:
- **URL de video:** la misma de tu cámara.
- **Servidor:** `http://IP_DEL_PC:8765`

### 4. Registra a tu familia
Pestaña **Registrar** → nombre + captura → **Personas → Enviar rostros al servidor de casa**.
El servidor guarda las plantillas en `personas.json` y las usa para reconocer.

### 5. Ver fuera de casa (opcional, gratis)
Instala **Tailscale** en el PC y en el móvil (inicia sesión con tu cuenta). Luego usa la IP Tailscale del PC (`http://100.x.y.z:8765`) en Ajustes. **No abras el puerto al router**: Tailscale es una VPN privada.

## Privacidad
Coloca un cartel visible donde apunte la cámara: *«Área videovigilada · uso doméstico personal»*. Registra solo a personas que den su consentimiento (Ley 1581 de 2012). No apuntes a zonas privadas de terceros.
Ver [política de privacidad](play/privacy-policy.html). Contacto: **henrygiraldo70@hotmail.com**

## Compilar
```bash
./gradlew assembleRelease
```
