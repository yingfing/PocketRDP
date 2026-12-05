package com.pocketrdp.app.data

import android.content.Context
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Windows 端窗口助手（WinSnapAgent.ps1）返回的窗口信息 */
data class RemoteWindow(
    val hwnd: Long,
    val title: String,
    val pid: Long,
    val minimized: Boolean,
    val maximized: Boolean
)

/**
 * 与 Windows 端助手通信的客户端。
 * 助手是运行在 Windows 电脑上的 WinSnapAgent.ps1，提供窗口枚举与 2/4 分屏排列。
 */
class AgentClient(private val baseUrl: String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun url(path: String) = baseUrl.trimEnd('/') + path

    fun health(): String? = try {
        client.newCall(Request.Builder().url(url("/api/health")).build()).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    } catch (e: Exception) { null }

    fun listWindows(): List<RemoteWindow> {
        val body = client.newCall(Request.Builder().url(url("/api/windows")).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
            resp.body?.string() ?: throw Exception("空响应")
        }
        val root = JsonParser.parseString(body).asJsonObject
        if (root.get("ok").asBoolean == false) throw Exception(root.get("error")?.asString ?: "未知错误")
        val arr = root.getAsJsonArray("windows")
        return arr.map { w ->
            val o = w.asJsonObject
            RemoteWindow(
                hwnd = o.get("hwnd").asLong,
                title = o.get("title").asString,
                pid = o.get("pid").asLong,
                minimized = o.get("minimized").asBoolean,
                maximized = o.get("maximized").asBoolean
            )
        }
    }

    /** mode: "2h"=左右双屏, "2v"=上下双屏, "4"=四象限 */
    fun arrange(mode: String, hwnds: List<Long>): String {
        val json = """{"mode":"$mode","hwnds":[${hwnds.joinToString(",")}]}"""
        val req = Request.Builder().url(url("/api/arrange"))
            .post(json.toRequestBody("application/json".toMediaType())).build()
        return client.newCall(req).execute().use { it.body?.string() ?: "" }
    }

    fun focus(hwnd: Long): String {
        val req = Request.Builder().url(url("/api/focus"))
            .post("""{"hwnd":$hwnd}""".toRequestBody("application/json".toMediaType())).build()
        return client.newCall(req).execute().use { it.body?.string() ?: "" }
    }

    companion object {
        fun savedAddress(context: Context): String =
            context.getSharedPreferences("pocketrdp", Context.MODE_PRIVATE)
                .getString("agent_url", "") ?: ""

        fun saveAddress(context: Context, url: String) {
            context.getSharedPreferences("pocketrdp", Context.MODE_PRIVATE)
                .edit().putString("agent_url", url).apply()
        }
    }
}
