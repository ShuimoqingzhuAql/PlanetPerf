#!/system/bin/sh
# 星布谷地运行时补丁守护进程（由 App 部署到 /data/adb/PlanetPerf）
trap '' HUP
BASE=/data/adb/PlanetPerf
PKGS="com.miHoYo.Planet com.miHoYo.Planet.bilibili com.miHoYo.Planet.bili com.HoYoverse.Planet gg.com.HoYoverse.Planet"
FPS_OFFSET=0x19a2fd0
LOG="$BASE/watchdog.log"

log() { echo "$(date '+%F %T') $*" >> "$LOG"; }

find_game() {
    for p in $PKGS; do
        pid=$(pidof "$p" 2>/dev/null | awk '{print $1}')
        if [ -n "$pid" ]; then echo "$pid $p"; return 0; fi
    done
    return 1
}

base_of() {
    awk '$3 ~ /^0+$/ && $NF ~ /\/libunity\.so$/ {print $1}' maps 2>/dev/null | sort -r | head -1 | cut -d- -f1
}

# Exact 64-bit unsigned hex addition via 32-bit limbs (avoids awk 53-bit float precision loss)
hexadd() {
    awk -v a="$1" -v b="$2" -v div="${3:-1}" '
    function hex2limbs(s, out,    n, hi_s, lo_s, i, v) {
        sub(/^0[xX]/, "", s)
        n = length(s)
        lo_s = (n > 8) ? substr(s, n - 7) : s
        hi_s = (n > 8) ? substr(s, 1, n - 8) : ""
        v = 0
        for (i = 1; i <= length(hi_s); i++) v = v * 16 + (index("0123456789abcdef", tolower(substr(hi_s, i, 1))) - 1)
        out[1] = v
        v = 0
        for (i = 1; i <= length(lo_s); i++) v = v * 16 + (index("0123456789abcdef", tolower(substr(lo_s, i, 1))) - 1)
        out[0] = v
    }
    BEGIN {
        M32 = 4294967296
        hex2limbs(a, la); hex2limbs(b, lb)
        lo = la[0] + lb[0]
        carry = int(lo / M32); lo = lo - carry * M32
        hi = la[1] + lb[1] + carry
        if (div == 4) {
            r = hi % 4
            hi = int(hi / 4)
            lo = int((r * M32 + lo) / 4)
        }
        # Convert (hi * 2^32 + lo) to exact decimal via 16-bit steps in base 10^9 (< 6.6e13 << 2^53)
        B = 1000000000
        d0 = 0; d1 = 0; d2 = 0
        w[1] = int(hi / 65536); w[2] = hi % 65536
        w[3] = int(lo / 65536); w[4] = lo % 65536
        for (k = 1; k <= 4; k++) {
            t = d0 * 65536 + w[k]; c = int(t / B); d0 = t - c * B
            t = d1 * 65536 + c;    c = int(t / B); d1 = t - c * B
            d2 = d2 * 65536 + c
        }
        if (d2 > 0) printf "%.0f%09.0f%09.0f", d2, d1, d0
        else if (d1 > 0) printf "%.0f%09.0f", d1, d0
        else printf "%.0f", d0
    }'
}

# All seeks below are in aligned four-byte words. The working directory pins the
# procfs entry so a recycled PID cannot redirect a later read or write.
rd32() {
    dd if=mem bs=4 skip="$1" count=1 2>/dev/null | od -An -tx1 | awk 'NF == 4 {print $4 $3 $2 $1}'
}
wrN() { printf "$2" | dd of=mem bs=4 seek="$1" conv=notrunc 2>/dev/null; }

supported_fps() {
    case "$1" in 30|60|90|120|144|165|185) return 0 ;; *) return 1 ;; esac
}

inspect_game() {
    COMPAT=waiting
    VALUE=
    cd "/proc/$PP" 2>/dev/null || return
    [ "$(tr '\000' '\n' < cmdline | head -1)" = "$GP" ] || return
    UBASE=$(base_of)
    case "$UBASE" in '') return ;; *[!0-9A-Fa-f]*) COMPAT=unsupported; return ;; esac
    SKIP=$(hexadd "$UBASE" "$FPS_OFFSET" 4)
    VALUE=$(read_fps_value)
    COMPAT=ready
}

mov_size() {
    value=$1
    reg=$2
    printf '\\x%02x\\x%02x\\x%02x\\x52' \
        "$(( (value & 7) << 5 | reg ))" "$(( (value >> 3) & 255 ))" "$(( 128 | (value >> 11) ))"
}

read_fps_value() {
    word=$(rd32 "$SKIP")
    [ -n "$word" ] && echo "$((0x$word))"
}

patch_fps() {
    FV=$1
    [ "$COMPAT" = ready ] && supported_fps "$FV" || return 1
    [ "$VALUE" != "$FV" ] || return 0
    case "$FV" in
        30)  B='\x1e\x00\x00\x00' ;;
        60)  B='\x3c\x00\x00\x00' ;;
        90)  B='\x5a\x00\x00\x00' ;;
        120) B='\x78\x00\x00\x00' ;;
        144) B='\x90\x00\x00\x00' ;;
        165) B='\xa5\x00\x00\x00' ;;
        185) B='\xb9\x00\x00\x00' ;;
    esac
    wrN "$SKIP" "$B" && [ "$(read_fps_value)" = "$FV" ] || return 1
    log "fps $VALUE -> $FV pid=$PP"
}

patch_resolution() {
    [ "$COMPAT" = ready ] || return
    [ -f "$BASE/res.conf" ] || return
    { read -r RW; read -r RH; read -r RE; } < "$BASE/res.conf" || return
    [ "$RE" = on ] || return
    case "$RW" in ''|0*|*[!0-9]*) return ;; esac
    case "$RH" in ''|0*|*[!0-9]*) return ;; esac
    [ "$RW" -ge 1 ] && [ "$RW" -le 65535 ] || return
    [ "$RH" -ge 1 ] && [ "$RH" -le 65535 ] || return
    SA=$(hexadd "$UBASE" 0x15b3d40 4)
    SB=$(hexadd "$UBASE" 0x15b3d94 4)
    SC=$(hexadd "$UBASE" 0xda0874 4)
    [ "$(rd32 "$SA")" = 29400b01 ] &&
        [ "$(rd32 "$SB")" = b9411261 ] &&
        [ "$(rd32 "$SC")" = 291d5696 ] || return 1
    CA=$(hexadd "$UBASE" 0x191a160 4)
    CB=$(hexadd "$UBASE" 0x191a1a0 4)
    CC=$(hexadd "$UBASE" 0x191a280 4)
    W8=$(mov_size "$RW" 8); H9=$(mov_size "$RH" 9)
    W1=$(mov_size "$RW" 1); H2=$(mov_size "$RH" 2)
    GEOMETRY="${W8}\x68\x12\x01\xb9${H9}\x69\x16\x01\xb9${W1}"
    # Finish all payload writes before publishing any aligned branch instruction.
    wrN "$CA" "${GEOMETRY}${H2}\xf3\x66\xf2\x17" &&
    wrN "$CB" "${GEOMETRY}\xf9\x66\xf2\x17" &&
    wrN "$CC" "${W8}${H9}\x88\x26\x1d\x29\x7b\x19\xd2\x17" &&
    wrN "$SA" '\x08\x99\x0d\x14' &&
    wrN "$SB" '\x03\x99\x0d\x14' &&
    wrN "$SC" '\x83\xe6\x2d\x14' || return 1
    log "resolution ${RW}x${RH} pid=$PP"
}

daemon_matches() {
    case "$1" in ''|0*|*[!0-9]*) return 1 ;; esac
    [ -r "/proc/$1/cmdline" ] || return 1
    args=$(tr '\000' '\n' < "/proc/$1/cmdline" 2>/dev/null) || return 1
    case "$args" in
        "sh
$BASE/watchdog.sh$2"|"/system/bin/sh
$BASE/watchdog.sh$2") return 0 ;;
        *) return 1 ;;
    esac
}

daemon_arg='
--daemon'

start_daemon() {
    old=$(cat "$BASE/watchdog.pid" 2>/dev/null)
    if daemon_matches "$old" "$daemon_arg"; then echo WATCHDOG=already; return 0; fi
    rm -f "$BASE/watchdog.ready" || return 1
    sh "$BASE/watchdog.sh" --daemon </dev/null >/dev/null 2>&1 &
    child=$!
    echo "$child" > "$BASE/watchdog.pid.tmp" && mv "$BASE/watchdog.pid.tmp" "$BASE/watchdog.pid" || return 1
    for attempt in 1 2 3 4 5; do
        if [ "$(cat "$BASE/watchdog.ready" 2>/dev/null)" = "$child" ] && daemon_matches "$child" "$daemon_arg"; then
            echo WATCHDOG=started
            return 0
        fi
        sleep 1
    done
    rm -f "$BASE/watchdog.pid"
    return 1
}

stop_daemon() {
    old=$(cat "$BASE/watchdog.pid" 2>/dev/null)
    rm -f "$BASE/watchdog.pid" "$BASE/watchdog.ready" || return 1
    for attempt in 1 2 3 4 5; do
        daemon_matches "$old" "$daemon_arg" || return 0
        sleep 1
    done
    return 1
}

status() {
    echo "ROOT=$(id -u 2>/dev/null)"
    T=$(cat "$BASE/fps.conf" 2>/dev/null)
    [ -z "$T" ] && T=off
    echo "TARGET=$T"
    if daemon_matches "$(cat "$BASE/watchdog.pid" 2>/dev/null)" "$daemon_arg"; then
        echo WATCHDOG=1
    else
        echo WATCHDOG=0
    fi
    RW=0; RH=0; RE=off
    if [ -f "$BASE/res.conf" ]; then
        { read -r RW; read -r RH; read -r RE; } < "$BASE/res.conf" 2>/dev/null
    fi
    echo "RES_W=$RW"
    echo "RES_H=$RH"
    echo "RES_ON=$RE"
    set -- $(find_game)
    PP=${1:-}
    GP=${2:-}
    if [ -z "$PP" ]; then
        echo GAME=0
        echo FPS_VALUE=
    else
        echo GAME=1
        echo "PID=$PP"
        echo "GAME_PKG=$GP"
        inspect_game
        echo "COMPAT=$COMPAT"
        [ "$COMPAT" != ready ] || echo "FPS_VALUE=$VALUE"
    fi
}

once() {
    FV=${1:-$(cat "$BASE/fps.conf" 2>/dev/null)}
    supported_fps "$FV" || { echo PATCH=mismatch; return 1; }
    set -- $(find_game)
    PP=${1:-}
    if [ -z "$PP" ]; then
        echo "PATCH=waiting"
        exit 0
    fi
    GP=$2
    inspect_game
    case "$COMPAT" in
        unsupported) echo PATCH=unsupported; return ;;
        waiting) echo PATCH=loading; return ;;
    esac
    if [ "$VALUE" = "$FV" ]; then
        echo PATCH=already
    elif patch_fps "$FV"; then
        echo PATCH=ok
    else
        echo PATCH=failed
    fi
    echo "PID=$PP"
}

case "$1" in
    --status) status; exit 0 ;;
    --once) once "$2"; exit $? ;;
    --start) start_daemon; exit $? ;;
    --stop) stop_daemon && echo WATCHDOG=stopped; exit $? ;;
    --check-upgrade)
        # Older daemons do not observe the stop file and can be between STOP/CONT.
        for entry in /proc/[0-9]*/cmdline; do
            pid=${entry#/proc/}; pid=${pid%/cmdline}
            if daemon_matches "$pid" ""; then
                echo "旧版守护仍在运行，请重启设备以完成升级"
                exit 1
            fi
        done
        exit 0 ;;
    --daemon) ;;
    *) exit 2 ;;
esac

for attempt in 1 2 3; do
    [ "$(cat "$BASE/watchdog.pid" 2>/dev/null)" = "$$" ] && break
    sleep 1
done
[ "$(cat "$BASE/watchdog.pid" 2>/dev/null)" = "$$" ] || exit 1
echo "$$" > "$BASE/watchdog.ready" || exit 1
while [ "$(cat "$BASE/watchdog.pid" 2>/dev/null)" = "$$" ]; do
    set -- $(find_game)
    PP=${1:-}; GP=${2:-}
    if [ -n "$PP" ]; then
        inspect_game
        if [ "$COMPAT" = ready ]; then
            FV=$(cat "$BASE/fps.conf" 2>/dev/null)
            if supported_fps "$FV"; then patch_fps "$FV"; fi
            patch_resolution
        fi
    fi
    sleep 1
done
