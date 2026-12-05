package com.pocketrdp.app

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pocketrdp.app.data.Connection
import com.pocketrdp.app.data.RdpSession
import com.pocketrdp.app.data.SessionStatus
import com.pocketrdp.app.ui.HomeScreen
import com.pocketrdp.app.ui.SessionScreen
import com.pocketrdp.app.ui.theme.PocketRdpTheme

class MainActivity : ComponentActivity() {

    var session by mutableStateOf<RdpSession?>(null)
        private set
    var sessionStatus by mutableStateOf(SessionStatus.DISCONNECTED)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PocketRdpTheme {
                val s = session
                if (s == null) {
                    HomeScreen(activity = this)
                } else {
                    SessionScreen(
                        session = s,
                        status = sessionStatus,
                        statusMessage = statusMessage,
                        onDisconnect = { disconnect() },
                        activity = this
                    )
                }
            }
        }
    }

    fun connect(connection: Connection) {
        disconnect()
        // 文件重定向需要"所有文件访问"权限（安卓 11+），未授权则引导去设置
        if (connection.redirectStorage && !android.os.Environment.isExternalStorageManager()) {
            try {
                startActivity(android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:$packageName")))
                android.widget.Toast.makeText(this, "请在设置中允许\"所有文件访问\"后重新连接", android.widget.Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
            return
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val s = RdpSession(applicationContext, connection, object : RdpSession.Callback {
            override fun onStatusChanged(status: SessionStatus, message: String?) {
                sessionStatus = status
                statusMessage = message
            }
            override fun onGraphicsResized() { /* 由 SessionScreen 响应 */ }
            override fun onToast(message: String) {
                android.widget.Toast.makeText(this@MainActivity, message, android.widget.Toast.LENGTH_SHORT).show()
            }
        })
        session = s
        s.connect()
    }

    fun disconnect() {
        session?.shutdown()
        session = null
        sessionStatus = SessionStatus.DISCONNECTED
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 恢复自动旋转
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    }

    /** 硬件键盘 / 输入法按键 → RDP 会话 */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val s = session
        if (s != null && sessionStatus == SessionStatus.CONNECTED) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
            if (s.handleKeyEvent(event)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onBackPressed() {
        val s = session
        if (s != null) {
            // 会话中按返回 = 断开
            disconnect()
        } else {
            super.onBackPressed()
        }
    }
}
