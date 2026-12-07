package cl.bemu

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.flow.MutableStateFlow
import cl.bemu.ui.AppNav
import cl.bemu.ui.theme.BemuTheme

class MainActivity : ComponentActivity() {

    /** Imagen recibida desde "Compartir" en otra app (Fotos, WhatsApp…). */
    private val sharedImage = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Sin google-services.json no hace nada y la app queda solo en el teléfono.
        cl.bemu.data.CloudSync.get(this).start()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            BemuTheme {
                AppNav(sharedImage = sharedImage)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            sharedImage.value = uri
        }
    }
}
