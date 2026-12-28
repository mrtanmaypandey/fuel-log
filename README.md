# Fuel Log

Fuel Log is a free Android app that works out your real mileage, even if you never fill the tank. It works offline and has no ads, accounts or tracking.

**Website: [carhome.bytanmay.com/fuel-log](https://carhome.bytanmay.com/fuel-log)** explains how it works and has a mileage calculator to try.

You pay a fixed amount at the pump, then type the odometer reading, the amount and the price. Fuel Log works out the litres. If the fuel light was on, tick that too. Fuel Log measures the fuel you used from one light to the next, so you get exact mileage without filling up.

- Charts for mileage, monthly spending, distance and fuel prices
- More than one vehicle, with a page to compare them
- Service reminders by distance or time, and alerts before insurance and other documents expire
- Service, tyres, parking and tolls, so you see the full cost per km
- Sync with a second device directly over Wi-Fi or a hotspot, without internet
- Backup to a file, automatic weekly backup, and CSV export
- Petrol + CNG cars: log both fuels, with CNG mileage in km/kg and one cost per km
- Import your old refuels and costs from Fuelio
- Runs on phones and car displays, in English and Hindi

You can use Fuel Log on its own. If your car has an Android display, my other app **[Car Home](https://github.com/mrtanmaypandey/car-home)** can show your fuel left, mileage and due dates on its home screen.

## Video

[![Play the video: My Car Screen Was Terrible. Here's How I Fixed It](https://i.ytimg.com/vi/Q1OTPQ7tX4A/maxresdefault.jpg)](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=57s)

▶ **[Watch on YouTube](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=57s)** (in Hindi, from the part about Fuel Log).

Jump to: [how many km of petrol are left](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=480s), [syncing the phone and the car](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=516s), [service and insurance reminders](https://www.youtube.com/watch?v=Q1OTPQ7tX4A&t=639s).

## Install

You need Android 7.0 or newer. Distances are in km and fuel in litres, or kg for CNG.

1. Download the `.apk` file from [Releases](https://github.com/mrtanmaypandey/fuel-log/releases/latest).
2. Open it and allow installing from that source when asked.

If you find a problem or have an idea, open an [issue](https://github.com/mrtanmaypandey/fuel-log/issues).

## Privacy

Everything stays on your device unless you sync, share or export it. See [PRIVACY.md](PRIVACY.md).

## Build it yourself

You need the Android SDK (platform 36) and JDK 21. `./gradlew assembleDebug` makes a test version, and `./gradlew testDebugUnitTest` runs the tests.

## ☕ Support the Developer

Fuel Log is free. If it helps you, you can donate any amount. It goes towards the Play Store and the tools I build with.

<a href="https://carhome.bytanmay.com/#donate"><img src="docs/button-donate.png" height="56" alt="Donate with UPI"></a>

The button opens my UPI ID and its QR code on the Car Home website.

## Licence

You can read this code, and use the official app for free, at work too. You can't sell Fuel Log, publish a copy of it, or make your own version from the code. The exact terms are in [LICENSE](LICENSE): PolyForm Strict 1.0.0, plus a permission to use the official app anywhere.

Versions up to 1.3.0 were released under the MIT licence and stay under it.

To suggest a change or report a problem, please open an [issue](https://github.com/mrtanmaypandey/fuel-log/issues).
