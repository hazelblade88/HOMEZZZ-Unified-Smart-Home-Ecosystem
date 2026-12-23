"""LG webOS TV control over the local network.

This is the same local interface the LG remote apps use. It does not go through
the LG ThinQ cloud: ThinQ's developer API does not cover TVs.
"""
from __future__ import annotations

import asyncio
import logging
import difflib
import re
import socket
import subprocess
import time
from typing import Optional

import config

try:
    from aiowebostv import WebOsClient
except ImportError:  # reported to the user when they try to use the TV
    WebOsClient = None

try:
    from wakeonlan import send_magic_packet
except ImportError:
    send_magic_packet = None

log = logging.getLogger("jarvis.tv")


class TvError(Exception):
    """A problem the user can understand and act on."""


BUTTONS = {
    "home": "HOME", "back": "BACK", "up": "UP", "down": "DOWN", "left": "LEFT", "right": "RIGHT",
    "ok": "ENTER", "enter": "ENTER", "select": "ENTER", "exit": "EXIT", "menu": "MENU", "info": "INFO",
    "guide": "GUIDE", "red": "RED", "green": "GREEN", "yellow": "YELLOW", "blue": "BLUE",
}
SIMPLE_CALLS = {
    "play": "play", "pause": "pause", "stop": "stop", "rewind": "rewind", "fast_forward": "fast_forward",
    "channel_up": "channel_up", "channel_down": "channel_down",
}
ACTION_ALIASES = {
    "on": "power_on", "turn_on": "power_on", "wake": "power_on", "off": "power_off", "turn_off": "power_off",
    "shutdown": "power_off", "volume_plus": "volume_up", "louder": "volume_up", "volume_minus": "volume_down",
    "quieter": "volume_down", "vol_up": "volume_up", "vol_down": "volume_down", "volume": "set_volume",
    "next_channel": "channel_up", "previous_channel": "channel_down", "forward": "fast_forward",
    "launch": "launch_app", "open_app": "launch_app", "input": "set_input", "message": "show_message",
    "toast": "show_message", "select": "ok",
}
# Fallbacks when the TV's own app list doesn't match the name.
APP_IDS = {
    "netflix": "netflix", "youtube": "youtube.leanback.v4", "primevideo": "amazon", "prime": "amazon",
    "amazon": "amazon", "spotify": "spotify-beehive", "browser": "com.webos.app.browser",
    "webbrowser": "com.webos.app.browser", "settings": "com.palm.app.settings", "livetv": "com.webos.app.livetv",
}


def _simple(text: str) -> str:
    return re.sub(r"[^a-z0-9]", "", str(text).lower())


def _norm_mac(text: str) -> Optional[str]:
    digits = re.sub(r"[^0-9a-fA-F]", "", str(text))
    if len(digits) != 12:
        return None
    return ":".join(digits[i:i + 2] for i in range(0, 12, 2)).upper()


def _int(value, default, lo, hi):
    match = re.search(r"-?\d+", str(value)) if value is not None else None
    if not match:
        if default is None:
            raise TvError("Which level, from 0 to 100?")
        return default
    return max(lo, min(hi, int(match.group())))


def _is_connected(client) -> bool:
    check = getattr(client, "is_connected", None)
    try:
        return bool(check()) if callable(check) else bool(check)
    except Exception:
        return False


def _arp_lookup(host: str) -> Optional[str]:
    """Find the TV's MAC address from this PC's neighbour table (needed for Wake-on-LAN)."""
    flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
    for cmd in (["arp", "-a", host], ["ip", "neigh", "show", host], ["arp", "-n", host]):
        try:
            out = subprocess.run(cmd, capture_output=True, text=True, timeout=4, creationflags=flags).stdout
        except (OSError, subprocess.SubprocessError):
            continue
        for found in re.findall(r"(?:[0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}", out):
            mac = _norm_mac(found)
            if mac and mac not in ("FF:FF:FF:FF:FF:FF", "00:00:00:00:00:00"):
                return mac
    return None


def _best(query: str, items: list[tuple[str, str]]) -> Optional[tuple[str, str]]:
    """Pick the (id, title) that best matches what the user said."""
    q = _simple(query)
    if not q:
        return None
    for ident, title in items:
        if _simple(title) == q or _simple(ident) == q:
            return ident, title
    contains = [(i, t) for i, t in items if q in _simple(t) or q in _simple(i) or (_simple(t) and _simple(t) in q)]
    if contains:
        return min(contains, key=lambda it: len(it[1]))
    scored = [(difflib.SequenceMatcher(None, q, _simple(t)).ratio(), i, t) for i, t in items]
    scored.sort(reverse=True)
    if scored and scored[0][0] >= 0.7:
        return scored[0][1], scored[0][2]
    return None


def discover(timeout: float = 3.0) -> list[dict]:
    """Look for LG webOS TVs on the local network (SSDP). Blocking; run in a thread."""
    request = "\r\n".join([
        "M-SEARCH * HTTP/1.1", "HOST: 239.255.255.250:1900", 'MAN: "ssdp:discover"', "MX: 2",
        "ST: urn:lge-com:service:webos-second-screen:1", "", "",
    ]).encode()
    found: dict[str, dict] = {}
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
    try:
        sock.settimeout(0.5)
        sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 2)
        for _ in range(2):
            sock.sendto(request, ("239.255.255.250", 1900))
        end = time.time() + timeout
        while time.time() < end:
            try:
                data, addr = sock.recvfrom(65507)
            except socket.timeout:
                continue
            except OSError:
                break
            text = data.decode("utf-8", "replace")
            server = re.search(r"^SERVER:\s*(.+)$", text, re.I | re.M)
            found[addr[0]] = {"host": addr[0], "info": server.group(1).strip() if server else "LG webOS TV"}
    except OSError:
        pass
    finally:
        sock.close()
    return list(found.values())


class LgTv:
    def __init__(self):
        self.store = config.JsonStore("tv.json", {"host": "", "client_key": "", "macs": []})
        self._client = None
        self._lock = asyncio.Lock()

    # ------------------------------------------------------------ setup
    async def set_host(self, host: str, mac: Optional[str] = None) -> None:
        host = (host or "").strip()
        if host and not re.fullmatch(r"[A-Za-z0-9._-]{1,253}", host):
            raise TvError("That doesn't look like an IP address (for example 192.168.1.50).")
        old = self.store.load()
        changes: dict = {"host": host}
        if host != old["host"]:
            changes.update(client_key="", macs=[])  # a different TV needs new pairing
        if mac:
            normal = _norm_mac(mac)
            if not normal:
                raise TvError("The MAC address should look like AA:BB:CC:DD:EE:FF.")
            changes["macs"] = [normal]
        async with self._lock:
            await self._drop()
        self.store.update(**changes)

    async def pair(self) -> str:
        """Connect and, on first use, wait for the user to accept the prompt on the TV."""
        async with self._lock:
            await self._drop()
            await self._ready(pairing=True)
        return "The TV is connected."

    async def close(self) -> None:
        async with self._lock:
            await self._drop()

    async def _drop(self) -> None:
        client, self._client = self._client, None
        if client is not None:
            try:
                await asyncio.wait_for(client.disconnect(), 3)
            except Exception:
                pass

    # ------------------------------------------------------------ connection
    async def _ready(self, pairing: bool = False):
        """Return a connected client. The caller must hold the lock."""
        if WebOsClient is None:
            raise TvError("The 'aiowebostv' package is missing. Run: pip install aiowebostv")
        data = self.store.load()
        if not data["host"]:
            raise TvError("The TV isn't set up yet. Open the TV tab and enter its IP address.")
        if self._client is not None and _is_connected(self._client):
            return self._client
        await self._drop()
        first_time = pairing or not data["client_key"]
        client = WebOsClient(data["host"], client_key=data["client_key"] or None)
        try:
            await asyncio.wait_for(client.connect(), 70 if first_time else 6)
        except asyncio.TimeoutError:
            if first_time:
                raise TvError("The TV didn't answer the pairing request. Watch the TV screen, choose Yes or Accept, then try again.") from None
            raise TvError(f"I can't reach the TV at {data['host']}. It may be off, or its IP address changed.") from None
        except Exception as error:
            name = type(error).__name__.lower()
            if "pair" in name or "register" in name:
                raise TvError("Pairing was declined. When the TV asks, choose Yes or Accept, then try again.") from error
            raise TvError(f"I can't reach the TV at {data['host']}. It may be off, or its IP address changed.") from error
        self._client = client
        updates: dict = {}
        key = getattr(client, "client_key", None)
        if key and key != data["client_key"]:
            updates["client_key"] = key
        macs = await self._learn_macs(client, data)
        if macs != data["macs"]:
            updates["macs"] = macs
        if updates:
            self.store.update(**updates)
        return client

    async def _learn_macs(self, client, data: dict) -> list[str]:
        macs = list(data["macs"])
        reported = getattr(client, "mac_addresses", None)
        found = list(reported.values()) if isinstance(reported, dict) else []
        if not found:
            guess = await asyncio.to_thread(_arp_lookup, data["host"])
            found = [guess] if guess else []
        for item in found:
            normal = _norm_mac(item)
            if normal and normal not in macs:
                macs.append(normal)
        return macs

    async def keepalive(self) -> None:
        """Reconnect in the background so the TV tab shows the right state."""
        while True:
            await asyncio.sleep(20)
            data = self.store.load()
            if not data["host"] or not data["client_key"]:
                continue
            if self._client is not None and _is_connected(self._client):
                continue
            try:
                async with self._lock:
                    await self._ready()
            except TvError:
                pass
            except Exception:
                pass

    # ------------------------------------------------------------ status
    async def status(self) -> dict:
        data = self.store.load()
        out = {
            "configured": bool(data["host"]), "host": data["host"], "paired": bool(data["client_key"]),
            "has_mac": bool(data["macs"]), "connected": False,
        }
        client = self._client
        if client is not None and _is_connected(client):
            out["connected"] = True
            state = getattr(client, "tv_state", None)
            if state is not None:
                out.update(on=bool(getattr(state, "is_on", True)), volume=getattr(state, "volume", None),
                           muted=getattr(state, "muted", None), app=getattr(state, "current_app_id", None))
            else:
                try:
                    out["volume"] = await asyncio.wait_for(client.get_volume(), 2)
                except Exception:
                    pass
        return out

    # ------------------------------------------------------------ commands
    async def run(self, action: str, value=None) -> str:
        action = re.sub(r"[\s-]+", "_", str(action).strip().lower())
        action = ACTION_ALIASES.get(action, action)
        async with self._lock:
            if action == "power_on":
                return await self._power_on()
            client = await self._ready()
            try:
                return await self._dispatch(client, action, value)
            except TvError:
                raise
            except Exception as error:
                log.warning("TV action %s failed: %r", action, error)
                raise TvError(f"The TV didn't accept that ({type(error).__name__}: {error}).") from error

    async def _power_on(self) -> str:
        client = self._client
        if client is not None and _is_connected(client):
            state = getattr(client, "tv_state", None)
            if state is None or getattr(state, "is_on", True):
                return "The TV is already on."
        if send_magic_packet is None:
            raise TvError("The 'wakeonlan' package is missing. Run: pip install wakeonlan")
        macs = self.store.load()["macs"]
        if not macs:
            raise TvError(
                "I don't know the TV's MAC address yet. Turn the TV on once and open the TV tab so I can learn it, "
                "or type it in Settings."
            )
        for mac in macs:
            send_magic_packet(mac)
        return ("Wake signal sent. The TV needs 10 to 20 seconds to start. "
                "If nothing happens, turn on 'Mobile TV On' or 'Turn on via Wi-Fi' in the TV's settings.")

    async def _dispatch(self, c, action: str, value) -> str:
        if action == "power_off":
            await c.power_off()
            await self._drop()
            return "Turning the TV off."
        if action in ("volume_up", "volume_down"):
            step = _int(value, 5, 1, 30)
            sign = 1 if action == "volume_up" else -1
            current = await c.get_volume()
            if current is None:
                for _ in range(step):
                    await (c.volume_up() if sign > 0 else c.volume_down())
                return "Volume changed."
            level = max(0, min(100, current + sign * step))
            await c.set_volume(level)
            return f"Volume {level}."
        if action == "set_volume":
            level = _int(value, None, 0, 100)
            await c.set_volume(level)
            return f"Volume set to {level}."
        if action in ("mute", "unmute"):
            await c.set_mute(action == "mute")
            return "Muted." if action == "mute" else "Unmuted."
        if action == "toggle_mute":
            muted = await c.get_muted()
            await c.set_mute(not muted)
            return "Unmuted." if muted else "Muted."
        if action in SIMPLE_CALLS:
            await getattr(c, SIMPLE_CALLS[action])()
            return f"Sent {action.replace('_', ' ')}."
        if action in BUTTONS:
            await self._press(c, BUTTONS[action])
            return f"Pressed {action}."
        if action == "launch_app":
            return await self._launch(c, str(value or ""))
        if action == "set_input":
            return await self._set_input(c, str(value or ""))
        if action == "show_message":
            text = str(value or "").strip()
            if not text:
                raise TvError("What should the message say?")
            await c.send_message(text[:120])
            return "Message shown on the TV."
        raise TvError(f"I don't know the TV action '{action}'.")

    async def _press(self, c, name: str) -> None:
        """Remote-control keys travel over a separate 'input' socket. Open it if needed, and retry once on a fresh connection."""
        for attempt in (1, 2):
            try:
                if getattr(c, "input_connection", True) is None and hasattr(c, "connect_input"):
                    await c.connect_input()
                await c.button(name)
                return
            except Exception as error:
                log.warning("TV key %s failed (attempt %d): %r", name, attempt, error)
                if attempt == 2:
                    raise
                await self._drop()
                c = await self._ready()

    async def _app_items(self, c) -> list[tuple[str, str]]:
        try:
            raw = await c.get_apps()
        except Exception:
            raw = None
        if isinstance(raw, dict):
            raw = list(raw.values())
        return [(a["id"], a.get("title") or a["id"]) for a in (raw or []) if isinstance(a, dict) and a.get("id")]

    async def _launch(self, c, name: str) -> str:
        if not name.strip():
            raise TvError("Which app should I open?")
        items = await self._app_items(c)
        hit = _best(name, items)
        if hit is None and _simple(name) in APP_IDS:
            hit = (APP_IDS[_simple(name)], name.strip())
        if hit is None:
            sample = ", ".join(t for _, t in items[:12])
            raise TvError(f"I couldn't find an app called '{name}' on the TV." + (f" Some I can see: {sample}." if sample else ""))
        await c.launch_app(hit[0])
        return f"Opening {hit[1]}."

    async def _input_items(self, c) -> list[tuple[str, str]]:
        try:
            raw = await c.get_inputs()
        except Exception:
            raw = None
        if isinstance(raw, dict):
            raw = list(raw.values())
        return [(i["id"], i.get("label") or i["id"]) for i in (raw or []) if isinstance(i, dict) and i.get("id")]

    async def _set_input(self, c, name: str) -> str:
        if not name.strip():
            raise TvError("Which input? For example HDMI 2.")
        items = await self._input_items(c)
        hit = _best(name, items)
        if hit is None:
            number = re.search(r"hdmi\s*_?\s*(\d)", name, re.I)
            if number:
                hit = (f"HDMI_{number.group(1)}", f"HDMI {number.group(1)}")
        if hit is None:
            raise TvError(f"I couldn't find an input called '{name}'.")
        await c.set_input(hit[0])
        return f"Switched to {hit[1]}."

    # ------------------------------------------------------------ lists for the UI
    async def apps(self) -> list[dict]:
        async with self._lock:
            client = await self._ready()
            return [{"id": i, "title": t} for i, t in await self._app_items(client)]

    async def inputs(self) -> list[dict]:
        async with self._lock:
            client = await self._ready()
            return [{"id": i, "title": t} for i, t in await self._input_items(client)]
