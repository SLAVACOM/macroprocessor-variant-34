import macro.engine.Processor
import macro.engine.SinglePassProcessor
import javax.swing.SwingUtilities

/** Создаёт движок варианта 34 для выбранного интерфейса. */
fun createProcessor(): Processor = SinglePassProcessor()

/**
 * Запускает графический редактор, интерактивную консоль или пакетную обработку.
 *
 * @param args ключи и пути для CLI. Пустой массив открывает окно Swing.
 */
fun main(args: Array<String>) {
    val processor = createProcessor()
    if (args.isEmpty()) {
        if (onMac) {
            System.setProperty("apple.laf.useScreenMenuBar", "true")
            System.setProperty("apple.awt.application.name", "Macro34")
        }
        SwingUtilities.invokeLater { window(processor) }
    } else {
        runCli(args, processor)
    }
}
