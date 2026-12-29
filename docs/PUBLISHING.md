# Publishing on GitHub

Maintainer notes for the public repository. None of these commands runs automatically.

## Repository description

> ADB plugin for Android Studio and IntelliJ IDEA: wireless debugging over Wi-Fi, app control, permissions, APK install and extract, screenshots and device tools without leaving the IDE.

## Topics

`android-studio-plugin` `intellij-plugin` `jetbrains-plugin` `intellij-idea` `android-studio` `adb` `android`
`android-development` `wireless-debugging` `apk` `developer-tools` `kotlin`

## Apply the description and topics

Requires [GitHub CLI](https://cli.github.com/) and `gh auth login`.

```bash
gh repo edit gtamayoc/plugin-android-studio \
  --description "ADB plugin for Android Studio and IntelliJ IDEA: wireless debugging over Wi-Fi, app control, permissions, APK install and extract, screenshots and device tools without leaving the IDE." \
  --add-topic android-studio-plugin,intellij-plugin,jetbrains-plugin,intellij-idea,android-studio,adb,android,android-development,wireless-debugging,apk,developer-tools,kotlin
```

Then turn on **Settings → Advanced Security → Private vulnerability reporting**: `SECURITY.md` links to it.

## Release a version

1. Change `version` in `build.gradle.kts`, and the ZIP file name in `README.md` and `README.es.md`.
2. In `CHANGELOG.md`, move the **Unreleased** changes to a section for the new version. The build uses that section as the
   plugin's change notes. Write a single list under each heading: the build leaves out any list after the first one.
3. Run `./gradlew check buildPlugin verifyPlugin`.
4. Commit and push, then create the release:

   ```bash
   gh release create v1.1.0 build/distributions/dev-toolbox-1.1.0.zip --title "Dev Toolbox 1.1.0"
   ```

## Rename the repository

GitHub redirects the old address, but update these references to `gtamayoc/plugin-android-studio`:

- `src/main/resources/META-INF/plugin.xml` (vendor URL)
- `README.md` and `README.es.md` (badges and `git clone`)
- `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`, `docs/PUBLISHING.md` and `docs/PENDING.md`
- `.github/ISSUE_TEMPLATE/config.yml`

Then update your local copy, replacing `NEW-NAME`:

```bash
git remote set-url origin https://github.com/gtamayoc/NEW-NAME.git
```
