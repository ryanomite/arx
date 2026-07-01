# Arx

Arx is a simple Android app that blocks selected apps and settings from opening on the device, and can also require selected apps to keep relaunching in the background if they stop running. It is designed to make spur-of-the-moment app access harder by combining two Android mechanisms:

- An Accessibility Service watches for foreground app changes.
- A Device Admin receiver adds uninstall friction so the app cannot be casually removed from Settings.

When a blocked package or blocked Settings screen is detected, Arx immediately launches a blocking screen.

## How it works

Arx keeps a list of blocked package rules, such as `com.facebook.katana` (exact) or wildcard patterns like `*torrent*` (`*` = any sequence, `?` = any single character). It also keeps a separate list of required package names that Arx will periodically attempt to relaunch if they are not running. It also supports optional per-screen rules for Settings pages such as `VPN`, `Private DNS`, or `Accessibility` inside `com.android.settings`.

At runtime, the Accessibility Service receives window-state change events and checks both the foreground package and the visible window title. If a blocked app or blocked Settings screen is detected, Arx opens a full-screen blocking activity on top of it.

For required apps, a foreground monitor service wakes up roughly once per minute, checks for required packages in running processes/services, and attempts to relaunch any package that is missing. This makes it possible to both block an app's interface and still keep it running in the background, such as a VPN agent.

Arx also supports an optional password override with a deliberate delay. Once a 20+ character password is set, manually typing it starts a 20-minute waiting period. After that delay completes, blocks are unlocked for 10 minutes and then auto-lock again.

The delayed unlock is intentional behavior for impulse control: if the waiting period is longer than the urge, the urge often passes before access is restored.

Device Admin is included to make uninstalling the app more difficult without first disabling admin in Settings. This is not the same as Device Owner and does not make the app impossible to remove, but it does add a meaningful step.

## Limitations

Arx is intended as a friction tool, not a perfect enforcement layer.

- The Accessibility Service can still be disabled by someone who knows where to look in Settings.
- The app can still be removed with ADB.
- Screen-specific blocking depends on the Settings page title text exposed through Accessibility events, so OEM-customized Settings apps may need custom keywords.
- The password override rejects paste-like input by clearing multi-character inserts, but this is still a heuristic rather than a cryptographic guarantee of human typing.
- Unlock timing state is kept in memory and is reset by process death/restart (including normal app restarts and device reboot).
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
7. In Arx, add any apps you want required to stay running in the background.
8. In both the Block and Require app pickers, you can either choose an installed app or use `Custom...` to type a package value manually for an app that is not installed yet.
9. In Block mode, custom values can be wildcard package patterns (for example `*torrent*`). In Require mode, use exact package names.
10. In Arx, add blocked Settings screens for `VPN`, `Private DNS`, and `Accessibility`.
11. Set a 20+ character password so overrides require deliberate manual re-entry plus a 20-minute delay before a 10-minute unlock window becomes active.

## Suggested path

For a workable real-world setup:

1. Find a private DNS or VPN that blocks unwanted sites (like one-one-one-one or OpenDNS)
2. Configure the device to use that DNS or VPN in an always-on configuration.
3. Use Arx to block any relevant apps.
4. Use Arx to require any helper apps that need to keep running in the background, such as a VPN client.
5. Use Arx to block the relevant Settings screens, especially `VPN`, `Private DNS`, and `Accessibility`.
6. Set a long password in Arx so disabling blocks requires a deliberate, delayed unlock. For better accountability, store that password in a location that's not immediately accessible so retrieving it requires intent.

## App icon

The launcher icon is a simple single-color key glyph to visually reinforce the idea of controlled access.

## Google Play release ($0.99) checklist

To publish this app as a paid app, complete these steps:

1. Create and verify a Google Play Developer account.
2. Create a new app in Play Console and set it as a paid app with price tier equivalent to $0.99 (pricing is managed by Google per region).
3. Generate a release signing key and configure Play App Signing.
4. Build a release AAB (`./gradlew bundleRelease`) and upload it to an internal testing track first.
5. Prepare store listing assets: app name, short/full description, icon, screenshots, feature graphic, and category.
6. Add a privacy policy URL and complete Data safety form.
7. Complete App content declarations, especially around Accessibility usage and core functionality disclosure.
8. Run pre-launch report and internal/closed testing; fix crashes/ANRs and policy warnings.
9. Set countries/regions and distribution, then submit for review.

## Is this app ready for Google Play?

Not fully ready yet. Core functionality is in place, but Play readiness requires additional release and compliance work:

- Policy/compliance: Accessibility apps are reviewed carefully; you need clear user disclosure, legitimate core use, and accurate declarations.
- Release setup: no release signing/release bundle pipeline documented yet.
- Store assets: screenshots, feature graphic, and polished listing copy are still needed.
- Legal/meta: privacy policy and Data safety submission are required before production rollout.
- Quality: run closed testing and verify behavior across OEM Settings variants before launch.

Practical recommendation: target an internal test build first, then closed testing, then production once policy and listing materials are complete.
