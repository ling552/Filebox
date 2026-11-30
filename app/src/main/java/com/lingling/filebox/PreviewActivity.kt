package com.lingling.filebox

import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.Spinner
import android.widget.TextView
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity

class PreviewActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = Uri.parse(intent.getStringExtra(MainActivity.EXTRA_URI).orEmpty())
        val name = intent.getStringExtra(MainActivity.EXTRA_NAME) ?: "预览"
        val isVideo = intent.getBooleanExtra(MainActivity.EXTRA_VIDEO, false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        val title = TextView(this).apply {
            text = name
            textSize = 16f
            setTextColor(android.graphics.Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
            maxLines = 1
        }
        root.addView(title, LinearLayout.LayoutParams(-1, dp(48)))
        if (isVideo) {
            val video = VideoView(this)
            var player: android.media.MediaPlayer? = null
            val mediaController = MediaController(this)
            mediaController.setAnchorView(video)
            video.setMediaController(mediaController)

            val status = TextView(this).apply {
                text = "正在准备视频…"
                textSize = 12f
                setTextColor(0xFFDDDDDD.toInt())
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(5), dp(8), dp(5))
            }
            val playPause = Button(this).apply {
                text = "播放"
                isAllCaps = false
                isEnabled = false
            }
            val rewind = Button(this).apply {
                text = "−10秒"
                isAllCaps = false
                isEnabled = false
            }
            val forward = Button(this).apply {
                text = "+10秒"
                isAllCaps = false
                isEnabled = false
            }
            val speed = Spinner(this).apply {
                setBackgroundColor(android.graphics.Color.WHITE)
                adapter = ArrayAdapter(
                    this@PreviewActivity,
                    android.R.layout.simple_spinner_dropdown_item,
                    listOf("0.5x", "1x", "1.5x", "2x")
                )
                setSelection(1)
                isEnabled = false
            }
            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, dp(4), 0)
                addView(rewind, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(playPause, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(forward, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(speed, LinearLayout.LayoutParams(dp(82), dp(48)))
            }

            root.addView(video, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(status, LinearLayout.LayoutParams(-1, dp(28)))
            root.addView(controls, LinearLayout.LayoutParams(-1, dp(48)))

            fun setControlsEnabled(enabled: Boolean) {
                playPause.isEnabled = enabled
                rewind.isEnabled = enabled
                forward.isEnabled = enabled
                speed.isEnabled = enabled
            }

            playPause.setOnClickListener {
                if (video.isPlaying) {
                    video.pause()
                    playPause.text = "播放"
                    status.text = "已暂停"
                } else {
                    video.start()
                    playPause.text = "暂停"
                    status.text = "正在播放 · ${speed.selectedItem}"
                }
            }
            rewind.setOnClickListener {
                video.seekTo((video.currentPosition - 10_000).coerceAtLeast(0))
            }
            forward.setOnClickListener {
                val duration = video.duration
                val target = video.currentPosition + 10_000
                video.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
            }
            speed.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit

                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: android.view.View?,
                    position: Int,
                    id: Long
                ) {
                    val rate = listOf(0.5f, 1f, 1.5f, 2f)[position]
                    val mediaPlayer = player ?: return
                    val wasPlaying = video.isPlaying
                    try {
                        mediaPlayer.playbackParams = mediaPlayer.playbackParams.setSpeed(rate)
                        if (!wasPlaying) video.pause()
                    } catch (_: Exception) {
                        status.text = "此视频不支持所选播放速度"
                        return
                    }
                    if (video.isPlaying) status.text = "正在播放 · ${speed.selectedItem}"
                }
            }

            video.setOnPreparedListener {
                player = it
                it.isLooping = false
                setControlsEnabled(true)
                status.text = "已准备 · ${speed.selectedItem}"
                video.start()
                playPause.text = "暂停"
                status.text = "正在播放 · ${speed.selectedItem}"
            }
            video.setOnCompletionListener {
                playPause.text = "播放"
                status.text = "播放完成"
            }
            video.setOnErrorListener { _, _, _ ->
                player = null
                setControlsEnabled(false)
                playPause.text = "播放"
                status.text = "$name · 无法播放此视频格式或文件已损坏"
                true
            }
            video.setVideoURI(uri)
        } else {
            val frame = FrameLayout(this)
            val image = ZoomImageView(this)
            image.setImageURI(uri)
            frame.addView(image, FrameLayout.LayoutParams(-1, -1))
            root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(TextView(this).apply {
                text = "双指缩放 · 单指拖动 · 双击复位"
                textSize = 12f
                setTextColor(0xFFDDDDDD.toInt())
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
            })
        }
        setContentView(root)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

private class ZoomImageView(context: android.content.Context) : ImageView(context) {
    private val imageMatrixValue = Matrix()
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val next = (scale * detector.scaleFactor).coerceIn(minScale, minScale * 6f)
            val ratio = next / scale
            imageMatrixValue.postScale(ratio, ratio, detector.focusX, detector.focusY)
            scale = next
            imageMatrix = imageMatrixValue
            return true
        }
    })
    private var scale = 1f
    private var minScale = 1f
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastTapTime = 0L

    init { scaleType = ScaleType.MATRIX; setBackgroundColor(android.graphics.Color.BLACK) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitImage()
    }

    override fun setImageDrawable(drawable: android.graphics.drawable.Drawable?) {
        super.setImageDrawable(drawable)
        post { fitImage() }
    }

    private fun fitImage() {
        val d = drawable ?: return
        if (width <= 0 || height <= 0 || d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return
        minScale = minOf(width.toFloat() / d.intrinsicWidth, height.toFloat() / d.intrinsicHeight)
        scale = minScale
        val dx = (width - d.intrinsicWidth * scale) / 2f
        val dy = (height - d.intrinsicHeight * scale) / 2f
        imageMatrixValue.reset()
        imageMatrixValue.setScale(scale, scale)
        imageMatrixValue.postTranslate(dx, dy)
        imageMatrix = imageMatrixValue
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                downX = event.x
                downY = event.y
                downTime = event.eventTime
            }
            MotionEvent.ACTION_MOVE -> if (!scaleDetector.isInProgress) {
                imageMatrixValue.postTranslate(event.x - lastX, event.y - lastY)
                imageMatrix = imageMatrixValue
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_UP -> {
                val isTap = event.eventTime - downTime < 250L &&
                    kotlin.math.hypot(event.x - downX, event.y - downY) < 24f
                if (isTap) {
                    if (event.eventTime - lastTapTime < 300L) {
                        fitImage()
                        lastTapTime = 0L
                    } else {
                        lastTapTime = event.eventTime
                    }
                }
            }
        }
        return true
    }
}
