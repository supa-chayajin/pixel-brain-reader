# Changelog

All notable changes to Pixel Brain Reader are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

The int8 encoder waits, without a date.

### Changed

- **A release without Android Studio:** Gradle builds the three apps and `scripts/sign-release.sh` signs
  them with the release key, each with the details of its own build, and the phone and watch apps with their
  start-up profile; `scripts/install-release.sh` now runs on Linux too. The how-to
  (`documentation/how-to/release-signed-build.md`) also says how to test on an emulator that runs on Windows
  while Gradle runs in WSL 2.

## [15.1.0] — 2026-12-30

A week of use and an outside review of 15.0, from the owner's answers of 28 to 30 December
(`documentation/plans/2026-12-28-15.1-fixes-steam-and-platforms.md`): Steam's library beside the consoles',
and a platform that leaves with its games; five Quick Settings tiles for what is done every day; a mission
log entry and a runbook that wait for you; Chat that keeps to the month you name; and the fixes, from the
confidentiality guard to a picture in a sync conflict.

Only the phone's app is to install: nothing changed in the watch app and its face since 15.0.0, which carry the
new number in the code alone.

### Added

- **Steam** (15.1's ST, the owner's answer of 2026-12-29): Settings › Games › Steam connects with your own
  key and your profile's address (`documentation/how-to/steam-key.md`). The games you've played there get a
  page, or join the one a console's game has; the ones you never opened wait in the Games tab, under *On
  Steam, not in your library*, where *Create a page* makes one. Their hours add to the consoles', each
  session goes to the Timeline of its day, the achievements you earned are listed in `## 🏅 Steam
  achievements` with their dates, and a game without a picture of yours takes Steam's cover when no console
  has one. It syncs at 23:40 and 06:00 with the consoles. The key stays in the phone's encrypted storage,
  goes to Steam alone, and is never offered to a password manager; *Disconnect* forgets it, and its games
  leave as a console's do.
- **A platform leaves with its games** (15.1's PL, the owner's answers of 2026-12-29): Disconnect, on
  Xbox's or PlayStation's page in Settings › Games, takes its games out of the library. A page only that
  platform has goes, with its own picture; a page another platform has too stays, without this one's
  part. The dialog says how many first, and names the pages that hold something you added. A platform
  disconnected before offers *Remove its games*. Your notes beside a page stay, and the hours already
  played still count in the Timeline, Life Stats, the monthly report, Wrapped and Days like this.
  A page that goes waits in the vault with its text and its picture (`10_Journal/data/games/waiting`),
  and comes back as it was when the platform is connected again, when another one has its game, or with
  *New game*; if something took its place meanwhile, it comes back beside it, as "Bricks (2)", with the
  sessions you typed for it. An expired sign-in, a failed sync or a log-out removes nothing; while one of
  these games is being played, the links can't be read, or GitHub has a newer version of one of these pages
  or can't be reached, the games stay and the app says why.
- **Five Quick Settings tiles** (15.1's QT, the owner's answers of 2026-12-30), beside the five that were
  there. *Calendar*: your next event and the time left ("Dentist", "in 25 min"), then "until 10:30" while it
  runs and tomorrow's first once the day is over; a tap opens today and tomorrow over whatever is on screen,
  and an event opens in the calendar app. It reads this phone's own calendars, all of them in every mode, with
  a permission asked at the first tap, and keeps nothing of them. *Mood*: the last one and its time; a tap
  opens the faces, and the one you tap is saved at once. *Today*: the habits and tasks left, and the list to
  tick. *Sync*: when the last one was, and one at a tap without opening the app; a conflict or a held change is
  said, and its page opens. *Screen-share safe*: on or off. The locked phone shows times and counts only, no
  title nor mood. A tile that acts at a tap has its icon in a button, as Wi-Fi's: these last two, and the older
  Mode, Focus and Game. Settings › Your day › **Quick Settings tiles** says what each one does and adds it: when
  Android asks for a size, take the large one.
- **What you type waits for you** (15.1's KT): a mission log entry not saved yet comes back with its type
  and the time it was started, after another tab, a change of theme or a swipe on its sheet; Cancel
  forgets it. It comes back only where work shows as when you typed it, and a sheet left open hides it while
  the screen is shared. A runbook left half-way opens again on its step ("Resumed at step 2 of 11"), with *Start
  over*. Kept in memory only, never on the disk: the log can be encrypted.

### Changed

- **The phone's code replaces** (15.1's GL, the owner's answer of 2026-12-29): photographed again on a second
  device, it takes the place of what the phone gave before, so a name removed on the phone leaves that device
  too. It only added until now. The device's own names stay, those a 15.0 read brought included.
- **Meetings on a shared screen** (15.1's MT): while screen-share safe is on, Daily and the watch's day say
  "Meeting" at its time instead of its title; so do the page it opens, which hides the notes about it too
  (they quote the title), and the reminder before it, even one already in the shade when you turn it on. *Write
  the meeting note* still writes everything, and waits to open it. Nothing changes in Personal and Off.
- **A new phone starts clean** (15.1's NP): Android's copy from one phone to another no longer takes the
  app's files. It would have brought the settings and the vault without the protected names, and unsaid.
- **The journal's password stays yours** (15.1's PW, the owner's answer of 2026-12-30): Android's password
  manager no longer offers to save it, wherever the app asks for it (the journal, a meeting's prep, moving a
  note into the private vault). A copy there would open the journal without you. The GitHub token still can be saved.
- **Chat keeps to the month you name** (15.1's CM): "What did I do in Lyon in March?" reads March's days
  there and no other, or a year's when you name a year, and says so when there is none; "the first week of
  March" and "in March two years ago" count too. For a month before the notes kept places, it searches them as
  before.
- **Each platform's lists in a folder of its name** (the owner's call of 2026-12-30): what you earned is kept
  in `10_Journal/data/games/playstation/`, `xbox/` and `steam/`, instead of `trophies/` and `achievements/`.
  The files already there move with the next games sync, and are read where they are until then. A tablet
  still on 15.0 doesn't find them once they have moved: update both the same day.
- **The README** (15.1's RM) describes the app as it is, on the device alone and synced by hand, where it
  still told of a cloud AI and an automatic sync.

### Fixed

- **What you wrote on the desktop before the phone's day began stays** (15.1): a paragraph under the title of
  today's note, a line without a time in its Timeline or a section of your own joins its Notes. The phone's
  board has no place for them, and dropped them the first time it wrote the note.
- **Resume syncing is checked too** (15.1's GR): after a conflict that had cleared by itself, everything
  went out without the confidentiality check. What this device would send is now read before any of it is
  recorded, and a refusal leaves the vault as it was. The guard's page shows the same findings while the
  conflict waits, so they can be settled there.
- **The confidentiality guard reads inside JSON files** (15.1's JN): a protected name, or a token, that
  starts a line of a check-in's note or of any other text kept in a data file was missed, since the file
  writes the line break as `\n` right before it. An accent written as an escape is read too.
- **A picture in a sync conflict stays whole** (15.1's CP): a picture, a PDF or a note in an old encoding
  that both sides had changed was written back broken, whichever side you kept. It is now put back byte for
  byte, and the conflict screen shows both pictures side by side.
- **The mission log on a second device** (15.1's ML): its notes are refused wherever the log is. The
  second device looked for it in one default folder, the phone in another.
- **The Move list scrolls** (15.1's MD): every folder can be reached, and a line under the list says that
  there are more.
- **The bottom bar comes back** (15.1's BB) when a scrolled note, a project's page or the brain map
  closes.
- **Habits' cards keep the page's margins** (15.1's HM) on a narrow window as on a wide one.
- **A pulled move is tried again** (15.1's PM): after a passing error, the links to a note another device
  moved are updated at the next pull or the next start, three tries in all; they never were.
- **A result is said wherever you are** (15.1's SR): Repair, a sync conflict, a hand-off that failed and
  *Move to private*, left before they ended, never said what came of them. A line longer than the two
  Android shows is said in several, never cut.
- **The photo of the phone's code is read** (15.1's QC) when Android closed the app behind the camera: it
  was deleted first.
- **The guard's page on a read-only device** (15.1's RG) no longer changes git's index.
- **PlayStation's code stays out of password managers** (15.1), as Steam's key does: its page says the code
  is never saved, and Android's own could have offered to.
- **A game finished at 100 %** (15.1) says "all earned" on its page, instead of offering to reveal the others.
- **A date from another year says its year** (15.1): a trophy, an achievement, a session or a last play of
  2022 read "25 Feb", as if it were this year's. The games' pages, their covers and the widget say
  "25 Feb 2022".

## [15.0.0] — 2026-12-26

What came after the watch, from the owner's answers of 17 to 26 December
(`documentation/plans/2026-12-17-15.0-what-comes-after-v14.md`, R1–R46): notes that move and keep their
links and their history; vault pings, which say what the desktop left without pulling it; a second
writing device beside the phone; the brain map; the day's places; the Mood Meter in the owner's own
words; and a start-up profile shipped with each build. Then the week's feedback: Mermaid diagrams drawn
in the note, a new weather card, the Mood widget in one row with the whole check-in, the whole day on
the watch, and a tab that always answers.

### Added

- **Index on this read-only device** (debug builds only; 15.0's IX, the owner's R17): a switch on
  Settings › Knowledge vault lets a read-only device embed the notes and the days into its own
  database, the days first, so Days like this works on real notes before a signed build. Gemini
  Nano, Chat and Coach stay off, private notes stay out, nothing is written to the vault, and a
  release build never offers it. A login turns it off and stops a run in progress; Settings search
  finds Index the vault and Measure retrieval while it is on.
- **Moved notes in the sync digest** (15.0's MV, the owner's R35): a note moved or renamed on another
  device shows once, in a Moved group ("Plan, was 00_Inbox/Plan"), where it showed as a new note, with
  the path it left unlisted and nothing before it in its Time Machine; its Time Machine now compares it
  with its text before the move, and the digest's counts name the moves.
- **Connections say when a note moved** (R35): the history line reads "Since 14 Jan 2026 · moved
  1 Dec 2026 · last changed 3 Nov 2026 · 27 commits".
- **Moves in the leave briefing** (R35): "what happened" lists the work notes moved during the
  absence, each with the path it came from.
- **Moving a note keeps its links** (15.0's MV, the owner's R29–R31): renaming or moving a note or a
  folder from the file list, and filing a note from the Inbox, rewrite the links to it in the other
  notes, today's board included, all in one commit ("Move a to b (links updated in 2 notes)"). The
  snackbar says how many notes changed and offers Undo, which moves it back and puts the links back
  (a note edited since keeps its edit). A link that still finds the note stays as written; a bare
  `[[Name]]` follows a rename only when no other note had the old name. Private notes, today's note,
  the desktop's mirrors, worklogs and Claude's memory don't move, and a name already taken is refused,
  as is a typed path that would climb out of a folder ("../"); a rename takes a name, never a slash. A
  move that fails before any other note was written is put back as it was; one that fails later keeps
  what it wrote, and Undo still puts it back. The Undo lasts while its snackbar shows: back on the
  file list later, a move's Undo no longer comes up, and an Undo after midnight puts the links back in
  the day's note without rebuilding it.
- **Links to a moved note still open it** (15.0's MV, the owner's R32 and R36): a link naming a path
  that's gone, written before the note moved or by a desktop, opens the note where git's history says
  it went, else the only note of that name; a Chat answer's sources saved before a move open the note
  where it is now.
- **What names a moved note follows it** (15.0's MV, the owner's R36): a move or a rename, and its
  Undo, take along the spaced echoes' reviews and folders, the games' console links and typed sessions
  (and a renamed game page's Timeline lines of the past week), the running game session, the Projects
  tab's pinned and hidden projects, the modes' work folders and personal projects, the boards and
  their limits, the mission log's and the meetings' folders (their default ones too, written into
  their settings when a move takes them), the Inbox's snoozes, a workshop under way and Chat's scope. A
  file is written only when it named the old path; an unreadable one is left as it is.
- **Vault pings** (15.0's VP; the owner's answers of 2026-11-27 and 2026-12-18): every 15 minutes the
  app asks GitHub whether the vault moved, and fetches only when it did and no sync is running. It
  never pulls, rebases or touches the vault's files, Room or today's board: it only reads, from git,
  what the desktop left you, in the sync digest's words (a new `@moi` line, a Claude report, a
  hand-off picked up, each with its project). One quiet notification lists everything still waiting,
  updated in place and in every mode; under screen-share safe a work project's lines are only counted,
  and turning it on takes them out of a notification already showing. Its tap opens Daily and syncs
  (only the app's own tap: the same address sent by another app opens Daily without a sync), and any
  pull clears it. On by default, in Settings › Reminders, whose line says when the last look was and
  how long the pings took after the desktop's newest commit. When git can't read what waits, nothing
  changes until the next look. The read-only device looks too, its notification named "New on GitHub"
  (the phone's pushes wait there as well): a fetch never changes its copy (settled decisions 6 and 18,
  amended on 2026-12-18). The privacy ledger lists these looks as "Vault pings".
- **A second writing device** (15.0's SD; settled decision 18, amended on 2026-12-18): the login
  offers a third role, Second device, beside This phone and Read-only. A second device (the tablet)
  works with the vault as a desktop does: it edits, creates, renames, moves and deletes notes and
  attachments; files what its Add box, the capture tile, the lock screen's notes shortcut and a share
  bring into the inbox; writes hand-offs, TODO answers, meeting notes, a workshop's synthesis, board
  moves and inbox filing; then commits and pushes. A clash with the phone goes to the sync conflict
  screen, its copy named "(second appareil)". It ticks habits and completes chores into logs of its
  own (`10_Journal/data/devices/<id>/`, a random id), which every device merges when it reads them,
  and keeps its XP there: shown with the phone's, never written into it. Moods, health, today's
  board, the habits' and chores' definitions and the app's other vault files stay the phone's, shown
  there with "Change this on your phone."; the private journal, People and the mission log stay on
  the phone and don't show. Its commits pass the confidentiality guard with the phone's list, read
  once from a QR code the phone shows (Settings › Confidentiality guard › A second device,
  photographed with the camera app, the photo deleted once read); until then they wait. Its
  notifications are the vault pings' and the guard's, its widgets only show, and the AI stays off,
  as on a read-only device. A role still changes only by logging out and in, with a fresh copy.
- **Moves made elsewhere follow on the phone** (15.0's SD7): a note or a folder moved by the second
  device or a desktop, once pulled, has its links rewritten in the phone's notes and today's board,
  and what the phone's files name follows it (the echoes, the games, the Projects tab, the modes, the
  boards and the rest), as after a move made on the phone. A stop mid-way finishes at the next start.
- **The brain map** (15.0's BM; the owner's answers of 18 December): the notes tab's Map button,
  beside Search, shows the notes as points placed by meaning, the notes that say alike things side by
  side, in groups named from the folder most of their notes share (a project's group by the project)
  and the words their titles use most ("Garden · bed, raised"), worked out on the phone, the same
  each time, with no AI. A tap opens the note (beside the map on a wide window), touch and hold draws
  lines to its five closest notes and a small card (Open, and the five in one row), the note brought
  up above the card when it would hide it; a pinch zooms; the search field finds a note by its title
  and frames what it finds, the notes changed in the last 7 days stand out, and a chip per top folder
  shows or hides it. Daily notes (live or archived), the desktop's worklogs and the files of hidden
  folders (".claude/") aren't on it, private and People notes never are, and work notes only in Work
  mode (a note the mode hides never names a group). It is drawn from the search vectors already on
  the phone, kept until the index changes, and drawn again from where its notes were, so it stays
  recognisable and a zoom stays where it was left; a group with few links to the rest stays near the
  others instead of drifting off to the edge. A device that doesn't index has none.
- **The day's places** (15.0's EC; the owner's answers of 19 December, R38–R46): with Settings › Your
  day › Places turned on (off until you turn it on, asking for the precise location), writing on
  today's Daily page (the Add box, the + dialogs, Ideas and Notes) lets the phone look where it is,
  at most every 15 minutes, and add the city and neighbourhood to the day's note, each place once and
  in the order seen ("Marseille · Le Panier", then "Paris"), as a `places:` list in its frontmatter:
  names only, never a street, a number or coordinates, and in git's history for good. Nothing is
  recorded until "Home is here" set your home (kept encrypted on the phone, never in the vault), and
  never at home (about 300 m around it), in Work mode, on a day with the child, on a second or a
  read-only device, nor from a widget, the watch or a notification. Android's Geocoder, which names
  the place, sends the location to Google; the privacy ledger can't see it, and says so. Daily's
  header shows today's places (touch and hold one to remove it: that day's next looks leave it out),
  a daily note in the reader shows its own, and Wrapped has a Places card (each city once a day, the
  most days first); screen-share safe hides them all. Chat answers a question about your own time in
  a place the notes list ("what was I thinking in Tokyo?", "qu'est-ce que j'ai fait à Lyon ?",
  "Humeur à Tokyo ?") from the days spent there, the latest first, each day a source; any other
  question naming a place ("who's my dentist in Tokyo?", a trip to come, advice, an errand such as a
  booking, a price or what you spent, what you wrote or learned about a place), or a place whose days
  can't be read, searches your notes as before, even when it mentions your time there ("is the
  restaurant we ate at in Lyon open on Sundays?").
  Days like this leaves places out, and the weather card still asks only for an approximate location
  once the precise one is allowed.
- **Precise location on the Permissions page** (15.0's EC): its own row, asked with the approximate
  location as Android requires.

### Changed

- **Diagrams drawn in the note** (the owner's request and answers of 2026-12-26): a Mermaid block shows
  its diagram straight on the page, in the app's colours, light or dark, where it was a card to open. A
  tap opens it full screen, to zoom. The editor's live preview draws it too: while its block is being
  written, the last drawing that worked stays. A diagram too wide to be read scrolls sideways; one
  Mermaid can't read shows its code and why; words that couldn't be read on a box coloured by hand take
  a colour that can. Still the bundled Mermaid, offline; the pictures are kept in memory only.
- **The weather card, the sky filling it** (the owner's request and answer of 2026-12-26): the day's high
  first and larger, then the sky and the town, beside the system's own 3D picture of the sky, the watch's,
  on a large turning shape that runs off the card. An overcast day has a cloud and a word of its own where
  it read "Partly Cloudy", and snow falls from a cloud, on the watch too.
- **The Mood widget, one row and the whole check-in** (the owner's hand-off of 2026-12-21 and answers of
  2026-12-26): 4×1 instead of 4×2, the five faces each on a shape of its own, from red to green. A tap
  saves that face at once and opens the app's own check-in over the home screen: the energy, the words,
  the tags, a note. Leaving it halfway keeps what was picked, and Delete takes back a tap that slipped.
  The widget no longer counts the day's check-ins, nor asks the energy itself for ten minutes. A widget
  already on the home screen keeps its two rows until it is resized.
- **The whole day on the watch, without the mode switch** (the owner's hand-off of 2026-12-21 and answers
  of 2026-12-26): the Today tile's title is the forecast and the date, over six figures (tasks, habits,
  what's due, the last mood, the sleep, the steps) and what comes next, an event or a task. A tap still
  ticks a task there, and the mood's box opens the check-in. The app's Today page shows Daily's blocks in
  the phone's order: the forecast, mood & health with the HRV and the resting heart rate, the tasks, the
  habits, the timeline, the gratitude, the mantra and what's due; a block the mode hides on Daily is
  hidden there too. The mode no longer shows on the watch nor changes from it. The lines go from the
  phone to the watch near it, never through a cloud, and the forecast, the sleep and the steps are what
  the phone last read that day.
- **The search index reads faster** (15.0's BM): the first question after a start and a new brain map
  read the stored vectors about four times faster (each value read in place, the same floats to the
  bit, and nothing boxed on the way), and checking whether the index changed, the indexer's look at
  what needs embedding and a note's oldest passage now read a small index instead of every passage
  (database v37, created in place at the first start: every row, the chat history and the vectors
  kept).
- **The Mood Meter's words, yours** (15.0's MW; the owner's answers of 18 December): Settings › Moods
  lists each quadrant's six words. A tap renames one (past check-ins show the new word, and the
  patterns count both as one), replaces it (past check-ins keep the word they named, and the new
  word starts its own count) or puts the built-in word back. The words live in the vault,
  `10_Journal/data/config/mood_meter_words.json` beside the mood tags (only what differs from the
  built-in words), and reach the check-in sheet, the Mood tab, its patterns, the daily header and
  the watch, which offers the phone's words. A built-in word keeps its French noun for the AI; a
  typed one is read as typed.
- **A note's history follows its moves** (15.0's MV, the owner's R33): a note renamed or moved, here or
  by a desktop's `git mv`, keeps its first appearance, its last change and its commits, as git's rename
  detection finds them; the move itself doesn't make it "changed", nor does a frontmatter edit made
  with it (Inbox filing). Every "last changed" the app shows follows, Connections, Wrapped, Focus and
  the leave briefings included.
- **Meeting notes' names** (the owner's answer of 2026-12-18, after 15.0's MV check): a new meeting
  note, and a workshop's synthesis, leave out the characters Obsidian refuses in a name (`#`, `^`,
  `[`, `]`, `|`, `:` and the like), so "Sprint #12 review" makes "2026-12-18 Sprint 12 review" and
  the links to it work in Obsidian and follow a move. A note already named with a `#` still opens on a
  tap.
- **The app's own start-up profile** (15.0's CS; the owner's answers of 18 December): the app carries
  the code a cold start to Daily and its first screens (Mood, Habits) run, beside its libraries' own
  profiles: Android compiles it ahead of time (at install with the install script, else after the
  first start, in the phone's idle maintenance), and R8 lays the start's classes out first in the
  APK. A test module, `baselineprofile`, writes it by walking the logged-in app on the phone emulator
  and measures a cold start with and without it (the release how-to's step 1a); it brings the
  Baseline Profile Gradle plugin and Macrobenchmark 1.5.0 and UiAutomator 2.4.1, approved by the
  owner, none of them inside the app. On the emulator a cold start barely moves (an x86 image on a
  desktop processor). On the Fold, 14.1.0 started in 0.27 s once Android had compiled it overnight and in
  0.34 s right after an update: the profile gives that tenth of a second or less from the first start.
- **The install script installs each build's profile** (15.0's CS; the owner's answer of 18 December):
  `scripts/install-release.sh` installs the phone's and the watch's builds with the profile Android
  Studio writes beside each APK (the `.dm` in `<module>/release/baselineProfiles/`), so Android
  compiles the app at install instead of the first night after an update. Only the one the build's
  `output-metadata.json` lists for that very APK and the device's Android version goes, a zip holding
  ART's profile and nothing else; anything in doubt, or a profile Android refuses, and the APK goes
  alone, as before. A line then says what Android compiled.

### Fixed

- **Days like this over archived days** (15.0's DA; 14.1's audit, E2 and H14): Daily's block, a daily
  note's card and Chat's "days like today" read the daily notes archived under
  `90_Archives/91_Journal/` too, by their dated names (the live note first when a day has both), so
  an archived month no longer drops out or loses its day vectors, and its rows, cards and chips open
  the archived note. An archived daily note also shows its mood header in the reader, a game's
  history counts its archived days, and Chat labels an archived day "· Journal".
- **Settings › Reminders' lines** (found in 14.1's tablet check): the Reminders row says "monthly
  reports" where it still named the weekly review's "reviews" (gone in 14.1, Q88), and the evening
  check-in's description names the energy step it asks since 14.0 (MM4).
- **Archived daily notes in Wrapped and Focus** (15.0's MV, the owner's R34): a daily note archived
  under `90_Archives/91_Journal/` no longer counts as a note written or edited, as the live one never
  did.
- **Archived daily notes everywhere else** (15.0's DB, R23): a daily note archived under
  `90_Archives/91_Journal/` no longer comes back as a forgotten note in the echoes, an orphan in the
  vault's link check, an overdue action in Due today, a card on a board, a meeting, or a note linked
  to an objective: each now leaves it out as it did a daily note in the journal. The vault rules still
  check it as any note, as the vault's own linter does.
- **Renaming a picture** (15.0's MV): renaming a file that isn't a note no longer adds ".md" to the
  name typed (a photo renamed "sunset.png" became "sunset.png.md").
- **Links to a heading** (15.0's MV): `[[Note#Heading]]` opens the note instead of saying it wasn't
  found, and a link to a heading of the note already open (`[[#Heading]]`) no longer reports one. A
  note whose name holds a `#` ("Sprint #12 review") still opens by its whole name, and a link to one
  of its headings opens it too.
- **One Timeline line per game session** (the owner's report of 2026-12-18): two sessions of a game
  on one day made one line, at the first start, with every session's time added up. Each session now
  has its own line with its own timer; sessions less than 15 minutes apart make one line, the break
  left out. A game only a console measured gets a line per sync. What the consoles measured still
  makes the game's hours, Life Stats' Gaming card and the widget's figures, as before; notes already
  written keep their lines.
- **The sync digest's reports** (found in 15.0's review): a report renamed inside a project's
  `Claude/Reports/` no longer shows again as a new report; one moved in from elsewhere still does.
- **Tidy names** (15.0's TN; 14.1's H11 and H12): a habit's title is kept without the spaces around
  it, so the two titles saved with a trailing space show without it at once and lose it in the vault
  at the next habit save. Where a chore shows away from its room's list (the Chores widget, the
  chores reminder on the phone and the watch), a name that a chore of another room shares carries its
  room: "Vacuum · Kitchen".
- **Changed files after a sync** (found in 15.0's emulator check): after a refused push the page asks
  for a sync on Daily; coming back to it, through the tabs or Back, it showed the files it listed
  before that sync until it was opened again. It now reads the list again each time it comes back on
  screen.
- **A login to another vault starts clean** (found in 15.0's SD8 check): after a login that changes the
  vault or the device's role, Daily's "From your last sync" described the old vault until a pull
  brought changes, and the vault pings kept what they had announced from it. Both start over now, as
  do the file dates kept in memory, and a second device's pages read the mission log's folder from the
  new copy.
- **Push now on a second device** (found in 15.0's SD8 check): Settings › Changed files' Push now did
  nothing there, though a second device pushes its own changes. It pushes now; the read-only device
  still refuses.
- **A second device's held changes are said** (found in 15.0's SD8 check; the owner's answer of
  2026-12-19): before it reads its phone's confidentiality list, a second device keeps its changes,
  but only the guard's page said so, and Changed files blamed a protected name or a secret. The
  guard's notice now says "Waiting for your phone's list: your changes stay on this device" (a tap
  opens the confidentiality guard, where the phone's code is photographed) and leaves once the list
  is read; Changed files and the guard's page say the same (its first card said "Nothing held"). A
  change in a place only the phone writes is said too, its notice opening Changed files.
- **A fresh copy starts with a clean guard** (found in 15.0's SD8 check): after a login that replaces
  the device's copy of the vault, the confidentiality guard's page and notice kept saying the old
  copy's changes were held. They go with it now. And a second device waits for its phone's list again:
  the list read from another vault's phone let its changes out in the new one, whose names it had
  never checked. The names it brought stay protected; what it allowed doesn't.
- **A habit repeated every few days stays once ticked** (15.0, the owner's answer of 2026-12-26): ticking
  one set to "every N days" took it off today's list and out of the count, on the Habits page, the
  widget, the watch and Life Stats ("0/5 done today" became "0/4"). It stays, ticked, until midnight,
  as the other habits do, and a slip can be unticked from there; then it waits for its next day.
- **The guard's page on a second device** (found in 15.0's SD8 check): a held note offered "Move to
  private", which only the phone can do; the page now names what works there, editing or allowing. Its
  two buttons are readable on the red, and the phone's code no longer covers its own title and
  instructions on a nearly square screen such as the open Fold.
- **A tab always answers** (the owner's answer of 2026-12-26): on a Settings page opened from Daily, a tap
  on Daily did nothing, and coming back to Daily from another tab showed that page again; so did a
  widget's or a notice's "open Daily". Daily shows Daily now, and a tap on the tab you're in goes back to
  its first page: Projects to its list, Repo to the vault's top folder with its note, map or search closed.
  Between the other tabs, each still comes back as you left it.
- **A notice opens its own page** (found in 15.0's review): with a meeting's prep still open, the next
  meeting's reminder showed the first one's again. The Log tile showed the log without its new entry, a
  second error shared to the app the first one's page, another game's map the one opened before. Each now
  opens on what it was asked for, and a note opened from anywhere is never under a page Repo was left on.
- **What you started outlives its page**: a tab now closes what was opened over Daily, so an evidence
  report, a handover, a leave briefing, a conflict being resolved, a Repair or a note moving to the private
  journal finishes on its own, and a line says so for the documents. A hand-off being typed is there again
  when the composer opens from the same place, until it's sent.
- **The Work tile follows a change later in the day** (found in 15.0's review): a meeting added, moved or
  cancelled after the next one reached the watch's tile only when something else redrew it, so it could
  announce the old one.
- **Code blocks in the editor** (found while checking the diagrams drawn in a note): the text between two
  code blocks was coloured as code, and a script's "# comment" as a heading. A block is now read as the
  reader reads it, from its opening fence to its closing one.
- **No day to close on leave** (the owner's report of 2026-12-21): Daily's "Close the day" banner came
  up on a work day of a leave. It stays away for the whole leave, typed in Settings › Modes or brought
  by the calendar, first and last day included, and goes at once when a leave is added.

### Notes

- Room goes from version 36 to 38 in place, the chat history and the search vectors kept: v37 adds an
  index on the vectors, v38 the day's places on the board.
- One new library in the app, approved by the owner: ZXing core 3.5.4 (pure Java), for the
  confidentiality list's QR code. The start-up profile's generator is a test module of its own
  (`:baselineprofile`: the Baseline Profile plugin and Macrobenchmark 1.5.0, UiAutomator 2.4.1); none of
  it ships.
- One new permission, the precise location, asked only once the day's places are switched on.
- New persisted keys: `vault_pings`, `places`, `places_last_look` and `places_removed` in the settings;
  the `vault_pings` work; in the vault, `10_Journal/data/config/mood_meter_words.json` (the Meter's
  words) and `10_Journal/data/devices/` (a second device's habit ticks and chores, a folder each).
  Retired: `mood_widget_energy`, with the widget's energy row.
- The phone and the watch can be updated in either order: a 14.1 watch keeps its Today and its mode
  switch, which the phone still answers, and a 15.0 watch shows what a 14.1 phone sends.
- A second device may write in the real vault only once the phone runs 15.0.

## [14.1.0] — 2026-12-17

The rest of the watch companion (RFC-010 in the vault), from the owner's answers of 17 December
(`documentation/plans/2026-12-17-14.1-the-rest-of-the-watch.md`, Q48–Q91): the Today, Session, Work
and Vitals tiles, the app's Today and Session pages, the session's timer and Ongoing Activity, the
watch's own notifications, which retire 13.7's watch card, and Orbit rearranged after the Pixel
Watch's Active face. Voice from the watch is dropped (Q60), and with it the Capture screen. On the
phone, the vault's hand-offs: the weekly review goes and the monthly reports stay, what moves my mood
counts check-ins on the Mood Meter, lookalike console titles are held back and a page can say "Not a
game", and the personal monthly report goes beside last month's.

### Added

- **Every mood tag on the watch** (Q66): the phone's state carries the whole tag book, by category
  (Activities, People, Places) and most used first, so a check-in logged on the watch no longer needs
  its tags added on the phone afterwards. Up to 60 tags travel; a tag over 64 characters stays on the
  phone. A 14.0 watch keeps its six.
- **The watch's own notifications** (WO7, Q53–Q59): with 14.1's watch app allowed to post, the
  evening check-in, "Still playing?", Focus done and Settings › Reminders' reminders (the private vault,
  chores & habits, the monthly reports, meeting prep and the 1:1, the last two in Work
  mode only) come from the watch app itself, their buttons on the wrist: the check-in's five faces, then
  its energy (the line to type stays on the phone), Keep playing and Stop, Focus done's Log it, a habit
  ticked from the chores reminder. A tap counts at once, the phone near or not, and reaches the phone when
  it's back; the check-in and the reminders last until the phone's midnight, "Still playing?" until its
  answer is due. Clearing one on either side clears the other. While the watch posts them, the phone
  keeps its copies, and its Focus and game Live Updates, off the wrist; the phone's switches and Shows in
  decide both. A 14.0 watch, or one whose notifications are off, keeps getting the phone's.
- **What waits, said on the watch** (WO8): a check-in logged on the watch shows as today's last on the
  Mood tile and page, marked until the phone has it, and both say "Phone away" as the other tiles do. A
  tap the phone refused is said once, "Not done on the phone: the task", until the next tap or for an
  hour; a tap too new for the phone app waits with "Update the phone app".
- **The running session on the watch** (WO3c, Q23): a Focus or game session running on the phone
  shows on the watch as an ongoing activity, its icon on the face and its timer in the notification
  list ("Focus · 28:43" counting down, the game counting up), until Focus ends or "Still playing?"
  goes unanswered; a tap opens the watch app. It needs the watch app's notification permission.
- **The Session complication** (Q80), for faces other than Orbit: the running session's timer
  ("0:42", Focus first when both run), which the face moves on by itself, else a Start shortcut that
  opens the watch app.
- **Four watch tiles** (WO3b, Q32, Q86): **Today** (the tasks and habits with their rings, the next
  task, ticked with a tap, and the mode on the edge button, moved to the next with a tap), **Session**
  (Focus 25 · 50 · 90 and the game to play again; while one runs, its timer, which the tile moves on by
  itself, with Stop; "Still playing?" with Keep playing on the edge button and Stop above it),
  **Work** (the next meeting and the next action, in Work mode only) and **Vitals** (last night's
  sleep, today's steps, read "at 14:20" once over an hour old, and the recovery verdict). A tap shows
  done at once with a small clock until the phone answers (Q48); with the phone away the tiles say
  "Phone away · 14:20 · 2 waiting". A read-only phone shows everything and offers no tap; Work and
  Vitals say why when the phone sends nothing (outside Work mode, screen-share safe).
- **The watch app's pages** (WO5, Q52): the app opens on **Today** with **Mood** and **Session** a
  swipe away, the page dots showing as it opens and while paging. Today: the mode button (a tap moves to
  the next mode, named under it), today's tasks (open first, ticked with a tap) and habits (a measurable
  one opens a number page stepping by the phone's own step, "1,500 / 2,000 ml", Save sending the number;
  with a 14.0 phone it ticks as before; one the phone counts itself shows, never ticked). Session: the
  running sessions with their timers to the second, Stop, and Keep playing while "Still playing?" asks;
  otherwise Focus 25 · 50 · 90 and the game to play again. Mood: the faces and today's last check-in; a
  face takes the screen with its steps, and the pages come back once it's saved. A tap shows at once,
  marked until the phone answers. The Tasks, Habits, Vitals and Meeting complications open Today, the
  Session complication opens Session, and the Mood complication still starts a check-in. The first time
  14.1's watch app opens, it asks to post notifications. The timers pause while the watch is in
  always-on.

### Changed

- **Orbit shows the Pixel Watch's Active infos, where Active shows them** (Q70–Q82): the shapes
  stay, the infos move. The clover keeps the mood and the top circle the tasks; the scallop shows
  the heart rate, the squircle the habits (now with a ring), and the lower circle the weather, which
  the face draws from the watch's own weather (no permission; "--" until the watch knows where it
  is). Zone minutes, steps, distance and sleep run along the edge at Active's sizes, each with its
  icon, its value and its gauge; the date sits at 12 o'clock and the battery at 3, both drawn by the
  face, and 6 o'clock stays free for the watch's own session and notification icons. Always-on shows everything as it is when active; only the time changes, its pill a line and
  its digits lighter. The next meeting and the running session leave Orbit; their complications
  stay for other faces. **After installing, pick Orbit's slots again, or add Orbit afresh:** a face
  keeps its picks by slot, so an Orbit from 14.0 shows its old picks in the new places, and zone
  minutes and distance have no default: they are chosen in the face's editor.
- **The sleep complication shows the time alone** (Q81): "7h12", without "Sleep"; the moon beside it
  says it, and TalkBack still reads "Slept 7 hours 12 minutes last night".
- **13.7's watch mood card is retired** (Q8): the watch now asks the evening check-in itself, and the
  Mood tile and complication log a mood at any time. Settings › Reminders loses the Watch mood card
  and its times. At 14.1's first start, the card's daily jobs, its notification and its channel go; a
  face still waiting on the card is logged with the tags picked, as the card would have at its end;
  then its settings, Shows in included, are forgotten.

- **What moves my mood counts check-ins on the Mood Meter** (Q89): the Meter's bars, the words you
  named and Tags by quadrant now count each check-in by its own quadrant, as Wrapped and the Mood tab
  do, instead of each day once by its most frequent quadrant. Tags by quadrant waits for 14 check-ins
  with a quadrant that have the tag and 14 that don't; its interval resamples whole days, since a day's
  check-ins share their mood and often the tag, so a lean seen on a few busy days isn't read as clear.
- **The personal monthly report goes beside last month's** (Q91): written in the folder where the
  newest earlier personal report now is (found by its name, up to two years back, an archived one left
  out), `00_Inbox` when there is none; a report already there, or moved after it was written, is never
  written again.
- **A console title that looks like a page is asked about, both ways** (Q90): the syncs hold back a
  title that is a page's name with a platform mark ("(PC)", "PS4 & PS5", "for Windows 10"…), or a
  longer or shorter name of one ("Glass Tower Online" beside a "Glass Tower" page the sync made, and
  the other way round), and one that looks like a page made earlier in the same sync. Each waits in the
  fold's "Looks like…?". A game page made for a title that isn't a game (a hub, a launcher, an app) has
  **Not a game** in its menu: the page's console titles are hidden from Games, then the page is deleted
  (its own picture and folder too); its sessions stay as they were.

- **The evening check-in and the Mood widget say your words for the faces** (S-F4): the check-in's
  buttons, on the phone and on the watch, its steps' titles and the widget's energy question use the
  words set in Settings › Moods; with the default words the third button reads "Bad" where it read
  "Hard". What the check-in writes keeps the app's own labels.

### Removed

- **The weekly review** (Q83, Q88): the nightly note in `10_Journal/Weekly/`, Daily's "Plan your week"
  banner, "Ask Coach about this week" and the weekly notification. A week was written only after its
  Sunday, so during week 51 the phone showed week 50's, and it said too much; the monthly reports
  stay, with their notification (Settings › Reminders › Monthly reports). The notes already written
  stay as plain notes.

### Fixed

- **The 23:50 burn no longer writes an archived daily note back** (Q67): Room keeps every board it
  ever held, and the burn wrote each one whose note was missing from `10_Journal/`. On 15 December it
  wrote 18–31 October back beside their archived copies. An earlier day is now caught up only within
  7 days, and only when no note of its name is anywhere in the vault (a desktop worklog or a mirrored
  file of that date doesn't count: only a note of the owner's own). The copies written on
  15 December can be deleted once 14.1 is installed. The burn's nightly sync stays, written down as
  settled decision #6's one exception (Q69).
- **The watch, found in 14.1's review:** a Start tapped once a Focus or a game is over by time (its end
  passed, a "Still playing?" left unanswered) acts at once, as the Start shown then says, and the phone
  ends the old session first, as its own step would; the app's pages show "Not done on the phone: …" as
  the tiles do; a second Stop on the session's notification, while the first waits for the phone, is
  not sent again (the phone refused it, and every tile said so for an hour).
- **A measurable habit ticked from the Habits widget earns its full XP**: 30 at its target, as on the
  Habits screen, instead of the partial day's 10.

### Notes

- No Room change (still version 36) and no new library: every lockfile stays as 14.0 left it. The
  watch app declares `POST_NOTIFICATIONS` (Q24) and asks for it once, the first time it opens
  without it.
- New persisted keys: the bridge's `habit_value` and `prompt` kinds; the prompts' kinds (`checkin`,
  `still_playing`, `focus_done`, `vault_reminder`, `chores`, `reviews`, `meeting_prep`,
  `one_on_one`); the recovery levels (`below`, `usual`, `better`); the phone's store
  `watch_prompts`; on the watch, the preferences `tile_taps`, `watch_app`, `watch_link` and
  `watch_notices`, and the notification channels `session`, `checkin`, `still_playing`, `focus_done`
  and `reminders`. Retired: `weekly_review_written`, the `weekly_review` screen key (it leads
  nowhere) and 13.7's watch card's settings, forgotten once nothing of the card is left.
- Either side can be updated first: a 14.0 watch keeps getting the phone's copies of its
  notifications, and a kind a 14.0 phone can't read (a habit's number) waits on the watch, which says
  "Update the phone app".
- Checked on the emulators: the gates, the debug builds of both apps, then the minified release
  builds (the watch app opened and its five tiles added, the phone's screens opened through their
  links, no crash).

## [14.0.0] — 2026-12-13

The Mood Meter, and the first part of the Wear OS companion, from the owner's answers of 12 December
(`documentation/plans/2026-12-12-14.0-the-mood-meter-and-the-watch.md`, Q1–Q36): every check-in can
say its energy and how it felt, everywhere a mood shows reads it, and the watch logs a mood with a
tap. The watch's other tiles, its Today and Session screens, voice and its own notifications come in
14.1 (Q36).

**Don't go back to 13.7 after installing 14.0.** 13.7 keeps no field it doesn't know: a 13.7 rewrite
of a day (a fix, a delete, a new check-in) drops that day's energies, quadrants and words. The
database also moves to v36.

### Added

- **The Mood Meter on every check-in:** after the face, one step a page, each one skippable, Save on
  every page:
  - its energy (Low, Medium, High);
  - which is closer, only when the face and the energy sit in between (Charged, Calm, Tense, Drained);
  - the quadrant's words (six each, built in);
  - then the tags and the note, as before.
  - The sheet takes the quadrant's colour once it's known. Fixing a check-in opens the same steps.
- **The quick logs ask the energy:**
  - The evening check-in: after the face, "And your energy?" with Low, Medium and High. Tapping the
    text skips to the line.
  - The Mood widget: after a face, "How's your energy?" for ten minutes, with a Skip chip.
- **Everywhere a mood shows:**
  - The Mood tab's rows take the quadrant's tone and read "Calm · Low energy" with the words.
  - Daily's header (and a daily note in the reader): the halo in the day's quadrant, the top words
    beside the top tags.
  - Wrapped: a Mood Meter card after the mood card.
  - The weekly review lists the quadrants of the week's check-ins; Ask Coach and Days like this read
    them too (in French, as every AI answer).
- **What moves my mood**, on the Mood tab: energy through the day, the quadrant mix by week or by
  month, the tags that lean to a quadrant, the words you named most.
- **The watch companion, first part** (a Wear OS app for the watch paired with this phone, signed with
  the same key; RFC-010 in the vault):
  - The Mood tile: five faces. A tap saves the check-in at once, then the Mood screen asks the
    energy, which is closer, the words and the tags, each skippable.
  - A tap made while the phone is away is kept on the watch and sent, in order, when the phone is
    back; the watch retries on its own until the phone answers.
  - Complications for any watch face: the last mood (a tap opens the Mood screen; a "+" before
    the day's first check-in), today's tasks and habits as progress ("3/7", "2/5"), last night's
    sleep, and the next meeting (Work mode only). A day the phone hasn't sent yet shows nothing,
    never yesterday's numbers.
  - A watch face of its own, Orbit, installed beside the watch app as a third APK: the time in a
    pill that hugs it and eight complication slots, the app's mood, tasks, habits, sleep and next
    meeting first, then the steps, the battery and the heart rate (the running session's timer takes
    that slot in 14.1). Nothing on it touches anything else, and a tap always reaches one slot.
    Three palettes to pick in the watch's face editor: lime, coral and lavender. Always-on, every
    shape becomes a fine line, with no fills, and the numbers stay.
  - The phone and the watch talk only while they're near each other, never through a cloud. The
    watch never receives the private journal, People or a note's text; a read-only phone says so
    on the watch and takes nothing.
- **Installing the signed builds:** `scripts/install-release.sh` puts the phone's build, the watch's
  build and the watch face on the right devices, after checking each one's key and version (the
  release how-to's step 3a); a watch gets its build first, then the face.

### Changed

- A day file written by a desktop tool with `null` for a list (tags, words) reads as empty instead of
  making the day unreadable.

### Fixed

- A mode chosen by hand (the tile, the app) ends when the modes file says it should, even when the
  vault changed the rules after the app loaded them: the end is worked out from the file, not from
  the copy in memory.

### Notes

- Room moves from version 35 to 36 in place (the moods' `energy`, `quadrant` and `feelings`): the
  chat history and the vectors stay. New persisted keys: those three fields in the mood files, the
  quadrants (`charged`, `calm`, `tense`, `drained`) and energies (`low`, `medium`, `high`), the
  bridge's message types, the stores `mood_widget_energy`, `watch_bridge` and `watch_bridge_sent`,
  the notification channel `evening_checkin_next`.
- The phone app gains Play services' Wearable library (20.0.1) and one exported service, which only
  Play services can call, with messages from the watch app alone (same application id, same key).
  The watch app's and the face's libraries were approved with RFC-010 (settled decision #9).
- The 13.7 watch mood card stays until 14.1, where the watch's own notifications replace it.
- 13.7.1 is released with this version, without an APK of its own.
- Checked on a Wear OS 7.1 emulator: the Mood tile and screen, the five complications on the face,
  its three palettes and ambient mode. Then on the devices: the signed builds on the Fold and the
  watch (a tap on the watch shows on the phone's Mood tab and comes back on the face; a tap made
  with the phone's Bluetooth off arrives at its time once it's back), and the debug build on the
  tablet over 13.7.0 (the database moves in place; a read-only sync brings the watch's check-in to
  Daily and the Mood tab).

## [13.7.1] — 2026-12-12

A copy fix from 13.7's read-only check on the tablet.

### Fixed

- **Changed files on a read-only device:** its line no longer names *Push now*, which a read-only
  device doesn't have, and the empty list no longer says the device saved anything.

## [13.7.0] — 2026-12-12

The last release before v14 and the Wear OS companion, from the owner's answers of 12 December
(`documentation/plans/2026-12-12-13.7-the-last-of-v13.md`, A1–A15): the faster encoder, the watch's
mood card, the Now playing widget redrawn, New game, custody for several children, what each mode
shows on Daily, TalkBack's single choices and three small fixes. The Mood Meter moves to v14, with the
watch's Mood tile.

### Added

- **The watch's mood card (WC):** a quiet notification that the watch mirrors, with the five faces.
  - A face opens the six tags used most, then Save. Skip logs the face alone.
  - Shown from 08:00 and taken away at 22:00. Each check-in posts it again, quietly, wherever the
    check-in came from.
  - Off by default: Settings › Reminders › Watch mood card holds both times and Shows in.
  - Swiped away, it stays away until a check-in made elsewhere, the next morning or a settings
    change. A face waiting on it is logged first. It comes and goes as the mode changes.
  - The phone shows the same card. Nothing is posted on a read-only device.
- **New game (NG):** the Games tab's + asks a title, a kind (Other by default) and Backlog, Next or
  Playing. It writes the page from the kind's template (in `99_System/Templates`, else Other's, else
  a built-in shape) in a folder of its own beside the other pages, then opens it.
  - A page named exactly like the title is offered instead. A place already taken refuses and
    offers what is there.
  - A title like another game's (a sequel, "<game> 2" beside "<game>") asks "Looks like … Create
    anyway?" first.
  - The empty tab offers New game too. The first page goes to `Games/<Key>/<Key>.md`.
  - Nothing is offered on a read-only device.
- **Custody for several children (CV):** Settings › Modes › Shared custody holds one or more children.
  - Each child has a rhythm of 7 to 28 nights, from a 14-night preset (every other week, 2-2-3,
    2-2-5-5, every other weekend) or ticked night by night. Each also has a handover time (the
    workday's end unless set) and its own days off the rhythm.
  - A child is home when any child's rhythm says so. The modes switch at each child's handover time.
  - A habit can follow one child only. Children have neutral ids, so a habit kept to a child says
    nothing about who it is.
  - A 13.6 device reads the first child only: an every-other-week rhythm as before, with the
    handover at the workday's end. Any other rhythm reads there as not set yet, never in the wrong
    weeks.
- **Shows in for each Daily block and for Focus (OH):** in Settings › Daily screen.
  - A block hidden in the current mode leaves Daily, wherever it sits.
  - Focus hidden in the current mode leaves the + menu, and the tile says "Not in <mode>". A running
    session can still be stopped.
  - The settings search finds both.

### Changed

- **The encoder reads each passage at its real length (K1, SB1).** The same model is exported with a
  variable input length, so a passage of about 100 tokens no longer pays for 256.
  - The vectors don't change (lowest cosine 0.9999999 over 1,366 passages, the same top 5 in 100
    searches out of 100), so nothing is re-indexed.
  - About 1.6× faster on the Mac. The smaller int8 model waits.
- **The Now playing widget, redrawn (NP).**
  - At 2×2 the cover fills the widget. From 4×2 it stands at full height beside the text. From three
    rows high, the figures, the awards and Up next join it.
  - A live clock shows the session's time. While playing, it also shows the pinned build and the
    play earlier today. Otherwise it shows the last day played and how long.
  - It shows today, this week and the hours, then the trophies' or achievements' bar, then the Next
    group's first game.
  - Round play and stop buttons. The widget resizes vertically. Every figure comes from the vault's
    files, never the network.
- **Off hides more by default (OH):** the Feeds block, the Toolkit chip and Focus. This is applied
  once, so any later choice stays.
- **Two game kinds named by genre (GN):** Co-op roguelike (`co-op-roguelike`) and Collectathon
  (`collectathon`). A page with an old key reads as the new kind. The vault's pages and templates move
  to the new keys.
- **TalkBack (TB): every single choice says it is one among others.** This covers Evidence's period and
  scope, Chat's tabs, Habits' view, the mode icon picker, Settings' segmented choices, the share
  screen's modes, the sync conflict's choices, and the custody and habit pages. A guard test keeps it
  so.

### Fixed

- **Days like this under the reader (F1):** a past daily note with no writing of its own said nothing
  was indexed yet. It now says nothing was recorded that day.
- **A second copy of the app (F2):** after a widget or a notification opened the app, the launcher
  icon stacked a second copy on its task. The icon now brings the task back as it was.
- The ProGuard rules say `DailyHealthMetrics` is a kotlinx class. Its keep rule stays as a safety net
  (F3).

## [13.6.0] — 2026-12-02

Games v2, the small fixes, Days like this and work & modes: the pending items of 28 November
(`documentation/plans/2026-11-28-13.4-the-pending-items.md`) in the owner's order, built in one day,
with 13.5's two skipped reviews and their fixes. K1, the smaller embedder (SB1–SB3), waits: its export
needs tools this Mac lacks, and its gate is a measurement on the Fold.

### Added

- **Builds & guides on a game's page (GV1, GV2):**
  - A card groups the notes of the game folder's Builds, Bosses, Quests and Guides subfolders, each
    with its one-line idea. A tap opens the note.
  - New build, New boss, New quest and New guide fill in the vault's templates (`T_Build`, `T_Boss`,
    `T_Quest`, `T_Guide` in `99_System/Templates`, else a built-in shape) into that subfolder. A note
    is never overwritten.
  - Each build on the card has a pin. The pinned build (`game_build`) shows on the session's
    notification and on the Games tab's Now playing card.
- **Gaming in the stats (GV3):**
  - A Gaming card, last in Life Stats: hours this week and this month, 12 weekly bars, the top 3
    games, and the trophies and achievements earned.
  - Honest insights compares sleep the night after and the day's mood on gaming days (30 minutes of
    play or more) with days without play, under the usual rules (nothing below 14 paired days), and
    only with at least 7 gaming days and 7 days without play.
  - A `## 🎮 Jeux` section in the weekly note, after sleep, and at the end of the personal monthly
    report.
- **A Now playing widget (GV4),** from 2×2 to 4×2. While a session runs: its cover, "Since 21:05",
  Stop, and Keep playing when asked. Otherwise the game played last, its hours and Start. The cover
  comes from the phone's cache only.
- **"Started earlier" (GV5):** for 15 minutes after a session starts at once (from the app, the
  tile or the widget), its notification offers to move the start 10, 20 or 30 minutes back.
- **Days like this (SB4):**
  - A Daily block lists up to 5 past days most like today: the date, the mood and one line. A tap
    opens that day's note. Only days close enough count, so fewer may show. The block stays hidden
    until today has a check-in, a written line or a game, and while no day is close enough. It
    arrives in the "More today" fold, and computes nothing and loads no model until it shows.
  - A daily note in the reader lists the days like it, after its text. A tap opens that day's note,
    so you can hop from day to day.
  - Chat answers "days like today", in French or English, from those days.
  - Each day is one document: its own writing, mood and tags (never the People tags), sleep and
    steps, and the games. Days are embedded on the phone after the notes, into a table no note search
    reads. Private notes count only while their AI switch is on and the journal is open.
  - Room goes to v35 with an in-place migration (`day_vectors`); the chat history and the notes'
    vectors are kept.
- **A weekly security watch (WM1):**
  - A watchlist in the vault, `99_System/Security watchlist.md`: one `ecosystem: name` per line,
    with an optional version.
  - Once a week, one osv.dev query per package, shown in the privacy ledger as Security watch. The
    week's first run that reaches osv.dev writes the note, normally Monday at 10:00.
  - The note, `Security watch/<yyyy>-W<ww>.md` in the first work folder (the inbox without work
    folders), is in French: each advisory linked to osv.dev, its severity, and the affected and fixed
    versions.
  - Its notification shows in Work mode only, when an advisory was found or a package couldn't be
    checked. The work report counts the advisories.
- **Widgets per mode (WM2):** Settings › Navigation › Widgets chooses the modes each widget shows
  in, except the Toolkit widget, which still shows in Work mode only. A hidden widget shows the
  mode's emblem and name and no data; a tap opens the app. Widgets follow the mode whether the app
  is open or closed.
- **Notifications per mode (WM3):** Settings › Reminders gains "Shows in" buttons for the evening
  check-in, the private vault reminder, chores & habits, the reviews, Focus done and "Still
  playing?". Focus done shows in Work and Personal by default. A hidden "Still playing?" isn't asked,
  and the session runs on.
- **Changed files (WM4):** Settings › Vault & device › Changed files lists what isn't on GitHub yet.
  Each file shows when it was saved, and a tap shows a text file's diff (up to 256 KB). An encrypted
  note only says it changed; a work file outside Work mode, or any file while the screen is shared,
  shows only its path. Push now sends them; the page itself makes no network call.
- **Older history (SM1):** Settings › Health Connect can allow Health Connect's older history
  (`READ_HEALTH_DATA_HISTORY`, approved by the owner) where the phone offers it. The row says why
  when it can't. Connecting Health Connect asks for it too. Declining it, or the recovery figures,
  still connects: the page says "Connected, without some permissions" and reads today's figures at
  once.

### Changed

- **Dropped images are resized (SM4):** an image dropped on a note becomes a JPEG at quality 85,
  at most 1,600 px on its longest side. An image with transparency becomes a PNG instead, resized
  the same way. The original bytes are kept when the result isn't at least 10 % smaller, and for
  GIFs, animations, small files and vector images.
- **The Mode tile shows each mode's chosen icon (SM5).**
- **Health Connect is read on screen only (SM1):** with the app in the background, the readers use
  the vault's health files.
- **The file list's swipe (SM2)** uses the newer API. The compiler shows no warning.
- CI uses setup-java v5.

### Fixed

- **"Health history refused" (SM1):** Health Connect refuses background reads. A sync that ended
  after the app left the screen could write zeros over today's health file; a refused read now
  writes nothing.
- **13.5's Mood pages, after the two reviews the release skipped (the numbers, the screens):**
  - A mood row's order no longer follows the phone's time zone (a trip rewrote every row; a time in a
    spring-forward hour moved). The first start rewrites each day's rows in the app once; the vault's
    mood files are untouched.
  - A day whose mood file is gone from the vault leaves the app, never while a pull is under way; a
    blank or unreadable file keeps its day.
  - The week card says when last week is the side with too few days.
  - The Mood tab keeps its chosen day, its calendar, the highlighted tag and an open sheet (with its draft)
    when the system ends the app in the background.
  - An Edit sheet stays closed while screen-share safe hides the page, and comes back after.
  - A tag on the day card scrolls the calendar into view, like the patterns' tags.
  - A check-in sheet opened before midnight keeps asking about now.
  - TalkBack: each face is one radio button with its words; the time chip says it changes the time; the
    sheet's title is a heading; Month | Year, 3 · 6 · 12 months and the tag category read as radio buttons.

- A file dropped on a note that can't be read is skipped, and the others still land: it crashed the
  app.

## [13.5.0] — 2026-11-29

The Mood pages rebuilt, and game favorites: the owner's two hand-offs of 29 November, from the
interview the same morning, planned in `documentation/plans/2026-11-29-13.5-mood-and-favorites.md`.

### Added

- **Game favorites (FV1–FV12):**
  - Any game can be a favorite. A heart sits in its page's top bar, and a long-press on its cover
    or tile on the Games tab stars or unstars it at once, with an Undo. TalkBack offers "Add to
    favorites" and "Remove from favorites".
  - It is stored in the page as `game_favorite: true`. Unstarring removes the key, and `false`
    reads as no key.
  - A Favorites carousel, between Next and the Backlog, holds the starred Backlog games: last
    played first, then A to Z. A starred game in Playing, Next or Done stays there, with a heart at
    its cover's top-left.
  - The game pickers (Start a session, Link to a page, the share screen's "Add the map to", a
    shared picture's "Picture for") list the game played last, then Playing, Next, the favorites,
    and the rest A to Z.
- **The Mood tab rebuilt (MD1–MD12):** one page titled Mood, with "N today · <average>" in its
  header.
  - A week strip of day faces opens in place into the month and the year. Each day is coloured
    against the usual day (the 90 days before it): better, usual or lower. A dot marks a day that
    held a 1 or a 2.
  - The chosen day's card. Today's "How are you right now?" faces open the check-in sheet with that
    face picked; a past day offers "Add a check-in to <day>".
  - Its check-ins on two lines, newest first: the time, the face and its word, then what · who ·
    where in the category colours, and the note. A tap fixes the face, tags and note; a swipe
    deletes; both offer an Undo.
  - "What moves my mood": through the day, the tags (activities and places, never people), month
    by month, this week against last week, and the check-in streak. It covers 3, 6 or 12 months (6
    by default) and follows the Honest insights rules: 14 days with and 14 without, a 95 %
    interval, "Can't tell" when it crosses zero.
  - From 840 dp, the calendar and the patterns on the left, the day on the right.
  - Pull to refresh starts a sync. A read-only device reads everything, with no faces row, no
    editing and no swipe.
- **Settings › Moods (MD13, MD14):** rename and merge a tag; map an old tag name from the history
  to today's tag, or bring it back; each tag's uses and days; badges in their category colours; the
  faces on their mood colours; and the owner's own words for the five scores, kept on the phone
  with the faces.
- **An id per check-in (MD5):** each entry of a day's mood file gets a short `id`; older entries
  get theirs when their day is next written. Same-minute check-ins no longer merge or replace each
  other. Room goes to v34 with an in-place migration of the moods table, refilled from the vault at
  the next start; the chat history and the vectors are kept.
- `aliases` in `mood_tags.json` (old name → tag): chains resolve, a cycle is refused, and an older
  version still reads `tags`.

### Changed

- **The Backlog starts folded (FV10–FV12):** its big heading "Backlog · N" with a chevron opens
  it. It stays open while the app runs and folds again at a fresh start; "Fold the backlog" after
  its last cover folds it back. Its order is unchanged.
- **One average, each day first, everywhere (MD16):** the tab, Daily and Life Stats. Life Stats'
  "7-day" and "30-day" figures cover 7 and 30 days; they covered 8 and 31.
- **The same mood pieces everywhere (MD15):** one "no check-in" mark instead of 😐, the same tag
  look, and gaps in the 7-day line instead of a dive to the worst face. A tap on Daily's mood face
  opens the tab, and the reader's mood header shows on daily notes only.
- **Screen-share safe (MD18)** also hides the reader's mood header and Wrapped's mood and "Sleep
  and steps" cards.
- A new install's starter tags have one place fewer.
- The RPG "Tag rules" text no longer says mood tags earn XP (MD20). XP is unchanged.

### Fixed

- **The check-in sheet (MD17):** no face is picked until one is tapped, and Save waits for it. The
  time is taken at Save, future times are refused, the app's own date and time pickers are used,
  and TalkBack names the picked face.

### Removed

- The sheet's frontmatter write to `10_Journal/diary/<date>.md`, a folder that never existed
  (MD19), with the test that pinned it.

## [13.4.0] — 2026-11-28

The Games, bulletproof and in pictures; a Feeds tab; Settings rebuilt by topic, with a search. The
owner's interviews of 27 and 28 November, planned in
`documentation/plans/2026-11-27-13.4-games-pictures-and-audit.md` and
`documentation/plans/2026-11-28-13.4-feeds-and-settings.md`.

### Added

- **Game pictures everywhere (GP1–GP7):**
  - Each game shows the owner's own picture, else the PlayStation's, else the Xbox's, else its
    initials in the game's expressive shape. The owner's picture is a vault file beside the page,
    "<page> (cover).jpg", named by the page's `game_cover` key and set or removed on the game's
    page (the photo picker) or from an image share ("Game picture").
  - One guarded loader for every game picture: https to the consoles' own image hosts only, every
    hop checked, public addresses only, a size cap, and a new privacy ledger purpose, "Game
    pictures". The pictures are cached on the device only.
  - They show on a game's page (beside its facts), the session picker, the console lists, the open
    map's header, Daily's game lines (on screen only) and the session notification.
- **The Games tab as a grid of covers (GP4):** headings with their counts, a wide Now playing card,
  the console folds as segmented rows with Link to a page and Hide (with Undo), and a loading
  state, built to stay smooth with a few hundred pages.
- **A Feeds tab (F1–F7):** a tab of its own at the end of the bar (nothing existing moves):
  - One stream, newest first, under day headers, with an All chip and one per feed with its
    unread count. Unread marks stay on the device; opening or importing a headline marks it read,
    and Mark all read marks the current view. Pull to refresh reads the feeds.
  - Each headline's picture comes from the feed, https only, through the same guarded loader
    (ledger purpose "Feed pictures").
  - The tab's dot lights when headlines arrived since it was last opened.
  - Each feed picks the modes it shows in ("Shows in", in `feeds.json`'s new `modes`), and the
    feeds page reorders them by drag.
  - A feed's history is what it carried over the last 30 days, at most 500 headlines.
- **Settings, rebuilt (S1–S11):**
  - One page in eight topics, nothing folded: Your day, Modes, Life OS, the toolkit (under its own
    name), Connections, AI & search, Privacy & safety, Vault & device. A search field finds any
    setting and opens its page at it.
  - Every page shares one frame, every list is segmented, and each entry is its own segment, so
    the section's corners no longer cut the first and last entries' text.
  - New pages: Gemini Nano, Knowledge vault, Health Connect, Google Calendar & Tasks, the Modes hub
    and its short pages, Navigation (the tabs' order by drag, the modes each one shows in, the
    rail's names), Moods (faces and tags), Games, Private journal, Permissions, Repair and This
    device & version.
  - Daily's blocks and the mood tags reorder by drag; TalkBack keeps Move up and Move down.
  - The Games page has an "Unlock to start a session" switch for the Quick Settings tile, on by
    default.

### Changed

- Daily's Tech watch block is now Feeds (its key, `watch`, is kept): the five newest unread
  headlines, then See all. When everything is read it says so and keeps See all.
- The theme always follows the system: a light or dark choice an older version stored is removed
  (settled decision #12).
- Game night moves from the PlayStation page to the Games page. The "Local AI" radio, which had
  one option, is gone; the Gemini Nano page names the model.
- The RPG rules name each stat, and their sliders move on round steps.
- Messages that point into Settings follow the new map.

### Fixed

- **The Games audit (GA1–GA4):**
  - A session is never lost, whatever ends it ("Still playing?"'s automatic end could cancel its
    own stop). One lock orders start, stop, check, Keep playing and restore.
  - The 🏆 and 🎖️ sections keep the text typed below them, and a checklist tick targets its own
    line.
  - An unreadable `links.json` refuses the syncs' link writes instead of being rebuilt from empty.
    Play found after the 23:50 burn reaches today's note, a gap over 30 h writes no Timeline line,
    and a page moved on the desktop keeps its typed sessions.
  - The map's browser pauses in the background, console text loses invisible characters, and the
    NPSSO is cleared from the clipboard after Connect.
- The share screen's in-app browser closes its privacy ledger span when the app leaves the screen.
- Writing the habits' and the home's config back to the vault moves a file that no longer parses
  aside first, never replaces a file's items with an empty list, and reports a failure.
- An undated headline no longer comes back as new every 30 days, and a very long feed link no
  longer crashes Import.
- The privacy ledger credits each redirect hop to the host that served it.

### Notes

- Room stays at version 33: no migration. New persisted keys: the tab `feeds`, the ledger purposes
  `game_pictures` and `feed_pictures`, the page key `game_cover` and `feeds.json`'s `modes`.
  `work` is still written, so an older app keeps a Work-only feed's rule.
- The device tests use Espresso 3.7.0 (Android 16 removed what 3.6.1 called); the app's own
  dependencies are unchanged. Approved by the owner (settled decision #9).
- Checked on the emulator against the sandbox vault (the Feeds tab with a real feed, Settings and
  its search, drag to reorder), then on the Fold: the signed APK installed in place over 13.3.0,
  and the owner's check passed. The read-only tablet wasn't checked.

## [13.3.0] — 2026-11-27

A game's maps, changed from the app, and the Xbox beside the PlayStation: the owner's interview of
27 November (M6–M8, XB1–XB6). Planned in `documentation/plans/2026-11-27-13.3-game-maps-editing.md`.

### Added

- **A game's maps, changed from the app (ME1–ME3):**
  - The game page's Maps card lists the page's maps (label · site, the main one first): Add,
    Change, Make main and Remove. Each edit changes the note's `game_maps` (and its
    `date_updated`) and leaves the rest of the page as it was.
  - Sharing a map page from the browser offers *Add as a game map*: pick the game, then check the
    address and the label (taken from the page's title).
  - The open map's *Maps* menu changes this map, keeps the page the map browser shows now (*Use
    this page*, after moving inside the site), or adds it as another map.
  - An entry the app can't open stays in the note as it is. A read-only device shows the maps
    without these controls.
- **Xbox (XB-A–XB-G),** in Settings › Integrations › Xbox:
  - The sign-in uses the owner's own Microsoft app (`xboxClientId` in `local.properties`; see
    `documentation/how-to/xbox-app-registration.md`) and a code entered at microsoft.com/link.
    Only Microsoft's tokens are kept, in the phone's encrypted storage.
  - Each sync reads the games, the minutes played and the achievements that moved (25 games a
    sync at most, the most recently played first). The minutes' differences become sessions, and
    each linked page gets an `## 🎖️ Achievements` section (earned only, dated, with the
    gamerscore). Achievement lines in a checklist are ticked like trophies.
  - Xbox syncs with the PlayStation at 23:40 and 06:00, and every call shows in the privacy
    ledger as "Xbox sync".
- **Both consoles on one page:** the hours add both consoles' measured totals (`played_before`
  counts only until one measures), a day's Timeline line totals both, and on a wide window the
  Trophies and Achievements cards sit side by side.
- **A page for each played game (XB4):** a played game of either console that no page claims gets
  one, from the vault's Other game template and in the folder the game pages already use. At most
  50 a console and sync, the most recently played first. A created page is matched by its exact
  title only, so a sequel or a DLC never lands on it.

### Fixed

- After switching maps in the map browser, Reload, Back and Open in the browser work again.
- **From the review, on both consoles:**
  - A new sign-in (a first Connect, or one after Disconnect or a log-out) counts play from that
    moment, even when its first sync fails or the page is left before it ends. Signing in again
    over an expired sign-in keeps the play since the last sync.
  - A Disconnect or a log-out during a token renewal stays final.
  - Game, trophy and achievement names from the consoles are kept to one line before they enter a
    note.
  - The PlayStation and Xbox pages show *Connected* as soon as the sign-in ends, and "Syncing…"
    while a sync runs.
- **From the review, Xbox:** a 360 game's minutes are never counted twice, and an empty
  achievements answer keeps the list already saved.
- **From the review, the maps:**
  - Map labels lose the invisible text-direction characters a site's title can carry, and an
    address with a user name or password is not a map.
  - Tech watch articles no longer offer *Add as a game map*, and on the share screen the button
    stays in place while the page loads.
  - *Use this page* keeps the map browser's position and history.
  - A read-only page without maps shows no Maps card.
  - Screen readers hear "Open the map", "Actions for" a map, and "Reveal" on hidden lines.

### Notes

- The Xbox side is built to Xbox's recorded answers (Claude has no Xbox account): the Fold gives
  its first live check.
- An older version shows the 🎖️ section as plain text and leaves the Xbox links and sessions out.
- A PlayStation trophy name with extra spaces is rewritten once, on one line, at the first sync
  after the update.
- Checked on the Fold on 2026-11-27: the signed APK installed in place over 13.2.3 and started
  cleanly; maps were added from a game page, a browser share and the open map; the Xbox signed
  in, and its first sync linked 92 titles to 74 pages, 49 of them created.

## [13.2.3] — 2026-11-27

The PlayStation Network sign-in: the refusal came from this build, not from Sony. Planned in
`documentation/plans/2026-11-27-13.2.3-psn-client.md`.

### Fixed

- **PSN's "4102 Bad client credentials" came from this build, not from Sony.** The client secret
  copied into `local.properties` for 12.17.0 had one character too many. PlayStation accepts the
  NPSSO without the secret, so the sign-in failed only at the token step, and the one public
  report of the same error read like a block on Sony's side. The public client kept working in
  November for Home Assistant's PlayStation Network integration and other projects. The release
  APK is built from a corrected `local.properties`.
- **A 4102 now says what it means:** "PlayStation refused this build's client id or secret" on the
  PlayStation page, and "PSN paused: PlayStation refused this build's client" on the Games tab,
  instead of "PlayStation changed its sign-in". The page no longer offers a new NPSSO for it: a
  corrected build and Sync now fix a refused client.

### Changed

- **The build warns** when `psnClientId` isn't a lowercase 36-character client id,
  `psnClientSecret` isn't 16 letters and digits, or only one of the two is set. It gives the
  lengths, never the values.

### Notes

- 12.17.0's and 13.1.0's notes that PSN was blocked by Sony were wrong. The roadmap and the plans
  that recorded it now say so.
- Checked on the Fold on 2026-11-27: the signed APK installed in place, started cleanly, signed in
  to PSN with a fresh NPSSO, and the first sync went through.

## [13.2.2] — 2026-11-16

A fix the owner found on the Fold right after 13.2.1's release. Planned in
`documentation/plans/2026-11-16-13.2.1-after-dogfooding.md`.

### Fixed

- **A block at the top of a scrolled page:** the small centred header (13.2) still used the
  collapsing behaviour made for the large one. Scrolling shrank it to nothing and left its
  status-bar strip in the scrolled colour: a block above the Projects list and the project page
  side by side, and on Settings, Habits and every page built on the same frame. The header now
  stays put as the page scrolls, like the Daily screen's.

## [13.2.1] — 2026-11-16

After a day with 13.2 on the Fold: the owner's interview of 16 November, which also closed every
open point on their side, and the three changes they asked for that evening. Planned in
`documentation/plans/2026-11-16-13.2.1-after-dogfooding.md`.

### Changed

- **The open tab's emblem:** its shape is drawn at random each time a tab opens, never the one just
  shown, so even the same tab changes shape from one visit to the next. Its colour follows the tab's
  place among the tabs (primary, secondary, tertiary in turn), so any order you set reads as a
  sequence. The tab's page header shows the same emblem. Daily keeps its turning sun.
- **Projects, Boards and Runbooks on a big screen:**
  - A handle on the divider between the list and an open page. A tap hides the list and the page
    takes the whole width; another tap brings the list back. Dragging it stops at the list's width,
    half and half (when the window leaves room for it), or the whole page. Closing the page brings
    the list back.
  - A page beside its list has no back arrow any more (Back and the list still close it). On a phone
    or a portrait tablet, where the page covers the list, the arrow stays.

### Fixed

- A redundant annotation target in the people repository, one of the compiler's two warnings.

## [13.2.0] — 2026-11-16

A game's map one tap away, and the whole app in Material 3 Expressive: the owner's idea of the same
morning, designed in an interview (M1–M5), then their call that 13.2 make the app fully Material 3
Expressive, colourful within the device's own colours. Planned in
`documentation/plans/2026-11-16-13.2-game-maps.md`. A first set of map links for the souls-like
games, from the wikis Claude could open and check.

### Changed

- **Material 3 Expressive, everywhere:**
  - Every button (about 300) and icon button (about 70) changes shape as you press it.
  - Switches carry a check in their thumb.
  - The two- and three-way choices are connected button groups: Habits' Today / All, Chat's
    Cortex · Council · Spark, the evidence report's scope and period, the share screen's Preview /
    Markdown, and the habit and mode settings.
  - Progress bars are waves, and spinners are the morphing loading indicator.
  - Every page has the same header: its emblem on an expressive shape, the emphasized headline and,
    where the page has one, a tonal pill (the date, a count), centred.
  - Lists are Android 16 segmented groups: Settings, the file list, the Games tab, and Daily's
    Projects, Due today, Tasks and Tech watch.
  - Cards are tonal with extra-large corners: the section cards, habits, chores and projects.
- **Daily:** each block's title carries its emblem, and the day's mood face sits on a slowly
  turning sunny shape. The weather is drawn live from expressive shapes instead of an emoji: the
  sun turns, clouds drift, rain and snow fall, a storm flashes, fog slides. The mode and Toolkit
  chips are tonal buttons, and the timeline's dots are small cookies.
- **Games:** the games you're playing sit in a carousel at the top of the tab, and a game's page has
  a floating toolbar (start or stop, started earlier, the map, Ask Claude).
- **The navigation:** the open tab sits on its page's emblem (the same shape and colour as the page
  header), its icon filled while the others are outlined. Switching tabs, the emblem slides,
  stretching like jelly, and pops into the next tab's shape as it arrives. Daily is a sun shape
  that turns while Daily is open. The tabs, their order and the folded bar's four tabs are as
  before.
  - A running game session puts a pulsing dot on the Games tab, seen from every page.
  - On a phone, the floating bar slides away while a page scrolls down and comes back as it
    scrolls up.
  - On a wide window, the menu button at the top of the rail shows the tabs' names beside their
    icons, remembered on the device.
- **Colour from your device:** the page emblems and the icons of the section cards, the Settings
  rows and the game cards sit on expressive shapes (cookie, clover, burst) in your wallpaper's
  accent tones. Each card keeps its colour, neighbours differ, and everything follows the system's
  light or dark theme.

### Added

- **Game maps (M1–M4):** a game page's `game_maps` (an address, or `Label | address`) opens in the
  app's map browser.
  - From the game's page (*Map*, or a short list when there are several), from the map icon on
    its card in the Games tab, and from the running session's notification (*Open the map*: the
    phone as a second screen while you play).
  - View-only: no account, what you find goes in the page's checklists. Back walks the map's own
    pages first, *Reload*, *Open in the browser*, and the screen stays on while a map shows.
  - Only public https addresses open, guarded like the share screen's browser, and the privacy
    ledger counts the visit as "Game maps".

## [13.1.0] — 2026-11-16

A game mode for every evening, built the morning the game pages arrived, from the owner's
interviews while they played; planned in `documentation/plans/2026-11-16-13.1-game-mode.md`
(E1–E8). PlayStation Network is still blocked by Sony, so the sessions started on the phone are
the record of play, and this release makes them hard to lose and easy to fix.

### Added

- **Still playing? (E4, E7):** a session nobody stops asks after 3 hours. *Keep playing* asks again
  an hour later. With no answer within the hour, the session ends at the time the question was due,
  not at the time you notice. The question vibrates without a sound, through Game night too once
  the app has Do Not Disturb access, and the Games tab shows it as well.
- **Fix your sessions (E5):** a game's page lists each session.
  - *Add* records one you forgot to start: the day, the start and the length.
  - Tap one to change its start or length, or to delete it (a second tap confirms).
  - The day's Timeline line follows: today's note, or an earlier day's within a week. Older days
    keep the session in your hours only.
- **Started earlier (E5):** start a session 10, 20 or 30 minutes ago, from the session picker or
  the clock button beside *Start a session*.
- **Console play time (E6):** *Add the console's play time* on a game's page (or `played_before`
  in its note) takes the hours your PS5 shows. Your sessions count on top of it, and PlayStation
  Network's own total replaces both once it measures the game.
- **Checklists hidden until tapped (E8):** a checklist line of a game's note that ends with
  `<!--spoiler-->` shows as ??? until you tap or tick it, like a trophy's line, without waiting for
  PlayStation Network.
- **Two templates (E1):** Platformer and Action-adventure.

### Fixed

- **The session picker scrolls:** with many games, the ones below the dialog's edge couldn't be
  picked. From eight games on, *Find a game* searches their names and aliases.
- **Template notes aren't games (E2):** a note in `99_System/` with `game_template` (the vault's
  templates) no longer shows in the Games tab.
- **The running session comes back:** its notification returns when you open the app after a
  reboot or a swipe, and a session started before this version gets its 3-hour question.

## [13.0.0] — 2026-11-15

The platform's lean cut, built the night 12.21 shipped, from the owner's decisions D1–D5; planned
in `documentation/plans/2026-11-15-13.0-platform.md`. The Wear OS companion (X1) stays deferred.

### Added

- **Where a note lives (D5):** a note's header shows its folder under its title ("20_Projects ›
  21_App › Notes", "Vault root" at the top). A long path gives up its middle first. Tap it to open
  that folder in the file list: beside the note on a wide window, back to the list wherever the
  note fills the window (a phone, a tablet in portrait).
- **The privacy ledger (X3):** Settings › Integrations › Privacy ledger shows what left this
  phone.
  - Today first, then each of the last 30 days, with each host the app talked to, why (vault sync,
    the Google imports, weather, web imports, the tech watch, PlayStation…), how many calls and
    about how many bytes each way.
  - Only hosts and sizes are kept, never what was sent, on the phone only.
  - The sizes come from the phone's own count of the app's traffic while each call runs, so
    nothing is counted twice. What ran while no named call did shows as "Not named", such as a
    library's own reports.
- **Your year so far (X5):** a button in Life Stats opens swipeable cards for the year: notes
  written and edited with their top folders, your tags, mood and its best month, habits and the
  longest run, sleep and steps, games, and your level.
  - A card without data is left out, and every number is a count or an average of measured days.
  - Work notes are counted but never named outside Work mode, and their tags stay out.
  - Nothing of it is written to the vault or kept once the page closes.
- **Capture anything (X2):** a photo becomes an inbox note.
  - In the Capture screen, once the phone is unlocked, add a photo: its text is read on the phone
    (ML Kit's bundled model, offline from the first photo) and joins what you typed, and the photo
    is kept beside the note, at most 1600 pixels on its longest side.
  - Share an image to Pixel Brain from another app and it lands in your inbox the same way.
  - Over the lock screen there's no photo button: the picker would show your gallery.

### Notes

- **New dependency:** `com.google.mlkit:text-recognition` 16.0.1 (Latin, bundled), approved by the
  owner (D2); it adds ML Kit's OCR libraries to the APK.
- **Nothing new in the vault's formats:** the photo capture is an ordinary inbox note with an
  attachment, tagged `photo`; the ledger and Wrapped write nothing to the vault.
- **Before the first login,** the Capture tile, the lock screen's notes shortcut and a shared image
  ask you to log in first: the first copy of the vault would replace what they saved.

## [12.21.0] — 2026-11-15

Experiments, workshops and capture, built the same evening as 12.20 from the owner's interviews
(D1–D6); planned in `documentation/plans/2026-11-15-12.21-experiments-and-workshops.md`.

### Added

- **Personal experiments (L2):**
  - Life Stats has an Experiments card: "does doing X change Y?".
  - Pick a habit you tick for X, and for Y your mood, your sleep, your HRV or the share of your
    tasks done.
  - It runs 14 days as usual, then 14 days doing X.
  - Once the trial is over, the card shows the difference with a 95% interval, or says it can't
    tell. Your experiments live in the vault.
- **The workshop kit (W2):** "Run as a workshop" on a meeting with an agenda (Meetings &
  requests).
  - Its points become timed steps that share the meeting's length, with a countdown that keeps
    the screen on.
  - One capture field files ideas, decisions, actions and questions into a board.
  - At the end, a French synthesis note beside the meeting, linked from it: the board, how the
    agenda ran, and Gemini Nano's summary when you ask for it.
  - The workshop stays on the phone until then; leaving the screen keeps it.
- **Inbox swipe triage (E7):**
  - In the toolkit's Inbox, swipe a note right to file it in its suggested folder, or left to see
    it again in a week.
  - Delete is a button, with Undo.
  - Snoozes stay on the phone; the note itself is never touched.
- **Board swipes and WIP limits (E6):**
  - Swipe a board's card right or left to move it one column along: To do, In progress, Paused,
    Done.
  - Give a column a limit from its header: past it, the count turns red. The limits live in the
    vault with the boards.
- **Tabs per mode (E1):**
  - Modes settings has a table: untick a tab to hide it in that mode; Daily always shows.
  - The toolkit's chip on Daily is one of the rows, so it can hide outside Work.
  - The choice lives in the vault.
- **A leave from the calendar (E3):**
  - An all-day "Congés" (or "Vacances", "RTT", "Leave"…) in your own Google calendars becomes a
    leave in Modes, and follows its event when it moves or goes.
  - Leaves you typed are never touched.
- **Capture from anywhere (X4):**
  - A Capture tile in Quick Settings opens one screen: type or dictate, and Save puts a new note
    in your inbox.
  - Make Pixel Brain your phone's notes app (Settings › Apps › Default apps › Notes app) and the
    lock screen's notes shortcut opens the same screen over the lock screen. It shows nothing of
    the vault there and leads nowhere else.

### Changed

- **Life Stats in one visual system (D7):**
  - Every card shares one Material 3 Expressive style: one surface and shape, the card's icon on a
    soft badge of its color, big numbers in tiles.
  - Colors are kept readable in light and dark themes.
  - The cards keep their order.
- **Honest insights as strength bars (D8):** each pair shows its two icons and where it sits
  between −1 and +1, colored by direction, with the words and N.
- **Experiments drawn:** each experiment is a tile, its two phases a bar. Once over, the difference
  is shown with its 95% interval drawn around zero.
- **Chat's tabs are Cortex, Council and Spark, without emojis (D9):** Council holds Boardroom,
  Coach and your presets, chosen from its menu and named on its empty screen.

### Notes

- **New in the vault:**
  - `10_Journal/data/experiments/experiments.json`;
  - work-in-progress limits in `boards.json`;
  - the hidden tabs per mode and the calendar's leaves in `context_modes.json`.
- **Older versions:**
  - They keep reading all three files.
  - One editing boards or modes would drop the new fields: the read-only tablet never does.
- **Released inside 13.0.0:** 12.21.0 has no APK of its own; its tag marks its release commit (the
  owner's call, to build and check on the Fold once).
- **Kept on the phone:** a workshop under way and the inbox's snoozes.
- **Not in 12.21:** hiding widgets per mode (E1's other half).
- **The database stays at version 33.** No new dependency or permission.

## [12.20.0] — 2026-11-15

The second brain, part one, and the small wins of the life OS. Built in one afternoon from the
owner's interviews the same day (D1–D14, C1–C4); planned in
`documentation/plans/2026-11-15-12.20-second-brain.md`.

### Added

- **Hybrid search (R2):** Chat's grounded answers re-rank the notes found by meaning with the words
  they share with your question. Words never bring in a note on their own, so a question your notes
  don't answer still gets "not in your notes". On by default; Settings › Knowledge Vault turns it
  off. Measure retrieval shows the hybrid's own recall.
- **Ask this note or this folder (K2):**
  - An Ask button in an open note's header, and "Ask this folder" in a folder's long-press menu.
  - Chat opens on Cortex with the scope as a chip you can clear.
  - A note that fits is read whole. A longer one is read in parts, each summarized for your
    question. One too long for that is answered from its closest passages.
  - Your question keeps its scope in the history. Private notes can't be asked.
- **Continue:** an answer that stops at Gemini Nano's output cap offers to go on from the same
  context.
- **Time-travel questions (K4):**
  - Ask Cortex "what did I think about X a year ago?" ("il y a un an", "en mars 2025", "l'an
    dernier"…).
  - It reads each note about X as it stood then, from git, and as it is now, and sums up the shift
    in three lines.
  - Each source chip opens that note then against now, word by word.
- **Time Machine v2 (K3):**
  - A note's history follows it across renames; an old version opens under its old name.
  - The words that changed inside each changed line are marked.
  - A note the last sync changed opens its history on "Since your last sync", and the file list
    marks those notes and their folders.
- **Related while writing (K5):**
  - While you edit, the three notes closest to the paragraph you're writing appear: chips above
    the text, or a pane beside it when the editor is wide enough for both.
  - A tap links the note at the caret, a long-press opens it. Never a private note.
  - The bulb in the header shows or hides them.
- **Honest health insights (L1):** a Life Stats card with how four pairs moved together over 90
  days. The pairs are sleep → next-day mood, steps → that night's sleep, sleep → next-day tasks and
  mood → next-night HRV. Each shows from 14 paired days, with N, and the card says a correlation is
  not a cause.
- **Spaced echoes (K6):**
  - Notes tagged #review, and the notes of the folders you pick ("Review folders" on Daily's echo
    block), come back on a widening schedule: Again, Good or Easy.
  - The schedule and the folders live in the vault.
- **Echo of the day widget (K6):** today's echo; a tap opens Daily.
- **Toolkit widget (E17):** in Work mode, today's mission-log entries, the next meeting and the
  week's load signal.
- **Mission-log templates (E4):** save an entry as a template; one tap logs it from the add sheet
  the Quick Settings tile opens, a long-press removes it.
- **The 15-minute reset (E16):**
  - Chores take minutes, set when you add one or from the reset itself.
  - The reset picks the most overdue chores that fit 15 minutes, each with its room.
- **Streak protection (E15):** once a week per habit, "Skip today" keeps the streak; the day shows
  as skipped, neither done nor missed.

### Changed

- **Chat, in bubbles (C1–C4):**
  - Questions and answers both in bubbles, in each persona's colors: Cortex primary, the preset
    secondary, Spark tertiary.
  - An answer has its avatar, its sources as note titles, Copy and Save to Inbox.
  - Material 3 Expressive's loading indicator while the model thinks; new bubbles spring in.
  - An empty conversation shows the persona's avatar, its name and what it does.

### Fixed

- **A long note title no longer pushes the header's buttons off the screen:** the title shortens
  instead. Ask this note shows while reading; the related-notes bulb while editing.
- **The scope of Ask this note or folder holds on every Chat screen:** one kept in the back stack
  used to take it while another showed.
- **Ask and Ask Coach open Chat as its tab:** the Repo tab came back to Chat instead of the list.
- **A question typed with a trailing newline** no longer shows an empty line in its bubble.

### Notes

- **The database goes to version 33, in place:** a chore's minutes, so nothing local is lost.
- **Older versions and the vault:**
  - An older version reading a protected skip sees a missed day (the read-only tablet, until it
    updates).
  - An older version editing chores or mission-log settings would drop the new fields.
- No new dependency or permission.

## [12.19.0] — 2026-11-15

People & 1:1s, and the mood tags in three categories, from the owner's two interviews the same
morning; planned in `documentation/plans/2026-11-15-12.19-people.md`. Before the release, a
review of the whole app found and fixed the crash behind Measure retrieval.

### Added

- **People (P1):**
  - A People tab in the private journal: one encrypted note per person you have 1:1s with, work
    or personal (work people show in Work mode only).
  - Each note is named with a neutral id, so nothing in git says who it is about.
  - A person's page holds their role, context, open points, your actions and theirs, a dated log
    of your 1:1s, feedback given and received, and personal details.
  - The toolkit's People tool opens it.
- **Meeting prep knows who it's with:**
  - Link a recurring meeting to a person once, in its prep; the phone remembers it.
  - Their card (open points, both sides' actions, the last 1:1) shows after your face.
  - "Write the 1:1 note" opens a dated entry in their note.
- **A reminder 30 minutes before a 1:1** (a linked meeting, or one titled like a 1:1), on its own
  switch in Settings → Reminders, on by default. A work person's meeting and a 1:1 title notify in
  Work mode only. It shows the calendar's title, never anything from a People note.
- **From a person's page:**
  - log a decision to the mission log under their role, never their name;
  - copy one of your actions to today's tasks, in words you edit first;
  - Ask Coach to prepare the next 1:1. It gets the role, the open points and the actions, never
    the name, and nothing is saved.
- **Mood tags in three categories:**
  - Activities, People and Places, separate from the icon picker's groups.
  - The Mood Tags page groups them, moves a tag within its category or to another, and asks a new
    tag's category, preselected from its icon.

### Changed

- **The mood check-in sheet, in color:**
  - a card per category: Activities, People in pink, Places;
  - the picked face's pill, a wash at the top and the Save button in the mood's color, from coral
    to green;
  - bigger faces that bounce and wiggle when picked.

### Fixed

- **Measure retrieval no longer runs the Fold out of memory.** The search index used to hold every
  passage at once as a list of boxed floats. It now loads them 2,000 at a time as plain float
  arrays, after dropping the old index. Chat, Meeting prep, Explain an error and Connections search
  through the same index.
- **A search no longer waits behind indexing:** the embedding model's lock is fair, so a waiting
  search goes right after the passage being embedded.
- **The unlock checks the password against every private note**, People and an encrypted mission
  log included. An empty journal no longer accepts a typo.
- **A background task that fails is logged** instead of crashing the app. Running out of memory
  still shows the crash screen.

### Notes

- No new dependency or permission, and the database doesn't change.
- People notes never reach the AI on their own (settled decision #20). Coach's brief is one you
  send.

## [12.18.0] — 2026-11-15

Private vault hardening, from the owner's interview the same night, planned in
`documentation/plans/2026-11-15-12.18-private-vault.md`.

### Security

- **The journal's password needs you (V3).** Until now it was kept readable on the phone, and the
  fingerprint prompt only guarded the screen. It is now wrapped by a Keystore key that only a
  strong biometric opens, at each use: your face first when the phone rates it strong, then your
  fingerprint, then the typed password; never the phone's PIN. Nothing in the background can read
  it any more. The copy 12.17 kept is wrapped at the first start and deleted at the first unlock
  that proves the new way in. A new face or fingerprint asks for the password once.
- **The journal locks itself (V2)** 5 minutes after it leaves the screen (another app, Home, the
  screen turning off), and at once when you close it. Its menu has Lock now and the delay: at
  once, 1, 5 or 15 minutes. Locking also ends private notes in Chat answers.

### Added

- **Change password (V1)**, in the journal's menu: the current password again, then the new one
  twice (12 characters at least). Every encrypted note (the journal, and an encrypted mission
  log's months, decisions and reports) is re-encrypted in a crash-safe swap: staged outside the
  vault and read back, then renamed in one pass. A crash is rolled back or finished at the next
  start, and git never commits a half-swapped vault. The AI index's private passages follow the
  new password. Older versions in the vault's git history keep the old one, and the screen says
  so.
- **The feeds page says how each feed did:** its last read, or why its last try failed (gone,
  refused, blocked, no answer, not a feed), and Check now.

### Changed

- **Private notes in AI answers** (when on) are embedded while the journal is unlocked instead of
  from a stored password; indexing starts at the unlock.
- **An encrypted mission log** works while the journal is unlocked. Focus's "Log it" isn't offered
  for it, and its monthly report waits for the next unlock. A plain log doesn't change.
- **The shutdown win** says when it couldn't be logged, instead of claiming it was.

### Fixed

- **A feed added to `feeds.json`**, by a sync or on the feeds page, is read at once instead of up
  to two hours later, and Daily's Tech watch re-reads when a sync ends.
- **"Use password"** on the fingerprint prompt no longer shows as an error.

### Notes

- No new dependency or permission; the database doesn't change (three queries added).
- Settled decision #20 now says private notes are embedded and retrieved only while the journal
  is unlocked, and #21 records V3: the journal's password is never readable without the owner.

## [12.17.0] — 2026-11-14

Games: a space for the owner's PS5 games. From RFC-009 (in the vault) and two interviews, planned
in `documentation/plans/2026-11-14-12.17-games.md`.

### Added

- **A Games tab**, the eighth, at the end of the bar: the library in four groups (Playing, Next,
  Backlog with paused games first, Done with a 100% mark), each game with its hours, trophy % and
  last played day, the running session, and the PlayStation line ("PSN ✓ 06:00", or why it
  paused). A game is any vault note whose frontmatter has `game_template`; its state is
  `game_state`.
- **A page per game:** PSN's icon for it, its state in one tap (written to the note), hours, the
  note's own text, the trophy list (earned ones dated, the others ??? until reached or tapped, one
  at a time), the note's checklists (tick them here; a line that waits for a trophy stays ??? the
  same way), its sessions and the earlier Timeline lines that named it, the notes of its folder,
  and Ask Claude, which opens the hand-off composer with a question about the game, on the
  project your games config names.
- **PlayStation Network**, read-only (Settings › Integrations): paste the NPSSO once (it is never
  kept), then play time and trophies sync at 23:40 and 06:00, or on demand. The page shows when the
  sign-in expires. A failure only pauses PSN: the vault sync never waits for it, and Games works by
  hand. The app's client comes from `local.properties`; without it the row is hidden.
- **Sessions in the day's Timeline:** one line per game and day, `- 21:05 🎮 <game> · 2 h 35`,
  written by the burn from `10_Journal/data/games/sessions/` and left out of the board, so a cold
  start can't duplicate it. A session found after its day was burned (past midnight) goes to the
  day it started: that one line is edited into the note, which is never burned again.
- **Trophies in the notes:** each linked page ends with a `🏆 Trophies` section listing the earned
  trophies, dated, rewritten at each sync; no unearned name ever reaches the note. A checklist
  line ending with a trophy marker ticks itself, dated, when that trophy is earned.
- **A game session by hand:** from the tab (its picker starts on the game played last, from
  PSN or your own sessions), a game's page or the new Game tile (the game played last); it shows
  as a Live Update counting up, with Stop.
- **Game nights:** a session started in Perso, outside work hours, turns on the app's own "Game
  night" mode (Settings › Modes, with your exceptions; your own Do Not Disturb is untouched), and
  the end-of-workday banner stays hidden until the next day. Never in Off. It needs Do Not Disturb
  access, asked the first time.

### Changed

- **Folded, the bar shows four tabs** instead of three, in your order.
- **The hand-off composer reads a typed kind:** text handed to it as "question: …" selects
  Question and keeps only the text, so the prefix is sent once.

### Notes

- **PSN is blocked by Sony for now.** Since late September 2026 Sony's token step refuses the
  PlayStation App's public client that every PSN library uses (`4102 Bad client credentials`),
  checked on the Fold on 2026-11-15. The PlayStation page says so, nothing syncs, and Games works
  by hand. A working client or flow found by the community comes in a 12.17.x.
- One new permission, `ACCESS_NOTIFICATION_POLICY` (the owner's D7). No new dependency, and the
  database doesn't change.
- Nothing of Games writes on a read-only device: no PSN, no session, no tile, no game night.

## [12.16.0] — 2026-11-13

Shared custody, and what Perso and Off show. From the owner's feedback, planned in
`documentation/plans/2026-11-13-custody-weeks-and-modes.md`.

### Added

- **Shared custody in Modes.** Settings › Modes has a Shared custody card with three settings:
  - the child's name;
  - the handover day (Friday by default);
  - how this week goes: "arrives on Friday" or "leaves on Friday".

  From there the app counts every other week whatever the week numbers say, so a 53-week year
  doesn't break the rhythm. School holidays and swapped weekends go in as exceptions: whole days
  marked with or without the child.
- **Outside work hours, the mode follows who is home:** Off with the child, Perso without (both
  editable). On a handover day the evening already follows the new week. The mode sheet says "with
  …" or "without …", and the shutdown offers the evening's real mode.
- **Habits can keep to those days.** The habit editor has a Days choice on top of the schedule
  (weekly, every 2 weeks or an interval): Any day, With …, Without …. Exceptions count too. The
  Habits tab, Daily, stats and streaks, the widgets, reminders, the health automations and the
  weekly review all follow it. The 2-week grid now marks the current week.
- **Perso projects.** Modes settings has a checklist of your personal projects, and Perso shows
  only the ones you tick. With none ticked it shows all of them, as before.

### Changed

- **Off shows no project.** Perso and Off used to differ only by name. In Off now:
  - the Projects tab shows one line, "No projects in Off";
  - Daily's Projects block takes no room;
  - the Projects widget shows the same line;
  - project actions leave Due today.

  Notes stay in the file list, search and AI answers. Work is unchanged.
- **A leave only removes Work** while the custody calendar is on: Off with the child, Perso
  without. Without the calendar a leave is still Off all day.
- **This update keeps the chat history and the note vectors.** The database moves to version 32
  in place, instead of being rebuilt, so nothing is re-indexed.

### Fixed

- **The Projects widget reads the mode from disk,** so a widget started in the background no
  longer shows every project whatever the mode.

## [12.15.0] — 2026-11-11

Sync safety.

### Added

- **A sync conflict screen.** When a sync stops because the same file changed on this phone and
  on GitHub, the screen opens on its own. Each file shows GitHub's version beside the phone's (side
  by side on an unfolded Fold or a tablet, − and + lines on a phone width). A note can keep yours,
  keep GitHub's, be edited from git's merge with both sides marked, or keep both: GitHub's stays in
  place and yours is saved beside it as `<name> (téléphone).md`. A data file (JSON) keeps one side,
  with a line saying what differs. **Resolve and push** lands one commit on top of GitHub's (never a
  merge commit), deletes the backups the stop made, pushes, then runs a sync. If GitHub changed
  again meanwhile, the screen shows what is new to choose.
- **Until it's resolved, syncing waits.** Before, every later sync wrote another backup and stopped
  again. Now the pulls pause, a pull to refresh opens the screen, and local saves keep committing on
  the phone and go up with the resolution. Daily shows "Sync stopped: N files changed on both
  sides", and Settings › About lists it while it waits.

### Changed

- **A read-only device offers no write.** On the tablet, the pages that change the vault stay
  readable with their controls off and one line: "Read-only device: change this on your phone."
  That covers Habits & Automations, House & Chores, Modes (screen-share safe stays a setting of the
  device), Export All, the mission log, boards, hand-offs, inbox filing, leave & handover, meetings
  and next actions, a runbook's incident log, objectives, the evidence report, a project's
  hand-offs and answers, the Habits and Chores tabs, and the Time Machine's Restore. On Daily, the
  gratitude input, task ticks and edits, local timeline edits, the Second Brain fields and the
  scraps' buttons are off too.

## [12.14.0] — 2026-11-11

The companion: the end of work.

### Added

- **Wrap up your workday.** From 30 minutes before work ends on a work day (your Modes hours), a
  Daily banner: each unfinished task goes to tomorrow's board, to the someday note
  (`00_Inbox/Un jour.md`) or nowhere, and tomorrow's rollover leaves it alone; today's win goes to
  the mission log (Work mode); the inbox count opens the inbox; **Close the day** burns today's
  note at once and offers your evening mode with one tap, never on its own.
- **Focus sessions,** from Daily's + menu (25, 50 or 90 minutes) or a new Quick Settings tile: a
  Live Update with the countdown in the status bar and a progress bar. A session that runs to its
  end earns XP, and its "Focus done" notification can log the notes you edited as a mission-log
  fact (Work mode). Stopping early ends quietly.
- **A new permission,** `POST_PROMOTED_NOTIFICATIONS`, for the Live Update: granted at install,
  no prompt. Live Updates can be turned off for the app in Android settings, and the session then
  shows as an ordinary notification.

### Fixed

- **The weekly review's XP** counted only the last 50 gains and missed flat grants such as
  gratitude. Each review now keeps the XP total in its frontmatter, and next week's gain is the
  difference; until a review has last week's total, the gain shows as a lower bound.

## [12.13.0] — 2026-11-11

The companion: the week and the month.

### Added

- **A weekly review note** every Sunday night, right after the day's burn:
  `10_Journal/Weekly/2026-W46.md`, in French like the vault's other generated notes. Your habits
  (days done out of the days planned), the mood trend, sleep and steps, the tasks and chores done,
  the XP, the notes you created and edited (work notes only counted), your work week as counts
  (mission log, decisions without an ADR, objectives, meetings, the overload signal), last week's
  plan, three prompts to reflect on, and an empty "Semaine prochaine". It is written once: a note
  you delete stays deleted, and a missed Sunday catches up the next night.
- **Plan your week.** From Sunday night, a Daily banner opens the review until its "Semaine
  prochaine" is filled in; next Sunday's review brings that plan back.
- **Ask Coach about this week,** on an open weekly review: the week's measured facts go to the
  Coach in Chat. Gemini Nano can't write in the background, so the reflection is a conversation you
  start.
- **Monthly reports** after a month's last night: the work report in your first work folder's
  `Rapports/` (hidden outside Work mode) and the personal one in the inbox; without work folders,
  one report in the inbox. With an encrypted mission log, the work report is encrypted beside it.
  They are the Evidence screen's reports without the AI summary, and a month with nothing measured
  gets none.
- **A notification when they are written** (Settings → Reminders → Weekly review & monthly
  reports, off by default): quiet, and opening the note. The work report's comes in Work mode only.

## [12.12.0] — 2026-11-11

The companion: meetings and the watch.

### Added

- **Meeting prep.** Tap a meeting the Google import put on today's timeline: the notes about it
  (found by its words and by their meaning), the last decisions the mission log holds about it,
  and **Write the meeting note**: the toolkit's own meeting note, in its folder, with the prep
  before the agenda and a line on the day linking to it. Work notes and the mission log stay
  hidden outside Work mode; a read-only device shows the prep and writes nothing.
- **A notification 10 minutes before a meeting** (Settings → Reminders → Meeting prep, off by
  default): "Standup in 10 min · 3 notes, 1 decision", opening the prep. In Work mode only, and
  Do Not Disturb silences it. It is set up by each sync's calendar import and can come a few
  minutes late while the phone dozes.
- **Tech watch,** a new Daily block: the latest headlines of your feeds, three per feed, grouped
  by feed. A tap opens the article in the app's reader (Import is there); the inbox button imports
  it straight away. It refreshes when you come back to the app, at most every two hours, and
  arrives in "More today".
- **Your feeds live in the vault** (`10_Journal/data/config/feeds.json`), edited in Settings →
  Integrations → Tech watch feeds; a feed marked Work hides outside Work mode. The list the app
  used to carry in its code was moved there.

### Removed

- The unused news and morning-briefing code.

## [12.11.1] — 2026-11-11

Indexing that always finishes, and a first login that always gets through.

### Fixed

- **Indexing no longer loops.** A note too long to embed within Android's 10-minute limit for
  background work (a long mirrored TODO) was started over by every run and never finished, all
  night long. Each passage is now kept as soon as it is embedded, a stopped run resumes the note
  where it was, each run ends itself before the limit and hands over to the next, and the notes
  missing from search come first, smallest first.
- **An edited note costs only what changed.** A changed note keeps its vectors until it is
  embedded again, and every passage whose text is unchanged keeps its vector: after a desktop run
  rewrites a long note, only its new lines go through the model. A note rewritten with the same
  content (a pull, a rebase, a save without changes) is not embedded again at all.
- **A first login gets through a slow or flaky connection.** The first clone takes the notes as
  they are now (the newest commit) and retries a dropped attempt; the history follows in the
  background, 1,000 commits at a time, each step kept even if the next one drops, and the next sync
  carries on. A copy left broken by a dropped step repairs itself before the next pull. Until the
  history is complete, "last changed" dates, the activity view and a note's revisions leave out
  what isn't known yet.
- A vault you just logged into is embedded right away, not at the next app start.
- CI: two ViewModel tests failed at random on GitHub's runners.

### Changed

- **Embedding is twice as fast:** the model runs on four threads instead of two (measured on a
  Snapdragon 865: 224 → 110 ms per passage).
- Settings → Knowledge Vault shows how many notes are left to embed, and a long index reads as one
  across its runs.

## [12.11.0] — 2026-11-10

The companion's day: what was left unfinished, what is due today, and the day's health in its note.

### Added

- **Unfinished tasks, offered again.** Daily shows the tasks left open on the last day with a
  note (a week back at most, so a weekend away still offers Friday's). Bring adds one to today,
  Dismiss forgets it, and Bring all / Dismiss all handle the lot. The earlier note is never
  changed, Google tasks stay with the Google import, and your choices stay on the phone.
- **Due today**, a new Daily block: objective milestones and your `@moi` actions due today or
  overdue, the most overdue first, then the chores past their frequency in one line ("6 chores
  due" and their rooms). A tap opens the note or Chores. It starts in "More today" (Settings →
  Daily screen places it), and work notes stay hidden outside Work mode.
- **Recovery in Mood & health:** last night against your usual ("In your usual range", "Below
  your usual recovery", "Better recovered than usual"), once the baseline is built.
- **The day's health in its note.** Each daily note now ends with a `🩺 Health` section: sleep
  and its stages, steps, HRV and resting heart rate, only what was measured, then last night's
  recovery verdict. It is rewritten from the day's health data each time the day is saved and
  never read back into the board. A change in these lines alone sends no commit of its own: they
  go up with the next one.

## [12.10.0] — 2026-11-10

Explain this error: where your notes met an error before, offline.

### Added

- **Explain an error** (toolkit → All tools, or share an error to the app: text that reads as an
  error gets "Explain this error" first). Paste a stack trace or an error line, from Kotlin, Java,
  Python, PHP, JavaScript, .NET or Go, or a bare code such as `SQLSTATE[23000]`. The app shows
  the notes and runbooks that met it before (the error's own words first, then its meaning),
  Gemini Nano's short explanation grounded on them, and **Create bug note** from your
  `T_Bug_Report` template: in the project's `Bugs/` folder when the error belongs to a project,
  otherwise the inbox, with the notes that met it and the trace. When no note matches, it says
  so and offers "Ask Gemini Nano anyway", an answer marked as general knowledge.
- **Measure retrieval** (Settings → Knowledge Vault): runs the golden set kept in your vault
  (`99_System/rag_golden_set.md`) and shows how often the search by meaning, by words, or both,
  finds the right notes, and whether off-topic questions stay empty. Nothing about the search
  changes until these numbers say so.

### Changed

- The version code now counts major×10000 + minor×100 + patch (12.10.0 = 121000), so a later
  13.0 still updates in place.

## [12.9.0] — 2026-11-10

Trust: the app checks its own AI, asks Google for less, keeps the private journal out of the AI
unless you let it in, and locks what it is built from.

### Added

- **A self-test for the on-device AI.** Settings → Intelligence → Run a test sends one real
  request and one streamed answer through the app's own path, and shows how long each took, why
  it stopped (stop or max tokens) or the exact error. It also runs by itself when Gemini Nano
  finishes downloading, and when it fails, Daily says so in one line with a link to the details.
  "Ready" alone once hid a model that failed every request (11.1.0).
- **Private notes in AI answers, your choice.** Settings → Knowledge Vault has a switch, off by
  default: your private vault is never embedded and Chat never reads it. Switched on, it works as
  before: embedded while its password is saved, read only while the vault is unlocked. Switching
  it off drops the private vectors already made.
- **A note's history in Connections:** since when it is in the vault, when it last changed and
  how many commits touched it, from the git history the app already reads.
- **A saved answer keeps its sources.** Chat's "Save to Inbox" now ends the note with the notes
  the answer came from, as links — never a private one.

### Changed

- **Google access is read-only.** The app only ever imported your calendar and tasks, yet it asked
  Google for full access. It now asks for read-only access, and Google asks you to confirm once at
  the next sign-in. To drop the old, wider grant, remove the app's access in your Google Account
  once.
- **Every dependency version is locked** (`app/gradle.lockfile`): an upgrade or a downgrade now
  shows up as a change to review. A test checks that each version has its changelog section.
- Bottom sheets, list rows, the top bar and two icons moved off deprecated Material3 calls, with
  no visible change. A new `AGENTS.md` points every coding agent to the project's settled
  decisions.

## [12.8.0] — 2026-11-10

### Added

- **Projects on the Daily screen.** A new Projects block shows a card per project: its name,
  its last 14 days ("3 commits · active today"), its next action and how many lines wait in
  Claude's queue. A tap opens the project's page. The cards are your pinned projects, in their
  order: pin, unpin and move them in the Projects tab (the tune button), up to six. With none
  pinned, the three most recently active show, and the block says how to choose. The block
  moves and folds like the others in Settings → Daily screen; it starts in "More today",
  where the fold's summary counts it, so your arrangement stays as it was until you place it.

## [12.7.2] — 2026-11-10

### Changed

- **Worklog notes open read-only.** The daily worklogs the desktop writes into a project's
  `Worklog/` folder are rewritten on its next run, so an edit made on the phone would be lost.
  They now open like the desktop mirrors: a banner ("Worklog, written by the desktop: rewritten
  on its next run"), no Edit button, no Time Machine restore, nothing dropped into them. They stay
  listed, searched, linkable and in the project's recent notes.
- **A project page's TODO row says which list it opens.** "Live TODO" for the list kept in the
  vault, "Punch list (mirrored)" for a TODO a desktop script copies from a repository. It used to
  read "Session punch list (TODO)" for both.

## [12.7.1] — 2026-11-10

### Changed

- **The Projects widget shows more projects as you make it taller.** It used to stop at
  three whatever its size. Now it follows its height: one to three projects on a short
  widget (without the "→ next action" line, to keep three in view), then three to ten with
  their next action as you stretch it. Same order as the Projects tab — pinned first, then
  the most active, hidden ones left out.

## [12.7.0] — 2026-11-09

Moods get a look of your own — an icon for each activity tag, a set of emojis picked from a
list — and Projects becomes a tab, with a fresher list you can pin and hide.

### Added

- **An icon for each mood tag.** In Settings → Manage Mood Tags, tap a tag's icon to pick
  another one (about 90 icons in six groups: work & study, people, places & travel, leisure,
  body & health, everyday), or "Default" to go back to the one it had. A new tag can get its
  icon before it is added. The check-in sheet and the mood history show the icons. They are
  saved with the tags in the vault (`10_Journal/data/config/mood_tags.json`, an `icons` entry
  next to the unchanged list), so they follow the tags to the other devices; an older version
  of the app still reads the list.
- **Mood emoji sets.** Settings → RPG & Gamification Rules → Mood Emojis is now a dropdown of
  nine sets (classic faces, gentle faces, expressive faces, cats, weather, moon phases, plants,
  hearts, numbers) with a preview of the five faces. The set applies everywhere a mood shows
  on this device: the check-in sheet, the mood history, the Daily summary and its 7-day trend,
  Life Stats, the Mood and Companion widgets, and the evening check-in notification. Past
  moods change face too: a mood is a score, the face only shows it. A new mood is saved with
  the face you saw. The setting is kept on the device, like the Daily layout.
- **Projects is a tab.** The Projects page joins the navigation bar and the side rail, after
  your other tabs: move it in Settings → Navigation bar order (a folded phone shows the first
  three). As a tab it has no back arrow; opened from the toolkit, it still has one.
- **Pin and hide projects.** The tune button of the Projects page opens "Arrange projects":
  pin a project to keep it on top (the pinned ones in your order, ▲/▼), hide one to take it
  out of the list, its figures and the Projects widget. Hidden projects wait in a "Hidden"
  fold at the bottom of the list; "Show" brings one back. The arrangement is saved in the vault
  (`10_Journal/data/config/projects.json`), so every device lists the projects alike; a
  read-only device follows it without the tune button. The Projects widget shows the page's
  first three, under the same names.

### Changed

- **A fresher Projects list.** Each card has a badge in a colour of its own (the folder's
  number, or the name's initials), the name without the folder's number and underscores
  ("21_Garden_Planner" reads "Garden Planner", on the project's page too), the status as a
  pill, the last 14 days of commits as small bars, the figures as chips and the next action in
  a box of its own. The 14-day summary opens on three big numbers.
- The five "Mood Emojis" text fields are gone. They were saved but never shown anywhere: the
  check-in always used its own faces.
- The mood history shows each check-in's face from the set instead of the label it was saved
  with (the Mood widget and the evening notification save words like "Good").
- The evening check-in's "Hard" button and the Mood widget's second button use the set's face
  for a score of 2 (😞 by default, instead of 😔 and 🙁).

### Fixed

- On a read-only device, the Mood Tags page no longer offers to add, move or remove a tag. The
  edit was refused but the list on screen changed until the next restart.

## [12.6.0] — 2026-11-08

A second device can follow the real vault without being able to change it.

### Added

- **Read-only device.** A switch on the login screen. A read-only device keeps every note
  readable and fresh, and never changes the vault: no file written in its copy, no commit, no
  push. Its sync only fast-forwards to what GitHub has (never a rebase, never a merge); there
  is no Health Connect write, no board burn, no Google import, no reminder or check-in, and
  the AI is off (no Gemini Nano, no embeddings, no Chat tab, no "Ask Coach", no folder
  analysis). Notes open view-only with a banner, Daily shows "Read-only" without the Add box
  or the + button, swipes, widgets, tiles, the share sheet and `pixelbrain://import` do
  nothing but say so. Use a fine-grained token with read-only access to the one repository
  ("Sign in with GitHub" is hidden there: its token can write everywhere).
- **A fresh copy when the role or the repository changes.** Logging in as another role or to
  another repository replaces this device's copy of the vault and its derived data (the chat
  history is kept). If the old copy holds changes GitHub doesn't have — today's board
  included — the login says how many and asks before discarding them.
- **A tripwire.** At every start and after every pull a read-only device checks that its copy
  still matches GitHub; if anything changed, a banner on Daily lists it, sync stops, and
  "Reset to GitHub" puts GitHub's copy back.

### Changed

- The login form scrolls and keeps a readable width on a wide screen.

### Fixed

- **Log out is back**, as the last row of Settings → About, with a confirmation. The button had
  disappeared in January, which left no way to change a device's token, vault or role.

## [12.5.0] — 2026-11-08

Tablets and the unfolded Fold get layouts of their own instead of a phone screen stretched
across the width.

### Changed

- **A side rail on wide screens.** From 840 dp (a tablet in landscape, the unfolded Fold) the
  navigation is a rail along the left edge: Daily at the top, the tabs below in your order. It
  no longer takes height from the content and stays while you type. Phones, the folded Fold
  and a tablet in portrait keep the floating bottom bar.
- **Daily in two columns.** On a wide screen the day's blocks pack into two columns, in your
  order: each one goes under the shorter column, so a short block (the weather) leaves no gap
  beside a tall one (the summary). The mode chips share the Add box's line, the banners keep
  the full width, and the + button keeps the corner that the bottom bar used to take.
- **Projects, Boards and Runbooks side by side.** On a wide screen the list and the open page
  show together: the open entry is highlighted, opening another replaces the page, and back
  closes the page first. On a phone the page still opens over the list.
- **The toolkit in two columns** on a wide screen, pinned tools first.
- **Readable widths.** Settings (same order, nothing folded), its sub-pages, the toolkit's
  pages and forms, the mission log, Chat and Mood stay in one centred column instead of
  stretching across the screen; a note keeps about 80 characters a line in the reader.
- **Habits in two wide columns** on a tablet or an unfolded Fold, so a category of two fills its
  row instead of sitting in the corner of a row of narrow cards. Chores counts its columns on
  the space beside the rail.

## [12.4.1] — 2026-11-06

The phone reads two more project layouts the desktop now keeps in the vault.

### Added

- **Sub-projects.** A folder inside a project with its own `Handoff.md` (one app of a larger
  workspace, whose desktop sessions start in that app's repository) is now a project of its
  own, next to its parent: its own page (title from its hub, live TODO, Claude's queue,
  hand-offs, latest report, worklog figures), its own row in the Projects roll-up and widget,
  in the evidence report and in what's new after a sync. Its notes no longer count toward the
  parent's. Inside a work folder, it is hidden outside Work mode like its parent.
- **`Next_Actions.md` as the live list.** When the desktop copies a repository's own
  `TODO.md` over the vault's, the project keeps its live list as `Next_Actions.md`: its
  `@moi` lines join Next actions, the other open lines are Claude's queue (with Answer), and it
  is a key note. The mirrored TODO stays a link, never parsed.

### Changed

- A hand-off from an open note goes to the deepest project holding the note: a sub-project
  before its parent.
- An objective linked through a sub-project's note links that sub-project, not its parent; on
  a project page, a sub-project and its parent are "linked from" each other like any outside
  note.

### Fixed

- What's new after a sync no longer took a `Claude/Reports/` folder inside a mirrored
  repository for the project's own reports.

## [12.4.0] — 2026-11-06

The phone side of the desktop's Claude sessions, the rest of it: what the pull brought you,
hand-offs from anywhere, answers to Claude's questions, the latest report, and long technical
notes (outline, wide tables, Mermaid) that read well on the Fold.

### Added

- **What's new for you after a sync.** The sync digest now picks out, per project, what the
  pull brought that concerns you: `@moi` lines added or reworded in the live TODO, new Claude
  reports, and hand-offs your desktop ticked ("picked up"). The Daily screen's "From your last
  sync" card names them in a line per project; Vault activity lists them (tap a report to open
  it). Your own phone edits are never news, a mirrored TODO is never read, and sync stays manual.
- **Hand off from anywhere, typed.** Besides a project's page: from any open note (the 🖥
  button in its header links the note, on its own project), from the share sheet ("Hand off to
  desktop instead") and from the 🤝 on the Projects widget, all into one composer. A hand-off can
  be typed Task, Question or Decision, written as the `tâche:`, `question:` or `décision:` prefix
  the desktop can group by (`documentation/how-to/desktop-handoff.md`).
- **Answer Claude's open questions from the phone.** In Claude's queue, the TODO's questions
  (under a ❓ heading, typed `question:` or ending with "?") get an Answer button: one nested
  `  - 💬 yyyy-MM-dd — …` line under the question, which the next desktop session reads.
- **The latest Claude report on the project page.** The newest note under a project's
  `Claude/Reports/` opens the page in one line (its title and date, a tap opens it) and joins
  the key notes.
- **Long notes read better, on the Fold and everywhere.** A note with three headings or more
  gets an outline button (bottom right) that jumps to any `#`–`###` section; a table wider than
  the screen scrolls sideways instead of squeezing its columns; once you've scrolled far, a
  button brings you back to the top. Fenced code is never split or mistaken for a heading.
- **Mermaid diagrams, offline.** A ` ```mermaid ` block shows as a card (the kind of diagram
  and its first lines) with View diagram and Copy source. The diagram is drawn on the phone by
  the bundled Mermaid 12.2.0 (MIT, 5.2 MB asset, pinned) in a viewer that loads that script and
  nothing else: no network, every other request refused. If it can't draw, the source is still
  one tap away.

## [12.3.0] — 2026-11-06

Closing the loop between projects, objectives, evidence and load: what you link, log and ship
now shows up in the places that report on it.

### Added

- **Objectives show what they're linked with.** Open an objective's card to see its linked
  projects with their 14-day commit count: a link either way between the objective and one of
  the project's notes, or a tag that only that project's README carries. Below them are the
  notes outside the projects that link to it or that it links to (meetings, RFCs, finished
  board notes; journal entries aside). A tap opens the project or the note. A linked project's
  commits now count as progress, so an objective no longer reads "no progress for 3 weeks"
  while the work happens in its project.
- **The evidence report covers more than the log.** It now counts the period's meetings (with
  their recorded duration, or "durée non mesurée"), the commits and AI sessions of the projects'
  worklogs, the objectives that moved (milestones done, log material in the period) and a
  `## Par demandeur` breakdown (requests, open ones, off-ticket time per requester role). A
  new switch picks the scope: your work mode (the mission log and the work folders) or your
  personal mode (the projects outside the work folders, no log), each its own inbox draft.
  The optional Nano summary is now grouped by the role held and the concrete outcomes.
- **Load vs recovery shows where the week's load comes from.** A new card lists the last 7
  days of the mission log by role and by requester (off-ticket time, requests and how many are
  still open, refusals), the requests still open and your overdue `@moi` actions, with one tap
  to the mission log or to your actions. When the overload signal shows, its card names the
  heaviest role and requester too, on this screen and on the tools hub.
- **One tap to the 🧭 Coach.** "Ask Coach" on an objective, "Triage with Coach" in Load vs
  recovery and "Coach on this period" in the evidence report open the chat on the Coach preset
  with a short French brief already sent: the objective's open milestones, linked projects and
  latest log entries; the week's load against the usual one and what drains it; the period's
  roles, decisions and finished work. Measured facts only, under 1,200 characters, on the device.
- **Decision notes from the mission log.** A logged decision gets a "Create decision note"
  button: a short French ADR (context, options considered, decision, consequences) pre-filled
  with the decision, its role, who decided, who asked and its reference, written next to the
  log in `Décisions/` (encrypted when the log is) and never over an existing note. The entry
  links to it (`[ref:: … · [[ADR …]]]`), and the note opens so you can finish it.
- **Your shipping cadence and AI pairing at a glance.** The Projects screen opens on the last
  14 days across your visible projects (active projects, commits, AI sessions), and each project
  page shows the same figures for itself: sessions and the days they ran on, prompts and
  commits per session, tool calls, the most-used tools and the share of tokens read from the
  cache. All measured from the desktop worklogs, "not recorded" where an older worklog didn't
  write it; no cost estimate, no score.

### Fixed

- **Worklogs, hand-offs and desktop mirrors no longer count as "work completed"** in the
  evidence report: a work project's auto-generated worklogs used to pass for finished notes.

## [12.2.1] — 2026-11-06

The phone side of the desktop's Claude sessions: your TODO lines and Claude's queue on the
project page, and the desktop's copies kept read-only.

### Added

- **Your project TODO on the project page.** A project's live `TODO.md`, the list the desktop
  sessions and you keep in the vault, is now read. Its `@moi` lines join **Next actions** (yours
  first, then by due date, so the projects list and widget show them too), and its other open
  lines fill a new **Claude's queue** card right after: how many are open, the first three
  under their `##` heading, and a tap opens the TODO. A TODO the desktop copies from a
  repository (the "Mirrored automatically" banner) stays a link.

### Changed

- **Notes your desktop regenerates are read-only here.** The copies `repo_mirror.py` writes (a
  `mirror_of:` in their frontmatter: a repository's documents, Claude's memory) and the TODO
  copy `worktrace.py` writes open under a "Generated, edit the source on the desktop" banner
  instead of the editor: no Edit button, no vault-rules badge, nothing dropped into them, no
  Time Machine restore and no board move, since the next desktop run would overwrite the
  change. They stay listed, searchable and linkable.
- **A project page shows the notes you wrote.** Mirrored copies no longer count as next actions
  (their checkboxes are the source repository's), recent notes or key notes. Each mirror's
  index note stays as one key note, the way into all its copies.
- **Cortex leaves Claude's mirrored memory out.** The notes under a project's `Claude/Memory/`
  repeat what the desktop sessions already know and are noise for retrieval: they are no
  longer embedded, and the next indexing run drops their vectors without re-indexing the
  vault. The mirrored repository documents (`Repo/`) stay searchable, so asking what the next
  release holds still finds the roadmap.

## [12.2.0] — 2026-11-04

The Daily screen in your order, and Settings back the way it was.

### Added

- **Settings → Interface & Sound → Daily screen** is a page of its own: move each block up or
  down, and switch it on to keep it on the Daily screen or off to leave it in "More today". The
  Daily screen follows that order, on screen and inside the fold. On a wide screen, Timeline
  and Tasks still sit side by side when they follow each other.

### Changed

- **Settings is back in its 11.x order, with nothing folded away:** Integrations, Google
  Ecosystem, Intelligence, Knowledge Vault, Life OS Automations, Interface & Sound, About.
  12.0's "Your day" section and "Advanced" fold are gone, and the ten Daily switches that
  filled the top of the page became the **Daily screen** row.
- **Every Settings entry says what it opens,** in one line under its name: habits, house &
  chores, reminders, modes, mood tags, navigation bar, sound effects, the confidentiality guard
  and the RPG rules.

## [12.1.0] — 2026-11-04

Linking the phone with the desktops.

### Added

- **Projects (C11).** A page per `20_Projects/` folder, built from what the vault already holds:
  the last 14 days from the desktop worklogs (commits, AI sessions), "where you left off" (the
  newest worklog's commits), next actions (open checkboxes in the project's notes, yours first),
  the key notes (README, roadmaps, RFCs, the mirrored TODO), recent notes and every note outside
  the project that links into it. Pinned in the toolkit by default; work projects hide outside
  Work mode. A **Projects widget** shows the three most active projects and their next action.
- **Hand off to desktop (C13).** On a project's page, "Next: …" goes to the project's
  `Handoff.md`; a Claude Code `SessionStart` hook on the desktop that owns the project prints the
  open ones (`second-brain/scripts/handoff.sh`, read-only, each machine limited to its own vault
  folders by a local allow-list). Tick a line on either side to close it. Setup:
  `documentation/how-to/desktop-handoff.md`.

### Fixed

- **Durations in the Add box were read as clock times:** "2h de sport ce matin" became a moment
  at 02:00 and "réviser 1h" a task at 01:00. A time followed by "de / of / min / heure…" is a
  duration now, and mid-line a bare hour needs "à / at / vers…" to count ("16:30" and "14h30"
  still stand alone).
- A destination picked on the Add box's chip no longer sticks once the line changes meaning, and
  the floating **+** button no longer covers the "More today" header.

### Changed

- **The Projects page and widget are quick:** project summaries are cached and rebuilt only when
  a project note, the links or the day change (the page took ~10 s on the emulator, and the
  widget redid that work after every mood log or habit tick).

## [12.0.0] — 2026-11-04

"Simpler." The app had grown more surfaces than a busy day leaves time to learn. Nothing is
removed: everything is still one tap away, but the everyday path is short.

### Added

- **One "Add…" box on the Daily screen.** Type one line (or tap the mic) and it files itself:
  "acheter du pain" becomes a task, "14h appel banque" a moment at 14:00, "merci à…" a
  gratitude, "idée : …" an idea, anything else a scrap. A chip shows the guess; tap it to send
  the line somewhere else. Prefixes `t:` `m:` `g:` `i:` `s:` force a destination.
- **Evening check-in from the notification.** At 21:00 (Reminders; on by default) "How was
  today?" offers three one-tap moods; then type one line or something you're thankful for right
  in the notification. A line becomes a timeline moment, a to-do goes to tomorrow, an idea to the
  scratchpad. No need to open the app.

### Changed

- **A calm Daily screen.** Weather, mood & health, tasks and the timeline are shown; gratitude,
  countdowns, mantra, memory echoes, ideas & notes and the scratchpad wait in a **"More today"**
  fold whose summary counts what it holds. Settings → Your day → "Daily screen" chooses what is
  always shown.
- **Settings open on "Your day"** (Daily screen, habits, chores, reminders, modes, mood tags).
  Health Connect, Google, on-device AI, the notes index, the guard, RPG rules and import/export
  are under a folded **"Advanced"** section.
- **The toolkit shows the tools you pin.** The mission log, then your pinned tools (Boards,
  Meetings, Inbox by default), then "All tools"; the pin on each card moves it.

## [11.1.0] — 2026-10-19

Dogfooding feedback on 11.0.0.

### Fixed

- **On-device AI answered nothing but "maxOutputTokens must be between 1 and 256".** Every
  generation request asked ML Kit for 2,048 output tokens, which the Prompt API rejects; the
  pre-load sends a bare prompt, so the model still showed Ready and re-downloading it changed
  nothing. Requests now use the API's ceiling (256 tokens) through one shared builder.

### Changed

- **Your own names and icons for the modes, and a renamable tools hub.** Modes settings gains a
  "Names & icons" section: each mode (Work / Personal / Off by default) takes a name and one of 23
  icons, used by the Daily chip, the mode sheet, the settings, the Quick Settings tile's subtitle
  and every "hidden outside … mode" hint. The tools hub — the Daily chip that was also called
  "Work" — is now "Toolkit" by default and can be renamed too (the quick-actions widget follows).
  Both live in `context_modes.json`, so they sync; the tile keeps its per-mode drawable.

## [11.0.0] — 2026-10-18

The work-direction and dev/lead toolkit release, shipped for dogfooding before the rest of its
plan (`documentation/plans/2026-10-18-v11-work-and-dev-toolkit.md`).

### Added

- **Template forms, `/` commands and `[[` completion in the editor.** Choosing a template for a
  new note shows one field per `{{variable}}` (a date picker for date-like ones); `{{date}}`,
  `{{time}}` and `{{title}}` fill themselves, a blank field stays as a placeholder, and the
  template's frozen `date_created` / `date_updated` become today. While editing, typing `/` at the
  start of a line or after a space offers commands (date, time, checkbox, my action `@moi`, due
  date, callout, code block, table, heading, quote, link, separator), and typing `[[` offers the
  vault's note names, accents and case aside — never the notes the current mode hides.
- **Connections.** A Connections button on an open note lists its backlinks (with the line that
  links), its unlinked mentions — notes naming it as a whole word, outside links and code, found
  through the full-text index — each linkable in one tap (the text's own spelling becomes the
  alias), and the notes closest in meaning from the on-device search.
- **Snippets & runbooks** (Work hub). Every fenced code block of the vault in one list, searchable,
  filtered by language, each with a copy button. A runbook — a note tagged `#runbook` or kept in
  a `Runbooks` folder — plays step by step (its `##` sections, or its list): copy the step's code,
  mark it done, failed or skipped with a note, and finishing (or stopping) writes a French
  incident log to the inbox. A rendered note now lists its code blocks at the end, each with a
  copy button. Code is highlighted in C#, PHP and TOML too.
- **Sync digest and vault activity.** After a sync that pulls changes, the Daily screen says what
  came from the remote — notes new, changed and removed, and where — until dismissed. Vault
  activity (Work hub) shows that digest, commits per day over 30 days, the notes that changed most
  this week and the new ones, all from the git history and filtered by the current mode.
- **Fold: tabletop and drag & drop.** Half-folded like a small laptop, editing a note shows it
  rendered above the hinge and the editor below (until the keyboard opens), and a runbook shows
  the step above and its buttons below. Text, images and PDFs dragged from another app — a
  browser beside the app on the unfolded screen — drop into a note: text where you drop it
  (appended in reading view), files saved to the vault's attachment folder from its Obsidian
  settings (`99_System/Assets` here) and embedded as `![[Pasted image 20261018143205.png]]`.
- **Vault rules on the phone.** A note that breaks the vault's linting contract shows a count on
  its header: missing or misordered standard keys, quoting, a type the folder contradicts, an
  unprefixed status, uppercase tags, H1 count, links that don't resolve, CRLF, trailing spaces,
  no final newline. Advisory — the desktop mutator stays the reference — with "Fix what's safe"
  for the one-line repairs (missing keys at their place, quoting, line endings, final newline).
  Worklogs, the dashboard and private notes are never checked.
- **Inbox filing** (Work hub). Each inbox note can ask for a destination: the folders of the notes
  it reads like and links to (links count double), and the tags those notes share. Filing moves
  it with git, sets the destination's type and default status, adds the chosen tags in block
  style and touches `date_updated`, one key at a time.
- **Work hub and mission log.** A Work chip on the Daily screen opens the Work hub. Its first tool
  is the mission log: facts, decisions, requests, refusals and off-ticket time, each with the role
  you held, a status, minutes, who asked and who decided (as roles, never names), a reference and
  tags. One markdown file per month, one line per entry as Dataview fields so Obsidian can query
  them, in a vault folder of your choice (by default your first work folder) or encrypted in the
  private vault. Log from the app (dictation stays on the device), from the new Log and Work
  buttons of the quick-actions widget (now two rows of four) or from a Log tile in Quick Settings
  (after unlocking). Outside Work mode the log is hidden, but capture still works.
- **Leave & handover** (Work hub). Before leaving, pick a scope (a folder) and the dates: the app
  writes a handover draft to your inbox, in French — notes in progress and paused in the scope,
  the last month's decisions, open requests and refusals from the mission log, and the key dates
  during the leave, plus an optional on-device summary marked as such. In the three days after a
  leave, the Daily screen says how many work notes changed or appeared meanwhile (from the git
  history) and writes a "what happened" briefing on request. Leave periods and key dates are the
  ones set in Modes.
- **Evidence report** (Work hub). A month or a quarter of the mission log becomes a French draft
  for an annual review or a status meeting: counts by kind (with open requests), off-ticket time
  ("non mesuré" when no minutes were logged), breakdowns by role and by tag, the decisions,
  requests, refusals and facts, and the notes moved to done in your work folders during the
  period. Every number comes from the log; an on-device summary is optional and marked.
- **Boards** (Work hub). Any folder can be a board: its notes are cards in the vault's status
  columns (To do 📥, In progress 🏗️, Paused ⏸️, Done 🟢, Archived 📦), older statuses such as
  "active" or "🏗️ en cours" included. Moving a card rewrites only its `status` and `date_updated`;
  a card's next step, blockers and target date are `next_step`, `blockers` and `target_date` in
  its frontmatter, and late cards show in red. Columns sit side by side on the unfolded screen and
  in tabs when folded. "Export" writes a French synthesis for a status meeting to the inbox. The
  boards list syncs (`10_Journal/system/boards.json`); cards in work folders hide outside Work mode.
- **Objectives** (Work hub). Notes tagged `#objectif` are your objectives: their checkboxes are
  milestones (a due date as `📅 2026-12-01` or `[due:: 2026-12-01]`), ticked from the app with a
  surgical edit, and the mission-log entries sharing one of their other tags are listed as
  material for the review. An objective with no progress for three weeks is flagged. A weekly
  protected slot (day, start, length) sends a nudge when it starts — what is due within two weeks
  and what stalled — never outside Work mode.
- **Meetings & next actions** (Work hub). "New meeting" writes a French meeting note (agenda,
  notes, decisions, actions; its length in `duration_min`) to a meetings folder, by default
  `Réunions` in your first work folder. A meeting's decisions go to the mission log in one tap,
  never twice. Every `- [ ] @moi …` line in the vault is one of your next actions, soonest due
  first, ticked from the app. A week-by-week table shows meetings (and their time when
  recorded), requests and off-ticket time.
- **Load vs recovery** (Work hub). Eight weeks of work days: each day's load (meeting time and
  off-ticket time) against the next night's sleep, HRV and resting heart rate and the day's mood.
  For each, the average after heavy days (above your median load) and after light ones, with the
  number of days behind each, and the correlation when there are at least ten days — "a
  correlation is not a cause". An overload signal shows on the Work hub when the last seven days
  carry at least 30% more load than your usual week and a recovery measure is below your own norm
  (last night's recovery, the week's HRV or sleep, the week's mood). Hidden outside Work mode and
  while screen-share safe is on.
- **Modes: Work, Personal, Off.** A chip on the Daily screen and a Quick Settings tile switch
  modes. Outside Work mode, the folders marked as work disappear from the file list, search, AI
  answers and resurfaced notes; Off is for evenings, weekends and leave. A schedule (work days
  and hours) can switch modes automatically, a manual choice lasts until the next schedule
  change or midnight, and a leave period makes every day Off. **Screen-share safe** hides work,
  private and health content until it is turned off: the mood and health figures on the Daily
  screen, Life Stats and the mood history, and the Health, Companion and Mood widgets. Key dates get a countdown card on the Daily screen; work dates hide outside Work
  mode. The configuration lives in the vault (`10_Journal/system/context_modes.json`) so it
  syncs; the manual choice stays on the device. Settings → Modes.
- **Confidentiality guard.** Before every commit, what the change adds is checked against a
  list of protected names (clients, employers, people) and against secret formats (GitHub,
  GitLab, AWS, Google, Slack, Stripe and AI-provider keys, private keys, JSON Web Tokens,
  passwords in URLs, generated-looking `password=`/`token=` values). A finding holds the
  commit (fail-closed): nothing is recorded or pushed, the sync stops before the pull with
  "Sync held", and a notification and a Daily banner (counts only) lead to the review screen,
  where each finding can be opened, moved to the private vault (encrypted, clear copy deleted)
  or allowed in its note or folder. Only additions count: what is already committed never holds
  a later edit. Names match as whole words, ignoring case and accents, in text and new file
  names; a commit message that would name one gets a neutral message. The protected names and
  exceptions stay on the device in encrypted preferences — never in the vault, which would push
  them. Settings → Confidentiality guard.
- **Recovery on Life Stats.** Resting heart rate, heart rate variability (RMSSD) and sleep stages
  are read from Health Connect and saved with each day's health metrics. A Recovery card compares
  last night with your own previous 28 nights: in range, below your usual recovery (HRV more than
  one standard deviation under your norm, or resting heart rate more than one above), or better
  recovered than usual; deep / REM / light / awake time shows as a bar. The baseline needs seven
  measured nights, and nothing is estimated: a missing signal reads "not measured". The two new
  Health Connect grants are asked for from the card; Health Connect still counts as connected
  without them.
- **Prompt presets, and a Coach.** The chat's middle mode is now your presets, kept in
  `99_System/presets.md` so you can edit them in Obsidian: one `##` section per preset, with
  `notes: yes` to ground it on your notes and a `description:` for the menu. Tap the selected
  segment to switch presets or open the file ("Edit presets" writes the defaults the first time).
  Boardroom moved there, keeping its history, and **Coach** joins it: a pocket coach for a lead
  that rephrases, then asks one open question at a time. Whatever a preset says, answers stay in
  French, and a prompt is capped at 1,500 characters to leave Gemini Nano room.

### Changed

- **Sharing a web page saves the article, not the page.** The share screen was rebuilt. A shared
  link — alone, after a title, or after a highlighted passage — is downloaded the way a desktop
  browser asks for it and read in reader mode: the article without its menus, ads, comments and
  banners, code blocks with their language and spacing, absolute links and images (lazy images
  get their real source, tracking parameters go), with its title, site, author and date. A site
  that refuses the download or builds its text with scripts is rendered in a hidden browser; one
  that asks for a human check can be opened in the app ("Open it here"): pass the check, then
  "Import this page". Stack Overflow and its sister sites keep the question and its three best
  answers, accepted first; YouTube, Vimeo and Dailymotion links become a card (thumbnail,
  channel, description). The screen shows the title, folder, source and length, a preview or the
  markdown to edit, an optional on-device summary (three bullet points by Gemini Nano), and the
  passage you shared, kept as a quote. A page that can't be read is saved as its link with the
  reason. Notes follow the vault's frontmatter (plus `source`, `author`, `published`,
  `captured`), a title can no longer create folders, an existing note is never overwritten
  ("Title (2).md"), and a share from another app returns to it once saved. The
  `pixelbrain://import` link uses the same reader, and keeps the link when the page can't be
  read instead of dropping the import after its retries.
- **The AI search reads code as code.** Each fenced code block is now embedded as its own chunk,
  labelled with its language, instead of being packed into the prose around it; a `#` comment
  inside a fence is no longer taken for a heading, and a `#tag` line is no longer either. The
  vault is re-embedded once in the background. People notes (`99_Private/People/`, used by the
  coming People & 1:1s feature) are never embedded.
- **Search reads a full-text index.** Note bodies are searched through an SQLite FTS4 index
  (accent-insensitive: "reseau" finds "réseau"; every word is a prefix) ranked by BM25, with
  file and folder names first. It replaces a `LIKE '%…%'` scan of every note on each keystroke.

### Fixed

- **Notes the app creates follow the vault's frontmatter contract.** Voice captures, web
  imports, chat answers saved to the inbox and blank notes now carry the standard keys in
  order (title, date_created, date_updated, type, status, tags, aliases) with the type the
  folder implies and its default status, plus one `# H1`; new daily notes carry only `date:`.
  The vault's linter used to flag every phone capture, and the old daily-note template was the
  source of the `type: system` / `status: active` drift in the journal.

## [10.2.0] — 2026-10-17

The **vault insights** release. It ships the feature batch built with Antigravity (Gemini) —
note history, Memory Echoes, a vault link check, voice notes and a Boardroom chat mode —
after a full review and a hardening pass: the batch also carried data-loss bugs and
regressions, all fixed before this release (see
`documentation/plans/2026-10-17-antigravity-review-and-roadmap.md`).

### Added

- **Note history (Time Machine).** The history icon on a note lists its git commits and
  shows a real line diff (git's histogram algorithm, unchanged lines folded) against the
  current text. Restore asks for confirmation, can be undone from the snackbar, and is
  refused for a version git can't read (such as the commit that deleted the note) instead
  of emptying the note. Encrypted notes have no history view.
- **Memory Echoes on the Daily screen.** Notes untouched for at least two weeks —
  measured in git history, since clones and pulls rewrite file times — rotate daily among
  the 30 most forgotten. "Mark as reviewed" rests a note for two weeks; reviews are kept
  in the vault (`10_Journal/system/memory_echoes.json`), so they sync.
- **Vault link check** (Settings → *Check links & orphan notes*): dead wiki-links and
  orphan notes, with the share of healthy notes. Embeds, attachments and fenced code are
  not counted as dead links.
- **Voice notes** from the Daily screen's action menu: to-dos go to the day's tasks, the
  rest becomes an `00_Inbox/` note (with the transcript), linked from one timeline line.
  Structuring uses Gemini Nano when it is ready and an offline heuristic otherwise.
- **Boardroom** chat mode: three short expert takes on a technical question —
  architecture, security, delivery — and a decision, grounded in your notes.
- **Move to another folder** from the rename dialog; **Delete** for timeline entries,
  tasks and private notes; *RPG & Gamification Rules* reachable from Settings;
  Johnny-Decimal badges on sub-category folders.
- **Health bonuses are granted.** Step goal (+50 VIG), sleep goal (+25 MND) and a high
  mood × activity synergy (+30 MND), each at most once per day — the bonus code existed but
  read a path that doesn't exist, so it never paid out.
- `![[image]]` embeds render, resolved like Obsidian (by path, then by name anywhere in
  the vault) from the file index, in notes and chat.

### Changed

- **Dictation is transcribed on the device** — private journal, Daily voice note and chat
  mic — with a Listening dialog showing the live transcript. If the device can't recognize
  French offline yet, the language pack is requested; Chat and Daily may then use the system
  recognizer with a "may use the network" notice, the private journal never does.
- **Cortex retrieval is contextual.** Each indexed chunk carries its note's title, folder
  and heading (the index is rebuilt once after updating), the notes handed to Gemini Nano
  are budgeted to fit its input window, and the answer only cites what the model saw.
  Cortex stays grounded — it says when your notes don't cover a question — and Spark has
  its own creative persona.
- **Commit messages name what changed** ("projects: update plan", "journal(2026-10-17):
  update daily note"), read from the staged diff; encrypted notes are never named.
- **Smoother note rendering.** Markdown is parsed off the main thread, and image embeds
  are resolved in memory instead of on the disk.
- The 470 MB embedding model is memory-mapped from the APK instead of copied to the cache.

### Fixed

- **Templates load again.** Template lookups read a database table nothing ever filled;
  they now read the vault file.
- **No more lost lines in the daily note.** Timeline entries, tasks, scraps and gratitude
  are burned as one line each, and the parser only reads that line: a multi-line entry
  (the Add/Edit moment dialogs allowed one) lost everything after its first line on the
  next re-parse. Line breaks are now folded into " · ", and the dialogs are single-line.
- **The daily mantra survives a cold-start rebuild** instead of resetting.
- **Google Calendar**: the day window is right on DST days and events show in the device's
  time zone. **Google Tasks**: a task completed in the app stays completed across syncs.
- The sleep-goal slider no longer overwrote the step goal; large XP grants level up more
  than once; a widget task toggle grants XP; the habit widget logs the habit's target value.
- Archived habits are kept in the vault export; archived chores no longer trigger reminders.
- Imported articles: YAML-safe frontmatter and non-ASCII titles kept in file names.
- An invalid date in an `/event` command no longer crashes; callouts scale with the screen
  density; two moods logged in the same minute no longer duplicate.

### Removed

- The unused ML Kit proofreading/rewriting/summarization, MediaPipe and AICore SDK
  dependencies.

## [10.1.0] — 2026-09-10

The **dogfooding release**: two months of daily use reported lags, a weather card that
stopped refreshing after returning to the app, and screens that never refreshed on their
own. A full-app review fixed the root causes — and the data-safety bugs it found on the
way. Sync stays manual; everything else now refreshes by itself.

### Fixed

- **The weather card refreshes again after a resume.** The reverse geocoder's error
  callback was never implemented, so any geocoding error — typical right after a
  resume, before the network is back — suspended the weather fetch forever. Every
  external wait (cached location, active fix, geocoder, HTTP) is now bounded and the
  city name can no longer hold up the forecast. The last reading shows instantly from a
  30-minute cache, a failed refresh retries three times, the card re-checks each time
  the app returns to the foreground, and pull-to-refresh forces a network fetch. A reading
  fetched elsewhere in the app (the day's board, the briefing) now shows on the card at once
  instead of staying hidden behind "Weather unavailable", and an empty forecast response is
  logged instead of failing silently. Past days use Open-Meteo's real archive host (the old
  path did not exist).
- **Screens follow the real day.** Daily, Habits, Stats, Mood and the file browser's
  "today's note" captured the date once, so they went stale after midnight in a
  long-lived process. A new `AppClock` follows midnight, clock/time-zone changes and
  every return to the app.
- **Steps, sleep and automatic habits refresh on their own.** They used to update only
  when a screen was created or on a manual sync; today's Health Connect metrics and the
  health-driven habits are now refreshed each time the app comes to the foreground (at
  most every 5 minutes), and the Daily and Stats screens re-read them when they change.
- **Widgets no longer show zeros or stale numbers.** Health Connect only answers a
  foreground app, so a background snapshot rebuild published zeros; it now uses the
  metrics saved by the last foreground refresh. The periodic system widget update
  rebuilds the snapshot, and task edits and Google imports refresh the widgets too.
- **Unreadable vault JSON is never overwritten.** A mood day, a year of habit logs or
  the gamification profile that failed to parse was rewritten from defaults; the file is
  now moved aside (`<name>.corrupt-<time>`) before anything is written.
- **Private journal: wrong passwords are refused, saves are atomic.** Any password was
  accepted on unlock, so a typo encrypted new notes with the wrong key and replaced the
  stored password; unlock now verifies it against existing notes. A crash mid-save
  could truncate a note; encrypted writes are now staged and atomically renamed, and a
  title containing `/` can no longer write outside the private folder.
- **Nothing typed right before leaving is lost.** Closing the note editor, the Daily
  Second Brain or the private journal within the typing pause dropped the last edits;
  they are now saved when the screen goes away.
- **Vault writes can no longer mix.** Concurrent saves of one note shared a `<name>.tmp`
  file, so one could publish the other's half-written bytes, and temp files lived inside
  the vault where a commit could pick them up. Each write now uses its own temp file,
  staged outside the vault.
- **Pulling while editing no longer reverts the pulled version.** The editor kept its
  pre-pull copy and the next keystroke saved it over the remote change; with nothing
  unsaved it now adopts the pulled file.
- **Renaming or moving the open note keeps it on its new path** — the next save used to
  recreate it at the old one.
- **Sync is sturdier.** Pull-to-refresh runs in the application scope (leaving the screen
  mid-sync could cancel it between commit and push); a forced sync waits for a busy git
  lock instead of silently doing nothing; the indicator can no longer stay stuck on
  "Syncing"; git network operations time out after 30 seconds instead of hanging; a push
  the remote rejects is reported as a failure; a stuck Google authorization can no
  longer hang the cycle; and a failed Google fetch no longer empties today's events and
  tasks.
- **Reminders and the nightly burn stay on time.** WorkManager's `UPDATE` kept the old
  schedule, so a changed reminder time was ignored after the first run and daily jobs
  drifted later every day; runs are now pinned to their wall-clock time and re-pinned
  after each run. The nightly burn no longer retries forever on a deterministic failure.
- **Web imports validate every redirect.** Only the first URL was checked, so a public
  page could redirect the fetch into the local network; every hop is re-validated and
  must resolve to public addresses (IPv6 literals and every numeric IPv4 spelling
  included), and links shared from other apps go through the same guard. The vault path
  jail also rejects sibling folders that merely share the vault's name prefix.
- **Smaller fixes.** Two mood check-ins in the same minute crashed Mood history. Editing
  a chore un-archived it and reset its order. Headings typed inside Ideas/Notes were
  dropped (or switched sections) on ingest, and `/event` lines re-created their timeline
  events after a restart. Updating a habit's value granted its XP again on every update,
  fast double taps rewarded twice, and level-ups left the XP bar over-full. Health Connect
  asked for only three of the permissions it needs. A chore never marked done counted as
  clean. A second chat message started a parallel answer. Share intents and deep links
  were replayed after an activity recreation. After the first login the mood, habit and
  chore screens stayed empty until a restart. Pull-to-refresh on an open note did
  nothing. The Second Brain save indicator never showed, and the Daily mantra ignored the
  saved one. An AI failure could be written into an imported article as its summary.
  "Export all to vault" failed silently when the remote was ahead. On-device search could
  crash when indexing and a chat search ran at once.

### Changed

- **Local changes are pushed in the background, batched.** Editor saves, habit toggles,
  mood entries, chores, tags, private notes and imports write locally and queue a single
  commit + push 15 seconds after the last change, instead of a network round-trip per
  change. Nothing is pulled automatically.
- **Mood tags edited on another device appear after a sync** instead of after a restart.
- **Faster everywhere.** Git operations no longer walk the whole `.git` folder first and
  saves no longer stage the working tree; XP grants and config exports no longer
  re-index the entire vault, and vault scans run one at a time in a single transaction;
  habit statistics are computed off the main thread from indexed logs; reconciles write
  only what changed; the note editor no longer recomposes the whole screen per keystroke,
  and Markdown rendering and editor highlighting are built once; private-journal keys
  are derived once per session instead of on every autosave; on-device search caches
  parsed vectors; average heart rate is aggregated by Health Connect; Keystore and TLS
  setup moved off the main thread at cold start; a preference write no longer wakes every
  settings observer.

### Added

- Regression tests for the Daily board's refresh contract (day rollover, unsaved typing,
  weather cache/retry/resume, `/event` duplicates), habit statistics, task-completion
  detection, the private-vault key cache, wall-clock work scheduling, sync lock and
  cancellation handling, git push/commit behaviour, import URL classification, daily-note
  headings and concurrent atomic writes.

### Removed

- Dead `MorningBriefingSection` composable.

## [10.0.0] — 2026-07-22

The **final-release milestone**: first release-signed, R8-minified build shipped to the
daily-driver device. Release-hardening week — every keep-rule gap that only bites in
minified builds was found and fixed (web import, Gson models, frozen widgets), the UI
was unified in English (the AI keeps answering in French), fenced code finally
highlights, the two highest-risk untested sync paths got regression harnesses, and
lint went from 157 warnings to zero.

### Fixed

- **Daily-note frontmatter no longer degrades over repeated burns.** The burner
  received the YAML *without* its `---` fences and appended it verbatim, so the second
  burn of a day emitted an unfenced block (breaking Obsidian properties) and the third
  reset it, silently dropping user-added keys. The burner now always re-fences.
  Reported by the new round-trip test harness.
- **AI source citations are now tappable.** The source chips under a RAG answer open
  the cited vault note (chat → file browser detail pane) instead of doing nothing —
  the last dead button in the app.
- **Widgets froze in release builds — fixed.** WorkManager instantiates its
  `InputMerger` reflectively by class name; R8 stripped the no-arg constructor of
  `OverwritingInputMerger`, so every Glance widget re-render job died with
  `NoSuchMethodException` (found while dogfooding the first minified release
  candidate). Targeted keep rules added for InputMergers and Glance
  `ActionCallback`s.
- **Rebase-conflict backups now actually happen for committed edits.** JGit reports a
  committed-vs-committed conflict as `STOPPED` with a `null` conflict list, so the
  documented "abort then back up the local files" flow silently backed up nothing
  (the data only survived inside the local commit). The provider now reads the
  conflicted paths from git status while the rebase is stopped and writes the
  timestamped backups after the abort — making the "your local changes were saved"
  sync message literally true. Also: `NOTHING_TO_COMMIT` now counts as a successful
  pull, and `UNCOMMITTED_CHANGES` surfaces an error instead of a bogus success.

- **Cancelled syncs no longer masquerade as sync failures.** Every git/repository/AI
  `catch (e: Exception)` that converted failures into results (JGitProvider's 10 op
  wrappers, Mood/Habit/VaultDiscovery repository parse-and-push paths, the Gemini Nano
  download stream) now rethrows `CancellationException` instead of swallowing it, so a
  cancelled coroutine unwinds cleanly rather than surfacing a bogus `SyncState.Error`
  or polluting logs.
- **Explicit save-and-sync now stops on a rebase conflict instead of pushing.**
  `FileRepository.syncRepository` treated a conflicted pull as non-fatal and relied on
  the subsequent push being rejected; it now stops immediately with the same
  actionable "Sync conflict: your local changes were saved" failure the foreground
  `SyncOrchestrator` cycle reports, and never attempts to push into diverged history.

- **Release builds no longer risk silently breaking web import, health synergy or the
  gamification stat mapping.** R8 keep rules added for the flexmark html→markdown
  converter (reflection-driven; used by the share-target / `pixelbrain://import`
  pipeline) and for the two Gson-reflected types living outside the kept packages
  (`DailyHealthMetrics`, the `Attribute` enum) — the same release-only failure class
  as the old OpenMeteo weather bug.
- **Release logcat no longer prints personal data.** The Google account e-mail and
  vault file paths were logged at levels that survive minification (`Log.i`/`w`/`e`);
  they are now debug-only (stripped by R8) or scrubbed, and the last `println` calls
  are gone.

- **Fenced code blocks are finally syntax-highlighted.** Ten languages (kotlin, java,
  javascript, json, yaml, bash, python, markup/HTML, markdown, clike) with the usual
  aliases (`kt`, `js`, `sh`, `yml`, `md`, `py`…), light/dark theme following the app
  surface. Grammars are vendored from Prism4j (Apache-2.0) plus a hand-written bash
  grammar; a manual locator avoids the kapt-only bundler, so the KSP-only toolchain
  is untouched. Unknown languages still render as plain text.

### Removed

- Dead code: `GenerativeModelStub` (unreferenced mock AI) and the unused
  `BiometricHelper` (the private vault drives `BiometricPrompt` directly).

### Changed

- **The UI now speaks one language: English.** The app was a mixed English/French
  bag; every hardcoded user-visible string (screens, dialogs, buttons,
  accessibility descriptions, messages, widget + shortcut labels) is now unified
  in English to match the device's system language. The **AI keeps answering in
  French** by design (v9.4.0 French-first AI, `AiLanguage` directive, fr-FR
  dictation) — that layer is untouched. Technical identifiers (routes, persisted
  keys, date patterns, vault markdown headers) are intact; `stringResource`
  externalization remains planned post-v10.
- `DailyBriefingRepository` restructured to drop all `!!` unwraps (smart-cast-friendly
  cache handling), rethrow cancellation, and log through `Log.d` instead of `println`;
  the dead "freshness" computation in `DailyDashboardRepository.getOrGenerateBriefing`
  was removed (the cache row is keyed by date — its presence is the policy).

### Added

- **Regression tests for the two highest-risk untested paths**: the daily-note
  burn→parse round trip (external Google-sync keys must survive — the "items triple on
  every sync" bug class, 25 tests) and the JGit rebase-conflict abort/backup recovery
  flow with a real JGit repo harness (6 tests).

## [9.4.0] — 2026-07-20

Two dogfooding follow-ups: on-device AI now answers in **French**, and Mood **activity
tags are user-managed** in a dedicated, vault-synced settings page.

### Added

- **Mood Tags settings page** (`Settings ▸ Life OS Automations ▸ Manage Mood Tags`). Add,
  remove and reorder the activity tags offered when logging a mood. This list is now the
  canonical source for the mood check-in sheet (previously a hardcoded, categorized list).
  It is stored as `10_Journal/data/config/mood_tags.json` in the vault, so it **syncs across
  devices via git** — seeded from the former defaults on first run, written + pushed on the
  first edit. Historical mood entries keep the tags they were saved with; curating the list
  only changes what is *offered* going forward. Backed by the new `MoodTagRepository`.

### Changed

- **All on-device AI output is now in French.** Chat, daily briefing/quote/weather advice, the
  RPG Oracle quest, folder insight (map-reduce), private-journal writing assist
  (improve / continue / inspire), Markdown beautify and the web-import summary all reply in
  French. Prompts were rewritten in French prose (the strongest steer for Gemini Nano) and the
  explicit "answer in French" directive is centralised in the new `data/ai/AiLanguage.kt`. The
  chat scaffold labels in `LocalAiManager` were translated too so the surrounding structural
  language reinforces the response language.
- **The mood check-in sheet reads the curated tag list** instead of the hardcoded categorized
  activities. Known/seed tags keep their original icons; user-added tags get a generic tag glyph.
- **Speech-to-text is pinned to French.** The private-vault dictation and the Cortex chat voice
  input now request `fr-FR` (`RecognizerIntent.EXTRA_LANGUAGE` / `EXTRA_LANGUAGE_PREFERENCE`)
  instead of the device default, so dictated notes and prompts transcribe in French.

## [9.3.0] — 2026-07-17

Home-screen widget suite + app actions, a full English localization pass, and three
dogfooding fixes.

### Added

- **Seven-widget home-screen suite** (Jetpack Glance). The "Pixel Dashboard" Companion
  widget is now *responsive* (compact → full: hero + XP bar, habits/tasks/chores progress
  rings, steps/sleep/heart-rate, vitality graph, quick-action row). Six new widgets:
  - **Health Today** — steps goal bar + sleep / heart-rate / active / calories / distance /
    hydration tile grid.
  - **Mood Check-in** — one-tap emoji mood logging straight from the home screen.
  - **Habits** — today's scheduled habits, tap to complete (writes vault + Room + XP).
  - **Today's Tasks** — daily-note tasks, ticked off in place.
  - **Chores Due** — chores due today, mark done to earn their effort as XP.
  - **Quick Actions** — six deep-link buttons (capture, daily, mood, habits, chores, ask).
- **App shortcuts.** Six launcher long-press shortcuts (Capture, Daily, Mood, Habits,
  Chores, Ask) with custom icons, routed through a new whitelisted `pixelbrain://open` /
  `pixelbrain://capture` deep-link contract that also backs the widget taps. Navigation is
  deferred safely when a widget/shortcut is triggered while logged out.
- **Richer widget snapshot.** `WidgetSnapshotManager` now aggregates full Health Connect
  metrics plus habit/task/chore progress into the shared snapshot, and `WidgetUpdateManager`
  refreshes the whole suite at once.

### Fixed

- **Gamification profile could be wiped to level 1.** `GamificationRepository.updateState`
  mutated the in-memory state, which is only hydrated when the Habits screen opens
  (`loadState()`). A widget quick-action (or any early caller) firing before hydration mutated
  the *default* state and saved it over the real profile — a single widget-chore tap reset a
  level-9 profile to level 1. `updateState` now bases every mutation on the freshest **on-disk**
  state, and the profile is hydrated on app startup. (The vault is git-backed, so a wiped profile
  is recoverable from history.)
- **Widgets couldn't be resized / cropped their content.** `maxResize` was capped (~4:3);
  it's now opened up (720×800) with `minResize` on all seven widgets, and the Companion +
  Health widgets are responsive (`SizeMode.Responsive`) so a larger widget reveals more content
  (rings → health → vitality graph / second tile row) instead of truncating.
- **"Analyze Folder" produced no AI summary.** The map step aborted the entire folder
  analysis on the first per-file failure — and Gemini Nano returns empty responses fairly
  often — so a single miss killed the run. It now re-probes model readiness up front, skips
  soft per-file failures (noting how many were skipped), and only fails when the model is
  genuinely unavailable or zero files summarized.
- **Snackbars hidden behind the floating nav bar.** Every remaining snackbar host (Daily
  note, Home, Chat) now lifts above the `ExpressiveNavBar` via `NavBarClearance`, matching
  the earlier Settings fix.
- **Nav-bar shadow too bright in dark theme.** The primary-tinted elevation shadow read as a
  glowing halo on dark surfaces; it is now dimmed toward black with lower elevation on dark
  themes (derived from the resolved surface luminance, so it tracks the actual theme).

### Changed

- **Full English localization.** All remaining French user-facing text is now English —
  dialogs, the Life Stats screen, settings, login, crash screen, and the on-device AI prompts
  (chat persona, oracle, briefing, private-journal assist, folder insight), which now also
  instruct the model to answer in English. The daily-note markdown burner writes an English
  "Ideas / Second Brain" section header; the parser still accepts the legacy French header so
  existing notes keep round-tripping.
- Version bumped to **9.3.0** (`versionCode` 930).

## [9.2.0] — 2026-07-17

Life-OS sync repair and configurability, surfaced during pre-dogfooding.

### Added

- **Import All / Export All config buttons** in Settings, replacing the old
  "Export & Sync All Configurations" + "Force Import Habits" pair. Each covers
  Habits + Rooms + Chores. Import runs the same `syncWithFileSystem` bridges the
  sync cycle uses (the first-sign-in mirror sync does not), so a fresh login can
  force the full import on demand; Export writes all three back and pushes.
- **"Show all habits" toggle** on the Habits screen — a Today / All segmented
  control. "Today" keeps the scheduled-for-today view; "All" lists every
  configured habit (grouped identically), so habits scheduled for other days are
  reachable without waiting for their day.
- **First-class chore `sortOrder` + `archived`.** Both round-trip through
  import/export (no longer stripped), chores order by `sortOrder`, and archived
  chores are hidden from the dashboard.

### Fixed

- **Chores/rooms importing as 0 (silent).** A hand-seeded `chores.json` without
  `lastDoneDate` deserialized it to `null` (Gson ignores Kotlin defaults), hit
  `ChoreEntity`'s NOT NULL column, and rolled back the whole rooms+chores
  transaction — so both imported as zero and only reappeared after an in-app
  edit. The importer's absent-prone fields are now nullable + coalesced.
- **Settings toasts hidden behind the floating nav bar.** The Settings snackbar
  is lifted above it (`NavBarClearance`) so import/export results are visible.

### Changed

- Version bumped to **9.2.0** (`versionCode` 920). Room DB **v29** (chore
  `sortOrder`/`archived` columns; destructive migration re-imports from vault).

## [9.1.0] — 2026-07-17

Navigation, settings, and launcher-icon polish for the pre-dogfooding build,
plus the "living" weather icons and the redesigned launcher chip that landed
after 9.0.0.

### Added

- **Stats as a Life-OS hub.** The Life Stats screen now has top-bar shortcuts to
  Habits and Chores, and Habits & Chores each show a Stats shortcut. Navigation
  is back-stack aware: opening Habits/Chores from Stats (or Stats from either)
  returns to the exact screen you came from instead of stacking new copies —
  handy on the folded display where those tabs aren't in the navbar.
- **"Living" weather icons.** Colourful custom vector illustrations (sun,
  partly-cloudy, rain, snow, storm, fog, unknown, offline) replace the flat
  Material glyphs, rendered untinted with a subtle bob + breathe animation.

### Changed

- **Launcher icon redesigned & re-padded.** New duotone "pixel-brain chip"
  (cyan→magenta processor die + pins with a centred brain) on a solid white
  background, with a matching Android-13 themed monochrome layer and status-bar
  notification icon. Inner padding increased (foreground **and** monochrome now
  scale to 0.75) so the pins clear Android 16/17's tighter adaptive masks,
  including the 7-sided "cookie" mask.
- **Settings reorganized.** "Ordre de la barre de navigation" and "Effets
  sonores" moved out of *Life OS Automations* into a dedicated **Interface &
  Sound** section; *Knowledge Vault (RAG)* now sits beside *Intelligence* (both
  are the on-device brain). Section order tidied.
- Version bumped to **9.1.0** (`versionCode` 910).

### Fixed

- File-list **"No results"** empty state now uses a crossed-out magnifier
  (`SearchOff`) instead of a plain search glyph.
- Cleared two Android Lint errors: `SettingsScreen` resolves its host Activity
  via a `ContextWrapper` walk, and `MoodCalendar` reads the locale from
  `LocalConfiguration`. `lintDebug` is green.

## [9.0.0] — 2026-07-17

Stability, data-safety and security hardening pass (full code review), plus a
reader-mode web importer and GitHub OAuth Device Flow login.

### Added

- **"Login with GitHub" (OAuth Device Flow).** New `GitHubDeviceAuthService` /
  `GitHubDeviceAuthRepository`; the login screen shows a user code, opens the
  browser to approve, and drops the resulting token into the same secure store
  the PAT flow uses. Requires an OAuth App client id in `local.properties`
  (`githubOauthClientId`); hidden otherwise. PAT login is preserved.
- **Reader-mode web importer.** `ImportWorker` now strips chrome/ads/nav,
  scores the DOM for the densest article body, rewrites image/link URLs to
  absolute, extracts Open-Graph metadata (title/author/date/site/hero image),
  and emits clean Obsidian-flavoured markdown with source + AI-summary callouts.
- **Cold-start data recovery.** `DailyDashboardRepository.rehydrateTodayFromDiskIfEmpty()`
  rebuilds today's board (dashboard/timeline/tasks/scraps/gratitude) from the
  last burned markdown after a destructive Room migration; extracted
  `DailyMarkdownParser` (the inverse of `MarkdownBurner`) with round-trip tests.
- **Import URL SSRF guard.** `ImportUrlValidator` (unit-tested) + a user
  confirmation dialog gate the public `pixelbrain://import` deep link.
- **Tests.** New JVM suites: `SyncOrchestratorTest`, `DailyMarkdownParserTest`,
  `ImportUrlValidatorTest`, `SafeFileProviderTest`.

### Fixed

- **Data loss on schema bump (CRITICAL).** Today's board / scraps / gratitude
  are now continuously burned to disk (start of every sync cycle + on app
  background) and the nightly burn runs **23:50 daily, unconditional** (was
  23:00 gated on device-idle/battery, which could defer for days).
- **Silent sync stall.** A rebase conflict now stops the cycle with a visible
  `SyncState.Error` instead of aborting, failing the push, and reporting Success.
  A failed push likewise surfaces an error. Conflict backups now capture the
  clean local file (post-abort) instead of merge-marker garbage.
- **Structured concurrency.** `CancellationException` is rethrown across the
  sync cycle and `LocalAiManager` instead of being swallowed into an error toast.
- **Sync serialization.** `SyncOrchestrator` and `FileRepository.syncRepository`
  now share a `GitSyncCoordinator` lock so explicit saves and the foreground
  cycle can't interleave; `JGitProvider.setRemote` runs under the git mutex.
- **Folder-insight overwrite.** Viewing an AI folder summary can no longer save
  itself over the previously-open note.
- **Unsaved-edit flush.** The background auto-save flush now reads live state
  (`rememberUpdatedState`) instead of a stale value captured at file-open.
- **Release logging leak.** OkHttp `BODY` logging (which included GPS query
  params) is gated behind `BuildConfig.DEBUG`.
- **Crash loop.** `GlobalExceptionHandler` bails to the platform handler after
  repeated rapid crashes instead of relaunching the crash UI's restart loop.
- **Worker retries.** `ImportWorker` retries transient failures (capped);
  `DailyExportWorker` no longer retries permanent failures forever.
- **Atomic writes.** `SafeFileProvider.atomicWrite` uses `Files.move(ATOMIC_MOVE)`
  (no delete-then-rename crash window).

### Changed

- Version bumped to **9.0.0** (`versionCode` 900).
- Heavy file-list sorting moved off the main thread (`MainViewModel`); the chat
  history query respects `WhileSubscribed`; Mood-repo import no longer holds a
  Room transaction across the filesystem walk.

## [7.0.0] — 2026-05-20

Security-hardened release with R8 minification, an upgraded native vector
search engine, persistent chat history, and a Google integration narrowed to
import-only.

### Added

- **Persistent chat history.** New `ChatRepository`, `ChatDao`, and
  `ChatMessageEntity` back a durable conversation log; `ChatViewModel` rehydrates
  from Room and `LocalAiManager` performs augmented inference over prior turns.
- **Manual RAG indexing control.** Settings → Intelligence now exposes a
  user-triggered re-index action wired through `SettingsViewModel` and
  `IndexingWorker`; the worker also runs automatically at application startup
  and after every successful `SyncOrchestrator` cycle.
- **Encrypted private notes.** `PrivateNoteRepository` and `NoteRepository`
  gain encrypted-content paths; `VaultDiscoveryRepository` keeps the file index
  aligned with the new encryption flag on `EmbeddingEntity` / `FileDao`.
- **Upgraded vector search engine.** `VectorSearchEngine` is rewritten with a
  native component (`app/src/main/cpp/CMakeLists.txt`, `stub.cpp`) and a second
  bundled model asset (`assets/sentences_encoder.tflite` alongside
  `universal_sentence_encoder.tflite`). Indexing throughput on Pixel 9 Pro Fold
  is materially improved; ProGuard rules updated to keep the native bridge.
- **Splash screen + async login resolution.** `MainActivity` resolves the
  saved-token / login state off the main thread behind a new `SplashScreen`
  composable, eliminating a cold-start frame stall.
- **Release signing + process-aware init.** `app/build.gradle.kts` ships a
  release signing config; `PixelBrainApplication` short-circuits initialisation
  for the `:crash` process so the crash UI never re-enters Hilt graphs.
- **Unified AI persona / French prompts.** `LocalAiManager` and `ChatViewModel`
  share a single persona definition with localised French prompt scaffolding.
- **Semantic theme tokens.** New `ui/theme/SemanticColors.kt` plus tuned
  `Theme.kt` palette; multiple surfaces (chat, daily, gamification, homeos,
  journal, lifeos, lifestats, login, mood) migrated to the semantic tokens.

### Changed

- **R8 minification + resource shrinking are now enabled for release.**
  `app/proguard-rules.pro` was expanded with comprehensive keep rules for Hilt,
  Room, kotlinx-serialization, JGit, MediaPipe, Generative AI, and the new
  native vector engine; release builds also strip logs automatically.
- **`CryptoManager` is suspend-only and CPU-bound work runs on
  `Dispatchers.Default`** instead of blocking callers.
- **Google sync is import-only.** `CalendarSyncWorker` and `TaskSyncWorker`
  were removed; `GoogleCalendarRepository`, `GoogleTaskRepository`,
  `TaskRepository`, and `DailyDashboardRepository` were simplified to one-way
  read paths. Calendar/task entities (`DailyTaskEntity`, `TimelineEntryEntity`)
  and their DAOs shed the outbox/write surface accordingly.
- **`SyncOrchestrator` triggers indexing after a successful sync** and emits
  richer logging across `GoogleAuthRepository`, `GoogleCalendarRepository`,
  and `GoogleTaskRepository`.
- **Chore sync hardened.** `ChoreRepository` gains conflict-aware merge logic;
  `ChoreDao` and `HomeRoomDao` expose the queries it needs.
- **Health metrics refactor.** `HealthMetricsRepository`, `HealthConnectManager`,
  and `SyncHealthDataUseCase` were restructured around the migrated Room
  schema; `IndexingWorker` moved from `data/ai/` to `data/workers/`.
- **Background sync waits for device idle.** `WorkManager` constraints on the
  remaining periodic workers now require `setRequiresDeviceIdle(true)`.
- **Crash UI restricts technical stack traces to debug builds.**
  `CrashActivity` only renders raw stack frames when `BuildConfig.DEBUG` is
  true; release builds show the user-facing message.
- **Gemini Nano lifecycle remains fully decoupled from inference** (carried
  forward from the prior `Unreleased` block): `LocalAiManager.generateResponse`
  fast-fails with `NanoException.Unavailable` when the model is not `Ready`;
  Settings → Intelligence orchestrates download / progress / "Manage storage"
  and `GeminiRagManager.generateWithLocalEngine` routes through the same gate.
- **DailyNoteViewModel, LifeStatsViewModel, ChatViewModel, AutomateHabitsUseCase**
  refactored to consume the new vector engine + repository surfaces.

### Removed

- **`DailyBriefingWorker` and `HealthSyncWorker`** — superseded by
  `DailyExportWorker` + on-resume orchestration.
- **`CalendarSyncWorker` and `TaskSyncWorker`** — Google integration is
  import-only; outbox/write paths deleted from the Google repositories.
- **`allowBackup` and sensitive path/metadata logging** — `AndroidManifest.xml`
  disables auto-backup; repositories no longer log absolute vault paths.
- **`GenerativeModel.warmup()`** — first inference pays a one-time ~6 s load on
  Pixel 9 Pro Fold; subsequent calls run in ~2.7 s.

### Security

- App data backup is disabled (`allowBackup="false"`).
- Stack traces are gated behind `BuildConfig.DEBUG`.
- Release builds enable R8 minification, resource shrinking, log stripping,
  and ship a dedicated signing configuration.
- Sensitive file paths and metadata removed from production log statements.

## [6.1.0]

Baseline at the time this changelog was introduced. Historical changes prior to
this entry are preserved in the git log (`git log --oneline`).
