#!/usr/bin/env python3
import http.server
import socketserver
import subprocess
import json
import os
import time
import tempfile
import threading
import re
from urllib.parse import urlparse, parse_qs

PORT = 5000
SCREEN_TMP = os.path.join(tempfile.gettempdir(), "atrixbox_live.jpg")
capture_lock = threading.Lock()
audio_clients = 0
audio_lock = threading.Lock()

VIRTUAL_SINK = "AtrixBox_Virtual"
original_sink = ""
virtual_module_id = ""

current_target_id = "root"
current_window_geom = None  # (x, y, w, h) de la ventana actual para mapear los clics

def run_cmd(cmd):
    subprocess.Popen(cmd, shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

def get_out(cmd):
    try:
        return subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode("utf-8", errors="ignore").strip()
    except Exception:
        return ""

def get_window_pid(wid):
    """Obtiene el PID del proceso dueño de la ventana X11."""
    if not wid or wid == "root":
        return None
    out = get_out(f"xprop -id {wid} _NET_WM_PID 2>/dev/null")
    m = re.search(r"=\s*(\d+)", out)
    return m.group(1) if m else None

def get_window_geometry(wid):
    """Obtiene (x, y, w, h) reales de la ventana usando wmctrl -lG."""
    if not wid or wid == "root":
        return None
    out = get_out(f"wmctrl -lG 2>/dev/null")
    wid_norm = wid.lower().replace("0x0", "0x")
    for line in out.splitlines():
        parts = line.split()
        if len(parts) >= 6:
            line_wid = parts[0].lower().replace("0x0", "0x")
            if line_wid == wid_norm or parts[0].lower() == wid.lower():
                try:
                    return (int(parts[2]), int(parts[3]), int(parts[4]), int(parts[5]))
                except ValueError:
                    return None
    return None

def route_audio_for_window(target_id):
    """
    Envía a AtrixBox_Virtual ÚNICAMENTE el audio de la ventana seleccionada.
    Todas las demás apps regresan al audio normal de la laptop (original_sink).
    Si la ventana no tiene audio, el celular no recibe música de otra app.
    """
    if not virtual_module_id or not original_sink:
        return

    target_pid = get_window_pid(target_id) if (target_id and target_id != "root") else None

    # Obtener todos los streams de audio activos (sink-inputs) con su PID
    out = get_out("pactl list sink-inputs 2>/dev/null")
    current_input = None
    input_pid = None

    def apply_route(inp_id, pid_str):
        if inp_id is None:
            return
        if target_id == "root":
            # Si eligió pantalla completa, mandamos todo al celular
            run_cmd(f"pactl move-sink-input {inp_id} {VIRTUAL_SINK}")
        elif target_pid and pid_str == target_pid:
            # Solo el audio de la ventana elegida va al celular
            run_cmd(f"pactl move-sink-input {inp_id} {VIRTUAL_SINK}")
        else:
            # Cualquier otro audio regresa a la laptop
            run_cmd(f"pactl move-sink-input {inp_id} {original_sink}")

    for line in out.splitlines():
        m_id = re.match(r"Sink Input #(\d+)", line.strip())
        if m_id:
            if current_input is not None:
                apply_route(current_input, input_pid)
            current_input = m_id.group(1)
            input_pid = None
        else:
            m_pid = re.search(r'application\.process\.id\s*=\s*"(\d+)"', line)
            if m_pid:
                input_pid = m_pid.group(1)

    if current_input is not None:
        apply_route(current_input, input_pid)

def enable_virtual_audio():
    global original_sink, virtual_module_id
    if not original_sink:
        sink = get_out("pactl get-default-sink 2>/dev/null")
        if sink and sink != VIRTUAL_SINK:
            original_sink = sink
    if not virtual_module_id:
        virtual_module_id = get_out(
            f"pactl load-module module-null-sink sink_name={VIRTUAL_SINK} sink_properties=device.description={VIRTUAL_SINK}"
        )
    run_cmd(f"pactl set-sink-mute {VIRTUAL_SINK} 0")
    run_cmd(f"pactl set-sink-volume {VIRTUAL_SINK} 100%")
    # No cambiamos el default-sink global para que apps no elegidas no se cuelen al celular
    route_audio_for_window(current_target_id)
    return f"{VIRTUAL_SINK}.monitor"

def disable_virtual_audio():
    global virtual_module_id
    if original_sink:
        run_cmd(f"pactl set-default-sink {original_sink}")
        inputs = get_out("pactl list short sink-inputs 2>/dev/null")
        for line in inputs.splitlines():
            parts = line.split()
            if parts and parts[0].isdigit():
                run_cmd(f"pactl move-sink-input {parts[0]} {original_sink}")
    if virtual_module_id:
        run_cmd(f"pactl unload-module {virtual_module_id}")
        virtual_module_id = ""

def play_pause_smart():
    res = subprocess.call("playerctl play-pause 2>/dev/null", shell=True)
    if res == 0:
        return
    res = subprocess.call("xdotool key XF86AudioPlay 2>/dev/null", shell=True)
    if res == 0:
        return
    run_cmd("xdotool key space")

def get_cpu():
    try:
        load1, _, _ = os.getloadavg()
        cores = os.cpu_count() or 1
        return min(100, int((load1 / cores) * 100))
    except Exception:
        return 0

def get_ram():
    try:
        out = get_out("free | awk '/Mem:/ {printf \"%d\", $3/$2 * 100}'")
        return int(out) if out else 0
    except Exception:
        return 0

def get_gpu_text():
    out = get_out("nvidia-smi --query-gpu=utilization.gpu --format=csv,noheader,nounits 2>/dev/null")
    if out.isdigit():
        return out + "%"
    temp = get_out("cat /sys/class/thermal/thermal_zone0/temp 2>/dev/null")
    if temp.isdigit():
        return str(int(int(temp) / 1000)) + "°C"
    return "OK"

_last_net = {"t": 0, "rx": 0, "tx": 0}
def get_net_text():
    global _last_net
    try:
        rx, tx = 0, 0
        with open("/proc/net/dev", "r") as f:
            for line in f.readlines()[2:]:
                parts = line.split()
                if len(parts) >= 10 and parts[0] != "lo:":
                    rx += int(parts[1])
                    tx += int(parts[9])
        now = time.time()
        if _last_net["t"] == 0:
            _last_net = {"t": now, "rx": rx, "tx": tx}
            return "0 KB/s"
        dt = max(0.5, now - _last_net["t"])
        kbps = int(((rx - _last_net["rx"]) + (tx - _last_net["tx"])) / 1024 / dt)
        _last_net = {"t": now, "rx": rx, "tx": tx}
        if kbps >= 1024:
            return "%.1f MB/s" % (kbps / 1024.0)
        return "%d KB/s" % max(0, kbps)
    except Exception:
        return "OK"

def get_media():
    title = get_out("playerctl metadata title")
    artist = get_out("playerctl metadata artist")
    status = get_out("playerctl status")
    if not title:
        return {"title": "No suena nada", "artist": "Reproduce algo en tu PC", "status": "Stopped"}
    return {"title": title, "artist": artist or "Media", "status": status or "Paused"}

IGNORED_CLASSES = {
    "xfce4-panel", "xfdesktop", "desktop", "wrapper-2.0",
    "plank", "conky", "notify-osd", "xfce4-notifyd"
}

def list_sources():
    sources = [{"id": "root", "name": "Pantalla completa"}]
    wm_out = get_out("wmctrl -lx 2>/dev/null")
    if wm_out:
        for line in wm_out.splitlines():
            parts = line.split(None, 4)
            if len(parts) < 5:
                continue
            wid_hex, desk, wm_class, host, title = parts
            if desk == "-1":
                continue
            cls_low = wm_class.lower()
            if any(ig in cls_low for ig in IGNORED_CLASSES):
                continue
            title = title.strip()
            if not title or title.lower() in ("desktop", "escritorio", "xfce4-panel"):
                continue
            short = title[:34] + "..." if len(title) > 34 else title
            sources.append({"id": wid_hex, "name": short})
    return sources

def capture_source(target_id="root"):
    global current_target_id, current_window_geom
    with capture_lock:
        if target_id != current_target_id:
            current_target_id = target_id
            route_audio_for_window(target_id)
            print(f"[Ventana] Cambiada a {target_id} -> audio actualizado")

        if target_id != "root" and (target_id.startswith("0x") or target_id.isdigit()):
            current_window_geom = get_window_geometry(target_id)
            if current_window_geom:
                wx, wy, ww, wh = current_window_geom
                # Trae la ventana al frente y recorta desde root (sin partes negras)
                subprocess.call(f"wmctrl -i -a {target_id}", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                cmd = f"import -window root -crop {ww}x{wh}+{wx}+{wy} +repage -resize 800x480\\! -quality 55 '{SCREEN_TMP}'"
            else:
                cmd = f"import -window {target_id} -trim +repage -resize 800x480\\! -quality 55 '{SCREEN_TMP}'"
        else:
            current_window_geom = (0, 0, 1920, 1080)
            cmd = f"scrot -o -q 55 '{SCREEN_TMP}'"

        subprocess.call(cmd, shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if os.path.exists(SCREEN_TMP):
            with open(SCREEN_TMP, "rb") as f:
                return f.read()
    return None

ACTIONS = {
    "next": "playerctl next || xdotool key XF86AudioNext",
    "prev": "playerctl previous || xdotool key XF86AudioPrev",
    "volup": "pactl set-sink-volume @DEFAULT_SINK@ +5% || amixer sset Master 5%+",
    "voldown": "pactl set-sink-volume @DEFAULT_SINK@ -5% || amixer sset Master 5%-",
    "mute": "pactl set-sink-mute @DEFAULT_SINK@ toggle || amixer sset Master toggle",
    "browser": "xdg-open https:// &",
    "terminal": "x-terminal-emulator || gnome-terminal || xfce4-terminal &",
    "files": "xdg-open ~ &",
    "vscode": "code &",
    "spotify": "spotify &",
    "calc": "gnome-calculator || xcalc &",
    "settings": "gnome-control-center || xfce4-settings-manager &",
    "monitor": "gnome-system-monitor || xfce4-taskmanager &",
    "desktop": "xdotool key super+d",
    "lock": "loginctl lock-session || xdg-screensaver lock",
    "screenshot": "gnome-screenshot -i || xfce4-screenshooter || scrot ~/Desktop/captura.png &",
}

class ThreadedTCPServer(socketserver.ThreadingMixIn, socketserver.TCPServer):
    allow_reuse_address = True
    daemon_threads = True

class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        global audio_clients
        parsed = urlparse(self.path)
        if parsed.path == "/api/stats":
            data = {
                "cpu": get_cpu(),
                "ram": get_ram(),
                "gpu": get_gpu_text(),
                "net": get_net_text(),
                "media": get_media()
            }
            try:
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(json.dumps(data).encode("utf-8"))
            except (BrokenPipeError, ConnectionResetError):
                pass
            return
        elif parsed.path == "/api/windows":
            sources = list_sources()
            try:
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(json.dumps(sources).encode("utf-8"))
            except (BrokenPipeError, ConnectionResetError):
                pass
            return
        elif parsed.path == "/api/screen":
            qs = parse_qs(parsed.query)
            target = qs.get("target", ["root"])[0]
            # Solo se aceptan IDs de ventana validos (evita inyeccion de comandos)
            if not re.fullmatch(r"root|0x[0-9a-fA-F]+|[0-9]+", target):
                target = "root"
            img = capture_source(target)
            try:
                if img:
                    self.send_response(200)
                    self.send_header("Content-Type", "image/jpeg")
                    self.send_header("Content-Length", str(len(img)))
                    self.end_headers()
                    self.wfile.write(img)
                else:
                    self.send_response(503)
                    self.end_headers()
            except (BrokenPipeError, ConnectionResetError):
                pass
            return
        elif parsed.path == "/api/audio":
            with audio_lock:
                audio_clients += 1
                if audio_clients == 1:
                    src = enable_virtual_audio()
                else:
                    src = f"{VIRTUAL_SINK}.monitor"
            print(f"[Audio] Celular conectado -> capturando {src} (solo audio de ventana activa)")
            cmd = f"parec --format=s16le --rate=22050 --channels=1 --latency-msec=40 --device={src}"
            proc = subprocess.Popen(cmd, shell=True, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
            try:
                self.send_response(200)
                self.send_header("Content-Type", "application/octet-stream")
                self.end_headers()
                while True:
                    chunk = proc.stdout.read(1024)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    self.wfile.flush()
            except (BrokenPipeError, ConnectionResetError):
                pass
            except Exception as e:
                print("[Audio] Error:", e)
            finally:
                proc.terminate()
                with audio_lock:
                    audio_clients = max(0, audio_clients - 1)
                    if audio_clients == 0:
                        disable_virtual_audio()
                print("[Audio] Stream cerrado -> sonido devuelto a la laptop")
            return
        try:
            self.send_response(200)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.end_headers()
            self.wfile.write(b"AtrixBox OK")
        except (BrokenPipeError, ConnectionResetError):
            pass

    def do_POST(self):
        parsed = urlparse(self.path)
        if parsed.path == "/api/click":
            qs = parse_qs(parsed.query)
            try:
                rx = float(qs.get("x", [0])[0])
                ry = float(qs.get("y", [0])[0])
                # Mapea el toque del celular a las coordenadas REALES de la ventana actual
                if current_window_geom:
                    wx, wy, ww, wh = current_window_geom
                    px = int(wx + rx * ww)
                    py = int(wy + ry * wh)
                else:
                    px = int(rx * 1920)
                    py = int(ry * 1080)
                # Trae la ventana al frente antes de hacer clic
                if current_target_id and current_target_id != "root":
                    subprocess.call(f"wmctrl -i -a {current_target_id}", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                run_cmd(f"xdotool mousemove {px} {py} click 1")
            except Exception:
                pass
            self.send_response(200)
            self.end_headers()
            return
        if parsed.path == "/api/playpause":
            play_pause_smart()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(b'{"ok": true, "action": "playpause"}')
            return
        if parsed.path.startswith("/api/"):
            action = parsed.path[5:]
            if action in ACTIONS:
                run_cmd(ACTIONS[action])
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(json.dumps({"ok": True, "action": action}).encode("utf-8"))
                return
        self.send_response(404)
        self.end_headers()

    def log_message(self, format, *args):
        pass

if __name__ == "__main__":
    with ThreadedTCPServer(("0.0.0.0", PORT), Handler) as httpd:
        print("AtrixBox v17 (Audio por ventana + Control tactil real) corriendo en http://0.0.0.0:%d" % PORT)
        try:
            httpd.serve_forever()
        except KeyboardInterrupt:
            disable_virtual_audio()
            print("\nServidor detenido.")