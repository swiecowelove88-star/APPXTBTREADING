"""PyInstaller entry point for the XTB local web/API server."""

from __future__ import annotations

import os
import runpy
import sys


def main() -> None:
    bundle_dir = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
    server_script = os.path.join(bundle_dir, "pc-app", "server.py")
    if sys.stdout is None:
        log_dir = os.path.join(os.environ.get("APPDATA", os.path.expanduser("~")), "XTB Analizator PRO", "logs")
        os.makedirs(log_dir, exist_ok=True)
        log = open(os.path.join(log_dir, "desktop.log"), "a", encoding="utf-8")
        sys.stdout = log
        sys.stderr = log
    sys.argv = [server_script, *sys.argv[1:]]
    runpy.run_path(server_script, run_name="__main__")


if __name__ == "__main__":
    main()
