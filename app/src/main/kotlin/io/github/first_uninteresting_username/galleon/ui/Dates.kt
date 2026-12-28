package io.github.first_uninteresting_username.galleon.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.first_uninteresting_username.galleon.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "Today", "Yesterday" or a date, which has a year unless it is this one. */
@Composable
fun dayLabel(date: LocalDate): String {
    val today = LocalDate.now()
    val locale = LocalConfiguration.current.locales[0]
    val formatted = remember(date, today, locale) {
        val skeleton = if (date.year == today.year) "EEEdMMMM" else "EEEdMMMMyyyy"
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
            .format(date)
    }
    return when (date) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> formatted
    }
}

/** A month, which has a year unless it is this one or [withYear] asks for it. */
@Composable
fun monthLabel(date: LocalDate, withYear: Boolean = date.year != LocalDate.now().year): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(date.year, date.month, withYear, locale) {
        val skeleton = if (withYear) "LLLLyyyy" else "LLLL"
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
            .format(date)
    }
}

@Composable
fun timeLabel(millis: Long): String {
    val context = LocalContext.current
    return remember(millis, context) {
        DateFormat.getTimeFormat(context).format(millis)
    }
}

fun formatDateTime(context: Context, millis: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(context.resources.configuration.locales[0])
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

@Composable
fun dateTimeLabel(millis: Long): String {
    val context = LocalContext.current
    return remember(millis, context) { formatDateTime(context, millis) }
}
