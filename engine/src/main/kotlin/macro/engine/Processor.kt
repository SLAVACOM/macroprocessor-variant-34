package macro.engine

/** Полное раскрытие исходного текста. */
interface BatchProcessor {
    /**
     * Раскрывает макросы и возвращает результирующий текст.
     *
     * @param source исходный текст программы.
     * @throws IllegalStateException если исходник содержит ошибку.
     */
    fun process(source: String): String = process(source.lineSequence().iterator())

    /** Последовательно читает строки из одноразового источника. */
    fun process(lines: Iterator<String>): String
}

/** Движок, предоставляющий также пошаговую обработку. */
interface Processor : BatchProcessor {
    /** Создаёт независимый сеанс с пустыми таблицами и выходом. */
    fun newSession(): ProcessingSession

    /**
     * Создаёт сеанс и полностью исчерпывает его последовательность событий.
     *
     * @param lines входные строки в порядке поступления.
     * @return результат одного прохода.
     * @throws IllegalStateException если исходник содержит ошибку.
     */
    override fun process(lines: Iterator<String>): String {
        val session = newSession()
        session.steps(lines).forEach { }
        return session.result()
    }
}

/**
 * Промежуточное состояние одного запуска. Вызовы и итерация событий должны
 * выполняться последовательно. Снимки таблиц отражают последний выполненный шаг.
 */
interface ProcessingSession {
    /** Номер текущего прохода, начиная с единицы. */
    val pass: Int

    /**
     * Лениво выполняет программу по шагам и обновляет состояние сеанса.
     *
     * @param source текст из редактора.
     * @return последовательность событий одного запуска.
     */
    fun steps(source: String): Sequence<ProcessingEvent> = steps(source.lineSequence().iterator())

    /** Читает очередную строку только после обработки текущей. */
    fun steps(lines: Iterator<String>): Sequence<ProcessingEvent>

    /** Возвращает накопленный вывод со строками, разделёнными LF. */
    fun result(): String

    /** Возвращает снимок таблицы определений в порядке регистрации. */
    fun definitions(): List<DefinitionSnapshot>

    /** Возвращает снимок текущих значений глобальных переменных. */
    fun globals(): List<VariableSnapshot>
}

/** Событие макрообработки, привязанное к исходной строке. */
sealed interface ProcessingEvent {
    /** Номер строки с единицы. */
    val sourceLine: Int
}

/**
 * Обработана очередная строка программы или раскрываемого тела.
 *
 * @property sourceLine номер строки в исходнике, начиная с единицы.
 */
data class LineProcessed(
    override val sourceLine: Int,
) : ProcessingEvent

/**
 * Определение добавлено в таблицу макросов.
 *
 * @property sourceLine номер строки MEND, начиная с единицы.
 */
data class DefinitionRegistered(
    override val sourceLine: Int,
) : ProcessingEvent

/**
 * Снимок одного зарегистрированного макроса.
 *
 * @property header заголовок с именем и значениями параметров по умолчанию.
 * @property body строки тела для отображения в редакторе.
 * @property sourceLine номер строки MACRO в исходном тексте.
 */
data class DefinitionSnapshot(
    val header: String,
    val body: List<String>,
    val sourceLine: Int,
)

/**
 * Снимок глобальной переменной макропроцессора.
 *
 * @property name нормализованное имя.
 * @property value текущее целочисленное значение или null до присваивания.
 */
data class VariableSnapshot(
    val name: String,
    val value: Int?,
)
