import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class KeywordParameterTest {
    private val processor = createProcessor()
    private val definition = "M MACRO N= K=2\nADD \$N \$K\nMEND\n"

    @Test
    fun namedArgumentsCanMixRequiredKeysAndDefaults() {
        assertEquals("ADD 0 2\nADD 5 3", processor.process(definition + "M N=0\nM K=3 N=5"))
    }

    @Test
    fun missingArgumentFailsAtCallBeforeBodyRuns() {
        val session = processor.newSession()
        val steps = session.steps(definition + "M N=1\nM").iterator()
        repeat(3) { steps.next() }
        assertEquals("M MACRO N= K=2", session.definitions().single().header)
        val error = assertFailsWith<IllegalStateException> { steps.forEach { } }
        assertContains(error.message.orEmpty(), "Строка 5: Не задан обязательный параметр N")
        assertEquals("ADD 1 2", session.result())
    }

    @Test
    fun explicitEmptyArgumentDoesNotUseDefault() {
        val error = assertFailsWith<IllegalStateException> { processor.process(definition + "M N=4 K=") }
        assertContains(error.message.orEmpty(), "Строка 4: При вызове укажите значение параметра K")
    }
}
