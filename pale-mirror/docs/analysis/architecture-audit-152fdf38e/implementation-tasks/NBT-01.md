# NBT-01 · Сопоставить проверки адреса в GrayboxLedger

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск высокий · зависимость —.

P026–028. decodeClaim требует TAG_LONG, а load:261–264 сразу читает getLong. Объединение меняет смысл отсутствующего адреса.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxLedger.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteBlockWitness.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalStoresTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteWitnessTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PendingProjectionTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Составить тестовую таблицу для отсутствующего pos, неверного типа, нуля, другого адреса и дубля на путях claims, worksite и structural.
2. Сверить чтение на 261–280 и запись 286–308, идентичность сериализации старой записи. Сохранить текущий формат.
3. Если save и encodeClaim дают одинаковый результат, предложить один путь записи. По чтению приложить таблицу расхождений и решение о совместимости отдельно.

## Готово, когда

Доказано поведение на старых данных, изменение семантики явно отделено от удаления копии.

## Остановиться, если

Обнаружена неоднозначность старого формата. Не вводить новый отказ без решения о совместимости.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3PhysicalStoresTest' --tests '*.FrontierV3WorksiteWitnessTest' --tests '*.FrontierV3PendingProjectionTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### P026 · INVESTIGATE

Вспомогательная проверка TAG_LONG строже load. Сначала зафиксировать семантику отсутствующего pos.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxLedger.java:64`

### P027 · INVESTIGATE

Вспомогательная проверка TAG_LONG строже load. Сначала зафиксировать семантику отсутствующего pos.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxLedger.java:71`

### P028 · INVESTIGATE

Вспомогательная проверка TAG_LONG строже load. Сначала зафиксировать семантику отсутствующего pos.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxLedger.java:287`
