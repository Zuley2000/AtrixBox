# AtrixBox v17

Servidor en Python y app Android para ver la pantalla de una laptop con Ubuntu, escuchar el audio de una ventana y controlarla con toques desde un **Motorola Atrix MB860 (`olympus`)**, por la red Wi-Fi local.

> ⚠️ **Úsalo solo en una red de confianza.** El servidor no pide contraseña: cualquiera en la misma red puede ver tu pantalla, escuchar el audio y hacer clics. No lo uses en redes públicas o escolares compartidas, y deténlo con `Ctrl+C` al terminar.

## Archivos

| Archivo | Para qué sirve |
|---|---|
| `atrixbox.py` | Servidor principal (puerto 5000) |
| `instalar.sh` | Instala las dependencias en Ubuntu |
| `iniciar.sh` | Muestra la IP y arranca el servidor |
| `AtrixBox.apk` | App para el celular |

## Instalación (laptop Ubuntu, sesión X11)

```bash
git clone https://github.com/Zuley2000/AtrixBox.git
cd AtrixBox
chmod +x instalar.sh iniciar.sh
./instalar.sh
```

## Uso por Wi-Fi

1. Conecta la laptop y el celular a la **misma red Wi-Fi**.
2. Inicia el servidor y deja la terminal abierta:
   ```bash
   ./iniciar.sh
   ```
3. Abre la app **AtrixBox** y escribe la dirección Wi-Fi que aparece, por ejemplo `http://192.168.1.50:5000`.

Para comprobar que responde: `curl http://127.0.0.1:5000` debe mostrar `AtrixBox OK`.

## Instalar la app en el MB860

```bash
adb devices -l
adb install -r AtrixBox.apk
adb shell am start -n com.atrixbox.app/.MainActivity
```

### Si ADB aparece como `unauthorized` (requiere root)

1. En la laptop, envía tu llave pública por Bluetooth:
   ```bash
   cp ~/.android/adbkey.pub /tmp/adbkey.pub
   blueman-sendto /tmp/adbkey.pub
   ```
2. En la terminal del **celular**, como root:
   ```bash
   su
   mkdir -p /data/misc/adb
   cat /sdcard/bluetooth/adbkey.pub > /data/misc/adb/adb_keys
   chmod 644 /data/misc/adb/adb_keys
   chown system:shell /data/misc/adb/adb_keys
   stop adbd
   start adbd
   ```
3. En la laptop:
   ```bash
   adb kill-server
   adb start-server
   adb devices -l
   ```

## Funciones

- Ver la pantalla completa o una ventana específica.
- Control táctil (clic) sobre la ventana elegida.
- Audio de la ventana elegida en el celular.

## Problemas comunes

- **`adb reverse` se queda en `waiting for device`:** requiere Android 5.0 o superior. En el MB860 usa Wi-Fi.
- **`curl: (7) Failed to connect`:** el servidor no está corriendo. Ejecuta `./iniciar.sh`.
- **`Permission denied` con `stop adbd`:** esos comandos van en el celular como root, no en Ubuntu.
