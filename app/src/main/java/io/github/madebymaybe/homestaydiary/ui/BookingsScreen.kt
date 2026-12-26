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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
import io.github.madebymaybe.homestaydiary.ui.components.EmptyStateCard
import io.github.madebymaybe.homestaydiary.ui.components.NewBookingFab
import io.github.madebymaybe.homestaydiary.ui.components.RoomPill
import io.github.madebymaybe.homestaydiary.ui.components.ScreenHeader
import io.github.madebymaybe.homestaydiary.ui.components.StatusPill
import java.time.YearMonth

private enum class BookingFilter(val label: String) {
    ALL("All"),
    CONFIRMED("Confirmed"),
    HOLD("Hold"),
    BALANCE_DUE("Balance due"),
    CANCELLED("Cancelled")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookingsScreen(
    viewModel: MainViewModel,
    onNewBooking: () -> Unit,
    onEditBooking: (BookingEntity) -> Unit
) {
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val units by viewModel.units.collectAsStateWithLifecycle()
    val unitsById = remember(units) { units.associateBy { it.id } }

    var search by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(BookingFilter.ALL.name) }
    val filter = BookingFilter.entries.firstOrNull { it.name == filterName } ?: BookingFilter.ALL
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val yearMonth = remember(monthKey) { runCatching { YearMonth.parse(monthKey) }.getOrDefault(YearMonth.now()) }
    val focusManager = LocalFocusManager.current

    val summary = remember(bookings, yearMonth) {
        StayMath.monthlySummary(
            bookings.map { StayMath.MoneyLine(it.checkInEpochDay, it.status, it.totalAmount, it.advanceAmount) },
            yearMonth.year,
            yearMonth.monthValue
        )
    }

    val query = search.trim()
    val searching = query.isNotEmpty()
    val queryDigits = query.filter { it.isDigit() }
    val visible = remember(bookings, query, searching, queryDigits, filter, yearMonth) {
        bookings.filter { b ->
            val matchesSearch = !searching ||
                b.guestName.contains(query, ignoreCase = true) ||
                (queryDigits.isNotEmpty() && b.phone.filter { it.isDigit() }.contains(queryDigits))
            if (!matchesSearch) return@filter false
            val matchesMonth = searching || StayMath.epochDayInMonth(b.checkInEpochDay, yearMonth)
            if (!matchesMonth) return@filter false
            when (filter) {
                BookingFilter.ALL -> true
                BookingFilter.CONFIRMED -> b.status == BookingStatus.CONFIRMED
                BookingFilter.HOLD -> b.status == BookingStatus.TENTATIVE
                BookingFilter.BALANCE_DUE -> b.status != BookingStatus.CANCELLED && StayMath.balance(b.totalAmount, b.advanceAmount) > 0
                BookingFilter.CANCELLED -> b.status == BookingStatus.CANCELLED
            }
        }.sortedWith(compareByDescending<BookingEntity> { it.checkInEpochDay }.thenByDescending { it.id })
    }

    val emptyText = when {
        searching -> "No bookings match your search."
        filter != BookingFilter.ALL -> "No \"${filter.label}\" bookings in ${UiFormat.monthTitle(yearMonth)}."
        else -> "No bookings in ${UiFormat.monthTitle(yearMonth)} yet. Use the arrows to change month, or search for a guest."
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ScreenHeader(
                title = "Bookings",
                subtitle = "Search, filter and monthly totals"
            )
        },
        floatingActionButton = {
            NewBookingFab(onClick = onNewBooking)
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search guests") },
                    placeholder = { Text("Guest name or phone number") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (search.isNotEmpty()) {
                        {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item(key = "filters") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BookingFilter.entries.forEach { option ->
                        FilterChip(
                            selected = filter == option,
                            onClick = { filterName = option.name },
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
            }

            item(key = "month") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { monthKey = yearMonth.minusMonths(1).toString() },
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                    }
                    Text(
                        text = UiFormat.monthTitle(yearMonth),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { monthKey = yearMonth.plusMonths(1).toString() },
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                    }
                }
            }

            item(key = "summary") {
                AppCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${UiFormat.monthTitle(yearMonth)} summary",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Collected: ${MoneyFormat.formatRupees(summary.collected)}",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Pending: ${MoneyFormat.formatRupees(summary.pending)}",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "Total: ${MoneyFormat.formatRupees(summary.total)}",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = "This summary counts bookings whose check-in falls in ${UiFormat.monthTitle(yearMonth)}. Cancelled bookings are not included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "list-header") {
                Text(
                    text = if (searching) {
                        "Search results (${visible.size}) \u2014 all months"
                    } else {
                        "Bookings in ${UiFormat.monthTitle(yearMonth)} (${visible.size})"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (visible.isEmpty()) {
                item(key = "empty") { EmptyStateCard(emptyText) }
            } else {
                items(visible, key = { it.id }) { booking ->
                    BookingListCard(
                        booking = booking,
                        unitsById = unitsById,
                        onClick = {
                            focusManager.clearFocus()
                            onEditBooking(booking)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookingListCard(
    booking: BookingEntity,
    unitsById: Map<Long, UnitEntity>,
    onClick: () -> Unit
) {
    val nights = StayMath.nights(booking.checkInEpochDay, booking.checkOutEpochDay)
    AppCard(onClick = onClick) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                StatusPill(booking.status)
                if (booking.status != BookingStatus.CANCELLED) {
                    BalancePill(booking)
                }
            }
            Text(
                text = "${UiFormat.dayMonthYear(booking.checkInEpochDay)} \u2192 ${UiFormat.dayMonthYear(booking.checkOutEpochDay)} \u00B7 ${UiFormat.nightsText(nights)}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${UiFormat.paxText(booking.adults, booking.children)} \u00B7 ${booking.source.label}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (booking.phone.isNotBlank()) {
                Text(
                    text = booking.phone,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Tap to open and edit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
