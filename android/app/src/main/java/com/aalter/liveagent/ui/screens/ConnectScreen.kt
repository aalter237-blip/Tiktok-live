package com.aalter.liveagent.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aalter.liveagent.R
import com.aalter.liveagent.ui.AgentViewModel
import com.aalter.liveagent.ui.components.Hint
import com.aalter.liveagent.ui.components.InfoCard
import com.aalter.liveagent.ui.components.StatusPill

/** تبويب الخادم: ربط التطبيق بالكمبيوتر (يدوياً أو بالاكتشاف التلقائي) */
@Composable
fun ConnectScreen(vm: AgentViewModel) {
    val ui by vm.ui.collectAsState()
    val discovering by vm.discovering.collectAsState()
    val found by vm.foundServers.collectAsState()

    var url by remember { mutableStateOf(vm.savedUrl) }
    var pin by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        InfoCard(title = stringResource(R.string.connect_title)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    text = when {
                        ui.socketConnected -> stringResource(R.string.status_connected)
                        ui.connecting -> stringResource(R.string.status_connecting)
                        else -> stringResource(R.string.status_disconnected)
                    },
                    ok = ui.socketConnected,
                    neutral = !ui.socketConnected && !ui.connecting
                )
                if (ui.agent.authRequired) {
                    StatusPill(text = "🔐 DASHBOARD_PIN", ok = false)
                }
            }

            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.server_url)) },
                placeholder = { Text("http://192.168.1.20:8080") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
            )

            OutlinedTextField(
                value = pin,
                onValueChange = { pin = it },
                label = { Text(stringResource(R.string.pin_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        vm.connect(url.trim(), pin.trim()) { ok, msg -> note = if (ok) "" else msg }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.btn_connect)) }

                OutlinedButton(
                    onClick = {
                        vm.disconnect()
                        note = ""
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.btn_disconnect)) }
            }

            Hint(stringResource(R.string.connect_hint))
            Hint(stringResource(R.string.discover_hint))
            if (note.isNotEmpty()) Hint("⚠️ $note")
            if (ui.lastError.isNotEmpty()) Hint("⚠️ ${ui.lastError}")
        }

        InfoCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(onClick = { vm.discover() }, enabled = !discovering) {
                    Text(stringResource(R.string.btn_discover))
                }
                if (discovering) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.discovering), fontSize = 13.sp)
                }
            }

            found.forEach { info ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(info.url, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = if (info.pinRequired) stringResource(R.string.pin_required_note) else info.name,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = {
                        url = info.url
                        vm.pickServer(info)
                    }) { Text(stringResource(R.string.btn_connect)) }
                }
            }

            if (!discovering && found.isEmpty()) Hint(stringResource(R.string.no_server_found))
            if (found.isNotEmpty()) Hint(stringResource(R.string.server_found))
        }
    }
}
