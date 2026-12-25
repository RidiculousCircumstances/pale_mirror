set -eu
A=$(cd "$(dirname "$0")/.." && pwd)
cd /home/rd/proj/pale-mirror-work/checkpoint-resident-fork-20261114/pale-mirror
test "$(git rev-parse HEAD)" = 152fdf38e23781d781f3f52820c2e2b3d9c036a7
test -z "$(git status --porcelain --untracked-files=no)"
echo '79b0daa49e772361820eb23b5dff6be46c0ecbb5762a56d4930ab743756f4c53  /home/rd/far-frontier-server/mods/pale_mirror-hosted.jar' | sha256sum -c -
git ls-files '*.java' > "$A/metrics/java.txt"
~/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin/java -Xmx640m "$A/tools/Scan.java" "$A/metrics/java.txt" > "$A/metrics/methods.tsv"
python3 "$A/tools/audit.py"
