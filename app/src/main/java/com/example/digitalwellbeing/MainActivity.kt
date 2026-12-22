package com.example.digitalwellbeing

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.digitalwellbeing.data.AccessTokenStore
import com.example.digitalwellbeing.data.BlockConfigStore
import com.example.digitalwellbeing.databinding.ActivityMainBinding
import com.example.digitalwellbeing.network.ShareForegroundService
import com.example.digitalwellbeing.network.UsageHttpServer
import com.example.digitalwellbeing.service.AppBlockAccessibilityService
import com.example.digitalwellbeing.ui.Motion
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 受控方主界面（本机使用统计与局域网共享控制台）。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var headerAdapter: MainHeaderAdapter
    private lateinit var adapter: AppUsageAdapter

    private var allUsageItems: List<UsageDisplayItem> = emptyList()
    private var realTotalMillis: Long = 0L
    private var isSharing = false

    private var permissionGranted = false
    private var accessibilityConnected = false
    private var accessibilityNeedsReconnect = false
    private var batteryOptimized = false
    private var dailyLimitMinutes = 0
    private var blockStatusText = "应用限制：暂无限制"
    private var shareStatusText = "局域网共享：未开启"
    private var currentShareAddress = ""
    private var filteredCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupTileList()
        setupSearch()

        Motion.attachPressSpring(binding.btnSwitchRole, 0.95f)
        Motion.attachPressSpring(binding.btnClearSearch, 0.88f)

        binding.btnSwitchRole.setOnClickListener {
            startActivity(Intent(this, RoleSelectActivity::class.java))
            finish()
        }

        ensureNotificationPermission()
        scheduleHourlyWorker()
        renderHeader()
    }

    private fun setupTileList() {
        adapter = AppUsageAdapter()
        headerAdapter = MainHeaderAdapter(
            onGrantPermission = { UsageStatsHelper.openUsageAccessSettings(this) },
            onTileClick = { tile -> onTileClicked(tile) },
            onCopyAddress = { copyShareAddress() }
        )

        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = ConcatAdapter(headerAdapter, adapter)
        // 保持关闭 itemAnimator，避免头部高度变化时新旧两份头部短暂重叠
        binding.recyclerView.itemAnimator = null
    }

    private fun setupSearch() {
        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.text?.clear()
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                Motion.popVisibility(binding.btnClearSearch, query.isNotEmpty())
                applySearchFilter(query)
            }
        })
    }

    override fun onResume() {
        super.onResume()
        permissionGranted = UsageStatsHelper.hasUsageAccess(this)
        isSharing = ShareForegroundService.isRunning

        updateBatteryOptimizationUi()
        updateBlockStatusUi()
        updateShareStatusUi()
        renderHeader()

        loadTodayUsage()
    }

    // ==================== 交互 ====================

    private fun onTileClicked(tile: MainHeaderAdapter.Tile) {
        when (tile) {
            MainHeaderAdapter.Tile.SHARE -> if (isSharing) stopSharing() else startSharing()
            MainHeaderAdapter.Tile.PASSWORD -> showSetPasswordDialog()
            MainHeaderAdapter.Tile.ACCESSIBILITY ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            MainHeaderAdapter.Tile.BATTERY -> requestIgnoreBatteryOptimizations()
        }
    }

    private fun copyShareAddress() {
        if (currentShareAddress.isEmpty()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("lan_address", currentShareAddress))
        Toast.makeText(this, "已复制地址：$currentShareAddress", Toast.LENGTH_SHORT).show()
    }

    private fun renderHeader() {
        // 同步顶栏实时呼吸灯与模式文案
        binding.dotTopLive.setActive(isSharing)
        binding.tvTopMode.text = if (isSharing) "受控方 · 共享中" else "受控方 · 本地"

        headerAdapter.submit(
            MainHeaderAdapter.State(
                totalMillis = realTotalMillis,
                dailyLimitMinutes = dailyLimitMinutes,
                permissionGranted = permissionGranted,
                shareOn = isSharing,
                shareAddress = currentShareAddress,
                passwordSet = AccessTokenStore.hasToken(this),
                accessibilityOn = accessibilityConnected,
                accessibilityNeedsReconnect = accessibilityNeedsReconnect,
                batteryOk = batteryOptimized,
                shareStatus = shareStatusText,
                blockStatus = blockStatusText,
                appCount = filteredCount,
                empty = permissionGranted && filteredCount == 0
            )
        )
    }

    // ==================== 状态刷新 ====================

    private fun updateBlockStatusUi() {
        val config = BlockConfigStore.read(this)
        val settingsEnabled = isAccessibilityServiceEnabled()
        accessibilityConnected = AppBlockAccessibilityService.isConnected
        accessibilityNeedsReconnect = settingsEnabled && !accessibilityConnected
        dailyLimitMinutes = config.dailyLimitMinutes

        val parts = mutableListOf<String>()
        parts.add(
            when {
                accessibilityConnected -> "无障碍已连接"
                settingsEnabled -> "无障碍未连接（请在设置中重开）"
                else -> "无障碍未开启"
            }
        )
        if (config.blockedPackages.isNotEmpty()) {
            parts.add("已限 ${config.blockedPackages.size} 个应用")
        }
        if (config.dailyLimitMinutes > 0) {
            parts.add("日上限 ${config.dailyLimitMinutes} 分钟")
        }
        if (config.blockedPackages.isEmpty() && config.dailyLimitMinutes <= 0) {
            parts.add("暂无限制规则")
        }
        blockStatusText = parts.joinToString(" · ")
        renderHeader()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = "$packageName/${AppBlockAccessibilityService::class.java.name}"
        val enabledServices = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':').apply { setString(enabledServices) }
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }

    private fun requestIgnoreBatteryOptimizations() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "已经在电池优化白名单里了", Toast.LENGTH_SHORT).show()
            return
        }

        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        startActivity(intent)
    }

    private fun updateBatteryOptimizationUi() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        batteryOptimized = powerManager.isIgnoringBatteryOptimizations(packageName)
    }

    /** 精致圆角输入框弹窗：设置 / 修改访问密码 */
    private fun showSetPasswordDialog() {
        val density = resources.displayMetrics.density
        val padH = (24 * density).toInt()
        val padTop = (12 * density).toInt()

        val inputLayout = TextInputLayout(
            this,
            null,
            com.google.android.material.R.attr.textInputFilledStyle
        ).apply {
            hint = "访问密码（至少 6 位）"
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            setBoxCornerRadii(12 * density, 12 * density, 12 * density, 12 * density)
            boxStrokeWidth = 0
            boxStrokeWidthFocused = (1.5f * density).toInt()
            boxBackgroundColor = ContextCompat.getColor(this@MainActivity, R.color.ui_surface_subtle)
        }

        val editText = TextInputEditText(inputLayout.context).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            maxLines = 1
        }
        inputLayout.addView(editText)

        val container = FrameLayout(this).apply {
            setPadding(padH, padTop, padH, 0)
            addView(inputLayout)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(if (AccessTokenStore.hasToken(this)) "修改访问密码" else "设置访问密码")
            .setMessage("监控方连接时需要输入此密码，开启公网映射时请使用高强度密码。")
            .setView(container)
            .setPositiveButton("保存") { _, _ ->
                val value = editText.text?.toString()?.trim().orEmpty()
                if (value.length < 6) {
                    Toast.makeText(this, "密码至少 6 位，未保存", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                AccessTokenStore.setToken(this, value)
                renderHeader()
                Toast.makeText(this, "访问密码已更新", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun startSharing() {
        if (!AccessTokenStore.hasToken(this)) {
            Toast.makeText(this, "请先设置访问密码，再开启共享", Toast.LENGTH_SHORT).show()
            showSetPasswordDialog()
            return
        }
        ensureNotificationPermission()
        ShareForegroundService.start(this)
        isSharing = true
        updateShareStatusUi()
    }

    private fun stopSharing() {
        ShareForegroundService.stop(this)
        isSharing = false
        updateShareStatusUi()
    }

    private fun updateShareStatusUi() {
        if (isSharing) {
            val ip = ShareForegroundService.getLocalIpAddress()
            if (ip != null) {
                currentShareAddress = "$ip:${UsageHttpServer.DEFAULT_PORT}"
                shareStatusText = "共享中 · $currentShareAddress"
            } else {
                currentShareAddress = ""
                shareStatusText = "共享中 · 地址获取失败"
            }
        } else {
            currentShareAddress = ""
            shareStatusText = "局域网共享未开启 · 点击下方卡片启动"
        }
        renderHeader()
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS
            )
        }
    }

    private fun scheduleHourlyWorker() {
        val request = PeriodicWorkRequestBuilder<UsageWorker>(1, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            UsageWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun applySearchFilter(query: String) {
        val keyword = query.trim().lowercase()
        val filtered = if (keyword.isEmpty()) {
            allUsageItems
        } else {
            allUsageItems.filter {
                it.appLabel.lowercase().contains(keyword) ||
                    it.packageName.lowercase().contains(keyword)
            }
        }
        filteredCount = filtered.size
        adapter.submit(filtered)
        renderHeader()
    }

    private fun loadTodayUsage(retriesLeft: Int = 1) {
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) { buildTodaySnapshot() }

            allUsageItems = snapshot.items
            realTotalMillis = snapshot.totalMillis
            if (snapshot.items.isNotEmpty()) {
                permissionGranted = true
            }

            applySearchFilter(binding.etSearch.text?.toString().orEmpty())

            if (snapshot.items.isEmpty() && retriesLeft > 0) {
                delay(RETRY_DELAY_MS)
                loadTodayUsage(retriesLeft - 1)
            }
        }
    }

    private data class TodaySnapshot(
        val items: List<UsageDisplayItem>,
        val totalMillis: Long
    )

    private fun buildTodaySnapshot(): TodaySnapshot {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startOfDay = cal.timeInMillis
        val now = System.currentTimeMillis()

        val usageMap = UsageStatsHelper.queryUsageMillis(this, startOfDay, now)

        val items = usageMap.entries
            .sortedByDescending { it.value }
            .map { (pkg, millis) ->
                UsageDisplayItem(
                    packageName = pkg,
                    appLabel = UsageStatsHelper.getAppLabel(this, pkg),
                    usageMillis = millis,
                    iconDrawable = UsageStatsHelper.getAppIcon(this, pkg)
                )
            }
        return TodaySnapshot(items, usageMap.values.sum())
    }

    companion object {
        private const val REQ_NOTIFICATIONS = 1001
        private const val RETRY_DELAY_MS = 700L
    }
}
