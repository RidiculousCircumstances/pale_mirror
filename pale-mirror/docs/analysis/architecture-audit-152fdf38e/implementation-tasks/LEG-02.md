# LEG-02 · Проверить осиротевшие операции и восстановление

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск высокий · зависимость —.

Девять отдельных границ эффекта. Статическое отсутствие входа не доказывает, что операция больше не нужна.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientAdmissionPolicy.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientDepartureObserver.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3BomberBomb.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ExactContainerIngress.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GroundPickupRecovery.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PlayerBreakDisposition.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ScenePresentation.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SceneReleaseEffects.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SettlementAssaultReceiptBinding.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientCarrierLedgerTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentGroundPickupRecoveryTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/persistence/SceneLeaseRecoveryTransitionTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. По одной строке приложения за сессию. Найти прежнее включение или удаление через git log -S, действующее подтверждение события и запись состояния. Для ambient проверить смену поколения, для инвентаря исключить двойную передачу, для сцены проверить завершение и возврат после прерывания.
2. Для остальных установить регистрацию, жизненный цикл и контракт сохранения по текущим исходникам. Не исполнять сценарии на сервере.
3. Дать по каждому символу адрес замены и отрицательный случай. Оставить неопределённые типы до подтверждения.

## Готово, когда

Есть решение по каждому ID и доказательство отсутствия потери эффекта. Изменения игрового поведения вне задания.

## Остановиться, если

Не удалось подтвердить исключительность владения или достижимость восстановления.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3AmbientCarrierLedgerTest' --tests '*.EquipmentGroundPickupRecoveryTest'
./gradlew :pale-mirror-frontier:test --tests '*.SceneLeaseRecoveryTransitionTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### Z054 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientAdmissionPolicy.java · 183 строк`

### Z055 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3AmbientDepartureObserver.java · 22 строк`

### Z059 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3BomberBomb.java · 100 строк`

### Z066 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ExactContainerIngress.java · 32 строк`

### Z072 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GroundPickupRecovery.java · 42 строк`

### Z098 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PlayerBreakDisposition.java · 48 строк`

### Z111 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ScenePresentation.java · 36 строк`

### Z112 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SceneReleaseEffects.java · 38 строк`

### Z115 · INVESTIGATE

Историческое состояние или эффект. Найти действующий путь, исключить потерю восстановления

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SettlementAssaultReceiptBinding.java · 31 строк`
