#!/usr/bin/env bash
set -euo pipefail
r=/home/rd/proj/pale-mirror-work/production-continuity-20261223
s=/home/rd/proj/pale-mirror-work/settlement-scaling-20261223
src=$(cd "$(dirname "$0")" && pwd)
python3 "$src/audit.py" "$r" "$s"
python3 "$src/periods.py" >periods.txt
python3 "$src/phase.py" "$s" "$r" >phase.txt
python3 "$src/route.py" "$s" "$r" >route.txt
