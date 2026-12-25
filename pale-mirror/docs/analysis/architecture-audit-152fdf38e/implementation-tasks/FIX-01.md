# FIX-01 · Восстановить достоверность тестов назначения

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

Старая фикстура fixedPolicy:222 пропускает MEDICAL. Другие ошибки не обязаны иметь ту же причину.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/SettlementStaffingPolicy.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/SettlementStaffingPolicyTest.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ResidentWorkKind.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationStaffingScopeTest.java`

## Порядок

1. Сопоставить порты с ResidentWorkKind.values. Для фиксированного сценария без медицинского спроса задать явный нулевой порт тем же способом, что у других неактивных профессий.
2. Отдельно задать в данных число пригодных машин и участков согласно намерению тестов. Сохранить отрицательный тест missingDuplicateOrMismatchedFamilyDeclarationsFailClosed.
3. Сверить корректировку последней целой клетки с фактическим выходом фикстуры, не менять политику назначения.

## Готово, когда

Все 21 исходных сценария классифицированы, сохранены проверки неправильных портов и фактической доступности работников. Отдельно указан результат тестов квоты.

## Остановиться, если

Падает реальная бизнес-проверка при корректных данных. Передать воспроизводимый пример, не подгонять ожидание.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.SettlementStaffingPolicyTest'
./gradlew :pale-mirror-neoforge:test --tests '*.CultivationStaffingScopeTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### [tests](../handoff/tests.tsv)

Обрабатывать по одному файлу или одной группе с одинаковым хешем.
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/SettlementStaffingPolicyTest.java` 
