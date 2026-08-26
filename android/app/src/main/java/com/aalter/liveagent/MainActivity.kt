package com.aalter.liveagent

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aalter.liveagent.data.UiState
import com.aalter.liveagent.service.LiveService
import com.aalter.liveagent.ui.AgentViewModel
import com.aalter.liveagent.ui.screens.ConnectScreen
import com.aalter.liveagent.ui.screens.ControlScreen
import com.aalter.liveagent.ui.screens.DiagScreen
import com.aalter.liveagent.ui.screens.FeedScreen
import com.aalter.liveagent.ui.screens.VoiceScreen
import com.aalter.liveagent.ui.theme.LiveAgentTheme

/**
 * تطبيق أندرويد «وكيل اللايف» — جهاز تحكم عن بعد بالوكيل الذي يعمل على كمبيوترك:
 * تشغيل/إيقاف، كتم، حدود، سياق المتجر، تدفق حي، تسجيل عينة الصوت، وتشخيص حقيقي.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = AppContainer.repository(applicationContext)

        setContent {
            LiveAgentTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        val vm: AgentViewModel = viewModel()
                        RootScreen(vm)
                    }
                }
            }
        }

        // نعيد الاتصال تلقائياً إذا كان عنوان الخادم محفوظاً
        if (repo.hasServer) repo.connect()
        if (repo.prefs.keepAlive) LiveService.start(this)
    }
}

@Composable
private fun RootScreen(vm: AgentViewModel) {
    var tab by rememberSaveable { mutableStateOf(if (vm.savedUrl.isBlank()) 4 else 0) }
    val ui by vm.ui.collectAsState()

    val notificationPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* الرفض لا يمنع الاستخدام — فقط يخفي إشعار الحالة */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { Header() },
        bottomBar = { Tabs(selected = tab, onSelect = { tab = it }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (ui.lastError.isNotEmpty() && !ui.serverOnline) {
                Text(
                    text = "⚠️ ${ui.lastError}",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }
            when (tab) {
                0 -> ControlScreen(vm)
                1 -> FeedScreen(vm)
                2 -> VoiceScreen(vm)
                3 -> DiagScreen(vm)
                else -> ConnectScreen(vm)
            }
        }
    }
}

@Composable
private fun Header() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)
    ) {
        Text(
            text = "🎙️ " + stringResource(R.string.app_name),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = stringResource(R.string.app_tagline),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Tabs(selected: Int, onSelect: (Int) -> Unit) {
    val titles = listOf(
        R.string.tab_control,
        R.string.tab_feed,
        R.string.tab_voice,
        R.string.tab_diag,
        R.string.tab_connect
    )
    val icons = listOf("🎛️", "📡", "🎙️", "🧪", "🔌")

    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        titles.forEachIndexed { index, titleRes ->
            NavigationBarItem(
                selected = selected == index,
                onClick = { onSelect(index) },
                icon = { Text(icons[index], fontSize = 18.sp) },
                label = { Text(stringResource(titleRes), fontSize = 11.sp) }
            )
        }
    }
}
