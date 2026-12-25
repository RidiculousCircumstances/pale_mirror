# GEO-01 · Зафиксировать общее правило соприкосновения границ

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

D001 относится к api и visuals. В frontier существует одноимённый планировщик, он вне задания.

## Исходники и проверки

- `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/AuthoredSettlementSitePlan.java`
- `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/VisualBounds.java`
- `pale-mirror-visuals/src/test/java/io/farfrontier/palemirror/visuals/genesis/SettlementLayoutPlannerTest.java`

## Порядок

1. Сверить AuthoredSettlementSitePlan:222 и именно visuals/genesis/SettlementLayoutPlanner:445. Проверить касание, пересечение, зазор в один и два блока, диагональ, высоту и отрицательные координаты.
2. Если допустимо расширение API, разместить одно неизменяемое вычисление рядом с VisualBounds. Сохранить исходную арифметику, порядок осей и совместимость обоих поставляемых модулей.
3. При раздельных версиях JAR сначала оформить требования к согласованной поставке.

## Готово, когда

Сохранён результат валидации и планирования. Отдельная версия visuals не начнёт вызывать отсутствующий метод.

## Остановиться, если

Нет подтверждения совместимости API и visuals. Оставить оба пути и парные тесты.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-visuals:test --tests '*.SettlementLayoutPlannerTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D001 · MERGE

Проверка соседства VisualBounds с допуском в один блок должна совпадать при планировании и валидации.

- `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/AuthoredSettlementSitePlan.java:222 touchesOrOverlaps`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/SettlementLayoutPlanner.java:445 touchesOrOverlaps`
