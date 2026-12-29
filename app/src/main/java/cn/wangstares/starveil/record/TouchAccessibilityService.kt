package cn.wangstares.starveil.record

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.InputDevice
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent

/**
 * 可选的「触控观察」无障碍服务。
 *
 * 仅在录制进行且开启「点击自动运镜」时，记录触摸按下的屏幕坐标（用于生成自动运镜）。
 * 不读取屏幕内容、不读取文字输入、不拦截或改变任何触摸事件；数据只存在本机工程文件中。
 * 触控事件观察需要 Android 15（API 35）及以上系统支持。
 */
class TouchAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= 35) {
            runCatching {
                val info = serviceInfo
                info.motionEventSources = InputDevice.SOURCE_TOUCHSCREEN
                serviceInfo = info
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 不需要读取任何界面事件
    }

    override fun onInterrupt() = Unit

    override fun onMotionEvent(event: MotionEvent) {
        super.onMotionEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            RecorderController.addClick(event.rawX.toDouble(), event.rawY.toDouble(), "left")
        }
    }

    companion object {
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= 35

        /** 检查用户在系统设置中是否已开启本服务。 */
        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, TouchAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            for (item in enabled.split(":")) {
                val cn = ComponentName.unflattenFromString(item) ?: continue
                if (cn == expected) return true
            }
            return false
        }

        fun openSettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }
}
