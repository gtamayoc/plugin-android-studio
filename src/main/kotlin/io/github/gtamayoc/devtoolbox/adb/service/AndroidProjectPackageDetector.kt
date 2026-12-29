package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.isValidPackageName
import com.intellij.openapi.project.Project
import java.io.File

data class DetectedPackageInfo(val primaryPackage: String, val candidatePackages: List<String>)

object AndroidProjectPackageDetector {

    private val COMMENTED_LINE = Regex("""(?m)^\s*//.*$""")

    /** Busca el paquete en los archivos del proyecto. Lee varios archivos: se llama en segundo plano. */
    fun detect(project: Project?): DetectedPackageInfo? {
        if (project == null || project.isDisposed) return null
        return project.basePath?.let { detectFromProjectFiles(File(it)) }
    }

    /**
     * Scans project directory files, prioritizing Android Application modules over libraries.
     */
    fun detectFromProjectFiles(dir: File): DetectedPackageInfo? {
        if (!dir.exists() || !dir.isDirectory) return null

        val ignoredDirNames = setOf(".gradle", ".idea", "build", "node_modules", ".git", ".kotlin", "out")
        val buildFiles = mutableListOf<File>()
        val manifestFiles = mutableListOf<File>()

        fun scanDir(current: File, depth: Int) {
            if (depth > 6) return
            val children = current.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    if (!ignoredDirNames.contains(child.name)) {
                        scanDir(child, depth + 1)
                    }
                } else if (child.isFile) {
                    when (child.name) {
                        "build.gradle.kts", "build.gradle" -> buildFiles.add(child)
                        "AndroidManifest.xml" -> manifestFiles.add(child)
                    }
                }
            }
        }

        scanDir(dir, 0)

        // Parse module info
        val modules = mutableListOf<ParsedModule>()
        for (buildFile in buildFiles) {
            val parsed = parseBuildFile(buildFile)
            if (parsed != null) {
                modules.add(parsed)
            }
        }

        // Sort modules by priority:
        // 1. Explicitly applies com.android.application
        // 2. Defines applicationId
        // 3. Module directory named "app", "mobile", "pos", etc.
        // 4. Defines namespace
        val sortedModules = modules.sortedWith(
            compareByDescending<ParsedModule> { it.isApplication }
                .thenByDescending { it.applicationId != null }
                .thenByDescending { it.isAppDir }
                .thenByDescending { it.namespace != null }
        )

        val bestModule = sortedModules.firstOrNull { it.isApplication || it.applicationId != null }
            ?: sortedModules.firstOrNull { it.namespace != null }

        if (bestModule != null) {
            val baseId = bestModule.applicationId ?: bestModule.namespace
            if (!baseId.isNullOrBlank()) {
                val candidates = mutableListOf<String>()

                // Add explicit suffix combinations
                for (suffix in bestModule.suffixes) {
                    val full = if (suffix.startsWith(".")) "$baseId$suffix" else "$baseId.$suffix"
                    candidates.add(full)
                }

                // If no debug suffix was found in file, also add .debug as a candidate
                if (!candidates.any { it.endsWith(".debug") }) {
                    candidates.add("$baseId.debug")
                }

                // Base application id
                candidates.add(baseId)

                if (bestModule.namespace != null && bestModule.namespace != baseId) {
                    candidates.add(bestModule.namespace)
                }

                val distinctCandidates = candidates.distinct().filter(::isValidPackageName)
                return DetectedPackageInfo(primaryPackage = baseId, candidatePackages = distinctCandidates)
            }
        }

        // Fallback: Check AndroidManifest.xml files
        for (manifest in manifestFiles) {
            try {
                val text = manifest.readText()
                val pkg = Regex("""package\s*=\s*["']([^"'\s]+)["']""").find(text)?.groupValues?.get(1)
                if (pkg != null && isValidPackageName(pkg)) {
                    return DetectedPackageInfo(primaryPackage = pkg, candidatePackages = listOf("$pkg.debug", pkg))
                }
            } catch (_: Exception) {
            }
        }

        return null
    }

    private data class ParsedModule(
        val isApplication: Boolean,
        val isAppDir: Boolean,
        val applicationId: String?,
        val namespace: String?,
        val suffixes: List<String>
    )

    private fun parseBuildFile(file: File): ParsedModule? {
        try {
            // Es habitual conservar comentado el `applicationId` anterior.
            val content = file.readText().replace(COMMENTED_LINE, "")
            // También reconoce el alias del catálogo de versiones: `libs.plugins.android.application`.
            val isAppPlugin = "android.application" in content

            val dirName = file.parentFile?.name?.lowercase() ?: ""
            val isAppDir = dirName == "app" || dirName == "mobile" || dirName == "androidapp" || dirName == "pos"

            // Un proyecto ajeno puede contener cualquier texto: solo se aceptan nombres de paquete.
            val appId = extractValues(content, "applicationId").firstOrNull()?.takeIf(::isValidPackageName)
            val namespace = extractValues(content, "namespace").firstOrNull()?.takeIf(::isValidPackageName)
            val suffixes = extractValues(content, "applicationIdSuffix")

            if (isAppPlugin || isAppDir || appId != null || namespace != null) {
                return ParsedModule(
                    isApplication = isAppPlugin || appId != null,
                    isAppDir = isAppDir,
                    applicationId = appId,
                    namespace = namespace,
                    suffixes = suffixes
                )
            }
        } catch (_: Exception) {
        }
        return null
    }

    /** Valores de [keyword] en un archivo Gradle: `clave = "valor"`, `clave "valor"` o `clave("valor")`. */
    private fun extractValues(content: String, keyword: String): List<String> =
        listOf("""\s*=\s*""", """\s+""", """\s*\(\s*""").flatMap { separator ->
            Regex("""$keyword$separator["']([^"'\s]+)["']""").findAll(content).map { it.groupValues[1] }
        }.distinct()
}
