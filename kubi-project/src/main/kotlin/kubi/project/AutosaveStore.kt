package kubi.project

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.Properties

/** One recoverable autosaved project. */
data class AutosaveEntry(
    val projectId: String,
    val name: String,
    val originalPath: Path?,
    val savedAt: Instant,
    val file: Path,
)

/**
 * Keeps one recovery copy per project, written atomically through [ProjectFiles].
 * A clean save or an explicit discard removes the recovery copy.
 */
class AutosaveStore(
    private val directory: Path = Path.of(System.getProperty("user.home"), ".kubi", "autosave"),
    private val files: ProjectFiles = ProjectFiles(),
) {
    fun save(project: KubiProject, originalPath: Path?) {
        val base = baseName(project.document.projectId)
        try {
            Files.createDirectories(directory)
            files.save(directory.resolve("$base.kubi"), project)
            val metadata = Properties().apply {
                setProperty("projectId", project.document.projectId)
                setProperty("name", project.document.name)
                setProperty("savedAt", Instant.now().toString())
                originalPath?.let { setProperty("originalPath", it.toString()) }
            }
            val target = directory.resolve("$base.properties")
            val temporary = Files.createTempFile(directory, ".autosave-", ".tmp")
            try {
                Files.newOutputStream(temporary).use { metadata.store(it, null) }
                Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temporary)
            }
        } catch (_: IOException) {
            // Autosave is best-effort; it must never interrupt editing.
        }
    }

    fun list(): List<AutosaveEntry> {
        if (!Files.isDirectory(directory)) return emptyList()
        return try {
            Files.list(directory).use { paths ->
                paths.filter { it.fileName.toString().endsWith(".properties") }
                    .sorted()
                    .toList()
                    .mapNotNull { readEntry(it) }
            }
        } catch (_: IOException) {
            emptyList()
        }
    }

    fun load(entry: AutosaveEntry): KubiProject = files.load(entry.file)

    fun clear(projectId: String) {
        val base = baseName(projectId)
        try {
            Files.deleteIfExists(directory.resolve("$base.kubi"))
            Files.deleteIfExists(directory.resolve("$base.properties"))
        } catch (_: IOException) {
            // Leftover recovery files are harmless and will be overwritten.
        }
    }

    private fun readEntry(metadataFile: Path): AutosaveEntry? = try {
        val properties = Properties()
        Files.newInputStream(metadataFile).use { properties.load(it) }
        val projectId = properties.getProperty("projectId") ?: return null
        val file = metadataFile.resolveSibling("${metadataFile.fileName.toString().removeSuffix(".properties")}.kubi")
        if (!Files.exists(file)) return null
        AutosaveEntry(
            projectId = projectId,
            name = properties.getProperty("name").orEmpty(),
            originalPath = properties.getProperty("originalPath")?.let { Path.of(it) },
            savedAt = runCatching { Instant.parse(properties.getProperty("savedAt")) }.getOrDefault(Instant.EPOCH),
            file = file,
        )
    } catch (_: IOException) {
        null
    }

    private fun baseName(projectId: String): String =
        projectId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifEmpty { "project" }
}
