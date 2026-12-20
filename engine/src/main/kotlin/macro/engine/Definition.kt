package macro.engine

/** Мнемоники и директивы ассемблера, разрешённые в выходном тексте. */
internal val instructions =
    setOf(
        "ADD",
        "SUB",
        "MUL",
        "DIV",
        "JMP",
        "JZ",
        "JNZ",
        "MOV",
        "LOAD",
        "STORE",
        "NOP",
        "END",
        "START",
        "BYTE",
        "WORD",
        "RESB",
        "RESW",
        "PUSH",
        "POP",
        "RET",
        "CALL",
        "LOADR1",
        "LOADR2",
        "SAVER1",
        "SAVER2",
    )

/** Зарезервированные слова, которые нельзя использовать как имена макросов. */
internal val directives = setOf("IF", "ELSE", "ENDIF", "WHILE", "ENDW", "VAR", "SET", "INC", "DEC", "AIF", "AGO", "MEND", "MACRO")

/**
 * Отклоняет директивы, которые не входят в язык этого варианта.
 *
 * @param line строка программы с возможной меткой.
 * @throws IllegalStateException если директива запрещена.
 */
internal fun checkForbiddenDirective(line: Line) {
    when (line.mnemonic) {
        "AIF", "AGO" -> line.fail("Директива ${line.mnemonic} запрещена в варианте 34")
    }
}

/** Директивы макроязыка, допустимые внутри тела для этого варианта. */
private val bodyDirectives = setOf("IF", "ELSE", "ENDIF", "WHILE", "ENDW", "VAR", "SET", "INC", "DEC")

/** Собирается построчно. Доступ для вызовов открывается после проверки MEND. */
internal class Definition(
    val header: Line,
) {
    val params = bindings(header, header.words.drop(2))
    val body = mutableListOf<Line>()
    val jumps = mutableMapOf<Int, Int>()
    val labelNames = mutableSetOf<String>()
    val loopLabelNames = mutableMapOf<Int, MutableList<String>>()
    private val stack = mutableListOf<Int>()

    /** Проверяет текущую строку и сразу связывает очередную границу блока. */
    fun append(line: Line) {
        if (line.isDefinition) line.fail("Вложенное определение запрещено")
        val i = body.size
        val command = line.mnemonic
        checkForbiddenDirective(line)
        if (command !in instructions && command !in bodyDirectives) {
            if (identifier.matches(command) && command !in directives) {
                line.fail("Вызов макроса $command внутри тела запрещён")
            }
            line.fail("Неизвестная команда $command в теле макроса")
        }
        if (command in bodyDirectives && line.label != null) line.fail("Метка перед директивой запрещена")
        if (line.op in setOf("ELSE", "ENDIF", "ENDW") && line.code != line.op) {
            line.fail("Лишний операнд директивы " + line.op)
        }
        line.label?.let { name ->
            if (!labelNames.add(name)) line.fail("Повтор метки")
            for (start in stack) loopLabelNames[start]?.add(name)
        }
        when (line.op) {
            "IF", "WHILE" -> {
                stack.add(i)
                if (line.op == "WHILE") loopLabelNames[i] = mutableListOf()
            }

            "ELSE", "ENDIF", "ENDW" -> {
                val start = stack.removeLastOrNull() ?: line.fail("Лишний конец блока")
                val expected =
                    when (line.op) {
                        "ELSE" -> setOf("IF")
                        "ENDIF" -> setOf("IF", "ELSE")
                        else -> setOf("WHILE")
                    }
                if (body[start].op !in expected) line.fail("Нарушена вложенность")
                jumps[start] = i
                if (line.op == "ELSE") stack.add(i)
                if (line.op == "ENDW") jumps[i] = start
            }
        }
        body.add(line)
    }

    /** На MEND достаточно проверить вершину стека. */
    fun finish() {
        if (stack.isNotEmpty()) body[stack.last()].fail("Незакрытый блок")
    }
}
