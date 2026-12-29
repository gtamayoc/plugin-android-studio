# Changelog

All notable changes to Dev Toolbelt are listed here. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Fixed

- When `adb` kept an old announcement of a device whose port had changed, the current one could be ignored, and auto-reconnect
  failed when a project was opened. The plugin now tries every announced port, up to five.

## [1.2.3] - 2026-12-29

### Changed

- The search for the current debugging port stops after about a minute. A device that accepts connections on every port could
  make it last for hours.
- The security policy and the user agreement describe that search.

### Fixed

- When the plugin updated the port of a saved device and there was another entry with the new port, that entry was deleted with
  its name and its auto-reconnect setting. The device now keeps auto-reconnect, and the name if it did not have its own.

## [1.2.2] - 2026-12-29

### Changed

- The panel uses the borders and the divider of the IDE, and the device table takes the free space.

### Fixed

- In a narrow tool window, some buttons were cut off or hidden, such as **Restart Server**, **Keys** and **System**. They now
  move to the next line.
- Some menu entries lost the `&` of their name: "Wake & Unlock Device" was shown as "Wake  Unlock Device". They now say "and".

## [1.2.1] - 2026-12-29

### Added

- The plugin can be downloaded from [GitHub Releases](https://github.com/gtamayoc/plugin-android-studio/releases). GitHub builds,
  tests and attests each version.
- If a device is on the network but its debugging port has changed, the plugin looks for the current port, connects to it
  and updates the saved device. When a project is opened, it only uses the port that the device announces.
- A failed connection tells the reason and what to check: the device is not on the network, debugging is off, or the
  device rejects the connection. **Reconnect All Saved** and auto-reconnect say it for each device.

### Changed

- The plugin is now called **Dev Toolbelt**. It was Dev Toolbox, a name too close to other plugins. It updates the installed
  version and keeps your settings and saved devices.
- **Dev Toolbelt** is the first entry in the **Tools** menu.
- The empty device list explains how to make a device appear.

### Fixed

- Auto-reconnect did not work after **Restart Server** in Android Studio, which restarts the server again on its own and
  closes the new connections. The plugin now waits for it.
- Connecting to a device that did not answer was cut off after 15 seconds, before `adb` gave the reason.

## [1.2.0] - 2026-12-29

Tagged but not released, because a test failed on Linux. Its changes are in 1.2.1.

## [1.1.0] - 2026-12-29

### Changed

- Devices are queried periodically only while the **Dev Toolbox** window is visible, and once before each menu action.
  Opening a project runs `adb` only if there are saved devices with auto-reconnect.
- A new polling interval applies without restarting the IDE.
- The console no longer logs the periodic queries unless they fail. It keeps the last 500 entries and shows up to 200
  lines of each one.
- Clearing the data of an app asks for confirmation if the installed app is a variant of the requested one, such as
  `.debug`. This question and the one for uninstalling show the real package name.
- Rebooting a device, and turning off Wi-Fi on a device connected over Wi-Fi, ask for confirmation.
- Extracting an app copies all its APK files. If there are several, they go to a `<package>_apk` folder.
- Granting permissions takes two `adb` calls instead of one per permission, and the result tells granted, skipped and
  failed permissions apart.
- Looking for an installed variant takes one query instead of one per variant.
- **Test ADB Path** runs `adb version` instead of only checking that the file exists.
- The plugin warns once if the custom `adb` path is not valid, and says which `adb` it uses instead.
- ADB menu actions are available while the IDE is indexing.

### Fixed

- Revoking permissions reset those of every app on the device. It now changes only the chosen app.
- The menus in the tool window could act on the previously saved package instead of the one shown in **Target Package**.
- A project without a package could use the one chosen in another project.
- The chosen package was replaced if it was not installed on the current device.
- "Started" and "Killed" were shown even if Android reported an error or the app was not installed.
- A restart continued after its first step failed.
- Starting with the debugger waited until the command timed out.
- The app was not started correctly if it had several launcher icons.
- **Inspect Top Focused App** did not update **Target Package**, and did not work on Android 9 and earlier.
- An `applicationId` in a commented line was detected as the project package.
- The device list could look empty during an update, and requests made during an update were lost.
- Errors from `adb devices` were not shown.
- Devices found through **Wireless debugging** were treated as USB devices.
- Devices with the `no permissions` state were not recognized.
- Pairing saved the temporary pairing port as if it could be used to connect.
- **USB → Wi-Fi** could use the mobile data or VPN address, and ran on devices already connected over Wi-Fi.
- Underscores in device names were missing from the menus.
- Closing the airplane mode or animations dialog changed the setting. It now does nothing.
- On Android 8 and earlier, Wi-Fi was reported as changed when it was not.
- `%s` in the text sent to a device was typed as a space.
- Forms accepted invalid ports and pairing codes, and double-clicking an empty area of the table started a connection.
- Canceling one of the **Add Device...** dialogs saved the device anyway.
- Notifications did not show text between `<` and `>`.

### Security

- Package and permission names are validated before they are sent to the device shell, so a project file or an app
  cannot run commands on the device.

## [1.0.0] - 2026-12-28

First version.

### Added

- **Dev Toolbox** tool window with one tab per module, and an extension point to add new modules.
- ADB module with a tool window tab, a **Tools** submenu, a quick popup and a settings page.
- ADB server status and restart.
- Wireless debugging: connect, pair (Android 11+), switch from USB to Wi-Fi and reconnect saved devices.
- App actions: start, restart, stop, clear data, uninstall, permissions, debugger, memory usage and app settings.
- APK installation and extraction, with a 5-minute limit for large files.
- Device controls: hardware keys, text input, Wi-Fi, mobile data, airplane mode, animations, screen reset, screenshots
  and reboot.
- Support for Android Studio and IntelliJ IDEA 2023.3 and later.

### Security

- The Wi-Fi pairing code is hidden in the console, history and error messages.
- Text sent to the device is quoted, so the device shell does not interpret it.

[Unreleased]: https://github.com/gtamayoc/plugin-android-studio/compare/v1.2.3...develop
[1.2.3]: https://github.com/gtamayoc/plugin-android-studio/compare/v1.2.2...v1.2.3
[1.2.2]: https://github.com/gtamayoc/plugin-android-studio/compare/v1.2.1...v1.2.2
[1.2.1]: https://github.com/gtamayoc/plugin-android-studio/compare/v1.2.0...v1.2.1
[1.2.0]: https://github.com/gtamayoc/plugin-android-studio/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/gtamayoc/plugin-android-studio/compare/dec3085...v1.1.0
[1.0.0]: https://github.com/gtamayoc/plugin-android-studio/tree/dec3085
