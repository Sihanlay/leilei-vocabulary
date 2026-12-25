package com.leilei.vocabulary.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.data.AppPreferences
import com.leilei.vocabulary.model.AdminDashboard
import com.leilei.vocabulary.ui.theme.LeileiColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(
    prefs: AppPreferences,
    apiClient: ApiClient,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = isSystemInDarkTheme()
    val okColor = if (isDark) LeileiColors.DarkFamiliar else LeileiColors.LightFamiliar
    val errColor = if (isDark) LeileiColors.DarkUnfamiliar else LeileiColors.LightUnfamiliar

    var dashboard by remember { mutableStateOf<AdminDashboard?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: 概览趋势, 1: 用户数据, 2: AI明细

    fun reload() {
        scope.launch {
            loading = true
            errorMessage = null
            try {
                dashboard = apiClient.fetchAdminDashboard()
            } catch (e: Exception) {
                errorMessage = e.message ?: "加载管理数据失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        reload()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("管理员控制台", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val url = prefs.serverUrl.trim().trimEnd('/') + "/admin"
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "打开网页版管理后台")
                    }
                    IconButton(onClick = { reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                }
            )
        }
    ) { padding ->
        if (loading && dashboard == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val data = dashboard
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!errorMessage.isNullOrBlank()) {
                item {
                    Text(errorMessage!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }

            if (data != null) {
                val ov = data.overview
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            KpiTile(
                                title = "注册用户",
                                value = ov.totalUsers.toString(),
                                sub = "VIP ${ov.vipUsers} · 今日活跃 ${ov.activeUsersToday}",
                                modifier = Modifier.weight(1f)
                            )
                            KpiTile(
                                title = "累计访问量",
                                value = ov.totalVisits.toString(),
                                sub = "今日 ${ov.todayVisits} PV / ${ov.todayUniqueIps} IP",
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            KpiTile(
                                title = "AI 调用量",
                                value = ov.totalAiCalls.toString(),
                                sub = "今日 ${ov.todayAiCalls} · 均耗时 ${ov.avgAiDurationMs}ms",
                                modifier = Modifier.weight(1f)
                            )
                            KpiTile(
                                title = "Tokens / 内容",
                                value = ov.totalAiTokens.toString(),
                                sub = "词 ${ov.totalWords} · 短文 ${ov.totalPassages}",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            label = { Text("趋势与访问") }
                        )
                        FilterChip(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            label = { Text("用户 (${data.users.size})") }
                        )
                        FilterChip(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            label = { Text("AI 调用") }
                        )
                    }
                }

                when (selectedTab) {
                    0 -> {
                        val recent7 = data.dailyTrend.takeLast(7)
                        val maxPv = (recent7.maxOfOrNull { it.pv } ?: 1L).coerceAtLeast(1L)
                        item {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("近 7 天访问与 AI 调用", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    recent7.forEach { pt ->
                                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(pt.day.takeLast(5), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                Text(
                                                    "${pt.pv} PV · ${pt.uv} IP · AI ${pt.aiCalls} 次 (${pt.aiTokens} tok)",
                                                    fontSize = 11.5.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            LinearProgressIndicator(
                                                progress = { (pt.pv.toFloat() / maxPv.toFloat()).coerceIn(0.02f, 1f) },
                                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("近 30 天接口访问热度", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    if (data.routes.isEmpty()) {
                                        Text("暂无新访问统计", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    } else {
                                        val maxRoute = (data.routes.maxOfOrNull { it.requests } ?: 1L).coerceAtLeast(1L)
                                        data.routes.forEach { rt ->
                                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(rt.routeGroup, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                                                    Text(
                                                        "${rt.requests} 次 · ${rt.avgMs}ms" + if (rt.errors > 0) " · 异常 ${rt.errors}" else "",
                                                        fontSize = 11.5.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                LinearProgressIndicator(
                                                    progress = { (rt.requests.toFloat() / maxRoute.toFloat()).coerceIn(0.02f, 1f) },
                                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp))
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        item {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val code = apiClient.adminCreateVipCode(days = 0)
                                            if (code.isNotBlank()) {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("vip_code", code))
                                                Toast.makeText(context, "已生成并复制永久 VIP 兑换码：$code", Toast.LENGTH_LONG).show()
                                            }
                                        } catch (e: Exception) {
                                            Toast.makeText(context, e.message ?: "生成失败", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("👑 生成一张永久 VIP 兑换码（自动复制）")
                            }
                        }

                        items(data.users, key = { it.id }) { u ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                u.email,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (u.isAdmin) {
                                                Surface(
                                                    shape = RoundedCornerShape(5.dp),
                                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                ) {
                                                    Text(
                                                        "管理员",
                                                        fontSize = 10.sp,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            if (u.isVip) {
                                                Surface(
                                                    shape = RoundedCornerShape(5.dp),
                                                    color = androidx.compose.ui.graphics.Color(0x26D49B2A)
                                                ) {
                                                    Text(
                                                        "👑 VIP",
                                                        fontSize = 10.sp,
                                                        color = androidx.compose.ui.graphics.Color(0xFFB37B12),
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }

                                        if (!u.isAdmin) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        try {
                                                            apiClient.adminSetUserVip(u.id, !u.isVip)
                                                            reload()
                                                        } catch (e: Exception) {
                                                            Toast.makeText(context, e.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) {
                                                Text(if (u.isVip) "取消VIP" else "开通VIP", fontSize = 11.5.sp)
                                            }
                                        }
                                    }
                                    Text(
                                        "词条 ${u.wordCount} (已解析 ${u.explainedCount}) · 短文 ${u.passageCount} 篇",
                                        fontSize = 12.5.sp
                                    )
                                    Text(
                                        "访问 ${u.visitCount} 次 · AI 调用 ${u.aiCallCount} 次 (${u.aiTokenCount} Tokens)",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "最近活跃：${formatTs(u.lastActiveAt)}" +
                                            if (u.lastIp.isNotBlank()) " · IP ${u.lastIp}" else "",
                                        fontSize = 11.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    2 -> {
                        if (data.recentAi.isEmpty()) {
                            item {
                                Text("暂无 AI 解析记录", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(data.recentAi, key = { it.id }) { log ->
                                val isErr = log.status == "error"
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                log.wordText,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = (if (isErr) errColor else okColor).copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    if (isErr) "失败" else if (log.model == "historical") "历史" else "成功",
                                                    fontSize = 10.5.sp,
                                                    color = if (isErr) errColor else okColor,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            "${log.userEmail} · ${formatTs(log.createdAt)}",
                                            fontSize = 11.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "Tokens: ${if (log.totalTokens > 0) "${log.promptTokens}+${log.completionTokens}=${log.totalTokens}" else "-"} · 耗时: ${if (log.durationMs > 0) "${log.durationMs}ms" else "-"}",
                                            fontSize = 11.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (log.errorMessage.isNotBlank()) {
                                            Text(log.errorMessage, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiTile(
    title: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(title, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium)
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(sub, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun formatTs(ms: Long): String {
    if (ms <= 0L) return "-"
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ms))
    }.getOrDefault("-")
}
