#!/usr/bin/env bash
set -euo pipefail
# Run from pale-mirror/ in the implementation checkout, using an empty output directory.
src=$(dirname "$(realpath "$0")")
out=$(realpath "$1")
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1
cp=$(find "$cache"/{com.google.ortools/{ortools-java,ortools-linux-x86-64}/9.15.6755,org.pcollections/pcollections/5.0.0,com.google.protobuf/protobuf-java/4.33.1,net.java.dev.jna/{jna,jna-platform}/5.14.0,com.google.guava/guava/32.1.2-jre,it.unimi.dsi/fastutil/8.5.12,org.jheaps/jheaps/0.14,org.jgrapht/jgrapht-core/1.5.3} -name '*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar' | paste -sd:)
for ref in 48914db6d 29c4ebedb 7944dc0f2; do
    dir="$out/$ref"
    mkdir -p "$dir/classes"
    git archive "$ref" pale-mirror-frontier/src/main/java | tar -x -C "$dir"
    if git cat-file -e "$ref:pale-mirror/pale-mirror-navigation-native/src/main/java" 2>/dev/null; then git archive "$ref" pale-mirror-navigation-native/src/main/java | tar -x -C "$dir"; fi
    javac -J-Xmx768m -proc:none -cp "$cp" -sourcepath "$dir/pale-mirror-frontier/src/main/java:$dir/pale-mirror-navigation-native/src/main/java" -d "$dir/classes" "$src/Comparison.java"
    java -Xmx512m -cp "$dir/classes:$cp" Comparison | sed "s/^/$ref,/"
done
