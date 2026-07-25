#!/usr/bin/env bash
# Non-destructive tests for the Java selection guard in Paper launchers.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
TMP_DIR="$(mktemp -d /private/tmp/pvpscene-java-launcher.XXXXXX)"
trap 'rm -rf "$TMP_DIR"' EXIT

make_fake_java() {
  local target="$1" major="$2"
  cat >"$target" <<EOF
#!/usr/bin/env bash
if [[ "\${1:-}" == "-version" ]]; then
  echo 'openjdk version "${major}.0.1"' >&2
  exit 0
fi
exit 0
EOF
  chmod +x "$target"
}

JAVA21="$TMP_DIR/java21"
JAVA25="$TMP_DIR/java25"
make_fake_java "$JAVA21" 21
make_fake_java "$JAVA25" 25

for launcher in run/start.sh run/start_tmux.sh; do
  if PVPSCENE_JAVA="$JAVA21" PVPSCENE_JAVA_TEST_ONLY=1 bash "$ROOT_DIR/$launcher" >/dev/null 2>&1; then
    echo "$launcher accepted Java 21" >&2
    exit 1
  fi
  output="$(PVPSCENE_JAVA="$JAVA25" PVPSCENE_JAVA_TEST_ONLY=1 bash "$ROOT_DIR/$launcher")"
  [[ "$output" == *"$JAVA25"* ]] || { echo "$launcher did not select Java 25" >&2; exit 1; }
done

echo 'Java launcher guard tests passed (Java 21 rejected; Java 25 override selected).'
