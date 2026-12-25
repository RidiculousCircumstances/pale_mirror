# FIELD-02 · Упростить вход в prepareWorker

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость FIELD-01.

prepareWorker:828–1158 имеет CC 207. Особо важно различие между отсутствием наблюдения и отказом в новом предложении.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedFieldWork.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationWorkReview.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PreparationAdmissionTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3FieldSelectionAttemptTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationOwnerContinuationTest.java`

## Порядок

1. Отдельно проверить непустой пакет с EFFECT и нативным ACKNOWLEDGE, отсутствие person, authority, body и actuation.
2. Вынести условие эксклюзивного ответа и чистое чтение первой отсутствующей предпосылки в два именованных метода. Сохранить удаление из readyActors, home.wake и refuseOffer на прежних местах.
3. Не выполнять повторный поиск, не менять tentative и не отказывать уже назначенному работнику как новому.

## Готово, когда

Причины отказов и число пробуждений совпадают, готовая работа не теряется, обычная подготовка не попадает в быстрый путь.

## Остановиться, если

Вспомогательная функция повторно читает изменившийся снимок либо требует второго реестра ожиданий.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3PreparationAdmissionTest' --tests '*.FrontierV3FieldSelectionAttemptTest' --tests '*.CultivationOwnerContinuationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H04 · ISOLATE

Упростить вход в prepareWorker

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedFieldWork.java · CC 207 · касаний 33`
