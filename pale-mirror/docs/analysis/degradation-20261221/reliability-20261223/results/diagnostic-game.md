# Полевые диагностические закрытия e51

Независимый игровой мир solo-game-r2, полные записи H01 [20350,23363] и H02/H04 [26067,28187]. Анализ существующим `tools/labour-observatory/labour.py reliability`, полный report.json и CSV в `solo-game-r2/h01-reliability.json/` и `solo-game-r2/h02-h04-reliability.json/`.

- H01: 93 инцидента, из них 49 WAIT_RESOLVED, 2 DECLARED_WAIT, 41 AGE_OBSERVATION, 1 STOCK_WAIT_RESOLVED.
- H02/H04: 183 инцидента, из них 62 WAIT_RESOLVED, 1 DECLARED_WAIT, 43 AGE_OBSERVATION, 74 ADMISSION_EXCLUSION, 3 REFUSAL_OBSERVED. 0 duplicate results, 0 duplicate events, 0 integrity issues. В открытом окне DECLARED_WAIT остаётся наблюдаемым ожиданием.
- Работа курьера resident:1-27 generation11, work:courier-resident-1-27-3, зависимость RESOURCE_BORROW/29 от RESOURCE_CUSTODY, t20881 ARMED → CONDITION_READY → REVIEWING → WAIT_RESOLVED. Другой пример — resident:1-28 generation13 work:courier-resident-1-28-6, PHYSICAL_EXECUTION publication revision31, ожидание с t26226 до t27555, READY и resolved. Наблюдаемый результат подтверждает путь пробуждения; потерянная подписка проверяется отдельно в модели.

## P12 — конкурент за остаток хлеба, повтор выбранного недоступного контакта

- resident:1-7 generation5, отказ t27571 на (-6575,71,5642), альтернативная точка (-6571,71,5638) в тот же tick. TAKE2 t27922, RESOURCE_CONSUME/30 t28083, meal-result:.../1 t28084.
- resident:1-21 generation11, отказ t27760 на той же точке, альтернатива (-6573,71,5644), TAKE2 t27871, RESOURCE_CONSUME/29 t28033, meal-result:.../1 t28034.
- Ровно один TAKE, один CONSUME и одно питание для каждого execution/generation, lot:initial-public-stock-1, тот же container:authored-f44e2af7-8312-352c-a5bc-cbea085a98a7. Earlier 1-7 t26395 отказ — RECOVERY_UNKNOWN, не приписан альтернативе без достаточного наблюдения.
- Живой срез panel в `solo-game-r2/p12-competition-panel.json`: t27868 total6/stored4/carried2, t27968 total4/stored0/carried4, t28068 total2/stored0/carried2, t28168 total0/stored0/carried0, meals30. Последний запас исчерпан двумя указанными выдачами и потреблением, дубликатов нет.

Первичные события и SHA в [H02/H04](game-h02-h04.md), отчёт по каждому отказу отдельно в movement_recovery.csv. Прямой физический источник изоляции опоры в этом опыте не обследовался, установлены фактические отказы контакта и конечные эффекты.
