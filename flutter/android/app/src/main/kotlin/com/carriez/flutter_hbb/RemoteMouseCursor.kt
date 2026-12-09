package com.carriez.flutter_hbb

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

internal class RemoteMouseCursor(private val service: InputService) {
    private val handler = Handler(Looper.getMainLooper())
    private val windowManager by lazy {
        service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }
    private val positionLock = Any()
    private var pendingPosition: Point? = null
    private var updatePosted = false
    private var view: CursorView? = null
    private var attachFailed = false
    private val hideAfterIdle = Runnable { removeView() }

    private val update = Runnable {
        val position = synchronized(positionLock) {
            updatePosted = false
            pendingPosition
        }
        handler.removeCallbacks(hideAfterIdle)
        if (position == null || InputService.ctx !== service || !MainService.isStart) {
            removeView()
            return@Runnable
        }

        val cursor = view ?: addView() ?: return@Runnable
        cursor.moveTo(position)
        // An interrupted connection or a change to view-only may leave capture running.
        handler.postDelayed(hideAfterIdle, IDLE_TIMEOUT_MS)
    }

    fun moveTo(x: Int, y: Int) = postUpdate(Point(x, y))

    fun refresh() {
        synchronized(positionLock) {
            if (pendingPosition != null) {
                postUpdateIfNeeded()
            }
        }
    }

    fun hide() = postUpdate(null)

    private fun postUpdate(position: Point?) {
        synchronized(positionLock) {
            pendingPosition = position
            postUpdateIfNeeded()
        }
    }

    private fun postUpdateIfNeeded() {
        if (!updatePosted) {
            updatePosted = handler.post(update)
        }
    }

    private fun addView(): CursorView? {
        if (attachFailed) {
            return null
        }
        val cursor = CursorView(service)
        val params = LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.MATCH_PARENT,
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
                LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        params.setTitle("RustDesk remote mouse")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.setFitInsetsTypes(0)
            params.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        try {
            windowManager.addView(cursor, params)
        } catch (error: RuntimeException) {
            // Input gestures must still work if the device denies the overlay.
            Log.w(TAG, "Could not attach the remote mouse cursor", error)
            attachFailed = true
            return null
        }
        view = cursor
        return cursor
    }

    private fun removeView() {
        val cursor = view ?: return
        view = null
        try {
            windowManager.removeViewImmediate(cursor)
        } catch (error: IllegalArgumentException) {
            Log.d(TAG, "Remote mouse cursor was already detached", error)
        }
    }

    private class CursorView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val position = Point()
        private val origin = IntArray(2)
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeJoin = Paint.Join.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val arrow = Path().apply {
            moveTo(0f, 0f)
            lineTo(0f, 22f)
            lineTo(5.5f, 17f)
            lineTo(10f, 26f)
            lineTo(14f, 24f)
            lineTo(9.5f, 15f)
            lineTo(17f, 15f)
            close()
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun moveTo(screenPosition: Point) {
            position.set(screenPosition.x, screenPosition.y)
            postInvalidateOnAnimation()
        }

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(origin)
            canvas.save()
            canvas.translate((position.x - origin[0]).toFloat(), (position.y - origin[1]).toFloat())
            canvas.scale(density, density)
            canvas.drawPath(arrow, fill)
            canvas.drawPath(arrow, outline)
            canvas.restore()
        }
    }

    private companion object {
        const val TAG = "RemoteMouseCursor"
        const val IDLE_TIMEOUT_MS = 5_000L
    }
}
