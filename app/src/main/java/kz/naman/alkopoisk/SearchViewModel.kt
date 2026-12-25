package kz.naman.alkopoisk

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
) {
    val loading get() = stores.any { it.found == null }
    val volume: Double? = if (volumeTouched) pickedVolume else Search.commonVolume(offers)
    val volumes: List<Pair<Double, Int>> = offers.mapNotNull { it.volume }.groupingBy { it }.eachCount().toList().sortedWith(compareBy({ -it.second }, { it.first }))
    val shown: List<Offer> = offers.filter { volume == null || it.volume == volume }
        .let { l -> if (byLitre) l.sortedBy { it.perLitre ?: Int.MAX_VALUE } else l.sortedBy { it.price } }
}

class SearchViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(UiState(history = prefs.getString("history", "").orEmpty().split('\n').filter { it.isNotBlank() }))
    val state = _state.asStateFlow()
    private var job: Job? = null

    private val _update = MutableStateFlow(UpdateState())
    val update = _update.asStateFlow()

    fun checkUpdate() {
        if (_update.value.checking || _update.value.progress != null) return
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

    fun installUpdate() {
        val r = _update.value.release ?: return
        if (_update.value.progress != null || _update.value.installing) return
        _update.update { it.copy(slow = false, progress = 0f, error = null) }
        viewModelScope.launch {
            try {
                val f = Updater.download(getApplication(), r) { p -> _update.update { it.copy(progress = p) } }
                _update.update { it.copy(progress = null, installing = true) }
                Updater.install(getApplication(), f)
                // Обычно хватает секунд. Дольше — телефон застрял на проверке, говорим об этом, а не молчим
                val res = kotlinx.coroutines.withTimeoutOrNull(60_000) { Updater.installResult.first { it != null } }
                    ?: run { _update.update { it.copy(slow = true) }; Updater.installResult.first { it != null }!! }
                _update.update { it.copy(installing = false, slow = false, error = res.ifEmpty { null }) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _update.update { it.copy(progress = null, installing = false, error = (if (it.installing) "Не установилось: " else "Не скачалось: ") + e.message) }
            }
        }
    }

    fun input(s: String) = _state.update { it.copy(input = s) }
    fun volume(v: Double?) = _state.update { it.copy(pickedVolume = v, volumeTouched = true) }
    fun sort(byLitre: Boolean) = _state.update { it.copy(byLitre = byLitre) }
    fun home() { job?.cancel(); _state.update { UiState(history = it.history) } }
    fun forget(s: String) = saveHistory(_state.value.history - s)

    private fun saveHistory(h: List<String>) {
        prefs.edit().putString("history", h.joinToString("\n")).apply()
        _state.update { it.copy(history = h) }
    }

    fun search(text: String = _state.value.input) {
        val q = Text.parse(text)
        if (q.searches.isEmpty()) return
        job?.cancel()
        saveHistory((listOf(q.raw) + _state.value.history.filter { !it.equals(q.raw, true) }).take(15))
        _state.update {
            UiState(q.raw, q.raw, emptyList(), Search.stores.map { s -> StoreStatus(s.name, s.humanUrl(q.searches.first()), null) },
                q.volume, q.volume != null, it.byLitre, it.history)
        }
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
        }
    }
}
