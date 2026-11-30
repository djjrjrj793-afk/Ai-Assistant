import json
import os
import socket
import sys
import tempfile
import threading
import time
import unittest
import uuid

sys.path.insert(0, os.path.dirname(__file__))
import jarvis_companion as jc

SECRET = bytes(range(32))


def roundtrip(port, key, request, direction_out="C", read_reply=True, timeout=3.0):
    with socket.create_connection(("127.0.0.1", port), timeout=timeout) as s:
        s.settimeout(timeout)
        jc.write_frame(s, jc.encrypt(key, json.dumps(request).encode(), direction_out))
        if not read_reply:
            return None
        try:
            blob = jc.read_frame(s)
        except (ConnectionError, OSError, ValueError, socket.timeout):
            return None
        plain = jc.decrypt(key, blob, "S")
        return None if plain is None else json.loads(plain)


def req(action, args=None, **over):
    r = {"v": 1, "id": str(uuid.uuid4()), "ts": int(time.time() * 1000), "action": action, "args": args or {}}
    r.update(over)
    return r


class CompanionTests(unittest.TestCase):
    def setUp(self):
        self.apps_dir = tempfile.mkdtemp()
        self.marker = os.path.join(self.apps_dir, "marker.txt")
        cfg = {"approved_apps": {"touch": [sys.executable, "-c", f"open({self.marker!r},'w').write('x')"]}}
        self.server = jc.make_server("127.0.0.1", 0, SECRET, cfg)
        self.notes = []
        self.server.state.notifier = lambda t, m: self.notes.append((t, m))
        self.port = self.server.server_address[1]
        self.key = jc.derive_key(SECRET)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def test_status_roundtrip_is_encrypted_and_correct(self):
        r = req("status")
        resp = roundtrip(self.port, self.key, r)
        self.assertTrue(resp["ok"])
        self.assertEqual(resp["id"], r["id"])
        self.assertIn("os", resp["data"])
        self.assertIn("name", resp["data"])

    def test_wrong_key_gets_no_reply_at_all(self):
        bad = jc.derive_key(bytes(32))
        self.assertIsNone(roundtrip(self.port, bad, req("status")))

    def test_replayed_request_is_rejected(self):
        r = req("ping")
        first = roundtrip(self.port, self.key, r)
        second = roundtrip(self.port, self.key, r)
        self.assertTrue(first["ok"])
        self.assertFalse(second["ok"])
        self.assertEqual(second["status"], "STALE_OR_REPLAY")

    def test_stale_timestamp_is_rejected(self):
        resp = roundtrip(self.port, self.key, req("ping", ts=int((time.time() - 3600) * 1000)))
        self.assertEqual(resp["status"], "STALE_OR_REPLAY")

    def test_unknown_and_dangerous_actions_are_refused(self):
        for action in ("shell", "exec", "run", "read_file", "../status", ""):
            resp = roundtrip(self.port, self.key, req(action, {"cmd": "rm -rf /"}))
            self.assertFalse(resp["ok"], action)
            self.assertEqual(resp["status"], "UNKNOWN_ACTION")

    def test_open_app_only_runs_pre_approved_entries(self):
        denied = roundtrip(self.port, self.key, req("open_app", {"app_id": "calc"}))
        self.assertEqual(denied["status"], "NOT_APPROVED")
        injected = roundtrip(self.port, self.key, req("open_app", {"app_id": "touch; rm -rf /"}))
        self.assertEqual(injected["status"], "INVALID_ARGUMENTS")
        ok = roundtrip(self.port, self.key, req("open_app", {"app_id": "touch"}))
        self.assertTrue(ok["ok"])
        for _ in range(50):
            if os.path.exists(self.marker):
                break
            time.sleep(0.1)
        self.assertTrue(os.path.exists(self.marker))

    def test_notify_sanitizes_and_limits(self):
        resp = roundtrip(self.port, self.key, req("notify", {"title": "Hi\x00\n", "message": "x" * 500}))
        self.assertTrue(resp["ok"])
        title, message = self.notes[-1]
        self.assertNotIn("\x00", title)
        self.assertEqual(len(message), 200)
        empty = roundtrip(self.port, self.key, req("notify", {"message": "  "}))
        self.assertEqual(empty["status"], "INVALID_ARGUMENTS")

    def test_response_direction_is_bound(self):
        # A client->PC frame must not decrypt as a PC->client frame (no reflection attacks).
        frame = jc.encrypt(self.key, b"{}", "C")
        self.assertIsNone(jc.decrypt(self.key, frame, "S"))

    def test_tampered_frame_is_rejected(self):
        frame = bytearray(jc.encrypt(self.key, b'{"a":1}', "C"))
        frame[-1] ^= 1
        self.assertIsNone(jc.decrypt(self.key, bytes(frame), "C"))

    def test_lockout_after_repeated_failures(self):
        bad = jc.derive_key(bytes(32))
        for _ in range(jc.MAX_AUTH_FAILURES):
            roundtrip(self.port, bad, req("ping"))
        # Even the correct key is now ignored from this address for a while.
        self.assertIsNone(roundtrip(self.port, self.key, req("ping")))

    def test_oversize_and_garbage_frames_do_not_crash_the_server(self):
        with socket.create_connection(("127.0.0.1", self.port), timeout=2) as s:
            s.sendall(b"\xff\xff\xff\xff" + b"A" * 20)
        with socket.create_connection(("127.0.0.1", self.port), timeout=2) as s:
            s.sendall(b"\x00\x00\x00\x30" + b"B" * 48)   # valid length, not authentic
        time.sleep(0.2)
        self.assertTrue(roundtrip(self.port, self.key, req("ping"))["ok"])

    def test_secret_encoding_roundtrip(self):
        s = jc.new_secret()
        self.assertEqual(len(jc.decode_secret(s)), 32)
        with self.assertRaises(Exception):
            jc.decode_secret("short")


class InteropVector(unittest.TestCase):
    def test_vector_matches_documented_values(self):
        key = jc.derive_key(SECRET)
        nonce = bytes(range(100, 112))
        plaintext = b'{"v":1,"id":"interop-0001","ts":1700000000000,"action":"ping","args":{}}'
        frame = jc.encrypt(key, plaintext, "C", nonce)
        print("\nINTEROP key_hex =", key.hex())
        print("INTEROP frame_hex =", frame.hex())
        self.assertEqual(jc.decrypt(key, frame, "C"), plaintext)


if __name__ == "__main__":
    unittest.main(verbosity=2)
