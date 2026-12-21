package macro.engine

/** Раскрывает макросы за один последовательный проход с регистрацией на MEND. */
class SinglePassProcessor : Processor {
    /** Создаёт новый сеанс с отдельными таблицами и результатом. */
    override fun newSession(): ProcessingSession = Session()
}

/** Хранит определения и состояние исполнения одного запуска. */
private class Session : ProcessingSession {
    /** Таблица определений, индексированная нормализованным именем. */
    private val macros = mutableMapOf<String, Definition>()

    private var started = false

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
            DefinitionSnapshot(header, macro.body.map { it.code }, macro.header.number)
        }

    /** Возвращает снимок текущих значений глобальных переменных. */
    override fun globals() = expansion.globals()

    /** Запрашивает одну строку и завершает её обработку до чтения следующей. */
    override fun steps(lines: Iterator<String>): Sequence<ProcessingEvent> =
        sequence<ProcessingEvent> {
            check(!started) { "Для нового запуска создайте новый сеанс" }
            started = true
            var active: Definition? = null
            var number = 0
            var ended = false
            var hasCode = false
            while (lines.hasNext()) {
                val line = parseLine(lines.next(), ++number) ?: continue
                if (ended) line.fail("Команды и определения после END не поддерживаются")
                if (active == null && line.isStart && hasCode) {
                    line.fail("START допустима только один раз в начале программы")
                }
                hasCode = true
                val current = active
                when {
                    current != null -> {
                        if (line.code == "MEND") {
                            current.finish()
                            macros[current.header.op] = current
                            active = null
                            yield(DefinitionRegistered(number))
                        } else {
                            current.append(line)
                            yield(LineProcessed(number))
                        }
                    }

                    line.isDefinition -> {
                        val name = line.op
                        if (name in directives || name in instructions) {
                            line.fail("Зарезервированное имя $name для макроса не поддерживается")
                        }
                        if (!identifier.matches(name) || name in macros) {
                            line.fail("Недопустимое или повторное имя макроса")
                        }
                        active = Definition(line)
                        expansion.checkParams(active, line)
                        yield(LineProcessed(number))
                    }

                    else -> {
                        checkStatement(line)
                        ended = line.mnemonic == "END"
                        val macro = if (line.isStart) null else macros[line.op]
                        if (macro == null && line.op !in directives && line.op !in instructions &&
                            identifier.matches(line.op) && !line.isStart
                        ) {
                            line.fail("Макрос ${line.op} должен быть определён до вызова")
                        }
                        yieldAll(expansion.process(line, macro))
                    }
                }
            }
            active?.header?.fail("Отсутствует MEND")
        }.constrainOnce()
}
