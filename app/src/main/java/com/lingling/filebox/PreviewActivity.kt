package com.lingling.filebox

import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.TextView
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity

class PreviewActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = Uri.parse(intent.getStringExtra(MainActivity.EXTRA_URI).orEmpty())
        val name = intent.getStringExtra(MainActivity.EXTRA_NAME) ?: "预览"
        val isVideo = intent.getBooleanExtra(MainActivity.EXTRA_VIDEO, false)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(android.graphics.Color.BLACK) }
        val title = TextView(this).apply { text = name; textSize = 16f; setTextColor(android.graphics.Color.WHITE); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(14), 0); maxLines = 1 }
        root.addView(title, LinearLayout.LayoutParams(-1, dp(48)))
        if (isVideo) {
            val video = VideoView(this)
            val mediaController = MediaController(this)
            mediaController.setAnchorView(video)
            video.setMediaController(mediaController)
            video.setVideoURI(uri)
            root.addView(video, LinearLayout.LayoutParams(-1, 0, 1f))
            video.setOnPreparedListener { it.isLooping = false; video.start() }
            video.setOnErrorListener { _, _, _ -> title.text = "$name · 无法播放此视频格式"; true }
        } else {
            val frame = FrameLayout(this)
            val image = ZoomImageView(this)
            image.setImageURI(uri)
            frame.addView(image, FrameLayout.LayoutParams(-1, -1))
            root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(TextView(this).apply { text = "双指缩放 · 单指拖动"; textSize = 12f; setTextColor(0xFFDDDDDD.toInt()); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)) })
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
            MotionEvent.ACTION_DOWN -> { lastX = event.x; lastY = event.y }
            MotionEvent.ACTION_MOVE -> if (!scaleDetector.isInProgress) {
                imageMatrixValue.postTranslate(event.x - lastX, event.y - lastY)
                imageMatrix = imageMatrixValue
                lastX = event.x; lastY = event.y
            }
        }
        return true
    }
}
