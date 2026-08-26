package com.aalter.liveagent.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aalter.liveagent.R
import com.aalter.liveagent.audio.AudioPreview
import com.aalter.liveagent.audio.VoiceRecorder
import com.aalter.liveagent.ui.AgentViewModel
import com.aalter.liveagent.ui.components.Hint
import com.aalter.liveagent.ui.components.InfoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** تبويب الصوت: تسخين النموذج + تجربة الصوت + تسجيل عينة صوتك ورفعها */
@Composable
fun VoiceScreen(vm: AgentViewModel) {
    val ui by vm.ui.collectAsState()
    val recording by vm.recording.collectAsState()
    val sampleReady by vm.sampleReady.collectAsState()
    val playing by vm.playing.collectAsState()
    val busy by vm.diagBusy.collectAsState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder(context) }
    val preview = remember { AudioPreview(context) }
    var sampleText by remember { mutableStateOf("مرحباً بكم في البث المباشر") }
    var status by remember { mutableStateOf("") }

    val micPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val started = recorder.start()
            vm.setRecording(started)
            status = if (started) "" else "⚠️ المايكروفون غير متاح"
        } else {
            status = "⚠️ ${context.getString(R.string.mic_permission)}"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        InfoCard(title = stringResource(R.string.voice_title)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.warmup() },
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.voice_warmup), fontSize = 13.sp) }

                OutlinedButton(
                    onClick = {
                        if (playing) {
                            preview.stop()
                            vm.setPlaying(false)
                        } else {
                            vm.setPlaying(true)
                            scope.launch {
                                val bytes = vm.tts(sampleText.ifBlank { "مرحباً بكم في البث المباشر" })
                                if (bytes != null) {
                                    val ok = withContext(Dispatchers.Main) {
                                        preview.play(bytes) { vm.setPlaying(false) }
                                    }
                                    if (!ok) {
                                        vm.setPlaying(false)
                                        status = "⚠️ ما قدرنا نشغّل المقطع"
                                    }
                                } else {
                                    vm.setPlaying(false)
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (playing) stringResource(R.string.voice_playing) else stringResource(R.string.voice_test),
                        fontSize = 13.sp
                    )
                }
            }

            OutlinedTextField(
                value = sampleText,
                onValueChange = { sampleText = it },
                label = { Text(stringResource(R.string.voice_test)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            )
            Hint(
                text = if (ui.agent.voiceOnline) {
                    "✅ ${stringResource(R.string.voice_label)}: " +
                        if (ui.agent.voiceEngine == "xtts") stringResource(R.string.voice_xtts) else ui.agent.voiceEngine
                } else {
                    "⚠️ ${stringResource(R.string.voice_off)} — شغّل npm run voice على الكمبيوتر"
                }
            )
        }

        InfoCard {
            Text(stringResource(R.string.voice_read_text), fontSize = 14.sp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (recording) {
                            val file = recorder.stop()
                            vm.setRecording(false)
                            vm.setSampleReady(file != null)
                            status = if (file != null) "👌 ${file.length() / 1024}KB جاهزة للرفع" else "⚠️ فشل التسجيل"
                        } else {
                            micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (recording) stringResource(R.string.voice_stop_rec) else stringResource(R.string.voice_record),
                        fontSize = 13.sp
                    )
                }

                OutlinedButton(
                    onClick = {
                        val file = recorder.stop()
                        if (file == null) return@OutlinedButton
                        vm.setSampleReady(false)
                        scope.launch {
                            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                            vm.uploadSample(bytes)
                            status = "⏫ ${context.getString(R.string.voice_uploaded)}"
                        }
                    },
                    enabled = sampleReady && !recording,
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.voice_upload), fontSize = 13.sp) }

                if (busy) CircularProgressIndicator(modifier = Modifier.padding(start = 4.dp))
            }

            if (recording) Hint(stringResource(R.string.voice_recording))
            if (status.isNotEmpty()) Hint(status)
            Hint(stringResource(R.string.voice_hint))
        }
    }
}
