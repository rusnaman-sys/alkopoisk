package kz.naman.alkopoisk

import android.content.ActivityNotFoundException
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kz.naman.alkopoisk.core.City
import kz.naman.alkopoisk.core.Magnum

class MainActivity : ComponentActivity() {
    private val vm: SearchViewModel by viewModels()
    private val cat: CatalogViewModel by viewModels()
    private val drinks: DrinksViewModel by viewModels()
    private val cart: CartViewModel by viewModels()

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Magnum.browser == null) Magnum.browser = KaspiBrowser(application)::get
        CityPref.load(this) // до первого обращения к моделям: они читают данные этого города
        val t = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.light(t, t), SystemBarStyle.light(t, t))
        val adult = mutableStateOf(AgeGate.passed(this))
        val intro = mutableStateOf(claimIntro(this))
        PriceWatch.channel(this)
        PriceWatch.schedule(this)
        if (savedInstanceState == null) fromNotification(intent)
        if (openFavorites) { openFavorites = false; favoritesAt.intValue++ }
        setContent {
            if (!adult.value) {
                AppTheme { AgeScreen({ AgeGate.pass(this); adult.value = true }, { open(PRIVACY) }) }
                return@setContent
            }
            if (intro.value) {
                AppTheme { IntroPlayer { intro.value = false } }
                return@setContent
            }
            val s by vm.state.collectAsStateWithLifecycle()
            val u by vm.update.collectAsStateWithLifecycle()
            val c by cat.state.collectAsStateWithLifecycle()
            val list = key(c.category?.id, c.filter, c.sort) { rememberLazyListState() } // место в списке не теряется после карточки
            val k by cart.state.collectAsStateWithLifecycle()
            val dealsList = key(c.dealsCategory) { rememberLazyListState() }
            BackHandler(enabled = c.dealsOpen || k.open || s.query != null || c.category != null || c.product != null) { if (k.open) cart.close() else if (!cat.back()) vm.home() }
            val favorites by drinks.state.collectAsStateWithLifecycle()
            androidx.compose.runtime.CompositionLocalProvider(
                LocalDrinks provides DrinkActions(favorites, { o, all, x ->
                    val before = favorites.rows.size
                    drinks.toggle(o, all, x)
                    if (drinks.state.value.rows.size > before && !notify.value && !asked) { asked = true; enableNotify(false) }
                }, drinks::refresh, drinks::stop, notify.value, { enableNotify(true) })
            ) {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    k.historyError?.let { error ->
                        androidx.compose.material3.AlertDialog(onDismissRequest = cart::dismissError,
                            text = { androidx.compose.material3.Text(error) },
                            confirmButton = { androidx.compose.material3.TextButton(cart::dismissError) { androidx.compose.material3.Text("Понятно") } })
                    }
                    val p = c.product
                    val bar = (s.query != null || c.dealsOpen || c.category != null || p != null) && k.items.isNotEmpty() && !k.open && !WindowInsets.isImeVisible
                    Column {
                    Box(if (bar) Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars) else Modifier.weight(1f)) { when {
                        k.checkout != null -> CheckoutScreen(k.checkout!!, k.items.filter { it.offer.store == k.checkout }, cart::checkoutDone)
                        k.historyOpen -> PurchaseHistory(k, cart::hideHistory, cart::repeatPurchase, cart::removePurchase,
                            { files { saveCopy.launch("AlkoGo-${java.time.LocalDate.now()}.json") } }, { files { openCopy.launch(arrayOf("*/*")) } })
                        k.open -> CartScreen(k, cart::close, cart::change, cart::pick, cart::clear, cart::refresh, { share(Cart.text(k.items)) }, ::open, cart::checkout, { cart.ordered(it) }, cart::history)
                        p != null -> ProductScreen(p, { cat.back() }, cat::volume, cat::byLitre, ::open, CartActions(k.counts, { cart.add(it, p.offers, p.product) }, cart::change))
                        c.dealsOpen -> DealsScreen(c, dealsList, { cat.back() }, cat::dealsCategory, cat::openDeals, cat::openDeal)
                        c.category != null -> CategoryScreen(c, list, { cat.back() }, cat::filter, cat::sort, { cat.open(c.category!!) }, cat::open)
                        else -> SearchScreen(s, vm::input, vm::search, vm::volume, vm::sort, vm::forget, ::open, u, vm::checkUpdate, { u.release?.let { open(it.url) } }, c, cat::open, cat::loadIndex,
                            CartActions(k.counts, { cart.add(it, s.offers) }, cart::change), onList = cart::open, onStar = vm::star, onBottle = cat::openBottle, onDeals = cat::openDeals, favoritesAt = favoritesAt.intValue, city = City.now, onCity = ::switchCity)
                    } }
                    if (bar) CartBar(k, cart::open)
                    }
                }
            }
            }
        }
    }

    private val saveCopy = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) lifecycleScope.launch {
            val ok = runCatching {
                val all = allCities().mapValues { (_, m) -> m.first.backup(m.second.state.value.rows) }
                withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.write(all).toByteArray()) } }
                all.values
            }.getOrNull()
            cart.say(if (ok == null) "Не удалось сохранить файл. Попробуйте другую папку."
                else "Копия сохранена, все города. В корзине: ${ok.sumOf { it.cart.size }}, в избранном: ${ok.sumOf { it.drinks.size }}, покупок: ${ok.sumOf { it.purchases.size }}.")
        }
    }

    private val openCopy = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) lifecycleScope.launch {
            val b = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)!!.use { s ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(65536)
                        while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); require(out.size() <= Backup.LIMIT) }
                        Backup.readAll(out.toString("UTF-8"))
                    }
                }.getOrNull()
            }
            cart.say(if (b == null) "Это не копия AlkoGo или файл повреждён. Ничего не изменилось."
                else runCatching {
                    val models = allCities()
                    var items = 0; var bought = 0; var loved = 0
                    for ((city, x) in b) models.getValue(city).let { (k, d) -> val (i, p) = k.restore(x); items += i; bought += p; loved += d.restore(x.drinks) }
                    "Добавлено из копии. В корзину: $items, в избранное: $loved, покупок: $bought. Всё, что уже было, осталось."
                }.getOrDefault("Не удалось восстановить всё из копии. Проверьте, есть ли свободное место, и повторите."))
        }
    }

    /** На телефоне может не быть приложения «Файлы». */
    private fun files(run: () -> Unit) {
        try { run() } catch (_: ActivityNotFoundException) { cart.say("На телефоне не нашлось приложения для работы с файлами.") }
    }

    private val notify = mutableStateOf(false)
    private val favoritesAt = mutableIntStateOf(0)
    private var asked = false
    private var settings = false // после отказа система окно больше не покажет, ведём в настройки
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        notify.value = PriceWatch.allowed(this)
        if (!ok && settings) openNotifySettings()
    }

    private fun enableNotify(settings: Boolean) {
        this.settings = settings
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        else if (settings) openNotifySettings()
    }

    /** У другого города свои корзина, избранное и каталог: начинаем с чистыми моделями. */
    private fun switchCity(c: City) {
        drinks.stop()
        CityPref.save(this, c)
        viewModelStore.clear()
        recreate()
    }

    /** Модели всех городов: открытого и, для копии данных, остальных. */
    private fun allCities() = City.entries.associateWith { if (it == City.now) cart to drinks else CartViewModel(application, it) to DrinksViewModel(application, it) }

    private companion object { var openFavorites = false }

    private fun openNotifySettings() =
        try { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) } catch (_: ActivityNotFoundException) { }

    /** Нажали на уведомление о цене: показываем избранное поверх того, что было открыто. */
    private fun fromNotification(i: Intent) {
        if (!i.getBooleanExtra(PriceWatch.OPEN, false)) return
        i.removeExtra(PriceWatch.OPEN)
        val city = i.getStringExtra(PriceWatch.CITY)?.let(City::of) ?: City.now
        if (cart.state.value.checkout != null) return // не прерываем оформление заказа
        if (city != City.now) { openFavorites = true; switchCity(city); return }
        cart.hideHistory(); cart.close(); while (cat.back()) Unit; vm.home()
        favoritesAt.intValue++
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); fromNotification(intent) }

    override fun onStart() { super.onStart(); notify.value = PriceWatch.allowed(this); if (!BuildConfig.DEBUG && Updater.on) vm.checkUpdate(); cat.loadIndex() }

    private fun share(text: String) =
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) { }
    }
}
