package kubi.project

import java.io.IOException
import java.nio.charset.CharacterCodingException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Reads and writes `.kubi` files. */
class ProjectFiles(private val codec: ProjectCodec = ProjectCodec()) {

    /**
     * Saves [project] to [path]. The old file stays intact unless the new one was
     * written completely.
     */
    fun save(path: Path, project: KubiProject) {
        val text = codec.encode(project)
        try {
            val directory = path.toAbsolutePath().parent
            Files.createDirectories(directory)
            val temporary = Files.createTempFile(directory, ".kubi-save-", ".tmp")
            try {
                Files.writeString(temporary, text)
                try {
                    Files.move(temporary, path, ATOMIC_MOVE, REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary, path, REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(temporary)
            }
        } catch (e: IOException) {
            throw ProjectException("Kubi couldn't save the project.", e.toString(), e)
        }
    }

    fun load(path: Path): KubiProject {
        val text = try {
            if (Files.size(path) > MAX_BYTES) {
                throw ProjectException("This file is too big to be a Kubi project.", "Over $MAX_BYTES bytes.")
            }
            Files.readString(path)
        } catch (e: CharacterCodingException) {
            throw ProjectException("This project file is damaged and can't be opened.", "Not valid UTF-8.", e)
        } catch (e: IOException) {
            throw ProjectException("Kubi couldn't open that file.", e.toString(), e)
        }
        return codec.decode(text)
    }

    private companion object {
        const val MAX_BYTES = 10L * 1024 * 1024
    }
}
