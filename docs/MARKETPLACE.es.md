# Publicar en JetBrains Marketplace

[English](MARKETPLACE.md) · **Español**

Pasos para subir a mano la primera versión de Dev Toolbelt. Las versiones siguientes se explican en
[PUBLISHING.md](PUBLISHING.md#publish-on-jetbrains-marketplace), en inglés.

Los textos en inglés de esta guía se copian tal cual: JetBrains pide que la página del plugin esté en inglés. Los nombres de los
campos pueden variar un poco en la web.

- [Antes de empezar](#antes-de-empezar)
- [1. Cuenta y proveedor](#1-cuenta-y-proveedor)
- [2. Formulario de subida](#2-formulario-de-subida)
- [3. Página de administración](#3-página-de-administración)
- [4. Capturas](#4-capturas)
- [5. Revisión](#5-revisión)
- [6. Después de la aprobación](#6-después-de-la-aprobación)

## Antes de empezar

- [ ] La versión está en [Releases](https://github.com/gtamayoc/plugin-android-studio/releases). La primera que se sube es la
  **1.2.3**: las anteriores a la 1.2.2 llevan un correo que no funciona y que Marketplace mostraría.
- [ ] El ZIP descargado de Releases se ha instalado con **Settings → Plugins → ⚙ → Install Plugin from Disk...** y se ha probado
  con un dispositivo real: conectar, desconectar y reconectar.
- [ ] Hay un correo de contacto que funciona y que puede ser público.
- [ ] Quien publica ha leído [EULA.md](../EULA.md): es un acuerdo a su nombre.
- [ ] Se han revisado los
  [criterios de aprobación](https://plugins.jetbrains.com/docs/marketplace/jetbrains-marketplace-approval-guidelines.html).

## 1. Cuenta y proveedor

1. Entra en [JetBrains Marketplace](https://plugins.jetbrains.com/) con tu cuenta de JetBrains.
2. Abre el menú de tu usuario y elige **Upload plugin**.
3. La primera vez, acepta el *Developer Agreement* y crea el perfil de proveedor (*vendor*):

| Campo | Valor |
|---|---|
| Vendor name | `gtamayoc` |
| Vendor ID | `gtamayoc`. **No se puede cambiar después** |
| Website | `https://github.com/gtamayoc/plugin-android-studio` |
| Email | El correo público de contacto. La dirección `noreply` de GitHub no sirve |
| Trader / non-trader | Lo declara quien publica, según si es una actividad comercial o no |

## 2. Formulario de subida

| Campo | Valor |
|---|---|
| Plugin file | `dev-toolbelt-1.2.3.zip`, descargado de Releases |
| License | MIT |
| Source code URL | `https://github.com/gtamayoc/plugin-android-studio` |
| Tags | `Android`, `Debugging`, `Tools Integration` |
| Channel | Vacío o `Stable` |

El nombre, la descripción, el icono, la versión y las notas de cambios se leen del ZIP.

## 3. Página de administración

Se abre al terminar la subida.

| Campo | Valor |
|---|---|
| Developer EULA | `https://github.com/gtamayoc/plugin-android-studio/blob/main/EULA.md` |
| Issue tracker | `https://github.com/gtamayoc/plugin-android-studio/issues` |
| Documentation | `https://github.com/gtamayoc/plugin-android-studio#readme` |
| Source code | `https://github.com/gtamayoc/plugin-android-studio` |
| Getting Started | El texto siguiente |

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

## 4. Capturas

Añádelas en la sección **Media**, en este orden. Están en [`docs/images/marketplace/`](images/marketplace), miden 2560 × 1600 y usan
el tema oscuro del IDE con dispositivos inventados.

| Archivo | Contenido |
|---|---|
| [`1-tool-window.png`](images/marketplace/1-tool-window.png) | Ventana completa: dispositivos, acciones y consola |
| [`2-saved-connections.png`](images/marketplace/2-saved-connections.png) | Conexiones guardadas y reconexión |
| [`3-connect-wifi.png`](images/marketplace/3-connect-wifi.png) | Conectar y emparejar por Wi-Fi |
| [`4-quick-menu.png`](images/marketplace/4-quick-menu.png) | Menú rápido, con `Ctrl+Alt+Shift+A` |
| [`5-permissions.png`](images/marketplace/5-permissions.png) | Conceder o revocar permisos |

Si las cambias, todas deben tener la misma proporción y al menos 1200 × 760 píxeles, y no mostrar datos personales, rutas ni redes
reales.

## 5. Revisión

- JetBrains revisa a mano cada versión y no garantiza un plazo. Si no responde en 3 o 4 días laborables, escribe a
  marketplace@jetbrains.com.
- Si pide un cambio, publica otra versión con los pasos de [PUBLISHING.md](PUBLISHING.md#release-a-version). No se puede volver a
  subir el mismo número con otro contenido.
- El ZIP no está firmado. JetBrains recomienda firmarlo, pero su documentación no dice que rechace los que no lo están. Si lo pide,
  [crea un certificado](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html).

## 6. Después de la aprobación

- [ ] Buscar «Dev Toolbelt» en **Settings → Plugins → Marketplace** e instalarlo desde ahí.
- [ ] Añadir esa forma de instalarlo y el enlace a la página del plugin en `README.md` y `README.es.md`.
- [ ] Crear el token para publicar las versiones siguientes:
  [PUBLISHING.md](PUBLISHING.md#publish-on-jetbrains-marketplace).
