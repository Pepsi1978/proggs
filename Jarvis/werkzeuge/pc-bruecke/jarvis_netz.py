"""Name resolution for the Jarvis relay that survives filtering resolvers and half-working IPv6.

Two failure modes seen on Frank's networks (bugs/desktop/dotnet-httpclient-ipv6-haenger.md,
bugs/bug-cases/2026-11-20-updatezentrale-deno-dns-sperradresse.md, bugs/desktop/jarvis-relay-dns-sperradresse.md):
- IPv6 addresses are handed out but not routed: an IPv6 connect hangs until the timeout.
- A filtering WLAN resolver (UltraDNS 156.154.70.25) answers pure A queries with dead block addresses
  (156.154.112.39/113.39), while a query without address family returns the right ones.

einrichten() replaces socket.getaddrinfo for this process: candidates come from an IPv4 query and a query
without family (IPv4 first); they race each other staggered by 250 ms and only a verified TLS handshake (port 443)
or TCP connect (other ports) wins. Without a winner, DNS-over-HTTPS (1.1.1.1, 1.0.0.1, no proxy) supplies new
candidates. Winners are cached for two minutes and failures for one minute, in memory and in a small file shared by
all processes of this user, so short-lived hook processes pay nothing. Only the winner is returned; without one the
old behaviour applies: the plain IPv4 result. Errors inside never surface as exceptions of their own.
"""
from __future__ import annotations

import _socket
import ipaddress
import json
import os
import socket
import ssl
import tempfile
import threading
import time
import urllib.request

# The C function, not socket.getaddrinfo: callers may already have patched that to IPv4 only.
_original = _socket.getaddrinfo
_cache: dict[tuple, dict] = {}
_sperre = threading.Lock()
_lokal = threading.local()
DATEI = os.path.join(tempfile.gettempdir(), "jarvis_netz.json")
GUELTIG = 120.0
FEHL_GUELTIG = 60.0
FRIST = 3.0
STAFFEL = 0.25
HOECHSTENS = 6


def _ist_ip(host) -> bool:
    try:
        ipaddress.ip_address(str(host).split("%")[0])
        return True
    except ValueError:
        return False


def _port(port) -> int:
    try:
        return int(port or 0)
    except (TypeError, ValueError):
        return 0


def _tupel(ip: str, port: int, type_, proto) -> tuple:
    art = type_ or socket.SOCK_STREAM
    if ":" in ip:
        return (socket.AF_INET6, art, proto or 0, "", (ip, port, 0, 0))
    return (socket.AF_INET, art, proto or 0, "", (ip, port))


def _kandidaten(host, port, type_, proto, flags) -> list[str]:
    gesehen: list[str] = []
    for familie in (socket.AF_INET, socket.AF_UNSPEC):
        try:
            for e in _original(host, port, familie, type_, proto, flags):
                if e[4][0] not in gesehen:
                    gesehen.append(e[4][0])
        except OSError:
            pass
    return sorted(gesehen, key=lambda ip: 1 if ":" in ip else 0)[:HOECHSTENS]


def _wettlauf(ips: list[str], host: str, port: int) -> str | None:
    """First address that completes a verified TLS handshake (port 443) or a TCP connect; staggered like Happy Eyeballs.
    TLS matters: a block page may accept port 443, but it never presents the relay's certificate."""
    if not ips or not port:
        return None
    gewinner: list[str] = []
    fertig = threading.Event()
    zaehler = [len(ips)]
    schloss = threading.Lock()

    def versuch(ip: str):
        s = None
        try:
            s = socket.socket(socket.AF_INET6 if ":" in ip else socket.AF_INET, socket.SOCK_STREAM)
            s.settimeout(FRIST)
            s.connect((ip, port, 0, 0) if ":" in ip else (ip, port))
            if port == 443:
                s = ssl.create_default_context().wrap_socket(s, server_hostname=host)
            with schloss:
                if not gewinner:
                    gewinner.append(ip)
            fertig.set()
        except (OSError, ValueError):
            pass
        finally:
            if s is not None:
                try:
                    s.close()
                except OSError:
                    pass
            with schloss:
                zaehler[0] -= 1
                if zaehler[0] == 0:
                    fertig.set()

    for ip in ips:
        threading.Thread(target=versuch, args=(ip,), daemon=True).start()
        if fertig.wait(STAFFEL):
            break
    fertig.wait(FRIST + 1.0)
    return gewinner[0] if gewinner else None


def _doh(host: str) -> list[str]:
    """A records from Cloudflare DNS-over-HTTPS, both servers at once, addressed by IP and without proxy."""
    gefunden: list[str] = []
    schloss = threading.Lock()
    oeffner = urllib.request.build_opener(urllib.request.ProxyHandler({}),
                                          urllib.request.HTTPSHandler(context=ssl.create_default_context()))

    def frage(server: str):
        try:
            anfrage = urllib.request.Request(f"https://{server}/dns-query?name={host}&type=A",
                                             headers={"Accept": "application/dns-json"})
            with oeffner.open(anfrage, timeout=FRIST) as antwort:
                daten = json.loads(antwort.read().decode("utf-8"))
            for a in daten.get("Answer") or []:
                ip = str(a.get("data", ""))
                if a.get("type") == 1 and _ist_ip(ip):
                    with schloss:
                        if ip not in gefunden:
                            gefunden.append(ip)
        except Exception:
            pass

    faeden = [threading.Thread(target=frage, args=(s,), daemon=True) for s in ("1.1.1.1", "1.0.0.1")]
    for f in faeden:
        f.start()
    for f in faeden:
        f.join(FRIST + 0.5)
    with schloss:
        return list(gefunden)


def _datei_lesen() -> dict:
    try:
        with open(DATEI, encoding="utf-8") as f:
            daten = json.load(f)
        return daten if isinstance(daten, dict) else {}
    except Exception:
        return {}


def _merken(schluessel: tuple, eintrag: dict) -> None:
    with _sperre:
        _cache[schluessel] = eintrag
    try:
        daten = _datei_lesen()
        jetzt = time.time()
        daten = {k: v for k, v in daten.items() if isinstance(v, dict) and jetzt - float(v.get("zeit", 0)) < GUELTIG}
        daten[f"{schluessel[0]}:{schluessel[1]}"] = eintrag
        teil = f"{DATEI}.{os.getpid()}.teil"
        with open(teil, "w", encoding="utf-8") as f:
            json.dump(daten, f)
        os.replace(teil, DATEI)
    except Exception:
        pass


def _gemerkt(schluessel: tuple) -> dict | None:
    with _sperre:
        eintrag = _cache.get(schluessel)
    if eintrag is None:
        eintrag = _datei_lesen().get(f"{schluessel[0]}:{schluessel[1]}")
    if not isinstance(eintrag, dict):
        return None
    try:
        alter = time.time() - float(eintrag.get("zeit", 0))
    except (TypeError, ValueError):
        return None
    if alter < 0 or alter >= (GUELTIG if eintrag.get("ip") else FEHL_GUELTIG):
        return None
    return eintrag


def _gewinner(host: str, port: int, type_, proto, flags) -> str | None:
    """Reachable address for host:port, cached; None when nothing reachable (also cached, shorter)."""
    schluessel = (host, port)
    eintrag = _gemerkt(schluessel)
    if eintrag is not None:
        return eintrag.get("ip") or None
    if getattr(_lokal, "aktiv", False):
        return None
    _lokal.aktiv = True
    try:
        ips = _kandidaten(host, port, type_, proto, flags)
        sieger = _wettlauf(ips, host, port)
        if sieger is None:
            neu = [ip for ip in _doh(host) if ip not in ips]
            sieger = _wettlauf(neu[:HOECHSTENS], host, port)
        _merken(schluessel, {"ip": sieger or "", "zeit": time.time()})
        return sieger
    finally:
        _lokal.aktiv = False


def adresse(host: str, port: int = 443) -> str | None:
    """Reachable IP for host (for curl --resolve), or None."""
    try:
        return _gewinner(host, port, socket.SOCK_STREAM, 0, 0)
    except Exception:
        return None


def vergiss(host: str | None = None) -> None:
    """Drop cached results (all, or those of host)."""
    with _sperre:
        for k in [k for k in _cache if host is None or k[0] == host]:
            _cache.pop(k, None)
    try:
        daten = _datei_lesen()
        daten = {k: v for k, v in daten.items() if host is not None and not k.startswith(f"{host}:")}
        teil = f"{DATEI}.{os.getpid()}.teil"
        with open(teil, "w", encoding="utf-8") as f:
            json.dump(daten, f)
        os.replace(teil, DATEI)
    except Exception:
        pass


def _getaddrinfo(host, port, family=0, type=0, proto=0, flags=0):
    p = _port(port)
    if family not in (0, socket.AF_INET) or not host or not p or _ist_ip(host) or str(host).lower() == "localhost":
        return _original(host, port, family, type, proto, flags)
    try:
        ip = _gewinner(str(host), p, type, proto, flags)
        if ip and (family == 0 or ":" not in ip):
            return [_tupel(ip, p, type, proto)]
    except Exception:
        pass
    # Old behaviour as the last resort: IPv4 only.
    return _original(host, port, socket.AF_INET, type, proto, flags)


def einrichten() -> None:
    socket.getaddrinfo = _getaddrinfo
