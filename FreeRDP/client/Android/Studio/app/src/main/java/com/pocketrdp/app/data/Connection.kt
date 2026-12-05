package com.pocketrdp.app.data

import android.content.Context

/** 一个 RDP 连接配置 */
data class Connection(
    val id: Long,
    var name: String,
    var host: String,
    var port: Int = 3389,
    var username: String,
    var password: String,
    var domain: String = "",
    var width: Int = 0,   // 0 = 自动（横屏适配）
    var height: Int = 0,
    var redirectStorage: Boolean = true   // 把手机存储映射为远程网络盘
)

/** 连接配置本地存储（Gson + SharedPreferences） */
class ConnectionStore(context: Context) {
    private val prefs = context.getSharedPreferences("pocketrdp", Context.MODE_PRIVATE)

    fun list(): MutableList<Connection> {
        val json = prefs.getString("connections", "[]") ?: "[]"
        return try {
            val type = com.google.gson.reflect.TypeToken.getParameterized(
                java.util.List::class.java, Connection::class.java).type
            com.google.gson.Gson().fromJson<MutableList<Connection>>(json, type)
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(connections: List<Connection>) {
        prefs.edit().putString("connections", com.google.gson.Gson().toJson(connections)).apply()
    }
}
