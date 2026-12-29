# Dev Toolbelt: ADB plugin for Android Studio and IntelliJ IDEA

**English** · [Español](README.es.md)

[![Build](https://github.com/gtamayoc/plugin-android-studio/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/gtamayoc/plugin-android-studio/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/gtamayoc/plugin-android-studio)](https://github.com/gtamayoc/plugin-android-studio/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Dev Toolbelt is an open source **ADB plugin for Android Studio and IntelliJ IDEA**. Connect Android devices over Wi-Fi,
control your app, manage permissions and install or extract APK files without typing `adb` commands or leaving the IDE.

- [Features](#features)
- [Requirements](#requirements)
- [Installation](#installation)
- [Usage](#usage)
- [Troubleshooting](#troubleshooting)
- [Build from source](#build-from-source)
- [Add a module](#add-a-module)
- [Contributing](#contributing)
- [License](#license)

## Features

### ADB server and wireless debugging

- See whether the ADB server is running and restart it in one click.
- Connect to a device over Wi-Fi, or pair it with a code (Android 11+).
- Switch a USB device to Wi-Fi automatically.
- Save devices and reconnect them when the IDE opens or the server restarts.
- Hide devices you do not use from the list, and restore them later.
- Devices are queried periodically only while the tool window is visible.

### App control

- Start, restart, stop, clear data and uninstall.
- Start or restart the app waiting for the debugger.
- Grant or revoke all the runtime permissions of your app, without changing other apps.
- Detect the package of the open project, use the app in the foreground, or pick an installed one.
- Open the app's page in Android settings and inspect its memory usage (`dumpsys meminfo`).
- Install an APK from disk, or extract an installed app to the project folder with all its APK files.

### Device control

- Press Back, Home, Recents or Power, wake the screen, and type text into the focused field.
- Turn Wi-Fi, mobile data and airplane mode on or off.
- Disable or restore system animations for faster UI testing.
- Reset screen size and density.
- Save a screenshot to the project folder and reboot the device.

Commands run in the background, and the built-in console shows each one with its output. It keeps the last 500 entries.

## Requirements

- One of these IDEs, version 2023.3 or later (build 233+):

  | IDE | Android projects | Versions checked with JetBrains Plugin Verifier |
  |---|---|---|
  | Android Studio | Native, Kotlin Multiplatform, Flutter | 2023.3 and 2026.2 |
  | IntelliJ IDEA | Native, Kotlin Multiplatform, Flutter | 2023.3, 2024.3, 2026.1 and 2026.3 |
  | Rider | .NET MAUI | 2023.3 and 2026.3 |
  | WebStorm | React Native | 2023.3 and 2026.3 |

  The other JetBrains IDEs, such as PyCharm, PhpStorm, GoLand or CLion, are on standby: the plugin only covers Android for
  now, so it is not checked in them. It uses only the common part of the platform, so it may work.
- `adb`, included in the Android SDK Platform-Tools. The plugin uses the first one it finds, in this order:
  1. The path set in **Settings → Tools → Dev Toolbelt → ADB**.
  2. The default Android SDK folder for your operating system.
  3. The `ANDROID_HOME`, `ANDROID_SDK_ROOT` or `ANDROID_SDK` environment variables.
  4. The system `PATH`.

## Installation

1. Download `dev-toolbelt-1.2.2.zip` from [Releases](https://github.com/gtamayoc/plugin-android-studio/releases), or [build it](#build-from-source).
2. In the IDE, open **Settings → Plugins**.
3. Click the gear icon ⚙ → **Install Plugin from Disk...** and choose the `.zip` file.
4. Restart the IDE if it asks you to.

## Usage

| Where | What it offers |
|---|---|
| **Dev Toolbelt** tool window, on the right | Devices, app actions and console |
| **Tools → Dev Toolbelt → ADB** | All the actions, grouped in submenus |
| `Ctrl+Alt+Shift+A` (`Cmd+Alt+Shift+A` on macOS) | Popup with the most common actions |
| **Settings → Tools → Dev Toolbelt → ADB** | `adb` path, polling interval and saved devices |

### Connect a device over Wi-Fi

**With a USB cable:** select the device in the table and click **USB → Wi-Fi**. When it connects, unplug the cable.

**Without a cable (Android 11+):**

1. On the device, open **Developer options → Wireless debugging → Pair device with pairing code**.
2. In the IDE, click **Connect Wi-Fi...**, open the **Pair (Android 11+)** tab and enter the IP address, port and code.
3. Go back to the **Connect & History** tab and connect using the port shown on the main **Wireless debugging** screen. It
   is not the same as the pairing port.

### Choose the app

**Target Package** is the app that the buttons and menus act on. Each project keeps its own. Type it, or use one of these
buttons:

| Button | Package |
|---|---|
| **Detect** | The one in the open project, or its installed variant, such as `.debug` |
| **Current App** | The app in the foreground |
| **From Device...** | One of the installed apps |

If the package is not installed but one of its variants is, the plugin uses the variant.

### Actions that ask for confirmation

- Uninstalling an app, always.
- Clearing the data of a variant, if it is not the package you requested.
- Rebooting the device.
- Turning off Wi-Fi on a device connected over Wi-Fi.

Clearing the data of the package you requested does not ask for confirmation.

### Extracted APK files

An app with one APK is saved as `<package>_base.apk`. An app with several, such as those installed from Google Play, is
saved in the `<package>_apk` folder. **Install APK...** installs a single file, so install these from a terminal in that
folder, with the command shown in the notification:

```bash
adb install-multiple base.apk split_config.en.apk
```

## Troubleshooting

| Problem | What to try |
|---|---|
| "ADB binary not found" | Set the path in **Settings → Tools → Dev Toolbelt → ADB** and click **Test ADB Path**. |
| The device does not appear | Accept the USB debugging prompt on the device. If you hid it, click **Unhide Devices**. |
| "does not answer" when connecting | The device is not on the computer's network. Turn on its Wi-Fi and check its IP address. |
| "port ... is closed" when connecting | Turn on **Wireless debugging**. If only the port changed, the plugin finds it and saves it. |
| The device rejects the connection | Accept the prompt on its screen, or pair it again in **Pair (Android 11+)**. |
| The app package is not detected | Type it in **Target Package**, or use **Current App** or **From Device...**. **Detect** reads Gradle files and Android manifests, so it does not find the package of a .NET MAUI project. |
| Some text is not sent | Android's `input text` command only accepts unaccented Latin letters, digits and common symbols. |
| Airplane mode does not change | The command requires Android 9 or later. |
| Some permissions are skipped | Android only lets `adb` change runtime permissions. |

## Build from source

You need JDK 17.

```bash
git clone https://github.com/gtamayoc/plugin-android-studio.git
cd plugin-android-studio
./gradlew check buildPlugin
```

On Windows, use `gradlew.bat check buildPlugin`. `check` runs the tests and `buildPlugin` creates the package:

```
build/distributions/dev-toolbelt-1.2.2.zip
```

To try the plugin in a separate IDE instance, run `./gradlew runIde`. To check compatibility, see
[CONTRIBUTING.md](CONTRIBUTING.md#check-compatibility).

## Add a module

Dev Toolbelt is organized in modules: each one adds a tab to the tool window. ADB is the first.

1. Create a class that implements
   [`ToolboxModule`](src/main/kotlin/io/github/gtamayoc/devtoolbox/core/ToolboxModule.kt), with `displayName` and
   `createPanel`.
2. Register it in [`plugin.xml`](src/main/resources/META-INF/plugin.xml):

   ```xml
   <extensions defaultExtensionNs="io.github.gtamayoc.devtoolbox">
       <module implementation="your.package.MyModule"/>
   </extensions>
   ```

3. If it has a menu, add its group to `io.github.gtamayoc.devtoolbox.Menu`.
4. If it has settings, declare a page with `parentId="io.github.gtamayoc.devtoolbox"`.

`PluginXmlTest` checks that every class named in `plugin.xml` exists.

## Contributing

Bug reports and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) before you start, and
[SECURITY.md](SECURITY.md) to report a vulnerability. Changes are listed in [CHANGELOG.md](CHANGELOG.md).

## License

Released under the [MIT license](LICENSE). The version on JetBrains Marketplace also has an [end user agreement](EULA.md) with
the same terms.

Android and Android Studio are trademarks of Google LLC. IntelliJ IDEA, Rider, WebStorm and the other
JetBrains IDEs are trademarks of JetBrains s.r.o. This project is not affiliated with either company.
