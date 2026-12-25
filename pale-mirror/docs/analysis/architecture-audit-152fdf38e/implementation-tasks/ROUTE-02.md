# ROUTE-02 · Объединить сверку дорожных материалов

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

D038. matchesSource в двух владельцах использует ExactInventory и разные типы наблюдения с одинаковым sourceItemId.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RouteConstructionStateSupport.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RouteMaintenanceStateSupport.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RouteConstructionMaterialLoadObservation.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RouteMaintenanceMaterialLoadObservation.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/RouteConstructionProcessIntegrationTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/RouteMaintenanceProcessTest.java`

## Порядок

1. Сопоставить :174 и :317 с источником при точном количестве, меньшем остатке, другом слоте и другом предмете.
2. Передавать только inventory, sourceItemId и count в пакетный предикат. Ноль означает отсутствие предмета. При положительном количестве нужен ACTIVE в MAINTENANCE_CONTAINER. Не вводить иерархию наблюдений. Вызовы списания и повторного планирования оставить раздельными.

## Готово, когда

Сохранены результаты для одинаковых входов, пустого инвентаря и отрицательных вариантов.

## Остановиться, если

Правила обслуживания и строительства расходятся по допустимому количеству.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.RouteConstructionProcessIntegrationTest' --tests '*.RouteMaintenanceProcessTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D038 · MERGE

Одинаковая проверка источника материалов при строительстве и обслуживании дороги.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RouteConstructionStateSupport.java:174 matchesSource`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RouteMaintenanceStateSupport.java:317 matchesSource`
