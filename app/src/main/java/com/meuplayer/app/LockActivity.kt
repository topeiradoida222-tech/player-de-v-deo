package com.meuplayer.app

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

class LockActivity : AppCompatActivity() {

    private val setMode by lazy { intent.getStringExtra("mode") == "set" }
    private lateinit var msg: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)

        val root = FrameLayout(this).apply { setBackgroundColor(0xFF101018.toInt()) }
        val width = minOf(dp(420), resources.displayMetrics.widthPixels - dp(48))
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(box, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        box.addView(label("🔒", 54f))
        box.addView(label(if (setMode) "Definir senha" else "Meu Player", 24f, bold = true).apply {
            setPadding(0, dp(8), 0, dp(4))
        })
        box.addView(label(
            if (setMode) "Escolha uma senha (mínimo 4 caracteres)." else "Digite a senha para continuar.",
            15f, 0xFFB0B0B8.toInt()
        ).apply { setPadding(0, 0, 0, dp(20)) })

        val pass1 = field(if (setMode) "Nova senha" else "Senha")
        box.addView(pass1, lp())
        val pass2 = field("Repita a senha")
        if (setMode) box.addView(pass2, lp())

        msg = label("", 14f, 0xFFFF8A80.toInt()).apply { setPadding(0, dp(8), 0, dp(8)) }
        box.addView(msg)

        fun submit() {
            if (setMode) {
                val a = pass1.text.toString()
                val b = pass2.text.toString()
                when {
                    a.length < 4 -> msg.text = "A senha precisa ter pelo menos 4 caracteres."
                    a != b -> msg.text = "As senhas não são iguais."
                    else -> {
                        Prefs.setPin(a)
                        Prefs.pinAsked = true
                        App.unlocked = true
                        Toast.makeText(this, "Senha salva.", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            } else {
                val now = System.currentTimeMillis()
                if (now < Prefs.lockUntil) {
                    msg.text = "Aguarde ${(Prefs.lockUntil - now) / 1000 + 1}s para tentar de novo."
                    return
                }
                if (Prefs.checkPin(pass1.text.toString())) {
                    Prefs.failCount = 0
                    App.unlocked = true
                    finish()
                } else {
                    Prefs.failCount = Prefs.failCount + 1
                    pass1.text.clear()
                    if (Prefs.failCount >= 5) {
                        Prefs.failCount = 0
                        Prefs.lockUntil = now + 30_000
                        msg.text = "Muitas tentativas. Aguarde 30 segundos."
                    } else {
                        msg.text = "Senha incorreta."
                    }
                }
            }
        }

        val last = if (setMode) pass2 else pass1
        last.imeOptions = EditorInfo.IME_ACTION_DONE
        last.setOnEditorActionListener { _, _, _ -> submit(); true }

        box.addView(button(if (setMode) "Salvar senha" else "Entrar") { submit() }, lp())
        if (setMode) box.addView(button("Cancelar") { finish() }, lp())

        setContentView(root)
        pass1.requestFocus()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (setMode) finish() else finishAffinity()
            }
        })
    }

    private fun lp() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(6) }

    private fun field(hintText: String) = EditText(this).apply {
        hint = hintText
        setTextColor(Color.WHITE)
        setHintTextColor(0xFF77777F.toInt())
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSingleLine = true
        textSize = 18f
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!setMode) App.lockShowing = false
    }
}
