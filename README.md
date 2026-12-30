# Pixel Brain Reader

A native Android app over a personal Markdown vault. The vault is a real git repository, cloned onto the
device: the app reads and writes its files, and syncs them with GitHub. The day is built on the same
files: the daily note, the calendar, habits, health, mood, projects, games. The AI runs on the device.

Written in Kotlin, with Jetpack Compose and Material 3 Expressive.

## Where the rules are

Read these before changing anything. This page points to them and repeats none.

- [AGENTS.md](AGENTS.md): what every change must pass, whoever makes it.
- [The settled decisions](documentation/explanation/settled-decisions.md): what the app may and may not do
  (sync, AI, other devices, privacy), and why. When the code or another page disagrees, that page wins.
- [The plans](documentation/plans/): the newest is the current checklist.
- The how-tos: [a signed release](documentation/how-to/release-signed-build.md),
  [the desktop hand-off](documentation/how-to/desktop-handoff.md),
  [the Xbox sign-in](documentation/how-to/xbox-app-registration.md),
  [the Steam key](documentation/how-to/steam-key.md).
- [The changelog](CHANGELOG.md): what each version changed, the newest first.

## The modules

| Module | What it is |
| :-- | :-- |
| `:app` | The app, on a phone or a tablet |
| `:wear` | Its companion on a Wear OS watch |
| `:wearbridge` | The messages the two send each other |
| `:watchface` | The watch face, which holds no code |
| `:baselineprofile` | A test module that writes the app's start-up profile |

In `:app`, `data/` holds everything but the screens, `ui/` the screens by feature, `widget/` the
home-screen widgets and `di/` the Hilt modules. The vault's files are the source of truth, and the Room
database is derived from them.

## Build it

Take the JDK and the Android platform the [CI](.github/workflows/android-ci.yml) takes. The libraries'
versions are in `gradle/libs.versions.toml`, and what Android asks in each module's `build.gradle.kts`.

```bash
./gradlew :app:assembleDebug                             # the app
ANDROID_SERIAL=<device> ./gradlew :app:installDebug      # the app, on one device
./gradlew :app:testDebugUnitTest :app:lintDebug          # its tests and its lint
```

`local.properties` stays on your machine. It may hold these keys, all optional:

| Key | Without it |
| :-- | :-- |
| `githubOauthClientId` | No *Sign in with GitHub*: a pasted token is the way in |
| `psnClientId` and `psnClientSecret` | No PlayStation sign-in |
| `xboxClientId` | No Xbox sign-in |
| `storeFile`, `storePassword`, `keyAlias`, `keyPassword` | A release build is signed with the debug key |

## The first run

1. Say what the device is: *This phone*, *Second device* or *Read-only*.
   [What each may write](documentation/explanation/settled-decisions.md#18-a-read-only-device-never-writes)
   is a settled decision; changing it later takes a log-out and a fresh copy of the vault.
2. Paste a GitHub token and the vault's HTTPS address, or sign in with GitHub. A read-only device takes a
   fine-grained token that can only read that one repository.
3. The vault's newest state is cloned first, and its history follows.

Everything else is in Settings, by topic: Health Connect, Google and the games' accounts are asked there,
and the app works without any of them.

## License

MIT, see [LICENSE](LICENSE).
