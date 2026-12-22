# H01. Еда через границу присутствия игрока

Профиль frontier-v3-natural-solo-30, seed140. Независимый мир reliability-solo-game-r2-seed140-20261223. Registered world 3d21aee6-2abf-4687-97be-19b02eb2fd05, process c1da6c5b-7f01-4c57-ad11-750424a5f3d2, e51db932d, SHA256 JAR 47c70ae58648bc19fb1378730a93c3fb0d41dbb56390cb0f5fb73622ade33ca6. Ускорение завершено до подключения клиента на t19545, затем обычные 20 TPS. Настоящий NeoForge-клиент стандартного модпака, loaded_mod_inventory PASS, собственное подключение, присутствие в измерении поселения и уход в Overworld. Никаких изменений пищи, склада, владельца задания или агента.

Один житель resident:1-24, UUID 040011f2-0f68-3418-9d57-3139afdf0558, claim:household-meal-resident-1-24-1 generation9.

| Tick | Состояние |
|---:|---|
| 22046 | COLD, UNMATERIALIZED, epoch0, MOVE, nativePresent=false, NOT_INDEXED, bodyColdTravel=true, питание 0 |
| 22073 | HOT, RUNNING, epoch1, MOVE, nativePresent=true, INDEXED и observedExact позиции |
| 22111 | COLD, RETIRED, epoch1, MOVE, nativePresent=false, NOT_INDEXED |
| 23039 | Подтверждён TAKE 2 bread, lot:initial-public-stock-1, transfer/1 |
| 23201 | Подтверждён RESOURCE_CONSUME/1, тот же lot2 |
| 23202 | Подтверждён результат meal-result:settlement:1/resident:1-24/1, mealsBefore0 → mealsAfter1, сытость1948 |
| 23208 | RETIRED, nativePresent=false, mealPhase NONE, mealsConsumed1, stock60→58 |

Native pilot PASS, runId 3113ac6b-9d9b-4043-bcd9-ecab18b81dc8. Complete JFR [20350,23363], 6841 нормализованное событие, termination OPERATOR_STOP, issues []. Ровно три эффекта данной еды, каждый подтверждён. Тот же execution/generation во всех трёх. Материальный расход и эффект питания сверены отдельно.

Сохранено в /home/rd/proj/pale-mirror-work/economic-reliability-20261223/solo-game-r2/.

- h01-client/manifest.pmv3.jsonl SHA256 ffbc5dbf0df3376cd9abe27c8aee1ba03946b2b5bcaf3dac7cbf8f08e9a315b9, native manifest, setup receipt, client log.
- h01-trace/archive/events.jsonl SHA256 fa6c8e7c88119ce26ce179d1be0f7d48f21f429d64e866eeed75a54386789413.
- h01-trace-stop.json: manifest, точное окно и завершение записи.

H01 принят. Остальные H-сценарии проверяются отдельно.
