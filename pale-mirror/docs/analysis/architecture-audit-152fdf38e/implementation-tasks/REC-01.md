# REC-01 · Подтвердить защиту от запоздавшей проекции

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск высокий · зависимость —.

Z062 и P016 относятся к одному типу. Отложить исключение, пока не понятна действующая проверка lateLoad.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ClosedProjectionFence.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierSceneLeaseStateSupport.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/persistence/SceneLeaseRecoveryTransitionTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/FencedRecoveryStateTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. От обработчика возвращения ранее закрытой сцены найти применение tombstone, идентификатора владельца и поколения. Сопоставить с rejects:16–22.
2. Проверить позднюю загрузку старого поколения, чужого владельца, отсутствующую запись и действующую аренду. Отдельно показать разницу режимов rejectMissingTombstone.
3. При эквивалентности передать в DEL-02 результат проверки, иначе описать пропуск и оставить тип.

## Готово, когда

Есть вызывающий путь и доказательство исхода для каждой разновидности либо зафиксирован пробел защиты.

## Остановиться, если

Нельзя подтвердить эквивалентность. Не удалять тип только по нулю ссылок.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.SceneLeaseRecoveryTransitionTest' --tests '*.FencedRecoveryStateTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### Z062 · INVESTIGATE

Установить, кто отвергает позднюю проекцию после закрытия, до удаления всего типа

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ClosedProjectionFence.java · 23 строк`

### P016 · INVESTIGATE

Установить, кто отвергает позднюю проекцию после закрытия, до удаления всего типа

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ClosedProjectionFence.java:18`
