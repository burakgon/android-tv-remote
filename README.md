# Glide

A touchpad for Android displays that runs in your phone’s browser. Glide serves the remote from the display itself. After setup, you can turn off your computer and disconnect ADB.

[Download the signed APK](https://github.com/burakgon/android-tv-remote/releases/latest/download/Glide-1.1.0.apk) · [Releases](https://github.com/burakgon/android-tv-remote/releases)

<p align="center">
  <img src="docs/touchpad.png" width="31%" alt="Glide touchpad with Android navigation and media buttons">
  <img src="docs/dpad.png" width="31%" alt="Directional pad with a central OK button">
  <img src="docs/keyboard.png" width="31%" alt="Phone text entry while a field is focused on the display">
</p>

## Set up the display

Glide needs Android 11 or newer, a browser with Pointer Events and WebSockets, and a trusted local network. It works on regular Android displays as well as devices with TV launchers. No root access is required.

1. Install the APK on the display and open **Glide**.
2. Enable **Glide** under **Accessibility**. On some Android versions you may need to allow restricted settings for the sideloaded app in its App info menu.
3. Enable **Glide Keyboard** in the on-screen keyboard list. Leave your regular keyboard selected.
4. Connect your phone to the same network and scan the QR code, or open the address shown in the corner of the display. There is no pairing code.
5. Tap **Home** on the phone. Save the remote’s address as a bookmark or home screen shortcut.

### Install with ADB

If you have no remote, use a computer already authorized for debugging on the display. From this repository, with Android platform tools on your PATH, run the following command with the path to the downloaded APK.

```sh
./scripts/install.sh ~/Downloads/Glide-1.1.0.apk
```

The script installs the app, opens setup, enables Glide Keyboard and adds Glide to the enabled accessibility services. It preserves other enabled services. Set `ANDROID_SERIAL` first if more than one device is connected.

Glide keeps its address in a translucent label in a bottom corner of the screen, above every app. Touches pass through it. The label follows network changes and disappears while the display is offline.

## Use the touchpad

| Gesture | Result |
| --- | --- |
| Slide one finger | Move the pointer. Small movements give fine control and faster swipes cover more of the screen. |
| Tap | Click at the pointer position |
| Hold, then slide | Drag |
| Hold still | Long press |
| Slide two fingers | Scroll vertically or horizontally over the item under the pointer |
| Tap with two fingers | Go back |

Switch to **D-pad** for apps that use directional focus. Hold a direction or a volume key to repeat. Tap the speaker to mute. Open **•••** for pointer speed, supported haptics, track controls, notifications, quick settings, sleep, wake and the power menu. Wake requires the display to stay connected to the network during standby. It cannot power on a shut-down device.

## Type from your phone

When a browser connects, Glide temporarily switches to its input method. Select a text field on the display and the browser focuses a text bar. If your browser requires a user gesture to show the keyboard, tap that bar. The keyboard button reopens it. **Test keyboard** in the display app lets you try this without opening another app.

Glide sends new text, deletions and editor actions to the active field. The display never sends the original contents of a field to the phone. Apps with custom keypads that do not expose an Android input connection may need the touchpad or D-pad.

Switching away from the remote or closing it disconnects that browser. After the last connection closes, Glide restores the previous keyboard. If a connection drops abruptly, allow a few seconds for the socket to time out.

## After a restart

Android starts the enabled accessibility service again after boot and user unlock. The service owns the local server and the address label. No computer, browser tab on the TV, cloud account or permanent ADB session is required.

- If the address changes, open the new one from the corner of the display. A DHCP reservation on your router can keep the address, and your bookmark, stable.
- If the page is unreachable, check that the devices can reach each other on the LAN, port 8765 is available and Glide is enabled in Accessibility. Guest networks may isolate clients.
- If your firmware stops background apps, allow Glide to run at startup and exempt it from the vendor’s battery restrictions. A force-stop or disabled accessibility service can require manual reactivation.

## Privacy and access

**Use Glide only on a trusted private network.** There is no pairing or password, so anyone on the same network can open the address and control the display. The local HTTP and WebSocket connection is unencrypted, and anyone able to intercept it could see typed text. Avoid sensitive input and never expose port 8765 to the internet.

The server only answers clients with a private address and rejects control connections started by other websites. To stop all access, turn off Glide in Accessibility.

Glide uses Android accessibility gestures, pointer and address overlays and system actions. It does not request access to the screen’s view hierarchy. The browser assets ship inside the APK. There are no external scripts, analytics or hosted services.

## Build and test

Use JDK 17, Android SDK 36 with Build Tools 36.0.0, and Node.js 22.12 or newer. Set `ANDROID_HOME` or create a local `local.properties` with `sdk.dir`.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
node --test tests/*.test.mjs
./scripts/install.sh
```

The default install command uses the debug APK. A debug build cannot update a release installation signed by another key. Use a separate test device or emulator to keep your existing setup.

The Android app is written in Kotlin. The Ktor server and WebSocket endpoint live in `RemoteServer.kt`. `RemoteService.kt` manages browser sessions, the pointer, the address label and the input method. The standalone browser UI and touch gesture recognizer are in [assets](app/src/main/assets).

### Check a pointer change on a device

Before releasing a change to the pointer or the address label, test a tap in **another app** with the cursor visible, then one directly on the label. Android can accept touches inside Glide and block them over other apps. [The tap test](tests/android-tap.mjs) uses a search field in Android Settings. It requires a test display with a search box on the Display settings page and Glide Keyboard enabled.

[The lag test](tests/android-lag.mjs) sends moves as fast as a 120 Hz phone and fails if the pointer falls behind. Run it on the display with the highest resolution you have, because an emulator or a small screen can hide the problem. See the file headers for setup.
