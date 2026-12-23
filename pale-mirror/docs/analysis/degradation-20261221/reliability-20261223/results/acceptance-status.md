# Матрица текущей проверки

| ID | Уровень | Результат и остаток |
|---|---|---|
| D01 | А, М | А: повтор исторических B/D и полный контрольный короткий capture, 167 структурированных записей. Candidate e51: два отказа с восстановлением и точным TAKE2/consume2/meal, одна попытка UNKNOWN. [Свидетельство](diagnostic-game.md). |
| D02 | М, И | М: типизированная регистрация/публикация/разрешение owner waits; предыдущий trace 33 WAIT_RESOLVED. И: реальные зависимости stock и physical publication, 111 WAIT_RESOLVED, 3 открытых. [Свидетельство](diagnostic-game.md). |
| D03 | М | М/Python тесты; A/B bounded off/on/off 200 TPS, изменение CPU между off окнами не позволяет выделить инкрементальную стоимость; статус.md 03:56. |
| D04 | М, И | М: exact released authority/held tool, continuation/nativePending excluded; e1b4d5c3c incomplete trace even without local gap now HOLD_COVERAGE_INCOMPLETE, 34 Python PASS. [Тесты](owner-regressions.md), native положительная orphan граница не воспроизведена. |
| D05 | М, А | М/А: 83 exclusion в контрольном capture; B complete 350tick capture девять принятых source requests без подтверждённого старта/назначения, 18 обычных work permission refusals, exact example resident:1-25 retained tool, `ordinaryWork=false`, demand/staffing/authority true. [Three evidence](three-network.md). Нехватка мотыг и отсутствие маршрута требуют своих точных полевых границ. |
| D06 | М, И | М: возраст и физический прогресс отдельно, наблюдение 51 obligations; native B 41 ages, имеются новые effects/physical progress при возрасте1000, длинный цикл двух целей отдельно не воспроизведён. |
| D07 | А, С | А: контрольный [435563,436876] complete, 0 issues; ранее event-limited captures признаны неполными. Candidate e51: два полных игровых архива, 0 integrity issues. B off/on/off exact 200 TPS; полный [436439,437460], 6441 events, 0 issues; event-limited day14 отдельно incomplete. 3A actual cost и два read-only guard recoveries20→200 same world/process/session, backfilled exact receipts; `status.md` 05:28/05:53/05:55. |
| D08 | А, С | А/С: живой A 7200/7200, 30/30, 0 gaps/issues, synthetic late receipt PASS. B COMPLETE 7200/7200, no gaps/issues; first/last 30 days and exact same-tick wheat boundary documented. [L01](solo-pair.md). |
| P01 | М, И | М: отсутствие груза допускает release; полевая проверка pending. |
| P02 | М, И | М: accepted cold/native receipt before reconsideration, scoped suites; полевой replay pending. |
| P03 | М, И, С | М: альтернативная разрешённая точка порта сохраняет исходную portion, grant, trip; native pending. |
| P04 | М, И | М: точный возврат 3 пшеницы, 6 суммарно, no second take, release after stock receipt, snapshot+event roundtrip PASS. |
| P05 | М, И | М: durable WAITING_RETURN без receiver; склад принят и единственная сдача; отдельно native closure/reopening pending. |
| P06 | М, И | М: пересмотр остатка от фактического account, существующие LogisticsOwnerWorkTest PASS. Нужен native. |
| P07 | М, И, С | М: PARKING, exact progress/fuel, release, другой worker и один выход PASS; native+restart pending. |
| P08 | М, И | М: активный recipe не отдаёт worker до Park; точный maintenance отдельные регрессии, native pending. |
| P09 | М, И | М: station recipe receipt и output separate; прогоны existing ProductionStationOwnerTest PASS, native pending. |
| P10 | М, И | М/И: exact stale goal/grant/profile/geometry отказ отклонён FrontierV3RouteNavigationTest; late stock receipt recovery и format14 read13. [Точные тесты](owner-regressions.md), native stale+material replay недостаточно подтверждён. |
| P11 | И, С | И, С: clean pair restart при TO_STORE dirt1, exact journal seq4244→4279, одна PLACE после рестарта, инструмент возвращён. Производственная выдача pending. [Свидетельство](game-h06-restart.md). |
| P12 | И, С | И, С: e51 два реальных отказа, последние 4 bread taken/consumed без дублирования, stock0/meals30. Сам рельеф изолированной опоры ранее установлен в B/D. [Свидетельство](diagnostic-game.md). |
| H01 | И, К | И, К PASS: полный клиент, 20 TPS, resident:1-24, t22046 COLD MOVE → t22073 RUNNING/INDEXED → t22111 RETIRED/NOT_INDEXED → t23202 ровно одна еда (TAKE 2 → consume 2 → nutrition); [игровое свидетельство](game-h01.md). |
| H02 | И, К | И, К: точная рука и владелец подтверждены при материализации, coal1 сохранён и сдан ровно один раз. Физический карман с fungible не прочитан; [свидетельство](game-h02-h04.md). |
| H03 | И, К | 0dd: actual ACKNOWLEDGE t30953 (physical coal effect), уход и COLD, единственная сдача того же coal1, tool damage2 и возврат. Точная команда до/после native ack в интервале 3 ticks не установлена; [свидетельство](game-fenced-return.md). |
| H04 | И, К | И, К PASS: COLD→HOT→COLD при возврате инструмента, тот же item, damage2, склад slot0. [Свидетельство](game-h02-h04.md). |
| H05 | И, К | И, К PASS: источник HOT до тела, тело вернулось COLD при HOT источнике; точный item физически один и учёт сохранён через DETACHED. [Свидетельство](game-h05.md). |
| H06 | И, С | И, С: сохранённая парная граница, тот же lot1 и одна PLACE, exact tool damage4; специальный NO_PATH в той же передаче не наблюдался. [Свидетельство](game-h06-restart.md). |
| F01 | М, А | М/А: test_forecast_accuracy 12−8=4, revision 9 separately, duplicate event ignored. |
| F02 | М, А | М/А: zero actual/null WAPE, missing window, capacity/upper-bound distinct. |
| F03 | М, И | М/И: FrontierV3OwnedCropDemandTest.currentMealGrantsExcludeTwoRetainedWorkersFromSourceCapacityUntilRelease PASS; live condition pending. |
| F04 | М, И | М/И: owned crop demand/production chain/economic assessments scoped PASS; реальные общие ресурсы сверить B. |
| F05 | А, С | А/С: живые immutable rows B, исправлена ошибочная категория old sourceCapacity (не extraction). [Смысловая коррекция](forecast-scope.md), L01 full 63 publications, 5 independent wheat/bread horizons and other items, plan inputs/logistics schema2 3/12 предстоят. [L01 F05](solo-pair.md). |
| F06 | М, А | М/А: no algorithm change before supported cause. М/А: семь отложенных input packets из предшествующего исследования, A/B равны 9/9 записанных границ, 3/3 новых 32 advances, 2/2 полных replay (352 и384 advances), оба feasible common witness0. Исторические original outputs не воспроизводятся ни одной из текущих версий; native day14 EVENT_LIMIT до claim. [Отдельное сравнение](forecast-heldout.md). Текущий native admission и фактическая причина полевого расхождения pending. |
| G01 | И, С | М/И: TransportJourney/GroupedCargoHandoff/PersistentPilotTransport PASS; actual trade group pending. |
| G02 | М, И | М/И: TransportDispatchReservation/SavedProvision PASS; isolated scenario pending. |
| G03 | М, И | М/И: actual cargo owner handoff/recovery tests PASS; explicit partial mission native pending. |
| G04 | М, И | М/И: GroupedCargoHandoff and TransportRecovery PASS; detached 1ff30c73c repeats exact export/import/acknowledge/complete after snapshots, quantity verified at each title boundary 2/0 fail; persistent game restart pending. |
| G05 | М, И, С | М: 65144c22b changes rejected loaded segment to group PAUSED and preserves admissions/cargo, starts alternate once; native pending. |
| G06 | М, И | М: receiver replacement PASS; 1ef6e176f normal + two blocked second receipt variants PASS, сохранены exact remainder и финансовое удержание. Additional a1fc07c6a 3/0 fail: second remainder retarget to actual buyer overflow after first receipt, two unavailable intervals; exact lot0/lot1 different accounts, one paid sale and released roles/claims. Обратная передача импортированного остатка поставщику не предусмотрена действующими правами, требуемый G06 возврат к продавцу не закрыт. |
| G07 | М, И | М: AttachedCargoFatality and TransportGroupResponsibility PASS; actual group scenario pending. |
| G08 | И, К | М: body/resource recovery suites; client materialized, native group change pending. |
| G09 | А, С | М/А: manifest projection and trace custody; long group receipts pending. |
| L01 | Одно, 30 жителей, 30 суток | A COMPLETE 7200/7200, 30/30 0 gaps, published terminal pair SHA996ef28e…; [контроль](solo-a.md). B COMPLETE 7200/7200 on 0dd, no gaps/issues; terminal SHA b36b405d…, paired mean hungry A8.342/B11.340, summary [L01](solo-pair.md). |
| L02 | Одно поселение с клиентом | H01 PASS с полным клиентом e51 и 20TPS. H04 PASS, H02 точный предмет и канонический груз, H05 PASS, финальный 0dd повтор H01 и PREPARED successor, H03 частичная граница ACK; [игровое свидетельство](game-h01.md). |
| L03 | Три поселения, 30 суток | r44 derived control e63a7733b and candidate adeccab8c. A 720000 ticks complete, 7058 unique samples, 26/30 strict days + five 1-tick cadence deviations, zero gaps/issues, 64/64 material balances exact, no paid trades. Natural network [audit and control](three-network.md). Terminal pair SHA96f5ab3710… PASS. B activation in progress. |
| L04 | Штатные 12 поселений, 30 суток | 12-town A/B pending; old archives protected. |

Точные имена тестов, команды, observed model states, дополнительные test-only/analysis-only commits и ограничения — [owner-regressions.md](owner-regressions.md).
