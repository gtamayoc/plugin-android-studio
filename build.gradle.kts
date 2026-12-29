import org.jetbrains.changelog.Changelog
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("java")
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
    id("org.jetbrains.changelog") version "2.5.0"
}

group = "io.github.gtamayoc.devtoolbox"
version = "1.2.2"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Se compila contra la versión más antigua soportada (sinceBuild) para no usar API posteriores.
        intellijIdeaCommunity("2023.3.8")
        pluginVerifier()
        zipSigner()
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
}

intellijPlatform {
    pluginConfiguration {
        // ID, nombre, proveedor y descripción se definen solo en plugin.xml. La versión es project.version.
        // Notas de versión: la sección de esta versión en CHANGELOG.md.
        val pluginVersion = project.version.toString()
        val changelog = project.changelog
        changeNotes = provider {
            changelog.renderItem(
                changelog.get(pluginVersion).withHeader(false).withEmptySections(false),
                Changelog.OutputType.HTML
            )
        }
        ideaVersion {
            sinceBuild = "233"
            // Sin límite superior: la compatibilidad se comprueba con verifyPlugin.
            untilBuild = provider { null }
        }
    }

    pluginVerification {
        ides {
            // -PverifierIdePaths="ruta1;ruta2" (":" en macOS y Linux) verifica contra IDE ya instalados.
            val localIdes = providers.gradleProperty("verifierIdePaths").orNull
                ?.split(File.pathSeparator)
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                .orEmpty()

            // Código del producto y versión. Los IDE con los que se desarrolla para Android se comprueban siempre:
            // el más antiguo compatible y el más reciente de cada uno. La CI repite esta lista, con un trabajo
            // para cada IDE: ver .github/workflows/build.yml.
            val androidIdes = listOf(
                // IntelliJ IDEA. Desde 2025.3 solo se publica la edición unificada (IU).
                "IC-2023.3.8", "IC-2024.3.7.1", "IU-2026.1.5.3", "IU-2026.3.2",
                // Android Studio.
                "AI-2023.3.1.20", "AI-2026.2.3.7",
                // Rider: .NET MAUI.
                "RD-2023.3.6", "RD-2026.3.2.1",
                // WebStorm: React Native.
                "WS-2023.3.8", "WS-2026.3.2"
            )
            // En espera, mientras el plugin sea solo para Android: se comprueban únicamente con -PverifierIde.
            // Para activar uno, pásalo a la lista anterior y a la de la CI.
            val standbyIdes = listOf(
                "CL-2026.3.2.1", "DB-2026.3.2", "GO-2026.3.2", "PS-2026.3.2", "PY-2026.3.2", "RM-2026.3.2.1", "RR-2026.3.3"
            )
            val selectedIde = providers.gradleProperty("verifierIde").orNull
            require(selectedIde == null || selectedIde in androidIdes + standbyIdes) {
                "verifierIde=$selectedIde is not one of ${androidIdes + standbyIdes}"
            }

            if (localIdes.isNotEmpty()) {
                localIdes.forEach { local(it) }
            } else {
                (selectedIde?.let(::listOf) ?: androidIdes).forEach {
                    val (code, version) = it.split("-", limit = 2)
                    create(IntelliJPlatformType.fromCode(code, version), version)
                }
            }
        }
    }
}

changelog {
    groups.empty()
    repositoryUrl = "https://github.com/gtamayoc/plugin-android-studio"
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        // IntelliJ 2023.3 incluye la biblioteca estándar de Kotlin 1.9.
        apiVersion = KotlinVersion.KOTLIN_1_9
    }
}

tasks.test {
    // Los tests unitarios suponen que no hay IDE cargado y los de plataforma lo dejan activo: van en JVM separadas.
    forkEvery = 1
    // Sin pantalla, como en GitHub Actions: así un test que la necesite falla también en local.
    systemProperty("java.awt.headless", "true")
}
