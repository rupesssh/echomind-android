package com.echomind.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.echomind.core.data.prefs.SettingsDataStore
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.UserSettings
import com.echomind.core.ui.theme.EchoMindTheme
import com.echomind.feature.home.HomeScreen
import com.echomind.feature.report.ReportScreen
import com.echomind.feature.session.SessionScreen
import com.echomind.feature.vault.SettingsBottomSheet
import com.echomind.feature.vault.VaultScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

private object Routes {
    const val HOME = "home"
    const val VAULT = "vault"
    const val REPORT = "report"
    const val SESSION = "session/{minutes}/{resume}"

    fun session(duration: SessionDuration, resume: Boolean = false) =
        "session/${duration.minutes}/$resume"
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsDataStore: SettingsDataStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val quickStartMinutes = intent?.getIntExtra(EXTRA_AUTO_START_MINUTES, -1)?.takeIf { it > 0 }
        setContent {
            val settings by settingsDataStore.settingsFlow.collectAsStateWithLifecycle(UserSettings())
            EchoMindTheme(preference = settings.themePreference) {
                EchoMindNavRoot(quickStartMinutes = quickStartMinutes)
            }
        }
    }

    companion object {
        const val EXTRA_AUTO_START_MINUTES = "com.echomind.extra.AUTO_START_MINUTES"
    }
}

@Composable
private fun EchoMindNavRoot(quickStartMinutes: Int? = null) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    var showSettings by remember { mutableStateOf(false) }

    LaunchedEffect(quickStartMinutes) {
        if (quickStartMinutes != null) {
            val duration = SessionDuration.fromMinutes(quickStartMinutes)
            navController.navigate(Routes.session(duration, resume = false))
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.HOME
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        onStartSession = { duration, resume ->
                            navController.navigate(Routes.session(duration, resume))
                        },
                        onOpenReports = { navController.navigate(Routes.REPORT) },
                        onOpenSettings = { showSettings = true }
                    )
                }

                composable(Routes.VAULT) {
                    VaultScreen(
                        onOpenSettings = { showSettings = true }
                    )
                }

                composable(Routes.REPORT) {
                    ReportScreen(
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = Routes.SESSION,
                    arguments = listOf(
                        navArgument("minutes") { type = NavType.IntType },
                        navArgument("resume") { type = NavType.BoolType }
                    )
                ) { entry ->
                    val minutes = entry.arguments?.getInt("minutes") ?: 5
                    val resume = entry.arguments?.getBoolean("resume") ?: false
                    val duration = SessionDuration.fromMinutes(minutes)
                    SessionScreen(
                        duration = duration,
                        resumeSaved = resume,
                        onExit = { navController.popBackStack(Routes.HOME, inclusive = false) },
                        onOpenReports = {
                            navController.popBackStack(Routes.HOME, inclusive = false)
                            navController.navigate(Routes.REPORT)
                        }
                    )
                }
            }

            if (currentRoute == Routes.HOME || currentRoute == Routes.VAULT) {
                BottomTabPill(
                    activeRoute = currentRoute,
                    onSelect = { route ->
                        if (route != currentRoute) {
                            navController.navigate(route) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                )
            }
        }
    }

    if (showSettings) {
        SettingsBottomSheet(onDismiss = { showSettings = false })
    }
}

@Composable
private fun BottomTabPill(
    activeRoute: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PillTab("Train", activeRoute == Routes.HOME) { onSelect(Routes.HOME) }
            PillTab("Vault", activeRoute == Routes.VAULT) { onSelect(Routes.VAULT) }
        }
    }
}

@Composable
private fun PillTab(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 10.dp)
        )
    }
}
