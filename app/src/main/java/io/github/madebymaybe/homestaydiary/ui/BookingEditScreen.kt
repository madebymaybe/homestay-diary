package io.github.madebymaybe.homestaydiary.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.madebymaybe.homestaydiary.MainViewModel
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.Conflict
import io.github.madebymaybe.homestaydiary.domain.MoneyFormat
import io.github.madebymaybe.homestaydiary.domain.StayMath
import io.github.madebymaybe.homestaydiary.sync.CalendarDates
import io.github.madebymaybe.homestaydiary.ui.components.AppCard
import io.github.madebymaybe.homestaydiary.ui.components.DangerButton
import io.github.madebymaybe.homestaydiary.ui.components.PrimaryButton
import io.github.madebymaybe.homestaydiary.ui.components.ScreenHeader
import io.github.madebymaybe.homestaydiary.ui.components.SecondaryButton
import kotlinx.coroutines.launch
import java.time.LocalDate

data class EditRequest(
    val bookingId: Long? = null,
    val presetUnitId: Long? = null,
    val presetDateEpochDay: Long? = null,
    val presetWholeVilla: Boolean = false
)

private const val NO_UNIT_ID = -1L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingEditScreen(
    viewModel: MainViewModel,
    request: EditRequest,
    onClose: () -> Unit
) {
    val units by viewModel.units.collectAsStateWithLifecycle()
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val bookingsLoaded by viewModel.bookingsLoaded.collectAsStateWithLifecycle()
    val isEdit = request.bookingId != null
    // Recomputed from the live list, so a restored editor waits for Room instead of opening a blank form.
    val base = if (isEdit) bookings.firstOrNull { it.id == request.bookingId } else null

    if (isEdit && base == null) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                ScreenHeader(
                    title = "Edit booking",
                    action = { HeaderBackButton(onClose) }
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (!bookingsLoaded) {
                        Text("Loading booking\u2026", style = MaterialTheme.typography.bodyLarge)
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "This booking is no longer available.",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "It may have been deleted. Nothing was changed.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            PrimaryButton(
                                text = "Close",
                                onClick = onClose,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
        return
    }

    if (units.isEmpty()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                ScreenHeader(
                    title = if (isEdit) "Edit booking" else "New booking",
                    action = { HeaderBackButton(onClose) }
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Loading rooms\u2026", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        return
    }

    BookingEditForm(viewModel = viewModel, request = request, base = base, units = units, onClose = onClose)
}

@Composable
private fun HeaderBackButton(onClose: () -> Unit) {
    TextButton(onClick = onClose) {
        Text(
            text = "Back",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = Color.White
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BookingEditForm(
    viewModel: MainViewModel,
    request: EditRequest,
    base: BookingEntity?,
    units: List<UnitEntity>,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val isEdit = request.bookingId != null
    val firstUnitId = units.firstOrNull { it.isActive }?.id ?: units.first().id

    // All scalar form fields are saveable, so rotation and process death keep the draft.
    var wholeVilla by rememberSaveable { mutableStateOf(if (base != null) base.unitId == null else request.presetWholeVilla) }
    var unitIdValue by rememberSaveable {
        mutableLongStateOf(
            when {
                base != null -> base.unitId ?: NO_UNIT_ID
                request.presetWholeVilla -> NO_UNIT_ID
                else -> request.presetUnitId?.takeIf { id -> units.any { it.id == id } } ?: firstUnitId
            }
        )
    }
    val unitId: Long? = unitIdValue.takeIf { it >= 0L }
    var lastUnitId by rememberSaveable { mutableLongStateOf(unitId ?: firstUnitId) }
    var guestName by rememberSaveable { mutableStateOf(base?.guestName ?: "") }
    var phone by rememberSaveable { mutableStateOf(base?.phone ?: "") }
    var checkIn by rememberSaveable {
        mutableLongStateOf(base?.checkInEpochDay ?: request.presetDateEpochDay ?: LocalDate.now().toEpochDay())
    }
    var checkOut by rememberSaveable {
        mutableLongStateOf(
            base?.checkOutEpochDay
                ?: ((request.presetDateEpochDay ?: LocalDate.now().toEpochDay()) + 1)
        )
    }
    var adults by rememberSaveable { mutableIntStateOf((base?.adults ?: 1).coerceAtLeast(1)) }
    var children by rememberSaveable { mutableIntStateOf((base?.children ?: 0).coerceAtLeast(0)) }
    var totalText by rememberSaveable {
        mutableStateOf(if (base != null && base.totalAmount > 0) base.totalAmount.toString() else "")
    }
    var advanceText by rememberSaveable {
        mutableStateOf(if (base != null && base.advanceAmount > 0) base.advanceAmount.toString() else "")
    }
    var sourceKey by rememberSaveable { mutableStateOf((base?.source ?: BookingSource.CALL).name) }
    var statusKey by rememberSaveable { mutableStateOf((base?.status ?: BookingStatus.CONFIRMED).name) }
    var notes by rememberSaveable { mutableStateOf(base?.notes ?: "") }

    val source = BookingSource.entries.firstOrNull { it.name == sourceKey } ?: BookingSource.CALL
    val status = BookingStatus.entries.firstOrNull { it.name == statusKey } ?: BookingStatus.CONFIRMED

    var guestError by rememberSaveable { mutableStateOf(false) }
    var dateNotice by rememberSaveable { mutableStateOf("") }
    var showCheckInPicker by remember { mutableStateOf(false) }
    var showCheckOutPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var pendingSaveStatusName by remember { mutableStateOf<String?>(null) }
    var pendingConflicts by remember { mutableStateOf<List<Conflict>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }

    val total = totalText.toLongOrNull()?.coerceAtLeast(0) ?: 0L
    val advance = StayMath.clampAdvance(advanceText.toLongOrNull() ?: 0L, total)
    val balance = (total - advance).coerceAtLeast(0)
    val nights = StayMath.nights(checkIn, checkOut)

    fun buildCandidate(targetStatus: BookingStatus): BookingEntity {
        val baseBooking = if (isEdit) {
            // In edit mode a missing base is handled by the parent before this form is composed.
            base ?: BookingEntity(id = request.bookingId ?: 0L, checkInEpochDay = checkIn, checkOutEpochDay = checkOut)
        } else {
            BookingEntity(checkInEpochDay = checkIn, checkOutEpochDay = checkOut)
        }
        return baseBooking.copy(
            id = if (isEdit) (base?.id ?: request.bookingId ?: 0L) else 0L,
            unitId = if (wholeVilla) null else unitId,
            guestName = guestName.trim(),
            phone = phone.trim(),
            checkInEpochDay = checkIn,
            checkOutEpochDay = checkOut,
            adults = adults,
            children = children,
            totalAmount = total,
            advanceAmount = advance,
            source = source,
            status = targetStatus,
            notes = notes.trim()
        )
    }

    // Live preview of clashes (only when the booking is not cancelled).
    val previewConflicts = if (status == BookingStatus.CANCELLED) {
        emptyList()
    } else {
        viewModel.findConflicts(buildCandidate(status), request.bookingId)
    }

    fun commit(targetStatus: BookingStatus, override: Boolean) {
        if (isEdit && base == null) {
            onClose()
            return
        }
        if (targetStatus != BookingStatus.TENTATIVE && guestName.trim().isEmpty()) {
            guestError = true
            return
        }
        if (!wholeVilla && unitId == null) return
        val candidate = buildCandidate(targetStatus)
        val conflicts = viewModel.findConflicts(candidate, request.bookingId)
        if (conflicts.isNotEmpty() && !override) {
            pendingConflicts = conflicts
            pendingSaveStatusName = targetStatus.name
            return
        }
        if (saving) return
        saving = true
        scope.launch {
            try {
                viewModel.saveBooking(candidate)
                onClose()
            } catch (_: Exception) {
                saving = false
                snackbarHostState.showSnackbar("Could not save the booking. It may no longer be available.")
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ScreenHeader(
                title = if (isEdit) "Edit booking" else "New booking",
                action = { HeaderBackButton(onClose) }
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ---------------- Room / Whole Villa ----------------
                AppCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .toggleable(
                                    value = wholeVilla,
                                    role = Role.Switch,
                                    onValueChange = { checked ->
                                        wholeVilla = checked
                                        if (checked) {
                                            unitIdValue = NO_UNIT_ID
                                        } else {
                                            unitIdValue = lastUnitId.takeIf { id -> units.any { it.id == id } } ?: firstUnitId
                                        }
                                    }
                                )
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Whole villa", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Book the entire property. This blocks every room.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = wholeVilla, onCheckedChange = null)
                        }

                        Text(
                            text = if (wholeVilla) "Room (not needed for a whole-villa booking)" else "Room",
                            style = MaterialTheme.typography.titleSmall
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            units.forEach { unit ->
                                val selected = !wholeVilla && unitId == unit.id
                                FilterChip(
                                    selected = selected,
                                    enabled = !wholeVilla,
                                    onClick = {
                                        wholeVilla = false
                                        unitIdValue = unit.id
                                        lastUnitId = unit.id
                                    },
                                    modifier = Modifier.heightIn(min = 52.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    label = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(unit.colorArgb))
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(unit.name, style = MaterialTheme.typography.labelLarge)
                                        }
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }
                    }
                }

                // ---------------- Dates ----------------
                AppCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Dates", style = MaterialTheme.typography.titleMedium)
                        SecondaryButton(
                            text = "Check-in: ${UiFormat.date(checkIn)}",
                            onClick = { showCheckInPicker = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                        SecondaryButton(
                            text = "Check-out: ${UiFormat.date(checkOut)}",
                            onClick = { showCheckOutPicker = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "${UiFormat.nightsText(nights)} \u00B7 ${UiFormat.dayMonth(checkIn)} to ${UiFormat.dayMonthYear(checkOut)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (dateNotice.isNotEmpty()) {
                            Text(
                                text = dateNotice,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                // ---------------- Guest ----------------
                OutlinedTextField(
                    value = guestName,
                    onValueChange = {
                        guestName = it
                        if (it.isNotBlank()) guestError = false
                    },
                    label = { Text("Guest name") },
                    placeholder = { Text("For example, Ramesh Patil") },
                    singleLine = true,
                    isError = guestError,
                    supportingText = if (guestError) {
                        { Text("Please enter the guest's name, or use Save as Hold.") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone number") },
                    placeholder = { Text("For example, 98765 43210") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )

                // ---------------- Guests ----------------
                AppCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StepperRow(
                            label = "Adults",
                            value = adults,
                            min = 1,
                            max = 30,
                            onChange = { adults = it }
                        )
                        StepperRow(
                            label = "Children",
                            value = children,
                            min = 0,
                            max = 20,
                            onChange = { children = it }
                        )
                    }
                }

                // ---------------- Money ----------------
                AppCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Money", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = totalText,
                            onValueChange = { totalText = it.filter { ch -> ch.isDigit() }.take(9) },
                            label = { Text("Total amount (\u20B9)") },
                            placeholder = { Text("0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = advanceText,
                            onValueChange = { advanceText = it.filter { ch -> ch.isDigit() }.take(9) },
                            label = { Text("Advance received (\u20B9)") },
                            placeholder = { Text("0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = if (total == 0L) {
                                "Balance: ${MoneyFormat.formatRupees(0)} (no amount recorded yet)"
                            } else {
                                "Balance: ${MoneyFormat.formatRupees(balance)}"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val typedAdvance = advanceText.toLongOrNull() ?: 0L
                        if (typedAdvance > total) {
                            Text(
                                text = "Advance is more than the total, so ${MoneyFormat.formatRupees(total)} will be saved as the advance.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        SecondaryButton(
                            text = "Fully paid",
                            onClick = { advanceText = totalText.ifBlank { "0" } },
                            enabled = total > 0 && advance < total,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // ---------------- Source ----------------
                Text("Booking source", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BookingSource.entries.forEach { option ->
                        FilterChip(
                            selected = source == option,
                            onClick = { sourceKey = option.name },
                            modifier = Modifier.heightIn(min = 52.dp),
                            shape = RoundedCornerShape(14.dp),
                            label = { Text(option.label, style = MaterialTheme.typography.labelLarge) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }

                // ---------------- Status ----------------
                Text("Status", style = MaterialTheme.typography.titleMedium)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusOption(
                        text = BookingStatus.CONFIRMED.label,
                        selected = status == BookingStatus.CONFIRMED,
                        onClick = { statusKey = BookingStatus.CONFIRMED.name }
                    )
                    StatusOption(
                        text = BookingStatus.TENTATIVE.holdLabel,
                        selected = status == BookingStatus.TENTATIVE,
                        onClick = { statusKey = BookingStatus.TENTATIVE.name }
                    )
                    StatusOption(
                        text = BookingStatus.CANCELLED.label,
                        selected = status == BookingStatus.CANCELLED,
                        onClick = { statusKey = BookingStatus.CANCELLED.name }
                    )
                }

                // ---------------- Notes ----------------
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    placeholder = { Text("Arrival time, food preference, ID proof\u2026") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                // ---------------- Conflict preview ----------------
                if (previewConflicts.isNotEmpty()) {
                    Surface(
                        color = Color(0xFFFFF3CD),
                        contentColor = Color(0xFF4A3500),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, Color(0xFFD99A00)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Possible clash",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            previewConflicts.forEach { conflict ->
                                Text(UiFormat.conflictSentence(conflict), style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(
                                text = "You can still save, but these bookings will overlap.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }

                // ---------------- Actions ----------------
                PrimaryButton(
                    text = "Save booking",
                    onClick = { commit(status, override = false) },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isEdit) {
                    SecondaryButton(
                        text = "Save as Hold",
                        onClick = { commit(BookingStatus.TENTATIVE, override = false) },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (isEdit && base != null) {
                    DangerButton(
                        text = "Delete booking",
                        onClick = { showDeleteConfirm = true },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                SecondaryButton(
                    text = "Cancel",
                    onClick = onClose,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // ---------------- Date pickers ----------------
    if (showCheckInPicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = CalendarDates.epochDayToUtcMillis(checkIn))
        DatePickerDialog(
            onDismissRequest = { showCheckInPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val picked = pickerState.selectedDateMillis?.let { CalendarDates.utcMillisToEpochDay(it) }
                    if (picked != null) {
                        checkIn = picked
                        if (checkOut <= picked) {
                            checkOut = picked + 1
                            dateNotice = "Check-out was moved to ${UiFormat.date(checkOut)} because it must be after check-in."
                        } else {
                            dateNotice = ""
                        }
                    }
                    showCheckInPicker = false
                }) { Text("OK", style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = {
                TextButton(onClick = { showCheckInPicker = false }) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showCheckOutPicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = CalendarDates.epochDayToUtcMillis(checkOut))
        DatePickerDialog(
            onDismissRequest = { showCheckOutPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val picked = pickerState.selectedDateMillis?.let { CalendarDates.utcMillisToEpochDay(it) }
                    if (picked != null) {
                        if (picked > checkIn) {
                            checkOut = picked
                            dateNotice = ""
                        } else {
                            checkOut = checkIn + 1
                            dateNotice = "Check-out must be after check-in, so it was set to ${UiFormat.date(checkOut)}."
                        }
                    }
                    showCheckOutPicker = false
                }) { Text("OK", style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = {
                TextButton(onClick = { showCheckOutPicker = false }) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    // ---------------- Conflict dialog ----------------
    val pendingStatus = pendingSaveStatusName?.let { name -> BookingStatus.entries.firstOrNull { it.name == name } }
    if (pendingStatus != null) {
        AlertDialog(
            onDismissRequest = { pendingSaveStatusName = null },
            title = { Text("Clash with another booking") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("These dates overlap with:")
                    pendingConflicts.forEach { conflict ->
                        Text("\u2022 ${UiFormat.conflictSentence(conflict)}", style = MaterialTheme.typography.bodyLarge)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "You can still save it, but two bookings will then share the same room or dates.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingSaveStatusName = null
                    commit(pendingStatus, override = true)
                }) {
                    Text(
                        "Book anyway (override)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingSaveStatusName = null }) {
                    Text("Go back", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    // ---------------- Delete confirmation ----------------
    if (showDeleteConfirm && base != null) {
        val who = UiFormat.guestName(base)
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete booking for $who?") },
            text = {
                Text("This will remove the booking from this app and from the connected calendar. This cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    if (!saving) {
                        saving = true
                        scope.launch {
                            try {
                                viewModel.deleteBooking(base)
                                onClose()
                            } catch (_: Exception) {
                                saving = false
                                snackbarHostState.showSnackbar("Could not delete the booking. Please try again.")
                            }
                        }
                    }
                }) {
                    Text("Yes, delete booking", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Keep booking", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit
) {
    // The + and - glyphs stay a fixed size inside their 56dp buttons so they never clip at 200% font scale.
    val density = LocalDensity.current
    val glyphDensity = Density(density.density, fontScale = 1f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { onChange((value - 1).coerceAtLeast(min)) },
                enabled = value > min,
                modifier = Modifier
                    .size(56.dp)
                    .semantics { contentDescription = "Decrease $label" },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                CompositionLocalProvider(LocalDensity provides glyphDensity) {
                    Text(
                        text = "\u2212",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 30.sp, lineHeight = 32.sp)
                    )
                }
            }
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 64.dp)
            )
            OutlinedButton(
                onClick = { onChange((value + 1).coerceAtMost(max)) },
                enabled = value < max,
                modifier = Modifier
                    .size(56.dp)
                    .semantics { contentDescription = "Increase $label" },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                CompositionLocalProvider(LocalDensity provides glyphDensity) {
                    Text(
                        text = "+",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 30.sp, lineHeight = 32.sp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val foreground = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
        shape = RoundedCornerShape(14.dp),
        color = background,
        contentColor = foreground,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selected) "\u25CF" else "\u25CB",
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(12.dp))
            Text(text = text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
