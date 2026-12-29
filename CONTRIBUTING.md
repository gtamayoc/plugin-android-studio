# Contributing to Dev Toolbelt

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

## Branches and commits

The project follows [Gitflow](https://nvie.com/posts/a-successful-git-branching-model/):

| Branch | Contents | Starts from | Merges into |
|---|---|---|---|
| `main` | Published versions, each with its `vX.Y.Z` tag | | |
| `develop` | Changes for the next version | `main` | |
| `feature/<name>` | One feature or fix | `develop` | `develop` |
| `release/<version>` | Version number, changelog and final checks | `develop` | `main` and `develop` |
| `hotfix/<version>` | Urgent fix for a published version | `main` | `main` and `develop` |

Merge with `--no-ff`, so that the history shows each branch. Commit messages follow
[Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/), such as `feat(adb): ...` or `fix: ...`, and explain
why the change is needed.

## Check compatibility

`verifyPlugin` runs JetBrains Plugin Verifier. The IDEs are in `build.gradle.kts`, as a product code and a version:

- `androidIdes`: the ones used to develop for Android. They are always checked.
- `standbyIdes`: the other JetBrains IDEs, on standby because the plugin only covers Android for now. They are checked only
  when you ask for one. To activate one, move it to `androidIdes` and add it to the list in `.github/workflows/build.yml`.

Each IDE takes up several GB, so check one at a time:

```bash
./gradlew verifyPlugin -PverifierIde=WS-2026.3.2
```

Without `-PverifierIde`, it downloads all the IDEs in `androidIdes`.

To use IDEs that are already installed, pass their paths separated by `;` on Windows or `:` on macOS and Linux:

```bash
./gradlew verifyPlugin -PverifierIdePaths="/opt/android-studio:/opt/idea"
```

## Continuous integration

GitHub Actions runs the tests, builds the plugin and verifies each IDE on every pull request and on every push to `develop`
and `main`. When you change a workflow:

- Pin each action to the full hash of its commit, with the version in a comment. Dependabot updates both.
- Give each job only the permissions it needs.
- Pass values such as branch names or titles to scripts through `env`, never with `${{ }}` inside `run`.

## Pull requests

1. Create a `feature/<name>` branch from `develop`, and open the pull request against `develop`.
2. Make sure `./gradlew check buildPlugin` passes. GitHub Actions verifies the IDEs.
3. Explain what changes and why, and complete the template.
