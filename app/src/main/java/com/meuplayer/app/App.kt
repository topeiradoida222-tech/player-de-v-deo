package com.meuplayer.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import com.bumptech.glide.Glide

/**
 * Cuida de duas coisas para TODAS as telas:
 *  1) bloqueio por senha (pede de novo depois que o app fica em segundo plano);
 *  2) FLAG_SECURE (impede print/gravação de tela e esconde a prévia nos apps recentes).
 */
class App : Application(), Application.ActivityLifecycleCallbacks {

    companion object {
        @Volatile var unlocked = false
        @Volatile var lockShowing = false
        private var started = 0
        private var bgAt = 0L

        fun needsLock(): Boolean = Prefs.hasPin && !unlocked
    }

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        // Limpeza: esquece qualquer disco externo que tenha sido guardado por versões antigas
        Prefs.sources().filter { Storage.isExternal(Uri.parse(it)) }.forEach { s ->
            try {
                contentResolver.releasePersistableUriPermission(Uri.parse(s), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) { /* ok */ }
            Prefs.removeSource(s)
        }
        Prefs.purgeExternalResume()
        Thread { try { Glide.get(this).clearDiskCache() } catch (e: Exception) { /* ok */ } }.start()
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityCreated(a: Activity, savedInstanceState: Bundle?) {
        if (Prefs.secureScreen) {
            a.window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
    }

    override fun onActivityStarted(a: Activity) {
        if (started == 0 && bgAt > 0) {
            val away = SystemClock.elapsedRealtime() - bgAt
            if (away > Prefs.graceMs) unlocked = false
            if (away > 120_000L) TempSources.clear() // esquece discos externos depois de 2 min fora
        }
        started++
        if (a !is LockActivity && needsLock()) {
            a.window.decorView.visibility = View.INVISIBLE
            if (!lockShowing) {
                lockShowing = true
                a.startActivity(Intent(a, LockActivity::class.java))
            }
        }
    }

    override fun onActivityResumed(a: Activity) {
        if (!needsLock()) a.window.decorView.visibility = View.VISIBLE
    }

    override fun onActivityStopped(a: Activity) {
        started--
        if (started <= 0) {
            started = 0
            bgAt = SystemClock.elapsedRealtime()
            Glide.get(this).clearMemory() // apaga as miniaturas da memória
        }
    }

    override fun onActivityPaused(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}
