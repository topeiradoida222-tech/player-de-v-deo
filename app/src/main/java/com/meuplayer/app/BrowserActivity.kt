package com.meuplayer.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import androidx.appcompat.app.AlertDialog
import android.widget.Toast
import kotlin.random.Random
import java.util.concurrent.Executors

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tree = Uri.parse(intent.getStringExtra("tree") ?: run { finish(); return })
        docId = intent.getStringExtra("doc") ?: run { finish(); return }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(button("←") { finish() })
        header.addView(
            label(intent.getStringExtra("title") ?: "Pasta", 20f, bold = true).apply {
                setPadding(dp(14), 0, 0, 0)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(button("🔀  Aleatório") { startRandom() })
        header.addView(button("⇅  Ordenar") { showSortMenu() })
        root.addView(header)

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
    }

    override fun onResume() {
        super.onResume()
        if (!loaded) load() else adapter.notifyDataSetChanged() // só atualiza o "continuar"
    }

    private fun load() {
        io.execute {
            try {
                val list = Storage.listChildren(this, tree, docId)
                runOnUiThread {
                    all = list
                    loaded = true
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
        io.execute {
            val base = snapshot.filter {
                it.kind == Kind.DIR || it.kind == Kind.VIDEO || it.kind == Kind.AUDIO || it.kind == Kind.IMAGE
            }
            val cmp: Comparator<Entry> = when (mode) {
                1 -> compareByDescending<Entry> { it.sortKey }
                2 -> compareByDescending<Entry> { it.modified }
                3 -> compareBy<Entry> { it.modified }
                4 -> compareByDescending<Entry> { it.size }
                5 -> compareBy<Entry> { it.size }
                6 -> compareBy<Entry>(
                    { when (it.kind) { Kind.VIDEO -> 0; Kind.AUDIO -> 1; Kind.IMAGE -> 2; else -> 3 } },
                    { it.ext },
                    { it.sortKey }
                )
                else -> compareBy<Entry> { it.sortKey }
            }
            val sorted = base.sortedWith(compareBy<Entry> { it.kind != Kind.DIR }.then(cmp))
            val d = sorted.count { it.kind == Kind.DIR }
            val v = sorted.count { it.kind == Kind.VIDEO || it.kind == Kind.AUDIO }
            val i = sorted.count { it.kind == Kind.IMAGE }
            runOnUiThread {
                if (token == buildToken) {
                    shown = sorted
                    status.text = if (sorted.isEmpty()) "Nada para mostrar aqui." else
                        "$d pastas · $v vídeos/áudios · $i fotos  ·  ${sortNames[mode]}"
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
            else -> {}
        }
    }

    inner class VH(
        val root: LinearLayout,
        val thumb: ImageView,
        val icon: TextView,
        val badge: TextView,
        val name: TextView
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

            val name = label("", 13f).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(2), dp(6), dp(2), 0)
            }
            val root = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6), dp(6), dp(6), dp(10))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(120)))
            root.addView(name)
            return VH(root, thumb, icon, badge, name)
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            val e = shown[position]
            h.name.text = e.name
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
                else -> {}
            }
            h.root.setOnClickListener { open(e) }
        }

        override fun onViewRecycled(h: VH) {
            Glide.with(h.thumb).clear(h.thumb)
        }

        override fun getItemCount() = shown.size
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }
}
