package io.github.madebymaybe.homestaydiary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.madebymaybe.homestaydiary.MainViewModel
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.MoneyFormat
import io.github.madebymaybe.homestaydiary.domain.StayMath
import io.github.madebymaybe.homestaydiary.ui.components.AppCard
import io.github.madebymaybe.homestaydiary.ui.components.BalancePill
import io.github.madebymaybe.homestaydiary.ui.components.CardActionButton
import io.github.madebymaybe.homestaydiary.ui.components.EmptyStateCard
import io.github.madebymaybe.homestaydiary.ui.components.RoomPill
import io.github.madebymaybe.homestaydiary.ui.components.ScreenHeader
import io.github.madebymaybe.homestaydiary.ui.components.SectionTitle
import io.github.madebymaybe.homestaydiary.ui.components.StatusPill
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun TodayScreen(
    viewModel: MainViewModel,
    onEditBooking: (BookingEntity) -> Unit
) {
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val units by viewModel.units.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var markPaidTarget by remember { mutableStateOf<BookingEntity?>(null) }

    val todayEpoch = rememberTodayEpochDay()
    val today = remember(todayEpoch) { LocalDate.ofEpochDay(todayEpoch) }
    val unitsById = remember(units) { units.associateBy { it.id } }

    val active = remember(bookings) { bookings.filter { it.status != BookingStatus.CANCELLED } }
    val arriving = remember(active, todayEpoch) {
        active.filter { it.checkInEpochDay == todayEpoch }
            .sortedWith(compareBy({ it.unitId ?: Long.MIN_VALUE }, { it.guestName.lowercase() }))
    }
    val staying = remember(active, todayEpoch) {
        active.filter { it.checkInEpochDay < todayEpoch && todayEpoch < it.checkOutEpochDay }
            .sortedWith(compareBy({ it.checkOutEpochDay }, { it.unitId ?: Long.MIN_VALUE }, { it.guestName.lowercase() }))
    }
    val leaving = remember(active, todayEpoch) {
        active.filter { it.checkOutEpochDay == todayEpoch && it.checkInEpochDay < todayEpoch }
            .sortedWith(compareBy({ it.unitId ?: Long.MIN_VALUE }, { it.guestName.lowercase() }))
    }
    val upcoming = remember(active, todayEpoch) {
        active.filter { it.checkInEpochDay in (todayEpoch + 1)..(todayEpoch + 7) }
            .sortedWith(compareBy({ it.checkInEpochDay }, { it.unitId ?: Long.MIN_VALUE }, { it.guestName.lowercase() }))
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ScreenHeader(
                title = settings.propertyName.ifBlank { "My Homestay" },
                subtitle = UiFormat.longDate(today)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "title-arriving") { SectionTitle("Arriving today") }
            if (arriving.isEmpty()) {
                item(key = "empty-arriving") { EmptyStateCard("No arrivals today \uD83C\uDF89") }
            } else {
                items(arriving, key = { "arr-${it.id}" }) { booking ->
                    TodayBookingCard(
                        booking = booking,
                        unitsById = unitsById,
                        showStayDates = false,
                        onEdit = { onEditBooking(booking) },
                        onCall = {
                            if (!Intents.dial(context, booking.phone)) {
                                scope.launch { snackbarHostState.showSnackbar("No phone app was found on this device.") }
                            }
                        },
                        onWhatsApp = {
                            if (!Intents.whatsApp(context, booking, unitsById)) {
                                scope.launch { snackbarHostState.showSnackbar("No app was found to open WhatsApp or share.") }
                            }
                        },
                        onMarkPaid = { markPaidTarget = booking }
                    )
                }
            }

            item(key = "title-staying") { SectionTitle("Staying now") }
            if (staying.isEmpty()) {
                item(key = "empty-staying") { EmptyStateCard("No guests are staying right now.") }
            } else {
                items(staying, key = { "stay-${it.id}" }) { booking ->
                    TodayBookingCard(
                        booking = booking,
                        unitsById = unitsById,
                        showStayDates = true,
                        onEdit = { onEditBooking(booking) },
                        onCall = {
                            if (!Intents.dial(context, booking.phone)) {
                                scope.launch { snackbarHostState.showSnackbar("No phone app was found on this device.") }
                            }
                        },
                        onWhatsApp = {
                            if (!Intents.whatsApp(context, booking, unitsById)) {
                                scope.launch { snackbarHostState.showSnackbar("No app was found to open WhatsApp or share.") }
                            }
                        },
                        onMarkPaid = { markPaidTarget = booking }
                    )
                }
            }

            item(key = "title-leaving") { SectionTitle("Leaving today") }
            if (leaving.isEmpty()) {
                item(key = "empty-leaving") { EmptyStateCard("No one is leaving today.") }
            } else {
                items(leaving, key = { "leave-${it.id}" }) { booking ->
                    TodayBookingCard(
                        booking = booking,
                        unitsById = unitsById,
                        showStayDates = true,
                        onEdit = { onEditBooking(booking) },
                        onCall = {
                            if (!Intents.dial(context, booking.phone)) {
                                scope.launch { snackbarHostState.showSnackbar("No phone app was found on this device.") }
                            }
                        },
                        onWhatsApp = {
                            if (!Intents.whatsApp(context, booking, unitsById)) {
                                scope.launch { snackbarHostState.showSnackbar("No app was found to open WhatsApp or share.") }
                            }
                        },
                        onMarkPaid = { markPaidTarget = booking }
                    )
                }
            }

            item(key = "title-upcoming") { SectionTitle("Next 7 days") }
            if (upcoming.isEmpty()) {
                item(key = "empty-upcoming") { EmptyStateCard("No arrivals in the next 7 days.") }
            } else {
                items(upcoming, key = { "up-${it.id}" }) { booking ->
                    UpcomingCard(booking = booking, unitsById = unitsById, onClick = { onEditBooking(booking) })
                }
            }
            item(key = "bottom-space") { Spacer(Modifier.height(8.dp)) }
        }
    }

    // Mark paid asks for confirmation and reports the amount from the booking returned by the repository.
    val target = markPaidTarget
    if (target != null) {
        val guest = UiFormat.guestName(target)
        val due = StayMath.balance(target.totalAmount, target.advanceAmount)
        AlertDialog(
            onDismissRequest = { markPaidTarget = null },
            title = { Text("Mark ${MoneyFormat.formatRupees(due)} received?") },
            text = {
                Text(
                    "This sets the advance to the full total for $guest. " +
                        "The balance will become ${MoneyFormat.formatRupees(0)}."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    markPaidTarget = null
                    scope.launch {
                        val updated = viewModel.markFullyPaid(target.id)
                        if (updated != null) {
                            snackbarHostState.showSnackbar(
                                "Marked fully paid for ${UiFormat.guestName(updated)}. Advance is now ${MoneyFormat.formatRupees(updated.advanceAmount)}."
                            )
                        } else {
                            snackbarHostState.showSnackbar("That booking is no longer available.")
                        }
                    }
                }) {
                    Text("Yes, mark fully paid", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(onClick = { markPaidTarget = null }) {
                    Text("Not yet", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayBookingCard(
    booking: BookingEntity,
    unitsById: Map<Long, UnitEntity>,
    showStayDates: Boolean,
    onEdit: () -> Unit,
    onCall: () -> Unit,
    onWhatsApp: () -> Unit,
    onMarkPaid: () -> Unit
) {
    val nights = StayMath.nights(booking.checkInEpochDay, booking.checkOutEpochDay)
    val balance = StayMath.balance(booking.totalAmount, booking.advanceAmount)
    val hasPhone = booking.phone.isNotBlank()
    AppCard {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = UiFormat.guestName(booking),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RoomPill(unitsById[booking.unitId])
                if (booking.status == BookingStatus.TENTATIVE) StatusPill(booking.status)
                BalancePill(booking)
            }
            Text(
                text = if (hasPhone) booking.phone else "No phone number saved",
                style = MaterialTheme.typography.bodyLarge,
                color = if (hasPhone) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${UiFormat.paxText(booking.adults, booking.children)} \u00B7 ${UiFormat.nightsText(nights)} \u00B7 ${booking.source.label}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (showStayDates) {
                    "Stay: ${UiFormat.date(booking.checkInEpochDay)} to ${UiFormat.date(booking.checkOutEpochDay)}"
                } else {
                    "Check-in: ${UiFormat.date(booking.checkInEpochDay)} \u2192 ${UiFormat.date(booking.checkOutEpochDay)}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (booking.notes.isNotBlank()) {
                Text(
                    text = "Notes: ${booking.notes}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CardActionButton(text = "Call", onClick = onCall, enabled = hasPhone)
                CardActionButton(text = "WhatsApp", onClick = onWhatsApp)
                CardActionButton(text = "Edit", onClick = onEdit)
                if (balance > 0) {
                    CardActionButton(text = "Mark paid", onClick = onMarkPaid)
                }
            }
        }
    }
}

@Composable
private fun UpcomingCard(
    booking: BookingEntity,
    unitsById: Map<Long, UnitEntity>,
    onClick: () -> Unit
) {
    val nights = StayMath.nights(booking.checkInEpochDay, booking.checkOutEpochDay)
    AppCard(onClick = onClick) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = UiFormat.dayMonth(booking.checkInEpochDay),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                RoomPill(unitsById[booking.unitId])
            }
            Text(
                text = UiFormat.guestName(booking),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${UiFormat.nightsText(nights)} \u00B7 ${UiFormat.paxText(booking.adults, booking.children)} \u00B7 ${booking.source.label}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
