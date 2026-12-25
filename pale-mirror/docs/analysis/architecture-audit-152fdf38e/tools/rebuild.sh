set -eu
cd "$(dirname "$0")/.."
bash tools/run.sh
python3 tools/surfaces.py
python3 tools/coverage.py
python3 tools/addons.py
python3 tools/package_cards.py
python3 tools/view.py
python3 tools/check.py
