package com.pogoivoverlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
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
import com.pogoivoverlay.databinding.ViewCpInputBinding
import com.pogoivoverlay.databinding.ViewNamePickerBinding
import com.pogoivoverlay.databinding.ViewOverlayButtonBinding
import com.pogoivoverlay.databinding.ViewOverlayCardBinding
import com.pogoivoverlay.databinding.ViewRegionSelectorBinding
import com.pogoivoverlay.databinding.ViewSavedBannerBinding
import com.pogoivoverlay.databinding.ViewShowcaseInputBinding
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 포그라운드 오버레이 서비스 (v3.0.0):
 * - 드래그 가능한 IV 버튼 (캡처 직후 즉시 복구 + 분석 중 "…" 표시, 위치 기억)
 * - 드래그 가능한 결과 카드 (루트 뷰 이동 버그 수정 + 위치 기억 + 미니/확장 토글)
 * - 정밀 판정, 경고 박스(정화 금지/CP 함정/레거시 진화 보류), 육성 비용, 닉네임 1탭 복사
 * - 특수개체 1탭 칩(이로치/배경/다이맥스/거다이/정화) 및 중복 자동 병합 기록 저장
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

    private var bannerBinding: ViewSavedBannerBinding? = null
    private var bannerParams: WindowManager.LayoutParams? = null
    private var shownBannerKey: String? = null
    private var dismissedBannerEntryId: Long? = null
    private var autoWatchRunnable: Runnable? = null

    private var regionBinding: ViewRegionSelectorBinding? = null
    private var regionParams: WindowManager.LayoutParams? = null
    private var lastAutoPaneRect: ScreenRegionDetector.PaneRect? = null
    private var curUsedSplitMode = false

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

    // 현재 결과 카드 상태
    private var curMeta: PokemonMeta? = null
    private var curCp: Int? = null
    private var curAtk = 0
    private var curDef = 0
    private var curSta = 0
    private var curOcrOk = true

    /** 현재 카드를 만든 스캔 결과(수정 기록 복원을 취소하고 새 개체로 저장할 때 다시 쓴다). */
    private var curScan: IvAnalyzer.Analysis? = null

    /** 캡처마다 증가하는 번호. 시간 초과된 이전 캡처의 결과가 새 캡처를 끝내지 못하게 한다. */
    @Volatile
    private var captureGeneration = 0

    /** 이 카드가 마지막으로 저장한 기록. null이면 아직 보관함에 저장하지 않은 카드다. */
    private var curSaved: HistoryEntry? = null

    /** 사용자가 '다른 개체'라고 고른 카드. 나중에 확정할 때도 기존 기록과 합치지 않는다. */
    private var curForceNew = false
    private var curIvVerified = false
    private var curFormUncertain = false
    /** 별명 때문에 종을 '예상'으로만 정한 상태인지. */
    private var curNameEstimated = false
    private var curHeightEstimated = false
    /** CP가 가려져 계산으로 채운 상태인지. */
    private var curCpComputed = false
    /** 조사를 누르기 전 화면에서 읽은 키·몸무게. 조사 화면에서는 팀 리더에 자주 가려진다. */
    private var lastDetail: IvAnalyzer.Analysis? = null
    private var lastDetailAt = 0L
    private var curMaxHp: Int? = null
    private var cpBinding: ViewCpInputBinding? = null
    private var curMergedIntoExisting = false
    private var curLastEval: Evaluation? = null
    private var curMiniMode = false

    // 특수 태그 / 폼 / 쇼케이스 상태
    private var curIsShiny = false
    private var curShinyAuto = false
    private var curShinyFromColor = false
    private var curHasBackground = false
    private var curBackgroundAuto = false
    private var curShadowAuto = false
    private var curIsPurified = false
    private var curIsDynamax = false
    private var curIsGigantamax = false
    private var curIsLucky = false
    private var curLuckyAuto = false
    private var curLuckyFromVisual = false
    private var curCatchYear: Int? = null
    private var curIsOldCatch = false
    private var curIsCostume = false
    private var curIsMegaEvolved = false
    private var curManuallyEdited = false
    private var curRestoredManualEdit = false
    private var curHeightM: Double? = null
    private var curWeightKg: Double? = null
    private var curSizeTag: String? = null

    override fun onCreate() {
        super.onCreate()
        PokemonDatabase.ensureLoaded(this)
        HistoryRepository.init(this)
        curMiniMode = EvaluatorSettings.load(this).miniCardMode
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val thread = HandlerThread("pogo-iv-capture")
        thread.start()
        captureThread = thread
        captureHandler = Handler(thread.looper)
        analyzer = try {
            IvAnalyzer()
        } catch (_: Throwable) {
            null
        }
        createNotificationChannel()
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

            ACTION_RESET_POSITIONS -> {
                resetOverlayPositions()
                return START_NOT_STICKY
            }

            ACTION_SYNC_SETTINGS -> {
                if (!EvaluatorSettings.current().autoRecognizeSaved) {
                    hideSavedBanner()
                    dismissedBannerEntryId = null
                } else if (isRunning) {
                    scheduleAutoWatch()
                }
                return START_NOT_STICKY
            }

            ACTION_OPEN_REGION_SELECTOR -> {
                if (Settings.canDrawOverlays(this)) {
                    openRegionSelector()
                }
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
                if (resultCode == Activity.RESULT_CANCELED || data == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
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
                    scheduleAutoWatch()
                }
                return START_NOT_STICKY
            }
        }
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val projection = mediaProjection ?: return
        if (isRunning) {
            createVirtualDisplay(projection)
            clampViewIntoScreen(fabBinding?.root, fabParams)
            clampViewIntoScreen(cardBinding?.root, cardParams)
            clampViewIntoScreen(bannerBinding?.root, bannerParams)
        }
    }

    override fun onDestroy() {
        destroyed = true
        cleanup()
        super.onDestroy()
    }

    // ------------------------------------------------------------ position prefs

    private fun uiPrefs() = getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)

    private fun saveFabPosition(x: Int, y: Int) {
        uiPrefs().edit().putInt(KEY_FAB_X, x).putInt(KEY_FAB_Y, y).apply()
    }

    private fun saveCardPosition(x: Int, y: Int) {
        uiPrefs().edit().putInt(KEY_CARD_X, x).putInt(KEY_CARD_Y, y).apply()
    }

    private fun resetOverlayPositions() {
        uiPrefs().edit().clear().apply()
        val size = screenSize()
        fabBinding?.let { b ->
            fabParams?.let { p ->
                p.x = (size.x - dp(72)).coerceAtLeast(0)
                p.y = (size.y * 0.58f).toInt()
                try {
                    windowManager.updateViewLayout(b.root, p)
                } catch (_: Throwable) {
                }
            }
        }
        cardBinding?.let { b ->
            cardParams?.let { p ->
                p.x = ((size.x - p.width) / 2).coerceAtLeast(0)
                p.y = (size.y * 0.10f).toInt()
                try {
                    windowManager.updateViewLayout(b.root, p)
                } catch (_: Throwable) {
                }
            }
        }
        bannerBinding?.let { b ->
            bannerParams?.let { p ->
                p.x = ((size.x - p.width) / 2).coerceAtLeast(0)
                p.y = (size.y * 0.74f).toInt()
                try {
                    windowManager.updateViewLayout(b.root, p)
                } catch (_: Throwable) {
                }
            }
        }
        toast(getString(R.string.toast_positions_reset))
    }

    private fun clampViewIntoScreen(view: View?, params: WindowManager.LayoutParams?) {
        if (view == null || params == null) return
        val size = screenSize()
        val vw = if (view.width > 0) view.width else dp(60)
        val vh = if (view.height > 0) view.height else dp(60)
        params.x = params.x.coerceIn(0, (size.x - vw).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (size.y - vh).coerceAtLeast(0))
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Throwable) {
        }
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
        } catch (_: Throwable) {
            false
        }
    }

    // ------------------------------------------------------------ projection

    private fun setupProjection(resultCode: Int, data: Intent): Boolean {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            manager.getMediaProjection(resultCode, data)
        } catch (_: Throwable) {
            null
        } ?: return false

        mediaProjection = projection
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    if (destroyed) return@post
                    toast(getString(R.string.toast_projection_stopped))
                    releaseProjection(stopProjection = false)
                    stopSelf()
                }
            }
        }
        projectionCallback = callback
        try {
            projection.registerCallback(callback, mainHandler)
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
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
        val prefs = uiPrefs()
        val defaultX = (size.x - dp(72)).coerceAtLeast(0)
        val defaultY = (size.y * 0.58f).toInt()
        val savedX = prefs.getInt(KEY_FAB_X, defaultX).coerceIn(0, (size.x - dp(60)).coerceAtLeast(0))
        val savedY = prefs.getInt(KEY_FAB_Y, defaultY).coerceIn(0, (size.y - dp(60)).coerceAtLeast(0))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        makeDraggable(
            touchView = binding.root,
            targetView = binding.root,
            params = params,
            onTap = { onFabTapped() },
            onLongPress = {
                if (EvaluatorSettings.current().longPressStopsOverlay) {
                    stopOverlayWithToast()
                }
            },
            onMoved = { nx, ny -> saveFabPosition(nx, ny) }
        )
        try {
            windowManager.addView(binding.root, params)
        } catch (_: Throwable) {
            return
        }
        fabBinding = binding
        fabParams = params
    }

    private fun setFabAnalyzing(analyzing: Boolean) {
        if (destroyed) return
        fabBinding?.let { b ->
            b.root.visibility = View.VISIBLE
            b.tvFabBadge.text = if (analyzing) "…" else getString(R.string.fab_badge)
            b.root.alpha = if (analyzing) 0.72f else 1.0f
        }
    }

    private fun ensureCard(): ViewOverlayCardBinding? {
        cardBinding?.let { return it }
        val binding = try {
            ViewOverlayCardBinding.inflate(LayoutInflater.from(this))
        } catch (_: Throwable) {
            return null
        }
        val size = screenSize()
        val width = minOf(size.x - dp(24), dp(360)).coerceAtLeast(dp(240))
        val prefs = uiPrefs()
        val defaultX = ((size.x - width) / 2).coerceAtLeast(0)
        val defaultY = (size.y * 0.10f).toInt()
        val savedX = prefs.getInt(KEY_CARD_X, defaultX).coerceIn(0, (size.x - width).coerceAtLeast(0))
        val savedY = prefs.getInt(KEY_CARD_Y, defaultY).coerceIn(0, (size.y - dp(80)).coerceAtLeast(0))

        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        binding.btnClose.setOnClickListener { closeCard() }
        binding.btnToggleMini.setOnClickListener { toggleMiniMode() }
        binding.btnCopyNick.setOnClickListener { copyNickname() }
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
        binding.chipLucky.setOnClickListener { toggleLucky() }
        binding.chipOldCatch.setOnClickListener { toggleOldCatch() }
        binding.chipBackground.setOnClickListener { toggleBackground() }
        binding.chipDynamax.setOnClickListener { toggleDynamax() }
        binding.chipGigantamax.setOnClickListener { toggleGigantamax() }
        binding.chipPurified.setOnClickListener { togglePurified() }
        binding.chipMega.setOnClickListener { toggleMegaEvolved() }
        binding.chipCostume.setOnClickListener { toggleCostume() }
        binding.tvShowcase.setOnClickListener { openShowcaseInput() }
        binding.tvCp.setOnClickListener { openCpInput() }

        // 루트 뷰(binding.root)를 이동 대상으로 지정해야 창이 실제로 드래그된다!
        makeDraggable(
            touchView = binding.dragHandle,
            targetView = binding.root,
            params = params,
            onTap = null,
            onMoved = { nx, ny -> saveCardPosition(nx, ny) }
        )

        return try {
            windowManager.addView(binding.root, params)
            cardBinding = binding
            cardParams = params
            binding
        } catch (_: Throwable) {
            null
        }
    }

    private fun closeCard() {
        flushCurrentHistory()
        // 카드에 딸린 입력 창이 남아 닫힌 카드의 값을 바꾸지 못하게 함께 닫고 상태를 비운다.
        closePicker()
        closeShowcaseInput()
        closeCpInput()
        curScan = null
        curSaved = null
        curLastEval = null
        val binding = cardBinding ?: return
        cardBinding = null
        cardParams = null
        try {
            windowManager.removeView(binding.root)
        } catch (_: Throwable) {
        }
    }

    private fun toggleMiniMode() {
        curMiniMode = !curMiniMode
        applyMiniModeUi()
        clampViewIntoScreen(cardBinding?.root, cardParams)
    }

    private fun applyMiniModeUi() {
        val binding = cardBinding ?: return
        binding.cardMiniContent.visibility = if (curMiniMode) View.VISIBLE else View.GONE
        binding.cardFullContent.visibility = if (curMiniMode) View.GONE else View.VISIBLE
        binding.btnToggleMini.text = getString(
            if (curMiniMode) R.string.btn_card_expand else R.string.btn_card_mini
        )
    }

    private fun copyNickname() {
        val meta = curMeta
        val eval = curLastEval
        val baseName = meta?.ko ?: "포켓몬"
        val isPvp = eval?.type == RecommendationType.PVP
        val bestPvpRank = if (isPvp) {
            val g = eval?.great?.ivRank?.rank
            val u = eval?.ultra?.ivRank?.rank
            when {
                g != null && (u == null || g <= u) -> g to "슈"
                u != null -> u to "하"
                else -> null to null
            }
        } else {
            null to null
        }
        val nick = PowerUpCalculator.buildNickname(
            baseName = baseName,
            atk = curAtk,
            def = curDef,
            sta = curSta,
            pvpRank = bestPvpRank.first,
            pvpLeagueShort = bestPvpRank.second,
            isShiny = curIsShiny,
            isShadow = (meta?.shadow == true && !curIsPurified),
            isGigantamax = curIsGigantamax,
            isLucky = curIsLucky
        )
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("pogo-nick", nick))
            toast(getString(R.string.toast_nick_copied, nick))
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

    // ------------------------------------------------------------ 특수개체 칩 토글

    private fun toggleShiny() {
        curIsShiny = !curIsShiny
        curShinyAuto = false
        curShinyFromColor = false
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsShiny) R.string.toast_shiny_on else R.string.toast_shiny_off))
    }

    private fun toggleLucky() {
        curIsLucky = !curIsLucky
        curLuckyAuto = false
        curLuckyFromVisual = false
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsLucky) R.string.toast_lucky_on else R.string.toast_lucky_off))
    }

    private fun toggleOldCatch() {
        curIsOldCatch = !curIsOldCatch
        if (!curIsOldCatch) curCatchYear = null
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsOldCatch) R.string.toast_old_catch_on else R.string.toast_old_catch_off))
    }

    private fun toggleBackground() {
        curHasBackground = !curHasBackground
        curBackgroundAuto = false
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curHasBackground) R.string.toast_background_on else R.string.toast_background_off))
    }

    private fun toggleDynamax() {
        curIsDynamax = !curIsDynamax
        curFormUncertain = false
        if (curIsDynamax) {
            curIsMegaEvolved = false
            resetToBaseForm()
        } else {
            curIsGigantamax = false
        }
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsDynamax) R.string.toast_dynamax_on else R.string.toast_dynamax_off))
    }

    private fun toggleGigantamax() {
        curIsGigantamax = !curIsGigantamax
        curFormUncertain = false
        if (curIsGigantamax) {
            curIsDynamax = true
            curIsMegaEvolved = false
            resetToBaseForm()
        }
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsGigantamax) R.string.toast_gigantamax_on else R.string.toast_gigantamax_off))
    }

    /** 그림자·메가 폼이면 기본 폼으로 되돌린다. */
    private fun resetToBaseForm() {
        val meta = curMeta ?: return
        PokemonDatabase.nonShadowFormOf(meta)?.let { curMeta = it }
    }

    private fun togglePurified() {
        curIsPurified = !curIsPurified
        curFormUncertain = false
        if (curIsPurified && curMeta?.shadow == true) {
            // 그림자 폼에서 정화를 켜면 일반(또는 동일 지역폼)으로 전환
            val normal = PokemonDatabase.nonShadowFormOf(curMeta!!)
            if (normal != null) curMeta = normal
        }
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsPurified) R.string.toast_purified_on else R.string.toast_purified_off))
    }

    private fun toggleMegaEvolved() {
        curIsMegaEvolved = !curIsMegaEvolved
        if (curIsMegaEvolved) {
            curIsDynamax = false
            curIsGigantamax = false
            if (curMeta?.shadow == true) resetToBaseForm()
        } else if (curMeta?.isMegaOrPrimal == true) {
            resetToBaseForm()
        }
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsMegaEvolved) R.string.toast_mega_on else R.string.toast_mega_off))
    }

    private fun toggleCostume() {
        curIsCostume = !curIsCostume
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(if (curIsCostume) R.string.toast_costume_on else R.string.toast_costume_off))
    }

    private fun stopOverlayWithToast() {
        flushCurrentHistory()
        closePicker()
        closeCpInput()
        closeShowcaseInput()
        toast(getString(R.string.toast_overlay_stopped))
        stopSelf()
    }

    /**
     * [touchView]를 드래그하면 [targetView](항상 WindowManager에 등록된 루트 뷰)를 이동한다.
     */
    private fun makeDraggable(
        touchView: View,
        targetView: View,
        params: WindowManager.LayoutParams,
        onTap: (() -> Unit)?,
        onLongPress: (() -> Unit)? = null,
        onMoved: ((Int, Int) -> Unit)? = null
    ) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        var moved = false
        var longPressFired = false
        val longPressRunnable = Runnable {
            if (!moved && !longPressFired && onLongPress != null && EvaluatorSettings.current().longPressStopsOverlay) {
                longPressFired = true
                try {
                    touchView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                } catch (_: Throwable) {
                }
                onLongPress.invoke()
            }
        }
        touchView.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downX = event.rawX
                    downY = event.rawY
                    moved = false
                    longPressFired = false
                    if (onLongPress != null && EvaluatorSettings.current().longPressStopsOverlay) {
                        v.postDelayed(longPressRunnable, 1000L)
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
                        val vw = if (targetView.width > 0) targetView.width else dp(60)
                        val vh = if (targetView.height > 0) targetView.height else dp(60)
                        params.x = (startX + dx.toInt()).coerceIn(0, (screen.x - vw).coerceAtLeast(0))
                        params.y = (startY + dy.toInt()).coerceIn(0, (screen.y - vh).coerceAtLeast(0))
                        try {
                            windowManager.updateViewLayout(targetView, params)
                        } catch (_: Throwable) {
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPressRunnable)
                    if (moved) {
                        onMoved?.invoke(params.x, params.y)
                    } else if (!longPressFired && event.actionMasked == MotionEvent.ACTION_UP) {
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
        setFabAnalyzing(false)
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
        } catch (_: Throwable) {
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
        } catch (_: Throwable) {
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
        curNameEstimated = false
        if (meta.shadow || meta.isMegaOrPrimal) curFormUncertain = false
        if (meta.shadow) {
            curIsPurified = false
            curIsDynamax = false
            curIsGigantamax = false
            curIsMegaEvolved = false
        } else if (meta.isMegaOrPrimal) {
            curIsMegaEvolved = true
            curIsPurified = false
            curIsDynamax = false
            curIsGigantamax = false
        }
        curManuallyEdited = true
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

    // ------------------------------------------------------------ CP 직접 수정

    private fun openCpInput() {
        if (cpBinding != null || curScan == null) return
        closePicker()
        closeShowcaseInput()
        val binding = try {
            ViewCpInputBinding.inflate(LayoutInflater.from(this))
        } catch (_: Throwable) {
            return
        }
        val params = WindowManager.LayoutParams(
            minOf(screenSize().x - dp(24), dp(280)).coerceAtLeast(dp(220)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        curCp?.let { binding.etCp.setText(it.toString()) }
        binding.etCp.setSelection(binding.etCp.text?.length ?: 0)
        binding.btnCpCancel.setOnClickListener { closeCpInput() }
        binding.btnCpApply.setOnClickListener { applyCpInput(binding) }
        binding.etCp.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                applyCpInput(binding)
                true
            } else {
                false
            }
        }
        try {
            windowManager.addView(binding.root, params)
        } catch (_: Throwable) {
            return
        }
        cpBinding = binding
        binding.etCp.requestFocus()
    }

    private fun applyCpInput(binding: ViewCpInputBinding) {
        val value = binding.etCp.text?.toString()?.trim()?.toIntOrNull()
        if (value == null || value !in HistoryEntry.CP_RANGE) {
            binding.etCp.error = getString(R.string.cp_input_invalid)
            return
        }
        closeCpInput()
        applyCp(value)
    }

    private fun applyCp(value: Int) {
        if (value == curCp) return
        curCp = value
        curCpComputed = false
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
        toast(getString(R.string.toast_cp_changed, value))
    }

    private fun closeCpInput() {
        val binding = cpBinding ?: return
        cpBinding = null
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
        } catch (_: Throwable) {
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
            curHeightEstimated = false
            curManuallyEdited = true
            closeShowcaseInput()
            val eval = updateCardUi()
            updateCurrentHistory(eval)
            toast(getString(R.string.toast_showcase_applied))
        }

        try {
            windowManager.addView(binding.root, params)
        } catch (_: Throwable) {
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

    // ------------------------------------------------------------ 저장된 포켓몬 자동 표시 배너

    private fun saveBannerPosition(x: Int, y: Int) {
        uiPrefs().edit().putInt(KEY_BANNER_X, x).putInt(KEY_BANNER_Y, y).apply()
    }

    private fun loadCustomScanRect(): ScreenRegionDetector.NormalizedRect? =
        ScreenRegionDetector.NormalizedRect.parse(uiPrefs().getString(KEY_SCAN_REGION, null))

    private fun saveCustomScanRect(rect: ScreenRegionDetector.NormalizedRect?) {
        val edit = uiPrefs().edit()
        if (rect == null || rect.isFullScreen()) {
            edit.remove(KEY_SCAN_REGION)
        } else {
            edit.putString(KEY_SCAN_REGION, rect.serialize())
        }
        edit.apply()
        lastAutoPaneRect = null
    }

    private fun openRegionSelector() {
        if (regionBinding != null) return
        closePicker()
        closeShowcaseInput()
        hideSavedBanner()
        val binding = try {
            ViewRegionSelectorBinding.inflate(LayoutInflater.from(this))
        } catch (_: Throwable) {
            return
        }
        val size = screenSize()
        val initial = loadCustomScanRect() ?: ScreenRegionDetector.NormalizedRect.LEFT_HALF
        val rectPx = initial.toPaneRect(size.x, size.y)
        val params = WindowManager.LayoutParams(
            rectPx.width.coerceAtLeast(dp(140)),
            rectPx.height.coerceAtLeast(dp(180)),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rectPx.left.coerceIn(0, (size.x - dp(140)).coerceAtLeast(0))
            y = rectPx.top.coerceIn(0, (size.y - dp(180)).coerceAtLeast(0))
        }

        fun applyPreset(norm: ScreenRegionDetector.NormalizedRect) {
            val s = screenSize()
            val pr = norm.toPaneRect(s.x, s.y)
            params.x = pr.left
            params.y = pr.top
            params.width = pr.width.coerceAtLeast(dp(120))
            params.height = pr.height.coerceAtLeast(dp(140))
            try {
                windowManager.updateViewLayout(binding.root, params)
            } catch (_: Throwable) {
            }
        }

        binding.btnPresetAuto.setOnClickListener {
            saveCustomScanRect(null)
            closeRegionSelector()
            toast(getString(R.string.toast_region_auto))
        }
        binding.btnPresetLeft.setOnClickListener { applyPreset(ScreenRegionDetector.NormalizedRect.LEFT_HALF) }
        binding.btnPresetRight.setOnClickListener { applyPreset(ScreenRegionDetector.NormalizedRect.RIGHT_HALF) }
        binding.btnPresetTopLeft.setOnClickListener { applyPreset(ScreenRegionDetector.NormalizedRect.TOP_LEFT) }
        binding.btnPresetTopRight.setOnClickListener { applyPreset(ScreenRegionDetector.NormalizedRect.TOP_RIGHT) }
        binding.btnPresetBottomLeft.setOnClickListener { applyPreset(ScreenRegionDetector.NormalizedRect.BOTTOM_LEFT) }
        binding.btnPresetBottomRight.setOnClickListener { applyPreset(ScreenRegionDetector.NormalizedRect.BOTTOM_RIGHT) }
        binding.btnPresetFull.setOnClickListener { applyPreset(ScreenRegionDetector.NormalizedRect.FULL) }

        binding.btnRegionCancel.setOnClickListener { closeRegionSelector() }
        binding.btnRegionApply.setOnClickListener {
            val s = screenSize()
            val norm = ScreenRegionDetector.NormalizedRect(
                left = params.x.toFloat() / s.x.coerceAtLeast(1),
                top = params.y.toFloat() / s.y.coerceAtLeast(1),
                right = (params.x + params.width).toFloat() / s.x.coerceAtLeast(1),
                bottom = (params.y + params.height).toFloat() / s.y.coerceAtLeast(1)
            ).clamped()
            saveCustomScanRect(if (norm.isFullScreen()) null else norm)
            closeRegionSelector()
            toast(getString(R.string.toast_region_saved))
        }

        makeDraggable(
            touchView = binding.regionHeader,
            targetView = binding.root,
            params = params,
            onTap = null
        )

        // 우하단 리사이즈 핸들
        var startW = 0
        var startH = 0
        var downX = 0f
        var downY = 0f
        binding.handleResize.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startW = params.width
                    startH = params.height
                    downX = event.rawX
                    downY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val s = screenSize()
                    val nw = (startW + (event.rawX - downX).toInt()).coerceIn(dp(140), (s.x - params.x).coerceAtLeast(dp(140)))
                    val nh = (startH + (event.rawY - downY).toInt()).coerceIn(dp(160), (s.y - params.y).coerceAtLeast(dp(160)))
                    params.width = nw
                    params.height = nh
                    try {
                        windowManager.updateViewLayout(binding.root, params)
                    } catch (_: Throwable) {
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager.addView(binding.root, params)
            regionBinding = binding
            regionParams = params
        } catch (_: Throwable) {
        }
    }

    private fun closeRegionSelector() {
        val binding = regionBinding ?: return
        regionBinding = null
        regionParams = null
        try {
            windowManager.removeView(binding.root)
        } catch (_: Throwable) {
        }
    }

    private fun ensureBanner(): ViewSavedBannerBinding? {
        bannerBinding?.let { return it }
        val binding = try {
            ViewSavedBannerBinding.inflate(LayoutInflater.from(this))
        } catch (_: Throwable) {
            return null
        }
        val size = screenSize()
        val width = minOf(size.x - dp(28), dp(340)).coerceAtLeast(dp(220))
        val prefs = uiPrefs()
        val defaultX = ((size.x - width) / 2).coerceAtLeast(0)
        val defaultY = (size.y * 0.74f).toInt()
        val savedX = prefs.getInt(KEY_BANNER_X, defaultX).coerceIn(0, (size.x - width).coerceAtLeast(0))
        val savedY = prefs.getInt(KEY_BANNER_Y, defaultY).coerceIn(0, (size.y - dp(72)).coerceAtLeast(0))

        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        binding.btnBannerClose.setOnClickListener {
            val matchId = shownBannerKey?.substringBefore(":")?.toLongOrNull()
            if (matchId != null) dismissedBannerEntryId = matchId
            hideSavedBanner()
        }

        makeDraggable(
            touchView = binding.root,
            targetView = binding.root,
            params = params,
            onTap = { openHistoryInApp() },
            onMoved = { nx, ny -> saveBannerPosition(nx, ny) }
        )

        return try {
            windowManager.addView(binding.root, params)
            bannerBinding = binding
            bannerParams = params
            binding
        } catch (_: Throwable) {
            null
        }
    }

    private fun bannerRoleColors(role: PokemonComparator.KeepRole): Pair<Int, Int> = when (role) {
        PokemonComparator.KeepRole.PERFECT,
        PokemonComparator.KeepRole.RAID_PRIMARY -> 0xFFFFE082.toInt() to 0xFF3E2723.toInt()
        PokemonComparator.KeepRole.PVP_GREAT_BEST,
        PokemonComparator.KeepRole.PVP_ULTRA_BEST -> 0xFFB3E5FC.toInt() to 0xFF01579B.toInt()
        PokemonComparator.KeepRole.MEGA_KEEP -> 0xFFB2EBF2.toInt() to 0xFF004D40.toInt()
        PokemonComparator.KeepRole.SHADOW_KEEP -> 0xFFE1BEE7.toInt() to 0xFF4A148C.toInt()
        PokemonComparator.KeepRole.SPECIAL_KEEP,
        PokemonComparator.KeepRole.TRADE_CANDIDATE -> 0xFFD1C4E9.toInt() to 0xFF311B92.toInt()
        PokemonComparator.KeepRole.SHOWCASE_BEST -> 0xFFFFECB3.toInt() to 0xFF4E342E.toInt()
        PokemonComparator.KeepRole.BACKUP_KEEP -> 0xFFC8E6C9.toInt() to 0xFF1B5E20.toInt()
        PokemonComparator.KeepRole.NEEDS_CHECK -> 0xFFFFE0B2.toInt() to 0xFF7A3E00.toInt()
        PokemonComparator.KeepRole.TRANSFER -> 0xFFFFCDD2.toInt() to 0xFFB71C1C.toInt()
    }

    private fun showSavedBanner(match: PokemonComparator.SavedMatch) {
        if (destroyed) return
        if (cardBinding != null || pickerBinding != null || showcaseBinding != null) return
        if (dismissedBannerEntryId == match.item.entry.id) return
        // OCR이 도는 동안 수정·삭제된 기록이면 옛 값을 띄우지 않는다.
        if (match.item.entry !in HistoryRepository.all()) {
            hideSavedBanner()
            return
        }

        val key = "${match.item.entry.id}:${match.item.entry.hashCode()}:${match.item.role.name}:${match.item.reason}:${match.group.items.size}:${match.rankInGroup}"
        if (shownBannerKey == key && bannerBinding?.root?.visibility == View.VISIBLE) return

        val binding = ensureBanner() ?: return
        val e = match.item.entry
        val (badgeBg, badgeText) = bannerRoleColors(match.item.role)
        binding.tvBannerBadge.text = match.item.role.badge
        binding.tvBannerBadge.backgroundTintList = ColorStateList.valueOf(badgeBg)
        binding.tvBannerBadge.setTextColor(badgeText)
        val cpText = e.cp?.let { " · CP $it" } ?: ""
        binding.tvBannerTitle.text = "📦 ${e.name}$cpText"
        binding.tvBannerIv.text = "${e.atk}/${e.def}/${e.sta} (${e.ivPercentText}) · ${match.group.title} ${match.group.items.size}마리 중 #${match.rankInGroup}"
        val extraDup = if (match.duplicateCpCount > 1) " (동일 CP ${match.duplicateCpCount}마리)" else ""
        binding.tvBannerReason.text = "${match.item.reason}$extraDup"
        binding.root.visibility = View.VISIBLE
        shownBannerKey = key
    }

    private fun hideSavedBanner() {
        shownBannerKey = null
        bannerBinding?.root?.visibility = View.GONE
    }

    private fun scheduleAutoWatch() {
        val handler = captureHandler ?: return
        autoWatchRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable { runAutoWatchTick() }
        autoWatchRunnable = r
        handler.postDelayed(r, AUTO_WATCH_INTERVAL_MS)
    }

    private fun runAutoWatchTick() {
        if (destroyed || !isRunning) return
        val enabled = EvaluatorSettings.current().autoRecognizeSaved
        if (!enabled) {
            mainHandler.post { if (!destroyed) hideSavedBanner() }
            scheduleAutoWatch()
            return
        }
        if (pendingCapture.get() || cardBinding != null || pickerBinding != null || showcaseBinding != null || regionBinding != null) {
            scheduleAutoWatch()
            return
        }
        val entries = HistoryRepository.all()
        if (entries.isEmpty()) {
            mainHandler.post { if (!destroyed) hideSavedBanner() }
            scheduleAutoWatch()
            return
        }
        val reader = imageReader
        if (reader == null) {
            scheduleAutoWatch()
            return
        }
        val image: Image? = try {
            reader.acquireLatestImage()
        } catch (_: Throwable) {
            null
        }
        if (image == null) {
            scheduleAutoWatch()
            return
        }
        val bitmap: Bitmap? = try {
            val bmp = imageToBitmap(image)
            image.close()
            bmp
        } catch (_: Throwable) {
            try {
                image.close()
            } catch (_: Throwable) {
            }
            null
        }
        if (bitmap == null) {
            scheduleAutoWatch()
            return
        }
        val candidateCps = entries.mapNotNull { it.cp }.toSet()
        val scanPair = try {
            analyzer?.quickScanIdentityWithSplitSupport(
                fullBitmap = bitmap,
                candidateCps = candidateCps,
                customRect = loadCustomScanRect(),
                lastPaneRect = lastAutoPaneRect
            )
        } catch (_: Throwable) {
            null
        }
        if (!bitmap.isRecycled) bitmap.recycle()
        val identity = scanPair?.first
        if (scanPair?.second != null) lastAutoPaneRect = scanPair.second

        val match = identity?.let {
            PokemonComparator.matchSavedSpecimen(entries, it.cp, it.meta, EvaluatorSettings.current())
        }
        mainHandler.post {
            if (destroyed) return@post
            if (match != null) {
                showSavedBanner(match)
            } else {
                dismissedBannerEntryId = null
                hideSavedBanner()
            }
        }
        scheduleAutoWatch()
    }

    // ------------------------------------------------------------ capture flow

    private fun onFabTapped() {
        if (!pendingCapture.compareAndSet(false, true)) return
        // 다음 포켓몬을 스캔하기 직전 현재 카드의 마지막 수정 상태를 확실히 저장한다.
        flushCurrentHistory()
        val reader = imageReader
        val handler = captureHandler
        if (mediaProjection == null || reader == null || handler == null) {
            pendingCapture.set(false)
            setFabAnalyzing(false)
            toast(getString(R.string.card_capture_failed))
            return
        }
        closePicker()
        closeShowcaseInput()
        closeCpInput()
        hideSavedBanner()
        val generation = ++captureGeneration
        scheduleCaptureTimeout()
        handler.post capture@{
            if (destroyed) return@capture
            drainImages(reader)
            mainHandler.post main@{
                if (destroyed || generation != captureGeneration) return@main
                // 캡처되는 순간에만 잠깐 숨기고, 이미지 확보 직후(분석 전) 즉시 복구한다!
                fabBinding?.root?.visibility = View.INVISIBLE
                cardBinding?.root?.visibility = View.GONE
                handler.postDelayed({ acquireAndAnalyze(reader, 0, generation) }, 120)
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
                // 실패라고 알린 뒤에 늦게 끝난 분석이 카드를 열거나 저장하지 못하게 한다.
                captureGeneration++
                restoreOverlayVisibility()
                toast(getString(R.string.card_capture_failed))
            }
        }
        captureTimeout = timeout
        mainHandler.postDelayed(timeout, 25000L)
    }

    private fun acquireAndAnalyze(reader: ImageReader, attempt: Int, generation: Int) {
        if (destroyed || !pendingCapture.get() || generation != captureGeneration) return
        val image: Image? = try {
            reader.acquireLatestImage()
        } catch (_: Throwable) {
            null
        }
        if (image == null) {
            if (attempt < 25) {
                captureHandler?.postDelayed({ acquireAndAnalyze(reader, attempt + 1, generation) }, 50L)
            } else {
                finishCaptureWithoutResult(generation)
            }
            return
        }

        val bitmap: Bitmap? = try {
            val bmp = imageToBitmap(image)
            image.close()
            bmp
        } catch (_: Throwable) {
            try {
                image.close()
            } catch (_: Throwable) {
            }
            null
        }

        // 핵심 버그 수정: 프레임 1장을 확보한 직후, 느린 OCR이 끝나기 전에 IV 버튼을 즉시 다시 보여 준다!
        mainHandler.post { if (generation == captureGeneration) setFabAnalyzing(true) }

        if (bitmap == null) {
            finishCaptureWithoutResult(generation)
            return
        }

        val fabCenterX = fabParams?.let { it.x + dp(30) }
        val fabCenterY = fabParams?.let { it.y + dp(30) }
        val first: IvAnalyzer.Analysis? = try {
            analyzer?.analyzeWithSplitSupport(
                fullBitmap = bitmap,
                customRect = loadCustomScanRect(),
                fabCenterX = fabCenterX,
                fabCenterY = fabCenterY
            )
        } catch (_: Throwable) {
            null
        }
        if (!bitmap.isRecycled) {
            bitmap.recycle()
        }
        val analysis = first?.let { recoverHiddenCp(reader, it, generation) }

        mainHandler.post {
            if (destroyed || generation != captureGeneration) return@post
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

    /**
     * 날갯짓 등으로 CP가 가려졌으면 잠깐 동안 새 장면을 받아 CP만 다시 읽고, 끝내 안 보이면 계산한다.
     * 캡처 스레드에서 실행된다.
     */
    private fun recoverHiddenCp(reader: ImageReader, first: IvAnalyzer.Analysis, generation: Int): IvAnalyzer.Analysis {
        val engine = analyzer ?: return first
        // 최대 HP도 못 읽었다면 포켓몬 화면이 아니거나 비교할 근거가 없다.
        if (first.cpConfirmed || first.maxHp == null) return first
        var result = first
        val until = android.os.SystemClock.elapsedRealtime() + CP_RETRY_MS
        try {
            while (!result.cpConfirmed && android.os.SystemClock.elapsedRealtime() < until) {
                if (destroyed || !pendingCapture.get() || generation != captureGeneration) return result
                // 분석하는 동안 쌓인 옛 장면을 버리고 지금 장면을 받는다.
                drainImages(reader)
                Thread.sleep(150L)
                val image = reader.acquireLatestImage() ?: continue
                val frame = try {
                    imageToBitmap(image)
                } finally {
                    image.close()
                } ?: continue
                result = engine.rereadCp(frame, result)
                if (!frame.isRecycled) frame.recycle()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Throwable) {
        }
        return engine.completeCp(result)
    }

    private fun finishCaptureWithoutResult(generation: Int) {
        mainHandler.post {
            if (destroyed || generation != captureGeneration) return@post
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

    /** [forceNew]면 이전 수정 기록과 합치지 않고 스캔한 값 그대로 새 개체로 저장한다. */
    private fun showResult(scanned: IvAnalyzer.Analysis, forceNew: Boolean = false) {
        val analysis = withDetailSize(scanned)
        closePicker()
        closeShowcaseInput()
        closeCpInput()
        curScan = analysis
        curSaved = null
        curForceNew = forceNew
        curIvVerified = analysis.barsConfident
        curFormUncertain = analysis.formUncertain
        curNameEstimated = analysis.nameEstimated
        curHeightEstimated = analysis.heightEstimated
        curCpComputed = analysis.cpComputed
        curMaxHp = analysis.maxHp
        DiagnosticExporter.last = analysis.measurements?.let { m ->
            DiagnosticExporter.Snapshot(
                measurements = m,
                speciesId = analysis.meta?.speciesId,
                cp = analysis.cp,
                maxHp = analysis.maxHp,
                isShadow = analysis.isShadow,
                isDynamax = analysis.isDynamax,
                isGigantamax = analysis.isGigantamax,
                formUncertain = analysis.formUncertain,
                splitPane = analysis.detectedPaneRect != null
            )
        }
        curMeta = analysis.meta
        curCp = analysis.cp
        curAtk = analysis.atk.coerceIn(0, 15)
        curDef = analysis.def.coerceIn(0, 15)
        curSta = analysis.sta.coerceIn(0, 15)
        curOcrOk = analysis.ocrOk
        curIsShiny = analysis.isShiny
        curShinyAuto = analysis.isShiny
        curShinyFromColor = analysis.shinyFromColor
        curHasBackground = analysis.hasBackground
        curBackgroundAuto = analysis.hasBackground
        curShadowAuto = analysis.isShadow
        curIsPurified = analysis.isPurified
        curIsDynamax = analysis.isDynamax
        curIsGigantamax = analysis.isGigantamax
        curIsLucky = analysis.isLucky
        curLuckyAuto = analysis.isLucky
        curLuckyFromVisual = analysis.luckyFromVisual
        curCatchYear = analysis.catchYear
        curIsOldCatch = analysis.isOldCatch
        curIsCostume = analysis.isCostume
        curIsMegaEvolved = analysis.isMegaEvolved
        curManuallyEdited = false
        curRestoredManualEdit = false
        curUsedSplitMode = analysis.detectedPaneRect != null
        if (analysis.detectedPaneRect != null) lastAutoPaneRect = analysis.detectedPaneRect
        curHeightM = analysis.heightM
        curWeightKg = analysis.weightKg
        curSizeTag = analysis.sizeTag
        curMiniMode = EvaluatorSettings.current().miniCardMode
        curMergedIntoExisting = false

        val binding = ensureCard() ?: return
        binding.root.visibility = View.VISIBLE
        applyMiniModeUi()

        val eval = updateCardUi() ?: return
        // 막대 값을 믿을 수 없으면 저장하지 않는다. 사용자가 확인하거나 고친 뒤에만 보관함에 들어간다.
        if (!curIvVerified) {
            updateSavedCompareUi()
            return
        }
        val entry = buildCurrentEntry(nextHistoryId(), System.currentTimeMillis(), eval)
        val (saved, merged) = if (forceNew) {
            // 사용자가 직접 나눈 기록이므로 다음 스캔에서 자동 인식 값으로 덮어쓰지 않게 한다.
            curManuallyEdited = true
            HistoryRepository.add(entry.copy(manuallyEdited = true)) to false
        } else {
            HistoryRepository.addOrMerge(entry)
        }
        rememberSaved(saved)
        curMergedIntoExisting = merged
        // 이전에 사용자가 직접 수정 저장해 둔 개체라면 자동 인식 결과 대신 수정 상태를 복원한다.
        if (merged && saved.manuallyEdited) {
            applySavedRecord(saved)
        } else if (merged) {
            curFormUncertain = saved.formUncertain
            curNameEstimated = saved.nameEstimated
            updateCardUi()
        }
        updateSavedCompareUi()
    }

    /**
     * 같은 포켓몬의 상세 화면(조사를 누르기 전)을 먼저 스캔했다면 그때 읽은 키·몸무게로 빈 곳을 채운다.
     * CP와 최대 HP가 모두 같을 때만 같은 개체로 본다.
     */
    private fun withDetailSize(scan: IvAnalyzer.Analysis): IvAnalyzer.Analysis {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!scan.barsDetected) {
            if (scan.cp != null && scan.maxHp != null && (scan.heightM != null || scan.weightKg != null)) {
                lastDetail = scan
                lastDetailAt = now
            }
            return scan
        }
        val detail = lastDetail ?: return scan
        if (now - lastDetailAt > 5 * 60_000L || detail.cp != scan.cp || detail.maxHp != scan.maxHp) return scan
        val detailHeight = detail.heightM?.takeIf { !detail.heightEstimated }
        val useDetail = detailHeight != null && (scan.heightM == null || scan.heightEstimated)
        return scan.copy(
            heightM = if (useDetail) detailHeight else scan.heightM,
            heightEstimated = if (useDetail) false else scan.heightEstimated,
            weightKg = scan.weightKg ?: detail.weightKg,
            sizeTag = scan.sizeTag ?: detail.sizeTag
        )
    }

    /** 보관함에 저장된 값으로 카드를 되돌린다. */
    private fun applySavedRecord(saved: HistoryEntry) {
        curManuallyEdited = saved.manuallyEdited
        curRestoredManualEdit = true
        curCp = saved.cp
        curCpComputed = false
        curAtk = saved.atk
        curDef = saved.def
        curSta = saved.sta
        curIvVerified = saved.ivVerified ?: (saved.ivTotal != 0)
        curFormUncertain = saved.formUncertain
        curNameEstimated = saved.nameEstimated
        saved.speciesId?.let { sid ->
            PokemonDatabase.all.firstOrNull { it.speciesId == sid }?.let { curMeta = it }
        }
        curIsShiny = saved.isShiny
        curShinyAuto = false
        curShinyFromColor = false
        curHasBackground = saved.hasBackground
        curBackgroundAuto = false
        curIsPurified = saved.isPurified
        curIsDynamax = saved.isDynamax
        curIsGigantamax = saved.isGigantamax
        curIsLucky = saved.isLucky
        curLuckyAuto = false
        curLuckyFromVisual = false
        curCatchYear = saved.catchYear
        curIsOldCatch = saved.isOldCatch
        curIsCostume = saved.isCostume
        curIsMegaEvolved = saved.isMegaEvolved
        updateCardUi()
    }

    /** 막대를 확실히 읽지 못했을 때 사용자가 같은 개체의 저장된 값을 골랐다. */
    private fun loadSavedRecord(saved: HistoryEntry) {
        if (saved !in HistoryRepository.all()) {
            toast(getString(R.string.toast_card_outdated))
            closeCard()
            return
        }
        rememberSaved(saved)
        curMergedIntoExisting = true
        applySavedRecord(saved)
        updateSavedCompareUi()
    }

    private fun updateSavedCompareUi() {
        val binding = cardBinding ?: return
        val id = curSaved?.id
        if (id == null) {
            binding.tvSavedCompare.visibility = View.GONE
            return
        }
        val summary = PokemonComparator.summarizeForEntry(
            entries = HistoryRepository.all(),
            entryId = id,
            wasMerged = curMergedIntoExisting,
            config = EvaluatorSettings.current()
        )
        if (summary != null && (summary.wasMerged || summary.groupSize >= 2)) {
            binding.tvSavedCompare.text = PokemonComparator.formatCardBanner(summary)
            binding.tvSavedCompare.visibility = View.VISIBLE
            val curDetail = binding.tvMiniDetail.text?.toString().orEmpty()
            val tag = "📦 ${summary.groupSize}마리 중 ${summary.role.badge}"
            if (!curDetail.contains("📦")) {
                binding.tvMiniDetail.text = if (curDetail.isBlank()) tag else "$curDetail\n$tag"
            }
        } else {
            binding.tvSavedCompare.visibility = View.GONE
        }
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
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
    }

    private fun rememberSaved(saved: HistoryEntry) {
        curSaved = saved
        DiagnosticExporter.last = DiagnosticExporter.last?.copy(historyId = saved.id)
    }

    /** 사용자가 카드의 개체값을 확인하고 저장을 눌렀을 때. */
    private fun confirmAndSave() {
        curIvVerified = true
        curManuallyEdited = true
        val eval = updateCardUi() ?: return
        if (curSaved == null) {
            val entry = buildCurrentEntry(nextHistoryId(), System.currentTimeMillis(), eval)
            val (saved, merged) = if (curForceNew) {
                HistoryRepository.add(entry) to false
            } else {
                HistoryRepository.addOrMerge(entry)
            }
            rememberSaved(saved)
            curMergedIntoExisting = merged
            curFormUncertain = saved.formUncertain
            curNameEstimated = saved.nameEstimated
            updateCardUi()
            updateSavedCompareUi()
        } else if (!updateCurrentHistory(eval)) {
            return
        }
        toast(getString(R.string.toast_iv_confirmed))
    }

    /** 현재 열린 카드의 마지막 수정 상태를 보관함에 즉시 확정 저장한다. */
    private fun flushCurrentHistory() {
        val eval = curLastEval ?: return
        val saved = curSaved
        if (saved != null) {
            val entry = buildCurrentEntry(saved.id, saved.timestamp, eval)
            // 보관함에서 먼저 수정·삭제한 기록이면 그쪽이 최신이므로 카드 내용은 버린다.
            if (HistoryRepository.updateIfUnchanged(saved, entry)) curSaved = entry
        } else if (curScan != null && curManuallyEdited) {
            // 고치기만 하고 확정하지 않은 값은 '확인 필요'로 남겨 수정 내용을 잃지 않게 한다.
            // 확인된 기록과 값이 우연히 같아도 섞이지 않도록 합치지 않고 따로 넣는다.
            rememberSaved(
                HistoryRepository.add(buildCurrentEntry(nextHistoryId(), System.currentTimeMillis(), eval))
            )
        }
    }

    /** 저장된 카드면 기록을 갱신한다. 보관함에서 먼저 바뀐 기록이라 카드를 닫았으면 false. */
    private fun updateCurrentHistory(eval: Evaluation?): Boolean {
        val saved = curSaved ?: return true
        if (eval == null) return true
        val entry = buildCurrentEntry(saved.id, saved.timestamp, eval)
        if (!HistoryRepository.updateIfUnchanged(saved, entry)) {
            // 보관함에서 수정·삭제된 기록을 옛 카드가 되살리거나 덮어쓰지 않게 카드를 닫는다.
            curSaved = null
            curScan = null
            closeCard()
            toast(getString(R.string.toast_card_outdated))
            return false
        }
        curSaved = entry
        updateSavedCompareUi()
        return true
    }

    private fun buildCurrentEntry(id: Long, timestamp: Long, eval: Evaluation): HistoryEntry {
        val showcase = showcaseBreakdown()
        val scan = curScan
        val previous = curSaved
        // 키·몸무게를 다시 읽지 못했어도 종과 IV가 그대로면 저장된 쇼케이스 점수는 유효하다.
        val savedShowcase = previous?.takeIf {
            it.speciesId == curMeta?.speciesId && it.atk == curAtk && it.def == curDef && it.sta == curSta
        }?.showcaseScore
        val entry = HistoryRepository.buildEntry(
            id = id,
            timestamp = timestamp,
            meta = curMeta,
            cp = curCp,
            eval = eval,
            isShiny = curIsShiny,
            hasBackground = curHasBackground,
            formLabel = curMeta?.formLabel,
            showcaseScore = if (showcase?.complete == true) showcase.roundedTotal else savedShowcase,
            isPurified = curIsPurified,
            isDynamax = curIsDynamax,
            isGigantamax = curIsGigantamax,
            isLucky = curIsLucky,
            catchYear = curCatchYear,
            isOldCatch = curIsOldCatch,
            isCostume = curIsCostume,
            isMegaEvolved = curIsMegaEvolved,
            manuallyEdited = curManuallyEdited
        ).copy(ivVerified = curIvVerified, formUncertain = curFormUncertain, nameEstimated = curNameEstimated && curMeta != null)
        return when {
            previous?.rawCp != null -> entry.copy(
                rawSpeciesId = previous.rawSpeciesId,
                rawCp = previous.rawCp,
                rawAtk = previous.rawAtk,
                rawDef = previous.rawDef,
                rawSta = previous.rawSta
            )
            // 믿을 수 없는 막대 값은 지문에서 뺀다. IV가 빠진 지문은 자동 복원이 아니라 불러오기 제안에만 쓰인다.
            scan != null -> entry.copy(
                rawSpeciesId = scan.meta?.speciesId,
                rawCp = scan.cp,
                rawAtk = scan.atk.takeIf { scan.barsConfident },
                rawDef = scan.def.takeIf { scan.barsConfident },
                rawSta = scan.sta.takeIf { scan.barsConfident }
            )
            else -> entry
        }
    }

    private fun formatPct(value: Double): String = String.format(Locale.US, "%.1f%%", value)

    private fun formatLevel(value: Double): String =
        if (Math.abs(value - Math.round(value)) < 0.01) Math.round(value).toString()
        else String.format(Locale.US, "%.1f", value)

    private fun leagueLine(prefix: String, stat: LeagueStat?): String {
        if (stat == null) return "$prefix · --"
        val r = stat.ivRank
        val ivPart = if (r != null) {
            val trap = if (r.isCpCapTrap) " ⚠️함정" else ""
            "#${r.rank} (${formatPct(r.percentOfBest)}) Lv${formatLevel(r.level)} CP${r.cp}$trap"
        } else {
            "#--"
        }
        val metaPart = stat.metaRank?.let { "메타#${it.rank}(${it.tier})" } ?: "메타 없음"
        return "$prefix · $ivPart · $metaPart"
    }

    private fun verdictColorFor(eval: Evaluation): Int = when {
        eval.type == RecommendationType.PERFECT || eval.isTopPriorityRaid -> 0xFFFFD54F.toInt()
        eval.type == RecommendationType.PVP -> 0xFF81D4FA.toInt()
        eval.type == RecommendationType.RAID_MASTER -> 0xFFA5D6A7.toInt()
        eval.type == RecommendationType.SHINY_BACKGROUND -> 0xFFCE93D8.toInt()
        else -> 0xFFFFAB91.toInt()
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
            hasBackground = curHasBackground,
            isPurified = curIsPurified,
            isDynamax = curIsDynamax,
            isGigantamax = curIsGigantamax,
            isLucky = curIsLucky,
            catchYear = curCatchYear,
            isOldCatch = curIsOldCatch,
            isCostume = curIsCostume,
            isMegaEvolved = curIsMegaEvolved
        )
        curLastEval = eval

        binding.tvSplitBadge.visibility = if (curUsedSplitMode) View.VISIBLE else View.GONE

        binding.tvName.text = curMeta?.displayName?.let {
            if (curNameEstimated) getString(R.string.card_name_estimated, it) else it
        } ?: getString(R.string.card_name_unknown)
        binding.tvCp.text = curCp?.let {
            if (curCpComputed) getString(R.string.card_cp_computed, it) else "CP $it"
        } ?: getString(R.string.card_cp_unknown)
        binding.tvIv.text = "${eval.ivTotal}/45 · ${eval.ivPercentText}"

        // 미확정 값으로 계산한 '박사행' 같은 판정은 오해를 부르므로 보여 주지 않는다.
        val vColor = if (curIvVerified) verdictColorFor(eval) else 0xFFFFB74D.toInt()
        val headline = if (curIvVerified) eval.headline else getString(R.string.card_iv_unverified)
        binding.tvVerdict.text = headline
        binding.tvVerdict.setTextColor(vColor)
        binding.tvReason.text = if (curIvVerified) eval.reason else getString(R.string.card_iv_unverified_reason)

        // 미니 모드 업데이트
        binding.tvMiniVerdict.text = headline
        binding.tvMiniVerdict.setTextColor(vColor)
        val firstAlert = eval.alertLines.firstOrNull()?.lineSequence()?.firstOrNull()
        val miniMeta = buildString {
            append("${curAtk}/${curDef}/${curSta}")
            eval.great?.ivRank?.let { append(" · 슈#${it.rank}") }
            eval.ultra?.ivRank?.let { append(" · 하#${it.rank}") }
            if (isCpInconsistent()) append("\n").append(getString(R.string.card_cp_mismatch))
            else if (!firstAlert.isNullOrBlank()) append("\n").append(firstAlert)
        }
        binding.tvMiniDetail.text = miniMeta

        refreshFlagChips()
        refreshFormChips()
        refreshActionChips()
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

        // 경고/안내 박스 (정화 금지, CP 함정, 레거시/진화 보류)
        val alerts = eval.alertLines
        if (alerts.isNotEmpty()) {
            binding.tvAlerts.text = alerts.joinToString("\n")
            binding.tvAlerts.visibility = View.VISIBLE
        } else {
            binding.tvAlerts.visibility = View.GONE
        }

        // 리그 정보 + 육성 비용 + 진화 후보
        if (eval.great != null || eval.ultra != null || eval.master != null) {
            binding.leagueBox.visibility = View.VISIBLE
            binding.tvGreat.text = leagueLine("슈퍼", eval.great)
            binding.tvUltra.text = leagueLine("하이퍼", eval.ultra)
            binding.tvMaster.text = eval.master?.let { m ->
                val metaPart = m.metaRank?.let { "메타#${it.rank}(${it.tier})" } ?: "메타 없음"
                "마스터/레이드 · $metaPart · 레이드 ${m.meta.raidTier}티어"
            } ?: "마스터/레이드 · --"

            val costLine = buildPowerUpCostLine(eval)
            if (costLine != null) {
                binding.tvPowerUpCost.text = costLine
                binding.tvPowerUpCost.visibility = View.VISIBLE
            } else {
                binding.tvPowerUpCost.visibility = View.GONE
            }

            val scannedId = curMeta?.speciesId
            val others = eval.candidates.filter { it.meta.speciesId != scannedId && !it.meta.shadow }
            if (others.isNotEmpty()) {
                val shown = others.take(4)
                val parts = shown.map { c ->
                    val bits = ArrayList<String>(3)
                    c.great.ivRank?.let { bits.add("슈#${it.rank}") }
                    c.ultra.ivRank?.let { bits.add("하#${it.rank}") }
                    c.master.metaRank?.let { bits.add("마#${it.rank}(${it.tier})") }
                    "${c.meta.ko}: ${bits.joinToString(" ").ifEmpty { "-" }}"
                }.joinToString(" | ")
                val more = if (others.size > shown.size) " 외 ${others.size - shown.size}" else ""
                binding.tvEvolutions.text = "진화: $parts$more"
                binding.tvEvolutions.visibility = View.VISIBLE
            } else {
                binding.tvEvolutions.visibility = View.GONE
            }
        } else {
            binding.leagueBox.visibility = View.GONE
            binding.tvPowerUpCost.visibility = View.GONE
            binding.tvEvolutions.visibility = View.GONE
        }

        updateCardNoteOnly()
        return eval
    }

    private fun buildPowerUpCostLine(eval: Evaluation): String? {
        val meta = curMeta ?: return null
        val curLv = PowerUpCalculator.estimateLevel(meta, curAtk, curDef, curSta, curCp) ?: return null
        val isShadow = meta.shadow && !curIsPurified
        val parts = ArrayList<String>(2)
        if (eval.type == RecommendationType.PVP) {
            val gLv = eval.great?.ivRank?.level
            val uLv = eval.ultra?.ivRank?.level
            if (gLv != null && gLv > curLv) {
                val c = PowerUpCalculator.costBetween(curLv, gLv, isShadow, curIsPurified, curIsLucky)
                parts.add("슈퍼(Lv${formatLevel(gLv)}): ${PowerUpCalculator.formatCostCompact(c)}")
            }
            if (uLv != null && uLv > curLv && parts.isEmpty()) {
                val c = PowerUpCalculator.costBetween(curLv, uLv, isShadow, curIsPurified, curIsLucky)
                parts.add("하이퍼(Lv${formatLevel(uLv)}): ${PowerUpCalculator.formatCostCompact(c)}")
            }
        }
        if (parts.isEmpty() && curLv < 40.0) {
            val c40 = PowerUpCalculator.costBetween(curLv, 40.0, isShadow, curIsPurified, curIsLucky)
            parts.add("Lv40까지: ${PowerUpCalculator.formatCostCompact(c40)}")
        } else if (parts.isEmpty() && curLv < 50.0) {
            val c50 = PowerUpCalculator.costBetween(curLv, 50.0, isShadow, curIsPurified, curIsLucky)
            parts.add("Lv50까지: ${PowerUpCalculator.formatCostCompact(c50)}")
        }
        return if (parts.isEmpty()) null else "⚡ Lv${formatLevel(curLv)} · ${parts.joinToString(" | ")}"
    }

    /** 불필요한 반복 문구를 제거하고, 꼭 알려야 하는 상태(오류·색상추정·중복병합)만 표시한다. */
    private fun updateCardNoteOnly() {
        val binding = cardBinding ?: return
        val notes = ArrayList<String>(3)
        if (!curOcrOk && curMeta == null && curCp == null) {
            notes.add(getString(R.string.card_ocr_failed))
        }
        if (!curIvVerified) {
            notes.add(getString(R.string.card_bars_low_confidence))
        } else if (isCpInconsistent()) {
            notes.add(getString(R.string.card_cp_mismatch))
        }
        if (curCpComputed && curCp != null) {
            notes.add(getString(R.string.card_cp_computed_note))
        } else if (curCp == null && curScan?.cpOptions?.isNotEmpty() == true) {
            notes.add(getString(R.string.card_cp_options_note))
        }
        if (curNameEstimated && curMeta != null) {
            notes.add(getString(R.string.card_name_estimated_note))
        }
        if (curFormUncertain) {
            notes.add(getString(R.string.card_form_uncertain))
        }
        if (curIsShiny && curShinyAuto && curShinyFromColor) {
            notes.add(getString(R.string.card_shiny_color))
        }
        if (curIsLucky && curLuckyAuto && curLuckyFromVisual) {
            notes.add(getString(R.string.card_lucky_visual))
        }
        if (curRestoredManualEdit) {
            notes.add(getString(R.string.card_restored_manual_edit))
        } else if (curMergedIntoExisting) {
            notes.add(getString(R.string.card_merged_duplicate))
        }
        if (notes.isEmpty()) {
            binding.tvNote.visibility = View.GONE
        } else {
            binding.tvNote.text = notes.joinToString("\n")
            binding.tvNote.visibility = View.VISIBLE
        }
    }

    // ------------------------------------------------------------ 칩 · 쇼케이스

    private fun styleChip(view: android.widget.TextView, label: String, selected: Boolean) {
        view.text = label
        view.background = ContextCompat.getDrawable(
            this,
            if (selected) R.drawable.bg_chip_on else R.drawable.bg_chip_off
        )
        view.setTextColor(if (selected) 0xFF3A2A00.toInt() else 0xFFE8E8EE.toInt())
    }

    private fun refreshFlagChips() {
        val binding = cardBinding ?: return
        styleChip(binding.chipShiny, getString(if (curIsShiny) R.string.chip_shiny_on else R.string.chip_shiny_off), curIsShiny)
        styleChip(binding.chipLucky, getString(if (curIsLucky) R.string.chip_lucky_on else R.string.chip_lucky_off), curIsLucky)
        val oldLabel = if (curIsOldCatch) {
            curCatchYear?.let { "📅 ${it}년 ✓" } ?: getString(R.string.chip_old_catch_on)
        } else {
            "📅 ~${EvaluatorSettings.current().oldCatchMaxYear}"
        }
        styleChip(binding.chipOldCatch, oldLabel, curIsOldCatch)
        styleChip(binding.chipBackground, getString(if (curHasBackground) R.string.chip_background_on else R.string.chip_background_off), curHasBackground)
        styleChip(binding.chipDynamax, getString(if (curIsDynamax) R.string.chip_dynamax_on else R.string.chip_dynamax_off), curIsDynamax)
        styleChip(binding.chipGigantamax, getString(if (curIsGigantamax) R.string.chip_gigantamax_on else R.string.chip_gigantamax_off), curIsGigantamax)
        styleChip(binding.chipPurified, getString(if (curIsPurified) R.string.chip_purified_on else R.string.chip_purified_off), curIsPurified)
        styleChip(binding.chipMega, getString(if (curIsMegaEvolved) R.string.chip_mega_on else R.string.chip_mega_off), curIsMegaEvolved)
        styleChip(binding.chipCostume, getString(if (curIsCostume) R.string.chip_costume_on else R.string.chip_costume_off), curIsCostume)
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
        chip.setPadding(dp(8), dp(4), dp(8), dp(4))
        chip.setOnClickListener { onClick() }
        val lp = android.widget.LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.marginStart = dp(5)
        chip.layoutParams = lp
        return chip
    }

    /** 종·CP·IV(·최대 HP) 중 하나 이상이 잘못 읽혔는지. 값을 고치지는 않고 알려 주기만 한다. */
    private fun isCpInconsistent(): Boolean = curIvVerified &&
        CpReader.check(curMeta, curAtk, curDef, curSta, curCp, curMaxHp) == CpReader.Consistency.MISMATCH

    /** 사용자의 결정이 필요할 때만 나타나는 버튼 줄(미니 모드에서도 보인다). */
    private fun refreshActionChips() {
        val binding = cardBinding ?: return
        val row = binding.actionChips
        row.removeAllViews()
        if (!curIvVerified) {
            row.addView(makeChip(getString(R.string.action_save_iv), true) { confirmAndSave() })
            val scan = curScan
            if (curSaved == null && scan != null && !curForceNew) {
                HistoryRepository.findSavedMatch(scan.meta?.speciesId, scan.cp)?.let { saved ->
                    val label = getString(
                        R.string.action_load_saved, saved.cp?.toString() ?: "-", saved.atk, saved.def, saved.sta
                    )
                    row.addView(makeChip(label, false) { loadSavedRecord(saved) })
                }
            }
        }
        val meta = curMeta
        if (curNameEstimated && meta != null) {
            row.addView(makeChip(getString(R.string.action_name_ok, meta.displayName), true) { onSpeciesPicked(meta) })
            curScan?.nameAlternatives.orEmpty().filter { it.speciesId != meta.speciesId }.take(2).forEach { alt ->
                row.addView(makeChip(alt.displayName, false) { onSpeciesPicked(alt) })
            }
        }
        if (curCp == null || isCpInconsistent()) {
            curScan?.cpOptions.orEmpty().filter { it != curCp }.forEach { cp ->
                row.addView(makeChip("CP $cp", false) { applyCp(cp) })
            }
        }
        if (curFormUncertain && meta != null) {
            PokemonDatabase.shadowFormOf(meta)?.let { shadow ->
                row.addView(makeChip(getString(R.string.action_form_shadow), false) { resolveForm(shadow, dynamax = false) })
            }
            row.addView(makeChip(getString(R.string.action_form_dynamax), false) {
                resolveForm(PokemonDatabase.nonShadowFormOf(meta) ?: meta, dynamax = true)
            })
            row.addView(makeChip(getString(R.string.action_form_normal), false) { resolveForm(meta, dynamax = false) })
        }
        if (curRestoredManualEdit) {
            row.addView(makeChip(getString(R.string.action_save_as_new), false) {
                curScan?.let { showResult(it, forceNew = true) }
            })
        }
        binding.actionRow.visibility = if (row.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun resolveForm(meta: PokemonMeta, dynamax: Boolean) {
        curFormUncertain = false
        curMeta = meta
        curIsDynamax = dynamax
        curIsGigantamax = false
        if (meta.shadow || dynamax) {
            curIsMegaEvolved = false
            if (meta.shadow) curIsPurified = false
        }
        curManuallyEdited = true
        val eval = updateCardUi()
        updateCurrentHistory(eval)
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
            PokemonDatabase.formOptions(meta, includeMega = true)
        } catch (_: Throwable) {
            listOf(meta)
        }
        if (options.size <= 1) {
            container.visibility = View.GONE
            return
        }
        container.visibility = View.VISIBLE
        for (option in options) {
            val label = PokemonDatabase.formChipLabelOf(option)
            val chip = makeChip(label, option.speciesId == meta.speciesId) {
                if (option.speciesId != curMeta?.speciesId) {
                    curMeta = option
                    curFormUncertain = false
                    if (option.shadow) {
                        curIsPurified = false
                        curIsDynamax = false
                        curIsGigantamax = false
                        curIsMegaEvolved = false
                    } else if (option.isMegaOrPrimal) {
                        curIsMegaEvolved = true
                        curIsPurified = false
                        curIsDynamax = false
                        curIsGigantamax = false
                    }
                    curManuallyEdited = true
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
        b.heightM?.let { detail.add("${formatDecimal(it)}m" + if (curHeightEstimated) getString(R.string.showcase_estimated) else "") }
        if (curScan?.barsDetected == true && !b.complete) {
            return header + (if (detail.isEmpty()) "" else " (${detail.joinToString(" · ")})") +
                "\n" + getString(R.string.showcase_hidden_hint)
        }
        b.weightKg?.let { detail.add("${formatDecimal(it)}kg") }
        b.sizeTag?.let { detail.add(it) }
        return if (detail.isEmpty()) header else "$header (${detail.joinToString(" · ")}) · 탭 수정"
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
        flushCurrentHistory()
        isRunning = false
        pendingCapture.set(false)
        captureTimeout?.let { mainHandler.removeCallbacks(it) }
        captureTimeout = null
        closePicker()
        closeShowcaseInput()
        closeCpInput()
        closeRegionSelector()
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
        autoWatchRunnable?.let { r -> captureHandler?.removeCallbacks(r) }
        autoWatchRunnable = null
        bannerBinding?.let {
            try {
                windowManager.removeView(it.root)
            } catch (_: Throwable) {
            }
        }
        bannerBinding = null
        bannerParams = null
        shownBannerKey = null
        dismissedBannerEntryId = null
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
        const val ACTION_RESET_POSITIONS = "com.pogoivoverlay.action.RESET_POSITIONS"
        const val ACTION_SYNC_SETTINGS = "com.pogoivoverlay.action.SYNC_SETTINGS"
        const val ACTION_OPEN_REGION_SELECTOR = "com.pogoivoverlay.action.OPEN_REGION_SELECTOR"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val UI_PREFS_NAME = "overlay_ui_prefs"
        private const val KEY_FAB_X = "fab_x"
        private const val KEY_FAB_Y = "fab_y"
        private const val KEY_CARD_X = "card_x"
        private const val KEY_CARD_Y = "card_y"
        private const val KEY_BANNER_X = "banner_x"
        private const val KEY_BANNER_Y = "banner_y"
        private const val KEY_SCAN_REGION = "scan_region"
        private const val AUTO_WATCH_INTERVAL_MS = 1200L
        /** CP가 가려졌을 때 새 장면을 다시 읽어 보는 시간. */
        private const val CP_RETRY_MS = 3000L

        private const val CHANNEL_ID = "pogo_iv_overlay_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning: Boolean = false
            private set
    }
}
