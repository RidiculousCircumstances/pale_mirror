# BODY-01 · Объединить проверку идентичности тела

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Три matches:106–136 повторяют проверку тела с разными обязательствами по содержимому.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3StoredBodyImage.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ActorCarrierComposition.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3StoredBodyImageTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3IndependentStoredBodyTest.java`

## Порядок

1. Проверить расхождение epoch, residence, здоровья, типа, владельца и рук.
2. Вынести совпадающее ядро из 108–113,119–124,128–133 в private matchesCore с декларацией, поколением и наблюдаемой позой. Сохранить порядок короткого замыкания.
3. Ambient проверяет ядро, Scene сравнивает руки при наличии, ActorBody требует обе руки, attachedStorage, departurePose и pockets.

## Готово, когда

Три исходные сигнатуры сохранены. Тест различает отсутствующее указание руки и заведомо пустую руку.

## Остановиться, если

Хотя бы одна разновидность подтверждает чужое поколение или теряет проверку конкретного типа.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3StoredBodyImageTest' --tests '*.FrontierV3IndependentStoredBodyTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
