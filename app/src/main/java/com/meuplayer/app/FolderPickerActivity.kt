package com.meuplayer.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

/**
 * Escolhe a pasta de destino para Copiar ou Mover.
 * Mostra os locais (pastas adicionadas + discos externos), deixa navegar pelas subpastas e confirmar.
 */
class FolderPickerActivity : AppCompatActivity() {

    private data class Loc(val tree: Uri, val docId: String, val name: String)

    private lateinit var titleView: TextView
    private lateinit var pathView: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var confirm: com.google.android.material.button.MaterialButton
    private val io = Executors.newSingleThreadExecutor()

    private val stack = ArrayList<Loc>()
    private var atLocations = false
    private var token = 0
    private var pendingTree: Uri? = null
    private var pendingConfirm: ((Uri) -> Unit)? = null

    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val old = pendingTree
        val after = pendingConfirm
        pendingTree = null
        pendingConfirm = null
        if (uri == null || old == null) return@registerForActivityResult
        if (Storage.isExternal(uri)) {
            TempSources.add(uri.toString())
        } else {
            Storage.persistTree(this, uri)
        }
        if (uri != old && old.toString().startsWith("content://com.android.externalstorage.documents/")) {
            Storage.replaceSource(this, old, uri)
        }
        if (!Storage.canWrite(this, uri)) {
            Toast.makeText(this, "O Android não liberou alterações nesta pasta (talvez seja só leitura).", Toast.LENGTH_LONG).show()
            render()
            return@registerForActivityResult
        }
        if (uri != old) {
            // escolheu outra pasta no seletor: passa a trabalhar nela
            stack.clear()
            stack.add(Loc(uri, rootDocId(uri), Storage.treeName(this, uri) ?: "Pasta"))
            atLocations = false
        }
        render()
        after?.invoke(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("mode") ?: "copy"
        val verb = if (mode == "move") "Mover" else "Copiar"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(button("←") { goBack() })
        titleView = label("$verb para…", 20f, bold = true).apply {
            setPadding(dp(14), 0, 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(button("🏠 Locais") {
            if (!atLocations) {
                stack.clear()
                showLocations()
            }
        })
        root.addView(header)

        pathView = label("", 13f, 0xFFFFB74D.toInt()).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) }
        root.addView(pathView)

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(
            ScrollView(this).apply { addView(listBox) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        confirm = button("✅  $verb para esta pasta") { confirmHere() }
        root.addView(confirm, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)

        val startTree = intent.getStringExtra("tree")?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (startTree != null) {
            stack.add(Loc(startTree, rootDocId(startTree), Storage.treeName(this, startTree) ?: "Pasta"))
            atLocations = false
        } else {
            atLocations = true
        }
        render()
    }

    private fun rootDocId(tree: Uri): String = try {
        DocumentsContractHelper.rootDocId(tree)
    } catch (e: Exception) { "" }

    private fun goBack() {
        if (!atLocations) {
            stack.clear()
            showLocations()
        } else {
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        goBack()
    }

    private fun showLocations() {
        atLocations = true
        render()
    }

    private fun render() {
        val t = ++token
        listBox.removeAllViews()
        if (atLocations) {
            pathView.text = "Escolha onde salvar"
            confirm.visibility = View.GONE
            renderLocations(t)
        } else {
            val cur = stack.lastOrNull() ?: run { showLocations(); return }
            pathView.text = stack.joinToString("  ›  ") { it.name }
            confirm.visibility = View.VISIBLE
            renderFolder(t, cur)
        }
    }

    private fun addRow(text: String, sub: String?, arrow: Boolean, onClick: () -> Unit) {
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
        listBox.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })
    }

    private fun addNote(text: String) {
        listBox.addView(
            label(text, 15f, 0xFFB0B0B8.toInt()).apply { setPadding(dp(4), dp(16), dp(4), dp(4)) }
        )
    }

    private fun renderLocations(t: Int) {
        val saved = Prefs.sources()
        val temp = TempSources.list.toList()
        if (saved.isEmpty() && temp.isEmpty()) addNote("Nenhuma pasta adicionada ainda.")
        io.execute {
            val named = (saved.map { it to false } + temp.map { it to true }).map { (s, ext) ->
                Triple(s, ext, runCatching { Storage.treeName(this, Uri.parse(s)) }.getOrNull())
            }
            runOnUiThread {
                if (t != token) return@runOnUiThread
                for ((s, ext, name) in named) {
                    val tree = Uri.parse(s)
                    val writable = Storage.canWrite(this, tree)
                    val title = (if (ext) "💾  " else "📁  ") + (name ?: "Pasta indisponível")
                    val sub = when {
                        name == null -> "Indisponível agora"
                        !writable -> "🔒 Só leitura · toque para liberar alterações"
                        ext -> "Disco externo · toque para usar"
                        else -> "Toque para escolher uma pasta aqui dentro"
                    }
                    addRow(title, sub, name != null) {
                        if (name == null) {
                            Toast.makeText(this, "Essa pasta não está disponível agora.", Toast.LENGTH_SHORT).show()
                        } else if (!writable) {
                            askGrant(tree) { openTree(it) }
                        } else {
                            openTree(tree)
                        }
                    }
                }
                addRow("➕  Outra pasta no aparelho…", "Escolher pelo seletor do Android", true) {
                    pendingTree = Uri.parse("content://meuplayer.picker.none")
                    pickTree.launch(null)
                }
            }
        }
    }

    private fun openTree(tree: Uri) {
        val root = rootDocId(tree)
        if (root.isEmpty()) {
            Toast.makeText(this, "Não consegui abrir esta pasta.", Toast.LENGTH_SHORT).show()
            return
        }
        stack.clear()
        stack.add(Loc(tree, root, Storage.treeName(this, tree) ?: "Pasta"))
        atLocations = false
        render()
    }

    private fun renderFolder(t: Int, cur: Loc) {
        listBox.addView(label("Carregando…", 14f, 0xFF8A8A93.toInt()).apply { setPadding(dp(4), dp(12), dp(4), 0) })
        io.execute {
            val dirs = try {
                Storage.listChildren(this, cur.tree, cur.docId)
                    .filter { it.isDir }
                    .sortedBy { it.sortKey }
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (t != token) return@runOnUiThread
                listBox.removeAllViews()
                if (dirs == null) {
                    addNote("Não consegui abrir esta pasta. Se for cartão ou pendrive, confira se está conectado.")
                    return@runOnUiThread
                }
                if (dirs.isEmpty()) {
                    addNote("Nenhuma subpasta aqui.\nPara usar esta pasta como destino, toque no botão laranja abaixo.")
                }
                for (d in dirs) {
                    addRow("📁  ${d.name}", null, true) {
                        stack.add(Loc(cur.tree, d.docId, d.name))
                        render()
                    }
                }
            }
        }
    }

    private fun askGrant(tree: Uri, after: (Uri) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Liberar alterações nesta pasta?")
            .setMessage("O Android precisa que você confirme a pasta de novo para o Meu Player poder copiar, mover, renomear ou apagar aqui. Nada é alterado nesse passo.")
            .setPositiveButton("Liberar") { _, _ ->
                pendingTree = tree
                pendingConfirm = after
                pickTree.launch(tree)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmHere() {
        val cur = stack.lastOrNull() ?: return
        if (!Storage.canWrite(this, cur.tree)) {
            askGrant(cur.tree) { confirmHere() }
            return
        }
        setResult(
            RESULT_OK,
            Intent()
                .putExtra("tree", cur.tree.toString())
                .putExtra("doc", cur.docId)
                .putExtra("name", cur.name)
        )
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }
}
