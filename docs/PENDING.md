# Pending work

Maintainer notes for work that is ready but not published. Delete each section when it is done.

## Publish the continuous integration

**Status:** written and reviewed on 2026-12-28, but it has never run on GitHub. Nothing else depends on it.

**Why it is pending:** GitHub rejects any push that adds or changes a file in `.github/workflows/` unless the credential
has the `workflow` permission. The current one does not. Other pushes work.

Until then, run the same checks locally before each release:

```bash
./gradlew check buildPlugin verifyPlugin
```

### 1. Add the workflow

Use one of these options:

- **From the GitHub website:** create `.github/workflows/build.yml` on `main` with the content below.
- **With Git**, once the credential has the permission: `git cherry-pick ci-pendiente` on `main`, then `git push`.
  `ci-pendiente` is a local branch of the maintainer and already includes step 2.

```yaml
name: Build

on:
  push:
    branches: [main]
  pull_request:

permissions:
  contents: read

concurrency:
  group: ${{ github.workflow }}-${{ github.ref }}
  cancel-in-progress: true

jobs:
  build:
    name: Test, build and verify
    runs-on: ubuntu-latest
    timeout-minutes: 45
    steps:
      - name: Check out the code
        uses: actions/checkout@v7

      - name: Set up JDK 17
        uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: 17

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v6

      - name: Run the tests
        run: ./gradlew check

      - name: Build the plugin
        run: ./gradlew buildPlugin

      - name: Upload the plugin
        uses: actions/upload-artifact@v7
        with:
          name: dev-toolbelt
          path: build/distributions/*.zip
          if-no-files-found: error

      - name: Verify IDE compatibility
        run: ./gradlew verifyPlugin

      - name: Upload the reports
        if: failure()
        uses: actions/upload-artifact@v7
        with:
          name: reports
          path: build/reports
          if-no-files-found: ignore
```

### 2. Add the badge

In `README.md` and `README.es.md`, on the line above the license badge. Do it after step 1, or the badge appears broken:

```markdown
[![Build](https://github.com/gtamayoc/plugin-android-studio/actions/workflows/build.yml/badge.svg)](https://github.com/gtamayoc/plugin-android-studio/actions/workflows/build.yml)
```

### 3. Check the first run

- Open the **Actions** tab and confirm that every step passes.
- `verifyPlugin` downloads three IDEs of several GB each. If the runner has no disk space or time left, reduce the list in
  `pluginVerification` in `build.gradle.kts`, or move that step to a separate job.
- Check that the versions of the actions are still current.
