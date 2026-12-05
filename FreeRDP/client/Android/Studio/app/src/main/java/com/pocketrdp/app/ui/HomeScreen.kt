package com.pocketrdp.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import com.pocketrdp.app.MainActivity
import com.pocketrdp.app.data.AgentClient
import com.pocketrdp.app.data.Connection
import com.pocketrdp.app.data.ConnectionStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(activity: MainActivity) {
    val context = LocalContext.current
    val store = remember { ConnectionStore(context) }
    var connections by remember { mutableStateOf(store.list()) }
    var editing by remember { mutableStateOf<Connection?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showAgent by remember { mutableStateOf(false) }
    var agentUrl by remember { mutableStateOf(AgentClient.savedAddress(context)) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("口袋远程", color = MaterialTheme.colorScheme.onBackground) },
                actions = {
                    IconButton(onClick = { showAgent = true }) {
                        Icon(Icons.Filled.Settings, "窗口助手设置", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = null; showEditor = true },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("新建连接") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }
    ) { padding ->
        if (connections.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Computer, null, modifier = Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Text("还没有连接", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("点击右下角添加你的 Windows 电脑", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(connections, key = { it.id }) { conn ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        onClick = { activity.connect(conn) }
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Computer, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(conn.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text("${conn.host}:${conn.port} · ${conn.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { editing = conn; showEditor = true }) {
                                Icon(Icons.Filled.Edit, "编辑", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = {
                                connections.remove(conn); store.save(connections); connections = store.list()
                            }) {
                                Icon(Icons.Filled.Delete, "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    if (showEditor) {
        ConnectionEditor(
            initial = editing,
            onDismiss = { showEditor = false },
            onSave = { conn ->
                if (editing == null) connections.add(conn) else {
                    val idx = connections.indexOfFirst { it.id == conn.id }
                    if (idx >= 0) connections[idx] = conn
                }
                store.save(connections)
                connections = store.list()
                showEditor = false
            }
        )
    }

    if (showAgent) {
        AlertDialog(
            onDismissRequest = { showAgent = false },
            title = { Text("窗口助手（四分屏）") },
            text = {
                Column {
                    Text(
                        "在要连接的 Windows 电脑上运行 WinSnapAgent.ps1（已随 App 提供），\n" +
                        "然后在下方填入它显示的局域网地址。\n\n" +
                        "启用后可在会话中一键把远程窗口排成双屏 / 四象限。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = agentUrl,
                        onValueChange = { agentUrl = it },
                        label = { Text("助手地址 如 http://192.168.1.8:48952") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    var testResult by remember { mutableStateOf<String?>(null) }
                    OutlinedButton(onClick = {
                        testResult = try {
                            val c = AgentClient(agentUrl).health()
                            if (c != null) "✓ 已连接到助手" else "✗ 无法连接"
                        } catch (e: Exception) { "✗ ${e.message}" }
                    }) { Text("测试连接") }
                    testResult?.let { Text(it, color = if (it.startsWith("✓")) Color(0xFF5EEAD4) else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = { AgentClient.saveAddress(context, agentUrl); showAgent = false }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showAgent = false }) { Text("取消") } }
        )
    }
}

@Composable
fun ConnectionEditor(
    initial: Connection?,
    onDismiss: () -> Unit,
    onSave: (Connection) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: 3389).toString()) }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var domain by remember { mutableStateOf(initial?.domain ?: "") }
    var customRes by remember { mutableStateOf((initial?.width ?: 0) > 0) }
    var resW by remember { mutableStateOf((initial?.width ?: 1920).toString()) }
    var resH by remember { mutableStateOf((initial?.height ?: 1080).toString()) }
    var redirect by remember { mutableStateOf(initial?.redirectStorage ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建连接" else "编辑连接") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名称") }, singleLine = true)
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("主机地址") }, singleLine = true)
                OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("端口") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("用户名") }, singleLine = true)
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("密码") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                OutlinedTextField(value = domain, onValueChange = { domain = it }, label = { Text("域（可空）") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = customRes, onCheckedChange = { customRes = it })
                    Text("手动指定分辨率（默认自动适配横屏）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = redirect, onCheckedChange = { redirect = it })
                    Text("文件重定向（把手机存储映射到远程电脑）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (customRes) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = resW, onValueChange = { resW = it }, label = { Text("宽") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = resH, onValueChange = { resH = it }, label = { Text("高") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && host.isNotBlank() && username.isNotBlank(),
                onClick = {
                    onSave(
                        Connection(
                            id = initial?.id ?: System.currentTimeMillis(),
                            name = name.trim(), host = host.trim(),
                            port = port.toIntOrNull() ?: 3389,
                            username = username.trim(), password = password,
                            domain = domain.trim(),
                            width = if (customRes) resW.toIntOrNull() ?: 0 else 0,
                            height = if (customRes) resH.toIntOrNull() ?: 0 else 0,
                            redirectStorage = redirect
                        )
                    )
                }
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
