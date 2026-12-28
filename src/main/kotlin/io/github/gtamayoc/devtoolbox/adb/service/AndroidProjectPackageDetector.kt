package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.facet.FacetManager
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Computable
import java.io.File

data class DetectedPackageInfo(
    val primaryPackage: String,
    val candidatePackages: List<String> = emptyList(),
    val source: String = "unknown"
)

object AndroidProjectPackageDetector {

    /**
     * Detects package names for an open Android Studio project.
     * Tries live Android Studio project model first, then scans project files prioritizing
     * the Android application module (com.android.application).
     */
    fun detect(project: Project?): DetectedPackageInfo? {
        if (project == null || project.isDisposed) return null

        // Strategy 1: Android Studio Live Project Model via Reflection
        // Se llama en segundo plano: el modelo del proyecto necesita una acción de lectura.
        val fromModel = ApplicationManager.getApplication().runReadAction(Computable {
            if (project.isDisposed) null else detectFromAndroidStudioModel(project)
        })
        if (fromModel != null && fromModel.primaryPackage.isNotBlank()) {
            return fromModel
        }

        // Strategy 2: File-based scanning of project directory
        val basePath = project.basePath ?: return null
        val baseDir = File(basePath)
        if (!baseDir.exists() || !baseDir.isDirectory) return null

        return detectFromProjectFiles(baseDir)
    }

    /**
     * Inspects Android Studio's in-memory project model via reflection
     * (GradleAndroidModel / AndroidFacet).
     */
    fun detectFromAndroidStudioModel(project: Project): DetectedPackageInfo? {
        try {
            val moduleManager = ModuleManager.getInstance(project)
            val modules = moduleManager.modules
            val candidates = mutableListOf<String>()
            var primaryAppId: String? = null

            for (module in modules) {
                val facetManager = FacetManager.getInstance(module)
                val facets = facetManager.allFacets
                val androidFacet = facets.firstOrNull {
                    it.javaClass.name.contains("AndroidFacet") ||
                            it.typeId.toString().contains("android", ignoreCase = true) ||
                            it.name.equals("Android", ignoreCase = true)
                } ?: continue

                // Check GradleAndroidModel
                val modelClass = try {
                    Class.forName("com.android.tools.idea.gradle.project.model.GradleAndroidModel")
                } catch (_: Throwable) {
                    try {
                        Class.forName("com.android.tools.idea.model.AndroidModel")
                    } catch (_: Throwable) {
                        null
                    }
                }

                if (modelClass != null) {
                    val getMethod = modelClass.methods.firstOrNull {
                        it.name == "get" && it.parameterCount == 1
                    }
                    val modelInstance = try {
                        getMethod?.invoke(null, androidFacet) ?: getMethod?.invoke(null, module)
                    } catch (_: Throwable) {
                        null
                    }

                    if (modelInstance != null) {
                        // Extract applicationId
                        val getAppIdMethod = modelInstance.javaClass.methods.firstOrNull {
                            it.name == "getApplicationId" && it.parameterCount == 0
                        }
                        val appId = getAppIdMethod?.invoke(modelInstance) as? String

                        // Extract allApplicationIds
                        val getAllAppIdsMethod = modelInstance.javaClass.methods.firstOrNull {
                            it.name == "getAllApplicationIds" && it.parameterCount == 0
                        }
                        val allAppIds = (getAllAppIdsMethod?.invoke(modelInstance) as? Collection<*>)
                            ?.mapNotNull { it?.toString()?.trim() } ?: emptyList()

                        // Check project type if available
                        val getProjectTypeMethod = modelInstance.javaClass.methods.firstOrNull {
                            it.name == "getProjectType" && it.parameterCount == 0
                        }
                        val projectType = getProjectTypeMethod?.invoke(modelInstance)?.toString()

                        if (!appId.isNullOrBlank()) {
                            candidates.addAll(allAppIds)
                            candidates.add(appId)
                            if (primaryAppId == null ||
                                module.name.equals("app", ignoreCase = true) ||
                                projectType?.contains("APP", ignoreCase = true) == true
                            ) {
                                primaryAppId = appId
                            }
                        }
                    }
                }
            }

            if (!primaryAppId.isNullOrBlank()) {
                val distinctCandidates = (listOf(primaryAppId) + candidates).distinct().filter { it.isNotBlank() }
                return DetectedPackageInfo(
                    primaryPackage = primaryAppId,
                    candidatePackages = distinctCandidates,
                    source = "AndroidStudioModel"
                )
            }
        } catch (_: Throwable) {
            // Graceful fallback to file parsing
        }
        return null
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

                val distinctCandidates = candidates.distinct().filter { it.isNotBlank() }
                return DetectedPackageInfo(
                    primaryPackage = baseId,
                    candidatePackages = distinctCandidates,
                    source = "ProjectFiles:${bestModule.file.parentFile?.name ?: "app"}"
                )
            }
        }

        // Fallback: Check AndroidManifest.xml files
        for (manifest in manifestFiles) {
            try {
                val text = manifest.readText()
                val pkgMatch = Regex("""package\s*=\s*["']([^"'\s]+)["']""").find(text)
                if (pkgMatch != null) {
                    val pkg = pkgMatch.groupValues[1]
                    return DetectedPackageInfo(
                        primaryPackage = pkg,
                        candidatePackages = listOf("$pkg.debug", pkg).distinct(),
                        source = "AndroidManifest"
                    )
                }
            } catch (_: Exception) {
            }
        }

        return null
    }

    private data class ParsedModule(
        val file: File,
        val isApplication: Boolean,
        val isAppDir: Boolean,
        val applicationId: String?,
        val namespace: String?,
        val suffixes: List<String>
    )

    private fun parseBuildFile(file: File): ParsedModule? {
        try {
            val content = file.readText()
            val isAppPlugin = content.contains("com.android.application") ||
                    content.contains("android.application") ||
                    content.contains("apply plugin: 'com.android.application'") ||
                    content.contains("apply plugin: \"com.android.application\"")

            val dirName = file.parentFile?.name?.lowercase() ?: ""
            val isAppDir = dirName == "app" || dirName == "mobile" || dirName == "androidapp" || dirName == "pos"

            val appId = extractValue(content, "applicationId")
            val namespace = extractValue(content, "namespace")
            val suffixes = extractAllValues(content, "applicationIdSuffix")

            if (isAppPlugin || isAppDir || appId != null || namespace != null) {
                return ParsedModule(
                    file = file,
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

    fun extractValue(content: String, keyword: String): String? {
        val regexes = listOf(
            Regex("""$keyword\s*=\s*["']([^"'\s]+)["']"""),
            Regex("""$keyword\s+["']([^"'\s]+)["']"""),
            Regex("""$keyword\s*\(\s*["']([^"'\s]+)["']\s*\)""")
        )
        for (r in regexes) {
            val m = r.find(content)
            if (m != null) return m.groupValues[1].trim()
        }
        return null
    }

    fun extractAllValues(content: String, keyword: String): List<String> {
        val regexes = listOf(
            Regex("""$keyword\s*=\s*["']([^"'\s]+)["']"""),
            Regex("""$keyword\s+["']([^"'\s]+)["']"""),
            Regex("""$keyword\s*\(\s*["']([^"'\s]+)["']\s*\)""")
        )
        val results = mutableListOf<String>()
        for (r in regexes) {
            for (m in r.findAll(content)) {
                val v = m.groupValues[1].trim()
                if (v.isNotEmpty() && !results.contains(v)) {
                    results.add(v)
                }
            }
        }
        return results
    }
}
