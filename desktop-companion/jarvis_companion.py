#!/usr/bin/env python3
"""JARVIS Desktop Companion.

A small, optional program that lets the JARVIS Android app do a few SAFE things on this PC:
  * report basic status,
  * open applications that YOU pre-approved on this PC,
  * show a desktop notification.

Security model
  * Pairing: `pair` creates a random 256-bit secret that exists only on this PC and, once you type it
    into the phone, on the phone (stored encrypted there). Anyone without it can do nothing.
  * Every request/response is AES-256-GCM encrypted and authenticated with a key derived (HKDF-SHA256)
    from that secret. Requests carry a timestamp and a unique id; replays are rejected.
  * Only the fixed actions below exist. There is NO shell, no arbitrary command, no file access.
  * open_app can only launch entries you added yourself with `allow-app` on this PC.
  * Repeated failed attempts from one address are temporarily blocked.
Requires: Python 3.9+ and `pip install cryptography`.
"""
import argparse
import base64
import json
import os
import platform
import re
import shutil
import socket
import socketserver
import stat
import struct
import subprocess
import sys
import threading
import time

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

VERSION = 1
HKDF_INFO = b"jarvis-pc-v1 aes-256-gcm key"
MAX_FRAME = 64 * 1024
CLOCK_SKEW_SECONDS = 60
SOCKET_TIMEOUT = 5.0
MAX_AUTH_FAILURES = 5
LOCKOUT_SECONDS = 60
APP_ID_RE = re.compile(r"^[a-z0-9_-]{1,40}$")
CONFIG_DIR = os.path.join(os.path.expanduser("~"), ".jarvis-companion")
CONFIG_PATH = os.path.join(CONFIG_DIR, "config.json")


# ----------------------------------------------------------------------------- crypto / framing
def derive_key(secret: bytes) -> bytes:
    return HKDF(algorithm=hashes.SHA256(), length=32, salt=None, info=HKDF_INFO).derive(secret)


def _aad(direction: str) -> bytes:
    return b"jarvis-pc-v1|" + direction.encode()  # "C" = client->PC, "S" = PC->client


def encrypt(key: bytes, plaintext: bytes, direction: str, nonce: bytes = None) -> bytes:
    nonce = nonce or os.urandom(12)
    return nonce + AESGCM(key).encrypt(nonce, plaintext, _aad(direction))


def decrypt(key: bytes, blob: bytes, direction: str):
    """Returns plaintext bytes, or None if the blob is malformed / not authentic."""
    if len(blob) < 12 + 16:
        return None
    try:
        return AESGCM(key).decrypt(blob[:12], blob[12:], _aad(direction))
    except InvalidTag:
        return None


def read_exact(sock, n: int) -> bytes:
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise ConnectionError("closed")
        buf += chunk
    return buf


def read_frame(sock) -> bytes:
    (length,) = struct.unpack(">I", read_exact(sock, 4))
    if length < 28 or length > MAX_FRAME:
        raise ValueError("bad frame length")
    return read_exact(sock, length)


def write_frame(sock, blob: bytes) -> None:
    sock.sendall(struct.pack(">I", len(blob)) + blob)


# ----------------------------------------------------------------------------- config
def load_config() -> dict:
    try:
        with open(CONFIG_PATH, "r", encoding="utf-8") as f:
            cfg = json.load(f)
    except FileNotFoundError:
        cfg = {}
    cfg.setdefault("approved_apps", {})
    return cfg


def save_config(cfg: dict) -> None:
    os.makedirs(CONFIG_DIR, exist_ok=True)
    tmp = CONFIG_PATH + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(cfg, f, indent=2)
    try:
        os.chmod(tmp, stat.S_IRUSR | stat.S_IWUSR)
    except OSError:
        pass
    os.replace(tmp, CONFIG_PATH)


def new_secret() -> str:
    return base64.urlsafe_b64encode(os.urandom(32)).decode().rstrip("=")


def decode_secret(text: str) -> bytes:
    text = text.strip()
    raw = base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))
    if len(raw) != 32:
        raise ValueError("secret must be 32 bytes")
    return raw


# ----------------------------------------------------------------------------- actions
def _clean(text, limit: int) -> str:
    text = "".join(ch if ch >= " " and ch != "\x7f" else " " for ch in str(text))
    return text.strip()[:limit]


def action_status(args, state):
    try:
        load = os.getloadavg()[0]
    except (AttributeError, OSError):
        load = None
    usage = shutil.disk_usage(os.path.expanduser("~"))
    return {
        "name": socket.gethostname(),
        "os": f"{platform.system()} {platform.release()}",
        "cpu_count": os.cpu_count(),
        "load_1m": load,
        "disk_free_gb": round(usage.free / 1e9, 1),
        "disk_total_gb": round(usage.total / 1e9, 1),
        "companion_version": VERSION,
    }


def action_open_app(args, state):
    app_id = str(args.get("app_id", ""))
    if not APP_ID_RE.match(app_id):
        raise ActionError("INVALID_ARGUMENTS", "Invalid app id.")
    command = state["config"].get("approved_apps", {}).get(app_id)
    if not command or not isinstance(command, list) or not all(isinstance(c, str) for c in command):
        raise ActionError("NOT_APPROVED", f"'{app_id}' is not an approved app on this PC.")
    try:
        subprocess.Popen(command, shell=False, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
                         stderr=subprocess.DEVNULL, close_fds=True)
    except (OSError, ValueError) as exc:
        raise ActionError("FAILED", f"Could not start '{app_id}': {type(exc).__name__}")
    return {"started": app_id}


def action_notify(args, state):
    title = _clean(args.get("title", ""), 60) or "JARVIS"
    message = _clean(args.get("message", ""), 200)
    if not message:
        raise ActionError("INVALID_ARGUMENTS", "Empty message.")
    notifier = state.get("notifier") or show_notification
    notifier(title, message)
    return {"shown": True}


def show_notification(title: str, message: str) -> None:
    system = platform.system()
    if system == "Linux" and shutil.which("notify-send"):
        subprocess.run(["notify-send", "--", title, message], check=False, timeout=5)
    elif system == "Darwin":
        subprocess.run(["osascript", "-e", "on run argv", "-e",
                        "display notification (item 2 of argv) with title (item 1 of argv)",
                        "-e", "end run", title, message], check=False, timeout=5)
    elif system == "Windows":
        import ctypes
        threading.Thread(target=lambda: ctypes.windll.user32.MessageBoxW(0, message, title, 0x40),
                         daemon=True).start()
    else:
        raise ActionError("UNSUPPORTED", "No notification mechanism available on this system.")


ACTIONS = {"status": action_status, "open_app": action_open_app, "notify": action_notify,
           "ping": lambda args, state: {"pong": True}}


class ActionError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status
        self.message = message


# ----------------------------------------------------------------------------- request handling
class State:
    def __init__(self, config, now=time.time):
        self.config = config
        self.now = now
        self.seen = {}        # request id -> expiry
        self.failures = {}    # address -> [timestamps]
        self.lock = threading.Lock()
        self.notifier = None

    def locked_out(self, addr) -> bool:
        with self.lock:
            recent = [t for t in self.failures.get(addr, []) if self.now() - t < LOCKOUT_SECONDS]
            self.failures[addr] = recent
            return len(recent) >= MAX_AUTH_FAILURES

    def record_failure(self, addr):
        with self.lock:
            self.failures.setdefault(addr, []).append(self.now())

    def check_fresh(self, req_id, ts_ms) -> bool:
        now = self.now()
        with self.lock:
            self.seen = {k: v for k, v in self.seen.items() if v > now}
            if abs(now - ts_ms / 1000.0) > CLOCK_SKEW_SECONDS or req_id in self.seen:
                return False
            self.seen[req_id] = now + 2 * CLOCK_SKEW_SECONDS
            return True


def handle_plaintext(request: dict, state: State) -> dict:
    """Validates an authenticated request and runs one allowlisted action."""
    req_id = request.get("id")
    base = {"v": VERSION, "id": req_id}
    if request.get("v") != VERSION or not isinstance(req_id, str) or not 8 <= len(req_id) <= 64:
        return {**base, "ok": False, "status": "BAD_REQUEST", "message": "Malformed request."}
    ts = request.get("ts")
    if not isinstance(ts, (int, float)) or not state.check_fresh(req_id, ts):
        return {**base, "ok": False, "status": "STALE_OR_REPLAY",
                "message": "Request is too old, replayed, or the phone and PC clocks differ by over a minute."}
    handler = ACTIONS.get(request.get("action"))
    if handler is None:
        return {**base, "ok": False, "status": "UNKNOWN_ACTION", "message": "Action is not allowed."}
    args = request.get("args")
    if not isinstance(args, dict):
        args = {}
    try:
        data = handler(args, {"config": state.config, "notifier": state.notifier})
        return {**base, "ok": True, "status": "OK", "message": "Done.", "data": data}
    except ActionError as exc:
        return {**base, "ok": False, "status": exc.status, "message": exc.message}
    except Exception as exc:  # never leak internals
        return {**base, "ok": False, "status": "FAILED", "message": f"Action failed: {type(exc).__name__}"}


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        state: State = self.server.state
        key: bytes = self.server.key
        addr = self.client_address[0]
        self.request.settimeout(SOCKET_TIMEOUT)
        if state.locked_out(addr):
            return
        try:
            blob = read_frame(self.request)
        except (ConnectionError, ValueError, OSError, socket.timeout):
            return
        plain = decrypt(key, blob, "C")
        if plain is None:
            state.record_failure(addr)   # wrong secret / tampering: say nothing at all
            return
        try:
            request = json.loads(plain.decode("utf-8"))
            if not isinstance(request, dict):
                raise ValueError
        except ValueError:
            state.record_failure(addr)
            return
        response = handle_plaintext(request, state)
        try:
            write_frame(self.request, encrypt(key, json.dumps(response).encode("utf-8"), "S"))
        except OSError:
            pass


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, addr, key, state):
        super().__init__(addr, Handler)
        self.key = key
        self.state = state


def make_server(host, port, secret: bytes, config: dict) -> Server:
    return Server((host, port), derive_key(secret), State(config))


# ----------------------------------------------------------------------------- CLI
def cmd_pair(args):
    cfg = load_config()
    if args.regenerate or "secret" not in cfg:
        cfg["secret"] = new_secret()
        save_config(cfg)
    print("\nPairing secret (enter this in JARVIS > Settings > PC Control on your phone):\n")
    print("    " + cfg["secret"] + "\n")
    print("Keep it private. Run `python jarvis_companion.py serve`, then press Connect on the phone.")
    print("Use `pair --regenerate` or `revoke` to invalidate it at any time.")


def cmd_revoke(args):
    cfg = load_config()
    cfg.pop("secret", None)
    save_config(cfg)
    print("Pairing secret deleted. The phone can no longer control this PC.")


def cmd_allow_app(args):
    if not APP_ID_RE.match(args.app_id):
        sys.exit("App id must be 1-40 chars of a-z, 0-9, _ or -.")
    exe = shutil.which(args.executable) or args.executable
    if not os.path.isfile(exe):
        sys.exit(f"Executable not found: {args.executable}")
    cfg = load_config()
    cfg["approved_apps"][args.app_id] = [exe] + list(args.arguments)
    save_config(cfg)
    print(f"Approved '{args.app_id}' -> {cfg['approved_apps'][args.app_id]}")


def cmd_list_apps(args):
    for app_id, cmd in load_config()["approved_apps"].items():
        print(f"{app_id}: {cmd}")


def cmd_serve(args):
    cfg = load_config()
    if "secret" not in cfg:
        sys.exit("Not paired yet. Run: python jarvis_companion.py pair")
    server = make_server(args.host, args.port, decode_secret(cfg["secret"]), cfg)
    print(f"JARVIS companion listening on {args.host}:{args.port}  (Ctrl+C to stop)")
    print("Only use on a network you trust; traffic is encrypted but the port is reachable by the LAN.")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nStopped.")


def main(argv=None):
    p = argparse.ArgumentParser(description="JARVIS Desktop Companion")
    sub = p.add_subparsers(dest="cmd", required=True)
    sp = sub.add_parser("pair", help="create/show the pairing secret")
    sp.add_argument("--regenerate", action="store_true")
    sp.set_defaults(fn=cmd_pair)
    sub.add_parser("revoke", help="delete the pairing secret").set_defaults(fn=cmd_revoke)
    sp = sub.add_parser("allow-app", help="approve an application the phone may open")
    sp.add_argument("app_id")
    sp.add_argument("executable")
    sp.add_argument("arguments", nargs="*")
    sp.set_defaults(fn=cmd_allow_app)
    sub.add_parser("list-apps").set_defaults(fn=cmd_list_apps)
    sp = sub.add_parser("serve", help="start listening for the phone")
    sp.add_argument("--host", default="0.0.0.0")
    sp.add_argument("--port", type=int, default=8765)
    sp.set_defaults(fn=cmd_serve)
    args = p.parse_args(argv)
    args.fn(args)


if __name__ == "__main__":
    main()
