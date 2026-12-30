#!/usr/bin/env bash
DIR="$(cd "$(dirname "$0")" && pwd)"

# Obtener IP local en la red Wi-Fi
LOCAL_IP=$(hostname -I | awk '{print $1}')

echo "=== Configurando conexión USB (opcional) ==="
if command -v adb >/dev/null 2>&1; then
  adb devices
  adb reverse tcp:5000 tcp:5000 2>/dev/null || true
fi

echo "=== Abriendo puerto 5000 en firewall local (si ufw está activo) ==="
if command -v ufw >/dev/null 2>&1 && sudo ufw status | grep -q "Status: active"; then
  sudo ufw allow 5000/tcp >/dev/null 2>&1 || true
fi

echo "=========================================="
echo "  Wi-Fi: http://${LOCAL_IP}:5000"
echo "  USB:   http://127.0.0.1:5000"
echo "=========================================="

echo "=== Iniciando servidor AtrixBox v17 ==="
pkill -f atrixbox.py 2>/dev/null || true
fuser -k 5000/tcp 2>/dev/null || true
python3 "$DIR/atrixbox.py"