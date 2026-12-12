#!/usr/bin/env bash
# Installs release-signed builds on your own devices, each APK on the right kind of device.
#
#   scripts/install-release.sh [-n] [-y] [-s <serial>]... [--watch <ip:port>] <apk> [<apk>]
#
# The phone app and the watch app carry the same application id (the Data Layer
# only joins apps that share it), so an APK on the wrong kind of device would
# replace the app there. Every decision here is positive, and anything this
# script can't tell stops it or skips that device:
#   - an APK is the watch build only with the watch's launcher and the watch
#     feature, the phone build only with the phone's launcher and no watch
#     feature; it must be signed with the release key and not debuggable;
#   - a device is a watch only when Android lists the watch feature, a phone
#     only when it isn't a watch, a tablet, a TV, a car or a PC;
#   - an installed app must be the same kind as the APK and signed with the
#     same key, and an update never goes to an older version;
#   - each APK is copied before it's checked, and the copy is what's installed.
# It never uninstalls. Emulators are skipped (a release candidate goes there
# debug-signed: documentation/how-to/release-signed-build.md, step 1), tablets
# too (the tablet runs debug builds).
#
#   -n               show what would be installed, install nothing
#   -y               don't ask before installing
#   -s <serial>      only this device (repeat for several); needed when two
#                    phones or two watches are connected
#   --watch <ip:port>
#                    connect to the watch over Wi-Fi debugging first (on the
#                    watch: Settings > Developer options > Wireless debugging;
#                    the first time, pair it with `adb pair <ip>:<pairing port>`
#                    and the code it shows). PBR_WATCH=<ip:port> does the same.
#   PBR_RELEASE_CERT_SHA256=<64 hex>
#                    pins the release key's whole SHA-256 (else its first 8 hex,
#                    3962f21e, as the how-to's step 3 checks).
#
# Works with macOS's own bash 3.2.

set -euo pipefail

PACKAGE="cloud.wafflecommons.pixelbrainreader"
PHONE_LAUNCHER="cloud.wafflecommons.pixelbrainreader.MainActivity"
WATCH_LAUNCHER="cloud.wafflecommons.pixelbrainreader.wear.MainActivity"
WATCH_FEATURE="android.hardware.type.watch"
RELEASE_CERT_PREFIX="3962f21e" # CN=PixelBrainReader
DEBUG_CERT_PREFIX="df99db49"   # CN=Android Debug
RELEASE_CERT_SHA256="$(printf '%s' "${PBR_RELEASE_CERT_SHA256:-}" | tr 'A-F' 'a-f')"
TAB="$(printf '\t')"

die() { printf 'install-release: %s\n' "$*" >&2; exit 1; }
say() { printf '%s\n' "$*"; }

DRY=0
YES=0
WATCH_ADDR="${PBR_WATCH:-}"
SELECTED=" "
APK_COUNT=0
APK1=""
APK2=""
while [ $# -gt 0 ]; do
  case "$1" in
    -n) DRY=1 ;;
    -y) YES=1 ;;
    -s)
      [ $# -ge 2 ] || die "-s needs a device serial"
      SELECTED="$SELECTED$2 "
      shift
      ;;
    --watch)
      [ $# -ge 2 ] || die "--watch needs <ip:port>"
      WATCH_ADDR="$2"
      shift
      ;;
    -h | --help)
      awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"
      exit 0
      ;;
    -*) die "unknown option: $1 (see --help)" ;;
    *)
      APK_COUNT=$((APK_COUNT + 1))
      case "$APK_COUNT" in
        1) APK1="$1" ;;
        2) APK2="$1" ;;
        *) die "give one or two APKs: the phone's, the watch's, or both" ;;
      esac
      ;;
  esac
  shift
done
[ "$APK_COUNT" -ge 1 ] || die "give one or two APKs: the phone's, the watch's, or both (see --help)"
case "$RELEASE_CERT_SHA256" in
  "" | "$RELEASE_CERT_PREFIX"*) ;;
  *) die "PBR_RELEASE_CERT_SHA256 doesn't start with the release key's $RELEASE_CERT_PREFIX" ;;
esac

# --- the SDK's tools ---------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
ADB="$(command -v adb || true)"
[ -n "$ADB" ] || ADB="$SDK/platform-tools/adb"
[ -x "$ADB" ] || die "adb not found: install the platform tools or set ANDROID_HOME"
BUILD_TOOLS=""
for dir in "$SDK"/build-tools/*/; do
  if [ -x "${dir}apksigner" ] && [ -x "${dir}aapt2" ]; then BUILD_TOOLS="$dir"; fi
done
[ -n "$BUILD_TOOLS" ] || die "no build-tools with apksigner and aapt2 under $SDK/build-tools"
APKSIGNER="${BUILD_TOOLS}apksigner"
AAPT2="${BUILD_TOOLS}aapt2"

# Parsing never stops reading early (no grep -q, no head): with pipefail, a writer
# cut off by SIGPIPE would fail the whole pipeline, and the script with it.
# Every adb call reads from /dev/null, so it can't swallow the answer to the prompt.
count_lines() { # <text> <exact line>: how many lines of the text are exactly that line
  printf '%s\n' "$1" | grep -cxF -- "$2" || true
}

# --- what each APK is ----------------------------------------------------------
TMP="$(mktemp -d "${TMPDIR:-/tmp}/install-release.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT

PHONE_APK=""; PHONE_COPY=""; PHONE_VERSION=""; PHONE_CODE=""; PHONE_MIN_SDK=""; PHONE_SHA=""
WATCH_APK=""; WATCH_COPY=""; WATCH_VERSION=""; WATCH_CODE=""; WATCH_MIN_SDK=""; WATCH_SHA=""

package_field() { # <badging> <field>: a field of aapt2's `package:` line
  printf '%s\n' "$1" | sed -n "s/^package:.* $2='\([^']*\)'.*/\1/p"
}

inspect_apk() { # <apk> <copy number>
  local apk="$1" copy badging certs signers sha kind name code version min_sdk
  [ -f "$apk" ] || die "no such file: $apk"
  copy="$TMP/$2.apk"
  cp "$apk" "$copy" || die "$apk: couldn't copy it"
  badging="$("$AAPT2" dump badging "$copy" 2>/dev/null)" || die "$apk: aapt2 can't read it (not an APK?)"
  name="$(package_field "$badging" name)"
  [ "$name" = "$PACKAGE" ] || die "$apk: its package is '$name', not $PACKAGE"
  code="$(package_field "$badging" versionCode)"
  version="$(package_field "$badging" versionName)"
  case "$code" in "" | *[!0-9]*) die "$apk: couldn't read its versionCode" ;; esac
  min_sdk="$(printf '%s\n' "$badging" | sed -n "s/^minSdkVersion:'\([0-9]*\)'.*/\1/p; s/^sdkVersion:'\([0-9]*\)'.*/\1/p" | sed -n '1p')"
  case "$badging" in
    *application-debuggable*) die "$apk is a debuggable build (the debug variant): only a release build goes on a device" ;;
  esac
  certs="$("$APKSIGNER" verify --print-certs "$copy" 2>&1)" || die "$apk: its signature doesn't verify: $(printf '%s' "$certs" | sed -n '1,3p')"
  # apksigner names a signer "Signer #1" or by its scheme ("V2 Signer", "V3 Signer"),
  # repeating one key under each scheme: the distinct keys are what count.
  sha="$(printf '%s\n' "$certs" | sed -n 's/^.*certificate SHA-256 digest: \([0-9a-f]*\).*$/\1/p' | sort -u)"
  signers="$(printf '%s\n' "$sha" | awk 'NF { n++ } END { print n + 0 }')"
  [ "$signers" != "0" ] || die "$apk: couldn't read a certificate digest from apksigner"
  [ "$signers" = "1" ] || die "$apk: signed by $signers keys, expected exactly one"
  case "$sha" in
    "$RELEASE_CERT_PREFIX"*) ;;
    "$DEBUG_CERT_PREFIX"*) die "$apk is signed with the DEBUG key: the release signing fell back to it. Build it again in Android Studio with the release keystore." ;;
    *) die "$apk is signed with an unknown key (SHA-256 $sha), not the release key ${RELEASE_CERT_PREFIX}…" ;;
  esac
  if [ -n "$RELEASE_CERT_SHA256" ] && [ "$sha" != "$RELEASE_CERT_SHA256" ]; then
    die "$apk: its key's SHA-256 $sha isn't PBR_RELEASE_CERT_SHA256"
  fi
  kind=""
  case "$badging" in
    *"launchable-activity: name='$WATCH_LAUNCHER'"*)
      case "$badging" in *"uses-feature: name='$WATCH_FEATURE'"*) kind="watch" ;; esac
      ;;
    *"launchable-activity: name='$PHONE_LAUNCHER'"*)
      case "$badging" in *"$WATCH_FEATURE"*) ;; *) kind="phone" ;; esac
      ;;
  esac
  [ -n "$kind" ] || die "$apk: can't tell whether it's the phone or the watch build (its launcher and its watch feature don't agree)"
  if [ "$kind" = "watch" ]; then
    [ -z "$WATCH_APK" ] || die "two watch builds given ($WATCH_APK and $apk)"
    WATCH_APK="$apk"; WATCH_COPY="$copy"; WATCH_VERSION="$version"; WATCH_CODE="$code"; WATCH_MIN_SDK="$min_sdk"; WATCH_SHA="$sha"
  else
    [ -z "$PHONE_APK" ] || die "two phone builds given ($PHONE_APK and $apk)"
    PHONE_APK="$apk"; PHONE_COPY="$copy"; PHONE_VERSION="$version"; PHONE_CODE="$code"; PHONE_MIN_SDK="$min_sdk"; PHONE_SHA="$sha"
  fi
  say "  $kind build: $apk ($version, code $code), release key, not debuggable"
}

say "The APKs:"
inspect_apk "$APK1" 1
[ -z "$APK2" ] || inspect_apk "$APK2" 2
if [ -n "$PHONE_APK" ] && [ -n "$WATCH_APK" ] && [ "$PHONE_CODE" != "$WATCH_CODE" ]; then
  say "  Note: the phone build is $PHONE_VERSION and the watch build $WATCH_VERSION; they normally carry the same version."
fi

# --- the devices -------------------------------------------------------------
if [ -n "$WATCH_ADDR" ]; then
  say "Connecting to the watch: $("$ADB" connect "$WATCH_ADDR" </dev/null 2>&1 | tr -d '\r' || true)"
  tries=0
  while [ "$tries" -lt 10 ]; do
    state="$("$ADB" -s "$WATCH_ADDR" get-state </dev/null 2>/dev/null | tr -d '\r' || true)"
    [ "$state" != "device" ] || break
    tries=$((tries + 1))
    sleep 1
  done
fi

prop() { "$ADB" -s "$1" shell getprop "$2" </dev/null 2>/dev/null | tr -d '\r'; }

PLAN_SERIALS=()
PLAN_COPIES=()
PLAN_CODES=()
PLAN_LABELS=()
PLAN_LINES=()
PHONES=0
WATCHES=0
SEEN=" "

device_list="$("$ADB" devices </dev/null 2>&1)" || die "adb devices failed: $device_list"
# Only what follows the list's header: a starting adb server prints its own lines first.
device_lines="$(printf '%s\n' "$device_list" | sed -n '/^List of devices attached/,$p' | sed '1d')"
say "The devices:"
while IFS="$TAB" read -r serial state _; do
  [ -n "$serial" ] || continue
  if [ "$SELECTED" != " " ]; then
    case "$SELECTED" in *" $serial "*) ;; *)
      say "  $serial: not selected (-s)"
      continue
      ;;
    esac
  fi
  case "$state" in
    device) ;;
    unauthorized) say "  $serial: unauthorized: accept the USB debugging prompt on it, then run this again"; continue ;;
    *) say "  $serial: $state, skipped"; continue ;;
  esac
  if [ "${serial#emulator-}" != "$serial" ]; then
    say "  $serial: an emulator, skipped (release candidates go there debug-signed)"
    continue
  fi
  qemu="$(prop "$serial" ro.kernel.qemu)" || { say "  $serial: stopped answering, skipped"; continue; }
  if [ "$qemu" = "1" ]; then
    say "  $serial: an emulator, skipped (release candidates go there debug-signed)"
    continue
  fi
  model="$(prop "$serial" ro.product.model)" || { say "  $serial: stopped answering, skipped"; continue; }
  characteristics="$(prop "$serial" ro.build.characteristics)" || { say "  $serial: stopped answering, skipped"; continue; }
  hardware_serial="$(prop "$serial" ro.serialno)" || { say "  $serial: stopped answering, skipped"; continue; }
  sdk="$(prop "$serial" ro.build.version.sdk)" || { say "  $serial: stopped answering, skipped"; continue; }
  features="$("$ADB" -s "$serial" shell pm list features </dev/null 2>/dev/null | tr -d '\r')" || { say "  $serial: stopped answering, skipped"; continue; }

  kind=""
  if [ "$(count_lines "$features" "feature:$WATCH_FEATURE")" != "0" ]; then
    kind="watch"
  else
    case ",$characteristics," in
      *,tablet,*) say "  $serial ($model): a tablet, skipped (the tablet runs debug builds)"; continue ;;
      *,watch,* | ,,) say "  $serial ($model): can't tell what this device is (characteristics '$characteristics'), skipped"; continue ;;
      *,tv,* | *,automotive,* | *,embedded,*) say "  $serial ($model): not a phone or a watch ($characteristics), skipped"; continue ;;
    esac
    for other in android.hardware.type.automotive android.software.leanback android.hardware.type.pc android.hardware.type.embedded; do
      if [ "$(count_lines "$features" "feature:$other")" != "0" ]; then kind="other:$other"; fi
    done
    case "$kind" in
      other:*) say "  $serial ($model): not a phone or a watch (${kind#other:}), skipped"; continue ;;
    esac
    kind="phone"
  fi
  if [ -n "$WATCH_ADDR" ] && [ "$serial" = "$WATCH_ADDR" ] && [ "$kind" != "watch" ]; then
    die "the device at $WATCH_ADDR ($model) isn't a watch: stopping"
  fi

  # One device connected twice (by its address and by mDNS) is installed once. Its
  # serial number alone isn't enough: emulators all report the same one.
  case "$hardware_serial" in
    "" | unknown | 0123456789*) device_key="$serial" ;;
    *) device_key="$hardware_serial|$model|$characteristics" ;;
  esac
  device_key="$(printf '%s' "$device_key" | tr ' ' '_')"
  case "$SEEN" in
    *" $device_key "*) say "  $serial ($model): the same device again (another connection), skipped"; continue ;;
  esac
  SEEN="$SEEN$device_key "

  if [ "$kind" = "watch" ]; then
    apk="$WATCH_APK"; copy="$WATCH_COPY"; code="$WATCH_CODE"; version="$WATCH_VERSION"; min_sdk="$WATCH_MIN_SDK"; sha="$WATCH_SHA"; launcher="/.wear.MainActivity"; other_launcher="/.MainActivity"
  else
    apk="$PHONE_APK"; copy="$PHONE_COPY"; code="$PHONE_CODE"; version="$PHONE_VERSION"; min_sdk="$PHONE_MIN_SDK"; sha="$PHONE_SHA"; launcher="/.MainActivity"; other_launcher="/.wear.MainActivity"
  fi
  if [ -z "$apk" ]; then
    say "  $serial ($model): a $kind, no $kind build given"
    continue
  fi
  if [ -n "$min_sdk" ] && [ -n "$sdk" ] && [ "$sdk" -lt "$min_sdk" ] 2>/dev/null; then
    say "  $serial ($model): a $kind on Android API $sdk, older than the build's $min_sdk: skipped"
    continue
  fi

  packages="$("$ADB" -s "$serial" shell pm list packages "$PACKAGE" </dev/null 2>/dev/null | tr -d '\r')" || { say "  $serial: stopped answering, skipped"; continue; }
  if [ "$(count_lines "$packages" "package:$PACKAGE")" != "0" ]; then
    dump="$("$ADB" -s "$serial" shell dumpsys package "$PACKAGE" </dev/null 2>/dev/null | tr -d '\r')" || { say "  $serial: stopped answering, skipped"; continue; }
    case "$dump" in
      *"$PACKAGE$other_launcher "*)
        say "  $serial ($model): Android says it's a $kind, but the app installed there is the other build: skipped, check it by hand"
        continue
        ;;
      *"$PACKAGE$launcher "*) ;;
      *)
        say "  $serial ($model): can't tell which build is installed there: skipped"
        continue
        ;;
    esac
    now_sha="$(printf '%s\n' "$dump" | sed -n 's/^[^[]*signatures:\[\([0-9A-Fa-f][0-9A-Fa-f]*\)\].*/\1/p' | tr 'A-F' 'a-f' | sort -u)"
    if [ -n "$now_sha" ] && [ "$now_sha" != "$sha" ]; then
      say "  $serial ($model): the app there is signed with another key (${now_sha%"${now_sha#????????}"}…): Android would refuse it,"
      say "    and installing over it would need an uninstall, which deletes its data: skipped (the how-to's step 5)"
      continue
    fi
    now_version="$(printf '%s\n' "$dump" | sed -n 's/^ *versionName=\([^ ]*\).*/\1/p' | sed -n '1p')"
    now_code="$(printf '%s\n' "$dump" | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' | sed -n '1p')"
    if [ -n "$now_code" ] && [ "$now_code" -gt "$code" ] 2>/dev/null; then
      say "  $serial ($model): a $kind with $now_version (code $now_code), newer than $version: skipped, never a downgrade"
      continue
    fi
    line="$serial ($model, a $kind): $now_version -> $version, from $apk"
  else
    line="$serial ($model, a $kind): not installed yet -> $version (a first install), from $apk"
  fi
  if [ "$kind" = "watch" ]; then WATCHES=$((WATCHES + 1)); else PHONES=$((PHONES + 1)); fi
  PLAN_SERIALS+=("$serial"); PLAN_COPIES+=("$copy"); PLAN_CODES+=("$code"); PLAN_LABELS+=("$serial ($model)"); PLAN_LINES+=("$line")
  say "  $serial ($model): a $kind"
done <<EOF
$device_lines
EOF

if [ -n "$WATCH_APK" ] && [ "$WATCHES" = "0" ]; then
  say "No watch to install on. On the watch: Settings > Developer options > Wireless debugging. The first time,"
  say "pair it: adb pair <ip>:<pairing port> (and the code it shows); then run this again with --watch <ip>:<port>."
fi
if [ -n "$PHONE_APK" ] && [ "$PHONES" = "0" ]; then
  say "No phone to install on: plug it in with USB debugging on, or connect it over Wi-Fi debugging."
fi
[ "$PHONES" -le 1 ] || die "$PHONES phones would get the phone build: name the one with -s <serial>"
[ "$WATCHES" -le 1 ] || die "$WATCHES watches would get the watch build: name the one with -s <serial>"
[ "${#PLAN_SERIALS[@]}" -gt 0 ] || die "nothing to install"

say "The plan:"
i=0
while [ "$i" -lt "${#PLAN_SERIALS[@]}" ]; do
  say "  ${PLAN_LINES[$i]}"
  i=$((i + 1))
done
if [ "$DRY" = "1" ]; then
  say "Dry run (-n): nothing installed."
  exit 0
fi
if [ "$YES" != "1" ]; then
  printf 'Install? [y/N] '
  read -r answer || answer=""
  case "$answer" in y | Y | yes | YES) ;; *) die "nothing installed" ;; esac
fi

# --- install -------------------------------------------------------------------
i=0
while [ "$i" -lt "${#PLAN_SERIALS[@]}" ]; do
  serial="${PLAN_SERIALS[$i]}"
  say "Installing on ${PLAN_LABELS[$i]}…"
  if output="$("$ADB" -s "$serial" install -r "${PLAN_COPIES[$i]}" </dev/null 2>&1)"; then
    dump="$("$ADB" -s "$serial" shell dumpsys package "$PACKAGE" </dev/null 2>/dev/null | tr -d '\r' || true)"
    now_code="$(printf '%s\n' "$dump" | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' | sed -n '1p')"
    now_version="$(printf '%s\n' "$dump" | sed -n 's/^ *versionName=\([^ ]*\).*/\1/p' | sed -n '1p')"
    if [ "$now_code" = "${PLAN_CODES[$i]}" ]; then
      say "  done: now $now_version (code $now_code)"
    else
      say "  adb said it installed, but the device reports code '${now_code:-none}', not ${PLAN_CODES[$i]}: check it by hand"
      exit 1
    fi
  else
    say "  NOT installed: $(printf '%s\n' "$output" | sed -n '$p')"
    case "$output" in
      *INSTALL_FAILED_UPDATE_INCOMPATIBLE*)
        say "  The app there is signed with another key. Installing over it would need an uninstall,"
        say "  which deletes its data: stop and read documentation/how-to/release-signed-build.md, step 5."
        ;;
    esac
    say "Stopped: nothing more installed."
    exit 1
  fi
  i=$((i + 1))
done
