<p align="center"><img src="docs/brand/logo.svg" width="96" alt="myPixelIMS logo: a phone handset with two signal arcs on a teal tile"></p>

# myPixelIMS

Turns on 4G calling (VoLTE), video calls and 5G for a Google Pixel in Kenya, without root, and keeps `*144#` and M-PESA working. Every change is checked within 90 seconds and undone automatically if the checks fail. Changes live in memory only, so a restart clears them; with "Re-apply after restart" on (the default), they come back once Shizuku is running and are checked again. Undo, or that switch off, makes the restart final.

Built for the Pixel 9 Pro on Android 17. It is a fork of [Pixel IMS](https://github.com/kyujin-cho/pixel-volte-patch) by Kyujin Cho, cut down and hardened. Thank you, Kyujin.

> **Status:** first build, not yet tested on a phone. The first signed release waits on the phone tests in [docs/T0.md](docs/T0.md). Do not install a build from this repository until a signed release appears under Releases.

## What it does

| | |
|---|---|
| Presets | Safaricom (639-02): VoLTE, video calls, 5G NSA, USSD over 3G/2G; check code `*144#`. Airtel (639-03) appears once its check code is confirmed on a phone. |
| Controls | 5 per SIM: 4G calling, video calls, Wi-Fi calling, 5G (NSA), and the USSD route that keeps `*144#` and M-PESA on 3G/2G. |
| Safety net | Write, then IMS registration, then the network's free balance code must answer, all within 90 seconds, or everything is undone. Then you make one call out, one in, one SMS, and open `*334#`. |
| Never written | Emergency, SMS, MMS, APN, carrier privileges or certificates. 13 keys are allowed; everything else is refused by the broker. |
| Privacy | No internet permission. Nothing leaves the phone. Nothing is backed up. |

## Install (once a signed release exists)

You need [Shizuku](https://github.com/RikkaApps/Shizuku/releases/latest) 13.6.0 or later, from RikkaApps on GitHub. The Google Play listing has lagged behind; 13.6.0 adds Android 16 QPR1 support and starting itself without root on a trusted Wi-Fi network, so a restart at home needs no tap.

1. Download `myPixelIMS-vX.Y.Z.apk` and its `.sha256` from **Releases**.
2. Check the file: `sha256sum -c myPixelIMS-vX.Y.Z.apk.sha256`.
3. Check the signing certificate: `apksigner verify --print-certs myPixelIMS-vX.Y.Z.apk`. The SHA-256 must equal:

   `SIGNING CERTIFICATE FINGERPRINT: published with the first release`

4. Install it: `adb install myPixelIMS-vX.Y.Z.apk`, or open the file on the phone. From a checkout, `scripts/install-first.sh vX.Y.Z` does steps 1 to 4.
5. Open myPixelIMS and follow the four setup steps.

The same fingerprint is shown in the app under **Settings > About**.

## How it works

Shizuku gives the app shell access. Only one small module, `:privileged`, may touch it. For each change it starts a short-lived instrumentation broker that holds two telephony permissions for at most 10 seconds, writes the allowlisted keys in memory only (never persistent), resets IMS on that SIM and exits. A foreground service runs the checks and rolls back on any failure, even with the screen off. The full design, threat table and 42 tests are in [docs/build-sheet.md](docs/build-sheet.md).

## Build

JDK 17 and the Android SDK (platform 37, build-tools 36.1.0).

```bash
./gradlew :core:test :app:lintRelease :app:assembleRelease
scripts/checks.sh app/build/outputs/apk/release/app-release-unsigned.apk
```

Release builds are unsigned. Signing happens only on the maintainer's laptop, from a signed tag ([DEPLOY.md](DEPLOY.md)).

## Support

myPixelIMS is free. If it helped: [Paystack](https://paystack.shop/pay/gachichio) (card or M-PESA), Lightning `gachichio@walletofsatoshi.com`, Bitcoin `bc1ptrd8ykgu046nkwjml4kvtke0vz6ga0cmhccmgkpspwuswrasjspqq6yfu6`.

## Licence

GPL-3.0-or-later, as upstream. See [LICENSE](LICENSE). Material icons under Apache-2.0.

---

Made with ❤️ by [Brian Gachichio](https://x.com/b_gachichio)
