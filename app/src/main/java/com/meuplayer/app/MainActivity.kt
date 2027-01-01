package com.meuplayer.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout
    private val io = Executors.newSingleThreadExecutor()

    private val pickTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (Storage.isExternal(uri)) {
                // Disco externo: não guarda permissão nem nome. Vale só enquanto o app está em uso.
                TempSources.add(uri.toString())
                Toast.makeText(
                    this,
                    "Disco externo: nada fica salvo no tablet. Da próxima vez você escolhe de novo.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                // Guarda leitura E escrita: é o que permite renomear, apagar, copiar, mover e criar pasta.
                Storage.persistTree(this, uri)
                Prefs.addSource(uri.toString())
            }
            refresh()
        }
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openSingle(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF121212.toInt())
            setPadding(dp(20), dp(16), dp(20), dp(12))
        }

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            label("Meu Player NOVO", 26f, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(button("⚙  Ajustes") { showSettings() })
        root.addView(header)
        root.addView(
            label("✔ VERSÃO 9 NOVA · gerenciador de arquivos: segure um item para renomear, apagar, copiar ou mover", 18f, 0xFF4CAF50.toInt(), bold = true)
                .apply { setPadding(0, dp(6), 0, dp(6)) }
        )

        val actions = LinearLayout(this).apply { setPadding(0, dp(12), 0, dp(8)) }
        actions.addView(button("＋  Adicionar pasta") { pickTree.launch(null) })
        actions.addView(
            button("Abrir um arquivo") { pickFile.launch(arrayOf("*/*")) },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(10) }
        )
        root.addView(actions)

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(
            ScrollView(this).apply { addView(listBox) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (!Prefs.hasPin && !Prefs.pinAsked) {
            Prefs.pinAsked = true
            AlertDialog.Builder(this)
                .setTitle("Proteger com senha?")
                .setMessage("Com senha, ninguém abre suas fotos e vídeos sem digitá-la. Você pode mudar isso depois em Ajustes.")
                .setPositiveButton("Definir senha") { _, _ ->
                    startActivity(Intent(this, LockActivity::class.java).putExtra("mode", "set"))
                }
                .setNegativeButton("Agora não", null)
                .show()
        }
    }

    private fun refresh() {
        val all = Prefs.sources().map { it to false } + TempSources.list.toList().map { it to true }
        io.execute {
            val names = all.map { Storage.treeName(this, Uri.parse(it.first)) }
            runOnUiThread { render(all, names) }
        }
    }

    private fun render(sources: List<Pair<String, Boolean>>, names: List<String?>) {
        listBox.removeAllViews()
        // disco externo que foi desconectado some da lista sozinho
        sources.forEachIndexed { i, p -> if (p.second && names.getOrNull(i) == null) TempSources.remove(p.first) }
        val items = sources.indices.filter { !(sources[it].second && names.getOrNull(it) == null) }
        if (items.isEmpty()) {
            listBox.addView(label(
                "Nenhuma pasta ainda.\n\nToque em “Adicionar pasta” e escolha onde estão seus vídeos e fotos.\n\n" +
                    "Pastas do tablet ficam salvas. Pendrive, cartão e HD externo NÃO ficam salvos: " +
                    "você escolhe de novo cada vez, e nada deles fica guardado no tablet.",
                16f, 0xFFB0B0B8.toInt()
            ).apply { setPadding(0, dp(24), 0, 0) })
            return
        }
        items.forEach { i ->
            val s = sources[i].first
            val isTemp = sources[i].second
            val name = names.getOrNull(i)
            val card = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = roundBg(0xFF1F1F24.toInt(), dp(16).toFloat())
                setPadding(dp(20), dp(18), dp(20), dp(18))
                isClickable = true
                isFocusable = true
            }
            card.addView(label(if (isTemp) "💾" else "📁", 28f))
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), 0, 0, 0)
            }
            col.addView(label(name ?: "Pasta indisponível", 18f, bold = true))
            col.addView(label(
                when {
                    isTemp -> "Disco externo · não fica salvo · segure para tirar da lista"
                    name == null -> "Indisponível · segure para remover"
                    else -> "Toque para abrir · segure para remover"
                },
                13f, 0xFF8A8A93.toInt()
            ))
            card.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(label("›", 28f, 0xFF8A8A93.toInt()))
            card.setOnClickListener {
                val tree = Uri.parse(s)
                startActivity(
                    Intent(this, BrowserActivity::class.java)
                        .putExtra("tree", s)
                        .putExtra("doc", DocumentsContractHelper.rootDocId(tree))
                        .putExtra("title", name ?: "Pasta")
                )
            }
            card.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle(if (isTemp) "Tirar este disco da lista?" else "Remover esta pasta da lista?")
                    .setMessage("Os arquivos não são apagados.")
                    .setPositiveButton("Sim") { _, _ ->
                        if (isTemp) {
                            TempSources.remove(s)
                        } else {
                            Storage.releaseTree(this, Uri.parse(s))
                            Prefs.removeSource(s)
                        }
                        refresh()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
                true
            }
            listBox.addView(card, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) })
        }
    }

    private fun openSingle(uri: Uri) {
        val e = Storage.entryFromUri(this, uri)
        when (e.kind) {
            Kind.VIDEO, Kind.AUDIO -> {
                Session.set(listOf(e), 0, emptyList())
                startActivity(Intent(this, PlayerActivity::class.java))
            }
            Kind.IMAGE -> {
                Session.set(listOf(e), 0, emptyList())
                startActivity(Intent(this, ImageViewerActivity::class.java))
            }
            else -> Toast.makeText(this, "Esse tipo de arquivo não é de vídeo, áudio ou imagem.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showSettings() {
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()

        labels.add(if (Prefs.hasPin) "Alterar senha" else "Definir senha")
        actions.add { startActivity(Intent(this, LockActivity::class.java).putExtra("mode", "set")) }

        if (Prefs.hasPin) {
            labels.add("Remover senha")
            actions.add {
                AlertDialog.Builder(this)
                    .setTitle("Remover a senha?")
                    .setMessage("O app vai abrir sem pedir senha.")
                    .setPositiveButton("Remover") { _, _ -> Prefs.clearPin(); Toast.makeText(this, "Senha removida.", Toast.LENGTH_SHORT).show() }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
            val graceLabel = when (Prefs.graceMs) {
                0L -> "na hora"
                30_000L -> "30 segundos"
                120_000L -> "2 minutos"
                else -> "10 minutos"
            }
            labels.add("Pedir senha de novo depois de: $graceLabel")
            actions.add {
                Prefs.graceMs = when (Prefs.graceMs) {
                    0L -> 30_000L
                    30_000L -> 120_000L
                    120_000L -> 600_000L
                    else -> 0L
                }
                Toast.makeText(this, "Alterado.", Toast.LENGTH_SHORT).show()
            }
        }

        labels.add("Nas pastas, mostrar todos os arquivos (para o gerenciador): " + if (Prefs.showAllFiles) "sim" else "não, só vídeos/áudios/fotos")
        actions.add {
            Prefs.showAllFiles = !Prefs.showAllFiles
            Toast.makeText(this, "Alterado. Vale ao abrir uma pasta.", Toast.LENGTH_LONG).show()
        }

        labels.add("Capturas de tela: " + if (Prefs.secureScreen) "bloqueadas (recomendado)" else "permitidas")
        actions.add {
            Prefs.secureScreen = !Prefs.secureScreen
            Toast.makeText(this, "Vale a partir das próximas telas que você abrir.", Toast.LENGTH_LONG).show()
        }

        AlertDialog.Builder(this)
            .setTitle("Ajustes")
            .setItems(labels.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }
}

object DocumentsContractHelper {
    fun rootDocId(tree: Uri): String = android.provider.DocumentsContract.getTreeDocumentId(tree)
}
