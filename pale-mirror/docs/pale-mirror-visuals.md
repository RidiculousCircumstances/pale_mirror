# Pale Mirror Visuals

The module supplies immutable curated assets consumed directly by the current Frontier V3 generation, materialization and presentation owners. It has no simulation, resident registry, world state, projection service or worldgen event handler. Its mod constructor verifies the pinned authored NBT bytes through AuthoredAssetCatalog before opening a server world.

Current structure NBT, model/texture/animation resources and authored metadata remain available under their existing resource locations. FrontierGrayboxPlan and native V3 generation read these resources directly. Current resident renderers and their entity tags are owned by the main NeoForge module.

Reference/SourceGraybox, the old VisualProvider SPI, old regional planner, old Visuals entity types and worldgen mixins are retired. Historical formats are not loaded or migrated. Main startup rejects their known saved-data markers without modifying the files. The core and asset JARs must be delivered together.

Use `:pale-mirror-visuals:test` for pinned asset integrity and `:pale-mirror-visuals:verifyVisualsJar` for artifact checks. Current native generation, custody and recovery checks retain their main-module GameTest/pilot routes.
