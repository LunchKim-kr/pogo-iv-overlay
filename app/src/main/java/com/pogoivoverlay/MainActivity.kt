package com.pogoivoverlay

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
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
import com.pogoivoverlay.databinding.DialogEditEntryBinding
import com.pogoivoverlay.databinding.ItemComparedEntryBinding
import com.pogoivoverlay.databinding.ItemHistoryBinding
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val selectedIds = HashSet<Long>()
    private var currentEntries: List<HistoryEntry> = emptyList()
    private var sortMode = 0
    private var groupedSortMode = PokemonComparator.GroupItemSort.ROLE_PRIORITY
    private var savedOrderMap: Map<Long, Int> = emptyMap()
    private var isGroupedMode = true
    private var selectedGroupKey: String? = null
    private var currentGroups: List<PokemonComparator.SpeciesGroup> = emptyList()

    private lateinit var historyAdapter: HistoryAdapter
    private lateinit var groupedAdapter: GroupedAdapter
    private var pendingInstallFile: File? = null
    private var suppressThresholdEvents = false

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
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        PokemonDatabase.ensureLoaded(this)
        HistoryRepository.init(this)
        EvaluatorSettings.load(this)

        binding.tvHeaderVersion.text = "v${AppUpdater.installedVersionName(this)}"

        setupTabs()
        setupHomePanel()
        setupSettingsPanel()
        setupHistoryPanel()
        refreshUi()
        refreshScanRegionStatus()
        refreshRankingStatus()
        setupUpdateSection()

        RankingUpdater.updateIfDue(this, force = false) { outcome ->
            if (!isDestroyed) {
                refreshRankingStatus(outcome.message)
                refreshHistoryViews()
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
        when (tab) {
            TAB_HOME, TAB_OVERLAY -> binding.tabLayout.getTabAt(0)?.select()
            TAB_HISTORY -> binding.tabLayout.getTabAt(1)?.select()
            TAB_SETTINGS -> binding.tabLayout.getTabAt(2)?.select()
        }
    }

    // ------------------------------------------------------------ 3탭 구성

    private fun setupTabs() {
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.tab_home))
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.tab_history))
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.tab_settings))
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                val index = tab?.position ?: 0
                binding.panelHome.visibility = if (index == 0) View.VISIBLE else View.GONE
                binding.panelHistory.visibility = if (index == 1) View.VISIBLE else View.GONE
                binding.panelSettings.visibility = if (index == 2) View.VISIBLE else View.GONE
                if (index == 1) refreshHistoryViews()
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })
    }

    // ------------------------------------------------------------ TAB 0: 홈

    private fun setupHomePanel() {
        binding.btnOverlayPermission.setOnClickListener { openOverlaySettings() }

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
                screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
            } catch (_: Throwable) {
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
    }

    // ------------------------------------------------------------ TAB 2: 설정

    private fun setupSettingsPanel() {
        val cfg = EvaluatorSettings.load(this)
        suppressThresholdEvents = true

        binding.sbMinIv.max = EvaluatorSettings.MAX_HIGH_IV - EvaluatorSettings.MIN_HIGH_IV
        binding.sbMinIv.progress = EvaluatorSettings.clampPercent(cfg.minHighIvPercent) - EvaluatorSettings.MIN_HIGH_IV

        binding.spPvpRank.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            EvaluatorSettings.PVP_RANK_OPTIONS.map { "#$it" }
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.spPvpRank.setSelection(EvaluatorSettings.PVP_RANK_OPTIONS.indexOf(cfg.maxPvpRank).coerceAtLeast(0))

        binding.spPvpStatPct.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            EvaluatorSettings.PVP_STAT_PCT_OPTIONS.map { String.format(Locale.US, "%.1f%%", it) }
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.spPvpStatPct.setSelection(
            EvaluatorSettings.PVP_STAT_PCT_OPTIONS.indexOf(EvaluatorSettings.clampPvpStatPct(cfg.minPvpStatProductPercent)).coerceAtLeast(0)
        )

        val tierLabels = EvaluatorSettings.TIER_OPTIONS.map { tierLabelForUi(it) }
        binding.spPvpTier.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, tierLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spPvpTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(cfg.minPvpMetaTier).coerceAtLeast(0))

        binding.spRaidTier.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, tierLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spRaidTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(cfg.minRaidTier).coerceAtLeast(0))

        binding.spOldCatchYear.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            EvaluatorSettings.OLD_CATCH_YEAR_OPTIONS.map { "${it}년 이하" }
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.spOldCatchYear.setSelection(
            EvaluatorSettings.OLD_CATCH_YEAR_OPTIONS.indexOf(EvaluatorSettings.clampOldCatchYear(cfg.oldCatchMaxYear)).coerceAtLeast(0)
        )

        binding.swProtectRare.isChecked = cfg.protectShinyAndBackground
        binding.swAutoRecognizeSaved.isChecked = cfg.autoRecognizeSaved
        binding.swMiniCard.isChecked = cfg.miniCardMode
        binding.swColorShiny.isChecked = cfg.enableColorShinyDetection
        binding.swLongPressStop.isChecked = cfg.longPressStopsOverlay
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
                saveSettings()
            }
        })

        val onItemSelected = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (suppressThresholdEvents) return
                saveSettings()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        binding.spPvpRank.onItemSelectedListener = onItemSelected
        binding.spPvpStatPct.onItemSelectedListener = onItemSelected
        binding.spPvpTier.onItemSelectedListener = onItemSelected
        binding.spRaidTier.onItemSelectedListener = onItemSelected
        binding.spOldCatchYear.onItemSelectedListener = onItemSelected

        val onSwitch = android.widget.CompoundButton.OnCheckedChangeListener { _, _ ->
            if (!suppressThresholdEvents) saveSettings()
        }
        binding.swProtectRare.setOnCheckedChangeListener(onSwitch)
        binding.swAutoRecognizeSaved.setOnCheckedChangeListener(onSwitch)
        binding.swMiniCard.setOnCheckedChangeListener(onSwitch)
        binding.swColorShiny.setOnCheckedChangeListener(onSwitch)
        binding.swLongPressStop.setOnCheckedChangeListener(onSwitch)

        binding.btnResetThresholds.setOnClickListener {
            val defaults = EvaluatorSettings.reset(this)
            applyConfigToUi(defaults)
            Toast.makeText(this, R.string.toast_thresholds_reset, Toast.LENGTH_SHORT).show()
        }

        binding.btnResetPositions.setOnClickListener {
            getSharedPreferences("overlay_ui_prefs", Context.MODE_PRIVATE).edit().clear().apply()
            refreshScanRegionStatus()
            if (OverlayService.isRunning) {
                try {
                    startService(Intent(this, OverlayService::class.java).apply {
                        action = OverlayService.ACTION_RESET_POSITIONS
                    })
                } catch (_: Throwable) {
                }
            }
            Toast.makeText(this, R.string.toast_positions_reset, Toast.LENGTH_SHORT).show()
        }

        binding.btnExportDiagnostic.setOnClickListener { confirmDiagnosticExport() }
        binding.btnScanRegion.setOnClickListener { openScanRegionConfigurator() }
        refreshScanRegionStatus()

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
                refreshHistoryViews()
            }
        }
    }

    private fun applyConfigToUi(cfg: EvaluatorConfig) {
        suppressThresholdEvents = true
        binding.sbMinIv.progress = EvaluatorSettings.clampPercent(cfg.minHighIvPercent) - EvaluatorSettings.MIN_HIGH_IV
        binding.spPvpRank.setSelection(EvaluatorSettings.PVP_RANK_OPTIONS.indexOf(cfg.maxPvpRank).coerceAtLeast(0))
        binding.spPvpStatPct.setSelection(
            EvaluatorSettings.PVP_STAT_PCT_OPTIONS.indexOf(EvaluatorSettings.clampPvpStatPct(cfg.minPvpStatProductPercent)).coerceAtLeast(0)
        )
        binding.spPvpTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(cfg.minPvpMetaTier).coerceAtLeast(0))
        binding.spRaidTier.setSelection(EvaluatorSettings.TIER_OPTIONS.indexOf(cfg.minRaidTier).coerceAtLeast(0))
        binding.spOldCatchYear.setSelection(
            EvaluatorSettings.OLD_CATCH_YEAR_OPTIONS.indexOf(EvaluatorSettings.clampOldCatchYear(cfg.oldCatchMaxYear)).coerceAtLeast(0)
        )
        binding.swProtectRare.isChecked = cfg.protectShinyAndBackground
        binding.swAutoRecognizeSaved.isChecked = cfg.autoRecognizeSaved
        binding.swMiniCard.isChecked = cfg.miniCardMode
        binding.swColorShiny.isChecked = cfg.enableColorShinyDetection
        binding.swLongPressStop.isChecked = cfg.longPressStopsOverlay
        suppressThresholdEvents = false
        refreshThresholdLabels()
        refreshThresholdSummary()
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
        val rankIdx = binding.spPvpRank.selectedItemPosition.coerceIn(0, EvaluatorSettings.PVP_RANK_OPTIONS.size - 1)
        val pctIdx = binding.spPvpStatPct.selectedItemPosition.coerceIn(0, EvaluatorSettings.PVP_STAT_PCT_OPTIONS.size - 1)
        return EvaluatorConfig(
            minHighIvPercent = EvaluatorSettings.clampPercent(percent),
            maxPvpRank = EvaluatorSettings.PVP_RANK_OPTIONS[rankIdx],
            minPvpMetaTier = selectedTier(binding.spPvpTier, EvaluatorConfig.DEFAULT_MIN_PVP_META_TIER),
            minRaidTier = selectedTier(binding.spRaidTier, EvaluatorConfig.DEFAULT_MIN_RAID_TIER),
            protectShinyAndBackground = binding.swProtectRare.isChecked,
            minPvpStatProductPercent = EvaluatorSettings.PVP_STAT_PCT_OPTIONS[pctIdx],
            enableColorShinyDetection = binding.swColorShiny.isChecked,
            miniCardMode = binding.swMiniCard.isChecked,
            longPressStopsOverlay = binding.swLongPressStop.isChecked,
            autoRecognizeSaved = binding.swAutoRecognizeSaved.isChecked,
            oldCatchMaxYear = EvaluatorSettings.OLD_CATCH_YEAR_OPTIONS.getOrElse(
                binding.spOldCatchYear.selectedItemPosition.coerceIn(0, EvaluatorSettings.OLD_CATCH_YEAR_OPTIONS.size - 1)
            ) { EvaluatorConfig.DEFAULT_OLD_CATCH_MAX_YEAR }
        )
    }

    private fun saveSettings() {
        EvaluatorSettings.save(this, configFromUi())
        refreshThresholdLabels()
        refreshThresholdSummary()
        refreshGroupedView()
        if (OverlayService.isRunning) {
            try {
                startService(Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_SYNC_SETTINGS
                })
            } catch (_: Throwable) {
            }
        }
        Toast.makeText(this, R.string.toast_thresholds_saved, Toast.LENGTH_SHORT).show()
    }

    private fun refreshThresholdLabels() {
        val percent = EvaluatorSettings.MIN_HIGH_IV + binding.sbMinIv.progress
        binding.tvThresholdIv.text = getString(R.string.threshold_high_iv, percent)
        val rankIdx = binding.spPvpRank.selectedItemPosition.coerceIn(0, EvaluatorSettings.PVP_RANK_OPTIONS.size - 1)
        val rank = EvaluatorSettings.PVP_RANK_OPTIONS.getOrElse(rankIdx) { EvaluatorConfig.DEFAULT_MAX_PVP_RANK }
        binding.tvThresholdPvpRankLabel.text = getString(R.string.threshold_pvp_rank, rank)
        val pctIdx = binding.spPvpStatPct.selectedItemPosition.coerceIn(0, EvaluatorSettings.PVP_STAT_PCT_OPTIONS.size - 1)
        val statPct = EvaluatorSettings.PVP_STAT_PCT_OPTIONS.getOrElse(pctIdx) { EvaluatorConfig.DEFAULT_MIN_PVP_STAT_PCT }
        binding.tvThresholdPvpStatPctLabel.text = getString(R.string.threshold_pvp_stat_pct, statPct)
    }

    private fun refreshThresholdSummary() {
        binding.tvThresholdSummary.text = EvaluatorSettings.describe(EvaluatorSettings.current())
    }

    // ------------------------------------------------------------ TAB 1: 보관함 · 비교

    private fun setupHistoryPanel() {
        groupedAdapter = GroupedAdapter()
        binding.rvGrouped.layoutManager = LinearLayoutManager(this)
        binding.rvGrouped.adapter = groupedAdapter

        historyAdapter = HistoryAdapter()
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = historyAdapter

        binding.btnModeGrouped.setOnClickListener {
            isGroupedMode = true
            applyHistoryModeUi()
            refreshHistoryViews()
        }
        binding.btnModeAll.setOnClickListener {
            isGroupedMode = false
            applyHistoryModeUi()
            refreshHistoryViews()
        }
        applyHistoryModeUi()

        binding.cbGroupFamily.setOnCheckedChangeListener { _, _ ->
            selectedGroupKey = null
            refreshGroupedView()
        }
        binding.cbOnlyDuplicates.setOnCheckedChangeListener { _, _ ->
            refreshGroupedView()
        }

        val groupedSortLabels = listOf(
            getString(R.string.history_grouped_sort_role),
            getString(R.string.history_grouped_sort_oldest),
            getString(R.string.history_grouped_sort_newest)
        )
        binding.spGroupedSort.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, groupedSortLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.spGroupedSort.setSelection(0)
        binding.spGroupedSort.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                groupedSortMode = when (position) {
                    1 -> PokemonComparator.GroupItemSort.SAVED_OLDEST
                    2 -> PokemonComparator.GroupItemSort.SAVED_NEWEST
                    else -> PokemonComparator.GroupItemSort.ROLE_PRIORITY
                }
                refreshGroupedView()
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        binding.btnCopyTransferQuery.setOnClickListener {
            val group = currentGroups.firstOrNull { it.groupKey == selectedGroupKey } ?: return@setOnClickListener
            val transferIds = group.items.filter { !it.role.isKeep }.map { it.entry.id }

            // 화면을 띄워 둔 사이 카드에서 값이 바뀌었을 수 있어 복사하는 순간의 기록으로 다시 만든다.
            fun currentQueries(): PokemonComparator.TransferQueries {
                val all = HistoryRepository.all()
                val ids = PokemonComparator.stillTransferable(transferIds, all, binding.cbGroupFamily.isChecked).toSet()
                return PokemonComparator.buildTransferSearchQueries(all.filter { it.id in ids }, all)
            }

            val queries = currentQueries().queries
            fun copy(query: String) {
                val latest = currentQueries()
                if (query !in latest.queries) {
                    Toast.makeText(this, R.string.toast_transfer_query_changed, Toast.LENGTH_SHORT).show()
                    refreshHistoryViews()
                    return
                }
                copyToClipboard("pogo-transfer", query)
                val skipped = if (latest.skipped > 0) {
                    "\n" + getString(R.string.toast_transfer_query_skipped, latest.skipped)
                } else {
                    ""
                }
                Toast.makeText(this, getString(R.string.toast_transfer_query_copied, query) + skipped, Toast.LENGTH_LONG).show()
            }
            when (queries.size) {
                0 -> Toast.makeText(this, R.string.toast_transfer_query_empty, Toast.LENGTH_SHORT).show()
                1 -> copy(queries.first())
                // 종이 섞이면 이름과 CP의 짝이 깨지므로 하나씩 골라 복사한다.
                else -> MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.dialog_transfer_query_title)
                    .setItems(queries.toTypedArray()) { _, which -> copy(queries[which]) }
                    .setNegativeButton(R.string.dialog_cancel, null)
                    .show()
            }
        }

        binding.btnDeleteTransfer.setOnClickListener {
            val group = currentGroups.firstOrNull { it.groupKey == selectedGroupKey } ?: return@setOnClickListener
            val transferIds = group.items.filter { !it.role.isKeep }.map { it.entry.id }
            if (transferIds.isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_delete_transfer_title)
                .setMessage(getString(R.string.dialog_delete_transfer_message, group.title, transferIds.size))
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.dialog_delete) { _, _ ->
                    // 확인 창이 떠 있는 동안 카드에서 값이 바뀌었을 수 있어 최신 기록으로 다시 판정한다.
                    val deleted = HistoryRepository.deleteMany(
                        PokemonComparator.stillTransferable(
                            ids = transferIds,
                            entries = HistoryRepository.all(),
                            groupByFamily = binding.cbGroupFamily.isChecked
                        )
                    )
                    selectedIds.removeAll(transferIds.toSet())
                    Toast.makeText(this, getString(R.string.toast_transfer_cleaned, deleted), Toast.LENGTH_SHORT).show()
                    refreshHistoryViews()
                }
                .show()
        }

        val sortLabels = listOf(
            getString(R.string.history_sort_recent),
            getString(R.string.history_sort_saved_oldest),
            getString(R.string.history_sort_iv),
            getString(R.string.history_sort_great),
            getString(R.string.history_sort_ultra)
        )
        binding.spHistorySort.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, sortLabels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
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
                refreshHistoryViews()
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

    private fun applyHistoryModeUi() {
        binding.panelGrouped.visibility = if (isGroupedMode) View.VISIBLE else View.GONE
        binding.panelAllHistory.visibility = if (isGroupedMode) View.GONE else View.VISIBLE

        val activeBg = ContextCompat.getColor(this, R.color.brand_dark)
        val activeText = 0xFFFFFFFF.toInt()
        val inactiveBg = 0x00000000
        val inactiveText = ContextCompat.getColor(this, R.color.brand_dark)

        binding.btnModeGrouped.backgroundTintList = ColorStateList.valueOf(if (isGroupedMode) activeBg else inactiveBg)
        binding.btnModeGrouped.setTextColor(if (isGroupedMode) activeText else inactiveText)
        binding.btnModeAll.backgroundTintList = ColorStateList.valueOf(if (!isGroupedMode) activeBg else inactiveBg)
        binding.btnModeAll.setTextColor(if (!isGroupedMode) activeText else inactiveText)
    }

    private fun refreshHistoryViews() {
        if (isGroupedMode) refreshGroupedView() else applyHistoryFilterAndSort()
    }

    private fun filteredBySearch(all: List<HistoryEntry>): List<HistoryEntry> {
        val query = PokemonDatabase.normalizeName(binding.etHistorySearch.text?.toString() ?: "")
        if (query.isEmpty()) return all
        return all.filter { e ->
            PokemonDatabase.normalizeName(e.name).contains(query) ||
                PokemonDatabase.normalizeName(e.enName ?: "").contains(query) ||
                PokemonDatabase.normalizeName(e.speciesId ?: "").contains(query) ||
                PokemonDatabase.normalizeName(e.familyKey ?: "").contains(query) ||
                PokemonDatabase.normalizeName(e.tagLine ?: "").contains(query)
        }
    }

    private fun refreshSavedOrderMap(all: List<HistoryEntry>) {
        val oldestFirst = all.sortedBy { it.timestamp }
        val map = HashMap<Long, Int>(oldestFirst.size)
        oldestFirst.forEachIndexed { idx, e -> map[e.id] = idx + 1 }
        savedOrderMap = map
    }

    private fun refreshGroupedView() {
        val all = HistoryRepository.all()
        refreshSavedOrderMap(all)
        val filtered = filteredBySearch(all)
        var groups = PokemonComparator.groupAndCompare(
            entries = filtered,
            groupByFamily = binding.cbGroupFamily.isChecked,
            config = EvaluatorSettings.current(),
            itemSort = groupedSortMode,
            allEntries = all
        )
        if (binding.cbOnlyDuplicates.isChecked) {
            groups = groups.filter { it.items.size >= 2 }
        }
        currentGroups = groups

        val container = binding.groupChipContainer
        container.removeAllViews()

        if (groups.isEmpty()) {
            selectedGroupKey = null
            binding.groupActionBar.visibility = View.GONE
            binding.rvGrouped.visibility = View.GONE
            binding.tvGroupedEmpty.visibility = View.VISIBLE
            groupedAdapter.submit(emptyList())
            return
        }

        if (selectedGroupKey == null || groups.none { it.groupKey == selectedGroupKey }) {
            selectedGroupKey = groups.first().groupKey
        }

        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = Math.round(v * density)

        for (g in groups) {
            val isSelected = g.groupKey == selectedGroupKey
            val chip = TextView(this).apply {
                val trashDot = if (g.transferCount > 0) " 🗑${g.transferCount}" else ""
                text = "${g.title} (${g.items.size})$trashDot"
                textSize = 12f
                setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (isSelected) 0xFF3A2A00.toInt() else 0xFF33333D.toInt())
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    if (isSelected) R.drawable.bg_chip_on else R.drawable.bg_compare_cell
                )
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    selectedGroupKey = g.groupKey
                    refreshGroupedView()
                }
            }
            container.addView(chip)
        }

        val activeGroup = groups.firstOrNull { it.groupKey == selectedGroupKey } ?: groups.first()
        binding.groupActionBar.visibility = View.VISIBLE
        binding.tvGroupSummary.text = getString(
            R.string.history_group_summary,
            activeGroup.keepCount,
            activeGroup.transferCount
        )
        binding.btnCopyTransferQuery.isEnabled = !activeGroup.transferSearchQuery.isNullOrBlank()
        binding.btnDeleteTransfer.isEnabled = activeGroup.transferCount > 0

        binding.rvGrouped.visibility = View.VISIBLE
        binding.tvGroupedEmpty.visibility = View.GONE
        groupedAdapter.submit(activeGroup.items)
    }

    private fun roleColors(role: PokemonComparator.KeepRole): Triple<Int, Int, Int> = when (role) {
        PokemonComparator.KeepRole.PERFECT,
        PokemonComparator.KeepRole.RAID_PRIMARY -> Triple(0xFFFFE082.toInt(), 0xFF3E2723.toInt(), 0xFF6D4C00.toInt())
        PokemonComparator.KeepRole.PVP_GREAT_BEST,
        PokemonComparator.KeepRole.PVP_ULTRA_BEST -> Triple(0xFFB3E5FC.toInt(), 0xFF01579B.toInt(), 0xFF0277BD.toInt())
        PokemonComparator.KeepRole.MEGA_KEEP -> Triple(0xFFB2EBF2.toInt(), 0xFF004D40.toInt(), 0xFF00695C.toInt())
        PokemonComparator.KeepRole.SHADOW_KEEP -> Triple(0xFFE1BEE7.toInt(), 0xFF4A148C.toInt(), 0xFF6A1B9A.toInt())
        PokemonComparator.KeepRole.SPECIAL_KEEP,
        PokemonComparator.KeepRole.TRADE_CANDIDATE -> Triple(0xFFD1C4E9.toInt(), 0xFF311B92.toInt(), 0xFF4527A0.toInt())
        PokemonComparator.KeepRole.SHOWCASE_BEST -> Triple(0xFFFFECB3.toInt(), 0xFF4E342E.toInt(), 0xFF795548.toInt())
        PokemonComparator.KeepRole.BACKUP_KEEP -> Triple(0xFFC8E6C9.toInt(), 0xFF1B5E20.toInt(), 0xFF2E7D32.toInt())
        PokemonComparator.KeepRole.NEEDS_CHECK -> Triple(0xFFFFE0B2.toInt(), 0xFF7A3E00.toInt(), 0xFFB26A00.toInt())
        PokemonComparator.KeepRole.TRANSFER -> Triple(0xFFFFCDD2.toInt(), 0xFFB71C1C.toInt(), 0xFFC62828.toInt())
    }

    private inner class GroupedAdapter : RecyclerView.Adapter<GroupedAdapter.VH>() {

        private var items: List<PokemonComparator.ComparedItem> = emptyList()

        fun submit(list: List<PokemonComparator.ComparedItem>) {
            items = list
            notifyDataSetChanged()
        }

        inner class VH(val b: ItemComparedEntryBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemComparedEntryBinding.inflate(LayoutInflater.from(this@MainActivity), parent, false))
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val e = item.entry
            val b = holder.b

            val (badgeBg, badgeText, reasonColor) = roleColors(item.role)
            b.tvRoleBadge.text = item.role.badge
            b.tvRoleBadge.backgroundTintList = ColorStateList.valueOf(badgeBg)
            b.tvRoleBadge.setTextColor(badgeText)
            val orderNo = savedOrderMap[e.id]?.let { "#$it · " } ?: ""
            b.tvCompName.text = "$orderNo${e.name}"

            val cpText = e.cp?.let { "CP $it" } ?: "CP --"
            b.tvCompStats.text = "$cpText · ${e.atk}/${e.def}/${e.sta} · ${e.ivPercentText} (${e.ivTotal}/45)"

            if (item.tags.isNotEmpty()) {
                b.tvCompTags.text = item.tags.joinToString(" · ")
                b.tvCompTags.visibility = View.VISIBLE
            } else {
                b.tvCompTags.visibility = View.GONE
            }

            b.tvCompRanks.text = buildRanksLine(e)
            b.tvCompReason.text = item.reason
            b.tvCompReason.setTextColor(reasonColor)

            b.btnCompCopyNick.setOnClickListener {
                val isPvp = item.role == PokemonComparator.KeepRole.PVP_GREAT_BEST ||
                    item.role == PokemonComparator.KeepRole.PVP_ULTRA_BEST
                val pvpRank = when (item.role) {
                    PokemonComparator.KeepRole.PVP_GREAT_BEST -> e.greatRank to "슈"
                    PokemonComparator.KeepRole.PVP_ULTRA_BEST -> e.ultraRank to "하"
                    else -> null to null
                }
                val nick = PowerUpCalculator.buildNickname(
                    baseName = e.name,
                    atk = e.atk,
                    def = e.def,
                    sta = e.sta,
                    pvpRank = if (isPvp) pvpRank.first else null,
                    pvpLeagueShort = if (isPvp) pvpRank.second else null,
                    isShiny = e.isShiny,
                    isShadow = (e.formLabel == PokemonDatabase.FORM_SHADOW),
                    isGigantamax = e.isGigantamax
                )
                copyToClipboard("pogo-nick", nick)
                Toast.makeText(this@MainActivity, getString(R.string.toast_nick_copied, nick), Toast.LENGTH_SHORT).show()
            }

            b.btnCompEdit.setOnClickListener { showEditDialog(e) }

            b.btnCompDelete.setOnClickListener {
                HistoryRepository.delete(e.id)
                selectedIds.remove(e.id)
                Toast.makeText(this@MainActivity, R.string.toast_history_deleted, Toast.LENGTH_SHORT).show()
                refreshGroupedView()
            }
        }
    }

    // ------------------------------------------------------------ 전체 목록 / 체크 비교

    private fun applyHistoryFilterAndSort() {
        val all = HistoryRepository.all()
        refreshSavedOrderMap(all)
        val validIds = all.mapTo(HashSet()) { it.id }
        selectedIds.retainAll(validIds)

        val filtered = filteredBySearch(all)
        currentEntries = when (sortMode) {
            1 -> filtered.sortedBy { it.timestamp }
            2 -> filtered.sortedWith(
                compareByDescending<HistoryEntry> { it.ivPercent }.thenByDescending { it.timestamp }
            )
            3 -> filtered.sortedWith(
                compareBy<HistoryEntry> { it.greatRank ?: Int.MAX_VALUE }
                    .thenByDescending { it.greatPercent ?: -1.0 }
                    .thenByDescending { it.timestamp }
            )
            4 -> filtered.sortedWith(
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
            val pct = e.greatPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
            val trap = if (e.greatCpTrap) "⚠" else ""
            "슈퍼 #${e.greatRank}($pct)$trap"
        } else "슈퍼 #--"
        val ultra = if (e.ultraRank != null) {
            val pct = e.ultraPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
            val trap = if (e.ultraCpTrap) "⚠" else ""
            "하이퍼 #${e.ultraRank}($pct)$trap"
        } else "하이퍼 #--"
        val master = if (e.masterMetaRank != null) {
            val tier = e.masterTier?.let { "${it}티어" } ?: ""
            "마스터 #${e.masterMetaRank} $tier"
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
            return VH(ItemHistoryBinding.inflate(LayoutInflater.from(this@MainActivity), parent, false))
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
            val orderNo = savedOrderMap[e.id]?.let { "#$it · " } ?: ""
            val enPart = if (!e.enName.isNullOrBlank()) " (${e.enName})" else ""
            b.tvHistoryName.text = "$orderNo${e.name}$enPart"
            val cpText = e.cp?.let { "CP $it" } ?: "CP --"
            b.tvHistorySub.text = "$cpText · 공${e.atk}/방${e.def}/체${e.sta} · ${e.ivPercentText} (${e.ivTotal}/45)"
            val tags = listOfNotNull(
                if (e.needsCheck) PokemonComparator.KeepRole.NEEDS_CHECK.badge else null,
                e.tagLine
            ).joinToString(" · ").takeIf { it.isNotEmpty() }
            if (tags != null) {
                b.tvHistoryTags.text = tags
                b.tvHistoryTags.visibility = View.VISIBLE
            } else {
                b.tvHistoryTags.visibility = View.GONE
            }
            b.tvHistoryRanks.text = buildRanksLine(e)
            b.historyBody.setOnClickListener { b.cbSelect.isChecked = !b.cbSelect.isChecked }
            b.btnEditHistory.setOnClickListener { showEditDialog(e) }
            b.btnDeleteHistory.setOnClickListener {
                HistoryRepository.delete(e.id)
                selectedIds.remove(e.id)
                Toast.makeText(this@MainActivity, R.string.toast_history_deleted, Toast.LENGTH_SHORT).show()
                applyHistoryFilterAndSort()
            }
        }
    }

    // ------------------------------------------------------------ 기록 편집

    private fun showEditDialog(original: HistoryEntry) {
        val b = DialogEditEntryBinding.inflate(layoutInflater)
        val originalMeta = original.speciesId?.let { sid -> PokemonDatabase.all.firstOrNull { it.speciesId == sid } }
        b.etEditName.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_list_item_1, PokemonDatabase.all.map { it.ko }.distinct())
        )
        b.etEditName.setText(originalMeta?.ko.orEmpty(), false)
        b.etEditCp.setText(original.cp?.toString().orEmpty())
        b.etEditAtk.setText(original.atk.toString())
        b.etEditDef.setText(original.def.toString())
        b.etEditSta.setText(original.sta.toString())
        b.cbEditShiny.isChecked = original.isShiny
        b.cbEditLucky.isChecked = original.isLucky
        b.cbEditBackground.isChecked = original.hasBackground
        b.cbEditCostume.isChecked = original.isCostume
        b.cbEditDynamax.isChecked = original.isDynamax
        b.cbEditGigantamax.isChecked = original.isGigantamax
        b.cbEditPurified.isChecked = original.isPurified
        b.cbEditMega.isChecked = original.isMegaEvolved
        b.cbEditConfirmed.visibility = if (original.needsCheck) View.VISIBLE else View.GONE

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.edit_title)
            .setView(b.root)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.edit_save, null)
            .create()
        dialog.setOnShowListener {
            // 입력이 잘못됐을 때 창이 닫히지 않도록 버튼 동작을 직접 연결한다.
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val edited = readEditedEntry(b, original, originalMeta) ?: return@setOnClickListener
                val ok = HistoryRepository.updateIfUnchanged(original, edited)
                Toast.makeText(this, if (ok) R.string.toast_edit_saved else R.string.toast_edit_conflict, Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                refreshHistoryViews()
            }
        }
        dialog.show()
    }

    /** 편집 창의 입력을 검사하고 평가를 다시 계산한다. 잘못된 칸이 있으면 표시하고 null. */
    private fun readEditedEntry(
        b: DialogEditEntryBinding,
        original: HistoryEntry,
        originalMeta: PokemonMeta?
    ): HistoryEntry? {
        val name = b.etEditName.text?.toString()?.trim().orEmpty()
        val meta = if (name == originalMeta?.ko) originalMeta else PokemonDatabase.all.firstOrNull { it.ko == name }
        if (meta == null && name.isNotEmpty()) {
            b.etEditName.error = getString(R.string.edit_invalid_name)
            return null
        }
        val cpText = b.etEditCp.text?.toString()?.trim().orEmpty()
        val cp = cpText.toIntOrNull()
        if (cpText.isNotEmpty() && (cp == null || cp !in HistoryEntry.CP_RANGE)) {
            b.etEditCp.error = getString(R.string.cp_input_invalid)
            return null
        }
        val ivs = listOf(b.etEditAtk, b.etEditDef, b.etEditSta).map { field ->
            val v = field.text?.toString()?.trim()?.toIntOrNull()
            if (v == null || v !in 0..15) {
                field.error = getString(R.string.edit_invalid_iv)
                return null
            }
            v
        }
        // 그림자는 정화·맥스·메가와, 메가는 맥스와 함께일 수 없다.
        val shadow = meta?.shadow == true
        val megaForm = meta?.isMegaOrPrimal == true
        val gigantamax = b.cbEditGigantamax.isChecked && !shadow && !megaForm
        val dynamax = (b.cbEditDynamax.isChecked && !shadow && !megaForm) || gigantamax
        val eval = PokemonEvaluator.evaluate(
            meta = meta,
            atkIn = ivs[0],
            defIn = ivs[1],
            staIn = ivs[2],
            config = EvaluatorSettings.current(),
            isShiny = b.cbEditShiny.isChecked,
            hasBackground = b.cbEditBackground.isChecked,
            isPurified = b.cbEditPurified.isChecked && !shadow,
            isDynamax = dynamax,
            isGigantamax = gigantamax,
            isLucky = b.cbEditLucky.isChecked,
            catchYear = original.catchYear,
            isOldCatch = original.isOldCatch,
            isCostume = b.cbEditCostume.isChecked,
            isMegaEvolved = megaForm || (b.cbEditMega.isChecked && !shadow && !dynamax)
        )
        // 쇼케이스 점수는 종과 IV로 계산하므로 둘 중 하나라도 바뀌면 옛 점수를 버린다.
        val sameBasis = meta?.speciesId == original.speciesId &&
            ivs == listOf(original.atk, original.def, original.sta)
        val edited = HistoryRepository.buildEntry(
            id = original.id,
            timestamp = original.timestamp,
            meta = meta,
            cp = cp,
            eval = eval,
            showcaseScore = if (sameBasis) original.showcaseScore else null,
            manuallyEdited = true
        ).copy(
            rawSpeciesId = original.rawSpeciesId,
            rawCp = original.rawCp,
            rawAtk = original.rawAtk,
            rawDef = original.rawDef,
            rawSta = original.rawSta
        )
        return HistoryRepository.withReviewState(original, edited, confirmed = b.cbEditConfirmed.isChecked)
    }

    // ------------------------------------------------------------ 진단 내보내기

    private fun confirmDiagnosticExport() {
        val snapshot = DiagnosticExporter.last
        if (snapshot == null) {
            Toast.makeText(this, R.string.toast_diagnostic_none, Toast.LENGTH_LONG).show()
            return
        }
        val preview = android.widget.ImageView(this).apply {
            adjustViewBounds = true
            maxHeight = Math.round(320 * resources.displayMetrics.density)
            snapshot.measurements.maskedPng?.let { png ->
                setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size))
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.diagnostic_title)
            .setMessage(R.string.diagnostic_message)
            .setView(preview)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.diagnostic_share) { _, _ -> shareDiagnostic(snapshot) }
            .show()
    }

    private fun shareDiagnostic(snapshot: DiagnosticExporter.Snapshot) {
        try {
            val file = DiagnosticExporter.writeZip(this, snapshot) ?: error("zip")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("diagnostic", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, getString(R.string.diagnostic_title)))
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.toast_diagnostic_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // ------------------------------------------------------------ 선택 비교 표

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

        // 미확정 기록의 값은 보여 주되 '최고' 표시 경쟁에는 넣지 않는다.
        fun <T> ranked(value: (HistoryEntry) -> T?): List<T?> = entries.map { if (it.needsCheck) null else value(it) }

        fun bestMax(values: List<Double?>): Set<Int> {
            val max = values.filterNotNull().maxOrNull() ?: return emptySet()
            return values.mapIndexedNotNull { i, v -> if (v != null && v == max) i else null }.toSet()
        }

        fun bestMin(values: List<Int?>): Set<Int> {
            val min = values.filterNotNull().minOrNull() ?: return emptySet()
            return values.mapIndexedNotNull { i, v -> if (v != null && v == min) i else null }.toSet()
        }

        val rows = ArrayList<CompareRow>()
        rows.add(CompareRow("포켓몬", entries.map { it.name }, emptySet(), header = true))
        rows.add(CompareRow("특수태그", entries.map { it.tagLine ?: "-" }, emptySet()))
        rows.add(CompareRow(
            "🏆 쇼케이스",
            entries.map { e -> e.showcaseScore?.let { "${it}점" } ?: "-" },
            bestMax(ranked { it.showcaseScore?.toDouble() })
        ))
        rows.add(CompareRow("CP", entries.map { it.cp?.toString() ?: "-" }, bestMax(ranked { it.cp?.toDouble() })))
        rows.add(CompareRow("공격", entries.map { it.atk.toString() }, bestMax(ranked { it.atk.toDouble() })))
        rows.add(CompareRow("방어", entries.map { it.def.toString() }, bestMax(ranked { it.def.toDouble() })))
        rows.add(CompareRow("체력", entries.map { it.sta.toString() }, bestMax(ranked { it.sta.toDouble() })))
        rows.add(CompareRow(
            "개체값 %",
            entries.map { String.format(Locale.US, "%.1f%%\n(%d/45)", it.ivPercent, it.ivTotal) },
            bestMax(ranked { it.ivPercent })
        ))
        rows.add(CompareRow(
            "슈퍼리그",
            entries.map { e ->
                if (e.greatRank != null) {
                    val pct = e.greatPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
                    val trap = if (e.greatCpTrap) "\n⚠함정" else ""
                    "#${e.greatRank}\n($pct)$trap"
                } else "-"
            },
            bestMin(ranked { it.greatRank })
        ))
        rows.add(CompareRow(
            "하이퍼리그",
            entries.map { e ->
                if (e.ultraRank != null) {
                    val pct = e.ultraPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "-"
                    val trap = if (e.ultraCpTrap) "\n⚠함정" else ""
                    "#${e.ultraRank}\n($pct)$trap"
                } else "-"
            },
            bestMin(ranked { it.ultraRank })
        ))
        rows.add(CompareRow(
            "마스터 메타",
            entries.map { e ->
                if (e.masterMetaRank != null) {
                    val tier = e.masterTier?.let { " (${it}티어)" } ?: ""
                    "#${e.masterMetaRank}$tier"
                } else "-"
            },
            bestMin(ranked { it.masterMetaRank })
        ))
        rows.add(CompareRow(
            "레이드 티어",
            entries.map { e -> e.raidTier?.let { "${it}티어" } ?: "-" },
            bestMinTier(ranked { it.raidTier })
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
                layoutParams = LinearLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            rowView.addView(label)
            for (i in 0 until n) {
                val cell = TextView(this).apply {
                    text = row.cells[i]
                    textSize = if (row.header) 13.5f else 11.5f
                    gravity = Gravity.CENTER
                    setTextColor(0xFF1C2030.toInt())
                    setTypeface(null, if (row.header || i in row.best) Typeface.BOLD else Typeface.NORMAL)
                    setPadding(dp(8), dp(9), dp(8), dp(9))
                    background = ContextCompat.getDrawable(
                        this@MainActivity,
                        if (i in row.best && !row.header) R.drawable.bg_compare_best else R.drawable.bg_compare_cell
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(118), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                        marginStart = dp(6)
                    }
                    minHeight = dp(52)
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

    // ------------------------------------------------------------ 앱 업데이트

    override fun onResume() {
        super.onResume()
        refreshUi()
        refreshScanRegionStatus()
        refreshRankingStatus()
        if (binding.tabLayout.selectedTabPosition == 1) {
            refreshHistoryViews()
        }
        val pending = pendingInstallFile
        if (pending != null && packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = null
            if (pending.exists()) launchApkInstaller(pending)
        }
    }

    private fun setupUpdateSection() {
        binding.tvAppVersion.text =
            getString(R.string.app_version_current, AppUpdater.installedVersionName(this))
        binding.tvAppUpdateStatus.text = getString(R.string.app_update_status_idle)
        binding.btnCheckUpdate.setOnClickListener { checkForAppUpdateManually() }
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
                current, manifest.versionName, manifest.versionCode
            )
        } else {
            getString(
                R.string.update_dialog_message,
                current, manifest.versionName, manifest.versionCode, manifest.notes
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
            ).apply { topMargin = dp(12) }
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
                        Toast.makeText(this, R.string.toast_update_download_invalid, Toast.LENGTH_LONG).show()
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
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                )
            } catch (_: Throwable) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
                } catch (_: Throwable) {
                    Toast.makeText(this, R.string.toast_install_settings_failed, Toast.LENGTH_LONG).show()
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
        binding.btnOverlayPermission.visibility = if (overlayGranted) View.GONE else View.VISIBLE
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

    // ------------------------------------------------------------ helpers

    private fun refreshScanRegionStatus() {
        val raw = getSharedPreferences("overlay_ui_prefs", Context.MODE_PRIVATE).getString("scan_region", null)
        val parsed = ScreenRegionDetector.NormalizedRect.parse(raw)
        binding.tvScanRegionStatus.text = if (parsed == null || parsed.isFullScreen()) {
            getString(R.string.scan_region_status_auto)
        } else {
            val label = when {
                parsed.right <= 0.52f && parsed.bottom >= 0.98f -> "좌반"
                parsed.left >= 0.48f && parsed.bottom >= 0.98f -> "우반"
                parsed.right <= 0.52f && parsed.bottom <= 0.52f -> "좌상"
                parsed.left >= 0.48f && parsed.bottom <= 0.52f -> "우상"
                parsed.right <= 0.52f && parsed.top >= 0.48f -> "좌하"
                parsed.left >= 0.48f && parsed.top >= 0.48f -> "우하"
                else -> "자유 영역"
            }
            getString(R.string.scan_region_status_custom, label)
        }
    }

    private fun openScanRegionConfigurator() {
        if (OverlayService.isRunning) {
            try {
                startService(Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_OPEN_REGION_SELECTOR
                })
                Toast.makeText(this, "포켓몬 GO 화면에서 틀을 맞춰 적용하세요", Toast.LENGTH_SHORT).show()
                return
            } catch (_: Throwable) {
            }
        }
        val labels = arrayOf(
            "자동 (폴드 2·3분할 지원)",
            "좌반 (화면 왼쪽)",
            "우반 (화면 오른쪽)",
            "좌상 (3분할 왼쪽 위)",
            "우상 (3분할 오른쪽 위)",
            "좌하 (3분할 왼쪽 아래)",
            "우하 (3분할 오른쪽 아래)"
        )
        val presets = arrayOf(
            null,
            ScreenRegionDetector.NormalizedRect.LEFT_HALF,
            ScreenRegionDetector.NormalizedRect.RIGHT_HALF,
            ScreenRegionDetector.NormalizedRect.TOP_LEFT,
            ScreenRegionDetector.NormalizedRect.TOP_RIGHT,
            ScreenRegionDetector.NormalizedRect.BOTTOM_LEFT,
            ScreenRegionDetector.NormalizedRect.BOTTOM_RIGHT
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.btn_scan_region)
            .setItems(labels) { _, which ->
                val prefs = getSharedPreferences("overlay_ui_prefs", Context.MODE_PRIVATE).edit()
                val chosen = presets[which]
                if (chosen == null) {
                    prefs.remove("scan_region")
                    Toast.makeText(this, R.string.toast_region_auto, Toast.LENGTH_SHORT).show()
                } else {
                    prefs.putString("scan_region", chosen.serialize())
                    Toast.makeText(this, R.string.toast_region_saved, Toast.LENGTH_SHORT).show()
                }
                prefs.apply()
                refreshScanRegionStatus()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun copyToClipboard(label: String, text: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Throwable) {
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Throwable) {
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
                this, Manifest.permission.POST_NOTIFICATIONS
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
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.toast_capture_denied, Toast.LENGTH_SHORT).show()
        }
        binding.root.postDelayed({ if (!isDestroyed) refreshUi() }, 700L)
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_HOME = "home"
        const val TAB_OVERLAY = "overlay"
        const val TAB_HISTORY = "history"
        const val TAB_SETTINGS = "settings"
    }
}
