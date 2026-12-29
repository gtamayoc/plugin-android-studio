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

## Protect the repository

Once, in **Settings**:

- **General → Releases:** turn on release immutability, so that nobody can replace a published ZIP.
- **Rules → Rulesets:** for `main` and `develop`, block force pushes and deletions.
- **Actions → General:** require actions to be pinned to a full-length commit SHA.

## Release a version

Replace `X.Y.Z` with the new version. The branches are explained in [CONTRIBUTING.md](../CONTRIBUTING.md#branches-and-commits).

1. Create the release branch: `git switch -c release/X.Y.Z develop`.
2. Change `version` in `build.gradle.kts`, the ZIP file name in `README.md`, `README.es.md` and `SECURITY.md`, and the
   example in `.github/ISSUE_TEMPLATE/bug_report.yml`.
3. In `CHANGELOG.md`, move the **Unreleased** changes to a section for the new version, and update the links at the end. That
   section becomes the plugin's change notes and the text of the release. Write a single list under each heading: the build
   leaves out any list after the first one.
4. Run `./gradlew check buildPlugin`, install the ZIP from disk and try it with a real device. Commit.
5. Push the branch with `git push origin release/X.Y.Z` and wait until the **Build** workflow passes. Then merge the branch, tag the version and publish everything at once:

   ```bash
   git switch main
   git merge --no-ff release/X.Y.Z
   git tag -a vX.Y.Z -m "Dev Toolbelt X.Y.Z"
   git switch develop
   git merge --no-ff main
   git push --atomic origin main develop vX.Y.Z
   git branch -d release/X.Y.Z
   git push origin --delete release/X.Y.Z
   ```

The tag starts the **Release** workflow. It checks that the tag is in `main` and matches the version, repeats the tests and the
compatibility checks, and creates the release with the ZIP. If a check fails, nothing is published.

Do not move or reuse a tag that has been pushed. If a published version has a problem, release a new one.

To push changes in `.github/workflows/`, the Git credential needs the `workflow` permission.

## Publish on JetBrains Marketplace

The first version must be uploaded by hand: follow [MARKETPLACE.md](MARKETPLACE.md), which has the text of each field and the
screenshots.

Later versions can be published with `./gradlew publishPlugin`. The build reads the credentials from environment variables;
never write them in a file of the repository:

| Variable | Contents |
|---|---|
| `PUBLISH_TOKEN` | Token created in [My Tokens](https://plugins.jetbrains.com/author/me/tokens) |
| `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, `PRIVATE_KEY_PASSWORD` | [Signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html) certificate and key. Without them, the ZIP is not signed |

## Rename the repository

GitHub redirects the old address, but update these references to `gtamayoc/plugin-android-studio`:

- `src/main/resources/META-INF/plugin.xml` (vendor URL)
- `README.md` and `README.es.md` (badges, downloads and `git clone`)
- `CHANGELOG.md`, `CONTRIBUTING.md`, `EULA.md`, `SECURITY.md`, `docs/PUBLISHING.md`, `docs/MARKETPLACE.md` and
  `docs/MARKETPLACE.es.md`
- `.github/ISSUE_TEMPLATE/config.yml`

Then update your local copy, replacing `NEW-NAME`:

```bash
git remote set-url origin https://github.com/gtamayoc/NEW-NAME.git
```
