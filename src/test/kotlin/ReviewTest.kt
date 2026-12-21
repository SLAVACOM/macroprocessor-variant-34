import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ReviewTest {
    private val processor = createProcessor()

    @Test
    fun unknownUnusedArgumentFailsBeforeAnyBodySideEffects() {
        val session = processor.newSession()
        val steps = session.steps("VAR I 1\nM MACRO X=\nINC I\nNOP\nMEND\nM X=\$BAD")
        val error = assertFailsWith<IllegalStateException> { steps.toList() }
        assertContains(error.message.orEmpty(), "Строка 6: Неизвестное имя BAD")
        assertEquals(1, session.globals().single().value)
        assertEquals("", session.result())
    }

    @Test
    fun callerValueIsFrozenUntilNextCall() {
        val source = "VAR I 2\nM MACRO N=\$I\nINC I\nWORD \$N\nMEND\nM N=\$I\nM"
        assertEquals("WORD 2\nWORD 3", processor.process(source))
    }

    @Test
    fun snapshotDistinguishesUninitializedFromZero() {
        val session = processor.newSession()
        val steps = session.steps("VAR I\nSET I 0\nWORD \$I").iterator()
        steps.next()
        assertNull(session.globals().single().value)
        steps.next()
        assertEquals(0, session.globals().single().value)
        steps.next()
        assertEquals("WORD 0", session.result())
    }

    @Test
    fun malformedConditionStopsInputBeforeMend() {
        val session = processor.newSession()
        val lines =
            sequence {
                yield("M MACRO")
                yield("IF 0=1")
                yield("WHILE X===2")
                throw AssertionError("прочитана лишняя строка")
            }
        val error = assertFailsWith<IllegalStateException> { session.steps(lines.iterator()).toList() }
        assertContains(error.message.orEmpty(), "Строка 3: Ошибка сравнения")
        assertEquals(emptyList(), session.definitions())
    }

    @Test
    fun skippedBranchDoesNotReadVariables() {
        assertEquals("NOP", processor.process("VAR I\nM MACRO\nIF 0=1\nIF \$I<\$Z\nENDIF\nENDIF\nNOP\nMEND\nM"))
    }

    @Test
    fun verifyByteLiteralsBeforeAppendingTheLine() {
        val session = processor.newSession()
        val steps = session.steps("M MACRO V=\nBYTE 'ok', \$V\nMEND\nM V=X'00'\nM V=X'Z'")
        val error = assertFailsWith<IllegalStateException> { steps.toList() }
        assertContains(error.message.orEmpty(), "Строка 2: Ожидается литерал BYTE")
        assertEquals("BYTE 'ok', X'00'", session.result())
    }
}
