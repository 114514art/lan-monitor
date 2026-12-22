package com.example.digitalwellbeing

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.digitalwellbeing.data.RoleStore
import com.example.digitalwellbeing.databinding.ActivityRoleSelectBinding
import com.example.digitalwellbeing.ui.Motion

/** 启动页：极简身份选择界面，带交错入场与跟手按压动效 */
class RoleSelectActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoleSelectBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRoleSelectBinding.inflate(layoutInflater)
        setContentView(binding.root)

        Motion.attachPressSpring(binding.btnRoleMonitor)
        Motion.attachPressSpring(binding.btnRoleControlled)

        binding.btnRoleMonitor.setOnClickListener {
            enterRole(RoleStore.ROLE_MONITOR)
        }
        binding.btnRoleControlled.setOnClickListener {
            enterRole(RoleStore.ROLE_CONTROLLED)
        }

        // 入场编排：品牌标识 → 标题 → 监控方主卡 → 受控方卡 → 页脚
        Motion.entrance(
            listOf(
                binding.layoutBrand,
                binding.layoutTitle,
                binding.btnRoleMonitor,
                binding.btnRoleControlled,
                binding.layoutFooter
            ),
            offsetDp = 18f,
            staggerMs = 60L,
            durationMs = 520L
        )

        // 品牌标志轻转一次，建立精密仪表感
        binding.ivBrandMark.post {
            Motion.spinOnce(binding.ivBrandMark, 760L)
        }
    }

    private fun enterRole(role: String) {
        RoleStore.save(this, role)
        val target = if (role == RoleStore.ROLE_MONITOR) {
            ViewerActivity::class.java
        } else {
            MainActivity::class.java
        }
        startActivity(Intent(this, target))
        finish()
    }
}
