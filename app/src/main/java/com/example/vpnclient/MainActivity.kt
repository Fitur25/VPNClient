package com.example.vpnclient

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.vpnclient.parser.LinkParser

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                var text by remember { mutableStateOf("") }
                var result by remember { mutableStateOf("") }
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(24.dp)
                ) {
                    Text("VPN Client", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(16.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Вставь ссылку или конфиг") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        val list = LinkParser.parseMany(text)
                        result = if (list.isEmpty()) "Не распознано"
                        else list.joinToString("\n") {
                            "${it.protocol}: ${it.name} (${it.server}:${it.port})"
                        }
                    }) { Text("Импорт") }
                    Spacer(Modifier.height(12.dp))
                    Text(result)
                }
            }
        }
    }
}
