"""Start the bundled local web app from the Windows installer build."""

from __future__ import annotations

import os
import runpy
import subprocess
import sys
import time
import urllib.request


def get_server_script() -> str:
    bundle_dir = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
    return os.path.join(bundle_dir, "pc-app", "server.py")


def run_server() -> None:
    if sys.stdout is None:
        log_dir = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), "XTB Analizator PRO", "logs")
        os.makedirs(log_dir, exist_ok=True)
        log = open(os.path.join(log_dir, "desktop.log"), "a", encoding="utf-8")
        sys.stdout = log
        sys.stderr = log
    server_script = get_server_script()
    sys.argv = [server_script, "--open", "--desktop"]
    runpy.run_path(server_script, run_name="__main__")


def run_tray() -> None:
    from PIL import Image
    import pystray

    try:
        urllib.request.urlopen("http://127.0.0.1:8787/api/health", timeout=1).close()
        import webbrowser

        webbrowser.open("http://127.0.0.1:8787/")
        return
    except Exception:
        pass

    bundle_dir = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
    icon_path = os.path.join(bundle_dir, "app-icon.ico")
    server = subprocess.Popen(
        [sys.executable, "--server"],
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    for _ in range(50):
        if server.poll() is not None:
            break
        try:
            urllib.request.urlopen("http://127.0.0.1:8787/api/health", timeout=1).close()
            break
        except Exception:
            time.sleep(0.1)
    if server.poll() is not None:
        raise RuntimeError("Lokalny serwer nie uruchomił się. Szczegóły zapisano w AppData.")

    def open_app(_icon: object, _item: object) -> None:
        try:
            urllib.request.urlopen("http://127.0.0.1:8787/api/health", timeout=2).close()
        except Exception:
            return
        import webbrowser

        webbrowser.open("http://127.0.0.1:8787/")

    def quit_app(icon: object, _item: object) -> None:
        if server.poll() is None:
            server.terminate()
            try:
                server.wait(timeout=5)
            except subprocess.TimeoutExpired:
                server.kill()
        icon.stop()

    icon = pystray.Icon(
        "XTBAnalizator",
        Image.open(icon_path),
        "XTB Analizator PRO",
        menu=pystray.Menu(
            pystray.MenuItem("Otwórz aplikację", open_app, default=True),
            pystray.MenuItem("Zamknij aplikację", quit_app),
        ),
    )
    icon.run()


def main() -> None:
    if "--server" in sys.argv:
        run_server()
        return
    run_tray()


if __name__ == "__main__":
    main()
