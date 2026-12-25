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
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val vm: SearchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(t), SystemBarStyle.dark(t))
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            val u by vm.update.collectAsStateWithLifecycle()
            BackHandler(enabled = s.query != null) { vm.home() }
            AppTheme { SearchScreen(s, vm::input, vm::search, vm::volume, vm::sort, vm::forget, ::open, u, vm::checkUpdate, ::update) }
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
