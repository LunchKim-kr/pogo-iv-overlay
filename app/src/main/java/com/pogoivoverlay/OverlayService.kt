package com.pogoivoverlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.pogoivoverlay.databinding.ViewOverlayButtonBinding
import com.pogoivoverlay.databinding.ViewOverlayCardBinding
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service that mirrors the screen with MediaProjection and shows:
 *  - a draggable floating "IV" button (TYPE_APPLICATION_OVERLAY)
 *  - a floating result card with the IV bars, verdict and -/+ correction buttons.
 */
class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var fabBinding: ViewOverlayButtonBinding? = null
    private var fabParams: WindowManager.LayoutParams? = null
    private var cardBinding: ViewOverlayCardBinding? = null
    private var cardParams: WindowManager.LayoutParams? = null

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var analyzer: IvAnalyzer? = null

    private val pendingCapture = AtomicBoolean(false)
    private var captureTimeout: Runnable? = null
    private var destroyed = false

    // Current result card state
    private var curMeta: PokemonMeta? = null
    private var curCp: Int? = null
    private var curAtk = 0
    private var curDef = 0
    private var curSta = 0
    private var curBarsDetected = false
    private var curOcrOk = true

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val thread = HandlerThread("pogo-iv-capture")
        thread.start()
        captureThread = thread
        captureHandler = Handler(thread.looper)
        analyzer = try {
            IvAnalyzer()
        } catch (t: Throwable) {
            null
        }
        createNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
                if (resultCode == Activity.RESULT_CANCELED || data == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Android 14+: must enter the mediaProjection foreground state BEFORE
                // calling MediaProjectionManager.getMediaProjection().
                if (!startAsForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!Settings.canDrawOverlays(this)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (mediaProjection == null) {
                    if (!setupProjection(resultCode, data)) {
                        stopSelf()
                        return START_NOT_STICKY
                    }
                    showFab()
                    isRunning = true
                }
                return START_NOT_STICKY
            }
        }
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-create the VirtualDisplay with the new screen orientation/size.
        val projection = mediaProjection ?: return
        if (isRunning) {
            createVirtualDisplay(projection)
        }
    }

    override fun onDestroy() {
        destroyed = true
        cleanup()
        super.onDestroy()
    }

    // ------------------------------------------------------------ foreground

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = getString(R.string.notification_channel_desc)
            channel.setShowBadge(false)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentPi = PendingIntent.getActivity(this, 0, openIntent, flags)
        val stopIntent = Intent(this, OverlayService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(this, 1, stopIntent, flags)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_overlay)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPi)
            .addAction(0, getString(R.string.notification_action_stop), stopPi)
            .build()
    }

    private fun startAsForeground(): Boolean {
        val notification = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (t: Throwable) {
            false
        }
    }

    // ------------------------------------------------------------ projection

    private fun setupProjection(resultCode: Int, data: Intent): Boolean {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            manager.getMediaProjection(resultCode, data)
        } catch (t: Throwable) {
            null
        } ?: return false

        mediaProjection = projection
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    if (destroyed) return@post
                    releaseProjection(stopProjection = false)
                    stopSelf()
                }
            }
        }
        projectionCallback = callback
        // Android 14+ requires a registered callback before createVirtualDisplay().
        try {
            projection.registerCallback(callback, mainHandler)
        } catch (t: Throwable) {
            return false
        }
        return createVirtualDisplay(projection)
    }

    private fun createVirtualDisplay(projection: MediaProjection): Boolean {
        releaseDisplayOnly()
        val size = screenSize()
        val width = size.x
        val height = size.y
        if (width <= 0 || height <= 0) return false
        return try {
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            val display = projection.createVirtualDisplay(
                "pogo-iv-overlay-capture",
                width,
                height,
                resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                captureHandler
            )
            if (display == null) {
                reader.close()
                false
            } else {
                imageReader = reader
                virtualDisplay = display
                true
            }
        } catch (t: Throwable) {
            releaseDisplayOnly()
            false
        }
    }

    private fun releaseDisplayOnly() {
        try {
            virtualDisplay?.release()
        } catch (_: Throwable) {
        }
        virtualDisplay = null
        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Throwable) {
        }
        imageReader = null
    }

    private fun releaseProjection(stopProjection: Boolean) {
        releaseDisplayOnly()
        val projection = mediaProjection
        val callback = projectionCallback
        mediaProjection = null
        projectionCallback = null
        if (projection != null) {
            if (callback != null) {
                try {
                    projection.unregisterCallback(callback)
                } catch (_: Throwable) {
                }
            }
            if (stopProjection) {
                try {
                    projection.stop()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun screenSize(): Point {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            Point(bounds.width(), bounds.height())
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            Point(dm.widthPixels, dm.heightPixels)
        }
    }

    // ------------------------------------------------------------ floating UI

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    private fun showFab() {
        if (fabBinding != null) return
        val binding = ViewOverlayButtonBinding.inflate(LayoutInflater.from(this))
        val size = screenSize()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (size.x - dp(72)).coerceAtLeast(0)
            y = (size.y * 0.60f).toInt()
        }
        makeDraggable(binding.root, params) { onFabTapped() }
        try {
            windowManager.addView(binding.root, params)
        } catch (t: Throwable) {
            return
        }
        fabBinding = binding
        fabParams = params
    }

    private fun ensureCard(): ViewOverlayCardBinding? {
        cardBinding?.let { return it }
        val binding = try {
            ViewOverlayCardBinding.inflate(LayoutInflater.from(this))
        } catch (t: Throwable) {
            return null
        }
        val size = screenSize()
        val width = minOf(size.x - dp(24), dp(360)).coerceAtLeast(dp(240))
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((size.x - width) / 2).coerceAtLeast(0)
            y = (size.y * 0.22f).toInt()
        }

        binding.btnClose.setOnClickListener { closeCard() }
        binding.btnCloseCard.setOnClickListener { closeCard() }
        binding.btnReanalyze.setOnClickListener { onFabTapped() }
        binding.btnAtkMinus.setOnClickListener { adjustStat(0, -1) }
        binding.btnAtkPlus.setOnClickListener { adjustStat(0, +1) }
        binding.btnDefMinus.setOnClickListener { adjustStat(1, -1) }
        binding.btnDefPlus.setOnClickListener { adjustStat(1, +1) }
        binding.btnStaMinus.setOnClickListener { adjustStat(2, -1) }
        binding.btnStaPlus.setOnClickListener { adjustStat(2, +1) }
        makeDraggable(binding.dragHandle, params, null)

        return try {
            windowManager.addView(binding.root, params)
            cardBinding = binding
            cardParams = params
            binding
        } catch (t: Throwable) {
            null
        }
    }

    private fun closeCard() {
        val binding = cardBinding ?: return
        cardBinding = null
        cardParams = null
        try {
            windowManager.removeView(binding.root)
        } catch (_: Throwable) {
        }
    }

    private fun makeDraggable(
        view: View,
        params: WindowManager.LayoutParams,
        onTap: (() -> Unit)?
    ) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        var moved = false
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downX = event.rawX
                    downY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
                        moved = true
                    }
                    if (moved) {
                        val screen = screenSize()
                        val vw = if (v.width > 0) v.width else dp(60)
                        val vh = if (v.height > 0) v.height else dp(60)
                        params.x = (startX + dx.toInt()).coerceIn(0, (screen.x - vw).coerceAtLeast(0))
                        params.y = (startY + dy.toInt()).coerceIn(0, (screen.y - vh).coerceAtLeast(0))
                        try {
                            windowManager.updateViewLayout(v, params)
                        } catch (_: Throwable) {
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!moved && event.actionMasked == MotionEvent.ACTION_UP) {
                        v.performClick()
                        onTap?.invoke()
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun restoreOverlayVisibility() {
        if (destroyed) return
        fabBinding?.root?.visibility = View.VISIBLE
        cardBinding?.root?.visibility = View.VISIBLE
    }

    // ------------------------------------------------------------ capture flow

    private fun onFabTapped() {
        if (!pendingCapture.compareAndSet(false, true)) return
        val reader = imageReader
        val handler = captureHandler
        if (mediaProjection == null || reader == null || handler == null) {
            pendingCapture.set(false)
            toast(getString(R.string.card_capture_failed))
            return
        }
        scheduleCaptureTimeout()
        handler.post capture@{
            if (destroyed) return@capture
            // Discard stale frames first.
            drainImages(reader)
            mainHandler.post main@{
                if (destroyed) return@main
                // Hide overlay views so they do not appear in the captured frame
                // (hiding them also produces a fresh frame).
                fabBinding?.root?.visibility = View.INVISIBLE
                cardBinding?.root?.visibility = View.GONE
                handler.postDelayed({ acquireAndAnalyze(reader, 0) }, 140)
            }
        }
    }

    private fun drainImages(reader: ImageReader) {
        try {
            while (true) {
                val image = reader.acquireLatestImage() ?: break
                image.close()
            }
        } catch (_: Throwable) {
        }
    }

    private fun scheduleCaptureTimeout() {
        captureTimeout?.let { mainHandler.removeCallbacks(it) }
        val timeout = Runnable {
            if (pendingCapture.compareAndSet(true, false)) {
                restoreOverlayVisibility()
                toast(getString(R.string.card_capture_failed))
            }
        }
        captureTimeout = timeout
        mainHandler.postDelayed(timeout, 35000L)
    }

    private fun acquireAndAnalyze(reader: ImageReader, attempt: Int) {
        if (destroyed || !pendingCapture.get()) return
        val image: Image? = try {
            reader.acquireLatestImage()
        } catch (t: Throwable) {
            null
        }
        if (image == null) {
            if (attempt < 25) {
                captureHandler?.postDelayed({ acquireAndAnalyze(reader, attempt + 1) }, 60L)
            } else {
                finishCaptureWithoutResult()
            }
            return
        }

        val bitmap: Bitmap? = try {
            val bmp = imageToBitmap(image)
            image.close()
            bmp
        } catch (t: Throwable) {
            try {
                image.close()
            } catch (_: Throwable) {
            }
            null
        }
        if (bitmap == null) {
            finishCaptureWithoutResult()
            return
        }

        val analysis: IvAnalyzer.Analysis? = try {
            analyzer?.analyze(bitmap)
        } catch (t: Throwable) {
            null
        }
        if (bitmap.isRecycled.not()) {
            bitmap.recycle()
        }

        mainHandler.post {
            if (destroyed) return@post
            captureTimeout?.let { mainHandler.removeCallbacks(it) }
            captureTimeout = null
            pendingCapture.set(false)
            restoreOverlayVisibility()
            if (analysis == null) {
                toast(getString(R.string.card_capture_failed))
            } else {
                showResult(analysis)
            }
        }
    }

    private fun finishCaptureWithoutResult() {
        mainHandler.post {
            if (destroyed) return@post
            captureTimeout?.let { mainHandler.removeCallbacks(it) }
            captureTimeout = null
            if (pendingCapture.compareAndSet(true, false)) {
                restoreOverlayVisibility()
                toast(getString(R.string.card_capture_failed))
            }
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        val rowPadding = rowStride - pixelStride * width
        val paddedWidth = width + if (pixelStride > 0) rowPadding / pixelStride else 0
        val bitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        bitmap.copyPixelsFromBuffer(buffer)
        return if (paddedWidth != width) {
            val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)
            bitmap.recycle()
            cropped
        } else {
            bitmap
        }
    }

    // ------------------------------------------------------------ result card

    private fun showResult(analysis: IvAnalyzer.Analysis) {
        curMeta = analysis.meta
        curCp = analysis.cp
        curAtk = analysis.atk.coerceIn(0, 15)
        curDef = analysis.def.coerceIn(0, 15)
        curSta = analysis.sta.coerceIn(0, 15)
        curBarsDetected = analysis.barsDetected
        curOcrOk = analysis.ocrOk
        val binding = ensureCard() ?: return
        binding.root.visibility = View.VISIBLE
        updateCardUi()
    }

    private fun adjustStat(index: Int, delta: Int) {
        when (index) {
            0 -> curAtk = (curAtk + delta).coerceIn(0, 15)
            1 -> curDef = (curDef + delta).coerceIn(0, 15)
            else -> curSta = (curSta + delta).coerceIn(0, 15)
        }
        updateCardUi()
    }

    private fun updateCardUi() {
        val binding = cardBinding ?: return
        val eval = PokemonEvaluator.evaluate(curMeta, curAtk, curDef, curSta)

        binding.tvName.text = curMeta?.displayName ?: getString(R.string.card_name_unknown)
        binding.tvCp.text = curCp?.let { "CP $it" } ?: getString(R.string.card_cp_unknown)
        binding.tvIv.text = "개체값 ${eval.ivTotal}/45 · ${eval.ivPercentText}"

        binding.tvAtk.text = curAtk.toString()
        binding.tvDef.text = curDef.toString()
        binding.tvSta.text = curSta.toString()
        binding.pbAtk.progress = curAtk
        binding.pbDef.progress = curDef
        binding.pbSta.progress = curSta
        binding.pbAtk.progressTintList = barTint(curAtk)
        binding.pbDef.progressTintList = barTint(curDef)
        binding.pbSta.progressTintList = barTint(curSta)

        binding.tvVerdict.text = eval.headline
        binding.tvReason.text = eval.reason
        binding.tvTierInfo.text = eval.tierLine ?: ""
        binding.tvTierInfo.visibility = if (eval.tierLine != null) View.VISIBLE else View.GONE

        val notes = ArrayList<String>()
        if (!curOcrOk && curMeta == null && curCp == null) {
            notes.add(getString(R.string.card_ocr_failed))
        }
        if (curMeta == null) {
            notes.add(getString(R.string.card_unknown_meta))
        }
        notes.add(
            getString(
                if (curBarsDetected) R.string.card_bars_ok else R.string.card_bars_low_confidence
            )
        )
        binding.tvNote.text = notes.joinToString("\n")
    }

    private fun barTint(value: Int): ColorStateList {
        val colorRes = if (value >= 15) R.color.bar_pink else R.color.bar_orange
        return ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
    }

    private fun toast(message: String) {
        try {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------ cleanup

    private fun cleanup() {
        isRunning = false
        pendingCapture.set(false)
        captureTimeout?.let { mainHandler.removeCallbacks(it) }
        captureTimeout = null
        releaseProjection(stopProjection = true)
        fabBinding?.let {
            try {
                windowManager.removeView(it.root)
            } catch (_: Throwable) {
            }
        }
        fabBinding = null
        fabParams = null
        cardBinding?.let {
            try {
                windowManager.removeView(it.root)
            } catch (_: Throwable) {
            }
        }
        cardBinding = null
        cardParams = null
        try {
            analyzer?.close()
        } catch (_: Throwable) {
        }
        analyzer = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
    }

    companion object {
        const val ACTION_START = "com.pogoivoverlay.action.START_OVERLAY"
        const val ACTION_STOP = "com.pogoivoverlay.action.STOP_OVERLAY"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "pogo_iv_overlay_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
