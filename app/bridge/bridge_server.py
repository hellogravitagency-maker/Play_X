"""GX Player Mobile Update Bridge: LAN/USB HTTP portal, OTA version manifest, QR code, and ADB pusher."""

from __future__ import annotations

import argparse
import hashlib
import html
import http.server
import json
import os
import socket
import socketserver
import subprocess
import sys
import urllib.parse
from datetime import datetime
from pathlib import Path

from qr import render_ascii, render_svg

HERE = Path(__file__).resolve().parent
APP_ROOT = HERE.parent
DIST_DIR = APP_ROOT / "dist"


def find_apk(explicit: str | None) -> Path:
    candidates = [
        Path(explicit) if explicit else None,
        DIST_DIR / "GX-Player.apk",
        APP_ROOT.parent / "GX-Player.apk",
        DIST_DIR / "playx.apk",
        APP_ROOT.parent / "playx.apk",
        APP_ROOT / "app" / "build" / "outputs" / "apk" / "release" / "app-release.apk",
        APP_ROOT / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk",
    ]
    for path in candidates:
        if path and path.is_file():
            return path.resolve()
    raise FileNotFoundError("GX-Player.apk not found. Run playx-bridge.ps1 -Build first.")


def get_lan_ips() -> list[str]:
    ips: list[str] = []
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.connect(("8.8.8.8", 80))
        primary = sock.getsockname()[0]
        sock.close()
        if primary and not primary.startswith("127."):
            ips.append(primary)
    except OSError:
        pass
    try:
        for res in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = res[4][0]
            if not ip.startswith("127.") and ip not in ips and not ip.startswith("169.254."):
                ips.append(ip)
    except OSError:
        pass
    return ips or ["127.0.0.1"]


def file_sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()


def load_manifest(apk_path: Path) -> dict:
    meta_file = DIST_DIR / "version.json"
    meta: dict = {}
    if meta_file.is_file():
        try:
            meta = json.loads(meta_file.read_text(encoding="utf-8-sig"))
        except Exception:
            meta = {}
    stat = apk_path.stat()
    sha = meta.get("sha256")
    if not sha or meta.get("sizeBytes") != stat.st_size:
        sha = file_sha256(apk_path)
    return {
        "app": "GX Player",
        "packageId": "com.playx.player",
        "versionCode": int(meta.get("versionCode", 1)),
        "versionName": str(meta.get("versionName", "1.0.0")),
        "sizeBytes": stat.st_size,
        "sha256": sha,
        "apkUrl": "/GX-Player.apk",
        "builtAt": meta.get(
            "builtAt",
            datetime.fromtimestamp(stat.st_mtime).isoformat(timespec="seconds"),
        ),
        "notes": meta.get("notes", "Signed GX Player Android release build"),
    }


def list_adb_devices() -> list[dict]:
    try:
        out = subprocess.check_output(
            ["adb", "devices", "-l"], stderr=subprocess.STDOUT, text=True, timeout=5
        )
    except Exception:
        return []
    devices = []
    for line in out.splitlines()[1:]:
        line = line.strip()
        if not line:
            continue
        parts = line.split()
        serial = parts[0]
        state = parts[1] if len(parts) > 1 else "unknown"
        model = next((p.split(":", 1)[1] for p in parts[2:] if p.startswith("model:")), serial)
        devices.append({"serial": serial, "state": state, "model": model})
    return devices


def push_adb(apk_path: Path, port: int) -> list[dict]:
    results = []
    for dev in list_adb_devices():
        serial = dev["serial"]
        if dev["state"] != "device":
            results.append({"serial": serial, "ok": False, "detail": f"state={dev['state']}"})
            continue
        try:
            subprocess.run(
                ["adb", "-s", serial, "reverse", f"tcp:{port}", f"tcp:{port}"],
                capture_output=True,
                text=True,
                timeout=8,
            )
            proc = subprocess.run(
                ["adb", "-s", serial, "install", "-r", str(apk_path)],
                capture_output=True,
                text=True,
                timeout=60,
            )
            ok = proc.returncode == 0
            detail = (proc.stdout + proc.stderr).strip() or ("Installed" if ok else "Install failed")
            results.append({"serial": serial, "model": dev["model"], "ok": ok, "detail": detail})
        except Exception as exc:
            results.append({"serial": serial, "model": dev["model"], "ok": False, "detail": str(exc)})
    return results


def make_handler(apk_path: Path, port: int, lan_ips: list[str]):
    class BridgeHandler(http.server.BaseHTTPRequestHandler):
        def log_message(self, fmt: str, *args) -> None:
            ts = datetime.now().strftime("%H:%M:%S")
            print(f"[{ts}] {self.client_address[0]} - {fmt % args}", flush=True)

        def _send_json(self, code: int, payload: object) -> None:
            raw = json.dumps(payload, indent=2).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(raw)

        def do_GET(self) -> None:
            parsed = urllib.parse.urlparse(self.path)
            route = parsed.path
            manifest = load_manifest(apk_path)

            if route == "/version.json":
                self._send_json(200, manifest)
                return

            if route in ("/GX-Player.apk", "/playx.apk"):
                size = apk_path.stat().st_size
                self.send_response(200)
                self.send_header("Content-Type", "application/vnd.android.package-archive")
                self.send_header("Content-Disposition", 'attachment; filename="GX-Player.apk"')
                self.send_header("Content-Length", str(size))
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                try:
                    with apk_path.open("rb") as f:
                        while chunk := f.read(65536):
                            self.wfile.write(chunk)
                except (BrokenPipeError, ConnectionResetError):
                    pass
                return

            if route == "/devices":
                self._send_json(200, {"devices": list_adb_devices()})
                return

            if route == "/" or route == "/index.html":
                host_hdr = self.headers.get("Host") or f"{lan_ips[0]}:{port}"
                query = urllib.parse.parse_qs(parsed.query)
                selected_ip = query.get("ip", [None])[0]
                target_url = f"http://{selected_ip}:{port}/GX-Player.apk" if selected_ip else f"http://{host_hdr}/GX-Player.apk"
                if target_url.startswith("http://127.0.0.1") or target_url.startswith("http://localhost"):
                    target_url = f"http://{lan_ips[0]}:{port}/GX-Player.apk"
                try:
                    qr_svg = render_svg(target_url, 210)
                except ValueError:
                    qr_svg = "<p>Scan unavailable for URL length</p>"

                size_mb = manifest["sizeBytes"] / (1024 * 1024)
                ip_chips = "".join(
                    f'<a class="chip" href="/?ip={html.escape(ip)}">{html.escape(ip)}:{port}</a>'
                    for ip in lan_ips
                )
                devices = list_adb_devices()
                dev_rows = "".join(
                    f'<div class="row"><span>{html.escape(d["model"])} <small>({html.escape(d["serial"])})</small></span>'
                    f'<span class="mono">{html.escape(d["state"])}</span></div>'
                    for d in devices
                ) or '<div class="muted">No USB / Wireless ADB phones attached.</div>'

                page = f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>GX Player Mobile Update Bridge</title>
<style>
  :root {{ color-scheme: dark; }}
  * {{ box-sizing: border-box; }}
  body {{
    margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
    background: #08080a; color: #f5f5f7; padding: 20px 16px 40px;
    display: flex; justify-content: center;
  }}
  .wrap {{ width: 100%; max-width: 480px; display: flex; flex-direction: column; gap: 14px; }}
  .card {{
    background: rgba(24,24,28,0.92); border: 1px solid rgba(255,255,255,0.12);
    border-radius: 22px; padding: 18px;
  }}
  h1 {{ margin: 0 0 4px; font-size: 22px; font-weight: 650; letter-spacing: -0.02em; }}
  .eyebrow {{ font-size: 11px; letter-spacing: 0.14em; color: #9a9aa2; text-transform: uppercase; margin-bottom: 6px; }}
  .muted {{ color: #9a9aa2; font-size: 13px; }}
  .mono {{ font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 12px; color: #d1d1d6; }}
  .btn {{
    display: block; width: 100%; text-align: center; text-decoration: none; cursor: pointer;
    background: #f5f5f7; color: #0a0a0d; font-weight: 650; font-size: 15px;
    padding: 13px 16px; border-radius: 999px; border: 0; margin-top: 14px;
  }}
  .btn-secondary {{
    background: rgba(255,255,255,0.08); color: #f5f5f7; border: 1px solid rgba(255,255,255,0.14);
    margin-top: 10px;
  }}
  .qr {{ display: flex; justify-content: center; padding: 14px 0 8px; }}
  .qr svg {{ border-radius: 14px; }}
  .chips {{ display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; justify-content: center; }}
  .chip {{
    text-decoration: none; color: #d1d1d6; font-size: 11.5px; font-family: ui-monospace, monospace;
    padding: 5px 10px; border-radius: 999px; background: rgba(255,255,255,0.07);
    border: 1px solid rgba(255,255,255,0.1);
  }}
  .row {{ display: flex; justify-content: space-between; align-items: center; padding: 8px 0; border-bottom: 1px solid rgba(255,255,255,0.06); font-size: 13px; }}
  .row:last-child {{ border-bottom: 0; }}
  #adbStatus {{ margin-top: 8px; white-space: pre-wrap; }}
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <div class="eyebrow">GX Player Update Bridge</div>
    <h1>GX Player v{html.escape(manifest["versionName"])}</h1>
    <div class="muted">Build {manifest["versionCode"]} · {size_mb:.2f} MB · Signed APK</div>
    <a class="btn" href="/GX-Player.apk">Download &amp; Install GX Player APK</a>
    <div class="row" style="margin-top:14px"><span class="muted">SHA-256</span><span class="mono">{html.escape(manifest["sha256"][:16])}…</span></div>
    <div class="row"><span class="muted">Built</span><span class="mono">{html.escape(manifest["builtAt"])}</span></div>
    <div class="row"><span class="muted">In-App Bridge URL</span><span class="mono">http://{html.escape(lan_ips[0])}:{port}</span></div>
  </div>

  <div class="card" style="text-align:center">
    <div class="eyebrow">Scan From Mobile Camera</div>
    <div class="qr">{qr_svg}</div>
    <div class="mono">{html.escape(target_url)}</div>
    <div class="chips">{ip_chips}</div>
  </div>

  <div class="card">
    <div class="eyebrow">USB / Wireless ADB Push</div>
    {dev_rows}
    <button class="btn btn-secondary" onclick="pushAdb()">Push Update to Connected Mobiles</button>
    <div id="adbStatus" class="mono muted"></div>
  </div>
</div>
<script>
async function pushAdb() {{
  const el = document.getElementById('adbStatus');
  el.textContent = 'Pushing GX Player APK to attached devices...';
  const r = await fetch('/adb-push', {{ method: 'POST' }});
  const data = await r.json();
  el.textContent = data.results.length
    ? data.results.map(x => `${{x.model || x.serial}}: ${{x.ok ? 'Installed' : 'Failed'}} (${{x.detail}})`).join('\\n')
    : 'No ADB devices found. Enable USB Debugging or scan QR above.';
}}
</script>
</body>
</html>"""
                raw = page.encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)
                return

            self.send_error(404, "Not found")

        def do_POST(self) -> None:
            if self.path == "/adb-push":
                self._send_json(200, {"results": push_adb(apk_path, port)})
                return
            self.send_error(404, "Not found")

    return BridgeHandler


class ThreadingHttpServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def main() -> int:
    parser = argparse.ArgumentParser(description="GX Player Mobile Update Bridge")
    parser.add_argument("--apk", help="Path to GX-Player.apk")
    parser.add_argument("--port", type=int, default=8765, help="HTTP listen port (default 8765)")
    parser.add_argument("--host", default="0.0.0.0", help="Bind host (default 0.0.0.0)")
    parser.add_argument("--push", action="store_true", help="Push to connected ADB devices on startup")
    parser.add_argument("--no-qr", action="store_true", help="Skip printing terminal QR code")
    args = parser.parse_args()

    apk_path = find_apk(args.apk)
    manifest = load_manifest(apk_path)
    lan_ips = get_lan_ips()
    primary_url = f"http://{lan_ips[0]}:{args.port}"

    print(f"GX Player Update Bridge serving: {apk_path}")
    print(f"Version: v{manifest['versionName']} (Build {manifest['versionCode']}) | {manifest['sizeBytes'] / (1024 * 1024):.2f} MB")
    for ip in lan_ips:
        print(f"  Mobile URL : http://{ip}:{args.port}")
    print(f"  USB Reverse: http://127.0.0.1:{args.port} (after adb reverse tcp:{args.port} tcp:{args.port})")

    if args.push:
        for res in push_adb(apk_path, args.port):
            print(f"  ADB [{res.get('model', res['serial'])}]: {'OK' if res['ok'] else 'ERR'} - {res['detail']}")

    if not args.no_qr:
        try:
            print("\nScan QR with mobile camera to download & install GX Player:\n")
            print(render_ascii(f"{primary_url}/GX-Player.apk"))
        except Exception:
            pass

    server = ThreadingHttpServer((args.host, args.port), make_handler(apk_path, args.port, lan_ips))
    print(f"\nBridge listening on 0.0.0.0:{args.port} (Ctrl+C to stop)...", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nBridge stopped.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
