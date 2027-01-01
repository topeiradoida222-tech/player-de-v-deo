package com.meuplayer.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.IOException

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

/** Operação cancelada pelo usuário (copiar/mover). */
class CancelledException : Exception("Cancelado")

object Storage {
    /** true se o arquivo/pasta está num volume que não é o armazenamento interno do aparelho. */
    fun isExternal(uri: Uri): Boolean = try {
        if (uri.scheme == "file") {
            val p = uri.path ?: return true
            !(p.startsWith("/storage/emulated/0") || p.startsWith("/storage/self/primary") || p.startsWith("/sdcard"))
        } else if (uri.authority != "com.android.externalstorage.documents") {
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

    fun kindLabel(k: Kind): String = when (k) {
        Kind.DIR -> "Pasta"
        Kind.VIDEO -> "Vídeo"
        Kind.AUDIO -> "Áudio"
        Kind.IMAGE -> "Imagem"
        Kind.SUBTITLE -> "Legenda"
        Kind.OTHER -> "Arquivo"
    }

    private val digits = Regex("\\d+")
    fun sortKey(n: String): String = n.lowercase().replace(digits) { it.value.padStart(12, '0') }

    /** Lista o conteúdo de uma pasta dentro de uma árvore escolhida pelo usuário (SAF). */
    fun listChildren(
        ctx: Context,
        tree: Uri,
        parentDocId: String,
        includeHidden: Boolean = false
    ): List<Entry> {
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
                if (!includeHidden && name.startsWith(".")) continue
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

    // ---------------- Gerenciador de arquivos ----------------

    /** O app tem permissão de ESCRITA para esta árvore? (persistida ou temporária, ex.: pendrive) */
    fun canWrite(ctx: Context, tree: Uri): Boolean = try {
        if (ctx.checkCallingOrSelfUriPermission(tree, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            true
        } else {
            ctx.contentResolver.persistedUriPermissions.any { it.isWritePermission && it.uri == tree }
        }
    } catch (e: Exception) {
        false
    }

    /**
     * Guarda a permissão da pasta escolhida pelo usuário, incluindo escrita (para renomear, apagar etc.).
     * Retorna true se a escrita ficou liberada.
     */
    fun persistTree(ctx: Context, uri: Uri): Boolean {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            ctx.contentResolver.takePersistableUriPermission(uri, read or write)
            true
        } catch (e: Exception) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, read)
            } catch (e2: Exception) { /* provedor sem permissão persistente */ }
            canWrite(ctx, uri)
        }
    }

    /** Solta a permissão guardada (leitura e escrita, se houver). */
    fun releaseTree(ctx: Context, uri: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            ctx.contentResolver.releasePersistableUriPermission(uri, read or write)
        } catch (e: Exception) {
            try { ctx.contentResolver.releasePersistableUriPermission(uri, read) } catch (e2: Exception) { /* ok */ }
        }
    }

    /**
     * Quando o usuário libera de novo uma pasta que já estava salva e o Android devolve outro endereço,
     * troca o endereço antigo pelo novo na lista de pastas (ou nos discos temporários).
     */
    fun replaceSource(ctx: Context, old: Uri, new: Uri) {
        val o = old.toString()
        val n = new.toString()
        if (o == n) return
        if (TempSources.list.remove(o)) {
            TempSources.add(n)
            return
        }
        val list = Prefs.sources().toMutableList()
        val i = list.indexOf(o)
        if (i >= 0) {
            list[i] = n
            Prefs.setSources(list)
            releaseTree(ctx, old)
        }
    }

    /** Gera um nome livre na pasta: "foto.jpg" → "foto (1).jpg". Compara sem diferenciar maiúsculas. */
    fun uniqueName(existingLower: Set<String>, wanted: String, isDir: Boolean): String {
        if (wanted.lowercase() !in existingLower) return wanted
        val base: String
        val ext: String
        if (isDir) {
            base = wanted; ext = ""
        } else {
            val dot = wanted.lastIndexOf('.')
            if (dot > 0) { base = wanted.substring(0, dot); ext = wanted.substring(dot) }
            else { base = wanted; ext = "" }
        }
        var n = 1
        while (true) {
            val candidate = "$base ($n)$ext"
            if (candidate.lowercase() !in existingLower) return candidate
            n++
        }
    }

    private fun childNamesLower(ctx: Context, tree: Uri, parentDocId: String): MutableSet<String> =
        listChildren(ctx, tree, parentDocId, includeHidden = true).mapTo(HashSet()) { it.name.lowercase() }

    /** Nome que não existe na pasta de destino (para um item que ainda vai ser copiado/movido para lá). */
    fun freeNameIn(ctx: Context, tree: Uri, parentDocId: String, wanted: String, isDir: Boolean): String =
        uniqueName(childNamesLower(ctx, tree, parentDocId), wanted, isDir)

    fun createFolder(ctx: Context, tree: Uri, parentDocId: String, name: String): Uri? {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentDocId)
        return DocumentsContract.createDocument(ctx.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)
    }

    fun rename(ctx: Context, uri: Uri, newName: String): Uri? =
        DocumentsContract.renameDocument(ctx.contentResolver, uri, newName)

    fun delete(ctx: Context, uri: Uri): Boolean =
        DocumentsContract.deleteDocument(ctx.contentResolver, uri)

    /**
     * Copia um arquivo ou pasta inteira (com subpastas) para dentro de [dstParentDocId].
     * Se falhar ou for cancelado no meio, apaga o que já tinha sido criado no destino.
     */
    fun copyEntry(
        ctx: Context,
        srcTree: Uri,
        entry: Entry,
        dstTree: Uri,
        dstParentDocId: String,
        dstName: String,
        cancel: () -> Boolean = { false }
    ): Uri? {
        if (cancel()) throw CancelledException()
        val dstParent = DocumentsContract.buildDocumentUriUsingTree(dstTree, dstParentDocId)
        val mime = if (entry.isDir) DocumentsContract.Document.MIME_TYPE_DIR
                   else entry.mime.ifBlank { "application/octet-stream" }
        val created = DocumentsContract.createDocument(ctx.contentResolver, dstParent, mime, dstName)
            ?: throw IOException("não foi possível criar \"$dstName\"")
        var ok = false
        try {
            if (entry.isDir) {
                val newDocId = DocumentsContract.getDocumentId(created)
                for (kid in listChildren(ctx, srcTree, entry.docId, includeHidden = true)) {
                    if (cancel()) throw CancelledException()
                    copyEntry(ctx, srcTree, kid, dstTree, newDocId, kid.name, cancel)
                }
            } else {
                val input = ctx.contentResolver.openInputStream(entry.uri)
                    ?: throw IOException("não foi possível abrir \"${entry.name}\"")
                input.use { ins ->
                    val output = ctx.contentResolver.openOutputStream(created, "w")
                        ?: throw IOException("não foi possível gravar \"$dstName\"")
                    output.use { outs ->
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            if (cancel()) throw CancelledException()
                            val n = ins.read(buf)
                            if (n < 0) break
                            outs.write(buf, 0, n)
                        }
                        outs.flush()
                    }
                }
            }
            ok = true
            return created
        } finally {
            if (!ok) {
                try { DocumentsContract.deleteDocument(ctx.contentResolver, created) } catch (e: Exception) { /* ok */ }
            }
        }
    }

    /**
     * Move um arquivo ou pasta para outra pasta.
     * Tenta o "mover" nativo do Android (rápido, mesma memória). Se não der (outro cartão/pendrive),
     * copia tudo e só depois apaga o original.
     */
    fun moveEntry(
        ctx: Context,
        srcTree: Uri,
        srcParentDocId: String,
        entry: Entry,
        dstTree: Uri,
        dstParentDocId: String,
        dstName: String,
        cancel: () -> Boolean = { false }
    ): Boolean {
        if (cancel()) throw CancelledException()
        // O mover nativo mantém o nome; só tenta quando o nome não precisa mudar (evita sobrescrever outro arquivo).
        if (dstName == entry.name) {
            val moved = try {
                DocumentsContract.moveDocument(
                    ctx.contentResolver,
                    entry.uri,
                    DocumentsContract.buildDocumentUriUsingTree(srcTree, srcParentDocId),
                    DocumentsContract.buildDocumentUriUsingTree(dstTree, dstParentDocId)
                )
            } catch (e: Exception) {
                null
            }
            if (moved != null) return true
        }
        val copied = copyEntry(ctx, srcTree, entry, dstTree, dstParentDocId, dstName, cancel) ?: return false
        return try {
            DocumentsContract.deleteDocument(ctx.contentResolver, entry.uri)
        } catch (e: Exception) {
            try { DocumentsContract.deleteDocument(ctx.contentResolver, copied) } catch (e2: Exception) { /* ok */ }
            false
        }
    }
}
