#!/usr/bin/env python3
"""
Zaawansowany lokalny serwer analityczny dla wersji PC aplikacji XTB Analizator.
- Binduje wyłącznie do 127.0.0.1:8787 (brak dostępu z sieci zewnętrznej)
- Multi-source RSS (Google News PL + Google News EN + Yahoo Finance RSS)
- Notowania i historia OHLCV ze Stooq CSV + wskaźniki techniczne
  (RSI-14, SMA-20/50, EMA-12/26, MACD, Bollinger Bands, ATR-14, Wsparcie/Opór, Confluence)
- Wyszukiwarka symboli i proxy HTTPS/localhost dla 11 dostawców AI i e-mail
- Nigdy nie loguje kluczy API ani nagłówków autoryzacji
"""
from __future__ import annotations
import email.utils
import datetime as dt
from email.message import EmailMessage
import html
import json
import math
import os
import re
import smtplib
import socket
import ssl
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
import xml.etree.ElementTree as ET
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

try:
    import mega_engine
except ImportError:
    import sys as _sys
    _sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    import mega_engine

HOST = "127.0.0.1"
PORT = 8787
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
ROOT_DIR = os.path.dirname(BASE_DIR)
GITHUB_APK_URL = "https://github.com/swiecowelove88-star/APPXTBTREADING/releases/latest/download/XTB-Analizator.apk"


def get_lan_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


def find_apk_path() -> str | None:
    candidates = [
        os.path.join(BASE_DIR, "XTB-Analizator.apk"),
        os.path.join(ROOT_DIR, "XTB-Analizator.apk"),
        os.path.join(ROOT_DIR, "app", "build", "outputs", "apk", "debug", "app-debug.apk"),
    ]
    for p in candidates:
        if os.path.isfile(p):
            return p
    return None

SECRET_PATTERNS = [
    re.compile(r"Bearer\s+[A-Za-z0-9\-._~+/]+=*", re.IGNORECASE),
    re.compile(r"(api[-_]?key|token|apikey|x-api-key)\s*[:=]\s*[^\s&,\"']+", re.IGNORECASE),
    re.compile(r"(nvapi|sk|gsk|re)[-_][A-Za-z0-9\-_]{10,}"),
    re.compile(r"AIza[0-9A-Za-z\-_]{20,}"),
]

CATALOG = [
    # GPW (Polska)
    {"symbol": "XTB.PL", "xtb": "XTB.PL", "name": "XTB S.A.", "cat": "GPW", "cur": "PLN", "stooq": "xtb", "yahoo": "XTB.WA"},
    {"symbol": "CDR.PL", "xtb": "CDR.PL", "name": "CD PROJEKT S.A.", "cat": "GPW", "cur": "PLN", "stooq": "cdr", "yahoo": "CDR.WA"},
    {"symbol": "PKO.PL", "xtb": "PKO.PL", "name": "PKO Bank Polski", "cat": "GPW", "cur": "PLN", "stooq": "pko", "yahoo": "PKO.WA"},
    {"symbol": "PKN.PL", "xtb": "PKN.PL", "name": "ORLEN S.A.", "cat": "GPW", "cur": "PLN", "stooq": "pkn", "yahoo": "PKN.WA"},
    {"symbol": "DNP.PL", "xtb": "DNP.PL", "name": "Dino Polska S.A.", "cat": "GPW", "cur": "PLN", "stooq": "dnp", "yahoo": "DNP.WA"},
    {"symbol": "KGH.PL", "xtb": "KGH.PL", "name": "KGHM Polska Miedź", "cat": "GPW", "cur": "PLN", "stooq": "kgh", "yahoo": "KGH.WA"},
    {"symbol": "PZU.PL", "xtb": "PZU.PL", "name": "PZU S.A.", "cat": "GPW", "cur": "PLN", "stooq": "pzu", "yahoo": "PZU.WA"},
    {"symbol": "PEO.PL", "xtb": "PEO.PL", "name": "Bank Pekao S.A.", "cat": "GPW", "cur": "PLN", "stooq": "peo", "yahoo": "PEO.WA"},
    {"symbol": "ALR.PL", "xtb": "ALR.PL", "name": "Alior Bank S.A.", "cat": "GPW", "cur": "PLN", "stooq": "alr", "yahoo": "ALR.WA"},
    {"symbol": "ACP.PL", "xtb": "ACP.PL", "name": "Asseco Poland S.A.", "cat": "GPW", "cur": "PLN", "stooq": "acp", "yahoo": "ACP.WA"},
    {"symbol": "LPP.PL", "xtb": "LPP.PL", "name": "LPP S.A.", "cat": "GPW", "cur": "PLN", "stooq": "lpp", "yahoo": "LPP.WA"},
    {"symbol": "ALE.PL", "xtb": "ALE.PL", "name": "Allegro.eu S.A.", "cat": "GPW", "cur": "PLN", "stooq": "ale", "yahoo": "ALE.WA"},
    {"symbol": "PGE.PL", "xtb": "PGE.PL", "name": "PGE Polska Grupa Energetyczna", "cat": "GPW", "cur": "PLN", "stooq": "pge", "yahoo": "PGE.WA"},
    {"symbol": "TPE.PL", "xtb": "TPE.PL", "name": "TAURON Polska Energia", "cat": "GPW", "cur": "PLN", "stooq": "tpe", "yahoo": "TPE.WA"},
    {"symbol": "MBK.PL", "xtb": "MBK.PL", "name": "mBank S.A.", "cat": "GPW", "cur": "PLN", "stooq": "mbk", "yahoo": "MBK.WA"},
    {"symbol": "BDX.PL", "xtb": "BDX.PL", "name": "Budimex S.A.", "cat": "GPW", "cur": "PLN", "stooq": "bdx", "yahoo": "BDX.WA"},
    {"symbol": "JSW.PL", "xtb": "JSW.PL", "name": "JSW S.A.", "cat": "GPW", "cur": "PLN", "stooq": "jsw", "yahoo": "JSW.WA"},
    {"symbol": "CPS.PL", "xtb": "CPS.PL", "name": "Cyfrowy Polsat S.A.", "cat": "GPW", "cur": "PLN", "stooq": "cps", "yahoo": "CPS.WA"},
    {"symbol": "EUR.PL", "xtb": "EUR.PL", "name": "Eurocash S.A.", "cat": "GPW", "cur": "PLN", "stooq": "eur", "yahoo": "EUR.WA"},
    {"symbol": "ATT.PL", "xtb": "ATT.PL", "name": "Grupa Azoty S.A.", "cat": "GPW", "cur": "PLN", "stooq": "att", "yahoo": "ATT.WA"},
    # USA
    {"symbol": "NVDA", "xtb": "NVDA.US", "name": "NVIDIA Corp.", "cat": "USA", "cur": "USD", "stooq": "nvda.us", "yahoo": "NVDA"},
    {"symbol": "AAPL", "xtb": "AAPL.US", "name": "Apple Inc.", "cat": "USA", "cur": "USD", "stooq": "aapl.us", "yahoo": "AAPL"},
    {"symbol": "MSFT", "xtb": "MSFT.US", "name": "Microsoft Corp.", "cat": "USA", "cur": "USD", "stooq": "msft.us", "yahoo": "MSFT"},
    {"symbol": "TSLA", "xtb": "TSLA.US", "name": "Tesla Inc.", "cat": "USA", "cur": "USD", "stooq": "tsla.us", "yahoo": "TSLA"},
    {"symbol": "META", "xtb": "META.US", "name": "Meta Platforms Inc.", "cat": "USA", "cur": "USD", "stooq": "meta.us", "yahoo": "META"},
    {"symbol": "AMD", "xtb": "AMD.US", "name": "Advanced Micro Devices", "cat": "USA", "cur": "USD", "stooq": "amd.us", "yahoo": "AMD"},
    {"symbol": "PLTR", "xtb": "PLTR.US", "name": "Palantir Technologies", "cat": "USA", "cur": "USD", "stooq": "pltr.us", "yahoo": "PLTR"},
    {"symbol": "AMZN", "xtb": "AMZN.US", "name": "Amazon.com Inc.", "cat": "USA", "cur": "USD", "stooq": "amzn.us", "yahoo": "AMZN"},
    {"symbol": "GOOGL", "xtb": "GOOGL.US", "name": "Alphabet Inc. (Class A)", "cat": "USA", "cur": "USD", "stooq": "googl.us", "yahoo": "GOOGL"},
    {"symbol": "NFLX", "xtb": "NFLX.US", "name": "Netflix Inc.", "cat": "USA", "cur": "USD", "stooq": "nflx.us", "yahoo": "NFLX"},
    {"symbol": "AVGO", "xtb": "AVGO.US", "name": "Broadcom Inc.", "cat": "USA", "cur": "USD", "stooq": "avgo.us", "yahoo": "AVGO"},
    {"symbol": "ORCL", "xtb": "ORCL.US", "name": "Oracle Corp.", "cat": "USA", "cur": "USD", "stooq": "orcl.us", "yahoo": "ORCL"},
    {"symbol": "CRM", "xtb": "CRM.US", "name": "Salesforce Inc.", "cat": "USA", "cur": "USD", "stooq": "crm.us", "yahoo": "CRM"},
    {"symbol": "ADBE", "xtb": "ADBE.US", "name": "Adobe Inc.", "cat": "USA", "cur": "USD", "stooq": "adbe.us", "yahoo": "ADBE"},
    {"symbol": "INTC", "xtb": "INTC.US", "name": "Intel Corp.", "cat": "USA", "cur": "USD", "stooq": "intc.us", "yahoo": "INTC"},
    {"symbol": "QCOM", "xtb": "QCOM.US", "name": "Qualcomm Inc.", "cat": "USA", "cur": "USD", "stooq": "qcom.us", "yahoo": "QCOM"},
    {"symbol": "TXN", "xtb": "TXN.US", "name": "Texas Instruments Inc.", "cat": "USA", "cur": "USD", "stooq": "txn.us", "yahoo": "TXN"},
    {"symbol": "MU", "xtb": "MU.US", "name": "Micron Technology Inc.", "cat": "USA", "cur": "USD", "stooq": "mu.us", "yahoo": "MU"},
    {"symbol": "JPM", "xtb": "JPM.US", "name": "JPMorgan Chase & Co.", "cat": "USA", "cur": "USD", "stooq": "jpm.us", "yahoo": "JPM"},
    {"symbol": "BAC", "xtb": "BAC.US", "name": "Bank of America Corp.", "cat": "USA", "cur": "USD", "stooq": "bac.us", "yahoo": "BAC"},
    {"symbol": "GS", "xtb": "GS.US", "name": "Goldman Sachs Group Inc.", "cat": "USA", "cur": "USD", "stooq": "gs.us", "yahoo": "GS"},
    {"symbol": "V", "xtb": "V.US", "name": "Visa Inc.", "cat": "USA", "cur": "USD", "stooq": "v.us", "yahoo": "V"},
    {"symbol": "MA", "xtb": "MA.US", "name": "Mastercard Inc.", "cat": "USA", "cur": "USD", "stooq": "ma.us", "yahoo": "MA"},
    {"symbol": "JNJ", "xtb": "JNJ.US", "name": "Johnson & Johnson", "cat": "USA", "cur": "USD", "stooq": "jnj.us", "yahoo": "JNJ"},
    {"symbol": "PFE", "xtb": "PFE.US", "name": "Pfizer Inc.", "cat": "USA", "cur": "USD", "stooq": "pfe.us", "yahoo": "PFE"},
    {"symbol": "LLY", "xtb": "LLY.US", "name": "Eli Lilly and Co.", "cat": "USA", "cur": "USD", "stooq": "lly.us", "yahoo": "LLY"},
    {"symbol": "UNH", "xtb": "UNH.US", "name": "UnitedHealth Group Inc.", "cat": "USA", "cur": "USD", "stooq": "unh.us", "yahoo": "UNH"},
    {"symbol": "WMT", "xtb": "WMT.US", "name": "Walmart Inc.", "cat": "USA", "cur": "USD", "stooq": "wmt.us", "yahoo": "WMT"},
    {"symbol": "COST", "xtb": "COST.US", "name": "Costco Wholesale Corp.", "cat": "USA", "cur": "USD", "stooq": "cost.us", "yahoo": "COST"},
    {"symbol": "KO", "xtb": "KO.US", "name": "Coca-Cola Co.", "cat": "USA", "cur": "USD", "stooq": "ko.us", "yahoo": "KO"},
    {"symbol": "PEP", "xtb": "PEP.US", "name": "PepsiCo Inc.", "cat": "USA", "cur": "USD", "stooq": "pep.us", "yahoo": "PEP"},
    {"symbol": "DIS", "xtb": "DIS.US", "name": "Walt Disney Co.", "cat": "USA", "cur": "USD", "stooq": "dis.us", "yahoo": "DIS"},
    {"symbol": "BA", "xtb": "BA.US", "name": "Boeing Co.", "cat": "USA", "cur": "USD", "stooq": "ba.us", "yahoo": "BA"},
    {"symbol": "CAT", "xtb": "CAT.US", "name": "Caterpillar Inc.", "cat": "USA", "cur": "USD", "stooq": "cat.us", "yahoo": "CAT"},
    {"symbol": "XOM", "xtb": "XOM.US", "name": "Exxon Mobil Corp.", "cat": "USA", "cur": "USD", "stooq": "xom.us", "yahoo": "XOM"},
    {"symbol": "CVX", "xtb": "CVX.US", "name": "Chevron Corp.", "cat": "USA", "cur": "USD", "stooq": "cvx.us", "yahoo": "CVX"},
    {"symbol": "NKE", "xtb": "NKE.US", "name": "Nike Inc.", "cat": "USA", "cur": "USD", "stooq": "nke.us", "yahoo": "NKE"},
    {"symbol": "MCD", "xtb": "MCD.US", "name": "McDonald's Corp.", "cat": "USA", "cur": "USD", "stooq": "mcd.us", "yahoo": "MCD"},
    {"symbol": "SBUX", "xtb": "SBUX.US", "name": "Starbucks Corp.", "cat": "USA", "cur": "USD", "stooq": "sbux.us", "yahoo": "SBUX"},
    {"symbol": "UBER", "xtb": "UBER.US", "name": "Uber Technologies Inc.", "cat": "USA", "cur": "USD", "stooq": "uber.us", "yahoo": "UBER"},
    {"symbol": "COIN", "xtb": "COIN.US", "name": "Coinbase Global Inc.", "cat": "USA", "cur": "USD", "stooq": "coin.us", "yahoo": "COIN"},
    {"symbol": "MSTR", "xtb": "MSTR.US", "name": "MicroStrategy Inc.", "cat": "USA", "cur": "USD", "stooq": "mstr.us", "yahoo": "MSTR"},
    {"symbol": "SMCI", "xtb": "SMCI.US", "name": "Super Micro Computer Inc.", "cat": "USA", "cur": "USD", "stooq": "smci.us", "yahoo": "SMCI"},
    {"symbol": "ARM", "xtb": "ARM.US", "name": "Arm Holdings plc (ADR)", "cat": "USA", "cur": "USD", "stooq": "arm.us", "yahoo": "ARM"},
    {"symbol": "TSM", "xtb": "TSM.US", "name": "Taiwan Semiconductor (ADR)", "cat": "USA", "cur": "USD", "stooq": "tsm.us", "yahoo": "TSM"},
    {"symbol": "BABA", "xtb": "BABA.US", "name": "Alibaba Group (ADR)", "cat": "USA", "cur": "USD", "stooq": "baba.us", "yahoo": "BABA"},
    {"symbol": "SHOP", "xtb": "SHOP.US", "name": "Shopify Inc.", "cat": "USA", "cur": "USD", "stooq": "shop.us", "yahoo": "SHOP"},
    {"symbol": "PYPL", "xtb": "PYPL.US", "name": "PayPal Holdings Inc.", "cat": "USA", "cur": "USD", "stooq": "pypl.us", "yahoo": "PYPL"},
    {"symbol": "CSCO", "xtb": "CSCO.US", "name": "Cisco Systems Inc.", "cat": "USA", "cur": "USD", "stooq": "csco.us", "yahoo": "CSCO"},
    {"symbol": "IBM", "xtb": "IBM.US", "name": "International Business Machines", "cat": "USA", "cur": "USD", "stooq": "ibm.us", "yahoo": "IBM"},
    {"symbol": "BRK-B", "xtb": "BRKB.US", "name": "Berkshire Hathaway Inc. (Class B)", "cat": "USA", "cur": "USD", "stooq": "brk-b.us", "yahoo": "BRK-B"},
    # Europa i Indeksy
    {"symbol": "^GSPC", "xtb": "US500", "name": "S&P 500 (Indeks USA)", "cat": "Europa / Indeksy", "cur": "USD", "stooq": "^spx", "yahoo": "^GSPC"},
    {"symbol": "^NDX", "xtb": "US100", "name": "NASDAQ 100 (Indeks USA)", "cat": "Europa / Indeksy", "cur": "USD", "stooq": "^ndq", "yahoo": "^NDX"},
    {"symbol": "^DJI", "xtb": "US30", "name": "Dow Jones Industrial Average (Indeks USA)", "cat": "Europa / Indeksy", "cur": "USD", "stooq": "^dji", "yahoo": "^DJI"},
    {"symbol": "^RUT", "xtb": "US2000", "name": "Russell 2000 (Indeks USA)", "cat": "Europa / Indeksy", "cur": "USD", "stooq": "^rut", "yahoo": "^RUT"},
    {"symbol": "^VIX", "xtb": "VIX", "name": "VIX (Indeks zmienności)", "cat": "Europa / Indeksy", "cur": "USD", "stooq": "^vix", "yahoo": "^VIX"},
    {"symbol": "^GDAXI", "xtb": "DE40", "name": "DAX 40 (Indeks Niemcy)", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "^dax", "yahoo": "^GDAXI"},
    {"symbol": "^FTSE", "xtb": "UK100", "name": "FTSE 100 (Indeks Wielka Brytania)", "cat": "Europa / Indeksy", "cur": "GBP", "stooq": "^ukx", "yahoo": "^FTSE"},
    {"symbol": "^FCHI", "xtb": "FR40", "name": "CAC 40 (Indeks Francja)", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "^cac", "yahoo": "^FCHI"},
    {"symbol": "^STOXX50E", "xtb": "EU50", "name": "Euro Stoxx 50 (Indeks Europa)", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "^sx5e", "yahoo": "^STOXX50E"},
    {"symbol": "^N225", "xtb": "JAP225", "name": "Nikkei 225 (Indeks Japonia)", "cat": "Europa / Indeksy", "cur": "JPY", "stooq": "^nkx", "yahoo": "^N225"},
    {"symbol": "^HSI", "xtb": "HK50", "name": "Hang Seng (Indeks Hongkong)", "cat": "Europa / Indeksy", "cur": "HKD", "stooq": "^hsi", "yahoo": "^HSI"},
    {"symbol": "^AXJO", "xtb": "AUS200", "name": "S&P/ASX 200 (Indeks Australia)", "cat": "Europa / Indeksy", "cur": "AUD", "stooq": "^asx", "yahoo": "^AXJO"},
    {"symbol": "^IBEX", "xtb": "ES35", "name": "IBEX 35 (Indeks Hiszpania)", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "^ibex", "yahoo": "^IBEX"},
    {"symbol": "^SSMI", "xtb": "SMI20", "name": "SMI (Indeks Szwajcaria)", "cat": "Europa / Indeksy", "cur": "CHF", "stooq": "^smi", "yahoo": "^SSMI"},
    {"symbol": "SAP.DE", "xtb": "SAP.DE", "name": "SAP SE", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "sap.de", "yahoo": "SAP.DE"},
    {"symbol": "SIE.DE", "xtb": "SIE.DE", "name": "Siemens AG", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "sie.de", "yahoo": "SIE.DE"},
    {"symbol": "ALV.DE", "xtb": "ALV.DE", "name": "Allianz SE", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "alv.de", "yahoo": "ALV.DE"},
    {"symbol": "BAS.DE", "xtb": "BAS.DE", "name": "BASF SE", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "bas.de", "yahoo": "BAS.DE"},
    {"symbol": "BAYN.DE", "xtb": "BAYN.DE", "name": "Bayer AG", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "bayn.de", "yahoo": "BAYN.DE"},
    {"symbol": "BMW.DE", "xtb": "BMW.DE", "name": "BMW AG", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "bmw.de", "yahoo": "BMW.DE"},
    {"symbol": "MBG.DE", "xtb": "MBG.DE", "name": "Mercedes-Benz Group AG", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "mbg.de", "yahoo": "MBG.DE"},
    {"symbol": "AIR.DE", "xtb": "AIR.DE", "name": "Airbus SE", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "air.de", "yahoo": "AIR.DE"},
    {"symbol": "MC.PA", "xtb": "MC.FR", "name": "LVMH Moët Hennessy", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "mc.fr", "yahoo": "MC.PA"},
    {"symbol": "OR.PA", "xtb": "OR.FR", "name": "L'Oréal S.A.", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "or.fr", "yahoo": "OR.PA"},
    {"symbol": "SAN.PA", "xtb": "SAN.FR", "name": "Sanofi S.A.", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "san.fr", "yahoo": "SAN.PA"},
    {"symbol": "TTE.PA", "xtb": "TTE.FR", "name": "TotalEnergies SE", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "tte.fr", "yahoo": "TTE.PA"},
    {"symbol": "BNP.PA", "xtb": "BNP.FR", "name": "BNP Paribas S.A.", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "bnp.fr", "yahoo": "BNP.PA"},
    {"symbol": "ASML.AS", "xtb": "ASML.NL", "name": "ASML Holding N.V.", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "asml.nl", "yahoo": "ASML.AS"},
    {"symbol": "ADYEN.AS", "xtb": "ADYEN.NL", "name": "Adyen N.V.", "cat": "Europa / Indeksy", "cur": "EUR", "stooq": "", "yahoo": "ADYEN.AS"},
    {"symbol": "SHEL.L", "xtb": "SHEL.UK", "name": "Shell plc", "cat": "Europa / Indeksy", "cur": "GBP", "stooq": "", "yahoo": "SHEL.L"},
    {"symbol": "HSBA.L", "xtb": "HSBA.UK", "name": "HSBC Holdings plc", "cat": "Europa / Indeksy", "cur": "GBP", "stooq": "hsba.uk", "yahoo": "HSBA.L"},
    {"symbol": "AZN.L", "xtb": "AZN.UK", "name": "AstraZeneca plc", "cat": "Europa / Indeksy", "cur": "GBP", "stooq": "azn.uk", "yahoo": "AZN.L"},
    {"symbol": "ULVR.L", "xtb": "ULVR.UK", "name": "Unilever plc", "cat": "Europa / Indeksy", "cur": "GBP", "stooq": "ulvr.uk", "yahoo": "ULVR.L"},
    {"symbol": "NESN.SW", "xtb": "NESN.CH", "name": "Nestlé S.A.", "cat": "Europa / Indeksy", "cur": "CHF", "stooq": "", "yahoo": "NESN.SW"},
    {"symbol": "NOVN.SW", "xtb": "NOVN.CH", "name": "Novartis AG", "cat": "Europa / Indeksy", "cur": "CHF", "stooq": "", "yahoo": "NOVN.SW"},
    {"symbol": "NOVO-B.CO", "xtb": "NOVOB.DK", "name": "Novo Nordisk A/S (B)", "cat": "Europa / Indeksy", "cur": "DKK", "stooq": "", "yahoo": "NOVO-B.CO"},
    # ETF
    {"symbol": "CSPX.UK", "xtb": "CSPX.UK", "name": "iShares Core S&P 500 UCITS ETF", "cat": "ETF", "cur": "USD", "stooq": "cspx.uk", "yahoo": "CSPX.L"},
    {"symbol": "VUAA.DE", "xtb": "VUAA.DE", "name": "Vanguard S&P 500 UCITS ETF (Acc)", "cat": "ETF", "cur": "EUR", "stooq": "vuaa.de", "yahoo": "VUAA.DE"},
    {"symbol": "SXR8.DE", "xtb": "SXR8.DE", "name": "iShares Core S&P 500 UCITS ETF (EUR)", "cat": "ETF", "cur": "EUR", "stooq": "sxr8.de", "yahoo": "SXR8.DE"},
    {"symbol": "EUNL.DE", "xtb": "EUNL.DE", "name": "iShares Core MSCI World UCITS ETF", "cat": "ETF", "cur": "EUR", "stooq": "eunl.de", "yahoo": "EUNL.DE"},
    {"symbol": "VWCE.DE", "xtb": "VWCE.DE", "name": "Vanguard FTSE All-World UCITS ETF", "cat": "ETF", "cur": "EUR", "stooq": "vwce.de", "yahoo": "VWCE.DE"},
    {"symbol": "SXRV.DE", "xtb": "SXRV.DE", "name": "iShares Nasdaq 100 UCITS ETF", "cat": "ETF", "cur": "EUR", "stooq": "sxrv.de", "yahoo": "SXRV.DE"},
    {"symbol": "IS3N.DE", "xtb": "IS3N.DE", "name": "iShares Core MSCI EM IMI UCITS ETF", "cat": "ETF", "cur": "EUR", "stooq": "is3n.de", "yahoo": "IS3N.DE"},
    {"symbol": "EXSA.DE", "xtb": "EXSA.DE", "name": "iShares STOXX Europe 600 UCITS ETF", "cat": "ETF", "cur": "EUR", "stooq": "exsa.de", "yahoo": "EXSA.DE"},
    {"symbol": "4GLD.DE", "xtb": "4GLD.DE", "name": "Xetra-Gold ETC (Złoto fizyczne)", "cat": "ETF", "cur": "EUR", "stooq": "4gld.de", "yahoo": "4GLD.DE"},
    {"symbol": "ETFBW20TR.PL", "xtb": "ETFBW20TR.PL", "name": "Beta ETF WIG20TR (GPW)", "cat": "ETF", "cur": "PLN", "stooq": "etfbw20tr", "yahoo": "ETFBW20TR.WA"},
    {"symbol": "ETFBM40TR.PL", "xtb": "ETFBM40TR.PL", "name": "Beta ETF mWIG40TR (GPW)", "cat": "ETF", "cur": "PLN", "stooq": "etfbm40tr", "yahoo": "ETFBM40TR.WA"},
    {"symbol": "ETFBSPXPL.PL", "xtb": "ETFBSPXPL.PL", "name": "Beta ETF S&P 500 PLN-Hedged (GPW)", "cat": "ETF", "cur": "PLN", "stooq": "etfbspxpl", "yahoo": "ETFBSPXPL.WA"},
    {"symbol": "SPY", "xtb": "SPY.US", "name": "SPDR S&P 500 ETF Trust", "cat": "ETF", "cur": "USD", "stooq": "spy.us", "yahoo": "SPY"},
    {"symbol": "QQQ", "xtb": "QQQ.US", "name": "Invesco QQQ Trust (Nasdaq 100)", "cat": "ETF", "cur": "USD", "stooq": "qqq.us", "yahoo": "QQQ"},
    {"symbol": "VOO", "xtb": "VOO.US", "name": "Vanguard S&P 500 ETF", "cat": "ETF", "cur": "USD", "stooq": "voo.us", "yahoo": "VOO"},
    {"symbol": "VTI", "xtb": "VTI.US", "name": "Vanguard Total Stock Market ETF", "cat": "ETF", "cur": "USD", "stooq": "vti.us", "yahoo": "VTI"},
    {"symbol": "IWM", "xtb": "IWM.US", "name": "iShares Russell 2000 ETF", "cat": "ETF", "cur": "USD", "stooq": "iwm.us", "yahoo": "IWM"},
    {"symbol": "DIA", "xtb": "DIA.US", "name": "SPDR Dow Jones Industrial Average ETF", "cat": "ETF", "cur": "USD", "stooq": "dia.us", "yahoo": "DIA"},
    {"symbol": "ARKK", "xtb": "ARKK.US", "name": "ARK Innovation ETF", "cat": "ETF", "cur": "USD", "stooq": "arkk.us", "yahoo": "ARKK"},
    {"symbol": "XLK", "xtb": "XLK.US", "name": "Technology Select Sector SPDR", "cat": "ETF", "cur": "USD", "stooq": "xlk.us", "yahoo": "XLK"},
    {"symbol": "XLF", "xtb": "XLF.US", "name": "Financial Select Sector SPDR", "cat": "ETF", "cur": "USD", "stooq": "xlf.us", "yahoo": "XLF"},
    {"symbol": "XLE", "xtb": "XLE.US", "name": "Energy Select Sector SPDR", "cat": "ETF", "cur": "USD", "stooq": "xle.us", "yahoo": "XLE"},
    {"symbol": "XLV", "xtb": "XLV.US", "name": "Health Care Select Sector SPDR", "cat": "ETF", "cur": "USD", "stooq": "xlv.us", "yahoo": "XLV"},
    {"symbol": "TLT", "xtb": "TLT.US", "name": "iShares 20+ Year Treasury Bond ETF", "cat": "ETF", "cur": "USD", "stooq": "tlt.us", "yahoo": "TLT"},
    {"symbol": "EEM", "xtb": "EEM.US", "name": "iShares MSCI Emerging Markets ETF", "cat": "ETF", "cur": "USD", "stooq": "eem.us", "yahoo": "EEM"},
    {"symbol": "INDA", "xtb": "INDA.US", "name": "iShares MSCI India ETF", "cat": "ETF", "cur": "USD", "stooq": "inda.us", "yahoo": "INDA"},
    {"symbol": "IWDA.AS", "xtb": "IWDA.NL", "name": "iShares Core MSCI World UCITS ETF (Acc)", "cat": "ETF", "cur": "EUR", "stooq": "", "yahoo": "IWDA.AS"},
    {"symbol": "VUSA.L", "xtb": "VUSA.UK", "name": "Vanguard S&P 500 UCITS ETF (Dist)", "cat": "ETF", "cur": "GBP", "stooq": "vusa.uk", "yahoo": "VUSA.L"},
    {"symbol": "VUAA.L", "xtb": "VUAA.UK", "name": "Vanguard S&P 500 UCITS ETF (Acc)", "cat": "ETF", "cur": "USD", "stooq": "", "yahoo": "VUAA.L"},
    {"symbol": "VWRA.L", "xtb": "VWRA.UK", "name": "Vanguard FTSE All-World UCITS ETF (Acc)", "cat": "ETF", "cur": "USD", "stooq": "", "yahoo": "VWRA.L"},
    {"symbol": "EIMI.L", "xtb": "EIMI.UK", "name": "iShares Core MSCI EM IMI UCITS ETF", "cat": "ETF", "cur": "USD", "stooq": "", "yahoo": "EIMI.L"},
    # Surowce
    {"symbol": "GLD", "xtb": "GOLD", "name": "Złoto (Futures / XAUUSD)", "cat": "Surowce", "cur": "USD", "stooq": "xauusd", "yahoo": "GC=F"},
    {"symbol": "SLV", "xtb": "SILVER", "name": "Srebro (Futures / XAGUSD)", "cat": "Surowce", "cur": "USD", "stooq": "xagusd", "yahoo": "SI=F"},
    {"symbol": "OIL", "xtb": "OIL.WTI", "name": "Ropa WTI (Crude Oil)", "cat": "Surowce", "cur": "USD", "stooq": "cl.f", "yahoo": "CL=F"},
    {"symbol": "BRENT", "xtb": "OIL.BRENT", "name": "Ropa Brent", "cat": "Surowce", "cur": "USD", "stooq": "cb.f", "yahoo": "BZ=F"},
    {"symbol": "NATGAS", "xtb": "NATGAS", "name": "Gaz ziemny (Henry Hub)", "cat": "Surowce", "cur": "USD", "stooq": "ng.f", "yahoo": "NG=F"},
    {"symbol": "COPPER", "xtb": "COPPER", "name": "Miedź (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "hg.f", "yahoo": "HG=F"},
    {"symbol": "PLATINUM", "xtb": "PLATINUM", "name": "Platyna (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "pl.f", "yahoo": "PL=F"},
    {"symbol": "PALLADIUM", "xtb": "PALLADIUM", "name": "Pallad (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "pa.f", "yahoo": "PA=F"},
    {"symbol": "CORN", "xtb": "CORN", "name": "Kukurydza (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "zc.f", "yahoo": "ZC=F"},
    {"symbol": "WHEAT", "xtb": "WHEAT", "name": "Pszenica (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "zw.f", "yahoo": "ZW=F"},
    {"symbol": "COFFEE", "xtb": "COFFEE", "name": "Kawa (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "kc.f", "yahoo": "KC=F"},
    {"symbol": "SUGAR", "xtb": "SUGAR", "name": "Cukier (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "sb.f", "yahoo": "SB=F"},
    {"symbol": "COCOA", "xtb": "COCOA", "name": "Kakao (Futures)", "cat": "Surowce", "cur": "USD", "stooq": "cc.f", "yahoo": "CC=F"},
    {"symbol": "CATTLE", "xtb": "CATTLE", "name": "Bydło (Live Cattle)", "cat": "Surowce", "cur": "USD", "stooq": "le.f", "yahoo": "LE=F"},
    # Forex / Krypto
    {"symbol": "EURPLN", "xtb": "EURPLN", "name": "EUR / PLN (Forex)", "cat": "Forex / Krypto", "cur": "PLN", "stooq": "eurpln", "yahoo": "EURPLN=X"},
    {"symbol": "USDPLN", "xtb": "USDPLN", "name": "USD / PLN (Forex)", "cat": "Forex / Krypto", "cur": "PLN", "stooq": "usdpln", "yahoo": "USDPLN=X"},
    {"symbol": "GBPPLN", "xtb": "GBPPLN", "name": "GBP / PLN (Forex)", "cat": "Forex / Krypto", "cur": "PLN", "stooq": "gbppln", "yahoo": "GBPPLN=X"},
    {"symbol": "CHFPLN", "xtb": "CHFPLN", "name": "CHF / PLN (Forex)", "cat": "Forex / Krypto", "cur": "PLN", "stooq": "chfpln", "yahoo": "CHFPLN=X"},
    {"symbol": "EURUSD", "xtb": "EURUSD", "name": "EUR / USD (Forex)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "eurusd", "yahoo": "EURUSD=X"},
    {"symbol": "GBPUSD", "xtb": "GBPUSD", "name": "GBP / USD (Forex)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "gbpusd", "yahoo": "GBPUSD=X"},
    {"symbol": "USDJPY", "xtb": "USDJPY", "name": "USD / JPY (Forex)", "cat": "Forex / Krypto", "cur": "JPY", "stooq": "usdjpy", "yahoo": "USDJPY=X"},
    {"symbol": "USDCHF", "xtb": "USDCHF", "name": "USD / CHF (Forex)", "cat": "Forex / Krypto", "cur": "CHF", "stooq": "usdchf", "yahoo": "USDCHF=X"},
    {"symbol": "AUDUSD", "xtb": "AUDUSD", "name": "AUD / USD (Forex)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "audusd", "yahoo": "AUDUSD=X"},
    {"symbol": "USDCAD", "xtb": "USDCAD", "name": "USD / CAD (Forex)", "cat": "Forex / Krypto", "cur": "CAD", "stooq": "usdcad", "yahoo": "USDCAD=X"},
    {"symbol": "NZDUSD", "xtb": "NZDUSD", "name": "NZD / USD (Forex)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "nzdusd", "yahoo": "NZDUSD=X"},
    {"symbol": "EURGBP", "xtb": "EURGBP", "name": "EUR / GBP (Forex)", "cat": "Forex / Krypto", "cur": "GBP", "stooq": "eurgbp", "yahoo": "EURGBP=X"},
    {"symbol": "EURJPY", "xtb": "EURJPY", "name": "EUR / JPY (Forex)", "cat": "Forex / Krypto", "cur": "JPY", "stooq": "eurjpy", "yahoo": "EURJPY=X"},
    {"symbol": "GBPJPY", "xtb": "GBPJPY", "name": "GBP / JPY (Forex)", "cat": "Forex / Krypto", "cur": "JPY", "stooq": "gbpjpy", "yahoo": "GBPJPY=X"},
    {"symbol": "EURCHF", "xtb": "EURCHF", "name": "EUR / CHF (Forex)", "cat": "Forex / Krypto", "cur": "CHF", "stooq": "eurchf", "yahoo": "EURCHF=X"},
    {"symbol": "AUDJPY", "xtb": "AUDJPY", "name": "AUD / JPY (Forex)", "cat": "Forex / Krypto", "cur": "JPY", "stooq": "audjpy", "yahoo": "AUDJPY=X"},
    {"symbol": "USDTRY", "xtb": "USDTRY", "name": "USD / TRY (Forex)", "cat": "Forex / Krypto", "cur": "TRY", "stooq": "usdtry", "yahoo": "USDTRY=X"},
    {"symbol": "BTC", "xtb": "BITCOIN", "name": "Bitcoin (BTC / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "btc.v", "yahoo": "BTC-USD"},
    {"symbol": "ETH", "xtb": "ETHEREUM", "name": "Ethereum (ETH / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "eth.v", "yahoo": "ETH-USD"},
    {"symbol": "SOL", "xtb": "SOLANA", "name": "Solana (SOL / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "sol.v", "yahoo": "SOL-USD"},
    {"symbol": "XRP", "xtb": "XRP", "name": "XRP (XRP / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "xrp.v", "yahoo": "XRP-USD"},
    {"symbol": "ADA", "xtb": "CARDANO", "name": "Cardano (ADA / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "ada.v", "yahoo": "ADA-USD"},
    {"symbol": "DOGE", "xtb": "DOGECOIN", "name": "Dogecoin (DOGE / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "doge.v", "yahoo": "DOGE-USD"},
    {"symbol": "BNB", "xtb": "BNB", "name": "BNB (BNB / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "bnb.v", "yahoo": "BNB-USD"},
    {"symbol": "DOT", "xtb": "POLKADOT", "name": "Polkadot (DOT / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "dot.v", "yahoo": "DOT-USD"},
    {"symbol": "AVAX", "xtb": "AVALANCHE", "name": "Avalanche (AVAX / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "avax.v", "yahoo": "AVAX-USD"},
    {"symbol": "LINK", "xtb": "CHAINLINK", "name": "Chainlink (LINK / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "link.v", "yahoo": "LINK-USD"},
    {"symbol": "LTC", "xtb": "LITECOIN", "name": "Litecoin (LTC / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "ltc.v", "yahoo": "LTC-USD"},
    {"symbol": "BCH", "xtb": "BITCOIN.CASH", "name": "Bitcoin Cash (BCH / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "bch.v", "yahoo": "BCH-USD"},
    {"symbol": "TRX", "xtb": "TRON", "name": "TRON (TRX / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "trx.v", "yahoo": "TRX-USD"},
    {"symbol": "ATOM", "xtb": "COSMOS", "name": "Cosmos (ATOM / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "atom.v", "yahoo": "ATOM-USD"},
    {"symbol": "XLM", "xtb": "STELLAR", "name": "Stellar (XLM / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "xlm.v", "yahoo": "XLM-USD"},
    {"symbol": "NEAR", "xtb": "NEAR", "name": "NEAR Protocol (NEAR / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "near.v", "yahoo": "NEAR-USD"},
    {"symbol": "UNI", "xtb": "UNISWAP", "name": "Uniswap (UNI / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "uni.v", "yahoo": "UNI7083-USD"},
    {"symbol": "ETC", "xtb": "ETHEREUM.CLASSIC", "name": "Ethereum Classic (ETC / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "etc.v", "yahoo": "ETC-USD"},
    {"symbol": "XMR", "xtb": "MONERO", "name": "Monero (XMR / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "xmr.v", "yahoo": "XMR-USD"},
    {"symbol": "AAVE", "xtb": "AAVE", "name": "Aave (AAVE / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "aave.v", "yahoo": "AAVE-USD"},
    {"symbol": "OP", "xtb": "OPTIMISM", "name": "Optimism (OP / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "op.v", "yahoo": "OP-USD"},
    {"symbol": "INJ", "xtb": "INJECTIVE", "name": "Injective (INJ / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "inj.v", "yahoo": "INJ-USD"},
    {"symbol": "FIL", "xtb": "FILECOIN", "name": "Filecoin (FIL / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "fil.v", "yahoo": "FIL-USD"},
    {"symbol": "ICP", "xtb": "INTERNET.COMPUTER", "name": "Internet Computer (ICP / USD)", "cat": "Forex / Krypto", "cur": "USD", "stooq": "icp.v", "yahoo": "ICP-USD"},
]

POS_WORDS = (
    "wzrost", "zysk", "rekord", "przebija", "lepsze", "optymizm", "kupuj", "rekomendacja",
    "dywidenda", "sukces", "przełom", "hossa", "umacnia", "zwiększa", "odbicie", "powyżej",
    "surge", "rally", "beat", "growth", "profit", "upgrade", "bullish", "record", "gain",
    "strong", "boost", "soars", "jumps", "outperform", "breakout", "buyback"
)
NEG_WORDS = (
    "spadek", "strata", "ryzyko", "kryzys", "kara", "pozew", "gorsze", "wyprzedaż",
    "obniża", "recesja", "wojna", "cła", "bessa", "załamanie", "osłabia", "poniżej",
    "crash", "drop", "loss", "downgrade", "bearish", "miss", "warning", "lawsuit",
    "selloff", "weak", "cut", "plunge", "slump", "tariff", "inflation", "default"
)


def sanitize(text: str) -> str:
    out = text or ""
    for pat in SECRET_PATTERNS:
        out = pat.sub("[UKRYTO]", out)
    return out[:320]


def clean_html(raw: str) -> str:
    if not raw:
        return ""
    text = html.unescape(raw)
    text = re.sub(r"<[^>]+>", " ", text)
    text = re.sub(r"\s+", " ", text).strip()
    return text


def parse_rfc_date(date_str: str) -> int:
    if not date_str:
        return int(time.time() * 1000)
    try:
        dt = email.utils.parsedate_to_datetime(date_str)
        return int(dt.timestamp() * 1000)
    except Exception:
        return int(time.time() * 1000)


POS_WORD_RE = re.compile(r"\b(?:" + "|".join(re.escape(w) for w in POS_WORDS) + r")\b")
NEG_WORD_RE = re.compile(r"\b(?:" + "|".join(re.escape(w) for w in NEG_WORDS) + r")\b")


def score_sentiment(text: str) -> tuple[str, float]:
    lower = (text or "").lower()
    pos = len(set(POS_WORD_RE.findall(lower)))
    neg = len(set(NEG_WORD_RE.findall(lower)))
    raw = (pos - neg) / (pos + neg + 2.0)
    raw = max(-1.0, min(1.0, raw))
    if raw >= 0.16:
        return "Pozytywny", round(raw, 2)
    if raw <= -0.16:
        return "Negatywny", round(raw, 2)
    return "Neutralny", round(raw, 2)


def detect_symbols(text: str) -> list[str]:
    upper = (text or "").upper()
    hits = []
    for item in CATALOG:
        base = item["symbol"].split(".")[0]
        first_word = item["name"].split(" ")[0].upper()
        if (len(base) >= 3 and re.search(rf"\b{re.escape(base)}\b", upper)) or (
            len(first_word) >= 4 and first_word in upper
        ):
            hits.append(item["symbol"])
    return hits[:4]


RISK_CATEGORIES = {
    "Prawne / regulacyjne": ("pozew", "kara", "uokik", "knf", "sec", "sąd", "dochodzenie", "lawsuit", "fine", "antitrust", "investigation", "fraud", "sued", "regulatory"),
    "Wyniki / finanse": ("strata", "dług", "obniża", "ostrzega", "bankructw", "loss", "debt", "downgrade", "miss", "guidance cut", "bankrupt", "default", "layoff", "zwolnieni"),
    "Makro / geopolityka": ("wojna", "cła", "inflacj", "stopy", "recesj", "sankcj", "tariff", "sanction", "war", "inflation", "rate hike", "recession", "geopolit"),
    "Zmienność / rynek": ("wyprzedaż", "krach", "załamanie", "bańk", "crash", "plunge", "selloff", "volatility", "slump", "bubble", "drop", "spadek"),
}
CATALYST_WORDS = ("zysk", "rekord", "dywidend", "wzrost", "przejęci", "kontrakt", "kupuj", "upgrade", "beat", "buyback", "record", "partnership", "growth", "profit", "surge", "rally")


def fetch_yahoo_news_search(query: str, limit: int = 12) -> list[dict]:
    url = f"https://query1.finance.yahoo.com/v1/finance/search?q={urllib.parse.quote(query)}&quotesCount=0&newsCount={max(1, min(15, limit))}"
    raw = fetch_url_bytes(url, timeout=10).decode("utf-8", "ignore")
    data = json.loads(raw)
    out = []
    for n in (data.get("news") or []):
        title = clean_html(n.get("title") or "")
        if not title:
            continue
        pub_s = int(n.get("providerPublishTime") or 0)
        pub_name = clean_html(n.get("publisher") or "Yahoo Finance News")
        sent, score = score_sentiment(title)
        out.append({
            "title": title,
            "summary": f"Źródło: {pub_name} (Yahoo News Search). Kliknij „Źródło”, aby otworzyć pełny artykuł.",
            "source": pub_name,
            "feed": "Yahoo News JSON",
            "url": (n.get("link") or "").strip(),
            "publishedAtMs": pub_s * 1000 if pub_s > 0 else int(time.time() * 1000),
            "symbols": detect_symbols(title),
            "sent": sent,
            "score": score,
        })
    return out


def assess_company_risk(query: str, articles: list[dict], sources_used: list[str]) -> dict:
    if not articles:
        return {
            "query": query, "score": None, "level": "Brak danych", "avgSentiment": None,
            "positive": 0, "neutral": 0, "negative": 0, "sourcesCount": len(sources_used),
            "categories": [], "catalystsCount": 0,
            "method": "Brak artykułów — wynik ryzyka nie został wyliczony.",
            "summary": "Brak wystarczającej liczby artykułów do oceny ryzyka. Wpisz pełną nazwę firmy lub ticker.",
        }
    pos = sum(1 for a in articles if a.get("sent") == "Pozytywny")
    neg = sum(1 for a in articles if a.get("sent") == "Negatywny")
    neu = len(articles) - pos - neg
    avg_s = sum(float(a.get("score") or 0.0) for a in articles) / len(articles)

    cat_hits = []
    total_risk_hits = 0
    for cat_name, keywords in RISK_CATEGORIES.items():
        hits = 0
        examples = []
        for a in articles:
            txt = f"{a.get('title', '')} {a.get('summary', '')}".lower()
            if any(re.search(rf"\b{re.escape(kw)}\b" if len(kw) <= 4 else rf"\b{re.escape(kw)}", txt) for kw in keywords):
                hits += 1
                if len(examples) < 2:
                    examples.append(a.get("title", "")[:90])
        if hits > 0:
            total_risk_hits += hits
            cat_hits.append({"name": cat_name, "hits": hits, "examples": examples})
    cat_hits.sort(key=lambda x: x["hits"], reverse=True)

    catalysts = sum(
        1 for a in articles
        if any(re.search(rf"\b{re.escape(kw)}\b" if len(kw) <= 4 else rf"\b{re.escape(kw)}", f"{a.get('title', '')} {a.get('summary', '')}".lower()) for kw in CATALYST_WORDS)
    )

    neg_ratio = neg / len(articles)
    pos_ratio = pos / len(articles)
    risk_score = 45 + (neg_ratio - pos_ratio) * 35 + min(26, total_risk_hits * 3.5) - min(14, catalysts * 1.5)
    risk_score = max(10, min(95, int(round(risk_score))))
    level = "Wysokie" if risk_score >= 72 else ("Podwyższone" if risk_score >= 58 else ("Średnie" if risk_score >= 38 else "Niskie"))
    top_cat = f" Główny wątek ryzyka: {cat_hits[0]['name']} ({cat_hits[0]['hits']} wzmianek)." if cat_hits else " Brak wyraźnych słów kluczowych ryzyka w nagłówkach."
    summary = (
        f"Przeanalizowano {len(articles)} artykułów z {len(sources_used)} źródeł "
        f"({pos} poz., {neu} neutr., {neg} neg., średni sentyment {avg_s:+.2f})."
        f"{top_cat} Katalizatory pozytywne: {catalysts} wzmianek. "
        f"Ocena jest szacunkiem na podstawie nagłówków, nie poradą inwestycyjną."
    )
    return {
        "query": query,
        "score": risk_score,
        "level": level,
        "avgSentiment": round(avg_s, 2),
        "positive": pos,
        "neutral": neu,
        "negative": neg,
        "sourcesCount": len(sources_used),
        "categories": cat_hits,
        "catalystsCount": catalysts,
        "method": "Wskaźnik heurystyczny: 45 + (udział negatywnych − udział pozytywnych) × 35 + min(26, wzmianki ryzyka × 3,5) − min(14, katalizatory × 1,5), ograniczony do 10–95. Sentyment i słowa kluczowe pochodzą z nagłówków i opisów; to nie jest prawdopodobieństwo straty.",
        "summary": summary,
    }


if getattr(sys, "frozen", False):
    # Installed Windows builds extract bundled web assets to a temporary folder.
    # Keep user data in AppData so it survives app restarts and upgrades.
    DATA_DIR = os.path.join(
        os.environ.get("APPDATA", os.path.expanduser("~")),
        "XTB Analizator PRO",
        "data",
    )
else:
    DATA_DIR = os.path.join(BASE_DIR, "data")
PORTFOLIO_OPS_FILE = os.path.join(DATA_DIR, "portfolio_ops.json")
_NBP_CACHE: dict[str, float] = {}
_QUOTE_CACHE: dict[str, tuple[float, dict]] = {}
_HIST_CACHE: dict[str, tuple[float, dict]] = {}
_CACHE_LOCK = threading.Lock()
_SEC_CACHE: dict[str, tuple[float, dict]] = {}


def fetch_sec_company_facts(ticker: str) -> dict:
    """Free factual fallback for US issuers: official SEC ticker map + XBRL facts."""
    ticker = ticker.upper().strip()
    if not re.fullmatch(r"[A-Z0-9.-]{1,12}", ticker):
        raise ValueError("SEC obsługuje tu wyłącznie tickery spółek amerykańskich.")
    with _CACHE_LOCK:
        cached = _SEC_CACHE.get(ticker)
        if cached and time.time() - cached[0] < 6 * 3600:
            return cached[1]
    headers = {"User-Agent": "XTBAnalizator/3.2 EDGAR public data viewer", "Host": "www.sec.gov"}
    with urllib.request.urlopen(urllib.request.Request("https://www.sec.gov/files/company_tickers.json", headers=headers), timeout=15) as response:
        companies = json.loads(response.read().decode("utf-8", "ignore"))
    hit = next((x for x in companies.values() if str(x.get("ticker", "")).upper() == ticker), None)
    if not hit:
        raise ValueError("SEC nie ma sprawozdań dla tego tickera (źródło obejmuje emitentów raportujących do USA).")
    cik = str(hit["cik_str"]).zfill(10)
    req = urllib.request.Request(f"https://data.sec.gov/api/xbrl/companyfacts/CIK{cik}.json", headers={**headers, "Host": "data.sec.gov"})
    with urllib.request.urlopen(req, timeout=20) as response:
        payload = json.loads(response.read().decode("utf-8", "ignore"))
    gaap = (payload.get("facts") or {}).get("us-gaap") or {}

    aliases = {
        "totalRevenue": ("RevenueFromContractWithCustomerExcludingAssessedTax", "SalesRevenueNet", "Revenues", "RevenueFromContractWithCustomerIncludingAssessedTax"),
        "grossProfit": ("GrossProfit",), "operatingIncome": ("OperatingIncomeLoss",),
        "netIncome": ("NetIncomeLoss", "ProfitLoss"), "reportedEPS": ("EarningsPerShareDiluted", "EarningsPerShareBasic"),
        "totalAssets": ("Assets",), "totalLiabilities": ("Liabilities",),
        "totalShareholderEquity": ("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest"),
        "cashAndCashEquivalentsAtCarryingValue": ("CashAndCashEquivalentsAtCarryingValue", "CashCashEquivalentsRestrictedCashAndRestrictedCashEquivalents"),
        "operatingCashflow": ("NetCashProvidedByUsedInOperatingActivities",),
        "capitalExpenditures": ("PaymentsToAcquirePropertyPlantAndEquipment",),
        "cashflowFromFinancing": ("NetCashProvidedByUsedInFinancingActivities",),
    }

    def concept_values(names, units, annual):
        values = []
        for name in names:
            concept = gaap.get(name) or {}
            unit_sets = concept.get("units") or {}
            chosen_unit = next((u for u in units if u in unit_sets), None)
            if not chosen_unit:
                continue
            for item in unit_sets[chosen_unit]:
                form, start = item.get("form"), item.get("start")
                if form not in ("10-K", "10-Q", "20-F", "6-K") or not item.get("end"):
                    continue
                if start:
                    days = (dt.date.fromisoformat(item["end"]) - dt.date.fromisoformat(start)).days
                    if annual and not 320 <= days <= 390: continue
                    if not annual and not 65 <= days <= 115: continue
                elif name not in aliases["totalAssets"] + aliases["totalLiabilities"] + aliases["totalShareholderEquity"] + aliases["cashAndCashEquivalentsAtCarryingValue"]:
                    continue
                if annual and item.get("form") not in ("10-K", "20-F"): continue
                if not annual and item.get("form") not in ("10-Q", "6-K"): continue
                values.append(item)
            if values:
                break
        by_end = {}
        for item in sorted(values, key=lambda x: (x.get("end", ""), x.get("filed", ""))):
            by_end[item["end"]] = item
        return list(by_end.values())[-6:]

    def statement(annual, names):
        out = {}
        for field, concepts in aliases.items():
            units = ("USD/shares", "USD") if field == "reportedEPS" else ("USD",)
            for item in concept_values(concepts, units, annual):
                out.setdefault(item["end"], {"fiscalDateEnding": item["end"]})[field] = item.get("val")
        # Point-in-time balance facts have no duration, so join latest filings by period end.
        return sorted(out.values(), key=lambda x: x["fiscalDateEnding"], reverse=True)

    all_annual, all_quarterly = statement(True, aliases), statement(False, aliases)
    # Split the available facts into three clean report groups.
    income_fields = {"totalRevenue", "grossProfit", "operatingIncome", "netIncome", "reportedEPS"}
    balance_fields = {"totalAssets", "totalLiabilities", "totalShareholderEquity", "cashAndCashEquivalentsAtCarryingValue"}
    cash_fields = {"operatingCashflow", "capitalExpenditures", "cashflowFromFinancing"}
    def select_fields(rows, keys):
        return [{k: v for k, v in row.items() if k == "fiscalDateEnding" or k in keys} for row in rows if any(k in row for k in keys)]
    result = {
        "profile": {"name": payload.get("entityName") or hit.get("title")},
        "income": {"annualReports": select_fields(all_annual, income_fields), "quarterlyReports": select_fields(all_quarterly, income_fields)},
        "balance": {"annualReports": select_fields(all_annual, balance_fields), "quarterlyReports": select_fields(all_quarterly, balance_fields)},
        "cashflow": {"annualReports": select_fields(all_annual, cash_fields), "quarterlyReports": select_fields(all_quarterly, cash_fields)},
        "dividends": {"data": []}, "metrics": {}, "source": "SEC EDGAR"
    }

    div_names = ("CommonStockDividendsPerShareDeclared", "CommonStockDividendsPerShareCashPaid")
    div_values = concept_values(div_names, ("USD/shares",), False)
    result["dividends"]["data"] = [{"ex_dividend_date": x["end"], "amount": x["val"], "currency": "USD/akcję"} for x in div_values]
    # SEC reported shares + Yahoo's actual quote provide a clearly sourced market cap estimate.
    dei = (payload.get("facts") or {}).get("dei") or {}
    share_units = (dei.get("EntityCommonStockSharesOutstanding") or {}).get("units") or {}
    share_items = share_units.get("shares") or []
    share_items = sorted((x for x in share_items if x.get("val") and x.get("end")), key=lambda x: (x.get("end", ""), x.get("filed", "")))
    price_data = None
    try:
        price_data = fetch_yahoo_history(ticker, interval="1y", limit=300)
    except Exception:
        pass
    if price_data and price_data.get("candles"):
        candles = price_data["candles"]
        result["metrics"]["52WeekHigh"] = max(x["high"] for x in candles)
        result["metrics"]["52WeekLow"] = min(x["low"] for x in candles)
        if share_items:
            result["metrics"]["marketCapitalization"] = round(candles[-1]["close"] * float(share_items[-1]["val"]) / 1_000_000, 2)
        quarter_rows = result["income"]["quarterlyReports"][:4]
        eps = [float(x["reportedEPS"]) for x in quarter_rows if x.get("reportedEPS") is not None]
        if len(eps) == 4 and sum(eps) != 0:
            result["metrics"]["epsTTM"] = round(sum(eps), 4)
            result["metrics"]["peTTM"] = round(candles[-1]["close"] / sum(eps), 2)
    with _CACHE_LOCK:
        _SEC_CACHE[ticker] = (time.time(), result)
    return result


def send_email_smtp(host: str, port: int, user: str, password: str, sender: str, to_addr: str, subject: str, body: str, use_ssl: bool = False) -> None:
    if not host or not to_addr:
        raise ValueError("Podaj host SMTP oraz adres odbiorcy.")
    if not re.match(r"^[^\s@]+@[^\s@]+\.[^\s@]+$", to_addr):
        raise ValueError("Nieprawidłowy adres e-mail odbiorcy.")
    msg = EmailMessage()
    msg["Subject"] = subject or "Raport XTB Terminal"
    msg["From"] = sender or user
    msg["To"] = to_addr
    msg.set_content(body or "")
    ctx = ssl.create_default_context()
    if use_ssl or port == 465:
        with smtplib.SMTP_SSL(host, port, timeout=18, context=ctx) as srv:
            if user and password:
                srv.login(user, password)
            srv.send_message(msg)
    else:
        with smtplib.SMTP(host, port, timeout=18) as srv:
            srv.ehlo()
            srv.starttls(context=ctx)
            srv.ehlo()
            if user and password:
                srv.login(user, password)
            srv.send_message(msg)


def fetch_nbp_rate(ccy: str, iso_date: str | None = None) -> float | None:
    """Pobiera kurs średni NBP Tabela A (dla PIT-38 idzie wstecz maksymalnie 7 dni do ostatniego dnia roboczego)."""
    c = (ccy or "PLN").upper().strip()
    if c == "PLN":
        return 1.0
    from datetime import date as _date, timedelta as _td
    base_d = _date.fromisoformat(iso_date[:10]) - _td(days=1) if (iso_date and len(iso_date) >= 10) else _date.today()
    ck = f"{c}:{base_d.isoformat()}"
    if ck in _NBP_CACHE:
        return _NBP_CACHE[ck]
    for back in range(0, 8):
        cand = (base_d - _td(days=back)).isoformat()
        try:
            url = f"https://api.nbp.pl/api/exchangerates/rates/a/{c.lower()}/{cand}/?format=json"
            data = json.loads(fetch_url_bytes(url, timeout=6).decode("utf-8", "ignore"))
            mid = float(data["rates"][0]["mid"])
            _NBP_CACHE[ck] = mid
            return mid
        except Exception:
            continue
    return None


def fetch_fx_to_pln(ccy: str) -> float | None:
    """Kurs referencyjny do PLN: najpierw NBP, a gdy go brak — Frankfurter/ECB."""
    code = (ccy or "").upper().strip()
    if code == "PLN":
        return 1.0
    if not re.fullmatch(r"[A-Z]{3}", code):
        return None
    rate = fetch_nbp_rate(code)
    if rate is not None:
        return rate
    try:
        url = f"https://api.frankfurter.dev/v1/latest?base={code}&symbols=PLN"
        data = json.loads(fetch_url_bytes(url, timeout=7).decode("utf-8", "ignore"))
        value = float((data.get("rates") or {}).get("PLN"))
        return value if value > 0 else None
    except Exception:
        return None


def load_saved_ops() -> list[dict]:
    if not os.path.isfile(PORTFOLIO_OPS_FILE):
        return []
    try:
        with open(PORTFOLIO_OPS_FILE, "r", encoding="utf-8") as f:
            data = json.load(f)
            return data if isinstance(data, list) else []
    except Exception:
        return []


def save_ops_to_disk(ops: list[dict]) -> None:
    os.makedirs(os.path.dirname(PORTFOLIO_OPS_FILE), exist_ok=True)
    with open(PORTFOLIO_OPS_FILE, "w", encoding="utf-8") as f:
        json.dump(ops, f, ensure_ascii=False, indent=2)


def fetch_url_bytes(url: str, timeout: int = 12) -> bytes:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36",
            "Accept": "application/xml,text/xml,text/csv,application/json,*/*",
            "Accept-Language": "pl-PL,pl;q=0.9,en;q=0.8",
        },
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def parse_rss_feed(xml_bytes: bytes, default_source: str, limit: int = 14) -> list[dict]:
    root = ET.fromstring(xml_bytes)
    out = []
    for item in root.findall(".//item")[:limit]:
        raw_title = clean_html(item.findtext("title") or "")
        if not raw_title:
            continue
        source_el = item.find("source")
        source = clean_html(source_el.text) if source_el is not None and source_el.text else default_source
        title = raw_title
        if " - " in raw_title and (source_el is not None or default_source.startswith("Google")):
            parts = raw_title.rsplit(" - ", 1)
            title = parts[0].strip()
            if not source_el:
                source = parts[1].strip() or default_source
        desc = clean_html(item.findtext("description") or "")
        if desc.lower().startswith(title.lower()[:28]):
            desc = ""
        link = (item.findtext("link") or "").strip()
        pub_ms = parse_rfc_date((item.findtext("pubDate") or "").strip())
        sent, score = score_sentiment(f"{title} {desc}")
        out.append({
            "title": title,
            "summary": desc[:260] or f"Nagłówek pobrany z {source}. Kliknij „Źródło”, aby przeczytać pełny artykuł.",
            "source": source,
            "url": link,
            "publishedAtMs": pub_ms,
            "symbols": detect_symbols(f"{title} {desc}"),
            "sent": sent,
            "score": score,
        })
    return out


# === OBLICZENIA WSKAŹNIKÓW TECHNICZNYCH ===
def ema_series(values: list[float], period: int) -> list[float | None]:
    n = len(values)
    res: list[float | None] = [None] * n
    if n < period or period <= 0:
        return res
    k = 2.0 / (period + 1)
    sma = sum(values[:period]) / period
    res[period - 1] = sma
    prev = sma
    for i in range(period, n):
        cur = values[i] * k + prev * (1 - k)
        res[i] = cur
        prev = cur
    return res


def sma_series(values: list[float], period: int) -> list[float | None]:
    n = len(values)
    res: list[float | None] = [None] * n
    if n < period:
        return res
    window_sum = sum(values[:period])
    res[period - 1] = window_sum / period
    for i in range(period, n):
        window_sum += values[i] - values[i - period]
        res[i] = window_sum / period
    return res


def compute_indicators(candles: list[dict]) -> dict:
    closes = [c["close"] for c in candles]
    highs = [c["high"] for c in candles]
    lows = [c["low"] for c in candles]
    n = len(closes)
    if n < 2:
        return {}

    sma20 = sma_series(closes, 20)
    sma50 = sma_series(closes, 50)
    ema12 = ema_series(closes, 12)
    ema26 = ema_series(closes, 26)

    # Bollinger Bands (20, 2)
    bb_upper: list[float | None] = [None] * n
    bb_lower: list[float | None] = [None] * n
    for i in range(19, n):
        seg = closes[i - 19:i + 1]
        mean = sum(seg) / 20.0
        var = sum((x - mean) ** 2 for x in seg) / 20.0
        sd = math.sqrt(var)
        bb_upper[i] = round(mean + 2 * sd, 4)
        bb_lower[i] = round(mean - 2 * sd, 4)

    # RSI-14 (Wilder smoothing)
    rsi: list[float | None] = [None] * n
    if n > 14:
        gains = []
        losses = []
        for i in range(1, n):
            diff = closes[i] - closes[i - 1]
            gains.append(max(0.0, diff))
            losses.append(max(0.0, -diff))
        avg_g = sum(gains[:14]) / 14.0
        avg_l = sum(losses[:14]) / 14.0
        rsi[14] = 100.0 if avg_l == 0 else round(100.0 - 100.0 / (1.0 + avg_g / avg_l), 2)
        for i in range(14, len(gains)):
            avg_g = (avg_g * 13.0 + gains[i]) / 14.0
            avg_l = (avg_l * 13.0 + losses[i]) / 14.0
            rsi[i + 1] = 100.0 if avg_l == 0 else round(100.0 - 100.0 / (1.0 + avg_g / avg_l), 2)

    # MACD (12, 26, 9)
    macd_line: list[float | None] = [None] * n
    macd_vals = []
    macd_idxs = []
    for i in range(n):
        if ema12[i] is not None and ema26[i] is not None:
            v = ema12[i] - ema26[i]
            macd_line[i] = round(v, 4)
            macd_vals.append(v)
            macd_idxs.append(i)
    sig_line: list[float | None] = [None] * n
    hist_line: list[float | None] = [None] * n
    if len(macd_vals) >= 9:
        sig_raw = ema_series(macd_vals, 9)
        for idx_pos, raw_val in enumerate(sig_raw):
            if raw_val is not None:
                ci = macd_idxs[idx_pos]
                sig_line[ci] = round(raw_val, 4)
                hist_line[ci] = round(macd_vals[idx_pos] - raw_val, 4)

    # ATR-14
    trs = []
    for i in range(1, n):
        tr = max(
            highs[i] - lows[i],
            abs(highs[i] - closes[i - 1]),
            abs(lows[i] - closes[i - 1]),
        )
        trs.append(tr)
    atr14 = round(sum(trs[-14:]) / min(14, len(trs)), 4) if trs else 0.0

    # EMA 9 / 21
    ema9 = ema_series(closes, 9)
    ema21 = ema_series(closes, 21)

    # Slow Stochastic (14, 3, 3)
    raw_k: list[float | None] = [None] * n
    for i in range(13, n):
        lo14 = min(lows[i - 13:i + 1])
        hi14 = max(highs[i - 13:i + 1])
        raw_k[i] = round(((closes[i] - lo14) / (hi14 - lo14)) * 100.0, 2) if hi14 > lo14 else 50.0
    stoch_k: list[float | None] = [None] * n
    for i in range(15, n):
        win = [raw_k[j] for j in range(i - 2, i + 1) if raw_k[j] is not None]
        if len(win) == 3:
            stoch_k[i] = round(sum(win) / 3.0, 2)
    stoch_d: list[float | None] = [None] * n
    for i in range(17, n):
        win = [stoch_k[j] for j in range(i - 2, i + 1) if stoch_k[j] is not None]
        if len(win) == 3:
            stoch_d[i] = round(sum(win) / 3.0, 2)

    # ADX-14 (siła trendu) + DI+/DI-
    adx14 = None
    plus_di = None
    minus_di = None
    if n >= 29:
        pdm, mdm = [], []
        for i in range(1, n):
            up = highs[i] - highs[i - 1]
            dn = lows[i - 1] - lows[i]
            pdm.append(up if (up > dn and up > 0) else 0.0)
            mdm.append(dn if (dn > up and dn > 0) else 0.0)
        atr_s = sum(trs[:14])
        p_s = sum(pdm[:14])
        m_s = sum(mdm[:14])
        dx_vals = []
        for i in range(14, len(trs)):
            atr_s = atr_s - atr_s / 14.0 + trs[i]
            p_s = p_s - p_s / 14.0 + pdm[i]
            m_s = m_s - m_s / 14.0 + mdm[i]
            pdi = (100.0 * p_s / atr_s) if atr_s > 0 else 0.0
            mdi = (100.0 * m_s / atr_s) if atr_s > 0 else 0.0
            dx = (100.0 * abs(pdi - mdi) / (pdi + mdi)) if (pdi + mdi) > 0 else 0.0
            dx_vals.append((dx, pdi, mdi))
        if dx_vals:
            adx_v = sum(x[0] for x in dx_vals[:14]) / min(14, len(dx_vals))
            for dx, _, _ in dx_vals[14:]:
                adx_v = (adx_v * 13.0 + dx) / 14.0
            adx14 = round(adx_v, 1)
            plus_di = round(dx_vals[-1][1], 1)
            minus_di = round(dx_vals[-1][2], 1)

    # BB Width % & Squeeze (niska zmienność = potencjalne wybicie)
    bb_widths: list[float] = []
    for i in range(n):
        if bb_upper[i] is not None and bb_lower[i] is not None and sma20[i]:
            bb_widths.append((bb_upper[i] - bb_lower[i]) / sma20[i] * 100.0)
    bb_width_pct = round(bb_widths[-1], 2) if bb_widths else None
    bb_squeeze = False
    if len(bb_widths) >= 25 and bb_width_pct is not None:
        recent_w = sorted(bb_widths[-40:])
        bb_squeeze = bb_width_pct <= recent_w[max(0, int(len(recent_w) * 0.2))]

    # Fibonacci Retracement (na ostatnim dużym swingu max 120 świec)
    fib_win_start = max(0, n - 120)
    hi_idx = max(range(fib_win_start, n), key=lambda i: highs[i])
    lo_idx = min(range(fib_win_start, n), key=lambda i: lows[i])
    swing_hi = highs[hi_idx]
    swing_lo = lows[lo_idx]
    swing_span = swing_hi - swing_lo
    fib_dir = "up" if lo_idx < hi_idx else "down"
    fib_levels = []
    if swing_span > 0:
        for r in (0.0, 0.236, 0.382, 0.5, 0.618, 0.786, 1.0):
            px = (swing_hi - swing_span * r) if fib_dir == "up" else (swing_lo + swing_span * r)
            fib_levels.append({"ratio": r, "label": f"{r * 100:.1f}%".replace(".0%", "%"), "price": round(px, 4)})
    fibonacci = {
        "direction": fib_dir,
        "high": round(swing_hi, 4),
        "low": round(swing_lo, 4),
        "highIndex": hi_idx,
        "lowIndex": lo_idx,
        "levels": fib_levels,
    }

    # Support / Resistance (ostatnie 20 sesji + klastrowane swingi)
    recent_h = highs[-20:]
    recent_l = lows[-20:]
    resistance = round(max(recent_h), 4)
    support = round(min(recent_l), 4)

    # Swing pivots (promień 3) — wspólne dla S/R i formacji cenowych
    piv_hi: list[tuple[int, float]] = []
    piv_lo: list[tuple[int, float]] = []
    rad = 3 if n >= 25 else 2
    for i in range(rad, n - rad):
        if all(highs[i] >= highs[j] for j in range(i - rad, i + rad + 1)):
            piv_hi.append((i, highs[i]))
        if all(lows[i] <= lows[j] for j in range(i - rad, i + rad + 1)):
            piv_lo.append((i, lows[i]))

    # Klastrowanie S/R (tolerancja 1.6%)
    raw_sr = [(p, "resistance") for _, p in piv_hi] + [(p, "support") for _, p in piv_lo]
    sr_clusters: list[dict] = []
    for px, typ in sorted(raw_sr, key=lambda x: x[0]):
        placed = False
        for cl in sr_clusters:
            if abs(px - cl["price"]) / max(cl["price"], 1e-9) <= 0.016:
                cl["sum"] += px
                cl["touches"] += 1
                cl["price"] = cl["sum"] / cl["touches"]
                placed = True
                break
        if not placed:
            sr_clusters.append({"price": px, "sum": px, "touches": 1, "type": typ})
    last_c = closes[-1]
    sr_levels = [
        {"price": round(c["price"], 4), "touches": c["touches"], "type": "resistance" if c["price"] >= last_c else "support"}
        for c in sorted(sr_clusters, key=lambda x: (-x["touches"], abs(x["price"] - last_c)))[:5]
    ]

    # Formacje świecowe (Candlestick Patterns)
    candle_patterns: list[dict] = []
    for i in range(max(0, n - 90), n):
        o, h, l, c_px = candles[i]["open"], candles[i]["high"], candles[i]["low"], candles[i]["close"]
        rng = h - l
        if rng <= 1e-9:
            continue
        body = abs(c_px - o)
        upper_wick = h - max(o, c_px)
        lower_wick = min(o, c_px) - l
        dt_s = candles[i]["date"]
        if body / rng <= 0.11:
            candle_patterns.append({"index": i, "date": dt_s, "code": "DJ", "name": "Doji", "bias": "neutral", "desc": "Niezdecydowanie: równowaga kupujących i sprzedających."})
        elif lower_wick >= body * 2.1 and upper_wick <= max(body * 0.45, rng * 0.12) and body > 0:
            candle_patterns.append({"index": i, "date": dt_s, "code": "HM", "name": "Młot (Hammer)", "bias": "bull", "desc": "Długi dolny cień: popyt odrzucił niższe ceny (możliwe odbicie)."})
        elif upper_wick >= body * 2.1 and lower_wick <= max(body * 0.45, rng * 0.12) and body > 0:
            candle_patterns.append({"index": i, "date": dt_s, "code": "SS", "name": "Spadająca gwiazda", "bias": "bear", "desc": "Długi górny cień: podaż zepchnęła cenę z maksimum (ostrzeżenie przed korektą)."})
        if i >= 1:
            po, pc = candles[i - 1]["open"], candles[i - 1]["close"]
            pbody = abs(pc - po)
            if pc < po and c_px > o and o <= pc and c_px >= po and body > pbody * 1.05:
                candle_patterns.append({"index": i, "date": dt_s, "code": "OB+", "name": "Objęcie hossy", "bias": "bull", "desc": "Duża zielona świeca całkowicie obejmuje poprzednią czerwoną (sygnał odwrócenia w górę)."})
            elif pc > po and c_px < o and o >= pc and c_px <= po and body > pbody * 1.05:
                candle_patterns.append({"index": i, "date": dt_s, "code": "OB-", "name": "Objęcie bessy", "bias": "bear", "desc": "Duża czerwona świeca całkowicie obejmuje poprzednią zieloną (sygnał odwrócenia w dół)."})
        if i >= 2:
            o2, c2 = candles[i - 2]["open"], candles[i - 2]["close"]
            o1, h1, l1, c1 = candles[i - 1]["open"], candles[i - 1]["high"], candles[i - 1]["low"], candles[i - 1]["close"]
            rng1 = h1 - l1
            if rng1 > 0 and (abs(c1 - o1) / rng1) < 0.35:
                if (c2 < o2) and (c_px > o) and c_px > (o2 + c2) / 2.0:
                    candle_patterns.append({"index": i, "date": dt_s, "code": "GP", "name": "Gwiazda poranna", "bias": "bull", "desc": "Trzyświecowa formacja dna: spadek, mała świeca, mocny wzrost."})
                elif (c2 > o2) and (c_px < o) and c_px < (o2 + c2) / 2.0:
                    candle_patterns.append({"index": i, "date": dt_s, "code": "GW", "name": "Gwiazda wieczorna", "bias": "bear", "desc": "Trzyświecowa formacja szczytu: wzrost, mała świeca, mocny spadek."})

    # Formacje cenowe (Chart Patterns: M, W, RGR, oRGR, Trójkąt, Klin, Flaga)
    chart_patterns: list[dict] = []
    # Podwójny szczyt (M)
    if len(piv_hi) >= 2:
        (i1, p1), (i2, p2) = piv_hi[-2], piv_hi[-1]
        if i2 - i1 >= 5 and abs(p1 - p2) / max(p1, p2) <= 0.032:
            mid_lo = min(range(i1, i2 + 1), key=lambda k: lows[k])
            if (min(p1, p2) - lows[mid_lo]) / max(p1, p2) >= 0.03:
                chart_patterns.append({
                    "name": "Podwójny szczyt (M)", "type": "Odwrócenie", "bias": "bear" if last_c < lows[mid_lo] * 1.015 else 54,
                    "desc": f"Dwa zbliżone szczyty ({round(p1, 2)} i {round(p2, 2)}), linia szyi ok. {round(lows[mid_lo], 2)}. Przebicie szyi w dół wzmacnia scenariusz spadkowy.",
                    "points": [{"index": i1, "price": round(p1, 4)}, {"index": mid_lo, "price": round(lows[mid_lo], 4)}, {"index": i2, "price": round(p2, 4)}],
                })
    # Podwójne dno (W)
    if len(piv_lo) >= 2:
        (i1, p1), (i2, p2) = piv_lo[-2], piv_lo[-1]
        if i2 - i1 >= 5 and abs(p1 - p2) / max(p1, p2) <= 0.032:
            mid_hi = max(range(i1, i2 + 1), key=lambda k: highs[k])
            if (highs[mid_hi] - max(p1, p2)) / max(highs[mid_hi], 1e-9) >= 0.03:
                chart_patterns.append({
                    "name": "Podwójne dno (W)", "type": "Odwrócenie", "bias": "bull" if last_c > highs[mid_hi] * 0.985 else 54,
                    "desc": f"Dwa zbliżone dołki ({round(p1, 2)} i {round(p2, 2)}), linia szyi ok. {round(highs[mid_hi], 2)}. Wybicie powyżej szyi potwierdza odwrócenie w górę.",
                    "points": [{"index": i1, "price": round(p1, 4)}, {"index": mid_hi, "price": round(highs[mid_hi], 4)}, {"index": i2, "price": round(p2, 4)}],
                })
    # Głowa z ramionami (RGR)
    if len(piv_hi) >= 3:
        (i1, l_sh), (i2, head), (i3, r_sh) = piv_hi[-3], piv_hi[-2], piv_hi[-1]
        if head > l_sh * 1.025 and head > r_sh * 1.025 and abs(l_sh - r_sh) / max(l_sh, r_sh) <= 0.05:
            chart_patterns.append({
                "name": "Głowa z ramionami (RGR)", "type": "Odwrócenie", "bias": "bear",
                "desc": f"Lewe ramię {round(l_sh, 2)}, głowa {round(head, 2)}, prawe ramię {round(r_sh, 2)}. Klasyczna struktura słabnącego trendu wzrostowego.",
                "points": [{"index": i1, "price": round(l_sh, 4)}, {"index": i2, "price": round(head, 4)}, {"index": i3, "price": round(r_sh, 4)}],
            })
    # Odwrócona głowa z ramionami (oRGR)
    if len(piv_lo) >= 3:
        (i1, l_sh), (i2, head), (i3, r_sh) = piv_lo[-3], piv_lo[-2], piv_lo[-1]
        if head < l_sh * 0.975 and head < r_sh * 0.975 and abs(l_sh - r_sh) / max(l_sh, r_sh) <= 0.05:
            chart_patterns.append({
                "name": "Odwrócona RGR (oRGR)", "type": "Odwrócenie", "bias": "bull",
                "desc": f"Lewe ramię {round(l_sh, 2)}, głowa {round(head, 2)}, prawe ramię {round(r_sh, 2)}. Klasyczna formacja odwrócenia w górę.",
                "points": [{"index": i1, "price": round(l_sh, 4)}, {"index": i2, "price": round(head, 4)}, {"index": i3, "price": round(r_sh, 4)}],
            })
    # Trójkąty i Kliny (z 2 ostatnich szczytów i 2 ostatnich dołków)
    if len(piv_hi) >= 2 and len(piv_lo) >= 2:
        (hi1_i, hi1), (hi2_i, hi2) = piv_hi[-2], piv_hi[-1]
        (lo1_i, lo1), (lo2_i, lo2) = piv_lo[-2], piv_lo[-1]
        dh = (hi2 - hi1) / max(hi1, 1e-9)
        dl = (lo2 - lo1) / max(lo1, 1e-9)
        if abs(dh) < 0.018 and dl > 0.02:
            chart_patterns.append({
                "name": "Trójkąt zwyżkujący", "type": "Kontynuacja", "bias": "bull",
                "desc": "Płaski opór i coraz wyższe dołki: kupujący coraz wcześniej bronią ceny.",
                "points": [{"index": hi1_i, "price": round(hi1, 4)}, {"index": hi2_i, "price": round(hi2, 4)}, {"index": lo2_i, "price": round(lo2, 4)}, {"index": lo1_i, "price": round(lo1, 4)}],
            })
        elif abs(dl) < 0.018 and dh < -0.02:
            chart_patterns.append({
                "name": "Trójkąt zniżkujący", "type": "Kontynuacja", "bias": "bear",
                "desc": "Płaskie wsparcie i coraz niższe szczyty: narastająca presja sprzedających.",
                "points": [{"index": hi1_i, "price": round(hi1, 4)}, {"index": hi2_i, "price": round(hi2, 4)}, {"index": lo2_i, "price": round(lo2, 4)}, {"index": lo1_i, "price": round(lo1, 4)}],
            })
        elif dh < -0.015 and dl > 0.015:
            chart_patterns.append({
                "name": "Trójkąt symetryczny", "type": "Kontynuacja", "bias": "neutral",
                "desc": "Zawężające się wahania: rynek zbiera energię przed wybiciem w jedną ze stron.",
                "points": [{"index": hi1_i, "price": round(hi1, 4)}, {"index": hi2_i, "price": round(hi2, 4)}, {"index": lo2_i, "price": round(lo2, 4)}, {"index": lo1_i, "price": round(lo1, 4)}],
            })
        elif dh > 0.015 and dl > dh * 1.15:
            chart_patterns.append({
                "name": "Klin zwyżkujący (Rising Wedge)", "type": "Odwrócenie", "bias": "bear",
                "desc": "Szczyty i dołki rosną, ale korytarz się zwęża: słabnące momentum wzrostowe.",
                "points": [{"index": hi1_i, "price": round(hi1, 4)}, {"index": hi2_i, "price": round(hi2, 4)}, {"index": lo2_i, "price": round(lo2, 4)}, {"index": lo1_i, "price": round(lo1, 4)}],
            })
        elif dh < -0.015 and dl < 0 and abs(dh) > abs(dl) * 1.15:
            chart_patterns.append({
                "name": "Klin zniżkujący (Falling Wedge)", "type": "Odwrócenie", "bias": "bull",
                "desc": "Kurs spada w coraz węższym korytarzu: często zapowiada odbicie w górę.",
                "points": [{"index": hi1_i, "price": round(hi1, 4)}, {"index": hi2_i, "price": round(hi2, 4)}, {"index": lo2_i, "price": round(lo2, 4)}, {"index": lo1_i, "price": round(lo1, 4)}],
            })
    # Flaga (impuls + spokojna korekta w przeciwnym kierunku)
    if n >= 30:
        pole_start, pole_end = n - 25, n - 10
        pole_ret = (closes[pole_end] - closes[pole_start]) / max(closes[pole_start], 1e-9)
        flag_ret = (closes[-1] - closes[pole_end]) / max(closes[pole_end], 1e-9)
        if pole_ret >= 0.08 and -0.06 <= flag_ret <= 0.01:
            chart_patterns.append({
                "name": "Flaga byka (Bull Flag)", "type": "Kontynuacja", "bias": "bull",
                "desc": f"Silny impuls (+{pole_ret * 100:.1f}%) i płytka korekta ({flag_ret * 100:.1f}%). Struktura pro-wzrostowa przy wybiciu górą.",
                "points": [{"index": pole_start, "price": round(closes[pole_start], 4)}, {"index": pole_end, "price": round(closes[pole_end], 4)}, {"index": n - 1, "price": round(closes[-1], 4)}],
            })
        elif pole_ret <= -0.08 and -0.01 <= flag_ret <= 0.06:
            chart_patterns.append({
                "name": "Flaga niedźwiedzia (Bear Flag)", "type": "Kontynuacja", "bias": "bear",
                "desc": f"Silny spadek ({pole_ret * 100:.1f}%) i słabe odbicie (+{flag_ret * 100:.1f}%). Ryzyko kontynuacji spadku.",
                "points": [{"index": pole_start, "price": round(closes[pole_start], 4)}, {"index": pole_end, "price": round(closes[pole_end], 4)}, {"index": n - 1, "price": round(closes[-1], 4)}],
            })

    last_rsi = rsi[-1]
    last_s20 = sma20[-1]
    last_s50 = sma50[-1]
    last_e9 = ema9[-1]
    last_e21 = ema21[-1]
    last_macd = macd_line[-1]
    last_sig = sig_line[-1]
    last_bb_u = bb_upper[-1]
    last_bb_l = bb_lower[-1]

    # Confluence score 0..100
    score = 50
    signals = []
    if last_s20 is not None:
        if last_c > last_s20:
            score += 8
            signals.append("Cena powyżej SMA-20 (krótkoterminowa przewaga kupujących)")
        else:
            score -= 8
            signals.append("Cena poniżej SMA-20 (presja podażowa w krótkim terminie)")
    if last_s50 is not None:
        if last_c > last_s50:
            score += 9
            signals.append("Cena powyżej SMA-50 (trend średnioterminowy wzrostowy)")
        else:
            score -= 9
            signals.append("Cena poniżej SMA-50 (trend średnioterminowy słabszy)")
    if last_s20 is not None and last_s50 is not None:
        if last_s20 > last_s50:
            score += 6
            signals.append("Układ SMA-20 > SMA-50 (złoty kierunek średnich)")
        else:
            score -= 6
            signals.append("Układ SMA-20 < SMA-50 (słabsza struktura trendu)")
    if last_e9 is not None and last_e21 is not None:
        if last_e9 > last_e21:
            score += 4
            signals.append(f"EMA-9 ({last_e9:.2f}) > EMA-21 ({last_e21:.2f}): krótkie momentum wzrostowe")
        else:
            score -= 4
            signals.append(f"EMA-9 ({last_e9:.2f}) < EMA-21 ({last_e21:.2f}): krótkie momentum spadkowe")
    if last_rsi is not None:
        if last_rsi < 32:
            score += 10
            signals.append(f"RSI-14 = {last_rsi:.1f} (wyprzedanie, możliwe odbicie)")
        elif last_rsi > 70:
            score -= 10
            signals.append(f"RSI-14 = {last_rsi:.1f} (wykupienie, ryzyko korekty)")
        elif last_rsi >= 50:
            score += 5
            signals.append(f"RSI-14 = {last_rsi:.1f} (momentum lekko wzrostowe)")
        else:
            score -= 5
            signals.append(f"RSI-14 = {last_rsi:.1f} (momentum lekko spadkowe)")
    if last_macd is not None and last_sig is not None:
        if last_macd > last_sig:
            score += 8
            signals.append("MACD powyżej linii sygnału (sygnał popytowy)")
        else:
            score -= 8
            signals.append("MACD poniżej linii sygnału (sygnał ostrożności)")
    if adx14 is not None:
        if adx14 >= 25:
            signals.append(f"ADX-14 = {adx14} (wyraźny trend, +DI={plus_di} / -DI={minus_di})")
        else:
            signals.append(f"ADX-14 = {adx14} (słaby trend / konsolidacja boczna)")
    if bb_squeeze:
        signals.append(f"Bollinger Squeeze ({bb_width_pct}% szerokości): możliwe gwałtowne wybicie")
    for cp in chart_patterns[:2]:
        signals.append(f"Formacja cenowa: {cp['name']} ({cp['type']}): {cp['desc']}")

    atr_pct = round((atr14 / last_c) * 100.0, 2) if last_c > 0 else 0.0
    score = max(12, min(88, int(round(score))))
    trend = "Wzrostowy" if score >= 60 else "Spadkowy" if score <= 40 else "Boczny / Mieszany"
    risk_level = "Wysokie" if atr_pct >= 3.2 else "Niskie" if atr_pct <= 1.25 else "Średnie"

    return {
        "lastClose": round(last_c, 4),
        "rsi14": last_rsi,
        "sma20": round(last_s20, 4) if last_s20 is not None else None,
        "sma50": round(last_s50, 4) if last_s50 is not None else None,
        "ema9": round(last_e9, 4) if last_e9 is not None else None,
        "ema21": round(last_e21, 4) if last_e21 is not None else None,
        "macd": last_macd,
        "macdSignal": last_sig,
        "macdHist": hist_line[-1],
        "stochK": stoch_k[-1],
        "stochD": stoch_d[-1],
        "adx14": adx14,
        "plusDI": plus_di,
        "minusDI": minus_di,
        "bbUpper": last_bb_u,
        "bbLower": last_bb_l,
        "bbWidthPct": bb_width_pct,
        "bbSqueeze": bb_squeeze,
        "atr14": atr14,
        "atrPct": atr_pct,
        "support20": support,
        "resistance20": resistance,
        "srLevels": sr_levels,
        "fibonacci": fibonacci,
        "candlestickPatterns": candle_patterns[-16:],
        "chartPatterns": chart_patterns,
        "confluenceScore": score,
        "trend": trend,
        "riskLevel": risk_level,
        "signals": signals,
        "series": {
            "sma20": [round(v, 4) if v is not None else None for v in sma20],
            "sma50": [round(v, 4) if v is not None else None for v in sma50],
            "ema9": [round(v, 4) if v is not None else None for v in ema9],
            "ema21": [round(v, 4) if v is not None else None for v in ema21],
            "bbUpper": bb_upper,
            "bbLower": bb_lower,
            "rsi14": rsi,
            "macdHist": hist_line,
            "stochK": stoch_k,
            "stochD": stoch_d,
        },
    }


def fetch_stooq_quote(code: str) -> dict | None:
    if not re.match(r"^[a-z0-9._^-]{1,24}$", code):
        return None
    url = f"https://stooq.pl/q/l/?s={urllib.parse.quote(code)}&f=sd2t2ohlcv&h&e=csv"
    raw = fetch_url_bytes(url, timeout=3).decode("utf-8", "ignore")
    lines = [ln.strip() for ln in raw.splitlines() if ln.strip()]
    if len(lines) < 2:
        return None
    cols = lines[1].split(",")
    if len(cols) < 7 or cols[6] in ("N/D", "", "0"):
        return None
    open_p = float(cols[3]) if cols[3] not in ("N/D", "") else float(cols[6])
    high_p = float(cols[4]) if cols[4] not in ("N/D", "") else float(cols[6])
    low_p = float(cols[5]) if cols[5] not in ("N/D", "") else float(cols[6])
    close_p = float(cols[6])
    vol = int(float(cols[7])) if len(cols) > 7 and cols[7] not in ("N/D", "") else 0
    pct = ((close_p - open_p) / open_p * 100.0) if open_p > 0 else 0.0
    return {
        "symbol": cols[0],
        "date": cols[1],
        "time": cols[2],
        "open": round(open_p, 4),
        "high": round(high_p, 4),
        "low": round(low_p, 4),
        "price": round(close_p, 4),
        "volume": vol,
        "changePercent": round(pct, 2),
        "source": "Stooq",
    }


YAHOO_RANGE_MAP = {
    "1d": ("1d", "5m", True, 120),
    "5d": ("5d", "15m", True, 180),
    "1mo": ("1mo", "1h", True, 220),
    "3mo": ("3mo", "1d", False, 120),
    "6mo": ("6mo", "1d", False, 180),
    "d": ("6mo", "1d", False, 180),
    "1y": ("1y", "1d", False, 260),
    "2y": ("2y", "1wk", False, 150),
    "2yd": ("2y", "1d", False, 500),
    "w": ("2y", "1wk", False, 150),
    "5y": ("5y", "1mo", False, 120),
    "m": ("5y", "1mo", False, 120),
    "max": ("max", "1mo", False, 480),
}


def _yahoo_timeframe_request(timeframe: str, requested_range: str) -> tuple[str, str, bool, int]:
    tf = (timeframe or "D1").upper()
    rng = (requested_range or "6mo").lower()
    range_aliases = {"1m": "1mo", "1r": "1y", "2l": "2y", "5l": "5y"}
    rng = range_aliases.get(rng, rng)
    allowed = {"1d", "5d", "1mo", "3mo", "6mo", "1y", "2y", "5y", "max"}
    if rng not in allowed:
        rng = "6mo"
    if tf == "M1":
        return (rng if rng in {"1d", "5d"} else "5d", "1m", True, 390)
    if tf in {"M5", "M15", "M30"}:
        bounded = rng if rng in {"1d", "5d", "1mo"} else "1mo"
        return bounded, {"M5": "5m", "M15": "15m", "M30": "30m"}[tf], True, 480
    if tf in {"H1", "H4"}:
        bounded = rng if rng in {"1d", "5d", "1mo", "3mo", "6mo", "1y", "2y"} else "2y"
        return bounded, "1h", True, 480
    if tf == "W1":
        bounded = rng if rng in {"1mo", "3mo", "6mo", "1y", "2y", "5y", "max"} else "1y"
        return bounded, "1wk", False, 480
    if tf == "MN1":
        bounded = rng if rng in {"3mo", "6mo", "1y", "2y", "5y", "max"} else "5y"
        return bounded, "1mo", False, 480
    if tf == "D1":
        return rng, "1d", False, 480
    raise ValueError(f"Nieobsługiwany interwał świecy: {tf}")


def _aggregate_four_hour_candles(candles: list[dict]) -> list[dict]:
    buckets: dict[int, list[dict]] = {}
    for row in candles:
        try:
            epoch = int(time.mktime(time.strptime(row["date"], "%Y-%m-%d %H:%M")))
        except (KeyError, ValueError, TypeError):
            continue
        buckets.setdefault(epoch // 14400, []).append(row)
    result = []
    for rows in buckets.values():
        rows.sort(key=lambda item: item["date"])
        result.append({
            "date": rows[0]["date"], "open": rows[0]["open"],
            "high": max(item["high"] for item in rows),
            "low": min(item["low"] for item in rows),
            "close": rows[-1]["close"],
            "volume": sum(int(item.get("volume") or 0) for item in rows),
        })
    return result


def fetch_yahoo_history(yahoo_sym: str, interval: str = "d", limit: int = 180, timeframe: str | None = None) -> dict:
    if not yahoo_sym or not re.match(r"^[A-Za-z0-9._=^-]{1,20}$", yahoo_sym):
        raise ValueError("Brak poprawnego symbolu Yahoo.")
    if timeframe:
        rng, y_int, is_intraday, default_lim = _yahoo_timeframe_request(timeframe, interval)
    else:
        rng, y_int, is_intraday, default_lim = YAHOO_RANGE_MAP.get(interval.lower(), ("6mo", "1d", False, 180))
    last_err = None
    data = None
    for host in ("query1.finance.yahoo.com", "query2.finance.yahoo.com"):
        url = f"https://{host}/v8/finance/chart/{urllib.parse.quote(yahoo_sym)}?range={rng}&interval={y_int}"
        try:
            raw = fetch_url_bytes(url, timeout=14).decode("utf-8", "ignore")
            data = json.loads(raw)
            break
        except Exception as exc:
            last_err = exc
    if data is None:
        raise last_err or ValueError("Yahoo Finance: brak połączenia.")
    result = (data.get("chart") or {}).get("result")
    if not result:
        raise ValueError("Yahoo Finance nie zwróciło danych dla tego symbolu.")
    r0 = result[0]
    meta = r0.get("meta") or {}
    timestamps = r0.get("timestamp") or []
    quote = ((r0.get("indicators") or {}).get("quote") or [{}])[0]
    opens = quote.get("open") or []
    highs = quote.get("high") or []
    lows = quote.get("low") or []
    closes = quote.get("close") or []
    vols = quote.get("volume") or []

    candles = []
    dt_fmt = "%Y-%m-%d %H:%M" if is_intraday else "%Y-%m-%d"
    for i, ts in enumerate(timestamps):
        if i >= len(closes) or closes[i] is None or opens[i] is None or highs[i] is None or lows[i] is None:
            continue
        dt_str = time.strftime(dt_fmt, time.localtime(ts))
        candles.append({
            "date": dt_str,
            "open": round(float(opens[i]), 4),
            "high": round(float(highs[i]), 4),
            "low": round(float(lows[i]), 4),
            "close": round(float(closes[i]), 4),
            "volume": int(vols[i] or 0) if i < len(vols) else 0,
        })
    if timeframe and timeframe.upper() == "H4":
        candles = _aggregate_four_hour_candles(candles)
    if len(candles) < 5:
        raise ValueError("Za mało świec z Yahoo Finance.")
    eff_limit = max(20, min(520, max(limit, default_lim) if interval.lower() in ("max", "1y", "2yd", "1mo", "5d") else limit))
    candles = candles[-eff_limit:]
    indicators = compute_indicators(candles)
    return {
        "code": yahoo_sym,
        "interval": interval,
        "timeframe": timeframe.upper() if timeframe else None,
        "rangeUsed": rng,
        "barInterval": "4h (agregacja z 1h, czas giełdy)" if timeframe and timeframe.upper() == "H4" else y_int,
        "exchange": meta.get("exchangeName") or meta.get("fullExchangeName") or "",
        "currency": meta.get("currency") or "",
        "regularMarketPrice": meta.get("regularMarketPrice"),
        "firstDate": candles[0]["date"],
        "lastDate": candles[-1]["date"],
        "candles": candles,
        "indicators": indicators,
        "source": "Yahoo Finance",
    }


def fetch_yahoo_quote(yahoo_sym: str) -> dict | None:
    if not yahoo_sym or not re.match(r"^[A-Za-z0-9._=^-]{1,20}$", yahoo_sym):
        return None
    data = None
    last_err = None
    for host in ("query1.finance.yahoo.com", "query2.finance.yahoo.com"):
        url = f"https://{host}/v8/finance/chart/{urllib.parse.quote(yahoo_sym)}?range=5d&interval=1d"
        try:
            raw = fetch_url_bytes(url, timeout=10).decode("utf-8", "ignore")
            data = json.loads(raw)
            break
        except Exception as exc:
            last_err = exc
    if data is None:
        raise last_err or ValueError("Yahoo Finance: brak połączenia.")
    result = (data.get("chart") or {}).get("result")
    if not result:
        return None
    meta = result[0].get("meta") or {}
    price = meta.get("regularMarketPrice")
    closes_raw = (((result[0].get("indicators") or {}).get("quote") or [{}])[0]).get("close") or []
    valid_closes = [float(c) for c in closes_raw if c is not None]
    if not price and valid_closes:
        price = valid_closes[-1]
    prev = meta.get("previousClose")
    if prev is None and len(valid_closes) >= 2:
        # Przy range=5d chartPreviousClose to zamknięcie sprzed 5 dni — dla dziennej zmiany użyj przedostatniego close
        last_c = valid_closes[-1]
        if price is not None and abs(float(price) - last_c) / max(last_c, 1e-9) < 0.0005:
            prev = valid_closes[-2]
        else:
            prev = last_c
    if prev is None:
        prev = meta.get("chartPreviousClose") or price
    if not price:
        return None
    pct = ((float(price) - float(prev)) / float(prev) * 100.0) if prev else 0.0
    return {
        "symbol": yahoo_sym,
        "price": round(float(price), 4),
        "open": round(float(prev), 4),
        "changePercent": round(pct, 2),
        "currency": str(meta.get("currency") or "").upper() or None,
        "quoteTime": meta.get("regularMarketTime") or (result[0].get("timestamp") or [None])[-1],
        "source": "Yahoo Finance",
    }


def fetch_yahoo_search(query: str, limit: int = 10) -> list[dict]:
    if not query or len(query.strip()) < 2:
        return []
    url = f"https://query1.finance.yahoo.com/v1/finance/search?q={urllib.parse.quote(query.strip())}&quotesCount={max(1, min(15, limit))}&newsCount=0"
    raw = fetch_url_bytes(url, timeout=8).decode("utf-8", "ignore")
    data = json.loads(raw)
    out = []
    for q in (data.get("quotes") or []):
        sym = str(q.get("symbol") or "").strip()
        if not sym or q.get("quoteType") not in ("EQUITY", "ETF", "CURRENCY", "CRYPTOCURRENCY", "FUTURE", "INDEX"):
            continue
        name = str(q.get("shortname") or q.get("longname") or sym)
        exch = str(q.get("exchDisp") or q.get("exchange") or "")
        qt = q.get("quoteType")
        if sym.endswith(".WA"):
            cat = "GPW"
        elif qt == "INDEX" or sym.startswith("^"):
            cat = "Europa / Indeksy"
        elif qt in ("CRYPTOCURRENCY", "CURRENCY"):
            cat = "Forex / Krypto"
        elif qt == "FUTURE":
            cat = "Surowce"
        elif qt == "ETF":
            cat = "ETF"
        elif sym.endswith((".DE", ".PA", ".AS", ".L", ".SW", ".MI", ".MC", ".BR", ".LS", ".ST", ".HE", ".CO", ".OL")):
            cat = "Europa / Indeksy"
        else:
            cat = "USA"
        cur = (
            "PLN" if sym.endswith(".WA") else
            "GBP" if sym.endswith((".L",)) else
            "CHF" if sym.endswith((".SW",)) else
            "DKK" if sym.endswith((".CO",)) else
            "JPY" if sym.endswith((".T",)) else
            "HKD" if sym.endswith((".HK",)) else
            "CAD" if sym.endswith((".TO", ".V")) else
            "EUR" if sym.endswith((".DE", ".PA", ".AS", ".MI", ".MC", ".BR", ".LS", ".ST", ".HE", ".F", ".VI")) else
            "USD"
        )
        stooq = sym.replace(".WA", "").lower() if sym.endswith(".WA") else (f"{sym.lower()}.us" if "." not in sym and qt == "EQUITY" else "")
        out.append({
            "symbol": sym,
            "xtb": sym,
            "name": name,
            "exchange": exch,
            "cat": cat,
            "cur": cur,
            "yahoo": sym,
            "stooq": stooq,
            "remote": True,
        })
    return out


def fetch_yahoo_period_return(yahoo_sym: str, interval: str = "w", limit: int = 53) -> float | None:
    try:
        h = fetch_yahoo_history(yahoo_sym, interval=interval, limit=limit)
        candles = h.get("candles") or []
        if len(candles) >= 2 and candles[0]["close"] > 0:
            return round((candles[-1]["close"] / candles[0]["close"] - 1.0) * 100.0, 2)
    except Exception:
        return None
    return None


def fetch_stooq_history(code: str, interval: str = "d", limit: int = 120) -> dict:
    if not re.match(r"^[a-z0-9._^-]{1,24}$", code):
        raise ValueError("Nieprawidłowy kod Stooq.")
    if interval not in ("d", "w", "m"):
        interval = "d"
    url = f"https://stooq.pl/q/d/l/?s={urllib.parse.quote(code)}&i={interval}"
    raw = fetch_url_bytes(url, timeout=3).decode("utf-8", "ignore")
    lines = [ln.strip() for ln in raw.splitlines() if ln.strip()]
    if len(lines) < 5 or "Date" not in lines[0]:
        raise ValueError("Brak historii świec dla podanego symbolu.")
    candles = []
    for ln in lines[1:]:
        cols = ln.split(",")
        if len(cols) < 5:
            continue
        try:
            candles.append({
                "date": cols[0],
                "open": float(cols[1]),
                "high": float(cols[2]),
                "low": float(cols[3]),
                "close": float(cols[4]),
                "volume": int(float(cols[5])) if len(cols) > 5 and cols[5] else 0,
            })
        except Exception:
            continue
    candles = candles[-max(30, min(480, limit)):]
    indicators = compute_indicators(candles)
    return {
        "code": code, "interval": interval, "rangeUsed": interval, "barInterval": interval,
        "firstDate": candles[0]["date"], "lastDate": candles[-1]["date"],
        "candles": candles, "indicators": indicators, "source": "Stooq",
    }


CANDLE_SOURCES = [
    {"id": "auto", "name": "Auto (najlepsze źródło)", "requiresKey": False, "markets": "Wszystkie"},
    {"id": "yahoo", "name": "Yahoo Finance", "requiresKey": False, "markets": "Akcje, ETF, Indeksy, Forex, Surowce, Krypto"},
    {"id": "stooq", "name": "Stooq CSV", "requiresKey": False, "markets": "GPW, USA, Indeksy, Forex"},
    {"id": "binance", "name": "Binance Klines", "requiresKey": False, "markets": "Krypto (BTC, ETH, SOL...)"},
    {"id": "kraken", "name": "Kraken OHLC", "requiresKey": False, "markets": "Krypto (BTC, ETH, SOL...)"},
    {"id": "coinbase", "name": "Coinbase Candles", "requiresKey": False, "markets": "Krypto (BTC, ETH, SOL...)"},
    {"id": "coingecko", "name": "CoinGecko OHLC", "requiresKey": False, "markets": "Krypto (BTC, ETH, SOL...)"},
    {"id": "bitstamp", "name": "Bitstamp OHLC", "requiresKey": False, "markets": "Krypto (BTC, ETH, SOL...)"},
    {"id": "okx", "name": "OKX Candles", "requiresKey": False, "markets": "Krypto (BTC, ETH, SOL...)"},
    {"id": "frankfurter", "name": "Frankfurter (ECB)", "requiresKey": False, "markets": "Forex (EUR/PLN, USD/PLN, EUR/USD...)"},
    {"id": "nbp", "name": "NBP (PLN, bez klucza)", "requiresKey": False, "markets": "Forex do PLN (USD/PLN, EUR/PLN, GBP/PLN, CHF/PLN...)"},
    {"id": "twelvedata", "name": "Twelve Data (klucz)", "requiresKey": True, "markets": "USA, ETF, Forex, Krypto"},
    {"id": "alphavantage", "name": "Alpha Vantage (klucz)", "requiresKey": True, "markets": "USA, ETF"},
    {"id": "tiingo", "name": "Tiingo (klucz)", "requiresKey": True, "markets": "USA EOD (30+ lat historii)"},
]


def _crypto_base(yahoo_sym: str, stooq_code: str) -> str | None:
    ys = (yahoo_sym or "").upper()
    if ys.endswith("-USD"):
        base = ys.replace("-USD", "")
        return "UNI" if base == "UNI7083" else base
    if ys in ("BTC", "ETH", "SOL", "XRP", "ADA", "DOGE", "BNB"):
        return ys
    sc = (stooq_code or "").lower()
    if sc.endswith(".v"):
        return sc[:-2].upper()
    return None


FX_CURRENCIES = {
    "EUR", "USD", "PLN", "GBP", "CHF", "JPY", "CAD", "AUD", "NZD", "SEK", "NOK", "DKK",
    "CZK", "HUF", "CNY", "CNH", "HKD", "SGD", "KRW", "MXN", "BRL", "INR", "ZAR", "TRY",
    "ILS", "IDR", "MYR", "PHP", "THB", "BGN", "RON", "ISK",
}


def _forex_pair(yahoo_sym: str, stooq_code: str) -> tuple[str, str] | None:
    ys = (yahoo_sym or "").upper()
    candidates = []
    if ys.endswith("=X") and len(ys) == 8:
        candidates.append(ys[:6])
    sc = (stooq_code or "").upper()
    if len(sc) == 6 and sc.isalpha():
        candidates.append(sc)
    for cand in candidates:
        if cand[:3] in FX_CURRENCIES and cand[3:] in FX_CURRENCIES:
            return cand[:3], cand[3:]
    return None


def _finalize_candles(source: str, code: str, interval: str, bar_int: str, candles: list[dict], limit: int) -> dict:
    if len(candles) < 5:
        raise ValueError(f"{source}: za mało świec dla {code}.")
    candles = candles[-max(20, min(480, limit)):]
    return {
        "code": code, "interval": interval, "rangeUsed": interval, "barInterval": bar_int,
        "firstDate": candles[0]["date"], "lastDate": candles[-1]["date"],
        "regularMarketPrice": candles[-1]["close"],
        "candles": candles, "indicators": compute_indicators(candles), "source": source,
    }


RANGE_DAYS = {
    "1d": 1, "5d": 5, "1mo": 30, "3mo": 90, "6mo": 180, "d": 180,
    "1y": 365, "2y": 730, "w": 730, "5y": 1825, "m": 1825, "max": 3650,
}


def fetch_binance_history(base_coin: str, interval: str = "6mo", limit: int = 180) -> dict:
    pair = f"{base_coin.upper()}USDT"
    key = interval.lower()
    b_int, is_intra, bar_sec = {
        "1d": ("5m", True, 300), "5d": ("15m", True, 900), "1mo": ("1h", True, 3600),
        "3mo": ("1d", False, 86400), "6mo": ("1d", False, 86400), "d": ("1d", False, 86400),
        "1y": ("1d", False, 86400), "2y": ("1w", False, 604800), "w": ("1w", False, 604800),
        "5y": ("1M", False, 2592000), "m": ("1M", False, 2592000), "max": ("1M", False, 2592000),
    }.get(key, ("1d", False, 86400))
    span_days = RANGE_DAYS.get(key, 180)
    expected_bars = max(10, int((span_days * 86400) / bar_sec) + 1)
    lim = min(480, min(limit, expected_bars))
    start_ms = int((time.time() - span_days * 86400) * 1000)
    url = f"https://api.binance.com/api/v3/klines?symbol={urllib.parse.quote(pair)}&interval={b_int}&startTime={start_ms}&limit={lim}"
    rows = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
    fmt = "%Y-%m-%d %H:%M" if is_intra else "%Y-%m-%d"
    candles = [
        {
            "date": time.strftime(fmt, time.localtime(int(r[0]) / 1000.0)),
            "open": round(float(r[1]), 4), "high": round(float(r[2]), 4),
            "low": round(float(r[3]), 4), "close": round(float(r[4]), 4),
            "volume": int(float(r[5])),
        }
        for r in rows if isinstance(r, list) and len(r) >= 6
    ]
    return _finalize_candles("Binance", pair, interval, b_int, candles, lim)


def fetch_kraken_history(base_coin: str, interval: str = "6mo", limit: int = 180) -> dict:
    coin = "XBT" if base_coin.upper() == "BTC" else base_coin.upper()
    pair = f"{coin}USD"
    key = interval.lower()
    k_int, is_intra = {
        "1d": (5, True), "5d": (15, True), "1mo": (60, True),
        "3mo": (1440, False), "6mo": (1440, False), "d": (1440, False),
        "1y": (1440, False), "2y": (10080, False), "w": (10080, False),
        "5y": (21600, False), "m": (21600, False), "max": (21600, False),
    }.get(key, (1440, False))
    span_days = RANGE_DAYS.get(key, 180)
    since_ts = int(time.time() - span_days * 86400)
    url = f"https://api.kraken.com/0/public/OHLC?pair={urllib.parse.quote(pair)}&interval={k_int}&since={since_ts}"
    data = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
    res = data.get("result") or {}
    rkey = next((k for k in res.keys() if k != "last"), None)
    if not rkey:
        raise ValueError(f"Kraken: brak pary {pair}.")
    fmt = "%Y-%m-%d %H:%M" if is_intra else "%Y-%m-%d"
    candles = [
        {
            "date": time.strftime(fmt, time.localtime(int(r[0]))),
            "open": round(float(r[1]), 4), "high": round(float(r[2]), 4),
            "low": round(float(r[3]), 4), "close": round(float(r[4]), 4),
            "volume": int(float(r[6])),
        }
        for r in res[rkey] if isinstance(r, list) and len(r) >= 7
    ]
    return _finalize_candles("Kraken", pair, interval, f"{k_int}m", candles, min(limit, 480))


def fetch_coinbase_history(base_coin: str, interval: str = "6mo", limit: int = 180) -> dict:
    product = f"{base_coin.upper()}-USD"
    key = interval.lower()
    gran, max_buckets, is_intra = {
        "1d": (300, 288, True), "5d": (900, 280, True), "1mo": (3600, 280, True),
        "3mo": (86400, 90, False), "6mo": (86400, 180, False), "d": (86400, 180, False),
        "1y": (86400, 290, False), "2y": (86400, 290, False), "w": (86400, 290, False),
        "5y": (86400, 290, False), "m": (86400, 290, False), "max": (86400, 290, False),
    }.get(key, (86400, 180, False))
    end_ts = int(time.time())
    start_ts = end_ts - (gran * max_buckets)
    # Public Coinbase Exchange candles (max 300 buckets -> brak błędu HTTP 400!)
    s_iso = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(start_ts))
    e_iso = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(end_ts))
    url = f"https://api.exchange.coinbase.com/products/{urllib.parse.quote(product)}/candles?granularity={gran}&start={urllib.parse.quote(s_iso)}&end={urllib.parse.quote(e_iso)}"
    raw_rows = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
    if not isinstance(raw_rows, list) or not raw_rows:
        raise ValueError(f"Coinbase: brak świec dla {product}.")
    # format: [time, low, high, open, close, volume]
    raw_rows.sort(key=lambda r: int(r[0]))
    fmt = "%Y-%m-%d %H:%M" if is_intra else "%Y-%m-%d"
    candles = [
        {
            "date": time.strftime(fmt, time.localtime(int(r[0]))),
            "open": round(float(r[3]), 4), "high": round(float(r[2]), 4),
            "low": round(float(r[1]), 4), "close": round(float(r[4]), 4),
            "volume": int(float(r[5])),
        }
        for r in raw_rows if isinstance(r, list) and len(r) >= 6
    ]
    return _finalize_candles("Coinbase", product, interval, f"{gran}s", candles, min(limit, max_buckets))


def fetch_coingecko_history(base_coin: str, interval: str = "6mo", limit: int = 180) -> dict:
    id_map = {"BTC": "bitcoin", "ETH": "ethereum", "SOL": "solana", "XRP": "ripple", "ADA": "cardano", "DOGE": "dogecoin", "BNB": "binancecoin"}
    cid = id_map.get(base_coin.upper(), base_coin.lower())
    days = {"1d": "1", "5d": "7", "1mo": "30", "3mo": "90", "6mo": "180", "d": "180", "1y": "365", "2y": "365", "w": "365", "5y": "max", "m": "max", "max": "max"}.get(interval.lower(), "180")
    url = f"https://api.coingecko.com/api/v3/coins/{urllib.parse.quote(cid)}/ohlc?vs_currency=usd&days={days}"
    rows = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
    is_intra = days in ("1", "7", "30")
    fmt = "%Y-%m-%d %H:%M" if is_intra else "%Y-%m-%d"
    candles = [
        {
            "date": time.strftime(fmt, time.localtime(int(r[0]) / 1000.0)),
            "open": round(float(r[1]), 4), "high": round(float(r[2]), 4),
            "low": round(float(r[3]), 4), "close": round(float(r[4]), 4), "volume": 0,
        }
        for r in rows if isinstance(r, list) and len(r) >= 5
    ]
    return _finalize_candles("CoinGecko", cid, interval, f"{days}d", candles, limit)


def fetch_frankfurter_history(base_ccy: str, quote_ccy: str, interval: str = "6mo", limit: int = 180) -> dict:
    days = {"1d": 14, "5d": 14, "1mo": 35, "3mo": 95, "6mo": 185, "d": 185, "1y": 370, "2y": 730, "w": 730, "5y": 1825, "m": 1825, "max": 3650}.get(interval.lower(), 185)
    end_d = time.strftime("%Y-%m-%d", time.gmtime())
    start_d = time.strftime("%Y-%m-%d", time.gmtime(time.time() - days * 86400))
    url = f"https://api.frankfurter.dev/v1/{start_d}..{end_d}?base={base_ccy}&symbols={quote_ccy}"
    data = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
    rates = data.get("rates") or {}
    candles = []
    prev_val = None
    for d in sorted(rates.keys()):
        v = rates[d].get(quote_ccy)
        if v is None:
            continue
        fv = float(v)
        o = prev_val if prev_val is not None else fv
        candles.append({"date": d, "open": round(o, 4), "high": round(max(o, fv), 4), "low": round(min(o, fv), 4), "close": round(fv, 4), "volume": 0})
        prev_val = fv
    return _finalize_candles("Frankfurter (ECB)", f"{base_ccy}{quote_ccy}", interval, "1d-ref", candles, limit)


def fetch_bitstamp_history(base_coin: str, interval: str = "6mo", limit: int = 180) -> dict:
    pair = f"{base_coin.lower()}usd"
    key = interval.lower()
    step, is_intra = {
        "1d": (300, True), "5d": (900, True), "1mo": (3600, True),
        "3mo": (86400, False), "6mo": (86400, False), "d": (86400, False),
        "1y": (86400, False), "2y": (604800, False), "w": (604800, False),
        "5y": (604800, False), "m": (604800, False), "max": (604800, False),
    }.get(key, (86400, False))
    span_days = RANGE_DAYS.get(key, 180)
    expected = max(10, int((span_days * 86400) / step) + 2)
    lim = min(1000, max(20, min(limit if key in ("3mo", "6mo", "d", "1y") else 1000, expected)))
    start = int(time.time() - span_days * 86400)
    url = f"https://www.bitstamp.net/api/v2/ohlc/{pair}/?step={step}&limit={lim}&start={start}"
    data = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
    rows = list((data.get("data") or {}).get("ohlc") or [])
    rows.sort(key=lambda r: int(r.get("timestamp", 0)))
    fmt = "%Y-%m-%d %H:%M" if is_intra else "%Y-%m-%d"
    candles = [
        {
            "date": time.strftime(fmt, time.localtime(int(r["timestamp"]))),
            "open": round(float(r["open"]), 4), "high": round(float(r["high"]), 4),
            "low": round(float(r["low"]), 4), "close": round(float(r["close"]), 4),
            "volume": int(float(r.get("volume") or 0)),
        }
        for r in rows if isinstance(r, dict) and r.get("timestamp")
    ]
    return _finalize_candles("Bitstamp", f"{base_coin.upper()}USD", interval, f"{step}s", candles, min(limit, 480))


def fetch_okx_history(base_coin: str, interval: str = "6mo", limit: int = 180) -> dict:
    inst = f"{base_coin.upper()}-USDT"
    key = interval.lower()
    bar, bar_ms, is_intra = {
        "1d": ("5m", 300000, True), "5d": ("15m", 900000, True), "1mo": ("1H", 3600000, True),
        "3mo": ("1D", 86400000, False), "6mo": ("1D", 86400000, False), "d": ("1D", 86400000, False),
        "1y": ("1D", 86400000, False), "2y": ("1W", 604800000, False), "w": ("1W", 604800000, False),
        "5y": ("1M", 2592000000, False), "m": ("1M", 2592000000, False), "max": ("1M", 2592000000, False),
    }.get(key, ("1D", 86400000, False))
    span_days = RANGE_DAYS.get(key, 180)
    need = min(480, max(20, min(limit, int((span_days * 86400 * 1000) / bar_ms) + 2)))
    rows = []
    after = None
    while len(rows) < need:
        want = min(100, need - len(rows))
        url = f"https://www.okx.com/api/v5/market/history-candles?instId={urllib.parse.quote(inst)}&bar={bar}&limit={want}"
        if after:
            url += f"&after={after}"
        data = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
        if str(data.get("code")) != "0":
            raise ValueError(f"OKX: {data.get('msg') or 'błąd API'}")
        batch = data.get("data") or []
        if not batch:
            break
        rows.extend(batch)
        after = batch[-1][0]
        if len(batch) < want:
            break
    if not rows:
        raise ValueError(f"OKX: brak świec dla {inst}.")
    rows.sort(key=lambda r: int(r[0]))
    fmt = "%Y-%m-%d %H:%M" if is_intra else "%Y-%m-%d"
    candles = [
        {
            "date": time.strftime(fmt, time.localtime(int(r[0]) / 1000.0)),
            "open": round(float(r[1]), 4), "high": round(float(r[2]), 4),
            "low": round(float(r[3]), 4), "close": round(float(r[4]), 4),
            "volume": int(float(r[5] or 0)),
        }
        for r in rows if isinstance(r, list) and len(r) >= 6
    ]
    return _finalize_candles("OKX", inst, interval, bar, candles, need)


def fetch_nbp_history(base_ccy: str, quote_ccy: str, interval: str = "6mo", limit: int = 180) -> dict:
    base = base_ccy.upper()
    quote = quote_ccy.upper()
    if quote != "PLN" or base == "PLN":
        raise ValueError("NBP obsługuje wyłącznie pary walut obcych do PLN.")
    days = {
        "1d": 14, "5d": 14, "1mo": 35, "3mo": 95, "6mo": 185, "d": 185,
        "1y": 370, "2y": 730, "w": 730, "5y": 1830, "m": 1830, "max": 1830,
    }.get(interval.lower(), 185)
    per100 = base in ("JPY", "HUF")
    end_ts = int(time.time())
    start_ts = end_ts - days * 86400
    rates: dict[str, float] = {}
    cur_end = end_ts
    while cur_end > start_ts:
        cur_start = max(start_ts, cur_end - 360 * 86400)
        s = time.strftime("%Y-%m-%d", time.gmtime(cur_start))
        e = time.strftime("%Y-%m-%d", time.gmtime(cur_end))
        url = f"https://api.nbp.pl/api/exchangerates/rates/a/{base}/{s}/{e}/?format=json"
        try:
            data = json.loads(fetch_url_bytes(url, timeout=12).decode("utf-8", "ignore"))
            for r in data.get("rates") or []:
                mid = float(r["mid"])
                if per100:
                    mid /= 100.0
                rates[str(r["effectiveDate"])] = mid
        except Exception:
            pass
        cur_end = cur_start - 86400
    if len(rates) < 5:
        raise ValueError(f"NBP: brak wystarczającej historii dla {base}/{quote}.")
    candles = []
    prev_val = None
    for d in sorted(rates.keys()):
        fv = rates[d]
        o = prev_val if prev_val is not None else fv
        candles.append({
            "date": d, "open": round(o, 4), "high": round(max(o, fv), 4),
            "low": round(min(o, fv), 4), "close": round(fv, 4), "volume": 0,
        })
        prev_val = fv
    return _finalize_candles("NBP", f"{base}{quote}", interval, "1d-ref", candles, limit)


def fetch_twelvedata_history(symbol: str, interval: str, limit: int, api_key: str) -> dict:
    if not api_key:
        raise ValueError("Brak klucza Twelve Data API (dodaj w Ustawieniach).")
    td_int = {"1d": "5min", "5d": "15min", "1mo": "1h", "2y": "1week", "w": "1week", "5y": "1month", "m": "1month", "max": "1month"}.get(interval.lower(), "1day")
    out_sz = min(400, max(50, limit))
    url = f"https://api.twelvedata.com/time_series?symbol={urllib.parse.quote(symbol)}&interval={td_int}&outputsize={out_sz}&apikey={urllib.parse.quote(api_key)}"
    data = json.loads(fetch_url_bytes(url, timeout=14).decode("utf-8", "ignore"))
    if data.get("status") == "error":
        raise ValueError(f"Twelve Data: {data.get('message', 'błąd API')}")
    vals = list(reversed(data.get("values") or []))
    candles = [
        {"date": v["datetime"], "open": float(v["open"]), "high": float(v["high"]), "low": float(v["low"]), "close": float(v["close"]), "volume": int(float(v.get("volume") or 0))}
        for v in vals
    ]
    return _finalize_candles("Twelve Data", symbol, interval, td_int, candles, limit)


def fetch_alphavantage_history(symbol: str, interval: str, limit: int, api_key: str) -> dict:
    if not api_key:
        raise ValueError("Brak klucza Alpha Vantage API (dodaj w Ustawieniach).")
    fn = "TIME_SERIES_WEEKLY" if interval.lower() in ("2y", "w") else ("TIME_SERIES_MONTHLY" if interval.lower() in ("5y", "m", "max") else "TIME_SERIES_DAILY")
    url = f"https://www.alphavantage.co/query?function={fn}&symbol={urllib.parse.quote(symbol)}&apikey={urllib.parse.quote(api_key)}"
    data = json.loads(fetch_url_bytes(url, timeout=14).decode("utf-8", "ignore"))
    if "Note" in data or "Error Message" in data or "Information" in data:
        raise ValueError(f"Alpha Vantage: {data.get('Error Message') or data.get('Note') or data.get('Information')}")
    ts_key = next((k for k in data.keys() if "Time Series" in k), None)
    if not ts_key:
        raise ValueError("Alpha Vantage: brak serii czasowej w odpowiedzi.")
    series = data[ts_key]
    candles = [
        {"date": d, "open": float(v["1. open"]), "high": float(v["2. high"]), "low": float(v["3. low"]), "close": float(v["4. close"]), "volume": int(float(v.get("5. volume", 0)))}
        for d, v in sorted(series.items())
    ]
    return _finalize_candles("Alpha Vantage", symbol, interval, fn, candles, limit)


def fetch_tiingo_history(symbol: str, interval: str, limit: int, api_key: str) -> dict:
    if not api_key:
        raise ValueError("Brak klucza Tiingo API (dodaj w Ustawieniach).")
    days = {"1d": 30, "5d": 30, "1mo": 35, "3mo": 95, "6mo": 185, "d": 185, "1y": 370, "2y": 730, "w": 730, "5y": 1825, "m": 1825, "max": 7300}.get(interval.lower(), 370)
    start_d = time.strftime("%Y-%m-%d", time.gmtime(time.time() - days * 86400))
    url = f"https://api.tiingo.com/tiingo/daily/{urllib.parse.quote(symbol)}/prices?startDate={start_d}&resampleFreq=daily"
    req = urllib.request.Request(url, headers={"Authorization": f"Token {api_key}", "Content-Type": "application/json", "User-Agent": "XTBAnalizatorPC/3.1"})
    with urllib.request.urlopen(req, timeout=14) as resp:
        rows = json.loads(resp.read().decode("utf-8", "ignore"))
    candles = [
        {"date": str(r["date"])[:10], "open": round(float(r["open"]), 4), "high": round(float(r["high"]), 4), "low": round(float(r["low"]), 4), "close": round(float(r["close"]), 4), "volume": int(float(r.get("volume") or 0))}
        for r in rows if isinstance(r, dict)
    ]
    return _finalize_candles("Tiingo", symbol, interval, "1d-EOD", candles, limit)


def fetch_candles_multi_source(code: str, yahoo: str, interval: str, limit: int, preferred: str = "auto", api_key: str = "", allow_fallback: bool = True, timeframe: str | None = None) -> dict:
    pref = (preferred or "auto").lower().strip()
    cache_key = f"{pref}:{code}:{yahoo}:{interval}:{timeframe or ''}:{limit}"
    if timeframe:
        # Intraday and multi-resolution bars must not silently fall back to a daily-only source.
        if pref not in {"auto", "yahoo"}:
            pref = "yahoo"
        return fetch_yahoo_history(yahoo, interval, limit, timeframe=timeframe)
    if not api_key:
        with _CACHE_LOCK:
            hit = _HIST_CACHE.get(cache_key)
            if hit and (time.time() - hit[0]) < 90:
                return hit[1]
    coin = _crypto_base(yahoo, code)
    fx = _forex_pair(yahoo, code)
    sym_plain = (yahoo or code or "").split(".")[0]

    def run_one(src: str) -> dict:
        if src == "yahoo":
            return fetch_yahoo_history(yahoo, interval, limit)
        if src == "stooq":
            return fetch_stooq_history(code, interval, limit)
        if src == "binance":
            if not coin:
                raise ValueError("Binance obsługuje wyłącznie pary krypto (BTC, ETH, SOL...).")
            return fetch_binance_history(coin, interval, limit)
        if src == "kraken":
            if not coin:
                raise ValueError("Kraken obsługuje wyłącznie pary krypto.")
            return fetch_kraken_history(coin, interval, limit)
        if src == "coinbase":
            if not coin:
                raise ValueError("Coinbase obsługuje wyłącznie pary krypto.")
            return fetch_coinbase_history(coin, interval, limit)
        if src == "coingecko":
            if not coin:
                raise ValueError("CoinGecko obsługuje wyłącznie pary krypto.")
            return fetch_coingecko_history(coin, interval, limit)
        if src == "bitstamp":
            if not coin:
                raise ValueError("Bitstamp obsługuje wyłącznie pary krypto.")
            return fetch_bitstamp_history(coin, interval, limit)
        if src == "okx":
            if not coin:
                raise ValueError("OKX obsługuje wyłącznie pary krypto.")
            return fetch_okx_history(coin, interval, limit)
        if src == "frankfurter":
            if not fx:
                raise ValueError("Frankfurter (ECB) obsługuje wyłącznie pary walutowe Forex.")
            return fetch_frankfurter_history(fx[0], fx[1], interval, limit)
        if src == "nbp":
            if not fx:
                raise ValueError("NBP obsługuje wyłącznie pary walutowe Forex.")
            return fetch_nbp_history(fx[0], fx[1], interval, limit)
        if src == "twelvedata":
            td_sym = f"{fx[0]}/{fx[1]}" if fx else (f"{coin}/USD" if coin else (yahoo or code))
            return fetch_twelvedata_history(td_sym, interval, limit, api_key)
        if src == "alphavantage":
            return fetch_alphavantage_history(sym_plain, interval, limit, api_key)
        if src == "tiingo":
            return fetch_tiingo_history(sym_plain, interval, limit, api_key)
        raise ValueError(f"Nieznane źródło świec: {src}")

    def cache_result(res: dict) -> dict:
        if not api_key:
            with _CACHE_LOCK:
                _HIST_CACHE[cache_key] = (time.time(), res)
        return res

    key_sources = {"twelvedata", "alphavantage", "tiingo"}
    pref_err = None
    if pref != "auto":
        try:
            return cache_result(run_one(pref))
        except Exception as exc:
            if pref in key_sources or not allow_fallback:
                raise
            pref_err = exc

    order = []
    if coin:
        order = ["binance", "yahoo", "okx", "bitstamp", "kraken", "coinbase", "coingecko", "stooq"]
    elif fx:
        order = ["yahoo", "nbp", "frankfurter", "stooq"] if fx[1] == "PLN" else ["yahoo", "frankfurter", "stooq"]
    else:
        order = ["yahoo", "stooq"]

    errs = [f"{pref}: {sanitize(str(pref_err))}"] if pref_err is not None else []
    for src in order:
        if pref != "auto" and src == pref:
            continue
        try:
            res = run_one(src)
            if pref_err is not None:
                res["fallbackFrom"] = pref
                res["fallbackReason"] = sanitize(str(pref_err))
            return cache_result(res)
        except Exception as exc:
            errs.append(f"{src}: {sanitize(str(exc))}")
    raise ValueError(" | ".join(errs))


class XtbPcHandler(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=BASE_DIR, **kwargs)

    def log_message(self, format, *args):
        pass

    def _send_json(self, code: int, payload: dict):
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        try:
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
            pass

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        params = urllib.parse.parse_qs(parsed.query)

        if parsed.path == "/api/health":
            self._send_json(200, {"ok": True, "proxy": True, "version": "3.2", "megaSuite": True})
            return

        if parsed.path == "/api/mega/holiday":
            d_arg = params.get("date", [None])[0]
            self._send_json(200, mega_engine.is_market_holiday(d_arg))
            return

        if parsed.path == "/api/mega/bond-issues":
            q = params.get("q", [""])[0].strip().upper()
            rows = mega_engine.load_local_bond_issues(250)
            if q:
                rows = [r for r in rows if q in r["seria"].upper() or q in r["rodzina"].upper() or q in r["isin"].upper()]
            if params.get("format", ["json"])[0] == "csv":
                import csv as _csv, io as _io
                buf = _io.StringIO()
                w = _csv.DictWriter(buf, fieldnames=["seria", "rodzina", "sprzedazOd", "okres1Pct", "marzaPct", "oplataZl", "isin"])
                w.writeheader()
                w.writerows(rows)
                body = buf.getvalue().encode("utf-8-sig")
                self.send_response(200)
                self.send_header("Content-Type", "text/csv; charset=utf-8")
                self.send_header("Content-Disposition", 'attachment; filename="obligacje-emisje.csv"')
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
                return
            self._send_json(200, {"items": rows[:60], "total": len(rows)})
            return

        if parsed.path in ("/favicon.ico", "/favicon.svg"):
            fav_path = os.path.join(BASE_DIR, "favicon.svg")
            if os.path.isfile(fav_path):
                with open(fav_path, "rb") as f:
                    data = f.read()
                self.send_response(200)
                self.send_header("Content-Type", "image/svg+xml; charset=utf-8")
                self.send_header("Cache-Control", "public, max-age=86400")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
                return

        if parsed.path == "/api/apk-info":
            apk = find_apk_path()
            lan_ip = get_lan_ip()
            self._send_json(200, {
                "localAvailable": bool(apk),
                "localSizeMb": round(os.path.getsize(apk) / (1024 * 1024), 2) if apk else 0,
                "localUrl": f"http://{lan_ip}:{PORT}/XTB-Analizator.apk",
                "githubUrl": GITHUB_APK_URL,
                "lanIp": lan_ip,
                "port": PORT,
            })
            return

        if parsed.path.lower().endswith(".apk"):
            apk = find_apk_path()
            if not apk:
                self._send_json(404, {"error": "Brak lokalnego pliku XTB-Analizator.apk. Uruchom build-apk.bat albo pobierz z GitHub Releases."})
                return
            size = os.path.getsize(apk)
            self.send_response(200)
            # KRYTYCZNA POPRAWKA dla Xiaomi/MIUI/Chrome — zapobiega zmianie nazwy .apk na .zip!
            self.send_header("Content-Type", "application/vnd.android.package-archive")
            self.send_header("Content-Disposition", 'attachment; filename="XTB-Analizator.apk"')
            self.send_header("Content-Length", str(size))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            with open(apk, "rb") as f:
                while True:
                    chunk = f.read(65536)
                    if not chunk:
                        break
                    self.wfile.write(chunk)
            return

        if parsed.path == "/api/candle-sources":
            self._send_json(200, {"items": CANDLE_SOURCES})
            return

        if parsed.path == "/api/catalog":
            self._send_json(200, {"items": CATALOG})
            return

        if parsed.path == "/api/mega/bond-rates":
            rows = mega_engine.load_local_bond_rates(120)
            self._send_json(200, {"items": rows, "total": len(rows)})
            return

        if parsed.path == "/api/mega/macro-dict":
            self._send_json(200, {
                "directions": mega_engine.MACRO_DIRECTIONS,
                "countryCurrencies": mega_engine.COUNTRY_CURRENCIES,
            })
            return

        if parsed.path == "/api/mega/macro-feed":
            try:
                mq = "NFP OR CPI OR Fed OR RPP OR ECB OR inflacja OR stopy procentowe"
                url = f"https://news.google.com/rss/search?q={urllib.parse.quote(mq)}&hl=pl&gl=PL&ceid=PL:pl"
                items = parse_rss_feed(fetch_url_bytes(url, timeout=10), "Google News Makro", 12)
                self._send_json(200, {"items": items, "note": "Nagłówki makro z RSS (rzeczywiste odczyty actual/forecast wpisz ręcznie poniżej)."})
            except Exception as exc:
                self._send_json(502, {"items": [], "error": sanitize(str(exc))})
            return

        if parsed.path == "/api/search":
            q = params.get("q", [""])[0].strip()
            ql = q.lower()
            online = params.get("online", ["0"])[0] == "1"
            matches = [
                it for it in CATALOG
                if not ql or ql in it["symbol"].lower() or ql in it["name"].lower() or ql in it["xtb"].lower() or ql in it["cat"].lower()
            ]
            remote_items = []
            remote_error = None
            if q and (online or not matches):
                try:
                    remote_items = fetch_yahoo_search(q, 10)
                    seen_sym = {m["symbol"].upper() for m in matches}
                    for r_it in remote_items:
                        if r_it["symbol"].upper() not in seen_sym:
                            matches.append(r_it)
                            seen_sym.add(r_it["symbol"].upper())
                except Exception as exc:
                    remote_error = sanitize(str(exc))
            self._send_json(200, {"items": matches[:20], "remoteCount": len(remote_items), "remoteError": remote_error})
            return

        if parsed.path == "/api/stooq":
            code = params.get("s", [""])[0].strip().lower()
            yahoo = params.get("y", [""])[0].strip()
            qkey = f"{yahoo}:{code}"
            with _CACHE_LOCK:
                qhit = _QUOTE_CACHE.get(qkey)
                if qhit and (time.time() - qhit[0]) < 45:
                    self._send_json(200, qhit[1])
                    return
            errs = []
            if yahoo:
                try:
                    yq = fetch_yahoo_quote(yahoo)
                    if yq:
                        with _CACHE_LOCK:
                            _QUOTE_CACHE[qkey] = (time.time(), yq)
                        self._send_json(200, yq)
                        return
                except Exception as exc:
                    errs.append(f"Yahoo: {sanitize(str(exc))}")
            try:
                quote = fetch_stooq_quote(code)
                if quote:
                    with _CACHE_LOCK:
                        _QUOTE_CACHE[qkey] = (time.time(), quote)
                    self._send_json(200, quote)
                    return
                errs.append(f"Brak notowania Stooq: {code}")
            except Exception as exc:
                errs.append(f"Stooq: {sanitize(str(exc))}")
            self._send_json(404, {"error": " | ".join(errs)})
            return

        if parsed.path == "/api/stooq/history":
            code = params.get("s", [""])[0].strip().lower()
            yahoo = params.get("y", [""])[0].strip()
            interval = params.get("i", ["6mo"])[0].strip().lower()
            source = params.get("source", ["auto"])[0].strip().lower()
            timeframe = params.get("tf", [""])[0].strip().upper() or None
            api_key = (self.headers.get("X-Provider-Key") or "").strip()
            try:
                limit = int(params.get("limit", ["180"])[0])
            except Exception:
                limit = 180
            try:
                res = fetch_candles_multi_source(code, yahoo, interval, limit, preferred=source, api_key=api_key, timeframe=timeframe)
                self._send_json(200, res)
            except Exception as exc:
                self._send_json(502, {"error": sanitize(str(exc))})
            return

        if parsed.path == "/api/mega/saved-ops":
            if self.client_address[0] not in ("127.0.0.1", "::1"):
                self._send_json(403, {"error": "Zapisane operacje dostępne wyłącznie lokalnie z tego komputera."})
                return
            ops = load_saved_ops()
            self._send_json(200, {"operations": ops, "count": len(ops)})
            return

        if parsed.path == "/api/mega/nbp-rate":
            ccy = params.get("c", ["USD"])[0].upper()
            dt = params.get("d", [None])[0]
            rate = fetch_nbp_rate(ccy, dt)
            if rate is None:
                self._send_json(404, {"error": f"Brak kursu NBP dla {ccy}."})
            else:
                self._send_json(200, {"currency": ccy, "date": dt, "ratePln": round(rate, 4)})
            return

        if parsed.path == "/api/rss":
            query = params.get("q", ["giełda OR akcje OR GPW OR XTB OR Wall Street"])[0].strip()[:180]
            lang = params.get("lang", ["both"])[0].strip().lower()
            yahoo_sym = params.get("symbol", [""])[0].strip()
            items = []
            errors = []
            sources_used = []

            if lang in ("pl", "both"):
                try:
                    url = f"https://news.google.com/rss/search?q={urllib.parse.quote(query)}&hl=pl&gl=PL&ceid=PL:pl"
                    got = parse_rss_feed(fetch_url_bytes(url, timeout=10), "Google News PL", 12)
                    items.extend(got)
                    if got:
                        sources_used.append("Google News PL")
                except Exception as exc:
                    errors.append(f"Google News PL: {sanitize(str(exc))}")
                try:
                    espi_q = f"(site:bankier.pl OR site:infostrefa.com OR site:strefainwestorow.pl) (ESPI OR EBI OR raport) {query.split(' OR ')[0]}"
                    eurl = f"https://news.google.com/rss/search?q={urllib.parse.quote(espi_q)}&hl=pl&gl=PL&ceid=PL:pl"
                    got = parse_rss_feed(fetch_url_bytes(eurl, timeout=10), "ESPI/EBI GPW", 8)
                    items.extend(got)
                    if got:
                        sources_used.append("ESPI/EBI GPW")
                except Exception as exc:
                    errors.append(f"ESPI/EBI GPW: {sanitize(str(exc))}")
                try:
                    burl = f"https://www.bing.com/news/search?q={urllib.parse.quote(query)}&format=rss&mkt=pl-PL"
                    got = parse_rss_feed(fetch_url_bytes(burl, timeout=10), "Bing News PL", 10)
                    items.extend(got)
                    if got:
                        sources_used.append("Bing News PL")
                except Exception as exc:
                    errors.append(f"Bing News PL: {sanitize(str(exc))}")

            if lang in ("en", "both"):
                try:
                    url = f"https://news.google.com/rss/search?q={urllib.parse.quote(query + ' stock OR earnings')}&hl=en-US&gl=US&ceid=US:en"
                    got = parse_rss_feed(fetch_url_bytes(url, timeout=10), "Google News EN", 10)
                    items.extend(got)
                    if got:
                        sources_used.append("Google News EN")
                except Exception as exc:
                    errors.append(f"Google News EN: {sanitize(str(exc))}")
                try:
                    burl = f"https://www.bing.com/news/search?q={urllib.parse.quote(query + ' stock market')}&format=rss&mkt=en-US"
                    got = parse_rss_feed(fetch_url_bytes(burl, timeout=10), "Bing News EN", 10)
                    items.extend(got)
                    if got:
                        sources_used.append("Bing News EN")
                except Exception as exc:
                    errors.append(f"Bing News EN: {sanitize(str(exc))}")

            # Yahoo News Search JSON — działa po dowolnej nazwie firmy
            try:
                y_news = fetch_yahoo_news_search(query.split(" OR ")[0][:60], 10)
                items.extend(y_news)
                if y_news:
                    sources_used.append("Yahoo News Search")
            except Exception as exc:
                errors.append(f"Yahoo News Search: {sanitize(str(exc))}")

            if yahoo_sym and re.match(r"^[A-Za-z0-9._=-]{1,16}$", yahoo_sym):
                try:
                    yurl = f"https://feeds.finance.yahoo.com/rss/2.0/headline?s={urllib.parse.quote(yahoo_sym)}&region=US&lang=en-US"
                    got = parse_rss_feed(fetch_url_bytes(yurl, timeout=10), "Yahoo Finance RSS", 10)
                    items.extend(got)
                    if got:
                        sources_used.append("Yahoo Finance RSS")
                except Exception as exc:
                    errors.append(f"Yahoo Finance RSS: {sanitize(str(exc))}")

            # Deduplikacja i sortowanie od najnowszych
            seen = set()
            deduped = []
            for it in sorted(items, key=lambda x: x["publishedAtMs"], reverse=True):
                key = re.sub(r"\W+", "", it["title"].lower())[:52]
                if key in seen:
                    continue
                seen.add(key)
                deduped.append(it)

            top_items = deduped[:45]
            risk_report = assess_company_risk(query, top_items, sources_used)
            self._send_json(200, {
                "items": top_items,
                "sources": sources_used,
                "errors": errors,
                "query": query,
                "riskReport": risk_report,
            })
            return

        return super().do_GET()

    def do_POST(self):
        if self.client_address[0] not in ("127.0.0.1", "::1"):
            self._send_json(403, {"error": "Proxy i moduły MEGA dostępne wyłącznie lokalnie z tego komputera."})
            return

        if self.path.split("?", 1)[0] == "/api/company-research":
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if length > 16_000:
                    self._send_json(413, {"error": "Żądanie jest za duże."})
                    return
                payload = json.loads(self.rfile.read(length).decode("utf-8")) if length else {}
                display_symbol = str(payload.get("symbol", "")).strip().upper()
                symbol = str(payload.get("providerSymbol") or display_symbol).strip().upper()
                alpha_key = str(payload.get("alphaKey", "")).strip()
                finnhub_key = str(payload.get("finnhubKey", "")).strip()
                if not re.fullmatch(r"[A-Z0-9.^=_-]{1,20}", symbol):
                    self._send_json(400, {"error": "Nieprawidłowy symbol instrumentu."})
                    return
                result = {"symbol": display_symbol, "providerSymbol": symbol, "source": [], "data": {}, "errors": {}}
                if alpha_key:
                    for label, fn in (("income", "INCOME_STATEMENT"), ("balance", "BALANCE_SHEET"), ("cashflow", "CASH_FLOW"), ("dividends", "DIVIDENDS")):
                        try:
                            url = "https://www.alphavantage.co/query?" + urllib.parse.urlencode({"function": fn, "symbol": symbol, "apikey": alpha_key})
                            with urllib.request.urlopen(url, timeout=14) as response:
                                body = json.loads(response.read().decode("utf-8", "ignore"))
                            if body.get("Note") or body.get("Information") or body.get("Error Message"):
                                result["errors"][label] = sanitize(str(body.get("Note") or body.get("Information") or body.get("Error Message")))
                            elif body:
                                result["data"][label] = body
                                result["source"].append("Alpha Vantage")
                        except Exception as exc:
                            result["errors"][label] = sanitize(str(exc))
                else:
                    result["errors"]["fundamentals"] = "Dodaj klucz Alpha Vantage w Ustawieniach."
                if finnhub_key and symbol.isascii() and "." not in symbol and "=" not in symbol:
                    for label, endpoint in (("profile", "stock/profile2"), ("metrics", "stock/metric"), ("recommendations", "stock/recommendation")):
                        try:
                            query = {"symbol": symbol, "token": finnhub_key}
                            if label == "metrics": query["metric"] = "all"
                            url = "https://finnhub.io/api/v1/" + endpoint + "?" + urllib.parse.urlencode(query)
                            with urllib.request.urlopen(url, timeout=12) as response:
                                body = json.loads(response.read().decode("utf-8", "ignore"))
                            if body:
                                result["data"][label] = body
                                result["source"].append("Finnhub")
                        except Exception as exc:
                            result["errors"][label] = sanitize(str(exc))
                elif not finnhub_key:
                    result["errors"]["recommendations"] = "Opinie analityków nie są publikowane przez SEC; ten panel wymaga źródła z ocenami, np. Finnhub."
                else:
                    result["errors"]["recommendations"] = "Finnhub nie potwierdził pokrycia tego symbolu."
                # SEC EDGAR is a free, keyless fallback for US issuers. It supplies filings,
                # not analyst opinions. Preserve provider data where it already exists.
                try:
                    sec_data = fetch_sec_company_facts(symbol)
                    for key in ("profile", "income", "balance", "cashflow", "dividends"):
                        current = result["data"].get(key)
                        fallback = sec_data.get(key)
                        if not current or (key in ("income", "balance", "cashflow") and not (current.get("annualReports") or current.get("quarterlyReports"))) or (key == "dividends" and not current.get("data")):
                            result["data"][key] = fallback
                    sec_metrics = sec_data.get("metrics") or {}
                    if sec_metrics:
                        current_metric = result["data"].get("metrics") or {}
                        merged_metrics = {**sec_metrics, **(current_metric.get("metric") or {})}
                        result["data"]["metrics"] = {"metric": merged_metrics}
                    if "profile" in result["data"]:
                        result["errors"].pop("profile", None)
                    result["source"].append("SEC EDGAR + Yahoo Finance")
                except Exception as exc:
                    result["errors"]["sec"] = sanitize(str(exc))
                result["source"] = list(dict.fromkeys(result["source"]))
                self._send_json(200, result)
            except Exception as exc:
                self._send_json(400, {"error": sanitize(str(exc))})
            return

        if self.path.split("?", 1)[0] == "/api/send-email":
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if length > 256_000:
                    self._send_json(413, {"error": "Zbyt duży raport e-mail."})
                    return
                payload = json.loads(self.rfile.read(length).decode("utf-8"))
                mode = str(payload.get("mode", "smtp")).lower().strip()
                to_addr = str(payload.get("to", "")).strip()
                subject = str(payload.get("subject", "Raport XTB Terminal")).strip()
                body_txt = str(payload.get("text", ""))
                if not re.match(r"^[^\s@]+@[^\s@]+\.[^\s@]+$", to_addr):
                    self._send_json(400, {"error": "Podaj poprawny adres e-mail odbiorcy."})
                    return
                if mode == "smtp":
                    send_email_smtp(
                        host=str(payload.get("host", "")).strip(),
                        port=int(payload.get("port", 587)),
                        user=str(payload.get("user", "")).strip(),
                        password=str(payload.get("password", "")),
                        sender=str(payload.get("from", "")).strip(),
                        to_addr=to_addr,
                        subject=subject,
                        body=body_txt,
                        use_ssl=bool(payload.get("ssl", False)),
                    )
                    self._send_json(200, {"ok": True, "mode": "smtp", "to": to_addr})
                elif mode == "webhook":
                    target_url = str(payload.get("url", "https://api.resend.com/emails")).strip()
                    api_key = str(payload.get("apiKey", "")).strip()
                    sender = str(payload.get("from", "XTB Terminal <onboarding@resend.dev>")).strip()
                    if not api_key:
                        self._send_json(400, {"error": "Uzupełnij klucz API e-mail (np. Resend re_...)."})
                        return
                    parsed_u = urllib.parse.urlparse(target_url)
                    if parsed_u.scheme != "https":
                        self._send_json(400, {"error": "Adres API/Webhook musi używać HTTPS."})
                        return
                    data_bytes = json.dumps({"from": sender, "to": [to_addr], "subject": subject, "text": body_txt}).encode("utf-8")
                    req = urllib.request.Request(
                        target_url,
                        data=data_bytes,
                        headers={
                            "Content-Type": "application/json",
                            "Authorization": f"Bearer {api_key}",
                            "User-Agent": "XTBAnalizatorPC/3.1",
                        },
                        method="POST",
                    )
                    with urllib.request.urlopen(req, timeout=20, context=ssl.create_default_context()) as resp:
                        self._send_json(200, {"ok": True, "mode": "webhook", "status": resp.status, "to": to_addr})
                else:
                    self._send_json(400, {"error": f"Nieobsługiwany tryb wysyłki: {mode}"})
            except smtplib.SMTPAuthenticationError:
                self._send_json(401, {"error": "Błąd logowania SMTP. Dla Gmail użyj 16-znakowego Hasła aplikacji (App Password), nie zwykłego hasła do konta."})
            except urllib.error.HTTPError as exc:
                err_body = exc.read().decode("utf-8", "ignore")
                hint = ""
                if exc.code == 403 and "onboarding@resend.dev" in str(payload.get("from", "")):
                    hint = " Resend w trybie testowym (onboarding@resend.dev) pozwala wysyłać WYŁĄCZNIE na własny adres konta Resend. Zweryfikuj domenę w Resend albo przełącz tryb na SMTP (np. Gmail)."
                self._send_json(exc.code, {"error": f"HTTP {exc.code}: {sanitize(err_body)}{hint}"})
            except Exception as exc:
                self._send_json(400, {"error": sanitize(str(exc))})
            return

        if self.path.startswith("/api/mega/"):
            try:
                length = int(self.headers.get("Content-Length", "0"))
                payload = json.loads(self.rfile.read(length).decode("utf-8")) if length > 0 else {}
                route = self.path.split("/api/mega/", 1)[1].split("?", 1)[0]

                if route == "signal-parse":
                    res = mega_engine.parse_telegram_signal(
                        payload.get("text", ""), float(payload.get("volume", 0.01))
                    )
                    if not res:
                        self._send_json(400, {"error": "Nie rozpoznano formatu sygnału (np. XAUUSD BUY ENTRADA: 2630 SL: 2615 TP1: 2635)."})
                        return
                    self._send_json(200, res)
                elif route == "trailing-sl":
                    self._send_json(200, mega_engine.calculate_family_trailing_sl(
                        side=str(payload.get("side", "BUY")),
                        open_price=float(payload.get("openPrice", 0)),
                        close_price=float(payload.get("closePrice", 0)),
                        current_sl=float(payload.get("currentSl", 0)),
                        digits=int(payload.get("digits", 2)),
                    ))
                elif route == "xtb-calc":
                    self._send_json(200, mega_engine.xtb_profit_margin_calc(
                        symbol=str(payload.get("symbol", "GOLD")),
                        side=str(payload.get("side", "BUY")),
                        open_price=float(payload.get("openPrice", 0)),
                        close_price=float(payload.get("closePrice", 0)),
                        volume=float(payload.get("volume", 0.1)),
                        contract_size=float(payload.get("contractSize", 100.0)),
                        leverage=float(payload.get("leverage", 20.0)),
                        commission_rate_pct=float(payload.get("commissionPct", 0.0)),
                    ))
                elif route == "macro-score":
                    raw_ev = [mega_engine.resolve_macro_event_defaults(ev) for ev in (payload.get("events") or [])]
                    scored = mega_engine.bulls_and_bears_score(
                        events=raw_ev,
                        pairs=payload.get("pairs"),
                    )
                    scored["uniquePairs"] = mega_engine.filter_unique_currency_pairs(scored["pairSignals"])
                    self._send_json(200, scored)
                elif route == "parse-broker-csv":
                    self._send_json(200, mega_engine.parse_broker_csv_auto(
                        str(payload.get("csv", "")),
                        str(payload.get("currency", "PLN")),
                    ))
                elif route == "annual-returns":
                    self._send_json(200, {"items": mega_engine.annual_returns_breakdown(payload.get("operations") or [])})
                elif route == "bond-schedule":
                    self._send_json(200, {"items": mega_engine.bond_schedule(
                        bond_type=str(payload.get("bond_type", "EDO")),
                        units=int(payload.get("units", 100)),
                        rate1_pct=float(payload.get("rate1_pct", 6.6)),
                        margin_pct=float(payload.get("margin_pct", 2.0)),
                        cpi_assumption_pct=float(payload.get("cpi_assumption_pct", 3.5)),
                        nbp_ref_pct=float(payload.get("nbp_ref_pct", 5.25)),
                        account_type=str(payload.get("account_type", "regular")),
                    )})
                elif route == "family-groups":
                    self._send_json(200, {"items": mega_engine.group_order_families(payload.get("positions") or [])})
                elif route == "scanner":
                    syms = payload.get("symbols") or CATALOG[:10]
                    results = []
                    for s in syms[:14]:
                        yahoo = s.get("yahoo", "")
                        stooq = s.get("stooq", "")
                        try:
                            h = fetch_candles_multi_source(stooq, yahoo, "d", 80, preferred="auto")
                            ind = h["indicators"]
                            stoch = mega_engine.compute_slow_stoch(h["candles"])
                            wsr = mega_engine.weekly_support_resistance(h["candles"], 3)
                            rsi_v = ind.get("rsi14")
                            bb_u = ind.get("bbUpper")
                            bb_l = ind.get("bbLower")
                            last_c = ind.get("lastClose", 0)
                            sig = "NEUTRAL"
                            if rsi_v is not None and bb_l is not None and rsi_v <= 36 and last_c <= bb_l * 1.02:
                                sig = "BUY"
                            elif rsi_v is not None and bb_u is not None and rsi_v >= 66 and last_c >= bb_u * 0.98:
                                sig = "SELL"
                            results.append({
                                "symbol": s.get("xtb") or s.get("symbol"),
                                "price": last_c,
                                "rsi14": rsi_v,
                                "slowStochK": stoch.get("k"),
                                "confluence": ind.get("confluenceScore"),
                                "signal": sig,
                                "weeklySupport": wsr["supports"][-1] if wsr["supports"] else None,
                                "weeklyResistance": wsr["resistances"][-1] if wsr["resistances"] else None,
                                "source": h["source"],
                            })
                        except Exception as exc:
                            results.append({"symbol": s.get("xtb") or s.get("symbol"), "signal": "ERROR", "error": sanitize(str(exc))})
                    self._send_json(200, {"items": results, "holiday": mega_engine.is_market_holiday()})
                elif route == "bond-rank":
                    self._send_json(200, {"items": mega_engine.rank_polish_bonds(
                        amount_pln=float(payload.get("amount", 10000.0)),
                        hold_months=int(payload.get("months", 36)),
                        cpi_pct=float(payload.get("cpi", 3.5)),
                        nbp_ref_pct=float(payload.get("nbp", 5.25)),
                        account_type=str(payload.get("accountType", "regular")),
                    )})
                elif route == "bond-ics":
                    self._send_json(200, {"ics": mega_engine.generate_bond_ics(payload.get("bonds") or [])})
                elif route == "saved-ops":
                    ops = payload.get("operations") or []
                    if payload.get("clear"):
                        save_ops_to_disk([])
                        self._send_json(200, {"count": 0})
                    else:
                        save_ops_to_disk(ops)
                        self._send_json(200, {"count": len(ops), "saved": True})
                elif route == "pit38":
                    ops = payload.get("operations") or load_saved_ops()
                    fx_map: dict[str, float] = {}
                    for op in ops:
                        c = str(op.get("currency", "PLN")).upper()
                        d = str(op.get("date", ""))[:10]
                        if c != "PLN" and f"{c}:{d}" not in fx_map:
                            r_nbp = fetch_nbp_rate(c, d)
                            if r_nbp is not None:
                                fx_map[f"{c}:{d}"] = r_nbp
                    self._send_json(200, mega_engine.estimate_pit38(ops, fx_map))
                elif route == "backtest-compare":
                    yahoo = str(payload.get("yahoo", "")).strip()
                    stooq = str(payload.get("stooq", "")).strip().lower()
                    interval = str(payload.get("interval", "6mo")).strip().lower()
                    pref_src = str(payload.get("source", "auto")).strip().lower()
                    api_key = (self.headers.get("X-Provider-Key") or "").strip()
                    hist = fetch_candles_multi_source(stooq, yahoo, interval, 320, preferred=pref_src, api_key=api_key)
                    cmp_res = mega_engine.compare_all_strategies(
                        candles=hist["candles"],
                        initial_capital=float(payload.get("capital", 10000.0)),
                        rsi_low=float(payload.get("rsiLow", 30.0)),
                        rsi_high=float(payload.get("rsiHigh", 70.0)),
                        fee_pct=float(payload.get("feePct", 0.05)),
                        slippage_pct=float(payload.get("slippagePct", 0.0)),
                        stop_loss_pct=float(payload.get("stopLossPct", 0.0)),
                        take_profit_pct=float(payload.get("takeProfitPct", 0.0)),
                    )
                    cmp_res["source"] = hist["source"]
                    self._send_json(200, cmp_res)
                elif route == "portfolio-live-valuation":
                    ops = payload.get("operations") or load_saved_ops()
                    rev = mega_engine.fifo_portfolio_review(ops, currency="PLN", anonymize="none")
                    ending_cash_pln = float(rev["endingCash"] or 0.0)
                    total_cost_pln = 0.0
                    live_holdings = []
                    known_value_pln = 0.0
                    missing_symbols = []
                    for h in rev["holdings"]:
                        sym = str(h["ticker"]).strip()
                        sh = float(h["shares"] or 0.0)
                        cb = float(h["costBasis"] or 0.0)
                        total_cost_pln += cb
                        cat = next((c for c in CATALOG if sym.upper() in (c["symbol"].upper(), c["xtb"].upper(), c["symbol"].split(".")[0].upper())), None)
                        raw = sym.upper()
                        base = raw[:-3] if raw.endswith(".US") else raw[:-3] + ".WA" if raw.endswith(".PL") else raw
                        yahoo_candidates = []
                        for candidate in ([cat["yahoo"]] if cat else []) + [base, raw]:
                            if candidate and candidate not in yahoo_candidates:
                                yahoo_candidates.append(candidate)
                        quote = None
                        for candidate in yahoo_candidates:
                            try:
                                quote = fetch_yahoo_quote(candidate)
                                if quote and float(quote.get("price") or 0) > 0:
                                    break
                                quote = None
                            except Exception:
                                quote = None
                        if quote is None and (cat and cat.get("stooq") or raw.endswith(".PL")):
                            stooq_candidates = [cat["stooq"]] if cat and cat.get("stooq") else [raw[:-3].lower()]
                            for candidate in stooq_candidates:
                                try:
                                    stooq_quote = fetch_stooq_quote(candidate)
                                    if stooq_quote and float(stooq_quote.get("price") or 0) > 0:
                                        quote = {**stooq_quote, "currency": "PLN", "quoteTime": None}
                                        break
                                except Exception:
                                    continue
                        if quote is None:
                            missing_symbols.append(sym)
                            live_holdings.append({
                                "ticker": sym, "shares": sh, "livePrice": None, "currency": cat["cur"] if cat else None,
                                "fxToPln": None, "valuePln": None, "costBasisPln": round(cb, 2),
                                "unrealizedPln": None, "unrealizedPct": None, "quoteStatus": "no_quote",
                                "source": None, "quoteTime": None,
                                "quoteError": "Brak kursu w Yahoo Finance i Stooq dla rozpoznanego symbolu.",
                            })
                            continue
                        px = float(quote["price"])
                        cur = str(quote.get("currency") or (cat["cur"] if cat else "")).upper()
                        if not cur:
                            missing_symbols.append(sym)
                            live_holdings.append({
                                "ticker": sym, "shares": sh, "livePrice": round(px, 4), "currency": None,
                                "fxToPln": None, "valuePln": None, "costBasisPln": round(cb, 2),
                                "unrealizedPln": None, "unrealizedPct": None, "quoteStatus": "no_currency",
                                "source": quote.get("source"), "quoteTime": quote.get("quoteTime"),
                                "quoteError": "Źródło nie podało waluty notowania; nie przeliczam jej na PLN.",
                            })
                            continue
                        fx = fetch_fx_to_pln(cur)
                        if fx is None:
                            missing_symbols.append(sym)
                            live_holdings.append({
                                "ticker": sym, "shares": sh, "livePrice": round(px, 4), "currency": cur,
                                "fxToPln": None, "valuePln": None, "costBasisPln": round(cb, 2),
                                "unrealizedPln": None, "unrealizedPct": None, "quoteStatus": "no_fx",
                                "source": quote.get("source"), "quoteTime": quote.get("quoteTime"),
                                "quoteError": f"Brak kursu referencyjnego {cur}/PLN z NBP i Frankfurter.",
                            })
                            continue
                        val_pln = sh * px * fx
                        unreal = val_pln - cb
                        known_value_pln += val_pln
                        live_holdings.append({
                            "ticker": sym, "shares": sh, "livePrice": round(px, 4), "currency": cur,
                            "fxToPln": round(fx, 4), "valuePln": round(val_pln, 2), "costBasisPln": round(cb, 2),
                            "unrealizedPln": round(unreal, 2),
                            "unrealizedPct": round(unreal / cb * 100.0, 2) if cb > 0 else 0.0,
                            "quoteStatus": "ok", "source": quote.get("source"), "quoteTime": quote.get("quoteTime"),
                        })
                    complete = not missing_symbols
                    self._send_json(200, {
                        "endingCashPln": rev["endingCash"],
                        "totalCostPln": round(total_cost_pln, 2),
                        "totalPortfolioPln": round(ending_cash_pln + known_value_pln, 2) if complete else None,
                        "knownSubtotalPln": round(ending_cash_pln + known_value_pln, 2),
                        "complete": complete,
                        "missingSymbols": missing_symbols,
                        "holdings": live_holdings,
                    })
                elif route == "compare-sources":
                    code = str(payload.get("stooq", "")).strip().lower()
                    yahoo = str(payload.get("yahoo", "")).strip()
                    interval = str(payload.get("interval", "6mo")).strip().lower()
                    sources_list = payload.get("sources") or []
                    if not sources_list:
                        coin = _crypto_base(yahoo, code)
                        fx = _forex_pair(yahoo, code)
                        if coin:
                            sources_list = ["binance", "bitstamp", "okx", "kraken", "coinbase"]
                        elif fx:
                            sources_list = ["yahoo", "nbp", "frankfurter", "stooq"] if fx[1] == "PLN" else ["yahoo", "frankfurter", "stooq"]
                        else:
                            sources_list = ["yahoo", "stooq"]
                    series = []
                    errs = []
                    for s_id in sources_list[:5]:
                        try:
                            d = fetch_candles_multi_source(code, yahoo, interval, 180, preferred=s_id, allow_fallback=False)
                            series.append({"source": d["source"], "id": s_id, "lastClose": d["candles"][-1]["close"], "count": len(d["candles"]), "candles": d["candles"]})
                        except Exception as exc:
                            errs.append(f"{s_id}: {sanitize(str(exc))}")
                    spread_pct = 0.0
                    if len(series) >= 2:
                        closes_last = [x["lastClose"] for x in series if x["lastClose"] > 0]
                        if closes_last:
                            spread_pct = round((max(closes_last) - min(closes_last)) / min(closes_last) * 100.0, 3)
                    self._send_json(200, {"series": series, "spreadPct": spread_pct, "errors": errs})
                elif route == "portfolio-review":
                    self._send_json(200, mega_engine.fifo_portfolio_review(
                        operations=payload.get("operations") or [],
                        currency=str(payload.get("currency", "PLN")),
                        broker_total_cash=payload.get("brokerTotalCash"),
                        anonymize=str(payload.get("anonymize", "none")),
                    ))
                elif route == "portfolio-performance-csv":
                    self._send_json(200, mega_engine.export_portfolio_performance_csvs(
                        operations=payload.get("operations") or [],
                        securities_acc=str(payload.get("securitiesAccount", "XTB")),
                        cash_acc=str(payload.get("cashAccount", "XTB (PLN)")),
                        currency=str(payload.get("currency", "PLN")),
                    ))
                elif route == "benchmarks":
                    years = float(payload.get("years", 1.0))
                    live_returns = payload.get("liveReturns")
                    if payload.get("fetchLive"):
                        interval = "w" if years <= 2.0 else "m"
                        limit = max(2, int(round(52 * years)) + 1) if interval == "w" else max(2, int(round(12 * years)) + 1)
                        live_returns = {}
                        sp_r = fetch_yahoo_period_return("^GSPC", interval=interval, limit=limit)
                        if sp_r is not None:
                            live_returns["sp500"] = sp_r
                        msci_r = fetch_yahoo_period_return("URTH", interval=interval, limit=limit)
                        if msci_r is not None:
                            live_returns["msciWorld"] = msci_r
                    self._send_json(200, {
                        "items": mega_engine.compare_benchmarks(
                            portfolio_return_pct=float(payload.get("portfolioReturnPct", 0.0)),
                            years=years,
                            cpi_pct=float(payload.get("cpi", 3.5)),
                            nbp_pct=float(payload.get("nbp", 5.25)),
                            live_returns=live_returns,
                        ),
                        "usedLive": bool(live_returns),
                    })
                elif route == "parse-xtb-csv":
                    ops = mega_engine.parse_xtb_csv_text(
                        str(payload.get("csv", "")),
                        str(payload.get("currency", "PLN")),
                    )
                    self._send_json(200, {"operations": ops, "count": len(ops)})
                elif route == "bond-issues-upload":
                    rows = mega_engine.bond_issues_from_csv_text(str(payload.get("csv", "")), limit=500)
                    q = str(payload.get("q", "")).strip().upper()
                    if q:
                        rows = [r for r in rows if q in r["seria"].upper() or q in r["rodzina"].upper() or q in r["isin"].upper()]
                    self._send_json(200, {"items": rows[:80], "total": len(rows)})
                elif route == "twr":
                    res = mega_engine.calculate_twr(payload.get("snapshots") or [])
                    self._send_json(200, res or {"error": "Potrzebne są co najmniej 2 punkty wyceny (value > 0)."})
                elif route == "xapi-sim":
                    cmd = str(payload.get("command", "getMarginLevel"))
                    trace_id = f"tr-{int(time.time() * 1000) % 1000000}"
                    mode = str(payload.get("mode", "DEMO")).upper()
                    samples = {
                        "getMarginLevel": {"balance": 10000.0, "equity": 10240.5, "margin": 1300.0, "margin_free": 8940.5, "margin_level": 787.73, "currency": "PLN"},
                        "getTradingHours": {"GPW": "09:00-17:00 CET/CEST", "US": "09:30-16:00 ET", "GOLD": "24/5 (przerwa 23:00-00:00)"},
                        "getTradesHistory": [{"order": 1001, "symbol": "GOLD", "cmd": "BUY", "volume": 0.1, "profit": 240.5, "comment": "[T/P]"}],
                        "getAllSymbols": [c["xtb"] for c in CATALOG],
                        "getCalendar": [{"country": "US", "title": "Non-Farm Payrolls", "impact": 3}, {"country": "PL", "title": "Decyzja RPP", "impact": 3}],
                    }
                    self._send_json(200, {
                        "traceId": trace_id,
                        "mode": mode,
                        "command": cmd,
                        "simulated": True,
                        "notice": "Publiczne retailowe xAPI (ws.xtb.com) wyłączone przez XTB 14.03.2025, odpowiedź symulowana.",
                        "returnData": samples.get(cmd, {"status": "ok"}),
                    })
                elif route == "backtest":
                    yahoo = str(payload.get("yahoo", "")).strip()
                    stooq = str(payload.get("stooq", "")).strip().lower()
                    interval = str(payload.get("interval", "6mo")).strip().lower()
                    pref_src = str(payload.get("source", "auto")).strip().lower()
                    api_key = (self.headers.get("X-Provider-Key") or "").strip()
                    hist = fetch_candles_multi_source(stooq, yahoo, interval, 260, preferred=pref_src, api_key=api_key)
                    bt = mega_engine.backtest_strategy(
                        candles=hist["candles"],
                        strategy=str(payload.get("strategy", "rsi_bb")),
                        initial_capital=float(payload.get("capital", 10000.0)),
                        rsi_low=float(payload.get("rsiLow", 30.0)),
                        rsi_high=float(payload.get("rsiHigh", 70.0)),
                        fee_pct=float(payload.get("feePct", 0.05)),
                        slippage_pct=float(payload.get("slippagePct", 0.0)),
                        stop_loss_pct=float(payload.get("stopLossPct", 0.0)),
                        take_profit_pct=float(payload.get("takeProfitPct", 0.0)),
                    )
                    bt["source"] = hist["source"]
                    bt["slowStoch"] = mega_engine.compute_slow_stoch(hist["candles"])
                    self._send_json(200, bt)
                elif route == "rebalance":
                    self._send_json(200, mega_engine.rebalance_portfolio(
                        values=payload.get("values") or {},
                        targets=payload.get("targets") or [],
                        cash=float(payload.get("cash", 0.0)),
                        mode=str(payload.get("mode", "buy")),
                        min_trade=float(payload.get("minTrade", 0.0)),
                    ))
                elif route == "xirr":
                    flows = [(str(x["date"]), float(x["amount"])) for x in (payload.get("flows") or [])]
                    self._send_json(200, {"xirrPct": mega_engine.calculate_xirr(flows)})
                elif route == "bond-calc":
                    if payload.get("swap"):
                        self._send_json(200, mega_engine.compare_bond_swap(payload["old"], payload["new"]))
                    else:
                        self._send_json(200, mega_engine.evaluate_polish_bond(**payload))
                elif route == "wealthfolio-csv":
                    csv_text = mega_engine.export_operations_to_wealthfolio_csv(
                        payload.get("operations") or [],
                        str(payload.get("currency", "PLN")),
                    )
                    self._send_json(200, {"csv": csv_text})
                else:
                    self._send_json(404, {"error": f"Nieznany moduł MEGA: {route}"})
            except Exception as exc:
                self._send_json(400, {"error": sanitize(str(exc))})
            return

        if self.path != "/api/proxy":
            self._send_json(404, {"error": "Nieznany endpoint."})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length > 512_000:
                self._send_json(413, {"error": "Zbyt duże żądanie."})
                return
            payload = json.loads(self.rfile.read(length).decode("utf-8"))
            target_url = str(payload.get("url", "")).strip()
            method = str(payload.get("method", "POST")).upper().strip()
            if method not in ("GET", "POST"):
                self._send_json(400, {"error": "Dozwolone metody proxy: GET, POST."})
                return
            headers = payload.get("headers") or {}
            body = payload.get("body")

            parsed = urllib.parse.urlparse(target_url)
            is_local = parsed.hostname in ("localhost", "127.0.0.1")
            if parsed.scheme != "https" and not (parsed.scheme == "http" and is_local):
                self._send_json(400, {"error": "Dozwolony jest wyłącznie protokół HTTPS (lub HTTP dla localhost)."})
                return

            req_headers = {"User-Agent": "XTBAnalizatorPC/3.1"}
            if method == "POST":
                req_headers["Content-Type"] = "application/json"
            for k, v in headers.items():
                if str(k).lower() in ("authorization", "x-api-key", "api-key", "anthropic-version", "content-type"):
                    req_headers[str(k)] = str(v)

            data_bytes = json.dumps(body).encode("utf-8") if (method == "POST" and body is not None) else None
            req = urllib.request.Request(target_url, data=data_bytes, headers=req_headers, method=method)
            ctx = ssl.create_default_context() if parsed.scheme == "https" else None
            with urllib.request.urlopen(req, timeout=50, context=ctx) as resp:
                resp_text = resp.read().decode("utf-8", "replace")
                self._send_json(200, {"status": resp.status, "text": resp_text})
        except urllib.error.HTTPError as exc:
            err_body = exc.read().decode("utf-8", "ignore")
            self._send_json(exc.code, {"error": f"HTTP {exc.code}: {sanitize(err_body)}"})
        except Exception as exc:
            self._send_json(502, {"error": sanitize(str(exc))})


if __name__ == "__main__":
    # Desktop installer uses loopback only; the batch launcher keeps LAN APK sharing.
    bind_host = HOST if "--desktop" in sys.argv else "0.0.0.0"
    server = ThreadingHTTPServer((bind_host, PORT), XtbPcHandler)
    url = f"http://127.0.0.1:{PORT}"
    print(f"XTB Terminal v3.2 dziala pod adresem: {url}")
    if bind_host == "0.0.0.0":
        lan_ip = get_lan_ip()
        print(f"Pobieranie APK przez Wi-Fi (QR): http://{lan_ip}:{PORT}/XTB-Analizator.apk")
    else:
        print("Tryb instalatora Windows: serwer dostępny tylko na tym komputerze.")
    print("Jesli przegladarka nie otworzyla sie sama, wklej adres lokalny do Chrome/Edge.")
    if bind_host == "0.0.0.0":
        print("Aby zakonczyc, zamknij to okno lub nacisnij Ctrl+C.")
    else:
        print("Aby zakonczyc, wybierz Zamknij aplikacje w menu ikony obszaru powiadomien.")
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
