# Этап 7 — геометрия и reference policies

Исходники: bb3072b595c8b12d1792a5e529e17de0fe4f0b1f →
70b70d6f68b093b6879b6a75c601915def96a7cd. Pack compatibility:
3628f01. Четыре карточки реализованы одним связанным выпуском.

## Решения

- REF-01 / D006: одна таблица `ReferenceOrganKind.storage`, прежние пять double
  значений. Три потребителя остаются в reference, v3 не зависит от неё.
- RAIL-01 / D082,D083: `internal.world.VanillaRailShapes` владеет ascending/curve.
  Вызовы сохраняют свои системы направлений; placement, route state и NBT остаются
  у прежних владельцев. Проверены четыре склона, 16 упорядоченных пар, UP/DOWN
  отказ и прежний fallback curve; новая валидация кривых не добавлена.
- GEO-01 / D001: `VisualBounds.touchesOrOverlaps` обслуживает API validation и
  Visuals planner. Y игнорируется; диагональное соседство и int арифметика прежние.
- GEO-02 / D093–D096: footprint distance, local transforms и raster находятся
  в существующем `SettlementLayoutGeometry`; fence policy — в `FrontierPalette`.
  Удалены также три дополнительные копии raster и четыре копии local arithmetic,
  найденные за пределами исходного перечня. Native BlockPos и Node adapters
  остаются тонкими преобразованиями типов. Pair и polyline loops не смешаны:
  fixtures/surface по-прежнему обходят каждый segment со своими junction points.

20 независимых копий вычислений/правил сведены к общим владельцам. Новых
registry/state/coordinator/timer нет. 31 Java-файл изменён: 214 добавленных,
253 удалённых строк. Main: 118 added/246 deleted, net−128; tests:96/7, net+89.
Ни одного файла/класса не удалено, добавлены RailShapes и GeometryTest.
Эти числа включают комментарии/пустые строки и не являются целью рефакторинга.

## Проверки и ограничение утверждений

66 целевых случаев PASS: reference8, Visuals37, NeoForge10, focusedFrontier11
(включая10 автоматически добавляемых architecture cases). Затронутые main/test/
pilot sources компилируются. Main JAR + verifyPackagedJar и Visuals JAR +
verifyVisualsJar PASS. Rust toolchain недоступен; прежний проверенный native
kernel c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928
повторно использован без изменения; свежая native сборка не заявляется.

Отдельная временная проверка выполнила исходные тела всех шести raster groups
из bb3072b59 и общий кандидат на одинаковых входах seed42:256 polylines,
1792 segments. Полные ordered lists равны, включая duplicates/degenerate,
SHA256 f6fb424a2dd8fe1f1ab73ac1a43428e5fedaa52f7fa0788ab505ff23acb07901.
Полный digest хранится в wave7-raster-proof.xml; временный Java test
и исходные тела сохранены в ignored build evidence, из test source удалены.
Это доказательство равенства алгоритмов, не native visual/product acceptance.

Старый projection mismatch: `(383,65,327)` — установленный production_bench,
который commit7f2efae0c намеренно добавил только в initial fabric. Действующие
world generation и runtime initial materialization используют один compiler;
structural baseline не владеет installed machine manifests. Проверка исправлена
по независимым inventory station declarations: точный block/facing/owner/part,
эксклюзивные позиции, только своё clearance, полное равенство всех прочих cells,
запрет work/hive overlay. Javadoc явно различает два метода.

Расширенный FrontierGrayboxPlanTest: original7PASS/12FAIL, candidate8PASS/11FAIL.
Единственный исправленный случай — initial fabric; новых падений нет. Остальные
11 не удалены/скрыты и переданы в TEST-07 для проверки значимости/причин в
актуальной композиции. Сравнение старого assertion не доказывает правильность
остальных production contracts. Полностью зелёный suite не заявляется.
Независимый read-only reviewer существенных дефектов в source/pack diff не нашёл.

## Совместная поставка

Новый Visuals вызывает API из нового main JAR, поэтому выпускаются вместе из
одного clean ref; один version label не гарантирует binary compatibility.
В pack добавлена явная привязка previous Visuals SHA к clean resume и recovery
identity. Шесть checkpoint проверок PASS: main-only approval отвергает изменение
Visuals; связанная пара принимается; unbound Visuals/config drift отвергается.
По исходникам полная identity также сохраняет привязку остальных модов;
world-tree/PG/stop-receipt проверки сохранены. Первоначальный
preflight отверг устаревшие pack index checksums после правки двух скриптов;
packwiz refresh изменил ровно эти два hash и pack index hash,183files validation
PASS. Затем preflight/publish PASS. Публикация/установка через pack-owned scripts.

Main SHA256:64348d41a74ee6e7d520bccaa917b7ba9f548bb19605bd7d53c44051da6bb7b7.
Visuals SHA256:8df635cc2734364ce18bde2c2a12aec0d5f6df2a01676393847bf8ad5a351dc6.
Полные SHA512/source ref — build/architecture-audit/wave7-artifacts.json.
Runtime stopped normally before heavy checks; Gradle daemons stopped before
startup. No new OOM/reset/rollback during checks. Global host memory risk from
previous series remains unresolved OPS-01.

Fresh deployment verify PASS, notBefore1797352277, port25565.
MainPID2503656, actualJava2503745, Java22 executable and CWD confirmed.
Process fe4e5cde-cbdc-45ee-84ce-47f1c46b29b4; same world namespace
3b6f6706-4880-47a0-be14-44ab30f5b3d1 and database pm_main_causal_handoff_20261214.
Clean resume bound both previous hashes; no reset/rollback. At worldTick8948:
REGISTERED, residents330/recovered330/failed0, security12recovered/failed0,
initial-source conflicts0. Both installed SHA256 match the pair above.
Native bodies0 at this cold scope; physical/economic gameplay progression and
client visuals were not the acceptance subject. Ordinary20tps,20GiBservicecap.
Hostavailable13GiB afterstart;no task client/capture/heavybuild remains.
Stage7 all4 dispositions complete;48/59 original cards final,7stage8cards+
4oldnonfinal statuses remain,plus TEST-07/reinventory/final471decisions/metrics.

## Evidence

Implementation ignored build/architecture-audit/: wave7-checks.log,
wave7-baseline-results.json, wave7-final-cases.json, wave7-visuals-final.log,
wave7-integration.log, wave7-{base,candidate}-graybox.xml,
wave7-graybox-baseline-comparison.json, wave7-raster-proof.xml,
wave7-pack-checkpoint.log, wave7-package.log, wave7-artifacts.json,
wave7-publish.log, wave7-install.log, wave7-start.log,
wave7-deployment-verify.log, wave7-live-status.json, wave7-final-receipt.json.
Исходная матрица/queue/overlap не изменены. Progress дополняется по результату
поставки; дальнейшие 471 decisions/reinventory/final metrics ещё не завершены.
