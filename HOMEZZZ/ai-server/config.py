"""Settings come from config.env (optional) and environment variables.

config.env uses simple KEY=value lines. Do not put comments after a value.
"""
import json
import os
import secrets
from pathlib import Path

BASE = Path(__file__).resolve().parent
DATA = BASE / "data"
DATA.mkdir(exist_ok=True)


def _load_env_file(path: Path) -> None:
    if not path.exists():
        return
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        os.environ.setdefault(key.strip(), value.strip().strip('"').strip("'"))


_load_env_file(BASE / "config.env")


def env(name: str, default: str = "") -> str:
    return os.environ.get(name, "").strip() or default


HOST = env("HOST", "0.0.0.0")
PORT = int(env("PORT", "8080"))
OLLAMA_URL = env("OLLAMA_URL", "http://127.0.0.1:11434").rstrip("/")
MODEL = env("MODEL", "qwen3:4b")
KEEP_ALIVE = env("KEEP_ALIVE", "30m")
HOMEZZZ_URL = env("HOMEZZZ_URL", "http://192.168.4.1").rstrip("/")
if not HOMEZZZ_URL.startswith("http"):
    HOMEZZZ_URL = "http://" + HOMEZZZ_URL


class JsonStore:
    """Tiny JSON file in ./data, written atomically."""

    def __init__(self, filename: str, default: dict):
        self.path = DATA / filename
        self.default = default

    def load(self) -> dict:
        try:
            return {**self.default, **json.loads(self.path.read_text(encoding="utf-8"))}
        except (OSError, ValueError):
            return dict(self.default)

    def update(self, **changes) -> dict:
        data = self.load()
        data.update(changes)
        tmp = self.path.with_suffix(".tmp")
        tmp.write_text(json.dumps(data, indent=2), encoding="utf-8")
        os.replace(tmp, self.path)
        return data


_auth_store = JsonStore("auth.json", {"secret": "", "pin": ""})


def load_auth() -> tuple[str, str]:
    """Return (cookie signing secret, access PIN). Both are created on first run."""
    data = _auth_store.load()
    changes = {}
    if not data["secret"]:
        changes["secret"] = secrets.token_hex(32)
    if not data["pin"]:
        changes["pin"] = f"{secrets.randbelow(10**6):06d}"
    if changes:
        data = _auth_store.update(**changes)
    return data["secret"], env("ACCESS_PIN", data["pin"])
