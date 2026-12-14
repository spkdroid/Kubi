package kubi.ide

import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JFileChooser
import javax.swing.JOptionPane

/** The operating system's file dialogs. */
class SwingFileChooser : FileChooser {

    override fun chooseProjectToOpen(): Path? {
        val dialog = FileDialog(null as Frame?, "Open a Kubi project", FileDialog.LOAD)
        dialog.file = "*.kubi"
        dialog.isVisible = true
        return dialog.selected()
    }

    override fun chooseProjectToSave(suggestedName: String): Path? {
        val dialog = FileDialog(null as Frame?, "Save your Kubi project", FileDialog.SAVE)
        dialog.file = suggestedName.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").trim().ifEmpty { "project" } + ".kubi"
        dialog.isVisible = true
        val chosen = dialog.selected() ?: return null
        if (chosen.fileName.toString().endsWith(".kubi", ignoreCase = true)) return chosen
        // The dialog only warned about the name as typed, not the one with the extension added.
        val named = chosen.resolveSibling("${chosen.fileName}.kubi")
        if (Files.exists(named)) {
            val answer = JOptionPane.showConfirmDialog(
                null,
                "${named.fileName} already exists. Replace it?",
                "Save your Kubi project",
                JOptionPane.YES_NO_OPTION,
            )
            if (answer != JOptionPane.YES_OPTION) return null
        }
        return named
    }

    override fun chooseExportFolder(): Path? {
        val chooser = JFileChooser()
        chooser.dialogTitle = "Choose where to put the exported project"
        chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        return if (chooser.showDialog(null, "Export here") == JFileChooser.APPROVE_OPTION) {
            chooser.selectedFile.toPath()
        } else {
            null
        }
    }

    private fun FileDialog.selected(): Path? = file?.let { Path.of(directory, it) }
}
