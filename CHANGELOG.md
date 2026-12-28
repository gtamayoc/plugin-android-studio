# Changelog

All notable changes to Dev Toolbox are listed here. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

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

[Unreleased]: https://github.com/gtamayoc/plugin-android-studio/commits/main
[1.0.0]: https://github.com/gtamayoc/plugin-android-studio/commits/main
