# Recast navigation for the Pale Mirror server

The JNI library builds the pinned upstream Recast and Detour release into one
shared library. Configure CMake with a JDK available through `JAVA_HOME` and a
C++17 toolchain. The normal game distribution currently includes Linux x86-64.

```sh
cmake -S pale-mirror-frontier/src/main/cpp -B build/recast-linux-x86_64 -DCMAKE_BUILD_TYPE=Release
cmake --build build/recast-linux-x86_64 --target pale_mirror_recast
./gradlew -PnativeRecastLinuxX64Directory="$PWD/build/recast-linux-x86_64" :pale-mirror-neoforge:verifyPackagedJar
```

The optional `runtime.recastNavigation` setting in `pale-mirror-server.toml`
selects the bundled backend. Check `pale_mirror v3 inspect planning` for its
enabled flag, accepted routes, tile reuse and time spent preparing tiles,
searching and projecting routes. A diagnostic JVM can select an explicit
library path with `-Dpale_mirror.navigation.recastLibrary=/absolute/library.so`.
The frontier integration test accepts the corresponding Gradle option
`-PnativeRecastLibrary=/absolute/library.so`.

Recast sees terrain and physical profiles. The existing Java scheduler owns
route admission and exact request scope. Every returned route passes the
ordinary traversal and revision checks before publication. Caches are
discardable and derived from the current world.
