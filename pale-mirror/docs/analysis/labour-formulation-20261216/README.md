# Трудовые ограничения: стоимость повторных решений

**Поставлено улучшение поиска у владельца CP-модели:** после добавления трудового ограничения следующий ограниченный поиск получает последний кандидат как необязательный solution hint. На трёх сохранённых essential-моделях получены допустимые для этой фазы OPTIMAL-кандидаты, где исходный вариант давал FEASIBLE либо UNKNOWN. Это локальный результат; устойчивость heap и длительной экономики остаётся непроверенной.

Продолжение [P1 и первого replay](../simulation-performance-20261216/README.md) по указанию пользователя «Приступай». Код/сохранённые модели использованы до нового мира. Баланс, рецепты, торговля, мировые ресурсы, назначения, JVM, лимиты, таймауты и бюджеты не менялись; push отсутствует.

## Причина работы и выбранное изменение

Цепочка: bounded forecast dispatcher → ProductionPlanningContinuation → отдельный CpSolver для очередной CP-фазы → labour separation → при новом cut возврат/yield → следующий поиск. CpSatLabourEnvelope проверяет необходимую общую ёмкость рабочего в датированных окнах. Даже OPTIMAL текущей ослабленной модели может потребовать нового cut. Такой кандидат не является допускаемым результатом.

В исходном `CpSatProductionPlanning.refineLabour` после нового cut происходил возврат до существующего `hint(solver)`. Следующий поиск не получал именно последний кандидат как подсказку; возможная более старая подсказка могла оставаться. Это не потеря learned clauses и не установленный дефект корректности. Последний кандидат заведомо нарушает новый cut, поэтому полезность подсказки требовала измерения.

Изменён только этот владелец модели: после FEASIBLE/OPTIMAL и реально добавленного cut вызывается существующий `hint`. Он записывает значения переменных, присутствующих в solver response; новые auxiliary variables остаются без hints. Ограничения/проверка `refine=false`, резервирование, признание результата и отдельный valid witness/fallback сохранены. Подсказка не становится ограничением или публикацией. В Portfolio drafts используют одну модель; повторное обновление hints от одного response не создаёт конфликтующих назначений. CPU этой работы учитывает прежний worker/scheduler.

## Ограниченные автономные проверки

До запусков сформулированы гипотезы, наблюдения и stop в raw `experiment.json`, `cross-model-plan.json`, `hint-experiment.json`. Одна попытка ограничена 120с wall /60с CPU /2GiB RSS /80calls. Модель protobuf и labour companion — из сохранённого запуска8149; восстановление metadata проверяет неизменность исходного protobuf. Параметры прежние:1worker, seed1, probing0, wall cap0.2→0.8→2с. Автономные Java-процессы работали при остановленном Minecraft.

Сначала проверен выбор максимально нарушенного окна вместо первого нарушения. На12 он дал16calls/29.34с против22/38.40с при равном objective; на10 —7/7.39с против14/21.38с с лучшим candidate. На3 получил тот же UNKNOWN за18calls/12.95с против5/3.45с, расходуя172dated terms вместо30. **Эвристика не внедрена:** выигрыш смешанный, наиболее нарушенный cut не обязательно доминирует другие и может увеличивать модель.

Затем отдельно проверен hint при исходных cuts:

| Сохранённая essential-фаза | Исходный: calls / phase wall / outcome | Hint: calls / phase wall / outcome | Process CPU, исходный → hint |
| --- | --- | --- | --- |
|12 |22 /38.40с /FEASIBLE |9 /12.07с /OPTIMAL |39.90 →13.82с |
|10 |14 /21.38с /FEASIBLE |9 /2.43с /OPTIMAL |22.78 →3.76с |
|3 |5 /3.45с /UNKNOWN |12 /4.20с /OPTIMAL |4.69 →6.31с |

Точные значения CPU, качества, terms/моделей и все журналы — `comparison.json`, `*-replay.stdout`, `*-replay-result.json`. Для3 получен новый пригодный кандидат за большее время, чистое ускорение не заявляется. У hint objectives12/10/3 равны соответственно64209704/165736619/3228670 и совпали с bound в финальной CP-фазе. Это не глобальная оптимальность полного production query.

Wall caps дают вариативность даже с seed1: прежний baseline12 имел14calls/23.8с вместо свежих22/38.4с. Одного коэффициента ускорения экономики из этих данных нет. Ни отсутствие утечки, ни стоимость всей invocation8 replay не устанавливает. Серверная проверка ниже не является повтором исторического исчезновения mining opportunity.

## Проверки и поставка

Source commit `7944dc0f2425c4cd624149787083919bbcd77d47`, clean/detached. Изменены один production-метод и один содержательный тест: общий бюджет рабочего допускает две партии суммарно, но FREE100–200 запрещает вторую до200 и разрешает до300. Тест защищает датированный допуск от принятия недопустимой подсказки; не доказывает ускорение. 99focused +18continuation/publication checks PASS, NeoForge jar/verifyPackagedJar PASS; логи и summaries сохранены. Существующие UNKNOWN/fallback случаи проверены planning suites. Read-only Sol review существенных ошибок не нашёл. Codebase Memory обновлён native incremental17:41UTC, content current;7не-Java partial files остаются известной границей индекса, Java LSP привязан к implementation.

Применены [pm-release-verification](../../../.agents/skills/pm-release-verification/SKILL.md) и [pm-test-server-ops](../../../.agents/skills/pm-test-server-ops/SKILL.md). Pack-owned preflight, publish и checksum installer PASS; HTTP-hosted SHA512 и фактически установленный jar совпали. Visuals прежний. Старый8149jar сохранён `baseline-8149.jar`; не заменялись чужие изменения.

- SHA256: `f8e751b56dd9c90edd513136b740c7331551a13f1c8b6472f4a234a707d5caca`.
- SHA512: `bdc5a65f707e5cec2b3e9f0248e326e69a6325f7f66b69f98c2fb25866dc7688291b696c92da4d2f7a166df6c179dc766417ca2472dfad906a23ed228bce30bb`.

Native contract заранее сохранён в `native-check/experiment.json`: тот же мир/БД, обычный background, максимум120с READY, memoryfloor2GiB или runtime failure раньше; JFR и native stop в finally. Штатный совместимый clean-resume явно связан с предыдущим SHA25672f18f..., без обхода checkpoint gate. Ни HOT, ни игроков, ни clock acceleration, ни resources/assignments.

Fresh identity/deploy-verify PASS: wrapper538863/JVM538908, runtime `/home/rd/far-frontier-server`, мир `economy-observation-current-seed140-20261216`, incarnation `0203ae44-2db0-4025-bb6e-ed3ca6dfe92a`, БД `pm_economy_observation_20261216`. READY UTC17:45:14, stop decision17:47:15 `WALL_DEADLINE`, clean save17:47:19 tick120632. Median19.996TPS; первый стартовый интервал9.30, последующие около20. MemAvailable min6.90GiB; это не тест долгосрочной памяти.

JFR:567solve,255OPTIMAL/292FEASIBLE/20UNKNOWN,93query. В срезах план7:515→522 с ACCEPTED_DOMESTIC_PREFIX,10:365→382 и11:584→596 с ACCEPTED_CONTINUATION; отказов в сохранённых rejectionReasons нет. Наличие нового плана не приписывается завершению всех его фоновых сравнений. **8:566 прежний**, KEEPING_PROGRAMME_DURING_URGENT_PREFIX; DOMESTIC task12988 продвинулся к joint-value/events:1 (18slices,11.87с CPU,82.52с queued), PORTFOLIO task12989 завершил2из3внутренних query, но ready=false. Полный новый план8/снятие всех его препятствий этим двухминутным запуском не доказаны; guard не обходился.

## Итог, границы и дальнейшее решение

Внутреннюю работу улучшили на выбранной причинной границе: поиск использует проверенный экспериментом hint, не меняя допустимого множества или права на эффект. Длительный прогон питания пока преждевременен: остаются возраст полного прогноза8 и рост живой кучи при длительной работе. Недостающий факт для8 — адресно сохранённая последовательность его моделей/фаз; следующая проверка должна сначала обеспечить фильтр/резерв диагностического бюджета, затем ограниченно захватить именно его task/query. Повторять захват глобальных первых8 либо запускать многосуточный мир без этого не обосновано. Host resource isolation остаётся отдельной инфраструктурной рекомендацией, не достаточным объяснением всех задержек.

Raw `/home/rd/proj/pale-mirror-work/labour-formulation-20261216/`:202MB, SHA256 manifest104файла, frozen replay sources/logs, comparison, test/package/preflight/publish/install, native JFR/Linux stats/diagnostics/identity/clean receipts. Исходные P1/P0 архивы сохранены. Финальная проверка в `final-state.json`: сервис inactive/dead, Resultsuccess/exit0; JVM/wrapper и collectors538842/538988 отсутствуют,25565/25575 закрыты; native marker/owner stop сохранены. Все task-owned replay/test/package/capture/collector sessions собраны, активного эксперимента нет. БД-контейнер/чужие процессы и сервисы не останавливали и не перенастраивали. Свободно около78.6GiB, выше64GiB резерва. Source clean, pack tracked clean с прежней `.f0v-baseline/`; governance protocol/material-flow WIP и frozen audits сохранены. Финальная доставка — source7944dc0f2, проверенный установленный jar, этот отчёт и CONTINUITY; без push.
