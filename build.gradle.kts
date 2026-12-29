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
version = "1.2.0"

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

            if (localIdes.isNotEmpty()) {
                localIdes.forEach { local(it) }
            } else {
                create(IntelliJPlatformType.IntellijIdeaCommunity, "2023.3.8")
                create(IntelliJPlatformType.IntellijIdeaCommunity, "2024.3.7.1")
                // Desde 2025.3 solo se publica IntelliJ IDEA unificado (IU).
                create(IntelliJPlatformType.IntellijIdea, "2026.1.5.3")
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
}
