package macro.engine

/** Фрагмент вывода. Имя локальной метки разделяют её определение и все ссылки. */
internal sealed interface OutputPart {
    val text: String
}

internal class Plain(
    override val text: String,
) : OutputPart

/** Идентичность метки сохраняется и при смене её печатного имени. */
internal class LocalLabel(
    val base: String,
) : OutputPart {
    override var text = base
    var suffix = 0
    var defined = false
}

/** Разрешает совпадения имён по мере поступления команд. */
internal class LabelAllocator {
    private val reserved = mutableSetOf<String>()
    private val assigned = mutableMapOf<String, LocalLabel>()
    private var nextExpansion = 0

    /** Приоритет имеет внешнее имя. Меняется только объект занятой локальной метки. */
    fun reserve(name: String) {
        if (reserved.add(name)) assigned.remove(name)?.let(::place)
    }

    private fun place(label: LocalLabel) {
        while (label.text in reserved || label.text in assigned) {
            label.suffix++
            label.text = "${label.base}_${label.suffix}"
        }
        assigned[label.text] = label
    }

    private fun allocate(base: String) = LocalLabel(base).also(::place)

    /** Имена тела уже собраны при чтении определения. */
    fun forExpansion(
        macroName: String,
        names: Set<String>,
    ): ExpansionLabels {
        val index = nextExpansion++
        val current = names.associateWithTo(mutableMapOf()) { allocate("${it}_${macroName}_$index") }
        return ExpansionLabels(current, ::allocate)
    }
}

/**
 * Управляет именами меток в текущем раскрытии и вложенных циклах.
 *
 * @property current действующие соответствия исходных и выходных имён.
 * @property allocate функция резервирования нового имени в сеансе.
 */
internal class ExpansionLabels(
    private val current: MutableMap<String, LocalLabel>,
    private val allocate: (String) -> LocalLabel,
) {
    /** Действующие соответствия, используемые при формировании выходной строки. */
    val names: Map<String, LocalLabel> get() = current

    /** Исходные соответствия для восстановления после каждого активного WHILE. */
    private val initialByLoop = mutableMapOf<Int, Map<String, LocalLabel>>()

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
            for ((name, base) in initial) current[name] = allocate(base.text)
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
