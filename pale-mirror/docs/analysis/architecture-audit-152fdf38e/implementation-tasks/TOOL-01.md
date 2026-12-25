# TOOL-01 · Проверить способы запуска вспомогательных скриптов

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

В handoff/tools.tsv ссылки на имена файлов и импорты Python. Внешние пользователи могут вызывать инструменты напрямую.

## Исходники и проверки


## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Выбрать один каталог. Для каждого кандидата сверить относительные импорты, запускаемые модули, аргументы Gradle, package.json, shell, документацию governance и pack. Различать генераторы, ручные CLI, библиотеки и проверки.
2. Не запускать инструмент для обнаружения его назначения. Составить перечень владельцев и поддерживаемых точек входа. Для доказанно заменённого сценария приложить эквивалентную команду или тест.
3. Отдельно проверить перенос путей и внешние потребители. Нет упоминания имени файла не означает, что CLI устарел.

## Готово, когда

Все строки выбранного каталога снабжены решением о сохранении либо отдельным доказательством замены.

## Остановиться, если

Есть неизвестный прямой запуск, сервис или внешняя автоматизация. Не удалять скрипт.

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
- `scripts/f0vb-native-pipeline.sh` 
- `tools/automodel/adapters.py` 
- `tools/blender/ops/common.py` 
- `tools/blender/ops/historical/collector_trace_reconstruction/build_collector_trace_cage.py` 
- `tools/blender/ops/historical/collector_trace_reconstruction/build_collector_volume.py` 
- `tools/buildings/maximum-level/review_leisure.py` 
- `tools/economy-observatory/performance.py` 
- `tools/economy-observatory/players.py` 
- `tools/economy-observatory/rcon.py` 
- `tools/economy-observatory/store.py` 
- `tools/economy-observatory/terrain.py` 
- `tools/economy-observatory/test_performance.py` 
- `tools/economy-observatory/test_players.py` 
- `tools/economy-observatory/test_server.py` 
- `tools/economy-observatory/test_store.py` 
- `tools/economy-observatory/test_terrain.py` 
- `tools/edit360_orbit/upstream_sample_two.py` 
- `tools/engineering/combat_trace.py` 
- `tools/engineering/context/test_context_freshness.py` 
- `tools/engineering/context/test_repository_context.py` 
- `tools/engineering/historical/test_collector_sculpt_protocol.py` 
- `tools/engineering/historical/test_collector_semantic_cage.py` 
- `tools/engineering/test_blender_profile_launcher.py` 
- `tools/engineering/test_blender_vnc_controls.py` 
- `tools/engineering/test_harvester_turntable_contact_sheet.py` 
- `tools/engineering/test_hunyuan2mv_geometry_review_contract.py` 
- `tools/engineering/test_hunyuan2mv_primary_anchored_preparation.py` 
- `tools/engineering/test_hunyuan2mv_runner_contract.py` 
- `tools/engineering/test_hunyuan2mv_upstream_probe_contract.py` 
- `tools/engineering/test_vggt_omega_point_cloud_review.py` 
- `tools/engineering/test_vggt_omega_turntable_preparer.py` 
- `tools/frontier-v3-test-pilot/src/capture-f0vb-job-identity.mjs` 
- `tools/frontier-v3-test-pilot/src/export-f0vb-isolation.mjs` 
- `tools/frontier-v3-test-pilot/src/f02c-hot-receipt-declaration.mjs` 
- `tools/frontier-v3-test-pilot/src/merge-f02b-native-semantic.mjs` 
- `tools/frontier-v3-test-pilot/src/prepare-f02b-isolation.mjs` 
- `tools/frontier-v3-test-pilot/src/prepare-f0vb-isolation.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-cold-production-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-cold-semantic-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-complete-first-ingress-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-fast-forward-rejection-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-first-visibility-cold-continuity-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-hot-release-cold-terminal-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-live-integrity-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f06r3-recovered-duty-carrier.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f0vb-native-lease.mjs` 
- `tools/frontier-v3-test-pilot/src/run-f0vc-native-worker.mjs` 
- `tools/frontier-v3-test-pilot/src/write-f0vc-merge.mjs` 
- `tools/frontier-v3-test-pilot/src/write-f0vc-preflight.mjs` 
- `tools/frontier-v3-test-pilot/src/write-f0vc-worker-evidence.mjs` 
- `tools/frontier-v3-test-pilot/test/diagnostic-matcher.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f01-paired-harvest.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f02b-native-semantic.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f02b-save-owner-observer-transport.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f02c-aftermath-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f02c-hot-receipt-declaration.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f03-fungible-custody-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f04-hive-return-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f05-hard-crash-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06-observer-neutrality-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06-resource-site-harvest-obstruction-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06-resource-site-harvest-progress-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06-scale-pressure-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-cold-production-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-cold-terminal-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-complete-first-ingress-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-fast-forward-rejection-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-first-visibility-cold-continuity-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-hot-release-cold-terminal-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-live-integrity-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f06r3-recovered-duty-carrier.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f0vb-qualification.test.mjs` 
- `tools/frontier-v3-test-pilot/test/f0vc-prepared-runtime.test.mjs` 
- `tools/frontier-v3-test-pilot/test/failure-bundle.test.mjs` 
- `tools/frontier-v3-test-pilot/test/failure-finalization.test.mjs` 
- `tools/frontier-v3-test-pilot/test/graceful-save-gate.test.mjs` 
- `tools/frontier-v3-test-pilot/test/independent-matrix.test.mjs` 
- `tools/frontier-v3-test-pilot/test/live-server-rcon.test.mjs` 
- `tools/frontier-v3-test-pilot/test/live-simulation-setup.test.mjs` 
- `tools/frontier-v3-test-pilot/test/native-client-fatal-state.test.mjs` 
- `tools/frontier-v3-test-pilot/test/native-combat-controller.test.mjs` 
- `tools/frontier-v3-test-pilot/test/natural-demand-episode.test.mjs` 
- `tools/frontier-v3-test-pilot/test/owned-process-group.test.mjs` 
- `tools/frontier-v3-test-pilot/test/owned-stock-death-scenario.test.mjs` 
- `tools/frontier-v3-test-pilot/test/pack-pilot-launch-preflight.test.mjs` 
- `tools/frontier-v3-test-pilot/test/player-save-snapshot.test.mjs` 
- `tools/frontier-v3-test-pilot/test/prepared-semantic-client-launch.test.mjs` 
- `tools/frontier-v3-test-pilot/test/private-xvfb.test.mjs` 
- `tools/frontier-v3-test-pilot/test/production-midwork-restart.test.mjs` 
- `tools/frontier-v3-test-pilot/test/ranged-emission-crash.test.mjs` 
- `tools/frontier-v3-test-pilot/test/rcon.test.mjs` 
- `tools/frontier-v3-test-pilot/test/review-native-melee-progress.test.mjs` 
- `tools/frontier-v3-test-pilot/test/review-native-ranged-progress.test.mjs` 
- `tools/frontier-v3-test-pilot/test/run-scenario-terminal-lifecycle.test.mjs` 
- `tools/frontier-v3-test-pilot/test/save-owner-observer.test.mjs` 
- `tools/frontier-v3-test-pilot/test/semantic-progress.test.mjs` 
- `tools/frontier-v3-test-pilot/test/zero-player-boundedness.test.mjs` 
- `tools/frontier-v3-test-pilot/test/zero-player-receipt.test.mjs` 
- `tools/frontier/economy_network_balance.py` 
- `tools/frontier/generate_economy_microtrace.py` 
- `tools/frontier/generate_graybox_canonical_state_trace.py` 
- `tools/frontier/generate_hive_director_microtrace.py` 
- `tools/frontier/generate_hive_planner_microtrace.py` 
- `tools/frontier/generate_hive_preparation_microtrace.py` 
- `tools/frontier/generate_infection_daily_lifecycle_microtrace.py` 
- `tools/frontier/generate_infection_interaction_microtrace.py` 
- `tools/frontier/generate_infection_legacy_microtrace.py` 
- `tools/frontier/generate_reference_trace.py` 
- `tools/frontier/generate_trade_microtrace.py` 
- `tools/frontier/generate_v2_civic_policy_microtrace.py` 
- `tools/frontier/generate_v2_hive_lifecycle_microtrace.py` 
- `tools/frontier/generate_v2_territory_microtrace.py` 
- `tools/frontier/generate_world_initialization_microtrace.py` 
- `tools/frontier/verify_reference_balance.py` 
- `tools/frontier/verify_reference_trace.py` 
- `tools/performance/simulation_delay/analysis.py` 
- `tools/performance/simulation_delay/model.py` 
- `tools/performance/simulation_delay/report.py` 
- `tools/performance/simulation_delay/storage.py` 
- `tools/vibecraft/mcp-server/__main__.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/block_utils.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/client_bridge.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/code_sandbox.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/command_patterns.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/constants.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/exceptions.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/furniture_placer.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/geometric_algorithms.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/message_schemas.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/minecraft_items_loader.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/paths.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/pattern_placer.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/rcon_manager.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/resources.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/sanitizer.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/spatial_analyzer.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/terrain.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/terrain_generation.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tool_schemas.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/build_tools.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/core_tools.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/furniture_tools.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/geometry_tools.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/helper_utils.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/pattern_lookup_base.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/patterns.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/schematic_tools.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/spatial.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/terrain_tools.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/validation.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/vision_tools.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/worldedit_advanced.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/tools/worldedit_wrappers.py` 
- `tools/vibecraft/mcp-server/src/vibecraft/workflow.py` 
- `tools/vibecraft/mcp-server/start-vibecraft.sh` 
- `tools/vibecraft/mcp-server/tests/test_client_bridge.py` 
- `tools/vibecraft/mcp-server/tests/test_client_bridge_integration.py` 
- `tools/vibecraft/mcp-server/tests/test_message_schemas.py` 
- `tools/vibecraft/mcp-server/tests/test_neoforge_registry.py` 
- `tools/vibecraft/mcp-server/tests/test_sanitizer.py` 
- `tools/vibecraft/mcp-server/tests/test_schematic_tools.py` 
- `tools/vibecraft/mcp-server/tests/test_worldedit_policy.py` 
