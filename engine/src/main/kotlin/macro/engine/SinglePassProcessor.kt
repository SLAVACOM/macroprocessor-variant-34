package macro.engine

/** Раскрывает макросы за один последовательный проход с предварительным объявлением. */
class SinglePassProcessor : Processor {
    /** Создаёт новый сеанс с отдельными таблицами и результатом. */
    override fun newSession(): ProcessingSession = Session()
}

/** Хранит определения и состояние исполнения одного запуска. */
private class Session : ProcessingSession {
    /** Таблица определений, индексированная нормализованным именем. */
    private val macros = mutableMapOf<String, Definition>()

    /** Имена из заголовков MACRO для диагностики. Регистрация по-прежнему выполняется по ходу прохода. */
    private var declaredMacros = emptySet<String>()

    /** Исполнитель директив и генератор результата текущего запуска. */
    private val expansion = Expansion()

    /** Номер текущего прохода, начиная с единицы. */
    override val pass = 1

    /** Возвращает накопленный вывод со строками, разделёнными LF. */
    override fun result() = expansion.result()

    /** Возвращает снимок таблицы определений в порядке регистрации. */
    override fun definitions() =
        macros.map { (name, macro) ->
            val header = (listOf(name, "MACRO") + macro.params.map { (k, v) -> "$k=$v" }).joinToString(" ")
            DefinitionSnapshot(header, macro.body.map { it.code }.ifEmpty { listOf("") })
        }

    /** Возвращает снимок текущих значений глобальных переменных. */
    override fun globals() = expansion.globals()

    /**
     * Продвигает один проход по исходнику и раскрывает вызовы после регистрации определений.
     *
     * @param source полный исходный текст программы.
     * @return события чтения определений, команд и раскрываемых строк.
     */
    override fun steps(source: String): Sequence<ProcessingEvent> =
        sequence {
            val lines = readLines(source)
            expansion.reserveSourceLabels(lines)
            declaredMacros =
                lines
                    .asSequence()
                    .filter { it.isDefinition }
                    .map { it.op }
                    .filter { identifier.matches(it) && it !in directives && it !in instructions }
                    .toSet()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.isDefinition) {
                    i = define(lines, i)
                    yield(DefinitionRegistered(line.number))
                } else {
                    val macro = macros[line.op]
                    if (macro == null && line.op in declaredMacros) {
                        line.fail("Макрос ${line.op} должен быть определён до вызова")
                    }
                    yieldAll(expansion.process(line, macro))
                    i++
                }
            }
        }

    /**
     * Регистрирует определение, начинающееся на позиции [start].
     *
     * @param lines нормализованные строки программы.
     * @param start индекс строки заголовка в [lines].
     * @return индекс первой строки после соответствующего MEND.
     * @throws IllegalStateException если заголовок или тело содержат ошибку.
     */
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
                macros[name] = Definition(params, body, declaredMacros)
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
