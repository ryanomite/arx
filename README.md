# Arx

Arx is an Android app that blocks selected apps from opening on the device. It is designed to make spur-of-the-moment app access harder by combining two Android mechanisms:

- An Accessibility Service watches for foreground app changes.
- A Device Admin receiver adds uninstall friction so the app cannot be casually removed from Settings.

When a blocked package is detected, Arx immediately launches a blocking screen. The blocking screen is intentionally minimal and only offers a way to go Home.

## How it works

Arx keeps an append-only list of blocked package names, such as `com.facebook.katana`. Packages can be added from the UI, but the app does not provide any removal flow.

At runtime, the Accessibility Service receives window-state change events and checks whether the foreground package is on the blocked list. If it is, Arx opens a full-screen blocking activity on top of the blocked app.

Device Admin is included to make uninstalling the app more difficult without first disabling admin in Settings. This is not the same as Device Owner and does not make the app impossible to remove, but it does add a meaningful step.

## Limitations

Arx is intended as a friction tool, not a perfect enforcement layer.

- The Accessibility Service can still be disabled by someone who knows where to look in Settings.
- The app can still be removed with ADB.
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
4. Add packages to the blocked list.

## Project branding

Arx uses a lime green and white visual identity with a Roman gate icon to represent a hardened entry point. The UI uses a modern sans-serif style.
