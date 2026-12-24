# FlexMate

FlexMate is an Android app for Pure eScooters. It connects over Bluetooth, locks your scooter when you walk away and records your rides. You don't need an account and there is no server: your rides stay on your phone.

I built it for my own **Pure AIR Suspension Pro (NL version)**, so that is the only model it is tested on. FlexMate is not affiliated with Pure Electric.

**[Download the latest APK](../../releases/latest)** (Android 12 or newer)

<p>
  <img src="docs/screenshots/dashboard.png" width="24%" alt="Dashboard with speed, battery, range and speed mode">
  <img src="docs/screenshots/ride.png" width="24%" alt="Recorded ride with the route coloured by speed">
  <img src="docs/screenshots/map.png" width="24%" alt="Map with the last route and parking spot">
  <img src="docs/screenshots/rides.png" width="24%" alt="Ride statistics for this month">
</p>

## What it does

**Lock**
* Locks when you walk away or when the scooter has been standing still for 5 minutes. You can change the distance and the time.
* Unlocks when you return, if you want that. It is off by default, because anyone standing next to your scooter could then take it.
* Lock from the app, the notification, the Quick Settings tile or the home screen widget.
* Warns you if the connection drops while the scooter is still unlocked.

**Rides**
* Starts and stops recording by itself, with route, speed, power, battery and energy use.
* Statistics per week, month and year, plus records and milestones.
* Replay a ride on the map and export it as GPX, CSV or an image. The image shows the shape of your route, not the location.

**Dashboard**
* Speed, battery, estimated range and speed mode. The range is based on your own rides once it has enough data.
* Lights, cruise control and a button to find your scooter by blinking its light.
* Ride view: a large display for a phone on your handlebar. The screen stays on.

**Battery and maintenance**
* Charging power, time left and a notification at 80, 90 or 100%.
* Warnings for a low battery, high temperatures and maintenance.
* Serial number, firmware and controller values (read only).

It is available in English, Dutch and German, in dark and light, and in kilometres or miles.

<p>
  <img src="docs/screenshots/ride-view.png" width="98%" alt="Ride view in landscape">
</p>
<p>
  <img src="docs/screenshots/scooter.png" width="32%" alt="Scooter details and settings">
  <img src="docs/screenshots/settings.png" width="32%" alt="Lock and battery settings">
  <img src="docs/screenshots/light.png" width="32%" alt="Light theme">
</p>

All screenshots are made with the built-in demo scooter and sample rides.

## Does it work with my scooter?

FlexMate looks for scooters that advertise over Bluetooth as `ZYD_` followed by a code. If yours does, it might work.

| Model | Status |
| --- | --- |
| Pure AIR Suspension Pro (NL) | Pairing, live data, lock, unlock and walk-away lock tested on the real scooter |
| Other Pure models with a `ZYD_` name | Not tested |

The other functions are built from the protocol and tested with the demo scooter. Functions your model doesn't report, such as NFC, are not shown.

Does it work on your model, or doesn't it? Please open an [issue](../../issues/new/choose) with the model, the firmware version and what happened. Leave out your serial number and PIN code.

## Installation

You need a phone with Android 12 or newer and Bluetooth. There is no iPhone version.

1. Download `FlexMate-<version>.apk` from [Releases](../../releases/latest) on your phone.
2. Open the file. Android asks if your browser or file manager may install apps, allow this once.
3. Close the official Pure app. The scooter talks to one app at a time.
4. Turn your scooter on and keep it close.
5. Open FlexMate and allow Bluetooth, location and notifications. Location is used for your routes and parking spot.
6. Is there one `ZYD_` scooter nearby? Then it connects by itself after a few seconds. With more than one you choose yours.

Two settings to check under **More**:

* **Allow background use.** Otherwise Android can stop the automatic lock and the recording.
* **Battery size.** The default is 342 Wh. Multiply the V and Ah on the label of your battery, mine is 46.8 V x 10 Ah = 468 Wh. The range and charging time depend on it.

No scooter nearby? Choose **Try with a demo scooter** and you can see everything.

**Updating:** download the new APK and install it over the old one. Your rides and settings are kept.

## How it works

The scooter sends its speed, battery, power and temperatures over Bluetooth Low Energy. FlexMate reads this in a background service and uses it for three things:

* **Lock.** The app measures the Bluetooth signal strength. When it gets weak and the scooter is standing still, the app sends the lock command. It only arms after your phone has been close by, so a bad connection doesn't lock it right away. The app shows "Locked" once the scooter has confirmed it.
* **Rides.** A ride starts when the scooter moves and ends when you lock it or after 5 minutes standing still. Distance and energy are calculated from the scooter's data, the route comes from the GPS of your phone.
* **Range.** The energy use per kilometre of your own rides, combined with your battery size and the current percentage.

The app only uses the internet for the map, from [OpenFreeMap](https://openfreemap.org). Without internet everything else keeps working.

## Safety

* **Use a physical lock as well.** The Bluetooth lock of the scooter is weak.
* FlexMate doesn't change speed limits and doesn't update firmware. The speed limit is only sent back the way the scooter reported it.
* Lock, cruise control and speed mode only work while standing still.
* Controller values can be viewed, not changed. They can damage your scooter or void its road approval.
* A rejected PIN code is never retried automatically.

Use it at your own risk.

## Build it yourself

You need JDK 17 or newer and the Android SDK (platform 37).

```bash
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

The APK ends up in `app/build/outputs/apk/release/`. It is signed with the debug key of your own computer, so Android won't install it over an APK from Releases. Uninstall that one first. This also deletes your rides, so export them before you do.

The app is written in Kotlin with Jetpack Compose. The Bluetooth protocol is in `protocol/`, the connection in `ble/` and the rules for the automatic lock in `lock/`.

Want to help? See [CONTRIBUTING.md](CONTRIBUTING.md). The changes per version are in the [changelog](CHANGELOG.md).

## Credits and license

FlexMate builds on [Erup](https://github.com/ouihq/Erup) by ouihq, an iOS app for the Pure Flex. The protocol and ride detection come from there. Thank you!

Fonts: [Exo 2](https://github.com/googlefonts/Exo-2.0) and [Montserrat](https://github.com/JulietaUla/Montserrat) (SIL Open Font License 1.1). Icons: [Lucide](https://lucide.dev) (ISC). Map: OpenFreeMap, © OpenMapTiles, data © OpenStreetMap contributors.

License: [GPL-3.0](LICENSE). The licenses of the fonts and icons are in [`licenses/`](licenses).
