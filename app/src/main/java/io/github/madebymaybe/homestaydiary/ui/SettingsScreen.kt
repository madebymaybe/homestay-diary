package io.github.madebymaybe.homestaydiary.ui

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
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
import io.github.madebymaybe.homestaydiary.data.AppSettings
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.CalendarLinkClassifier
import io.github.madebymaybe.homestaydiary.domain.CalendarLinkKind
import io.github.madebymaybe.homestaydiary.domain.CalendarLinkSuggestion
import io.github.madebymaybe.homestaydiary.domain.RoomPalette
import io.github.madebymaybe.homestaydiary.domain.TestHoldResult
import io.github.madebymaybe.homestaydiary.sync.AddFeedPrefill
import io.github.madebymaybe.homestaydiary.sync.CalendarInfo
import io.github.madebymaybe.homestaydiary.sync.CalendarSlot
import io.github.madebymaybe.homestaydiary.sync.CalendarSlotKind
import io.github.madebymaybe.homestaydiary.sync.CalendarSlotLogic
import io.github.madebymaybe.homestaydiary.sync.GoMmtWizard
import io.github.madebymaybe.homestaydiary.sync.GoMmtWizardState
import io.github.madebymaybe.homestaydiary.sync.HttpIcalFetcher
import io.github.madebymaybe.homestaydiary.sync.MirroredCalendar
import io.github.madebymaybe.homestaydiary.sync.RoomProtection
import io.github.madebymaybe.homestaydiary.sync.RoomProtectionStatus
import io.github.madebymaybe.homestaydiary.update.UpdateCheckResult
import io.github.madebymaybe.homestaydiary.update.UpdateChecker
import io.github.madebymaybe.homestaydiary.update.UpdateDownloadResult
import io.github.madebymaybe.homestaydiary.update.UpdateInstallResult
import io.github.madebymaybe.homestaydiary.update.UpdateUrlPolicy
import io.github.madebymaybe.homestaydiary.ui.components.AppCard
import io.github.madebymaybe.homestaydiary.ui.components.CardActionButton
import io.github.madebymaybe.homestaydiary.ui.components.EmptyStateCard
import io.github.madebymaybe.homestaydiary.ui.components.Pill
import io.github.madebymaybe.homestaydiary.ui.components.PrimaryButton
import io.github.madebymaybe.homestaydiary.ui.components.RoomPill
import io.github.madebymaybe.homestaydiary.ui.components.ScreenHeader
import io.github.madebymaybe.homestaydiary.ui.components.SecondaryButton
import io.github.madebymaybe.homestaydiary.ui.components.SectionTitle
import io.github.madebymaybe.homestaydiary.ui.theme.HeaderOnTeal
import io.github.madebymaybe.homestaydiary.ui.theme.HeaderTeal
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
    var connectSlotTarget by remember { mutableStateOf<CalendarSlot?>(null) }
    var localFallbackSlot by remember { mutableStateOf<CalendarSlot?>(null) }
    var pendingSlotCalendar by remember { mutableStateOf<Pair<CalendarSlot, CalendarInfo>?>(null) }
    // State of the shared "Add a booking website link" sheet, lifted here so the go-mmt wizard can
    // open it with a suggested name and the room chip preselected.
    var showAddFeedSheet by rememberSaveable { mutableStateOf(false) }
    var addFeedPrefillLabel by rememberSaveable { mutableStateOf("") }
    var addFeedPrefillUnitValue by rememberSaveable { mutableStateOf(WHOLE_VILLA_CHIP_VALUE) }
    var wizardUnitId by rememberSaveable { mutableStateOf(-1L) }
    var testHoldResult by remember { mutableStateOf<TestHoldResult?>(null) }
    val mirroredCalendars: List<MirroredCalendar> = remember(
        settings.deviceSourceCalendarIds,
        settings.deviceCalendarMappings,
        allCalendars,
        blocks
    ) {
        // Fallback names from stored mirrored blocks (sourceKey "calendar:<id>") when the calendar
        // list is unavailable (permission off / not loaded yet).
        val blockNames = blocks
            .filter { it.feedId == null && it.sourceKey?.startsWith("calendar:") == true }
            .associate { it.sourceKey.orEmpty() to it.sourceLabel.trim() }
        settings.deviceSourceCalendarIds.map { id ->
            val info = allCalendars.firstOrNull { it.id == id }
            val fallbackName = blockNames["calendar:$id"]?.takeIf { it.isNotEmpty() }
                ?: "Google Calendar"
            MirroredCalendar(
                id = id,
                displayName = info?.displayName?.takeIf { it.isNotBlank() } ?: fallbackName,
                unitId = settings.deviceCalendarMappings[id]
            )
        }
    }
    val openAddFeedSheet: (AddFeedPrefill) -> Unit = { prefill ->
        addFeedPrefillLabel = prefill.label
        addFeedPrefillUnitValue = prefill.unitId ?: WHOLE_VILLA_CHIP_VALUE
        showAddFeedSheet = true
    }
    val closeAddFeedSheet: () -> Unit = {
        showAddFeedSheet = false
        addFeedPrefillLabel = ""
        addFeedPrefillUnitValue = WHOLE_VILLA_CHIP_VALUE
    }

    val slotDisplayName: (CalendarSlot) -> String = { slot ->
        if (slot.kind == CalendarSlotKind.ROOM) {
            units.firstOrNull { it.id == slot.unitId }?.name ?: "Room ${slot.unitId ?: ""}".trim()
        } else {
            "Shared"
        }
    }
    val suggestedNameFor: (CalendarSlot) -> String = { slot ->
        val unitName = if (slot.kind == CalendarSlotKind.ROOM) units.firstOrNull { it.id == slot.unitId }?.name else null
        CalendarSlotLogic.suggestedCalendarName(slot, unitName)
    }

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
        if (pendingOpenConnect && hasCalendarPermission && connectSlotTarget != null) {
            pendingOpenConnect = false
            showConnectDialog = true
        }
    }

    val requestSlotConnect: (CalendarSlot) -> Unit = { slot ->
        connectSlotTarget = slot
        if (hasCalendarPermission) {
            pendingOpenConnect = true
            calendarReloadKey++
        } else {
            showPermissionDialog = true
        }
    }

    val connectSelectedCalendar: (CalendarSlot, CalendarInfo) -> Unit = { slot, calendar ->
        showConnectDialog = false
        pendingSlotCalendar = null
        scope.launch {
            val connectedSlot = slot.copy(
                calendarId = calendar.id,
                accountName = calendar.accountName,
                accountType = calendar.accountType,
                displayName = calendar.displayName,
                ownerAccount = calendar.ownerAccount,
                // Pre-set the remembered privacy mode so the dialog and saved slot agree.
                shareOnlyDates = settings.calendarPrivacyDefaults[calendar.id] ?: slot.shareOnlyDates
            )
            val outcome = viewModel.connectSlot(connectedSlot)
            snackbarHostState.showSnackbar(outcome.message)
        }
    }

    val createAndConnect: (CalendarSlot, String, String) -> Unit = { slot, accountName, accountType ->
        scope.launch {
            val created = viewModel.createCalendar(accountName, accountType, suggestedNameFor(slot))
            if (created != null) {
                showConnectDialog = false
                localFallbackSlot = null
                val connectedSlot = slot.copy(
                    calendarId = created.id,
                    accountName = created.accountName,
                    accountType = created.accountType,
                    displayName = created.displayName,
                    ownerAccount = created.ownerAccount
                )
                val outcome = viewModel.connectSlot(connectedSlot)
                snackbarHostState.showSnackbar(
                    if (outcome.connected) "Calendar connected. ${outcome.message}" else outcome.message
                )
            } else if (accountType.equals(CalendarContract.ACCOUNT_TYPE_LOCAL, ignoreCase = true)) {
                snackbarHostState.showSnackbar("Could not create a phone-only calendar on this device.")
            } else {
                showConnectDialog = false
                localFallbackSlot = slot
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
                        settings = settings,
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
                        title = "Your bookings \u2194 your calendars",
                        subtitle = "Each room can have its own calendar: your bookings for that room are copied there, and edits you make in that calendar come back. " +
                            "Use Set up go-mmt on a room for step-by-step help, or paste that room's calendar address into go-mmt's 3. Import Calendar step. A shared calendar with every booking is optional."
                    )
                    CalendarSyncCard(
                        viewModel = viewModel,
                        settings = settings,
                        units = units,
                        feeds = feeds,
                        mirroredCalendars = mirroredCalendars,
                        snackbarHostState = snackbarHostState,
                        onRequestSlotConnect = requestSlotConnect,
                        onRequestAddFeed = { unit ->
                            openAddFeedSheet(GoMmtWizard.addFeedPrefillForRoom(unit.name, unit.id))
                        },
                        onSetupGoMmt = { unit -> wizardUnitId = unit.id },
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
                        subtitle = "The app downloads these links itself every 6 hours. Google Calendar is not involved. " +
                            "go-mmt gives one link per room: add each link separately and map it to that room."
                    )
                    SourcesCard(
                        viewModel = viewModel,
                        feeds = feeds,
                        units = units,
                        snackbarHostState = snackbarHostState,
                        onOpenAddSheet = {
                            openAddFeedSheet(GoMmtWizard.addFeedPrefillForWholeVilla())
                        }
                    )
                }
            }
            item(key = "device-calendars") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSectionHeader(
                        title = "Mirror another calendar (read-only)",
                        subtitle = "Use this when a booking website gives you no link to paste, or when you followed go-mmt's \"paste into Google Calendar\" step: " +
                            "tick that calendar here and choose which room it blocks under Blocks. Updates arrive at Google's slower pace (often hours)."
                    )
                    DeviceCalendarsCard(
                        viewModel = viewModel,
                        settings = settings,
                        units = units,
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
                    AboutCard(
                        viewModel = viewModel,
                        settings = settings,
                        snackbarHostState = snackbarHostState
                    )
                }
            }
        }
    }

    // ---------------- "Add a booking website link" sheet (root level, independent of LazyColumn items) ----------------
    if (showAddFeedSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = closeAddFeedSheet,
            sheetState = sheetState
        ) {
            AddFeedSheetContent(
                viewModel = viewModel,
                units = units,
                initialLabel = addFeedPrefillLabel,
                initialMappedUnitValue = addFeedPrefillUnitValue,
                onDismiss = closeAddFeedSheet,
                onAdded = { feedId ->
                    closeAddFeedSheet()
                    scope.launch { snackbarHostState.showSnackbar(viewModel.fetchFeed(feedId).message) }
                }
            )
        }
    }

    // ---------------- "Set up go-mmt" bottom sheet (root level, per room) ----------------
    val wizardUnit = units.firstOrNull { it.id == wizardUnitId }
    if (wizardUnit != null) {
        val template = CalendarSlot.room(wizardUnit.id)
        val slot = settings.slot(template.slotKey) ?: template
        val wizardState = GoMmtWizard.stateFor(
            unitId = wizardUnit.id,
            slots = settings.calendarSlots,
            feeds = feeds,
            progress = settings.wizardProgress,
            mirroredCalendars = mirroredCalendars
        )
        val wizardSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { wizardUnitId = -1L },
            sheetState = wizardSheetState
        ) {
            GoMmtSetupWizardContent(
                unit = wizardUnit,
                slot = slot,
                state = wizardState,
                onClose = { wizardUnitId = -1L },
                onToggleStep = { step, done -> viewModel.setWizardStep(wizardUnit.id, step, done) },
                onConnectCalendar = {
                    wizardUnitId = -1L
                    requestSlotConnect(template)
                },
                onAddBookingLink = {
                    wizardUnitId = -1L
                    openAddFeedSheet(GoMmtWizard.addFeedPrefillForRoom(wizardUnit.name, wizardUnit.id))
                },
                onSendTestHold = {
                    wizardUnitId = -1L
                    scope.launch {
                        val result = viewModel.sendTestHold(wizardUnit.id)
                        if (result.ok) testHoldResult = result else snackbarHostState.showSnackbar(result.message)
                    }
                }
            )
        }
    }

    val hold = testHoldResult
    if (hold != null) {
        val dateText = hold.startEpochDay?.let { " on ${UiFormat.dayMonth(it)}" } ?: ""
        val what = if (hold.existing) "Test hold already set" else "Test hold created"
        val oldHold = hold.startEpochDay != null && hold.startEpochDay < LocalDate.now().toEpochDay()
        val guidance = if (oldHold) {
            "This hold's date is in the past. Check go-mmt directly, or remove it when you're done."
        } else {
            "Check go-mmt in a few hours. Those dates for this room should show blocked. " +
                "Tap 'Remove test hold' when you're done."
        }
        AlertDialog(
            onDismissRequest = { testHoldResult = null },
            title = { Text(if (hold.existing) "Test hold already set" else "Test hold sent") },
            text = { Text("$what for ${hold.unitName}$dateText. $guidance") },
            confirmButton = {
                TextButton(onClick = { testHoldResult = null }) {
                    Text("Done", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val unitId = hold.unitId
                    testHoldResult = null
                    scope.launch {
                        val message = viewModel.removeTestHold(unitId)
                        snackbarHostState.showSnackbar(message)
                    }
                }) {
                    Text(
                        "Remove test hold",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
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

    // ---------------- Connect calendar dialog (per slot) ----------------
    val slotTarget = connectSlotTarget
    if (showConnectDialog && slotTarget != null) {
        val writable = CalendarSlotLogic.availableCalendarsForSlot(
            writable = allCalendars.filter { it.accessLevel >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR },
            slots = settings.calendarSlots,
            targetSlotKey = slotTarget.slotKey
        ).sortedWith(compareBy({ it.accountName.lowercase() }, { it.displayName.lowercase() }))
        val groups = writable.groupBy { it.accountName to it.accountType }
        val targetName = slotDisplayName(slotTarget)
        val suggestedName = suggestedNameFor(slotTarget)
        AlertDialog(
            onDismissRequest = { showConnectDialog = false },
            title = { Text("Connect calendar for $targetName") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Pick a calendar used only for Homestay Diary. Every event already in the calendar you pick is imported as a booking for this slot the first time you sync. You can disconnect at any time.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Never pick the calendar that holds a booking website's subscription. Its events would be imported as your bookings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        "Go-mmt gives one link per room: add each link separately under Booking website links (iCal) and choose its room. " +
                            "A single link that covers the whole property should be mapped to Whole Villa. " +
                        "Calendars already connected to another room or to the shared slot are not shown here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!calendarsLoaded) {
                        Text("Looking for calendars\u2026", style = MaterialTheme.typography.bodyLarge)
                    } else if (groups.isEmpty()) {
                        Text(
                            "No calendar with write access was found on this phone. You can create a phone-only calendar named \"$suggestedName\". It works on this phone but is not synced to Google.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        PrimaryButton(
                            text = "Create a phone-only calendar",
                            onClick = { createAndConnect(slotTarget, "Homestay Diary", CalendarContract.ACCOUNT_TYPE_LOCAL) },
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
                                    text = "Create \"$suggestedName\" calendar",
                                    onClick = { createAndConnect(slotTarget, account.first, accountType) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else if (accountType.contains("google", ignoreCase = true)) {
                                Text(
                                    text = "To keep bookings on Google Calendar, first create a separate calendar named \"$suggestedName\" in the Google Calendar app or on the web, then pick it here.",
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
                                val privacyNote = if (settings.calendarPrivacyDefaults[calendar.id] == true) {
                                    ", Share only dates stays on"
                                } else {
                                    ""
                                }
                                SecondaryButton(
                                    text = "Use ${calendar.displayName} ($countText$privacyNote)",
                                    onClick = {
                                        if (calendar.eventCount > 0) {
                                            showConnectDialog = false
                                            pendingSlotCalendar = slotTarget to calendar
                                        } else {
                                            connectSelectedCalendar(slotTarget, calendar)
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
    val nonEmptyChoice = pendingSlotCalendar
    if (nonEmptyChoice != null) {
        val (choiceSlot, nonEmptyCalendar) = nonEmptyChoice
        val rememberedPrivacyNote = if (settings.calendarPrivacyDefaults[nonEmptyCalendar.id] == true) {
            "\n\nShare only dates was on for this calendar before, so it stays on."
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { pendingSlotCalendar = null },
            title = { Text("Use a calendar that is not empty?") },
            text = {
                Text(
                    "\"${nonEmptyCalendar.displayName}\" already has ${nonEmptyCalendar.eventCount} " +
                        "${if (nonEmptyCalendar.eventCount == 1) "event" else "events"}.\n\n" +
                        "Every event already in this calendar will be imported as a booking for ${slotDisplayName(choiceSlot)}. " +
                        "Never pick a calendar that holds a booking website's subscription. Use a calendar that is only for your homestay." +
                        rememberedPrivacyNote + "\n\n" +
                        "Continue with this calendar?"
                )
            },
            confirmButton = {
                TextButton(onClick = { connectSelectedCalendar(choiceSlot, nonEmptyCalendar) }) {
                    Text("Use this calendar", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingSlotCalendar = null
                    showConnectDialog = true
                }) {
                    Text("Go back", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    // ---------------- Local calendar fallback (only offered if creating in an account fails) ----------------
    val fallbackSlot = localFallbackSlot
    if (fallbackSlot != null) {
        AlertDialog(
            onDismissRequest = { localFallbackSlot = null },
            title = { Text("Could not create calendar in that account") },
            text = {
                Text(
                    "The phone did not allow creating a calendar for ${slotDisplayName(fallbackSlot)} in that account. " +
                        "You can create a phone-only (local) calendar instead. It works on this phone but is not synced to Google."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    localFallbackSlot = null
                    createAndConnect(fallbackSlot, "Homestay Diary", CalendarContract.ACCOUNT_TYPE_LOCAL)
                }) { Text("Create local calendar", style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = {
                TextButton(onClick = { localFallbackSlot = null }) {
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
    settings: AppSettings,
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
                                    val mirroredMapping = settings.deviceSourceCalendarIds.any { id ->
                                        settings.deviceCalendarMappings[id] == unit.id
                                    }
                                    if (units.size <= 1) {
                                        blockedMessage = "${unit.name} cannot be deleted because at least one room is needed."
                                    } else if (bookingCount > 0) {
                                        blockedMessage = "${unit.name} cannot be deleted because $bookingCount ${if (bookingCount == 1) "booking uses" else "bookings use"} it. Move or delete those bookings first."
                                    } else if (mirroredMapping) {
                                        blockedMessage = "A mirrored calendar is set to block this room. Change it under Mirror another calendar first."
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
    settings: AppSettings,
    units: List<UnitEntity>,
    feeds: List<IcalFeedEntity>,
    mirroredCalendars: List<MirroredCalendar>,
    snackbarHostState: SnackbarHostState,
    onRequestSlotConnect: (CalendarSlot) -> Unit,
    onRequestAddFeed: (UnitEntity) -> Unit,
    onSetupGoMmt: (UnitEntity) -> Unit,
    hasPermission: Boolean,
    permissionPermanentlyDenied: Boolean,
    onOpenAppSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var disconnectTarget by remember { mutableStateOf<CalendarSlot?>(null) }
    var showAcceptDeletionsConfirm by remember { mutableStateOf(false) }
    var showGoMmtHelp by remember { mutableStateOf(false) }
    var connectionProblems by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var connectionCheckKey by remember { mutableStateOf(0) }
    val outOfSync by viewModel.calendarOutOfSync.collectAsStateWithLifecycle()

    val activeUnits = remember(units) {
        units.filter { it.isActive }.sortedWith(compareBy({ it.sortOrder }, { it.id })).ifEmpty { units }
    }
    val unitsById = remember(units) { units.associateBy { it.id } }
    val anyConnected = settings.calendarSlots.any { it.isConnected }

    // Re-validate every connected slot whenever the slots, permission or sync state change.
    LaunchedEffect(settings.calendarSlots, hasPermission, connectionCheckKey) {
        connectionProblems = if (hasPermission && settings.calendarSlots.any { it.isConnected }) {
            viewModel.checkSlotConnections()
        } else {
            emptyMap()
        }
    }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (anyConnected) {
                Text(
                    text = if (settings.lastSyncAt > 0) "Last synced: ${UiFormat.dateTime(settings.lastSyncAt)}" else "Last synced: not yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!hasPermission && (anyConnected || permissionPermanentlyDenied)) {
                Text(
                    text = if (anyConnected) "Calendar access is off. Turn it on in settings to keep syncing." else "Calendar access is off. Turn it on in settings to use calendar sync.",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error
                )
                SecondaryButton(
                    text = "Open app settings",
                    onClick = onOpenAppSettings,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            PrimaryButton(
                text = "Sync now",
                onClick = {
                    scope.launch {
                        val outcome = viewModel.syncEverything()
                        snackbarHostState.showSnackbar(outcome.message)
                        connectionCheckKey++
                    }
                },
                // Enabled even with zero connected calendars: Sync now also fetches booking website
                // links and mirrors device calendars.
                enabled = true,
                modifier = Modifier.fillMaxWidth()
            )

            val warning = outOfSync
            if (warning != null && hasPermission) {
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

            // One row per active room, then the optional shared calendar for every booking.
            activeUnits.forEach { unit ->
                val template = CalendarSlot.room(unit.id)
                val slot = settings.slot(template.slotKey) ?: template
                val protection = RoomProtection.statusForRoom(
                    unitId = unit.id,
                    slots = settings.calendarSlots,
                    feeds = feeds,
                    mirroredCalendars = mirroredCalendars
                )
                SlotRow(
                    slot = slot,
                    unit = unit,
                    problem = connectionProblems[slot.slotKey]?.takeIf { hasPermission && slot.isConnected },
                    onConnect = { onRequestSlotConnect(slot) },
                    onDisconnect = { disconnectTarget = slot },
                    onPrivacyChange = { enabled ->
                        scope.launch {
                            val outcome = viewModel.setSlotPrivacy(slot.slotKey, enabled)
                            snackbarHostState.showSnackbar(
                                outcome?.message ?: "This calendar is no longer connected."
                            )
                            connectionCheckKey++
                        }
                    },
                    protection = protection,
                    onSetupGoMmt = { onSetupGoMmt(unit) }
                )
            }
            val sharedTemplate = CalendarSlot.shared()
            val sharedSlot = settings.slot(CalendarSlot.SHARED_SLOT_KEY) ?: sharedTemplate
            SlotRow(
                slot = sharedSlot,
                unit = null,
                problem = connectionProblems[sharedSlot.slotKey]?.takeIf { hasPermission && sharedSlot.isConnected },
                onConnect = { onRequestSlotConnect(sharedSlot) },
                onDisconnect = { disconnectTarget = sharedSlot },
                onPrivacyChange = { enabled ->
                    scope.launch {
                        val outcome = viewModel.setSlotPrivacy(sharedSlot.slotKey, enabled)
                        snackbarHostState.showSnackbar(
                            outcome?.message ?: "This calendar is no longer connected."
                        )
                        connectionCheckKey++
                    }
                }
            )

            SecondaryButton(
                text = "How go-mmt sync works (overview)",
                onClick = { showGoMmtHelp = true },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Sync now copies pending bookings into every connected calendar. Changes you make in a room's calendar come back and are copied to the other calendars for that booking. A room booking only goes to that room's calendar and the shared calendar; a whole-villa booking goes to every connected calendar.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "How it works: Homestay Diary uses the phone's own calendar storage (CalendarContract). The phone or Google account syncs each calendar to Google Calendar or CalDAV. The app never talks to Google directly.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (settings.deviceSourceCalendarIds.isNotEmpty()) {
                val mirrored = settings.deviceSourceCalendarIds.size
                Text(
                    text = "Mirrored read-only calendar${if (mirrored == 1) "" else "s"}: $mirrored. They only block dates and never receive your bookings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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
                    "One or more connected calendars no longer have the events for $count $bookingWord. " +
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

    val dTarget = disconnectTarget
    if (dTarget != null) {
        val label = if (dTarget.kind == CalendarSlotKind.ROOM) {
            "${unitsById[dTarget.unitId]?.name ?: "Room"} calendar"
        } else {
            "Shared calendar"
        }
        AlertDialog(
            onDismissRequest = { disconnectTarget = null },
            title = { Text("Disconnect $label?") },
            text = {
                Text(
                    "Bookings stay in the app, but they will no longer sync with this calendar. Events already in the calendar are left there. " +
                        "Reconnecting the same calendar adopts them instead of duplicating. " +
                        "If you disconnect a room calendar, bookings you delete while it is disconnected are cleaned up if you reconnect that calendar within 30 days."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    disconnectTarget = null
                    scope.launch {
                        viewModel.removeSlot(dTarget.slotKey)
                        connectionCheckKey++
                        snackbarHostState.showSnackbar("$label disconnected.")
                    }
                }) {
                    Text("Disconnect", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { disconnectTarget = null }) {
                    Text("Keep connected", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    if (showGoMmtHelp) {
        GoMmtTwoWayHelpDialog(onDismiss = { showGoMmtHelp = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotRow(
    slot: CalendarSlot,
    unit: UnitEntity?,
    problem: String?,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onPrivacyChange: ((Boolean) -> Unit)? = null,
    protection: RoomProtectionStatus? = null,
    onSetupGoMmt: (() -> Unit)? = null
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (unit != null) {
                RoomPill(unit)
            } else {
                Pill(text = "Shared", background = HeaderTeal, contentColor = HeaderOnTeal)
                Text(
                    text = "Shared calendar (all bookings, optional)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (slot.isConnected) {
                Text(
                    text = "Connected: ${slot.displayName.ifBlank { "Calendar" }}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = accountLabel(slot.accountName, slot.accountType),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (problem != null) {
                    val reconnectText = if (unit != null) {
                        "Calendar for ${unit.name} needs reconnecting"
                    } else {
                        "Shared calendar needs reconnecting"
                    }
                    Text(
                        text = "$reconnectText: $problem",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (onPrivacyChange != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .toggleable(
                                value = slot.shareOnlyDates,
                                role = Role.Switch,
                                onValueChange = onPrivacyChange
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Share only dates (hide guest details)",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Use this if the calendar is public (as go-mmt asks): events show only 'Booked' and the dates, no guest name, phone or amounts. Turn it on before making the calendar public.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(checked = slot.shareOnlyDates, onCheckedChange = null)
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CardActionButton(text = "Change calendar", onClick = onConnect)
                    CardActionButton(text = "Disconnect", onClick = onDisconnect)
                }
            } else {
                Text(
                    text = "Not connected",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PrimaryButton(
                    text = "Connect calendar",
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (protection != null) {
                Text(
                    text = protection.summaryLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                protection.guidance?.let { guidance ->
                    Text(
                        text = guidance,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onSetupGoMmt != null) {
                    SecondaryButton(
                        text = "Set up go-mmt",
                        onClick = onSetupGoMmt,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun GoMmtSetupWizardContent(
    unit: UnitEntity,
    slot: CalendarSlot,
    state: GoMmtWizardState,
    onClose: () -> Unit,
    onToggleStep: (String, Boolean) -> Unit,
    onConnectCalendar: () -> Unit,
    onAddBookingLink: () -> Unit,
    onSendTestHold: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Set up go-mmt for ${unit.name}",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "In go-mmt: open this room \u2192 choose Google Calendar \u2192 steps 2 and 3. Follow the four steps below in order.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Step 1: connect the room's Google calendar (prerequisite for go-mmt step 3).
        Text(
            text = "1. Connect this room's Google calendar in the app",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "On a computer or laptop, open Google Calendar on the web and create the room's calendar (for example 'HD - ${unit.name}'). " +
                "Open Settings and sharing, then copy its Secret address in iCal format.",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "The Secret address ends in /basic.ics. That is exactly what go-mmt's Import Calendar accepts; you do not need to make the calendar public. " +
                "If you do make it public, first turn on Share only dates for this room (or use See only free/busy).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SecondaryButton(
            text = "Open Google Calendar",
            onClick = { openWebPage(context, GoMmtWizard.GOOGLE_CALENDAR_SETTINGS_URL) },
            modifier = Modifier.fillMaxWidth()
        )
        WizardCheckRow(
            text = "I created the calendar and copied its Secret address",
            checked = state.calendarCopied,
            onCheckedChange = { onToggleStep(GoMmtWizard.STEP_CALENDAR_COPIED, it) }
        )
        if (state.calendarConnected) {
            Text(
                "\u2713 Connected: ${slot.displayName.ifBlank { "Calendar" }}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!slot.shareOnlyDates) {
                Text(
                    "Tip: if you make this calendar public, turn on Share only dates for this room so guest names, phone numbers and amounts stay hidden.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            SecondaryButton(
                text = "Connect calendar for ${unit.name}",
                onClick = onConnectCalendar,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Step 2: go-mmt 2. Export Calendar, either route.
        Text(
            text = "2. go-mmt \u2192 2. Export Calendar: bring go-mmt's calendar into the app",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (state.inboundFeedCount == 0) {
            SecondaryButton(
                text = "Add go-mmt link for ${unit.name}",
                onClick = onAddBookingLink,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            text = "Recommended: use the go-mmt export link here as a Booking website link. " +
                "Or follow go-mmt's \"paste into Google Calendar \u2192 From URL\" steps, then come back here, open Mirror another calendar (below), tick that Google calendar and set its Blocks to ${unit.name}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.inbound) {
            Text(
                "\u2713 Receiving now: ${state.inboundLabels.joinToString(", ")}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (state.bothRoutes) {
                Text(
                    "Both routes are active for this room. That is harmless; untick one (for example the mirrored calendar) if you want to keep it simple.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Step 3: go-mmt 3. Import Calendar.
        Text(
            text = "3. go-mmt \u2192 3. Import Calendar: paste this room's calendar address",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "In go-mmt: open this room \u2192 3. Import Calendar \u2192 Paste Calendar Link \u2192 paste the room calendar's Secret iCal address (ends in /basic.ics) \u2192 Save.",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "The app cannot copy the Secret address (Android does not expose it). Copy it from Google Calendar in step 1.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!state.calendarConnected) {
            Text(
                text = "Connect this room's calendar in step 1 first. Then paste its Secret address in go-mmt and tick the box below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        WizardCheckRow(
            text = "I pasted it in go-mmt",
            checked = state.pastedInGoMmt,
            enabled = state.calendarConnected,
            onCheckedChange = { onToggleStep(GoMmtWizard.STEP_PASTED_IN_GOMMT, it) }
        )
        if (state.pastedInGoMmt && !state.calendarConnected) {
            Text(
                text = "Kept from before. Connect the room calendar again to re-enable.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Step 4: optional test.
        if (state.calendarConnected) {
            Text(
                text = "4. Optional: send a test hold",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Check go-mmt in a few hours. Those dates should show blocked for this room.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SecondaryButton(
                text = "Send a test hold for ${unit.name}",
                onClick = onSendTestHold,
                modifier = Modifier.fillMaxWidth()
            )
        }

        SecondaryButton(
            text = "Close",
            onClick = onClose,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun WizardCheckRow(
    text: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, enabled = enabled, onCheckedChange = null)
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun openWebPage(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
        // No browser available; the address is still shown in the dialog text.
    }
}

@Composable
private fun GoMmtTwoWayHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How go-mmt sync works") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "The easiest way: on each room's row under Your bookings \u2194 your calendars, tap Set up go-mmt for the same steps as a checklist with live status.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "In go-mmt, open the room and choose Google Calendar. go-mmt then has two steps: 2. Export Calendar (go-mmt's link for you) and 3. Import Calendar (it wants your room calendar's link).",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Step 1: In Google Calendar on the web, create one calendar per room (for example \"HD - Room 1\"), open Settings and sharing and copy its Secret address in iCal format. It ends in /basic.ics and passes go-mmt's .ics/.ical check; you do not need to make the calendar public. If you do make it public, turn on \"Share only dates (hide guest details)\" for that room first (or use \"See only free/busy\"). Then connect that calendar under Your bookings \u2194 your calendars.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Step 2 (go-mmt \u2192 2. Export Calendar): either add the go-mmt export link under Booking website links (iCal) mapped to that room (recommended), or follow go-mmt's \"paste into Google Calendar \u2192 From URL\" steps, then tick that calendar under Mirror another calendar and set its Blocks to that room.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Step 3 (go-mmt \u2192 3. Import Calendar): in go-mmt open the room \u2192 3. Import Calendar \u2192 Paste Calendar Link \u2192 paste the room calendar's Secret address (ends in /basic.ics) \u2192 Save.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "Allow a few hours for go-mmt to re-fetch. For same-day direct bookings, still message go-mmt manually. Holds block go-mmt too. Use \"Send a test hold\" in Set up go-mmt to check.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", style = MaterialTheme.typography.labelLarge)
            }
        }
    )
}


@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SourcesCard(
    viewModel: MainViewModel,
    feeds: List<IcalFeedEntity>,
    units: List<UnitEntity>,
    snackbarHostState: SnackbarHostState,
    onOpenAddSheet: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val unitsById = remember(units) { units.associateBy { it.id } }
    var deleteTarget by remember { mutableStateOf<IcalFeedEntity?>(null) }
    var revealedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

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
                onClick = onOpenAddSheet,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "Calendar links can contain a private token. The link is hidden above; tap Show link when you need to check or copy it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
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
    initialLabel: String,
    initialMappedUnitValue: Long,
    onDismiss: () -> Unit,
    onAdded: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // rememberSaveable: rotation while the sheet is open keeps the half-typed form.
    var label by rememberSaveable(initialLabel) { mutableStateOf(initialLabel) }
    var url by rememberSaveable { mutableStateOf("") }
    var mappedUnitValue by rememberSaveable(initialMappedUnitValue) { mutableStateOf(initialMappedUnitValue) }
    val mappedUnitId: Long? = mappedUnitValue.takeIf { it >= 0L }
    var error by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var suggestion by remember { mutableStateOf<CalendarLinkSuggestion?>(null) }

    LaunchedEffect(Unit) {
        // Auto-read once on open only when the sheet opened with empty fields (the wizard prefill
        // may already fill the source name). The explicit "Paste from clipboard" button always works.
        if (url.isNotBlank() || label.isNotBlank()) return@LaunchedEffect
        val classified = CalendarLinkClassifier.classify(readClipboardText(context))
        if (classified.isUrl) suggestion = classified
    }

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
        val activeSuggestion = suggestion
        if (activeSuggestion != null) {
            ClipboardSuggestionCard(
                suggestion = activeSuggestion,
                onUse = {
                    url = activeSuggestion.url.orEmpty()
                    if (label.isBlank() && activeSuggestion.suggestedLabel != null) {
                        label = activeSuggestion.suggestedLabel
                    }
                    suggestion = null
                    error = ""
                },
                onDismiss = { suggestion = null }
            )
        }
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
        TextButton(
            onClick = {
                val classified = CalendarLinkClassifier.classify(readClipboardText(context))
                when {
                    !classified.isUrl -> error = "No link found on the clipboard."
                    classified.kind == CalendarLinkKind.GOOGLE_ICAL -> {
                        suggestion = classified
                        error = ""
                    }
                    else -> {
                        url = classified.url.orEmpty()
                        if (label.isBlank() && classified.suggestedLabel != null) {
                            label = classified.suggestedLabel
                        }
                        suggestion = null
                        error = ""
                    }
                }
            },
            modifier = Modifier
                .align(Alignment.End)
                .heightIn(min = 48.dp)
        ) {
            Text("Paste from clipboard", style = MaterialTheme.typography.labelLarge)
        }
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

private fun readClipboardText(context: Context): String? {
    return try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        clip.getItemAt(0).coerceToText(context)?.toString()
    } catch (_: Exception) {
        null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClipboardSuggestionCard(
    suggestion: CalendarLinkSuggestion,
    onUse: () -> Unit,
    onDismiss: () -> Unit
) {
    val isGoogle = suggestion.kind == CalendarLinkKind.GOOGLE_ICAL
    val container = if (isGoogle) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (isGoogle) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Pasted from clipboard", style = MaterialTheme.typography.titleSmall)
            when (suggestion.kind) {
                CalendarLinkKind.BOOKING_ICAL -> Text(
                    "Looks like a booking website's calendar link (${suggestion.host}).",
                    style = MaterialTheme.typography.bodyMedium
                )
                CalendarLinkKind.GOOGLE_ICAL -> Text(
                    "This is a Google Calendar address (calendar.google.com). It belongs in go-mmt's 'Import Calendar' step, not here. The app downloads booking-website links; pasting it here would show your own events as blocked guest bookings.",
                    style = MaterialTheme.typography.bodyMedium
                )
                CalendarLinkKind.OTHER_URL -> Text(
                    "A link on your clipboard is ready to paste.",
                    style = MaterialTheme.typography.bodyMedium
                )
                CalendarLinkKind.NOT_A_URL -> Unit
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when (suggestion.kind) {
                    CalendarLinkKind.BOOKING_ICAL -> TextButton(onClick = onUse) {
                        Text("Use this link", style = MaterialTheme.typography.labelLarge, color = content)
                    }
                    CalendarLinkKind.GOOGLE_ICAL -> {
                        TextButton(onClick = onUse) {
                            Text("Paste anyway", style = MaterialTheme.typography.labelLarge, color = content)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Dismiss", style = MaterialTheme.typography.labelLarge, color = content)
                        }
                    }
                    CalendarLinkKind.OTHER_URL -> TextButton(onClick = onUse) {
                        Text("Paste link", style = MaterialTheme.typography.labelLarge, color = content)
                    }
                    CalendarLinkKind.NOT_A_URL -> Unit
                }
            }
        }
    }
}

private const val WHOLE_VILLA_CHIP_VALUE = -1L

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceCalendarsCard(
    viewModel: MainViewModel,
    settings: AppSettings,
    units: List<UnitEntity>,
    allCalendars: List<CalendarInfo>,
    calendarsLoaded: Boolean,
    hasPermission: Boolean,
    snackbarHostState: SnackbarHostState
) {
    val scope = rememberCoroutineScope()
    // Every connected slot calendar is excluded from read-only mirroring.
    val connectedCalendarIds = settings.calendarSlots.filter { it.isConnected }.map { it.calendarId }.toSet()
    val otherCalendars = allCalendars.filter { it.id !in connectedCalendarIds }
    val activeUnits = remember(units) {
        units.filter { it.isActive }.sortedWith(compareBy({ it.sortOrder }, { it.id })).ifEmpty { units }
    }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Ticked calendars (including their repeating events) are shown as grey blocked dates and cannot be edited here. For each ticked calendar, choose which room it blocks under Blocks; the default is Whole Villa. Your connected Homestay Diary calendar is left out automatically.",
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
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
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
                            if (checked) {
                                val mappedUnitId = settings.deviceCalendarMappings[calendar.id]
                                    ?.takeIf { id -> activeUnits.any { it.id == id } }
                                val selectedChip = mappedUnitId ?: WHOLE_VILLA_CHIP_VALUE
                                Text("Blocks:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    FilterChip(
                                        selected = selectedChip == WHOLE_VILLA_CHIP_VALUE,
                                        onClick = {
                                            scope.launch {
                                                viewModel.setDeviceCalendarMapping(calendar.id, null)
                                                snackbarHostState.showSnackbar(
                                                    "${calendar.displayName} now blocks Whole Villa."
                                                )
                                            }
                                        },
                                        modifier = Modifier.heightIn(min = 52.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        label = { Text("Whole Villa", style = MaterialTheme.typography.labelLarge) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    )
                                    activeUnits.forEach { unit ->
                                        FilterChip(
                                            selected = selectedChip == unit.id,
                                            onClick = {
                                                scope.launch {
                                                    viewModel.setDeviceCalendarMapping(calendar.id, unit.id)
                                                    snackbarHostState.showSnackbar(
                                                        "${calendar.displayName} now blocks ${unit.name}."
                                                    )
                                                }
                                            },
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
private fun AboutCard(
    viewModel: MainViewModel,
    settings: AppSettings,
    snackbarHostState: SnackbarHostState
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var downloadStage by remember { mutableStateOf<String?>(null) }
    var checkMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var releaseNotes by remember { mutableStateOf<String?>(null) }
    val storedVersion = settings.updateAvailableVersion
    // Never show a remembered update that is no longer newer than the running app.
    val availableVersion = storedVersion?.takeIf {
        UpdateChecker.isStoredUpdateNewer(it, BuildConfig.VERSION_NAME)
    }
    val availableApkUrl = settings.updateAvailableApkUrl
    val availableHtmlUrl = settings.updateAvailableHtmlUrl
    val canOpenReleasePage = UpdateUrlPolicy.isAllowedReleasePageUrl(availableHtmlUrl)
    // Wired so a stale stored update is pruned through the manager on About load too.
    LaunchedEffect(storedVersion) {
        viewModel.availableUpdate()
    }

    AppCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Homestay Diary", style = MaterialTheme.typography.titleLarge)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
            Text(
                "A simple, easy-to-use booking diary for small homestays and villas. Works fully without internet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text("Licensed under GPL-3.0.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .toggleable(
                        value = settings.updateAutoCheck,
                        enabled = !downloading,
                        role = Role.Switch,
                        onValueChange = { enabled ->
                            viewModel.setAutoUpdateCheck(enabled)
                            checkMessage = null
                        }
                    )
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Check for updates automatically",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Checks GitHub once a week and shows a notice here. Off by default. No personal data is sent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(checked = settings.updateAutoCheck, onCheckedChange = null, enabled = !downloading)
            }

            if (availableVersion != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "Homestay Diary $availableVersion is available",
                            style = MaterialTheme.typography.titleMedium
                        )
                        val notes = releaseNotes
                        if (!notes.isNullOrBlank()) {
                            Text(
                                "What's new",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Column(
                                modifier = Modifier
                                    .heightIn(max = 200.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text(
                                    notes.take(2000),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        PrimaryButton(
                            text = if (downloading) (downloadStage ?: "Downloading\u2026") else "Download & install",
                            onClick = {
                                if (availableApkUrl.isNullOrBlank()) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("This release has no APK attached. Use Open release page.")
                                    }
                                } else {
                                    scope.launch {
                                        downloading = true
                                        downloadStage = "Downloading\u2026"
                                        try {
                                            when (val dl = viewModel.downloadUpdate(availableApkUrl)) {
                                                is UpdateDownloadResult.Ready -> {
                                                    downloadStage = "Opening installer\u2026"
                                                    val result = viewModel.installUpdate(dl)
                                                    val message = when (result) {
                                                        is UpdateInstallResult.InstallerOpened -> result.message
                                                        is UpdateInstallResult.NeedsPermission -> result.message
                                                        is UpdateInstallResult.Error -> result.message
                                                    }
                                                    snackbarHostState.showSnackbar(message)
                                                }
                                                is UpdateDownloadResult.Failed -> {
                                                    snackbarHostState.showSnackbar(dl.message)
                                                }
                                            }
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            snackbarHostState.showSnackbar(
                                                "Couldn't download the update. Check your internet connection and try again."
                                            )
                                        } finally {
                                            downloading = false
                                            downloadStage = null
                                        }
                                    }
                                }
                            },
                            enabled = !downloading,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SecondaryButton(
                            text = "Open release page",
                            onClick = {
                                if (canOpenReleasePage && availableHtmlUrl != null) {
                                    openWebPage(context, availableHtmlUrl)
                                }
                            },
                            enabled = !downloading && canOpenReleasePage,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            SecondaryButton(
                text = when {
                    checking -> "Checking for updates\u2026"
                    else -> "Check for updates"
                },
                onClick = {
                    scope.launch {
                        checking = true
                        checkMessage = null
                        releaseNotes = null
                        try {
                            when (val result = viewModel.checkForUpdatesNow()) {
                                is UpdateCheckResult.UpToDate ->
                                    checkMessage = "You're on the latest version (${result.version})."
                                is UpdateCheckResult.Available ->
                                    releaseNotes = result.release.notes.trim().takeIf { it.isNotEmpty() }
                                is UpdateCheckResult.Error ->
                                    checkMessage = result.message
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            checkMessage = "Couldn't check for updates. Check your internet connection and try again."
                        } finally {
                            checking = false
                        }
                    }
                },
                enabled = !checking && !downloading,
                modifier = Modifier.fillMaxWidth()
            )
            if (!checkMessage.isNullOrBlank()) {
                Text(
                    text = checkMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                "Privacy: All your data stays on this phone and in your own calendar and booking sources. The app has no servers, no accounts, no analytics and no Android cloud auto-backup. Internet is used only to fetch calendar links you add yourself and, when you tap Check for updates or turn on weekly checks, GitHub's public releases API and an update APK from GitHub. No personal data is sent.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
