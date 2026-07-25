#!/usr/bin/env bash
# Runs the Paper-console portion of the PvPScene highlight E2E check.
# Default is a no-op preflight.  Pass --run only after a watcher is online.
set -euo pipefail

usage() {
  echo "Usage: $0 [--run] [--input pvp_sample1] [--watcher Kamesuta]"
}

run=false
input=pvp_sample1
watcher=Kamesuta
while (($#)); do
  case "$1" in
    --run) run=true ;;
    --input) input=${2:?missing input}; shift ;;
    --watcher) watcher=${2:?missing watcher}; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

case "$input" in (*[!A-Za-z0-9._-]*|''|.|..) echo "Unsafe replay id" >&2; exit 2;; esac
case "$watcher" in (*[!A-Za-z0-9_]*|'') echo "Unsafe watcher name" >&2; exit 2;; esac

session=mc-dev
log_dir=/private/tmp/pvpscene-e2e
log_file="$log_dir/highlight-$(date +%Y%m%d-%H%M%S).log"
highlight="${input}_highlight"

if ! tmux has-session -t "$session" 2>/dev/null; then
  echo "Paper tmux session '$session' is not available." >&2
  exit 1
fi

echo "Paper session: $session"
echo "Input: $input; watcher: $watcher; expected output: $highlight"
echo "The watcher must already be online and OP/admin."
if ! $run; then
  echo "Preflight OK.  Re-run with --run to issue commands; no server command was sent."
  exit 0
fi

mkdir -p "$log_dir"
: > "$log_file"
tmux pipe-pane -o -t "$session" "cat >> '$log_file'"
send() { tmux send-keys -t "$session" "$1" Enter; }
wait_for() {
  local pattern=$1 description=$2 seconds=${3:-15}
  for _ in $(seq 1 "$seconds"); do
    grep -qE "$pattern" "$log_file" && return 0
    sleep 1
  done
  echo "Timed out waiting for $description; inspect $log_file" >&2
  return 1
}

# Console is intentionally used with an explicit watcher; it has admin permission.
send "pvpscene highlight create $input"
for _ in $(seq 1 30); do
  sleep 1
  send "pvpscene highlight status $input"
  if grep -q "${highlight}.*COMPLETED\|COMPLETED.*${highlight}" "$log_file"; then break; fi
  if grep -q "${highlight}.*FAILED\|FAILED.*${highlight}" "$log_file"; then
    echo "Highlight creation failed; inspect $log_file" >&2; exit 1
  fi
done
if ! grep -q "${highlight}.*COMPLETED\|COMPLETED.*${highlight}" "$log_file"; then
  echo "No COMPLETED result within 30 seconds; inspect $log_file" >&2; exit 1
fi

send "pvpscene play start $highlight $watcher"
wait_for "リプレイを再生しました: id=${highlight} watcher=${watcher}" "play start response"
send "pvpscene play status $watcher"
wait_for "${highlight}→.*:PLAYING" "PvPScene PLAYING status"
# Keep the actual AdvancedReplay session alive long enough to avoid treating an
# immediate start/finish race as a successful E2E run.
sleep 3
send "pvpscene play stop $watcher"
wait_for "再生セッションを終了しました: watcher=${watcher} id=${highlight}" "play stop response"
send "pvpscene play status $watcher"
wait_for "${watcher} は再生中ではありません" "stopped status"
echo "Commands sent. Evidence log: $log_file"
