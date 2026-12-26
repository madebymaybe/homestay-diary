package io.github.madebymaybe.homestaydiary

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.madebymaybe.homestaydiary.ui.BookingsScreen
import io.github.madebymaybe.homestaydiary.ui.BookingEditScreen
import io.github.madebymaybe.homestaydiary.ui.CalendarGridScreen
import io.github.madebymaybe.homestaydiary.ui.EditRequest
import io.github.madebymaybe.homestaydiary.ui.SettingsScreen
import io.github.madebymaybe.homestaydiary.ui.TodayScreen
import io.github.madebymaybe.homestaydiary.ui.theme.HomestayDiaryTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels {
        val app = application as HomestayDiaryApp
        MainViewModel.Factory(app.container.repository, applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Startup sync belongs to the first Activity, never Application.onCreate.
        (application as HomestayDiaryApp).container.runStartupSyncOnce()
        // The screen header is always dark teal, so status bar icons should always be light.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT))
        setContent {
            HomestayDiaryTheme {
                HomestayDiaryRoot(viewModel)
            }
        }
    }
}

private enum class AppTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Filled.Home),
    CALENDAR("Calendar", Icons.Filled.DateRange),
    BOOKINGS("Bookings", Icons.AutoMirrored.Filled.List),
    SETTINGS("Settings", Icons.Filled.Settings)
}

/** -1 stands for "not set" because primitive saveable state cannot hold null reliably. */
private const val NO_ID = -1L

@Composable
private fun HomestayDiaryRoot(viewModel: MainViewModel) {
    var tabName by rememberSaveable { mutableStateOf(AppTab.TODAY.name) }
    val tab = AppTab.entries.firstOrNull { it.name == tabName } ?: AppTab.TODAY

    // Editor navigation and its prefill survive rotation and process death as plain primitives.
    var editActive by rememberSaveable { mutableStateOf(false) }
    var editBookingId by rememberSaveable { mutableStateOf(NO_ID) }
    var editPresetUnitId by rememberSaveable { mutableStateOf(NO_ID) }
    var editPresetDateEpochDay by rememberSaveable { mutableStateOf(NO_ID) }
    var editPresetWholeVilla by rememberSaveable { mutableStateOf(false) }

    val openNewBooking: (Long?, Long?, Boolean) -> Unit = { unitId, epochDay, wholeVilla ->
        editBookingId = NO_ID
        editPresetUnitId = unitId ?: NO_ID
        editPresetDateEpochDay = epochDay ?: NO_ID
        editPresetWholeVilla = wholeVilla
        editActive = true
    }
    val openExistingBooking: (Long) -> Unit = { bookingId ->
        editBookingId = bookingId
        editPresetUnitId = NO_ID
        editPresetDateEpochDay = NO_ID
        editPresetWholeVilla = false
        editActive = true
    }
    val closeEditor: () -> Unit = {
        editActive = false
        editBookingId = NO_ID
        editPresetUnitId = NO_ID
        editPresetDateEpochDay = NO_ID
        editPresetWholeVilla = false
    }

    BackHandler(enabled = editActive) {
        closeEditor()
    }

    if (editActive) {
        val request = EditRequest(
            bookingId = editBookingId.takeIf { it >= 0L },
            presetUnitId = editPresetUnitId.takeIf { it >= 0L },
            presetDateEpochDay = editPresetDateEpochDay.takeIf { it >= 0L },
            presetWholeVilla = editPresetWholeVilla
        )
        BookingEditScreen(
            viewModel = viewModel,
            request = request,
            onClose = closeEditor
        )
        return
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            val density = LocalDensity.current
            // Keep the four tab labels readable at very large system font sizes.
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))
            ) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp
                ) {
                    AppTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tabName = item.name },
                            icon = {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(26.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = 16.sp,
                                        lineHeight = 20.sp
                                    ),
                                    textAlign = TextAlign.Center,
                                    maxLines = 1
                                )
                            },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (tab) {
                AppTab.TODAY -> TodayScreen(
                    viewModel = viewModel,
                    onEditBooking = { booking -> openExistingBooking(booking.id) }
                )
                AppTab.CALENDAR -> CalendarGridScreen(
                    viewModel = viewModel,
                    onNewBooking = { unitId, epochDay, wholeVilla ->
                        openNewBooking(unitId, epochDay, wholeVilla)
                    },
                    onEditBooking = { booking -> openExistingBooking(booking.id) }
                )
                AppTab.BOOKINGS -> BookingsScreen(
                    viewModel = viewModel,
                    onNewBooking = { openNewBooking(null, null, false) },
                    onEditBooking = { booking -> openExistingBooking(booking.id) }
                )
                AppTab.SETTINGS -> SettingsScreen(viewModel = viewModel)
            }
        }
    }
}
