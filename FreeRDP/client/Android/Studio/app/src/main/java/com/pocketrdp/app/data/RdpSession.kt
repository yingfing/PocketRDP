package com.pocketrdp.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.freerdp.freerdpcore.application.GlobalApp
import com.freerdp.freerdpcore.application.SessionState
import com.freerdp.freerdpcore.domain.BookmarkBase
import com.freerdp.freerdpcore.domain.ManualBookmark
import com.freerdp.freerdpcore.presentation.SessionView
import com.freerdp.freerdpcore.services.LibFreeRDP
import com.freerdp.freerdpcore.utils.KeyboardMapper
import com.freerdp.freerdpcore.utils.Mouse

/** Windows 虚拟键码（与 Windows SDK 一致） */
object VK {
    const val TAB = 0x09; const val RETURN = 0x0D; const val SHIFT = 0x10; const val CONTROL = 0x11
    const val MENU = 0x12; const val CAPITAL = 0x14; const val ESCAPE = 0x1B; const val SPACE = 0x20
    const val PRIOR = 0x21; const val NEXT = 0x22; const val END = 0x23; const val HOME = 0x24
    const val LEFT = 0x25; const val UP = 0x26; const val RIGHT = 0x27; const val DOWN = 0x28
    const val INSERT = 0x2D; const val DELETE = 0x2E
    const val KEY_A = 0x41; const val KEY_B = 0x42; const val KEY_C = 0x43; const val KEY_D = 0x44
    const val KEY_E = 0x45; const val KEY_F = 0x46; const val KEY_G = 0x47; const val KEY_R = 0x52
    const val KEY_L = 0x4C; const val KEY_P = 0x50
    const val LWIN = 0x5B; const val RWIN = 0x5C; const val APPS = 0x5D
    const val LSHIFT = 0xA0; const val LCONTROL = 0xA2; const val LMENU = 0xA4
    const val F1 = 0x70; const val F2 = 0x71; const val F3 = 0x72; const val F4 = 0x73
    const val F5 = 0x74; const val F6 = 0x75; const val F7 = 0x76; const val F8 = 0x77
    const val F9 = 0x78; const val F10 = 0x79; const val F11 = 0x7A; const val F12 = 0x7B
}

enum class SessionStatus { CONNECTING, CONNECTED, FAILED, DISCONNECTED }

/**
 * RDP 会话核心：把 FreeRDP 内核、渲染视图、键盘/鼠标输入、
 * 剪贴板全部接到一起，UI 层（Compose）只跟这个类打交道。
 */
class RdpSession(
    private val appContext: Context,
    val connection: Connection,
    private val events: Callback
) : LibFreeRDP.UIEventListener, SessionView.SessionViewListener,
    LibFreeRDP.EventListener, KeyboardMapper.KeyProcessingListener {

    interface Callback {
        fun onStatusChanged(status: SessionStatus, message: String?)
        fun onGraphicsResized()
        fun onToast(message: String)
    }

    var state: SessionState? = null
        private set
    var sessionView: SessionView? = null
    var zoomEnabled = true

    private var bitmap: Bitmap? = null
    private val clipboard get() = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager

    val keyboardMapper = KeyboardMapper()

    // ---- 修饰键（Ctrl/Alt/Shift/Win）状态 ----
    val activeModifiers = mutableSetOf<Int>()

    companion object {
        private const val MSG_REFRESH = 1
        private const val MSG_GRAPHICS_CHANGED = 2
        private const val TAG = "RdpSession"
    }

    private val uiHandler = Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            MSG_REFRESH -> sessionView?.invalidateRegion()
            MSG_GRAPHICS_CHANGED -> state?.let { sessionView?.onSurfaceChange(it) }
        }
        true
    }

    init {
        keyboardMapper.init(appContext)
        keyboardMapper.reset(this)
    }

    // ================= 连接 =================

    fun connect() {
        val bm = ManualBookmark()
        bm.setLabel(connection.name)
        bm.setHostname(connection.host)
        bm.setPort(connection.port)
        bm.setUsername(connection.username)
        bm.setPassword(connection.password)
        bm.setDomain(connection.domain)

        // 分辨率：默认取设备横屏物理分辨率；也可手动指定
        val (w, h) = if (connection.width > 0 && connection.height > 0)
            connection.width to connection.height
        else
            autoResolution()
        val scr = BookmarkBase.ScreenSettings()
        scr.setResolution("custom", w, h)
        scr.setWidth(w)
        scr.setHeight(h)
        scr.setColors(32)
        bm.setScreenSettings(scr)

        // 性能选项：开启 GFX/H264，其余默认全开（保证画质）
        val perf = bm.getActivePerformanceFlags()
        perf.setRemoteFX(true)
        perf.setGfx(true)
        perf.setH264(true)
        perf.setWallpaper(true)
        perf.setTheming(true)
        perf.setFontSmoothing(true)
        perf.setFullWindowDrag(true)
        perf.setMenuAnimations(true)
        perf.setDesktopComposition(true)

        val adv = bm.getAdvancedSettings()
        adv.setRedirectSound(1)      // 在远程播放声音
        adv.setRedirectMicrophone(false)
        adv.setConsoleMode(false)
        adv.setRedirectSDCard(connection.redirectStorage)  // /drive:sdcard 文件重定向

        events.onStatusChanged(SessionStatus.CONNECTING, null)
        state = GlobalApp.createSession(bm, appContext)
        state!!.setUIEventListener(this)
        LibFreeRDP.setEventListener(this)
        Thread {
            try {
                state!!.connect(appContext)
            } catch (e: Exception) {
                Log.e(TAG, "connect failed", e)
                events.onStatusChanged(SessionStatus.FAILED, e.message)
            }
        }.start()
    }

    /** 横屏自动分辨率：取屏幕长短边，控制在 1080p 级别保证流畅 */
    private fun autoResolution(): Pair<Int, Int> {
        val dm = appContext.resources.displayMetrics
        var long = maxOf(dm.widthPixels, dm.heightPixels)
        var short = minOf(dm.widthPixels, dm.heightPixels)
        if (long > 2560) { short = short * 2560 / long; long = 2560 }
        return long to short
    }

    fun disconnect() {
        state?.let { LibFreeRDP.disconnect(it.instance) }
    }

    fun shutdown() {
        state?.let { GlobalApp.freeSession(it.instance) }
        state = null
    }

    // ================= 视图 =================

    fun attachView(view: SessionView) {
        sessionView = view
        view.setSessionViewListener(this)
        state?.let { if (it.getSurface() != null && it.getSurface().bitmap != null) view.onSurfaceChange(it) }
        applyFitZoom()
    }

    /** 适配缩放：会话视图宽度撑满屏幕 */
    fun applyFitZoom(viewportWidth: Int = sessionView?.width ?: 0) {
        val b = bitmap ?: return
        val v = sessionView ?: return
        if (viewportWidth <= 0) return
        val fit = viewportWidth.toFloat() / b.width
        if (fit > 0f && fit <= 1.2f) v.setZoom(fit)
    }

    // ================= 键盘 =================

    fun toggleModifier(vk: Int) {
        if (vk in activeModifiers) {
            activeModifiers.remove(vk)
            processVirtualKey(vk, false)
        } else {
            activeModifiers.add(vk)
            processVirtualKey(vk, true)
        }
    }

    fun modifierOn(vk: Int) = vk in activeModifiers

    /** 普通按键：按下再抬起；若修饰键处于激活状态则作为组合键发送后自动复位 */
    fun pressKey(vk: Int) {
        processVirtualKey(vk, true)
        processVirtualKey(vk, false)
        clearModifiers()
    }

    /** 组合键，如 Ctrl+Alt+Del */
    fun sendCombo(vararg vks: Int) {
        vks.forEach { processVirtualKey(it, true) }
        for (i in vks.indices.reversed()) processVirtualKey(vks[i], false)
        clearModifiers()
    }

    fun clearModifiers() {
        activeModifiers.forEach { processVirtualKey(it, false) }
        activeModifiers.clear()
    }

    /** 硬件键盘 / 输入法按键事件入口 */
    fun handleKeyEvent(event: android.view.KeyEvent): Boolean {
        return keyboardMapper.processAndroidKeyEvent(event)
    }

    // ================= 剪贴板 =================

    fun pasteClipboardToRemote() {
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(appContext)?.toString()
        if (!text.isNullOrEmpty()) state?.let { LibFreeRDP.sendClipboardData(it.instance, text) }
    }

    private fun copyRemoteClipboard(data: String) {
        val clip = android.content.ClipData.newPlainText("rdp", data)
        clipboard.setPrimaryClip(clip)
    }

    // ================= LibFreeRDP.EventListener =================

    override fun OnPreConnect(instance: Long) {}

    override fun OnConnectionSuccess(instance: Long) {
        events.onStatusChanged(SessionStatus.CONNECTED, null)
    }

    override fun OnConnectionFailure(instance: Long) {
        events.onStatusChanged(SessionStatus.FAILED, "连接失败，请检查地址/账号/网络")
    }

    override fun OnDisconnecting(instance: Long) {}

    override fun OnDisconnected(instance: Long) {
        events.onStatusChanged(SessionStatus.DISCONNECTED, null)
    }

    // ================= LibFreeRDP.UIEventListener =================

    override fun OnSettingsChanged(width: Int, height: Int, bpp: Int) {}

    override fun OnAuthenticate(username: StringBuilder, domain: StringBuilder, password: StringBuilder): Boolean {
        username.append(connection.username)
        domain.append(connection.domain)
        password.append(connection.password)
        return true
    }

    override fun OnGatewayAuthenticate(username: StringBuilder, domain: StringBuilder, password: StringBuilder): Boolean {
        return false
    }

    override fun OnVerifiyCertificateEx(
        host: String, port: Long, commonName: String, subject: String,
        issuer: String, fingerprint: String, flags: Long
    ): Int {
        // 手机端选择信任（也可在此弹窗确认）
        return 1
    }

    override fun OnVerifyChangedCertificateEx(
        host: String, port: Long, commonName: String, subject: String, issuer: String,
        fingerprint: String, oldSubject: String, oldIssuer: String, oldFingerprint: String, flags: Long
    ): Int {
        return 1
    }

    override fun OnGraphicsUpdate(x: Int, y: Int, width: Int, height: Int) {
        state?.let { LibFreeRDP.updateGraphics(it.instance, bitmap!!, x, y, width, height) }
        sessionView?.addInvalidRegion(Rect(x, y, x + width, y + height))
        uiHandler.sendEmptyMessage(MSG_REFRESH)
    }

    override fun OnGraphicsResize(width: Int, height: Int, bpp: Int) {
        bitmap = Bitmap.createBitmap(width, height, if (bpp > 16) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565)
        state?.setSurface(android.graphics.drawable.BitmapDrawable(appContext.resources, bitmap))
        uiHandler.sendEmptyMessage(MSG_GRAPHICS_CHANGED)
        events.onGraphicsResized()
    }

    override fun OnRemoteClipboardChanged(data: String) {
        copyRemoteClipboard(data)
        events.onToast("远程剪贴板已复制到手机")
    }

    // ================= SessionView.SessionViewListener =================

    override fun onSessionViewBeginTouch() {}
    override fun onSessionViewEndTouch() {}

    override fun onSessionViewLeftTouch(x: Int, y: Int, down: Boolean) {
        state?.let { LibFreeRDP.sendCursorEvent(it.instance, x, y, Mouse.getLeftButtonEvent(appContext, down)) }
    }

    override fun onSessionViewRightTouch(x: Int, y: Int, down: Boolean) {
        state?.let { LibFreeRDP.sendCursorEvent(it.instance, x, y, Mouse.getRightButtonEvent(appContext, down)) }
    }

    override fun onSessionViewMove(x: Int, y: Int) {
        state?.let { LibFreeRDP.sendCursorEvent(it.instance, x, y, Mouse.getMoveEvent()) }
    }

    override fun onSessionViewScroll(down: Boolean) {
        state?.let { LibFreeRDP.sendCursorEvent(it.instance, 0, 0, Mouse.getScrollEvent(appContext, down)) }
    }

    // ================= KeyboardMapper.KeyProcessingListener =================

    override fun processVirtualKey(virtualKeyCode: Int, down: Boolean) {
        state?.let { LibFreeRDP.sendKeyEvent(it.instance, virtualKeyCode, down) }
    }

    override fun processUnicodeKey(unicodeKey: Int) {
        state?.let {
            LibFreeRDP.sendUnicodeKeyEvent(it.instance, unicodeKey, true)
            LibFreeRDP.sendUnicodeKeyEvent(it.instance, unicodeKey, false)
        }
    }

    override fun switchKeyboard(keyboardType: Int) {}

    override fun modifiersChanged() {}
}
