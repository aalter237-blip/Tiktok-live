package com.aalter.liveagent.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aalter.liveagent.R
import com.aalter.liveagent.service.LiveService
import com.aalter.liveagent.ui.AgentViewModel
import com.aalter.liveagent.ui.components.Hint
import com.aalter.liveagent.ui.components.InfoCard
import com.aalter.liveagent.ui.components.StatRow
import com.aalter.liveagent.ui.components.StatusPill
import org.json.JSONArray
import org.json.JSONObject

private val DIALECTS = listOf("خليجي", "مصري", "شامي", "عراقي", "مغربي", "عامية بيضاء")

/** تبويب التحكم: تشغيل/إيقاف + كتم + حدود + سياق المتجر */
@Composable
fun ControlScreen(vm: AgentViewModel) {
    val ui by vm.ui.collectAsState()
    val agent = ui.agent
    val context = LocalContext.current

    var user by remember { mutableStateOf(vm.savedUser) }
    var cooldown by remember { mutableStateOf(4f) }
    var maxMin by remember { mutableStateOf(12f) }
    var product by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var seller by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var banned by remember { mutableStateOf("") }
    var dialect by remember { mutableStateOf("خليجي") }
    var loaded by remember { mutableStateOf(false) }
    var keepAlive by remember { mutableStateOf(vm.keepAlive) }
    var savedNote by remember { mutableStateOf("") }

    LaunchedEffect(ui.config) {
        val c = ui.config
        if (c.length() > 0 && !loaded) {
            loaded = true
            val savedUser = c.optJSONObject("tiktok")?.optString("username", "") ?: ""
            if (savedUser.isNotEmpty()) user = savedUser
            val limits = c.optJSONObject("limits")
            cooldown = (limits?.optInt("cooldown_sec", 4) ?: 4).toFloat()
            maxMin = (limits?.optInt("max_replies_per_min", 12) ?: 12).toFloat()
            val ag = c.optJSONObject("agent")
            seller = ag?.optString("seller_name", "") ?: ""
            dialect = ag?.optString("dialect", "خليجي") ?: "خليجي"
            val prod = ag?.optJSONObject("product")
            product = prod?.optString("name", "") ?: ""
            price = prod?.optString("price", "") ?: ""
            link = prod?.optString("link", "") ?: ""
            notes = prod?.optString("notes", "") ?: ""
            val words = c.optJSONObject("filters")?.optJSONArray("banned_words")
            if (words != null) {
                val sb = StringBuilder()
                for (i in 0 until words.length()) sb.append(words.optString(i)).append('\n')
                banned = sb.toString()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        // ── الحالة ──
        InfoCard {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    text = if (agent.running) stringResource(R.string.agent_on) else stringResource(R.string.agent_off),
                    ok = agent.running
                )
                StatusPill(
                    text = when {
                        agent.connected -> stringResource(R.string.tiktok_connected) + " @" + agent.username
                        agent.running -> stringResource(R.string.tiktok_retry)
                        else -> stringResource(R.string.tiktok_off)
                    },
                    ok = agent.connected,
                    neutral = !agent.connected && !agent.running
                )
            }
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusPill(
                    text = stringResource(R.string.brain_label) + ": " + agent.brainProvider,
                    ok = agent.brainProvider != "unknown",
                    neutral = true
                )
                StatusPill(
                    text = stringResource(R.string.voice_label) + ": " +
                        if (agent.voiceOnline) {
                            if (agent.voiceEngine == "xtts") stringResource(R.string.voice_xtts) else agent.voiceEngine
                        } else stringResource(R.string.voice_off),
                    ok = agent.voiceOnline
                )
                if (agent.muted) StatusPill(text = "🔇", ok = false)
                if (agent.paused) StatusPill(text = "⏸️", ok = false)
            }

            StatRow(
                items = listOf(
                    agent.events.toString() to stringResource(R.string.stat_events),
                    agent.replies.toString() to stringResource(R.string.stat_replies),
                    agent.spoken.toString() to stringResource(R.string.stat_spoken),
                    agent.blocked.toString() to stringResource(R.string.stat_blocked),
                    agent.queue.toString() to stringResource(R.string.stat_queue),
                    agent.likes.toString() to stringResource(R.string.stat_likes)
                )
            )
        }

        // ── التشغيل ──
        InfoCard {
            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text(stringResource(R.string.tiktok_user)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (agent.running) {
                    Button(onClick = { vm.stop() }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.btn_stop))
                    }
                } else {
                    Button(onClick = { vm.start(user.trim()) }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.btn_start))
                    }
                }
                OutlinedButton(onClick = { vm.toggleMute(agent) }, modifier = Modifier.weight(1f)) {
                    Text(if (agent.muted) stringResource(R.string.btn_unmute) else stringResource(R.string.btn_mute))
                }
                OutlinedButton(onClick = { vm.togglePause(agent) }, modifier = Modifier.weight(1f)) {
                    Text(if (agent.paused) stringResource(R.string.btn_resume) else stringResource(R.string.btn_pause))
                }
            }
            if (ui.lastError.isNotEmpty()) Hint("⚠️ ${ui.lastError}")
        }

        // ── الحدود ──
        InfoCard(title = stringResource(R.string.limits_title)) {
            Text(
                text = "${stringResource(R.string.cooldown_label)}: ${cooldown.toInt()} ${stringResource(R.string.seconds)}",
                fontSize = 14.sp
            )
            Slider(
                value = cooldown,
                onValueChange = { cooldown = it },
                valueRange = 1f..20f,
                steps = 18,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "${stringResource(R.string.maxmin_label)}: ${maxMin.toInt()} ${stringResource(R.string.per_min)}",
                fontSize = 14.sp
            )
            Slider(
                value = maxMin,
                onValueChange = { maxMin = it },
                valueRange = 1f..30f,
                steps = 28,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // ── البقاء متصلاً ──
        InfoCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.keep_alive_title), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Hint(stringResource(R.string.keep_alive_hint))
                }
                Switch(
                    checked = keepAlive,
                    onCheckedChange = { enabled ->
                        keepAlive = enabled
                        vm.setKeepAlive(enabled)
                        if (enabled) LiveService.start(context) else LiveService.stop(context)
                    }
                )
            }
        }

        // ── سياق المتجر ──
        InfoCard(title = stringResource(R.string.store_title)) {
            OutlinedTextField(
                value = product,
                onValueChange = { product = it },
                label = { Text(stringResource(R.string.product_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = price,
                onValueChange = { price = it },
                label = { Text(stringResource(R.string.price)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
            OutlinedTextField(
                value = link,
                onValueChange = { link = it },
                label = { Text(stringResource(R.string.link)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
            OutlinedTextField(
                value = seller,
                onValueChange = { seller = it },
                label = { Text(stringResource(R.string.seller)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text(stringResource(R.string.notes)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )

            Text(
                text = stringResource(R.string.dialect),
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
            )
            DIALECTS.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowItems.forEach { option ->
                        val selected = option == dialect
                        if (selected) {
                            Button(onClick = { dialect = option }, modifier = Modifier.weight(1f)) {
                                Text(option, fontSize = 13.sp)
                            }
                        } else {
                            OutlinedButton(onClick = { dialect = option }, modifier = Modifier.weight(1f)) {
                                Text(option, fontSize = 13.sp)
                            }
                        }
                    }
                    if (rowItems.size == 1) Column(modifier = Modifier.weight(1f)) {}
                }
            }
        }

        // ── الفلاتر ──
        InfoCard(title = stringResource(R.string.banned_title)) {
            OutlinedTextField(
                value = banned,
                onValueChange = { banned = it },
                label = { Text(stringResource(R.string.banned_title)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                minLines = 4
            )
            Hint(stringResource(R.string.banned_hint))
        }

        Button(
            onClick = {
                val words = ArrayList<String>()
                banned.split('\n').forEach { w ->
                    val t = w.trim()
                    if (t.isNotEmpty()) words.add(t)
                }
                val patch = JSONObject()
                    .put("tiktok", JSONObject().put("username", user.trim()))
                    .put(
                        "limits",
                        JSONObject()
                            .put("cooldown_sec", cooldown.toInt())
                            .put("max_replies_per_min", maxMin.toInt())
                    )
                    .put(
                        "agent",
                        JSONObject()
                            .put("seller_name", seller.trim())
                            .put("dialect", dialect)
                            .put(
                                "product",
                                JSONObject()
                                    .put("name", product.trim())
                                    .put("price", price.trim())
                                    .put("link", link.trim())
                                    .put("notes", notes.trim())
                            )
                    )
                    .put("filters", JSONObject().put("banned_words", JSONArray(words)))
                vm.saveConfig(patch)
                savedNote = "saved"
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 20.dp)
        ) {
            Text(stringResource(R.string.btn_save))
        }

        if (savedNote.isNotEmpty() && !ui.busy) {
            Text(
                text = stringResource(R.string.saved_ok),
                color = MaterialTheme.colorScheme.primary,
                fontSize = 14.sp,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        }
    }
}
