# JARVIS Desktop Companion

An **optional** helper that lets the JARVIS Android app do a few *safe* things on your PC:

| Action | What it does |
|---|---|
| `status` | Reports PC name, OS, CPU count, load and free disk space |
| `notify` | Shows a desktop notification (Linux `notify-send`, macOS `osascript`, Windows message box) |
| `open_app` | Starts an application **you pre-approved on this PC** (see `allow-app`) |

There is no shell, no arbitrary command execution and no file access. If you do not run this program,
JARVIS cannot touch your PC.

## Requirements
Python 3.9+ and `pip install -r requirements.txt` (the `cryptography` package).

## Setup
```bash
cd desktop-companion
pip install -r requirements.txt

python jarvis_companion.py pair                      # prints a 43-character pairing secret
python jarvis_companion.py allow-app browser /usr/bin/firefox      # approve apps the phone may open
python jarvis_companion.py allow-app notepad C:\\Windows\\notepad.exe   # Windows example
python jarvis_companion.py list-apps
python jarvis_companion.py serve                     # listens on 0.0.0.0:8765 (use --host / --port to change)
```
Then on the phone: **JARVIS > Settings > PC Control**, enter the PC's LAN address (e.g. `192.168.1.20`),
the port, and the pairing secret, and tap **Pair & connect**. "Connected" is only shown after the PC
answers a real, authenticated status request.

The PC and phone must be on the same network, and your firewall must allow inbound TCP on the chosen
port. Their clocks must agree within 60 seconds (requests older than that are rejected as replays).

## Security model
* The pairing secret is a random 256-bit value created on the PC. It is typed into the phone once and
  is stored there only in Android's encrypted storage.
* Every request and reply is AES-256-GCM encrypted and authenticated with a key derived from the secret
  (HKDF-SHA256). Directions are bound (`C`/`S` in the authenticated data), so replies cannot be replayed
  as requests. Requests carry a timestamp and unique id; replays and stale requests are refused.
* A wrong secret gets **no reply at all**, and repeated failures from one address are locked out for 60 s.
* `open_app` can only start entries you added with `allow-app` (executed without a shell).
* On the phone, `pc_open_app` additionally needs the user to tap **Confirm** in a real dialog.

## Limits you should know about
* Traffic is encrypted, but the port is reachable by everyone on your LAN. Only run it on networks you trust.
* There is no forward secrecy: anyone who learns the secret can control the allowlisted actions until you
  run `pair --regenerate` or `revoke`.
* Pairing is by copying the secret between devices; there is no QR code or PC-side approval prompt.

## Revoking access
`python jarvis_companion.py revoke` deletes the secret on the PC (the phone stops working immediately).
On the phone use **Disconnect and forget this PC**.

## Tests
`python -m unittest -v test_companion` (13 tests; includes a cross-platform vector that the Android unit
test `PcCryptoTest` also checks, so the two sides cannot drift apart).
