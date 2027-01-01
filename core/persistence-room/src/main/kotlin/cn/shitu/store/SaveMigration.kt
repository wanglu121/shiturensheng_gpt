package cn.shitu.store

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// Called before opening the single process-wide Room instance. Never copy a live writer.
internal fun preserveBeforeUpgrade(context: Context) {
    val source = context.getDatabasePath("shitu.db")
    if (!source.exists()) return
    fun readOnly(file: File) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY) {
        error("Save integrity check failed") // Never invoke the default corruption handler (delete).
    }
    val version = readOnly(source).use { it.version }
    if (version !in 1..2) return

    val root = context.noBackupFilesDir.toPath()
    val staging = Files.createTempDirectory(root, "before-v${version + 1}-")
    for (suffix in listOf("", "-wal", "-journal")) {
        val file = File(source.path + suffix)
        if (!file.exists()) continue
        file.inputStream().use { input ->
            staging.resolve(file.name).toFile().outputStream().use { output ->
                input.copyTo(output)
                output.fd.sync()
            }
        }
    }
    readOnly(staging.resolve(source.name).toFile()).use { copy ->
        check(copy.version == version && copy.isDatabaseIntegrityOk)
    }
    Files.move(staging, root.resolve("${staging.fileName}.ready"), StandardCopyOption.ATOMIC_MOVE)
}
