# Contributing to Dev Toolbox

Thank you for your interest. You can write issues and pull requests in English or Spanish.

## Before you start

- For a bug, [open an issue](https://github.com/gtamayoc/plugin-android-studio/issues/new/choose) with the steps to
  reproduce it.
- For a large change or a new module, open an issue first to agree on the approach.
- For a vulnerability, follow [SECURITY.md](SECURITY.md).

## Set up the project

You need JDK 17, with `JAVA_HOME` pointing to it. The first build downloads IntelliJ IDEA 2023.3, which takes up about
4 GB of disk space.

```bash
./gradlew check         # tests
./gradlew buildPlugin   # package in build/distributions
./gradlew runIde        # separate IDE with the plugin installed
```

On Windows, use `gradlew.bat`.

## Code layout

| Path | Contents |
|---|---|
| `src/main/kotlin/.../core` | Tool window, settings page and `ToolboxModule` extension point |
| `src/main/kotlin/.../adb/service` | ADB commands and device state |
| `src/main/kotlin/.../adb/actions` | Menu actions |
| `src/main/kotlin/.../adb/ui` | Panel and dialogs |
| `src/main/resources/META-INF/plugin.xml` | Plugin ID, name, description, menus and services |
| `build.gradle.kts` | Version, dependencies and supported IDE range |

## Guidelines

- **Do not run `adb` on the UI thread.** Use `AdbCommandExecutor.executeAsync` and return to the UI thread with
  `thenOnUiThread`. `executeSync` logs an error, and tests fail, if it is called there.
- **Test without a device.** `AdbPlatformTestCase` provides the real IDE services with a simulated `adb`.
- **Use only APIs available in 2023.3**, the oldest supported version. The project compiles against it.
- **Protect sensitive data.** The console shows every command, so hide any secret as the pairing code is hidden.
- Update `CHANGELOG.md` and both README files when a change affects users.

## Check compatibility

`verifyPlugin` runs JetBrains Plugin Verifier. By default it downloads IntelliJ IDEA 2023.3, 2024.3 and 2026.1, which need
several GB:

```bash
./gradlew verifyPlugin
```

To use IDEs that are already installed, pass their paths separated by `;` on Windows or `:` on macOS and Linux:

```bash
./gradlew verifyPlugin -PverifierIdePaths="/opt/android-studio:/opt/idea"
```

## Pull requests

1. Create a branch from `main`.
2. Make sure `./gradlew check buildPlugin verifyPlugin` passes.
3. Explain what changes and why, and complete the template.
