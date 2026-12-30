# Settled decisions — and why they must not be reversed silently

Every decision below was made by the project owner, most of them after a real
incident during daily use. They are written here, in the versioned docs, because
an AI assistant's private memory is invisible to the other agents working on the
repo: in October 2026 one agent reverted three of them while "fixing" code whose
comments still described the old behaviour (see
`documentation/plans/2026-10-17-antigravity-review-and-roadmap.md`).

The local, gitignored `CLAUDE.md` carries the same list for the agents' routing.
**If a comment in the code disagrees with this page, the page wins and the comment
is the bug.** Changing one of these is fine — but only as an explicit decision by the
owner, recorded here.

## 1. Gemini Nano downloads and pre-loads itself

`LocalAiManager` starts the model download once per process when ML Kit reports
`DOWNLOADABLE`, then pre-loads it with one throwaway `generateContent` call — never
`GenerativeModel.warmup()`, which has wedged AICore on Pixel devices. Generation calls
never download anything; they fast-fail while the model isn't ready.

*Why:* the original "download only from Settings" contract meant a fresh install (or
AICore evicting the model) silently broke every AI surface — "Nano not responding
anywhere" — until the user found a button in Settings.

## 2. The RAG relevance floor is 0.35

`VectorSearchEngine.MIN_SIMILARITY = 0.35`, calibrated on the multilingual MiniLM
embedder: two sentences with the same meaning in English and French score ≈ 0.97,
unrelated text ≈ −0.03. Below the floor, retrieval returns nothing and the assistant
says the notes don't cover the question.

*Why:* without a floor the top-K chunks were *always* injected, so the model answered
from irrelevant notes. Lowering the floor or adding score boosts requires a measured
evaluation on a golden question set — not intuition.

## 3. Today's journal and `99_System` are not embedded

*Why:* today's note changes all day (each embedding would be stale within minutes and
cost a model load per run); `99_System` holds machine JSON that only adds noise to
retrieval.

## 4. 100% on-device AI

No cloud LLM fallback, ever — generation and embeddings run on the device, and so does
speech-to-text (`OnDeviceDictation`: Android's on-device recognizer, fr-FR). If the device
can't recognize French offline yet, Chat and Daily may fall back to the system recognizer
with a visible "may use the network" notice; the private journal never falls back.
*Why:* it is the product's promise; the vault holds a private journal and health data.

## 5. English UI, French AI, French dictation

All user-visible strings are English (the device's system language). Every AI prompt
is written in French and ends with `AiLanguage.DIRECTIVE`, because French prose is the
strongest steer for Gemini Nano to answer in French. Dictation is pinned to fr-FR.

## 6. Sync is manual

No automatic pull. Freshness comes from `ForegroundRefresher` (Health Connect on
foreground), `AppClock` (day changes) and `VaultPushScheduler` (debounced push-only).
*Why:* automatic pulls rebased under the user's feet and fought the editor.

**One exception, kept on purpose (owner, 2026-12-17):** the 23:50 burn
(`DailyExportWorker` → `DailyDashboardRepository.performRetroactiveExport`) ends with one full
sync, a pull then a push. It pushes the night's daily note even when the desktop pushed first, and
brings the desktop's changes in before the monthly reports, written right after, read the vault (the
weekly review it also fed went in 14.1, Q88). It dates
from April 2026; the July change that made sync manual missed it, and 14.1 found it.

**Vault pings (owner, 2026-12-18, 15.0's VP):** a check every 15 minutes may fetch from GitHub in
the background, to tell the owner what the desktop left them (a new Claude report, a new or
reworded `@moi` line, a hand-off ticked on the desktop). It never pulls, never rebases and never
touches the vault's files, Room or today's board: only git's own refs and objects. It only posts
notices; the owner's tap runs the sync. Asked for on 2026-11-27, placed first in 15.0 on 2026-12-17.

**The Sync tile (owner, 2026-12-30, 15.1's QT)** in Quick Settings is the same gesture as the app's button: one
tap, one sync, without opening the app. Its job runs within five minutes of the tap, once, or not at all, so
that Android can never run it hours later (`SyncNowWorker`). Nothing schedules it.

## 7. The daily note round-trips losslessly

Whatever Room holds for the daily board must survive `MarkdownBurner.burn` →
`DailyMarkdownParser.parse`: external ids travel through `DailyMarkers`, and a
timeline entry is exactly one line. *Why:* Room is wiped by destructive migrations and
rebuilt from the markdown; a lossy round-trip once tripled every Google Calendar event.

## 8. Background writers read the disk first

A repository that persists vault JSON and can be written by a widget or a worker must
base each mutation on the on-disk state, never on an in-memory default. *Why:* one
widget tap once reset a level-9 gamification profile to level 1.

## 9. No silent dependency or feature changes

Never remove, downgrade or swap a dependency, a permission or a user-facing feature to
make something compile — stop and ask. *Why:* a duplicate catalog entry was "cleaned
up" by deleting the stable Health Connect version, which silently downgraded the SDK
to an older alpha and removed mindfulness tracking to make the build pass.

## 10. Every feature batch ships its bookkeeping

`versionCode`/`versionName` bump, a CHANGELOG section, accurate `CLAUDE.md` facts,
lint at 0 errors / 0 warnings, and one concern per commit.

## 11. Work happens on `main`

No feature branches: the owner is the only developer and dogfoods from `main`.

## 12. The theme follows the system

There is no manual light/dark selector: Android's force-dark overrides a per-app choice,
which made the switch unreliable.

## 13. No public version until the owner says so

No Play Store listing, showcase or public announcement — and no preparation aimed at
one — until the owner explicitly decides to go public. Publishing releases on the
(public) GitHub repository is fine: it is how versions and their R8 mappings are archived.

*Why:* the app is a personal, dogfooded tool for now; going public is a deliberate decision,
not something to drift into.

## 14. The confidentiality deny-list stays on the device

The protected names (clients, employers, people) and the guard's exceptions live in
encrypted preferences on the phone — never in the vault, never in this repository, never
in a commit message. Every commit goes through the guard (`CommitGuard`), and a finding
holds the commit (fail-closed) until the user reviews it.

*Why:* the vault is pushed to a git remote and this repository is public. A deny-list
written to either would publish the very names it protects; the work rule is "no client
data in any external tool".

*A second writing device* (15.0's SD, the owner's answer of 2026-12-18): its commits pass the
same guard with the phone's list, copied by a QR code the phone shows, straight into the
second device's own encrypted preferences. The list still never reaches the vault, GitHub or a
commit; scanning again after a change keeps the two in step: each read replaces what the phone gave
before, so a name removed on the phone leaves the second device too, whose own names stay (15.1's
GL, the owner's answer of 2026-12-29).

## 15. A project's live TODO is read; a mirrored TODO is only linked

A project's `TODO.md` kept in the vault, by the desktop's Claude sessions and the owner,
is the live list: its `@moi` lines are the owner's and join the project's next actions,
and every other open line is Claude's queue, shown apart (`ProjectFormat.todoActions`).
A `TODO.md` that a desktop script copies from a repository (the "Mirrored automatically
from…" banner, or `mirror_of:`) is never parsed: it stays a link, read-only like every
desktop mirror (`MirrorNotes`).

*Why:* the live TODO tells the owner that its `@moi` lines show under Next actions on the
phone, and they didn't. A mirrored TODO is a prose punch list from a repository: the one
in the vault held 1,400 lines and 77 open boxes, none of them the owner's, which would
have filled both lists with noise. Decided on 2026-11-06.

## 16. Claude's mirrored memory is not embedded

Of the notes `repo_mirror.py` copies into a project, the repository's documents
(`<project>/Repo/`) are embedded like any other note, so Cortex can answer from a roadmap
or an RFC. Claude's memory (`<project>/Claude/Memory/`) is not, and the vectors such a
note got before the rule are dropped on the next indexing run
(`IndexingWorker.neverEmbedded`), without re-indexing the vault. Same family as #3.

*Why:* those notes repeat what the desktop sessions already remember, how to work and
project facts, and are noise for retrieval. Decided on 2026-11-06.

## 17. Wide screens have layouts of their own

On a wide window (840 dp and more: a tablet in landscape, an unfolded Fold) the navigation is a
side rail, Daily emphasized at its top and the tabs in the owner's order; phones, the folded Fold
and a tablet in portrait keep the floating bottom bar. There, the Daily screen packs its blocks
into two columns in the owner's order, each under the shorter column (the mode chips share the
Add box's line, the banners keep the full width, Timeline and Tasks pack like the others); Settings stays one centred column,
same order, nothing folded; Projects, Boards and Runbooks show their list and the open page side
by side. Forms, lists, Chat and the reader keep a readable width (`ui/utils/AdaptiveLayout.kt`).

*Why:* on a tablet in landscape (1280 × 800 dp) every screen was one column stretched across the
width, and the bottom bar took height from the content. The owner chose each of these layouts on
2026-11-08; it ends "a bottom bar at every size", on wide windows only.

## 18. A read-only device never writes

A device logged in as **read-only** (the login screen's switch) never changes the vault, enforced
in layers that each stop a write alone: a read-only GitHub token; the role chosen only at login,
with a fresh copy whenever the role or the repository changes; git refusing every write and
pulling fast-forward only (`JGitProvider`); one gate at the top of every file writer
(`VaultWriteGate`, kept honest by `VaultWriteGuardTest`); no background writer, worker, widget
action or tile; the AI off; and a UI that offers nothing that writes. A tripwire checks the copy
at every start and after every pull and stops the sync until it is reset to GitHub.

*Why:* the app assumes one writer — today's board is last-burn-wins, Health Connect rewrites
today's health from each device, shared state files conflict, and the confidentiality deny-list
lives on one device. A second device that writes loses data; one that only reads is safe. The
owner asked for it on 2026-11-08 to read the real vault on a tablet. Writes from a second
device (health, habits, chores, mood) are a separate plan
(`documentation/plans/2026-11-08-read-only-device.md`, "Phase 2"), never a quiet exception.

*One nuance, debug builds only* (15.0's IX, the owner's answer of 2026-12-17): a switch on the
Knowledge vault page lets a read-only device embed the notes and the days into its own database,
never the vault, so Days like this and the brain map are tuned on real notes before a signed
build. Gemini Nano, Chat and Coach stay off there, private notes never enter it, the switch never
makes the device a writer, and a release build neither offers nor honours it.

*Vault pings* (15.0's VP, the owner's answer of 2026-12-18): the read-only tablet runs the same
fetch-only check as the phone (decision 6). It writes nothing to the vault and pushes nothing; its
fetch moves only git's own refs and objects, as its manual pull already does, and it repeats every
ping the phone shows (accepted).

*A second writing device* (15.0's SD, the owner's answers of 2026-12-18): the login offers a third
role beside the phone and read-only, and a role still changes only by logging out and in, with a
fresh copy. That device writes notes as the desktop does (created, edited, moved; a note changed on
both sides before a sync goes to the sync conflict screen), inbox captures (its Add box files a
capture into `00_Inbox`), and its own habit ticks and chore completions, in logs of its own merged
on read (the Phase 2 plan's per-device logs): it never rewrites a file the phone writes. Mood,
health, today's board (the phone's burn stays the only writer of the day's note), the habits' and
chores' definitions and the app's other files in the vault (project pins, feeds, boards, modes and
custody, mood tags, games, experiments, the mission log's settings) stay the phone's, shown
read-only there. Its XP is counted from its logs, never written as a total; its commits pass the
confidentiality guard (decision 14); and when the phone pulls a move made elsewhere, it carries
what its own files name, as after its own moves. The private journal, People and the mission log
stay the phone's and don't show there, and it posts only the vault pings' notice (the owner's third
round, the same day) and the confidentiality guard's hold notice, so a held commit doesn't wait
unseen; its widgets only show, and its AI stays off as on a read-only device (the owner's fourth
round, the same day). A read-only device still never writes.

## 19. Every tag has a GitHub release

A version tag never reaches GitHub on its own. Pushing `vX.Y.Z` and creating its release
(`gh release create vX.Y.Z`, the CHANGELOG section as notes, the signed APK and its R8
`mapping.txt` attached when they exist) are one step — step 7 of
`documentation/how-to/release-signed-build.md`. A tag that can't get its release yet stays local.

*Why:* the owner asked for it on 2026-11-09. Tags `v10.1.0`, `v11.1.0`, `v12.1.0` and `v12.6.0`
had reached GitHub without a release, so the releases page — where versions and their R8
mappings are archived (decision 13) — stopped at `v10.0.0`.

## 20. Private notes reach the AI only when switched on

Settings → Knowledge Vault (RAG) → **Private notes in AI answers**, off by default and kept on the
device. Off: nothing under `99_Private/` (and no `.md.enc` note) is embedded, the vectors already
embedded are dropped at the next indexing run, and retrieval never ranks nor decrypts a private
chunk. On: private notes are embedded, and reach Chat, only while the private journal is unlocked
(since 12.18 nothing stores the password readable: #21). People notes and the encrypted mission log
are never embedded either way. A brief the owner sends on purpose — Beautify in the private
journal, Ask Coach, a report's optional summary — stays an explicit, visible choice.

*Why:* RFC-008 wanted the private journal invisible to the AI, with its password unlockable only
by fingerprint. The app had drifted: the stored password let the background indexer decrypt and
embed private notes, and no decision recorded it. The owner chose the opt-in on 2026-11-10 (the
RFC triage, `documentation/plans/2026-11-10-dream-app-roadmap.md`). With the switch off, nothing
in the background needs the stored password, so binding it to the fingerprint (V3) becomes
possible.

## 21. The private journal's password needs the owner

Since 12.18 (V3) the phone keeps the private journal's password only wrapped by an Android Keystore
key that a strong biometric opens, at each use: the face first when the phone rates it strong, then
the fingerprint, then the typed password. Never the phone's PIN, which family or a shoulder-surfer
may know. Nothing reads it in the background: the indexer, Chat's private answers and an encrypted
mission log use the unlocked session and do without while the journal is locked, which it does
by itself 5 minutes after it leaves the screen (V2). A new face or fingerprint invalidates the key
and the password is typed once.

Never store a readable copy of the password again, not even to make a background feature work:
such a feature runs after an unlock instead (`PrivateVaultFollowUps`). It is never offered to a password
manager either (the owner, 2026-12-30, 15.1's PW): Android's keeps a copy in an account, which would open the
journal without them. This password only: the GitHub token can still be saved.

*Why:* RFC-008 asked for a password only the owner's finger opens; the app had kept it readable so
background work could use it. The owner chose V3 for 12.18 on 2026-11-15, with face → fingerprint →
password as the order (`documentation/plans/2026-11-15-12.18-private-vault.md`).
