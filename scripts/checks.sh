#!/usr/bin/env bash
# Static gate for myPixelIMS (build sheet T2, T3, T15, T25, T31, T38, M9). Runs in CI and on the Lenovo.
# Usage: scripts/checks.sh [path/to/app.apk]   (the APK checks are skipped when no APK is given)
set -euo pipefail
cd "$(dirname "$0")/.."
fail=0
bad() { echo "FAIL $1"; fail=1; }
ok() { echo "ok   $1"; }

src_app=app/src/main
src_priv=privileged/src/main
# A missing folder would make every grep below find nothing and pass.
for d in "$src_app" "$src_priv" core/src; do [ -d "$d" ] || { echo "FAIL missing $d"; exit 1; }; done

# T25: only :privileged references rikka.shizuku or HiddenApiBypass.
# No pipes into grep -q: it stops at the first match, and under pipefail the writer's SIGPIPE turns a
# large violation into a pass.
if grep -rqE 'rikka\.shizuku|HiddenApiBypass' "$src_app" core/src; then
  bad "T25 rikka.shizuku or HiddenApiBypass referenced outside :privileged"
else ok "T25 Shizuku and HiddenApiBypass confined to :privileged"; fi

# T25: no legacy delegate fallback anywhere.
if grep -rq 'startDelegateShellPermissionIdentity' app privileged core hidden-api-stubs --include=*.kt --include=*.java --include=*.aidl; then
  bad "T25 startDelegateShellPermissionIdentity present"
else ok "T25 no startDelegateShellPermissionIdentity"; fi

# T25: the broker adopts exactly the 2 named permissions, in exactly one place.
adopt=$(grep -rh 'adoptShellPermissionIdentity(' "$src_priv" || true)
read_priv=$(grep -rhoE 'READ_PRIVILEGED_PHONE_STATE = "[^"]*"' "$src_priv" || true)
if [ "$(echo "$adopt" | grep -c .)" -eq 1 ] && [[ "$adopt" == *MODIFY_PHONE_STATE*READ_PRIVILEGED_PHONE_STATE* ]] \
  && [ "$(echo "$adopt" | grep -o ',' | wc -l)" -eq 1 ] && [ "$read_priv" = 'READ_PRIVILEGED_PHONE_STATE = "android.permission.READ_PRIVILEGED_PHONE_STATE"' ]; then
  ok "T25 broker adopts exactly 2 permissions"
else bad "T25 broker adoption is not exactly one call with MODIFY_PHONE_STATE + READ_PRIVILEGED_PHONE_STATE"; fi

# T25: the UserService AIDL has destroy() plus exactly 3 methods.
# Every method ends in ")" then an optional "= N" then ";", however it is wrapped across lines.
n=$(sed 's#//.*##' "$src_priv"/aidl/org/gachichio/pixelims/privileged/IPrivilegedService.aidl | tr '\n' ' ' | grep -oE '\)[[:space:]]*(=[[:space:]]*[0-9]+[[:space:]]*)?;' | wc -l)
[ "$n" -eq 4 ] && ok "T25 UserService has destroy + 3 methods" || bad "T25 UserService has $n methods (want 4 incl. destroy)"
if grep -rqE '\.daemon\(false\)' "$src_priv" && ! grep -rqE '\.daemon\(true\)' "$src_priv"; then
  ok "T25 UserService daemon(false)"
else bad "T25 daemon(false) missing in code"; fi

# T38: identifier APIs are banned everywhere, as Java getters and as Kotlin properties.
if grep -rqE '\b(getImei|getMeid|getSubscriberId|getIccId|getSimSerialNumber|getLine1Number|getDeviceId|getPhoneNumber|getSerial)\b|\.(imei|meid|subscriberId|iccId|simSerialNumber|line1Number|deviceId)\b|ANDROID_ID' app/src privileged/src core/src; then
  bad "T38 identifier API used"
else ok "T38 no identifier APIs"; fi

# T31: one exemption call anywhere, with exactly these 4 prefixes (a bare "L" would exempt everything).
calls=$(grep -rhcE '(add|set)HiddenApiExemptions\(' app/src privileged/src core/src | awk '{s+=$1} END {print s+0}')
ex=$(sed -n '/addHiddenApiExemptions(/,/)/p' "$src_priv"/java/org/gachichio/pixelims/privileged/Privileged.kt | grep -oE '"[^"]*"' | sort -u | tr '\n' ' ')
want='"Landroid/app/IInstrumentationWatcher" "Landroid/os/ServiceManager" "Landroid/telephony/" "Lcom/android/internal/telephony/" '
[ "$calls" -eq 1 ] && [ "$ex" = "$want" ] && ok "T31 exemptions: $ex" || bad "T31 exemptions changed ($calls calls): $ex"

# M9: exactly 8 direct runtime library coordinates (the Compose BOM is a platform, junit is test-only).
libs=$(sed -n '/^\[libraries\]/,/^\[/p' gradle/libs.versions.toml | grep -E '^[a-z]' | grep -vE '^(androidx-compose-bom|junit) ' | wc -l)
[ "$libs" -eq 8 ] && ok "M9 8 runtime coordinates" || bad "M9 catalogue has $libs runtime coordinates (want 8)"

# Manifest source: no INTERNET, SEND_SMS, QUERY_ALL_PACKAGES, cleartext.
if grep -qE 'permission\.(INTERNET|SEND_SMS|QUERY_ALL_PACKAGES|ACCESS_NETWORK_STATE)"' "$src_app"/AndroidManifest.xml "$src_priv"/AndroidManifest.xml; then
  bad "T2 banned permission in a manifest"
else ok "T2 no banned permission in source manifests"; fi
grep -q 'allowBackup="false"' "$src_app"/AndroidManifest.xml && ok "backup off" || bad "allowBackup is not false"

# T40 and "never persistent": every overrideConfig write passes persistent = false, and the
# calls that change the setting the user sees are absent.
# The method is looked up once, and every call on the CarrierConfigManager, whatever it is named, ends in false.
lookups=$(grep -rhoE '"overrideConfig"' app/src privileged/src core/src | wc -l)
inv=$(grep -rhE '\.invoke\(ccm,' "$src_priv" || true)
if [ "$lookups" -eq 1 ] && [ "$(echo "$inv" | grep -c .)" -ge 1 ] && [ "$(echo "$inv" | grep -c .)" -eq "$(echo "$inv" | grep -cE ', false\)$')" ] \
  && ! grep -rqE 'setVoNrEnabled|setAdvancedCallingSettingEnabled|persistent\s*=\s*true' app/src privileged/src core/src; then
  ok "T40 overrides never persistent"
else bad "T40 a persistent override or a user-setting call"; fi

# T3: no sockets or URL connections in our code.
if grep -rqE 'java\.net\.(Socket|ServerSocket|URL|HttpURLConnection|\*)|DatagramSocket|LocalServerSocket' app/src privileged/src core/src; then
  bad "T3 network or socket API in source"
else ok "T3 no socket or URL APIs in source"; fi

# Shizuku certificate pin: allowed empty in a build, but the sign script refuses while it is.
pin=$(grep -oE 'SHIZUKU_CERT_SHA256 = "[^"]*"' "$src_priv"/java/org/gachichio/pixelims/privileged/Privileged.kt)
if [ "$pin" = 'SHIZUKU_CERT_SHA256 = ""' ]; then
  echo "note Shizuku certificate not pinned yet (T0); release signing will refuse"
elif [[ "$pin" =~ ^SHIZUKU_CERT_SHA256\ =\ \"([0-9A-Fa-f]{2}:?){31}[0-9A-Fa-f]{2}\"$ ]]; then
  ok "Shizuku certificate pinned"
else bad "Shizuku certificate pin is not a SHA-256: $pin"; fi

# APK checks: the merged manifest is what ships.
if [ $# -ge 1 ]; then
  apk=$1
  aapt2=${AAPT2:-$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/ | sort -V | tail -1)aapt2}
  perms=$("$aapt2" dump permissions "$apk")
  if grep -qE "INTERNET|SEND_SMS|QUERY_ALL_PACKAGES|ACCESS_NETWORK_STATE|READ_SMS|RECEIVE_SMS" <<< "$perms"; then
    bad "T2 banned permission in the APK"; echo "$perms"
  else ok "T2 APK permissions clean"; fi
  tree=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")
  exported=$(awk '
    /E: (activity|activity-alias|service|receiver|provider) /{name=""; kind=$2}
    /android:name\(/{ if (name=="" && kind!="") { match($0, /"[^"]+"/); name=substr($0, RSTART+1, RLENGTH-2) } }
    /android:exported\(.*\)=true/{ if (kind!="") { print name; kind="" } }' <<< "$tree" | sort)
  want=$(printf '%s\n' org.gachichio.pixelims.BootReceiver org.gachichio.pixelims.MainActivity org.gachichio.pixelims.StatusTile rikka.shizuku.ShizukuProvider | sort)
  [ "$exported" = "$want" ] && ok "T15 exactly 4 exported components" || { bad "T15 exported set differs:"; echo "$exported"; }
  # The guards that make two of them safe: only the system may hand over Shizuku's binder (else any
  # app could pose as Shizuku) or bind the tile. Each component's own attributes sit two spaces in.
  guards=$(awk '
    function flush() { if (kind != "") print name, perm; kind = "" }
    /^ *E: /{ ind = index($0, "E:")
      if ($2 ~ /^(activity|activity-alias|service|receiver|provider)$/) { flush(); kind = $2; at = ind; name = ""; perm = "-" }
      else if (ind <= at) flush()
      next }
    /^ *A: / { if (kind != "" && index($0, "A:") == at + 2) {
      if ($0 ~ /:name\(/) { match($0, /="[^"]+"/); name = substr($0, RSTART + 2, RLENGTH - 3) }
      if ($0 ~ /:permission\(/) { match($0, /="[^"]+"/); perm = substr($0, RSTART + 2, RLENGTH - 3) } } }
    END { flush() }' <<< "$tree")
  if grep -qx 'rikka.shizuku.ShizukuProvider android.permission.INTERACT_ACROSS_USERS_FULL' <<< "$guards" \
    && grep -qx 'org.gachichio.pixelims.StatusTile android.permission.BIND_QUICK_SETTINGS_TILE' <<< "$guards"; then
    ok "T15 Shizuku's provider and the tile keep their system-only guards"
  else bad "T15 a guard is missing:"; echo "$guards"; fi
  # R8 cannot see the hidden watcher superclass: the broker's result method must survive by name,
  # or every Apply in the release build ends without a result.
  dex=$(unzip -p "$apk" 'classes*.dex' | tr -c '[:print:]' '\n')
  # Here-strings, not pipes: grep -q stops early, and under pipefail the writer's SIGPIPE would fail the check.
  if grep -q 'org/gachichio/pixelims/privileged/BrokerWatcher' <<< "$dex" && grep -qx 'instrumentationFinished' <<< "$dex"; then
    ok "R8 kept BrokerWatcher.instrumentationFinished"
  else bad "R8 removed or renamed the broker's result watcher"; fi
else
  echo "note no APK given: APK checks skipped"
fi

exit $fail
