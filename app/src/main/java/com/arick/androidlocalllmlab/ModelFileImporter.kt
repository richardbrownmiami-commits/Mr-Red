package com.arick.androidlocalllmlab

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileInputStream

object ModelFileImporter {
    fun import(context: Context, uri: Uri): File {
        val dir = File(context.filesDir, "models")
        require(dir.exists() || dir.mkdirs()) { "Could not create model directory" }

        val rawName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "model.gguf"
        val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, if (safeName.endsWith(".gguf", true)) safeName else "$safeName.gguf")
        val temporary = File(dir, target.name + ".part")

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Android could not open the selected file")
            input.use { source ->
                temporary.outputStream().buffered().use { destination -> source.copyTo(destination) }
            }
            require(temporary.length() >= 4) { "File is empty or too small to be a GGUF model" }
            FileInputStream(temporary).use { stream ->
                val magic = ByteArray(4)
                require(stream.read(magic) == 4 && magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
                    "Selected file is not GGUF (missing GGUF header). Choose a .gguf model."
                }
            }
            require(temporary.renameTo(target)) { "Could not finalize imported model file" }
            return target
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        }
    }
}
