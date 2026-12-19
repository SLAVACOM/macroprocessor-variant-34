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

/** Проверяет каждую команду при чтении, включая неисполняемые ветви и невызванные макросы. */
internal fun checkStatement(
    line: Line,
    inMacro: Boolean = false,
) {
    val command = line.mnemonic
    when (command) {
        "AIF", "AGO" -> line.fail("Директива $command не поддерживается в варианте 34")
        "MACRO", "MEND" -> line.fail("Директива $command в этом месте не поддерживается")
    }
    if (inMacro && (command == "END" || command == "START")) {
        line.fail("Директива $command внутри макроса не поддерживается")
    }
    if (line.label != null && command in directives) {
        line.fail("Метка перед $command не поддерживается")
    }
    if (command in controlDirectives && !inMacro) {
        line.fail("Директива $command вне макроса не поддерживается")
    }
    if (command in blockTerminators && line.words.size != 1) {
        line.fail("Операнды $command не поддерживаются")
    }
    if (command !in instructions && command !in directives) {
        if (inMacro) line.fail("Вызов макроса $command внутри тела не поддерживается")
        if (line.label != null) line.fail("Метка перед макровызовом не поддерживается")
    }
}

private val controlDirectives = setOf("IF", "ELSE", "ENDIF", "WHILE", "ENDW")
private val blockTerminators = setOf("ELSE", "ENDIF", "ENDW")

/**
 * Зарегистрированный макрос с проверенным телом и готовой картой переходов.
 *
 * @property params имена параметров и их значения по умолчанию.
 * @property body команды тела в исходном порядке.
 * @throws IllegalStateException если тело содержит недопустимую команду или блок.
 */
internal class Definition(
    val params: Map<String, String>,
    val body: List<Line>,
) {
    /** Карта переходов с индексами команд в теле. */
    val jumps = jumps(body)

    /** Имена меток внутри каждого WHILE, сгруппированные по индексу блока. */
    val loopLabelNames =
        jumps.filterKeys { body[it].op == "WHILE" }.mapValues { (start, end) ->
            body.subList(start + 1, end).mapNotNull { it.label }
        }
}

/**
 * Сопоставляет директивы управления с их границами с помощью стека.
 *
 * @param body строки тела в порядке исполнения.
 * @return переходы между индексами открывающих и завершающих директив.
 * @throws IllegalStateException при незакрытом блоке, лишней границе или нарушении вложенности.
 */
private fun jumps(body: List<Line>): Map<Int, Int> {
    val stack = mutableListOf<Int>()
    val links = mutableMapOf<Int, Int>()
    for ((i, line) in body.withIndex()) {
        when (line.op) {
            "IF", "WHILE" -> {
                stack.add(i)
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
                links[start] = i
                if (line.op == "ELSE") stack.add(i)
                if (line.op == "ENDW") links[i] = start
            }
        }
    }
    if (stack.isNotEmpty()) body[stack.last()].fail("Незакрытый блок")
    return links
}
