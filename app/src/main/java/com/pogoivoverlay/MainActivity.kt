package com.pogoivoverlay

import android.Manifest
import android.app.Activity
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
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import com.pogoivoverlay.databinding.ActivityMainBinding
import com.pogoivoverlay.databinding.ItemHistoryBinding
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val selectedIds = HashSet<Long>()
    private var currentEntries: List<HistoryEntry> = emptyList()
    private var sortMode = 0
    private lateinit var historyAdapter: HistoryAdapter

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
        setupHistoryPanel()
        refreshUi()
        refreshRankingStatus()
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
