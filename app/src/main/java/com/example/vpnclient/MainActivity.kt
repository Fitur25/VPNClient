package com.example.vpnclient

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.vpnclient.model.ParsedProfile
import com.example.vpnclient.parser.LinkParser
import com.example.vpnclient.parser.SubscriptionFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                var text by remember { mutableStateOf("") }
                var result by remember { mutableStateOf("") }
                var loading by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()

                fun show(list: List<ParsedProfile>): String =
                    if (list.isEmpty()) "Не распознано"
                    else "Найдено: ${list.size}\n\n" + list.joinToString("\n") {
                        "${it.protocol}: ${it.name} (${it.server}:${it.port})"
                    }

                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(24.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text("VPN Client", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Ссылка, подписка или конфиг") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        enabled = !loading,
                        onClick = {
                            val input = text.trim()
                            if (input.startsWith("http://") || input.startsWith("https://")) {
                                loading = true
                                result = "Загрузка..."
                                scope.launch {
                                    result = try {
                                        val body = withContext(Dispatchers.IO) {
                                            SubscriptionFetcher.fetch(input)
                                        }
                                        show(LinkParser.parseMany(body))
                                    } catch (e: Exception) {
                                        "Ошибка: ${e.message}"
                                    }
                                    loading = false
                                }
                            } else {
                                result = show(LinkParser.parseMany(input))
                            }
                        }
                    ) { Text("Импорт") }
                    Spacer(Modifier.height(12.dp))
                    Text(result)
                }
            }
        }
    }
}
