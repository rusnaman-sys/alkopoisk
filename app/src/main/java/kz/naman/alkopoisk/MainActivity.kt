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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val vm: SearchViewModel by viewModels()
    private val cat: CatalogViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(t), SystemBarStyle.dark(t))
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            val u by vm.update.collectAsStateWithLifecycle()
            val c by cat.state.collectAsStateWithLifecycle()
            val list = key(c.category?.id, c.filter, c.sort) { rememberLazyListState() } // место в списке не теряется после карточки
            BackHandler(enabled = s.query != null || c.category != null) { if (!cat.back()) vm.home() }
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val p = c.product
                    when {
                        p != null -> ProductScreen(p, { cat.back() }, cat::volume, cat::byLitre, ::open)
                        c.category != null -> CategoryScreen(c, list, { cat.back() }, cat::filter, cat::sort, { cat.open(c.category!!) }, cat::open)
                        else -> SearchScreen(s, vm::input, vm::search, vm::volume, vm::sort, vm::forget, ::open, u, vm::checkUpdate, ::update, c, cat::open, cat::loadIndex)
                    }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); vm.checkUpdate() }

    private fun update() {
        if (!Updater.canInstall(this)) Updater.askPermission(this)
        else vm.downloadUpdate { Updater.install(this, it) }
    }

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) { }
    }
}
