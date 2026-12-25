package com.example.playlist

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.ytplaylist.SongMatch
import com.example.ytplaylist.Ytm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** 음악 찾기(노래·가수·앨범)와 음원 버전으로 바꾸기. 찾는 방법은 안드로이드와 같아요 */
class Music(private val app: AppState) {
    private val scope get() = app.scope

    // ----- 찾기 -----
    /** 무엇을 찾을지. null 이면 유튜브 전체 */
    var find by mutableStateOf<Ytm.Find?>(Ytm.Find.SONG)
        private set
    var items by mutableStateOf<List<Ytm.Item>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var query by mutableStateOf("")
        private set
    var suggestions by mutableStateOf<List<String>>(emptyList())
        private set
    /** 열어 본 가수·앨범·목록 (뒤로 가기용으로 쌓아요) */
    var pages by mutableStateOf<List<Ytm.Page>>(emptyList())
        private set
    private var job: Job? = null
    private var suggestJob: Job? = null

    fun suggest(q: String) {
        suggestJob?.cancel()
        if (q.isBlank() || q == query || extractUrl(q) != null) { suggestions = emptyList(); return }
        suggestJob = scope.launch {
            delay(180)
            suggestions = withContext(Dispatchers.IO) { runCatching { Ytm.suggest(q) }.getOrDefault(emptyList()) }.take(7)
        }
    }

    fun findAs(f: Ytm.Find?) { find = f; if (query.isNotEmpty()) search(query) }

    fun search(q: String) {
        val text = q.trim()
        if (text.isEmpty()) return
        suggestJob?.cancel()
        suggestions = emptyList()
        query = text
        pages = emptyList()
        app.panel = Panel.SEARCH
        val kind = find
        load {
            val found = withContext(Dispatchers.IO) {
                if (kind != null) Ytm.search(text, kind)
                else YtRepo.search(text).map { Ytm.Item(Ytm.Kind.SONG, it.url, it.title, it.artist, it.thumb, it) }
            }
            items = found
            if (found.isEmpty()) error = "'$text' 결과가 없어요"
        }
    }

    fun open(item: Ytm.Item) = load {
        pages = pages + withContext(Dispatchers.IO) { Ytm.page(item.id) }
    }

    fun openArtist(name: String) {
        val a = name.replace(Regex("(?i)\\s*-\\s*topic$|\\s*-\\s*주제$|vevo$"), "").trim()
        if (a.isEmpty()) return
        app.panel = Panel.SEARCH
        load {
            val page = withContext(Dispatchers.IO) { Ytm.artistId(a)?.let { Ytm.page(it) } }
            if (page != null) pages = pages + page else search(a)
        }
    }

    fun back() { pages = pages.dropLast(1); error = null }

    private fun load(block: suspend () -> Unit) {
        job?.cancel()
        searching = true
        error = null
        job = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = friendlyError(e) }
            searching = false
        }
    }

    // ----- 음원 버전으로 바꾸기 · 사라진 곡 대신하기 -----
    class Swap(val old: Track, first: List<Track>, on: Boolean) {
        var hits by mutableStateOf(first)
        var new by mutableStateOf(first.firstOrNull())
        var on by mutableStateOf(on)
        val sure = on
    }

    var swapPid by mutableStateOf<String?>(null)
        private set
    var swapGone by mutableStateOf(false)
        private set
    var swaps by mutableStateOf<List<Swap>>(emptyList())
        private set
    var swapDone by mutableIntStateOf(0)
        private set
    var swapAll by mutableIntStateOf(0)
        private set
    private var swapJob: Job? = null

    fun startSwap(pid: String, gone: Boolean) {
        val p = app.playlist(pid) ?: return
        val list = p.tracks.distinctBy { it.url }.filter { videoIdOf(it.url) != null && (gone || SongMatch.isVideo(it)) }
        app.panel = Panel.SWAP
        swapPid = pid; swapGone = gone; swaps = emptyList(); swapDone = 0; swapAll = list.size
        swapJob?.cancel()
        swapJob = scope.launch {
            // 다 된 곡부터 바로 보여줘요. 한꺼번에 여섯 곡까지
            val gate = Semaphore(6)
            list.forEach { t -> launch {
                val r = gate.withPermit { withContext(Dispatchers.IO) {
                    if (gone && !SongMatch.gone(t)) null
                    else {
                        val h = runCatching { SongMatch.songsOf(t) }.getOrDefault(emptyList())
                        val more = if (gone && h.none { it.sure }) runCatching { SongMatch.substitute(t) }.getOrNull() else null
                        Swap(t, (listOfNotNull(more) + h.map { it.track }).distinctBy { it.url }, more != null || h.firstOrNull()?.sure == true)
                    }
                } }
                if (r != null) swaps = (swaps + r).sortedBy { if (it.sure) 0 else if (it.hits.isNotEmpty()) 1 else 2 }
                swapDone += 1
            } }
        }
    }

    fun closeSwap() {
        swapJob?.cancel(); swapPid = null; swaps = emptyList()
        if (app.panel == Panel.SWAP) app.panel = Panel.NONE
    }

    fun applySwap() {
        val before = swapPid?.let { app.playlist(it) } ?: return closeSwap()
        val map = swaps.filter { it.on && it.new != null }.associate { it.old.url to it.new!! }
        closeSwap()
        if (map.isEmpty()) return
        val tracks = before.tracks.map { map[it.url] ?: it }.distinctBy { it.url }
        val after = if (before.url.isBlank()) before.copy(tracks = tracks)
        else before.copy(tracks = tracks, added = (before.added.filterNot { it.url in map } + map.values).distinctBy { it.url }, hidden = before.hidden + map.keys)
        app.updatePlaylists(app.playlists.map { if (it.id == before.id) after else it })
        app.toast("${map.size}곡을 바꿨어요")
    }
}
