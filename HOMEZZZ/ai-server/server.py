"""Jarvis Home: a small web app on this PC.

Phone or PC browser  ->  this server  ->  Ollama (AI), HOMEZZZ (relays), LG TV.
Ollama itself stays on localhost; only this server is reachable from the network.
"""
from __future__ import annotations

import asyncio
import hmac
import json
import logging
import socket
import sys
from contextlib import asynccontextmanager
from typing import Optional, Union

from fastapi import Depends, FastAPI, HTTPException, Request, Response
from fastapi.responses import FileResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

import auth
import config
import tv as tv_module
from assistant import Assistant
from home import Home, HomeError
from tv import LgTv, TvError

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(name)s %(message)s")
SECRET, PIN = config.load_auth()
limiter = auth.Limiter()
STATIC = config.BASE / "static"


class S:
    """Objects created at startup."""
    home: Home
    tv: LgTv
    ai: Assistant


async def _home_loop() -> None:
    while True:  # keeps the controller's clock right so schedules fire on time
        try:
            await S.home.state(max_age=0)
        except HomeError:
            pass
        await asyncio.sleep(300)


@asynccontextmanager
async def lifespan(app: FastAPI):
    S.home = Home(config.HOMEZZZ_URL)
    S.tv = LgTv()
    S.ai = Assistant(S.home, S.tv)
    tasks = [asyncio.create_task(c) for c in (_home_loop(), S.tv.keepalive(), S.ai.warm_up())]
    yield
    for task in tasks:
        task.cancel()
    await asyncio.gather(*tasks, return_exceptions=True)
    await S.home.aclose()
    await S.ai.aclose()
    await S.tv.close()


app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)


@app.middleware("http")
async def headers(request: Request, call_next):
    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["Referrer-Policy"] = "no-referrer"
    if request.url.path.startswith("/api/"):
        response.headers["Cache-Control"] = "no-store"
    return response


async def require_login(request: Request) -> None:
    if not auth.check_token(SECRET, request.cookies.get(auth.COOKIE)):
        raise HTTPException(401, "Please sign in.")


protected = [Depends(require_login)]


# ---------------------------------------------------------------- models
class LoginBody(BaseModel):
    pin: str = Field(max_length=64)


class ChatMessage(BaseModel):
    role: str = Field(max_length=20)
    content: str = Field(default="", max_length=200000)


class ChatBody(BaseModel):
    messages: list[ChatMessage] = Field(max_length=200)
    model: Optional[str] = Field(default=None, max_length=100)


class RelayBody(BaseModel):
    id: int = Field(ge=0, le=5)
    state: bool


class MasterBody(BaseModel):
    state: bool


class TvBody(BaseModel):
    action: str = Field(max_length=40)
    value: Optional[Union[str, int, float]] = None


class TvSetup(BaseModel):
    host: str = Field(max_length=253)
    mac: Optional[str] = Field(default=None, max_length=40)


# ---------------------------------------------------------------- pages and login
@app.get("/", include_in_schema=False)
async def index():
    return FileResponse(STATIC / "index.html", headers={"Cache-Control": "no-cache"})


app.mount("/static", StaticFiles(directory=STATIC), name="static")


@app.get("/api/session")
async def session(request: Request):
    return {"signed_in": auth.check_token(SECRET, request.cookies.get(auth.COOKIE))}


@app.post("/api/login")
async def login(body: LoginBody, request: Request, response: Response):
    ip = request.client.host if request.client else "unknown"
    wait = limiter.wait(ip)
    if wait:
        raise HTTPException(429, f"Too many wrong PINs. Try again in {wait} seconds.")
    if not hmac.compare_digest(body.pin.strip().encode(), PIN.encode()):
        limiter.fail(ip)
        raise HTTPException(401, "That PIN is not right.")
    limiter.ok(ip)
    response.set_cookie(auth.COOKIE, auth.make_token(SECRET), max_age=auth.SESSION_SECONDS,
                        httponly=True, samesite="lax", path="/")
    return {"ok": True}


@app.post("/api/logout")
async def logout(response: Response):
    response.delete_cookie(auth.COOKIE, path="/")
    return {"ok": True}


# ---------------------------------------------------------------- status
@app.get("/api/status", dependencies=protected)
async def status():
    async def ai() -> dict:
        try:
            return {"ok": True, "model": config.MODEL, "models": await S.ai.models()}
        except Exception:
            return {"ok": False, "model": config.MODEL, "models": [], "error": "Ollama isn't running."}

    async def home() -> dict:
        try:
            return {"ok": True, **await S.home.state()}
        except HomeError as error:
            return {"ok": False, "relays": [], "error": str(error)}

    ai_state, home_state = await asyncio.gather(ai(), home())
    return {"ai": ai_state, "home": home_state, "tv": await S.tv.status()}


from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse


@app.exception_handler(RequestValidationError)
async def _bad_request(request, exc):
    print("Rejected request", request.url.path, [(e.get("loc"), e.get("msg")) for e in exc.errors()])
    return JSONResponse({"error": "Bad request"}, status_code=422)


# ---------------------------------------------------------------- chat
@app.post("/api/chat", dependencies=protected)
async def chat(body: ChatBody):
    history = [{"role": m.role, "content": m.content[-6000:]} for m in body.messages if m.role in ("user", "assistant")][-12:]
    model = body.model or config.MODEL

    async def stream():
        try:
            async for event in S.ai.chat_stream(history, model):
                yield f"data: {json.dumps(event)}\n\n"
        except asyncio.CancelledError:
            raise
        except Exception as error:
            logging.exception("chat failed")
            yield f"data: {json.dumps({'type': 'error', 'message': f'Something went wrong: {error}'})}\n\n"
            yield 'data: {"type": "done"}\n\n'

    return StreamingResponse(stream(), media_type="text/event-stream",
                             headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"})


# ---------------------------------------------------------------- home controls
@app.post("/api/home/relay", dependencies=protected)
async def home_relay(body: RelayBody):
    try:
        state = await S.home.set_relays([{"id": body.id}], body.state)
    except HomeError as error:
        raise HTTPException(502, str(error))
    return {"ok": True, **state}


@app.post("/api/home/master", dependencies=protected)
async def home_master(body: MasterBody):
    try:
        state = await S.home.set_relays([], body.state, everything=True)
    except HomeError as error:
        raise HTTPException(502, str(error))
    return {"ok": True, **state}


# ---------------------------------------------------------------- TV controls
@app.post("/api/tv", dependencies=protected)
async def tv_action(body: TvBody):
    try:
        return {"ok": True, "message": await S.tv.run(body.action, body.value)}
    except TvError as error:
        raise HTTPException(502, str(error))


@app.post("/api/tv/setup", dependencies=protected)
async def tv_setup(body: TvSetup):
    try:
        await S.tv.set_host(body.host, body.mac)
    except TvError as error:
        raise HTTPException(400, str(error))
    return {"ok": True}


@app.post("/api/tv/pair", dependencies=protected)
async def tv_pair():
    try:
        return {"ok": True, "message": await S.tv.pair()}
    except TvError as error:
        raise HTTPException(502, str(error))


@app.get("/api/tv/discover", dependencies=protected)
async def tv_discover():
    return {"tvs": await asyncio.to_thread(tv_module.discover)}


@app.get("/api/tv/apps", dependencies=protected)
async def tv_apps():
    try:
        return {"apps": await S.tv.apps()}
    except TvError as error:
        raise HTTPException(502, str(error))


@app.get("/api/tv/inputs", dependencies=protected)
async def tv_inputs():
    try:
        return {"inputs": await S.tv.inputs()}
    except TvError as error:
        raise HTTPException(502, str(error))


# ---------------------------------------------------------------- start
def lan_ip() -> str:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect(("10.255.255.255", 1))  # no packet is sent; this just picks the right network card
        return sock.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        sock.close()


def banner() -> None:
    url = f"http://{lan_ip()}:{config.PORT}"
    print("\n  Jarvis Home is starting")
    print(f"  Open on your phone (same Wi-Fi):  {url}")
    print(f"  Sign-in PIN:                      {PIN}")
    print(f"  AI model:                         {config.MODEL}   HOMEZZZ: {config.HOMEZZZ_URL}\n")
    try:
        import qrcode
        qr = qrcode.QRCode(border=1)
        qr.add_data(url)
        qr.make(fit=True)
        qr.print_ascii(invert=True)
    except Exception:
        pass


if __name__ == "__main__":
    import uvicorn

    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(errors="replace")
        except Exception:
            pass
    banner()
    uvicorn.run(app, host=config.HOST, port=config.PORT, log_level="warning")
