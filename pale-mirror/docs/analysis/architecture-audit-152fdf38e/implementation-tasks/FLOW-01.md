# FLOW-01 · Сверить маршрутизацию инженерных проверок

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

Проверить 15 файлов Gradle и architecture.yml в handoff/tools.tsv. Границы основного проекта задаёт settings.gradle.

## Исходники и проверки


## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Построить цепочки root guardrails, module check, pilot, annual и scale. Отдельно исключить самостоятельные сборки из tools. Сверить фактически подключаемые исходники и теги.
2. Отметить только полные повторы работы при идентичном наборе входов, окружении и результате. Сохранить отрицательные проверки архитектуры и обязательные проверки упаковки.
3. Предложить одну таблицу маршрутизации по типу изменения. Не добавлять глобального прогона после каждого изменения.

## Готово, когда

Различаются обязательные и специальные проверки, у каждой есть конкретная причина запуска.

## Остановиться, если

Изменение отключает проверку профиля, скрывает падение или затрагивает внешнее развёртывание.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
git status --short
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### [tools](../handoff/tools.tsv)

Обрабатывать по одному файлу или одной группе с одинаковым хешем.
- `architecture.yml` 
- `build.gradle` 
- `gradle/owner-runtime-dependencies.gradle` 
- `pale-mirror-api/build.gradle` 
- `pale-mirror-domain/build.gradle` 
- `pale-mirror-frontier/build.gradle` 
- `pale-mirror-navigation-native/build.gradle` 
- `pale-mirror-neoforge/build.gradle` 
- `pale-mirror-runtime-libraries/build.gradle` 
- `pale-mirror-visuals/build.gradle` 
- `settings.gradle` 
- `tools/buildings/handcrafted-kitchen/trial.init.gradle` 
- `tools/frontier-v3-test-pilot/fixtures/northwatch-access/mods.init.gradle` 
- `tools/vibecraft/client-mod/build.gradle` 
- `tools/vibecraft/client-mod/settings.gradle` 
- `tools/vibecraft/native-smoke.init.gradle` 
