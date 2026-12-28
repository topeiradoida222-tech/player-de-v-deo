package com.meuplayer.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.Intent

class ImageViewerActivity : AppCompatActivity() {

    private var images: List<Entry> = emptyList()
    private var original: List<Entry> = emptyList()
    private var shuffled = false
    private var slideshow = false
    private lateinit var btnPlay: TextView
    private lateinit var pager: ViewPager2
    private lateinit var topBar: LinearLayout
    private lateinit var titleView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val hideBar = Runnable { topBar.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        var start = 0
        val data = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && data != null) {
            images = listOf(Storage.entryFromUri(this, data))
        } else {
            images = Session.playlist
            start = Session.index.coerceIn(0, maxOf(0, images.size - 1))
        }
        if (images.isEmpty()) {
            finish()
            return
        }
        original = images
        val wantShuffle = Session.shuffle && intent?.action != Intent.ACTION_VIEW
        Session.shuffle = false
        if (wantShuffle && images.size > 1) {
            images = images.shuffled()
            shuffled = true
            start = 0
        }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        pager = ViewPager2(this).apply {
            adapter = Adapter()
            offscreenPageLimit = 1
        }
        root.addView(pager, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(24))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xCC000000.toInt(), 0x00000000)
            )
        }
        topBar.addView(label("←", 46f).apply {
            gravity = Gravity.CENTER
            minWidth = dp(72)
            minHeight = dp(64)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener { finish() }
        })
        titleView = label("", 22f).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
        }
        topBar.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topBar.addView(barBtn("🔀") { toggleShuffle() })
        btnPlay = barBtn("▶") { toggleSlideshow() }
        topBar.addView(btnPlay)
        root.addView(topBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP
        ))

        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (position in images.indices) titleView.text = "${position + 1}/${images.size}  ${images[position].name}"
            }
        })
        pager.setCurrentItem(start, false)
        titleView.text = "${start + 1}/${images.size}  ${images[start].name}"

        setContentView(root)
        immersive()
        handler.postDelayed(hideBar, 2500)
    }

    private fun barBtn(text: String, onClick: () -> Unit): TextView =
        label(text, 34f).apply {
            gravity = Gravity.CENTER
            minWidth = dp(72)
            minHeight = dp(64)
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun updateTitle() {
        val p = pager.currentItem
        if (p in images.indices) titleView.text = "${p + 1}/${images.size}  ${images[p].name}"
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!slideshow || images.isEmpty()) return
            pager.setCurrentItem((pager.currentItem + 1) % images.size, true)
            handler.postDelayed(this, 5000)
        }
    }

    private fun toggleShuffle() {
        val cur = images[pager.currentItem]
        shuffled = !shuffled
        images = if (shuffled) listOf(cur) + original.filter { it != cur }.shuffled() else original
        pager.adapter?.notifyDataSetChanged()
        pager.setCurrentItem(if (shuffled) 0 else maxOf(0, original.indexOf(cur)), false)
        updateTitle()
        Toast.makeText(this, if (shuffled) "Ordem aleatória" else "Ordem normal", Toast.LENGTH_SHORT).show()
    }

    private fun toggleSlideshow() {
        slideshow = !slideshow
        btnPlay.text = if (slideshow) "⏸" else "▶"
        handler.removeCallbacks(tick)
        if (slideshow) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            handler.postDelayed(tick, 5000)
            Toast.makeText(this, "Apresentação: troca a cada 5 segundos", Toast.LENGTH_SHORT).show()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onStop() {
        super.onStop()
        if (slideshow) toggleSlideshow()
    }

    private fun toggleBar() {
        handler.removeCallbacks(hideBar)
        if (topBar.visibility == View.VISIBLE) {
            topBar.visibility = View.GONE
        } else {
            topBar.visibility = View.VISIBLE
            handler.postDelayed(hideBar, 3000)
        }
    }

    inner class Adapter : RecyclerView.Adapter<Adapter.VH>() {
        inner class VH(val iv: ZoomImageView) : RecyclerView.ViewHolder(iv)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val iv = ZoomImageView(this@ImageViewerActivity).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
                onTap = { toggleBar() }
            }
            return VH(iv)
        }

        override fun onBindViewHolder(h: VH, position: Int) {
            Glide.with(h.iv)
                .load(images[position].uri)
                .override(2560, 2560)
                .downsample(DownsampleStrategy.AT_MOST)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .into(h.iv)
        }

        override fun onViewRecycled(h: VH) {
            Glide.with(h.iv).clear(h.iv)
        }

        override fun getItemCount() = images.size
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }
}
