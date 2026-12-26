package io.github.madebymaybe.homestaydiary.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.madebymaybe.homestaydiary.BackupUiState
import io.github.madebymaybe.homestaydiary.BuildConfig
import io.github.madebymaybe.homestaydiary.MainViewModel
import io.github.madebymaybe.homestaydiary.data.BackupData
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.HomestayRepository
import io.github.madebymaybe.homestaydiary.data.IcalFeedEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import io.github.madebymaybe.homestaydiary.sync.CalendarInfo
import io.github.madebymaybe.homestaydiary.sync.HttpIcalFetcher
import io.github.madebymaybe.homestaydiary.ui.components.AppCard
import io.github.madebymaybe.homestaydiary.ui.components.CardActionButton
import io.github.madebymaybe.homestaydiary.ui.components.EmptyStateCard
import io.github.madebymaybe.homestaydiary.ui.components.PrimaryButton
import io.github.madebymaybe.homestaydiary.ui.components.ScreenHeader
import io.github.madebymaybe.homestaydiary.ui.components.SecondaryButton
import io.github.madebymaybe.homestaydiary.ui.components.SectionTitle
import kotlinx.coroutines.launch
import java.time.LocalDate

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun hasCalendarPermissions(context: Context): Boolean {
    val read = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
    val write = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
    return read && write
}

private fun accountLabel(accountName: String, accountType: String): String = when {
    accountType.equals(CalendarContract.ACCOUNT_TYPE_LOCAL, ignoreCase = true) -> "$accountName (phone only)"
    accountType.contains("google", ignoreCase = true) -> "$accountName (Google)"
    else -> "$accountName ($accountType)"
}

/** Section title plus a short plain-language helper line explaining what the section does. */
@Composable
private fun SettingsSectionHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionTitle(title)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Shows scheme and host only, so private iCal tokens are not visible at a glance. */
internal fun maskIcalUrl(raw: String): String {
    return try {
        val uri = Uri.parse(raw)
        val scheme = uri.scheme ?: return "Hidden link"
        val host = uri.host ?: return "$scheme://\u2026 (hidden)"
        val hasMore = !uri.path.isNullOrBlank() || uri.query != null
        if (hasMore) "$scheme://$host/\u2026 (hidden)" else "$scheme://$host (hidden)"
    } catch (_: Exception) {
        "Hidden link"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val units by viewModel.units.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val blocks by viewModel.blocks.collectAsStateWithLifecycle()
    val backupState by viewModel.backupState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = context.findActivity()

    var hasCalendarPermission by remember { mutableStateOf(hasCalendarPermissions(context)) }
    var calendarPermissionPermanentlyDenied by remember { mutableStateOf(false) }
    var allCalendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    var calendarsLoaded by remember { mutableStateOf(false) }
    var calendarReloadKey by remember { mutableStateOf(0) }
    var pendingOpenConnect by remember { mutableStateOf(false) }
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showPermissionDeniedDialog by remember { mutableStateOf(false) }
    var showConnectDialog by remember { mutableStateOf(false) }
    var localFallbackAccount by remember { mutableStateOf<String?>(null) }
    var pendingConnectCalendar by remember { mutableStateOf<CalendarInfo?>(null) }

    val openAppSettings: () -> Unit = {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
            context.startActivity(intent)
        } catch (_: Exception) {
            scope.launch { snackbarHostState.showSnackbar("Could not open app settings. Open your phone's Settings app manually.") }
        }
    }

    // Refresh permission state whenever the user comes back (for example from Android Settings).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = hasCalendarPermissions(context)
                hasCalendarPermission = granted
                if (granted) {
                    calendarPermissionPermanentlyDenied = false
                    calendarReloadKey++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val granted = hasCalendarPermissions(context)
        hasCalendarPermission = granted
        if (granted) {
            calendarPermissionPermanentlyDenied = false
            pendingOpenConnect = true
            calendarReloadKey++
        } else {
            val canAskAgain = activity?.shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR) ?: false
            if (canAskAgain) {
                scope.launch {
                    snackbarHostState.showSnackbar("Calendar permission is needed to connect a calendar. You can try again any time.")
                }
            } else {
                calendarPermissionPermanentlyDenied = true
                showPermissionDeniedDialog = true
            }
        }
    }

    LaunchedEffect(hasCalendarPermission, calendarReloadKey) {
        calendarsLoaded = false
        allCalendars = if (hasCalendarPermission) viewModel.loadReadableCalendars() else emptyList()
        calendarsLoaded = true
        if (pendingOpenConnect && hasCalendarPermission) {
            pendingOpenConnect = false
            showConnectDialog = true
        }
    }

    val requestConnect: () -> Unit = {
        if (hasCalendarPermission) {
            pendingOpenConnect = true
            calendarReloadKey++
        } else {
            showPermissionDialog = true
        }
    }

    val connectCalendar: (CalendarInfo) -> Unit = { calendar ->
        showConnectDialog = false
        pendingConnectCalendar = null
        scope.launch {
            val report = viewModel.connectCalendar(calendar)
            snackbarHostState.showSnackbar(report.message)
        }
    }

    val createAndConnect: (String, String) -> Unit = { accountName, accountType ->
        scope.launch {
            val created = viewModel.createCalendar(accountName, accountType)
            if (created != null) {
                showConnectDialog = false
                localFallbackAccount = null
                val report = viewModel.connectCreatedCalendar(created)
                snackbarHostState.showSnackbar("Calendar connected. ${report.message}")
            } else if (accountType.equals(CalendarContract.ACCOUNT_TYPE_LOCAL, ignoreCase = true)) {
                snackbarHostState.showSnackbar("Could not create a phone-only calendar on this device.")
            } else {
                showConnectDialog = false
                localFallbackAccount = accountName
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ScreenHeader(
                title = "Settings",
                subtitle = "Rooms, calendar, booking sources and backup"
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "property") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Property")
                    PropertyCard(viewModel = viewModel, propertyName = settings.propertyName)
                }
            }
            item(key = "rooms") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Rooms")
                    RoomsCard(
                        viewModel = viewModel,
                        units = units,
                        bookings = bookings,
                        feeds = feeds,
                        blocks = blocks,
                        snackbarHostState = snackbarHostState
                    )
                }
            }
            item(key = "calendar") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader(
                        title = "Your bookings \u2194 one calendar",
                        subtitle = "Two-way. Your bookings are copied into one calendar on this phone; edits you make in that calendar come back. " +
                            "Your phone's calendar account carries it to Google Calendar or CalDAV."
                    )
                    CalendarSyncCard(
                        viewModel = viewModel,
                        settings = settings,
                        bookings = bookings,
                        snackbarHostState = snackbarHostState,
                        onRequestConnect = requestConnect,
                        hasPermission = hasCalendarPermission,
                        permissionPermanentlyDenied = calendarPermissionPermanentlyDenied,
                        onOpenAppSettings = openAppSettings
                    )
                }
            }
            item(key = "sources") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader(
                        title = "Booking website links (iCal)",
                        subtitle = "The app downloads these links itself every 6 hours \u2014 Google Calendar is not involved. " +
                            "go-mmt gives one link per room: add each link separately and map it to that room."
                    )
                    SourcesCard(
                        viewModel = viewModel,
                        feeds = feeds,
                        units = units,
                        snackbarHostState = snackbarHostState
                    )
                }
            }
            item(key = "device-calendars") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader(
                        title = "Mirror another calendar (read-only)",
                        subtitle = "Use this only when a booking website gives you no link to paste: subscribe to its link in Google Calendar, " +
                            "then tick that calendar here. Updates arrive at Google's slower pace (often hours), and every event blocks the Whole Villa."
                    )
                    DeviceCalendarsCard(
                        viewModel = viewModel,
                        settings = settings,
                        allCalendars = allCalendars,
                        calendarsLoaded = calendarsLoaded,
                        hasPermission = hasCalendarPermission,
                        snackbarHostState = snackbarHostState
                    )
                }
            }
            item(key = "backup") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("Backup")
                    BackupCard(viewModel = viewModel, backupState = backupState)
                }
            }
            item(key = "about") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("About")
                    AboutCard()
                }
            }
        }
    }

    // ---------------- Blocking progress while a backup is being read, saved, imported or synced ----------------
    if (backupState.busyLabel != null) {
        Dialog(
            onDismissRequest = { },
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = backupState.busyLabel.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Please keep the app open. This will only take a moment.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // ---------------- Permission rationale ----------------
    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text("Allow calendar access?") },
            text = {
                Text(
                    "Homestay Diary needs calendar access to copy your bookings into a calendar on this phone and to read changes you make there. " +
                        "Your calendar data stays on your phone and in your own calendar account. The app has no servers and no accounts."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showPermissionDialog = false
                    permissionLauncher.launch(
                        arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                    )
                }) { Text("Allow calendar access", style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDialog = false }) {
                    Text("Not now", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    // ---------------- Permanently denied: send the user to Android app settings ----------------
    if (showPermissionDeniedDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDeniedDialog = false },
            title = { Text("Calendar permission is off") },
            text = {
                Text(
                    "Android is not asking for calendar permission any more because it was turned off for Homestay Diary. " +
                        "Open the app settings, choose Permissions, and allow Calendar access. Then come back to this screen."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showPermissionDeniedDialog = false
                    openAppSettings()
                }) { Text("Open app settings", style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDeniedDialog = false }) {
                    Text("Not now", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    // ---------------- Connect calendar dialog ----------------
    if (showConnectDialog) {
        val writable = allCalendars
            .filter { it.accessLevel >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR }
            .sortedWith(compareBy({ it.accountName.lowercase() }, { it.displayName.lowercase() }))
        val groups = writable.groupBy { it.accountName to it.accountType }
        AlertDialog(
            onDismissRequest = { showConnectDialog = false },
            title = { Text("Connect a calendar") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Pick a calendar that is only for Homestay Diary. Every event already in the calendar you pick is imported as a booking the first time you sync. You can disconnect at any time.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Never pick the same calendar that holds a booking website's subscription \u2014 its events would be imported as your bookings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        "Booking website links do not belong here. For example, go-mmt gives one link per room: add each link separately under Booking website links and choose its room. " +
                            "A single link that covers the whole property should be mapped to Whole Villa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!calendarsLoaded) {
                        Text("Looking for calendars\u2026", style = MaterialTheme.typography.bodyLarge)
                    } else if (groups.isEmpty()) {
                        Text(
                            "No calendar with write access was found on this phone. You can create a phone-only calendar. It works on this phone but is not synced to Google.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        PrimaryButton(
                            text = "Create a phone-only calendar",
                            onClick = { createAndConnect("Homestay Diary", CalendarContract.ACCOUNT_TYPE_LOCAL) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        groups.forEach { (account, calendars) ->
                            val accountType = account.second
                            val isLocal = accountType.equals(CalendarContract.ACCOUNT_TYPE_LOCAL, ignoreCase = true)
                            Text(
                                text = accountLabel(account.first, accountType),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (isLocal) {
                                SecondaryButton(
                                    text = "Create \"Homestay Diary\" calendar",
                                    onClick = { createAndConnect(account.first, accountType) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else if (accountType.contains("google", ignoreCase = true)) {
                                Text(
                                    text = "To keep bookings on Google Calendar, first create a separate calendar named \"Homestay Diary\" in the Google Calendar app or on the web, then pick it here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            calendars.forEach { calendar ->
                                val countText = when (calendar.eventCount) {
                                    0 -> "empty"
                                    1 -> "1 event"
                                    else -> "${calendar.eventCount} events"
                                }
                                SecondaryButton(
                                    text = "Use ${calendar.displayName} ($countText)",
                                    onClick = {
                                        if (calendar.eventCount > 0) {
                                            showConnectDialog = false
                                            pendingConnectCalendar = calendar
                                        } else {
                                            connectCalendar(calendar)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showConnectDialog = false }) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    // ---------------- Explicit confirmation before picking a calendar that already has events ----------------
    val nonEmptyCalendar = pendingConnectCalendar
    if (nonEmptyCalendar != null) {
        AlertDialog(
            onDismissRequest = { pendingConnectCalendar = null },
            title = { Text("Use a calendar that is not empty?") },
            text = {
                Text(
                    "\"${nonEmptyCalendar.displayName}\" already has ${nonEmptyCalendar.eventCount} " +
                        "${if (nonEmptyCalendar.eventCount == 1) "event" else "events"}.\n\n" +
                        "Every event already in this calendar will be imported as a booking. Use a calendar that is only for your homestay.\n\n" +
                        "Continue with this calendar?"
                )
            },
            confirmButton = {
                TextButton(onClick = { connectCalendar(nonEmptyCalendar) }) {
                    Text("Use this calendar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingConnectCalendar = null
                    showConnectDialog = true
                }) {
                    Text("Go back", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    // ---------------- Local calendar fallback ----------------
    val fallbackAccount = localFallbackAccount
    if (fallbackAccount != null) {
        AlertDialog(
            onDismissRequest = { localFallbackAccount = null },
            title = { Text("Could not create calendar in that account") },
            text = {
                Text(
                    "The phone did not allow creating a calendar under \"$fallbackAccount\". " +
                        "You can create a phone-only (local) calendar instead. It works on this phone but is not synced to Google."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    localFallbackAccount = null
                    createAndConnect("Homestay Diary", CalendarContract.ACCOUNT_TYPE_LOCAL)
                }) { Text("Create local calendar", style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = {
                TextButton(onClick = { localFallbackAccount = null }) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@Composable
private fun PropertyCard(viewModel: MainViewModel, propertyName: String) {
    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = propertyName,
                onValueChange = { viewModel.setPropertyName(it) },
                label = { Text("Property name") },
                placeholder = { Text("For example, Green Hill Homestay") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "This name appears at the top of the Today screen. Changes are saved as you type.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomsCard(
    viewModel: MainViewModel,
    units: List<UnitEntity>,
    bookings: List<BookingEntity>,
    feeds: List<IcalFeedEntity>,
    blocks: List<ExternalBlockEntity>,
    snackbarHostState: SnackbarHostState
) {
    val scope = rememberCoroutineScope()
    var editTarget by remember { mutableStateOf<UnitEntity?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<UnitEntity?>(null) }
    var blockedMessage by remember { mutableStateOf<String?>(null) }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "${units.size} of ${HomestayRepository.MAX_ROOMS} rooms. Rename rooms or give them your own colours.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            units.forEach { unit ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(unit.colorArgb))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = unit.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CardActionButton(text = "Edit room", onClick = { editTarget = unit })
                            CardActionButton(
                                text = "Delete room",
                                onClick = {
                                    val bookingCount = bookings.count { it.unitId == unit.id }
                                    val feedCount = feeds.count { it.unitId == unit.id }
                                    val blockCount = blocks.count { it.unitId == unit.id }
                                    if (units.size <= 1) {
                                        blockedMessage = "${unit.name} cannot be deleted because at least one room is needed."
                                    } else if (bookingCount > 0) {
                                        blockedMessage = "${unit.name} cannot be deleted because $bookingCount ${if (bookingCount == 1) "booking uses" else "bookings use"} it. Move or delete those bookings first."
                                    } else if (feedCount > 0 || blockCount > 0) {
                                        blockedMessage = "${unit.name} cannot be deleted because an external booking source is mapped to it. Change or delete that source first."
                                    } else {
                                        deleteConfirmTarget = unit
                                    }
                                },
                                enabled = units.size > 1
                            )
                        }
                    }
                }
            }
            PrimaryButton(
                text = "Add room",
                onClick = {
                    scope.launch {
                        val added = viewModel.addUnit()
                        snackbarHostState.showSnackbar(
                            if (added != null) "Added ${added.name}." else "You can have at most 12 rooms."
                        )
                    }
                },
                enabled = units.size < HomestayRepository.MAX_ROOMS,
                modifier = Modifier.fillMaxWidth()
            )
            if (units.size <= 1) {
                Text(
                    text = "At least one room is needed, so the last room cannot be deleted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    val edit = editTarget
    if (edit != null) {
        EditRoomDialog(
            unit = edit,
            onDismiss = { editTarget = null },
            onSave = { name, color ->
                scope.launch {
                    val ok = viewModel.updateUnit(edit.id, name, color)
                    if (ok) {
                        editTarget = null
                        snackbarHostState.showSnackbar("Room updated.")
                    }
                }
            }
        )
    }

    val toDelete = deleteConfirmTarget
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("Delete ${toDelete.name}?") },
            text = { Text("No bookings or booking sources use this room, so it is safe to delete. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteConfirmTarget = null
                    scope.launch {
                        val deleted = viewModel.deleteUnit(toDelete.id)
                        snackbarHostState.showSnackbar(
                            if (deleted) "${toDelete.name} was deleted." else "${toDelete.name} was not deleted because it is in use."
                        )
                    }
                }) {
                    Text("Delete room", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("Keep room", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    val message = blockedMessage
    if (message != null) {
        AlertDialog(
            onDismissRequest = { blockedMessage = null },
            title = { Text("Room cannot be deleted") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { blockedMessage = null }) {
                    Text("OK", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditRoomDialog(
    unit: UnitEntity,
    onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit
) {
    var name by remember(unit.id) { mutableStateOf(unit.name) }
    var color by remember(unit.id) { mutableStateOf(unit.colorArgb) }
    var nameError by remember(unit.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit room") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        if (it.isNotBlank()) nameError = false
                    },
                    label = { Text("Room name") },
                    singleLine = true,
                    isError = nameError,
                    supportingText = if (nameError) {
                        { Text("Please enter a room name.") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Room colour", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RoomPalette.colors.forEachIndexed { index, argb ->
                        val selected = color == argb
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                                .selectable(selected = selected, onClick = { color = argb }, role = Role.RadioButton)
                                .semantics { contentDescription = "Room colour ${index + 1}" },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Text("\u2713", color = Color.White, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isBlank()) nameError = true else onSave(name, color)
            }) { Text("Save room", style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", style = MaterialTheme.typography.labelLarge) }
        }
    )
}

@Composable
private fun CalendarSyncCard(
    viewModel: MainViewModel,
    settings: io.github.madebymaybe.homestaydiary.data.AppSettings,
    bookings: List<BookingEntity>,
    snackbarHostState: SnackbarHostState,
    onRequestConnect: () -> Unit,
    hasPermission: Boolean,
    permissionPermanentlyDenied: Boolean,
    onOpenAppSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showAcceptDeletionsConfirm by remember { mutableStateOf(false) }
    var connectionProblem by remember { mutableStateOf<String?>(null) }
    var connectionCheckKey by remember { mutableStateOf(0) }
    val outOfSync by viewModel.calendarOutOfSync.collectAsStateWithLifecycle()
    val pendingCount = bookings.count { it.dirty || (it.calendarEventId == null && it.status != BookingStatus.CANCELLED) }

    // Re-validate the stored calendar identity whenever the connection settings or permission change.
    LaunchedEffect(
        settings.calendarId,
        settings.calendarAccountName,
        settings.calendarAccountType,
        settings.calendarDisplayName,
        settings.calendarOwnerAccount,
        hasPermission,
        connectionCheckKey
    ) {
        connectionProblem = if (settings.isCalendarConnected) viewModel.checkCalendarConnection() else null
    }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (settings.isCalendarConnected) {
                if (!hasPermission) {
                    Text(
                        text = "Calendar access is off \u2014 turn on in settings to keep syncing.",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    SecondaryButton(
                        text = "Open app settings",
                        onClick = onOpenAppSettings,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val problem = connectionProblem
                if (problem != null && hasPermission) {
                    Text(
                        text = "Calendar needs reconnect: $problem",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    PrimaryButton(
                        text = "Reconnect calendar",
                        onClick = onRequestConnect,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Bookings are safe in the app. Reconnect to start syncing again; nothing is deleted from the old calendar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val warning = outOfSync
                if (warning != null && hasPermission && problem == null) {
                    Surface(
                        color = Color(0xFFFFF3CD),
                        contentColor = Color(0xFF4A3500),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, Color(0xFFD99A00)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = warning.message,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = "${warning.missingCount} ${if (warning.missingCount == 1) "booking is" else "bookings are"} missing from the calendar.",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            PrimaryButton(
                                text = "Accept these deletions (cancel ${warning.missingCount})",
                                onClick = { showAcceptDeletionsConfirm = true },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                Text(
                    text = "Connected: ${settings.calendarDisplayName.ifBlank { "Calendar" }}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Account: ${settings.calendarAccountName.ifBlank { "Unknown" }} (${settings.calendarAccountType})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (settings.lastSyncAt > 0) "Last synced: ${UiFormat.dateTime(settings.lastSyncAt)}" else "Not synced yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (pendingCount > 0) {
                    Text(
                        text = "$pendingCount ${if (pendingCount == 1) "booking is" else "bookings are"} waiting to be copied to the calendar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                PrimaryButton(
                    text = if (pendingCount > 0) "Sync pending bookings" else "Sync now",
                    onClick = {
                        scope.launch {
                            val outcome = viewModel.syncEverything()
                            snackbarHostState.showSnackbar(outcome.message)
                            connectionCheckKey++
                        }
                    },
                    enabled = hasPermission && problem == null,
                    modifier = Modifier.fillMaxWidth()
                )
                SecondaryButton(
                    text = "Disconnect calendar",
                    onClick = { showDisconnectConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                if (!hasPermission && permissionPermanentlyDenied) {
                    Text(
                        text = "Calendar access is off \u2014 turn on in settings to use calendar sync.",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    SecondaryButton(
                        text = "Open app settings",
                        onClick = onOpenAppSettings,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    text = "Not connected",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Connect a calendar to copy bookings into your Google or phone calendar and to bring back changes you make there. Without a calendar, the app still works fully on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (pendingCount > 0) {
                    Text(
                        text = "$pendingCount ${if (pendingCount == 1) "booking is" else "bookings are"} waiting for a calendar. They will be copied after you connect one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                PrimaryButton(
                    text = "Connect calendar",
                    onClick = onRequestConnect,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                text = "How it works: Homestay Diary uses the phone's own calendar storage (CalendarContract). The phone or Google account syncs that calendar to Google Calendar or CalDAV. The app never talks to Google directly.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    val pendingDeletions = outOfSync
    if (showAcceptDeletionsConfirm && pendingDeletions != null) {
        val count = pendingDeletions.missingCount
        val bookingWord = if (count == 1) "booking" else "bookings"
        AlertDialog(
            onDismissRequest = { showAcceptDeletionsConfirm = false },
            title = { Text("Cancel these $count $bookingWord?") },
            text = {
                Text(
                    "The connected calendar no longer has the events for $count $bookingWord. " +
                        "Accepting these deletions marks ${if (count == 1) "it" else "them"} as Cancelled in the app and removes " +
                        "${if (count == 1) "it" else "them"} from the active calendar view.\n\n" +
                        "Only do this if you really deleted these events in Google Calendar or another calendar app. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAcceptDeletionsConfirm = false
                    scope.launch {
                        val outcome = viewModel.acceptCalendarDeletions()
                        snackbarHostState.showSnackbar(outcome.message)
                        connectionCheckKey++
                    }
                }) {
                    Text(
                        "Yes, cancel $count $bookingWord",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showAcceptDeletionsConfirm = false }) {
                    Text("Keep bookings", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    if (showDisconnectConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            title = { Text("Disconnect calendar?") },
            text = {
                Text("Bookings stay in the app, but they will no longer sync with this calendar. Events already in the calendar are not deleted. All active bookings are queued to copy to the next calendar you connect.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showDisconnectConfirm = false
                    scope.launch {
                        viewModel.disconnectCalendar()
                        connectionCheckKey++
                        snackbarHostState.showSnackbar("Calendar disconnected. Bookings are waiting to sync to the next calendar you connect.")
                    }
                }) {
                    Text("Disconnect", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectConfirm = false }) {
                    Text("Keep connected", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SourcesCard(
    viewModel: MainViewModel,
    feeds: List<IcalFeedEntity>,
    units: List<UnitEntity>,
    snackbarHostState: SnackbarHostState
) {
    val scope = rememberCoroutineScope()
    val unitsById = remember(units) { units.associateBy { it.id } }
    var deleteTarget by remember { mutableStateOf<IcalFeedEntity?>(null) }
    var revealedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showAddSheet by rememberSaveable { mutableStateOf(false) }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Links you add here are downloaded by the app itself. Blocked dates appear in grey on the calendar and stop double bookings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (feeds.isEmpty()) {
                EmptyStateCard("No external booking sources yet.")
            }
            feeds.forEach { feed ->
                val revealed = feed.id in revealedIds
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(feed.label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text = if (revealed) feed.url else maskIcalUrl(feed.url),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Blocks: ${feed.unitId?.let { unitsById[it]?.name } ?: "Whole Villa"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = feed.lastFetchedAt?.let { "Last fetched: ${UiFormat.dateTime(it)}" } ?: "Not fetched yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!feed.lastError.isNullOrBlank()) {
                            val note = feed.lastError
                            if (note.startsWith("Warning:", ignoreCase = true)) {
                                Text(
                                    text = "Notice: ${note.substringAfter(':').trim()}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            } else {
                                Text(
                                    text = "Last error: $note",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .toggleable(
                                    value = feed.enabled,
                                    role = Role.Switch,
                                    onValueChange = { checked ->
                                        scope.launch {
                                            val result = viewModel.setFeedEnabled(feed.id, checked)
                                            if (result != null) snackbarHostState.showSnackbar(result.message)
                                        }
                                    }
                                )
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Fetch automatically",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = feed.enabled, onCheckedChange = null)
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CardActionButton(
                                text = "Fetch now",
                                onClick = {
                                    scope.launch { snackbarHostState.showSnackbar(viewModel.fetchFeed(feed.id).message) }
                                }
                            )
                            CardActionButton(
                                text = if (revealed) "Hide link" else "Show link",
                                onClick = {
                                    revealedIds = if (revealed) revealedIds - feed.id else revealedIds + feed.id
                                }
                            )
                            CardActionButton(
                                text = "Delete source",
                                onClick = { deleteTarget = feed }
                            )
                        }
                    }
                }
            }
            PrimaryButton(
                text = "Add booking source",
                onClick = { showAddSheet = true },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Calendar links can contain a private token. The link is hidden above; tap Show link when you need to check or copy it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showAddSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
            sheetState = sheetState
        ) {
            AddFeedSheetContent(
                viewModel = viewModel,
                units = units,
                onDismiss = { showAddSheet = false },
                onAdded = { feedId ->
                    showAddSheet = false
                    scope.launch { snackbarHostState.showSnackbar(viewModel.fetchFeed(feedId).message) }
                }
            )
        }
    }

    val target = deleteTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete source \"${target.label}\"?") },
            text = { Text("Its blocked dates will be removed from the calendar. Bookings you already made from it are not changed.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        viewModel.deleteFeed(target.id)
                        snackbarHostState.showSnackbar("Source \"${target.label}\" deleted.")
                    }
                }) {
                    Text("Delete source", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Keep source", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddFeedSheetContent(
    viewModel: MainViewModel,
    units: List<UnitEntity>,
    onDismiss: () -> Unit,
    onAdded: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    // rememberSaveable: rotation while the sheet is open keeps the half-typed form.
    var label by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var mappedUnitValue by rememberSaveable { mutableStateOf(WHOLE_VILLA_CHIP_VALUE) }
    val mappedUnitId: Long? = mappedUnitValue.takeIf { it >= 0L }
    var error by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Add a booking website link",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Paste one iCal link from a booking website. The app downloads it for you every 6 hours. Blocked dates then appear in grey on the calendar.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = label,
            onValueChange = { label = it; error = "" },
            label = { Text("Source name") },
            placeholder = { Text("For example, go-mmt or Airbnb") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it; error = "" },
            label = { Text("Calendar link (iCal URL)") },
            placeholder = { Text("https://\u2026") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        Text("Which room does this link block?", style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = mappedUnitValue == WHOLE_VILLA_CHIP_VALUE,
                onClick = { mappedUnitValue = WHOLE_VILLA_CHIP_VALUE },
                modifier = Modifier.heightIn(min = 52.dp),
                shape = RoundedCornerShape(14.dp),
                label = { Text("Whole Villa", style = MaterialTheme.typography.labelLarge) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
            units.forEach { unit ->
                FilterChip(
                    selected = mappedUnitValue == unit.id,
                    onClick = { mappedUnitValue = unit.id },
                    modifier = Modifier.heightIn(min = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text(unit.name, style = MaterialTheme.typography.labelLarge) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }
        if (error.isNotEmpty()) {
            Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        PrimaryButton(
            text = if (adding) "Adding\u2026" else "Add source",
            onClick = {
                val cleanLabel = label.trim()
                val cleanUrl = HttpIcalFetcher.normalizeUrl(url)
                when {
                    cleanLabel.isEmpty() -> error = "Please enter a name for this source, such as go-mmt."
                    !cleanUrl.startsWith("https://", ignoreCase = true) && !cleanUrl.startsWith("http://", ignoreCase = true) ->
                        error = "Please paste the full calendar link. It should start with https:// or http://."
                    adding -> Unit
                    else -> {
                        adding = true
                        scope.launch {
                            val id = viewModel.addFeed(cleanLabel, cleanUrl, mappedUnitId)
                            adding = false
                            if (id == null) {
                                error = "The source could not be added. Check the name and link."
                            } else {
                                error = ""
                                label = ""
                                url = ""
                                mappedUnitValue = WHOLE_VILLA_CHIP_VALUE
                                onAdded(id)
                            }
                        }
                    }
                }
            },
            enabled = !adding,
            modifier = Modifier.fillMaxWidth()
        )
        SecondaryButton(
            text = "Cancel",
            onClick = { if (!adding) onDismiss() },
            enabled = !adding,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = "Where to get the link: ask the booking website for its iCal or calendar export link and paste it above. Airbnb, Booking.com and most other sites work. " +
                "go-mmt gives one link per room: add each room's link as a separate source and choose that room in the list above. " +
                "A single link that covers the whole property should be mapped to Whole Villa. " +
                "If go-mmt / Goibibo / MakeMyTrip gives you no link to paste, subscribe to its link in Google Calendar and tick that calendar under \"Mirror another calendar\" below; updates are slower and every event blocks the Whole Villa. " +
                "Links usually show blocked dates only, often without guest names, and some websites update them with a delay. " +
                "Simple repeating events (daily, weekly, monthly or yearly) are expanded for the next 9 months.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private const val WHOLE_VILLA_CHIP_VALUE = -1L

@Composable
private fun DeviceCalendarsCard(
    viewModel: MainViewModel,
    settings: io.github.madebymaybe.homestaydiary.data.AppSettings,
    allCalendars: List<CalendarInfo>,
    calendarsLoaded: Boolean,
    hasPermission: Boolean,
    snackbarHostState: SnackbarHostState
) {
    val scope = rememberCoroutineScope()
    val otherCalendars = allCalendars.filter { it.id != settings.calendarId }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Ticked calendars (including their repeating events) are shown as grey Whole Villa blocks and cannot be edited here. Your connected Homestay Diary calendar is left out automatically.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when {
                !hasPermission -> Text(
                    text = "Allow calendar access with \"Connect calendar\" above to choose other calendars.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                !calendarsLoaded -> Text("Looking for calendars\u2026", style = MaterialTheme.typography.bodyMedium)
                otherCalendars.isEmpty() -> Text("No other calendars found on this phone.", style = MaterialTheme.typography.bodyMedium)
                else -> {
                    otherCalendars.forEach { calendar ->
                        val checked = calendar.id in settings.deviceSourceCalendarIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .toggleable(
                                    value = checked,
                                    role = Role.Checkbox,
                                    onValueChange = { wantChecked ->
                                        scope.launch {
                                            viewModel.setDeviceCalendarSelected(calendar.id, wantChecked)
                                            snackbarHostState.showSnackbar(
                                                if (wantChecked) "Mirroring \"${calendar.displayName}\" as blocked dates." else "Stopped mirroring \"${calendar.displayName}\"."
                                            )
                                        }
                                    }
                                )
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(calendar.displayName, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    "${calendar.accountName} (${if (calendar.isLocal) "phone only" else calendar.accountType})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupCard(
    viewModel: MainViewModel,
    backupState: BackupUiState
) {
    var showExportConfirm by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.readBackupForImport(uri)
    }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Backups include rooms, bookings, booking source links and the property name. Calendar connections and mirrored external dates are not included. Keep the backup file somewhere safe.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!backupState.message.isNullOrBlank()) {
                Surface(
                    color = if (backupState.messageIsError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = if (backupState.messageIsError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = backupState.message.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = { viewModel.dismissBackupMessage() }) {
                            Text("Dismiss", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
            }
            PrimaryButton(
                text = "Export backup (JSON)",
                onClick = { showExportConfirm = true },
                enabled = backupState.busyLabel == null,
                modifier = Modifier.fillMaxWidth()
            )
            SecondaryButton(
                text = "Import backup (JSON)",
                onClick = { importLauncher.launch(arrayOf("*/*")) },
                enabled = backupState.busyLabel == null,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showExportConfirm) {
        AlertDialog(
            onDismissRequest = { showExportConfirm = false },
            title = { Text("Export backup?") },
            text = {
                Text(
                    "The backup file contains guest names, phone numbers, amounts and your booking source links. Anyone who opens the file can read them.\n\n" +
                        "Keep it somewhere safe. You will choose where to save it next."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showExportConfirm = false
                    exportLauncher.launch("homestay-diary-backup-${LocalDate.now()}.json")
                }) {
                    Text("Choose file and export", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportConfirm = false }) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    val incoming = backupState.pendingImport
    if (incoming != null) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelPendingImport() },
            title = { Text("Replace all current data?") },
            text = {
                Text(
                    "This backup has ${incoming.units.size} rooms, ${incoming.bookings.size} bookings and ${incoming.feeds.size} booking sources (source links are included).\n\n" +
                        "Importing will delete all rooms, bookings and booking sources on this phone and replace them with the backup. " +
                        "Old calendar events that are not in the backup are removed on the next sync. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmImport() }) {
                    Text("Replace all data", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelPendingImport() }) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@Composable
private fun AboutCard() {
    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Homestay Diary", style = MaterialTheme.typography.titleLarge)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
            Text(
                "A simple, easy-to-use booking diary for small homestays and villas. Works fully without internet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text("Licensed under GPL-3.0.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(
                "Privacy: All your data stays on this phone and in your own calendar and booking sources. The app has no servers, no accounts, no analytics and no Android cloud auto-backup. The only time it uses the internet is to fetch calendar links that you add yourself.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
