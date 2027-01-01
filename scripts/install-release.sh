#!/usr/bin/env bash
# Installs release-signed builds on your own devices, each APK on the right kind of device.
#
#   scripts/install-release.sh [-n] [-y] [-s <serial>]... [--watch <ip:port>] <apk> [<apk>] [<apk>]
#
# The phone app and the watch app carry the same application id (the Data Layer
# only joins apps that share it), so an APK on the wrong kind of device would
# replace the app there. Every decision here is positive, and anything this
# script can't tell stops it or skips that device:
#   - an APK is the watch build only with the watch's launcher and the watch
#     feature, the phone build only with the phone's launcher and no watch
#     feature, the watch face only with its own package, no launcher, no code,
#     the watch feature and the face format's property; each must be signed
#     with the release key and not debuggable;
#   - a device is a watch only when Android lists the watch feature, a phone
#     only when it isn't a watch, a tablet, a TV, a car or a PC;
#   - an installed app must be the same kind as the APK and signed with the
#     same key, and an update never goes to an older version; a watch gets the
#     watch build first, then the face;
#   - each APK is copied before it's checked, and the copy is what's installed;
#   - the phone and watch builds go with their profile, the .dm the build writes
#     beside the APK, so Android compiles the app at install instead of the
#     first night: only the one the build's output-metadata.json lists for
#     that very APK and the device's Android version, a profile and nothing
#     else, copied with the APK; anything in doubt and the APK goes alone.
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
# Works with macOS's own bash 3.2, and on Linux, where jq reads the build's metadata and the
# unzip package its profile.

set -euo pipefail

PACKAGE="cloud.wafflecommons.pixelbrainreader"
PHONE_LAUNCHER="cloud.wafflecommons.pixelbrainreader.MainActivity"
WATCH_LAUNCHER="cloud.wafflecommons.pixelbrainreader.wear.MainActivity"
WATCH_FEATURE="android.hardware.type.watch"
FACE_PACKAGE="cloud.wafflecommons.pixelbrainreader.watchface" # the watch face: a package of its own
FACE_FORMAT_PROPERTY="com.google.wear.watchface.format.version"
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
APK3=""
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
        3) APK3="$1" ;;
        *) die "give one to three APKs: the phone's, the watch's, the watch face's" ;;
      esac
      ;;
  esac
  shift
done
[ "$APK_COUNT" -ge 1 ] || die "give one to three APKs: the phone's, the watch's, the watch face's (see --help)"
case "$RELEASE_CERT_SHA256" in
  "" | "$RELEASE_CERT_PREFIX"*) ;;
  *) die "PBR_RELEASE_CERT_SHA256 doesn't start with the release key's $RELEASE_CERT_PREFIX" ;;
esac

# --- the SDK's tools ---------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  for dir in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    [ ! -d "$dir" ] || SDK="$dir"
  done
fi
ADB="$(command -v adb || true)"
[ -n "$ADB" ] || ADB="$SDK/platform-tools/adb"
[ -x "$ADB" ] || die "adb not found: install the platform tools or set ANDROID_HOME"
BUILD_TOOLS=""
for dir in "$SDK"/build-tools/*/; do
  if [ -x "${dir}apksigner" ] && [ -x "${dir}aapt2" ]; then BUILD_TOOLS="$dir"; fi
done
[ -n "$BUILD_TOOLS" ] || die "no build-tools with apksigner and aapt2 under ${SDK:-the SDK}/build-tools"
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

PHONE_APK=""; PHONE_COPY=""; PHONE_VERSION=""; PHONE_CODE=""; PHONE_MIN_SDK=""; PHONE_SHA=""; PHONE_DMS=""; PHONE_DM_NOTE=""
WATCH_APK=""; WATCH_COPY=""; WATCH_VERSION=""; WATCH_CODE=""; WATCH_MIN_SDK=""; WATCH_SHA=""; WATCH_DMS=""; WATCH_DM_NOTE=""
FACE_APK=""; FACE_COPY=""; FACE_VERSION=""; FACE_CODE=""; FACE_MIN_SDK=""; FACE_SHA=""

package_field() { # <badging> <field>: a field of aapt2's `package:` line
  printf '%s\n' "$1" | sed -n "s/^package:.* $2='\([^']*\)'.*/\1/p"
}

# A build's profile (15.0's CS): the build writes it beside the APK as one .dm per range of
# Android versions, listed in output-metadata.json. Sets DMS to one "<min API> <max API> <copy>" line
# per profile kept, or DM_NOTE to why there's none: the APK then goes alone, as before.
DMS=""
DM_NOTE=""
MAX_DM_BYTES=16777216
metadata_field() { # <output-metadata.json> <key path>: the value (a list's length), or nothing
  if command -v plutil >/dev/null 2>&1; then
    plutil -extract "$2" raw -o - "$1" 2>/dev/null || true
  else
    jq -r --arg path "$2" 'getpath($path / "." | map(tonumber? // .)) | if type == "array" then length else . // empty end' "$1" 2>/dev/null || true
  fi
}
inspect_profiles() { # <apk> <copy number> <versionCode>
  local apk="$1" number="$2" code="$3" dir real_dir base meta count i min max n path file file_dir copy bytes entries magic
  DMS=""
  DM_NOTE=""
  dir="$(dirname "$apk")"
  base="$(basename "$apk")"
  meta="$dir/output-metadata.json"
  if [ ! -f "$meta" ] || [ -L "$meta" ]; then DM_NOTE="no output-metadata.json beside it"; return 0; fi
  command -v plutil >/dev/null 2>&1 || command -v jq >/dev/null 2>&1 || { DM_NOTE="no plutil or jq to read its output-metadata.json"; return 0; }
  { command -v zipinfo && command -v unzip; } >/dev/null 2>&1 || { DM_NOTE="no zipinfo or unzip (the unzip package) to check it"; return 0; }
  if [ "$(metadata_field "$meta" applicationId)" != "$PACKAGE" ] || [ "$(metadata_field "$meta" variantName)" != "release" ] ||
    [ "$(metadata_field "$meta" elementType)" != "File" ] || [ "$(metadata_field "$meta" elements)" != "1" ] ||
    [ "$(metadata_field "$meta" elements.0.outputFile)" != "$base" ] ||
    [ "$(metadata_field "$meta" elements.0.versionCode)" != "$code" ]; then
    DM_NOTE="the output-metadata.json beside it describes another build"
    return 0
  fi
  real_dir="$(cd "$dir" && pwd -P)" || { DM_NOTE="can't read its folder"; return 0; }
  count="$(metadata_field "$meta" baselineProfiles)"
  case "$count" in "" | *[!0-9]*) count=0 ;; esac
  i=0
  while [ "$i" -lt "$count" ]; do
    min="$(metadata_field "$meta" "baselineProfiles.$i.minApi")"
    max="$(metadata_field "$meta" "baselineProfiles.$i.maxApi")"
    n="$(metadata_field "$meta" "baselineProfiles.$i.baselineProfiles")"
    path="$(metadata_field "$meta" "baselineProfiles.$i.baselineProfiles.0")"
    i=$((i + 1))
    case "$min$max" in "" | *[!0-9]*) continue ;; esac
    [ "$n" = "1" ] || continue
    # A path inside the APK's folder, named like a profile: never absolute, never climbing.
    case "$path" in "" | /* | *..* | *[!A-Za-z0-9._/-]*) continue ;; esac
    case "$path" in *.dm) ;; *) continue ;; esac
    file="$dir/$path"
    [ -f "$file" ] && [ ! -L "$file" ] || continue
    file_dir="$(cd "$(dirname "$file")" && pwd -P)" || continue
    case "$file_dir/" in "$real_dir"/*) ;; *) continue ;; esac
    copy="$TMP/$number-$i.dm"
    cp "$file" "$copy" || continue
    bytes="$(wc -c <"$copy" | tr -d ' ')"
    case "$bytes" in "" | *[!0-9]*) continue ;; esac
    [ "$bytes" -le "$MAX_DM_BYTES" ] || continue
    # A profile and nothing else: primary.prof (ART's profile, "pro\0") and its metadata.
    entries="$(zipinfo -1 "$copy" 2>/dev/null | sort | tr '\n' ' ')" || continue
    case "$entries" in "primary.prof " | "primary.prof primary.profm ") ;; *) continue ;; esac
    unzip -p "$copy" primary.prof >"$TMP/$number-$i.prof" 2>/dev/null || continue
    magic="$(od -An -tx1 -N4 "$TMP/$number-$i.prof" | tr -d ' \n')"
    [ "$magic" = "70726f00" ] || continue
    DMS="$DMS$min $max $copy
"
  done
  [ -n "$DMS" ] || DM_NOTE="no usable profile listed in its output-metadata.json"
}

inspect_apk() { # <apk> <copy number>
  local apk="$1" copy badging certs signers sha kind name code version min_sdk manifest label
  [ -f "$apk" ] || die "no such file: $apk"
  copy="$TMP/$2.apk"
  cp "$apk" "$copy" || die "$apk: couldn't copy it"
  badging="$("$AAPT2" dump badging "$copy" 2>/dev/null)" || die "$apk: aapt2 can't read it (not an APK?)"
  name="$(package_field "$badging" name)"
  case "$name" in
    "$PACKAGE" | "$FACE_PACKAGE") ;;
    *) die "$apk: its package is '$name', not $PACKAGE or $FACE_PACKAGE" ;;
  esac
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
    "$DEBUG_CERT_PREFIX"*) die "$apk is signed with the DEBUG key: the release signing fell back to it. Sign it with the release key (scripts/sign-release.sh)." ;;
    *) die "$apk is signed with an unknown key (SHA-256 $sha), not the release key ${RELEASE_CERT_PREFIX}…" ;;
  esac
  if [ -n "$RELEASE_CERT_SHA256" ] && [ "$sha" != "$RELEASE_CERT_SHA256" ]; then
    die "$apk: its key's SHA-256 $sha isn't PBR_RELEASE_CERT_SHA256"
  fi
  kind=""
  if [ "$name" = "$FACE_PACKAGE" ]; then
    # The face: no launcher, no code, the watch feature and the face format's property.
    manifest="$("$AAPT2" dump xmltree --file AndroidManifest.xml "$copy" 2>/dev/null)" || die "$apk: aapt2 can't read its manifest"
    case "$badging" in
      *launchable-activity*) ;;
      *"uses-feature: name='$WATCH_FEATURE'"*)
        case "$manifest" in
          *"\"$FACE_FORMAT_PROPERTY\""*)
            if [ "$(printf '%s\n' "$manifest" | awk '/android:hasCode\(/ && /(=false|\)0x0)[[:space:]]*$/ { n++ } END { print n + 0 }')" = "1" ]; then
              kind="face"
            fi
            ;;
        esac
        ;;
    esac
    [ -n "$kind" ] || die "$apk: carries the face's package but isn't a watch face (no launcher, no code, the watch feature and the face format's property expected)"
  else
    case "$badging" in
      *"launchable-activity: name='$WATCH_LAUNCHER'"*)
        case "$badging" in *"uses-feature: name='$WATCH_FEATURE'"*) kind="watch" ;; esac
        ;;
      *"launchable-activity: name='$PHONE_LAUNCHER'"*)
        case "$badging" in *"$WATCH_FEATURE"*) ;; *) kind="phone" ;; esac
        ;;
    esac
    [ -n "$kind" ] || die "$apk: can't tell whether it's the phone or the watch build (its launcher and its watch feature don't agree)"
  fi
  if [ "$kind" = "face" ]; then
    [ -z "$FACE_APK" ] || die "two watch faces given ($FACE_APK and $apk)"
    FACE_APK="$apk"; FACE_COPY="$copy"; FACE_VERSION="$version"; FACE_CODE="$code"; FACE_MIN_SDK="$min_sdk"; FACE_SHA="$sha"
  elif [ "$kind" = "watch" ]; then
    [ -z "$WATCH_APK" ] || die "two watch builds given ($WATCH_APK and $apk)"
    inspect_profiles "$apk" "$2" "$code"
    WATCH_APK="$apk"; WATCH_COPY="$copy"; WATCH_VERSION="$version"; WATCH_CODE="$code"; WATCH_MIN_SDK="$min_sdk"; WATCH_SHA="$sha"; WATCH_DMS="$DMS"; WATCH_DM_NOTE="$DM_NOTE"
  else
    [ -z "$PHONE_APK" ] || die "two phone builds given ($PHONE_APK and $apk)"
    inspect_profiles "$apk" "$2" "$code"
    PHONE_APK="$apk"; PHONE_COPY="$copy"; PHONE_VERSION="$version"; PHONE_CODE="$code"; PHONE_MIN_SDK="$min_sdk"; PHONE_SHA="$sha"; PHONE_DMS="$DMS"; PHONE_DM_NOTE="$DM_NOTE"
  fi
  if [ "$kind" = "face" ]; then
    say "  watch face: $apk ($version, code $code), release key, not debuggable"
  elif [ -n "$DMS" ]; then
    say "  $kind build: $apk ($version, code $code), release key, not debuggable, with its profile"
  else
    say "  $kind build: $apk ($version, code $code), release key, not debuggable; no profile: $DM_NOTE"
  fi
}

say "The APKs:"
inspect_apk "$APK1" 1
[ -z "$APK2" ] || inspect_apk "$APK2" 2
[ -z "$APK3" ] || inspect_apk "$APK3" 3
if [ -n "$PHONE_APK" ] && [ -n "$WATCH_APK" ] && [ "$PHONE_CODE" != "$WATCH_CODE" ]; then
  say "  Note: the phone build is $PHONE_VERSION and the watch build $WATCH_VERSION; they normally carry the same version."
fi
if [ -n "$FACE_APK" ] && [ -n "$WATCH_APK" ] && [ "$FACE_CODE" != "$WATCH_CODE" ]; then
  say "  Note: the watch build is $WATCH_VERSION and the watch face $FACE_VERSION; they normally carry the same version."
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

# Plans one build on one device: 0 when planned, 1 when this build isn't for it (not given, or
# a newer one there), 2 when the device itself is in doubt: its other builds are skipped too.
# A watch takes the watch build, then the face.
plan_build() { # <serial> <model> <device's API level> <device kind> <build: phone | watch | face>
  local serial="$1" model="$2" sdk="$3" kind="$4" build="$5"
  local apk copy code version min_sdk sha package launcher other_launcher what dms dm dm_min dm_max dm_copy
  local packages dump now_sha now_version now_code line
  case "$build" in
    phone) apk="$PHONE_APK"; copy="$PHONE_COPY"; code="$PHONE_CODE"; version="$PHONE_VERSION"; min_sdk="$PHONE_MIN_SDK"; sha="$PHONE_SHA"
      package="$PACKAGE"; launcher="/.MainActivity"; other_launcher="/.wear.MainActivity"; what="the phone build"; dms="$PHONE_DMS" ;;
    watch) apk="$WATCH_APK"; copy="$WATCH_COPY"; code="$WATCH_CODE"; version="$WATCH_VERSION"; min_sdk="$WATCH_MIN_SDK"; sha="$WATCH_SHA"
      package="$PACKAGE"; launcher="/.wear.MainActivity"; other_launcher="/.MainActivity"; what="the watch build"; dms="$WATCH_DMS" ;;
    face) apk="$FACE_APK"; copy="$FACE_COPY"; code="$FACE_CODE"; version="$FACE_VERSION"; min_sdk="$FACE_MIN_SDK"; sha="$FACE_SHA"
      package="$FACE_PACKAGE"; launcher=""; other_launcher=""; what="the watch face"; dms="" ;;
    *) die "plan_build: unknown build $build" ;;
  esac
  if [ -z "$apk" ]; then
    say "  $serial ($model): a $kind, $what not given"
    return 1
  fi
  if [ -n "$min_sdk" ] && [ -n "$sdk" ] && [ "$sdk" -lt "$min_sdk" ] 2>/dev/null; then
    say "  $serial ($model): a $kind on Android API $sdk, older than $what's $min_sdk: skipped"
    return 2
  fi
  packages="$("$ADB" -s "$serial" shell pm list packages "$package" </dev/null 2>/dev/null | tr -d '\r')" || { say "  $serial: stopped answering, skipped"; return 2; }
  if [ "$(count_lines "$packages" "package:$package")" != "0" ]; then
    dump="$("$ADB" -s "$serial" shell dumpsys package "$package" </dev/null 2>/dev/null | tr -d '\r')" || { say "  $serial: stopped answering, skipped"; return 2; }
    if [ -n "$launcher" ]; then
      case "$dump" in
        *"$package$other_launcher "*)
          say "  $serial ($model): Android says it's a $kind, but the app installed there is the other build: skipped, check it by hand"
          return 2
          ;;
        *"$package$launcher "*) ;;
        *)
          say "  $serial ($model): can't tell which build is installed there: skipped"
          return 2
          ;;
      esac
    fi
    now_sha="$(printf '%s\n' "$dump" | sed -n 's/^[^[]*signatures:\[\([0-9A-Fa-f][0-9A-Fa-f]*\)\].*/\1/p' | tr 'A-F' 'a-f' | sort -u)"
    if [ -n "$now_sha" ] && [ "$now_sha" != "$sha" ]; then
      say "  $serial ($model): $what there is signed with another key (${now_sha%"${now_sha#????????}"}…): Android would refuse it,"
      say "    and installing over it would need an uninstall, which deletes its data: skipped (the how-to's step 5)"
      return 2
    fi
    now_version="$(printf '%s\n' "$dump" | sed -n 's/^ *versionName=\([^ ]*\).*/\1/p' | sed -n '1p')"
    now_code="$(printf '%s\n' "$dump" | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' | sed -n '1p')"
    if [ -n "$now_code" ] && [ "$now_code" -gt "$code" ] 2>/dev/null; then
      say "  $serial ($model): $what there is $now_version (code $now_code), newer than $version: skipped, never a downgrade"
      return 1
    fi
    line="$serial ($model, a $kind): $what $now_version -> $version, from $apk"
  else
    line="$serial ($model, a $kind): $what not installed yet -> $version (a first install), from $apk"
  fi
  # The profile for this device's Android version, when the build has one.
  dm=""
  while read -r dm_min dm_max dm_copy; do
    [ -n "$dm_copy" ] || continue
    if [ -n "$sdk" ] && [ "$sdk" -ge "$dm_min" ] 2>/dev/null && [ "$sdk" -le "$dm_max" ] 2>/dev/null; then dm="$dm_copy"; break; fi
  done <<DMS_EOF
$dms
DMS_EOF
  if [ -n "$dm" ]; then
    line="$line, with its profile"
  elif [ "$build" != "face" ]; then
    line="$line, without a profile"
  fi
  PLAN_SERIALS+=("$serial"); PLAN_COPIES+=("$copy"); PLAN_DMS+=("$dm"); PLAN_CODES+=("$code"); PLAN_LABELS+=("$serial ($model): $what"); PLAN_LINES+=("$line"); PLAN_PACKAGES+=("$package")
  say "  $serial ($model): a $kind, $what planned"
  return 0
}

PLAN_SERIALS=()
PLAN_COPIES=()
PLAN_DMS=()
PLAN_CODES=()
PLAN_LABELS=()
PLAN_LINES=()
PLAN_PACKAGES=()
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

  planned=0
  if [ "$kind" = "watch" ]; then builds="watch face"; else builds="phone"; fi
  for build in $builds; do
    if plan_build "$serial" "$model" "$sdk" "$kind" "$build"; then
      planned=1
    elif [ "$?" = "2" ]; then
      say "  $serial ($model): in doubt, nothing more planned on it"
      break
    fi
  done
  if [ "$planned" = "1" ]; then
    if [ "$kind" = "watch" ]; then WATCHES=$((WATCHES + 1)); else PHONES=$((PHONES + 1)); fi
  fi
done <<EOF
$device_lines
EOF

if { [ -n "$WATCH_APK" ] || [ -n "$FACE_APK" ]; } && [ "$WATCHES" = "0" ]; then
  say "No watch to install on. On the watch: Settings > Developer options > Wireless debugging. The first time,"
  say "pair it: adb pair <ip>:<pairing port> (and the code it shows); then run this again with --watch <ip>:<port>."
fi
if [ -n "$PHONE_APK" ] && [ "$PHONES" = "0" ]; then
  say "No phone to install on: plug it in with USB debugging on, or connect it over Wi-Fi debugging."
fi
[ "$PHONES" -le 1 ] || die "$PHONES phones would get the phone build: name the one with -s <serial>"
[ "$WATCHES" -le 1 ] || die "$WATCHES watches would get the watch builds: name the one with -s <serial>"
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
# An APK and its profile go as one install, named alike (Android pairs a .dm with the APK of its
# name). A profile Android refuses leaves nothing installed: the APK then goes alone, as before.
install_build() { # <index>: adb's answer in INSTALL_OUTPUT, its status returned
  local i="$1" pair status
  if [ -n "${PLAN_DMS[$i]}" ]; then
    pair="$TMP/pair$i"
    mkdir "$pair" && cp "${PLAN_COPIES[$i]}" "$pair/build.apk" && cp "${PLAN_DMS[$i]}" "$pair/build.dm" || {
      INSTALL_OUTPUT="couldn't stage the APK with its profile"
      return 1
    }
    status=0
    INSTALL_OUTPUT="$("$ADB" -s "${PLAN_SERIALS[$i]}" install-multiple -r "$pair/build.apk" "$pair/build.dm" </dev/null 2>&1)" || status=$?
    case "$status:$INSTALL_OUTPUT" in
      0:*) return 0 ;;
      *DEX_METADATA*) say "  Android refused its profile ($(printf '%s\n' "$INSTALL_OUTPUT" | sed -n '$p')): the APK alone" ;;
      *) return "$status" ;;
    esac
  fi
  status=0
  INSTALL_OUTPUT="$("$ADB" -s "${PLAN_SERIALS[$i]}" install -r "${PLAN_COPIES[$i]}" </dev/null 2>&1)" || status=$?
  return "$status"
}

# What Android compiled at install: "speed-profile (install-dm)" once it used the profile.
compiled_state() { # <serial> <package>
  "$ADB" -s "$1" shell pm art dump "$2" </dev/null 2>/dev/null | tr -d '\r' |
    sed -n 's/^.*\[status=\([a-z-]*\)\] \[reason=\([a-z-]*\)\].*$/\1 (\2)/p' | sort -u | tr '\n' ' ' | sed 's/ $//' || true
}

i=0
while [ "$i" -lt "${#PLAN_SERIALS[@]}" ]; do
  serial="${PLAN_SERIALS[$i]}"
  say "Installing on ${PLAN_LABELS[$i]}…"
  INSTALL_OUTPUT=""
  if install_build "$i"; then
    output="$INSTALL_OUTPUT"
    dump="$("$ADB" -s "$serial" shell dumpsys package "${PLAN_PACKAGES[$i]}" </dev/null 2>/dev/null | tr -d '\r' || true)"
    now_code="$(printf '%s\n' "$dump" | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' | sed -n '1p')"
    now_version="$(printf '%s\n' "$dump" | sed -n 's/^ *versionName=\([^ ]*\).*/\1/p' | sed -n '1p')"
    if [ "$now_code" = "${PLAN_CODES[$i]}" ]; then
      say "  done: now $now_version (code $now_code)"
      if [ -n "${PLAN_DMS[$i]}" ]; then
        compiled="$(compiled_state "$serial" "${PLAN_PACKAGES[$i]}")"
        [ -z "$compiled" ] || say "  compiled at install: $compiled"
      fi
    else
      say "  adb said it installed, but the device reports code '${now_code:-none}', not ${PLAN_CODES[$i]}: check it by hand"
      exit 1
    fi
  else
    output="$INSTALL_OUTPUT"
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
