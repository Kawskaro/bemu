package cl.bemu.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cl.bemu.ui.group.ExpenseEditScreen
import cl.bemu.ui.group.GroupScreen
import cl.bemu.ui.group.GroupsScreen
import cl.bemu.ui.group.MonthCloseScreen
import cl.bemu.ui.split.AssignScreen
import cl.bemu.ui.split.CaptureScreen
import cl.bemu.ui.split.HomeScreen
import cl.bemu.ui.split.ResultScreen
import cl.bemu.ui.split.ReviewScreen
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun AppNav(sharedImage: MutableStateFlow<Uri?>) {
    val nav = rememberNavController()
    val shared by sharedImage.collectAsState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    // Al cambiar de pantalla, el teclado de la anterior no debe quedar abierto tapando la nueva.
    DisposableEffect(nav) {
        val listener = NavController.OnDestinationChangedListener { _, _, _ ->
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }

    LaunchedEffect(shared) {
        if (shared != null) nav.navigate("capture?shared=true") { launchSingleTop = true }
    }

    fun back() { nav.popBackStack() }

    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onNewSplit = { nav.navigate("capture") },
                onOpenReceipt = { id, finished -> nav.navigate(if (finished) "result/$id" else "review/$id") },
                onGroups = { nav.navigate("groups") },
                onOpenGroup = { nav.navigate("group/$it") },
            )
        }
        composable(
            "capture?shared={shared}",
            arguments = listOf(navArgument("shared") { type = NavType.BoolType; defaultValue = false }),
        ) { entry ->
            val fromShare = entry.arguments?.getBoolean("shared") == true
            CaptureScreen(
                sharedUri = if (fromShare) shared else null,
                onSharedConsumed = { sharedImage.value = null },
                onBack = ::back,
                onReady = { id -> nav.navigate("review/$id") { popUpTo("home") } },
            )
        }
        composable("review/{id}") { e ->
            val id = e.arguments?.getString("id")!!
            ReviewScreen(id, onBack = ::back, onContinue = { nav.navigate("assign/$id") })
        }
        composable("assign/{id}") { e ->
            val id = e.arguments?.getString("id")!!
            AssignScreen(id, onBack = ::back, onContinue = { nav.navigate("result/$id") })
        }
        composable("result/{id}") { e ->
            val id = e.arguments?.getString("id")!!
            ResultScreen(
                id,
                onBack = ::back,
                onEdit = { nav.navigate("review/$id") },
                onHome = { nav.popBackStack("home", inclusive = false) },
                onOpenGroup = { gid -> nav.navigate("group/$gid") { popUpTo("home") } },
            )
        }
        composable("groups") {
            GroupsScreen(onBack = ::back, onOpen = { nav.navigate("group/$it") })
        }
        composable("group/{id}") { e ->
            val id = e.arguments?.getString("id")!!
            GroupScreen(
                id,
                onBack = ::back,
                onAddExpense = { nav.navigate("expense/$id/new") },
                onEditExpense = { eid -> nav.navigate("expense/$id/$eid") },
                onScan = { nav.navigate("capture") },
                onOpenReceipt = { rid -> nav.navigate("result/$rid") },
                onClose = { nav.navigate("close/$id") },
            )
        }
        composable("expense/{gid}/{eid}") { e ->
            val gid = e.arguments?.getString("gid")!!
            val eid = e.arguments?.getString("eid")!!
            ExpenseEditScreen(gid, if (eid == "new") null else eid, onBack = ::back)
        }
        composable("close/{gid}") { e ->
            MonthCloseScreen(e.arguments?.getString("gid")!!, onBack = ::back)
        }
    }
}
