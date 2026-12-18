package com.tilak.aibuildchat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private data class ChatMessage(val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BuildChatScreen() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuildChatScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("chat_history", 0) }
    fun loadHistory(): List<ChatMessage> {
        val result = mutableListOf<ChatMessage>()
        try {
            val arr = JSONArray(prefs.getString("messages", "[]"))
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                result.add(ChatMessage(item.getString("text"), item.getBoolean("user")))
            }
        } catch (_: Exception) { }
        return result
    }
    var messages by remember { mutableStateOf(loadHistory().ifEmpty {
        listOf(ChatMessage("नमस्ते Tilak! मैं AI BUILD CHAT हूँ। बताओ, क्या बनाना है? अपना डिजाइन या ऐप का आइडिया यहाँ लिखो।", false))
    }) }
    var input by remember { mutableStateOf("") }
    var buildState by remember { mutableStateOf("अभी कोई बिल्ड नहीं चला") }

    fun save() {
        val arr = JSONArray()
        messages.forEach { msg -> arr.put(JSONObject().put("text", msg.text).put("user", msg.fromUser)) }
        prefs.edit().putString("messages", arr.toString()).apply()
    }
    fun send() {
        val prompt = input.trim()
        if (prompt.isEmpty()) return
        messages = messages + ChatMessage(prompt, true) +
            ChatMessage("तुम्हारा निर्देश चैट में सेव हो गया। कोड बनाने के लिए Codex को इस प्रोजेक्ट पर चलाना होगा। APK बिल्ड GitHub Actions से बनेगा; बिल्ड पूरा होने पर उसका APK आर्टिफैक्ट GitHub में मिलेगा। इस ऐप में अभी AI/API कनेक्शन नहीं है, इसलिए मैं अपने-आप कोड जनरेट होने का झूठा दावा नहीं करूँगा।", false)
        input = ""
        save()
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF65D6FF), background = Color(0xFF080D18),
        surface = Color(0xFF111B2C), onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(containerColor = Color(0xFF080D18), topBar = {
            TopAppBar(
                title = { Column {
                    Text("AI BUILD CHAT", fontWeight = FontWeight.Black, fontSize = 19.sp)
                    Text("Tilak • Redmi Android", color = Color(0xFF91A9C5), fontSize = 11.sp)
                } },
                navigationIcon = { Icon(Icons.Default.SmartToy, null, tint = Color(0xFF65D6FF), modifier = Modifier.padding(start = 14.dp).size(28.dp)) },
                actions = {
                    IconButton(onClick = { messages = listOf(ChatMessage("नई चैट शुरू हुई। पुरानी चैट फोन में सुरक्षित है।", false)); save() }) {
                        Icon(Icons.Default.Add, "New chat", tint = Color.White)
                    }
                    IconButton(onClick = { messages = loadHistory() }) { Icon(Icons.Default.History, "History", tint = Color.White) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0D1626), titleContentColor = Color.White)
            )
        }, bottomBar = {
            Column(Modifier.fillMaxWidth().background(Color(0xFF0D1626)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Box(Modifier.weight(1f).background(Color(0xFF17243A), RoundedCornerShape(24.dp)).padding(horizontal = 16.dp, vertical = 13.dp)) {
                        if (input.isEmpty()) Text("ऐप या डिजाइन लिखो...", color = Color(0xFF8295AE))
                        BasicTextField(
                            value = input, onValueChange = { input = it }, modifier = Modifier.fillMaxWidth(),
                            textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 15.sp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send() })
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { send() }, modifier = Modifier.size(48.dp).background(Color(0xFF29B6F6), CircleShape)) {
                        Icon(Icons.Default.ArrowUpward, "Send", tint = Color(0xFF06111D))
                    }
                }
                Text("चैट फोन में सेव होती है • APK बिल्ड स्टेटस नीचे", color = Color(0xFF8295AE), fontSize = 10.sp, modifier = Modifier.padding(start = 8.dp, top = 7.dp))
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                Card(Modifier.fillMaxWidth().padding(12.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF11243A)), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Build, null, tint = Color(0xFF65D6FF))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("BUILD STATUS", color = Color(0xFF65D6FF), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(buildState, color = Color.White, fontSize = 13.sp)
                        }
                        Text("GITHUB", color = Color(0xFF9BB2CD), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), contentPadding = PaddingValues(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(messages) { msg ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start) {
                            Surface(color = if (msg.fromUser) Color(0xFF164D70) else Color(0xFF172338), shape = RoundedCornerShape(18.dp), modifier = Modifier.widthIn(max = 310.dp)) {
                                Text(msg.text, Modifier.padding(14.dp), color = Color.White, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
