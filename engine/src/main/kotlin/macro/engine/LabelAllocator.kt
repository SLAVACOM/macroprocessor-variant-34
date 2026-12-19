package macro.engine

/** Резервирует исходные имена и выделяет уникальные имена меток на весь сеанс. */
internal class LabelAllocator {
    /** Исходные и уже выделенные имена, которые нельзя использовать повторно. */
    private val reservedLabels = mutableSetOf<String>()

    /** Порядковый номер следующего раскрытия, начиная с нуля. */
    private var nextExpansion = 0

    /** Все ссылки на автоматически созданную метку используют один объект имени. */
    private val generated = mutableMapOf<String, GeneratedLabel>()

    /** Сохраняет явную метку, при коллизии освобождает её имя без повторного чтения исходника. */
    fun reserveSourceLabel(name: String) {
        val label = generated.remove(name)
        if (label != null) {
            label.text.clear().append(uniqueLabel(label.base))
            generated[label.text.toString()] = label
        }
        reservedLabels.add(name)
    }

    private fun allocate(base: String): CharSequence {
        val name = uniqueLabel(base)
        val label = GeneratedLabel(base, StringBuilder(name))
        generated[name] = label
        return label.text
    }

    /**
     * Выделяет имена меток для очередного вызова макроса.
     *
     * @param macroName имя вызываемого макроса.
     * @param body строки его тела.
     * @return контекст локальных меток для раскрытия и его циклов.
     * @throws IllegalStateException если две строки тела объявляют одинаковую метку.
     */
    fun forExpansion(
        macroName: String,
        body: List<Line>,
    ): ExpansionLabels {
        val names = mutableMapOf<String, CharSequence>()
        for (line in body) {
            val name = line.label ?: continue
            if (name in names) line.fail("Повтор метки")
            names[name] = allocate("${name}_${macroName}_$nextExpansion")
        }
        nextExpansion++
        return ExpansionLabels(names, ::allocate)
    }

    /**
     * Выбирает и резервирует первое свободное имя, при необходимости с числовым суффиксом.
     *
     * @param base предпочтительное имя.
     * @return зарезервированное имя.
     */
    private fun uniqueLabel(base: String): String {
        var candidate = base
        var suffix = 1
        while (!reservedLabels.add(candidate)) candidate = "${base}_${suffix++}"
        return candidate
    }
}

private class GeneratedLabel(
    val base: String,
    val text: StringBuilder,
)

/**
 * Управляет именами меток в текущем раскрытии и вложенных циклах.
 *
 * @property current действующие соответствия исходных и выходных имён.
 * @property allocate функция резервирования нового имени в сеансе.
 */
internal class ExpansionLabels(
    private val current: MutableMap<String, CharSequence>,
    private val allocate: (String) -> CharSequence,
) {
    /** Действующие соответствия, используемые при формировании выходной строки. */
    val names: Map<String, CharSequence> get() = current

    /** Исходные соответствия для восстановления после каждого активного WHILE. */
    private val initialByLoop = mutableMapOf<Int, Map<String, CharSequence>>()

    /**
     * Сохраняет карту имён при входе и выделяет новые имена для повторных итераций.
     *
     * @param loop индекс WHILE в теле макроса.
     * @param labelNames исходные имена меток внутри блока.
     */
    fun enterLoop(
        loop: Int,
        labelNames: List<String>,
    ) {
        val initial = initialByLoop[loop]
        if (initial == null) {
            initialByLoop[loop] = labelNames.associateWith(current::getValue)
        } else {
            for ((name, base) in initial) current[name] = allocate(base.toString())
        }
    }

    /**
     * Восстанавливает имена, действовавшие до входа в цикл.
     *
     * @param loop индекс завершённого WHILE.
     */
    fun leaveLoop(loop: Int) {
        initialByLoop.remove(loop)?.let(current::putAll)
    }
}
