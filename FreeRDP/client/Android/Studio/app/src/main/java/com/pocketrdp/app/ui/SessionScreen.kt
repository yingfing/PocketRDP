package com.pocketrdp.app.ui

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent
import android.view.ScaleGestureDetector
import android.view.inputmethod.BaseInputConnection
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.freerdp.freerdpcore.presentation.SessionView
import com.pocketrdp.app.MainActivity
import com.pocketrdp.app.data.AgentClient
import com.pocketrdp.app.data.RdpSession
import com.pocketrdp.app.data.RemoteWindow
import com.pocketrdp.app.data.SessionStatus
import com.pocketrdp.app.data.VK

/** 扩展 SessionView：支持输入法直接输入文字（含中文） */
class RdpSessionView(context: Context, private val session: RdpSession) : SessionView(context) {
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                text?.forEach { session.processUnicodeKey(it.code) }
                return true
            }
            override fun sendKeyEvent(event: KeyEvent?): Boolean {
                event?.let {
                    if (it.action == KeyEvent.ACTION_DOWN) session.keyboardMapper.processAndroidKeyEvent(it)
                }
                return true
            }
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                return true
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionScreen(
    session: RdpSession,
    status: SessionStatus,
    statusMessage: String?,
    onDisconnect: () -> Unit,
    activity: MainActivity
) {
    val context = LocalContext.current
    var zoomPanelVisible by remember { mutableStateOf(false) }
    var showWinSnap by remember { mutableStateOf(false) }
    var landscapeLocked by remember { mutableStateOf(true) }
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    // 进入会话默认锁定横屏（微软 RD 客户端最大的痛点）
    LaunchedEffect(Unit) {
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // ---- 远程桌面视图（缩放后可拖动平移） ----
        Box(
            Modifier.fillMaxSize()
                .verticalScroll(vScroll)
                .horizontalScroll(hScroll)
        ) {
            AndroidView(
                factory = { ctx ->
                    RdpSessionView(ctx, session).also { v ->
                        val sgd = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            override fun onScale(detector: ScaleGestureDetector): Boolean {
                                if (!session.zoomEnabled) return false
                                val newScale = (v.getZoom() * detector.scaleFactor).coerceIn(0.4f, 3f)
                                v.setZoom(newScale)
                                return true
                            }
                        })
                        v.setScaleGestureDetector(sgd)
                        session.attachView(v)
                    }
                },
                update = { view ->
                    if (status == SessionStatus.CONNECTED && view.width > 0) session.applyFitZoom(view.width)
                }
            )
        }

        // ---- 顶部悬浮工具条 ----
        Row(
            Modifier.align(Alignment.TopEnd).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SessionTopButton(Icons.Filled.Keyboard, "键盘") {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                val v = session.sessionView
                if (v != null) imm.showSoftInput(v, InputMethodManager.SHOW_FORCED)
            }
            SessionTopButton(Icons.Filled.ContentPaste, "粘贴到远程") {
                session.pasteClipboardToRemote()
            }
            SessionTopButton(Icons.Filled.Dashboard, "窗口排列") { showWinSnap = true }
            SessionTopButton(
                if (landscapeLocked) Icons.Filled.ScreenRotation else Icons.Filled.ScreenRotationAlt,
                "横屏锁定"
            ) {
                landscapeLocked = !landscapeLocked
                activity.requestedOrientation = if (landscapeLocked)
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            }
            SessionTopButton(Icons.Filled.CallEnd, "断开") { onDisconnect() }
        }

        // ---- 底部虚拟按键栏 ----
        KeyBar(session = session, modifier = Modifier.align(Alignment.BottomCenter))

        // ---- 连接状态遮罩 ----
        if (status == SessionStatus.CONNECTING) {
            Box(
                Modifier.fillMaxSize().background(Color(0xCC0F1115)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(16.dp))
                    Text("正在连接 ${session.connection.name} …", color = Color.White)
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = { onDisconnect() }) { Text("取消") }
                }
            }
        }
        if (status == SessionStatus.FAILED) {
            Box(
                Modifier.fillMaxSize().background(Color(0xCC0F1115)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(statusMessage ?: "连接失败", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { session.connect() }) { Text("重试") }
                        OutlinedButton(onClick = { onDisconnect() }) { Text("返回") }
                    }
                }
            }
        }

        // ---- 窗口管理（四分屏）面板 ----
        if (showWinSnap) {
            WinSnapPanel(
                onDismiss = { showWinSnap = false },
                onToast = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SessionTopButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0x88262C38),
        onClick = onClick
    ) {
        Icon(icon, desc, Modifier.padding(8.dp).size(22.dp), tint = Color(0xFFE5E7EB))
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun KeyBar(session: RdpSession, modifier: Modifier = Modifier) {
    var showExtended by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (showExtended) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                KeyChip("Ctrl+Alt+Del") { session.sendCombo(VK.LCONTROL, VK.LMENU, VK.DELETE) }
                KeyChip("Win+D") { session.sendCombo(VK.LWIN, VK.KEY_D) }
                KeyChip("Win+E") { session.sendCombo(VK.LWIN, VK.KEY_E) }
                KeyChip("Alt+F4") { session.sendCombo(VK.LMENU, VK.F4) }
                KeyChip("Alt+Tab") { session.sendCombo(VK.LMENU, VK.TAB) }
                KeyChip("Win+←") { session.sendCombo(VK.LWIN, VK.LEFT) }
                KeyChip("Win+→") { session.sendCombo(VK.LWIN, VK.RIGHT) }
                for (i in 1..12) {
                    KeyChip("F$i") { session.pressKey(VK.F1 + i - 1) }
                }
                KeyChip("Esc") { session.pressKey(VK.ESCAPE) }
                KeyChip("Home") { session.pressKey(VK.HOME) }
                KeyChip("End") { session.pressKey(VK.END) }
                KeyChip("PgUp") { session.pressKey(VK.PRIOR) }
                KeyChip("PgDn") { session.pressKey(VK.NEXT) }
                KeyChip("←") { session.pressKey(VK.LEFT) }
                KeyChip("↑") { session.pressKey(VK.UP) }
                KeyChip("↓") { session.pressKey(VK.DOWN) }
                KeyChip("→") { session.pressKey(VK.RIGHT) }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KeyChip("Ctrl", session.modifierOn(VK.LCONTROL)) { session.toggleModifier(VK.LCONTROL) }
            KeyChip("Alt", session.modifierOn(VK.LMENU)) { session.toggleModifier(VK.LMENU) }
            KeyChip("Shift", session.modifierOn(VK.LSHIFT)) { session.toggleModifier(VK.LSHIFT) }
            KeyChip("Win", session.modifierOn(VK.LWIN)) { session.toggleModifier(VK.LWIN) }
            KeyChip("Tab") { session.pressKey(VK.TAB) }
            KeyChip("Esc") { session.pressKey(VK.ESCAPE) }
            KeyChip("Del") { session.pressKey(VK.DELETE) }
            KeyChip("Space") { session.pressKey(VK.SPACE) }
            KeyChip(if (showExtended) "简" else "更多", active = showExtended) { showExtended = !showExtended }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun KeyChip(label: String, active: Boolean = false, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) MaterialTheme.colorScheme.primary else Color(0x88262C38),
        onClick = onClick
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            color = if (active) MaterialTheme.colorScheme.onPrimary else Color(0xFFE5E7EB),
            style = MaterialTheme.typography.labelLarge
        )
    }
}

/** Windows 端窗口助手面板：枚举窗口 + 双屏/四象限一键排列 */
@Composable
private fun WinSnapPanel(onDismiss: () -> Unit, onToast: (String) -> Unit) {
    val context = LocalContext.current
    val agentUrl = AgentClient.savedAddress(context)
    var windows by remember { mutableStateOf<List<RemoteWindow>?>(null) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(agentUrl) {
        if (agentUrl.isBlank()) { error = "尚未配置窗口助手地址（主页 → 设置）"; return@LaunchedEffect }
        try {
            windows = AgentClient(agentUrl).listWindows()
        } catch (e: Exception) {
            error = "连接助手失败：${e.message}"
        }
    }

    Surface(
        Modifier.fillMaxWidth().fillMaxHeight(0.55f),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("远程窗口排列", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            Text(
                "勾选要排列的窗口（按勾选顺序占据格位），Win10/Win11 均支持真·四象限",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            when {
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                windows == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary)
                }
                else -> {
                    LazyColumn(Modifier.weight(1f)) {
                        items(windows!!, key = { it.hwnd }) { w ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = w.hwnd in selected,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + w.hwnd else selected - w.hwnd
                                    }
                                )
                                Text(
                                    (if (w.minimized) "[最小化] " else "") + w.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                TextButton(onClick = {
                                    Thread {
                                        try { AgentClient(agentUrl).focus(w.hwnd) } catch (_: Exception) {}
                                    }.start()
                                }) { Text("激活", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { selected = windows!!.map { it.hwnd }.toSet() },
                            modifier = Modifier.weight(1f)
                        ) { Text("全选") }
                        OutlinedButton(onClick = { selected = setOf() }, modifier = Modifier.weight(1f)) { Text("清除") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = selected.size >= 2,
                            onClick = { arrangeAsync(agentUrl, "2h", selected.toList(), onToast) },
                            modifier = Modifier.weight(1f)
                        ) { Text("左右双屏") }
                        Button(
                            enabled = selected.size >= 2,
                            onClick = { arrangeAsync(agentUrl, "2v", selected.toList(), onToast) },
                            modifier = Modifier.weight(1f)
                        ) { Text("上下双屏") }
                        Button(
                            enabled = selected.isNotEmpty(),
                            onClick = { arrangeAsync(agentUrl, "4", selected.toList(), onToast) },
                            modifier = Modifier.weight(1f)
                        ) { Text("四象限") }
                    }
                }
            }
        }
    }
}

private fun arrangeAsync(agentUrl: String, mode: String, hwnds: List<Long>, onToast: (String) -> Unit) {
    Thread {
        try {
            val res = AgentClient(agentUrl).arrange(mode, hwnds)
            val ok = res.contains("\"ok\":true")
            onToast(if (ok) "已排列完成" else "排列失败：$res")
        } catch (e: Exception) {
            onToast("排列失败：${e.message}")
        }
    }.start()
}
