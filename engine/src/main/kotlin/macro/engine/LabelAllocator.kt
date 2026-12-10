package macro.engine

/** Резервирует исходные имена и выделяет уникальные имена меток на весь сеанс. */
internal class LabelAllocator {
    private val reservedLabels = mutableSetOf<String>()
    private var nextExpansion = 0

    fun reserveSourceLabels(lines: List<Line>) {
        lines.mapNotNullTo(reservedLabels) { it.label }
    }

    fun forExpansion(
        macroName: String,
        body: List<Line>,
    ): ExpansionLabels {
        val names = mutableMapOf<String, String>()
        for (line in body) {
            val name = line.label ?: continue
            if (name in names) line.fail("Повтор метки")
            names[name] = uniqueLabel("${name}_${macroName}_$nextExpansion")
        }
        nextExpansion++
        return ExpansionLabels(names, ::uniqueLabel)
    }

    private fun uniqueLabel(base: String): String {
        var candidate = base
        var suffix = 1
        while (!reservedLabels.add(candidate)) candidate = "${base}_${suffix++}"
        return candidate
    }
}

/** Сохраняет собственный набор имён меток для каждой активной итерации. */
internal class ExpansionLabels(
    private val current: MutableMap<String, String>,
    private val allocate: (String) -> String,
) {
    val names: Map<String, String> get() = current
    private val initialByLoop = mutableMapOf<Int, Map<String, String>>()

    fun enterLoop(
        loop: Int,
        labelNames: List<String>,
    ) {
        val initial = initialByLoop[loop]
        if (initial == null) {
            initialByLoop[loop] = labelNames.associateWith(current::getValue)
        } else {
            for ((name, base) in initial) current[name] = allocate(base)
        }
    }

    fun leaveLoop(loop: Int) {
        initialByLoop.remove(loop)?.let(current::putAll)
    }
}
