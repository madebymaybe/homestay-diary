package io.github.madebymaybe.homestaydiary.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.madebymaybe.homestaydiary.data.BookingEntity
import io.github.madebymaybe.homestaydiary.domain.PhoneUtils

/** Small helpers for dialling and WhatsApp so UI code stays free of intent details. */
object Intents {
    fun dial(context: Context, rawPhone: String): Boolean {
        val uri = PhoneUtils.dialUri(rawPhone) ?: return false
        return try {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse(uri)))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Opens https://wa.me/<number> when a number is present. Falls back to a share sheet if WhatsApp
     * (or a browser) is missing, or when the booking has no phone number.
     */
    fun whatsApp(context: Context, booking: BookingEntity, unitsById: Map<Long, io.github.madebymaybe.homestaydiary.data.UnitEntity>): Boolean {
        val url = PhoneUtils.whatsAppUrl(booking.phone)
        if (url != null) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                return true
            } catch (_: ActivityNotFoundException) {
                // Fall through to the share sheet.
            } catch (_: Exception) {
                // Fall through to the share sheet.
            }
        }
        return shareGuestDetails(context, booking, unitsById)
    }

    private fun shareGuestDetails(
        context: Context,
        booking: BookingEntity,
        unitsById: Map<Long, io.github.madebymaybe.homestaydiary.data.UnitEntity>
    ): Boolean {
        val guest = UiFormat.guestName(booking)
        val room = UiFormat.unitName(booking.unitId, unitsById)
        val nights = io.github.madebymaybe.homestaydiary.domain.StayMath.nights(booking.checkInEpochDay, booking.checkOutEpochDay)
        val text = buildString {
            append("Hello $guest, this is about your stay in $room from ")
            append(UiFormat.dayMonthYear(booking.checkInEpochDay)).append(" to ")
            append(UiFormat.dayMonthYear(booking.checkOutEpochDay)).append(" (")
            append(UiFormat.nightsText(nights)).append(").")
            if (booking.phone.isNotBlank()) append(" Phone: ${booking.phone}")
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return try {
            context.startActivity(Intent.createChooser(send, "Share guest details"))
            true
        } catch (_: Exception) {
            false
        }
    }
}
