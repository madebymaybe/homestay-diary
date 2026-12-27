package io.github.madebymaybe.homestaydiary.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.madebymaybe.homestaydiary.MainViewModel
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.data.ExternalBlockEntity
import io.github.madebymaybe.homestaydiary.data.UnitEntity
import io.github.madebymaybe.homestaydiary.domain.BookingSource
import io.github.madebymaybe.homestaydiary.domain.BookingStatus
import io.github.madebymaybe.homestaydiary.domain.Conflict
import io.github.madebymaybe.homestaydiary.domain.StayMath
import io.github.madebymaybe.homestaydiary.ui.components.EmptyStateCard
import io.github.madebymaybe.homestaydiary.ui.components.PrimaryButton
import io.github.madebymaybe.homestaydiary.ui.components.ScreenHeader
import io.github.madebymaybe.homestaydiary.ui.components.SecondaryButton
import kotlinx.coroutines.launch
import java.time.LocalDate

private val BASE_DATE_COL_WIDTH = 124.dp
private val BASE_UNIT_COL_WIDTH = 136.dp
private val BASE_GRID_ROW_HEIGHT = 58.dp
private val BASE_HEADER_HEIGHT = 64.dp
private const val GRID_FONT_CAP = 1.5f
private const val VISIBLE_DAYS = GridRowBuilderDefaults.VISIBLE_DAYS
private const val DAYS_BEFORE_TODAY = GridRowBuilderDefaults.DAYS_BEFORE_TODAY

/** Grid geometry scaled together with the (capped) font scale so large text never clips in cells. */
private data class GridDims(
    val dateColWidth: Dp,
    val unitColWidth: Dp,
    val rowHeight: Dp,
    val headerHeight: Dp
)

/** Theme colours captured once at screen level so cells never read MaterialTheme during scroll. */
private data class GridPalette(
    val freeBackground: Color,
    val freeContent: Color,
    val freeBorder: Color,
    val dateTodayBackground: Color,
    val dateTodayContent: Color,
    val dateContent: Color
)

// Shapes are immutable value holders; hoisted so no cell allocates one while scrolling.
private val GridCellShape = RoundedCornerShape(9.dp)
private val GridLegendSwatchShape = RoundedCornerShape(4.dp)
private val GridFabShape = RoundedCornerShape(18.dp)

private val CONFIRMED_BG = Color(0xFF00796B)
private val CONFIRMED_TEXT = Color(0xFFFFFFFF)
private val HOLD_BG = Color(0xFFF6C453)
private val HOLD_TEXT = Color(0xFF3E2A00)
private val BLOCK_BG = Color(0xFFCFD8DC)
private val BLOCK_TEXT = Color(0xFF263238)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CalendarGridScreen(
    viewModel: MainViewModel,
    onNewBooking: (unitId: Long?, checkInEpochDay: Long, wholeVilla: Boolean) -> Unit,
    onEditBooking: (BookingEntity) -> Unit
) {
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val units by viewModel.units.collectAsStateWithLifecycle()
    val blocks by viewModel.blocks.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val todayEpoch = rememberTodayEpochDay()
    val startEpoch = todayEpoch - DAYS_BEFORE_TODAY
    val todayIndex = DAYS_BEFORE_TODAY

    val activeUnits = remember(units) {
        units.filter { it.isActive }.sortedWith(compareBy({ it.sortOrder }, { it.id })).ifEmpty { units }
    }
    // Built once per data/date change; scrolling only reads the immutable rows.
    val rows = remember(startEpoch, todayEpoch, activeUnits, bookings, blocks) {
        buildGridRows(startEpoch, VISIBLE_DAYS, todayEpoch, activeUnits, bookings, blocks)
    }

    val listState = rememberLazyListState()
    val horizontalScroll = rememberScrollState()
    val gridDensity = LocalDensity.current
    // Text in the grid may grow to 150%; the row heights and column widths grow by the same factor.
    val appliedGridScale = gridDensity.fontScale.coerceIn(1f, GRID_FONT_CAP)
    val cappedDensity = Density(gridDensity.density, appliedGridScale)
    val dims = GridDims(
        dateColWidth = BASE_DATE_COL_WIDTH * appliedGridScale,
        unitColWidth = BASE_UNIT_COL_WIDTH * appliedGridScale,
        rowHeight = BASE_GRID_ROW_HEIGHT * appliedGridScale,
        headerHeight = BASE_HEADER_HEIGHT * appliedGridScale
    )
    val colorScheme = MaterialTheme.colorScheme
    val palette = remember(colorScheme) {
        GridPalette(
            freeBackground = colorScheme.surface,
            freeContent = colorScheme.onSurfaceVariant,
            freeBorder = colorScheme.outlineVariant,
            dateTodayBackground = colorScheme.primaryContainer,
            dateTodayContent = colorScheme.onPrimaryContainer,
            dateContent = colorScheme.onSurface
        )
    }

    var freeTarget by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var blockInfo by remember { mutableStateOf<ExternalBlockEntity?>(null) }
    var holdConflicts by remember { mutableStateOf<List<Conflict>>(emptyList()) }
    var showHoldConflictDialog by remember { mutableStateOf(false) }

    // Scroll to today once rooms are available and the grid is actually composed.
    LaunchedEffect(activeUnits.isNotEmpty()) {
        if (activeUnits.isNotEmpty()) {
            listState.scrollToItem(todayIndex)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ScreenHeader(
                title = "Calendar",
                subtitle = "Tap a free night to book or hold it"
            )
        },
        floatingActionButton = {
            Surface(
                onClick = { onNewBooking(activeUnits.firstOrNull()?.id, todayEpoch, false) },
                shape = GridFabShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shadowElevation = 6.dp,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "New booking",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Legend + Today jump button (normal font scale: these are not inside the compact grid).
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LegendItem("Confirmed", CONFIRMED_BG)
                LegendItem("Hold", HOLD_BG)
                LegendItem("Blocked", BLOCK_BG)
                SecondaryButton(
                    text = "Today",
                    onClick = { scope.launch { listState.scrollToItem(todayIndex) } }
                )
            }

            if (activeUnits.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    EmptyStateCard("No rooms yet. Add a room in Settings, or wait a moment while rooms load.")
                }
            } else {
                CompositionLocalProvider(LocalDensity provides cappedDensity) {
                    // Unit name header row, scrolling horizontally in sync with the grid.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dims.headerHeight)
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(dims.dateColWidth),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = "Date",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(horizontalScroll)
                        ) {
                            activeUnits.forEach { unit ->
                                Box(
                                    modifier = Modifier
                                        .width(dims.unitColWidth)
                                        .height(dims.headerHeight)
                                        .padding(2.dp)
                                        .clip(GridCellShape)
                                        .background(Color(unit.colorArgb))
                                        .padding(horizontal = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = unit.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 108.dp)
                    ) {
                        items(
                            count = VISIBLE_DAYS,
                            key = { index -> startEpoch + index },
                            contentType = { "grid-row" }
                        ) { index ->
                            val row = rows[index]
                            GridRowView(
                                row = row,
                                units = activeUnits,
                                dims = dims,
                                palette = palette,
                                horizontalScroll = horizontalScroll,
                                onFreeClick = { unitId, epochDay -> freeTarget = unitId to epochDay },
                                onBookingClick = { onEditBooking(it) },
                                onBlockClick = { blockInfo = it },
                                onWholeBookingClick = { onEditBooking(it) },
                                onWholeBlockClick = { blockInfo = it }
                            )
                        }
                    }
                }
            }
        }
    }

    val target = freeTarget
    if (target != null) {
        val unit = activeUnits.firstOrNull { it.id == target.first }
        if (unit == null) {
            LaunchedEffect(target) { freeTarget = null }
        } else {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { freeTarget = null },
                sheetState = sheetState
            ) {
                FreeNightSheet(
                    unitName = unit.name,
                    epochDay = target.second,
                    onNewBooking = {
                        val unitId = target.first
                        val day = target.second
                        freeTarget = null
                        onNewBooking(unitId, day, false)
                    },
                    onHold = {
                        val candidate = BookingEntity(
                            unitId = target.first,
                            guestName = "",
                            phone = "",
                            checkInEpochDay = target.second,
                            checkOutEpochDay = target.second + 1,
                            adults = 1,
                            children = 0,
                            totalAmount = 0,
                            advanceAmount = 0,
                            source = BookingSource.OTHER,
                            status = BookingStatus.TENTATIVE,
                            notes = ""
                        )
                        val conflicts = viewModel.findConflicts(candidate, null)
                        if (conflicts.isEmpty()) {
                            freeTarget = null
                            scope.launch {
                                viewModel.saveBooking(candidate)
                                snackbarHostState.showSnackbar("Held ${UiFormat.dayMonth(target.second)} for ${unit.name}.")
                            }
                        } else {
                            holdConflicts = conflicts
                            showHoldConflictDialog = true
                            freeTarget = null
                        }
                    },
                    onCancel = { freeTarget = null }
                )
            }
        }
    }

    val infoBlock = blockInfo
    if (infoBlock != null) {
        val unit = activeUnits.firstOrNull { it.id == infoBlock.unitId }
        val unitLabel = unit?.name ?: "Whole Villa"
        val nights = StayMath.nights(infoBlock.startEpochDay, infoBlock.endEpochDay)
        AlertDialog(
            onDismissRequest = { blockInfo = null },
            title = { Text("Blocked by ${infoBlock.sourceLabel}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Room: $unitLabel")
                    Text("Dates: ${UiFormat.rangeLong(infoBlock.startEpochDay, infoBlock.endEpochDay)} (${UiFormat.nightsText(nights)})")
                    Text("Guest: ${infoBlock.summary.ifBlank { "Not given by the source" }}")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "This comes from an external booking source or another calendar. It is read-only here. To remove it, cancel it at the source or untick the calendar in Settings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { blockInfo = null }) {
                    Text("Close", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }

    if (showHoldConflictDialog) {
        AlertDialog(
            onDismissRequest = { showHoldConflictDialog = false },
            title = { Text("These dates are not free") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    holdConflicts.forEach { conflict -> Text(UiFormat.conflictSentence(conflict)) }
                    Text("No hold was created.")
                }
            },
            confirmButton = {
                TextButton(onClick = { showHoldConflictDialog = false }) {
                    Text("OK", style = MaterialTheme.typography.labelLarge)
                }
            }
        )
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(GridLegendSwatchShape)
                .background(color)
                .border(1.dp, MaterialTheme.colorScheme.outline, GridLegendSwatchShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun GridRowView(
    row: GridRowModel,
    units: List<UnitEntity>,
    dims: GridDims,
    palette: GridPalette,
    horizontalScroll: androidx.compose.foundation.ScrollState,
    onFreeClick: (unitId: Long, epochDay: Long) -> Unit,
    onBookingClick: (BookingEntity) -> Unit,
    onBlockClick: (ExternalBlockEntity) -> Unit,
    onWholeBookingClick: (BookingEntity) -> Unit,
    onWholeBlockClick: (ExternalBlockEntity) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(dims.rowHeight)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DateCell(dateLabel = row.dateLabel, isToday = row.isToday, dims = dims, palette = palette)
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(horizontalScroll)
        ) {
            val whole = row.wholeVilla
            if (whole != null) {
                WholeVillaBand(
                    cell = whole,
                    width = dims.unitColWidth * units.size.toFloat(),
                    dims = dims,
                    onClick = {
                        val booking = whole.booking
                        val block = whole.block
                        if (booking != null) onWholeBookingClick(booking) else if (block != null) onWholeBlockClick(block)
                    }
                )
            } else {
                units.forEachIndexed { index, unit ->
                    val cell = row.cells.getOrNull(index) ?: GridRowBuilderDefaults.FREE_CELL
                    UnitCell(
                        cell = cell,
                        dims = dims,
                        palette = palette,
                        onClick = {
                            val booking = cell.booking
                            val block = cell.block
                            when {
                                cell.isFree -> onFreeClick(unit.id, row.epochDay)
                                booking != null -> onBookingClick(booking)
                                block != null -> onBlockClick(block)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DateCell(dateLabel: String, isToday: Boolean, dims: GridDims, palette: GridPalette) {
    val background = if (isToday) palette.dateTodayBackground else Color.Transparent
    val contentColor = if (isToday) palette.dateTodayContent else palette.dateContent
    Box(
        modifier = Modifier
            .width(dims.dateColWidth)
            .height(dims.rowHeight)
            .padding(vertical = 3.dp, horizontal = 2.dp)
            .clip(GridCellShape)
            .background(background)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (isToday) {
            Column {
                Text(
                    text = "Today",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = contentColor,
                    maxLines = 1
                )
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun UnitCell(cell: GridCellModel, dims: GridDims, palette: GridPalette, onClick: () -> Unit) {
    val background: Color
    val contentColor: Color
    val borderColor: Color
    when (cell.tone) {
        GridTone.FREE -> {
            background = palette.freeBackground
            contentColor = palette.freeContent
            borderColor = palette.freeBorder
        }
        GridTone.CONFIRMED -> {
            background = CONFIRMED_BG
            contentColor = CONFIRMED_TEXT
            borderColor = CONFIRMED_BG
        }
        GridTone.HOLD -> {
            background = HOLD_BG
            contentColor = HOLD_TEXT
            borderColor = HOLD_BG
        }
        GridTone.BLOCKED -> {
            background = BLOCK_BG
            contentColor = BLOCK_TEXT
            borderColor = BLOCK_BG
        }
    }
    Box(
        modifier = Modifier
            .width(dims.unitColWidth)
            .height(dims.rowHeight)
            .padding(2.dp)
            .clip(GridCellShape)
            .background(background)
            .border(1.dp, borderColor, GridCellShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = cell.label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WholeVillaBand(cell: GridCellModel, width: Dp, dims: GridDims, onClick: () -> Unit) {
    val background: Color
    val contentColor: Color
    when (cell.tone) {
        GridTone.HOLD -> {
            background = HOLD_BG
            contentColor = HOLD_TEXT
        }
        GridTone.BLOCKED -> {
            background = BLOCK_BG
            contentColor = BLOCK_TEXT
        }
        else -> {
            background = CONFIRMED_BG
            contentColor = CONFIRMED_TEXT
        }
    }
    Box(
        modifier = Modifier
            .width(width)
            .height(dims.rowHeight)
            .padding(2.dp)
            .clip(GridCellShape)
            .background(background)
            .border(1.dp, background, GridCellShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 2.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = cell.label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FreeNightSheet(
    unitName: String,
    epochDay: Long,
    onNewBooking: () -> Unit,
    onHold: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "${UiFormat.dayMonth(epochDay)} \u00B7 $unitName",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "This night is free. What would you like to do?",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        PrimaryButton(
            text = "New booking",
            onClick = onNewBooking,
            modifier = Modifier.fillMaxWidth()
        )
        SecondaryButton(
            text = "Hold these dates",
            onClick = onHold,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = "Hold creates a one-night tentative booking for ${UiFormat.dayMonth(epochDay)}. You can open it later to add the guest and extend the stay.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SecondaryButton(
            text = "Cancel",
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
