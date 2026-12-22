# Повторное создание тела и окончательная версия

## Доказанный отказ e51

В игровом мире solo-game-r2 resident:1-11 имел физическую epoch2 и SAVED_DEPARTURE_PROVED. При подходе игрока к месту следующей работы возник PREPARED epoch3. Вернувшаяся из региона старая native копия была точно сопоставлена и отброшена, лог 02:44:05.144: imageMatches=true fenced=true removed=true absenceRenewed=false. После ухода игрока тело RETIRED, bodyColdGate NO_COLD_CUSTODY, returnRead=true, departurePending=true, bodyDepartureSaved=false. Повторное приближение из соседней свободной точки не разрешило PREPARED epoch4/NOT_INDEXED. По t55968 признак сохранялся. Эта версия не закрыла H03.

0dd82fd9f разрешает renewal положительного прежнего receipt после отброса exact возвращённой копии и при PREPARED более новой физической эпохи. Требуются соответствующие identity, imageMatch, fence, RESUME_COLD tombstone; RUNNING successor не разрешён. Regression тест непосредственно проверяет возвращение сохранённого custody при уже PREPARED successor после отказа adopt, один последующий adopt, отказ повторного renewal. Полный конечный NeoForge 992/0 fail/7 skip, architecture/debt/package PASS. Native library c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928 неизменна. Установленный и подключённый клиент SHA256 be55251c461b76b2e6fe15ab0f675f56c7446e6d19a0e8c4a735aede0731321d.

Новая игровая пара solo-game-r3, world 8abe9354-69b1-4318-a4f2-ede04b84848f; прежний e51 мир/БД сохранены в terminal-solo-game-r2-20261223.

## Фактическое повторение H01

На конечном артефакте native pilot появился рядом с resident:1-24 в t22076. Предикат точной высоты visit не завершился из-за рельефа. Проверенное фактическое состояние t23072: RUNNING INDEXED, MOVE, epoch1, тот же UUID. Для завершения этого наблюдения управляемый временный pilot был перемещён штатным серверным адаптером в Overworld t23479; команду и снимок состояния сохранил отдельный скрипт. Actor RETIRED/saved, mealPhase MOVE t23956, подтверждён COLD travel t25294, к t26960 одна еда, mealPhase NONE, nativePresent=false. Точное материальное потребление на этот раз за пределами первой JFR записи — не утверждается на основании отсутствующего события.

Наблюдаемое замедление H01: JFR [19798,24557] содержит 528 отдельных записей NO_PATH actor1-24 с тем же order/generation9 на последовательных геометрических версиях; при этом один выбранный контакт и одна обязанность. Сначала HOT при меняющейся геометрии, после ухода долгое ожидание, затем реальное продолжение. В данном окне отсутствовал коррелированный эффект, поэтому 528 строк RECOVERY_UNKNOWN; поздняя публикация actor mealsConsumed1 фиксирует эффект уже за окном. Это отрицательный пример задержки, отличный от дефекта fence. Точное доказательство H01 e51 с тремя эффектами остаётся в отдельном [отчёте](game-h01.md).

## Два повторных PREPARED → RUNNING

Использован реальный полный управляемый клиент, отдельный native runner с интервалом ожидания и уникальным временным игроком. Операторский автомат перемещал только этого игрока на обычной скорости 20 TPS, без изменений тела, груза, еды, геометрии. Сохранены точные команды и read-only снимки, затем временная сессия завершена штатной очисткой. Такой способ исключил непредсказуемый предикат высоты visit.

- resident:1-24: t27094 RETIRED epoch1 saved receipt, t27097 PREPARED epoch2, точное положение занято игроком (лог SPACE_OCCUPIED), после перемещения игрока в сторону t27145 RUNNING INDEXED, departurePending=false, returnRead=false; t27184 RETIRED epoch2 saved receipt, returnRead=false.
- resident:1-1: COLD маршрут к фактической точке добычи с сохранённым предыдущим телом, t30801 PREPARED epoch2 при занятой точке, t30819 ещё PREPARED, t30821 RUNNING INDEXED с полным снятием предыдущего receipt. В обоих опытах новая физическая эпоха не застряла. Логи exact возвращения подтверждают успешные absenceRenewed=true для epoch1 и epoch2. В этих двух эпизодах не удалось независимо поймать момент чтения старой копии именно внутри PREPARED; узкая ветвь доказана регрессионным тестом, а реальный уход/возвращение и новое физическое действие подтверждены.

## H03: физическое действие и граница подтверждения

Resident:1-1, mining-work:settlement-1-8. t30953 read-only наблюдение ACKNOWLEDGE, nativePresent=true. Сразу после него игрок перемещён в Overworld, следующий снимок t30956 уже TO_STORE. t30979 RETIRED, bodyDepartureSaved=true. Целостная JFR [30658,32421], 13833 события, 0 issues:

- t30953.29 exact tool damage1→2, holder тот же;
- t30953.32 ровно один подтверждённый EXTRACTION coal1, lot:mineral-mining-work-settlement-1-8-6;
- t31194.19 ровно один подтверждённый PLACE того же лота на складе, без второго захвата;
- t32420 точный tool возвращён в container:1-depot slot2 с damage2.

Подтверждены физический эффект и сохранность при уходе, фактический предикат ACKNOWLEDGE был достигнут. Времени применения команды между наблюдением t30953 и следующим снимком t30956 недостаточно для строгого утверждения, что native acknowledgement произошёл после телепорта. H03 имеет частичное подтверждение точного порядка, нарушение сохранности отсутствует. Эта оговорка сохраняется в матрице.

## Свидетельства

/home/rd/proj/pale-mirror-work/economic-reliability-20261223/solo-game-r3/

- h01-fenced-client/manifest.pmv3.jsonl SHA256 94056837181c6f8ca17b63b8e121fd8f0dad7df81dcb9b38aa424429503cc656; operator departure/tail, h01-fenced-movement-all.json.
- body-return-controller.jsonl SHA256 83d23c184e1e4aad5f28af4629e4d7c49d91fbe3df3fa58d842eacbcc4409411.
- miner-ack-controller-r2.jsonl SHA256 06d50b686d332f85a3b8dbbd3a492bf817c6b8cda4d1e2bc6f4872ad4e959ac0.
- h01-fenced-trace/archive/events.jsonl SHA256 2e6269cff58eb6693e358d3fefa8bc5f310ccf57357ce9f4f3d03d7bbf5bb950.
- body-return-trace/archive/events.jsonl SHA256 b7af3d78cf4f40eaf7cddf4091b2a8b80c63529989286272c46d707ee5b3ba51, [27090,30621], 25896, complete.
- miner-ack-trace/archive/events.jsonl SHA256 de6763270e1272b6ac5f0714593256435a0905a246501857ac5c768ca4edc3fd.
- fenced-runtime-before-restart.log, managed-player-client, сценарии и scripts repeat-native-body.py / native-miner-controller.py в корне исследования.
