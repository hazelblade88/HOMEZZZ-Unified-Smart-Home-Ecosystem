# Jarvis Home

A local AI assistant you open on your phone. It runs on your Windows PC, so nothing leaves your home.

```
Phone / any device on your Wi-Fi  -->  Jarvis Home (this PC, port 8080)  -->  Ollama   (the AI, stays on localhost)
                                                                          -->  HOMEZZZ  (your ESP8266 relay board)
                                                                          -->  LG TV    (local webOS control)
```

You can type "turn on the fan", "run the fan for 30 minutes", "TV volume 20" or "open Netflix". The page also has a Switches tab (tap-to-toggle) and a TV remote.

## 1. Start it

1. Install **Python 3.10 or newer** from python.org (tick "Add python.exe to PATH"). 3.12+ is best.
2. Install **Ollama**, then in a terminal: `ollama pull qwen3:4b`
3. Double-click **run.bat**. The first run installs what it needs (about a minute).
4. The window shows a **web address**, a **QR code** and a **6-digit PIN**. Scan the QR code with your phone, or type the address. Enter the PIN.
5. Windows will ask about the firewall the first time. Allow **Private networks**. If the phone can't open the page, run this once in an Administrator terminal:
   `netsh advfirewall firewall add rule name="Jarvis Home" dir=in action=allow protocol=TCP localport=8080 profile=private`
   Also check that your home Wi-Fi is set to **Private** in Windows (Settings, Network, Wi-Fi, your network).

Tip: tap the browser menu and choose "Add to Home screen" for an app-style icon.

## 2. Connecting to HOMEZZZ (router only)

The board, your phone, the PC running Jarvis Home and the AI all sit on the same home router. There is no Homezzz hotspot.

1. Open `firmware/HOMEZZZ_router/HOMEZZZ_router.ino` in Arduino IDE (board: NodeMCU 1.0).
2. Set `HOME_SSID` and `HOME_PASS` to your router (2.4 GHz only). Upload.
3. Open the Serial Monitor at 115200. It prints `Router connected. IP: 192.168.x.x`.
4. In your router, reserve that IP for the board (DHCP reservation) so it never changes.
5. **AI:** copy `config.env.example` to `config.env`, set `HOMEZZZ_URL=http://192.168.x.x`, restart Jarvis Home.
6. **Phone app:** rebuild the app from `android-app-changes/` (see its README), connect the phone to the router Wi-Fi, open Settings, type the IP into "Controller address", Save.

Safety net: if the board cannot join the router for 60 s (wrong password, router off) it opens a temporary `Homezzz` hotspot (password `home12345`, address 192.168.4.1) so you can fix it, and turns it off by itself once the router connects. Set `FALLBACK_AP = false` in the sketch for strictly router-only.

The server also sets the board's clock (it has no battery clock), so your schedules fire on time even when the Android app isn't open.

## 3. Connecting your LG TV

The LG ThinQ cloud API doesn't support TVs, so this doesn't use ThinQ. It uses the same local connection LG's remote apps use. Your TV can still be in ThinQ as well.

1. Turn the TV on, on the same Wi-Fi as the PC.
2. Open the **TV** tab. Tap **Find my TV**, or type the TV's IP (TV Settings, Network, your Wi-Fi, Advanced).
3. Tap **Save and connect**, then choose **Yes/Accept** on the TV screen. You only do this once.
4. To turn the TV **on** from the app, enable it on the TV: Settings, General, Devices (or External Devices), **TV On With Mobile**, **Turn on via Wi-Fi**. The TV must stay plugged in. Give it a fixed IP in your router.

## 4. Things to say

| Say | What happens |
|---|---|
| turn on the fan / switch off heater | instant, no AI needed |
| turn off everything | all six relays off |
| what's on? | lists every appliance |
| run the fan for 30 minutes | AI uses the timer (on now, off in 30 min) |
| turn off the bedroom light in 10 minutes | AI uses the timer |
| turn the light on at 7 pm every day / turn everything off at 11 pm | AI saves a schedule on the controller (keeps working with the PC off) |
| list my schedules / delete schedule 2 | shows or removes schedules |
| tv volume down / mute / set volume 25 | instant |
| open Netflix / switch to HDMI 2 | AI picks the TV app or input |

Simple commands skip the AI, so they answer immediately. Anything else goes to the model, which can only call a short fixed list of actions (switch an appliance, set a timer, control the TV). It cannot run commands or touch files.

## 5. Security

- Everything needs the PIN. Wrong guesses lock that device out for a while.
- The page uses plain HTTP, so keep this on your home network. **Do not port-forward it to the internet.** For use away from home, install Tailscale on the PC and phone instead.
- Ollama is never exposed. Only this server is reachable from the network.
- The browser's microphone only works on HTTPS, so voice input isn't included. Your phone keyboard's mic button works fine in the text box.
- Forgot the PIN? Look in `data/auth.json`, or set `ACCESS_PIN` in `config.env`.

## 6. Settings (`config.env`)

See `config.env.example`: model, how long the model stays in VRAM, the HOMEZZZ address, PIN and port. The model can also be switched in the page's Settings.

## 7. Troubleshooting

| Problem | Fix |
|---|---|
| Phone can't open the page | Same Wi-Fi? Firewall rule above. Wi-Fi set to Private. Some routers have "client isolation" or a guest network that blocks devices from each other: turn it off. |
| "I can't reach Ollama" | Start Ollama. Check `ollama list` shows your model. |
| "model isn't installed" | `ollama pull qwen3:4b` |
| Slow first reply | The model is loading into VRAM. It stays loaded for `KEEP_ALIVE`. |
| "Can't reach the controller" | See section 2. Open the board's address in the PC's browser: it should say "HOMEZZZ controller online". |
| TV tab says off or unreachable | TV off, or its IP changed. Tap Connect. Give the TV a fixed IP. |
| Pairing was declined | Tap Connect again and press Yes on the TV quickly. |

## Files

```
run.bat                      start here
server.py                    web server and login
assistant.py                 the AI brain and its few allowed actions
home.py                      HOMEZZZ client
tv.py                        LG TV client
static/index.html            the phone page
firmware/HOMEZZZ_wifi/       your sketch plus home Wi-Fi support
config.env.example           settings template
data/                        created on first run (PIN, TV pairing)
```

Built and tested against simulated Ollama, HOMEZZZ and LG TV services. It has not been run on a real board or TV yet, so expect to tweak small things when you first connect them.
