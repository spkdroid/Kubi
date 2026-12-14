package kubi.tooling

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

/**
 * What is needed to compile and run generated programs.
 *
 * @property javaExecutable runs both the compiler and the generated program.
 * @property compilerClasspath the Kotlin compiler and its dependencies.
 * @property stdlib the Kotlin standard library used by generated programs.
 * @property runtimeLibraries approved runtime JARs (or classes directories during
 *   development) that generated programs may use, such as the canvas runtime.
 */
data class Toolchain(
    val javaExecutable: Path,
    val compilerClasspath: List<Path>,
    val stdlib: Path,
    val kotlinVersion: String = bundledKotlinVersion,
    val jvmTarget: String = "21",
    val runtimeLibraries: List<Path> = emptyList(),
) {
    /** Classpath entries visible to generated code. */
    val programClasspath: List<Path> get() = listOf(stdlib) + runtimeLibraries

    companion object {
        private const val COMPILER_CLASS = "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler"
        private const val RUNTIMES_RESOURCE = "META-INF/kubi/runtimes"

        val bundledKotlinVersion: String by lazy {
            val properties = Properties()
            Toolchain::class.java.getResourceAsStream("toolchain.properties")!!.use(properties::load)
            properties.getProperty("kotlinVersion")
        }

        /** Uses the Java runtime and Kotlin compiler this application itself is running with. */
        fun current(): Toolchain {
            val executable = if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"
            val java = Path.of(System.getProperty("java.home"), "bin", executable)
            check(Files.exists(java)) { "No Java launcher at $java" }
            check(Toolchain::class.java.classLoader.getResource(COMPILER_CLASS.replace('.', '/') + ".class") != null) {
                "The Kotlin compiler is not on the classpath."
            }
            val classpath = System.getProperty("java.class.path")
                .split(File.pathSeparator)
                .filter { it.isNotBlank() }
                .map { Path.of(it).toAbsolutePath() }
            val stdlib = Path.of(Unit::class.java.protectionDomain.codeSource.location.toURI())
            return Toolchain(java, classpath, stdlib, runtimeLibraries = discoverRuntimeLibraries(classpath))
        }

        /**
         * Finds approved runtime libraries in two ways:
         * - `META-INF/kubi/runtimes` properties files mapping a runtime name to a
         *   marker class inside that runtime (works for packaged JARs and Gradle classes dirs).
         * - any `kubi-runtime-*.jar` already on the process classpath.
         */
        internal fun discoverRuntimeLibraries(
            classpath: List<Path>,
            loader: ClassLoader = Toolchain::class.java.classLoader,
        ): List<Path> {
            val found = LinkedHashMap<String, Path>()
            for (url in loader.getResources(RUNTIMES_RESOURCE).toList()) {
                val properties = Properties()
                runCatching { url.openStream().use { properties.load(it) } }
                for ((name, className) in properties) {
                    val location = runCatching {
                        Class.forName(className.toString(), false, loader).protectionDomain.codeSource.location
                    }.getOrNull() ?: continue
                    val path = runCatching { Path.of(location.toURI()).toAbsolutePath().normalize() }.getOrNull() ?: continue
                    if (Files.exists(path)) found[name.toString()] = path
                }
            }
            for (entry in classpath) {
                val fileName = entry.fileName?.toString() ?: continue
                if (fileName.startsWith("kubi-runtime-") && fileName.endsWith(".jar") && Files.exists(entry)) {
                    found.putIfAbsent(fileName.removeSuffix(".jar"), entry.toAbsolutePath().normalize())
                }
            }
            return found.entries.sortedBy { it.key }.map { it.value }
        }

        /** Copies a runtime library into [targetDirectory], jarring classes directories when needed. */
        internal fun stageRuntimeLibrary(library: Path, targetDirectory: Path): Path {
            Files.createDirectories(targetDirectory)
            if (Files.isRegularFile(library)) {
                val target = targetDirectory.resolve(library.fileName)
                Files.copy(library, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                return target
            }
            val moduleName = generateSequence(library) { it.parent }
                .map { it.fileName?.toString().orEmpty() }
                .firstOrNull { it.startsWith("kubi-runtime-") }
                ?: "kubi-runtime"
            val target = targetDirectory.resolve("$moduleName.jar")
            java.util.jar.JarOutputStream(Files.newOutputStream(target)).use { jar ->
                Files.walk(library).use { paths ->
                    paths.filter { Files.isRegularFile(it) }.sorted().forEach { file ->
                        val entryName = library.relativize(file).joinToString("/")
                        jar.putNextEntry(java.util.jar.JarEntry(entryName))
                        Files.copy(file, jar)
                        jar.closeEntry()
                    }
                }
            }
            return target
        }
    }
}
