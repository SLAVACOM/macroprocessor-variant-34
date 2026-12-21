import macro.engine.DefinitionRegistered
import macro.engine.ProcessingSession
import macro.engine.Processor
import java.io.File
import java.io.IOException
import java.io.PrintStream

private const val MENU = """1  Следующий шаг                  2  Выполнить до конца
3  Исходный код                   4  Результат раскрытия
5  Глобальные переменные          6  Таблица макроопределений
7  Завершить и сохранить          8  Заново (перечитать файл)
9  Таблица имён макросов          0  Выход"""

/** Один снимок входа для просмотра строк и один ленивый проход движка по нему. */
private class ConsoleSession(
    processor: Processor,
    val lines: List<String>,
) {
    val session = processor.newSession()
    private val steps = session.steps(lines.iterator()).iterator()
    var failure: String? = null
        private set

    /** Вызов hasNext сам продвигает движок, поэтому после одного события сразу возвращаемся в меню. */
    fun advance(
        single: Boolean,
        out: PrintStream,
    ): Boolean {
        if (failure == null) {
            try {
                while (steps.hasNext()) {
                    val event = steps.next()
                    if (single) {
                        val number = event.sourceLine
                        out.println("Строка $number: ${lines[number - 1]}")
                        if (event is DefinitionRegistered) out.println("Макрос зарегистрирован.")
                        return false
                    }
                }
                return true
            } catch (e: IllegalStateException) {
                failure = e.message ?: "Ошибка макрообработки"
            }
        }
        out.println("$failure\nИсправьте исходник и выберите 8 для перезапуска.")
        return false
    }
}

/** Консоль варианта 34. Команды просмотра не запрашивают следующее событие. */
internal class InteractiveConsole(
    private val processor: Processor,
    private val input: File?,
    private val output: File,
    private val out: PrintStream = System.out,
    private val read: () -> String? = ::readlnOrNull,
) {
    private fun load(): ConsoleSession {
        val lines =
            input?.readLines() ?: checkNotNull(javaClass.getResourceAsStream("/demo.asm")).bufferedReader().use { it.readLines() }
        out.println("Источник: ${input?.path ?: "встроенный пример demo.asm"} (${lines.size} строк)")
        out.println("Файл результата: ${output.absolutePath}")
        return ConsoleSession(processor, lines)
    }

    private fun ask(prompt: String): String? {
        out.print(prompt)
        out.flush()
        return read()?.trim()
    }

    private fun save(result: String) {
        checkDestination(input, output)
        if (output.exists() && ask("Заменить ${output.path}? [д/Н] ")?.lowercase() !in setOf("д", "да", "y", "yes")) {
            out.println("Сохранение отменено.")
            return
        }
        output.writeText(result + "\n")
        out.println("Результат сохранён: ${output.absolutePath}")
    }

    private fun printMacros(
        session: ProcessingSession,
        namesOnly: Boolean,
    ) {
        val definitions = session.definitions()
        if (definitions.isEmpty()) out.println("Нет зарегистрированных макросов.")
        for (macro in definitions) {
            if (namesOnly) {
                val name = macro.header.substringBefore(' ')
                out.println("$name  Начало: ${macro.sourceLine}  Длина: ${macro.body.size}")
            } else {
                out.println(macro.header)
                macro.body.forEach { out.println("  $it") }
                out.println("MEND")
            }
        }
    }

    private fun printVariables(session: ProcessingSession) {
        val variables = session.globals()
        if (variables.isEmpty()) out.println("Переменных пока нет.")
        for (variable in variables) out.println("${variable.name} = ${variable.value}")
    }

    /** Возвращает false при выходе из сеанса с неисправленной ошибкой. */
    fun run(): Boolean {
        checkDestination(input, output)
        out.println("Макропроцессор 34 — интерактивная консоль")
        var current = load()
        out.println(MENU)
        var fileError = false
        while (true) {
            val session = current.session
            val command = ask("Команда (0–9, ? — меню) > ")
            try {
                when (command) {
                    null, "0" -> {
                        return current.failure == null && !fileError
                    }

                    "1", "2" -> {
                        if (current.advance(single = command == "1", out = out)) {
                            out.println("Обработка завершена. 4 — результат, 7 — сохранить.")
                        }
                    }

                    "3" -> {
                        current.lines.forEachIndexed { index, text -> out.println("${index + 1}  $text") }
                    }

                    "4" -> {
                        out.println(session.result().ifEmpty { "Результат пока пуст." })
                    }

                    "5" -> {
                        printVariables(session)
                    }

                    "6", "9" -> {
                        printMacros(session, namesOnly = command == "9")
                    }

                    "7" -> {
                        if (current.advance(single = false, out = out)) {
                            save(session.result())
                            fileError = false
                        }
                    }

                    "8" -> {
                        current = load()
                        fileError = false
                    }

                    "?" -> {
                        out.println(MENU)
                    }

                    else -> {
                        out.println("Неизвестная команда. Введите цифру от 0 до 9 или ?.")
                    }
                }
            } catch (e: IOException) {
                fileError = true
                out.println("Ошибка файла: ${e.message}")
            } catch (e: IllegalArgumentException) {
                fileError = true
                out.println(e.message)
            }
        }
    }
}
