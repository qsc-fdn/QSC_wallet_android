package org.qsc.wallet.ui

import org.qsc.wallet.ui.i18n.EnglishTexts
import org.qsc.wallet.ui.i18n.Texts
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

const val SHOR_PER_QSC = 1_000_000_000L

fun formatQsc(shor: Long): String {
    val value = BigDecimal.valueOf(shor).movePointLeft(9)
    return value.setScale(9, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
}

fun formatQscGrouped(shor: Long): String {
    val text = formatQsc(shor)
    val parts = text.split('.')
    val whole = parts[0].reversed().chunked(3).joinToString(",").reversed()
    return if (parts.size > 1) "$whole.${parts[1]}" else whole
}

/** Returns shor, or null if the text is not an exact QSC amount. */
fun parseQsc(text: String): Long? {
    val clean = text.trim().replace(",", "")
    if (clean.isEmpty()) return null
    return try {
        val value = BigDecimal(clean)
        if (value.signum() < 0) return null
        if (value.scale() > 9) return null
        value.movePointRight(9).setScale(0, RoundingMode.UNNECESSARY).longValueExact()
    } catch (_: ArithmeticException) {
        null
    } catch (_: NumberFormatException) {
        null
    }
}

fun formatTimestamp(seconds: Long, texts: Texts = EnglishTexts): String {
    if (seconds <= 0) return ""
    val instant = Instant.ofEpochSecond(seconds)
    val now = Instant.now()
    val minutes = ChronoUnit.MINUTES.between(instant, now)
    return when {
        minutes < 1 -> texts.get("just now")
        minutes < 60 -> texts.get("%d min ago", minutes)
        minutes < 60 * 24 -> texts.get("%d h ago", minutes / 60)
        minutes < 60 * 24 * 7 -> texts.get("%d d ago", minutes / (60 * 24))
        else -> DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault()).format(instant)
    }
}
