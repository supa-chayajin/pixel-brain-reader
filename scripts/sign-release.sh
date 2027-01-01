#!/usr/bin/env bash
# Signs the release builds with the release key: the step between Gradle's build and
# scripts/install-release.sh, with no Android Studio.
#
#   ./gradlew :app:assembleRelease :wear:assembleRelease :watchface:assembleRelease
#   scripts/sign-release.sh [-k <keystore>] [-a <alias>] [-o <folder>] [app] [wear] [watchface]
#
# Run it yourself, in a terminal of your own: apksigner asks for the password, once for each
# APK. This script never sees it, and nothing keeps it.
#
# Each signed APK goes to <module>/release/, which git ignores, with what the install script
# reads beside it: the build's output-metadata.json and its start-up profile, all three taken
# from the build before the password is asked. What was there is replaced only once the new APK
# carries the release key. It says so when a source changed after the build.
#
#   app wear watchface   only these; all three when none is named
#   -k <keystore>        the release keystore (PBR_KEYSTORE=<keystore> does the same);
#                        without it, waffle-commons/keystore.jks two folders above this
#                        repository
#   -a <alias>           the key's name, when the keystore holds several
#   -o <folder>          put them in <folder>/<module>/ instead, for a rehearsal: the signed
#                        builds in <module>/release/ stay as they are
#
# Works with macOS's own bash 3.2 and on Linux.

set -euo pipefail

RELEASE_CERT_PREFIX="3962f21e" # CN=PixelBrainReader

die() { printf 'sign-release: %s\n' "$*" >&2; exit 1; }
say() { printf '%s\n' "$*"; }

ROOT="$(cd "$(dirname "$0")/.." && pwd -P)"
KEYSTORE="${PBR_KEYSTORE:-$ROOT/../../waffle-commons/keystore.jks}"
ALIAS=""
ELSEWHERE=""
MODULES=""
while [ $# -gt 0 ]; do
  case "$1" in
    -k)
      [ $# -ge 2 ] || die "-k needs a keystore"
      KEYSTORE="$2"
      shift
      ;;
    -a)
      [ $# -ge 2 ] || die "-a needs the key's name"
      ALIAS="$2"
      shift
      ;;
    -o)
      [ $# -ge 2 ] || die "-o needs a folder"
      case "$2" in /*) ELSEWHERE="$2" ;; *) ELSEWHERE="$PWD/$2" ;; esac
      shift
      ;;
    -h | --help)
      awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"
      exit 0
      ;;
    app | wear | watchface) MODULES="$MODULES $1" ;;
    *) die "unknown argument: $1 (see --help)" ;;
  esac
  shift
done
[ -n "$MODULES" ] || MODULES="app wear watchface"

# --- everything is there before the first password -----------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  for dir in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    [ ! -d "$dir" ] || SDK="$dir"
  done
fi
APKSIGNER=""
for dir in "$SDK"/build-tools/*/; do
  [ ! -x "${dir}apksigner" ] || APKSIGNER="${dir}apksigner"
done
[ -n "$APKSIGNER" ] || die "no apksigner under ${SDK:-the SDK}/build-tools: set ANDROID_HOME"
[ -f "$KEYSTORE" ] || die "no keystore at $KEYSTORE: name it with -k"
for module in $MODULES; do
  [ -f "$ROOT/$module/build/outputs/apk/release/$module-release.apk" ] ||
    die "no release build of $module: run ./gradlew :$module:assembleRelease first"
done
# Without a terminal on both sides, apksigner shows the password as it is typed.
{ [ -t 0 ] && [ -t 1 ]; } || die "run it in a terminal of your own, its output not sent elsewhere: the password is typed there"

meta_field() { # <output-metadata.json> <name>: that field's first value
  sed -n "s/^.*\"$2\": *\"\{0,1\}\([^\",]*\).*$/\1/p" "$1" | sed -n '1p'
}

# --- sign ----------------------------------------------------------------------
WORK=""
trap '[ -z "$WORK" ] || rm -rf "$WORK"' EXIT
NEXT=""
for module in $MODULES; do
  built="$ROOT/$module/build/outputs/apk/release"
  apk="$module-release.apk"
  out="$ROOT/$module/release"
  [ -z "$ELSEWHERE" ] || out="$ELSEWHERE/$module"
  shown="${out#"$ROOT"/}"

  # One copy of the whole build before the password is asked, so that a build running meanwhile
  # can't mix two versions. On the build's own disk: on some systems /tmp is the memory.
  WORK="$(mktemp -d "$ROOT/$module/build/sign-release.XXXXXX")"
  cp -Rp "$built" "$WORK/in" || die "couldn't copy $module's build (is the disk full?)"
  mkdir "$WORK/out"
  meta="$WORK/in/output-metadata.json"
  [ -f "$meta" ] && [ "$(meta_field "$meta" variantName)" = "release" ] && [ "$(meta_field "$meta" outputFile)" = "$apk" ] ||
    die "$module's output-metadata.json is missing or describes another build: run ./gradlew :$module:assembleRelease again"

  say "$apk, version $(meta_field "$meta" versionName), built on $(date -r "$built/$apk" '+%Y-%m-%d at %H:%M'):"
  set -- "$ROOT/$module/src" "$ROOT/$module/build.gradle.kts" "$ROOT/$module/proguard-rules.pro" "$ROOT/gradle/libs.versions.toml"
  [ "$module" = "watchface" ] || set -- "$@" "$ROOT/wearbridge/src"
  newer="$(find "$@" -type f -newer "$WORK/in/$apk" 2>/dev/null | sed -n '1p' || true)"
  [ -z "$newer" ] || say "  WARNING: ${newer#"$ROOT"/} changed after this build. Build again if that belongs in this release."

  # The v2 format alone, as in every build so far (Android Studio's choice for this app): v1 is for
  # Android 6 and older, and would add files named after the key to a public APK.
  set -- sign --ks "$KEYSTORE" --out "$WORK/out/$apk" --v1-signing-enabled false \
    --v2-signing-enabled true --v3-signing-enabled false --v4-signing-enabled false
  [ -z "$ALIAS" ] || set -- "$@" --ks-key-alias "$ALIAS"
  "$APKSIGNER" "$@" "$WORK/in/$apk" || die "$apk isn't signed, and $shown/ is as it was"
  certs="$("$APKSIGNER" verify --print-certs "$WORK/out/$apk" 2>&1)" || die "$apk: its new signature doesn't verify, and $shown/ is as it was: $certs"
  sha="$(printf '%s\n' "$certs" | sed -n 's/^.*certificate SHA-256 digest: \([0-9a-f]*\).*$/\1/p' | sort -u)"
  case "$sha" in
    *"
"*) die "$apk carries several keys, expected one: $shown/ is as it was" ;;
    "$RELEASE_CERT_PREFIX"*) ;;
    *) die "$apk isn't signed with the release key ${RELEASE_CERT_PREFIX}… but with ${sha:-none}: $shown/ is as it was" ;;
  esac

  # The old APK goes first and the new one comes last: cut short, this leaves no APK at all,
  # which the install script refuses, and never one beside another build's files.
  mkdir -p "$out"
  rm -rf "$out/$apk" "$out/baselineProfiles" "$out/output-metadata.json"
  { mv "$meta" "$out/" &&
    { [ ! -d "$WORK/in/baselineProfiles" ] || mv "$WORK/in/baselineProfiles" "$out/"; } &&
    mv "$WORK/out/$apk" "$out/$apk"; } || die "$shown/ is incomplete: run this again"
  rm -rf "$WORK"
  WORK=""
  say "  signed with the release key (${RELEASE_CERT_PREFIX}…): $shown/$apk"
  NEXT="$NEXT $(printf '%q' "$shown/$apk")"
done
say "Next, from the project's folder: scripts/install-release.sh -n$NEXT"
