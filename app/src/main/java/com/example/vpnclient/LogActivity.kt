package com.example.vpnclient

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.vpnclient.ui.Glass
import com.example.vpnclient.ui.GlassBackground
import java.io.File

class LogActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val file = File(filesDir, "box.log")
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var text by remember { mutableStateOf(readLog(file)) }
                GlassBackground {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(16.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Glass(shape = RoundedCornerShape(50), onClick = { finish() }) {
                                Text(
                                    "Назад",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Glass(shape = RoundedCornerShape(50), selected = true, onClick = { text = readLog(file) }) {
                                Text(
                                    "Обновить",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Glass(Modifier.fillMaxWidth().weight(1f), shape = RoundedCornerShape(22.dp)) {
                            SelectionContainer {
                                Text(
                                    text,
                                    color = Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun readLog(f: File): String =
    if (!f.exists()) "Журнал пуст. Подключись к VPN и открой снова."
    else f.readLines().takeLast(150).joinToString("\n").ifBlank { "Журнал пуст." }
