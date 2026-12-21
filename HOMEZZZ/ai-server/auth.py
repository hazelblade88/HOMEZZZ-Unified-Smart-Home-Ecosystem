"""PIN login: signed session cookie plus a lockout after repeated wrong PINs."""
from __future__ import annotations

import hashlib
import hmac
import time

COOKIE = "jh_session"
SESSION_SECONDS = 30 * 24 * 3600


def _sig(secret: str, exp: int) -> str:
    return hmac.new(secret.encode(), str(exp).encode(), hashlib.sha256).hexdigest()


def make_token(secret: str) -> str:
    exp = int(time.time()) + SESSION_SECONDS
    return f"{exp}.{_sig(secret, exp)}"


def check_token(secret: str, token: str | None) -> bool:
    try:
        exp_s, sig = (token or "").split(".", 1)
        exp = int(exp_s)
    except ValueError:
        return False
    return exp > time.time() and hmac.compare_digest(sig, _sig(secret, exp))


class Limiter:
    """After `free` wrong PINs from one address, lock it out for longer each time."""

    def __init__(self, free: int = 5):
        self.free = free
        self.fails: dict[str, tuple[int, float]] = {}

    def wait(self, ip: str) -> int:
        _, until = self.fails.get(ip, (0, 0.0))
        return max(0, int(until - time.time()) + 1) if until > time.time() else 0

    def fail(self, ip: str) -> None:
        count, _ = self.fails.get(ip, (0, 0.0))
        count += 1
        until = time.time() + min(600, 15 * 2 ** (count - self.free)) if count >= self.free else 0.0
        self.fails[ip] = (count, until)

    def ok(self, ip: str) -> None:
        self.fails.pop(ip, None)
