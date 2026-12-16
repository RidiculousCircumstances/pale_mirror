# Границы измерения

Снимки Observatory: stock owner публикации по economicOwner,не по географическому положению. claimed входит в total;unclaimedWarehouse уже,чем свободный общий запас. stored включает машинные порты;carried объединяет акторов,cargo,мобильные контейнеры. Отсутствующая строка хлеба означает0 только при подтверждённой полной публикации владельца запасов.

Голод из snapshot.hungry — сохранённый nutrition.status,а не текущая эффективная сытость; отсутствующий household может дать0. Не используем этот ноль как доказательство сытости. На границах суток используем штатный inspect actor каждого фактического жителя: nutritionCurrentSatiety рассчитана через accrueThrough на worldTick ответа с фактическим metabolism. hungry=currentSatiety<eatBelowUnits,включая STARVING при0;null/отсутствиеполя=UNKNOWN. nutritionEvaluatedAtTick — тик сохранённого nutrition,не тик эффективного расчёта; последнему соответствует worldTick. authorityDead и отсутствиеактуальногопрофиля учитываются отдельно.

MEAL flow — материальное списание,не автоматическое применение питания. mealsConsumed — число пищевых последствий,не количество буханок. Применение nutrition происходит после COLD consume либо HOT Closed/APPLIED. PRODUCTION_OUTPUT — подтверждённый выпуск,а не наличие рецепта/заказа.

Экспорт потоков не покрывает все ResourceCargoChange Export/Import/Complete/ReceiveCarried и native GroundExit. Снимки поселений не атомарны; goods могут временно уйти из ledger при export до import. Торговое обязательство/продажа не подменяет доставку. При недостатке подтверждений ввоза/вывоза/потерь — UNKNOWN; наблюдаемый остаток баланса остаётся необъяснённым.

Точные источники: FrontierV3OwnerEconomyProjection.snapshot/stocks;FrontierV3ResidentSecurity.actorDiagnostic;PersistentResourceStock.command;FrontierV3ObservatoryEvents.relevant;ActivityTraceOwners.stock;ActivityTraceConsumption. Read-only scoped reviewer проверил эти границы по исходникам; runtime пригодность проверяется отдельно. resident_life/settlement объявлены в enum,но renderview_not_ported;на них не полагаемся. Новых диагностических API или игровых изменений не создаём.
