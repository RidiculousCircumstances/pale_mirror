# H05. Раздельная смена режима источника и тела

Нативный полный клиент, seed140, e51db932d, обычные 20TPS. Игровой resident:1-5, UUID a4e8508b-fbfe-3a0c-ac1c-48b615027578. Источник container:1-depot, проверяемый точный предмет item:bootstrap-native-mineral-settlement-1-1, slot5, condition131/3. Начальное COLD наблюдение t34862: источник DETACHED, физических slots нет, но каноническое владение предметом зарегистрировано. Это различие не трактуется как пустой склад.

| Tick | Фактическое состояние |
|---:|---|
| 34889 | HOT источник, nativePresent true, 5 физических slots, точный предмет slot5/count1/damage3/registered |
| 34897 | Тело того же жителя COLD, UNMATERIALIZED, NOT_INDEXED, epoch0 |
| 34997 | Тело HOT RUNNING INDEXED, epoch1, тот же UUID |
| 34999 | Источник всё ещё HOT, тот же зарегистрированный точный предмет |
| 35001 | Тело всё ещё RUNNING INDEXED |
| 35024 | При повторном подходе к складу HOT источник, предмет slot5 неизменен |
| 35052 | Житель RETIRED NOT_INDEXED, epoch1; источник всё ещё HOT |
| 35054 | HOT источник: четыре физических slots (разрешённые естественные операции), проверяемый предмет всё ещё ровно один в slot5, damage3 |
| 35120 | После ухода игрока из измерения источник DETACHED, nativePresent=false |
| 35122 | Канонический предмет остаётся slot5/damage3 |

Native pilot PASS, runId 33a39050-5e5b-480d-aabc-1eaea5830d99. Промежуточные PREPARED и RUNNING с nativePresent=false видны в нативном manifest; переход RETIRED завершён с тем же UUID и epoch. Верификация физического предмета при двух появлениях источника и сохранённого владельца во время DETACHED. Отдельная смена режима тела при неизменном HOT источнике подтверждена.

Первая попытка остановлена оператором после того, как игрок физически оказался на y81 при запросе y86. Predicate точного положения не закрывался, хотя прямые диагностики t32280–32281 подтвердили HOT склад / COLD resident / exact item slot0. Сохранены `h05-client-first`, `h05-first-edge-direct.json` и трасса первой попытки. В повторе использована фактическая поверхность y81, поэтому штатный visit завершился. Никаких изменений мира или предметов.

Свидетельство /home/rd/proj/pale-mirror-work/economic-reliability-20261223/solo-game-r2/h05-client-r2/manifest.pmv3.jsonl SHA256 a95c23f010c4ee5bdccc6b17904cce1787a26b6be4fc12605d6ca332696a354a; client log, setup receipt и кадры в той же директории. H05 принят.
