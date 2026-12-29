package kz.naman.alkopoisk

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import kz.naman.alkopoisk.core.Products
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kz.naman.alkopoisk.core.Offer
import kz.naman.alkopoisk.core.Search
import kz.naman.alkopoisk.core.Text

/** Сколько нашёл магазин: null — ещё ищем, -1 — не ответил. */
data class StoreStatus(val name: String, val url: String, val found: Int?)

data class UiState(
    val input: String = "",
    val query: String? = null,
    val offers: List<Offer> = emptyList(),
    val stores: List<StoreStatus> = emptyList(),
    /** null — все объёмы. */
    val pickedVolume: Double? = null,
    val volumeTouched: Boolean = false,
    val byLitre: Boolean = false,
    val history: List<String> = emptyList(),
    val stars: Set<String> = emptySet(),
    val previews: Map<String, SearchPreview> = emptyMap(),
) {
    val loading get() = stores.any { it.found == null }
    val volume: Double? = if (volumeTouched) pickedVolume else Search.commonVolume(offers)
    val volumes: List<Pair<Double, Int>> = offers.mapNotNull { it.volume }.groupingBy { it }.eachCount().toList().sortedWith(compareBy({ -it.second }, { it.first }))
    val shown: List<Offer> = offers.filter { volume == null || it.volume == volume }
        .let { l -> if (byLitre) l.sortedBy { it.perLitre ?: Int.MAX_VALUE } else l.sortedBy { it.price } }
}

class SearchViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences(kz.naman.alkopoisk.core.City.now.key("app"), Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(UiState(stars = prefs.getStringSet("stars", emptySet()).orEmpty().toSet(), previews = readPreviews(prefs.getString("previews", null)), history = prefs.getString("history", "").orEmpty().split('\n').filter { it.isNotBlank() }))
    val state = _state.asStateFlow()
    private var job: Job? = null

    private val _update = MutableStateFlow(UpdateState())
    val update = _update.asStateFlow()

    fun checkUpdate() {
        if (_update.value.checking) return
        _update.update { it.copy(checking = true, error = null) }
        viewModelScope.launch {
            try {
                val r = Updater.check()
                _update.update { it.copy(release = r, checking = false, checked = true) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _update.update { it.copy(checking = false, error = "проверить не удалось") }
            }
        }
    }

    fun input(s: String) = _state.update { it.copy(input = s) }
    fun volume(v: Double?) = _state.update { it.copy(pickedVolume = v, volumeTouched = true) }
    fun sort(byLitre: Boolean) = _state.update { it.copy(byLitre = byLitre) }
    fun home() { job?.cancel(); _state.update { UiState(history = it.history, stars = it.stars, previews = it.previews) } }
    fun star(query: String) {
        val old = _state.value.stars
        val next = if (query in old) old - query else old + query
        prefs.edit().putStringSet("stars", next).apply()
        _state.update { it.copy(stars = next) }
        savePreviews()
    }

    private fun savePreviews() {
        val s = _state.value
        val kept = s.previews.filterKeys { it in s.history || it in s.stars }
        _state.update { it.copy(previews = kept) }
        val json = JSONObject()
        kept.forEach { (key, p) ->
            val rows = JSONArray()
            p.prices.forEach { (store, price) -> rows.put(JSONArray().put(store).put(price)) }
            json.put(key, JSONObject().put("image", p.image.orEmpty()).put("volume", p.volume).put("prices", rows))
        }
        prefs.edit().putString("previews", json.toString()).apply()
    }

    fun forget(s: String) = saveHistory(_state.value.history - s)

    private fun saveHistory(h: List<String>) {
        prefs.edit().putString("history", h.joinToString("\n")).apply()
        _state.update { it.copy(history = h) }
        savePreviews()
    }

    fun search(text: String = _state.value.input) {
        val q = Text.parse(text)
        if (q.searches.isEmpty()) return
        job?.cancel()
        saveHistory((listOf(q.raw) + _state.value.history.filter { !it.equals(q.raw, true) }).take(15))
        _state.update {
            UiState(q.raw, q.raw, emptyList(), Search.storesFor(q).map { s -> StoreStatus(s.name, s.humanUrl(q.searches.first()), null) },
                q.volume, q.volume != null, it.byLitre, it.history, it.stars, it.previews)
        }
        _state.update { it.copy(previews = it.previews - q.raw) }
        savePreviews()
        job = viewModelScope.launch {
            Search.all(q) { store, r ->
                _state.update { st ->
                    st.copy(
                        offers = st.offers + r.getOrDefault(emptyList()),
                        stores = st.stores.map { if (it.name == store.name) it.copy(found = r.getOrNull()?.size ?: -1) else it },
                    )
                }
            }
            // Просили 0.7, а такого объёма нет ни у кого — показываем всё, а не пустой экран
            _state.update { if (q.volume != null && it.pickedVolume == q.volume && it.shown.isEmpty()) it.copy(pickedVolume = null) else it }
            val snapshot = _state.value
            val preview = withContext(Dispatchers.Default) { searchPreview(snapshot) }
            if (preview != null) {
                _state.update { it.copy(previews = it.previews + (q.raw to preview)) }
                savePreviews()
            }
        }
    }
}

data class SearchPreview(val image: String?, val volume: Double?, val prices: List<Pair<String, Int>>)

// Не выдаём разные марки или разные объёмы по широкому запросу за один товар.
internal fun searchPreview(s: UiState): SearchPreview? {
    val first = s.shown.minByOrNull { it.price } ?: return null
    if (first.volume == null || s.shown.any { it.volume != first.volume }) return null
    val key = Products.key(first.title)
    if (key.isBlank() || s.shown.any { Products.key(it.title) != key }) return null
    if (Products.group(s.shown).size != 1) return null
    val rows = s.shown.sortedBy { it.price }.distinctBy { it.store }.take(3)
    return SearchPreview(rows.firstNotNullOfOrNull { it.image }, first.volume, rows.map { it.store to it.price })
}

internal fun readPreviews(raw: String?): Map<String, SearchPreview> = runCatching {
    val json = JSONObject(raw ?: "{}")
    json.keys().asSequence().associateWith { key ->
        val obj = json.getJSONObject(key)
        val a = obj.getJSONArray("prices")
        SearchPreview(obj.optString("image").ifBlank { null }, obj.optDouble("volume").takeIf { it.isFinite() },
            List(a.length()) { i -> a.getJSONArray(i).let { it.getString(0) to it.getInt(1) } })
    }
}.getOrDefault(emptyMap())
