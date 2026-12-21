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

/** Зарезервированные слова, которые нельзя использовать как имена макросов, переменных и параметров. */
internal val directives = setOf("IF", "ELSE", "ENDIF", "WHILE", "ENDW", "VAR", "SET", "INC", "DEC", "AIF", "AGO", "MEND", "MACRO")

internal val variableDirectives = setOf("VAR", "SET", "INC", "DEC")

internal fun Line.checkName(name: String) {
    if (!identifier.matches(name)) fail("Ошибка имени")
    if (name in directives || name in instructions) fail("Зарезервированное имя $name")
}

internal fun Line.checkVariable(params: Set<String>) {
    val arity =
        when (op) {
            "VAR" -> 2..3
            "SET" -> 3..3
            else -> 2..2
        }
    if (words.size !in arity) fail("Ошибка числа операндов")
    val name = words[1]
    checkName(name)
    if (name in params) fail("Имя переменной $name совпадает с параметром")
}

/** Проверка формы идёт при чтении тела, а вычисление операндов — только при исполнении. */
internal data class Comparison(
    val left: String,
    val operator: String,
    val right: String,
)

private const val OPERAND = """([+-]?[0-9]+|\x24?[A-Z_][A-Z_0-9]*)"""
private val condition = Regex("""$OPERAND\s*(<=|>=|==|!=|<>|=|<|>)\s*$OPERAND""")

private fun Line.comparison(): Comparison {
    val match = condition.matchEntire(command.removePrefix(op).trim()) ?: fail("Ошибка сравнения в $op")
    val (left, op, right) = match.destructured
    return Comparison(left, op, right)
}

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
    if (inMacro && (command == "END" || line.isStart)) {
        line.fail("Директива ${if (line.isStart) "START" else command} внутри макроса не поддерживается")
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
    val conditions = mutableMapOf<Int, Comparison>()
    val jumps = mutableMapOf<Int, Int>()
    val labelNames = mutableSetOf<String>()
    val loopLabelNames = mutableMapOf<Int, MutableList<String>>()
    private val stack = mutableListOf<Int>()

    /** Проверяет текущую строку и сразу связывает очередную границу блока. */
    fun append(line: Line) {
        if (line.isDefinition) line.fail("Вложенное определение макроса не поддерживается в варианте 34")
        val i = body.size
        checkStatement(line, inMacro = true)
        if (line.op in variableDirectives) line.checkVariable(params.keys)
        line.label?.let { name ->
            if (!labelNames.add(name)) line.fail("Повтор метки")
            for (start in stack) loopLabelNames[start]?.add(name)
        }
        when (line.op) {
            "IF", "WHILE" -> {
                conditions[i] = line.comparison()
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
