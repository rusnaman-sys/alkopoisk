package kz.naman.alkopoisk

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
        val t = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.light(t, t), SystemBarStyle.light(t, t))
        val intro = mutableStateOf(claimIntro(this))
        setContent {
            if (intro.value) {
                AppTheme { IntroPlayer { intro.value = false } }
                return@setContent
            }
            val s by vm.state.collectAsStateWithLifecycle()
            val u by vm.update.collectAsStateWithLifecycle()
            val c by cat.state.collectAsStateWithLifecycle()
            val list = key(c.category?.id, c.filter, c.sort) { rememberLazyListState() } // место в списке не теряется после карточки
            val k by cart.state.collectAsStateWithLifecycle()
            BackHandler(enabled = k.open || s.query != null || c.category != null || c.product != null) { if (k.open) cart.close() else if (!cat.back()) vm.home() }
            val favorites by drinks.state.collectAsStateWithLifecycle()
            androidx.compose.runtime.CompositionLocalProvider(
                LocalDrinks provides DrinkActions(favorites, drinks::toggle, drinks::refresh, drinks::stop)
            ) {
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    k.historyError?.let { error ->
                        androidx.compose.material3.AlertDialog(onDismissRequest = cart::dismissError,
                            text = { androidx.compose.material3.Text(error) },
                            confirmButton = { androidx.compose.material3.TextButton(cart::dismissError) { androidx.compose.material3.Text("Понятно") } })
                    }
                    val p = c.product
                    val bar = (s.query != null || c.category != null || p != null) && k.items.isNotEmpty() && !k.open && !WindowInsets.isImeVisible
                    Column {
                    Box(if (bar) Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars) else Modifier.weight(1f)) { when {
                        k.checkout != null -> CheckoutScreen(k.checkout!!, k.items.filter { it.offer.store == k.checkout }, cart::checkoutDone)
                        k.historyOpen -> PurchaseHistory(k, cart::hideHistory, cart::repeatPurchase, cart::removePurchase)
                        k.open -> CartScreen(k, cart::close, cart::change, cart::pick, cart::clear, cart::refresh, { share(Cart.text(k.items)) }, ::open, cart::checkout, { cart.ordered(it) }, cart::history)
                        p != null -> ProductScreen(p, { cat.back() }, cat::volume, cat::byLitre, ::open, CartActions(k.counts, { cart.add(it, p.offers, p.product) }, cart::change))
                        c.category != null -> CategoryScreen(c, list, { cat.back() }, cat::filter, cat::sort, { cat.open(c.category!!) }, cat::open)
                        else -> SearchScreen(s, vm::input, vm::search, vm::volume, vm::sort, vm::forget, ::open, u, vm::checkUpdate, { u.release?.let { open(it.url) } }, c, cat::open, cat::loadIndex,
                            CartActions(k.counts, { cart.add(it, s.offers) }, cart::change), onList = cart::open, onStar = vm::star, onBottle = cat::openBottle)
                    } }
                    if (bar) CartBar(k, cart::open)
                    }
                }
            }
            }
        }
    }

    override fun onStart() { super.onStart(); if (!BuildConfig.DEBUG) vm.checkUpdate(); cat.loadIndex() }

    private fun share(text: String) =
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) { }
    }
}
