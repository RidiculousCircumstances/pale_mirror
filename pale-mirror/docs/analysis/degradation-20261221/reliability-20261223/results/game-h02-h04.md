# H02 и H04. Груз и точный инструмент добытчика

Тот же отдельный игровой мир e51db932d, обычные 20TPS. Native pilot PASS. Resident:1-1, UUID 1b400b9e-14eb-318c-8d11-467cc5bc9e01, mining-work:settlement-1-6 generation6. Инструмент item:bootstrap-native-mineral-settlement-1-1, stone_pickaxe, condition max131/damage2.

| Tick | Наблюдение |
|---:|---|
| 26260 | Подтверждена добыча coal1, lot:mineral-mining-work-settlement-1-6-6, RESOURCE_EXTRACTION_ACCRUED/8; износ1→2 |
| 26344 | COLD TO_STORE, собственник инструмента actor:resident:1-1 |
| 26362 | HOT, RUNNING INDEXED, по-прежнему TO_STORE |
| 26361–26439 | 7 read-only native NBT снимков руки: stone_pickaxe count1, точная custom_data identity и damage2 совпадают с канонической публикацией |
| 26471 | RETIRED, DEPOSIT |
| 26724 | Подтверждён единственный PLACE coal1, тот же lot, stock RESOURCE_TRANSFER/7, назначение container:authored-364307e6-9c0c-3ed9-ba3d-d8c93345347a |
| 26734 | COLD TO_RETURN_TOOL |
| 26749 | HOT RUNNING, тот же инструмент и condition2 |
| 26758–26775 | 3 независимых native NBT снимка той же руки, точный владелец и износ совпадают |
| 26805 | RETIRED, TO_RETURN_TOOL |
| 28025 | Точный item перемещён в container:1-depot slot0, condition2 |
| 28030 | Контрольная публикация item подтверждает тот же контейнер и slot0 |

Полный JFR [26067,28187], 30897 нормализованных событий, issues [], complete=true. Добыча, сдача лота и возврат инструмента в одной сохранённой генерации. Наблюдаемая рука содержит один экземпляр точного инструмента, а после возврата владелец — склад. H04 принят по разрешённому сценарию возврата инструмента.

H02 выполнен для точного предмета в руке перед выгрузкой и для канонического лота coal при материализации носителя. Физический уголь в кармане не подтверждён: read-only vanilla NBT `Inventory` не предоставил соответствующее поле. Для отдельного утверждения о физической копии fungible-груза нужна ещё проверка. H03 этим опытом не закрыт: сдача coal подтверждена после ухода, граница непосредственно между native effect и ack не наблюдалась.

Сохранены client manifest, setup receipt, скриншоты и JFR в /home/rd/proj/pale-mirror-work/economic-reliability-20261223/solo-game-r2/.

- h02-h04-client/manifest.pmv3.jsonl SHA256 363af440db5c89d18f1b37ead437fde765fbb7f5483e5c3697cf759cef4daedd.
- h02-h04-trace/archive/events.jsonl SHA256 1609fd046bdf3ee47204b4a51761c628716c6088b93ec703ba5a1f56d9d9827c.
- h02-h04-physical.jsonl SHA256 fcfc3f204c023572601bc2b872c564acd394c44ebbdcbf8e1a7a90ae5b34be43.
