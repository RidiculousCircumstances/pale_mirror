# H06/P11. Парный перезапуск при несомом лоте

Финальный 0dd82fd9f, независимый мир solo-game-r3, 20TPS. Игроков 0. При естественной работе resident:1-10, mining-work:settlement-1-13, generation17, подтверждена добыча dirt1, lot:mineral-mining-work-settlement-1-13-6, RESOURCE_EXTRACTION_ACCRUED/15 t48993.26 (целостный арх. [47953,49057]). До остановки в t49073 тот же житель TO_STORE, COLD travel, расчётное прибытие t49344, точный инструмент item:bootstrap-native-mineral-settlement-1-2 находится у actor/damage4. Никакой доставки ещё не было.

- Чистый stop t49076, парный снимок h06-mid-transfer-solo-game-r3, capture + verify PASS, SHA256 дерева 5a6a523259adc7e45ee1aff9ef37fa038b909bbdef275edbf52cb22818f1a465. Отдельно сохранён исходный bootstrap.
- Штатный checkpoint pre-start сообщил resume-clean PASS именно этой пары. Navigation checkpoint restored tick49076, исходная namespace 8abe9354-69b1-4318-a4f2-ede04b84848f. Процесс e63fb7d3-debe-4493-b90a-78befcba3cc1 → a6e072cc-a391-4b66-ae0a-8e219bbb1407. Deployment verify PASS.
- Первая read-only публикация actor t49076 была owner_recovering. Скрипт наблюдения первоначально неверно ожидал bodyPhase и пропустил часть окна после регистрации владельцев. Поздняя публикация t49814 TO_RETURN_TOOL с тем же actor/item, COLD travel; t51759 NONE, точный предмет в container:1-depot slot1, condition damage4.
- Недостающий момент подтверждён не предположением о фазе, а точным запросом по лоту в независимом сохранённом журнале RESOURCE_CUSTODY. Декодирование штатным ResourceStockCodec, сопоставленным с конечным JAR. Журнал содержит ровно две строки с этой идентичностью лота:

| Seq владельца | Время PostgreSQL UTC | Подтверждённое событие |
|---:|---|---|
| 4244 | 22:12:43.338424 | RESOURCE_EXTRACTION_ACCRUED/15, actor resident:1-10, mining-work:settlement-1-13 generation17, dirt1 |
| 4279 | 22:13:26.301012 | RESOURCE_TRANSFER/13, Transfer direction PLACE, тот же execution/generation, тот же lot1, container:authored-656deb66-6508-3db6-900b-024d9e9f4f68 |

Владелец stock сохранил исходный лот и принял ровно одну передачу после перезапуска. Старый и новый process, исходный и конечный exact item и ущерб сопоставлены. Доказан restart при несомом материале. Специальный отказ маршрута на той же передаче не возник, соответствующая часть H06 остаётся отдельно. P11 подтверждён на реальной принятой добыче и возврате; незакрытая выдача в производственном процессе — отдельный модельный сценарий.

Сохранено в /home/rd/proj/pale-mirror-work/economic-reliability-20261223/solo-game-r3/. h06-pre-stop.json, h06-stop.json, h06-capture.json, h06-verify.json, h06-manifest.json, h06-post-initial.json, h06-post-initial-recovered.json, h06-post-final.json, h06-runtime-after-restart.log, JFR обоих процессов. h06-exact-lot-journal.tsv SHA256 77e3114d64c61fca998e27e1b18dad10532fc10944037797b93d130bbace77ac, h06-exact-lot-decoded.txt SHA256 4935df5047bf7cacaeaf03c96c52552b3477645c19c685dda1ff7fa4ec2d5d78. Декодер DecodeResourceReceipt.java размещён в каталоге исследования, использует существующий публичный codec.

Конечная терминальная игровая пара solo-game-r3 также capture/verify PASS SHA256 08e7b1d1d0ba10b1b7a65a6d455c9a2ce622d69e5ab44588138c70cab82e1deb; отдельно от midpoint и новых естественных замеров.
