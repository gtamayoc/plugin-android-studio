# Security policy

## Supported versions

Only the latest version receives security fixes.

## Report a vulnerability

Do not open a public issue. Use
[GitHub's private vulnerability reporting](https://github.com/gtamayoc/plugin-android-studio/security/advisories/new) and
include:

- The affected version of the plugin and the IDE.
- The steps to reproduce the problem.
- What an attacker could achieve.

This is a volunteer project, so there is no guaranteed response time. Please allow time for a fix before you publish the
details.

## Check a download

GitHub Actions builds each release and signs a proof of its origin. To check a ZIP with [GitHub CLI](https://cli.github.com/):

```bash
gh attestation verify dev-toolbelt-1.2.2.zip --repo gtamayoc/plugin-android-studio
```

## What the plugin accesses

- It runs the `adb` found on your computer. It does not download any executables.
- It connects only to your local ADB server and to the addresses you choose. It does not collect or send usage data.
- If the debugging port of an address is closed, it looks for the current one: it tries port 5555 and ports 32768 to 60999 of
  that address, for about a minute at most. This happens when you connect to a device, reconnect the saved ones or switch one
  from USB to Wi-Fi, and after **Restart Server** for the devices with auto-reconnect. Opening a project does not start it.
- It stores its settings in the IDE's `devToolboxAdb.xml` file: `adb` path, saved devices (name, IP address and port),
  hidden devices, and the package used in each project. It does not store pairing codes.
