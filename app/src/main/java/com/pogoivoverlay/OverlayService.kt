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
import android.text.Editable
import android.text.TextWatcher
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.pogoivoverlay.databinding.ItemPickerNameBinding
import com.pogoivoverlay.databinding.ViewNamePickerBinding
import com.pogoivoverlay.databinding.ViewOverlayButtonBinding
import com.pogoivoverlay.databinding.ViewOverlayCardBinding
import com.pogoivoverlay.databinding.ViewShowcaseInputBinding
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service that mirrors the screen with MediaProjection and shows:
 *  - a draggable floating "IV" button (tap = analyze, long-press = turn overlay off)
 *  - a floating result card with IV bars, verdict, per-league IV/meta ranks,
 *    evolution candidates, name picker, history button and -/+ correction buttons.
 */
class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var fabBinding: ViewOverlayButtonBinding? = null
    private var fabParams: WindowManager.LayoutParams? = null
    private var cardBinding: ViewOverlayCardBinding? = null
    private var cardParams: WindowManager.LayoutParams? = null
    private var pickerBinding: ViewNamePickerBinding? = null
    private var pickerParams: WindowManager.LayoutParams? = null
    private var pickerAdapter: NamePickerAdapter? = null
    private var pickerFilterRunnable: Runnable? = null

    private var showcaseBinding: ViewShowcaseInputBinding? = null
    private var showcaseParams: WindowManager.LayoutParams? = null
    private var pendingSizeTag: String? = null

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
    private var curHistoryId: Long? = null
    private var curHistoryCreatedAt: Long = 0L

    // ✨ 이로치 · 🖼️ 특별배경 · 지역폼 · 🏆 쇼케이스
    private var curIsShiny = false
    private var curShinyAuto = false
    private var curShinyFromColor = false
    private var curHasBackground = false
    private var curBackgroundAuto = false
    private var curShadowAuto = false
    private var curHeightM: Double? = null
    private var curWeightKg: Double? = null
    private var curSizeTag: String? = null

    override fun onCreate() {
        super.onCreate()
        PokemonDatabase.ensureLoaded(this)
        HistoryRepository.init(this)
        EvaluatorSettings.load(this)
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
        // Daily automatic ranking check (runs on a background thread, skipped if <24h).
        try {
            RankingUpdater.updateIfDue(this, force = false)
        } catch (_: Throwable) {
        }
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
        makeDraggable(binding.root, params, onTap = { onFabTapped() }, onLongPress = { stopOverlayWithToast() })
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
            y = (size.y * 0.10f).toInt()
        }

        binding.btnClose.setOnClickListener { closeCard() }
        binding.btnCloseCard.setOnClickListener { closeCard() }
        binding.btnReanalyze.setOnClickListener { onFabTapped() }
        binding.btnEditName.setOnClickListener { openNamePicker() }
        binding.btnHistory.setOnClickListener { openHistoryInApp() }
        binding.btnOverlayOff.setOnClickListener { stopOverlayWithToast() }
        binding.btnAtkMinus.setOnClickListener { adjustStat(0, -1) }
        binding.btnAtkPlus.setOnClickListener { adjustStat(0, +1) }
        binding.btnDefMinus.setOnClickListener { adjustStat(1, -1) }
        binding.btnDefPlus.setOnClickListener { adjustStat(1, +1) }
        binding.btnStaMinus.setOnClickListener { adjustStat(2, -1) }
        binding.btnStaPlus.setOnClickListener { adjustStat(2, +1) }
        binding.chipShiny.setOnClickListener { toggleShiny() }
        binding.chipBackground.setOnClickListener { toggleBackground() }
        binding.tvShowcase.setOnClickListener { openShowcaseInput() }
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

    private fun openHistoryInApp() {
        try {
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_HISTORY)
            }
            startActivity(intent)
        } catch (_: Throwable) {
            toast(getString(R.string.card_capture_failed))
        }
    }

    // ------------------------------------------------------------ ✨🖼️ chips

    private fun toggleShiny() {
        curIsShiny = !curIsShiny
        curShinyAuto = false
        curShinyFromColor = false
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(
            getString(
                if (curIsShiny) R.string.toast_shiny_on else R.string.toast_shiny_off
            )
        )
    }

    private fun toggleBackground() {
        curHasBackground = !curHasBackground
        curBackgroundAuto = false
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(
            getString(
                if (curHasBackground) R.string.toast_background_on else R.string.toast_background_off
            )
        )
    }

    private fun stopOverlayWithToast() {
        closePicker()
        toast(getString(R.string.toast_overlay_stopped))
        stopSelf()
    }

    private fun makeDraggable(
        view: View,
        params: WindowManager.LayoutParams,
        onTap: (() -> Unit)?,
        onLongPress: (() -> Unit)? = null
    ) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        var moved = false
        var longPressFired = false
        val longPressRunnable = Runnable {
            if (!moved && !longPressFired && onLongPress != null) {
                longPressFired = true
                try {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                } catch (_: Throwable) {
                }
                onLongPress.invoke()
            }
        }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downX = event.rawX
                    downY = event.rawY
                    moved = false
                    longPressFired = false
                    if (onLongPress != null) {
                        v.postDelayed(longPressRunnable, 550L)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
                        moved = true
                        v.removeCallbacks(longPressRunnable)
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
                    v.removeCallbacks(longPressRunnable)
                    if (!moved && !longPressFired && event.actionMasked == MotionEvent.ACTION_UP) {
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

    // ------------------------------------------------------------ name picker

    private class NamePickerAdapter(private val inflater: LayoutInflater) : BaseAdapter() {
        private var items: List<PokemonMeta> = emptyList()

        fun setItems(list: List<PokemonMeta>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = items[position].speciesId.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val binding = if (convertView != null && convertView.tag is ItemPickerNameBinding) {
                convertView.tag as ItemPickerNameBinding
            } else {
                ItemPickerNameBinding.inflate(inflater, parent, false).also { it.root.tag = it }
            }
            val meta = items[position]
            binding.tvPickerKo.text = meta.ko
            binding.tvPickerEn.text = "#${meta.dex} · ${meta.en} · 레이드 ${meta.raidTier}"
            return binding.root
        }
    }

    private fun openNamePicker() {
        if (pickerBinding != null) {
            pickerBinding?.etNameSearch?.requestFocus()
            return
        }
        val binding = try {
            ViewNamePickerBinding.inflate(LayoutInflater.from(this))
        } catch (t: Throwable) {
            return
        }
        val size = screenSize()
        val width = minOf(size.x - dp(24), dp(330)).coerceAtLeast(dp(240))
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        val adapter = NamePickerAdapter(LayoutInflater.from(this))
        binding.lvNames.adapter = adapter
        adapter.setItems(PokemonDatabase.search("", 60))
        binding.lvNames.setOnItemClickListener { _, _, position, _ ->
            val meta = adapter.getItem(position) as? PokemonMeta ?: return@setOnItemClickListener
            onSpeciesPicked(meta)
        }
        binding.btnPickerClose.setOnClickListener { closePicker() }
        binding.etNameSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                try {
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                    imm.hideSoftInputFromWindow(binding.etNameSearch.windowToken, 0)
                } catch (_: Throwable) {
                }
                true
            } else {
                false
            }
        }
        binding.etNameSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString() ?: ""
                pickerFilterRunnable?.let { mainHandler.removeCallbacks(it) }
                val run = Runnable {
                    if (pickerBinding != null) filterPicker(query)
                }
                pickerFilterRunnable = run
                mainHandler.postDelayed(run, 120L)
            }
        })
        try {
            windowManager.addView(binding.root, params)
        } catch (t: Throwable) {
            return
        }
        pickerBinding = binding
        pickerParams = params
        pickerAdapter = adapter
        binding.etNameSearch.requestFocus()
    }

    private fun filterPicker(query: String) {
        val binding = pickerBinding ?: return
        val adapter = pickerAdapter ?: return
        val q = query.trim()
        val list = PokemonDatabase.search(q, 60)
        adapter.setItems(list)
        binding.tvPickerHint.text = if (list.isEmpty()) {
            getString(R.string.picker_empty)
        } else {
            getString(R.string.picker_default_hint)
        }
    }

    private fun onSpeciesPicked(meta: PokemonMeta) {
        curMeta = meta
        closePicker()
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(R.string.toast_name_changed))
    }

    private fun closePicker() {
        pickerFilterRunnable?.let { mainHandler.removeCallbacks(it) }
        pickerFilterRunnable = null
        val binding = pickerBinding ?: return
        pickerBinding = null
        pickerParams = null
        pickerAdapter = null
        try {
            windowManager.removeView(binding.root)
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------ showcase input

    private fun openShowcaseInput() {
        if (showcaseBinding != null) return
        closePicker()
        val binding = try {
            ViewShowcaseInputBinding.inflate(LayoutInflater.from(this))
        } catch (t: Throwable) {
            return
        }
        val size = screenSize()
        val width = minOf(size.x - dp(24), dp(340)).coerceAtLeast(dp(250))
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

        pendingSizeTag = curSizeTag
        curHeightM?.let { binding.etShowcaseHeight.setText(formatDecimal(it)) }
        curWeightKg?.let { binding.etShowcaseWeight.setText(formatDecimal(it)) }
        binding.etShowcaseHeight.setSelection(binding.etShowcaseHeight.text?.length ?: 0)
        updateSizeChips(binding)
        updateShowcasePreview(binding)

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateShowcasePreview(binding)
            }
        }
        binding.etShowcaseHeight.addTextChangedListener(watcher)
        binding.etShowcaseWeight.addTextChangedListener(watcher)

        binding.chipSizeNone.setOnClickListener {
            pendingSizeTag = null
            updateSizeChips(binding)
            updateShowcasePreview(binding)
        }
        binding.chipSizeXs.setOnClickListener {
            pendingSizeTag = ShowcaseCalculator.TAG_XS
            updateSizeChips(binding)
            updateShowcasePreview(binding)
        }
        binding.chipSizeXl.setOnClickListener {
            pendingSizeTag = ShowcaseCalculator.TAG_XL
            updateSizeChips(binding)
            updateShowcasePreview(binding)
        }
        binding.chipSizeXxl.setOnClickListener {
            pendingSizeTag = ShowcaseCalculator.TAG_XXL
            updateSizeChips(binding)
            updateShowcasePreview(binding)
        }
        binding.btnShowcaseCancel.setOnClickListener { closeShowcaseInput() }
        binding.btnShowcaseApply.setOnClickListener {
            curHeightM = parseInputNumber(binding.etShowcaseHeight.text?.toString())
            curWeightKg = parseInputNumber(binding.etShowcaseWeight.text?.toString())
            curSizeTag = pendingSizeTag
            closeShowcaseInput()
            val eval = updateCardUi()
            updateCurrentHistory(eval)
            toast(getString(R.string.toast_showcase_applied))
        }

        try {
            windowManager.addView(binding.root, params)
        } catch (t: Throwable) {
            return
        }
        showcaseBinding = binding
        showcaseParams = params
        binding.etShowcaseHeight.requestFocus()
    }

    private fun closeShowcaseInput() {
        val binding = showcaseBinding ?: return
        showcaseBinding = null
        showcaseParams = null
        try {
            windowManager.removeView(binding.root)
        } catch (_: Throwable) {
        }
    }

    private fun updateSizeChips(binding: ViewShowcaseInputBinding) {
        fun style(view: View, selected: Boolean) {
            view.background = ContextCompat.getDrawable(
                this,
                if (selected) R.drawable.bg_chip_on else R.drawable.bg_chip_off
            )
            (view as? android.widget.TextView)?.setTextColor(
                if (selected) 0xFF3A2A00.toInt() else 0xFFE8E8EE.toInt()
            )
        }
        style(binding.chipSizeNone, pendingSizeTag == null)
        style(binding.chipSizeXs, pendingSizeTag == ShowcaseCalculator.TAG_XS)
        style(binding.chipSizeXl, pendingSizeTag == ShowcaseCalculator.TAG_XL)
        style(binding.chipSizeXxl, pendingSizeTag == ShowcaseCalculator.TAG_XXL)
    }

    private fun updateShowcasePreview(binding: ViewShowcaseInputBinding) {
        val meta = curMeta
        if (meta == null) {
            binding.tvShowcaseInputPreview.text = getString(R.string.showcase_no_species)
            return
        }
        val b = ShowcaseCalculator.calculate(
            heightM = parseInputNumber(binding.etShowcaseHeight.text?.toString()),
            weightKg = parseInputNumber(binding.etShowcaseWeight.text?.toString()),
            sizeTag = pendingSizeTag,
            atk = curAtk,
            def = curDef,
            sta = curSta,
            meta = meta
        )
        binding.tvShowcaseInputPreview.text = if (b.complete) {
            getString(R.string.showcase_preview, b.label())
        } else {
            getString(R.string.showcase_preview_incomplete, b.label())
        }
    }

    private fun parseInputNumber(raw: String?): Double? {
        val t = raw?.trim()?.replace(',', '.') ?: return null
        if (t.isEmpty()) return null
        val v = t.toDoubleOrNull() ?: return null
        if (!v.isFinite() || v <= 0.0) return null
        return v
    }

    private fun formatDecimal(value: Double): String =
        if (Math.abs(value - Math.round(value)) < 0.001) Math.round(value).toString()
        else String.format(Locale.US, "%.2f", value)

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
        closePicker()
        closeShowcaseInput()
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
        curIsShiny = analysis.isShiny
        curShinyAuto = analysis.isShiny
        curShinyFromColor = analysis.shinyFromColor
        curHasBackground = analysis.hasBackground
        curBackgroundAuto = analysis.hasBackground
        curShadowAuto = analysis.isShadow
        curHeightM = analysis.heightM
        curWeightKg = analysis.weightKg
        curSizeTag = analysis.sizeTag
        curHistoryId = null
        val binding = ensureCard() ?: return
        binding.root.visibility = View.VISIBLE
        val eval = updateCardUi() ?: return
        // Auto-save every analyzed appraisal and remember its record id.
        val id = nextHistoryId()
        val now = System.currentTimeMillis()
        curHistoryId = id
        curHistoryCreatedAt = now
        HistoryRepository.add(HistoryRepository.buildEntry(id, now, curMeta, curCp, eval))
    }

    private fun nextHistoryId(): Long {
        val maxExisting = HistoryRepository.all().maxOfOrNull { it.id } ?: 0L
        return maxOf(System.currentTimeMillis(), maxExisting + 1)
    }

    private fun adjustStat(index: Int, delta: Int) {
        when (index) {
            0 -> curAtk = (curAtk + delta).coerceIn(0, 15)
            1 -> curDef = (curDef + delta).coerceIn(0, 15)
            else -> curSta = (curSta + delta).coerceIn(0, 15)
        }
        val eval = updateCardUi()
        updateCurrentHistory(eval)
    }

    private fun updateCurrentHistory(eval: Evaluation?) {
        val id = curHistoryId ?: return
        if (eval == null) return
        val showcase = showcaseBreakdown()
        val entry = HistoryRepository.buildEntry(
            id = id,
            timestamp = if (curHistoryCreatedAt > 0) curHistoryCreatedAt else System.currentTimeMillis(),
            meta = curMeta,
            cp = curCp,
            eval = eval,
            isShiny = curIsShiny,
            hasBackground = curHasBackground,
            formLabel = curMeta?.formLabel,
            showcaseScore = if (showcase?.complete == true) showcase.roundedTotal else null
        )
        if (!HistoryRepository.update(entry)) {
            HistoryRepository.add(entry)
        }
    }

    private fun formatPct(value: Double): String = String.format(Locale.US, "%.1f%%", value)

    private fun formatLevel(value: Double): String =
        if (Math.abs(value - Math.round(value)) < 0.01) Math.round(value).toString()
        else String.format(Locale.US, "%.1f", value)

    private fun leagueLine(prefix: String, stat: LeagueStat?): String {
        if (stat == null) return "$prefix · 정보 없음"
        val r = stat.ivRank
        val ivPart = if (r != null) {
            "개체값 #${r.rank} (${formatPct(r.percentOfBest)}%) · Lv ${formatLevel(r.level)} CP ${r.cp}"
        } else {
            "개체값 #--"
        }
        val metaPart = stat.metaRank?.let { "메타 #${it.rank} (${it.tier}티어)" } ?: "메타 순위 정보 없음"
        return "$prefix · $ivPart · $metaPart (${stat.meta.ko})"
    }

    private fun updateCardUi(): Evaluation? {
        val binding = cardBinding ?: return null
        val eval = PokemonEvaluator.evaluate(
            meta = curMeta,
            atkIn = curAtk,
            defIn = curDef,
            staIn = curSta,
            config = EvaluatorSettings.current(),
            isShiny = curIsShiny,
            hasBackground = curHasBackground
        )

        binding.tvName.text = curMeta?.displayName ?: getString(R.string.card_name_unknown)
        binding.tvCp.text = curCp?.let { "CP $it" } ?: getString(R.string.card_cp_unknown)
        binding.tvIv.text = "개체값 ${eval.ivTotal}/45 · ${eval.ivPercentText}"
        refreshFlagChips()
        refreshFormChips()
        binding.tvShowcase.text = buildShowcaseText()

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

        if (eval.great != null || eval.ultra != null || eval.master != null) {
            binding.leagueBox.visibility = View.VISIBLE
            binding.tvGreat.text = leagueLine("슈퍼리그", eval.great)
            binding.tvUltra.text = leagueLine("하이퍼리그", eval.ultra)
            binding.tvMaster.text = eval.master?.let { m ->
                val metaPart = m.metaRank?.let { "메타 #${it.rank} (${it.tier}티어)" } ?: "메타 순위 정보 없음"
                "마스터/레이드 · IV ${formatPct(eval.ivPercent)} · $metaPart · 레이드 ${m.meta.raidTier}티어 (${m.meta.ko})"
            } ?: "마스터/레이드 · 정보 없음"
            // Evolution / alternate-form candidates summary.
            val scannedId = curMeta?.speciesId
            val others = eval.candidates.filter { it.meta.speciesId != scannedId && !it.meta.shadow }
            if (others.isNotEmpty()) {
                val shown = others.take(5)
                val parts = shown.map { c ->
                    val bits = ArrayList<String>(3)
                    c.great.ivRank?.let { bits.add("슈퍼 #${it.rank}(${formatPct(it.percentOfBest)}%)") }
                    c.ultra.ivRank?.let { bits.add("하이퍼 #${it.rank}(${formatPct(it.percentOfBest)}%)") }
                    c.master.metaRank?.let { bits.add("마스터 #${it.rank}(${it.tier})") }
                    val metaBits = ArrayList<String>(2)
                    c.great.metaRank?.let { metaBits.add("슈퍼 ${it.tier}") }
                    c.ultra.metaRank?.let { metaBits.add("하이퍼 ${it.tier}") }
                    val metaStr = if (metaBits.isNotEmpty()) " [${metaBits.joinToString("/")}]" else ""
                    "${c.meta.ko}: ${bits.joinToString(" ").ifEmpty { "순위 정보 없음" }}$metaStr"
                }.joinToString(" | ")
                val more = if (others.size > shown.size) " 외 ${others.size - shown.size}종" else ""
                binding.tvEvolutions.text = "진화 후보: $parts$more"
                binding.tvEvolutions.visibility = View.VISIBLE
            } else {
                binding.tvEvolutions.visibility = View.GONE
            }
        } else {
            binding.leagueBox.visibility = View.GONE
            binding.tvEvolutions.visibility = View.GONE
        }

        val notes = ArrayList<String>()
        if (!curOcrOk && curMeta == null && curCp == null) {
            notes.add(getString(R.string.card_ocr_failed))
        }
        if (curMeta == null) {
            notes.add(getString(R.string.card_unknown_meta))
        }
        if (curIsShiny && curShinyAuto) {
            notes.add(
                getString(
                    if (curShinyFromColor) R.string.card_shiny_color else R.string.card_shiny_auto
                )
            )
        }
        if (curHasBackground && curBackgroundAuto) {
            notes.add(getString(R.string.card_background_auto))
        }
        if (curShadowAuto && curMeta?.formLabel == PokemonDatabase.FORM_SHADOW) {
            notes.add(getString(R.string.card_shadow_auto))
        }
        notes.add(
            getString(
                if (curBarsDetected) R.string.card_bars_ok else R.string.card_bars_low_confidence
            )
        )
        notes.add(EvaluatorSettings.summaryLine(EvaluatorSettings.current()))
        notes.add("기록에 자동 저장됨")
        binding.tvNote.text = notes.joinToString("\n")
        return eval
    }

    // ------------------------------------------------------------ ✨🖼️·폼·🏆 표시

    private fun refreshFlagChips() {
        val binding = cardBinding ?: return
        binding.chipShiny.text = getString(
            if (curIsShiny) R.string.chip_shiny_on else R.string.chip_shiny_off
        )
        binding.chipShiny.background = ContextCompat.getDrawable(
            this,
            if (curIsShiny) R.drawable.bg_chip_on else R.drawable.bg_chip_off
        )
        binding.chipShiny.setTextColor(if (curIsShiny) 0xFF3A2A00.toInt() else 0xFFE8E8EE.toInt())

        binding.chipBackground.text = getString(
            if (curHasBackground) R.string.chip_background_on else R.string.chip_background_off
        )
        binding.chipBackground.background = ContextCompat.getDrawable(
            this,
            if (curHasBackground) R.drawable.bg_chip_on else R.drawable.bg_chip_off
        )
        binding.chipBackground.setTextColor(
            if (curHasBackground) 0xFF3A2A00.toInt() else 0xFFE8E8EE.toInt()
        )
    }

    private fun makeChip(label: String, selected: Boolean, onClick: () -> Unit): android.widget.TextView {
        val chip = android.widget.TextView(this)
        chip.text = label
        chip.textSize = 11f
        chip.setTextColor(if (selected) 0xFF3A2A00.toInt() else 0xFFE8E8EE.toInt())
        chip.background = ContextCompat.getDrawable(
            this,
            if (selected) R.drawable.bg_chip_on else R.drawable.bg_chip_off
        )
        chip.isClickable = true
        chip.isFocusable = true
        chip.setPadding(dp(9), dp(5), dp(9), dp(5))
        chip.setOnClickListener { onClick() }
        val lp = android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.marginStart = dp(5)
        chip.layoutParams = lp
        return chip
    }

    private fun refreshFormChips() {
        val binding = cardBinding ?: return
        val container = binding.formChips
        container.removeAllViews()
        val meta = curMeta
        if (meta == null) {
            container.visibility = View.GONE
            return
        }
        val options = try {
            PokemonDatabase.formOptions(meta)
        } catch (_: Throwable) {
            listOf(meta)
        }
        if (options.size <= 1) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        val currentLabel = meta.formLabel
        for (option in options) {
            val label = option.formLabel
            val chip = makeChip(label, label == currentLabel) {
                if (option.speciesId != curMeta?.speciesId) {
                    curMeta = option
                    val eval = updateCardUi()
                    updateCurrentHistory(eval)
                    toast(getString(R.string.toast_form_changed, label))
                }
            }
            container.addView(chip)
        }
    }

    private fun showcaseBreakdown(): ShowcaseCalculator.Breakdown? {
        val meta = curMeta ?: return null
        return ShowcaseCalculator.calculate(
            heightM = curHeightM,
            weightKg = curWeightKg,
            sizeTag = curSizeTag,
            atk = curAtk,
            def = curDef,
            sta = curSta,
            meta = meta
        )
    }

    private fun buildShowcaseText(): String {
        if (curMeta == null) return getString(R.string.showcase_no_species)
        val b = showcaseBreakdown() ?: return getString(R.string.showcase_no_base)
        val header = when {
            !b.hasHeight && !b.hasWeight -> getString(R.string.showcase_unknown)
            b.complete -> getString(R.string.showcase_score_known, b.label())
            else -> getString(R.string.showcase_score_partial, b.label())
        }
        val detail = ArrayList<String>(4)
        b.heightM?.let { detail.add("키 ${formatDecimal(it)}m") }
        b.weightKg?.let { detail.add("몸무게 ${formatDecimal(it)}kg") }
        b.sizeTag?.let { detail.add(it) }
        detail.add("개체값 ${b.atk}/${b.def}/${b.sta}")
        return header + "\n" + detail.joinToString(" · ") + " · 탭하여 수정"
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
        closePicker()
        closeShowcaseInput()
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
