import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.AbstractAction
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JMenu
import javax.swing.JMenuBar
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.JTable
import javax.swing.JTextArea
import javax.swing.KeyStroke
import javax.swing.UIManager
import javax.swing.plaf.basic.BasicButtonUI
import javax.swing.table.DefaultTableCellRenderer

internal val onMac = System.getProperty("os.name").startsWith("Mac")
internal val canvas = Color(0xF2F3F6)
internal val ink = Color(0x1C2431)
internal val muted = Color(0x626D7C)
internal val errorInk = Color(0xB42318)
private val hairline = Color(0xDFE3E9)
private val accent = Color(0x0669D5)
private val codeFont = Font(if (onMac) "Menlo" else Font.MONOSPACED, Font.PLAIN, 14)

internal class EditorButton(
    title: String,
    private val primary: Boolean = false,
) : JButton(title) {
    init {
        setUI(BasicButtonUI())
        isOpaque = false
        isContentAreaFilled = false
        isFocusPainted = false
        isRolloverEnabled = true
        font = UIManager.getFont("Label.font").deriveFont(if (primary) Font.BOLD else Font.PLAIN, 13f)
        foreground = if (primary) Color.WHITE else ink
        border = BorderFactory.createEmptyBorder(8, if (primary) 27 else 13, 8, 13)
    }

    override fun paintComponent(g: Graphics) {
        val pen = g.create() as Graphics2D
        pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        pen.color =
            if (hasFocus()) {
                accent
            } else if (primary) {
                Color(0x075EBB)
            } else {
                Color(0xD6DBE2)
            }
        pen.fillRoundRect(0, 0, width, height, 15, 15)
        pen.color =
            when {
                !isEnabled -> canvas
                primary && model.isPressed -> Color(0x024FAD)
                primary && model.isRollover -> Color(0x1279EB)
                primary -> accent
                model.isPressed -> Color(0xE2E6ED)
                model.isRollover -> Color(0xF7FAFF)
                else -> Color.WHITE
            }
        val inset = if (hasFocus()) 2 else 1
        pen.fillRoundRect(inset, inset, width - 2 * inset, height - 2 * inset, 14, 14)
        if (primary) {
            pen.color = if (isEnabled) Color.WHITE else muted
            val y = height / 2
            pen.fillPolygon(intArrayOf(12, 12, 21), intArrayOf(y - 6, y + 6, y), 3)
        }
        pen.dispose()
        super.paintComponent(g)
    }
}

/** Перевод строки в конце файла не добавляет ещё одну строку программы. */
internal fun JTextArea.programLineCount(): Int {
    val count = lineCount
    return if (getLineStartOffset(count - 1) == document.length) count - 1 else count
}

/** Номера видимых строк прокручиваются вместе с редактором, не попадая в текст. */
private class LineNumbers(
    private val editor: JTextArea,
) : JComponent() {
    init {
        font = codeFont.deriveFont(12f)
        foreground = muted
    }

    override fun getPreferredSize(): Dimension {
        val digits =
            editor
                .programLineCount()
                .toString()
                .length
                .coerceAtLeast(2)
        return Dimension(20 + digits * getFontMetrics(font).charWidth('0'), editor.preferredSize.height)
    }

    override fun paintComponent(g: Graphics) {
        g.color = Color(0xF8F9FB)
        g.fillRect(0, 0, width, height)
        g.color = hairline
        g.drawLine(width - 1, 0, width - 1, height)
        val metrics = editor.getFontMetrics(editor.font)
        val top = editor.insets.top
        val clip = g.clipBounds
        val first = ((clip.y - top) / metrics.height).coerceAtLeast(0)
        val last = ((clip.y + clip.height - top) / metrics.height).coerceAtMost(editor.programLineCount() - 1)
        g.color = foreground
        for (i in first..last) {
            val text = (i + 1).toString()
            g.drawString(text, width - 10 - g.fontMetrics.stringWidth(text), top + metrics.ascent + i * metrics.height)
        }
    }
}

internal fun codeScroll(editor: JTextArea): JScrollPane {
    editor.font = codeFont
    editor.tabSize = 4
    editor.border = BorderFactory.createEmptyBorder(12, 11, 12, 11)
    editor.foreground = ink
    editor.background = Color.WHITE
    editor.caretColor = accent
    editor.selectionColor = Color(0xCBE2FF)
    editor.selectedTextColor = ink
    val numbers = LineNumbers(editor)
    editor.addPropertyChangeListener("font") { numbers.revalidate() }
    return JScrollPane(editor).apply {
        setRowHeaderView(numbers)
        rowHeader.background = Color(0xF8F9FB)
        viewport.addChangeListener {
            if (numbers.width != numbers.preferredSize.width) numbers.revalidate()
            numbers.repaint()
        }
    }
}

internal fun tableScroll(table: JTable): JScrollPane {
    table.background = Color.WHITE
    table.foreground = ink
    table.font = codeFont.deriveFont(12f)
    table.rowHeight = 24
    table.setShowGrid(false)
    table.intercellSpacing = Dimension(0, 0)
    table.selectionBackground = Color(0xD8E9FF)
    table.selectionForeground = ink
    table.tableHeader.reorderingAllowed = false
    val header =
        JLabel().apply {
            isOpaque = true
            font = UIManager.getFont("Label.font").deriveFont(12f)
            foreground = muted
            background = Color(0xF6F7F9)
            border = BorderFactory.createEmptyBorder(6, 10, 6, 6)
        }
    table.tableHeader.setDefaultRenderer { _, value, _, _, _, _ ->
        header.text = value.toString()
        header
    }
    table.setDefaultRenderer(
        Any::class.java,
        object : DefaultTableCellRenderer() {
            override fun getTableCellRendererComponent(
                table: JTable,
                value: Any?,
                selected: Boolean,
                focused: Boolean,
                row: Int,
                column: Int,
            ): java.awt.Component {
                super.getTableCellRendererComponent(table, value, selected, focused, row, column)
                if (!selected) background = if (row % 2 == 0) Color.WHITE else Color(0xF7F9FC)
                border = BorderFactory.createEmptyBorder(0, 10, 0, 4)
                toolTipText = text
                return this
            }
        },
    )
    return JScrollPane(table)
}

internal fun splitPanels(
    top: JComponent,
    bottom: JComponent,
    weight: Double,
) = JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom).apply {
    border = null
    background = canvas
    dividerSize = 10
    resizeWeight = weight
    isContinuousLayout = true
}

internal fun editorPanel(
    title: String,
    scroll: JScrollPane,
    detail: JLabel,
) = JPanel(BorderLayout()).apply {
    background = Color.WHITE
    minimumSize = Dimension(0, 100)
    border = BorderFactory.createLineBorder(hairline)
    scroll.border = BorderFactory.createEmptyBorder()
    scroll.viewport.background = Color.WHITE
    val header =
        JPanel(BorderLayout(8, 0)).apply {
            background = Color.WHITE
            border =
                BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, hairline),
                    BorderFactory.createEmptyBorder(11, 13, 11, 13),
                )
            add(
                JLabel(title).apply {
                    foreground = ink
                    font = font.deriveFont(Font.BOLD, 14f)
                    labelFor = scroll.viewport.view
                },
                BorderLayout.CENTER,
            )
            detail.foreground = muted
            detail.font = detail.font.deriveFont(12f)
            add(detail, BorderLayout.EAST)
        }
    add(header, BorderLayout.NORTH)
    add(scroll, BorderLayout.CENTER)
}

/** Все пункты меню запускают те же действия, что и кнопки окна. */
internal fun installMacMenu(
    frame: JFrame,
    open: JButton,
    save: JButton,
    run: JButton,
    step: JButton,
    reset: JButton,
    help: JButton,
) {
    fun JMenu.item(
        button: JButton,
        key: Int,
        modifiers: Int = InputEvent.META_DOWN_MASK,
    ) {
        val shortcut = KeyStroke.getKeyStroke(key, modifiers)
        val action =
            object : AbstractAction(button.text.removeSuffix(" (F1)")) {
                override fun actionPerformed(event: java.awt.event.ActionEvent?) = button.doClick(0)
            }
        action.isEnabled = button.isEnabled
        button.addPropertyChangeListener("enabled") { action.isEnabled = button.isEnabled }
        add(JMenuItem(action).apply { accelerator = shortcut })
        val root = frame.rootPane
        root.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(shortcut, shortcut)
        root.actionMap.put(shortcut, action)
    }
    frame.jMenuBar =
        JMenuBar().apply {
            add(
                JMenu("Файл").apply {
                    item(open, KeyEvent.VK_O)
                    item(save, KeyEvent.VK_S)
                },
            )
            add(
                JMenu("Обработка").apply {
                    item(run, KeyEvent.VK_ENTER)
                    item(step, KeyEvent.VK_F7, 0)
                    item(reset, KeyEvent.VK_R)
                },
            )
            add(JMenu("Справка").apply { item(help, KeyEvent.VK_F1, 0) })
        }
}
