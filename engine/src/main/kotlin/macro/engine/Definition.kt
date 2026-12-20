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
        line.fail("Лишний операнд директивы $command")
    }
    if (command !in instructions && command !in directives) {
        if (inMacro) line.fail("Вызов макроса $command внутри тела не поддерживается")
        if (line.label != null) line.fail("Метка перед макровызовом не поддерживается")
    }
}

private val controlDirectives = setOf("IF", "ELSE", "ENDIF", "WHILE", "ENDW")
private val blockTerminators = setOf("ELSE", "ENDIF", "ENDW")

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
        if (line.isDefinition) line.fail("Вложенное определение макроса не поддерживается в варианте 34")
        val i = body.size
        checkStatement(line, inMacro = true)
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
