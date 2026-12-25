# ACT-01 · Согласовать проекцию полномочий жителя

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

ResidentEconomy.facts:338–344 и ResidentHandle.actuationFacts:88–94 читают volatile в разном порядке. D071 и D079 содержат дополнительные повторения.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResidentEconomy.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResidentOwners.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCargo.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedLogistics.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedTrade.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ActorActuationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ReceivingContinuationTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Сопоставить порядок failed, authority, body и проверку epoch на 409,452,797 против 550,597. Для D071 проверить источник займа и для D079 привязку текущего тела отдельно.
2. Извлечь только чистую сборку по уже прочитанным значениям. Оставить чтения и wake на месте. Для каждого совпадения отдельно доказать совпадение guard и момента чтения.
3. Проверить неизвестного актора, отсутствие публикации, смену поколения и движение между чтениями.

## Готово, когда

Нет кэширования полномочий и новых обращений к volatile. Для каждого ID записано, совпадают ли условия допуска.

## Остановиться, если

Слияние меняет порядок чтений или делает смешанную пару действительной. Оставить отдельные методы.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3ActorActuationTest' --tests '*.FrontierV3ReceivingContinuationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D071 · INVESTIGATE

Сопоставить чтение актуального тела и привязку актора на одинаковых снимках, сохранить порядок volatile.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCargo.java:237 sourceActorCurrent`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResidentEconomy.java:442 sourceActorCurrent`

### D079 · INVESTIGATE

Сопоставить чтение актуального тела и привязку актора на одинаковых снимках, сохранить порядок volatile.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedLogistics.java:1040 actuation`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedTrade.java:710 actuation`

### H11 · INVESTIGATE

Согласовать проекцию полномочий жителя

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResidentEconomy.java · CC 139 · касаний 24`
