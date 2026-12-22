package com.example.digitalwellbeing

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.digitalwellbeing.data.ViewerConnectionStore
import com.example.digitalwellbeing.databinding.ActivityViewerBinding
import com.example.digitalwellbeing.network.UsageHttpServer
import com.example.digitalwellbeing.ui.Motion
import com.example.digitalwellbeing.ui.Tiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * 监控方远程控制台：带加载动效、连接状态呼吸灯、总时长滚动数字与圆环仪表。
 */
class ViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityViewerBinding
    private lateinit var adapter: AppUsageAdapter

    private var currentHostAndPort: String? = null
    private var currentUsageItems: List<UsageDisplayItem> = emptyList()
    private val currentBlockedPackages: MutableSet<String> = mutableSetOf()
    private var currentDailyLimitMinutes: Int = 0
    private var currentTotalMillis: Long = 0L

    private fun HttpURLConnection.applyAuthHeader() {
        setRequestProperty(UsageHttpServer.AUTH_HEADER, binding.etAccessPassword.text.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = AppUsageAdapter { item -> onToggleBlockClicked(item.packageName) }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.itemAnimator = null

        Motion.attachPressSpring(binding.btnSwitchRole, 0.95f)
        Motion.attachPressSpring(binding.btnFetch, 0.975f)
        Motion.attachPressSpring(binding.btnSendBlockConfig, 0.96f)

        binding.btnSwitchRole.setOnClickListener {
            startActivity(Intent(this, RoleSelectActivity::class.java))
            finish()
        }

        binding.etIpAddress.setText(ViewerConnectionStore.getHost(this))
        binding.etAccessPassword.setText(ViewerConnectionStore.getPassword(this))

        binding.btnFetch.setOnClickListener {
            val input = binding.etIpAddress.text.toString().trim()
            if (input.isEmpty()) {
                showStatus("请输入对方的地址", isError = true)
                return@setOnClickListener
            }
            if (binding.etAccessPassword.text.toString().isEmpty()) {
                showStatus("请输入对方设置的访问密码", isError = true)
                return@setOnClickListener
            }
            fetchUsage(input)
        }

        binding.btnSendBlockConfig.setOnClickListener {
            val host = currentHostAndPort
            if (host == null) {
                showLimitStatus("请先连接查询一次，确认对方设备在线", isError = true)
                return@setOnClickListener
            }
            syncDailyLimitFromInput()
            lifecycleScope.launch {
                val ok = postBlockConfig(host)
                if (ok) {
                    updateHeroRing()
                    showLimitStatus(
                        if (currentDailyLimitMinutes > 0) {
                            "已下发：每日上限 $currentDailyLimitMinutes 分钟"
                        } else {
                            "已下发：不限制每日总时长"
                        },
                        isError = false
                    )
                } else {
                    showLimitStatus("更新失败：请确认地址、密码正确，且对方已开启共享", isError = true)
                }
            }
        }

        updateConnectionBadge(connected = false, label = "未连接")
        binding.usageRing.setProgress(0f, "—", "待连接", false)

        Motion.entrance(
            listOf(binding.cardConnect, binding.tileTotal, binding.cardLimits),
            offsetDp = 14f,
            staggerMs = 50L,
            durationMs = 440L
        )
    }

    private fun setFetching(loading: Boolean) {
        binding.btnFetch.isEnabled = !loading
        binding.btnFetch.text = if (loading) "" else if (currentHostAndPort != null) "刷新数据" else "连接并查询"
        binding.progressFetch.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun updateConnectionBadge(connected: Boolean, label: String) {
        binding.dotTopConn.setActive(connected)
        binding.tvTopConn.text = label
    }

    private fun showStatus(message: String, isError: Boolean) {
        if (message.isEmpty()) {
            Motion.popVisibility(binding.tvStatus, false)
            return
        }
        binding.tvStatus.text = message
        binding.tvStatus.setTextColor(
            Tiles.color(this, if (isError) R.color.ui_danger else R.color.ui_text_secondary)
        )
        Motion.popVisibility(binding.tvStatus, true)
    }

    private fun showLimitStatus(message: String, isError: Boolean) {
        if (message.isEmpty()) {
            Motion.popVisibility(binding.tvBlockConfigStatus, false)
            return
        }
        binding.tvBlockConfigStatus.text = message
        binding.tvBlockConfigStatus.setTextColor(
            Tiles.color(this, if (isError) R.color.ui_danger else R.color.ui_on_live_soft)
        )
        Motion.popVisibility(binding.tvBlockConfigStatus, true)
    }

    private fun updateHeroRing() {
        if (currentHostAndPort == null) {
            binding.tvHeroSub.text = "等待拉取对方数据"
            binding.usageRing.setProgress(0f, "—", "待连接", false)
            return
        }

        val totalMinutes = TimeUnit.MILLISECONDS.toMinutes(currentTotalMillis).toFloat()
        if (currentDailyLimitMinutes > 0) {
            val ratio = (totalMinutes / currentDailyLimitMinutes.toFloat()).coerceAtLeast(0f)
            val pct = (ratio * 100f).toInt()
            binding.tvHeroSub.text = "$currentHostAndPort · 上限 ${currentDailyLimitMinutes}m"
            binding.usageRing.setProgress(
                progress = ratio.coerceIn(0f, 1f),
                centerLabel = "${pct}%",
                subLabel = if (ratio >= 1f) "已超限" else "上限",
                warning = ratio >= 1f
            )
        } else {
            val refRatio = (totalMinutes / 480f).coerceIn(0f, 1f)
            binding.tvHeroSub.text = "已连接 · $currentHostAndPort"
            binding.usageRing.setProgress(
                progress = refRatio,
                centerLabel = "${currentUsageItems.size}",
                subLabel = "应用",
                warning = false
            )
        }
    }

    private fun syncDailyLimitFromInput() {
        currentDailyLimitMinutes = binding.etDailyLimitMinutes.text.toString().trim().toIntOrNull() ?: 0
    }

    private fun onToggleBlockClicked(packageName: String) {
        val host = currentHostAndPort
        if (host == null) {
            showLimitStatus("请先连接查询一次，确认对方设备在线", isError = true)
            return
        }

        syncDailyLimitFromInput()

        val willBlock = !currentBlockedPackages.contains(packageName)
        if (willBlock) currentBlockedPackages.add(packageName) else currentBlockedPackages.remove(packageName)
        renderItems()

        lifecycleScope.launch {
            val ok = postBlockConfig(host)
            if (ok) {
                val label = currentUsageItems.find { it.packageName == packageName }?.appLabel ?: packageName
                showLimitStatus(if (willBlock) "已限制：$label" else "已取消限制：$label", isError = false)
            } else {
                if (willBlock) currentBlockedPackages.remove(packageName) else currentBlockedPackages.add(packageName)
                renderItems()
                showLimitStatus("操作失败：请确认地址、密码正确，且对方已开启共享", isError = true)
            }
        }
    }

    private suspend fun postBlockConfig(hostAndPort: String): Boolean = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val body = JSONObject().apply {
                put("blockedPackages", JSONArray(currentBlockedPackages.toList()))
                put("dailyLimitMinutes", currentDailyLimitMinutes)
            }

            val conn = URL("http://$hostAndPort/block-config").openConnection() as HttpURLConnection
            connection = conn
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.applyAuthHeader()
            conn.outputStream.use { it.write(body.toString().toByteArray()) }

            conn.responseCode == 200
        } catch (e: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun fetchBlockConfig(hostAndPort: String) = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val conn = URL("http://$hostAndPort/block-config").openConnection() as HttpURLConnection
            connection = conn
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.requestMethod = "GET"
            conn.applyAuthHeader()

            if (conn.responseCode != 200) return@withContext

            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)

            val packages = mutableSetOf<String>()
            val arr = json.optJSONArray("blockedPackages")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i, "")
                    if (pkg.isNotEmpty()) packages.add(pkg)
                }
            }
            currentBlockedPackages.clear()
            currentBlockedPackages.addAll(packages)
            currentDailyLimitMinutes = json.optInt("dailyLimitMinutes", 0)
        } catch (e: Exception) {
            // 忽略读取失败
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchUsage(hostAndPort: String) {
        setFetching(true)
        showStatus("", isError = false)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                var connection: HttpURLConnection? = null
                try {
                    val conn = URL("http://$hostAndPort/usage").openConnection() as HttpURLConnection
                    connection = conn
                    conn.connectTimeout = 5000
                    conn.readTimeout = 5000
                    conn.requestMethod = "GET"
                    conn.applyAuthHeader()

                    val responseCode = conn.responseCode
                    if (responseCode == 401) {
                        return@withContext Result.failure<JSONObject>(Exception("访问密码错误"))
                    }
                    if (responseCode != 200) {
                        return@withContext Result.failure<JSONObject>(
                            Exception("对方设备返回错误码 $responseCode")
                        )
                    }

                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    Result.success(JSONObject(text))
                } catch (e: Exception) {
                    Result.failure(e)
                } finally {
                    connection?.disconnect()
                }
            }

            result.onSuccess { json ->
                if (!json.optBoolean("granted", false)) {
                    setFetching(false)
                    showStatus("对方尚未开启使用情况访问权限", isError = true)
                    return@onSuccess
                }

                currentHostAndPort = hostAndPort
                ViewerConnectionStore.save(
                    this@ViewerActivity, hostAndPort, binding.etAccessPassword.text.toString()
                )
                setFetching(false)
                showStatus("", isError = false)
                updateConnectionBadge(connected = true, label = "已连接 · $hostAndPort")

                val appsArray = json.optJSONArray("apps")
                val items = mutableListOf<UsageDisplayItem>()
                if (appsArray != null) {
                    for (i in 0 until appsArray.length()) {
                        val item = appsArray.getJSONObject(i)

                        var bitmap: Bitmap? = null
                        val iconBase64 = item.optString("icon", "")
                        if (iconBase64.isNotEmpty()) {
                            try {
                                val bytes = Base64.decode(iconBase64, Base64.NO_WRAP)
                                bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            } catch (e: Exception) {
                                bitmap = null
                            }
                        }

                        items.add(
                            UsageDisplayItem(
                                packageName = item.optString("packageName"),
                                appLabel = item.optString("appLabel"),
                                usageMillis = item.optLong("usageMillis"),
                                iconBitmap = bitmap
                            )
                        )
                    }
                }
                currentUsageItems = items
                currentTotalMillis = json.optLong("totalMillis", 0L)

                Motion.animateDurationText(
                    binding.tvTotalUsage,
                    currentTotalMillis,
                    Tiles::formatTotal
                )

                fetchBlockConfig(hostAndPort)
                binding.etDailyLimitMinutes.setText(
                    if (currentDailyLimitMinutes > 0) currentDailyLimitMinutes.toString() else ""
                )
                updateHeroRing()
                renderItems()
            }.onFailure { e ->
                currentHostAndPort = null
                currentTotalMillis = 0L
                setFetching(false)
                updateConnectionBadge(connected = false, label = "连接失败")
                showStatus("查询失败：请确认地址、密码正确且对方已开启共享（${e.message}）", isError = true)
                binding.tvTotalUsage.setTag(R.id.tag_last_millis, 0L)
                binding.tvTotalUsage.text = "—"
                currentUsageItems = emptyList()
                updateHeroRing()
                renderItems()
            }
        }
    }

    private fun renderItems() {
        val items = currentUsageItems.map {
            it.copy(isBlocked = currentBlockedPackages.contains(it.packageName))
        }
        binding.tvAppCount.text = "${items.size} 项"
        binding.layoutViewerEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        adapter.submit(items)
    }
}
