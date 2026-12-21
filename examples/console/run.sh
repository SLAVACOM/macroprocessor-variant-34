#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."

if [ "$#" -eq 0 ]; then
    cat <<'MENU'
Примеры макропроцессора 34
 1  Параметры по имени и значения по умолчанию
 2  Общий счётчик, VAR, SET, INC и DEC
 3  Вложенные условия IF
 4  WHILE с нулём и двумя итерациями
 5  Локальные метки в цикле
 6  Два макроса и общий итог
 7  Основной пример REPEAT
 8  Конфликт имён меток
 9  Ошибка — вызов до определения
10  Ошибка — позиционный аргумент
11  Ошибка — вызов макроса в теле
12  Ошибка — переход к пропущенной метке
 0  Выход
MENU
    printf 'Выберите пример (1–12) > '
    read -r choice || exit 0
else
    choice=$1
fi

case "$choice" in
    0) exit 0 ;;
    1) input=examples/console/keys.asm ;;
    2) input=examples/console/counter.asm ;;
    3) input=examples/audit/06-conditions.asm ;;
    4) input=examples/audit/05-loop.asm ;;
    5) input=examples/audit/22-loop-label.asm ;;
    6) input=examples/console/report.asm ;;
    7) input=src/main/resources/demo.asm ;;
    8) input=examples/audit/52-late-symbol.asm ;;
    9) input=examples/audit/02-forward.asm ;;
    10) input=examples/audit/07-position.asm ;;
    11) input=examples/audit/04-nested-call.asm ;;
    12) input=examples/audit/26-branch.asm ;;
    *) echo 'Введите номер от 0 до 12.' >&2; exit 2 ;;
esac

./gradlew -q --console=plain installDist </dev/null
echo 'Введите 3 для просмотра исходника, 2 для обработки, 4 для просмотра результата.'
exec build/install/macro-34/bin/macro-34 -interactive -input_file "$input" -output_file "build/console-$choice.asm"
