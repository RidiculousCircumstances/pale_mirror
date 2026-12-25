# SERVICE-01 · Свести чтение задачи санитарного обслуживания

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

D060 и D061. Совпадают pendingTask:83,200 и nearby:105,260.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/DecontaminationProcess.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/SettlementServiceWorkProcess.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/DecontaminationProcessTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/SettlementServiceWorkProcessTest.java`

## Порядок

1. Проверить отсутствие задачи, две подходящие задачи и точки по обе стороны радиуса. Зафиксировать порядок выбора.
2. Вынести два чистых запроса в один пакетный помощник без кэша. Не объединять планирование работ, последствия и события.

## Готово, когда

Порядок выбора и граничное расстояние неизменны. Тесты не вычисляют ожидание через общий код.

## Остановиться, если

Нужна новая зависимость между процессами или получаются разные источники данных.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.DecontaminationProcessTest' --tests '*.SettlementServiceWorkProcessTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D060 · MERGE

Два процесса ищут ту же стратегическую задачу и применяют одно условие близости.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/DecontaminationProcess.java:83 pendingTask`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/SettlementServiceWorkProcess.java:200 pendingTask`

### D061 · MERGE

Два процесса ищут ту же стратегическую задачу и применяют одно условие близости.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/DecontaminationProcess.java:105 nearby`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/SettlementServiceWorkProcess.java:260 nearby`
