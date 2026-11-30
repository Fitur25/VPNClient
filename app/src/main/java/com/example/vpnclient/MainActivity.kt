package com.example.vpnclient

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.vpnclient.data.Store
import com.example.vpnclient.model.ParsedProfile
import com.example.vpnclient.model.Protocol
import com.example.vpnclient.parser.LinkParser
import com.example.vpnclient.parser.SubscriptionFetcher
import com.example.vpnclient.ui.Glass
import com.example.vpnclient.ui.GlassBackground
import com.example.vpnclient.ui.Orb
import com.example.vpnclient.vpn.ConfigBuilder
import com.example.vpnclient.vpn.FtrVpnService
import com.example.vpnclient.vpn.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val store = Store(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { App(store) }
        }
    }
}

private fun protoColor(p: Protocol): Color = when (p) {
    Protocol.VLESS -> Color(0xFF8E7CFF)
    Protocol.VMESS -> Color(0xFF4DB8FF)
    Protocol.TROJAN -> Color(0xFFFF6B9D)
    Protocol.SHADOWSOCKS -> Color(0xFF7CFFB2)
    Protocol.WIREGUARD -> Color(0xFFFFC857)
    Protocol.RAW_JSON -> Color(0xFFB0B0C0)
}

@Composable
fun App(store: Store) {
    val profiles = remember {
        mutableStateListOf<ParsedProfile>().apply {
            addAll(store.loadRaws().mapNotNull { LinkParser.parse(it) })
        }
    }
    var selected by remember {
        mutableIntStateOf(store.selected.coerceIn(0, maxOf(profiles.size - 1, 0)))
    }
    var input by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var subUrl by remember { mutableStateOf(store.subUrl) }
    val scope = rememberCoroutineScope()

    val context = LocalContext.current
    val vpnStatus by VpnState.status.collectAsState()
    val vpnError by VpnState.error.collectAsState()

    fun persist() {
        store.saveRaws(profiles.map { it.raw })
        store.selected = selected
    }

    fun startVpn() {
        val p = profiles.getOrNull(selected)
        if (p == null) {
            status = "Сначала добавь сервер"
            return
        }
        val cfg = try {
            ConfigBuilder.build(p)
        } catch (e: Exception) {
            status = "Ошибка конфига: ${e.message}"
            return
        }
        val i = Intent(context, FtrVpnService::class.java)
            .setAction(FtrVpnService.ACTION_START)
            .putExtra(FtrVpnService.EXTRA_CONFIG, cfg)
        context.startService(i)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == Activity.RESULT_OK) startVpn()
        else status = "Разрешение на VPN не выдано"
    }

    fun toggle() {
        if (vpnStatus != VpnState.Status.Disconnected) {
            context.startService(
                Intent(context, FtrVpnService::class.java).setAction(FtrVpnService.ACTION_STOP)
            )
            return
        }
        val prep = VpnService.prepare(context)
        if (prep != null) permLauncher.launch(prep) else startVpn()
    }

    fun fetchSub(url: String) {
        loading = true
        VpnState.error.value = ""
        status = "Загрузка…"
        scope.launch {
            try {
                val body = withContext(Dispatchers.IO) { SubscriptionFetcher.fetch(url) }
                val list = LinkParser.parseMany(body)
                if (list.isEmpty()) {
                    status = "В подписке ничего не распознано"
                } else {
                    profiles.clear()
                    profiles.addAll(list)
                    selected = selected.coerceIn(0, list.size - 1)
                    store.subUrl = url
                    subUrl = url
                    persist()
                    status = "Загружено серверов: ${list.size}"
                }
            } catch (e: Exception) {
                status = "Ошибка: ${e.message}"
            }
            loading = false
        }
    }

    fun add() {
        val s = input.trim()
        if (s.isEmpty()) return
        VpnState.error.value = ""
        if (s.startsWith("http://") || s.startsWith("https://")) {
            fetchSub(s)
        } else {
            val list = LinkParser.parseMany(s).filter { n -> profiles.none { it.raw == n.raw } }
            if (list.isEmpty()) {
                status = "Не распознано или уже добавлено"
            } else {
                profiles.addAll(list)
                persist()
                status = "Добавлено: ${list.size}"
            }
        }
        input = ""
    }

    fun remove(i: Int) {
        profiles.removeAt(i)
        if (selected >= profiles.size) selected = maxOf(profiles.size - 1, 0)
        persist()
    }

    val current = profiles.getOrNull(selected)
    val connected = vpnStatus == VpnState.Status.Connected
    val statusLine = when {
        vpnStatus == VpnState.Status.Connecting -> "Подключение…"
        connected -> "Подключено"
        vpnError.isNotEmpty() -> "Ошибка: $vpnError"
        else -> status
    }

    GlassBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            Text(
                "FT-R",
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 6.sp,
                modifier = Modifier.clickable {
                    context.startActivity(Intent(context, LogActivity::class.java))
                }
            )
            Text(
                current?.name ?: "Сервер не выбран",
                color = Color.White.copy(0.6f),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Box(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (connected) {
                    Box(
                        Modifier
                            .size(270.dp)
                            .background(
                                Brush.radialGradient(listOf(Color(0x667CFFB2), Color.Transparent)),
                                CircleShape
                            )
                    )
                }
                Orb(onClick = { toggle() })
            }
            if (statusLine.isNotEmpty()) {
                Text(
                    statusLine,
                    color = if (connected) Color(0xFF7CFFB2) else Color.White.copy(0.7f),
                    fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Spacer(Modifier.height(8.dp))
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Серверы · ${profiles.size}",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (subUrl.isNotBlank()) {
                    Glass(
                        shape = RoundedCornerShape(50),
                        onClick = { if (!loading) fetchSub(subUrl) }
                    ) {
                        Text(
                            "Обновить",
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(profiles) { i, p ->
                    val isSel = i == selected
                    Glass(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        selected = isSel,
                        onClick = {
                            selected = i
                            persist()
                            if (vpnStatus != VpnState.Status.Disconnected) startVpn()
                        }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(protoColor(p.protocol).copy(0.25f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    p.protocol.name,
                                    color = protoColor(p.protocol),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    p.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${p.server}:${p.port}",
                                    color = Color.White.copy(0.5f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isSel) {
                                Box(
                                    Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF7CFFB2))
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                "✕",
                                color = Color.White.copy(0.45f),
                                fontSize = 16.sp,
                                modifier = Modifier
                                    .clickable { remove(i) }
                                    .padding(6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Glass(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                Row(
                    Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (input.isEmpty()) {
                                Text(
                                    "Ссылка, подписка или конфиг",
                                    color = Color.White.copy(0.4f),
                                    fontSize = 15.sp
                                )
                            }
                            inner()
                        }
                    )
                    Glass(
                        shape = RoundedCornerShape(50),
                        selected = true,
                        onClick = { if (!loading) add() }
                    ) {
                        Text(
                            "Добавить",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
