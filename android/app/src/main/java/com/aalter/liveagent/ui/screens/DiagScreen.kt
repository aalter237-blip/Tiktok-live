package com.aalter.liveagent.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aalter.liveagent.R
import com.aalter.liveagent.ui.AgentViewModel
import com.aalter.liveagent.ui.components.Hint
import com.aalter.liveagent.ui.components.InfoCard

/** تبويب التشخيص: نفس الاختبارات الحقيقية الموجودة في لوحة التحكم */
@Composable
fun DiagScreen(vm: AgentViewModel) {
    val lines by vm.diagLines.collectAsState()
    val busy by vm.diagBusy.collectAsState()
    val ui by vm.ui.collectAsState()

    var username by remember { mutableStateOf(vm.savedUser) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
    ) {
        InfoCard(title = stringResource(R.string.diag_title)) {
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.tiktok_user)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = { vm.tiktokTest(username.trim()) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.diag_tiktok), fontSize = 12.sp)
                }
                OutlinedButton(onClick = { vm.brainTest() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.diag_brain), fontSize = 12.sp)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { vm.loadLogs() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.diag_logs), fontSize = 12.sp)
                }
                OutlinedButton(onClick = { vm.warmup() }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.voice_warmup), fontSize = 12.sp)
                }
                OutlinedButton(onClick = { vm.clearDiag() }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.feed_clear), fontSize = 12.sp)
                }
            }
            if (busy) {
                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.running), fontSize = 13.sp)
                }
            }
            Hint(
                text = if (ui.serverOnline) {
                    stringResource(R.string.status_connected)
                } else {
                    stringResource(R.string.err_network)
                }
            )
        }

        if (lines.isEmpty()) {
            Text(
                text = stringResource(R.string.diag_run),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 16.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
            ) {
                items(lines) { line ->
                    Text(
                        text = line,
                        fontSize = 14.sp,
                        color = if (line.startsWith("❌")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}
