#!/bin/sh
# Run with sh tests/watchdog.sh from the repository root (also works on Android).
set -eu
work=$(mktemp -d "${TMPDIR:-/tmp}/planetperf-test.XXXXXX")
base="$work/state"
game="$work/process"
cleanup() {
    rm -f "$base/watchdog.pid"
    if [ -n "${sleeper:-}" ]; then kill "$sleeper" 2>/dev/null || true; fi
    rm -rf "$work"
}
trap cleanup EXIT
mkdir -p "$base" "$game" "$work/bin"
# Keep all game data in ordinary fixture files. Only daemon identity checks use procfs.
sed -e "s|^BASE=.*|BASE='$base'|" -e 's|cd "/proc/$PP"|cd "$GAME_DIR"|' \
    assets/watchdog.sh > "$base/watchdog.sh"
export GAME_DIR="$game"
export PATH="$work/bin:$PATH"
cat > "$work/bin/pidof" <<'MOCK'
[ "$1" = "$(cat "$GAME_DIR/package")" ] && echo 42
MOCK
chmod +x "$work/bin/"*
run() { sh "$base/watchdog.sh" "$@"; }
expect() {
    result=$(run --once "$1")
    echo "$result" | grep -Fxq "PATCH=$2" || { echo "Expected $2, got $result" >&2; exit 1; }
}
client() {
    echo "$1" > "$game/package"
    printf '%s\000' "$1" > "$game/cmdline"
}
client com.miHoYo.Planet
touch "$game/maps" "$game/mem"
expect 60 loading
echo '1000-9000 r-xp 00000000 00:01 123 /example/libunity.so' > "$game/maps"

# Little-endian words from the compatibility signature in the production script.
word() {
    printf "$2" | dd of="$game/mem" bs=4 seek="$(( (4096 + $1) / 4 ))" conv=notrunc 2>/dev/null
}
# FPS must work without resolution signatures or a known existing FPS.
for pkg in com.miHoYo.Planet com.miHoYo.Planet.bili com.miHoYo.Planet.bilibili com.HoYoverse.Planet gg.com.HoYoverse.Planet; do
    client "$pkg"
    word 0x19a2fd0 '\177\000\000\000'
    expect 60 ok
    expect 60 already
done
client com.miHoYo.Planet
if run --once 77; then echo "Accepted invalid FPS" >&2; exit 1; fi
expect 60 already
echo "PASS: all supported clients, missing library, unknown current FPS, target validation and readback"

if [ -d "/proc/$$" ]; then
    sleep 120 &
    sleeper=$!
    echo "$sleeper" > "$base/watchdog.pid"
    run --status | grep -Fxq WATCHDOG=0
    run --stop | grep -Fxq WATCHDOG=stopped
    kill -0 "$sleeper"
    echo "$sleeper" > "$base/watchdog.pid"
    printf '1920\n1080\non\n' > "$base/res.conf"
    run --start | grep -Fxq WATCHDOG=started
    run --start | grep -Fxq WATCHDOG=already
    run --status | grep -Fxq WATCHDOG=1
    # The same daemon must retry after an unreadable signature becomes available.
    : > "$game/mem"
    sleep 2
    word 0x15b3d40 '\001\013\100\051'
    word 0x15b3d94 '\141\022\101\271'
    word 0xda0874 '\226\126\035\051'
    word 0x19a2fd0 '\036\000\000\000'
    for attempt in 1 2 3 4 5; do
        if grep -q 'resolution 1920x1080' "$base/watchdog.log" 2>/dev/null; then break; fi
        sleep 1
    done
    grep -q 'resolution 1920x1080' "$base/watchdog.log"
    expect 60 ok
    run --stop | grep -Fxq WATCHDOG=stopped
    run --status | grep -Fxq WATCHDOG=0
    kill -0 "$sleeper"
    echo "PASS: stale PID, startup handshake, daemon reuse, resolution retry, cooperative stop"
fi
