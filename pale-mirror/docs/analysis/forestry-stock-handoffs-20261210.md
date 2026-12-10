# Доступ к запасам во время подготовки лесозаготовки

Задание: устранить задержку сдачи древесины, проверить аналогичный допуск
у подвозящих зерно и топливо курьеров, затем измерить выпуск хлеба.
Площади/урожайность не менялись. Исходный код ad3f214e5, исправление d14b04b50.
Доказательства: implementation/build/resource-handoffs-20261210.

## Причина и границы

В ForestryOwner одновременно несколько jobs, но один client slot в ResourceStock.
ForestryWorkReview выдавал Borrow после завершения труда независимо от готовности
безопасного выхода. Native bridge мог подготовить эффект только с exitReady.
Утрата готовности выхода не освобождала уже подтверждённый Borrow. Поэтому
поиск выхода одного работника задерживал готовую сдачу другого. Это не общий
монопольный lock всех доменов поселения: у других клиентов свои слоты.

В сохранённой записи a0d28286-16f3-4bb7-adb4-9586dcf44ba2 лесоруб4-10/forest123
перешёл TO_STORE→DEPOSIT на3533279/16:48:35.711Z; Borrow подтверждён49:07.572,
PLACE7oaklogs49:08.375, DRAIN3535262/49:08.770. Всего1983тика/33.059секунды,
31.861секунды до Borrow. В это время forest124/4-11 держал Borrow
48:44.081..49:02.958, ожидая forestry-exit PLANNING→READY, затем совершил вырубку.
Это положительно наблюдаемая цепочка блокировки, а не измерение mailbox latency.

События из нескольких потоков в JSONL НЕ отсортированы по времени. Для пары
Borrow→Release сначала сортировать at, затем сопоставлять execution. Иначе
быстрые TAKE/PLACE одной операции превращаются в ложное удержание на время дороги.
Первоначальная оценка54секунды у курьера была такой ошибкой; исправлена пользователю.
После сортировки:63courier loan median0.056/max0.156с;103harvest0.078/0.382;
40meal0.038/0.158;18forestry2.514/18.876. Два forestry DEPOSIT→DRAIN:1983/264тика.
В исходной трассе5producererrors/state truncation: положительные эффекты пригодны,
но полный охват/отсутствие прочих сбоев этой записью не доказывается.

## Исправление и общий принцип

Borrow выдаётся при готовом выходе. Если выход устарел до записи эффекта,
подтверждённый loan становится Release; оплаченный WorkProgress, cargo, источник
и инструмент остаются. Pending Borrow ждёт ответа, затем действует то же правило.
Release должен быть принят ResourceStock и очищен в ForestryOwner, прежде чем
следующий job получает слот. EFFECT/ACK и submitted transfer сначала завершаются.
Принцип записан в docs/frontier-v3-execution-semantics.md.

LogisticsReview уже не заимствует при TAKE receivingPending и освобождает доступ
при потере authority/arrival/receiving. В PLACE capacityPending входит в unavailable,
также вызывая Release. Оснований менять его очередь или stock-ключи не найдено.
Mining/Cultivation не содержат выявленной forestry-exit зависимости под loan;
это статическая проверка конкретной границы, не гарантия всей их производительности.
Новый generic scheduler/второй ledger не добавлялся.

58focused checks passed:18ForestryDepartureLoan,30LogisticsOwnerWork,
10FrontierArchitecture. Новые регрессии: completed work без выхода не Borrow;
late accepted loan при потере выхода освобождается без потери труда; другой arrived
DEPOSIT ждёт завершения Release в обоих владельцах и затем получает новый Borrow.
Краткая ошибка fixture namespaced ids исправлена; окончательный прогон зелёный.
Clean-ref JAR/verifyPackagedJar passed. Reviewer db_retention_review read-only.

## Серверное подтверждение

Installed sha25614badb20e5e4e2c94ab4b27fa7bfcd115329dee101befd4dbb9c7919fa3d49b5,
process5fb1c7c8-ad90-4dcc-aece-1f4bfcc39e70 REGISTERED3590161/330.
Совместимый штатный joint world/database restart, без reset/grants/HOT.
Первый native capture5261376c-7ffb-46bf-b5d5-27d24853ca6b завершён:
COLD60TPS/0players/no grants; exact3590515..3614515. 57149events,
0sequence gaps/0JFRloss/5producererrors/statesTruncated. Две реальные сдачи:
7logs за423тика/7.044с,2logs за157тиков/2.607с;14forestry loans median1.534,
max4.975с. Другой день/исходные условия: это наблюдение, не paired speedup.
Redwillow9timber effects/36planks output/34bread output/34meal. Региональная
витрина наблюдала304bread/327meal, но100gap entries/87dropped snapshots не
позволяют объявить это исчерпывающим выпуском/потреблением. Баланс не доказан.

## Остаток подтверждения: готовые результаты ждали обычный обход

forest125:17:32:28.592 DEPOSIT3607516→30.676Borrow→32.625фактическийPLACE7→
35.636DRAIN3607939. Остаток2.084/1.949/3.011секунды по этим границам.
Home.ready будил лишь обычную economic очередь. Registered current adapter
обрабатывал только route continuation внутри WORK, а готовый stock результат
в этом контуре не продолжал. Couriers/fields/stations уже имели adoption lane.
Mining проверен: currentReceipt/cargo continuation уже есть, не изменён.

Исправление2a5c70e1f использует существующий completion registry/budget:
готовый owner receipt принимается общей с normal-path функцией; затем только
retained stock consequence либо arrived TO_STORE/DEPOSIT получает consequence
review. Это происходит до route/WORK guard, поэтому доступ освобождается и FREE.
Подготовка источника, поиск работника/дерева/маршрута и рубка остаются обычному пути.
ResourceStockResponses.ready вынесен из LogisticsReview без изменения семантики,
используется логистикой и лесозаготовкой. Shared cargo/resource executor сохраняет
физическую передачу. prepareDeposit один для normal и current paths.

Повторный unchanged review ограничен exact job/request и существенными typed
transfer/capacity/body facts. Reviewer обнаружил два края и они устранены до deploy:
не memoизировать отказ нового Borrow при занятом domain slot (принятый Resource
Release может очищаться в Forestry без новой resource sequence); не memoизировать
ожидание source/capacity до подготовки transfer. Submitted effects не отменяются.
Дополнительные58focused checks+NeoForge compile/JAR verify passed. Изменения adapter
проверяются короткой нативной записью, без новых тестов приватного порядка вызовов.

Второй deployment: process58b90b36-f9d3-42ac-99bd-e7e9e7af7e34 REGISTERED3628439,
SHA256ce9c1e7eb074467756e33d78fb995261ffd1dd21a505e310a16922fa1d41a9d4.
Совместимый joint restart в том же мире/БД. Short native completion capture5f667b41-8819-4ab1-a968-19837ce3f362 завершён:
COLD60TPS/0players/no grants/HOT,3629092..3641092 целевое окно (actualstop3641224,
см.after-status для точного конца; trace охватывает завершение). 29191events,
0sequence gaps/5producererrors/statesTruncated=false/duplicateEffects0/conflicts0.
Положительная полная сдача forest127:DEPOSIT3634798/17:49:27.331297459Z→
Borrow27.430486381→PLACE12logs27.490796559→DRAIN3634808/27.514395692.
Итого10тиков/0.183098с:0.099189доBorrow,0.060310доactualPLACE,
0.023599доDRAIN. В этой передаче ожидание общего хозяйственного обхода устранено.
Это один законченный эпизод, не доказательство распределения всех задержек.
Forest125 уже был DEPOSIT в первом graph; полного парного начала/конца для него
в анализе trace не получено, поэтому не включён в deposit statistics.
16forestry access loans median1.382/max2.564с включают также обычные cutting
consequences, оставленные normal-path: не выдавать это за latency всех складских
передач. Наблюдались12timber effects. Короткое окно не сравнивается как суточный
выпуск хлеба с прежним дневным окном.

Финальная проверка:REGISTERED3642246/330/recovered330/failed0,тот же процесс,
20TPS/0players/traceSAVED. Все task observers/accelerators завершены. Code clean
2a5c70e1f, pack trackedclean (исторический .f0v-baseline оставлен), index current
Java/7nonJava partial/0unusable. Proof142MiB/free152GiB; no push.
Техническая handoff коррекция доставлена; устойчивое питание/торговля региона
остаются неподтверждёнными. Родительская задача жизнеспособной экономики этим
отдельным исправлением не объявляется завершённой.
