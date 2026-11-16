package com.treelaunch.zalith.feature.mod

import com.treelaunch.zalith.utils.file.FileTools.Companion.renameFile
import java.io.File

class ModUtils {
    companion object {
        const val JAR_FILE_SUFFIX: String = ".jar"
        const val DISABLE_JAR_FILE_SUFFIX: String = "$JAR_FILE_SUFFIX.disabled"

        @JvmStatic
        fun disableMod(file: File?) {
            file ?: return
            val fileName = file.name
            val fileParent = file.parent
            val newFile = File(fileParent, "$fileName.disabled")
            renameFile(file, newFile)
        }

        @JvmStatic
        fun enableMod(file: File?) {
            file ?: return
            val fileName = file.name
            val fileParent = file.parent
            // Only strip the ".disabled" suffix when the file actually has it. Any other file
            // (e.g. a regular ".jar", or a mis-clicked entry) must keep its name, otherwise the
            // old `substring(0, lastIndexOf(...))` produced substring(0, -1) and crashed.
            val newFileName = if (fileName.endsWith(DISABLE_JAR_FILE_SUFFIX)) {
                fileName.removeSuffix(".disabled")
            } else {
                fileName
            }

            val newFile = File(fileParent, newFileName)
            renameFile(file, newFile)
        }
    }
}
