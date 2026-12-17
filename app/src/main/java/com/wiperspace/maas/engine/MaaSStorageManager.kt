package com.wiperspace.maas.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class StorageItem(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val lastModified: Long,
    val childCount: Int = 0
) {
    val formattedSize: String
        get() = when {
            sizeBytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", sizeBytes / (1024f * 1024f))
            sizeBytes >= 1024 -> String.format(Locale.US, "%.1f KB", sizeBytes / 1024f)
            else -> "$sizeBytes B"
        }
}
class MaaSStorageManager(private val context: Context) {
    private val ioScope = CoroutineScope(Dispatchers.IO)
    val rootDir: File = File(context.filesDir, "maas_root")
    val sitesDir: File = File(rootDir, "sites")
    val databasesDir: File = File(rootDir, "databases")
    val logsDir: File = File(rootDir, "logs")
    val backupsDir: File = File(rootDir, "backups")

    init {
        ioScope.launch {
            ensureDirs()
            createDefaultStarterSite()
        }
    }

    @Synchronized
    fun ensureDirs() {
        if (!rootDir.exists()) rootDir.mkdirs()
        if (!sitesDir.exists()) sitesDir.mkdirs()
        if (!databasesDir.exists()) databasesDir.mkdirs()
        if (!logsDir.exists()) logsDir.mkdirs()
        if (!backupsDir.exists()) backupsDir.mkdirs()
    }

    private fun createDefaultStarterSite() {
        ensureDirs()
        val defaultSite = File(sitesDir, "default")
        if (!defaultSite.exists()) {
            defaultSite.mkdirs()
            val indexHtml = File(defaultSite, "index.html")
            indexHtml.writeText(
            """
                <h1> This works! hey hackclub!!!</h1>
                """.trimIndent()
                )
        }
    }

    fun listDirectory(dir: File): List<StorageItem>
    {
        ensureDirs()
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return (dir.listFiles() ?: emptyArray()).map { file ->
            StorageItem(
                name = file.name,
                path = file.absolutePath,
                sizeBytes = if (file.isDirectory) getFolderSize(file) else file.length(),
                isDirectory = file.isDirectory,
                lastModified = file.lastModified(),
                childCount = if (file.isDirectory) (file.listFiles()?.size ?: 0) else 0
            )
        }.sortedWith(
            compareByDescending<StorageItem>
        { it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
    }
    fun createBackupSnapshot(): File {
        ensureDirs()
        val timestamp = SimpleDateFormat(
            "yyyyMMdd_HHmmss",
            Locale.getDefault()
        ).format(Date())
        val backupFile = File(backupsDir, "maas_backup_$timestamp.zip")
        ZipOutputStream(FileOutputStream(backupFile)).use { zos ->
            zipSubDir(sitesDir, "sites", zos)
            zipSubDir(databasesDir, "database", zos)
        }
        return backupFile
    }
    private fun zipSubDir(dir: File, baseName: String, zos: ZipOutputStream) {
        val files = dir.listFiles() ?: return
        val buffer = ByteArray(4096)
        for (f in files) {
            if (f.isDirectory) {
                zipSubDir(f,"$baseName/${f.name}", zos)
            } else {
                FileInputStream(f).use {fis ->
                    zos.putNextEntry(ZipEntry("$baseName/${f.name}"))
                    var length: Int
                    while ( fis.read(buffer).also {length = it} > 0) {
                        zos.write(buffer,0,length)
                    }
                    zos.closeEntry()
                }
            }
        }
    }

    private fun getFolderSize(file: File): Long {
    var size = 0L
    val children = file.listFiles() ?: return 0L
    for (child in children) {
        size += if (child.isDirectory) getFolderSize(child) else child.length()
        }
        return size
    }
    fun getStorageSummary(): Map<String, Long> {
        return mapOf (
            "sites" to getFolderSize(sitesDir),
            "databases" to getFolderSize(databasesDir),
            "backups" to getFolderSize(backupsDir),
            "logs" to getFolderSize(logsDir)
        )
    }


}












