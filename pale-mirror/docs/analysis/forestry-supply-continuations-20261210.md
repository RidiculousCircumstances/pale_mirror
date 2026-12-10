# Прогноз уже начатой лесозаготовки и топливный план

Задание10декабря: исправить технические искажения при wood→coal→wood,
не закрепляя древесину приказом и не меняя площади/урожайность полей.
Implementation: checkpoint-resident-fork-20261114/pale-mirror.
Доказательства: build/fuel-continuations-20261210; прежняя хронология —
build/bakery-capacity-20261210/final/day.

## Карта причинной границы

ForestryOwner хранит принятую рубку, её полный batch WorkProgress и позиции
применённых child-effects. ResourceStock хранит уже произведённый cargo.
BodyOwner публикует положение/движение. Производственный вычислитель читает
immutable snapshots этих владельцев и выбирает будущие цепочки через CP-SAT.
Прогноз не выдаёт право на изъятие или работу: принятые назначения/перемещения
и физические ресурсы остаются у прежних владельцев.

Два source-proven искажения:

1. Manufacturing.timberArrivals исключал cargo accounts ВСЕХ forestry jobs из
   свободного stock, а dated arrivals публиковал только TO_STORE/DEPOSIT.
   Реальные logs в WORK/EFFECT/ACK/DRAIN не покрывали ни один будущий вход.
   Даже после начала доставки ETA заменялась generic commodity.leadTicks.
2. OwnedForestrySupplyCapacity выбирал person/axe с учётом существующего job,
   но начинал virtual worker от settlement origin и заново оплачивал весь
   остаток дерева. Между child-effects один и тот же batch clock сохраняется:
   уже оплаченная рубка не должна повторно увеличивать цену следующего child.

Прежний trace наблюдал смену источника3359419/3365771, возврат топоров
3362834/3365214, новые назначения3366121/3366582 и подходы3368547/3368844.
Нельзя приписывать всё это только двум искажениям без связанного нового capture.
Сам переход на уголь может быть экономически правильным.

## Реализация ad3f214e5

ForestrySupplyContinuation создаёт один captured view текущего визита. Его
потребляют и датировка actual cargo, и остаточная production capacity.

- Cargo arrival содержит только ledger-confirmed unclaimed quantity данного
  actor/account. Неразрубленные logs остаются отдельным finite optional process.
- Текущие body pose и job/contact заменяют повторный старт из центра города.
  Оплаченный batch clock уменьшает будущий труд. Затем virtual worker продолжает
  от receiver с остатком времени/износа. Дерево текущего job не может одновременно
  прогнозироваться для другого worker.
- Полученный cargo остаётся при утрате дерева/топора; известный живой carrier и
  допустимый receiver нужны для конечного ETA. Неизвестный выход/тело не означают
  свободного worker или товар time0.
- Cargo может сдаваться воFREE. Optional последний effect всё ещё требуетWORK.
  После вечерней сдачи учитывается обратный подход к сохранённому contact.
- Если ресурсный owner уже подтвердил child, а forest owner ещё не подтвердил
  его применение, этот child не считается вторым будущим log.
- Расстояния — оценки на основе текущего pose и доступных storage contacts,
  как в source capacity. Это не новый поиск маршрута и не гарантия прибытия.

ProductionCommitments получил domain-neutral идентифицированный RetainedWork.
Такой physical prefix включается один раз при повторной компиляции alternative;
свежий capture заменяет его даты. Общий worker budget и absence учитывают реальную
сдачу cargo. Совпадение worker с другим предстоящим рейсом проверяется до trial;
устаревший кандидат получает CREW_ALREADY_COMMITTED. Отложенный рейс после
возврата остаётся допустим. Устаревшая ещё не принятая trade preparation может
сниматься существующим withoutTradeAdvice; реальные принятые операции сохраняются.

Нельзя просто складывать уже скомпилированный physical prefix повторно: так
дважды вычитался бы worker budget либо возникала бы ложная self-conflict.
Нельзя и объединять два разных рейса по max/union — это скрыло бы конфликт.
Идентичность job разделяет эти два случая; новых canonical stores нет.

Все6manufacturing capture callers передают resident handles. В snapshot входят
только тела текущих forestry workers; из EconomicBasis body map исключена, чтобы
каждое движение не запускало тяжёлое экономическое рассмотрение. Доступ к миру
Minecraft/геометрии/новые чанки этим прогнозом не добавлены. Market assessment
публикует retainedTimberArrivals и retainedTimberWorkerTicks.

## Проверки и границы

134проверки:16ForestryDepartureLoan/5OwnedForestrySupplyCapacity/
31ProductionChainAllocation/72OwnedProductionDemand/10FrontierArchitecture.
NeoForge compile успешен; чистая JAR/verifyPackagedJar успешна.

Регрессии покрывают реальный cargo2 и отдельный uncut1 с оплаченным batch,
разные даты сдачи воFREE и следующего effect вWORK, новый подход после сдачи,
потерю инструмента/дерева, отсутствие receiver/body, конфликт crew до возврата
и допустимость после него, idempotent physical prefix, ресурсное подтверждение
до forest acknowledgement и однократный расход товара в allocator.

Review обнаружил и помог исправить неправильную раннюю предпосылку теста:
completed labour clock сам по себе не разрешает uncut effect воFREE. Эта
предпосылка не оставлена как контракт. SupplyPlanner допускает нулевой
дополнительный labour у уже оплаченного finite prefix; capacity остаётся конечной.

## Доставка и нативное наблюдение

Сборка ad3f214e5b79db05c182e0abffd06ad533dd5c18 установлена через pack scripts,
тот же geographic world/БД. SHA256
136e3bbeaf2ab6870303923d5c8f1f43a1f7d337d4317f7e7389d3b7d773a40e;
process19eccebc-0030-4116-a0ab-8da0f5ee4fd8, REGISTERED3526687/330.
turn-deployment.json/deploy-verify.log; source/pack trackedclean,
старый pack.f0v-baseline сохранён; пуша нет. Индекс currentad3f, Java covered,
7nonJava partial/0unusable. Доказательства~86MiB, свободно153GiB.

Проба45590 завершена. COLD60TPS, ноль игроков; не выдавали ресурсы, задания,
маршруты и HOT tickets. Точные flow3527444..3551444 (24000ticks), settled-view
запрошен после завершения сбора событий. Зарегистрировано416хлебов/414съедено,
1333пшеницы собрано. Это ниже maintenance около667/день, не равновесие.
Последовательные естественные дни не являются одинаковым восстановленным
baseline: причинный прирост скорости этим измерением не доказан.

Подтверждённая граница нового прогноза:

- Market DOMESTIC capture3537141 содержит oak_log7/ETA670 и занятость
  resident4-11 на670workticks. Это лог forest-work:settlement-4-124.
- Последний наблюдаемый forestry-job перед capture:3536876 EFFECT/WORK;
  TO_STORE только3537653. Значит actual cargo уже виден до ухода со станции.
- Resource owner подтверждает рост данного lot до7, затем8 и9. До склада
  дошли9logs; физический PLACE зарегистрирован16:50:01UTC. Forecast ETA —
  оценка, не точное обещание: продолжение effects/подход/подтверждение потребовали
  больше времени, чем простой геометрический срок670. Новый код не решает все
  задержки исполнения этих стадий.
- Отдельно production_model на3538620 показывает source option axe7235 с
  firstRelease2logs/320ticks и firstLabourLimit2recipes/0units. Это положительная
  проверка paid-prefix ветки. Нельзя склеивать source-option definition и текущий
  market assessment как один атомарный snapshot: они публикуются независимо.

Нативные terminal effects Redwillow:16logs извлечено, два plank-effects28+8,
13bread-effects суммарно33bread. lot-lineage.json связывает оба harvested lots
(resident4-10/4-11) с этими plank inputs;26единиц этих же plank lots подтверждённо
сожжены в печах. Это соединённая реальная цепочка, не только выбранный рецепт.

В capture подтверждён wood→coal, затем снятие сырьевой потребности; обратного
нового назначения wood в этом окне не наблюдалось. Foresters всё равно вернули
топоры после NO_TIMBER_DEMAND3537134/3538576: переключения по экономическому выбору
не запрещены и сами по себе не являются ошибкой. Никакого blanket «все возвраты
инструмента лишние/теперь исключены» не заявляем.

42675событий/0sequencegaps/0JFRloss/5producererrors/statesTruncated;
в observerwindow2snapshot_skipped. Положительные связанные эффекты действительны;
исчерпывающее отсутствие прочих простоев и точная непрерывная временная раскладка
не доказаны. Повторной слепой суточной пробы не запускали.

Финальный native/final-runtime.json: REGISTERED330/failed0,
20TPS/traceSAVED/0players; ускоритель/наблюдатель завершены. Исправлена связность
остаточных фактов и оценки уже начатой работы. Вся экономика/торговля, урожайность
и оставшиеся задержки физических передач не объявлены завершёнными.
