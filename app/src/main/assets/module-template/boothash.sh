#!/system/bin/sh
# Kaorios Verified Boot Hash helper (strict POSIX sh, LF-only).
# Subcommands:
#   --extract                  Print "<64-hex> <source>" or exit 1.
#   --capture                  Capture & cache boot hash during module flash (never aborts).
#   --apply [resetprop_path]   Resolve & match ro.boot.vbmeta.digest on boot/action.

if [ -z "$MODDIR" ]; then
    MODDIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
fi

KAORIOS_DATA_DIR="${KAORIOS_DATA_DIR:-/data/adb/kaorios}"
BOOTHASH_CACHE="$KAORIOS_DATA_DIR/boot_hash"
BOOTHASH_OVERRIDE="$KAORIOS_DATA_DIR/boot_hash.override"
KAORIOS_LEGACY_BOOTHASH="${KAORIOS_LEGACY_BOOTHASH:-/data/adb/boot_hash}"
KAORIOS_TRICKY_HBK="${KAORIOS_TRICKY_HBK:-/data/adb/tricky_store/hbk}"
KAORIOS_CMDLINE="${KAORIOS_CMDLINE:-/proc/cmdline}"
KAORIOS_PACKAGES_LIST="${KAORIOS_PACKAGES_LIST:-/data/system/packages.list}"
KAORIOS_DEX_PATH="${KAORIOS_DEX_PATH:-$MODDIR/boothash.dex}"
KAORIOS_TMP_DIR="${KAORIOS_TMP_DIR:-/data/local/tmp}"

ZERO_HASH="0000000000000000000000000000000000000000000000000000000000000000"
EMPTY_SHA256="e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

RESOLVED_HASH=""
RESOLVED_SOURCE=""

short_hash() {
    h="$1"
    prefix=$(printf '%s' "$h" | cut -c1-16)
    suffix=$(printf '%s' "$h" | cut -c57-64)
    printf '%s...%s' "$prefix" "$suffix"
}

normalize_valid_boothash() {
    raw="$1"
    [ -z "$raw" ] && return 1
    clean=$(printf '%s\n' "$raw" | sed 's/#.*$//' | tr -d '[:space:]' | sed 's/^0[xX]//' | tr 'A-F' 'a-f')
    case "$clean" in
        "$ZERO_HASH"|"$EMPTY_SHA256") return 1 ;;
    esac
    if printf '%s\n' "$clean" | grep -Eq '^[0-9a-f]{64}$'; then
        printf '%s\n' "$clean"
        return 0
    fi
    return 1
}

find_resetprop() {
    explicit="$1"
    if [ -n "$explicit" ] && [ -x "$explicit" ]; then
        printf '%s\n' "$explicit"
        return 0
    fi
    if command -v resetprop >/dev/null 2>&1; then
        command -v resetprop
        return 0
    fi
    for p in /data/adb/ksu/bin/resetprop /data/adb/magisk/resetprop /data/adb/ap/bin/resetprop; do
        if [ -x "$p" ]; then
            printf '%s\n' "$p"
            return 0
        fi
    done
    return 1
}

find_busybox() {
    for p in /data/adb/ksu/bin/busybox /data/adb/magisk/busybox /data/adb/ap/bin/busybox; do
        if [ -x "$p" ]; then
            printf '%s\n' "$p"
            return 0
        fi
    done
    if command -v busybox >/dev/null 2>&1; then
        command -v busybox
        return 0
    fi
    return 1
}

find_app_process() {
    for p in /system/bin/app_process64 /system/bin/app_process; do
        if [ -x "$p" ]; then
            printf '%s\n' "$p"
            return 0
        fi
    done
    if command -v app_process64 >/dev/null 2>&1; then
        command -v app_process64
        return 0
    fi
    if command -v app_process >/dev/null 2>&1; then
        command -v app_process
        return 0
    fi
    return 1
}

run_with_timeout() {
    if command -v timeout >/dev/null 2>&1; then
        timeout 15 "$@"
    else
        "$@"
    fi
}

read_hbk_binary() {
    file="$1"
    [ -f "$file" ] || return 1
    sz=$(wc -c < "$file" 2>/dev/null | tr -d '[:space:]')
    [ "$sz" = "32" ] || return 1
    hex=""
    if command -v od >/dev/null 2>&1; then
        hex=$(od -An -tx1 -v "$file" 2>/dev/null | tr -d '[:space:]')
    elif command -v hexdump >/dev/null 2>&1; then
        hex=$(hexdump -ve '1/1 "%02x"' "$file" 2>/dev/null)
    fi
    normalize_valid_boothash "$hex"
}

extract_from_file() {
    file="$1"
    [ -f "$file" ] || return 1
    content=$(grep -v '^[[:space:]]*#' "$file" 2>/dev/null | head -n 1)
    normalize_valid_boothash "$content"
}

extract_from_cmdline() {
    [ -r "$KAORIOS_CMDLINE" ] || return 1
    raw=$(tr ' ' '\n' < "$KAORIOS_CMDLINE" 2>/dev/null | sed -n 's/^androidboot\.vbmeta\.digest=//p' | head -n 1)
    normalize_valid_boothash "$raw"
}

extract_from_prop() {
    raw=$(getprop ro.boot.vbmeta.digest 2>/dev/null)
    normalize_valid_boothash "$raw"
}

extract_from_tee() {
    boot_done=$(getprop sys.boot_completed 2>/dev/null)
    [ "$boot_done" = "1" ] || return 1
    [ -r "$KAORIOS_DEX_PATH" ] || return 1
    app_proc=$(find_app_process) || return 1
    busybox_bin=$(find_busybox 2>/dev/null || true)

    kaorios_uid=""
    if [ -r "$KAORIOS_PACKAGES_LIST" ]; then
        kaorios_uid=$(awk '$1 == "com.kousei.kaorios" { print $2; exit }' "$KAORIOS_PACKAGES_LIST" 2>/dev/null)
        case "$kaorios_uid" in
            ''|*[!0-9]*) kaorios_uid="" ;;
        esac
    fi

    uids="2000"
    if [ -n "$kaorios_uid" ]; then
        uids="$uids $kaorios_uid"
    fi
    uids="$uids 1000"

    for uid in $uids; do
        out=""
        if [ -n "$busybox_bin" ]; then
            out=$(CLASSPATH="$KAORIOS_DEX_PATH" run_with_timeout "$busybox_bin" setuidgid "$uid" "$app_proc" /system/bin com.kaorios.boothash.BootHashExtractor 2>/dev/null || true)
        elif command -v su >/dev/null 2>&1; then
            tmp_dex="$KAORIOS_TMP_DIR/.kaorios_boothash_$$.dex"
            if cp -f "$KAORIOS_DEX_PATH" "$tmp_dex" 2>/dev/null && chmod 0644 "$tmp_dex" 2>/dev/null; then
                out=$(run_with_timeout su "$uid" -c "CLASSPATH='$tmp_dex' '$app_proc' /system/bin com.kaorios.boothash.BootHashExtractor" 2>/dev/null || true)
            fi
            rm -f "$tmp_dex" 2>/dev/null || true
        fi
        if valid=$(normalize_valid_boothash "$out"); then
            printf '%s\n' "$valid"
            return 0
        fi
    done

    out=$(CLASSPATH="$KAORIOS_DEX_PATH" run_with_timeout "$app_proc" /system/bin com.kaorios.boothash.BootHashExtractor 2>/dev/null || true)
    if valid=$(normalize_valid_boothash "$out"); then
        printf '%s\n' "$valid"
        return 0
    fi
    return 1
}

resolve_boothash() {
    retry_max="$1"
    retry_sleep="$2"
    RESOLVED_HASH=""
    RESOLVED_SOURCE=""

    if h=$(extract_from_file "$BOOTHASH_OVERRIDE"); then
        RESOLVED_HASH="$h"
        RESOLVED_SOURCE="override"
        return 0
    fi

    boot_done=$(getprop sys.boot_completed 2>/dev/null)
    if [ "$boot_done" = "1" ]; then
        attempt=1
        while [ "$attempt" -le "$retry_max" ]; do
            if h=$(extract_from_tee); then
                RESOLVED_HASH="$h"
                RESOLVED_SOURCE="tee"
                return 0
            fi
            if [ "$attempt" -lt "$retry_max" ] && [ "$retry_sleep" -gt 0 ]; then
                sleep "$retry_sleep"
            fi
            attempt=$((attempt + 1))
        done
    fi

    if h=$(extract_from_cmdline); then
        RESOLVED_HASH="$h"
        RESOLVED_SOURCE="cmdline"
        return 0
    fi

    if h=$(extract_from_prop); then
        RESOLVED_HASH="$h"
        RESOLVED_SOURCE="prop"
        return 0
    fi

    if h=$(extract_from_file "$BOOTHASH_CACHE"); then
        RESOLVED_HASH="$h"
        RESOLVED_SOURCE="cache"
        return 0
    fi

    if h=$(extract_from_file "$KAORIOS_LEGACY_BOOTHASH"); then
        RESOLVED_HASH="$h"
        RESOLVED_SOURCE="adb_boot_hash"
        return 0
    fi

    if h=$(read_hbk_binary "$KAORIOS_TRICKY_HBK"); then
        RESOLVED_HASH="$h"
        RESOLVED_SOURCE="tricky_hbk"
        return 0
    fi

    return 1
}

save_boothash() {
    hash="$1"
    if [ -f "$BOOTHASH_CACHE" ]; then
        existing=$(extract_from_file "$BOOTHASH_CACHE" 2>/dev/null || true)
        if [ "$existing" = "$hash" ]; then
            return 0
        fi
    fi
    mkdir -p "$KAORIOS_DATA_DIR" 2>/dev/null || return 1
    chmod 0700 "$KAORIOS_DATA_DIR" 2>/dev/null || true
    tmp_file="$BOOTHASH_CACHE.tmp.$$"
    if printf '%s\n' "$hash" > "$tmp_file" 2>/dev/null; then
        chmod 0644 "$tmp_file" 2>/dev/null || true
        mv -f "$tmp_file" "$BOOTHASH_CACHE" 2>/dev/null || {
            rm -f "$tmp_file" 2>/dev/null || true
            return 1
        }
        return 0
    fi
    rm -f "$tmp_file" 2>/dev/null || true
    return 1
}

detect_vbmeta_size() {
    current_size=$(getprop ro.boot.vbmeta.size 2>/dev/null)
    case "$current_size" in
        ''|0|*[!0-9]*) ;;
        *)
            printf '%s\n' "$current_size"
            return 0
            ;;
    esac
    slot=$(getprop ro.boot.slot_suffix 2>/dev/null)
    for dev in "/dev/block/by-name/vbmeta$slot" "/dev/block/by-name/vbmeta"; do
        [ -e "$dev" ] || continue
        sz=""
        if command -v blockdev >/dev/null 2>&1; then
            sz=$(blockdev --getbsz "$dev" 2>/dev/null || true)
        elif command -v toybox >/dev/null 2>&1; then
            sz=$(toybox blockdev --getbsz "$dev" 2>/dev/null || true)
        fi
        case "$sz" in
            ''|0|*[!0-9]*) ;;
            *)
                printf '%s\n' "$sz"
                return 0
                ;;
        esac
    done
    printf '4096\n'
}

fill_empty_prop() {
    rp="$1"
    key="$2"
    val="$3"
    cur=$(getprop "$key" 2>/dev/null)
    if [ -z "$cur" ] || { [ "$key" = "ro.boot.vbmeta.size" ] && [ "$cur" = "0" ]; }; then
        "$rp" -n "$key" "$val"
    fi
}

mode="${1:-}"
case "$mode" in
    --extract)
        if resolve_boothash 1 0; then
            printf '%s %s\n' "$RESOLVED_HASH" "$RESOLVED_SOURCE"
            exit 0
        fi
        exit 1
        ;;
    --capture)
        if resolve_boothash 1 0; then
            if [ "$RESOLVED_SOURCE" != "override" ]; then
                save_boothash "$RESOLVED_HASH" || true
            fi
            echo "✅ Verified Boot Hash captured ($RESOLVED_SOURCE): $(short_hash "$RESOLVED_HASH")"
            if [ "$RESOLVED_SOURCE" != "override" ]; then
                echo "✅ Saved to $BOOTHASH_CACHE (auto-matched on boot)."
            else
                echo "✅ Using manual override from $BOOTHASH_OVERRIDE (auto-matched on boot)."
            fi
        else
            echo "⚠️ Verified Boot Hash not available during install; service.sh will auto-extract & match on boot."
        fi
        exit 0
        ;;
    --apply)
        RESETPROP_BIN=$(find_resetprop "${2:-}" 2>/dev/null || true)
        if [ -z "$RESETPROP_BIN" ]; then
            echo "[!] resetprop not found; cannot apply Verified Boot Hash"
            exit 0
        fi
        retry_max="${KAORIOS_RETRY_MAX:-5}"
        retry_sleep="${KAORIOS_RETRY_SLEEP:-2}"
        if ! resolve_boothash "$retry_max" "$retry_sleep"; then
            echo "[!] Verified Boot Hash unavailable (TEE/cmdline/prop/cache empty); leaving ro.boot.vbmeta.digest unchanged."
            exit 0
        fi
        if [ "$RESOLVED_SOURCE" != "override" ]; then
            save_boothash "$RESOLVED_HASH" || true
        fi
        current_digest=$(getprop ro.boot.vbmeta.digest 2>/dev/null | tr -d '[:space:]' | tr 'A-F' 'a-f')
        if [ "$current_digest" != "$RESOLVED_HASH" ]; then
            "$RESETPROP_BIN" -n ro.boot.vbmeta.digest "$RESOLVED_HASH"
            echo "[+] ro.boot.vbmeta.digest matched ($RESOLVED_SOURCE): $(short_hash "$RESOLVED_HASH")"
        else
            echo "[+] ro.boot.vbmeta.digest already matches ($RESOLVED_SOURCE): $(short_hash "$RESOLVED_HASH")"
        fi
        fill_empty_prop "$RESETPROP_BIN" "ro.boot.vbmeta.hash_alg" "sha256"
        fill_empty_prop "$RESETPROP_BIN" "ro.boot.vbmeta.avb_version" "1.0"
        fill_empty_prop "$RESETPROP_BIN" "ro.boot.vbmeta.invalidate_on_error" "yes"
        vbmeta_size=$(detect_vbmeta_size)
        fill_empty_prop "$RESETPROP_BIN" "ro.boot.vbmeta.size" "$vbmeta_size"
        exit 0
        ;;
    *)
        echo "Usage: $0 {--extract|--capture|--apply [resetprop_path]}" >&2
        exit 2
        ;;
esac
