# Publishing

Maintainer notes for the GitHub repository and JetBrains Marketplace. None of these commands runs automatically.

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

Replace `1.2.0` with the new version. The branches are explained in [CONTRIBUTING.md](../CONTRIBUTING.md#branches-and-commits).

1. Create the release branch: `git switch -c release/1.2.0 develop`.
2. Change `version` in `build.gradle.kts`, the ZIP file name in `README.md` and `README.es.md`, the example in
   `.github/ISSUE_TEMPLATE/bug_report.yml` and the version on this page.
3. In `CHANGELOG.md`, move the **Unreleased** changes to a section for the new version, and update the links at the end. The
   build uses that section as the plugin's change notes. Write a single list under each heading: the build leaves out any
   list after the first one.
4. Run `./gradlew check buildPlugin verifyPlugin`, install the ZIP from disk and try it with a real device. Commit.
5. Merge the branch, tag the version and publish everything at once:

   ```bash
   git switch main
   git merge --no-ff release/1.2.0
   git tag -a v1.2.0 -m "Dev Toolbelt 1.2.0"
   git switch develop
   git merge --no-ff main
   git branch -d release/1.2.0
   git push --atomic origin main develop v1.2.0
   ```

6. On `main`, run `./gradlew buildPlugin`. On GitHub, open **Releases → Draft a new release**, choose the `v1.2.0` tag, paste
   the changelog section and attach `build/distributions/dev-toolbelt-1.2.0.zip`. With GitHub CLI:

   ```bash
   gh release create v1.2.0 build/distributions/dev-toolbelt-1.2.0.zip --title "Dev Toolbelt 1.2.0"
   ```

## Publish on JetBrains Marketplace

The first version must be uploaded by hand. JetBrains reviews every upload; if there is no reply in 3 or 4 working days, write
to marketplace@jetbrains.com.

1. Sign in to [JetBrains Marketplace](https://plugins.jetbrains.com/), accept the Developer Agreement and create a vendor
   profile. Its website and email must work, so do not use the GitHub `noreply` address there.
2. In the user menu, choose **Upload plugin** and select the ZIP of the release.
3. Choose the MIT license and link the source code, add tags and leave the channel as stable.

Check the [approval guidelines](https://plugins.jetbrains.com/docs/marketplace/jetbrains-marketplace-approval-guidelines.html)
first. The name must be unique, have up to 30 characters and not include JetBrains product names.

Later versions can be published with `./gradlew publishPlugin`. The build reads the credentials from environment variables;
never write them in a file of the repository:

| Variable | Contents |
|---|---|
| `PUBLISH_TOKEN` | Token created in [My Tokens](https://plugins.jetbrains.com/author/me/tokens) |
| `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, `PRIVATE_KEY_PASSWORD` | [Signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html) certificate and key. Without them, the ZIP is not signed |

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
