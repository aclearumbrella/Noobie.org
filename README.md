# Noobie

**A free, open-source Android companion app for electric unicycle (EUC) riders.** Website: [noobie.org](https://aclearumbrella.github.io/Noobie.org/)

Big, easy-to-read numbers, voice alerts you can hear with the phone in your pocket, and a power alarm built to help you avoid cutouts. No subscription, no ads, no account. Your data stays on your phone.

> **Status: in development.** A test build is available on [GitHub Releases](https://github.com/aclearumbrella/Noobie.org/releases/latest) for riders who want to help test. The app is not on Google Play yet. Tell us what you need at **[noobie.org](https://aclearumbrella.github.io/Noobie.org/#feedback)**.

---

## Try the test build

1. On your Android phone (Android 8.0 or newer), download `app-release.apk` from the [latest release](https://github.com/aclearumbrella/Noobie.org/releases/latest).
2. Open it and allow "install unknown apps" when Android asks.
3. Turn your wheel on and connect it in the **Wheel** tab.

**Before you ride with it:** keep your wheel's own alarms and tiltback turned on, and don't rely on Noobie's alarms or speed estimates yet. Then tell us how it went with the [feedback form](https://aclearumbrella.github.io/Noobie.org/#feedback), including which wheel you ride.

### Phone settings for riding

Android can switch GPS off for apps when the screen is off, which leaves gaps in your route. Do this once on the phone you ride with (names are from Samsung phones; other phones are similar):

1. Open phone **Settings** → **Apps** → **Noobie**.
2. Tap **Battery** → choose **Unrestricted**.
3. Go back, tap **Permissions** → **Location** → choose **Allow all the time**, and make sure **Use precise location** is on.
4. In **Settings** → **Battery** (or **Device care** → **Battery**) → **Background usage limits**: make sure Noobie is *not* in "Sleeping apps" or "Deep sleeping apps".
5. Keep **Power saving** off while riding (it can turn GPS down).

If GPS still drops out for 30 seconds while you ride, Noobie says "GPS signal lost" (and "GPS back" when it returns). The wheel's own numbers keep recording either way.

## Features

- **Ride screen:** large speed readout, battery, voltage, temperature, current, power and trip distance, on a dark theme. Fits phones with large system fonts (e.g. Samsung).
- **Power alarm:** voice warning when motor load gets close to the wheel's limit (default 80%), repeated every 2 seconds while it lasts.
- **Safe speed now:** learns how your wheel behaves as you ride and estimates the highest speed that keeps load under your alarm level at the current battery. On the KingSong S18 the learned model matched across two separate rides to within about 1 load point.
- **Preflight limit (suggested tiltback):** a cautious speed limit worked out before you ride. It is fixed while moving, can only go down mid-ride, and is refreshed when you stop. Noobie only *suggests* it; you set tiltback yourself in your wheel's own app.
- **Voice announcements:** speed, safe speed, battery, distance reports, full status reports, speed alert, temperature alarm and low phone battery. Music is lowered while it speaks. "Quiet when stopped" (on by default) holds routine reports until you're moving; alarms always speak.
- **Steady battery reading:** while riding, battery % only counts down and is smoothed, so it doesn't bounce when you accelerate or brake. When you stop, it shows the real value.
- **Touch lock:** one tap locks the screen against gloves, pockets and rain; hold the bottom bar to unlock. Optional: show the ride screen over the phone's lock screen.
- **US or metric units:** mph, miles and °F, or km/h, km and °C.
- **Trips:** GPS route recording, on by default, grouped by wheel when you ride more than one. Each trip shows its distance (from corrected speed) next to the wheel's own distance and GPS distance, and a GPS speed check that can correct a wheel's speedometer (saved per wheel). Trips can be exported as CSV or GPX.
- **Maps:** a street map with your route, or a simple route view that works offline. When you're not recording, the Map tab shows every route you've ridden; roads you ride often look brighter.
- **Personal statistics:** per wheel and overall: this month, longest ride, top speed, average speed, highest load and battery use per 10 miles (or km).
- **Records and battery health:** best 0–20 mph (or 0–30 km/h), longest ride, energy use in Wh per mile, and a battery-size estimate that shows the battery's health over time.
- **Charging screen and history:** with the wheel switched on and parked, Noobie spots charging and shows the charging speed and time to 80 %, 90 % and full, and says when each is reached. At 100 % it says "topping up" until the voltage levels off (on KingSong, Noobie's 100 % comes at 82.5 V but the charger keeps going to about 84 V, so wait for the charger's green light). Every charge is saved per wheel, and one that's noticeably slower or finishes at a lower voltage than usual is flagged.
- **Anti-theft guard:** leave the wheel on and connected; if it moves, is handled, or goes quiet, your phone sounds a loud alarm (and the Noobie Stick flashes).
- **Noobie Stick (wrist display):** an M5Stack StickS3 shows speed, battery and a green/yellow/red load bar, with an emergency button that texts and calls your chosen contact. Flash it from the website.
- **Hazards and planned routes:** mark a pothole with the Noobie Stick (or a button on the Map tab) and Noobie says "Hazard ahead" next time; load a GPX route from Komoot, Strava or gpx.studio and see it on the map while you ride.
- **Maintenance diary:** log tire pressure (what you found and what you set it to, so a slow leak shows up), suspension air (top and bottom chambers, for air-shock wheels like the Inmotion V9 and KingSong S18), a weekly body check (frame, fender, bolts, tire, valve) and any other work, per wheel, with the date and odometer. Reminders "every … days" or "every … miles"; Noobie says what's due once when you connect (never while riding).
- **Back up all trips:** one zip file of every trip (plus your hazards, maintenance diary and charging history), saved wherever you choose (Drive, email, a computer). No account, nothing uploaded unless you send it.
- **Live data and diagnostics:** every value the wheel reports, plus a connection log.
- **Runs in the background:** a foreground service keeps the connection, alarms and recording going with the screen off.
- **Honest when the link drops:** the last real numbers stay on screen, greyed out and marked "no data". Noobie never shows made-up numbers.

## Safety rule

**Noobie never changes a setting on your wheel.** It only listens, plus a few allow-listed questions that some wheels need before they send data: KingSong is asked for its name, and Inmotion V9/V11–V14 are asked for their model, firmware, live data and total distance. Every outgoing message is checked against that list in code before it is sent; anything else is blocked. Begode and Veteran wheels are sent nothing at all.

Noobie is a test build. **Keep your wheel's own alarms and tiltback turned on**, and don't rely on Noobie's alarms or speed estimates yet.

## Supported wheels

| Wheel | Status |
|---|---|
| KingSong S18 Pro+ (firmware 2.26) | Tested on real rides |
| Other KingSong wheels (67 V to 176 V) | Supported, not yet tested on a real wheel |
| Inmotion V9 | Tested on a real wheel (connected, live data checked) |
| Inmotion V11, V11Y, V12, V12S, V13, V14 | Supported, not yet tested on a real wheel |
| Begode / Gotway / ExtremeBull | Supported, not yet tested on a real wheel |
| Veteran / Leaperkim (Sherman, Abrams, Patton, Lynx, Oryx…) and Nosfet | Supported, not yet tested on a real wheel |
| Older Inmotion (V5, V8, V10), Ninebot | Not yet |

"Supported, not yet tested" means the decoder reads WheelLog's recorded packets from those wheels correctly in Noobie's unit tests, but nobody has ridden one with Noobie yet. Some older Begode boards don't send load (PWM) or their real pack voltage; on those, the power alarm and Safe speed can't work, and the app says so.

If you ride a wheel that isn't listed, feedback and connection logs (Wheel tab → Diagnostics → Copy log) help a lot.

## Why Noobie's numbers can differ from your wheel's display

**Battery %.** Expect Noobie and the wheel's own screen to differ by a few points. This is on purpose, and Noobie's number is the steadier one to plan with.

- **KingSong wheels don't send a battery %,** only the voltage. Noobie works the % out itself (3.125 V per cell = 0 %, 4.125 V per cell = 100 %, the same ranges WheelLog uses). KingSong's screen and app use their own formula, which isn't published.
- **Inmotion wheels send their own %,** and Noobie uses it, but holds it steady while you ride (see below). The wheel's screen shows each instant's reading.
- **While riding, the voltage sags when you pull hard and jumps when you brake,** so a raw % bounces 3–4 points. Noobie only counts readings taken while you're cruising gently, smooths them over about 30 seconds, and lets the number go **down only** until you stop. Right after you stop, it can be a couple of points below the wheel's screen for a minute while the battery recovers.
- **At 100 %,** a full battery shows 100 % for a while before it drops, on every app and wheel.

**Speed and distance.** Most wheels' speedometers read a few percent high. Noobie can measure that against GPS and correct it, per wheel (Trips → a trip → "Use this speed check"). Corrected numbers will be lower than the wheel's screen; in testing, a V9 read 9.7 % high and a KingSong S18 6.6 % high. Live data shows the matching number to type into the wheel's own app for tiltback. Wheel odometers can be off too, in the other direction: in testing, the S18's read about 3 % short and the V9's about 2 % short of GPS. So once a wheel's speed has been corrected, Noobie measures trip distance from corrected speed × time (within 1 % of GPS on every test ride) and only falls back to the odometer across Bluetooth gaps. A trip's details still show the wheel's own distance next to it.

**Charging.** Noobie shows CHARGING only after the voltage has kept climbing for about 5 minutes, so putting a wheel on its kickstand (which makes the voltage jump a little) isn't mistaken for charging.

## Building from source

Requirements: Android Studio (recent version), JDK 17+, an Android phone running Android 8.0 (API 26) or newer with Bluetooth LE.

1. Clone the repo:
   ```
   git clone https://github.com/aclearumbrella/Noobie.org.git
   ```
2. Open the folder in Android Studio and let Gradle sync.
3. Plug in your phone (with USB debugging on) and press **Run**.

Run the unit tests (144 tests, including real recorded packets from each supported brand) with:
```
./gradlew test
```

On first launch the app asks for Bluetooth, location (for trips) and notification permissions.

Note: a phone with a signed release installed can't be updated by the **Run** button (different signing key). Uninstall first, or always install the same way on a given phone.

## Project layout

```
app/src/main/java/org/noobie/app/
  ble/       Bluetooth scanning, connection and the request allow-list (ReadOnlyRequests)
  wheel/     Wheel data, one decoder per brand (KingSong, Begode, Veteran, Inmotion), load model, units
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

- [WheelLog](https://github.com/Wheellog/Wheellog.Android) (GPL-3.0), the open-source EUC app. Noobie's Begode, Veteran and Inmotion decoders follow WheelLog's packet layouts and are checked against WheelLog's recorded test packets.
- [MapLibre](https://maplibre.org) and [OpenFreeMap](https://openfreemap.org), with map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors.
- An experienced rider in Croatia for the power-alarm idea and early testing.

## Licence

[GNU Affero General Public License v3.0](LICENSE). You're free to use, study, change and share it, and anything built from it must stay open source under the same licence.

Noobie is a hobby project, provided as is, with no warranty. It isn't affiliated with KingSong, Inmotion, Begode, Veteran/Leaperkim, EUC World or any wheel maker. Brand names are used only to say which wheels work.
