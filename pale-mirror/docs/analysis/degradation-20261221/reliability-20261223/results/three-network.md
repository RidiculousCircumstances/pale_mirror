# L03 — подтверждение естественной сети до длинного окна

Seed140. Три ранее выбранных существующих естественных узла из штатного двенадцатиузлового описания с перенумерацией 1–3. Профили `frontier-v3-natural-three-r43` и `frontier-v3-natural-three-r44`. Без подаренного хлеба/товаров, назначения покупателей, изменения рельефа или форсирования торговли.

| Узел | Anchor (x,y,z) | Жители | Стартовая казна raw |
|---|---|---:|---:|
| settlement:1 Ashcross | −1536,66,3072 | 30 | 100000000 |
| settlement:2 Hearthvale | −512,70,3072 | 30 | 100000000 |
| settlement:3 Clearwater | −512,65,5120 | 30 | 100000000 |

Численность и стартовые stock из реально применённого genesis manifest, начальные деньги по milestone00 начала окна. Полный список домовых stock, layout, инструментов и work permissions в `three44-a/milestone-00.json` и первой проекции. `initialStocks=[]` относится к stocks правил, обычный инструмент и натуральные источники остаются в genesis. Для прежних этих географических узлов документировано историческое реальное перемещение товара в двенадцатиузловом мире [real trade chain](../../../real-trade-chain-20261209.md); оно не доказывает нынешнюю доступность маршрута.

## Первый фактический старт r43

Manifest `a8edd384423b3cad1c8b2c7801dc655f8d5e872ce2564f2b0b49c45c7ceb5e48`, applied receipt и checksum подтверждены. 90 жителей зарегистрированы, первая штатная verification ожидала лишь60s с открытых listeners и истекла до регистрации (генерация/подготовка продолжалась); после регистрации повтор verifier PASS. Bootstrap clean stop около t2190, сохранена настоящая пара SHA `d749525e4733516b7e4253d0812abec6ae6e8ab86102ccab6e930c1ab7566d55` (`three-a/bootstrap-retained/verify.json`). Окно ускорения не открывалось. Raw immutable world/DB/config, original control baea73f43, artifact и проект сохранены.

Offline `NaturalNetworkAudit.java` читает существующий immutable natural genesis manifest, проверяет SHA payload и applied receipt, использует штатный `KnownPedestrianRouteKnowledge` и `CooperativePedestrianPlanner`, finite work. На точных действительных public street contacts Ashcross↔Hearthvale штатная regional ESTIMATED1165. Обе full chains: 1043 walking surfaces, штатная `KNOWN_SHORE_WATER_HANDOFF` с водой59 blocks от (−1090,62,3087) к (−1040,62,3097) и обратно; следующий сухой сегмент FOUND. Hearthvale↔Clearwater обоими направлениями `UNKNOWN_GEOMETRY`, недостающая (−512,56,4678); чтение SurveyedTerrain доказывает `cell=Optional.empty`, ground66 и текущая tile vertical band57..320. Первичный профиль не прошёл прямую проверку второго ребра.

## r44 observation-only изменение профиля

adeccab8c добавляет отдельный r44 с той же географией, тремя 30-person settlements, 2 survey links и тем же горизонтальным footprint, только глубина первоначального native terrain survey с8 до32. r43 неизменён для прежних manifest. Тест `NaturalWorldProfileTest.deeperThreeTownSurveyPreservesSitesAndEconomicRules` подтверждает одинаковые production, extraction, forestry, fields, tools, goods trade, stocks, work catalog, labour, resident life, expedition, layout и footprint. PASS. Derived control e63a7733b (baea + тот же единственный profile commit), JAR SHA `e119d6fd1ebaddf12f34573c2c644a27d50569f5edc2336f2e2204f1aabd959b`; package/architecture/debt/scoped PASS. Candidate adeccab8c JAR SHA `76f3f8bb68ebe2a146cdc4a5855009aeeaaafbd7f3b7e6ce085925012df2cd82`, NeoForge994 tests/0 fail/7 skips, package/debt/architecture PASS, exact full pilot prepared. Изменений экономического исполнительного кода после 0dd нет; observer c390 и отдельный r44 добавлены, остальные профили неизменны. Native SHA unchanged.

Контроль r44 applied manifest `498969c9bbb69799ca7e51a6eeab102d2e7ddcb4202588af64800e40780f4297`, bootstrap pair SHA `c8ab78eb76046706b26d3aa1880ceda2c21dcff52915aa9ca886f93196fced76`, durable save true, t2066. В исходной проблемной точке (−512,56,4678) теперь реально observed stone, tile range33..320. A↔H по-прежнему полная цепочка. H↔C прямое штатное ESTIMATE/COMPLETE всё ещё `UNKNOWN_GEOMETRY`, две другие реальные непознанные ячейки (−511,176,3905) и (−510,176,3904) внутри tile118..320, ground157. Глубина здесь не объясняет pending geometry. Обе ситуации сохранены в `three44-a/terrain-missing-probe.log` и `natural-network-audit.log`.

Проверка фактической связности через другой естественный известный waypoint `(-536,181,3896)` (не игровой приказ агенту) нашла полные пути обеих сторон. Штатный planner для каждой отдельной ноги разрешил настоящие известные поверхности, проверены оба направления и реальный water section.

| Связь | Региональная оценка | Найденный маршрут |
|---|---:|---|
| Ashcross→Hearthvale и обратно | 1165 | 1043 walking surfaces +59 blocks swim |
| Hearthvale→waypoint и обратно | 1072 | 1073 walking surfaces |
| waypoint→Clearwater | 1547 | 1483 walking surfaces в двух legs +30 blocks swim |
| Clearwater→waypoint | 1547 | 1467 walking surfaces в двух legs +30 blocks swim |

`three44-a/natural-network-waypoints.log` завершён с `forward=true reverse=true`. Итого доказано существование известных реальных связей трёх географических узлов; прямой запрос H↔C остаётся предварительно неопределённым до получения недостающих геометрических фактов. Не следует выдавать offline waypoint chain за фактическое решение агента по торговому пути или за гарантию совершения рейса. В естественном эксперименте не добавляются waypoints, ресурсы, сделки или назначения. Если прямой путь остался препятствием, искать реальные решения маршрутизации и заявки по retained trade transitions, а не подгонять мир.

04:36. Начало естественного A `(2603,722603]`, namespace8fcfd3be-65c2-4ee9-85e7-4fb19b7ab2ed, process c41a86ef-79eb-459d-9c6a-ac564182afff, observer session9f840292-f296-45fb-b20d-ccf88e1fbfe1, wrapper1165988. Целевые200TPS, фактические первые ~10k ticks 96,5TPS без queue backlog, max oldest34ms, lag182. Старый observer имеет эффективный cadence102. Нулевой список клиентов. Сохраняются все samples, receipts, контрольные diagnostics town1/2/3 и отдельный read-only traffic transitions. Перед запуском B проверить applied genesis и ту же физическую связь на экземпляре B.

## 06:44. Полное окно контроля r44

Сторона A завершила 720000 игровых тиков `(2603,722603]` и остановлена штатно. Терминальная пара `three44-a/terminal/` capture/verify PASS, SHA-256 `96f5ab3710c24fad784b94c4accf06fd46938200550c2ec32ef01a0502b54966` (см. `three44-a-terminal.log`). Runtime terminal t722878. Архив `window.sqlite` сохраняет 7058 уникальных панельных срезов, явных gaps/issues нет. Строго 26/30 полных суточных окон, пять единичных превышений nominal cadence102 на 1 тик, без пропуска целого интервала. `coverage-quality.json`: QUALIFIED_CADENCE_JITTER. Два защитных прерывания при неоднозначном read-only ответе tick/list, возобновления только после подтверждения скорости20, отсутствия игроков и прежней идентичности, дополнены 35 и 12 срезов. Фактическая скорость 95,43 TPS, средний host tick10,09ms, CPU56,32s на1000 тиков.

| Город | Зерно добыто | Хлеб выпечен/съеден | Приёмы пищи | Голод в конце | Нулевая сытость |
|---|---:|---:|---:|---:|---:|
| Ashcross | 4849 | 1584/1584 | 850 | 4 | 0 |
| Hearthvale | 4288 | 1422/1422 | 843 | 19 | 3 |
| Clearwater | 4513 | 1444/1444 | 833 | 12 | 4 |

Все 64 пар item/town material balance cuts имеют residual0 и по asOfTick, и по global cut. Казна каждого100000000 raw; paid/received0. Платных продаж и наблюдённых активных миссий0. Прямые legacy trade diagnostic ответы `response_too_large` (52) считаются неизвестными, а не отсутствием торговли. Day16/20 фактическая котировка bread RETAINED_MARGIN/releasable0 даже при наличии у Ashcross105 хлеба. Сохраняется ограничение вывода о G01/G08. Full window raw `three44-a`, `summary.json`, `sample-boundary-receipts.json`, `population-coverage.json`, `forecast-domain-table.json`, `performance-summary.json`, `group-snapshot-report.json`. Контрольные legacy forecast81 публикация, 10 независимых полных горизонтов.

06:44 установка B того же r44/seed140 на adeccab8c начата.

## 06:51. Старт B и независимая геометрия

Bootstrap clean stop2064 и deploy verification PASS. SHA-256 B applied genesis `d14900e433ee290430ad015cee4addebba5887c0ddd32e88394af4d7f1afa1c3`, seed140/r44, те же координаты и 90 жителей. Независимое создание мира дало различие в фактически покрытых геометрических ячейках, при одинаковых правилах, seed и исходной географии. A↔H точно прежняя длина1043+59 swim. Прямой H↔C UNKNOWN_GEOMETRY на новых ячейках (−507,194,3873)/(−506,194,3874). Обе ноги через тот же действительный waypoint (−536,181,3896) разрешены: H→waypoint1067, назад1065; waypoint→C1479 +30swim, обратно1463 +30swim. Реальная связность доказана, геометрия не побайтово равна контролю; разницу путей и случайные решения нельзя относить целиком к исполнительному коду. B не получает никаких искусственных указаний маршрута.

Окно `(2601,722601]`, namespace b920ed9c-f374-432b-aab7-db61238367e6, process28a4353e-60dc-4118-90ab-3e3efe1b8807, observer session5f4fef07-4922-4b46-86ef-46deb2a145cd. Milestone00 t2666, три казны по100000000 raw. Первые ticks до6162, queue0, lag91, oldest16ms, actual~96TPS.

### Раннее фактическое сравнение подготовки рынка (06:53)

Оба bounded JFR captures в первые 13k тиков полные. A `three44-a/early-trace/source`: 106 `group-trade-selection`, диапазон t12435–12737, текущий кандидат54/56 с 6 завершёнными, `LOCAL_TERMINAL_APPROACH`, oak_log от settlement:3, `PLANNING_NOT_REQUESTED`, без admission. B `three44-b/early-trace/archive/manifest.json` complete [12462,12812], 1023 нормализованных записей, issues0; raw149 group-trade events (37 selection, 31 route, 71 family, 10 candidate refusal). 17 LOCAL_TERMINAL_APPROACH, 11 PROVISIONING, 7 WAITING_ECONOMIC_SEARCH, 2 CREATED. Все 10 зарегистрированных отказов `PROVISIONING_FOOD_STOCK`: реальная доступность ration0 при 6, 8 или12 требуемых единицах. Среди выбранных к рассмотрению oak_log/oak_planks/bread/wheat/coal; и пешие, и pack-animal варианты. `early-trace/group-refusals.json` содержит exact candidate snapshots, полные valuation/provisioning facts. Это положительное доказательство поиска и отказа на конечном условии, однако не характеризует всё30-суточное окно и не подтверждает захват роли/груза.

В том же complete capture D05: 9 связанных принятых source requests (три по96 wheat и шесть на1–2 units log/coal/raw iron), ни одного подтверждённого назначения/старта/выпуска в этом bounded350tick окне. Отдельно 18 `INPUT:ORDINARY_WORK_NOT_PERMITTED` и 15 `NO_SELECTED_INPUT`. Например resident:1-25, field site cultivation-settlement-1-2, actual `harvestDemand=true`, `staffing=true`, `authorityPermits=true`, exact tool bootstrap-field-tool-settlement-1-0 revision26, однако `ordinaryWork=false`; наличие мотыги и выдача профессионального permission сами не дают разрешения начать работу. 120 availability observations со своим интервалом, 8 OBLIGATION_AGE без вывода о зависании, zero integrity issues. Отчёт `three44-b/early-trace/report.json/report.json` с точными исходными facts и `correlations.csv`/`decision_evidence.csv`.
