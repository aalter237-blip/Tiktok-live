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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aalter.liveagent.R
import com.aalter.liveagent.data.FeedItem
import com.aalter.liveagent.ui.AgentViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale("ar"))

/** تبويب التدفق الحي: تعليقات وهدايا وفولو وردود الوكيل لحظة بلحظة */
@Composable
fun FeedScreen(vm: AgentViewModel) {
    val all by vm.feedNewestFirst.collectAsState()
    var filter by remember { mutableStateOf("all") }

    val filtered = remember(all, filter) {
        when (filter) {
            "chat" -> all.filter { it.kind == "chat" }
            "reply" -> all.filter { it.kind == "reply" }
            "events" -> all.filter { it.kind != "chat" && it.kind != "reply" }
            else -> all
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterButton(label = stringResource(R.string.feed_filter_all), selected = filter == "all") { filter = "all" }
            FilterButton(label = stringResource(R.string.feed_filter_chat), selected = filter == "chat") { filter = "chat" }
            FilterButton(label = stringResource(R.string.feed_filter_reply), selected = filter == "reply") { filter = "reply" }
            FilterButton(label = stringResource(R.string.feed_filter_events), selected = filter == "events") { filter = "events" }
            OutlinedButton(onClick = { vm.clearFeed() }) {
                Text("🗑", fontSize = 12.sp)
            }
        }

        if (filtered.isEmpty()) {
            Text(
                text = stringResource(R.string.feed_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 24.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filtered, key = { it.id }) { item ->
                    FeedRow(item)
                }
            }
        }
    }
}

@Composable
private fun FilterButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        androidx.compose.material3.Button(onClick = onClick) { Text(label, fontSize = 12.sp) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label, fontSize = 12.sp) }
    }
}

@Composable
private fun FeedRow(item: FeedItem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (item.kind == "reply") {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Row(modifier = Modifier.padding(10.dp)) {
            Text(text = item.emoji, fontSize = 16.sp, modifier = Modifier.padding(end = 8.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (item.who.isNotEmpty()) {
                    Text(
                        text = item.who,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(text = item.text, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                val meta = listOf(item.meta, TIME_FORMAT.format(Date(item.ts))).filter { it.isNotEmpty() }
                    .joinToString(" · ")
                Text(text = meta, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
