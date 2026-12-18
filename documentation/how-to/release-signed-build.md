# How to build, verify and ship a signed release

Problem: produce a release-signed, R8-minified APK of PixelBrainReader, install it
on the daily-driver device without losing data, and publish it — without ever
letting the debug-keystore fallback slip through.

## Prerequisites

- All gates green: `./gradlew :app:testDebugUnitTest :app:lintDebug` (lint must
  report 0 errors / 0 warnings; the policy for the remaining hints lives in
  `app/lint.xml`).
- `CHANGELOG.md` `[Unreleased]` promoted to a version heading; `versionCode` /
  `versionName` bumped in `app/build.gradle.kts` (versionName is the single
  source of truth, surfaced via `BuildConfig.VERSION_NAME`).
- Release commit tagged locally (`git tag -a vX.Y.Z`). **Do not push yet** —
  the tag only goes to origin after the signature is verified.

## 1. Run a release candidate on the EMULATOR first (no signing needed)

Unit tests run on the JVM, not on Android: anything Android-only — R8 keep-rule
gaps, Android's ICU regex engine, platform APIs — only shows up on a device.
v10.2.0's first signed build crashed at every start on a regex flag the JVM
accepts and Android rejects (`(?U)`), with every unit test green. So before
signing, start the minified app on the emulator:

```bash
# The Fold_Emulator has a lock-screen PIN: unlock it once after a cold boot,
# or apps (and instrumented tests) can't start.
# PHONE = the phone emulator's serial (adb devices -l: its model is sdk_gphone…), never the
# watch emulator's: it holds the watch app, which carries the phone's application id.
ANDROID_SERIAL=$PHONE ./gradlew :app:connectedDebugAndroidTest   # device-side tests (ICU regex…)
./gradlew :app:assembleRelease                        # debug-signed: keys absent from local.properties
adb -s $PHONE install -r app/build/outputs/apk/release/app-release.apk
adb -s $PHONE shell monkey -p cloud.wafflecommons.pixelbrainreader 1
adb -s $PHONE logcat -b crash -d                      # must stay empty
```

**`connectedDebugAndroidTest` uninstalls the app when it finishes**, which wipes the
emulator's login and vault copy: the release candidate then installs onto an empty slot and opens
on the login screen. Log in on the emulator again (or run the device tests last) before checking
screens — a crash-free start on the login screen proves only that the app starts.

Then open Daily, a note, Chat, Settings and the widgets on the emulator. Since
v10.0.0 the daily-driver device runs **release-signed** builds, so this
debug-signed candidate can no longer go on it (signature mismatch → forced
uninstall): the emulator is the place to catch release-only bugs. v10.0.0's
frozen-widgets bug (stripped WorkManager `InputMerger` constructor) was the
first one caught this way.

## 1a. Refresh the start-up profile (from 15.0)

The app ships its own start-up profile, `app/src/main/generated/baselineProfiles/`: what a start
to Daily and the first screens run, which Android compiles ahead of time, and which R8 lays out
first in the APK. Refresh it on the phone emulator when the start's code changed (a new block on
Daily, a library update), then commit it on its own:

```bash
# The emulator must be logged in: the walk stops with "Daily didn't show" on the login screen.
ANDROID_SERIAL=$PHONE ./gradlew :app:generateBaselineProfile \
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
git diff --stat app/src/main/generated/baselineProfiles
```

To measure a cold start without the profile and with it (the emulator's numbers compare the two,
never a device's):

```bash
ANDROID_SERIAL=$PHONE ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark \
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
```

Each takes about half an hour on the Mac. Both install the plugin's builds over the emulator's
debug app, signed with the debug key, so its data (the sandbox login) stays; `ANDROID_SERIAL` keeps
them off every other device, and the property keeps the app installed after the run. The app's
install over itself needs about 1.6 GB free on the emulator: the measure's traces, once Gradle has
copied them, can go from `/sdcard/Android/media/cloud.wafflecommons.pixelbrainreader.baselineprofile/`,
and the test app with `adb uninstall cloud.wafflecommons.pixelbrainreader.baselineprofile`. Put the
debug build back afterwards: `ANDROID_SERIAL=$PHONE ./gradlew :app:assembleDebug`, then
`adb -s $PHONE install -r app/build/outputs/apk/debug/app-debug.apk`. Gradle's own `installDebug`
first copies the APK (about 650 MB for a debug build) to `/data/local/tmp/` and installs from there,
so it needs room for two copies, and a failed attempt leaves its copy behind
(`adb -s $PHONE shell rm /data/local/tmp/app-debug.apk`); `adb install` streams one.

## 2. Produce the signed APKs

Build them in **Android Studio** (Build → Generate Signed App Bundle / APK → APK →
release), using `waffle-commons/keystore.jks`, once per module: `app` (the phone) and, from
14.0, `wear` (the watch app) and `watchface` (its face), all three with the same key. The
wizard offers only the modules of Android Studio's last Gradle sync: after a module is added,
run File → Sync Project with Gradle Files first (14.0's watch modules were missing from the
wizard until then). Keep the default destination: each APK lands in `<module>/release/`,
which git ignores. (The Gradle path via `local.properties` signing keys works too, but Android
Studio is the flow actually used; without those keys a command-line release build is signed
with the debug key, which step 3 and the install script refuse.)

## 3. Verify the signature BEFORE touching the device

```bash
$ANDROID_HOME/build-tools/<latest>/apksigner verify --print-certs <signed>.apk
```

The certificate SHA-256 must start `3962f21e` (CN=PixelBrainReader). If it
starts `df99db49` (CN=Android Debug), the debug fallback happened — stop.

## 3a. Install on the phone and the watch

From 14.0 the watch app ships beside the phone app, and both carry the same application id:
the Data Layer only joins two apps that share it and the release key. The watch face is a
third APK, with a package of its own: the watch draws it, and it holds no code. An APK on the wrong
kind of device would replace the app there, so install with the script. Each of its checks
says yes only for what it recognises, and anything else stops it or skips that device:

- an APK is the watch build only with the watch's launcher and watch feature, the phone build
  only with the phone's launcher and no watch feature, the watch face only with the face's
  package, no launcher, no code, the watch feature and the face format's property; step 3's
  check runs on its key, and a debuggable build (the debug variant, even signed with the
  release key) is refused;
- a device is a watch only when Android lists the watch feature, a phone only when it is none
  of a watch, a tablet, a TV, a car or a PC; emulators and tablets are skipped, and a device
  that stops answering is skipped with a line saying so;
- the app already installed must be the same build and carry the same key, and never a newer
  version; two phones or two watches need `-s <serial>` to name the one; a watch gets the
  watch build, then the face, and a device in doubt (the other build installed there, another
  key, no answer) gets nothing more;
- the phone and watch builds go with their profile (15.0): the `.dm` Android Studio writes
  beside each APK, in `<module>/release/baselineProfiles/`, so Android compiles the app at
  install instead of the first night. Only the one the build's `output-metadata.json` lists for
  that very APK (its file name and version) and the device's Android version goes, a zip
  holding ART's profile and nothing else, copied with the APK; anything in doubt and the APK
  goes alone, with a line saying why. A profile Android refuses leaves nothing installed, and
  the APK then goes alone. After the install, a line says what Android compiled:
  `speed-profile (install-dm)` once it used the profile. Keep each `<module>/release/` folder
  as Android Studio writes it;
- it installs a copy of each APK taken before the checks, asks first (`-y` doesn't), reads
  the version back after each install, and never uninstalls: an install refused for its key
  says so and stops, and nothing after it is installed.

```bash
scripts/install-release.sh -n app/release/app-release.apk wear/release/wear-release.apk watchface/release/watchface-release.apk    # the plan, nothing installed
scripts/install-release.sh app/release/app-release.apk wear/release/wear-release.apk watchface/release/watchface-release.apk
```

The script finds the watch among the devices adb lists, over USB or Wi-Fi. When adb doesn't
list it, use Wi-Fi debugging: on the watch, Settings › Developer options › Wireless debugging;
the first time, pair it with `adb pair <ip>:<pairing port>` and the code it shows, then pass
the address it lists with `--watch <ip>:<port>`, which connects to it first.

## 4. Archive the R8 mapping

Save `app/build/outputs/mapping/release/mapping.txt` (from the SAME build)
alongside the release — it is the only way to deobfuscate future crash logs
from `CrashActivity`. Attach it to the GitHub release in step 7. From 14.0 the watch app has
its own, `wear/build/outputs/mapping/release/mapping.txt`, attached as `wear-mapping.txt`
(two assets can't share a name); the face holds no code and has none.

## 5. One-time signature migration (debug-signed → release-signed install)

Android refuses to update across different signatures, so the first
release-signed install forces an uninstall. Before it:

1. In the running app, trigger a full sync and wait for success.
2. Spot-check on GitHub: today's daily note, `99_Private/*.md.enc` and the
   gamification JSON are at HEAD (everything vault-backed survives; private
   notes are password-encrypted, not Keystore-bound).
3. Accepted losses: Room-only AI chat history, stored tokens (GitHub re-login,
   Google re-consent), DataStore preferences, widget placements.

```bash
adb uninstall cloud.wafflecommons.pixelbrainreader
adb install <signed>.apk
```

Subsequent releases update in place — but the next `installDebug` would force
another uninstall (see the explanation page).

## 6. Smoke checklist (dependency-first order)

1. GitHub login (OAuth Device Flow; PAT entry reachable)
2. Vault clone completes; sync round-trips
3. Private vault note decrypts (password)
4. Daily board rehydrates today's note
5. Google sign-in (CredentialManager — historically the #1 release-only risk)
6. Web import of a URL (flexmark keep rules)
7. RAG search returns results; source chips open the cited note
8. Nano chat answers in French
9. Health Connect reads; gamification synergy applies
10. Re-place all widgets; verify they re-render after a mood log / habit toggle
    (WorkManager-driven Glance sessions)
11. A reminder notification fires (WorkManager, KEEP-on-startup policy)
12. Fenced code highlights (kotlin/json/yaml/bash/markdown)

## 7. Publish (only after smoke passes)

The tag and its GitHub release go out together (settled decision 19): never push a tag
without creating its release right after, and keep a tag local until it can have one.

```bash
git push origin main --follow-tags
gh release create vX.Y.Z <signed>.apk mapping.txt --title "vX.Y.Z" --notes "<changelog section>"
```

Abort path: `adb uninstall` → `./gradlew installDebug` → in-app re-clone; fix,
rebuild, re-verify; move the local tag with `git tag -f` (it was never pushed).
