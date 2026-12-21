/*
  HOMEZZZ - 6 channel standalone smart home controller
  Board : ESP8266 NodeMCU (Arduino IDE -> "NodeMCU 1.0 (ESP-12E Module)")
  Core  : esp8266 by ESP8266 Community, 3.x
  Relays: polarity set by RELAY_ACTIVE_LOW below (default: active-HIGH)

  Features
   - ROUTER ONLY: joins your home Wi-Fi as a normal client. No Homezzz hotspot.
     The phone app, the Jarvis Home AI server and a browser all reach it through the router.
   - Reachable as http://homezzz.local and by the IP printed on the Serial Monitor (115200)
   - 6 independent relays, master ON/OFF, scene bitmask
   - Countdown timers (switch off OR on after N seconds)
   - 10 weekly schedules (time + days + relay or ALL + on/off), stored in EEPROM
   - Appliance names stored in EEPROM
   - Optional "restore last state after power cut"
   - Activity log (last 15 events)
   - Clock is synced by the phone app (the ESP8266 has no RTC)

  Every endpoint is a simple GET and answers with the full state as JSON.
*/

#include <ESP8266WiFi.h>
#include <ESP8266WebServer.h>
#include <EEPROM.h>
#include <ESP8266mDNS.h>

// ===================== USER SETTINGS =====================
// Relay polarity. If switches work backwards (app says ON but the appliance is OFF), flip this.
//   true  = relay turns ON when the pin is LOW  (most blue 5V relay boards)
//   false = relay turns ON when the pin is HIGH (your board, or one with the trigger jumper set to H)
const bool RELAY_ACTIVE_LOW = false;

const char HOME_SSID[] = "YOUR_ROUTER_NAME";   // your router's Wi-Fi name (2.4 GHz only, ESP8266 has no 5 GHz)
const char HOME_PASS[] = "YOUR_ROUTER_PASSWORD";
const char MDNS_NAME[] = "homezzz";           // http://homezzz.local

// Safety net: if the router cannot be joined for this long (wrong password, router off),
// the board opens a temporary "Homezzz" hotspot so you can still reach it. It switches the
// hotspot off again by itself as soon as the router connects. Set to false for strictly router-only.
const bool     FALLBACK_AP      = true;
const uint32_t FALLBACK_AFTER_MS = 60000UL;
const char     AP_SSID[] = "Homezzz";
const char     AP_PASS[] = "home12345";       // 8 to 63 characters
// =========================================================

static_assert(sizeof(AP_PASS) - 1 >= 8 && sizeof(AP_PASS) - 1 <= 63, "AP_PASS must be 8 to 63 characters long");

const uint8_t  N_RELAYS = 6;
const uint8_t  RELAY_PINS[N_RELAYS] = { 5, 4, 14, 12, 13, 16 };   // D1 D2 D5 D6 D7 D0
const uint8_t  NAME_LEN = 20;
const uint8_t  N_SCHED  = 10;
const uint8_t  LOG_N    = 15;
const uint32_t MAX_TIMER_SEC = 86400UL;     // 24 h

enum : uint8_t { SRC_APP = 0, SRC_TIMER = 1, SRC_SCHEDULE = 2, SRC_MASTER = 3, SRC_SCENE = 4 };

// ---------- EEPROM layout ----------
const uint16_t EE_SIZE    = 256;
const uint8_t  EE_MAGIC_V = 0xA7;
const uint16_t EE_MAGIC   = 0;
const uint16_t EE_RESTORE = 1;
const uint16_t EE_MASK    = 2;
const uint16_t EE_NAMES   = 8;      // 6 * 21 = 126 bytes  -> 8..133
const uint16_t EE_SCHED   = 140;    // 10 * 7 = 70 bytes   -> 140..209

struct Sched {
  uint8_t used;
  uint8_t relay;     // 0..5, 6 = all relays
  uint8_t hour;
  uint8_t minute;
  uint8_t action;    // 1 = ON, 0 = OFF
  uint8_t days;      // bit0 = Sunday ... bit6 = Saturday
  uint8_t enabled;
};

// ---------- State ----------
bool     relayOn[N_RELAYS];
uint32_t countdown[N_RELAYS];
bool     timerToOn[N_RELAYS];
char     names[N_RELAYS][NAME_LEN + 1];
Sched    sched[N_SCHED];
bool     restoreOnBoot = false;

// clock (set by the phone)
bool     clockSet   = false;
uint32_t secOfDay   = 0;
uint8_t  dow        = 0;               // 0 = Sunday
int32_t  lastMinute = -1;
uint32_t uptimeSec  = 0;
unsigned long lastTick = 0;

// activity log (ring buffer)
uint32_t logT[LOG_N];
uint8_t  logR[LOG_N];
bool     logOn[LOG_N];
uint8_t  logSrc[LOG_N];
uint8_t  logHead = 0, logCount = 0;

ESP8266WebServer server(80);

// =====================================================
//  Helpers
// =====================================================
uint8_t currentMask() {
  uint8_t m = 0;
  for (uint8_t i = 0; i < N_RELAYS; i++) if (relayOn[i]) m |= (1 << i);
  return m;
}

void writePin(uint8_t i, bool on) {
  // active-LOW module: ON = LOW.  active-HIGH module: ON = HIGH.
  digitalWrite(RELAY_PINS[i], (on == RELAY_ACTIVE_LOW) ? LOW : HIGH);
}

void persistMask() {
  if (!restoreOnBoot) return;
  uint8_t m = currentMask();
  if (EEPROM.read(EE_MASK) != m) {
    EEPROM.write(EE_MASK, m);
    EEPROM.commit();
  }
}

void logEvent(uint8_t relay, bool on, uint8_t src) {
  logT[logHead] = uptimeSec;
  logR[logHead] = relay;
  logOn[logHead] = on;
  logSrc[logHead] = src;
  logHead = (logHead + 1) % LOG_N;
  if (logCount < LOG_N) logCount++;
}

void setRelay(uint8_t i, bool on, uint8_t src) {
  countdown[i] = 0;                 // any change cancels a pending countdown
  relayOn[i] = on;
  writePin(i, on);
  logEvent(i, on, src);
  persistMask();
}

void applyMask(uint8_t mask, uint8_t src) {
  for (uint8_t i = 0; i < N_RELAYS; i++) {
    bool on = (mask >> i) & 1;
    relayOn[i] = on;
    countdown[i] = 0;
    writePin(i, on);
  }
  logEvent(255, mask != 0, src);
  persistMask();
}

// ---------- EEPROM ----------
void saveNames() {
  for (uint8_t i = 0; i < N_RELAYS; i++)
    for (uint8_t j = 0; j <= NAME_LEN; j++)
      EEPROM.write(EE_NAMES + i * (NAME_LEN + 1) + j, names[i][j]);
  EEPROM.commit();
}

void saveSched(uint8_t k) {
  EEPROM.put(EE_SCHED + k * sizeof(Sched), sched[k]);
  EEPROM.commit();
}

void loadConfig() {
  if (EEPROM.read(EE_MAGIC) != EE_MAGIC_V) {          // first boot -> defaults
    for (uint8_t i = 0; i < N_RELAYS; i++) snprintf(names[i], NAME_LEN + 1, "Appliance %u", i + 1);
    memset(sched, 0, sizeof(sched));
    restoreOnBoot = false;
    EEPROM.write(EE_MAGIC, EE_MAGIC_V);
    EEPROM.write(EE_RESTORE, 0);
    EEPROM.write(EE_MASK, 0);
    saveNames();
    for (uint8_t k = 0; k < N_SCHED; k++) EEPROM.put(EE_SCHED + k * sizeof(Sched), sched[k]);
    EEPROM.commit();
    return;
  }
  restoreOnBoot = EEPROM.read(EE_RESTORE) == 1;
  for (uint8_t i = 0; i < N_RELAYS; i++) {
    for (uint8_t j = 0; j <= NAME_LEN; j++) names[i][j] = EEPROM.read(EE_NAMES + i * (NAME_LEN + 1) + j);
    names[i][NAME_LEN] = 0;
    for (uint8_t j = 0; j < NAME_LEN && names[i][j]; j++) {          // keep JSON safe
      char c = names[i][j];
      if (c < 0x20 || c > 0x7E || c == '"' || c == '\\') names[i][j] = '?';
    }
  }
  for (uint8_t k = 0; k < N_SCHED; k++) {
    EEPROM.get(EE_SCHED + k * sizeof(Sched), sched[k]);
    Sched &s = sched[k];
    if (s.used > 1 || s.relay > N_RELAYS || s.hour > 23 || s.minute > 59 || (s.days & 0x80)) memset(&s, 0, sizeof(Sched));
  }
}

// =====================================================
//  Clock, timers, schedules  (runs once per second)
// =====================================================
void runSchedules(uint16_t minuteOfDay) {
  for (uint8_t k = 0; k < N_SCHED; k++) {
    Sched &s = sched[k];
    if (!s.used || !s.enabled) continue;
    if ((uint16_t)s.hour * 60 + s.minute != minuteOfDay) continue;
    if (!((s.days >> dow) & 1)) continue;
    if (s.relay >= N_RELAYS) applyMask(s.action ? 0x3F : 0x00, SRC_SCHEDULE);
    else setRelay(s.relay, s.action, SRC_SCHEDULE);
  }
}

void onSecond() {
  uptimeSec++;
  if (clockSet) {
    secOfDay++;
    if (secOfDay >= 86400UL) { secOfDay = 0; dow = (dow + 1) % 7; }
  }
  for (uint8_t i = 0; i < N_RELAYS; i++) {
    if (countdown[i] > 0 && --countdown[i] == 0) setRelay(i, timerToOn[i], SRC_TIMER);
  }
  if (clockSet) {
    int32_t mod = secOfDay / 60;
    if (mod != lastMinute) { lastMinute = mod; runSchedules((uint16_t)mod); }
  }
}

void tickClock() {
  unsigned long now = millis();
  while ((unsigned long)(now - lastTick) >= 1000UL) {
    lastTick += 1000UL;
    onSecond();
  }
}

// =====================================================
//  JSON / HTTP helpers
// =====================================================
String buildState() {
  String s;
  s.reserve(2600);
  s += F("{\"up\":");        s += String((unsigned long)uptimeSec);
  s += F(",\"restore\":");   s += restoreOnBoot ? F("true") : F("false");
  s += F(",\"clock\":{\"set\":"); s += clockSet ? F("true") : F("false");
  s += F(",\"sod\":");       s += String((unsigned long)secOfDay);
  s += F(",\"dow\":");       s += String((int)dow);
  s += F("},\"relays\":[");
  for (uint8_t i = 0; i < N_RELAYS; i++) {
    if (i) s += ',';
    s += F("{\"id\":");   s += String((int)i);
    s += F(",\"name\":\""); s += names[i];
    s += F("\",\"on\":");  s += relayOn[i] ? F("true") : F("false");
    s += F(",\"left\":");  s += String((unsigned long)countdown[i]);
    s += F(",\"to\":");    s += timerToOn[i] ? F("true") : F("false");
    s += '}';
  }
  s += F("],\"schedules\":[");
  bool first = true;
  for (uint8_t k = 0; k < N_SCHED; k++) {
    if (!sched[k].used) continue;
    if (!first) s += ',';
    first = false;
    s += F("{\"slot\":");  s += String((int)k);
    s += F(",\"relay\":"); s += String((int)sched[k].relay);
    s += F(",\"h\":");     s += String((int)sched[k].hour);
    s += F(",\"m\":");     s += String((int)sched[k].minute);
    s += F(",\"on\":");    s += sched[k].action ? F("true") : F("false");
    s += F(",\"days\":");  s += String((int)sched[k].days);
    s += F(",\"en\":");    s += sched[k].enabled ? F("true") : F("false");
    s += '}';
  }
  s += F("],\"log\":[");
  for (uint8_t j = 0; j < logCount; j++) {
    uint8_t idx = (logHead + LOG_N - 1 - j) % LOG_N;
    if (j) s += ',';
    s += F("{\"t\":");   s += String((unsigned long)logT[idx]);
    s += F(",\"r\":");   s += String((int)logR[idx]);
    s += F(",\"on\":");  s += logOn[idx] ? F("true") : F("false");
    s += F(",\"src\":"); s += String((int)logSrc[idx]);
    s += '}';
  }
  s += F("]}");
  return s;
}

void sendState() {
  server.sendHeader(F("Cache-Control"), F("no-store"));
  server.send(200, F("application/json"), buildState());
}

void sendError(const char* msg) {
  server.sendHeader(F("Cache-Control"), F("no-store"));
  server.send(400, F("application/json"), String(F("{\"error\":\"")) + msg + F("\"}"));
}

bool argInt(const char* key, long &v) {
  if (!server.hasArg(key)) return false;
  String a = server.arg(key);
  a.trim();
  if (a.length() == 0) return false;
  v = a.toInt();
  return true;
}

// =====================================================
//  Handlers
// =====================================================
void handleRoot() {
  server.send(200, F("text/plain"), F("HOMEZZZ controller online. Use the HOMEZZZ Android app."));
}

void handleRelay() {                       // /api/relay?id=0&state=1
  long id, st;
  if (!argInt("id", id) || !argInt("state", st) || id < 0 || id >= N_RELAYS) { sendError("bad id or state"); return; }
  setRelay((uint8_t)id, st != 0, SRC_APP);
  sendState();
}

void handleMaster() {                      // /api/master?state=1
  long st;
  if (!argInt("state", st)) { sendError("missing state"); return; }
  applyMask(st ? 0x3F : 0x00, SRC_MASTER);
  sendState();
}

void handleSet() {                         // /api/set?mask=21   (scenes)
  long mask;
  if (!argInt("mask", mask) || mask < 0 || mask > 63) { sendError("mask 0..63"); return; }
  applyMask((uint8_t)mask, SRC_SCENE);
  sendState();
}

void handleTimer() {                       // /api/timer?id=0&sec=1800&to=0&apply=1
  long id, sec, to = 0, apply = 0;
  if (!argInt("id", id) || !argInt("sec", sec) || id < 0 || id >= N_RELAYS || sec < 0 || sec > (long)MAX_TIMER_SEC) {
    sendError("bad id or sec"); return;
  }
  argInt("to", to);
  argInt("apply", apply);
  uint8_t i = (uint8_t)id;
  if (sec == 0) {
    countdown[i] = 0;
  } else {
    if (apply) setRelay(i, to == 0, SRC_APP);   // move to the opposite of the end state now
    countdown[i] = (uint32_t)sec;
    timerToOn[i] = (to != 0);
  }
  sendState();
}

void handleName() {                        // /api/name?id=0&name=Living%20Light
  long id;
  if (!argInt("id", id) || id < 0 || id >= N_RELAYS) { sendError("bad id"); return; }
  String raw = server.arg("name");
  raw.trim();
  char out[NAME_LEN + 1];
  uint8_t n = 0;
  for (uint16_t i = 0; i < raw.length() && n < NAME_LEN; i++) {
    char c = raw[i];
    if (c >= 0x20 && c <= 0x7E && c != '"' && c != '\\' && c != '<' && c != '>') out[n++] = c;
  }
  out[n] = 0;
  if (n == 0) { sendError("empty name"); return; }
  strcpy(names[id], out);
  saveNames();
  sendState();
}

void handleTime() {                        // /api/time?h=18&m=30&s=5&dow=3   (dow 0 = Sunday)
  long h, m, s, d;
  if (!argInt("h", h) || !argInt("m", m) || !argInt("s", s) || h < 0 || h > 23 || m < 0 || m > 59 || s < 0 || s > 59) {
    sendError("bad time"); return;
  }
  if (!argInt("dow", d) || d < 0 || d > 6) d = dow;
  bool firstSync = !clockSet;
  secOfDay = (uint32_t)h * 3600UL + (uint32_t)m * 60UL + (uint32_t)s;
  dow = (uint8_t)d;
  clockSet = true;
  if (firstSync) lastMinute = secOfDay / 60;       // do not fire the minute we synced in
  sendState();
}

void handleSchedule() {                    // /api/schedule?relay=0&h=6&m=30&on=1&days=127&en=1[&slot=2]
  long relay, h, m, on, days = 0x7F, slot = -1, en = 1;
  if (!argInt("relay", relay) || !argInt("h", h) || !argInt("m", m) || !argInt("on", on)) { sendError("missing parameters"); return; }
  argInt("days", days);
  argInt("slot", slot);
  argInt("en", en);
  if (relay < 0 || relay > N_RELAYS || h < 0 || h > 23 || m < 0 || m > 59) { sendError("bad values"); return; }
  days &= 0x7F;
  if (days == 0) days = 0x7F;
  if (slot < 0 || slot >= N_SCHED) {
    slot = -1;
    for (uint8_t k = 0; k < N_SCHED; k++) if (!sched[k].used) { slot = k; break; }
    if (slot < 0) { sendError("schedule list full"); return; }
  }
  Sched &s = sched[slot];
  s.used = 1; s.relay = (uint8_t)relay; s.hour = (uint8_t)h; s.minute = (uint8_t)m;
  s.action = on ? 1 : 0; s.days = (uint8_t)days; s.enabled = en ? 1 : 0;
  saveSched((uint8_t)slot);
  sendState();
}

void handleScheduleDelete() {              // /api/schedule/delete?slot=2
  long slot;
  if (!argInt("slot", slot) || slot < 0 || slot >= N_SCHED) { sendError("bad slot"); return; }
  memset(&sched[slot], 0, sizeof(Sched));
  saveSched((uint8_t)slot);
  sendState();
}

void handleSettings() {                    // /api/settings?restore=1
  long r;
  if (argInt("restore", r)) {
    restoreOnBoot = (r != 0);
    EEPROM.write(EE_RESTORE, restoreOnBoot ? 1 : 0);
    EEPROM.write(EE_MASK, currentMask());
    EEPROM.commit();
  }
  sendState();
}

void handleNotFound() {
  server.send(404, F("application/json"), F("{\"error\":\"not found\"}"));
}

// =====================================================
//  Wi-Fi (router only)
// =====================================================
bool wifiWasUp = false, mdnsStarted = false, fallbackOn = false;

void startWifi() {
  WiFi.persistent(false);                 // do not wear the flash with credentials
  WiFi.disconnect(true);
  WiFi.mode(WIFI_OFF);
  delay(200);
  WiFi.mode(WIFI_STA);                    // station only: no hotspot
  WiFi.hostname(MDNS_NAME);
  WiFi.setAutoReconnect(true);
  WiFi.begin(HOME_SSID, HOME_PASS);       // connects in the background
  Serial.print(F("Joining router \"")); Serial.print(HOME_SSID); Serial.println('"');
}

void startFallback() {
  WiFi.mode(WIFI_AP_STA);                 // keeps trying the router at the same time
  WiFi.softAPConfig(IPAddress(192, 168, 4, 1), IPAddress(192, 168, 4, 1), IPAddress(255, 255, 255, 0));
  bool ok = WiFi.softAP(AP_SSID, AP_PASS, 6, 0, 2);
  fallbackOn = ok;
  Serial.println(F("Router not reachable. Temporary hotspot \"Homezzz\" started at 192.168.4.1"));
}

void stopFallback() {
  WiFi.softAPdisconnect(true);
  WiFi.mode(WIFI_STA);
  fallbackOn = false;
  Serial.println(F("Router connected, temporary hotspot switched off"));
}

void wifiTick() {
  bool up = WiFi.status() == WL_CONNECTED;
  if (up && !wifiWasUp) {
    Serial.print(F("Router connected. IP: ")); Serial.println(WiFi.localIP());
    Serial.print(F("  Put this IP in the phone app and in Jarvis Home (HOMEZZZ_URL=http://"));
    Serial.print(WiFi.localIP()); Serial.println(F(")"));
    if (MDNS.begin(MDNS_NAME)) {
      MDNS.addService("http", "tcp", 80);
      mdnsStarted = true;
      Serial.print(F("  Also http://")); Serial.print(MDNS_NAME); Serial.println(F(".local"));
    }
    if (fallbackOn) stopFallback();
  } else if (!up && wifiWasUp) {
    Serial.println(F("Router lost, reconnecting..."));
    mdnsStarted = false;
  }
  wifiWasUp = up;
  if (mdnsStarted) MDNS.update();
  if (!up && FALLBACK_AP && !fallbackOn && millis() > FALLBACK_AFTER_MS) startFallback();
}

// =====================================================
//  Setup / loop
// =====================================================
void setup() {
  // Relays OFF first, before anything else
  for (uint8_t i = 0; i < N_RELAYS; i++) {
    pinMode(RELAY_PINS[i], OUTPUT);
    digitalWrite(RELAY_PINS[i], RELAY_ACTIVE_LOW ? HIGH : LOW);   // OFF level
    relayOn[i] = false;
    countdown[i] = 0;
    timerToOn[i] = false;
  }

  Serial.begin(115200);
  EEPROM.begin(EE_SIZE);
  loadConfig();

  if (restoreOnBoot) {
    uint8_t m = EEPROM.read(EE_MASK);
    for (uint8_t i = 0; i < N_RELAYS; i++) {
      bool on = (m >> i) & 1;
      relayOn[i] = on;
      writePin(i, on);
    }
  }

  Serial.print(F("Last reset: ")); Serial.println(ESP.getResetReason());
  startWifi();

  server.on("/", handleRoot);
  server.on("/api/state", sendState);
  server.on("/api/relay", handleRelay);
  server.on("/api/master", handleMaster);
  server.on("/api/set", handleSet);
  server.on("/api/timer", handleTimer);
  server.on("/api/name", handleName);
  server.on("/api/time", handleTime);
  server.on("/api/schedule", handleSchedule);
  server.on("/api/schedule/delete", handleScheduleDelete);
  server.on("/api/settings", handleSettings);
  server.onNotFound(handleNotFound);
  server.begin();

  lastTick = millis();
  Serial.println();
  Serial.println(F("HOMEZZZ ready. Waiting for the router, the IP is printed when connected."));
}

void loop() {
  server.handleClient();
  tickClock();
  wifiTick();
  yield();
}
