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

# T25: only :privileged references rikka.shizuku or HiddenApiBypass.
if grep -rlE 'rikka\.shizuku|HiddenApiBypass' "$src_app" core/src | grep -q .; then
  bad "T25 rikka.shizuku or HiddenApiBypass referenced outside :privileged"
else ok "T25 Shizuku and HiddenApiBypass confined to :privileged"; fi

# T25: no legacy delegate fallback anywhere.
if grep -rn 'startDelegateShellPermissionIdentity' app privileged core hidden-api-stubs --include=*.kt --include=*.java --include=*.aidl | grep -q .; then
  bad "T25 startDelegateShellPermissionIdentity present"
else ok "T25 no startDelegateShellPermissionIdentity"; fi

# T25: the broker adopts exactly the 2 named permissions.
adopt=$(grep -h 'adoptShellPermissionIdentity(' -r "$src_priv" | head -1)
if [[ "$adopt" == *MODIFY_PHONE_STATE*READ_PRIVILEGED_PHONE_STATE* ]] && [ "$(echo "$adopt" | grep -o ',' | wc -l)" -eq 1 ]; then
  ok "T25 broker adopts exactly 2 permissions"
else bad "T25 broker adoption is not exactly MODIFY_PHONE_STATE + READ_PRIVILEGED_PHONE_STATE"; fi

# T25: the UserService AIDL has destroy() plus exactly 3 methods.
n=$(grep -cE '^\s*[a-zA-Z].*\(.*\)\s*=\s*[0-9]+;' "$src_priv"/aidl/org/gachichio/pixelims/privileged/IPrivilegedService.aidl)
[ "$n" -eq 4 ] && ok "T25 UserService has destroy + 3 methods" || bad "T25 UserService has $n methods (want 4 incl. destroy)"
grep -q 'daemon(false)' -r "$src_priv" && ok "T25 UserService daemon(false)" || bad "T25 daemon(false) missing"

# T38: identifier APIs are banned everywhere.
if grep -rnE '\b(getImei|getMeid|getSubscriberId|getIccId|getSimSerialNumber|getLine1Number|getDeviceId)\b' app/src privileged/src core/src | grep -q .; then
  bad "T38 identifier API used"
else ok "T38 no identifier APIs"; fi

# T31: exactly 4 hidden-API exemption prefixes.
ex=$(grep -oE '"L[a-z/A-Z]+' "$src_priv"/java/org/gachichio/pixelims/privileged/Privileged.kt | sort -u | tr '\n' ' ')
[ "$ex" = '"Landroid/app/ "Landroid/os/ServiceManager "Landroid/telephony/ "Lcom/android/internal/telephony/ ' ] \
  && ok "T31 exemptions: $ex" || bad "T31 exemption list changed: $ex"

# M9: exactly 8 direct runtime library coordinates (the Compose BOM is a platform, junit is test-only).
libs=$(sed -n '/^\[libraries\]/,/^\[/p' gradle/libs.versions.toml | grep -E '^[a-z]' | grep -vE '^(androidx-compose-bom|junit) ' | wc -l)
[ "$libs" -eq 8 ] && ok "M9 8 runtime coordinates" || bad "M9 catalogue has $libs runtime coordinates (want 8)"

# Manifest source: no INTERNET, SEND_SMS, QUERY_ALL_PACKAGES, cleartext.
if grep -rhE 'permission\.(INTERNET|SEND_SMS|QUERY_ALL_PACKAGES|ACCESS_NETWORK_STATE)"' "$src_app"/AndroidManifest.xml "$src_priv"/AndroidManifest.xml | grep -q .; then
  bad "T2 banned permission in a manifest"
else ok "T2 no banned permission in source manifests"; fi
grep -q 'allowBackup="false"' "$src_app"/AndroidManifest.xml && ok "backup off" || bad "allowBackup is not false"

# T3: no sockets or URL connections in our code.
if grep -rnE 'java\.net\.(Socket|ServerSocket|URL|HttpURLConnection)|DatagramSocket|LocalServerSocket' app/src privileged/src core/src | grep -q .; then
  bad "T3 network or socket API in source"
else ok "T3 no socket or URL APIs in source"; fi

# Shizuku certificate pin: allowed empty in a build, but the sign script refuses while it is.
pin=$(grep -oE 'SHIZUKU_CERT_SHA256 = "[^"]*"' "$src_priv"/java/org/gachichio/pixelims/privileged/Privileged.kt)
[ "$pin" = 'SHIZUKU_CERT_SHA256 = ""' ] && echo "note Shizuku certificate not pinned yet (T0); release signing will refuse" || ok "Shizuku certificate pinned"

# APK checks: the merged manifest is what ships.
if [ $# -ge 1 ]; then
  apk=$1
  aapt2=${AAPT2:-$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/ | sort -V | tail -1)aapt2}
  perms=$("$aapt2" dump permissions "$apk")
  if echo "$perms" | grep -qE "INTERNET|SEND_SMS|QUERY_ALL_PACKAGES|ACCESS_NETWORK_STATE|READ_SMS|RECEIVE_SMS"; then
    bad "T2 banned permission in the APK"; echo "$perms"
  else ok "T2 APK permissions clean"; fi
  exported=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk" | awk '
    /E: (activity|activity-alias|service|receiver|provider) /{name=""; kind=$2}
    /android:name\(/{ if (name=="" && kind!="") { match($0, /"[^"]+"/); name=substr($0, RSTART+1, RLENGTH-2) } }
    /android:exported\(.*\)=true/{ if (kind!="") { print name; kind="" } }' | sort)
  want=$(printf '%s\n' org.gachichio.pixelims.BootReceiver org.gachichio.pixelims.MainActivity org.gachichio.pixelims.StatusTile rikka.shizuku.ShizukuProvider | sort)
  [ "$exported" = "$want" ] && ok "T15 exactly 4 exported components" || { bad "T15 exported set differs:"; echo "$exported"; }
fi

exit $fail
