package io.github.inductiveautomation.kindling.log

import io.github.inductiveautomation.kindling.core.Kindling.Preferences.General.DefaultEncoding
import io.github.inductiveautomation.kindling.core.Kindling.Preferences.General.TimestampPattern
import io.github.inductiveautomation.kindling.core.ToolOpeningException
import io.github.inductiveautomation.kindling.log.WrapperLogEvent.Companion.STDOUT
import io.github.inductiveautomation.kindling.utils.getValue
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.io.path.useLines

/**
 * The plain-text log formats Kindling can read. A file's format is chosen by the first entry that [supports]
 * the file's first non-blank line; the line patterns are mutually exclusive, so entry order does not matter.
 */
internal enum class LogFormat {
    /**
     * Output written by the Tanuki service wrapper, e.g.:
     * ```
     * INFO   | jvm 1    | 2021/03/14 08:49:25 | I [t.h.q.PartitionManager        ] [07:49:25]: message
     * ```
     */
    Wrapper {
        private val timeFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss").withZone(ZoneId.systemDefault())
        private val linePattern = "(?:^[^|]+\\|)?(?<prefix>[^|]+)\\|(?<timestamp>[^|]+)\\|(?: (?<level>[TDIWE]) \\[(?<logger>[^]]++)] \\[(?<time>[^]]++)]: (?<message>.*)| (?<stack>.*))$".toRegex()

        override fun supports(firstLine: String): Boolean = linePattern.matches(firstLine)

        override fun parse(lines: Sequence<String>): List<WrapperLogEvent> {
            val events = mutableListOf<WrapperLogEvent>()
            val currentStack = mutableListOf<String>()
            var partialEvent: WrapperLogEvent? = null
            var lastEventTimestamp: Instant? = null

            fun WrapperLogEvent.flush() {
                // flush our previously built event
                events += this.copy(stacktrace = currentStack.toList())
                currentStack.clear()
                partialEvent = null
            }

            for (line in lines) {
                if (line.isBlank()) {
                    continue
                }

                val match = linePattern.matchEntire(line)
                if (match != null) {
                    val timestamp by match.groups
                    val time = try {
                        timeFormat.parse(timestamp.value.trim(), Instant::from)
                    } catch (_: DateTimeParseException) {
                        if (events.isEmpty()) {
                            throw IllegalArgumentException("Error parsing wrapper log file; unexpected content format on first line:\n$line")
                        }
                        continue
                    }

                    // we hit an actual logged event
                    if (match.groups["level"] != null) {
                        partialEvent?.flush()

                        // now build up a new partial (the next line(s) may have stacktrace)
                        val level by match.groups
                        val logger by match.groups
                        val message by match.groups
                        lastEventTimestamp = time
                        partialEvent = WrapperLogEvent(
                            timestamp = time,
                            message = message.value.trim(),
                            logger = logger.value.trim(),
                            level = Level.valueOf(level.value.single()),
                        )
                    } else {
                        val stack by match.groups

                        if (lastEventTimestamp == time) {
                            // same timestamp - must be attached stacktrace
                            currentStack += stack.value
                        } else {
                            partialEvent?.flush()
                            // different timestamp, but doesn't match our regex - just try to display it in a useful way
                            events += WrapperLogEvent(
                                timestamp = time,
                                message = stack.value,
                                logger = match.groups["prefix"]?.value?.trim()?.takeIf { it == "wrapper" } ?: STDOUT,
                                level = Level.INFO,
                            )
                        }
                    }
                } else {
                    if (events.isEmpty()) {
                        throw IllegalArgumentException("Error parsing wrapper log file; unexpected content format on first line:\n$line")
                    }
                    continue
                }
            }
            partialEvent?.flush()
            return events
        }
    },

    /**
     * Raw Logback console output, without wrapper columns, using the [TimestampPattern] preference, e.g.:
     * ```
     * I [t.h.q.PartitionManager        ] [2024/12/08 09:54:56.789]: message
     * ```
     */
    Logback {
        private val linePattern = """^(?<level>[TDIWE]) \[(?<logger>[^]]++)] \[(?<timestamp>[^]]++)]: (?<message>.*)$""".toRegex()

        override fun supports(firstLine: String): Boolean = linePattern.matches(firstLine)

        override fun parse(lines: Sequence<String>): List<WrapperLogEvent> {
            val pattern = TimestampPattern.currentValue
            // The preference first, then the current and previous defaults, so older files still open.
            val formats = listOf(pattern, TimestampPattern.default, "yyyy/MM/dd HH:mm:ss")
                .distinct()
                .mapNotNull { runCatching { DateTimeFormatter.ofPattern(it).withZone(ZoneId.systemDefault()) }.getOrNull() }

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

                val match = linePattern.matchEntire(line)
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
                val time = formats.firstNotNullOfOrNull { format ->
                    runCatching { format.parse(timestamp, Instant::from) }.getOrNull()
                }
                if (time == null) {
                    if (events.isEmpty()) {
                        val matchesWithoutDate = runCatching { DateTimeFormatter.ofPattern(pattern).parse(timestamp) }.isSuccess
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
    },
    ;

    /**
     * True if this format can parse a file whose first non-blank line is [firstLine].
     */
    abstract fun supports(firstLine: String): Boolean

    abstract fun parse(lines: Sequence<String>): List<WrapperLogEvent>

    companion object {
        /**
         * Reads [path] once, choosing a [LogFormat] from its first non-blank line.
         *
         * @throws ToolOpeningException if no format supports the file.
         */
        fun parse(path: Path): LogFile<WrapperLogEvent> = path.useLines(DefaultEncoding.currentValue) { lines ->
            val nonBlank = lines.filter(String::isNotBlank).iterator()
            if (!nonBlank.hasNext()) return@useLines LogFile(emptyList())

            val firstLine = nonBlank.next()
            val format = entries.find { it.supports(firstLine) }
                ?: throw ToolOpeningException("Unrecognized log format; first line:\n$firstLine")

            LogFile(format.parse(sequenceOf(firstLine) + nonBlank.asSequence()))
        }
    }
}
