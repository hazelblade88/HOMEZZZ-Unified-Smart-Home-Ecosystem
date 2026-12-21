HOMEZZZ all-in-one Android app (untested build: written without Android Studio)

What it does
  Switches + Automation  Talks straight to the ESP8266 over your router (no PC needed).
                         Timers and weekly schedules run on the ESP itself.
  TV                     Talks straight to your LG TV over Wi-Fi (no PC needed): remote keys,
                         volume, mute, apps, inputs, power off, Wake-on-LAN power on.
  Assistant              Optional. Sends your sentence to Jarvis Home on the PC, which sets
                         switches/timers/schedules. After a schedule is saved it lives on the ESP.

Build
  1. Open this folder in Android Studio (File > Open), let Gradle sync (it downloads OkHttp).
  2. Run on your phone, or Build > Build APK(s) and install the APK.

First start (phone on the router Wi-Fi)
  1. Settings > Controller address: the ESP's IP (e.g. 192.168.0.102) > Save.
  2. TV tab: type the TV's IP > Connect. When the TV asks "Allow this device?", choose Yes.
     Also in the TV settings, enable "LG Connect Apps" / "Mobile TV On" / "Turn on via Wi-Fi".
  3. Optional, for the Assistant: Settings > Assistant: PC address (e.g. 192.168.0.100:8080) and the PIN
     shown by Jarvis Home > Test.
