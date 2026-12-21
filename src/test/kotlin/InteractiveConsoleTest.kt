import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InteractiveConsoleTest {
    private val dir = createTempDirectory("macro console").toFile()
    private val input = File(dir, "in file.asm")
    private val output = File(dir, "out file.asm")
    private val log = ByteArrayOutputStream()

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun console(
        source: File? = input,
        read: () -> String?,
    ) = InteractiveConsole(createProcessor(), source, output, PrintStream(log, true, Charsets.UTF_8), read)

    private fun runCommands(
        vararg commands: String,
        source: File? = input,
    ): Boolean {
        val it = commands.iterator()
        return console(source) { if (it.hasNext()) it.next() else null }.run()
    }

    private fun text() = log.toString(Charsets.UTF_8).replace("\r\n", "\n")

    @Test
    fun stepDoesNotReadAheadAndFinishContinues() {
        input.writeText("; comment\nM MACRO\nINC I\nMEND\nVAR I 0\nM\nADD \$I 1\n")
        assertTrue(runCommands("1", "1", "9", "1", "9", "6", "1", "1", "5", "1", "5", "2", "4", "0"))
        val trace = text()
        assertContains(trace, "Нет зарегистрированных макросов.")
        assertContains(trace, "Строка 4: MEND")
        assertContains(trace, "M  Начало: 2  Длина: 1")
        assertContains(trace, "M MACRO\n  INC I\nMEND")
        assertContains(trace, "I = 0")
        assertContains(trace, "I = 1")
        assertContains(trace, "ADD 1 1")
        assertFalse(output.exists())
    }

    @Test
    fun failedExpansionCannotOverwriteAndRestartReloadsSource() {
        input.writeText("NOP\nINC MISSING")
        output.writeText("old")
        val commands = listOf("1", "4", "1", "7", "8", "4", "7", "да", "0").iterator()
        assertTrue(
            console {
                val command = commands.next()
                if (command == "8") {
                    assertEquals("old", output.readText())
                    input.writeText("ADD 2 3")
                }
                command
            }.run(),
        )
        assertContains(text(), "Строка 2: Необъявленная переменная")
        assertContains(text(), "Результат пока пуст.")
        assertEquals("ADD 2 3\n", output.readText())
    }

    @Test
    fun saveFinishesAndAsksBeforeOverwrite() {
        assertTrue(runCommands("1", "7", source = null))
        assertEquals(File("examples/result.asm").readText().replace("\r\n", "\n"), output.readText())
        output.writeText("keep")
        assertTrue(runCommands("7", "нет", "0", source = null))
        assertEquals("keep", output.readText())
        assertFailsWith<IllegalArgumentException> { runCommands("7", source = output) }
    }

    @Test
    fun emptyBodyAndDelayedError() {
        input.writeText("M MACRO\nMEND\nBYTE C'x")
        assertTrue(runCommands("3", "1", "1", "9"))
        assertContains(text(), "3  BYTE C'x")
        assertContains(text(), "M  Начало: 1  Длина: 0")
        assertFalse(runCommands("2", "7", "0"))
        assertFalse(output.exists())
    }
}
