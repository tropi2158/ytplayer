package com.example.ytplaylist

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random

/**
 * 관심 장르에 맞춘 추천.
 * 장르마다 사람들이 만든 플레이리스트 여러 개에서 후보를 모아 두고(사흘에 한 번),
 * 여러 목록에 겹쳐 나온 곡과 자주 듣는 가수를 더 자주 골라요.
 */
object Taste {
    /** 이름, 찾을 말들, 목록 제목에 있어야 할 말 (엉뚱한 목록 거르기) */
    class Kind(val name: String, val find: List<String>, must: String) { val must = Regex("(?i)$must") }

    val ALL = listOf(
        Kind("발라드", listOf("발라드 명곡 모음", "이별 발라드 노래 모음", "2000년대 발라드 명곡", "남자 발라드 명곡"), "발라드|ballad"),
        Kind("K팝", listOf("K팝 최신 인기곡 플레이리스트", "케이팝 노래 모음"), "k-?pop|케이팝|아이돌|걸그룹|보이그룹|멜론"),
        Kind("힙합", listOf("한국 힙합 노래 모음", "국힙 플레이리스트"), "힙합|국힙|hip ?-?hop|rap|랩"),
        Kind("R&B", listOf("R&B 플레이리스트", "알앤비 노래 모음"), "r ?& ?b|rnb|알앤비|소울"),
        Kind("인디", listOf("인디 노래 플레이리스트", "한국 인디밴드 노래 모음"), "인디|indie|밴드"),
        Kind("록", listOf("록 명곡 모음", "밴드 락 노래 플레이리스트"), "록|락|rock|밴드"),
        Kind("댄스", listOf("신나는 댄스곡 모음", "댄스 음악 플레이리스트"), "댄스|dance|신나는"),
        Kind("어쿠스틱", listOf("어쿠스틱 노래 플레이리스트", "잔잔한 어쿠스틱 모음"), "어쿠스틱|acoustic|통기타"),
        Kind("팝송", listOf("인기 팝송 플레이리스트", "팝송 명곡 모음"), "팝송|pop song|billboard|빌보드"),
        Kind("J팝", listOf("J-POP 플레이리스트", "일본 노래 모음"), "j-?pop|제이팝|일본|jpop"),
        Kind("애니 노래", listOf("애니 OST 모음", "애니 노래 플레이리스트"), "애니|anime|アニ"),
        Kind("보컬로이드", listOf("보컬로이드 플레이리스트", "보컬로이드 명곡 모음"), "보컬로이드|보카로|vocaloid|ボカロ|미쿠"),
        Kind("드라마·영화 OST", listOf("드라마 OST 모음", "영화 OST 플레이리스트"), "드라마|영화|drama|movie"),
        Kind("일렉트로닉", listOf("best EDM songs playlist", "EDM 명곡 모음", "electronic dance music hits"), "일렉|edm|electro|house|하우스"),
        Kind("게임 음악", listOf("게임 OST 모음", "게임 음악 플레이리스트"), "게임|game|리듬"),
        Kind("시티팝", listOf("시티팝 플레이리스트", "일본 시티팝 모음"), "시티팝|시티 팝|city ?pop"),
        Kind("로파이", listOf("로파이 플레이리스트", "lofi 노래 모음"), "로파이|lo-?fi"),
        Kind("재즈", listOf("best jazz songs playlist", "jazz standards classics", "재즈 명곡 모음", "jazz vocal playlist"), "재즈|jazz"),
        Kind("피아노·연주곡", listOf("이루마 피아노 연주곡 모음", "piano instrumental playlist", "뉴에이지 피아노 명곡", "piano pieces beautiful"), "피아노|piano|연주|뉴에이지"),
        Kind("클래식", listOf("best classical music pieces playlist", "famous classical music", "클래식 명곡 모음", "classical music essentials"), "클래식|classic"),
        Kind("트로트", listOf("트로트 명곡 모음", "트로트 인기곡", "임영웅 트로트 노래", "trot songs korean playlist", "미스터트롯 노래 모음"), "트로트|트롯|\\btrot"),
        Kind("메탈", listOf("헤비메탈 명곡 모음", "메탈 플레이리스트"), "메탈|metal")
    )

    @Volatile var dir: File? = null
    /** 모음 영상만 담긴 목록, 장르와 상관없는 신곡 목록은 빼요 */
    private val JUNK = Regex("(?i)[0-9]+ ?시간|연속 ?듣기|hours?\\b|신곡|커버 모음")
    /** 고르는 창 */
    var open by mutableStateOf(false)

    class Pool(val songs: List<Pair<Track, Int>>) // 곡, 몇 개 목록에 나왔는지

    private fun key(t: Track) = (t.shownTitle.substringBefore('(') + t.shownArtist).lowercase().filter { it.isLetterOrDigit() }

    /** 목록 고르기: 제목이 맞고, 한 시간짜리 모음 한 편이 아니라 곡이 여러 개 담긴 것 */
    internal fun usable(k: Kind, x: Ytm.Item): Boolean = k.must.containsMatchIn(x.title) && !JUNK.containsMatchIn(x.title) && (x.sub.filter { it.isDigit() }.toIntOrNull() ?: 0) in 12..600

    fun pool(k: Kind): Pool {
        val f = dir?.let { File(it, k.name.hashCode().toString()) }
        val old = runCatching { f?.takeIf { it.exists() }?.readText()?.let(::JSONObject) }.getOrNull()
        fun read(o: JSONObject): Pool { val n = o.getJSONArray("n"); return Pool(Store.parseTracks(o.getJSONArray("l")).mapIndexed { i, t -> t to n.optInt(i, 1) }) }
        if (old != null && System.currentTimeMillis() - old.optLong("at") < 3 * 86_400_000L) return read(old)
        val lists = k.find.flatMap { q -> runCatching { YtWeb.lists(q) }.getOrDefault(emptyList()) }.distinctBy { it.id }.filter { usable(k, it) }
        // 앞쪽(잘 맞는 것)부터 보되 받을 때마다 조금씩 다르게. 후보가 충분해지면 멈춰요
        val got = ArrayList<List<Track>>()
        val long = if (k.name in setOf("재즈", "클래식", "메탈", "록")) 720 else 480
        for (x in lists.take(6).shuffled() + lists.drop(6).take(10)) {
            val l = runCatching { YtRepo.firstPage("https://www.youtube.com/playlist?list=" + x.id.removePrefix("VL")) }.getOrDefault(emptyList())
            val ok = l.filter { it.durationSec in 80..long }.distinctBy(::key)
            if (ok.size >= 8 && ok.size * 2 >= l.size) got += ok
            if (got.size >= 4 && got.sumOf { it.size } >= 160) break
        }
        val songs = got.flatten().groupBy(::key).values.map { it.first() to it.size }
        if (songs.size < 10) return if (old != null) read(old) else Pool(songs)
        runCatching {
            f?.parentFile?.mkdirs()
            f?.writeText(JSONObject().put("at", System.currentTimeMillis()).put("l", JSONArray().apply { songs.forEach { put(Store.trackToJson(it.first)) } }).put("n", JSONArray(songs.map { it.second })).toString())
        }
        return Pool(songs)
    }

    /**
     * 장르마다 고르게 n곡. love = 가수(소문자) → 얼마나 들었는지(ms).
     * 한 가수는 두 곡까지, skip 에 있는 곡은 빼요.
     */
    internal fun pick(pools: List<Pool>, n: Int, love: Map<String, Long>, skip: Set<String>, rnd: Random = Random.Default): List<Track> {
        val by = HashMap<String, Int>()
        val seen = HashSet<String>()
        val rows = pools.map { p ->
            p.songs.filter { it.first.url !in skip }.map { (t, c) ->
                val like = love[t.shownArtist.lowercase()] ?: 0L
                val w = c * c + (if (like > 0) 1.5 + ln(1.0 + like / 600_000.0).coerceAtMost(3.0) else 0.0)
                t to rnd.nextDouble().pow(1.0 / w)
            }.sortedByDescending { it.second }.map { it.first }.iterator()
        }
        val out = ArrayList<Track>()
        while (out.size < n && rows.any { it.hasNext() }) for (r in rows) {
            while (r.hasNext()) {
                val t = r.next()
                val a = t.shownArtist.lowercase()
                if ((by[a] ?: 0) >= 2 || !seen.add(key(t))) continue
                by.merge(a, 1, Int::plus); out += t
                break
            }
            if (out.size >= n) break
        }
        return out
    }

    fun chosen(p: SharedPreferences): List<String> = runCatching { JSONArray(p.getString("taste", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList()).filter { n -> ALL.any { it.name == n } }
}

/** 관심 장르 고르기 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasteSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val picked = remember { mutableStateListOf<String>().apply { addAll(vm.taste) } }
    val tick = rememberTick()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = sheetColor()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("좋아하는 장르", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("고른 장르로 홈 추천과 훑어듣기를 채워요. 여러 개 골라도 돼요", style = MaterialTheme.typography.bodyMedium, color = subtle(0.6f), modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
            BoxWithConstraints(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                val cols = (maxWidth / 150.dp).toInt().coerceIn(2, 5)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Taste.ALL.chunked(cols).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { k ->
                                val on = k.name in picked
                                val ink = if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
                                Row(
                                    Modifier.weight(1f).height(54.dp).semantics { stateDescription = if (on) "골랐어요" else "안 골랐어요" }
                                        .springClick { tick(); if (on) picked.remove(k.name) else picked.add(k.name) }
                                        .clip(RoundedCornerShape(16.dp)).background(if (on) MaterialTheme.colorScheme.onSurface else subtle(0.08f)).padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(k.name, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (on) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = ink)
                                }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            Button(onClick = { vm.saveTaste(picked.toList()); onDismiss() }, modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) {
                Text(if (picked.isEmpty()) "장르 없이 들은 기록으로만 추천" else "${picked.size}개 장르로 추천받기")
            }
        }
    }
}
