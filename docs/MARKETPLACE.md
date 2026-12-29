# Publish on JetBrains Marketplace

**English** · [Español](MARKETPLACE.es.md)

Steps to upload the first version of Dev Toolbelt by hand. For later versions, see
[PUBLISHING.md](PUBLISHING.md#publish-on-jetbrains-marketplace).

Copy the texts as they are: JetBrains requires the plugin page to be in English. Field names may differ slightly on the website.

- [Before you start](#before-you-start)
- [1. Account and vendor](#1-account-and-vendor)
- [2. Upload form](#2-upload-form)
- [3. Admin page](#3-admin-page)
- [4. Screenshots](#4-screenshots)
- [5. Review](#5-review)
- [6. After approval](#6-after-approval)

## Before you start

- [ ] The version is in [Releases](https://github.com/gtamayoc/plugin-android-studio/releases). The first one to upload is
  **1.2.3**: versions before 1.2.2 have an email that does not work and that Marketplace would show.
- [ ] The ZIP downloaded from Releases was installed with **Settings → Plugins → ⚙ → Install Plugin from Disk...** and tried with a
  real device: connect, disconnect and reconnect.
- [ ] There is a contact email that works and can be public.
- [ ] The publisher has read [EULA.md](../EULA.md), an agreement in their name.
- [ ] The
  [approval guidelines](https://plugins.jetbrains.com/docs/marketplace/jetbrains-marketplace-approval-guidelines.html) were checked.

## 1. Account and vendor

1. Sign in to [JetBrains Marketplace](https://plugins.jetbrains.com/) with your JetBrains account.
2. Open your user menu and choose **Upload plugin**.
3. The first time, accept the Developer Agreement and create the vendor profile:

| Field | Value |
|---|---|
| Vendor name | `gtamayoc` |
| Vendor ID | `gtamayoc`. **It cannot be changed later** |
| Website | `https://github.com/gtamayoc/plugin-android-studio` |
| Email | The public contact email. The GitHub `noreply` address does not work |
| Trader / non-trader | Declared by the publisher, depending on whether this is a commercial activity |

## 2. Upload form

| Field | Value |
|---|---|
| Plugin file | `dev-toolbelt-1.2.3.zip`, downloaded from Releases |
| License | MIT |
| Source code URL | `https://github.com/gtamayoc/plugin-android-studio` |
| Tags | `Android`, `Debugging`, `Tools Integration` |
| Channel | Empty or `Stable` |

The name, description, icon, version and change notes are read from the ZIP.

## 3. Admin page

It opens after the upload.

| Field | Value |
|---|---|
| Developer EULA | `https://github.com/gtamayoc/plugin-android-studio/blob/main/EULA.md` |
| Issue tracker | `https://github.com/gtamayoc/plugin-android-studio/issues` |
| Documentation | `https://github.com/gtamayoc/plugin-android-studio#readme` |
| Source code | `https://github.com/gtamayoc/plugin-android-studio` |
| Getting Started | The text below |

```html
<ol>
  <li>Open the <b>Dev Toolbelt</b> tool window on the right side of the IDE.</li>
  <li>Connect a device with USB debugging turned on, or click <b>Connect Wi-Fi...</b> to connect over the network. On
  Android 11 or later, pair the device first in the <b>Pair (Android 11+)</b> tab with the code that the device shows.</li>
  <li>Select the device in the table and click <b>Detect</b> to find the package of the open project.</li>
  <li>Use the buttons to start, restart or stop the app, clear its data or change its permissions. The console shows every
  command with its output.</li>
</ol>
<p>The same actions are in <b>Tools | Dev Toolbelt | ADB</b> and in the popup that opens with <b>Ctrl+Alt+Shift+A</b>
(<b>Cmd+Alt+Shift+A</b> on macOS).</p>
<p>The plugin needs <code>adb</code>, included in the Android SDK Platform-Tools. If it is not found, set its path in
<b>Settings | Tools | Dev Toolbelt | ADB</b>.</p>
```

## 4. Screenshots

Add them in the **Media** section, in this order. They are in [`docs/images/marketplace/`](images/marketplace), measure 2560 × 1600
and use the dark theme of the IDE with made-up devices.

| File | Contents |
|---|---|
| [`1-tool-window.png`](images/marketplace/1-tool-window.png) | Full tool window: devices, actions and console |
| [`2-saved-connections.png`](images/marketplace/2-saved-connections.png) | Saved connections and reconnection |
| [`3-connect-wifi.png`](images/marketplace/3-connect-wifi.png) | Connect and pair over Wi-Fi |
| [`4-quick-menu.png`](images/marketplace/4-quick-menu.png) | Quick menu, opened with `Ctrl+Alt+Shift+A` |
| [`5-permissions.png`](images/marketplace/5-permissions.png) | Grant or revoke permissions |

If you replace them, keep the same aspect ratio in all of them, at least 1200 × 760 pixels, and no personal data, paths or real
networks.

## 5. Review

- JetBrains reviews every version by hand and does not guarantee a time. If there is no reply in 3 or 4 working days, write to
  marketplace@jetbrains.com.
- If they ask for a change, release another version with the steps in [PUBLISHING.md](PUBLISHING.md#release-a-version). The same
  version number cannot be uploaded again with other contents.
- The ZIP is not signed. JetBrains recommends signing it, but its documentation does not say that unsigned files are rejected. If
  they ask for it, [create a certificate](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html).

## 6. After approval

- [ ] Search for "Dev Toolbelt" in **Settings → Plugins → Marketplace** and install it from there.
- [ ] Add that way to install it, and the link to the plugin page, to `README.md` and `README.es.md`.
- [ ] Create the token to publish later versions: [PUBLISHING.md](PUBLISHING.md#publish-on-jetbrains-marketplace).
