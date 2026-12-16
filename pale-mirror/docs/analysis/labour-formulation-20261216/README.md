# Трудовые ограничения: стоимость повторных решений

Продолжение [P1](../simulation-performance-20261216/README.md) по указанию пользователя. Исследуется CpSatLabourEnvelope: первое найденное нарушение против максимального наблюдаемого избытка использования в окне. Все ограничения прежнего вида, полный итоговый проход проверки, бюджеты/резервирование/баланс/JVM не меняются. Исходный код8149ac3a6 пока чистый; сервер остановлен.

До эксперимента: неопределённость — сократит ли выбор subset повторные CP solves с учётом полной CPU-стоимости, качества кандидата и размера модели. Наблюдение — два последовательных автономных replay одного сохранённого model12/query39ec... и companion. Stop каждого:120сwall/60сCPU/2GiBRSS/80calls. Raw `/home/rd/proj/pale-mirror-work/labour-formulation-20261216/experiment.json`. Native wall cap0.2→0.8→2с прежний; один выигрыш не доказывает общее ускорение. Если вариант расходует больше terms/хуже качество либо не заканчивается — автоматической правки production нет.


Первый вариант не внедрён: maximal-excess дал mixed results на3моделях, включая рост работы при том же UNKNOWN у3. Более узкий вариант — необязательный hint последнего кандидата после нового labour cut; ограничения/допуск/retained witness не меняются. До этого `advance` возвращался до существующего `hint`, и следующий отдельный CpSolver не получал именно этот candidate. Это не сохранение learned clauses и не доказанная ошибка корректности.

| Essential-фаза | Исходный: calls / seconds / result | Hint: calls / seconds / result |
| --- | --- | --- |
|12 |22 /38.40 /FEASIBLE |9 /12.07 /OPTIMAL |
|10 |14 /21.38 /FEASIBLE |9 /2.43 /OPTIMAL |
|3 |5 /3.45 /UNKNOWN |12 /4.20 /OPTIMAL |

Это wall самой фазы; сравнивались также CPU, dated terms, размер модели и objective/bound (raw comparison.json). Для3 результат получен за большее время, чистое ускорение не заявляется. Нативные wall caps дают вариативность: прежний исходный12 имел14calls/23.8с. Полные3invocation и устойчивость мира этими фазами не доказаны.

Изменение у владельца модели: `CpSatProductionPlanning.refineLabour` вызывает существующий `hint(solver)` только после нового cut и FEASIBLE/OPTIMAL candidate. Новые переменные без response не hint-ятся; mutable witness/fallback и общий допуск не меняются. Source commit7944dc0f2425c4cd624149787083919bbcd77d47, clean/detached. Новый тест проверяет, что один работник не покрывает вторую партию до200 при FREE100–200, но покрывает её до300; это guard dated eligibility, не тест времени.117checks/планирование+continuations PASS; NeoForge jar/verifyPackagedJar PASS. Применены pm-release-verification/pm-test-server-ops. Read-only Sol review не нашёл нарушения корректности.

Артефакт SHA256f8e751b56dd9c90edd513136b740c7331551a13f1c8b6472f4a234a707d5caca опубликован/установлен pack-owned publish+checksum installer; preflight PASS. Прежний8149jar сохранён raw/baseline-8149.jar, Visuals checksum прежний. Следующая нативная проверка объявлена в raw/native-check/experiment.json: тот же мир/БД, совместимое clean-resume от72f18f..., максимум120с READY, ранний стоп при memoryfloor/runtimefailure. События: fresh identity и обслуживание реальных economic tasks/результатов/планов; всегда JFR stop/native stop. Ни нового многосуточного наблюдения, ни обещания устойчивости.
