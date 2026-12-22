# Надёжность II: ход исполнения

Контроль b9b3cb322, отдельный detached checkout, сборка и verifyPackagedJar PASS. Состояние основного стенда исходно B execution-b-seed140-20261222, namespace 6cc40b05…, 20TPS и ноль игроков, t274793. Сохранён собственный чистый stop, полный config совпадает с квитанцией; прежние B/A/solo/12-town архивы неизменны. Доступен Java22 toolchain, cargo отсутствует, неизменённая native SHA256 c3b8d3d1… повторно использована. Свободно 320G, предшествующие результаты 2.2G; память доступно 21GiB. Codebase Memory fixed root/index unavailable, чтение подтверждено по текущему исходнику; Serena initial manual read.

| Пакет | Статус | Свидетельство и остаток |
|---|---|---|
| 00 | Проверено исходное состояние | b9b3cb322 detached, старый B сохранён в prior-solo, конфигурация сверена. Контрольный исполняемый JAR b73a607c… |
| 01 | Проверено, длинный контроль идёт | 86e998463/47c629a9b, synthetic 7200/7200 при лимите панели 4096, повтор/поздняя квитанция; живой архив A уже >4599 срезов, gap=0. |
| 02 | Изменены наблюдения | 877a92651, типизированные owner dependencies и версии для очередей еды, логистики, леса, шахты, положения тела и оборудования. Scoped Java PASS; проверка новых полевых событий после поставки. |
| 03 | Частично проверено | 34 Python PASS; контрольный целостный операторский capture [435563,436876], SHA3210a687… 167 диагностических записей (83 исключения, 51 наблюдение возраста, 33 разрешённых ожидания). Два предыдущих capture достигли лимита, их полнота не утверждается. Стоимость и новое покрытие измерить на кандидате. |
| 04 | Модель проверена | 877a92651, сохраняемый WAITING_RETURN, точные лоты, выбор склада, смена контакта, stock receipt прежде Release. Проход возврата/roundtrip. 65144c22b также исключает склад после отказа сдачи. Интеграционная проверка остаётся. |
| 05 | Модель проверена | Станция подтверждает PARKING до Release, прогресс/combustion сохранены, другой оператор продолжает ту же партию и уникальный результат, повтор старого Start отклонён. Отдельная точная доставка/ремонт — существующие модели, нужны целевые полевые cases. |
| 06 | Модель проверена частично | Формат household 14, чтение 13; event/snapshot roundtrip. Scoped 89 production+logistics PASS и NeoForge; полные регрессии и физические окна предстоят. |
| 07 | Модель/интеграционные регрессии | matrix-scoped.log PASS, ResourceStockColdRecovery, ActorColdTravel, ColdEquipmentUse, HotRegion, существующие протоколы. Нативные переходы отдельно. |
| 08 | Подготовка | Изолированный полный клиент успешно materialized из pack183. Старый pinned pilot catalog имеет иной visuals SHA; создан локальный текущий каталог, серверный Java22 с исходным pinned hash найден. Пилот prepare в процессе. |
| 09 | Реализовано, локальные проверки | 47c629a9b, фактическая принятая portfolio publication отделена от execution assessment, срез с горизонтом и версиями, точные flow IDs; F01/F02 Python PASS. На старом A 2744/2744 срезов не имеют foodOutlook: старый observer смотрит только execution assessment. Нужна полевая выгрузка кандидата по доступным видам и срокам. |
| 10 | Проверки существующей логики | FrontierV3OwnedCropDemand/EconomicAssessment PASS, запрет обещания одного ресурса нескольким обязательствам. Алгоритм не менялся без доказанной причины расхождения. Сравнение отложенных входов после B. |
| 11 | Модели проверены | matrix-scoped.log PASS TransportJourney/Recovery/GroupedCargoHandoff/GroupResponsibility/DispatchReservation/SavedProvision/AttachedCargoFatality/PersistentPilotTransport. Trace roster/parcel revisions + panel manifest введены. |
| 12 | Исправлено восстановление сегмента | 65144c22b, точный отказ участника ведёт к PAUSED того же манифеста, новая допустимая formation точка, сохранённый отказ до смены геометрии/смены. Отдельный профиль трёх исходных узлов c13ac89b0, control-derived baea73f43; проверка фактической связности предстоит. Частичная сдача с обратной перевозкой и специальный живой рейс требуют проверки. |
| 13 | Подготовка | scoped matrix PASS, обе Python suites 37+34 PASS, candidate749ea5ad2 clean JAR a6b9a010…; architecture, debt, full NeoForge and package PASS, scoped d761 Frontier71 PASS; 47c full Frontier2483/20 baseline identical. d761 full Frontier still executing. Full current client prepared with exact artifact. |
| 14 | Контроль идёт | Solo A COMPLETE (2403,722403], 30/30, 7200/0 gaps/0 issues. Начальный t2468 30/60, 1498 baked, 1558 eaten, wheat4706/4494, stock212 grain/0 bread; exact sample-aligned residual0 for both. Hungry mean8.34, last day20.10, endpoint26/10zero. Speed20, terminal pair capture/verify SHA996ef28e… PASS, bootstrap retained. Candidate native scenario and B next. |
| 15 | Предстоит | Проверенная поставка, парные балансы, диагностика H, итоговые 3/12 результаты и возврат solo 20TPS. |

Архивы и логи: /home/rd/proj/pale-mirror-work/economic-reliability-20261223/.

[Матрица 45 сценариев](acceptance-status.md).

## Начальная карта границ

| Процесс | Право, носитель, ресурс | Ожидание и пробуждение | Необратимая граница, восстановление |
|---|---|---|---|
| Еда MOVE/TAKE | SettlementMealReview, authority grant, one lot promise, actor body | current movement refusal with goal/origin/profile/geometry; source publication or eligible station | stock transfer receipt; consumed nutrition exactly once. Prior control and B/D actual traces retained. |
| Поле/лес/шахта | work review owns job and source quota, exact equipment owner holds tool, stock owns output | route prep, geometry, stock/equipment replies, growth/shift; shared continuation | source effect + wear and material credit distinct; loaded crop/wood/ore remains with actor until deposit. |
| Production source/receive | HouseholdProductionJob + activity authority; cargo account identified by trip; ResourceStockState owns receipt | TO_SOURCE refusal can release empty visitor, destination alternate via existing following approach; new durable WAITING_RETURN when destination contacts exhausted; warehouse selected through shared receiving preparation. | Stock TAKE/PLACE; late result before motion state, release only when no held cargo. |
| Production station | ProductionStationOwnerState independent worker/recipe authorization | WORK/WAITING_ORDER and source/fuel/attendance dependencies | station machine applies stock operation once; explicit PARKING detaches current worker and retains complete machine state; fresh appointment names same operation and output. |
| Exact tool transport | ExactEquipmentState and reservation (holder), ProductionEquipmentReview maintenance and delivery | pending external transfer, native/source proof and alternate receiving | item ID and damage remain until actual receipt; no unconditional Release. |
| Logistics and trade | LogisticsReview, TradeReview with stock/finance; single permitted cargo | OwnerWait condition and following approach, owner publication, exact accepted operation | source/destination transfer and sale finance separate; earlier direct pre-pickup cancellation test. |
| Group transport | TransportReview/TransportOwnerState/ResourceCargoPermit; registered participants and actual manifests | provisioning, skill/route, cargo owner and finance receipts | export/import/ack distinct; every subsequent stage must validate actual parcel and participant. Existing fixture suite to exercise. |
| Observation/forecast | current panel and stock plan, ActivityTrace; no mutation | published owner versions and explicit dependences | existing event IDs, capture/session and stock effects; compact window export preserves before rotating retention. |

Дополнительные изменения: d76117cb2 точный склад для несомого оборудования/ремонтного назначения без снятия reservation, строгий единственный контакт exact machine, format13 decoding, частичный остаток/пустой источник. Scoped Java71 PASS. 69102b100/387f2b99b/749ea5ad2 — раздельные фактические CARGO_EXPORT, CARGO_IMPORT, CARGO_RECEIVED, LOCAL_SUPPLY, immutable group mission receipts, тесты наблюдателя PASS.

## 02:27 — проверка кандидата в процессе игры

Первое развёртывание 749ea5ad2 на отдельной игровой паре обнаружило реальный аварийный путь. При отсутствии активного JFR `FrontierV3ActivityTrace.scope` возвращает null; получение incarnation из диагностического scope блокировало публикацию прогноза в `FrontierV3OwnedProductionAllocation.adoptCompleted`. Исходные данные сбоя сохранены в `solo-game/failed-start`. Сохранён также неготовый мир/БД этого опыта, поэтому для повторной проверки создана независимая пара `solo-game-r2`.

e51db932d получает incarnation из зарегистрированного PersistentHost, независимо от режима JFR. SHA256 артефакта 47c70ae58648bc19fb1378730a93c3fb0d41dbb56390cb0f5fb73622ade33ca6. Целевые тесты, полный NeoForge, architecture и verifyPackagedJar PASS (e51-final-gate.log). Deployment и bootstrap PASS, чистый stop при t2065, повторный запуск и зарегистрированный observer PASS. В таблице forecasts сохранены четыре публикации мира 3d21aee6-2abf-4687-97be-19b02eb2fd05 (t559–6255), при этом JFR отключён. Повтор аварии за этот интервал отсутствует. Игровой сценарий H01 ещё выполняется; длительные опытные пары не начаты.

H01 PASS, [полевое свидетельство](game-h01.md). Полный NeoForge 992 теста, 0 fail, 7 skipped; финальный Frontier d761 2483/20, контроль b9 2475/20, имена всех 20 ошибок совпадают в точности. H02/H04 в процессе.
