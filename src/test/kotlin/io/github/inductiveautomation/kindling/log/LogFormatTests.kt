package io.github.inductiveautomation.kindling.log

import io.github.inductiveautomation.kindling.core.ToolOpeningException
import io.kotest.assertions.asClue
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempfile
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlin.io.path.writeText

class LogFormatTests :
    FunSpec(
        {
            fun parseFile(contents: String): List<WrapperLogEvent> {
                val file = tempfile().toPath().apply { writeText(contents.trimIndent()) }
                return LogFormat.parse(file).items
            }

            test("Wrapper lines select the Wrapper format") {
                parseFile(
                    """

                    INFO   | jvm 1    | 2021/03/14 08:49:25 | I [t.h.q.PartitionManager        ] [07:49:25]: Partition created
                    """,
                ).single().asClue { event ->
                    event.logger shouldBe "t.h.q.PartitionManager"
                    event.message shouldBe "Partition created"
                }
            }

            test("Raw Logback lines select the Logback format") {
                parseFile(
                    """
                    I [Foo                           ] [2024/12/08 09:54:56.789]: hello
                    E [Bar                           ] [2024/12/08 09:54:57.001]: boom
                    java.lang.RuntimeException: x
                    	at a.b.C(C.java:1)
                    """,
                ).asClue { events ->
                    events shouldHaveSize 2
                    events[0].timestamp.toEpochMilli() % 1000 shouldBe 789
                    events[1].level shouldBe Level.ERROR
                    events[1].stacktrace shouldHaveSize 2
                }
            }

            test("Logback format falls back to the previous default pattern") {
                LogFormat.Logback.parse(sequenceOf("I [Foo] [2024/12/08 09:54:56]: hello"))
                    .single().message shouldBe "hello"
            }

            test("Empty file parses to no events") {
                parseFile("\n\n").shouldBeEmpty()
            }

            test("Unrecognized first line is rejected") {
                shouldThrow<ToolOpeningException> { parseFile("garbage\nmore garbage") }
            }
        },
    )
