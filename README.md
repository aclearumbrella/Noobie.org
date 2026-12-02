# Noobie.org

**A free, open-source Android companion app for electric unicycle (EUC) riders.**

Big, easy-to-read numbers, voice alerts you can hear with the phone in your pocket, and a power alarm built to help you avoid cutouts. No subscription, no ads, no account. Your data stays on your phone.

> **Status: in development.** There is no public release yet and the app is not on Google Play. It is being tested on real wheels and shaped by rider feedback. Tell us what you need at **[noobie.org](https://aclearumbrella.github.io/Noobie.org/#feedback)**.

---

## Features

- **Ride screen:** large speed readout, battery, load (PWM), temperature, trip distance and time, on a dark theme.
- **Power alarm:** voice warning when motor load gets close to the wheel's limit (default 80%), repeated every 2 seconds while it lasts.
- **Safe speed now:** learns how your wheel behaves as you ride and estimates the highest speed that keeps load under your alarm level at the current battery.
- **Preflight limit (suggested tiltback):** a cautious speed limit worked out before you ride. It is fixed while moving, can only go down mid-ride, and is refreshed when you stop. Noobie only *suggests* it; you set tiltback yourself in your wheel's own app.
- **Voice announcements:** speed, safe speed, battery, mileage reports, full status reports, speed alert, temperature alarm and low phone battery. Music is lowered while it speaks.
- **Steady battery reading:** battery % only updates when the wheel isn't under heavy load, so it doesn't jump around when you accelerate.
- **Trips:** GPS route recording, on by default. Trips can be exported as CSV or GPX.
- **Maps:** a street map with your route, or a simple route view that works offline.
- **Live data and diagnostics:** every value the wheel reports, plus a connection log.
- **Runs in the background:** a foreground service keeps the connection, alarms and recording going with the screen off.

## Safety rule

**Noobie never changes a setting on your wheel.** It only listens, plus a few allow-listed questions that some wheels need before they send data: KingSong is asked for its name, and Inmotion V9/V11–V14 are asked for their model, firmware, live data and total distance. Every outgoing message is checked against that list in code before it is sent; anything else is blocked. Begode and Veteran wheels are sent nothing at all.

Noobie is a test build. **Keep your wheel's own alarms and tiltback turned on**, and don't rely on Noobie's alarms or speed estimates yet.

## Supported wheels

| Wheel | Status |
|---|---|
| KingSong S18 Pro+ (firmware 2.26) | Tested on real rides |
| Other KingSong wheels (67 V to 176 V) | Supported, not yet tested on a real wheel |
| Begode / Gotway / ExtremeBull | Supported, not yet tested on a real wheel |
| Veteran / Leaperkim (Sherman, Abrams, Patton, Lynx, Oryx…) and Nosfet | Supported, not yet tested on a real wheel |
| Inmotion V9, V11, V11Y, V12, V12S, V13, V14 | Supported, not yet tested on a real wheel |
| Older Inmotion (V5, V8, V10), Ninebot | Not yet |

"Supported, not yet tested" means the decoder reads WheelLog's recorded packets from those wheels correctly in Noobie's unit tests, but nobody has ridden one with Noobie yet. Some older Begode boards don't send load (PWM) or their real pack voltage; on those, the power alarm and Safe speed can't work, and the app says so.

If you ride a wheel that isn't listed, feedback and connection logs (Wheel tab → Diagnostics) help a lot.

## Building from source

Requirements: Android Studio (recent version), JDK 17+, an Android phone running Android 8.0 (API 26) or newer with Bluetooth LE.

1. Clone the repo:
   ```
   git clone https://github.com/aclearumbrella/Noobie.org.git
   ```
2. Open the folder in Android Studio and let Gradle sync.
3. Plug in your phone (with USB debugging on) and press **Run**.

Run the unit tests with:
```
./gradlew test
```

On first launch the app asks for Bluetooth, location (for trips) and notification permissions.

## Project layout

```
app/src/main/java/org/noobie/app/
  ble/       Bluetooth scanning, connection and the request allow-list
  wheel/     Wheel data, KingSong decoder, load model, units
  alerts/    Voice, alarms and settings
  service/   Background ride service
  trips/     GPS recording, CSV/GPX export
  ui/        Compose screens (Ride, Map, Trips, Live data, Wheel)
docs/        The noobie.org website
```

## Contributing

The project is early, so the most useful help right now is **rider feedback**: what's missing, what's confusing, and which wheel you ride. Use the form at [noobie.org](https://aclearumbrella.github.io/Noobie.org/#feedback) or open an issue.

Code changes are welcome too. Please keep the safety rule above: nothing that writes settings to a wheel.

## Thanks

- [WheelLog](https://github.com/Wheellog/Wheellog.Android), the open-source EUC app, for showing how wheels talk.
- [MapLibre](https://maplibre.org) and [OpenFreeMap](https://openfreemap.org), with map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors.
- An experienced rider in Croatia for the power-alarm idea.

## Licence

[GNU Affero General Public License v3.0](LICENSE). You're free to use, study, change and share it, and anything built from it must stay open source under the same licence.

Noobie.org is a hobby project, provided as is, with no warranty. It isn't affiliated with KingSong, Inmotion or any wheel maker.
