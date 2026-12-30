#!/usr/bin/env bash
set -e

echo "=== Instalando dependencias de AtrixBox ==="
sudo apt update
sudo apt install -y python3 wmctrl xdotool imagemagick scrot adb pulseaudio-utils playerctl

echo "=== Configurando VLC (si está instalado) ==="
mkdir -p ~/.config/vlc
if [ -f ~/.config/vlc/vlcrc ]; then
  grep -q "^vout=" ~/.config/vlc/vlcrc && sed -i 's/^vout=.*/vout=xcb_x11/' ~/.config/vlc/vlcrc || echo "vout=xcb_x11" >> ~/.config/vlc/vlcrc
else
  echo "vout=xcb_x11" > ~/.config/vlc/vlcrc
fi

echo "=== Listo. Ahora para iniciar AtrixBox ejecuta: ./iniciar.sh ==="
