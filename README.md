## Usage

A charging screen for Android: a clock, the next calendar events and the messages that need attention, while the phone rests on a charger or stand.

## Structure

```
cues
├── .github
│   ├── scripts
│   └── workflows
├── app
├── store
├── licenses
├── AGENTS.md
└── PRIVACY.md
```

- **scripts** - the walkthrough that drives the app through every screen in an emulator, and its pass or fail check.
- **workflows** - every change to `main` is built and tested on Android 14 and 16, and published as a release when both pass.
- **app** - the app itself.
- **store** - Google Play: the steps to publish, the listing text, the form answers and the pictures.
- **licenses** - the licence of the font used in the store banner.
- **PRIVACY.md** - the privacy policy: Cues works entirely on the phone and has no internet access.

## Install

- **Download** - get `Cues.apk` from the latest release. `Google-Play-Cues.aab` is for Google Play; a phone cannot install it.
- **Samsung** - turn off Auto Blocker (Settings > Security and privacy) while installing.
- **Play Protect** - may block the install, as the app reads notifications: pause "Scan apps with Play Protect", install, switch it back on.
- **Setup** - opening by itself needs notification access and appear on top; calendar, battery and exact timer alerts are optional.
- **Greyed out** - a notification access switch that cannot be tapped: Settings > Apps > Cues, three dots, "Allow restricted settings".
- **Dockby** - the app's old name. Cues is a different app to the phone: uninstall Dockby and set Cues up again.
- **Results** - each build's screenshots, test results and APK are on the `ci-build-output` branch.

## References

- [Latest release](https://github.com/therepos/cues/releases/latest)
- [Privacy policy](PRIVACY.md)
- [Google Play steps](store/GOOGLE-PLAY.md)
