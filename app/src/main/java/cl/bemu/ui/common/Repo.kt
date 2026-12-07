package cl.bemu.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.bemu.data.AppState
import cl.bemu.data.Repository

@Composable
fun rememberRepo(): Repository {
    val context = LocalContext.current
    return remember { Repository.get(context) }
}

@Composable
fun appState(): AppState {
    val state by rememberRepo().state.collectAsStateWithLifecycle()
    return state
}
