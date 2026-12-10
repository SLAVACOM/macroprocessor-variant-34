# Макропроцессор · курсовая работа, вариант 34

Дисциплина «Системное программирование». Вариант 34, UUID 637, таблица 1 на с. 14 заданий от 11.09.2026.

Один проход, макрос объявляется до первого вызова. Вложенные определения и вызовы макросов внутри тела запрещены. Условная генерация поддерживает IF/ELSE/ENDIF и WHILE/ENDW. Вызовы используют ключевые параметры. Локальные метки и ссылки на них переименовываются при раскрытии. На выходе получается текст для ассемблера.

[Пояснительная записка](Report-34-GUI.docx) · [Справочник по командам](docs/reference.md)

## Готовые сборки

[Готовые сборки для Windows и macOS](https://github.com/SLAVACOM/macroprocessor-variant-34/releases). GitHub Actions собирает архивы при публикации тега `v*` и проверяет результат запуска на каждой платформе.

## Запуск

Для сборки и запуска из исходников нужен JDK 17. Gradle Wrapper входит в проект. Откройте корень проекта в IntelliJ IDEA как проект Gradle, выберите конфигурацию «Макропроцессор 34» и нажмите Run. В открывшемся окне F1 показывает справочник.

Команды из корня проекта:

| Действие | Windows PowerShell | macOS Terminal |
|---|---|---|
| Собрать и проверить компиляцию | `./gradlew.bat build` | `sh ./gradlew build` |
| Открыть редактор | `./gradlew.bat run` | `sh ./gradlew run` |
| Собрать приложение со встроенной Java | `./gradlew.bat packageWindows` | `sh ./gradlew packageMac` |

На Windows запустите `build/windows/Macro34/Macro34.exe`. При переносе копируйте каталог `Macro34` целиком. Консольная точка входа расположена рядом, в `Macro34-CLI.exe`.

На macOS откройте `build/macos/Macro34.app`. Для упаковки нужен JDK 17 с `jpackage` под целевую архитектуру (Apple Silicon или Intel). Создание и запуск `.app` требуют проверки на Mac.

## Демонстрация и проверка

Демонстрационный макрос REPEAT раскрывает цикл с условием. Два вызова используют разные значения N, а команды JMP ссылаются на метки своих раскрытий. Вход находится в [demo.asm](src/main/resources/demo.asm), эталонный результат — в [result.asm](examples/result.asm).

Для варианта подготовлено 23 входов с ожидаемыми результатами и диагностикой. Полная проверка запускает Kotlin-ядро, консоль и Swing. Ей нужна графическая сессия.

```powershell
./gradlew.bat installDist
$classPath = (Get-ChildItem build/install/macro-34/lib/*.jar).FullName -join ';'
java '-Dfile.encoding=UTF-8' -cp $classPath checks/CompareModes.java 34
```

[Тестовые входы](examples/audit) · [Проверяющая программа](checks/CompareModes.java)
