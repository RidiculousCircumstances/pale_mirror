set -eu
C=../programme-replacement-20261221:$(cat ../production-search-20261220/classpath.txt)
cat "$1"-[0-9]*/cultivation-events.tsv > "$1-crop-events.tsv"
"$JAVA_HOME/bin/java" -Xmx512m -cp "$C" Decode "$1-crop" CultivationOwnerCodec
