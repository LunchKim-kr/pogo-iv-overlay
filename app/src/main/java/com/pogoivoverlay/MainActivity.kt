package com.pogoivoverlay

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.pogoivoverlay.databinding.ActivityMainBinding
import com.pogoivoverlay.databinding.ItemHistoryBinding
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val selectedIds = HashSet<Long>()
    private var currentEntries: List<HistoryEntry> = emptyList()
    private var sortMode = 0
    private lateinit var historyAdapter: HistoryAdapter
    private var pendingInstallFile: File? = null

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            startOverlayService(result.resultCode, data)
        } else {
            Toast.makeText(this, R.string.toast_capture_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Notification permission is optional; the foreground service still works without it.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Full Pokédex + PvPoke rankings and saved history must be ready before any analysis.
        PokemonDatabase.ensureLoaded(this)
        HistoryRepository.init(this)

        setupTabs()
        setupOverlayPanel()
        setupThresholdSection()
        setupHistoryPanel()
        refreshUi()
        refreshRankingStatus()
        setupUpdateSection()
        // Daily automatic ranking check (only runs when >= 24h since the last attempt/update).
        RankingUpdater.updateIfDue(this, force = false) { outcome ->
            if (!isDestroyed) {
                refreshRankingStatus(outcome.message)
                refreshHistoryList()
            }
        }
        handleIntentTab(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentTab(intent)
    }

    private fun handleIntentTab(intent: Intent?) {
        val tab = intent?.getStringExtra(EXTRA_OPEN_TAB) ?: return
        if (tab == TAB_HISTORY) {
            binding.tabLayout.getTabAt(1)?.select()
        } else if (tab == TAB_OVERLAY) {
            binding.tabLayout.getTabAt(0)?.select()
        }
    }

    private fun setupTabs() {
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.tab_overlay))
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.tab_history))
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                val index = tab?.position ?: 0
                binding.panelOverlay.visibility = if (index == 0) View.VISIBLE else View.GONE
                binding.panelHistory.visibility = if (index == 1) View.VISIBLE else View.GONE
                if (index == 1) refreshHistoryList()
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })
    }

    private fun setupOverlayPanel() {
        binding.btnOverlayPermission.setOnClickListener {
            openOverlaySettings()
        }

        binding.btnStartOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, R.string.toast_need_overlay_permission, Toast.LENGTH_SHORT).show()
                openOverlaySettings()
                return@setOnClickListener
            }
            requestNotificationPermissionIfNeeded()
            if (OverlayService.isRunning) {
                Toast.makeText(this, R.string.toast_service_started, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            try {
                // Ask the user for screen-capture consent, then pass resultCode/data to the service.
                screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
            } catch (t: Throwable) {
                Toast.makeText(this, R.string.toast_capture_denied, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnStopOverlay.setOnClickListener {
            if (OverlayService.isRunning) {
                stopService(Intent(this, OverlayService::class.java))
                Toast.makeText(this, R.string.toast_service_stopped, Toast.LENGTH_SHORT).show()
            }
            binding.root.postDelayed({ if (!isDestroyed) refreshUi() }, 300L)
        }

        binding.btnUpdateRankings.setOnClickListener {
            if (RankingUpdater.isUpdating()) return@setOnClickListener
            binding.btnUpdateRankings.isEnabled = false
            binding.btnUpdateRankings.text = getString(R.string.btn_updating_ranking)
            refreshRankingStatus("업데이트 중…")
            RankingUpdater.updateIfDue(this, force = true) { outcome ->
                if (isDestroyed) return@updateIfDue
                binding.btnUpdateRankings.isEnabled = true
                binding.btnUpdateRankings.text = getString(R.string.btn_update_ranking)
                refreshRankingStatus(outcome.message)
                Toast.makeText(
                    this,
                    if (outcome.success) getString(R.string.toast_ranking_updated) else getString(R.string.toast_ranking_failed),
                    Toast.LENGTH_SHORT
                ).show()
                refreshHistoryList()
            }
        }
    }

    // ------------------------------------------------------------ 추천 기준선 설정

    /** 기준선 UI를 만들고 저장하는 동안 나오는 콜백을 잠시 막는 플래그. */
    private var suppressThresholdEvents = false

    private fun setupThresholdSection() {
        val cfg = EvaluatorSettings.load(this)
        suppressThresholdEvents = true

        binding.sbMinIv.max = EvaluatorSettings.MAX_HIGH_IV - EvaluatorSettings.MIN_HIGH_IV
        binding.sbMinIv.progress = EvaluatorSettings.clampPercent(cfg.minHighIvPercent) - EvaluatorSettings.MIN_HIGH_IV

        val rankLabels = EvaluatorSettings.PVP_RANK_OPTIONS.map { "#$it" }
        binding.spPvpRank.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            rankLabels
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.spPvpRank.setSelection(EvaluatorSettings.PVP_RANK_OPTIONS.indexOf(cfg.maxPvpRank).coerceAtLeast(0))

        val tierLabels = EvaluatorSettings.TIER_OPTIONS.map { tierLabelForUi(it) }
        val tierAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, tierLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spPvpTier.adapter = tierAdapter
        binding.spPvpTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(cfg.minPvpMetaTier).coerceAtLeast(0))
        binding.spRaidTier.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, tierLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spRaidTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(cfg.minRaidTier).coerceAtLeast(0))
        binding.swProtectRare.isChecked = cfg.protectShinyAndBackground
        suppressThresholdEvents = false

        refreshThresholdLabels()
        refreshThresholdSummary()

        binding.sbMinIv.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                refreshThresholdLabels()
            }

            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {
                if (suppressThresholdEvents) return
                saveThresholds()
            }
        })

        val onItemSelected = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressThresholdEvents) return
                saveThresholds()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        binding.spPvpRank.onItemSelectedListener = onItemSelected
        binding.spPvpTier.onItemSelectedListener = onItemSelected
        binding.spRaidTier.onItemSelectedListener = onItemSelected

        binding.swProtectRare.setOnCheckedChangeListener { _, _ ->
            if (suppressThresholdEvents) return@setOnCheckedChangeListener
            saveThresholds()
        }

        binding.btnResetThresholds.setOnClickListener {
            val defaults = EvaluatorSettings.reset(this)
            suppressThresholdEvents = true
            binding.sbMinIv.progress =
                EvaluatorSettings.clampPercent(defaults.minHighIvPercent) - EvaluatorSettings.MIN_HIGH_IV
            binding.spPvpRank.setSelection(EvaluatorSettings.PVP_RANK_OPTIONS.indexOf(defaults.maxPvpRank).coerceAtLeast(0))
            binding.spPvpTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(defaults.minPvpMetaTier).coerceAtLeast(0))
            binding.spRaidTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(defaults.minRaidTier).coerceAtLeast(0))
            binding.swProtectRare.isChecked = defaults.protectShinyAndBackground
            suppressThresholdEvents = false
            refreshThresholdLabels()
            refreshThresholdSummary()
            Toast.makeText(this, R.string.toast_thresholds_reset, Toast.LENGTH_SHORT).show()
        }
    }

    private fun tierLabelForUi(tier: String): String =
        if (tier == EvaluatorSettings.TIER_ALL) getString(R.string.tier_all_label) else "${tier}티어"

    private fun selectedTier(spinner: android.widget.Spinner, fallback: String): String {
        val idx = spinner.selectedItemPosition
        if (idx < 0 || idx >= EvaluatorSettings.TIER_OPTIONS.size) return fallback
        return EvaluatorSettings.TIER_OPTIONS[idx]
    }

    private fun configFromUi(): EvaluatorConfig {
        val percent = EvaluatorSettings.MIN_HIGH_IV + binding.sbMinIv.progress
        val rankIdx = binding.spPvpRank.selectedItemPosition
            .coerceIn(0, EvaluatorSettings.PVP_RANK_OPTIONS.size - 1)
        return EvaluatorConfig(
            minHighIvPercent = EvaluatorSettings.clampPercent(percent),
            maxPvpRank = EvaluatorSettings.PVP_RANK_OPTIONS[rankIdx],
            minPvpMetaTier = selectedTier(binding.spPvpTier, EvaluatorConfig.DEFAULT_MIN_PVP_META_TIER),
            minRaidTier = selectedTier(binding.spRaidTier, EvaluatorConfig.DEFAULT_MIN_RAID_TIER),
            protectShinyAndBackground = binding.swProtectRare.isChecked
        )
    }

    private fun saveThresholds() {
        EvaluatorSettings.save(this, configFromUi())
        refreshThresholdLabels()
        refreshThresholdSummary()
        Toast.makeText(this, R.string.toast_thresholds_saved, Toast.LENGTH_SHORT).show()
    }

    private fun refreshThresholdLabels() {
        val percent = EvaluatorSettings.MIN_HIGH_IV + binding.sbMinIv.progress
        binding.tvThresholdIv.text = getString(R.string.threshold_high_iv, percent)
        val rankIdx = binding.spPvpRank.selectedItemPosition
        val rank = EvaluatorSettings.PVP_RANK_OPTIONS.getOrElse(
            rankIdx.coerceIn(0, EvaluatorSettings.PVP_RANK_OPTIONS.size - 1)
        ) { EvaluatorConfig.DEFAULT_MAX_PVP_RANK }
        binding.tvThresholdPvpRankLabel.text = getString(R.string.threshold_pvp_rank, rank)
    }

    private fun refreshThresholdSummary() {
        binding.tvThresholdSummary.text = EvaluatorSettings.describe(EvaluatorSettings.current())
    }

    private fun setupHistoryPanel() {
        historyAdapter = HistoryAdapter()
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = historyAdapter
        binding.rvHistory.setHasFixedSize(false)

        val sortLabels = listOf(
            getString(R.string.history_sort_recent),
            getString(R.string.history_sort_iv),
            getString(R.string.history_sort_great),
            getString(R.string.history_sort_ultra)
        )
        val spinnerAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, sortLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spHistorySort.adapter = spinnerAdapter
        binding.spHistorySort.setSelection(0)
        binding.spHistorySort.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                sortMode = position
                applyHistoryFilterAndSort()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        binding.etHistorySearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                applyHistoryFilterAndSort()
            }
        })

        binding.btnCompare.setOnClickListener {
            if (selectedIds.size < 2) {
                Toast.makeText(this, R.string.compare_no_selection, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            showComparisonDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
        refreshRankingStatus()
        if (binding.tabLayout.selectedTabPosition == 1) {
            refreshHistoryList()
        }
        // Resume a pending APK install once the user has granted the unknown-sources permission.
        val pending = pendingInstallFile
        if (pending != null && packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = null
            if (pending.exists()) launchApkInstaller(pending)
        }
    }

    // ------------------------------------------------------------ app update

    private fun setupUpdateSection() {
        binding.tvAppVersion.text =
            getString(R.string.app_version_current, AppUpdater.installedVersionName(this))
        binding.tvAppUpdateStatus.text = getString(R.string.app_update_status_idle)
        binding.btnCheckUpdate.setOnClickListener { checkForAppUpdateManually() }
        // Automatic startup check, throttled to once per hour by AppUpdater.
        AppUpdater.checkForUpdate(this, force = false) { outcome ->
            if (isDestroyed || outcome.skipped) return@checkForUpdate
            val manifest = outcome.manifest
            if (outcome.success && outcome.updateAvailable && manifest != null) {
                binding.tvAppUpdateStatus.text =
                    getString(R.string.app_update_status_available, manifest.versionName)
                showUpdateDialog(manifest)
            }
        }
    }

    private fun checkForAppUpdateManually() {
        if (AppUpdater.isChecking()) {
            Toast.makeText(this, R.string.toast_update_checking, Toast.LENGTH_SHORT).show()
            return
        }
        binding.btnCheckUpdate.isEnabled = false
        binding.tvAppUpdateStatus.text = getString(R.string.app_update_status_checking)
        AppUpdater.checkForUpdate(this, force = true) { outcome ->
            if (isDestroyed) return@checkForUpdate
            binding.btnCheckUpdate.isEnabled = true
            if (outcome.skipped) {
                binding.tvAppUpdateStatus.text = getString(R.string.app_update_status_idle)
                return@checkForUpdate
            }
            val manifest = outcome.manifest
            if (!outcome.success) {
                binding.tvAppUpdateStatus.text = getString(R.string.app_update_status_failed)
                Toast.makeText(this, R.string.toast_update_check_failed, Toast.LENGTH_SHORT).show()
            } else if (outcome.updateAvailable && manifest != null) {
                binding.tvAppUpdateStatus.text =
                    getString(R.string.app_update_status_available, manifest.versionName)
                showUpdateDialog(manifest)
            } else {
                binding.tvAppUpdateStatus.text = getString(R.string.app_update_status_latest)
                Toast.makeText(this, R.string.toast_update_latest, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showUpdateDialog(manifest: AppUpdater.ManifestInfo) {
        val current = AppUpdater.installedVersionName(this)
        val message = if (manifest.notes.isBlank()) {
            getString(
                R.string.update_dialog_message_no_notes,
                current,
                manifest.versionName,
                manifest.versionCode
            )
        } else {
            getString(
                R.string.update_dialog_message,
                current,
                manifest.versionName,
                manifest.versionCode,
                manifest.notes
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_dialog_title)
            .setMessage(message)
            .setNegativeButton(R.string.update_dialog_later, null)
            .setPositiveButton(R.string.update_dialog_now) { _, _ -> startUpdateDownload(manifest) }
            .show()
    }

    private fun startUpdateDownload(manifest: AppUpdater.ManifestInfo) {
        if (AppUpdater.isDownloading()) {
            Toast.makeText(this, R.string.toast_update_downloading, Toast.LENGTH_SHORT).show()
            return
        }
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = Math.round(v * density)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }
        val tvStatus = TextView(this).apply {
            text = getString(R.string.update_download_progress_unknown)
            textSize = 14f
            setTextColor(0xFF33333D.toInt())
        }
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        container.addView(tvStatus)
        container.addView(progress)
        val dialog: AlertDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.update_download_title)
            .setView(container)
            .setCancelable(false)
            .show()
        AppUpdater.downloadUpdate(
            context = this,
            manifest = manifest,
            onProgress = { percent ->
                if (!isDestroyed) {
                    if (percent < 0) {
                        progress.isIndeterminate = true
                        tvStatus.text = getString(R.string.update_download_progress_unknown)
                    } else {
                        progress.isIndeterminate = false
                        progress.progress = percent
                        tvStatus.text = getString(R.string.update_download_progress, percent)
                    }
                }
            },
            callback = { outcome ->
                try {
                    dialog.dismiss()
                } catch (_: Throwable) {
                }
                if (!isDestroyed) {
                    val file = outcome.file
                    if (outcome.success && file != null && AppUpdater.isAcceptableApk(file)) {
                        installApk(file)
                    } else if (!outcome.success) {
                        Toast.makeText(
                            this,
                            getString(R.string.toast_update_download_failed, outcome.message),
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(
                            this,
                            R.string.toast_update_download_invalid,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        )
    }

    private fun installApk(file: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = file
            Toast.makeText(this, R.string.toast_install_permission_needed, Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (t: Throwable) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
                } catch (_: Throwable) {
                    Toast.makeText(this, R.string.toast_install_settings_failed, Toast.LENGTH_LONG)
                        .show()
                }
            }
            return
        }
        launchApkInstaller(file)
    }

    private fun launchApkInstaller(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("apk", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (t: Throwable) {
            Toast.makeText(
                this,
                getString(R.string.toast_install_open_failed, t.message ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun refreshUi() {
        val overlayGranted = Settings.canDrawOverlays(this)
        binding.statusOverlayPermission.text = getString(
            if (overlayGranted) R.string.status_overlay_granted else R.string.status_overlay_denied
        )
        val running = OverlayService.isRunning
        binding.statusService.text = getString(
            if (running) R.string.status_service_running else R.string.status_service_stopped
        )
        binding.btnStartOverlay.isEnabled = !running
        binding.btnStopOverlay.isEnabled = running
    }

    private fun refreshRankingStatus(messageOverride: String? = null) {
        val st = RankingUpdater.status(this)
        val label = st.label ?: getString(R.string.ranking_status_none)
        val source = if (st.fromCache) {
            getString(R.string.ranking_status_cache)
        } else {
            getString(R.string.ranking_status_default)
        }
        val sb = StringBuilder()
        sb.append(getString(R.string.ranking_status_line, label, source))
        val message = messageOverride ?: st.message
        if (!message.isNullOrBlank()) {
            sb.append('\n').append(message)
        }
        binding.tvRankingStatus.text = sb.toString()
    }

    // ------------------------------------------------------------ history tab

    private fun refreshHistoryList() {
        applyHistoryFilterAndSort()
    }

    private fun applyHistoryFilterAndSort() {
        val all = HistoryRepository.all()
        val validIds = all.mapTo(HashSet()) { it.id }
        selectedIds.retainAll(validIds)

        val query = PokemonDatabase.normalizeName(binding.etHistorySearch.text?.toString() ?: "")
        val filtered = if (query.isEmpty()) all else all.filter { e ->
            PokemonDatabase.normalizeName(e.name).contains(query) ||
                PokemonDatabase.normalizeName(e.enName ?: "").contains(query) ||
                PokemonDatabase.normalizeName(e.speciesId ?: "").contains(query)
        }
        currentEntries = when (sortMode) {
            1 -> filtered.sortedWith(
                compareByDescending<HistoryEntry> { it.ivPercent }.thenByDescending { it.timestamp }
            )
            2 -> filtered.sortedWith(
                compareBy<HistoryEntry> { it.greatRank ?: Int.MAX_VALUE }
                    .thenByDescending { it.greatPercent ?: -1.0 }
                    .thenByDescending { it.timestamp }
            )
            3 -> filtered.sortedWith(
                compareBy<HistoryEntry> { it.ultraRank ?: Int.MAX_VALUE }
                    .thenByDescending { it.ultraPercent ?: -1.0 }
                    .thenByDescending { it.timestamp }
            )
            else -> filtered.sortedByDescending { it.timestamp }
        }
        historyAdapter.submit(currentEntries)
        binding.tvHistoryEmpty.visibility = if (currentEntries.isEmpty()) View.VISIBLE else View.GONE
        binding.rvHistory.visibility = if (currentEntries.isEmpty()) View.GONE else View.VISIBLE
        updateSelectionUi()
    }

    private fun updateSelectionUi() {
        binding.tvHistorySummary.text = getString(
            R.string.history_summary,
            currentEntries.size,
            selectedIds.size
        )
        binding.btnCompare.text = getString(R.string.btn_compare, selectedIds.size)
        binding.btnCompare.isEnabled = selectedIds.size >= 2
    }

    private fun buildRanksLine(e: HistoryEntry): String {
        val great = if (e.greatRank != null) {
            val sp = if (!e.greatSpecies.isNullOrBlank() && e.greatSpecies != e.name) " ${e.greatSpecies}" else ""
            val pct = e.greatPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
            val cp = e.greatCp?.let { " CP $it" } ?: ""
            "슈퍼리그 #${e.greatRank} ($pct$cp)$sp"
        } else "슈퍼리그 #--"
        val ultra = if (e.ultraRank != null) {
            val sp = if (!e.ultraSpecies.isNullOrBlank() && e.ultraSpecies != e.name) " ${e.ultraSpecies}" else ""
            val pct = e.ultraPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
            val cp = e.ultraCp?.let { " CP $it" } ?: ""
            "하이퍼리그 #${e.ultraRank} ($pct$cp)$sp"
        } else "하이퍼리그 #--"
        val master = if (e.masterMetaRank != null) {
            val tier = e.masterTier?.let { " ${it}티어" } ?: ""
            "마스터 #${e.masterMetaRank}$tier"
        } else "마스터 #--"
        val raid = e.raidTier?.let { " · 레이드 ${it}티어" } ?: ""
        return "$great · $ultra\n$master$raid"
    }

    private inner class HistoryAdapter : RecyclerView.Adapter<HistoryAdapter.VH>() {

        private var items: List<HistoryEntry> = emptyList()

        fun submit(list: List<HistoryEntry>) {
            items = list
            notifyDataSetChanged()
        }

        inner class VH(val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val b = ItemHistoryBinding.inflate(LayoutInflater.from(this@MainActivity), parent, false)
            return VH(b)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val e = items[position]
            val b = holder.b
            b.cbSelect.setOnCheckedChangeListener(null)
            b.cbSelect.isChecked = e.id in selectedIds
            b.cbSelect.setOnCheckedChangeListener { _, checked ->
                if (checked) selectedIds.add(e.id) else selectedIds.remove(e.id)
                updateSelectionUi()
            }
            val enPart = if (!e.enName.isNullOrBlank()) " (${e.enName})" else ""
            b.tvHistoryName.text = "${e.name}$enPart"
            val cpText = e.cp?.let { "CP $it" } ?: "CP --"
            b.tvHistorySub.text = "$cpText · 공${e.atk}/방${e.def}/체${e.sta} · 개체값 ${e.ivPercentText} (${e.ivTotal}/45)"
            val tags = e.tagLine
            if (tags != null) {
                b.tvHistoryTags.text = tags
                b.tvHistoryTags.visibility = View.VISIBLE
            } else {
                b.tvHistoryTags.visibility = View.GONE
            }
            b.tvHistoryRanks.text = buildRanksLine(e)
            b.historyBody.setOnClickListener { b.cbSelect.isChecked = !b.cbSelect.isChecked }
            b.btnDeleteHistory.setOnClickListener {
                HistoryRepository.delete(e.id)
                selectedIds.remove(e.id)
                Toast.makeText(this@MainActivity, R.string.toast_history_deleted, Toast.LENGTH_SHORT).show()
                applyHistoryFilterAndSort()
            }
        }
    }

    // ------------------------------------------------------------ comparison

    private data class CompareRow(
        val label: String,
        val cells: List<String>,
        val best: Set<Int>,
        val header: Boolean = false
    )

    private fun showComparisonDialog() {
        val selectedOrder = currentEntries.filter { it.id in selectedIds }.ifEmpty {
            HistoryRepository.all().filter { it.id in selectedIds }.sortedByDescending { it.timestamp }
        }
        if (selectedOrder.size < 2) {
            Toast.makeText(this, R.string.compare_no_selection, Toast.LENGTH_SHORT).show()
            return
        }
        val entries = selectedOrder
        val n = entries.size

        fun bestMax(values: List<Double?>): Set<Int> {
            val max = values.filterNotNull().maxOrNull() ?: return emptySet()
            return values.mapIndexedNotNull { i, v -> if (v != null && v == max) i else null }.toSet()
        }

        fun bestMin(values: List<Int?>): Set<Int> {
            val min = values.filterNotNull().minOrNull() ?: return emptySet()
            return values.mapIndexedNotNull { i, v -> if (v != null && v == min) i else null }.toSet()
        }

        val rows = ArrayList<CompareRow>()
        rows.add(CompareRow(
            label = "포켓몬",
            cells = entries.map { it.name },
            best = emptySet(),
            header = true
        ))
        rows.add(CompareRow(
            "이로치",
            entries.map { if (it.isShiny) "✨ 이로치" else "-" },
            emptySet()
        ))
        rows.add(CompareRow(
            "특별배경",
            entries.map { if (it.hasBackground) "🖼️ 배경" else "-" },
            emptySet()
        ))
        rows.add(CompareRow(
            "폼",
            entries.map { e ->
                val f = e.formLabel
                if (f.isNullOrBlank() || f == PokemonDatabase.FORM_OTHER) "-" else f
            },
            emptySet()
        ))
        rows.add(CompareRow(
            "🏆 쇼케이스 점수",
            entries.map { e -> e.showcaseScore?.let { "${it}점" } ?: "-" },
            bestMax(entries.map { it.showcaseScore?.toDouble() })
        ))
        rows.add(CompareRow(
            "CP",
            entries.map { it.cp?.toString() ?: "-" },
            bestMax(entries.map { it.cp?.toDouble() })
        ))
        rows.add(CompareRow("공격", entries.map { it.atk.toString() }, bestMax(entries.map { it.atk.toDouble() })))
        rows.add(CompareRow("방어", entries.map { it.def.toString() }, bestMax(entries.map { it.def.toDouble() })))
        rows.add(CompareRow("체력", entries.map { it.sta.toString() }, bestMax(entries.map { it.sta.toDouble() })))
        rows.add(CompareRow(
            "개체값 %",
            entries.map { String.format(Locale.US, "%.1f%%\n(%d/45)", it.ivPercent, it.ivTotal) },
            bestMax(entries.map { it.ivPercent })
        ))
        rows.add(CompareRow(
            "슈퍼리그 순위",
            entries.map { e ->
                if (e.greatRank != null) {
                    val sp = if (!e.greatSpecies.isNullOrBlank() && e.greatSpecies != e.name) "${e.greatSpecies}\n" else ""
                    val pct = e.greatPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
                    "${sp}#${e.greatRank}\n($pct)"
                } else "-"
            },
            bestMin(entries.map { it.greatRank })
        ))
        rows.add(CompareRow(
            "슈퍼리그 최적",
            entries.map { e ->
                if (e.greatLevel != null || e.greatCp != null) {
                    val lv = e.greatLevel?.let { formatLevel(it) } ?: "-"
                    "Lv $lv · CP ${e.greatCp ?: "-"}"
                } else "-"
            },
            bestMax(entries.map { it.greatCp?.toDouble() })
        ))
        rows.add(CompareRow(
            "하이퍼리그 순위",
            entries.map { e ->
                if (e.ultraRank != null) {
                    val sp = if (!e.ultraSpecies.isNullOrBlank() && e.ultraSpecies != e.name) "${e.ultraSpecies}\n" else ""
                    val pct = e.ultraPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
                    "${sp}#${e.ultraRank}\n($pct)"
                } else "-"
            },
            bestMin(entries.map { it.ultraRank })
        ))
        rows.add(CompareRow(
            "하이퍼리그 최적",
            entries.map { e ->
                if (e.ultraLevel != null || e.ultraCp != null) {
                    val lv = e.ultraLevel?.let { formatLevel(it) } ?: "-"
                    "Lv $lv · CP ${e.ultraCp ?: "-"}"
                } else "-"
            },
            bestMax(entries.map { it.ultraCp?.toDouble() })
        ))
        rows.add(CompareRow(
            "마스터 메타",
            entries.map { e ->
                if (e.masterMetaRank != null) {
                    val tier = e.masterTier?.let { " (${it}티어)" } ?: ""
                    val sp = if (!e.masterSpecies.isNullOrBlank() && e.masterSpecies != e.name) "\n${e.masterSpecies}" else ""
                    "#${e.masterMetaRank}$tier$sp"
                } else "-"
            },
            bestMin(entries.map { it.masterMetaRank })
        ))
        rows.add(CompareRow(
            "레이드 티어",
            entries.map { e -> e.raidTier?.let { "${it}티어" } ?: "-" },
            bestMinTier(entries.map { it.raidTier })
        ))

        val scroll = HorizontalScrollView(this)
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = Math.round(v * density)
        val table = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        for (row in rows) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val label = TextView(this).apply {
                text = row.label
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(0xFF5B5B66.toInt())
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            rowView.addView(label)
            for (i in 0 until n) {
                val cell = TextView(this).apply {
                    text = row.cells[i]
                    textSize = if (row.header) 14f else 12f
                    gravity = Gravity.CENTER
                    setTextColor(0xFF1C2030.toInt())
                    setTypeface(null, if (row.header || i in row.best) Typeface.BOLD else Typeface.NORMAL)
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    background = ContextCompat.getDrawable(
                        this@MainActivity,
                        if (i in row.best && !row.header) R.drawable.bg_compare_best else R.drawable.bg_compare_cell
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(124), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                        marginStart = dp(6)
                    }
                    minHeight = dp(56)
                }
                rowView.addView(cell)
            }
            table.addView(rowView)
        }
        scroll.addView(table)

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.compare_title, n))
            .setView(scroll)
            .setPositiveButton(R.string.compare_close, null)
            .show()
    }

    private fun bestMinTier(tiers: List<String?>): Set<Int> {
        val best = tiers.filterNotNull().minByOrNull { PokemonDatabase.tierOrder(it) } ?: return emptySet()
        return tiers.mapIndexedNotNull { i, t -> if (t != null && t == best) i else null }.toSet()
    }

    private fun formatLevel(value: Double): String =
        if (Math.abs(value - Math.round(value)) < 0.01) Math.round(value).toString()
        else String.format(Locale.US, "%.1f", value)

    // ------------------------------------------------------------ helpers

    private fun openOverlaySettings() {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (t: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (_: Throwable) {
                Toast.makeText(this, R.string.toast_need_overlay_permission, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun startOverlayService(resultCode: Int, data: Intent) {
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START
            putExtra(OverlayService.EXTRA_RESULT_CODE, resultCode)
            putExtra(OverlayService.EXTRA_RESULT_DATA, data)
        }
        try {
            ContextCompat.startForegroundService(this, intent)
            Toast.makeText(this, R.string.toast_service_started, Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, R.string.toast_capture_denied, Toast.LENGTH_SHORT).show()
        }
        binding.root.postDelayed({ if (!isDestroyed) refreshUi() }, 700L)
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_OVERLAY = "overlay"
        const val TAB_HISTORY = "history"
    }
}
