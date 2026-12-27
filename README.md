# Fuel Log

A free Android app that works out your real mileage, even if you never fill the tank. No ads, no accounts, no tracking, and it works offline.

**Website: [carhome.bytanmay.com/fuel-log](https://carhome.bytanmay.com/fuel-log)**, with how it works, step by step, and a mileage calculator to try.

Pay a fixed amount at the pump, type the odometer reading, the amount and the price, and Fuel Log does the rest.

- Exact mileage without filling up: tick "Fuel light was on" when it is, and Fuel Log measures the fuel used between two such refuels
- Litres worked out from the amount and the price per litre
- Charts for mileage, monthly spending, distance and fuel prices
- Several vehicles, compared side by side
- Service reminders by distance or time, and alerts before insurance and other documents expire
- Other costs too: service, tyres, parking and tolls, for your true cost per km
- Sync with a second device directly over Wi-Fi or a hotspot, without internet
- Backup to a file, automatic weekly backup, and CSV export
- Petrol + CNG cars: log both fuels, with CNG mileage in km/kg and one cost per km
- Import your old refuels and costs from Fuelio
- Phones and car displays, wide and upright
- English and Hindi, light and dark

Fuel Log works by itself. If your car has an Android display, **[Car Home](https://github.com/mrtanmaypandey/car-home)** is a separate home screen app that can show your fuel left, mileage and due dates.

## Video

[![Play the video: My Car Screen Was Terrible. Here's How I Fixed It](https://i.ytimg.com/vi/Q1OTPQ7tX4A/maxresdefault.jpg)](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=57s)

▶ **[Watch on YouTube](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=57s)** (in Hindi, from the part about Fuel Log).

Jump to: [how many km of petrol are left](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=480s), [syncing the phone and the car](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=516s), [service and insurance reminders](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=639s).

## Install

You need Android 7.0 or newer. Distances are in km and fuel in litres, or kg for CNG.

1. Download the `.apk` file from [Releases](https://github.com/mrtanmaypandey/fuel-log/releases/latest).
2. Open it and allow installing from that source when asked.

Problems or ideas? Open an [issue](https://github.com/mrtanmaypandey/fuel-log/issues).

## Privacy

Everything stays on your device unless you sync, share or export it. See [PRIVACY.md](PRIVACY.md).

## Build it yourself

You need the Android SDK (platform 36) and JDK 21. `./gradlew assembleDebug` makes a test version, and `./gradlew testDebugUnitTest` runs the tests.

## ☕ Support the Developer

If you find Fuel Log helpful, consider supporting its continued development:

[![Buy Me A Tea](https://img.shields.io/badge/Support-Buy%20Me%20A%20Tea-ffd500?style=for-the-badge&logoColor=black)](https://buymeatea.in/bytanmay)

## Licence

[MIT](LICENSE)
