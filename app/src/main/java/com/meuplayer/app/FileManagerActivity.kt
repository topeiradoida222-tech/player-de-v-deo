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
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.google.android.material.button.MaterialButton
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gerenciador de arquivos com acesso à memória inteira (permissão "Acesso a todos os arquivos"):
 * mostra a raiz do armazenamento interno, do cartão SD e do pendrive, com renomear, apagar,
 * copiar, mover, criar pasta, pesquisar, selecionar vários, compartilhar, abrir com e detalhes.
 * Vídeos, áudios e fotos abrem no player/fotos do Meu Player.
 */
class FileManagerActivity : AppCompatActivity() {

    private lateinit var titleView: TextView
    private lateinit var pathView: TextView
    private lateinit var status: TextView
    private lateinit var sortBtn: MaterialButton
    private lateinit var toolbarScroll: View
    private lateinit var selectionBar: LinearLayout
    private lateinit var selectionCount: TextView
    private lateinit var selRename: MaterialButton
    private lateinit var selMove: MaterialButton
    private lateinit var selCopy: MaterialButton
    private lateinit var selDelete: MaterialButton
    private lateinit var selShare: MaterialButton
    private lateinit var selOpenWith: MaterialButton
    private lateinit var selDetails: MaterialButton
    private lateinit var searchRow: LinearLayout
    private lateinit var searchEdit: EditText
    private lateinit var grid: RecyclerView
    private lateinit var locationsBox: ScrollView
    private lateinit var locationsList: LinearLayout
    private lateinit var adapter: Adapter
    private val io = Executors.newSingleThreadExecutor()

    private var uiBuilt = false
    private var firstResume = true
    private var volumes: List<Volume> = emptyList()
    private var rootVolume: Volume? = null
    private var currentDir: File? = null
    private var atLocations = true
    private var all: List<FileItem> = emptyList()
    private var shown: List<FileItem> = emptyList()
    private var buildToken = 0
    private var loadToken = 0
    private var selectMode = false
    private val selected = LinkedHashSet<String>()
    private var query = ""
    private val cancelFlag = AtomicBoolean(false)
    private var busy: AlertDialog? = null

    private data class Transfer(val mode: String, val items: List<FileItem>)
    private var pendingTransfer: Transfer? = null

    private val pickDest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val p = pendingTransfer
        pendingTransfer = null
        val data = res.data
        if (res.resultCode != RESULT_OK || data == null || p == null) return@registerForActivityResult
        val dst = data.getStringExtra("path")?.let { File(it) } ?: return@registerForActivityResult
        performTransfer(p.mode, p.items, dst)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AllFiles.hasAccess(this)) {
            showPermissionScreen()
            return
        }
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        if (!uiBuilt) {
            if (AllFiles.hasAccess(this)) recreate()
            return
        }
        if (firstResume) { firstResume = false; return }
        // arquivos podem ter mudado enquanto o app estava fora (ou ao voltar do player)
        if (atLocations) {
            volumes = AllFiles.volumes(this)
            render()
        } else {
            load()
        }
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
            uiBuilt && searchRow.visibility == View.VISIBLE -> closeSearch()
            else -> goUp()
        }
    }

    // ---------------- Tela de permissão ----------------

    private fun showPermissionScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(24), dp(24), dp(24), dp(24))
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(label("📂 Gerenciador de arquivos", 26f, bold = true))
        root.addView(
            label(
                "Para mostrar a memória inteira do tablet (e o cartão SD / pendrive), o Meu Player precisa da permissão “Acesso a todos os arquivos” do Android.\n\n" +
                    "Toque no botão abaixo, procure “Meu Player NOVO” na lista (ou ligue o botão “Permitir acesso para gerenciar todos os arquivos”) e volte para cá.\n\n" +
                    "Isso não apaga nada e você pode desligar depois em Ajustes.",
                16f, 0xFFB0B0B8.toInt()
            ).apply { setPadding(0, dp(16), 0, dp(16)) }
        )
        root.addView(button("Abrir Ajustes para liberar") {
            if (!AllFiles.openSettings(this)) {
                Toast.makeText(this, "Não consegui abrir a tela de Ajustes. Vá em Ajustes → Apps → Meu Player NOVO → Acesso especial → Acesso a todos os arquivos.", Toast.LENGTH_LONG).show()
            }
        })
        root.addView(button("← Voltar") { finish() })
        setContentView(root)
    }

    // ---------------- Interface ----------------

    private fun buildUi() {
        volumes = AllFiles.volumes(this)
        val startPath = intent.getStringExtra("path")
        if (startPath != null) {
            val f = File(startPath)
            rootVolume = AllFiles.volumeOf(volumes, f.absolutePath)
            currentDir = when {
                f.isDirectory -> f
                rootVolume != null -> rootVolume!!.root
                else -> f.parentFile
            }
            atLocations = currentDir == null
        } else {
            atLocations = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(16), dp(12), dp(16), 0)
        }

        // ---- Cabeçalho ----
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(button("←") { goUp() })
        titleView = label("Gerenciador de arquivos", 20f, bold = true).apply {
            setPadding(dp(14), 0, 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sortBtn = button("⇅  Ordenar") { showSortMenu() }
        header.addView(sortBtn)
        root.addView(header)

        // ---- Caminho da pasta ----
        pathView = label("", 13f, 0xFFFFB74D.toInt()).apply { setPadding(dp(4), dp(8), dp(4), dp(4)) }
        root.addView(pathView)

        // ---- Barra de ferramentas ----
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolbar.addView(button("🏠  Locais") {
            if (!atLocations) {
                atLocations = true
                exitSelection(notify = false)
                query = ""; searchEdit.setText(""); searchRow.visibility = View.GONE; hideKeyboard()
                render()
            }
        })
        toolbar.addView(button("＋  Nova pasta") { askNewFolder() })
        toolbar.addView(button("🔍  Pesquisar") { toggleSearch() })
        toolbar.addView(button("☑  Selecionar") { enterSelectMode() })
        toolbarScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(toolbar)
        }
        root.addView(toolbarScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        // ---- Pesquisa ----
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

        // ---- Barra de seleção ----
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
        selRename = button("Renomear") { singleSelected()?.let { e -> askRename(e) } }
        selMove = button("Mover") { val s = selectedEntries(); if (s.isNotEmpty()) startPicker("move", s) }
        selCopy = button("Copiar") { val s = selectedEntries(); if (s.isNotEmpty()) startPicker("copy", s) }
        selDelete = button("Excluir") { val s = selectedEntries(); if (s.isNotEmpty()) confirmDelete(s) }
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

        // ---- Conteúdo: grade de arquivos OU lista de locais ----
        val cols = maxOf(2, resources.displayMetrics.widthPixels / dp(180))
        adapter = Adapter()
        grid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@FileManagerActivity, cols)
            adapter = this@FileManagerActivity.adapter
            clipToPadding = false
            setPadding(0, 0, 0, dp(16))
        }
        locationsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        locationsBox = ScrollView(this).apply {
            addView(locationsList)
            visibility = View.GONE
        }
        val content = FrameLayout(this)
        content.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(locationsBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        uiBuilt = true
        render()
    }

    private fun makeRow(text: String, sub: String?, arrow: Boolean, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(0xFF1F1F24.toInt(), dp(12).toFloat())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label(text, 17f))
        if (sub != null) col.addView(label(sub, 12f, 0xFF8A8A93.toInt()))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (arrow) row.addView(label("›", 24f, 0xFF8A8A93.toInt()))
        return row
    }

    private fun render() {
        if (!uiBuilt) return
        if (atLocations) {
            titleView.text = "Gerenciador de arquivos"
            pathView.text = "Escolha um local"
            toolbarScroll.visibility = View.GONE
            searchRow.visibility = View.GONE
            selectionBar.visibility = View.GONE
            sortBtn.visibility = View.GONE
            status.text = "Memória do tablet, cartão SD e pendrive. O Android bloqueia apenas Android/data e Android/obb."
            grid.visibility = View.GONE
            locationsBox.visibility = View.VISIBLE
            renderLocations()
            return
        }
        val dir = currentDir ?: run { atLocations = true; render(); return }
        val rv = rootVolume
        titleView.text = if (rv != null && dir.absolutePath == rv.root.absolutePath) rv.label else dir.name.ifEmpty { "Pasta" }
        pathView.text = trail(dir)
        sortBtn.visibility = View.VISIBLE
        grid.visibility = View.VISIBLE
        locationsBox.visibility = View.GONE
        updateSelectionUi()
        load()
    }

    private fun renderLocations() {
        locationsList.removeAllViews()
        locationsList.addView(
            label("Toque em um local para abrir e ver todas as pastas e arquivos.", 15f, 0xFFB0B0B8.toInt())
                .apply { setPadding(dp(4), dp(8), dp(4), dp(4)) }
        )
        if (volumes.isEmpty()) {
            locationsList.addView(
                label("Nenhum armazenamento encontrado. Se for cartão SD ou pendrive, confira se está conectado.", 15f, 0xFFB0B0B8.toInt())
                    .apply { setPadding(dp(4), dp(16), dp(4), 0) }
            )
            return
        }
        for (v in volumes) {
            val icon = when {
                v.primary -> "📂"
                v.label.contains("USB", true) || v.label.contains("pendrive", true) -> "🔌"
                else -> "💾"
            }
            val free = AllFiles.freeSpaceText(v.root)
            val sub = (if (free != null) "$free · " else "") + "Toque para abrir"
            locationsList.addView(
                makeRow("$icon  ${v.label}", sub, true) {
                    rootVolume = v
                    openDir(v.root)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            )
        }
        locationsList.addView(
            label("Dica: dentro das pastas, segure um arquivo para renomear, apagar, copiar ou mover. O Android bloqueia Android/data e Android/obb.", 13f, 0xFF8A8A93.toInt())
                .apply { setPadding(dp(4), dp(16), dp(4), dp(8)) }
        )
    }

    // ---------------- Navegação ----------------

    private fun trail(dir: File): String {
        val rv = rootVolume ?: return dir.absolutePath
        val names = ArrayList<String>()
        var f: File? = dir
        while (f != null) {
            if (f.absolutePath == rv.root.absolutePath) {
                names.add(rv.label)
                break
            }
            names.add(f.name)
            if (!AllFiles.isInside(f.parentFile ?: break, rv.root)) break
            f = f.parentFile
        }
        names.reverse()
        return names.joinToString("  ›  ")
    }

    private fun openDir(dir: File) {
        rootVolume = AllFiles.volumeOf(volumes, dir.absolutePath) ?: rootVolume
        currentDir = dir
        atLocations = false
        query = ""
        searchEdit.setText("")
        searchRow.visibility = View.GONE
        hideKeyboard()
        exitSelection(notify = true)
        render()
    }

    private fun goUp() {
        if (atLocations) { finish(); return }
        val dir = currentDir
        val rv = rootVolume
        val parent = dir?.parentFile
        if (dir == null || rv == null || dir.absolutePath == rv.root.absolutePath ||
            parent == null || !AllFiles.isInside(parent, rv.root)
        ) {
            atLocations = true
            query = ""
            searchEdit.setText("")
            searchRow.visibility = View.GONE
            hideKeyboard()
            exitSelection(notify = false)
            render()
            return
        }
        openDir(parent)
    }

    // ---------------- Carregar / ordenar / filtrar ----------------

    private fun load() {
        val dir = currentDir ?: return
        val t = ++loadToken
        io.execute {
            val res = runCatching {
                val fs = dir.listFiles() ?: throw IOException("sem acesso")
                fs.filter { !it.name.startsWith(".") }
                    .mapNotNull { f -> runCatching { FileItem(f) }.getOrNull() }
            }
            runOnUiThread {
                if (t != loadToken) return@runOnUiThread
                res.fold(
                    onSuccess = { list ->
                        all = list
                        val ids = list.mapTo(HashSet()) { it.file.absolutePath }
                        if (selected.retainAll(ids)) updateSelectionUi()
                        rebuild()
                    },
                    onFailure = {
                        all = emptyList()
                        shown = emptyList()
                        adapter.notifyDataSetChanged()
                        status.text = "Não consegui abrir esta pasta. O Android bloqueia Android/data e Android/obb; nas outras, confira se o cartão ou pendrive está conectado."
                    }
                )
            }
        }
    }

    private val sortNames = arrayOf(
        "Nome (A → Z)", "Nome (Z → A)", "Data: mais novos primeiro", "Data: mais antigos primeiro",
        "Tamanho: maiores primeiro", "Tamanho: menores primeiro",
        "Tipo de arquivo (vídeo, áudio, foto)"
    )

    private fun rebuild() {
        val token = ++buildToken
        val snapshot = all
        val mode = Prefs.sortMode.coerceIn(0, 6)
        val q = query
        io.execute {
            val base = snapshot.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
            val cmp: Comparator<FileItem> = when (mode) {
                1 -> compareByDescending<FileItem> { it.sortKey }
                2 -> compareByDescending<FileItem> { it.modified }
                3 -> compareBy<FileItem> { it.modified }
                4 -> compareByDescending<FileItem> { it.size }
                5 -> compareBy<FileItem> { it.size }
                6 -> compareBy<FileItem>(
                    { when (it.kind) { Kind.VIDEO -> 0; Kind.AUDIO -> 1; Kind.IMAGE -> 2; Kind.DIR -> 3; else -> 4 } },
                    { it.ext },
                    { it.sortKey }
                )
                else -> compareBy<FileItem> { it.sortKey }
            }
            val sorted = base.sortedWith(compareBy<FileItem> { !it.isDir }.then(cmp))
            val d = sorted.count { it.isDir }
            val v = sorted.count { it.kind == Kind.VIDEO || it.kind == Kind.AUDIO }
            val i = sorted.count { it.kind == Kind.IMAGE }
            val o = sorted.count { it.kind == Kind.SUBTITLE || it.kind == Kind.OTHER }
            runOnUiThread {
                if (token != buildToken) return@runOnUiThread
                shown = sorted
                val ids = sorted.mapTo(HashSet()) { it.file.absolutePath }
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

    private fun open(e: FileItem) {
        if (e.isDir) { openDir(e.file); return }
        when (e.kind) {
            Kind.VIDEO, Kind.AUDIO -> {
                val media = shown.filter { !it.isDir && (it.kind == Kind.VIDEO || it.kind == Kind.AUDIO) }
                val idx = media.indexOf(e).coerceAtLeast(0)
                Session.set(media.map { AllFiles.entryOf(it) }, idx, all.map { AllFiles.entryOf(it) })
                startActivity(Intent(this, PlayerActivity::class.java))
            }
            Kind.IMAGE -> {
                val imgs = shown.filter { !it.isDir && it.kind == Kind.IMAGE }
                val idx = imgs.indexOf(e).coerceAtLeast(0)
                Session.set(imgs.map { AllFiles.entryOf(it) }, idx, all.map { AllFiles.entryOf(it) })
                startActivity(Intent(this, ImageViewerActivity::class.java))
            }
            else -> openWith(e)
        }
    }

    private fun providerUri(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)

    private fun shareMime(f: File): String {
        val m = AllFiles.mimeOf(f)
        return if (m == "application/octet-stream") "*/*" else m
    }

    private fun openWith(e: FileItem) {
        try {
            val uri = providerUri(e.file)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, shareMime(e.file))
                clipData = ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "Abrir com"))
        } catch (ex: ActivityNotFoundException) {
            toast("Nenhum app instalado abriu esse tipo de arquivo.")
        } catch (ex: Exception) {
            toast("Não consegui abrir: ${friendly(ex)}")
        }
    }

    private fun shareSelected() {
        val sel = selectedEntries().filter { !it.isDir }
        if (sel.isEmpty()) {
            toast("Pastas não dá para compartilhar. Selecione arquivos.")
            return
        }
        try {
            val uris = ArrayList(sel.map { providerUri(it.file) })
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = shareMime(sel[0].file)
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

    private fun showDetails(e: FileItem) {
        val uri = Uri.fromFile(e.file)
        val mime = AllFiles.entryOf(e).mime
        val type = Storage.kindLabel(e.kind) + if (mime.isNotBlank()) "  ($mime)" else ""
        val size = if (e.isDir) "Pasta" else AllFiles.formatSize(e.size)
        val date = if (e.modified > 0) AllFiles.formatDate(e.modified) else "Não informado pelo Android"
        AlertDialog.Builder(this)
            .setTitle("Detalhes")
            .setMessage("Nome: ${e.name}\n\nTipo: $type\n\nTamanho: $size\n\nModificado: $date\n\nCaminho: ${e.file.absolutePath}")
            .setPositiveButton("Fechar", null)
            .show()
    }

    // ---------------- Seleção ----------------

    private fun enterSelectMode() {
        selectMode = true
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun exitSelection(notify: Boolean = true) {
        selectMode = false
        selected.clear()
        updateSelectionUi()
        if (notify) adapter.notifyDataSetChanged()
    }

    private fun toggleSelection(e: FileItem) {
        val key = e.file.absolutePath
        if (!selected.remove(key)) selected.add(key)
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun selectAllShown() {
        selected.clear()
        selected.addAll(shown.map { it.file.absolutePath })
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun selectedEntries(): List<FileItem> = shown.filter { it.file.absolutePath in selected }

    private fun singleSelected(): FileItem? = selectedEntries().singleOrNull()

    private fun updateSelectionUi() {
        if (!::selectionBar.isInitialized) return
        val inFolder = !atLocations
        selectionBar.visibility = if (inFolder && selectMode) View.VISIBLE else View.GONE
        toolbarScroll.visibility = if (inFolder && !selectMode) View.VISIBLE else View.GONE
        if (!inFolder || !selectMode) return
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

    // ---------------- Nova pasta ----------------

    private val invalidNameMsg = "Nome inválido. Não use / \\ : * ? \" < > |"

    private fun validName(n: String): Boolean =
        n.isNotEmpty() && n != "." && n != ".." && n.none { it in "/\\:*?\"<>|" }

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
        val dir = currentDir ?: return
        showBusy("Criando pasta…", cancellable = false)
        io.execute {
            val res = runCatching {
                val existing = (dir.listFiles() ?: emptyArray()).mapTo(HashSet()) { it.name.lowercase() }
                val free = Storage.uniqueName(existing, name, true)
                val target = File(dir, free)
                if (!target.mkdir()) throw IOException("o armazenamento recusou esse nome")
                target
            }
            runOnUiThread {
                hideBusy()
                res.fold(
                    onSuccess = {
                        toast("Pasta criada.")
                        exitSelection()
                        load()
                    },
                    onFailure = { toast("Não consegui criar a pasta: ${friendly(it)}") }
                )
            }
        }
    }

    // ---------------- Renomear ----------------

    private fun askRename(e: FileItem) {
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

    private fun doRename(e: FileItem, newName: String) {
        val dir = e.file.parentFile
        if (dir == null) { toast("Não consegui renomear."); return }
        showBusy("Renomeando…", cancellable = false)
        io.execute {
            val res = runCatching {
                val siblings = dir.listFiles() ?: emptyArray()
                val conflict = siblings.any { it.name != e.name && it.name.equals(newName, ignoreCase = true) }
                if (conflict) throw IllegalArgumentException("já existe \"$newName\" nesta pasta")
                val dst = File(dir, newName)
                var ok = e.file.renameTo(dst)
                if (!ok && e.name.equals(newName, ignoreCase = true) && e.file.exists()) {
                    // só mudou maiúscula/minúscula em cartão/memória que não diferencia: passa por um nome temporário
                    val tmp = File(dir, "ren_" + System.currentTimeMillis() + ".tmp")
                    if (e.file.renameTo(tmp)) {
                        ok = if (tmp.renameTo(dst)) true else { tmp.renameTo(e.file); false }
                    }
                }
                if (!ok) throw IOException("o armazenamento recusou esse nome")
                dst.name
            }
            runOnUiThread {
                hideBusy()
                res.fold(
                    onSuccess = {
                        toast("Renomeado para \"$newName\".")
                        exitSelection()
                        load()
                    },
                    onFailure = { toast("Não consegui renomear: ${friendly(it)}") }
                )
            }
        }
    }

    // ---------------- Excluir ----------------

    private fun confirmDelete(items: List<FileItem>) {
        val n = items.size
        val names = items.take(6).joinToString("\n") { "• ${it.name}" } +
            if (n > 6) "\n… e mais ${n - 6}" else ""
        val hasDir = items.any { it.isDir }
        AlertDialog.Builder(this)
            .setTitle(if (n == 1) "Apagar \"${items[0].name}\"?" else "Apagar $n itens?")
            .setMessage(
                names + "\n\n" +
                    (if (hasDir) "Pastas são apagadas com tudo o que está dentro. " else "") +
                    "Apagar é definitivo: não tem lixeira e não dá para desfazer."
            )
            .setPositiveButton("Apagar") { _, _ -> doDelete(items) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun doDelete(items: List<FileItem>) {
        showBusy("Apagando…", cancellable = false)
        io.execute {
            var ok = 0
            val failed = ArrayList<Pair<String, String>>()
            for (it in items) {
                try {
                    if (deleteRecursive(it.file)) ok++
                    else failed.add(it.name to "não consegui apagar (pode estar em uso ou protegido)")
                } catch (ex: Exception) {
                    failed.add(it.name to friendly(ex))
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

    private fun startPicker(mode: String, items: List<FileItem>) {
        pendingTransfer = Transfer(mode, items)
        pickDest.launch(
            Intent(this, PathPickerActivity::class.java)
                .putExtra("mode", mode)
                .putExtra("startPath", currentDir?.absolutePath ?: "")
        )
    }

    private fun performTransfer(mode: String, items: List<FileItem>, dstDir: File) {
        if (items.isEmpty()) return
        val moving = mode == "move"
        val srcDir = currentDir ?: return
        if (dstDir.absolutePath == srcDir.absolutePath) {
            toast("Os itens já estão nesta pasta.")
            return
        }
        val self = items.firstOrNull { it.isDir && AllFiles.isInside(dstDir, it.file) }
        if (self != null) {
            AlertDialog.Builder(this)
                .setTitle("Não dá para fazer isso")
                .setMessage("A pasta \"${self.name}\" não pode ir para dentro dela mesma.")
                .setPositiveButton("Entendi", null)
                .show()
            return
        }
        cancelFlag.set(false)
        showBusy(if (moving) "Movendo…" else "Copiando…", cancellable = true)
        io.execute {
            val existing = try {
                val fs = dstDir.listFiles() ?: throw IOException("sem acesso")
                fs.mapTo(HashSet()) { it.name.lowercase() }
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
            for (it in items) {
                if (cancelFlag.get()) { cancelled = true; break }
                try {
                    val name = Storage.uniqueName(existing, it.name, it.isDir)
                    val target = File(dstDir, name)
                    if (moving) moveRecursive(it.file, target) { cancelFlag.get() }
                    else copyWithRollback(it.file, target) { cancelFlag.get() }
                    ok++
                    existing.add(name.lowercase())
                } catch (ce: CancelledException) {
                    cancelled = true
                    break
                } catch (ex: Exception) {
                    failed.add(it.name to friendly(ex))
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

    private fun deleteRecursive(f: File): Boolean {
        if (f.isDirectory) {
            val kids = f.listFiles()
            if (kids != null) for (k in kids) if (!deleteRecursive(k)) return false
        }
        return f.delete()
    }

    private fun copyRecursive(src: File, dst: File, cancel: () -> Boolean) {
        if (cancel()) throw CancelledException()
        if (dst.exists()) throw IOException("já existe \"${dst.name}\" no destino")
        if (src.isDirectory) {
            if (!dst.mkdirs() && !dst.isDirectory) throw IOException("não consegui criar a pasta \"${dst.name}\"")
            val kids = src.listFiles() ?: throw IOException("não consegui ler \"${src.name}\"")
            for (k in kids) copyRecursive(k, File(dst, k.name), cancel)
        } else {
            src.inputStream().use { ins ->
                dst.outputStream().use { outs ->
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
            dst.setLastModified(src.lastModified())
        }
    }

    /** Copia; se falhar ou for cancelada no meio, apaga o que já tinha sido criado no destino. */
    private fun copyWithRollback(src: File, dst: File, cancel: () -> Boolean) {
        try {
            copyRecursive(src, dst, cancel)
        } catch (t: Throwable) {
            try { deleteRecursive(dst) } catch (e: Exception) { /* ok */ }
            throw t
        }
    }

    /** Move: tenta renomear (rápido, mesmo local). Se não der (outro cartão/memória), copia tudo e só então apaga o original. */
    private fun moveRecursive(src: File, dst: File, cancel: () -> Boolean) {
        if (cancel()) throw CancelledException()
        if (dst.exists()) throw IOException("já existe \"${dst.name}\" no destino")
        if (src.renameTo(dst)) return
        copyWithRollback(src, dst, cancel)
        if (!deleteRecursive(src)) {
            try { deleteRecursive(dst) } catch (e: Exception) { /* ok */ }
            throw IOException("copiei, mas não consegui apagar o original")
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
        hideKeyboard()
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow(searchEdit.windowToken, 0)
        } catch (e: Exception) { /* ok */ }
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
        is SecurityException -> "sem permissão nesta pasta"
        is FileNotFoundException -> "arquivo ou pasta não encontrado"
        is IllegalArgumentException -> t.message ?: "nome inválido"
        is IOException -> t.message?.takeIf { it.isNotBlank() } ?: "erro ao ler ou gravar"
        else -> t.message?.takeIf { it.isNotBlank() } ?: "erro inesperado"
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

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
            val c = this@FileManagerActivity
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
            val sel = e.file.absolutePath in selected
            h.name.text = e.name
            h.name.setTextColor(if (sel) 0xFFFFB74D.toInt() else Color.WHITE)
            h.frame.background = if (sel) selectedFrameBg() else roundBg(0xFF222228.toInt(), dp(12).toFloat())
            h.check.visibility = if (sel) View.VISIBLE else View.GONE
            if (e.isDir) {
                h.sub.visibility = View.GONE
            } else {
                h.sub.visibility = View.VISIBLE
                h.sub.text = AllFiles.formatSize(e.size)
            }
            Glide.with(h.thumb).clear(h.thumb)
            h.thumb.setImageDrawable(null)
            h.badge.visibility = View.GONE
            val fileUri = Uri.fromFile(e.file)
            when (e.kind) {
                Kind.DIR -> h.icon.text = "📁"
                Kind.AUDIO -> h.icon.text = "🎵"
                Kind.VIDEO -> {
                    h.icon.text = "🎬"
                    h.badge.visibility = View.VISIBLE
                    h.badge.text = if (Prefs.getResume(fileUri) > 0) "▶ continuar" else "▶"
                    Glide.with(h.thumb).load(fileUri)
                        .apply(RequestOptions().frame(1_000_000).centerCrop().override(420, 260).diskCacheStrategy(DiskCacheStrategy.NONE))
                        .into(h.thumb)
                }
                Kind.IMAGE -> {
                    h.icon.text = "🖼"
                    Glide.with(h.thumb).load(fileUri)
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
                    selected.add(e.file.absolutePath)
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
