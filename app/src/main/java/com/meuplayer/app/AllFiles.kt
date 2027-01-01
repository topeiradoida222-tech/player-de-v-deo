package com.meuplayer.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import android.webkit.MimeTypeMap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Um local de armazenamento: memória interna, cartão SD ou pendrive. */
data class Volume(val root: File, val label: String, val primary: Boolean, val removable: Boolean)

/** Um arquivo ou pasta navegado pelo gerenciador (acesso direto por caminho). */
data class FileItem(val file: File) {
    val name: String = file.name
    val isDir: Boolean = file.isDirectory
    val size: Long = if (isDir) 0L else file.length()
    val modified: Long = file.lastModified()
    val ext: String = name.substringAfterLast('.', "").lowercase()
    val kind: Kind = Storage.kindOf(isDir, name, "")
    val sortKey: String = Storage.sortKey(name)
}

/**
 * Acesso à memória inteira do aparelho usando a permissão especial do Android
 * "Acesso a todos os arquivos" (MANAGE_EXTERNAL_STORAGE, Android 11+).
 * No Android 10 ou anterior usa as permissões normais de leitura/escrita.
 */
object AllFiles {

    fun hasAccess(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try { Environment.isExternalStorageManager() } catch (e: Exception) { false }
        } else {
            val read = ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            val write = Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
                ctx.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            read && write
        }
    }

    /** Abre a tela de Ajustes do Android para ligar o "Acesso a todos os arquivos". */
    fun openSettings(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return try {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: Exception) {
            try {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    /** Lista os armazenamentos disponíveis agora (interno, cartão SD, pendrive). */
    fun volumes(ctx: Context): List<Volume> {
        val out = ArrayList<Volume>()
        try {
            val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            if (sm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                for (v in sm.storageVolumes) {
                    val state = v.state
                    if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
                    val dir: File? = try { v.directory } catch (e: Exception) { null }
                    if (dir == null) continue
                    val label = try {
                        v.getDescription(ctx).ifBlank { if (v.isPrimary) "Armazenamento interno" else "Cartão SD / pendrive" }
                    } catch (e: Exception) {
                        if (v.isPrimary) "Armazenamento interno" else "Cartão SD / pendrive"
                    }
                    out.add(Volume(dir, label, v.isPrimary, v.isRemovable))
                }
            }
        } catch (e: Exception) { /* usa o plano B abaixo */ }
        if (out.isEmpty()) {
            try {
                val internal = Environment.getExternalStorageDirectory()
                if (internal != null && internal.exists()) out.add(Volume(internal, "Armazenamento interno", true, false))
                for (d in ctx.getExternalFilesDirs(null)) {
                    if (d == null) continue
                    val p = d.absolutePath.substringBefore("/Android/data/")
                    if (p == d.absolutePath) continue
                    val f = File(p)
                    if (out.none { it.root.absolutePath == f.absolutePath }) {
                        val primary = out.isEmpty()
                        out.add(Volume(f, if (primary) "Armazenamento interno" else "Cartão SD / pendrive", primary, !primary))
                    }
                }
            } catch (e: Exception) { /* ok */ }
        }
        // memória interna primeiro, depois cartão SD / pendrive
        return out.sortedWith(compareBy<Volume> { !it.primary }.thenBy { it.label.lowercase() })
    }

    fun primaryRoot(ctx: Context): File? {
        val v = volumes(ctx)
        return (v.firstOrNull { it.primary } ?: v.firstOrNull())?.root
    }

    /** Volume que contém o caminho (o de raiz mais longa). */
    fun volumeOf(volumes: List<Volume>, path: String): Volume? =
        volumes.filter { isInside(File(path), it.root) }.maxByOrNull { it.root.absolutePath.length }

    /** true se [path] é a própria pasta [folder] ou está dentro dela. */
    fun isInside(path: File, folder: File): Boolean {
        val p = try { path.canonicalPath } catch (e: Exception) { path.absolutePath }
        val f = try { folder.canonicalPath } catch (e: Exception) { folder.absolutePath }
        return p == f || p.startsWith(if (f.endsWith(File.separator)) f else f + File.separator)
    }

    fun freeSpaceText(root: File): String? = try {
        val st = StatFs(root.absolutePath)
        val free = st.availableBytes
        val total = st.totalBytes
        if (total > 0) "${formatSize(free)} livres de ${formatSize(total)}" else null
    } catch (e: Exception) {
        null
    }

    fun mimeOf(f: File): String {
        val ext = f.name.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        val fromMap = try { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) } catch (e: Exception) { null }
        return fromMap ?: when (ext) {
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "flv" -> "video/x-flv"
            "wmv" -> "video/x-ms-wmv"
            "ts", "m2ts", "mts" -> "video/mp2t"
            "flac" -> "audio/flac"
            "opus" -> "audio/opus"
            "m4a" -> "audio/mp4"
            "srt" -> "application/x-subrip"
            "vtt" -> "text/vtt"
            "ass", "ssa" -> "text/x-ssa"
            "7z" -> "application/x-7z-compressed"
            "rar" -> "application/vnd.rar"
            "apk" -> "application/vnd.android.package-archive"
            "epub" -> "application/epub+zip"
            else -> "application/octet-stream"
        }
    }

    fun entryOf(item: FileItem): Entry = Entry(
        name = item.name,
        uri = Uri.fromFile(item.file),
        docId = item.file.absolutePath,
        mime = mimeOf(item.file),
        isDir = item.isDir,
        size = item.size,
        modified = item.modified
    )

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 bytes"
        if (bytes < 1024L) return "$bytes bytes"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = bytes / 1024.0
        var i = 0
        while (v >= 1024.0 && i < units.lastIndex) { v /= 1024.0; i++ }
        return String.format(Locale("pt", "BR"), "%.1f %s", v, units[i])
    }

    fun formatDate(ms: Long): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(ms))
}
