# Этап 8 — удаление отключённых policies и обслуживание проверок

Реализация: `70b70d6f68b093b6879b6a75c601915def96a7cd` →
`80ddd8548172c8d7efcd23a4fbd330642a89b051`. Pack остаётся на `3628f01`.
Семь карточек этапа8 и добавленная TEST-07 завершены. Это не завершение всей
программы59/471: финальны55/59 исходных карточек; четыре ранних статуса,
повторная инвентаризация, сверка всех находок и итоговое сравнение ещё открыты.

## Решения по карточкам

| Карточка | Результат |
| --- | --- |
| TEST-01 | 79 reflective sites в шести файлах сохранены с указанным сценарием/инвариантом. Они детерминированно задают private cursor/weak-collection/client-cycle states; равноценного дешёвого внешнего входа не установлено. Production API ради тестов не расширен. ABI-проверка сигнатур сохранена. |
| TEST-02 | Shared preparation ждёт реальный `onReady` через semaphore при сохранённом pump и конечном deadline. Reader-lifetime test ждёт `ReferenceQueue`, сохраняя настоящий GC и проверку освобождения ссылки; таймер не объявляет GC успешным. |
| TEST-03 | Все44типа разобраны:40удалены,2чистых reference helpers перенесены в test,immutable AdvisoryStatus в существующий testFixtures,1native helper оставлен из-за реального pilot consumer. Policies не перенесены в test ради сохранения отключённого кода. |
| TEST-04 | Из11групп/30реализаций общая тройная reference settlement fixture консолидирована. Десять групп сохранены: разные nested model types/пакеты/сценарии, самостоятельные recovery assertions либо слишком малые локальные selectors/constructors без доказанного выигрыша от нового слоя. |
| DOC-01 | HOST-01 уже исправил active PG/shared-lane guarantee; оно не ослаблялось. Убрана устаревшая активная ссылка на TransportAnchor. Исторические audit/aggregate field/quarry записи явно привязаны к периоду/реализации; текущие station/stock owners названы отдельно. |
| TOOL-01 | Все162кандидата получили решение по текущему исходнику/импортам/entry point. CLI, библиотеки, discovery tests и historical/vendor tools сохранены; filename-reference counts не использовались как доказательство мёртвого CLI. Инструменты не запускались ради выяснения назначения. |
| FLOW-01 | Все16build/architecture записей рассмотрены. Семь модулей задаёт settings.gradle; standalone tools/init scripts отделены. Единственная каноническая таблица gate-matrix дополнена конкретными маршрутами. Полные повторы работы с одинаковыми входами не доказаны; packaging и negative architecture checks сохранены. |

Таблицы решений:
- `wave8-type-dispositions.tsv` —44Z-ID, причины и текущие владельцы/consumers;
- `wave8-reflection-dispositions.tsv` —79sites, охраняемые обязательства;
- `wave8-test-clone-dispositions.tsv` —30entries/11groups;
- `wave8-tools-dispositions.tsv` —162tool+16build entries.

Удалены отключённые aggregate harvest/prelease/schedule gates, старые физические
allowance/budget/selection policies, три явно не загружаемых ledger readers,
старые receipt/index/diagnostic/card adapters и test-only wrappers. Live
`OwnedCultivation/OwnedFieldWork/OwnedFieldEffect`, `nativePass` /
`PhysicalTransitionBudget`, `OperationLedger/OperationCheckpoint`, current stock
and station owners, `PlayerInformation` остаются авторитетными владельцами.
Wire IDs и исторические данные не удалялись. Source main references каждого
удалённого типа вне собственной декларации были0; pilot/config/resources/tools
входы проверены отдельно. Актуальные27сторонних mods и52вложенных JAR (79всего)
не содержат ссылок на эти44типа; manifest/hash receipt сохранён. Отличающееся
старое число28не переиспользовано как доказательство текущего набора. Отдельно
проверена changed public descriptor InfirmaryTreatmentPort:0external refs.

В смешанных тестах сохранены реальные movement-envelope negatives, dirty-cell
bounds, malformed/missing witness fields, semantic-tag refusal, idle/restart /
no-double-effect, кодеки и recovery. Старый scene executor test переименован в
SemanticMovementEnvelopeTest по двум оставшимся действующим сценариям.
43удалённых/перенесённых типа отсутствуют во всём поставляемом JAR, включая22
вложенных runtime JAR. Это проверено по содержимому артефакта.

## TEST-07 и достоверность сценариев

Из11старых падений пять действующих проверок исправлены и проходят: attributable
fabric, exact structural loss mask, initial resident positions through actual
OwnedActorDeclaration, authored depot inventories, infirmary ingress. Шесть
старых positives удалены после доказательства недействующей композиции/неиспользуемого
механизма: aggregate engineering crew, structural-input memo, hive growth,
object-index memo, socket dispatcher, legacy freight endpoint. Ещё удалены два
вакуумных hive/bioform positives и зелёная проверка старого socket API.

Найден реальный дефект: Infirmary adapter сохранял крайние точки и заново
вычислял среднюю, теряя авторскую высоту ступени. Теперь единственный immutable
полный approach list передаётся из BuildingSpatialPlan и используется во всех
arrival/owned/topology представлениях. Flat factory сохраняет свои прежние3точки.
Новая проверка сравнивает полный ingress с авторским и проверяет реальную
проходимость; старое нарушение исправления не проходит. Это source/component
geometry proof, не заявление о native player traversal.

Старый freight positive требовал donkey-clearance у legacy Depot endpoint,
который невалиден для нынешнего authored RESOURCE_STORAGE. Текущий trade использует
реальный ResourceStockGenesis.Source и фильтрует контакты по фактическому профилю.
AuthoredStoragePlanTest, GroupArrivalApproachTest и GroupTradeJourneyTest сохраняют
соответствующие действующие declaration/profile/arrival/recovery обязательства.
Гарантия доступности каждого склада для donkey не добавлялась.

Дополнительно выбранный old two-lot recipe positive оказался недостижимым из-за
пустого legacy company employment. Его обязательство перенесено в существующий
`ProductionStationOwnerTest.nativeRecipeKeepsUnconsumedInputAndRequiresItsCompleteActualPortBeforeImage`:
две реальные wheat lots, точное consumption map2+1, remainder второго lot3,
lineage обоих inputs, before-image/codec/admission/application/acknowledgement и
refusal/unused/idempotence checks. Старый layout не возвращался в production.
В station replacement test неверное требование sole machine заменено точной
проверкой ID; codec, observed-stock adoption и duplicate/retirement negatives
сохранены. Промежуточные fixture assertion ошибки исправлены до доставки.

## Проверки и метрики

Сводка целевых прогонов: **477PASS/1configured SKIP**,478unique selected cases,
с дедупликацией по проверяемым class slices и повторным использованием неизменённых
результатов. Это не один full-suite run. Пропуск — journal integration case
`consumerRepliesDoNotReleaseTheFieldBeforeBothDirectoryPublications`, требует
`PM_OWNER_JOURNAL_TEST_CONFIG`. Его успешность не заявляется.

Первый расширенный reference slice:222PASS. После двух новых обнаруженных
legacy-fixture failures relevant cases исправлены/перенесены и адресно перепроверены.
Current CultivationSurface11PASS, CultivationOwnerContinuation28PASS/1SKIP;
operation ledger/checkpoint, initial sources и retained native adapters проверены.
Main/test/testFixtures/pilot compilation PASS. Main JAR+verifyPackagedJar и
Visuals JAR+verifyVisualsJar PASS; Visuals bytes не изменились. Rust недоступен;
проверенный kernel c3b8d3d1bde78133bdd7d05a80cd06c626f82ecaaa004df302b4157205995928
переиспользован. Fresh native build/full graphical/product acceptance не заявляются.

Широкий guardrails обнаружил устаревшую привязку ACTIVE debt к старым route
callers. Разрешение перенесено на существующий shared RouteMaterialSource,
сохраняющий тот же exact source check; ceiling ужесточён35→23, удалены пустые
allowance entries. Все19unit/negative ratchet checks и actual source validator
PASS. Guardrails остаётся красным по существовавшим250-column и large-file
ограничениям; исходные ошибки и logs сохранены. Source/architecture/portable/
workspace/continuity и остальные выполненные guardrail задачи прошли. Лимиты
размеров не повышались; косметическое дробление крупных owners не выполнялось.

Git diff:95changed files с распознанными переносами. Main Java16added/2835deleted,
net−2819; tests328/1703,net−1375; testFixtures+10; суммарно Java net−4184.
40неиспользуемых production types удалены,3перенесены в тестовые source sets.
При подсчёте путей без rename main43filesremoved,tests18removed/4added,
testFixtures1added; всего net56fewer Java files. В18test removals включён старый
filename переименованного envelope test; это не потеря двух его живых scenarios.
Цифры включают комментарии/пустые строки; не являются нормативом рефакторинга.

## Доставка

Нормальный RCON stop перед тяжёлыми checks; Gradle daemons остановлены передstart.
Нового OOM/reset/rollback в этой серии нет; общийhostmemory риск OPS-01 остаётся.
183pack files validation/preflight/publish/shared installer/freshverify PASS.
MainSHA256:c263744602f8b14bc33fdfc0feb46477aa63ba9fbae891d08a82e1fd78371ab9.
VisualsSHA256:8df635cc2734364ce18bde2c2a12aec0d5f6df2a01676393847bf8ad5a351dc6.
FullSHA512/sourcepaths: `build/architecture-audit/wave8-artifacts.json`.

Sameworld natural-causal-handoff-seed140-20261214,DBpm_main_causal_handoff_20261214,
worldInstance3b6f6706-4880-47a0-be14-44ab30f5b3d1,cleanresume from70b70d6f6.
notBefore1797356002,port25565,MainPID2839934,actualJava2839959/Java22/CWDverified.
Processa141356e-00d6-4f30-8a76-d612a87afa45,worldTick43098:
REGISTERED,residents330/recovered330/failed0,security12recovered/failed0,
initialsourceconflicts0. Coldscope/nativebodies0; это не proof физической игры.
20tps/20GiBcap;hostavailable13GiB. Heavytests/taskclients/captures отсутствуют.

## Evidence и остаток программы

Implementation ignored `build/architecture-audit/wave8-*`: type/addon/descriptor
references, clone bodies, reflection baseline, first/main/terminal/recipe results,
verification.json, debt-ratchet/debt-final, package/artifacts, code/file metrics,
publish/install/start/deploymentverify/live-status/final-receipt. Initial failures
сохранены в logs; consolidated results их не объявляют успешными до исправления.
Read-only reviewer подтвердил причины удалений и сохранившиеся meaningful checks.
Source/pack trackedclean. Unrelated governance protocol/material-flow WIP,
оригинальные untracked материалы аудита и pack.f0v-baseline сохранены.
Ни SSH, ни push не выполнялись. Исходная matrix/queue/overlap не менялись.

Следующий блок: финализировать DEL-01/ECO-01/ECO-02/ECO-03 по накопленным доказательствам,
провести повторную инвентаризацию (включая новые сироты после retirements), сверить
все471решение, обновить суммарные метрики и итоговый отчёт. Остаточные style/size /
host-memory проблемы не скрываются и не считаются решёнными этапом8.
