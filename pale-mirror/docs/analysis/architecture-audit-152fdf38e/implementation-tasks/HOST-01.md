# HOST-01 · Сверить контракт сохранения с активным исполнителем

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск высокий · зависимость —.

architecture.yml:77 называет FrontierPersistenceIo, у writer нет внешнего входа. Требуется установить, какой путь реально обеспечивает запись.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierPersistenceIo.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PersistentHost.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PersistentHosts.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CheckpointStop.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3NavigationCheckpoint.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3NavigationCheckpointTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationCheckpointTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Проследить от реальной мутации до подтверждения записи для канонического состояния и одной физической операции. Выписать исполнителя, ограничение очереди, порядок, ошибку и условие завершения.
2. Сопоставить с PersistentHost.close:537–558, маркером CheckpointStop:18–31 и игнорированием устаревшего кэша. Отдельно установить необходимость запрета показа мира из StartupExposure.
3. Только при установленном эквиваленте подготовить изменение описания контракта и удаление неиспользуемой оболочки отдельной карточкой. Сейчас код не менять.

## Готово, когда

Есть цепочка точных вызывающих мест и доказательство порядка или описан разрыв. Кэш не используется как подтверждение долговечности.

## Остановиться, если

Обязательство не обеспечено. Нельзя считать отсутствие вызовов доказательством ненужности гарантии.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3NavigationCheckpointTest' --tests '*.FrontierV3OperationCheckpointTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### Z052 · INVESTIGATE

Установить действующую гарантию записи или запуска до исключения оболочки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierPersistenceIo.java · 19 строк`
- Упоминание `architecture.yml`

### Z117 · INVESTIGATE

Установить действующую гарантию записи или запуска до исключения оболочки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3StartupExposure.java · 13 строк`
