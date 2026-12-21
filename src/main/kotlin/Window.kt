import macro.engine.ProcessingEvent
import macro.engine.Processor
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.GraphicsEnvironment
import java.awt.GridLayout
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.io.File
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JProgressBar
import javax.swing.JScrollPane
import javax.swing.JTable
import javax.swing.JTextArea
import javax.swing.KeyStroke
import javax.swing.SwingWorker
import javax.swing.Timer
import javax.swing.text.DefaultHighlighter

/**
 * Открывает редактор и отображает состояние пошагового сеанса макрообработки.
 * Функция вызывается в потоке событий Swing.
 *
 * @param processor движок, создающий сеансы для редактора.
 */
fun window(processor: Processor) {
    val frame = JFrame("Макропроцессор · вариант 34")
    val source = JTextArea(Processor::class.java.getResource("/demo.asm")!!.readText())
    val result = JTextArea().apply { isEditable = false }
    val errors =
        JTextArea().apply {
            name = "errors"
            isEditable = false
            lineWrap = true
            wrapStyleWord = true
            font = JLabel().font.deriveFont(13f)
            foreground = errorInk
            background = Color.WHITE
            border = BorderFactory.createEmptyBorder(10, 13, 10, 13)
        }
    val errorCount = JLabel("0")
    val sourceName = JLabel("demo.asm")
    val outputSize = JLabel("Строк: 0")
    val macroCount = JLabel("0")
    val nameCount = JLabel("0")
    val variableCount = JLabel("0")
    val lineHighlight = DefaultHighlighter.DefaultHighlightPainter(Color(0xDCEEFF))

    /**
     * Создаёт таблицу с нередактируемыми ячейками.
     *
     * @param headers названия столбцов.
     * @return таблица для отображения состояния сеанса.
     */
    fun table(vararg headers: String) =
        JTable(
            object : javax.swing.table.DefaultTableModel(headers, 0) {
                /**
                 * Запрещает редактирование ячеек.
                 *
                 * @param row индекс строки.
                 * @param column индекс столбца.
                 * @return false для любой ячейки.
                 */
                override fun isCellEditable(
                    row: Int,
                    column: Int,
                ) = false
            },
        ).apply {
            fillsViewportHeight = true
        }
    val macros = table("Определение", "Строка тела")
    val macroNames =
        table("Имя", "Начало", "Длина").apply {
            name = "macroNames"
            columnModel.getColumn(0).preferredWidth = 160
        }
    val variables = table("Имя", "Значение")

    /**
     * Заменяет содержимое таблицы.
     *
     * @param table таблица с моделью DefaultTableModel.
     * @param rows новые строки в порядке отображения.
     */
    fun showRows(
        table: JTable,
        rows: List<List<String>>,
    ) {
        val model = table.model as javax.swing.table.DefaultTableModel
        model.rowCount = 0
        rows.forEach { model.addRow(it.toTypedArray()) }
    }
    val status =
        JLabel("Готов к обработке").apply {
            foreground = muted
            addPropertyChangeListener("text") { toolTipText = text }
        }

    fun clearError() {
        errors.text = ""
        errorCount.text = "0"
        errorCount.foreground = muted
    }

    fun showError(error: Throwable) {
        errors.text = error.message ?: error.toString()
        errors.caretPosition = 0
        errorCount.text = "1"
        errorCount.foreground = errorInk
        status.foreground = errorInk
        status.text = "Ошибка · см. подробности под результатом"
    }

    val progress = JProgressBar()
    val progressText =
        JLabel().apply {
            labelFor = progress
            foreground = muted
            font = font.deriveFont(12f)
        }
    val processed = AtomicInteger()
    val progressBar =
        JPanel(BorderLayout(12, 0)).apply {
            add(progress, BorderLayout.CENTER)
            add(progressText, BorderLayout.EAST)
        }
    val footer =
        JPanel(BorderLayout(0, 4)).apply {
            border = BorderFactory.createEmptyBorder(9, 17, 12, 17)
            background = canvas
            progressBar.isOpaque = false
            progressBar.preferredSize = Dimension(412, 22)
            add(status, BorderLayout.CENTER)
            add(progressBar, BorderLayout.EAST)
        }

    var total = source.programLineCount()

    /** Все изменения компонентов выполняются в потоке событий Swing. */
    fun updateProgress() {
        val count = processed.get()
        val percent = if (total == 0) 0 else (count * 100L / total).toInt()
        progress.maximum = total.coerceAtLeast(1)
        progress.value = count
        progressText.text = "Обработано строк: $count из $total ($percent%)"
    }
    updateProgress()
    val progressTimer = Timer(50) { updateProgress() }
    val tools = JPanel(FlowLayout(FlowLayout.LEFT, 7, 0)).apply { isOpaque = false }

    val examples =
        mapOf(
            "Основной пример" to "/demo.asm",
            "Именованные аргументы" to "/examples/01-keywords.asm",
            "Вложенные условия IF" to "/examples/06-conditions.asm",
            "Цикл WHILE" to "/examples/05-loop.asm",
            "Метки в цикле WHILE" to "/examples/22-loop-label.asm",
        )
    val examplePicker = JComboBox((listOf("Выберите пример…") + examples.keys).toTypedArray())
    val exampleBar =
        JPanel(FlowLayout(FlowLayout.RIGHT, 7, 0)).apply {
            isOpaque = false
            examplePicker.accessibleContext.accessibleName = "Готовые примеры"
            examplePicker.toolTipText = "Готовые примеры"
            add(examplePicker)
        }

    /** Элементы управления, блокируемые на время фоновой обработки. */
    val editingControls = mutableListOf<JComponent>(examplePicker)

    /**
     * Добавляет кнопку на панель и в список блокируемых элементов.
     *
     * @param title текст на кнопке.
     * @param bar панель для размещения кнопки.
     * @param action действие, выполняемое при нажатии.
     * @return зарегистрированная кнопка.
     */
    fun button(
        title: String,
        bar: JPanel = tools,
        primary: Boolean = false,
        action: () -> Unit,
    ) = EditorButton(title, primary).apply {
        addActionListener {
            try {
                action()
            } catch (e: Exception) {
                showError(e)
            }
        }
        bar.add(this)
        editingControls.add(this)
    }
    val chooser = JFileChooser()
    var openedFile: File? = null

    /** Сеанс, связанный с текущим текстом исходника. */
    var session = processor.newSession()

    /** Позиция в потоке событий текущего сеанса. */
    var iterator: Iterator<ProcessingEvent>? = null

    /** Признак того, что сеанс завершился или остановлен ошибкой. */
    var completed = false
    var failed = false

    /** Заменяет сеанс и очищает вывод, снятые с него таблицы и выделение строки. */
    fun reset() {
        session = processor.newSession()
        iterator = null
        completed = false
        failed = false
        total = source.programLineCount()
        processed.set(0)
        updateProgress()
        source.highlighter.removeAllHighlights()
        status.foreground = muted
        macroCount.text = "0"
        nameCount.text = "0"
        variableCount.text = "0"
        outputSize.text = "Строк: 0"
        result.text = ""
        clearError()
        showRows(macros, emptyList())
        showRows(macroNames, emptyList())
        showRows(variables, emptyList())
        status.text = "Готов к обработке"
    }

    /**
     * Выполняет работу вне потока событий, временно блокируя редактирование.
     *
     * @param T тип результата фоновой операции.
     * @param work вычисление, выполняемое рабочим потоком.
     * @param finish обработчик успешного результата, вызываемый в потоке событий.
     */
    fun <T> inBackground(
        work: () -> T,
        finish: (T) -> Unit,
    ) {
        editingControls.forEach { it.isEnabled = false }
        source.isEditable = false
        object : SwingWorker<T, Void>() {
            /** Выполняет переданное вычисление в рабочем потоке SwingWorker. */
            override fun doInBackground(): T = work()

            /** Передаёт результат в поток событий и снимает блокировку редактора. */
            override fun done() {
                progressTimer.stop()
                updateProgress()
                try {
                    finish(get())
                } catch (e: ExecutionException) {
                    showError(e.cause ?: e)
                } catch (e: Exception) {
                    showError(e)
                } finally {
                    source.isEditable = true
                    editingControls.forEach { it.isEnabled = true }
                }
            }
        }.execute()
    }

    /**
     * Продвигает сеанс и обновляет редактор, сохраняя позицию для следующего шага.
     *
     * @param single true для одного события, false для фонового раскрытия.
     */
    fun advance(
        single: Boolean,
        after: ((String) -> Unit)? = null,
    ) {
        if (completed) {
            if (!failed && after != null) inBackground({ session.result() }, after)
            return
        }
        val cursor = iterator ?: session.steps(source.text).iterator().also { iterator = it }
        val lineCount = total
        var event: ProcessingEvent? = null

        /**
         * Продвигает курсор и запоминает последнее событие для отображения.
         *
         * @return ошибка обработки или null при успешном продвижении.
         */
        fun consume(): Exception? =
            try {
                do {
                    if (!cursor.hasNext()) {
                        completed = true
                        processed.set(lineCount)
                        break
                    }
                    val next = cursor.next()
                    event = next
                    // Шаги тела возвращаются к ранним строкам. Последний вызов ещё может завершиться ошибкой.
                    val reached = next.sourceLine.coerceAtMost((lineCount - 1).coerceAtLeast(0))
                    if (reached > processed.get()) processed.set(reached)
                } while (!single)
                null
            } catch (e: Exception) {
                completed = true
                e
            }

        /**
         * Обновляет состояние, таблицы, выход и выделение строки в потоке событий.
         *
         * @param error ошибка, остановившая обработку, или null.
         */
        fun display(error: Exception?) {
            failed = error != null
            val line = event?.sourceLine
            if (error != null) {
                showError(error)
            } else {
                clearError()
                status.foreground = if (completed) Color(0x167047) else ink
                status.text = if (completed) "Обработка завершена · вариант 34" else "Проход ${session.pass} · строка $line"
            }
            val definitions = session.definitions()
            macroCount.text = definitions.size.toString()
            nameCount.text = definitions.size.toString()
            showRows(
                macroNames,
                definitions.map { listOf(it.header.substringBefore(' '), it.sourceLine.toString(), it.body.size.toString()) },
            )
            showRows(
                macros,
                definitions.flatMap { definition ->
                    definition.body.ifEmpty { listOf("") }.mapIndexed { i, text -> listOf(if (i == 0) definition.header else "", text) }
                },
            )
            showRows(variables, session.globals().map { listOf(it.name, it.value?.toString() ?: "—") })
            variableCount.text = variables.rowCount.toString()
            result.text = session.result()
            val rows = result.programLineCount()
            outputSize.text = "Строк: $rows"
            result.caretPosition = if (completed) 0 else result.document.length
            source.highlighter.removeAllHighlights()
            if (line != null && !completed) {
                val start = source.getLineStartOffset(line - 1)
                source.highlighter.addHighlight(start, source.getLineEndOffset(line - 1), lineHighlight)
                source.caretPosition = start
            }
            if (completed && !failed) after?.invoke(result.text)
        }

        if (single) {
            display(consume())
            updateProgress()
        } else {
            clearError()
            status.foreground = ink
            status.text = "Выполняется полный проход…"
            progressTimer.start()
            inBackground(::consume, ::display)
        }
    }
    source.document.addDocumentListener(
        object : javax.swing.event.DocumentListener {
            /**
             * Сбрасывает состояние после вставки текста.
             *
             * @param e событие изменения исходника.
             */
            override fun insertUpdate(e: javax.swing.event.DocumentEvent) = reset()

            /**
             * Сбрасывает состояние после удаления текста.
             *
             * @param e событие изменения исходника.
             */
            override fun removeUpdate(e: javax.swing.event.DocumentEvent) = reset()

            /**
             * Сбрасывает состояние после изменения атрибутов документа.
             *
             * @param e событие изменения исходника.
             */
            override fun changedUpdate(e: javax.swing.event.DocumentEvent) = reset()
        },
    )
    examplePicker.addActionListener {
        val title = examplePicker.selectedItem as? String ?: return@addActionListener
        val path = examples[title] ?: return@addActionListener
        try {
            val resource = checkNotNull(Processor::class.java.getResource(path)) { "Не удалось открыть пример «$title»" }
            source.text = resource.readText()
            openedFile = null
            sourceName.text = path.substringAfterLast('/')
            source.caretPosition = 0
            status.text = "Загружен пример «$title»"
        } catch (e: Exception) {
            showError(e)
        } finally {
            examplePicker.selectedIndex = 0
        }
    }
    val open =
        button("Открыть файл…", exampleBar) {
            if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                source.text = chooser.selectedFile.readText().removePrefix("\uFEFF")
                openedFile = chooser.selectedFile
                sourceName.text = chooser.selectedFile.name
                source.caretPosition = 0
            }
        }
    val run =
        button("Полный проход", primary = true) { advance(false) }.apply {
            toolTipText = "Раскрыть макросы до конца с текущего шага"
        }
    val step = button("Следующий шаг") { advance(true) }
    val restart = button("Заново") { reset() }
    val save =
        button("Сохранить результат", exampleBar) {
            advance(false) { expanded ->
                if (chooser.showSaveDialog(frame) == JFileChooser.APPROVE_OPTION) {
                    val file = chooser.selectedFile
                    checkDestination(openedFile, file)
                    if (!file.exists() ||
                        JOptionPane.showConfirmDialog(
                            frame,
                            "Заменить содержимое файла " + file.name + "?",
                            "Сохранение результата",
                            JOptionPane.YES_NO_OPTION,
                        ) == JOptionPane.YES_OPTION
                    ) {
                        file.writeText(expanded + "\n")
                        clearError()
                        status.foreground = Color(0x167047)
                        status.text = "Результат сохранён"
                    }
                }
            }
        }

    /** Действие открытия встроенного справочника для кнопки и клавиши F1. */
    val help =
        object : AbstractAction("Справка (F1)") {
            /**
             * Открывает справочник макроязыка и режимов запуска.
             *
             * @param event событие кнопки или клавиши.
             */
            override fun actionPerformed(event: java.awt.event.ActionEvent?) {
                val text = Processor::class.java.getResource("/help.txt")!!.readText()
                val area =
                    JTextArea(text, 24, 76).apply {
                        isEditable = false
                        lineWrap = true
                        wrapStyleWord = true
                        caretPosition = 0
                    }
                JOptionPane.showMessageDialog(
                    frame,
                    JScrollPane(area),
                    "Справочник — вариант 34",
                    JOptionPane.INFORMATION_MESSAGE,
                )
            }
        }
    val helpButton = EditorButton("Справка (F1)").apply { addActionListener(help) }
    exampleBar.add(helpButton)
    if (onMac) installMacMenu(frame, open, save, run, step, restart, helpButton)
    frame.rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("F1"), "help")
    frame.rootPane.actionMap.put("help", help)
    val definitions =
        splitPanels(
            editorPanel("Макроопределения", tableScroll(macros), macroCount),
            editorPanel("Имена макросов", tableScroll(macroNames), nameCount),
            0.74,
        )
    val tables = splitPanels(definitions, editorPanel("Переменные", tableScroll(variables), variableCount), 0.77)
    val output =
        splitPanels(
            editorPanel("Результат раскрытия", codeScroll(result), outputSize),
            editorPanel("Ошибки", JScrollPane(errors), errorCount),
            0.77,
        )
    val columns =
        JPanel(GridLayout(1, 3, 10, 0)).apply {
            background = canvas
            border = BorderFactory.createEmptyBorder(0, 14, 0, 14)
            sourceName.preferredSize = Dimension(112, sourceName.preferredSize.height)
            sourceName.horizontalAlignment = JLabel.RIGHT
            add(editorPanel("Исходный код", codeScroll(source), sourceName))
            add(tables)
            add(output)
        }
    val toolbar =
        JPanel(BorderLayout(0, 8)).apply {
            background = canvas
            border = BorderFactory.createEmptyBorder(12, 7, 12, 7)
            add(tools, BorderLayout.WEST)
            add(exampleBar, BorderLayout.EAST)
            val oneRowWidth = preferredSize.width
            addComponentListener(
                object : ComponentAdapter() {
                    override fun componentResized(e: ComponentEvent) {
                        val narrow = width < oneRowWidth
                        val layout = layout as BorderLayout
                        if (narrow == (layout.getConstraints(tools) == BorderLayout.NORTH)) return
                        remove(tools)
                        remove(exampleBar)
                        add(tools, if (narrow) BorderLayout.NORTH else BorderLayout.WEST)
                        add(exampleBar, if (narrow) BorderLayout.SOUTH else BorderLayout.EAST)
                        revalidate()
                    }
                },
            )
        }
    frame.add(toolbar, BorderLayout.NORTH)
    frame.add(columns)
    frame.add(footer, BorderLayout.SOUTH)
    val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    frame.preferredSize = Dimension(minOf(1220, screen.width - 40), minOf(746, screen.height - 44))
    frame.defaultCloseOperation = JFrame.EXIT_ON_CLOSE
    frame.pack()
    tables.setDividerLocation(tables.resizeWeight)
    output.setDividerLocation(output.resizeWeight)
    frame.validate()
    definitions.setDividerLocation(definitions.resizeWeight)
    frame.minimumSize = Dimension(maxOf(tools.preferredSize.width, exampleBar.preferredSize.width) + 32, 520)
    frame.setLocationRelativeTo(null)
    frame.isVisible = true
}
