import java.awt.*;
import java.awt.event.KeyEvent;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.swing.*;
import macro.engine.Processor;

/**
 * Сверяет один набор сценариев при прямом вызове ядра, в отдельном процессе CLI и в редакторе
 * Swing. Запускается из корня варианта с библиотеками, подготовленными задачей installDist.
 */
class CompareModes {
  static final List<Component> controls = new ArrayList<>();

  static void collect(Container root) {
    for (Component child : root.getComponents()) {
      controls.add(child);
      if (child instanceof Container container) collect(container);
    }
  }

  static void press(String title) {
    button(title).doClick(0);
  }

  static void checkMacShortcut(String stroke) {
    var key = KeyStroke.getKeyStroke(stroke);
    var event =
        new KeyEvent(
            area(true),
            KeyEvent.KEY_PRESSED,
            System.currentTimeMillis(),
            key.getModifiers(),
            key.getKeyCode(),
            KeyEvent.CHAR_UNDEFINED);
    require(SwingUtilities.processKeyBindings(event), "missing shortcut " + stroke);
  }

  static JButton button(String title) {
    return controls.stream()
        .filter(c -> c instanceof JButton b && title.equals(b.getText()))
        .map(c -> (JButton) c)
        .findFirst()
        .orElseThrow();
  }

  static void checkProgress(int current, int total) {
    var bar =
        controls.stream()
            .filter(JProgressBar.class::isInstance)
            .map(JProgressBar.class::cast)
            .findFirst()
            .orElseThrow();
    require(bar.isShowing() && !bar.getVisibleRect().isEmpty(), "progress bar hidden");
    require(
        bar.getValue() == current && bar.getMaximum() == Math.max(total, 1),
        "progress " + bar.getValue() + "/" + bar.getMaximum());
  }

  static void awaitEditor() throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    boolean[] ready = {false};
    do {
      SwingUtilities.invokeAndWait(() -> ready[0] = button("Полный проход").isEnabled());
      if (ready[0]) return;
      Thread.sleep(25);
    } while (System.nanoTime() < deadline);
    throw new AssertionError("GUI worker timeout");
  }

  static JFileChooser findChooser(Container root) {
    for (Component child : root.getComponents()) {
      if (child instanceof JFileChooser chooser) return chooser;
      if (child instanceof Container container) {
        var nested = findChooser(container);
        if (nested != null) return nested;
      }
    }
    return null;
  }

  static javax.swing.Timer choose(String button, Path file) {
    javax.swing.Timer timer =
        new javax.swing.Timer(
            100,
            e -> {
              for (Window w : Window.getWindows()) {
                if (!w.isShowing()) continue;
                var chooser = findChooser(w);
                if (chooser != null) {
                  chooser.setSelectedFile(file.toAbsolutePath().toFile());
                  chooser.approveSelection();
                  ((javax.swing.Timer) e.getSource()).stop();
                  break;
                }
              }
            });
    timer.start();
    press(button);
    return timer;
  }

  static JTextArea area(boolean editable) {
    return controls.stream()
        .filter(
            c ->
                c instanceof JTextArea a
                    && !"errors".equals(a.getName())
                    && a.isEditable() == editable)
        .map(c -> (JTextArea) c)
        .findFirst()
        .orElseThrow();
  }

  static JTextArea errors() {
    return controls.stream()
        .filter(c -> "errors".equals(c.getName()))
        .map(JTextArea.class::cast)
        .findFirst()
        .orElseThrow();
  }

  static JTable macroNames() {
    return controls.stream()
        .filter(c -> "macroNames".equals(c.getName()))
        .map(JTable.class::cast)
        .findFirst()
        .orElseThrow();
  }

  static void checkMacro(String name, int start, int length) {
    var table = macroNames();
    require(
        table.getRowCount() == 1
            && name.equals(table.getValueAt(0, 0))
            && Integer.toString(start).equals(table.getValueAt(0, 1))
            && Integer.toString(length).equals(table.getValueAt(0, 2)),
        "macro name, start or length");
  }

  static void require(boolean condition, String context) {
    if (!condition) throw new AssertionError(context);
  }

  static String normalized(String s) {
    return s.replace("\r\n", "\n").stripTrailing();
  }

  static void checkHelp(JFrame frame, String variant) {
    var root = frame.getRootPane();
    var binding =
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke("F1"));
    require(binding != null && root.getActionMap().get(binding) != null, "F1 binding");
    boolean[] found = {false};
    var timer =
        new javax.swing.Timer(
            100,
            event -> {
              for (Window window : Window.getWindows()) {
                if (window instanceof JDialog dialog
                    && dialog.isShowing()
                    && dialog.getTitle().equals("Справочник — вариант " + variant)) {
                  var previous = new ArrayList<>(controls);
                  collect(dialog);
                  found[0] =
                      controls.stream()
                          .anyMatch(
                              c ->
                                  c instanceof JTextArea a
                                      && !a.isEditable()
                                      && a.getText().contains("ИМЯ MACRO")
                                      && a.getText().contains("Вариант " + variant));
                  controls.clear();
                  controls.addAll(previous);
                  dialog.dispose();
                }
              }
            });
    timer.start();
    try {
      root.getActionMap().get(binding).actionPerformed(null);
    } finally {
      timer.stop();
    }
    require(found[0], "F1 help content");
  }

  static void checkCliKeys() throws Exception {
    for (String key : List.of("-help", "/help", "/?", "help", "--help", "//help", "-/help")) {
      // On Windows java.exe expands an unquoted /? against single-letter entries on the drive.
      String argument = key.equals("/?") && java.io.File.separatorChar == '\\' ? "\"/?\"" : key;
      var process =
          new ProcessBuilder(
                  Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                  "-Dfile.encoding=UTF-8",
                  "-Dstderr.encoding=UTF-8",
                  "-cp",
                  System.getProperty("java.class.path"),
                  "MainKt",
                  argument)
              .redirectErrorStream(true)
              .start();
      require(process.waitFor(10, TimeUnit.SECONDS), "CLI help timeout");
      String output =
          new String(
              process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      require(
          process.exitValue() == (List.of("-help", "/help", "/?").contains(key) ? 0 : 1)
              && output.contains("-input_file")
              && output.contains("F1"),
          "CLI key " + key);
    }
  }

  static void checkSinglePass(Processor engine) throws Exception {
    var session = engine.newSession();
    String source = Files.readString(Path.of("examples/audit/21-generated-label-collision.asm"));
    var steps = session.steps(source).iterator();
    for (int i = 0; i < 4; i++) steps.next(); // MACRO, L: NOP, JMP L, MEND
    steps.next(); // M
    steps.next(); // L: NOP
    steps.next(); // JMP L
    require(session.getPass() == 1, "wrong pass");
    require(session.result().equals("L_M_0: NOP\nJMP L_M_0"), "read a future label");
    steps.next();
    require(session.result().startsWith("L_M_0_1: NOP\nJMP L_M_0_1\n"), "first collision");
    steps.next();
    require(session.result().startsWith("L_M_0_2: NOP\nJMP L_M_0_2\n"), "second collision");
    require(!steps.hasNext() && session.getPass() == 1, "extra pass");
    System.out.println("OK single pass and late label collisions");
  }

  /** Источник запрещает даже проверку наличия следующей строки до разрешения теста. */
  static final class Feed implements java.util.Iterator<String> {
    final String[] rows;
    int limit, read;

    Feed(String... rows) {
      this.rows = rows;
    }

    public boolean hasNext() {
      require(read < limit, "requested a future line after " + read);
      return read < rows.length;
    }

    public String next() {
      require(read < limit && read < rows.length, "read ahead");
      return rows[read++];
    }
  }

  static void checkStreaming(Processor engine) {
    var feed =
        new Feed("NOP", "M MACRO", "JMP L", "L: NOP", "MEND", "M", "L_M_0: RET", "BYTE C'broken");
    var session = engine.newSession();
    var events = session.steps(feed).iterator();
    int[] origins = {1, 2, 3, 4, 5, 6, 3, 4, 7};
    int[] consumed = {1, 2, 3, 4, 5, 6, 6, 6, 7};
    for (int i = 0; i < origins.length; i++) {
      feed.limit = consumed[i];
      var event = events.next();
      require(event.getSourceLine() == origins[i] && feed.read == consumed[i], "event " + i);
      require(session.definitions().size() == (i < 4 ? 0 : 1), "registration at MEND");
      if (i == 0) require(session.result().equals("NOP"), "first output");
      if (i == 7) require(session.result().equals("NOP\nJMP L_M_0\nL_M_0: NOP"), "first binding");
      if (i == 8)
        require(
            session.result().equals("NOP\nJMP L_M_0_1\nL_M_0_1: NOP\nL_M_0: RET"),
            "late collision");
    }
    feed.limit++;
    try {
      events.hasNext();
      throw new AssertionError("invalid tail accepted");
    } catch (IllegalStateException ex) {
      require(ex.getMessage().startsWith("Строка 8: Не закрыта кавычка"), "late diagnostic");
    }
    var stop = new Feed("INC X", "BYTE C'broken");
    stop.limit = 1;
    try {
      engine.process(stop);
      throw new AssertionError("missing variable accepted");
    } catch (IllegalStateException ex) {
      require(
          stop.read == 1 && ex.getMessage().startsWith("Строка 1: Необъявленная переменная"),
          "early stop");
    }
    var once = new Feed("M MACRO", "NOP", "MEND", "M", "M");
    once.limit = once.rows.length + 1;
    require(engine.process(once).equals("NOP\nNOP") && once.read == 5, "single-use input");
    System.out.println("OK streaming: read limits, MEND, expansion, late name, first error, EOF");
  }

  /**
   * Выполняет проверку интерфейсов и сравнивает результаты всех входов из examples/audit.
   *
   * @param args номер варианта в первом аргументе
   * @throws Exception если проверку прервала ошибка ввода-вывода или запуска
   */
  public static void main(String[] args) throws Exception {
    String variant = args[0];
    checkCliKeys();
    Processor engine = MainKt.createProcessor();
    checkStreaming(engine);
    checkSinglePass(engine);
    Path scratch = Files.createTempDirectory("macro audit ");
    Path output = scratch.resolve("actual result.asm");
    MainKt.main(new String[0]);
    JFrame[] frame = new JFrame[1];
    SwingUtilities.invokeAndWait(
        () -> {
          frame[0] = (JFrame) Frame.getFrames()[0];
          require(frame[0].isShowing() && frame[0].getTitle().endsWith(variant), "GUI startup");
          collect(frame[0]);
          require(
              errors().isShowing()
                  && !errors().getVisibleRect().isEmpty()
                  && !errors().isEditable()
                  && errors().getLineWrap()
                  && errors().getText().isEmpty(),
              "error panel");
          var names = macroNames();
          require(
              names.isShowing()
                  && !names.getVisibleRect().isEmpty()
                  && names.getColumnCount() == 3
                  && "Имя".equals(names.getColumnName(0))
                  && "Начало".equals(names.getColumnName(1))
                  && "Длина".equals(names.getColumnName(2)),
              "macro names panel");
          var fullPass = button("Полный проход");
          require(
              fullPass.getVisibleRect().equals(new Rectangle(fullPass.getSize())),
              "full pass button must be visible");
          checkHelp(frame[0], variant);
          checkProgress(0, 17);
          if (System.getProperty("os.name").startsWith("Mac")) {
            checkMacShortcut("F7");
            checkProgress(1, 17);
            checkMacShortcut("meta R");
            checkProgress(0, 17);
            checkMacShortcut("meta ENTER");
          }
        });
    awaitEditor();
    SwingUtilities.invokeAndWait(
        () -> {
          if (System.getProperty("os.name").startsWith("Mac")) {
            checkProgress(17, 17);
            press("Заново");
          }
          press("Следующий шаг");
          checkProgress(1, 17);
        });
    SwingUtilities.invokeAndWait(
        () -> {
          area(true).setText("NOP\nBYTE C'broken");
          checkProgress(0, 2);
          press("Следующий шаг");
          require(area(false).getText().equals("NOP"), "GUI read ahead");
          press("Следующий шаг");
          checkProgress(1, 2);
          require(
              errors().getText().startsWith("Строка 2: Не закрыта кавычка"), "GUI delayed error");
          press("Заново");
          require(errors().getText().isEmpty(), "reset clears the error");
          area(true).setText("M MACRO\nNOP\nMEND\nM");
          press("Следующий шаг");
          press("Следующий шаг");
          require(
              controls.stream().noneMatch(c -> c instanceof JTable t && t.getRowCount() > 0),
              "early GUI registration");
          press("Следующий шаг");
          checkMacro("M", 1, 1);
          require(
              controls.stream().filter(c -> c instanceof JTable t && t.getRowCount() > 0).count()
                  == 2,
              "both macro tables populated at MEND");
          checkProgress(3, 4);
          press("Следующий шаг");
          press("Следующий шаг");
          checkProgress(3, 4);
          press("Полный проход");
        });
    awaitEditor();
    SwingUtilities.invokeAndWait(
        () -> {
          require(area(false).getText().equals("NOP"), "full pass after stepping");
          checkProgress(4, 4);
          press("Заново");
          checkProgress(0, 4);
          require(
              controls.stream().noneMatch(c -> c instanceof JTable t && t.getRowCount() > 0),
              "reset");
        });
    System.out.println("OK GUI step, full pass, progress, MEND and delayed error");
    Path demo = Path.of("src/main/resources/demo.asm");
    Path saved = scratch.resolve("gui saved.asm");
    Path custom = scratch.resolve("gui input.asm");
    Files.writeString(custom, "NOP\n");
    SwingUtilities.invokeAndWait(() -> choose("Открыть файл…", custom).stop());
    // Исходный файл должен сохраниться даже при ошибочном выборе пути в диалоге.
    var original = Files.readString(custom);
    var samePath =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dfile.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8",
                "-cp",
                System.getProperty("java.class.path"),
                "MainKt",
                "-input_file",
                custom.toString(),
                "-output_file",
                custom.toString())
            .redirectErrorStream(true)
            .start();
    require(
        samePath.waitFor(10, TimeUnit.SECONDS)
            && samePath.exitValue() == 1
            && new String(
                    samePath.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8)
                .contains("другой файл")
            && Files.readString(custom).equals(original),
        "same CLI path");
    javax.swing.Timer[] protect = new javax.swing.Timer[1];
    SwingUtilities.invokeAndWait(() -> protect[0] = choose("Сохранить результат", custom));
    awaitEditor();
    SwingUtilities.invokeAndWait(
        () -> {
          protect[0].stop();
          require(errors().getText().contains("другой файл"), "same GUI path");
        });
    require(Files.readString(custom).equals(original), "input preserved");
    System.out.println("OK same path CLI and GUI");
    var picker =
        controls.stream()
            .filter(c -> c instanceof JComboBox<?>)
            .map(c -> (JComboBox<?>) c)
            .findFirst()
            .orElseThrow();
    var samples =
        List.of(
            demo,
            Path.of("examples/audit/01-keywords.asm"),
            Path.of("examples/audit/06-conditions.asm"),
            Path.of("examples/audit/05-loop.asm"),
            Path.of("examples/audit/22-loop-label.asm"));
    var sampleInputs = new ArrayList<String>();
    for (Path sample : samples) sampleInputs.add(normalized(Files.readString(sample)));
    SwingUtilities.invokeAndWait(
        () -> {
          require(normalized(area(true).getText()).equals("NOP"), "GUI open");
          require(picker.getItemCount() == sampleInputs.size() + 1, "example count");
          for (int i = 0; i < sampleInputs.size(); i++) {
            picker.setSelectedIndex(i + 1);
            require(normalized(area(true).getText()).equals(sampleInputs.get(i)), "example " + i);
            require(area(false).getText().isEmpty(), "example resets the result");
            require(errors().getText().isEmpty(), "example clears the error");
          }
          picker.setSelectedIndex(1);
          press("Полный проход");
          require(!button("Полный проход").isEnabled(), "processing should run in the background");
          require(!picker.isEnabled(), "examples disabled during processing");
        });
    awaitEditor();
    SwingUtilities.invokeAndWait(
        () -> {
          require(picker.isEnabled(), "examples enabled after processing");
          checkMacro("REPEAT", 2, 11);
        });
    javax.swing.Timer[] saveTimer = new javax.swing.Timer[1];
    SwingUtilities.invokeAndWait(() -> saveTimer[0] = choose("Сохранить результат", saved));
    try {
      awaitEditor();
      require(
          normalized(Files.readString(saved))
              .equals(normalized(Files.readString(Path.of("examples/result.asm")))),
          "GUI save");
    } finally {
      SwingUtilities.invokeAndWait(() -> saveTimer[0].stop());
    }
    Files.delete(saved);
    Files.delete(custom);
    SwingUtilities.invokeAndWait(
        () -> {
          require(!area(false).getText().isEmpty(), "demo result before reload");
          picker.setSelectedIndex(1);
          require(area(false).getText().isEmpty(), "reselecting the demo clears the result");
        });
    System.out.println("OK CLI keys and F1 help");
    try (var files = Files.list(Path.of("examples/audit"))) {
      for (Path file : files.filter(p -> p.toString().endsWith(".asm")).sorted().toList()) {
        String source = Files.readString(file);
        String expected =
            normalized(Files.readString(Path.of(file.toString().replace(".asm", ".expected"))));
        boolean error = expected.startsWith("!");
        String diagnostic = error ? expected.substring(1) : "";
        try {
          String result = engine.process(source);
          require(!error && result.equals(expected), file + " engine: " + result);
        } catch (IllegalStateException ex) {
          require(error && ex.getMessage().startsWith(diagnostic), file + " engine: " + ex);
        }
        Files.writeString(output, "previous output");
        Path log = scratch.resolve("cli.log");
        var process =
            new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Dfile.encoding=UTF-8",
                    "-Dstderr.encoding=UTF-8",
                    "-cp",
                    System.getProperty("java.class.path"),
                    "MainKt",
                    "/output_file",
                    output.toString(),
                    "/input_file",
                    file.toString())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
          process.destroyForcibly();
          throw new AssertionError("CLI timeout " + file);
        }
        require(
            process.exitValue() == (error ? 1 : 0), file + " CLI exit: " + Files.readString(log));
        require(
            error
                ? Files.readString(output).equals("previous output")
                    && Files.readString(log).startsWith(diagnostic)
                : normalized(Files.readString(output)).equals(expected),
            file + " CLI output");
        SwingUtilities.invokeAndWait(
            () -> {
              area(true).setText(source);
              press("Полный проход");
            });
        awaitEditor();
        SwingUtilities.invokeAndWait(
            () -> {
              if (error) {
                require(errors().getText().startsWith(diagnostic), file + " GUI diagnostic");
              } else {
                require(errors().getText().isEmpty(), file + " stale GUI diagnostic");
                require(area(false).getText().equals(expected), file + " GUI output");
              }
            });
        System.out.println("OK " + file.getFileName());
      }
    } finally {
      SwingUtilities.invokeAndWait(() -> frame[0].dispose());
      Files.deleteIfExists(output);
      Files.deleteIfExists(scratch.resolve("cli.log"));
      Files.delete(scratch);
    }
  }
}
