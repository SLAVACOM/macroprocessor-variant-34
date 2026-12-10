package macro.engine

/** Раскрывает макросы за один последовательный проход с предварительным объявлением. */
class SinglePassProcessor : Processor {
    override fun newSession(): ProcessingSession = Session()
}

private class Session : ProcessingSession {
    private val macros = mutableMapOf<String, Definition>()
    private val expansion = Expansion()

    override val pass = 1

    override fun result() = expansion.result()

    override fun definitions() =
        macros.map { (name, macro) ->
            val header = (listOf(name, "MACRO") + macro.params.map { (k, v) -> "$k=$v" }).joinToString(" ")
            DefinitionSnapshot(header, macro.body.map { it.code }.ifEmpty { listOf("") })
        }

    override fun globals() = expansion.globals()

    override fun steps(source: String): Sequence<ProcessingEvent> =
        sequence {
            val lines = readLines(source)
            expansion.reserveSourceLabels(lines)
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.isDefinition) {
                    i = define(lines, i)
                    yield(DefinitionRegistered(line.number))
                } else {
                    yieldAll(expansion.process(line, macros[line.op]))
                    i++
                }
            }
        }

    private fun define(
        lines: List<Line>,
        start: Int,
    ): Int {
        val header = lines[start]
        val name = header.op
        if (!identifier.matches(name) || name in macros || name in directives || name in instructions) {
            header.fail("Недопустимое или повторное имя макроса")
        }
        val params = bindings(header, header.words.drop(2))
        val body = mutableListOf<Line>()
        var i = start + 1
        while (i < lines.size) {
            val line = lines[i]
            if (line.code == "MEND") {
                if (name in macros) header.fail("Повторное определение")
                macros[name] = Definition(params, body)
                return i + 1
            }
            if (line.isDefinition) {
                line.fail("Вложенное определение запрещено")
            } else {
                body.add(line)
                i++
            }
        }
        header.fail("Отсутствует MEND")
    }
}
