> Уточнения второй проверки сведены в [матрицу](handoff/matrix.tsv). При расхождении использовать её и [очередь](implementation-tasks/README.md).

# Кандидаты на удаление и консолидацию

[209 файлов без входящих рёбер](metrics/zero-in.tsv), из них 163 без упоминания простого имени в других Java-файлах. 73 из 209 заканчиваются на GameTests.java. Проверка второго уровня читает таблицы CONSTANT_Methodref и InterfaceMethodref всех классов основного JAR с точной JVM-сигнатурой, в том числе ссылки из таблиц для лямбд. Среди 7615 приватных методов без конструкторов и synthetic найдено [110 без такой ссылки](metrics/private.tsv), в том числе 77 с Mixin в имени класса. Сканер не различает ссылки из мёртвого кода, не учитывает другой JAR и рефлексию. Отрицательный результат — повод для проверки.

|Решение|Объект|Доказательство и предел|
|---|---|---|
|DELETE, высокая уверенность|FrontierV3RouteNavigation.routeAdvice:271–274|Единственное точное слово во всём дереве и нет Methodref. routePlan с waterCrossing используется|
|DELETE, высокая|OwnedProductionDemand.labour():1934|Нет Methodref для ()Ljava/util/Map;. Перегрузка со списком нужна на 874 и 1811|
|DELETE, высокая|FrontierV3PhysicalService|Пакетный тип без найденных входов. Перед удалением повторить поиск|
|INVESTIGATE|FrontierV3ClosedProjectionFence|У private rejects нет ссылки. Сначала REC-01, подтвердить действующий путь позднего возврата и отклонения по tombstone|
|DELETE, высокая|FrontierV3PersistentHosts.stockObservation(level) и FrontierV3PersistentHost.stockObservation()|Единственная связь между аксессорами. Само поле участвует в тике|
|ISOLATE → DELETE, средняя|TradeReview.Input.offer|Сервер передаёт empty. Удалить только первичный приём после переноса тестов и проверки публичных потребителей|
|INVESTIGATE|FrontierPersistenceIo:10–18|Нет иных Java-упоминаний. Строка 77 architecture.yml всё ещё обещает общий исполнитель очереди. Проверить актуальный путь долговечности и исправить контракт до удаления|
|INVESTIGATE|FrontierV3StartupExposure:7, AmbientAdmissionPolicy, AmbientDepartureObserver|Ссылок не видно. Прежде определить, кто теперь запрещает показ мира после ошибки и отвечает за освобождение тел. Возможна потерянная регистрация|
|RETAIN до отдельного решения|TransportAnchor, ObservationPublisher, SemanticLayer, публичные типы Reference*|Внешние потребители или старый контракт. TransportAnchor всё ещё указан в docs/frontier-v3-contract.md:470. Сначала проверить требование точной опоры|
|RETAIN|PaleMirrorEvents, LifecycleEvents, клиенты, GameTests, mixin, JourneyMapPlugin|Точки внешней регистрации. Отсутствие Java-входа ожидаемо|
|RETAIN|TradeJob, TradeOwnerCodec, продолжение TradeReview|Восстановленное задание может владеть грузом или деньгами|

Не найдено оснований для кампании по удалению V2. Весь main frontier расположен в v3, встречающиеся импорты JourneyMap v2 относятся к чужому API. Искать устаревшие решения следует и внутри V3. Вторая волна очистки допускается только с отдельным доказательством для каждого оставшегося символа.

## Дублирование

1. FrontierV3StoredBodyImage:106–136 содержит три проверки одной идентичности. Ручное сопоставление выявило различия в содержимом рук и хранилищ. Общей должна стать только проверка ядра.
2. FrontierV3ResidentBodyActivities:407–496 повторяет сборку цели передвижения. Отличаются поколения и форма возврата инструмента. Выделять после расчёта MovementOrder.
3. FrontierV3OwnedForestryWork:1374 и FrontierV3OwnedMiningWork:523, retireColdStock. Одинаковое тело, разные типы владельцев. При исчезновении job и отсутствии state возможен путь к orElseThrow, достижимость требует проверки вызывающих условий. Не заменять неопределённость автоматическим отказом груза.
4. EquipmentContainerMove:144, EquipmentGroundLoss:62, EquipmentGroundPickup:56, EquipmentPlayerToss:76. Одинаковая проверка accepts включает смену неоднозначного результата только при том же operation, nativeTicket и nativeFingerprint. Общая функция имеет смысл только при сохранении конкретных типов. Одинаковое написание accepted у разных вложенных records не гарантирует одинаковую семантику.
5. FencedRecoveryPayloadCodecs:89,99 и FencedRecoveryStateCodec:74,84. Фазы и disposition выглядят одинаково, версии двух форматов могут эволюционировать независимо. Оставить раздельными до проверки совместимости форматов. Для пары curve в VanillaMinecartRailAdapter:286 и VanillaMinecartRouteRecord:421 сверить принадлежность слоя и соглашения координат. Эти небольшие повторы менее приоритетны, чем расхождения при продлении производства.
