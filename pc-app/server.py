#!/usr/bin/env python3
"""
Lokalny serwer pomocniczy dla wersji PC aplikacji XTB Analizator.
- Binduje wyłącznie do 127.0.0.1:8787 (brak dostępu z sieci zewnętrznej)
- Omija ograniczenia CORS przeglądarki dla Stooq CSV, Google News RSS,
  dostawców AI oraz webhooka e-mail
- Nigdy nie loguje kluczy API ani nagłówków autoryzacji
"""
import html
import json
import os
import re
import ssl
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

HOST = "127.0.0.1"
PORT = 8787
BASE_DIR = os.path.dirname(os.path.abspath(__file__))

SECRET_PATTERNS = [
    re.compile(r"Bearer\s+[A-Za-z0-9\-._~+/]+=*", re.IGNORECASE),
    re.compile(r"(api[-_]?key|token|apikey|x-api-key)\s*[:=]\s*[^\s&,\"']+", re.IGNORECASE),
    re.compile(r"(nvapi|sk|gsk|re)[-_][A-Za-z0-9\-_]{10,}"),
    re.compile(r"AIza[0-9A-Za-z\-_]{20,}"),
]


def sanitize(text: str) -> str:
    out = text or ""
    for pat in SECRET_PATTERNS:
        out = pat.sub("[UKRYTO]", out)
    return out[:300]


class XtbPcHandler(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=BASE_DIR, **kwargs)

    def log_message(self, format, *args):
        # Nie logujemy parametrów URL z potencjalnymi tokenami
        pass

    def _send_json(self, code: int, payload: dict):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        params = urllib.parse.parse_qs(parsed.query)

        if parsed.path == "/api/health":
            self._send_json(200, {"ok": True, "proxy": True})
            return

        if parsed.path == "/api/stooq":
            code = params.get("s", [""])[0].strip().lower()
            if not re.match(r"^[a-z0-9._^-]{1,20}$", code):
                self._send_json(400, {"error": "Nieprawidłowy kod Stooq."})
                return
            url = f"https://stooq.pl/q/l/?s={urllib.parse.quote(code)}&f=sd2t2ohlcv&h&e=csv"
            try:
                req = urllib.request.Request(url, headers={"User-Agent": "XTBAnalizatorPC/1.0"})
                with urllib.request.urlopen(req, timeout=12) as resp:
                    lines = [ln.strip() for ln in resp.read().decode("utf-8", "ignore").splitlines() if ln.strip()]
                if len(lines) < 2:
                    self._send_json(404, {"error": "Brak danych CSV ze Stooq."})
                    return
                cols = lines[1].split(",")
                if len(cols) < 7 or cols[6] in ("N/D", ""):
                    self._send_json(404, {"error": "Brak notowania dla symbolu."})
                    return
                open_p = float(cols[3]) if cols[3] not in ("N/D", "") else float(cols[6])
                close_p = float(cols[6])
                pct = ((close_p - open_p) / open_p * 100.0) if open_p > 0 else 0.0
                self._send_json(200, {
                    "symbol": cols[0],
                    "price": round(close_p, 2),
                    "open": round(open_p, 2),
                    "changePercent": round(pct, 2),
                    "source": "Stooq",
                })
            except Exception as exc:
                self._send_json(502, {"error": sanitize(str(exc))})
            return

        if parsed.path == "/api/rss":
            query = params.get("q", ["giełda akcje GPW XTB"])[0][:160]
            url = f"https://news.google.com/rss/search?q={urllib.parse.quote(query)}&hl=pl&gl=PL&ceid=PL:pl"
            try:
                req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 XTBAnalizatorPC/1.0"})
                with urllib.request.urlopen(req, timeout=12) as resp:
                    xml_bytes = resp.read()
                root = ET.fromstring(xml_bytes)
                items = []
                for item in root.findall(".//item")[:14]:
                    raw_title = (item.findtext("title") or "").strip()
                    title = raw_title.rsplit(" - ", 1)[0] if " - " in raw_title else raw_title
                    desc = re.sub(r"<[^>]+>", "", html.unescape(item.findtext("description") or "")).strip()
                    source_el = item.find("source")
                    source = source_el.text.strip() if source_el is not None and source_el.text else "Google News"
                    link = (item.findtext("link") or "").strip()
                    pub = (item.findtext("pubDate") or "").strip()
                    if title:
                        items.append({
                            "title": title,
                            "summary": desc[:240] or "Wiadomość pobrana z publicznego kanału Google News RSS.",
                            "source": source,
                            "url": link,
                            "pubDate": pub,
                        })
                self._send_json(200, {"items": items})
            except Exception as exc:
                self._send_json(502, {"error": sanitize(str(exc))})
            return

        return super().do_GET()

    def do_POST(self):
        if self.path != "/api/proxy":
            self._send_json(404, {"error": "Nieznany endpoint."})
            return

        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length > 256_000:
                self._send_json(413, {"error": "Zbyt duże żądanie."})
                return
            payload = json.loads(self.rfile.read(length).decode("utf-8"))
            target_url = str(payload.get("url", "")).strip()
            headers = payload.get("headers") or {}
            body = payload.get("body")

            parsed = urllib.parse.urlparse(target_url)
            is_local = parsed.hostname in ("localhost", "127.0.0.1")
            if parsed.scheme != "https" and not (parsed.scheme == "http" and is_local):
                self._send_json(400, {"error": "Dozwolony jest wyłącznie protokół HTTPS (lub HTTP dla localhost)."})
                return

            req_headers = {"Content-Type": "application/json", "User-Agent": "XTBAnalizatorPC/1.0"}
            for k, v in headers.items():
                if str(k).lower() in ("authorization", "x-api-key", "api-key", "anthropic-version", "content-type"):
                    req_headers[str(k)] = str(v)

            data_bytes = json.dumps(body).encode("utf-8") if body is not None else None
            req = urllib.request.Request(target_url, data=data_bytes, headers=req_headers, method="POST")
            ctx = ssl.create_default_context() if parsed.scheme == "https" else None
            with urllib.request.urlopen(req, timeout=45, context=ctx) as resp:
                resp_text = resp.read().decode("utf-8", "replace")
                self._send_json(200, {"status": resp.status, "text": resp_text})
        except urllib.error.HTTPError as exc:
            err_body = exc.read().decode("utf-8", "ignore")
            self._send_json(exc.code, {"error": f"HTTP {exc.code}: {sanitize(err_body)}"})
        except Exception as exc:
            self._send_json(502, {"error": sanitize(str(exc))})


if __name__ == "__main__":
    import sys
    import threading
    import webbrowser

    server = ThreadingHTTPServer((HOST, PORT), XtbPcHandler)
    url = f"http://{HOST}:{PORT}"
    print(f"XTB Analizator PC dziala pod adresem: {url}")
    print("Jesli przegladarka nie otworzyla sie sama, wklej ten adres do Chrome/Edge.")
    print("Aby zakonczyc, zamknij to okno lub nacisnij Ctrl+C.")
    if "--open" in sys.argv:
        def _open():
            try:
                webbrowser.open(url)
            except Exception:
                pass
        threading.Timer(0.6, _open).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
