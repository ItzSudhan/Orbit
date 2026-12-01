package dev.orbit.desktop.platform

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser

/** Native file dialogs (FileDialog is the real Explorer/Finder dialog). */
object FilePicker {
    var owner: Frame? = null

    fun pickFiles(title: String): List<File> {
        val d = FileDialog(owner, title, FileDialog.LOAD)
        d.isMultipleMode = true
        d.isVisible = true
        return d.files?.toList() ?: emptyList()
    }

    fun pickFolder(title: String, start: String?): File? {
        if (Os.isMac) {
            System.setProperty("apple.awt.fileDialogForDirectories", "true")
            try {
                val d = FileDialog(owner, title, FileDialog.LOAD)
                start?.let { d.directory = it }
                d.isVisible = true
                val f = d.file ?: return null
                return File(d.directory, f)
            } finally {
                System.setProperty("apple.awt.fileDialogForDirectories", "false")
            }
        }
        val c = JFileChooser(start)
        c.dialogTitle = title
        c.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        return if (c.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) c.selectedFile else null
    }
}
