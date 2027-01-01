SKIPUNZIP=0

if ! command -v ui_print >/dev/null 2>&1; then
  ui_print() {
    echo "$1"
  }
fi

fail_install() {
  if [ -n "$1" ]; then
    ui_print "$1"
  fi
  if command -v abort >/dev/null 2>&1; then
    abort
  fi
  exit 1
}

FRAMEWORK_DIR="$MODPATH/system/framework"
LIBKAORI_64="$MODPATH/system/lib64/libkaoripif.so"
LIBKAORI_32="$MODPATH/system/lib/libkaoripif.so"

ui_print " "
ui_print "KaoriosToolbox Module"
ui_print "────────────────────────────"

if [ ! -d "$FRAMEWORK_DIR" ]; then
  ui_print "❌ ERROR: system/framework directory not found in the module!"
  ui_print "➡️  Please verify the module structure."
  fail_install
fi

JAR_COUNT=0
for JAR_FILE in "$FRAMEWORK_DIR"/*.jar; do
  [ -f "$JAR_FILE" ] || continue
  JAR_NAME=$(basename "$JAR_FILE")
  FILE_SIZE=$(stat -c %s "$JAR_FILE" 2>/dev/null || wc -c < "$JAR_FILE" 2>/dev/null)
  if [ -z "$FILE_SIZE" ] || [ "$FILE_SIZE" -eq 0 ]; then
    ui_print "❌ ERROR: $JAR_NAME is a 0 KB template file"
    ui_print " "
    ui_print "➡️  INSTRUCTIONS:"
    ui_print "   1. Extract the module ZIP"
    ui_print "   2. Replace the file at:"
    ui_print "      system/framework/$JAR_NAME"
    ui_print "   3. Repack the ZIP and flash again"
    ui_print " "
    fail_install "⛔ Installation aborted"
  fi
  ui_print "✅ $JAR_NAME is valid (${FILE_SIZE} bytes)."
  JAR_COUNT=$((JAR_COUNT + 1))
done

if [ "$JAR_COUNT" -eq 0 ]; then
  ui_print "❌ ERROR: No framework JAR found in system/framework!"
  ui_print "➡️  Please verify the module structure."
  fail_install
fi

TARGET_ARCH="${ARCH:-}"
if [ -z "$TARGET_ARCH" ]; then
  case "$(uname -m 2>/dev/null)" in
    x86_64|amd64) TARGET_ARCH="x64" ;;
    i?86|x86) TARGET_ARCH="x86" ;;
    aarch64|arm64) TARGET_ARCH="arm64" ;;
    arm*) TARGET_ARCH="arm" ;;
  esac
fi

case "$TARGET_ARCH" in
  x64|x86_64)
    if [ -f "$MODPATH/kaoripif/x86_64/libkaoripif.so" ]; then
      mkdir -p "$MODPATH/system/lib64"
      mv -f "$MODPATH/kaoripif/x86_64/libkaoripif.so" "$MODPATH/system/lib64/libkaoripif.so"
    fi
    if [ -f "$MODPATH/kaoripif/x86/libkaoripif.so" ]; then
      mkdir -p "$MODPATH/system/lib"
      mv -f "$MODPATH/kaoripif/x86/libkaoripif.so" "$MODPATH/system/lib/libkaoripif.so"
    fi
    ui_print "✅ Selected x86_64/x86 native PIF libraries."
    ;;
  x86|i?86)
    rm -f "$MODPATH/system/lib64/libkaoripif.so"
    if [ -f "$MODPATH/kaoripif/x86/libkaoripif.so" ]; then
      mkdir -p "$MODPATH/system/lib"
      mv -f "$MODPATH/kaoripif/x86/libkaoripif.so" "$MODPATH/system/lib/libkaoripif.so"
    fi
    ui_print "✅ Selected x86 native PIF library."
    ;;
  arm)
    rm -f "$MODPATH/system/lib64/libkaoripif.so"
    ;;
esac
rm -rf "$MODPATH/kaoripif"

if [ -d "$MODPATH/system/framework" ]; then
  set_perm_recursive "$MODPATH/system/framework" 0 0 0755 0644
  chcon -R u:object_r:system_file:s0 "$MODPATH/system/framework" 2>/dev/null || true
fi
if [ -d "$MODPATH/system/etc/permissions" ]; then
  set_perm_recursive "$MODPATH/system/etc/permissions" 0 0 0755 0644
  chcon -R u:object_r:system_file:s0 "$MODPATH/system/etc/permissions" 2>/dev/null || true
fi
if [ -d "$MODPATH/system/lib64" ]; then
  set_perm_recursive "$MODPATH/system/lib64" 0 0 0755 0644
  chcon -R u:object_r:system_file:s0 "$MODPATH/system/lib64" 2>/dev/null || true
fi
if [ -d "$MODPATH/system/lib" ]; then
  set_perm_recursive "$MODPATH/system/lib" 0 0 0755 0644
  chcon -R u:object_r:system_file:s0 "$MODPATH/system/lib" 2>/dev/null || true
fi
if [ -d "$MODPATH/system/priv-app" ]; then
  set_perm_recursive "$MODPATH/system/priv-app" 0 0 0755 0644
  chcon -R u:object_r:system_file:s0 "$MODPATH/system/priv-app" 2>/dev/null || true
  ui_print "✅ KaoriosToolbox priv-app installed."
fi

if [ -f "$LIBKAORI_64" ] || [ -f "$LIBKAORI_32" ]; then
  ui_print "✅ Native PIF libraries installed."
fi

for SCRIPT_FILE in "$MODPATH/boothash.sh" "$MODPATH/service.sh" "$MODPATH/post-fs-data.sh" "$MODPATH/action.sh"; do
  if [ -f "$SCRIPT_FILE" ]; then
    set_perm "$SCRIPT_FILE" 0 0 0755 2>/dev/null || chmod 0755 "$SCRIPT_FILE" 2>/dev/null || true
  fi
done
if [ -f "$MODPATH/boothash.dex" ]; then
  set_perm "$MODPATH/boothash.dex" 0 0 0644 2>/dev/null || chmod 0644 "$MODPATH/boothash.dex" 2>/dev/null || true
fi

if [ -f "$MODPATH/boothash.sh" ]; then
  ui_print " "
  ui_print "── Verified Boot Hash ──"
  BOOTHASH_OUT=$(sh "$MODPATH/boothash.sh" --capture 2>&1 || true)
  if [ -n "$BOOTHASH_OUT" ]; then
    printf '%s\n' "$BOOTHASH_OUT" | while IFS= read -r bh_line; do
      [ -n "$bh_line" ] && ui_print "$bh_line"
    done
  fi
fi

# Note: do NOT source service.sh during installation; service.sh waits for
# sys.boot_completed=1 and is executed automatically at boot by Magisk/KernelSU.

# Clean up any leftover files from previous deprecated methods
rm -f /data/data/com.google.android.gms/cache/pif.prop /data/data/com.google.android.gms/pif.prop \
    /data/data/com.google.android.gms/cache/pif.json /data/data/com.google.android.gms/pif.json
rm -rf /data/system/package_cache/*
rm -rf /data/dalvik-cache/arm64/system@framework@* /data/dalvik-cache/arm64/system_ext@framework@*
rm -rf /data/dalvik-cache/arm/system@framework@* /data/dalvik-cache/arm/system_ext@framework@*
rm -rf /data/misc/apexdata/com.android.art/dalvik-cache/arm64/system@framework@* /data/misc/apexdata/com.android.art/dalvik-cache/arm64/system_ext@framework@*
rm -rf /data/misc/apexdata/com.android.art/dalvik-cache/arm/system@framework@* /data/misc/apexdata/com.android.art/dalvik-cache/arm/system_ext@framework@*
rm -rf /data/dalvik-cache/arm64/product@framework@* /data/dalvik-cache/arm64/vendor@framework@* /data/dalvik-cache/arm64/odm@framework@*
rm -rf /data/dalvik-cache/arm/product@framework@* /data/dalvik-cache/arm/vendor@framework@* /data/dalvik-cache/arm/odm@framework@*
rm -rf /data/misc/apexdata/com.android.art/dalvik-cache/arm64/product@framework@* /data/misc/apexdata/com.android.art/dalvik-cache/arm64/vendor@framework@* /data/misc/apexdata/com.android.art/dalvik-cache/arm64/odm@framework@*
rm -rf /data/misc/apexdata/com.android.art/dalvik-cache/arm/product@framework@* /data/misc/apexdata/com.android.art/dalvik-cache/arm/vendor@framework@* /data/misc/apexdata/com.android.art/dalvik-cache/arm/odm@framework@*
