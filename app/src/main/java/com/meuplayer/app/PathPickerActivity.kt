package com.meuplayer.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.io.File
import java.util.concurrent.Executors

/**
 * Escolhe a pasta de destino para Copiar ou Mover, usando o acesso direto à memória
 * (memória interna, cartão SD e pendrive). Devolve o caminho escolhido no extra "path".
 */
class PathPickerActivity : AppCompatActivity() {

    private lateinit var titleView: TextView
    private lateinit var pathView: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var confirm: MaterialButton
    private val io = Executors.newSingleThreadExecutor()

    private var volumes: List<Volume> = emptyList()
    private val stack = ArrayList<File>()
    private var atLocations = true
    private var token = 0
    private var mode = "copy"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AllFiles.hasAccess(this)) {
            Toast.makeText(this, "Libere o “Acesso a todos os arquivos” primeiro (card na tela inicial).", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        mode = intent.getStringExtra("mode") ?: "copy"
        val verb = if (mode == "move") "Mover" else "Copiar"
        volumes = AllFiles.volumes(this)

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
            if (!atLocations) showLocations()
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
        root.addView(
            confirm,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        setContentView(root)

        val startPath = intent.getStringExtra("startPath").orEmpty()
        val start = if (startPath.isNotBlank()) File(startPath) else null
        val v = if (start != null) AllFiles.volumeOf(volumes, start.absolutePath) else null
        if (start != null && v != null && start.isDirectory) {
            // monta o caminho da raiz do volume até a pasta atual
            val chain = ArrayList<File>()
            var f: File? = start
            while (f != null) {
                chain.add(f)
                if (f.absolutePath == v.root.absolutePath) break
                val p = f.parentFile ?: break
                if (!AllFiles.isInside(p, v.root)) break
                f = p
            }
            chain.reverse()
            stack.clear()
            stack.addAll(chain)
            atLocations = chain.isEmpty()
        } else {
            atLocations = true
        }
        render()
    }

    private fun showLocations() {
        stack.clear()
        atLocations = true
        render()
    }

    private fun goBack() {
        if (!atLocations) {
            if (stack.size > 1) {
                stack.removeAt(stack.size - 1)
                render()
            } else {
                showLocations()
            }
        } else {
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!atLocations) {
            if (stack.size > 1) {
                stack.removeAt(stack.size - 1)
                render()
            } else {
                showLocations()
            }
        } else {
            finish()
        }
    }

    private fun volumeOfRoot(root: File?): Volume? =
        root?.let { AllFiles.volumeOf(volumes, it.absolutePath) }

    private fun trail(): String {
        if (stack.isEmpty()) return "Escolha onde salvar"
        val first = stack.first()
        val v = volumeOfRoot(first)
        val parts = ArrayList<String>()
        if (v != null && first.absolutePath == v.root.absolutePath) {
            parts.add(v.label)
            for (i in 1 until stack.size) parts.add(stack[i].name)
        } else {
            for (f in stack) parts.add(f.name)
        }
        return parts.joinToString("  ›  ")
    }

    private fun render() {
        val t = ++token
        listBox.removeAllViews()
        if (atLocations) {
            pathView.text = "Escolha onde salvar (memória, cartão SD ou pendrive)"
            confirm.visibility = View.GONE
            renderLocations()
        } else {
            val cur = stack.lastOrNull() ?: run { showLocations(); return }
            val v = volumeOfRoot(stack.first())
            titleView.text = v?.label ?: (if (mode == "move") "Mover para…" else "Copiar para…")
            pathView.text = trail()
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
        listBox.addView(
            row,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(10) }
        )
    }

    private fun addNote(text: String) {
        listBox.addView(
            label(text, 15f, 0xFFB0B0B8.toInt()).apply { setPadding(dp(4), dp(16), dp(4), dp(4)) }
        )
    }

    private fun renderLocations() {
        if (volumes.isEmpty()) {
            addNote("Nenhum armazenamento encontrado. Se for cartão SD ou pendrive, confira se está conectado.")
            return
        }
        addNote("Toque em um local para abrir. Depois entre nas pastas e toque no botão laranja para confirmar o destino.")
        for (v in volumes) {
            val icon = when {
                v.primary -> "📂"
                v.label.contains("USB", true) || v.label.contains("pendrive", true) -> "🔌"
                else -> "💾"
            }
            val free = AllFiles.freeSpaceText(v.root)
            val sub = (if (free != null) "$free · " else "") + "Toque para abrir"
            addRow("$icon  ${v.label}", sub, true) {
                stack.clear()
                stack.add(v.root)
                atLocations = false
                render()
            }
        }
    }

    private fun renderFolder(t: Int, cur: File) {
        listBox.addView(
            label("Carregando…", 14f, 0xFF8A8A93.toInt()).apply { setPadding(dp(4), dp(12), dp(4), 0) }
        )
        io.execute {
            val dirs: List<File>? = try {
                cur.listFiles()
                    ?.filter { it.isDirectory }
                    ?.sortedWith(compareBy<File> { Storage.sortKey(it.name) })
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                if (t != token) return@runOnUiThread
                listBox.removeAllViews()
                if (dirs == null) {
                    addNote("Não consegui abrir esta pasta. O Android bloqueia Android/data e Android/obb; se for cartão ou pendrive, confira se está conectado.")
                    return@runOnUiThread
                }
                if (dirs.isEmpty()) {
                    addNote("Nenhuma subpasta aqui.\nPara usar esta pasta como destino, toque no botão abaixo.")
                }
                for (d in dirs) {
                    addRow("📁  ${d.name}", null, true) {
                        stack.add(d)
                        render()
                    }
                }
            }
        }
    }

    private fun confirmHere() {
        val cur = stack.lastOrNull() ?: return
        if (!cur.isDirectory) {
            Toast.makeText(this, "Esta pasta não está disponível agora.", Toast.LENGTH_SHORT).show()
            return
        }
        setResult(RESULT_OK, Intent().putExtra("path", cur.absolutePath))
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }
}
