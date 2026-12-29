# Dev Toolbelt: plugin de ADB para Android Studio e IntelliJ IDEA

[English](README.md) · **Español**

[![Compilación](https://github.com/gtamayoc/plugin-android-studio/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/gtamayoc/plugin-android-studio/actions/workflows/build.yml)
[![Versión](https://img.shields.io/github/v/release/gtamayoc/plugin-android-studio)](https://github.com/gtamayoc/plugin-android-studio/releases/latest)
[![Licencia: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Dev Toolbelt es un **plugin de ADB para Android Studio e IntelliJ IDEA**, de código abierto. Conecta dispositivos Android
por Wi-Fi, controla tu app, gestiona sus permisos e instala o extrae archivos APK sin escribir comandos de `adb` ni salir
del IDE.

- [Funciones](#funciones)
- [Requisitos](#requisitos)
- [Instalación](#instalación)
- [Uso](#uso)
- [Solución de problemas](#solución-de-problemas)
- [Compilar desde el código](#compilar-desde-el-código)
- [Añadir un módulo](#añadir-un-módulo)
- [Contribuir](#contribuir)
- [Licencia](#licencia)

## Funciones

### Servidor ADB y depuración inalámbrica

- Comprobar si el servidor ADB está activo y reiniciarlo con un clic.
- Conectar un dispositivo por Wi-Fi o emparejarlo con un código (Android 11+).
- Pasar un dispositivo USB a Wi-Fi automáticamente.
- Guardar dispositivos y reconectarlos al abrir el IDE o al reiniciar el servidor.
- Ocultar de la lista los dispositivos que no usas y restaurarlos después.
- Los dispositivos solo se consultan periódicamente mientras la ventana está visible.

### Control de la app

- Iniciar, reiniciar, detener, borrar datos y desinstalar.
- Iniciar o reiniciar la app a la espera del depurador.
- Conceder o revocar todos los permisos en tiempo de ejecución de tu app, sin cambiar los de otras.
- Detectar el paquete del proyecto abierto, usar la app en primer plano o elegir una instalada.
- Abrir la página de la app en los ajustes de Android y consultar su uso de memoria (`dumpsys meminfo`).
- Instalar un APK desde el disco o extraer una app instalada a la carpeta del proyecto, con todos sus archivos APK.

### Control del dispositivo

- Pulsar Atrás, Inicio, Recientes o Encendido, activar la pantalla y escribir texto en el campo activo.
- Activar o desactivar el Wi-Fi, los datos móviles y el modo avión.
- Desactivar o restaurar las animaciones del sistema para agilizar las pruebas de interfaz.
- Restablecer el tamaño y la densidad de la pantalla.
- Guardar una captura de pantalla en la carpeta del proyecto y reiniciar el dispositivo.

Los comandos se ejecutan en segundo plano, y la consola integrada muestra cada uno con su salida. Conserva las últimas
500 entradas.

## Requisitos

- Uno de estos IDE, versión 2023.3 o posterior (build 233+):

  | IDE | Proyectos Android | Versiones comprobadas con JetBrains Plugin Verifier |
  |---|---|---|
  | Android Studio | Nativos, Kotlin Multiplatform, Flutter | 2023.3 y 2026.2 |
  | IntelliJ IDEA | Nativos, Kotlin Multiplatform, Flutter | 2023.3, 2024.3, 2026.1 y 2026.3 |
  | Rider | .NET MAUI | 2023.3 y 2026.3 |
  | WebStorm | React Native | 2023.3 y 2026.3 |

  Los demás IDE de JetBrains, como PyCharm, PhpStorm, GoLand o CLion, están en espera: por ahora el plugin es solo para
  Android y no se comprueba en ellos. Solo usa la parte común de la plataforma, así que puede funcionar.
- `adb`, incluido en las Platform-Tools del SDK de Android. El plugin usa el primero que encuentra, en este orden:
  1. La ruta indicada en **Settings → Tools → Dev Toolbelt → ADB**.
  2. La carpeta predeterminada del SDK de Android en tu sistema operativo.
  3. Las variables de entorno `ANDROID_HOME`, `ANDROID_SDK_ROOT` o `ANDROID_SDK`.
  4. El `PATH` del sistema.

## Instalación

1. Descarga `dev-toolbelt-1.2.2.zip` de [Releases](https://github.com/gtamayoc/plugin-android-studio/releases) o [compílalo](#compilar-desde-el-código).
2. En el IDE, abre **Settings → Plugins**.
3. Pulsa el engranaje ⚙ → **Install Plugin from Disk...** y elige el archivo `.zip`.
4. Reinicia el IDE si te lo pide.

## Uso

La interfaz del plugin está en inglés.

| Dónde | Qué ofrece |
|---|---|
| Ventana **Dev Toolbelt**, a la derecha | Dispositivos, acciones sobre la app y consola |
| **Tools → Dev Toolbelt → ADB** | Todas las acciones, agrupadas en submenús |
| `Ctrl+Alt+Shift+A` (`Cmd+Alt+Shift+A` en macOS) | Menú emergente con las acciones más habituales |
| **Settings → Tools → Dev Toolbelt → ADB** | Ruta de `adb`, intervalo de sondeo y dispositivos guardados |

### Conectar un dispositivo por Wi-Fi

**Con cable USB:** selecciona el dispositivo en la tabla y pulsa **USB → Wi-Fi**. Cuando se conecte, retira el cable.

**Sin cable (Android 11+):**

1. En el dispositivo, abre **Opciones para desarrolladores → Depuración inalámbrica → Vincular dispositivo con código de
   sincronización**.
2. En el IDE, pulsa **Connect Wi-Fi...**, abre la pestaña **Pair (Android 11+)** y escribe la dirección IP, el puerto y el
   código.
3. Vuelve a la pestaña **Connect & History** y conéctate con el puerto que aparece en la pantalla principal de
   **Depuración inalámbrica**. No es el mismo que el de emparejamiento.

### Elegir la app

**Target Package** es la app sobre la que actúan los botones y los menús. Cada proyecto conserva la suya. Escríbela o usa
uno de estos botones:

| Botón | Paquete |
|---|---|
| **Detect** | El del proyecto abierto o su variante instalada, como `.debug` |
| **Current App** | La app en primer plano |
| **From Device...** | Una de las apps instaladas |

Si el paquete no está instalado, pero sí una de sus variantes, el plugin usa la variante.

### Acciones que piden confirmación

- Desinstalar una app, siempre.
- Borrar los datos de una variante, si no es el paquete que pediste.
- Reiniciar el dispositivo.
- Desactivar el Wi-Fi en un dispositivo conectado por Wi-Fi.

Borrar los datos del paquete que pediste no pide confirmación.

### Archivos APK extraídos

Una app con un solo APK se guarda como `<paquete>_base.apk`. Una con varios, como las instaladas desde Google Play, se
guarda en la carpeta `<paquete>_apk`. **Install APK...** instala un solo archivo, así que instálalos desde un terminal en
esa carpeta, con el comando que muestra el aviso:

```bash
adb install-multiple base.apk split_config.es.apk
```

## Solución de problemas

| Problema | Qué probar |
|---|---|
| «ADB binary not found» | Indica la ruta en **Settings → Tools → Dev Toolbelt → ADB** y pulsa **Test ADB Path**. |
| El dispositivo no aparece | Acepta el aviso de depuración USB en el dispositivo. Si lo ocultaste, pulsa **Unhide Devices**. |
| «does not answer» al conectar | El dispositivo no está en la red del equipo. Enciende su Wi-Fi y comprueba su dirección IP. |
| «port ... is closed» al conectar | Activa **Depuración inalámbrica**. Si solo cambió el puerto, el plugin lo busca y lo guarda. |
| El dispositivo rechaza la conexión | Acepta el aviso en su pantalla o vuelve a emparejarlo en **Pair (Android 11+)**. |
| No se detecta el paquete de la app | Escríbelo en **Target Package**, o usa **Current App** o **From Device...**. **Detect** lee archivos de Gradle y manifiestos de Android, así que no encuentra el paquete de un proyecto de .NET MAUI. |
| No se envía un texto | El comando `input text` de Android solo admite letras latinas sin acentos, cifras y símbolos comunes. |
| El modo avión no cambia | El comando necesita Android 9 o posterior. |
| Se omiten algunos permisos | Android solo permite que `adb` cambie los permisos en tiempo de ejecución. |

## Compilar desde el código

Necesitas JDK 17.

```bash
git clone https://github.com/gtamayoc/plugin-android-studio.git
cd plugin-android-studio
./gradlew check buildPlugin
```

En Windows, usa `gradlew.bat check buildPlugin`. `check` ejecuta los tests y `buildPlugin` genera el paquete:

```
build/distributions/dev-toolbelt-1.2.2.zip
```

Para probar el plugin en una instancia aparte del IDE, ejecuta `./gradlew runIde`. Para comprobar la compatibilidad,
consulta [CONTRIBUTING.md](CONTRIBUTING.md#check-compatibility) (en inglés).

## Añadir un módulo

Dev Toolbelt se organiza en módulos: cada uno añade una pestaña a la ventana. ADB es el primero.

1. Crea una clase que implemente
   [`ToolboxModule`](src/main/kotlin/io/github/gtamayoc/devtoolbox/core/ToolboxModule.kt), con `displayName` y
   `createPanel`.
2. Regístrala en [`plugin.xml`](src/main/resources/META-INF/plugin.xml):

   ```xml
   <extensions defaultExtensionNs="io.github.gtamayoc.devtoolbox">
       <module implementation="tu.paquete.MiModulo"/>
   </extensions>
   ```

3. Si tiene menú, añade su grupo dentro de `io.github.gtamayoc.devtoolbox.Menu`.
4. Si tiene ajustes, declara una página con `parentId="io.github.gtamayoc.devtoolbox"`.

`PluginXmlTest` comprueba que todas las clases citadas en `plugin.xml` existan.

## Contribuir

Los informes de fallos y las pull requests son bienvenidos. Lee antes [CONTRIBUTING.md](CONTRIBUTING.md) y, para informar
de una vulnerabilidad, [SECURITY.md](SECURITY.md). Los cambios están en [CHANGELOG.md](CHANGELOG.md). Estos documentos
están en inglés.

## Licencia

Distribuido bajo la [licencia MIT](LICENSE). La versión de JetBrains Marketplace tiene además un
[acuerdo de usuario](EULA.md), en inglés, con las mismas condiciones.

Android y Android Studio son marcas de Google LLC. IntelliJ IDEA, Rider, WebStorm y los demás
IDE de JetBrains son marcas de JetBrains s.r.o. Este proyecto no está afiliado a ninguna de las dos empresas.
