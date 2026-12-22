# Как устроены экономические решения в пяти играх

[Выводы исследования](README.md) · [Реестр версий](sources.csv) · [Данные для сравнения](matrix.csv)

## Спрос

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | Колония ведёт раздельные пожелания о работниках и товарах. Их можно сопоставлять с доступной перевозкой. | [AIColony.java · 1010-1039](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/AIColony.java#L1010-L1039) |
| Unknown Horizons | Суммируется текущее потребление домов за тик. Для досок, кирпича и инструментов есть условные величины, зависящие от развития. | [settlementmanager.py · 285-308](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/settlementmanager.py#L285-L308) |
| Widelands | У экономики есть целевые количества и открытые заявки. Для указанного района учитывают одновременно местный и общий запас. | [economy.cc · 514-570](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/economy/economy.cc#L514-L570) |
| 0 A.D. · Petra | Для ближайшей потребности берут первый готовый к планированию заказ каждой очереди и вычитают фактический запас. | [queueManager.js · 58-76](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/queueManager.js#L58-L76) |
| MineColonies | Фермер проверяет наличие поля, расходников и мотыги перед выходом. Отсутствие инструмента может остановить подготовку. | [EntityAIWorkFarmer.java · 206-264](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/entity/ai/workers/production/agriculture/EntityAIWorkFarmer.java#L206-L264) |

## Объём

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | Для хозяйства создаётся пробная копия, на ней проверяются назначения жителей. Здесь единица решения — человек на рабочем месте. | [ColonyPlan.java · 1111-1140](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/ColonyPlan.java#L1111-L1140) |
| Unknown Horizons | В целевом выпуске учитываются другие поселения владельца, их импорт, экспорт, производство и коэффициент потребления. | [settlementmanager.py · 338-357](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/settlementmanager.py#L338-L357) |
| Widelands | Районный ориентир в этой ветке равен общей цели, делённой на число районов с округлением вверх. Для неравных по площади деревень такой способ груб. | [economy.cc · 520-531](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/economy/economy.cc#L520-L531) |
| 0 A.D. · Petra | Потребность разных горизонтов переводят в темпы сбора через 30, 60 и 300 секунд. Текущий запас сначала уменьшает ближайший дефицит. | [queueManager.js · 79-154](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/queueManager.js#L79-L154) |
| MineColonies | Минимальный складской запас задаётся в стопках. Новая заявка покрывает не больше одной стопки и величины дефицита. | [MinimumStockModule.java · 108-142](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/buildings/modules/MinimumStockModule.java#L108-L142) |

## Истощение

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | При отрицательном потоке отношение запаса к чистому расходу проверяется на порог пяти ходов. Для сырья вычитают потребности текущего строительства. | [ColonyPlan.java · 1279-1316](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/ColonyPlan.java#L1279-L1316) |
| Unknown Horizons | Желаемый запас связан с потреблением и экспортом на время резерва. Строительная составляющая в отдельной функции пока нулевая. | [resourcemanager.py · 242-256](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/resourcemanager.py#L242-L256) |
| Widelands | Для неактивного источника оценивают опоздание с учётом времени пути и срока заявки. Если простою пока ничто не угрожает, назначают повторную проверку. | [economy.cc · 911-944](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/economy/economy.cc#L911-L944) |
| 0 A.D. · Petra | Желаемые темпы дополняются оценкой фактической добычи. Эти расчёты сами по себе не гарантируют, что запас переживёт задержку. | [basesManager.js · 378-402](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/basesManager.js#L378-L402) |
| MineColonies | Срабатывание связано с фактическим недобором. При наличии эффекта исследования порог выше четверти цели. Это не прогноз скорости расхода. | [MinimumStockModule.java · 121-140](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/buildings/modules/MinimumStockModule.java#L121-L140) |

## Мощность

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | Резерв сырья защищает строительную программу от переработчиков. Модель здесь не отслеживает остаточную прочность отдельной мотыги. | [ColonyPlan.java · 1302-1321](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/ColonyPlan.java#L1302-L1321) |
| Unknown Horizons | Необходимые последовательные стадии ограничиваются минимумом производительности. Учитываются только обязательные по логике цепи дочерние ветви. | [productionchain.py · 281-300](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/productionchain.py#L281-L300) |
| Widelands | Для создания имперского фермера требуются носильщик и коса. Это цена создания работника, а не ежедневное списание износа. | [init.lua · 5-16](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/data/tribes/workers/empire/farmer/init.lua#L5-L16) |
| 0 A.D. · Petra | При нехватке рабочих защищаются очереди восполнения работников. Для первого источника пищи есть исключения из приостановки. | [queueManager.js · 415-449](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/queueManager.js#L415-L449) |
| MineColonies | Из рецепта формируются потребности в ингредиентах. Проверка предков защищает от ряда циклических заявок. Она не гарантирует возобновление всей отрасли. | [AbstractCraftingRequestResolver.java · 144-251](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/requestsystem/resolvers/core/AbstractCraftingRequestResolver.java#L144-L251) |

## Выбор

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | Если назначение ведёт к близкому голоду, его откатывают и пробуют пищевое направление. Перебор локальный. | [ColonyPlan.java · 1274-1302](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/ColonyPlan.java#L1274-L1302) |
| Unknown Horizons | Взаимозаменяемые варианты складывают мощности вместе с импортом. При расширении пробуют доступные варианты по ожидаемой стоимости. | [productionchain.py · 148-194](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/productionchain.py#L148-L194) |
| Widelands | Для открытой заявки подбирается подходящий источник и оценивается срок исполнения, затем пара попадает в очередь приоритетов. | [economy.cc · 906-944](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/economy/economy.cc#L906-L944) |
| 0 A.D. · Petra | Если ресурс уже распределён, допускается перенос недостающей части из менее приоритетной очереди. Проверяется возможность закрыть конкретный ресурс. | [queueManager.js · 320-355](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/queueManager.js#L320-L355) |
| MineColonies | Исполнители сортируются по приоритету и типу запроса. Исключённые исполнители пропускаются. | [RequestHandler.java · 123-188](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/requestsystem/management/handlers/RequestHandler.java#L123-L188) |

## Конкуренция

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | Работу с дефицитным сырьём проверяют с учётом других обязательств. Альтернативный трудовой ресурс — тот же житель. | [ColonyPlan.java · 1302-1349](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/ColonyPlan.java#L1302-L1349) |
| Unknown Horizons | Заявка резервирует производительность по всей цепочке. При частичном удовлетворении избыточные квоты освобождаются. | [resourcemanager.py · 162-179](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/resourcemanager.py#L162-L179) |
| Widelands | Учитываются приоритет здания, стоимость пути и время ожидания. Для высшего приоритета предусмотрено безусловное преимущество. | [request.cc · 282-330](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/economy/request.cc#L282-L330) |
| 0 A.D. · Petra | Ресурс распределяется по приоритетам и потребностям очередей. Если первая позиция обеспечена этим ресурсом, вес очереди по нему снижается. | [queueManager.js · 243-303](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/queueManager.js#L243-L303) |
| MineColonies | Склад делит поставку по доступному количеству и создаёт дочерние задачи доставки. По этому участку нельзя вывести глобальную оптимальность распределения. | [AbstractWarehouseRequestResolver.java · 256-307](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/requestsystem/resolvers/core/AbstractWarehouseRequestResolver.java#L256-L307) |

## Стабильность

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | После назначения оценивают, когда склад опустеет или переполнится. По этой границе назначают новый пересмотр. | [AIColony.java · 365-384](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/AIColony.java#L365-L384) |
| Unknown Horizons | При изменении доступного выпуска пересчитывают действующие квоты, сохраняя приоритеты. Это обещания потока, а не физический груз. | [resourcemanager.py · 394-429](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/resourcemanager.py#L394-L429) |
| Widelands | Заявка превращается в передачу через отдельную процедуру. Наличие потребности и отправка предмета — разные стадии. | [request.cc · 412-453](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/economy/request.cc#L412-L453) |
| 0 A.D. · Petra | Повторный перенос ограничивает признак переключения. Перед началом снова проверяется цена, которая могла измениться. | [queueManager.js · 335-382](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/queueManager.js#L335-L382) |
| MineColonies | При отмене сначала разбираются зависимые запросы, затем очищаются связи. Возможность переназначить родителя отделена от выполнения дочерней работы. | [RequestHandler.java · 399-470](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/requestsystem/management/handlers/RequestHandler.java#L399-L470) |

## Кризис

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | Опасное назначение отклоняется уже на модели. В проблемной ситуации возможен повтор на следующем ходу. | [AIColony.java · 322-365](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/AIColony.java#L322-L365) |
| Unknown Horizons | Сначала пропорционально сокращаются низкие приоритеты. Если этого мало, они обнуляются и сокращаются старшие. | [resourcemanager.py · 401-427](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/resourcemanager.py#L401-L427) |
| Widelands | AI имеет режим становления базовой экономики и условия выхода. Это не доказательство автоматического возвращения в режим при голоде. | [defaultai.cc · 2416-2456](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/ai/defaultai.cc#L2416-L2456) |
| 0 A.D. · Petra | Степень ограничения второстепенных очередей зависит от численности рабочих. При паузе освобождается внутренний бюджет очереди. | [queueManager.js · 415-460](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/queueManager.js#L415-L460) |
| MineColonies | Неподготовленный фермер остаётся на стадии подготовки со статусом остановки. Это важный контрпример для полностью автономного мира. | [EntityAIWorkFarmer.java · 243-265](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/entity/ai/workers/production/agriculture/EntityAIWorkFarmer.java#L243-L265) |

## Торговля

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | В проверенной ветке товары с отрицательным скорректированным выпуском пропускаются. Более строгая защита части склада присутствует в комментарии и не действует. | [AIColony.java · 765-790](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/AIColony.java#L765-L790) |
| Unknown Horizons | Внешняя торговля проверяет запасы, грузоподъёмность и деньги, сопоставляет покупку с продажей и создаёт миссию судна. | [internationaltrademanager.py · 78-130](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/internationaltrademanager.py#L78-L130) |
| Widelands | До отправки обе стороны проверяют готовность партии, товары и свободных носильщиков на месте. Взаимный запуск выполняется после обеих проверок. | [market.cc · 354-405](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/logic/map_objects/tribes/market.cc#L354-L405) |
| 0 A.D. · Petra | При выборе товаров учитываются остатки и желаемая добыча. В показанной ветке еда исключена из первого прохода. Это не реальная перевозка пайков между нашими селениями. | [tradeManager.js · 158-207](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/tradeManager.js#L158-L207) |
| MineColonies | Проверенный путь склада заканчивается заявкой на местную доставку. Из него нельзя заключить, что реализованы договор, оплата и рейс независимого поселения. | [AbstractWarehouseRequestResolver.java · 285-307](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/requestsystem/resolvers/core/AbstractWarehouseRequestResolver.java#L285-L307) |

## Стоимость

| Игра | Механизм и границы применимости | Код |
|---|---|---|
| FreeCol | До назначенного хода часть перерасчётов пропускают. Начальный верхний интервал этого пересмотра — 15 ходов. | [AIColony.java · 243-269](https://github.com/FreeCol/freecol/blob/1d382ac14210540dbd5443112ee0440c7f43c556/src/net/sf/freecol/server/ai/AIColony.java#L243-L269) |
| Unknown Horizons | Потребление жилых домов кэшируется на текущий тик. Пересчёт повторного обращения в том же тике не нужен. | [settlementmanager.py · 285-307](https://github.com/unknown-horizons/unknown-horizons/blob/b5b7cbf2502ea9b64a4018038484d0de5a10b113/horizons/ai/aiplayer/settlementmanager.py#L285-L307) |
| Widelands | Планировщик задач AI ограничивает число задач одной итерации и меняет его при отставании. Это не лимит всего движка логистики. | [defaultai.cc · 296-344](https://github.com/widelands/widelands/blob/9746dcea8b5c1ad8b3bbb60a7c0fce9ff61d85ea/src/ai/defaultai.cc#L296-L344) |
| 0 A.D. · Petra | Основной проход бота после старта запускается на каждом восьмом шаге с фазой по игроку. Это распределяет вычисления во времени. | [_petrabot.js · 97-124](https://github.com/0ad/0ad/blob/61a3b9507d974084e6badb88a0826bd89a6d5b8b/binaries/data/mods/public/simulation/ai/petra/_petrabot.js#L97-L124) |
| MineColonies | Глубина обхода цепочки предков ограничена. Минимальные остатки в рассмотренном модуле проверяются с условием загруженности блока. | [AbstractCraftingRequestResolver.java · 226-252](https://github.com/ldtteam/minecolonies/blob/04e845e935a6a08fa05bec91e8842fdf98ef3f60/src/main/java/com/minecolonies/core/colony/requestsystem/resolvers/core/AbstractCraftingRequestResolver.java#L226-L252) |
