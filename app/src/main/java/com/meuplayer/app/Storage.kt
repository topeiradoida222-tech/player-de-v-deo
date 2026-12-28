package com.meuplayer.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns

enum class Kind { DIR, VIDEO, AUDIO, IMAGE, SUBTITLE, OTHER }

data class Entry(
    val name: String,
    val uri: Uri,
    val docId: String,
    val mime: String,
    val isDir: Boolean,
    val size: Long = 0L,
    val modified: Long = 0L
) {
    val kind: Kind = Storage.kindOf(isDir, name, mime)
    val sortKey: String = Storage.sortKey(name)
    val ext: String = name.substringAfterLast('.', "").lowercase()
}

/** Guarda a lista atual para passar entre telas sem estourar o limite do Intent. */
object Session {
    var playlist: List<Entry> = emptyList()
    var index: Int = 0
    var siblings: List<Entry> = emptyList()
    var shuffle: Boolean = false

    fun set(p: List<Entry>, i: Int, s: List<Entry>, shuffle: Boolean = false) {
        playlist = p
        index = i
        siblings = s
        this.shuffle = shuffle
    }
}

/** Pastas de discos externos (pendrive, SD, HD): ficam só na memória, nunca no armazenamento do app. */
object TempSources {
    val list = ArrayList<String>()
    fun add(s: String) { if (s !in list) list.add(s) }
    fun remove(s: String) { list.remove(s) }
    fun clear() { list.clear() }
}

object Storage {
    /** true se o arquivo/pasta está num volume que não é o armazenamento interno do aparelho. */
    fun isExternal(uri: Uri): Boolean = try {
        if (uri.authority != "com.android.externalstorage.documents") {
            false
        } else {
            val id = try {
                DocumentsContract.getDocumentId(uri)
            } catch (e: Exception) {
                DocumentsContract.getTreeDocumentId(uri)
            }
            val vol = id.substringBefore(':')
            vol != "primary" && vol != "home"
        }
    } catch (e: Exception) {
        true
    }

    val VIDEO = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "m4v", "3gp", "3g2", "wmv", "flv", "mpg", "mpeg",
        "mpe", "ts", "m2ts", "mts", "vob", "ogv", "divx", "asf", "rm", "rmvb", "f4v"
    )
    val AUDIO = setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma", "mka", "amr")
    val IMAGE = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
    val SUB = setOf("srt", "vtt", "ass", "ssa")

    fun kindOf(isDir: Boolean, name: String, mime: String): Kind {
        if (isDir) return Kind.DIR
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext in VIDEO -> Kind.VIDEO
            ext in AUDIO -> Kind.AUDIO
            ext in IMAGE -> Kind.IMAGE
            ext in SUB -> Kind.SUBTITLE
            mime.startsWith("video/") -> Kind.VIDEO
            mime.startsWith("audio/") -> Kind.AUDIO
            mime.startsWith("image/") -> Kind.IMAGE
            else -> Kind.OTHER
        }
    }

    private val digits = Regex("\\d+")
    fun sortKey(n: String): String = n.lowercase().replace(digits) { it.value.padStart(12, '0') }

    /** Lista o conteúdo de uma pasta dentro de uma árvore escolhida pelo usuário (SAF). */
    fun listChildren(ctx: Context, tree: Uri, parentDocId: String): List<Entry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        val out = ArrayList<Entry>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        ctx.contentResolver.query(childrenUri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                if (name.startsWith(".")) continue
                val mime = c.getString(2) ?: ""
                out.add(
                    Entry(
                        name = name,
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id),
                        docId = id,
                        mime = mime,
                        isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        size = if (c.isNull(3)) 0L else c.getLong(3),
                        modified = if (c.isNull(4)) 0L else c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun treeName(ctx: Context, tree: Uri): String? = try {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        ctx.contentResolver.query(
            doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    fun entryFromUri(ctx: Context, uri: Uri): Entry {
        var name: String? = null
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0)
            }
        } catch (e: Exception) { /* ignora */ }
        val n = name ?: uri.lastPathSegment ?: "arquivo"
        val mime = try { ctx.contentResolver.getType(uri) ?: "" } catch (e: Exception) { "" }
        return Entry(n, uri, "", mime, false)
    }
}
