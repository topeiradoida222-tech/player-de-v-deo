package com.meuplayer.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

class BrowserActivity : AppCompatActivity() {

    private lateinit var tree: Uri
    private lateinit var docId: String
    private lateinit var status: TextView
    private lateinit var adapter: Adapter
    private val io = Executors.newSingleThreadExecutor()

    private var all: List<Entry> = emptyList()
    private var loaded = false
    private var buildToken = 0
    private var shown: List<Entry> = emptyList()

    // ---- Gerenciador de arquivos ----
    private lateinit var readOnlyBar: TextView
    private lateinit var toolbarScroll: View
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCount: TextView
    private lateinit var selRename: MaterialButton
    private lateinit var selOpenWith: MaterialButton
    private lateinit var selDetails: MaterialButton
    private lateinit var selMove: MaterialButton
    private lateinit var selCopy: MaterialButton
    private lateinit var selDelete: MaterialButton
    private lateinit var selShare: MaterialButton
    private lateinit var searchRow: LinearLayout
    private lateinit var searchEdit: EditText

    private var selectMode = false
    private val selected = LinkedHashSet<String>()
    private var query = ""
    private val cancelFlag = AtomicBoolean(false)
    private var busy: AlertDialog? = null

    private data class Transfer(val mode: String, val entries: List<Entry>)
    private var pendingTransfer: Transfer? = null
    private var pendingGrant: (() -> Unit)? = null
    private var regrantTree: Uri? = null

    /** Usuário confirmou a pasta de novo no seletor do Android (para liberar escrita). */
    private val grantLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val old = regrantTree
        val after = pendingGrant
        regrantTree = null
        pendingGrant = null
        if (uri == null) return@registerForActivityResult
        if (Storage.isExternal(uri)) TempSources.add(uri.toString()) else Storage.persistTree(this, uri)
        if (old != null && uri != old) Storage.replaceSource(this, old, uri)
        if (uri != tree) {
            // escolheu outra pasta: abre a pasta nova
            val root = DocumentsContractHelper.rootDocId(uri)
            startActivity(
                Intent(this, BrowserActivity::class.java)
                    .putExtra("tree", uri.toString())
                    .putExtra("doc", root)
                    .putExtra("title", Storage.treeName(this, uri) ?: "Pasta")
            )
            finish()
            return@registerForActivityResult
        }
        updateReadOnlyBar()
        if (Storage.canWrite(this, tree)) {
            after?.invoke()
        } else {
            Toast.makeText(this, "O Android não liberou alterações nesta pasta (talvez seja só leitura).", Toast.LENGTH_LONG).show()
        }
    }

    /** Voltou da tela de escolher pasta de destino (Copiar/Mover). */
    private val pickDest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val p = pendingTransfer
        pendingTransfer = null
        val data = res.data
        if (res.resultCode != RESULT_OK || data == null || p == null) return@registerForActivityResult
        val dstTree = data.getStringExtra("tree")?.let { Uri.parse(it) } ?: return@registerForActivityResult
        val dstDoc = data.getStringExtra("doc") ?: return@registerForActivityResult
        performTransfer(p.mode, p.entries, dstTree, dstDoc)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tree = Uri.parse(intent.getStringExtra("tree") ?: run { finish(); return })
        docId = intent.getStringExtra("doc") ?: run { finish(); return }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(16), dp(12), dp(16), 0)
        }

        // ---- Cabeçalho ----
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(button("←") { finish() })
        header.addView(
            label(intent.getStringExtra("title") ?: "Pasta", 20f, bold = true).apply {
                setPadding(dp(14), 0, 0, 0)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(button("🔀  Aleatório") { startRandom() })
        header.addView(button("⇅  Ordenar") { showSortMenu() })
        root.addView(header)

        // ---- Aviso de pasta só leitura ----
        readOnlyBar = label(
            "🔒 Esta pasta está só para leitura. Toque aqui para liberar renomear, apagar, copiar e mover.",
            13f, 0xFFFFB74D.toInt(), bold = true
        ).apply {
            background = roundBg(0xFF2B2114.toInt(), dp(10).toFloat())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { askGrant { } }
        }
        root.addView(readOnlyBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        // ---- Barra de ferramentas do gerenciador ----
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolbar.addView(button("＋  Nova pasta") { ensureWritable { askNewFolder() } })
        toolbar.addView(button("🔍  Pesquisar") { toggleSearch() })
        toolbar.addView(button("☑  Selecionar") { enterSelectMode() })
        toolbarScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(toolbar)
        }
        root.addView(toolbarScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        // ---- Barra de pesquisa ----
        searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        searchEdit = EditText(this).apply {
            hint = "Pesquisar pelo nome nesta pasta…"
            setHintTextColor(0xFF8A8A93.toInt())
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine(true)
            background = roundBg(0xFF222228.toInt(), dp(10).toFloat())
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        searchEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                rebuild()
            }
        })
        searchRow.addView(searchEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        searchRow.addView(button("✕") { closeSearch() })
        root.addView(searchRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        // ---- Barra de seleção (vários arquivos) ----
        selectionBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = roundBg(0xFF1F1F24.toInt(), dp(12).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val selTop = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        selectionCount = label("", 15f, 0xFFFFB74D.toInt(), bold = true)
        selTop.addView(selectionCount, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        selTop.addView(button("Selecionar tudo") { selectAllShown() })
        selTop.addView(button("✕  Cancelar") { exitSelection() })
        selectionBar.addView(selTop)

        val selActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        selRename = button("Renomear") { singleSelected()?.let { e -> ensureWritable { askRename(e) } } }
        selMove = button("Mover") { val s = selectedEntries(); if (s.isNotEmpty()) ensureWritable { startPicker("move", s) } }
        selCopy = button("Copiar") { val s = selectedEntries(); if (s.isNotEmpty()) startPicker("copy", s) }
        selDelete = button("Excluir") { val s = selectedEntries(); if (s.isNotEmpty()) ensureWritable { confirmDelete(s) } }
        selShare = button("Compartilhar") { shareSelected() }
        selOpenWith = button("Abrir com") { singleSelected()?.takeIf { !it.isDir }?.let { e -> openWith(e) } }
        selDetails = button("Detalhes") { singleSelected()?.let { e -> showDetails(e) } }
        listOf(selRename, selMove, selCopy, selDelete, selShare, selOpenWith, selDetails).forEach { selActions.addView(it) }
        selectionBar.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(selActions)
        })
        root.addView(selectionBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        status = label("Carregando…", 13f, 0xFF8A8A93.toInt()).apply { setPadding(dp(4), dp(8), 0, dp(8)) }
        root.addView(status)

        val cols = maxOf(2, resources.displayMetrics.widthPixels / dp(180))
        adapter = Adapter()
        val rv = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@BrowserActivity, cols)
            adapter = this@BrowserActivity.adapter
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
        }
        root.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        updateReadOnlyBar()
        updateSelectionUi()
    }

    override fun onResume() {
        super.onResume()
        updateReadOnlyBar()
        if (!loaded) load() else adapter.notifyDataSetChanged() // só atualiza o "continuar"
    }

    override fun onDestroy() {
        try { busy?.dismiss() } catch (e: Exception) { /* ok */ }
        busy = null
        super.onDestroy()
        io.shutdownNow()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            selectMode -> exitSelection()
            searchRow.visibility == View.VISIBLE -> closeSearch()
            else -> super.onBackPressed()
        }
    }

    // ---------------- Carregar / ordenar / filtrar ----------------

    private fun load() {
        io.execute {
            try {
                val list = Storage.listChildren(this, tree, docId)
                runOnUiThread {
                    all = list
                    loaded = true
                    val ids = list.mapTo(HashSet()) { it.docId }
                    if (selected.retainAll(ids)) updateSelectionUi()
                    rebuild()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Não consegui abrir esta pasta. Se for pendrive ou cartão, confira se está conectado."
                }
            }
        }
    }

    private val sortNames = arrayOf(
        "Nome (A → Z)", "Nome (Z → A)", "Data: mais novos primeiro", "Data: mais antigos primeiro",
        "Tamanho: maiores primeiro", "Tamanho: menores primeiro",
        "Tipo de arquivo (vídeo, áudio, foto)"
    )

    /** Ordena em segundo plano (com muitos arquivos, ordenar na tela principal travava o app). */
    private fun rebuild() {
        val token = ++buildToken
        val snapshot = all
        val mode = Prefs.sortMode.coerceIn(0, 6)
        val q = query
        val showAll = Prefs.showAllFiles
        io.execute {
            val base = snapshot.filter {
                (showAll || it.kind == Kind.DIR || it.kind == Kind.VIDEO || it.kind == Kind.AUDIO || it.kind == Kind.IMAGE) &&
                    (q.isEmpty() || it.name.contains(q, ignoreCase = true))
            }
            val cmp: Comparator<Entry> = when (mode) {
                1 -> compareByDescending<Entry> { it.sortKey }
                2 -> compareByDescending<Entry> { it.modified }
                3 -> compareBy<Entry> { it.modified }
                4 -> compareByDescending<Entry> { it.size }
                5 -> compareBy<Entry> { it.size }
                6 -> compareBy<Entry>(
                    { when (it.kind) { Kind.VIDEO -> 0; Kind.AUDIO -> 1; Kind.IMAGE -> 2; Kind.DIR -> 3; else -> 4 } },
                    { it.ext },
                    { it.sortKey }
                )
                else -> compareBy<Entry> { it.sortKey }
            }
            val sorted = base.sortedWith(compareBy<Entry> { it.kind != Kind.DIR }.then(cmp))
            val d = sorted.count { it.kind == Kind.DIR }
            val v = sorted.count { it.kind == Kind.VIDEO || it.kind == Kind.AUDIO }
            val i = sorted.count { it.kind == Kind.IMAGE }
            val o = sorted.count { it.kind == Kind.SUBTITLE || it.kind == Kind.OTHER }
            runOnUiThread {
                if (token == buildToken) {
                    shown = sorted
                    val ids = sorted.mapTo(HashSet()) { it.docId }
                    if (selected.retainAll(ids)) updateSelectionUi()
                    status.text = when {
                        q.isNotEmpty() -> if (sorted.isEmpty()) "Nada encontrado para “$q”."
                            else "${sorted.size} ${if (sorted.size == 1) "resultado" else "resultados"} para “$q”"
                        sorted.isEmpty() -> "Nada para mostrar aqui.  ·  segure um item para opções"
                        else -> "$d pastas · $v vídeos/áudios · $i fotos" +
                            (if (o > 0) " · $o outros" else "") +
                            "  ·  ${sortNames[mode]}  ·  segure um item para opções"
                    }
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun startRandom() {
        val media = shown.filter { it.kind == Kind.VIDEO || it.kind == Kind.AUDIO }
        val imgs = shown.filter { it.kind == Kind.IMAGE }
        when {
            media.isNotEmpty() && imgs.isNotEmpty() -> AlertDialog.Builder(this)
                .setTitle("Aleatório de quê?")
                .setItems(arrayOf("Vídeos e áudios", "Fotos")) { _, which ->
                    if (which == 0) playRandom(media) else showRandom(imgs)
                }
                .setNegativeButton("Fechar", null)
                .show()
            media.isNotEmpty() -> playRandom(media)
            imgs.isNotEmpty() -> showRandom(imgs)
            else -> Toast.makeText(this, "Não há vídeos nem fotos nesta pasta.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playRandom(list: List<Entry>) {
        Session.set(list, Random.nextInt(list.size), all, shuffle = true)
        startActivity(Intent(this, PlayerActivity::class.java))
    }

    private fun showRandom(list: List<Entry>) {
        Session.set(list, 0, all, shuffle = true)
        startActivity(Intent(this, ImageViewerActivity::class.java))
    }

    private fun showSortMenu() {
        AlertDialog.Builder(this)
            .setTitle("Ordenar por")
            .setSingleChoiceItems(sortNames, Prefs.sortMode.coerceIn(0, 6)) { dlg, which ->
                Prefs.sortMode = which
                rebuild()
                dlg.dismiss()
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    // ---------------- Abrir itens ----------------

    private fun open(e: Entry) {
        when (e.kind) {
            Kind.DIR -> startActivity(
                Intent(this, BrowserActivity::class.java)
                    .putExtra("tree", tree.toString())
                    .putExtra("doc", e.docId)
                    .putExtra("title", e.name)
            )
            Kind.VIDEO, Kind.AUDIO -> {
                val list = shown.filter { it.kind == Kind.VIDEO || it.kind == Kind.AUDIO }
                Session.set(list, list.indexOf(e), all)
                startActivity(Intent(this, PlayerActivity::class.java))
            }
            Kind.IMAGE -> {
                val list = shown.filter { it.kind == Kind.IMAGE }
                Session.set(list, list.indexOf(e), all)
                startActivity(Intent(this, ImageViewerActivity::class.java))
            }
            else -> openWith(e)
        }
    }

    private fun openWith(e: Entry) {
        try {
            val mime = e.mime.ifBlank { "*/*" }
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(e.uri, mime)
                clipData = ClipData.newRawUri("", e.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "Abrir com"))
        } catch (ex: ActivityNotFoundException) {
            toast("Nenhum app instalado abriu esse tipo de arquivo.")
        } catch (ex: Exception) {
            toast("Não consegui abrir: ${friendly(ex)}")
        }
    }

    // ---------------- Seleção ----------------

    private fun enterSelectMode() {
        selectMode = true
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun exitSelection() {
        selectMode = false
        selected.clear()
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun toggleSelection(e: Entry) {
        if (!selected.remove(e.docId)) selected.add(e.docId)
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun selectAllShown() {
        selected.clear()
        selected.addAll(shown.map { it.docId })
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun selectedEntries(): List<Entry> = shown.filter { it.docId in selected }

    private fun singleSelected(): Entry? = selectedEntries().singleOrNull()

    private fun updateSelectionUi() {
        selectionBar.visibility = if (selectMode) View.VISIBLE else View.GONE
        toolbarScroll.visibility = if (selectMode) View.GONE else View.VISIBLE
        if (!selectMode) return
        val sel = selectedEntries()
        selectionCount.text = when {
            sel.isEmpty() -> "Toque nos itens para selecionar"
            sel.size == 1 -> "1 selecionado"
            else -> "${sel.size} selecionados"
        }
        val single = sel.size == 1
        selRename.visibility = if (single) View.VISIBLE else View.GONE
        selOpenWith.visibility = if (single && !sel[0].isDir) View.VISIBLE else View.GONE
        selDetails.visibility = if (single) View.VISIBLE else View.GONE
        val any = sel.isNotEmpty()
        selMove.isEnabled = any
        selCopy.isEnabled = any
        selDelete.isEnabled = any
        selShare.isEnabled = any
    }

    private fun shareSelected() {
        val sel = selectedEntries().filter { !it.isDir }
        if (sel.isEmpty()) {
            toast("Pastas não dá para compartilhar. Selecione arquivos.")
            return
        }
        try {
            val uris = ArrayList(sel.map { it.uri })
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = sel[0].mime.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, uris[0])
                    clipData = ClipData.newRawUri("", uris[0])
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    val cd = ClipData.newRawUri("", uris[0])
                    for (i in 1 until uris.size) cd.addItem(ClipData.Item(uris[i]))
                    clipData = cd
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, "Compartilhar"))
        } catch (ex: Exception) {
            toast("Não consegui compartilhar: ${friendly(ex)}")
        }
    }

    private fun showDetails(e: Entry) {
        val type = Storage.kindLabel(e.kind) + if (e.mime.isNotBlank()) "  (${e.mime})" else ""
        val size = if (e.isDir) "Pasta" else formatSize(e.size)
        val date = if (e.modified > 0) formatDate(e.modified) else "Não informado pelo Android"
        AlertDialog.Builder(this)
            .setTitle("Detalhes")
            .setMessage("Nome: ${e.name}\n\nTipo: $type\n\nTamanho: $size\n\nModificado: $date")
            .setPositiveButton("Fechar", null)
            .show()
    }

    // ---------------- Permissão de escrita ----------------

    private fun updateReadOnlyBar() {
        if (!::readOnlyBar.isInitialized) return
        readOnlyBar.visibility = if (Storage.canWrite(this, tree)) View.GONE else View.VISIBLE
    }

    private fun askGrant(after: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Liberar alterações nesta pasta?")
            .setMessage("O Meu Player precisa que você confirme esta pasta mais uma vez no seletor do Android para poder renomear, apagar, copiar, mover e criar pastas aqui. Nada é alterado nesse passo.")
            .setPositiveButton("Liberar") { _, _ ->
                regrantTree = tree
                pendingGrant = after
                grantLauncher.launch(tree)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun ensureWritable(after: () -> Unit) {
        if (Storage.canWrite(this, tree)) after() else askGrant(after)
    }

    // ---------------- Nova pasta ----------------

    private fun askNewFolder() {
        val input = EditText(this).apply {
            hint = "Nome da pasta"
            setHintTextColor(0xFF8A8A93.toInt())
            setTextColor(Color.WHITE)
            textSize = 17f
            setSingleLine(true)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Nova pasta")
            .setView(box)
            .setPositiveButton("Criar", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                when {
                    name.isEmpty() -> input.error = "Digite um nome"
                    !validName(name) -> input.error = invalidNameMsg
                    else -> {
                        dlg.dismiss()
                        doCreateFolder(name)
                    }
                }
            }
        }
        dlg.show()
    }

    private fun doCreateFolder(name: String) {
        showBusy("Criando pasta…", cancellable = false)
        io.execute {
            val res = runCatching {
                val free = Storage.freeNameIn(this, tree, docId, name, isDir = true)
                Storage.createFolder(this, tree, docId, free)
            }
            runOnUiThread {
                hideBusy()
                res.fold(
                    onSuccess = { uri ->
                        if (uri == null) toast("Não consegui criar a pasta.") else {
                            toast("Pasta criada.")
                            exitSelection()
                            load()
                        }
                    },
                    onFailure = { toast("Não consegui criar a pasta: ${friendly(it)}") }
                )
            }
        }
    }

    // ---------------- Renomear ----------------

    private val invalidNameMsg = "Nome inválido. Não use / \\ : * ? \" < > |"

    private fun validName(n: String): Boolean =
        n.isNotEmpty() && n != "." && n != ".." && n.none { it in "/\\:*?\"<>|" }

    private fun askRename(e: Entry) {
        val input = EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8A8A93.toInt())
            textSize = 17f
            setSingleLine(true)
            setText(e.name)
            val dot = if (e.isDir) -1 else e.name.lastIndexOf('.')
            if (dot > 0) setSelection(0, dot) else setSelection(0, e.name.length)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Renomear")
            .setView(box)
            .setPositiveButton("Renomear", null)
            .setNegativeButton("Cancelar", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                when {
                    name.isEmpty() -> input.error = "Digite um nome"
                    !validName(name) -> input.error = invalidNameMsg
                    name == e.name -> dlg.dismiss()
                    else -> {
                        dlg.dismiss()
                        doRename(e, name)
                    }
                }
            }
        }
        dlg.show()
    }

    private fun doRename(e: Entry, newName: String) {
        showBusy("Renomeando…", cancellable = false)
        io.execute {
            val res = runCatching {
                val conflict = Storage.listChildren(this, tree, docId, includeHidden = true)
                    .any { it.docId != e.docId && it.name.equals(newName, ignoreCase = true) }
                if (conflict) throw IllegalArgumentException("já existe \"$newName\" nesta pasta")
                Storage.rename(this, e.uri, newName)
            }
            runOnUiThread {
                hideBusy()
                res.fold(
                    onSuccess = { uri ->
                        if (uri == null) toast("Não consegui renomear.") else {
                            toast("Renomeado para \"$newName\".")
                            exitSelection()
                            load()
                        }
                    },
                    onFailure = { toast("Não consegui renomear: ${friendly(it)}") }
                )
            }
        }
    }

    // ---------------- Excluir ----------------

    private fun confirmDelete(entries: List<Entry>) {
        val n = entries.size
        val names = entries.take(6).joinToString("\n") { "• ${it.name}" } +
            if (n > 6) "\n… e mais ${n - 6}" else ""
        val hasDir = entries.any { it.isDir }
        AlertDialog.Builder(this)
            .setTitle(if (n == 1) "Apagar \"${entries[0].name}\"?" else "Apagar $n itens?")
            .setMessage(
                names + "\n\n" +
                    (if (hasDir) "Pastas são apagadas com tudo o que está dentro. " else "") +
                    "Apagar é definitivo: não tem lixeira e não dá para desfazer."
            )
            .setPositiveButton("Apagar") { _, _ -> doDelete(entries) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun doDelete(entries: List<Entry>) {
        showBusy("Apagando…", cancellable = false)
        io.execute {
            var ok = 0
            val failed = ArrayList<Pair<String, String>>()
            for (e in entries) {
                try {
                    if (Storage.delete(this, e.uri)) ok++ else failed.add(e.name to "o Android não deixou")
                } catch (ex: Exception) {
                    failed.add(e.name to friendly(ex))
                }
            }
            runOnUiThread {
                hideBusy()
                if (failed.isEmpty()) {
                    toast("Apagados: $ok ${if (ok == 1) "item" else "itens"}.")
                } else {
                    AlertDialog.Builder(this)
                        .setTitle(if (ok > 0) "Apagados $ok · falharam ${failed.size}" else "Não deu certo")
                        .setMessage(failed.joinToString("\n") { "• ${it.first} — ${it.second}" })
                        .setPositiveButton("Entendi", null)
                        .show()
                }
                exitSelection()
                load()
            }
        }
    }

    // ---------------- Copiar / Mover ----------------

    private fun startPicker(mode: String, entries: List<Entry>) {
        pendingTransfer = Transfer(mode, entries)
        pickDest.launch(
            Intent(this, FolderPickerActivity::class.java)
                .putExtra("mode", mode)
                .putExtra("tree", tree.toString())
        )
    }

    private fun performTransfer(mode: String, entries: List<Entry>, dstTree: Uri, dstDoc: String) {
        if (entries.isEmpty()) return
        val moving = mode == "move"
        if (dstTree == tree && dstDoc == docId) {
            toast("Os itens já estão nesta pasta.")
            return
        }
        if (!Storage.canWrite(this, dstTree)) {
            toast("A pasta de destino está só para leitura.")
            return
        }
        val self = entries.firstOrNull { it.isDir && dstTree == tree && (dstDoc == it.docId || dstDoc.startsWith(it.docId + "/")) }
        if (self != null) {
            AlertDialog.Builder(this)
                .setTitle("Não dá para fazer isso")
                .setMessage("A pasta \"${self.name}\" não pode ir para dentro dela mesma.")
                .setPositiveButton("Entendi", null)
                .show()
            return
        }
        val srcParent = docId
        cancelFlag.set(false)
        showBusy(if (moving) "Movendo…" else "Copiando…", cancellable = true)
        io.execute {
            val existing = try {
                Storage.listChildren(this, dstTree, dstDoc, includeHidden = true)
                    .mapTo(HashSet()) { it.name.lowercase() }
            } catch (ex: Exception) {
                runOnUiThread {
                    hideBusy()
                    AlertDialog.Builder(this)
                        .setTitle("Não consegui abrir a pasta de destino")
                        .setMessage("Confira se o cartão ou pendrive está conectado e tente de novo.")
                        .setPositiveButton("Entendi", null)
                        .show()
                }
                return@execute
            }
            var ok = 0
            var cancelled = false
            val failed = ArrayList<Pair<String, String>>()
            for (e in entries) {
                if (cancelFlag.get()) { cancelled = true; break }
                if (moving && dstTree == tree && dstDoc == srcParent) {
                    failed.add(e.name to "já está nesta pasta")
                    continue
                }
                try {
                    val name = Storage.uniqueName(existing, e.name, e.isDir)
                    val done = if (moving) {
                        Storage.moveEntry(this, tree, srcParent, e, dstTree, dstDoc, name) { cancelFlag.get() }
                    } else {
                        Storage.copyEntry(this, tree, e, dstTree, dstDoc, name) { cancelFlag.get() } != null
                    }
                    if (done) {
                        ok++
                        existing.add(name.lowercase())
                    } else {
                        failed.add(e.name to "o Android não deixou")
                    }
                } catch (ce: CancelledException) {
                    cancelled = true
                    break
                } catch (ex: Exception) {
                    failed.add(e.name to friendly(ex))
                }
            }
            runOnUiThread {
                hideBusy()
                val doneWord = if (moving) "Movidos" else "Copiados"
                when {
                    cancelled -> if (ok > 0) toast("Cancelado. $doneWord: $ok ${if (ok == 1) "item" else "itens"}.")
                                else toast("Cancelado. Nada foi alterado.")
                    failed.isEmpty() -> toast("$doneWord: $ok ${if (ok == 1) "item" else "itens"}.")
                    else -> AlertDialog.Builder(this)
                        .setTitle(if (ok > 0) "$doneWord $ok · falharam ${failed.size}" else "Não deu certo")
                        .setMessage(failed.joinToString("\n") { "• ${it.first} — ${it.second}" })
                        .setPositiveButton("Entendi", null)
                        .show()
                }
                exitSelection()
                load()
            }
        }
    }

    // ---------------- Pesquisa ----------------

    private fun toggleSearch() {
        if (searchRow.visibility == View.VISIBLE) {
            closeSearch()
        } else {
            searchRow.visibility = View.VISIBLE
            searchEdit.requestFocus()
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(searchEdit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun closeSearch() {
        searchEdit.setText("")
        query = ""
        searchRow.visibility = View.GONE
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(searchEdit.windowToken, 0)
    }

    // ---------------- Utilidades ----------------

    private fun showBusy(message: String, cancellable: Boolean) {
        hideBusy()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(22), dp(24), dp(10))
        }
        box.addView(ProgressBar(this))
        box.addView(label(message, 16f).apply { setPadding(dp(16), 0, 0, 0) })
        val b = AlertDialog.Builder(this).setView(box).setCancelable(false)
        if (cancellable) b.setNegativeButton("Cancelar", null)
        val dlg = b.create()
        if (cancellable) {
            dlg.setOnShowListener {
                dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                    cancelFlag.set(true)
                    val btn = dlg.getButton(AlertDialog.BUTTON_NEGATIVE)
                    btn.isEnabled = false
                    btn.text = "Cancelando…"
                }
            }
        }
        busy = dlg
        dlg.show()
    }

    private fun hideBusy() {
        try { busy?.dismiss() } catch (e: Exception) { /* ok */ }
        busy = null
    }

    private fun friendly(t: Throwable): String = when (t) {
        is CancelledException -> "cancelado"
        is SecurityException -> "sem permissão para alterar nesta pasta"
        is java.io.FileNotFoundException -> "arquivo ou pasta não encontrado"
        is IllegalArgumentException -> t.message ?: "nome inválido"
        is java.io.IOException -> t.message?.takeIf { it.isNotBlank() } ?: "erro ao ler ou gravar"
        else -> t.message?.takeIf { it.isNotBlank() } ?: "erro inesperado"
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 bytes"
        if (bytes < 1024L) return "$bytes bytes"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = bytes / 1024.0
        var i = 0
        while (v >= 1024.0 && i < units.lastIndex) { v /= 1024.0; i++ }
        return String.format(Locale("pt", "BR"), "%.1f %s", v, units[i])
    }

    private fun formatDate(ms: Long): String =
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(ms))

    private fun selectedFrameBg(): GradientDrawable = GradientDrawable().apply {
        setColor(0xFF2B2114.toInt())
        setStroke(dp(2), 0xFFFF9800.toInt())
        cornerRadius = dp(12).toFloat()
    }

    // ---------------- Grade ----------------

    inner class VH(
        val root: LinearLayout,
        val frame: FrameLayout,
        val thumb: ImageView,
        val icon: TextView,
        val badge: TextView,
        val check: TextView,
        val name: TextView,
        val sub: TextView
    ) : RecyclerView.ViewHolder(root)

    inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val c = this@BrowserActivity
            val frame = FrameLayout(c).apply {
                background = roundBg(0xFF222228.toInt(), dp(12).toFloat())
                outlineProvider = ViewOutlineProvider.BACKGROUND
                clipToOutline = true
            }
            val icon = label("📁", 44f).apply { gravity = Gravity.CENTER }
            frame.addView(icon, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val thumb = ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            frame.addView(thumb, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            val badge = label("▶", 12f).apply {
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = roundBg(0xAA000000.toInt(), dp(8).toFloat())
            }
            frame.addView(badge, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).apply { setMargins(dp(6), 0, 0, dp(6)) })
            val check = label("✓", 16f, bold = true).apply {
                gravity = Gravity.CENTER
                setTextColor(Color.BLACK)
                background = roundBg(0xFFFF9800.toInt(), dp(13).toFloat())
            }
            frame.addView(check, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.END).apply {
                setMargins(dp(6), dp(6), dp(6), 0)
            })

            val name = label("", 13f).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(2), dp(6), dp(2), 0)
            }
            val sub = label("", 11f, 0xFF8A8A93.toInt()).apply {
                setPadding(dp(2), dp(2), dp(2), 0)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val root = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6), dp(6), dp(6), dp(6))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(120)))
            root.addView(name)
            root.addView(sub)
            return VH(root, frame, thumb, icon, badge, check, name, sub)
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val e = shown[position]
            val sel = e.docId in selected
            h.name.text = e.name
            h.name.setTextColor(if (sel) 0xFFFFB74D.toInt() else Color.WHITE)
            h.frame.background = if (sel) selectedFrameBg() else roundBg(0xFF222228.toInt(), dp(12).toFloat())
            h.check.visibility = if (sel) View.VISIBLE else View.GONE
            if (e.isDir) {
                h.sub.visibility = View.GONE
            } else {
                h.sub.visibility = View.VISIBLE
                h.sub.text = formatSize(e.size)
            }
            Glide.with(h.thumb).clear(h.thumb)
            h.thumb.setImageDrawable(null)
            h.badge.visibility = View.GONE
            when (e.kind) {
                Kind.DIR -> h.icon.text = "📁"
                Kind.AUDIO -> h.icon.text = "🎵"
                Kind.VIDEO -> {
                    h.icon.text = "🎬"
                    h.badge.visibility = View.VISIBLE
                    h.badge.text = if (Prefs.getResume(e.uri) > 0) "▶ continuar" else "▶"
                    Glide.with(h.thumb).load(e.uri)
                        .apply(RequestOptions().frame(1_000_000).centerCrop().override(420, 260).diskCacheStrategy(DiskCacheStrategy.NONE))
                        .into(h.thumb)
                }
                Kind.IMAGE -> {
                    h.icon.text = "🖼"
                    Glide.with(h.thumb).load(e.uri)
                        .apply(RequestOptions().centerCrop().override(420, 260).diskCacheStrategy(DiskCacheStrategy.NONE))
                        .into(h.thumb)
                }
                Kind.SUBTITLE -> {
                    h.icon.text = "💬"
                    h.badge.visibility = View.VISIBLE
                    h.badge.text = e.ext.uppercase().ifBlank { "LEG" }
                }
                Kind.OTHER -> {
                    h.icon.text = "📄"
                    if (e.ext.isNotBlank() && e.ext.length <= 5) {
                        h.badge.visibility = View.VISIBLE
                        h.badge.text = e.ext.uppercase()
                    }
                }
            }
            h.root.setOnClickListener {
                if (selectMode) toggleSelection(e) else open(e)
            }
            h.root.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                if (!selectMode) {
                    selectMode = true
                    selected.add(e.docId)
                    updateSelectionUi()
                    notifyDataSetChanged()
                } else {
                    toggleSelection(e)
                }
                true
            }
        }

        override fun onViewRecycled(h: VH) {
            Glide.with(h.thumb).clear(h.thumb)
        }

        override fun getItemCount() = shown.size
    }
}
