# Arx

Arx is a simple Android app that blocks selected apps and settings from opening on the device. It is designed to make spur-of-the-moment app access harder by combining two Android mechanisms:

- An Accessibility Service watches for foreground app changes.
- A Device Admin receiver adds uninstall friction so the app cannot be casually removed from Settings.

When a blocked package or blocked Settings screen is detected, Arx immediately launches a blocking screen. 

## How it works

Arx keeps a list of blocked package names, such as `com.facebook.katana`, plus optional per-screen rules for Settings pages such as `VPN`, `Private DNS`, or `Accessibility` inside `com.android.settings`.

At runtime, the Accessibility Service receives window-state change events and checks both the foreground package and the visible window title. If a blocked app or blocked Settings screen is detected, Arx opens a full-screen blocking activity on top of it.

Arx also supports an optional password override. Once a 20+ character password is set, you can manually type it to unlock all blocks for 5 minutes. During that window, blocks can be removed and the password can be changed.

Device Admin is included to make uninstalling the app more difficult without first disabling admin in Settings. This is not the same as Device Owner and does not make the app impossible to remove, but it does add a meaningful step.

## Limitations

Arx is intended as a friction tool, not a perfect enforcement layer.

- The Accessibility Service can still be disabled by someone who knows where to look in Settings.
- The app can still be removed with ADB.
- Screen-specific blocking depends on the Settings page title text exposed through Accessibility events, so OEM-customized Settings apps may need custom keywords.
- The password override rejects paste-like input by clearing multi-character inserts, but this is still a heuristic rather than a cryptographic guarantee of human typing.
- This project does not use root, Device Owner, or enterprise MDM features.

## Build

This project is a standard Android Gradle app.

```bash
./gradlew assembleDebug
```

The debug APK will be written under `app/build/outputs/apk/debug/`.

## First-run setup

After installing the APK:

1. Open Arx.
2. Enable Device Admin when prompted.
3. Enable the Accessibility Service in Android settings.
4. Configure a private DNS or VPN that blocks the sites you want to avoid, for example one.one.one.one or OpenDNS.
5. Set that DNS or VPN as your device's always-on protection where supported.
6. In Arx, add the apps you want blocked.
7. In Arx, add blocked Settings screens for `VPN`, `Private DNS`, and `Accessibility`.
8. Set a 20+ character password so temporary overrides require a deliberate manual re-entry. 

## Suggested path

For a workable real-world setup:

1. Find a private DNS or VPN that blocks unwanted sites (like one-one-one-one or OpenDNS)
2. Configure the device to use that DNS or VPN in an always-on configuration.
3. Use Arx to block any relevant apps.
4. Use Arx to block the relevant Settings screens, especially `VPN`, `Private DNS`, and `Accessibility`.
5. Set a long password in Arx so disabling blocks requires a deliberate 5-minute override. For better accountability, store that password in a location that's not immediately accessible... so retrieving it requires some intent.
