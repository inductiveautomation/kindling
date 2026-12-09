package io.github.inductiveautomation.kindling.log

import io.github.inductiveautomation.kindling.core.Kindling.Preferences.General.DefaultEncoding
import io.github.inductiveautomation.kindling.core.Kindling.Preferences.General.TimestampPattern
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.io.path.useLines

private val NUMERIC_TIMESTAMP =
    """(\d{4})\D(\d{1,2})\D(\d{1,2})\D+(\d{1,2})\D(\d{1,2})\D(\d{1,2})(?:\D(\d{1,3}))?""".toRegex()

/**
 * Parses [value] using [format], falling back to a lenient numeric `year month day hour minute second [millis]` match.
 */
private fun parseLogTimestamp(value: String, format: DateTimeFormatter?): Instant? {
    if (format != null) {
        runCatching { format.parse(value, Instant::from) }.getOrNull()?.let { return it }
    }

    val match = NUMERIC_TIMESTAMP.matchEntire(value) ?: return null
    val (year, month, day, hour, minute, second, millis) = match.destructured
    return runCatching {
        LocalDateTime.of(
            year.toInt(),
            month.toInt(),
            day.toInt(),
            hour.toInt(),
            minute.toInt(),
            second.toInt(),
            millis.ifEmpty { "0" }.padEnd(3, '0').toInt() * 1_000_000,
        ).atZone(ZoneId.systemDefault()).toInstant()
    }.getOrNull()
}

object LogbackLogParser {
    val EVENT_LINE =
        """^(?<level>[TDIWE]) \[(?<logger>[^]]++)] \[(?<timestamp>[^]]++)]: (?<message>.*)$""".toRegex()

    fun matches(path: Path): Boolean = path.useLines(DefaultEncoding.currentValue) { lines ->
        lines.firstOrNull(String::isNotBlank)?.let(EVENT_LINE::matches) == true
    }

    fun parseFile(path: Path): LogFile<WrapperLogEvent> = path.useLines(DefaultEncoding.currentValue) { lines ->
        LogFile(parse(lines))
    }

    fun parse(lines: Sequence<String>): List<WrapperLogEvent> {
        val pattern = TimestampPattern.currentValue
        val format = runCatching { DateTimeFormatter.ofPattern(pattern).withZone(ZoneId.systemDefault()) }.getOrNull()
        val events = mutableListOf<WrapperLogEvent>()
        val currentStack = mutableListOf<String>()
        var partialEvent: WrapperLogEvent? = null

        fun flush() {
            partialEvent?.let { events += it.copy(stacktrace = currentStack.toList()) }
            currentStack.clear()
            partialEvent = null
        }

        for (line in lines) {
            if (line.isBlank()) {
                continue
            }

            val match = EVENT_LINE.matchEntire(line)
            if (match == null) {
                if (partialEvent == null && events.isEmpty()) {
                    throw IllegalArgumentException(
                        "Error parsing log file; unexpected content format on first line:\n$line",
                    )
                }
                currentStack += line
                continue
            }

            val timestamp = match.groups["timestamp"]!!.value.trim()
            val time = parseLogTimestamp(timestamp, format)
            if (time == null) {
                if (events.isEmpty()) {
                    val matchesWithoutDate = format != null && runCatching { format.parse(timestamp) }.isSuccess
                    throw IllegalArgumentException(
                        if (matchesWithoutDate) {
                            "Error parsing log file; the timestamp \"$timestamp\" matches the Timestamp Pattern " +
                                "preference (\"$pattern\"), but does not contain a full date and time."
                        } else {
                            "Error parsing log file; unable to read the timestamp \"$timestamp\". " +
                                "Check the Timestamp Pattern preference (currently \"$pattern\")."
                        },
                    )
                }
                continue
            }

            flush()

            partialEvent = WrapperLogEvent(
                timestamp = time,
                message = match.groups["message"]!!.value.trim(),
                logger = match.groups["logger"]!!.value.trim(),
                level = Level.valueOf(match.groups["level"]!!.value.single()),
            )
        }
        flush()
        return events
    }
}
