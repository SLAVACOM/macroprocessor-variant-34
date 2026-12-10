import macro.engine.Processor
import macro.engine.SinglePassProcessor
import javax.swing.SwingUtilities

fun createProcessor(): Processor = SinglePassProcessor()

fun main(args: Array<String>) {
    val processor = createProcessor()
    if (args.isEmpty()) {
        SwingUtilities.invokeLater { window(processor) }
    } else {
        runCli(args, processor)
    }
}
