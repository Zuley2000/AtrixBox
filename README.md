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

## Activar la depuración USB (debug) en el MB860

1. En el celular, ve a **Ajustes → Opciones de desarrollador**.
2. Activa **Depuración USB**.
3. Conecta el celular a la laptop con el cable USB y ejecuta:
   ```bash
   adb devices -l
   ```
4. Si el celular pregunta **¿Permitir depuración USB?**, marca **Permitir siempre** y toca **Aceptar**.

Si la laptop muestra `device`, pasa a [Instalar la app](#instalar-la-app). Si muestra `unauthorized` y el aviso no aparece, sigue la siguiente sección.

## Poner la llave de depuración en el celular (requiere root)

El archivo es `adbkey.pub`, la llave pública de **tu** laptop. Cada persona usa la suya: no viene en este repositorio y no debes subirla. Nunca copies ni compartas `adbkey` (sin `.pub`), que es la llave privada.

### 1. Prepara el archivo en la laptop

```bash
adb start-server
cp ~/.android/adbkey.pub /tmp/adbkey.pub
ls -l /tmp/adbkey.pub
```

### 2. Pásalo al celular (elige una forma)

- **Bluetooth:** empareja el celular, ejecuta `blueman-sendto /tmp/adbkey.pub` y acepta el archivo en el celular.
- **Cable USB:** elige **Almacenamiento masivo** o **MTP** en la notificación USB y copia el archivo a la carpeta `Download`.
- **microSD:** copia el archivo a la tarjeta con un adaptador y regrésala al celular.

### 3. Encuentra el archivo en el celular

Abre una terminal en el **celular** y ejecuta:

```bash
su
find /sdcard /storage -name "adbkey.pub" 2>/dev/null
```

Anota la ruta que aparece, por ejemplo `/sdcard/bluetooth/adbkey.pub` o `/sdcard/Download/adbkey.pub`. Si no aparece nada, vuelve a copiar el archivo.

### 4. Regístralo (terminal del celular, como root)

Cambia la ruta del segundo comando por la que encontraste:

```bash
mkdir -p /data/misc/adb
cat /sdcard/bluetooth/adbkey.pub >> /data/misc/adb/adb_keys
chmod 640 /data/misc/adb/adb_keys
chown system:shell /data/misc/adb/adb_keys
stop adbd
start adbd
```

### 5. Comprueba en la laptop

```bash
adb kill-server
adb start-server
adb devices -l
```

Debe cambiar de `unauthorized` a `device`. Si no cambia, desconecta y conecta el cable.

## Instalar la app

```bash
adb install -r AtrixBox.apk
adb shell am start -n com.atrixbox.app/.MainActivity
```

## Funciones

- Ver la pantalla completa o una ventana específica.
- Control táctil (clic) sobre la ventana elegida.
- Audio de la ventana elegida en el celular.

## Problemas comunes

- **`adb reverse` se queda en `waiting for device`:** requiere Android 5.0 o superior. En el MB860 usa Wi-Fi.
- **`curl: (7) Failed to connect`:** el servidor no está corriendo. Ejecuta `./iniciar.sh`.
- **`Permission denied` con `stop adbd`:** esos comandos van en el celular como root, no en Ubuntu.
