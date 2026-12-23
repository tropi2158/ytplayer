package com.example.ytplaylist

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** 소리 창에서 여는 창들: "stems" AI 반주, "phone" 이어폰 보정, "ear" 내 귀에 맞추기 */
object SoundUi { var open by mutableStateOf<String?>(null) }

@Composable
fun SoundWindows(vm: MainViewModel) {
    val close = { SoundUi.open = null }
    when (SoundUi.open) { "stems" -> StemSheet(vm, close); "phone" -> EarphoneSheet(close); "ear" -> EarSheet(vm, close); "list" -> StemListSheet(vm, close) }
}

@Composable
private fun Title(t: String, d: String) {
    Text(t, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text(d, style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f), modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
}

/** 누르고 있는 동안만 모든 효과를 꺼서 원래 소리를 들려줘요 */
@Composable
fun HoldOriginal(modifier: Modifier = Modifier) {
    val tick = rememberTick()
    fun set(v: Boolean) { Tone.hear(v); AudioFx.mute(v); SoundFx.mute(v) }
    DisposableEffect(Unit) { onDispose { if (Tone.bypass) set(false) } }
    Box(
        modifier.heightIn(min = 40.dp).clip(CircleShape).background(subtle(if (Tone.bypass) 0.26f else 0.10f))
            .pointerInput(Unit) { detectTapGestures(onPress = { tick(); set(true); try { tryAwaitRelease() } finally { set(false) } }) }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) { Text(if (Tone.bypass) "원래 소리예요" else "눌러서 원래 소리", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
}

/** 소리 창에 보여줄 AI 반주 한 줄 설명 */
@Composable
fun stemLine(vm: MainViewModel): String {
    val id = videoIdOf(vm.playingUrl).orEmpty()
    val w = Stems.working
    return when {
        w?.id == id -> "${Stems.step} · ${(Stems.progress * 100).toInt()}%${Stems.leftText()}"
        Stems.queue.any { it.id == id } -> "차례를 기다리고 있어요"
        Stems.ready[id] == 4 -> "이 곡은 목소리·드럼·베이스를 따로 조절할 수 있어요"
        Stems.ready[id] == 2 -> "이 곡은 AI가 나눈 반주로 들려요"
        else -> "목소리만 깨끗하게 빼고, 악기도 따로 조절해요"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StemSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val url = vm.playingUrl
    val id = videoIdOf(url).orEmpty()
    val kind = Stems.ready[id]
    val mine = Stems.working?.id == id
    val waiting = Stems.queue.any { it.id == id }
    val why = remember { Stems.blocked(ctx) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title("AI 반주 · 악기별 볼륨", "'${TitleClean.title(vm.nowTitle, vm.nowArtist)}'을 기기 안에서 소리별로 나눠요")
            when {
                kind == null && why != null -> Text(why, style = MaterialTheme.typography.bodyLarge)
                mine || waiting -> {
                    Text(if (mine) "${Stems.step} · ${(Stems.progress * 100).toInt()}%${Stems.leftText()}" else "앞 곡이 끝나면 시작해요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (mine) LinearProgressIndicator(progress = { Stems.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(CircleShape))
                    if (Stems.early == id) SwitchRow("목소리 끄기", "만든 데까지는 지금 바로 들을 수 있어요", SoundFx.karaoke, SoundFx::updateKaraoke)
                    Text("창을 닫거나 다른 앱을 써도 계속 만들어요. 다 되면 알려드릴게요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f))
                    TextButton(onClick = { Stems.cancel(id) }) { Text("그만두기") }
                }
                else -> {
                    if (kind != null) {
                        SwitchRow("목소리 끄기", "노래방 모드와 같은 스위치예요", SoundFx.karaoke, SoundFx::updateKaraoke)
                        val rows = if (kind == 4) listOf(0, 1, 2, 3) else listOf(0, 3)
                        for (i in rows) {
                            val off = i == 0 && SoundFx.karaoke
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (i == 3 && kind == 2) "반주" else Stems.names[i], style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(92.dp))
                                Slider(Stems.volumeOf(id, i), { Stems.updateVolume(id, i, if (it in 0.95f..1.05f) 1f else it) }, Modifier.weight(1f), enabled = !off, valueRange = 0f..1.5f)
                                Text(if (off) "꺼짐" else "${(Stems.volumeOf(id, i) * 100).roundToInt()}%", textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(56.dp))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            HoldOriginal()
                            TextButton(onClick = { Stems.resetVolume(id); SoundFx.updateKaraoke(false) }) { Text("원래대로") }
                        }
                    }
                    Stems.error?.takeIf { it.first == id }?.let { Text("지난번에 만들지 못했어요: ${it.second}", style = MaterialTheme.typography.bodyMedium, color = IosRed) }
                    if (kind != 4) InsetGroup(Modifier.padding(top = 6.dp)) {
                        val go: (Boolean) -> Unit = { full -> vm.splitNow(full) }
                        if (kind == null) InsetRow(Icons.Default.Mic, "반주 만들기", "목소리와 반주로 나눠요" + need(Stems.modelMb(ctx, false)), divider = true) { go(false) }
                        InsetRow(Icons.Default.GraphicEq, "악기까지 나누기", "드럼과 베이스도 따로. 세 배쯤 더 걸려요" + need(Stems.modelMb(ctx, true)), divider = false) { go(true) }
                    }
                    if (Stems.ready.isNotEmpty()) InsetGroup { InsetRow(Icons.Default.LibraryMusic, "나눠 둔 곡 ${Stems.ready.size}개", "모아 듣기 · 지우기 · ${Stems.bytes / 1048576}MB", divider = false) { SoundUi.open = "list" } }
                    Text("AI 모델: Ultimate Vocal Remover · KUIELab MDX-Net", style = MaterialTheme.typography.bodySmall, color = subtle(0.45f))
                }
            }
            if (why == null) SwitchRow("반주 저절로 만들기", "듣는 곡과 다음 곡을 미리 만들어 둬요. 데이터에서는 저장된 곡만", Stems.autoOn) { on ->
                Stems.updateAuto(on)
                // 켜면 지금 곡부터. 받을 게 있으면 데이터에서는 한 번 물어봐요
                if (on && kind == null) vm.splitNow(false)
            }
        }
    }
}

/** 나눠 둔 곡 모아 보기: 누르면 재생, 휴지통을 누르면 나눈 소리만 지워요 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StemListSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Stems.ready.size) { vm.nameStems() }
    var sure by remember { mutableStateOf(false) }
    val list = Stems.list()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Title("나눠 둔 곡", "지워도 노래는 그대로 있고, 나눈 소리만 없어져요")
            if (list.isEmpty()) Text("아직 나눠 둔 곡이 없어요", color = subtle(0.6f), modifier = Modifier.padding(vertical = 16.dp))
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.playShelf(list.map { it.second }, "stems", "나눠 둔 곡", 0); onDismiss() }) { Text("모두 재생") }
                    TextButton(onClick = { if (sure) { Stems.removeAll(); sure = false } else sure = true }) { Text(if (sure) "한 번 더 누르면 모두 지워요" else "모두 지우기", color = if (sure) IosRed else Color.Unspecified) }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(top = 6.dp)) {
                    items(list, key = { it.first }) { (id, t) ->
                        Row(Modifier.fillMaxWidth().clickable { vm.playShelf(list.map { it.second }, "stems", "나눠 둔 곡", list.indexOfFirst { it.first == id }); onDismiss() }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            coil.compose.AsyncImage(model = t.thumb, contentDescription = null, contentScale = ThumbCrop, modifier = Modifier.size(46.dp).clip(RoundedCornerShape(8.dp)).background(subtle(0.08f)))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(t.shownTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(t.shownArtist, if (Stems.ready[id] == 4) "악기까지" else "반주", "${Stems.sizeOf(id) / 1048576}MB").filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = subtle(0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { Stems.remove(id) }) { Icon(Icons.Default.DeleteOutline, "나눈 소리 지우기", tint = subtle(0.6f)) }
                        }
                    }
                }
            }
        }
    }
}

private fun need(mb: Int) = if (mb > 0) " · 처음 한 번 AI 모델 ${mb}MB를 받아요" else ""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EarphoneSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf<List<Earphone>>(emptyList()) }
    var text by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Earphone>>(emptyList()) }
    val hint = AudioFx.device
    LaunchedEffect(Unit) { AudioFx.onDevicesChanged(ctx) }
    LaunchedEffect(Unit) { all = withContext(Dispatchers.IO) { runCatching { Tone.phones(ctx) }.getOrDefault(emptyList()) } }
    LaunchedEffect(text, all) {
        if (text.isNotEmpty()) delay(150)
        // 아직 안 썼으면 지금 연결된 이어폰 이름으로 먼저 찾아 봐요
        found = withContext(Dispatchers.Default) { Tone.find(all, text.ifBlank { if (Tone.isPhone && hint != "유선 이어폰") hint.substringBefore(" (").substringAfter("'s ").substringAfter("의 ") else "" }).take(60) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Title("이어폰 보정", if (Tone.isPhone) "지금 연결: $hint · 고른 보정은 이 이어폰에서만 써요" else "이어폰마다 따로 기억해요")
            if (!Tone.isPhone) { Text("이어폰이나 헤드폰을 연결하면 고를 수 있어요. 스피커에는 걸리지 않아요", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp)); return@Column }
            Tone.phone?.let { p ->
                SwitchRow(p.name, "치우친 소리를 바로잡고 있어요", Tone.phoneOn, Tone::updatePhoneOn)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) { HoldOriginal(); TextButton(onClick = { Tone.choose(null) }) { Text("보정 지우기") } }
            }
            TextField(text, { text = it }, Modifier.fillMaxWidth().padding(vertical = 6.dp), placeholder = { Text("모델 이름 (예: 버즈3 프로, AirPods Pro 2)") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true)
            when {
                all.isEmpty() -> Text("목록을 여는 중이에요", color = subtle(0.6f), modifier = Modifier.padding(vertical = 16.dp))
                found.isEmpty() -> Text(if (text.isBlank()) "쓰고 있는 이어폰 이름을 적어 주세요. ${all.size}가지가 들어 있어요" else "찾지 못했어요. 영어 이름이나 모델 번호로도 찾아 보세요", color = subtle(0.6f), modifier = Modifier.padding(vertical = 16.dp))
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    items(found) { e ->
                        Row(Modifier.fillMaxWidth().clickable { Tone.choose(e) }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(e.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (Tone.phone?.name == e.name) Icon(Icons.Default.Check, "고른 이어폰")
                        }
                    }
                }
            }
            Text("보정 자료: AutoEq", style = MaterialTheme.typography.bodySmall, color = subtle(0.45f), modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** 한쪽 귀에 점점 커지는 '삐' 소리 */
private class EarBeep(private val hz: Int, private val right: Boolean) {
    @Volatile var db = START; private set
    @Volatile private var go = true
    private val t = thread(name = "ear") {
        val rate = 48000; val n = 960
        val size = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT).coerceAtLeast(n * 8)
        val a = runCatching {
            AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()).setBufferSizeInBytes(size).build()
        }.getOrNull() ?: return@thread
        val b = FloatArray(n * 2); var i = 0L
        runCatching {
            a.play()
            while (go) {
                for (k in 0 until n) {
                    val s = i.toDouble() / rate; val u = s % 0.5
                    // 0.5초마다 한 번씩 부드럽게 울려요. 1초에 5dB씩 커지고 정한 크기에서 멈춰요
                    val env = (min(u, 0.32 - u) / 0.03).coerceIn(0.0, 1.0)
                    val level = min(END, START + (s * 5).toFloat())
                    if (k == 0) db = level
                    val v = (sin(2 * PI * hz * s) * env * 10.0.pow(level / 20.0)).toFloat()
                    b[k * 2] = if (right) 0f else v; b[k * 2 + 1] = if (right) v else 0f; i++
                }
                a.write(b, 0, b.size, AudioTrack.WRITE_BLOCKING)
            }
            a.pause(); a.flush()
        }
        a.release()
    }
    fun stop() { go = false }
    companion object { const val START = -88f; const val END = -22f }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EarSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { AudioFx.onDevicesChanged(ctx) }
    // -1: 안내, 0..13: 시험 중, 14: 끝
    var step by remember { mutableIntStateOf(-1) }
    val heard = remember { mutableStateListOf<Float>() }
    val total = Tone.EAR_HZ.size * 2
    val beep = remember(step) { if (step in 0 until total) EarBeep(Tone.EAR_HZ[step % Tone.EAR_HZ.size], step >= Tone.EAR_HZ.size) else null }
    DisposableEffect(beep) { onDispose { beep?.stop() } }
    val note: (Float) -> Unit = { v ->
        while (heard.size > step) heard.removeAt(heard.size - 1)
        heard += v
        if (step == total - 1) { val h = heard.toList(); val n = Tone.EAR_HZ.size; Tone.saveEar(Tone.fit(h.take(n), h), Tone.fit(h.drop(n), h)) }
        step++
    }
    // 끝까지 커져도 못 들으면 다음으로
    LaunchedEffect(step) { if (step in 0 until total) { delay(15_000); note(EarBeep.END) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Title("내 귀에 맞추기", "잘 안 들리는 음역을 찾아 조금 키워요. 2분쯤 걸려요")
            when {
                !Tone.isPhone -> Text("이어폰이나 헤드폰을 연결하고 다시 열어 주세요", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp))
                step in 0 until total -> {
                    val right = step >= Tone.EAR_HZ.size
                    LinearProgressIndicator(progress = { step / total.toFloat() }, modifier = Modifier.fillMaxWidth().clip(CircleShape))
                    Text(if (right) "오른쪽 귀" else "왼쪽 귀", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Box(
                        Modifier.fillMaxWidth().height(170.dp).springClick { beep?.let { note(it.db) } }.clip(RoundedCornerShape(26.dp)).background(subtle(0.12f)),
                        contentAlignment = Alignment.Center
                    ) { Column(horizontalAlignment = Alignment.CenterHorizontally) { Text("들려요", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold); Text("'삐' 소리가 들리기 시작하면 바로 눌러 주세요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f)) } }
                    if (step > 0) TextButton(onClick = { step-- }) { Text("앞 소리 다시") }
                }
                else -> {
                    val e = Tone.ear
                    if (e != null) {
                        SwitchRow("내 귀에 맞춘 소리", "이어폰으로 들을 때만 켜져요", Tone.earOn, Tone::updateEarOn)
                        for ((name, l) in listOf("왼쪽" to e.first, "오른쪽" to e.second)) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(56.dp))
                            l.forEachIndexed { i, v ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("%+.0f".format(v), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(Tone.EAR_HZ[i].let { if (it >= 1000) "${it / 1000}k" else "$it" }, style = MaterialTheme.typography.bodySmall, color = subtle(0.5f))
                                }
                            }
                        }
                        if (step == total) Text("다 됐어요. 노래를 틀고 아래 버튼을 누르고 있으면 맞추기 전과 비교할 수 있어요", style = MaterialTheme.typography.bodyMedium)
                    } else Text("조용한 곳에서 이어폰을 끼고, 기기 음량을 절반쯤에 맞춰 주세요. 아주 작은 소리부터 조금씩 커져요.", style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { if (vm.isPlaying) vm.togglePlay(); heard.clear(); step = 0 }) { Text(if (e == null) "시작" else "다시 맞추기") }
                        if (e != null) { HoldOriginal(); TextButton(onClick = { Tone.clearEar(); step = -1 }) { Text("지우기") } }
                    }
                    Text("소리 취향을 맞추는 기능이에요. 병원 청력 검사를 대신하지 않아요", style = MaterialTheme.typography.bodySmall, color = subtle(0.5f))
                }
            }
        }
    }
}
