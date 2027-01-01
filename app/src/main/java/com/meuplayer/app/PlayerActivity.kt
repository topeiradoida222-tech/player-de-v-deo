package com.meuplayer.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Player
import androidx.media3.common.util.RepeatModeUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var panel: LinearLayout
    private lateinit var playBtn: TextView
    private lateinit var shuffleBtn: TextView
    private lateinit var repeatBtn: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var timeCur: TextView
    private lateinit var timeDur: TextView
    private var dragging = false
    private lateinit var titleView: TextView
    private lateinit var speedLabel: TextView
    private lateinit var hud: TextView
    private lateinit var audio: AudioManager

    private val speeds = floatArrayOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    private var entries: List<Entry> = emptyList()
    private var siblings: List<Entry> = emptyList()
    private val subFiles: List<Entry> by lazy { siblings.filter { it.kind == Kind.SUBTITLE } }
    private var shuffleStart = false
    private var currentIdx = 0
    private var shouldPlay = true
    private var fill = false
    private var freeRotation = true
    private val handler = Handler(Looper.getMainLooper())
    private val hideHud = Runnable { hud.visibility = View.GONE }
    private val saver = object : Runnable {
        override fun run() {
            savePosition()
            handler.postDelayed(this, 3000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        if (!loadPlaylist()) {
            finish()
            return
        }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        buildPlayer()
        immersive()
    }

    private fun loadPlaylist(): Boolean {
        val data = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && data != null) {
            entries = listOf(Storage.entryFromUri(this, data))
            siblings = emptyList()
            currentIdx = 0
        } else {
            entries = Session.playlist
            siblings = Session.siblings
            currentIdx = Session.index.coerceIn(0, maxOf(0, entries.size - 1))
            shuffleStart = Session.shuffle
            Session.shuffle = false
        }
        return entries.isNotEmpty()
    }

    // ------------------------------------------------------------------ UI

    /**
     * Raiz do player: posiciona o vídeo e o painel NA MÃO, com coordenadas calculadas.
     * Não depende de gravity, weight nem wrap_content na vertical: o painel é sempre
     * desenhado colado na base da tela, com a altura exata que calculamos.
     */
    private class PlayerRoot(context: Context) : ViewGroup(context) {
        lateinit var video: View
        var hud: View? = null
        lateinit var panel: View
        var panelH = 0 // altura do painel em pixels (calculada em buildUi)

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            setMeasuredDimension(w, h)
            val exW = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
            video.measure(exW, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            val ph = panelH.coerceIn(0, h)
            panel.measure(exW, MeasureSpec.makeMeasureSpec(ph, MeasureSpec.EXACTLY))
            hud?.let {
                it.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST)
                )
            }
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l
            val h = b - t
            video.layout(0, 0, w, h)
            val ph = panelH.coerceIn(0, h)
            panel.layout(0, h - ph, w, h) // SEMPRE colado na base
            hud?.let {
                val hw = it.measuredWidth
                val hh = it.measuredHeight
                it.layout((w - hw) / 2, (h - hh) / 2, (w + hw) / 2, (h + hh) / 2)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        val root = PlayerRoot(this).apply { setBackgroundColor(Color.BLACK) }

        playerView = PlayerView(this).apply {
            useController = false // os controles são os nossos, ficam embaixo
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        root.video = playerView
        root.addView(playerView, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Alturas fixas (em dp) de cada faixa do painel.
        val padTop = dp(10)
        val titleH = dp(34)
        val rowSetH = dp(60)
        val rowMainH = dp(76)
        val timeH = dp(68)
        val padBottom = dp(14)
        root.panelH = padTop + titleH + rowSetH + rowMainH + timeH + padBottom

        // Painel de controles: TUDO na parte de baixo, nesta ordem:
        // título -> ajustes -> botões do vídeo -> linha do tempo (última, na base)
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), padTop, dp(12), padBottom)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x55000000, 0xF0000000.toInt())
            )
        }

        // título do vídeo
        titleView = label("", 18f).apply {
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(14), 0, dp(14), 0)
        }
        panel.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, titleH))

        // linha de ajustes: velocidade, volume, embaralhar, repetir, legenda, áudio, girar, preencher
        val rowSet = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        rowSet.addView(cell("−", 30f) { changeSpeed(-1) })
        speedLabel = label("1x", 20f, bold = true).apply { gravity = Gravity.CENTER }
        rowSet.addView(speedLabel, weightParams(1.3f))
        rowSet.addView(cell("+", 30f) { changeSpeed(+1) })
        rowSet.addView(cell("🔉", 26f) { changeVolume(-0.05f) })
        rowSet.addView(cell("🔊", 26f) { changeVolume(+0.05f) })
        shuffleBtn = cell("🔀", 26f) { toggleShuffle() }
        repeatBtn = cell("🔁", 26f) { cycleRepeat() }
        rowSet.addView(shuffleBtn)
        rowSet.addView(repeatBtn)
        rowSet.addView(cell("CC", 22f) { showTracks(C.TRACK_TYPE_TEXT) })
        rowSet.addView(cell("🎧", 26f) { showTracks(C.TRACK_TYPE_AUDIO) })
        rowSet.addView(cell("⟳", 30f) { toggleRotation() })
        rowSet.addView(cell("⛶", 30f) { toggleFill() })
        panel.addView(rowSet, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowSetH))

        // botões do vídeo: centralizados, logo acima da linha do tempo
        val rowMain = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        rowMain.addView(View(this), weightParams(1f))
        rowMain.addView(cell("⏮", 38f) { previous() })
        rowMain.addView(cell("⏪", 38f) { seekBy(-10_000) })
        playBtn = cell("⏸", 48f) { togglePlay() }
        rowMain.addView(playBtn)
        rowMain.addView(cell("⏩", 38f) { seekBy(10_000) })
        rowMain.addView(cell("⏭", 38f) { next() })
        rowMain.addView(View(this), weightParams(1f))
        panel.addView(rowMain, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowMainH))

        // linha do tempo: a última faixa, colada na base, com o voltar no canto inferior esquerdo
        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        timeRow.addView(cell("←", 44f) { finish() }, LinearLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.MATCH_PARENT))
        timeCur = label("0:00", 15f).apply { minWidth = dp(60); gravity = Gravity.CENTER }
        timeDur = label("0:00", 15f).apply { minWidth = dp(60); gravity = Gravity.CENTER }
        seekBar = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(0xFFFF7043.toInt())
            thumbTintList = ColorStateList.valueOf(0xFFFF7043.toInt())
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val d = player.duration
                        if (d > 0) timeCur.text = clock(d * p / 1000)
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar) {
                    dragging = true
                    keepPanel()
                }

                override fun onStopTrackingTouch(sb: SeekBar) {
                    val d = player.duration
                    if (d > 0) player.seekTo(d * sb.progress / 1000)
                    dragging = false
                    keepPanel()
                }
            })
        }
        timeRow.addView(timeCur, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        timeRow.addView(seekBar, weightParams(1f))
        timeRow.addView(timeDur, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel.addView(timeRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, timeH))

        root.panel = panel
        root.addView(panel, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, root.panelH))

        hud = label("", 26f).apply {
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
            background = roundBg(0xAA000000.toInt(), dp(16).toFloat())
            visibility = View.GONE
        }
        root.hud = hud
        root.addView(hud, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Gestos na tela do vídeo
        val g = Gestures()
        val detector = GestureDetector(this, g)
        playerView.setOnTouchListener { _, ev ->
            detector.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                g.finish()
            }
            true
        }

        setContentView(root)
    }

    private fun weightParams(w: Float) =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w)

    /** Botão de célula com largura igual aos vizinhos e altura da faixa inteira, bom para o dedão. */
    private fun cell(text: String, size: Float, onClick: () -> Unit): TextView =
        label(text, size).apply {
            gravity = Gravity.CENTER
            isClickable = true
            layoutParams = weightParams(1f)
            setOnClickListener {
                onClick()
                keepPanel()
            }
        }

    // -------------------------------------------------- Painel: mostrar/esconder

    private val hidePanelRun = Runnable {
        if (player.isPlaying && !dragging) panel.visibility = View.GONE
    }

    private fun keepPanel() {
        handler.removeCallbacks(hidePanelRun)
        if (player.isPlaying) handler.postDelayed(hidePanelRun, 4000)
    }

    private fun showPanel() {
        panel.visibility = View.VISIBLE
        keepPanel()
    }

    private fun togglePanel() {
        if (panel.visibility == View.VISIBLE) {
            handler.removeCallbacks(hidePanelRun)
            panel.visibility = View.GONE
        } else {
            showPanel()
        }
    }

    private fun clock(ms: Long): String {
        val s = ms.coerceAtLeast(0L) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
        else "%d:%02d".format(s / 60, s % 60)
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (panel.visibility == View.VISIBLE && !dragging) {
                val d = player.duration
                val p = player.currentPosition
                timeCur.text = clock(p)
                timeDur.text = if (d > 0) clock(d) else "--:--"
                seekBar.progress = if (d > 0) (p * 1000 / d).toInt().coerceIn(0, 1000) else 0
            }
            handler.postDelayed(this, 500)
        }
    }

    private fun updateToggles() {
        shuffleBtn.alpha = if (player.shuffleModeEnabled) 1f else 0.4f
        repeatBtn.text = if (player.repeatMode == Player.REPEAT_MODE_ONE) "🔂" else "🔁"
        repeatBtn.alpha = if (player.repeatMode == Player.REPEAT_MODE_OFF) 0.4f else 1f
        playBtn.text = if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) "⏸" else "▶"
    }

    private fun previous() {
        if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else player.seekTo(0)
    }

    private fun next() {
        if (player.hasNextMediaItem()) player.seekToNextMediaItem() else showHud("Último da lista")
    }

    private fun toggleShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        showHud(if (player.shuffleModeEnabled) "🔀 Aleatório ligado" else "🔀 Aleatório desligado")
    }

    private fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        showHud(
            when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> "🔁 Repetir todos"
                Player.REPEAT_MODE_ONE -> "🔂 Repetir este"
                else -> "Sem repetir"
            }
        )
    }

    private fun showTracks(type: Int) {
        val groups = player.currentTracks.groups.filter { it.type == type && it.length > 0 }
        if (groups.isEmpty()) {
            Toast.makeText(
                this,
                if (type == C.TRACK_TYPE_TEXT) "Este vídeo não tem legendas." else "Este vídeo só tem uma faixa de áudio.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val names = ArrayList<String>()
        if (type == C.TRACK_TYPE_TEXT) names.add("Sem legenda")
        groups.forEachIndexed { i, g ->
            val f = g.getTrackFormat(0)
            names.add(f.label ?: f.language ?: "Faixa ${i + 1}")
        }
        AlertDialog.Builder(this)
            .setTitle(if (type == C.TRACK_TYPE_TEXT) "Legenda" else "Áudio")
            .setItems(names.toTypedArray()) { _, which ->
                val params = player.trackSelectionParameters.buildUpon()
                if (type == C.TRACK_TYPE_TEXT) {
                    if (which == 0) {
                        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    } else {
                        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        params.setOverrideForType(TrackSelectionOverride(groups[which - 1].mediaTrackGroup, 0))
                    }
                } else {
                    params.setOverrideForType(TrackSelectionOverride(groups[which].mediaTrackGroup, 0))
                }
                player.trackSelectionParameters = params.build()
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    // -------------------------------------------------------------- Player

    private fun buildPlayer() {
        val factory = NextRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        player = ExoPlayer.Builder(this, factory)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.volume = Prefs.playerVolume
        player.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    entries.getOrNull(currentIdx)?.let { Prefs.clearResume(it.uri) }
                }
                currentIdx = player.currentMediaItemIndex
                updateTitle()
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                updateSpeedLabel()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateToggles()
                keepPanel()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateToggles()
            override fun onRepeatModeChanged(repeatMode: Int) = updateToggles()
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = updateToggles()

            override fun onPlayerError(error: PlaybackException) {
                val name = entries.getOrNull(player.currentMediaItemIndex)?.name ?: "arquivo"
                Toast.makeText(
                    this@PlayerActivity,
                    "Não consegui reproduzir: $name (${error.errorCodeName})",
                    Toast.LENGTH_LONG
                ).show()
                if (player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        })

        val items = entries.map { buildItem(it) }
        val resume = Prefs.getResume(entries[currentIdx].uri)
        player.setMediaItems(items, currentIdx, resume)
        if (shuffleStart) {
            player.shuffleModeEnabled = true
            player.repeatMode = Player.REPEAT_MODE_ALL
        }
        player.prepare()
        player.playWhenReady = false
        playerView.player = player
        updateTitle()
        updateSpeedLabel()
        updateToggles()
        showPanel()
    }

    private fun buildItem(e: Entry): MediaItem {
        val base = e.name.substringBeforeLast('.')
        val subs = subFiles
            .filter { it.name.substringBeforeLast('.').startsWith(base, ignoreCase = true) }
            .map {
                val mime = when (it.ext()) {
                    "vtt" -> MimeTypes.TEXT_VTT
                    "ass", "ssa" -> MimeTypes.TEXT_SSA
                    else -> MimeTypes.APPLICATION_SUBRIP
                }
                MediaItem.SubtitleConfiguration.Builder(it.uri)
                    .setMimeType(mime)
                    .setLabel(it.name)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            }
        return MediaItem.Builder()
            .setUri(e.uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(e.name).build())
            .setSubtitleConfigurations(subs)
            .build()
    }

    private fun Entry.ext() = name.substringAfterLast('.', "").lowercase()

    private fun updateTitle() {
        titleView.text = "v10 · " + (entries.getOrNull(currentIdx)?.name ?: "")
    }

    // ----------------------------------------------------------- Controles

    private fun fmtSpeed(s: Float): String =
        "%.2f".format(Locale.US, s).trimEnd('0').trimEnd('.') + "x"

    private fun nearestSpeedIdx(): Int {
        val cur = player.playbackParameters.speed
        var best = 0
        for (i in speeds.indices) if (abs(speeds[i] - cur) < abs(speeds[best] - cur)) best = i
        return best
    }

    private fun updateSpeedLabel() {
        speedLabel.text = fmtSpeed(player.playbackParameters.speed)
    }

    private fun changeSpeed(delta: Int) {
        val idx = (nearestSpeedIdx() + delta).coerceIn(0, speeds.lastIndex)
        player.setPlaybackSpeed(speeds[idx])
        updateSpeedLabel()
        showHud("⏱ " + fmtSpeed(speeds[idx]))
    }

    private fun toggleRotation() {
        freeRotation = !freeRotation
        requestedOrientation = if (freeRotation) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        showHud(if (freeRotation) "Gira junto com o tablet" else "Travado deitado")
    }

    private fun toggleFill() {
        fill = !fill
        playerView.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        showHud(if (fill) "Preencher tela" else "Ajustar à tela")
    }

    private fun showHud(text: String) {
        hud.text = text
        hud.visibility = View.VISIBLE
        handler.removeCallbacks(hideHud)
        handler.postDelayed(hideHud, 800)
    }

    private fun seekBy(ms: Long) {
        val dur = player.duration
        val max = if (dur > 0) dur else Long.MAX_VALUE
        player.seekTo((player.currentPosition + ms).coerceIn(0L, max))
        showHud(if (ms > 0) "⏩ +${ms / 1000}s" else "⏪ −${-ms / 1000}s")
    }

    private fun setVol(v: Float) {
        val pct = (v * 100f).roundToInt().coerceIn(0, 100)
        player.volume = pct / 100f
        Prefs.playerVolume = pct / 100f
        showHud("🔊 $pct%")
    }

    private fun changeVolume(delta: Float) = setVol(player.volume + delta)

    private fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    private fun currentBrightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0f) return b
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (e: Exception) {
            0.5f
        }
    }

    private fun fmtTime(ms: Long): String {
        val s = abs(ms) / 1000
        val t = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
        else "%d:%02d".format(s / 60, s % 60)
        return (if (ms < 0) "−" else "+") + t
    }

    private inner class Gestures : GestureDetector.SimpleOnGestureListener() {
        var mode = 0 // 0 nada, 1 brilho, 2 volume, 3 avançar/voltar arrastando
        private var startVol = 1f
        private var startBright = 0.5f
        private var seekDelta = 0L

        override fun onDown(e: MotionEvent): Boolean {
            mode = 0
            seekDelta = 0L
            startVol = player.volume
            startBright = currentBrightness()
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            togglePanel()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val w = playerView.width.toFloat()
            when {
                e.x < w / 3f -> seekBy(-10_000)
                e.x > 2f * w / 3f -> seekBy(10_000)
                else -> togglePlay()
            }
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (mode == 0) {
                if (abs(dx) < 60 && abs(dy) < 60) return true
                mode = if (abs(dx) > abs(dy)) 3 else if (e1.x < playerView.width / 2f) 1 else 2
            }
            val h = playerView.height.toFloat().coerceAtLeast(1f)
            val w = playerView.width.toFloat().coerceAtLeast(1f)
            // zona morta de 60 px: um toque ou arrasto pequeno não mexe em nada
            val eff = when {
                dy > 60f -> dy - 60f
                dy < -60f -> dy + 60f
                else -> 0f
            }
            when (mode) {
                1 -> {
                    val b = (startBright - eff / h).coerceIn(0.02f, 1f)
                    val lp = window.attributes
                    lp.screenBrightness = b
                    window.attributes = lp
                    showHud("☀ ${(b * 100).roundToInt()}%")
                }
                2 -> {
                    // arrastar a altura inteira da tela muda 80% do volume; ajuste fino de 1%
                    setVol(startVol - eff / h * 1.25f)
                }
                3 -> {
                    seekDelta = (dx / w * 120_000f).toLong()
                    showHud(fmtTime(seekDelta))
                }
            }
            return true
        }

        fun finish() {
            if (mode == 3 && seekDelta != 0L) {
                val dur = player.duration
                val max = if (dur > 0) dur else Long.MAX_VALUE
                player.seekTo((player.currentPosition + seekDelta).coerceIn(0L, max))
            }
            mode = 0
            seekDelta = 0L
        }
    }

    // ------------------------------------------------- Retomar de onde parou

    private fun savePosition() {
        if (!::player.isInitialized) return
        val e = entries.getOrNull(player.currentMediaItemIndex) ?: return
        val pos = player.currentPosition
        val dur = player.duration
        if (dur > 0 && (pos < 5_000 || dur - pos < 15_000)) {
            Prefs.clearResume(e.uri)
        } else if (pos >= 5_000) {
            Prefs.setResume(e.uri, pos)
        }
    }

    // ------------------------------------------------------------ Ciclo de vida

    override fun onResume() {
        super.onResume()
        if (!::player.isInitialized) return
        if (!App.needsLock() && shouldPlay) player.play()
        handler.removeCallbacks(saver)
        handler.postDelayed(saver, 3000)
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        showPanel()
    }

    override fun onStop() {
        super.onStop()
        if (!::player.isInitialized) return
        shouldPlay = player.playWhenReady && player.playbackState != Player.STATE_ENDED
        player.pause()
        savePosition()
        handler.removeCallbacks(saver)
        handler.removeCallbacks(ticker)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) {
            playerView.player = null
            player.release()
        }
    }
}
