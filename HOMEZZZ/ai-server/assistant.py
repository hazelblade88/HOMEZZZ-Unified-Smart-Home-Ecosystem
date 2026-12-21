"""The assistant's brain: Ollama with tool calling, plus an instant path for simple commands.

The model can only call the tools listed here. It cannot run shell commands or
touch files, so a wrong guess from a small model can at worst flip a switch.
"""
from __future__ import annotations

import datetime as dt
import json
import logging
import re
from typing import AsyncIterator, Optional

import httpx

import config
from home import Home, HomeError, pick_relays
from tv import LgTv, TvError

log = logging.getLogger("assistant")

TV_ACTIONS = [
    "power_on", "power_off", "volume_up", "volume_down", "set_volume", "mute", "unmute", "play", "pause",
    "stop", "channel_up", "channel_down", "home", "back", "up", "down", "left", "right", "ok", "exit",
    "menu", "info", "launch_app", "set_input", "show_message",
]

TOOLS = [
    {"type": "function", "function": {
        "name": "set_appliance",
        "description": "Switch a home appliance on or off. Use name 'all' for every appliance.",
        "parameters": {"type": "object", "properties": {
            "name": {"type": "string", "description": "Appliance name as listed, or 'all'"},
            "state": {"type": "string", "enum": ["on", "off"]}},
            "required": ["name", "state"]}}},
    {"type": "function", "function": {
        "name": "appliance_timer",
        "description": ("Timer for an appliance. on_for: turn on now and off after N minutes. "
                        "off_for: turn off now and on after N minutes. off_in: turn off after N minutes. "
                        "on_in: turn on after N minutes. cancel: remove the timer."),
        "parameters": {"type": "object", "properties": {
            "name": {"type": "string", "description": "Appliance name as listed"},
            "mode": {"type": "string", "enum": ["on_for", "off_for", "off_in", "on_in", "cancel"]},
            "minutes": {"type": "number", "description": "Minutes, up to 1440"}},
            "required": ["name", "mode"]}}},
    {"type": "function", "function": {
        "name": "appliance_schedule",
        "description": ("Set, list or delete a clock-time schedule stored on the controller, e.g. 'light on at 18:30 every day'. "
                        "It keeps running with the PC and phone off. Use 24-hour time HH:MM. "
                        "Use 'timer' tool for 'in 10 minutes' style requests instead."),
        "parameters": {"type": "object", "properties": {
            "action": {"type": "string", "enum": ["add", "list", "delete"]},
            "name": {"type": "string", "description": "Appliance name as listed, or 'all'"},
            "state": {"type": "string", "enum": ["on", "off"]},
            "time": {"type": "string", "description": "24-hour time, e.g. 18:30"},
            "days": {"type": "string", "description": "daily, weekdays, weekends, or names like mon,wed,fri. Default daily"},
            "slot": {"type": "integer", "description": "Schedule number to delete, from list"}},
            "required": ["action"]}}},
    {"type": "function", "function": {
        "name": "home_status",
        "description": "Get which appliances are on or off.",
        "parameters": {"type": "object", "properties": {}}}},
    {"type": "function", "function": {
        "name": "tv_control",
        "description": "Control the LG TV.",
        "parameters": {"type": "object", "properties": {
            "action": {"type": "string", "enum": TV_ACTIONS},
            "value": {"type": "string", "description": (
                "set_volume: level 0-100. volume_up/volume_down: optional step. launch_app: app name such as "
                "Netflix or YouTube. set_input: for example HDMI 2. show_message: the text.")}},
            "required": ["action"]}}},
    {"type": "function", "function": {
        "name": "tv_status",
        "description": "Get whether the TV is on, its volume and the current app.",
        "parameters": {"type": "object", "properties": {}}}},
]

SYSTEM = """You are Jarvis, a friendly home assistant running locally on the user's PC. You control home appliances and the user's LG TV with tools.

Rules:
- To change anything you MUST call a tool. Never say something was done unless the tool result says ok.
- Use appliance names exactly as listed below. If the request is unclear, ask one short question.
- After a tool result, answer in one short sentence. No lists and no markdown.
- For 'at 7 pm' or 'every day' requests use appliance_schedule with 24-hour time (it is stored on the controller). For 'in 10 minutes' use appliance_timer.
- For normal chat or questions, answer briefly and do not call tools.

Now: {now}
Appliances: {appliances}
LG TV: {tv}"""


class OllamaError(Exception):
    def __init__(self, status: int, body: str):
        super().__init__(body)
        self.status = status
        self.body = body


def _truthy(value) -> bool:
    text = str(value).strip().lower()
    if text in ("on", "true", "1", "yes", "enable", "enabled"):
        return True
    if text in ("off", "false", "0", "no", "disable", "disabled"):
        return False
    raise HomeError("The state must be on or off.")


def _number(value) -> float:
    try:
        return float(str(value).strip())
    except ValueError:
        return 0.0


def _args(raw) -> dict:
    if isinstance(raw, str):
        try:
            raw = json.loads(raw)
        except ValueError:
            return {}
    return raw if isinstance(raw, dict) else {}


class Runner:
    """Executes tool calls against the real devices."""

    def __init__(self, home: Home, tv: LgTv):
        self.home, self.tv = home, tv

    async def run(self, name: str, args: dict) -> dict:
        try:
            if name == "home_status":
                state = await self.home.state(max_age=0)
                return {"ok": True, "message": ", ".join(Home.brief(state))}
            if name == "set_appliance":
                relays = (await self.home.state())["relays"]
                chosen, everything = pick_relays(args.get("name", ""), relays)
                on = _truthy(args.get("state"))
                await self.home.set_relays(chosen, on, everything)
                who = "Everything" if everything else ", ".join(r["name"] for r in chosen)
                return {"ok": True, "message": f"{who} turned {'on' if on else 'off'}."}
            if name == "appliance_timer":
                return await self._timer(args)
            if name == "appliance_schedule":
                return await self._schedule(args)
            if name == "tv_control":
                message = await self.tv.run(args.get("action", ""), args.get("value"))
                return {"ok": True, "message": message}
            if name == "tv_status":
                return {"ok": True, "message": str(await self.tv.status())}
            return {"ok": False, "error": f"Unknown tool '{name}'."}
        except HomeError as error:
            return {"ok": False, "error": str(error), "kind": "match" if type(error).__name__ == "NoMatch" else "home"}
        except TvError as error:
            return {"ok": False, "error": str(error), "kind": "tv"}
        except Exception as error:  # keep the chat alive whatever happens
            log.exception("tool %s failed", name)
            return {"ok": False, "error": f"Something went wrong: {error}", "kind": "other"}

    async def _timer(self, args: dict) -> dict:
        relays = (await self.home.state())["relays"]
        chosen, _ = pick_relays(args.get("name", ""), relays)
        mode = str(args.get("mode", "")).strip().lower()
        minutes = _number(args.get("minutes"))
        for relay in chosen:
            await self.home.timer(relay["id"], minutes, mode)
        who = ", ".join(r["name"] for r in chosen)
        text = {
            "on_for": f"{who} is on and will turn off in {minutes:g} min.",
            "off_for": f"{who} is off and will turn on in {minutes:g} min.",
            "off_in": f"{who} will turn off in {minutes:g} min.",
            "on_in": f"{who} will turn on in {minutes:g} min.",
            "cancel": f"Timer cancelled for {who}.",
        }[mode]
        return {"ok": True, "message": text}


    async def _schedule(self, args: dict) -> dict:
        action = str(args.get("action", "")).strip().lower()
        state = await self.home.state(max_age=0)
        relays = state["relays"]
        names = {r["id"]: r["name"] for r in relays}

        def describe(s: dict) -> str:
            who = "All appliances" if s["relay"] >= 6 else names.get(s["relay"], f"Appliance {s['relay'] + 1}")
            return f"#{s['slot']}: {who} {'on' if s['on'] else 'off'} at {s['h']:02d}:{s['m']:02d} {days_text(s['days'])}"

        if action == "list":
            items = state.get("schedule_list", [])
            return {"ok": True, "message": "; ".join(describe(s) for s in items) if items else "No schedules set."}
        if action == "delete":
            if args.get("slot") is None:
                raise HomeError("Which schedule number should I delete? Ask me to list them first.")
            await self.home.delete_schedule(int(_number(args.get("slot"))))
            return {"ok": True, "message": f"Schedule #{int(_number(args.get('slot')))} deleted."}
        if action != "add":
            return {"ok": False, "error": "Schedule action must be add, list or delete."}
        match = re.fullmatch(r"\s*(\d{1,2})[:.](\d{2})\s*", str(args.get("time", "")))
        if not match:
            raise HomeError("What time? Use 24-hour time like 18:30.")
        hour, minute = int(match.group(1)), int(match.group(2))
        on = _truthy(args.get("state"))
        target = str(args.get("name", "")).strip()
        chosen, everything = pick_relays(target, relays)
        mask = parse_days(args.get("days"))
        targets = [6] if everything else [r["id"] for r in chosen]
        for rid in targets:
            await self.home.add_schedule(rid, hour, minute, on, mask)
        who = "All appliances" if everything else ", ".join(r["name"] for r in chosen)
        return {"ok": True, "message": f"{who} will turn {'on' if on else 'off'} at {hour:02d}:{minute:02d} {days_text(mask)}."}


_DAY_NAMES = ["sun", "mon", "tue", "wed", "thu", "fri", "sat"]   # bit 0 = Sunday, as in the firmware


def parse_days(value) -> int:
    text = str(value or "daily").strip().lower()
    if text in ("", "daily", "everyday", "every day", "all", "none"):
        return 127
    if text in ("weekdays", "weekday"):
        return 0b0111110
    if text in ("weekends", "weekend"):
        return 0b1000001
    mask = 0
    for i, d in enumerate(_DAY_NAMES):
        if re.search(rf"\b{d}", text):
            mask |= 1 << i
    return mask or 127


def days_text(mask: int) -> str:
    mask &= 127
    if mask == 127:
        return "every day"
    if mask == 0b0111110:
        return "on weekdays"
    if mask == 0b1000001:
        return "on weekends"
    return "on " + ", ".join(d.title() for i, d in enumerate(_DAY_NAMES) if mask >> i & 1)


# ---------------------------------------------------------------- instant commands
_TV_WORDS = {"tv", "television", "lg tv", "lg"}
_NOT_SIMPLE = re.compile(r"\b(for|in|after|at|until|and|then|minutes?|mins?|hours?|seconds?|timer)\b")


def fast_path(text: str) -> Optional[tuple[str, dict]]:
    """Recognise plain commands so they run instantly without asking the model."""
    t = re.sub(r"\s+", " ", text.lower().strip()).strip(" .!?")
    t = re.sub(r"^(hey |ok |okay )?(jarvis|assistant)[, ]+", "", t)
    t = re.sub(r"^(please|can you|could you|will you)\s+", "", t)
    t = re.sub(r"\s+please$", "", t)

    state = target = None
    m = re.fullmatch(r"(?:turn|switch)\s+(on|off)\s+(.+)", t)
    if m:
        state, target = m.group(1), m.group(2)
    else:
        m = re.fullmatch(r"(?:turn|switch)\s+(.+?)\s+(on|off)", t)
        if m:
            target, state = m.group(1), m.group(2)
    if state and target:
        target = re.sub(r"^(the|my)\s+", "", target.strip())
        if _NOT_SIMPLE.search(target):
            return None
        if target in _TV_WORDS:
            return "tv_control", {"action": "power_on" if state == "on" else "power_off"}
        return "set_appliance", {"name": target, "state": state}

    m = re.fullmatch(r"(?:tv )?volume (up|down)(?: tv)?", t)
    if m:
        return "tv_control", {"action": f"volume_{m.group(1)}"}
    m = re.fullmatch(r"(?:set )?(?:the )?(?:tv )?volume (?:to )?(\d{1,3})(?: percent)?", t)
    if m:
        return "tv_control", {"action": "set_volume", "value": m.group(1)}
    m = re.fullmatch(r"(un)?mute(?: the)?(?: tv)?", t)
    if m:
        return "tv_control", {"action": "unmute" if m.group(1) else "mute"}
    if re.fullmatch(r"(?:home )?status|what(?:'s| is) on|what is on right now", t):
        return "home_status", {}
    return None


# ---------------------------------------------------------------- chat
class ThinkFilter:
    """Removes <think>...</think> reasoning that some Ollama versions put in the reply text."""
    OPEN, CLOSE = "<think>", "</think>"

    def __init__(self):
        self.buf, self.inside = "", False

    def feed(self, text: str) -> str:
        self.buf += text
        out = ""
        while True:
            if self.inside:
                i = self.buf.find(self.CLOSE)
                if i < 0:
                    self.buf = self.buf[-(len(self.CLOSE) - 1):]   # keep a possible partial tag
                    return out
                self.buf = self.buf[i + len(self.CLOSE):].lstrip("\n")
                self.inside = False
            else:
                o, c = self.buf.find(self.OPEN), self.buf.find(self.CLOSE)
                if c >= 0 and (o < 0 or c < o):                      # stray closing tag
                    self.buf = self.buf[:c] + self.buf[c + len(self.CLOSE):]
                    continue
                if o >= 0:
                    out += self.buf[:o]
                    self.buf = self.buf[o + len(self.OPEN):]
                    self.inside = True
                    continue
                keep = 0                                              # hold back a partial tag at the end
                for n in range(min(len(self.CLOSE) - 1, len(self.buf)), 0, -1):
                    if self.OPEN.startswith(self.buf[-n:]) or self.CLOSE.startswith(self.buf[-n:]):
                        keep = n
                        break
                out += self.buf[:len(self.buf) - keep]
                self.buf = self.buf[len(self.buf) - keep:]
                return out

    def flush(self) -> str:
        out = "" if self.inside else self.buf
        self.buf = ""
        return out


class Assistant:
    def __init__(self, home: Home, tv: LgTv):
        self.home, self.tv = home, tv
        self.runner = Runner(home, tv)
        self.http = httpx.AsyncClient(timeout=httpx.Timeout(10.0, read=180.0))

    async def aclose(self) -> None:
        await self.http.aclose()

    async def models(self) -> list[str]:
        response = await self.http.get(f"{config.OLLAMA_URL}/api/tags", timeout=2.5)
        return sorted(m["name"] for m in response.json().get("models", []))

    async def warm_up(self) -> None:
        """Load the model into VRAM at startup so the first answer isn't slow."""
        try:
            await self.http.post(
                f"{config.OLLAMA_URL}/api/generate",
                json={"model": config.MODEL, "prompt": "", "keep_alive": config.KEEP_ALIVE},
                timeout=120,
            )
        except httpx.HTTPError:
            pass

    async def _system_prompt(self) -> str:
        try:
            state = await self.home.state(max_age=5)
            appliances = "; ".join(f"{r['name']} ({'on' if r['on'] else 'off'})" for r in state["relays"])
        except HomeError:
            appliances = "(the controller can't be reached right now)"
        tv = "set up" if self.tv.store.load()["host"] else "not set up yet"
        now = dt.datetime.now().strftime("%A %d %B %Y, %I:%M %p")
        return SYSTEM.format(now=now, appliances=appliances, tv=tv)

    async def _round(self, model: str, messages: list[dict], think_off: bool) -> AsyncIterator[dict]:
        payload = {
            "model": model, "messages": messages, "tools": TOOLS, "stream": True,
            "keep_alive": config.KEEP_ALIVE, "options": {"temperature": 0.2, "num_ctx": 4096},
        }
        if think_off:
            payload["think"] = False
        async with self.http.stream("POST", f"{config.OLLAMA_URL}/api/chat", json=payload) as response:
            if response.status_code != 200:
                raise OllamaError(response.status_code, (await response.aread()).decode("utf-8", "replace"))
            async for line in response.aiter_lines():
                if not line.strip():
                    continue
                try:
                    chunk = json.loads(line)
                except ValueError:
                    continue
                if chunk.get("error"):
                    raise OllamaError(500, str(chunk["error"]))
                yield chunk

    @staticmethod
    def _tool_event(name: str, args: dict, result: dict) -> dict:
        return {"type": "tool", "name": name, "args": args, "ok": bool(result.get("ok")),
                "text": result.get("message") or result.get("error") or ""}

    async def chat_stream(self, history: list[dict], model: str) -> AsyncIterator[dict]:
        history = [m for m in history if m["role"] in ("user", "assistant") and m["content"].strip()][-10:]
        if not history or history[-1]["role"] != "user":
            yield {"type": "error", "message": "Send a message first."}
            return
        last = history[-1]["content"]

        quick = fast_path(last)
        if quick:
            name, args = quick
            result = await self.runner.run(name, args)
            if result["ok"] or result.get("kind") != "match":
                yield self._tool_event(name, args, result)
                yield {"type": "token", "text": result.get("message") or result.get("error", "")}
                yield {"type": "done"}
                return

        convo = [{"role": "system", "content": await self._system_prompt()}]
        convo += [{"role": m["role"], "content": m["content"][:2000]} for m in history]

        think_off = True
        seen: dict[str, dict] = {}
        used_tools = False
        rounds = 0
        while rounds < 4:
            content, calls = "", []
            tf = ThinkFilter()
            try:
                async for chunk in self._round(model, convo, think_off):
                    message = chunk.get("message") or {}
                    if message.get("content"):
                        shown = tf.feed(message["content"])
                        if shown:
                            content += shown
                            yield {"type": "token", "text": shown}
                    calls.extend(message.get("tool_calls") or [])
                tail = tf.flush()
                if tail:
                    content += tail
                    yield {"type": "token", "text": tail}
            except OllamaError as error:
                if error.status == 400 and think_off and "think" in error.body.lower():
                    think_off = False
                    continue  # this model has no thinking switch; retry without it
                if error.status == 404:
                    yield {"type": "error", "message": f"The model '{model}' isn't installed. Run: ollama pull {model}"}
                else:
                    yield {"type": "error", "message": f"Ollama said: {error.body[:200]}"}
                return
            except httpx.ConnectError:
                yield {"type": "error", "message": "I can't reach Ollama. Start it, then try again."}
                return
            except httpx.HTTPError as error:
                yield {"type": "error", "message": f"Lost contact with Ollama ({type(error).__name__})."}
                return

            if not calls:
                if used_tools and not content.strip():
                    summary = " ".join(
                        m["content"] for m in convo if m["role"] == "tool"
                    )
                    yield {"type": "token", "text": "Done."}
                    log.info("model gave no closing text; tool results: %s", summary)
                break

            rounds += 1
            used_tools = True
            convo.append({"role": "assistant", "content": content, "tool_calls": calls})
            for call in calls:
                function = call.get("function", {})
                name = function.get("name", "")
                args = _args(function.get("arguments"))
                key = name + json.dumps(args, sort_keys=True)
                if key in seen:
                    result = seen[key]
                else:
                    result = await self.runner.run(name, args)
                    seen[key] = result
                    yield self._tool_event(name, args, result)
                convo.append({"role": "tool", "tool_name": name, "content": json.dumps(result)})
        yield {"type": "done"}
