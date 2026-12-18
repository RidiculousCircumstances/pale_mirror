#!/bin/bash
set -e
TASK=/home/rd/proj/pale-mirror-work/economy-degradation-20261218
SRC=/home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror
CP=$(cat /home/rd/proj/pale-mirror-work/planner-refinement-20261217/native/reader-classpath.txt)
CP="$CP:$SRC/pale-mirror-frontier/build/resources/main:$SRC/pale-mirror-domain/build/resources/main:$SRC/pale-mirror-frontier/src/main/resources:$SRC/pale-mirror-domain/src/main/resources"
/home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin/java -Xmx512m -cp "$TASK:$CP" Decode "$TASK/cultivation" CultivationOwnerCodec
/home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin/java -Xmx512m -cp "$TASK:$CP" Decode "$TASK/resident-authority" ResidentAuthorityCodec
/home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin/java -Xmx512m -cp "$TASK:$CP" Decode "$TASK/baseline-cultivation" CultivationOwnerCodec
/home/rd/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin/java -Xmx512m -cp "$TASK:$CP" Decode "$TASK/baseline-settlement-economy" SettlementEconomyCodec
