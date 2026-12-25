# PRV-02 · Убрать два неиспользуемых метода position

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

P008–009. Активный путь читает координаты на 70,81 непосредственно.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/persistence/StrategicPlanPayloadCodecs.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/persistence/FrontierWorldPayloadCodecs.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/StrategicObjectiveProcessTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/HiveTerritoryPerceptionProcessTest.java`

## Порядок

1. Проверить регистрацию на 76–78 и 88–90 в FrontierWorldPayloadCodecs. Закрепить обратимость HiveTerritoryObserved и HiveSettlementObserved с отрицательными XYZ.
2. Исключить ровно две закрытые перегрузки position:108,111. Не менять inline-чтение и запись.

## Готово, когда

Байты и регистрация совпадают, обе разновидности читаются.

## Остановиться, если

Требуется изменить формат либо кодек используется по имени.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.StrategicObjectiveProcessTest' --tests '*.HiveTerritoryPerceptionProcessTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### P008 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением. Регистрация событий сохраняется, чтение XYZ встроено в активный кодек.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/persistence/StrategicPlanPayloadCodecs.java:112`

### P009 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением. Регистрация событий сохраняется, чтение XYZ встроено в активный кодек.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/persistence/StrategicPlanPayloadCodecs.java:109`
