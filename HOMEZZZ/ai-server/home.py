"""Client for the HOMEZZZ ESP8266 relay controller (plain HTTP GET API)."""
from __future__ import annotations

import asyncio
import datetime as dt
import difflib
import re
import time

import httpx

STOP = {"the", "a", "an", "my", "our", "please"}
REF_WORDS = {"relay", "switch", "channel", "socket", "plug", "port", "number", "no", "appliance", "output"}
ALL_WORDS = {"all", "every", "everything", "both"}


class HomeError(Exception):
    """Something went wrong talking to the controller."""


class NoMatch(HomeError):
    """The appliance name was missing, unknown or ambiguous."""


def _stem(token: str) -> str:
    return token[:-1] if len(token) > 3 and token.endswith("s") else token


def _tokens(text: str) -> list[str]:
    return [_stem(t) for t in re.findall(r"[a-z0-9]+", text.lower()) if t not in STOP]


def pick_relays(query: str, relays: list[dict]) -> tuple[list[dict], bool]:
    """Map free text ("the fan", "all lights", "relay 3") to relays.

    Returns (relays, covers_everything). Raises NoMatch when unclear.
    """
    names = ", ".join(r["name"] for r in relays)
    q = _tokens(query or "")
    if not q:
        raise NoMatch(f"Which appliance? Available: {names}")

    if q[0] in ALL_WORDS:
        rest = [t for t in q[1:] if t != "thing"]
        if q[0] == "everything" or not rest:
            return list(relays), True
        group = [r for r in relays if set(rest) & set(_tokens(r["name"]))]
        if group:
            return group, len(group) == len(relays)
        raise NoMatch(f"No appliance matches '{query}'. Available: {names}")

    digits = [t for t in q if t.isdigit()]
    others = [t for t in q if not t.isdigit()]
    if len(digits) == 1 and all(t in REF_WORDS for t in others):
        n = int(digits[0])
        if 1 <= n <= len(relays):
            return [relays[n - 1]], False

    qset = set(q)
    scored = []
    for r in relays:
        t = _tokens(r["name"])
        tset = set(t)
        if q == t:
            s = 1.0
        elif tset and qset <= tset:
            s = 0.9
        elif tset and tset <= qset:
            s = 0.85
        elif qset & tset:
            s = 0.5 + 0.3 * len(qset & tset) / len(qset | tset)
        else:
            s = difflib.SequenceMatcher(None, " ".join(q), " ".join(t)).ratio() * 0.7
        scored.append((s, r))
    scored.sort(key=lambda x: -x[0])
    best = scored[0][0]
    if best < 0.5:
        raise NoMatch(f"I couldn't find '{query}'. Available: {names}")
    ties = [r for s, r in scored if s >= best - 0.02]
    if len(ties) > 1 and best < 1.0:
        raise NoMatch(
            f"'{query}' could mean {', '.join(r['name'] for r in ties)}. Which one (or say 'all ...')?"
        )
    return [scored[0][1]], False


class Home:
    def __init__(self, base_url: str):
        self.base = base_url.rstrip("/")
        self._lock = asyncio.Lock()  # the ESP8266 web server handles one request at a time
        self._http = httpx.AsyncClient(timeout=httpx.Timeout(4.0, connect=2.5))
        self._cache: dict | None = None
        self._cache_at = 0.0
        self._last_sync = 0.0

    async def aclose(self) -> None:
        await self._http.aclose()

    # ---------------------------------------------------------------- low level
    async def _call(self, path: str, **params) -> dict:
        async with self._lock:
            response = None
            for attempt in range(2):
                try:
                    response = await self._http.get(self.base + path, params=params)
                    break
                except httpx.HTTPError:
                    await asyncio.sleep(0.3)
            if response is None:
                raise HomeError(
                    f"I can't reach the HOMEZZZ controller at {self.base}. "
                    "This PC must be on the same network as it (see README: Connecting to HOMEZZZ)."
                )
            if response.status_code != 200:
                try:
                    message = response.json().get("error")
                except ValueError:
                    message = None
                raise HomeError(message or f"The controller answered with error {response.status_code}.")
            try:
                state = self._normalize(response.json())
            except (ValueError, KeyError, TypeError):
                raise HomeError("The controller sent a reply I couldn't read.") from None
            self._cache, self._cache_at = state, time.monotonic()
            return state

    @staticmethod
    def _normalize(raw: dict) -> dict:
        clock = raw.get("clock", {})
        return {
            "relays": [
                {
                    "id": int(r["id"]),
                    "name": str(r["name"]),
                    "on": bool(r["on"]),
                    "left": int(r.get("left", 0)),
                    "to": bool(r.get("to", False)),
                }
                for r in raw["relays"]
            ],
            "clock_set": bool(clock.get("set")),
            "sod": int(clock.get("sod", 0)),
            "dow": int(clock.get("dow", 0)),
            "schedules": len(raw.get("schedules", [])),
            "schedule_list": [
                {"slot": int(s["slot"]), "relay": int(s["relay"]), "h": int(s["h"]), "m": int(s["m"]),
                 "on": bool(s["on"]), "days": int(s.get("days", 127)), "en": bool(s.get("en", True))}
                for s in raw.get("schedules", [])
            ],
        }

    async def _maybe_sync_clock(self, state: dict) -> None:
        """The ESP8266 has no RTC, so schedules need the time pushed to it."""
        now = dt.datetime.now()
        local_sod = now.hour * 3600 + now.minute * 60 + now.second
        dow = (now.weekday() + 1) % 7  # firmware: 0 = Sunday
        drift = abs(state["sod"] - local_sod)
        drift = min(drift, 86400 - drift)
        if state["clock_set"] and drift <= 5 and state["dow"] == dow:
            return
        if time.monotonic() - self._last_sync < 20:
            return
        self._last_sync = time.monotonic()
        try:
            await self._call("/api/time", h=now.hour, m=now.minute, s=now.second, dow=dow)
        except HomeError:
            pass

    # ---------------------------------------------------------------- public
    async def state(self, max_age: float = 2.0) -> dict:
        if self._cache is not None and time.monotonic() - self._cache_at < max_age:
            return self._cache
        state = await self._call("/api/state")
        await self._maybe_sync_clock(state)
        return self._cache or state

    async def set_relays(self, relays: list[dict], on: bool, everything: bool = False) -> dict:
        if everything:
            return await self._call("/api/master", state=int(on))
        state = self._cache or {}
        for r in relays:
            state = await self._call("/api/relay", id=r["id"], state=int(on))
        return state

    async def timer(self, relay_id: int, minutes: float, mode: str) -> dict:
        modes = {  # mode -> (to, apply); see /api/timer in the firmware
            "on_for": (0, 1),
            "off_for": (1, 1),
            "off_in": (0, 0),
            "on_in": (1, 0),
            "cancel": (0, 0),
        }
        if mode not in modes:
            raise HomeError(f"Unknown timer mode '{mode}'.")
        seconds = 0 if mode == "cancel" else int(round(minutes * 60))
        if mode != "cancel" and seconds < 1:
            raise HomeError("How many minutes should the timer run?")
        if seconds > 86400:
            raise HomeError("Timers can be at most 24 hours.")
        to, apply = modes[mode]
        return await self._call("/api/timer", id=relay_id, sec=seconds, to=to, apply=apply)

    async def add_schedule(self, relay_id: int, hour: int, minute: int, on: bool, days: int = 127) -> dict:
        """Daily/weekly schedule kept by the controller itself, so it keeps working with the PC off. relay_id 6 = all."""
        if not (0 <= hour <= 23 and 0 <= minute <= 59):
            raise HomeError("The time must be between 00:00 and 23:59.")
        return await self._call("/api/schedule", relay=relay_id, h=hour, m=minute, on=int(on), days=days & 127 or 127, en=1)

    async def delete_schedule(self, slot: int) -> dict:
        return await self._call("/api/schedule/delete", slot=slot)

    @staticmethod
    def brief(state: dict) -> list[str]:
        return [f"{r['name']}: {'ON' if r['on'] else 'off'}" for r in state["relays"]]
