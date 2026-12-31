package app.fuellog

import androidx.compose.foundation.layout.fillMaxSize
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import app.fuellog.data.ExpenseCategory
import app.fuellog.ui.expense.ExpenseEditScreen
import app.fuellog.ui.reminders.DocumentEditScreen
import app.fuellog.ui.reminders.ReminderEditScreen
import app.fuellog.ui.reminders.RemindersScreen
import androidx.lifecycle.lifecycleScope
import app.fuellog.data.DemoData
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.navigation.compose.currentBackStackEntryAsState
import app.fuellog.domain.CarSummary
import androidx.activity.enableEdgeToEdge
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.fuellog.ui.dashboard.CompareScreen
import app.fuellog.ui.dashboard.DashboardScreen
import app.fuellog.ui.history.HistoryScreen
import app.fuellog.ui.home.HomeScreen
import app.fuellog.ui.refuel.RefuelScreen
import app.fuellog.ui.settings.SettingsScreen
import app.fuellog.ui.theme.FuelLogTheme
import app.fuellog.ui.vehicle.VehicleEditScreen

class MainActivity : ComponentActivity() {
    /** A page the car home screen asked for ("refuel", "reminders" or "dashboard"), until it has been opened. */
    private var carPage by mutableStateOf<String?>(null)
    /** Light or dark as on the car home screen, for this visit only; null follows the app's own setting. */
    private var carDark by mutableStateOf<Boolean?>(null)

    private fun readCarExtras(i: android.content.Intent) {
        carPage = i.getStringExtra("open")?.takeIf { it in setOf("refuel", "reminders", "dashboard") }
        carDark = if (i.hasExtra("dark")) i.getBooleanExtra("dark", false) else null
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readCarExtras(intent)
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.fuellog.ui.common.AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readCarExtras(intent)
        if (savedInstanceState != null) carPage = null // already open, restored by navigation
        // Test-only: `am start ... --ez seed_demo true` fills in demo data. Release builds aren't debuggable.
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable && savedInstanceState == null && intent.getBooleanExtra("seed_demo", false)) {
            lifecycleScope.launch { DemoData.seed((application as FuelLogApp).repo) }
        }
        // Live sync runs only while the app is on screen.
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = (application as FuelLogApp).sync.start()
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = (application as FuelLogApp).sync.stop()
        })
        setContent {
            val ownTheme by (application as FuelLogApp).repo.prefs.theme.collectAsState()
            val glassOn by (application as FuelLogApp).repo.prefs.glass.collectAsState()
            val ambientOn by (application as FuelLogApp).repo.prefs.ambient.collectAsState()
            val themeMode = carDark?.let { if (it) "dark" else "light" } ?: ownTheme
            // Status and navigation bar icons follow the app's theme, not only the phone's.
            val dark = when (themeMode) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
            androidx.compose.runtime.DisposableEffect(dark) {
                val style = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            FuelLogTheme(themeMode, glass = glassOn, ambient = ambientOn) {
                val nav = rememberNavController()
                // The page opened from the car home screen. Leaving it returns there instead of to this app's first page.
                var carEntry by rememberSaveable { mutableStateOf<String?>(null) }
                val back: () -> Unit = {
                    if (carEntry != null && nav.currentBackStackEntry?.id == carEntry) finish() else nav.popBackStack()
                }
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                app.fuellog.ui.theme.AmbientBackground()
                // Screens are glass over one shared light; fade one out before the next fades in so they never overlap.
                NavHost(
                    nav, startDestination = "home",
                    enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180, delayMillis = 90)) },
                    exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)) },
                    popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180, delayMillis = 90)) },
                    popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)) },
                ) {
                    composable("home") {
                        HomeScreen(
                            onAddVehicle = { nav.navigate("vehicle") },
                            onEditVehicle = { nav.navigate("vehicle?id=$it") },
                            onRefuel = { nav.navigate("refuel/$it") },
                            onEditEntry = { v, e -> nav.navigate("refuel/$v?entryId=$e") },
                            onHistory = { nav.navigate("history/$it") },
                            onImport = { nav.navigate("import") },
                            onSettings = { nav.navigate("settings") },
                            onDashboard = { nav.navigate("dashboard/$it") },
                            onCompare = { nav.navigate("compare") },
                            onAddExpense = { nav.navigate("expense/$it") },
                            onReminders = { nav.navigate("reminders/$it") },
                            onCustomise = { nav.navigate("tiles") },
                        )
                    }
                    composable(
                        "vehicle?id={id}",
                        arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { entry ->
                        VehicleEditScreen(entry.arguments?.getString("id"), onDone = back)
                    }
                    composable(
                        "refuel/{vehicleId}?entryId={entryId}",
                        arguments = listOf(
                            navArgument("vehicleId") { type = NavType.StringType },
                            navArgument("entryId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        ),
                    ) { entry ->
                        RefuelScreen(
                            vehicleId = entry.arguments!!.getString("vehicleId")!!,
                            entryId = entry.arguments?.getString("entryId"),
                            onDone = back,
                        )
                    }
                    composable(
                        "history/{vehicleId}?tab={tab}",
                        arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 }),
                    ) { entry ->
                        val vehicleId = entry.arguments!!.getString("vehicleId")!!
                        HistoryScreen(
                            vehicleId = vehicleId,
                            initialTab = entry.arguments!!.getInt("tab"),
                            onBack = back,
                            onEdit = { nav.navigate("refuel/$vehicleId?entryId=$it") },
                            onAdd = { nav.navigate("refuel/$vehicleId") },
                            onEditExpense = { nav.navigate("expense/$vehicleId?id=$it") },
                            onAddExpense = { nav.navigate("expense/$vehicleId") },
                        )
                    }
                    composable(
                        "expense/{vehicleId}?id={id}&cat={cat}&note={note}&odo={odo}",
                        arguments = listOf(
                            navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("cat") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("note") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("odo") { type = NavType.StringType; nullable = true; defaultValue = null },
                        ),
                    ) { entry ->
                        val a = entry.arguments!!
                        ExpenseEditScreen(
                            vehicleId = a.getString("vehicleId")!!,
                            expenseId = a.getString("id"),
                            presetCategory = a.getString("cat")?.let { c -> ExpenseCategory.entries.firstOrNull { it.name == c } },
                            presetNote = a.getString("note"),
                            presetOdometer = a.getString("odo")?.toDoubleOrNull(),
                            onDone = back,
                        )
                    }
                    composable("reminders/{vehicleId}") { entry ->
                        val vehicleId = entry.arguments!!.getString("vehicleId")!!
                        RemindersScreen(
                            vehicleId = vehicleId,
                            onBack = back,
                            onAddReminder = { nav.navigate("reminder/$vehicleId") },
                            onEditReminder = { nav.navigate("reminder/$vehicleId?id=$it") },
                            onAddDocument = { nav.navigate("document/$vehicleId") },
                            onEditDocument = { nav.navigate("document/$vehicleId?id=$it") },
                            onLogCost = { title, odo -> nav.navigate("expense/$vehicleId?cat=SERVICE&note=${Uri.encode(title)}&odo=${odo}") },
                            onAddPart = { nav.navigate("part/$vehicleId") },
                            onEditPart = { nav.navigate("part/$vehicleId?id=$it") },
                        )
                    }
                    composable(
                        PART_ROUTE,
                        arguments = listOf(
                            navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                            navArgument("replace") { type = NavType.BoolType; defaultValue = false },
                        ),
                    ) { entry ->
                        val vehicleId = entry.arguments!!.getString("vehicleId")!!
                        app.fuellog.ui.reminders.PartEditScreen(
                            vehicleId, entry.arguments?.getString("id"), entry.arguments!!.getBoolean("replace"),
                            onReplace = { id -> nav.navigate("part/$vehicleId?id=$id&replace=true") { popUpTo(PART_ROUTE) { inclusive = true } } },
                            onDone = back,
                        )
                    }
                    composable("tiles") { app.fuellog.ui.home.CustomiseHomeScreen(onBack = back) }
                    composable(
                        "reminder/{vehicleId}?id={id}",
                        arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { entry ->
                        ReminderEditScreen(entry.arguments!!.getString("vehicleId")!!, entry.arguments?.getString("id"), onDone = back)
                    }
                    composable(
                        "document/{vehicleId}?id={id}",
                        arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { entry ->
                        DocumentEditScreen(entry.arguments!!.getString("vehicleId")!!, entry.arguments?.getString("id"), onDone = back)
                    }
                    composable("dashboard/{vehicleId}") { entry ->
                        DashboardScreen(
                            vehicleId = entry.arguments!!.getString("vehicleId")!!,
                            onBack = back,
                            onCompare = { nav.navigate("compare") },
                        )
                    }
                    composable("compare") { CompareScreen(onBack = back) }
                    composable("settings") { SettingsScreen(onBack = back, onSync = { nav.navigate("sync") }, onImport = { nav.navigate("import") }) }
                    composable("import") {
                        // A fresh first page, so it opens on the vehicle just imported (or without it, after an undo).
                        app.fuellog.ui.imports.ImportScreen(onBack = back, onOpenVehicle = { nav.navigate("home") { popUpTo("home") { inclusive = true } } })
                    }
                    composable("sync") { app.fuellog.ui.sync.SyncScreen(onBack = back) }
                }
                }
                app.fuellog.update.UpdatePrompt()
                val current by nav.currentBackStackEntryAsState()
                BackHandler(enabled = carEntry != null && current?.id == carEntry) { finish() }
                LaunchedEffect(carPage) {
                    val page = carPage ?: return@LaunchedEffect
                    // Already on that page, perhaps half filled in: keep it as it is.
                    val here = nav.currentBackStackEntry
                    if (carEntry != null && here?.id == carEntry && here?.destination?.route?.startsWith("$page/") == true) {
                        carPage = null
                        return@LaunchedEffect
                    }
                    val repo = (application as FuelLogApp).repo
                    nav.popBackStack("home", inclusive = false)
                    val car = CarSummary.pick(repo.allVehiclesNow(), repo.prefs.selectedVehicleId)
                    if (car != null) {
                        nav.navigate("$page/${car.id}")
                        carEntry = nav.currentBackStackEntry?.id
                    }
                    carPage = null
                }
            }
        }
    }
}

private const val PART_ROUTE = "part/{vehicleId}?id={id}&replace={replace}"
