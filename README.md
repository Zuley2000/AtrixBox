# AtrixBox v17

Servidor en Python y aplicación Android para transmitir pantalla, audio por ventana y control táctil real desde una laptop Ubuntu hacia un **Motorola Atrix MB860 (`olympus`)** por red Wi-Fi local (o USB cuando es compatible).

---

## 📦 Archivos del proyecto

* **`atrixbox.py`** — Servidor principal en Python (puerto `5000`, streaming de video, captura de ventana y audio virtual `AtrixBox_Virtual.monitor`).
* **`iniciar.sh`** — Script de inicio que prepara el entorno, abre el puerto `5000` en el firewall y arranca el servidor.
* **`instalar.sh`** — Script de instalación de dependencias en Ubuntu.
* **`AtrixBox.apk`** — Aplicación Android compilada para el Motorola MB860 (`com.atrixbox.app/.MainActivity`).
* **`.gitignore`** — Excluye archivos temporales, logs y cachés de Python.

---

## 1. Instalación por primera vez (Laptop Ubuntu)

1. Clona o descarga este repositorio:
   ```bash
   git clone [https://github.com/Zuley2000/AtrixBox.git](https://github.com/Zuley2000/AtrixBox.git)
   cd AtrixBox
