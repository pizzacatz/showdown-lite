# Changelog

Every build that goes to the `latest` GitHub release has a version. The version shows in the app under
**Options → About**, and in the release title.

## How versions work

- Format: `MAJOR.MINOR.PATCH` (semantic versioning, still `0.x` while the app is young).
  - **MINOR**: new features or visible changes (new screens, options, behaviour).
  - **PATCH**: fixes only.
  - **MAJOR**: stays `0` until the app is considered stable.
- `app/build.gradle` holds both numbers: `versionName` (e.g. `0.6.0`) and `versionCode`
  (`major*10000 + minor*100 + patch`, e.g. `600`). Android only installs an update over an older
  build when `versionCode` is higher, so always bump both together.
- Each release adds a section at the top of this file, newest first, then is tagged `vX.Y.Z` in git.
- `tools/publish_apk.sh` builds the APK and publishes it as the rolling `latest` release, titled with the
  version.

Versions before 0.6.0 were assigned afterwards to the commits that shipped them.

## 0.100.0

- Replays: a **Full log** button puts the whole battle in the log at once, opened at the turn on screen. **Watch ▶** on a turn plays the replay from there.
- Replays: double-tap the log to give it the whole screen. Double-tap again, or press Back, to return to the replay, which waits meanwhile.
- Replays: Notes, Compact, Full log, Train and Music are all the same kind of on/off button now, with names that don't change.

## 0.99.0

- New option, off by default: **Watch replay button**, under "When a battle ends". It opens the replay of the battle that just ended, whether or not replays are saved.
- Battle log: a stat change from an item (Mirror Herb, Weakness Policy, a terrain seed) shows its triangles and "now +X" like any other. Showdown words these lines differently, and the log didn't recognise them.

## 0.98.0

- History: the record at the top now counts the battles your filters and search leave, so searching a name shows your record against them. Won and Lost only choose which battles are listed.
- History: a battle against someone you have met more than once shows your record against them. Tap it for all of those battles.
- History: filters for player, format, team and period in one row, as in Reports. The player list shows your record against each, most played first. The search box is at the top too.
- History: battles can be ordered newest, oldest, longest or shortest first.
- History: Back takes off the last filter before it leaves the page, as in Reports.

## 0.97.0

- Reports: Back undoes your last tap before it leaves the page. It takes off the filter you just set (an opposing Pokémon, a team, one four, a period) or returns to the tab you were on, where you had scrolled to.

## 0.96.0

- The full log closes by itself when the battle ends, so the result, Play again and Back to menu are there at once.
- Going back to a menu page returns to where you had scrolled, not to its top.

## 0.95.1

- Fixed: the app could close by itself when a search ended the instant it began (a very fast match or cancel) with Background battles on. This was there since 0.28.0.

## 0.95.0

- Android's Back goes one step back everywhere. In a battle it closes the full log first, then the target picker or the Switch tab; once the battle is over, the next Back goes to the main menu, like "Back to menu". While a battle is still being played, Back never leaves it: with nothing left to close, the app goes to the background, as before.
- On the menu pages Back returns to the page you came from. It used to go to a fixed one: opening Account from the Battle tab and going back landed on More.
- The notification icon is the app icon's ball and "!" instead of a white circle.

## 0.94.0

- Today's focus is now a switch, off by default: Options → Home screen → "Today's focus". Off, it is gone from the Battle tab, team preview, Reports and new battle reviews. A focus you had set is kept and comes back when you turn it on.
- Button corners follow one set of sizes. Fight, Switch, Send, the training answers and other short buttons are squarer, and a Pokémon picked at team preview keeps the shape of its tile.

## 0.93.1

- The "Skip turn" and "Team sheet" buttons on the battle scene have squarer corners, like the app's other small buttons, and "Team sheet" is taller, so it is easier to tap.

## 0.93.0

- A "Skip turn" button sits on the battle scene while a turn plays: tap it to jump straight to where the battle stands now. Options → Scene and sound → "Skip turn button" turns it off.

## 0.92.0

- The bot label check has no button any more: press and hold your name on the Account page. If the account isn't marked as a bot, it says you are a human.

## 0.91.0

- Account has a "Check for bot label" button: it asks Showdown's login server whether your account is marked as a bot right now, and says so either way.

## 0.90.0

- Sign in works with the phone's password manager: it can fill the name and password, and offer to save them after you sign in. The app itself still never stores the password.

## 0.89.1

- Replays, compact log: a turn's training notes start on a line of their own. The first one ran on from the end of the turn's last move.

## 0.89.0

"Turn N, looking back" names the moves, in the battle log and in replays:

- A call about their play says which move they used: "Ninetales-Alola · Move Blizzard" instead of "Ninetales-Alola · Move". Battles already played keep the old wording.
- Every move named there is in its type's colour, like the moves in the rest of the log.

## 0.88.2

Matching with ladder bots can be switched off again:

- It is off unless you turn it on, and Showdown is told so at each sign-in. Showdown had started switching it on by itself.
- The switch is now called "Match with ladder bots", in Options under "When a battle ends". It was called "Messages from bots", which isn't what it does.
- If Showdown has marked your account as a bot, which makes it ignore the opt-out, the app says so when you sign in.

## 0.88.1

Damage estimates with Mega switched on for the turn:

- Floette, Greninja, Meowstic and Tatsugiri now use their Mega's stats and ability. The switch did nothing for them before.
- The weather or terrain the Mega's ability sets now counts, such as the sun from Charizard Y. So does Fairy Aura, for every Fairy move while it is on the field. The speed line and a move's shown type and power follow it too.
- Type coverage on the Teams page uses the right Mega for the same Pokémon.

## 0.88.0

- Private coaching records include submitted choices, targets, timing, team and review data, even when a move never appears in the replay.
- Options → Private coaching can send battle records and later corrections to your own HTTPS receiver. Sending starts off. Check the last success and waiting count or retry from Options.
- App backups include coaching files. Deleting match history clears the local records and queue. Replay files stay separate.

## 0.87.1

Nothing visible: three things that could hold on to memory are closed off.

- A start-up callback kept the app's first screen in memory after Android had closed and rebuilt it (a theme or font-size change, say), for as long as the app stayed open. It is now dropped once it has run, and when the screen closes.
- After an update check that went as far as installing, the installer's listener stayed registered with the screen that started it. It now lets go after the installer's last answer.
- The log's colouring kept the last battle after its screen closed. It lets go with the screen.
- The win-rate chart no longer makes a small throwaway object on every redraw.
- Lint's one "static field leak" warning was a false alarm (the app-wide context, not a screen) and is marked as such.

Measured on the emulator before the change: 8 battles in a row and 40 page switches left the app's memory and view count where they were after the first battle.

## 0.87.0

- Reports → Your team, "Your Pokémon": each row now shows how often the Pokémon came. A bar under the name is filled for the battles it led and outlined for the battles it waited in back; the empty rest is the battles it stayed home. The share is written under it ("81% of battles").
  - A third column, "Back", gives your win rate when it was brought and did not lead.
  - The Mega win rate moved from its own column to a line under the name, for the Pokémon that Mega Evolved.
- Reports → Your team, new card "Your fours": the four Pokémon you brought together, most brought first, with the record. A four is the same four whoever led; the two shown filled are the pair that led it most. Listed from 5 battles up; 5 to 9 is marked "early".
  - Tapping a four shows only its battles in every report. A "One four ✕" filter appears first in the filter row; tapping it, or the four again, shows every battle again.
  - A line under the list names the Pokémon you leave at home most.

## 0.86.2

- Reports: a long Pokémon name in a three-column row ("Amoonguss" in Opponents) is no longer broken across two lines in the middle of the word. The name is drawn a little smaller so the word fits; two names still wrap between words.

## 0.86.1

Fixes from the third audit.

- Restore: a restore the app did not live to finish is now undone completely. Files it had put where there were none before (a first history file on a fresh install, say) used to stay behind; they are now taken away again on the next start.
- Reports: tapping "Toughest brought" opens the Opponents list in the same order. "Toughest" there now ranks by win rate when the Pokémon was brought, from 5 battles up, so the list starts with the Pokémon the summary named. It used to rank by "on their team", from 3 battles.
- History: search and Won / Lost / To review look through every battle, not only the newest 150. At most 150 cards are drawn at a time; a line under the list says so when more match.
- Battle: a move button shows Weather Ball's power as 100 in weather, and Terrain Pulse's as 100 on terrain for a grounded user, as the damage estimate already counted it.
- After a loss: the box under "Why did you lose?" shows the review's "one correction" when that is what you wrote, as the between-games box does.
- Reports: a team filter left over from another format is cleared before the battles are counted, not after.
- Options: the backup row says what it leaves out (saved replays and the sign-in).

## 0.86.0

- Study and Train: a priority move that can't reach a foe says so on its chip. The chip for that foe reads "blocked", in the grey of "immune". The move is not disabled and can still be picked. Event shows nothing, as the game itself shows nothing.
  - Psychic Terrain blocks priority into a grounded foe only: the chip for a Flying or Levitate partner still shows the matchup.
  - Armor Tail, Queenly Majesty and Dazzling count only when the ability is known: seen this battle, on the open team sheet, or the Pokémon's only ability. It is never guessed. Mold Breaker and its kind go through the ability, not through the terrain.
  - Priority from abilities counts too: Prankster status moves, Gale Wings at full HP, Triage's draining moves, and Grassy Glide on Grassy Terrain. A status move normally has no chip; it gets one when it is blocked.

## 0.85.1

- Team preview: your six are now tiles in two columns, like the Switch tab, not six full rows. The battle page does not scroll, and with Train's "Call their lead" row above them the last rows ran off the bottom of the screen and could not be tapped. All six now fit, with the four places above them.
- A tile's colour says lead (filled blue) or back (outlined); the "lead" and "back" words on the rows are gone with the rows.

## 0.85.0

- Team preview shows your picks as four places above the list: the leads, then the back. A lead is a filled blue tile and a back pick an outlined one, the same colours History uses for who led and who came in later. Tapping a filled place takes that Pokémon out, and the ones after it move up.
- The list rows are coloured the same way and say "lead" or "back".
- The team is still sent on the fourth tap; there is no confirm step. The "Pick 4 in order" line is gone, since the places say it.

## 0.84.0

Fixes from the second audit:

- Restoring a full backup could leave a mix of old and new data if replacing one file failed part-way, and then said nothing had changed. A restore is now all or nothing: old files are kept until the new ones and the settings are all in place, and put back if any step fails. If the app is closed in the middle, the next start finishes or undoes it.
- A battle is recorded under the team that was sent for it. Changing or editing the team in use during the battle can no longer put the result on another team or another version of it.
- History decides won or lost by your side of the battle, not by the name the app is signed in under at that moment (the same weakness 0.82.8 fixed on the result screen).
- Between games of a set, "What will you change next game?" now shows the correction you wrote. It only looked at the longer note.

Changes:

- Reports → Summary: "At a glance" is now two plain lists that say what they cover. "These battles" follows the filters: the last 20, the best lead, the toughest Pokémon brought. "Your training" is about all your battles: Elo, calls right, to review, today's focus.
  - Wins and losses in the last-20 strip are filled and hollow marks, so they read without colour.
  - A rate from 5 to 9 battles is marked "early".
  - "Toughest" counts the battles a Pokémon was brought to, not every team it was on at preview.
- "To review", here and in History, now covers every battle, not only the newest 150.
- Train and Study: in doubles, each Pokémon's tab above the moves shows what it has chosen ("Lunge → Beedrill"). Options → Mode has a switch for it in each of the two modes; Event never shows it. The tabs are 46 high, up from 30.
- The battle timer is amber from 30 seconds and red only for the last 10.
- The report filter row fades at its right edge, to show there is more to scroll to.
- Light theme: green, red and hint text are darker, for contrast on white. Dark theme: hint text is lighter.
- A move name too long for its button shrinks to fit instead of ending in "…". The doubles move buttons are 2 taller so the second matchup chip is whole.

## 0.83.0

- Reports → Summary now opens with an "At a glance" card: seven figures that were spread over the Battle tab, History and the report's tabs. A tap on each leads to the page with the detail.
  - **Last 20 battles:** record, win rate and a mark per battle, oldest on the left. Opens History.
  - **Elo:** your rating in the format you played last and its change over that format's last 20 battles. Opens Account.
  - **Best lead:** the pair you win most with, from 5 battles up. Opens Your team.
  - **Toughest to face:** the opposing Pokémon you win least against, from 5 battles up, and only if you do worse against it than you do overall. Opens Opponents, sorted by Toughest.
  - **Calls right · 7 days:** your graded Train calls of the last week. Opens the scorecard.
  - **To review:** the count of History's "To review" list. Opens that list.
  - **Today's focus:** as on the Battle tab. Opens the focus picker.
- The record, best lead and toughest follow the report's filters. The rating, the calls and the focus are about you, whatever is filtered. Every rate shows its count.

## 0.82.9

- With the phone's text size turned up, four labels were cut off or ran into each other. They now shrink to fit instead: the Reports tabs, the format names on the Battle tab, the move names on the move buttons and the matchup chips under them. Nothing changes at the normal text size.

## 0.82.8

- Fixed: a battle that ended while the app was reconnecting could say "You lost" on a battle you won (the history had it right). The result screen went by the name the app was signed in under at that instant, which is a guest name for a moment after a reconnect; it now goes by your side of the battle.
- Nothing else changes on screen. The last large part moved out of the main file: what the server sends (`ServerMessages`), signing in (`SignIn`) and finding a battle (`Matchmaking`). `MainActivity` is down from 8,717 lines to about 2,300.
- 12 more tests, 63 in all: team fingerprints, what changed between two versions of a team, forms counted as one Pokémon, the moves read from a log, and the saved replay file.

## 0.82.7

- Replays: the turn slider and the speed slider now have spoken names for screen readers.
- Lint's six touch warnings are settled: each is a gesture on a spot (a name in the log, a drag, the scene's long press), not a button, and says so in the code.
- Measured, not changed: with 1,051 battles in the history, each page is rebuilt in 2 to 21 ms on average (33 ms at worst) and the battle controls in about 3 ms, so redrawing pages whole stays as it is.

## 0.82.6

- Nothing changes in the app. Publishing is safer:
  - Every version now also gets its own release (`v0.82.6` and so on) that is never replaced, so older builds stay downloadable. Each has the file's SHA-256 and that version's changes as its notes.
  - The rolling "latest" release the updater reads is edited in place instead of being deleted and made again, so the app is never without an update source.
  - A build is published only if it is signed with the same key as every build before it, and is the version it claims to be. The key is unchanged; it is now named in a file outside the repository. `RELEASING.md` describes the steps and what to do if the key is ever lost.
- Build settings that the next major Gradle version removes are gone.

## 0.82.5

- Nothing changes on screen. The battle screen's code moved out of the main file into four of its own: the controls (`BattleControls`), the damage estimates and speed check (`BattleCalc`), the team sheets and the damage tables after a battle (`BattleSheets`), and Study, Train and Event modes (`TrainCalls`). `MainActivity` is down from 8,717 lines to under 3,000.
- 10 more tests, 51 in all: switching, fainting, forced switches, being dragged out, Ally Switch, exact HP for your own side, and reading a battle again after a reconnect.

## 0.82.4

- Nothing changes on screen. Three more parts moved out of the main screen's code into their own files: the Battle tab (`HomePage`), History and saved replays (`HistoryPages`), and Reports, game plans, the focus and the battle review (`ReportPages`). `MainActivity` is down from 8,717 lines to about 5,400; what is left is mostly the battle screen and the connection.

## 0.82.3

- Nothing changes on screen. The Options page, the full backup and restore, and the version and update rows moved out of the main screen's code into their own file (`OptionsPage`), the second step of the split. `MainActivity` is down from 8,717 lines to about 7,530.

## 0.82.2

- Nothing changes on screen. The Teams tab, the team chooser and the team editor moved out of the main screen's code into their own file (`TeamPages`), the first step of splitting that file up as the audit recommends. `MainActivity` is about 950 lines shorter.

## 0.82.1

More from the code audit. Nothing looks different.

- **The team in use is remembered by the team itself**, not by its place in the list. Adding, copying,
  deleting, reordering or restoring teams can no longer leave a different team in use. The first start after
  updating carries your current choice over.
- **Saving the match history no longer holds up the screen.** Starring a turn, writing a review or opening a
  starred replay rewrote the whole history (up to 10,000 battles) as text before the screen could move on.
  That work now happens in the background, and a rewrite that a later one replaces is skipped.
- **Tests.** 41 unit tests now, with new ones for the saved teams, the match history file, reading and
  writing team text, the type an ability gives a move, and a first real battle log run through the battle
  reader (`app/src/test/resources/battles`).

## 0.82.0

- **Back up everything.** Options → Your data has "Back up everything to a file" and "Restore everything
  from a backup file". The backup is one zip with your teams (with their notes, and the ids that tie them to
  their history), match history, team versions, game plans, replay notes and stars, training calls, friends
  and options. The team backup in the Teams menu is unchanged: it is Showdown's own text format, which has no
  room for notes or history.
  - Left out: your sign-in, and saved replay files (they are in their own folder already).
  - Restoring first shows what the backup holds beside what is on the phone, then replaces everything and
    restarts the app. A file that isn't a backup, is damaged or comes from a newer version is refused and
    nothing changes. Restore is off during a battle.
- **Publishing checks.** `tools/publish_apk.sh` now refuses uncommitted changes, a `versionCode` that doesn't
  match `versionName`, and a version with no section here; it runs the tests and lint before building, and
  retries creating the release. A GitHub workflow runs the tests, lint and a build on every push.

## 0.81.2

Reliability fixes from a code audit.

- **Android 8 crashes.** The app read its own version with a call that only exists from Android 9, at
  startup and in the update check, and loaded the Pokémon icon sheet with one that only exists from
  Android 12. Older phones now get the older calls.
- **Deleting a team could change the team in use.** With teams A, B and C and C in use, deleting A left B
  in use. The team in use now stays the same team.
- **"Check for updates" when the check fails.** With no connection, or when GitHub didn't answer, it said
  "You have the latest version." It now says "Couldn't check. Try again when you're online." A failed
  check also no longer hides an update that was already found.
- **Tests.** First unit tests (`./gradlew testDebugUnitTest`), for the two fixes above. They use JUnit and
  org.json as test-only dependencies; the app itself still has none. Lint now passes with no errors.

## 0.81.1

- **Moves whose type an ability changes.** With estimates hidden (Train and Event, or the estimate option
  off), a move button showed the move's printed type and worked out effectiveness from it: Primarina's
  Hyper Voice with Liquid Voice read "Normal" and 1× where it is Water. The button's type, colour and
  effectiveness, and the target picker, now use the type the move really has: Liquid Voice, Pixilate,
  Aerilate, Refrigerate, Galvanize, Dragonize and Normalize, and also Weather Ball, Terrain Pulse and Tera
  Blast. A Mega's ability counts once Mega Evolve is switched on for the turn. The damage numbers in Study
  already did this.

## 0.81.0

- **Notes in the team builder.** A team's page has a Notes section between its Pokémon and Type coverage:
  a text box for your own words on the team, which grows with what you write. It saves with the team when
  you leave the page, and a copy of the team keeps it. Tap the NOTES heading to fold it away.

## 0.80.4

- The message under the replay's "Key turn" button is reworded and now gives the count: "Key turn 6: Pyos
  took a 3–2 lead in Pokémon and never lost it." It says "you" when the lead was yours.

## 0.80.3

- Turning vibration off with the Home icon still gave a tick when Tap feedback was on: the header behind
  the icon is itself a button, and the tick came from that. It is silent now.

## 0.80.2

- **Taking a star off in a replay.** If the turn stays in the "★ ▶" list after its star is removed, a
  message now says why: the turn has a note, or it is the turn you named as deciding the battle. History's
  card also updates its ★ count when you come back from the replay; before, it kept the old count until the
  page was rebuilt.

## 0.80.1

- With Tap feedback on, the vibration icon on Home felt backwards: a tick when turning vibration off and
  almost nothing when turning it on. Turning it off is now silent, and turning it on gives the tick.

## 0.80.0

- **Home header.** The "Online" pill is a dot again: green when online, red when offline, gray while
  signing in or not signed in. Left of it is a vibration icon; tapping it turns all vibration on or off
  (the same switch as Options → Vibration), with one short buzz when it turns on.
- **Account says why you are offline.** With no connection, the Account page starts with a card that
  says "Showdown is offline" (the phone's internet works but the server has failed to answer at least
  twice in a row), "Your phone is offline" (no Wi-Fi or mobile data) or "Connecting to Showdown…", with
  a "Try now" button.
- The bottom tabs stay on the Account page.

## 0.79.3

- **Format buttons keep their colour.** On Home the blue button no longer moves to the format you queued
  last: the first format that is not a best-of set is always blue, best-of sets are always green, and the
  rest are gray. "Last played" is shown only in the button's small text, now on best-of sets too.

## 0.79.2

- The "›" between names in the log's "Order:" line is the text character again. 0.79.1 had changed it to a drawn chevron, which was not asked for. The drawn arrows in call and note lines stay.

## 0.79.1

- **Drawn arrows in the training notes.** The call lines, notes and "Learned" lines the app writes into the
  log now use the same drawn arrow as the rest of the log, in the battle and in the replay, in both log
  styles. The call panel, the graded-calls box and the review sheet use it too.
- The "Order:" line's "›" between names is a drawn chevron.

## 0.79.0

- **Today's focus.** A card on the Battle tab, under your team, holds the one thing you are working on.
  Tapping it opens a picker with your weakest areas from the last 14 days of calls (an area needs 8 graded
  calls, and more than 1 miss in 7), a box for a focus in your own words, and "No focus". The card shows
  the day's games, how many you reviewed and held it in, and your calls on it.
- **The focus at team preview.** One line under the battle scene in Study and Train. Event hides it.
- **The review sheet asks about the focus.** Three chips (Held it, Partly, Lost it) and the calls from that
  battle that were about it. A new "One correction" box ("Next time I will…") comes first; the longer
  note is behind "More notes".
- **A review note for each day.** Saving a review writes `review-YYYY-MM-DD.md` beside your replays, under
  four headings: the goal, the decision that cost each loss, the numbers, and the correction.
- History cards show the correction.

## 0.78.0

- **Stars.** ⋮ → "Star turn N" marks a turn to come back to, in every mode including Event; the same item
  takes the star off. A starred battle shows "★ 2" on its History card and is in "To review" until its
  replay has been opened.
- **Notes on a turn.** ⋮ → "Add a note" (Study and Train) writes a line of your own on the current turn and
  stars it.
- **The training tools write into the battle log.** After each turn: your calls, how each went, and the
  estimate you were shown. When turn order or damage narrows an opposing Pokémon's stats: a "Learned" line
  with what is left. Also a line when Protect is used again (with its odds) and when Fake Out or First
  Impression can no longer be used. Event shows none of these while it is played, but keeps them.
- **In the replay viewer** your stars, notes and the turn you said decided the battle are under their turn's
  heading. A ☆ button stars the turn on screen, and "★ 2 ▶" steps through the starred turns. "Notes off / on"
  in the log's header adds the calls and "Learned" lines at the end of the turn they belong to; off, the
  log is the battle's own. This is only there for battles played from this version on, opened from History.
- **Calls in Study.** Options → Mode has two switches, off to start with: call their play, and call their
  lead. The damage and Speed calls stay in Train, where the numbers are hidden. The scorecard counts calls
  made in Study apart from Train's.
- History cards say which mode a battle was played in, and the search finds "train", "study" or "event".
- If the connection drops and the log is drawn again, your marks and the notes so far come back in one block.

## 0.77.1

- Type effectiveness is back on the move and target tiles in Event mode: the game itself shows it.
- Train and Event show how many turns weather, terrain, Trick Room, Tailwind and screens have left, in the
  log's turn line, as Study does: the game shows these too. "Look up the field" is gone from the ⋮ menu.
- Event mode: holding a Pokémon, or tapping its name in the log, no longer opens its details. Train and
  Study still do, and so does the replay viewer in any mode.

## 0.77.0

Three ways to play, chosen in **Options → Mode** or the battle's ⋮ menu.

- **Study** shows every estimate, deduction and guess, as the app did before.
- **Train** hides the numbers while you choose. Once every Pokémon has its choice the app asks you to call
  the turn, and the last answer sends it. While you wait it shows the estimate beside each call; when the
  turn has played out, a line above the controls says how many calls were right and spells out the misses
  (tap it for all of them). The calls, each with its own switch:
  - the damage you deal: knockout, half or more, or less, one call per target;
  - their play: a move, Protect or a switch, for each opposing Pokémon;
  - who moves first (off to start with), graded against the Speed the app knows;
  - the damage you take (off to start with): whether each of yours lasts the turn;
  - their lead, at team preview.
  A call is set aside, not marked wrong, when a damage roll could have gone either way, when a critical
  hit, a miss or Protect meant it was never tested, and when Speed ranges overlap. With under 20 seconds
  on the timer the calls are skipped. "Skip the calls" sends the turn without them.
- **Event** shows no aids, notes or prompts, and cannot be left until the battle is over.
- A phone that already had the app starts in Train; a new install starts in Event.
- **Training scorecard** (More, and Options → Mode): how each kind of call has gone over 7 days and all
  time, and what you miss most. "Save misses" writes those as a flashcard deck file (Fluency Trainer's format).
- **Train in the replay viewer:** the "Train" button stops a replay at the start of each turn and asks what
  the other side does, then plays the turn and grades it. "Switch sides" calls for the other player.

Study also shows more:

- **⋮ → What is known:** each opposing Pokémon seen so far with the stats it can still have (value and
  points), marked where turn order or damage has narrowed them, plus its item and alignment.
- **What an opposing Pokémon can't do this turn:** "Their moves" marks a move "locked" when a Choice item
  holds it to another, "spent" for Fake Out or First Impression after its first turn out, and "1 in 3" on
  Protect after a Protect. "What is known" says the same in words.
- **Switch tiles** say what the opposing Pokémon on the field could do to the one coming in ("takes ≤57%",
  or "may be KO'd").
- Weather, terrain and screens count 8 turns when the Pokémon that set them is known to hold the item
  that extends them.

Reviewing:

- The review sheet has **"The turn that decided it"**, kept with the note in History.
- Between games of a set there is a box for what you will change next game. It opens the same review sheet.

## 0.76.1

- The "Damage calcs" button is gone from the end screen and from between games of a set. Damage calcs
  is still in the ⋮ menu in both places.

## 0.76.0

- **Damage calcs is in the ⋮ menu during a battle**, for any of your Pokémon against any of theirs seen so
  far. It starts from the field and stat changes as they are now, and changes nothing in the battle.
- **After a battle the top-right button is the ⋮ menu instead of "Leave".** It has Options, Damage calcs,
  Their team sheet and Leave. "Back to menu" on the end screen is unchanged.
- **Damage calcs: stat changes and Helping Hand.** Under "Change", each of the two Pokémon picked has
  five boxes (Atk, Def, SpA, SpD, Spe): a tap raises a stat one stage, holding lowers it. Helping Hand
  can be switched on for either side.
- Helping Hand is now counted in the log's "expected" damage notes and when damage narrows their stats
  (before, a hit under Helping Hand taught nothing).

## 0.75.0

- **Damage now narrows their stats.** A hit you take is exact, so it rules out the Attack or Sp. Atk
  investments that could not have dealt that number. A hit you land rules out combinations of HP and
  Defense or Sp. Def investment. Every later estimate for that Pokémon (your moves, their moves, the log's
  "expected" notes, the calcs after the battle) uses what is left, and it carries through a best-of-three.
  Nothing is learned from a hit the estimate may not fully follow: an unknown item or ability, Helping
  Hand, a berry or Substitute in the way, multi-hit moves, a hit survived on 1 HP, and a list of abilities
  the estimate does not model (Sheer Force, Analytic, Friend Guard and others).
- **Damage calcs: the field can be changed.** "Field: … Change" opens weather, terrain, Trick Room, and
  Tailwind, Reflect and Light Screen for each side. It starts as the field was at the end.
- **Abilities added to the estimates:** Liquid Voice (sound moves become Water), Dragonize, Fire Mane,
  Supreme Overlord and Aura Guard.

## 0.74.0

- **Damage calcs after a battle.** The end screen (and the screen between games of a set) has a
  "Damage calcs" button. Pick any Pokémon you brought and any of theirs that showed up: it lists what each
  of your moves does to it and each of its moves does to yours, with the field as it stood at the end and
  everything learned about their set during the battle. A Pokémon that fainted is measured from full HP
  ("2HKO"); one still standing from the HP it had left ("KO"). A "Critical hits" switch recounts everything
  as critical hits. The Speed of the pair is under it.
- **Last Respects** now counts your fainted Pokémon (50 more power for each). It was estimated at 50 power
  before, in battle as well.

## 0.73.1

- Tapping a format while the app is reconnecting or signing back in no longer starts a second sign-in.
  The search is queued and starts once you are signed in (dropped if that takes more than a minute).
- Sending while there is no connection can no longer close the app, and a failed sign-in request is
  reported as a failed login instead of an error.
- If the app does close unexpectedly, the next start shows the crash report once, with a Copy button.

## 0.73.0

- Speed learned from the turn order carries through a best-of-three: games 2 and 3 start with the ranges
  the earlier games narrowed.
- It also survives a reconnect in the middle of a battle. It is still lost when the app is closed.

## 0.72.0

- The app learns Speed from the turn order. When one of your Pokémon and an opposing one use moves of the
  same priority, the one that went first was at least as fast, so the opposing Pokémon's Speed range in the
  Speed line and the order line narrows for the rest of the battle (the other way round in Trick Room).
- Only Speed values the Pokémon can really have count: with the alignment on the sheet, each number of
  Speed points gives one value, so a "?" becomes a firm "›" as soon as the remaining values are all on one side.
- Turns that prove nothing are skipped: different priority, a switch, a Mega Evolution of yours that turn,
  Prankster, Quick Claw, After You and the like, and an opposing item or ability the app has not seen.
- Live battles only, and what was learned is lost if the app reconnects mid-battle.

## 0.71.1

- Speed order and the Speed line place an opposing Pokémon better when the ladder has no usage data for it
  (Latios, new in Reg M-D, was placed as if it had no Speed points): a Pokémon with base Speed 80 or more
  is now taken as fully invested in Speed.
- The stat alignment on an open team sheet now sets the assumed Speed points: one that raises Speed means
  full Speed, one that lowers it means none. The range beside the name is unchanged.

## 0.71.0

- After a loss, the end-of-battle screen has a text box under the "Why did you lose?" tags. Tap it to
  write what happened in your own words; the note is kept with the battle in History and shows in the box.
- The review sheet opens with the keyboard up and the cursor in the note.

## 0.70.1

- Revival Blessing works: its prompt now lets you tap a fainted Pokémon to revive (healthy ones are
  greyed out). Before, only healthy Pokémon could be tapped and the server refused them.

## 0.70.0

- Speed order: under the speed line, a second line lists everyone on the field in the order they move
  (for moves of the same priority), first to move on the left. Blue is yours, red is theirs, the Pokémon
  you are choosing for is underlined, and a yellow "?" between two names means their Speed ranges
  overlap. Under Trick Room the order is reversed and the line says so. It follows the Speed check option.
- Notes on a Pokémon: write a note on any opposing Pokémon and it shows at team preview whenever that
  Pokémon is across from you. Add one from the "+ Note" link at team preview, or by holding a Pokémon in
  Reports → Opponents (the note then shows under its name there). Tap a note to change it; save it empty
  to remove it.

## 0.69.0

- Full battle log: when a Pokémon loses or regains HP to an item, ability, move effect or status and
  Showdown's sentence does not say which ("lost some of its HP!"), a tag names it, such as "Life Orb".
- Reports → Summary has a "Where you lose" section: the opposing Pokémon and opposing lead you do worst
  against, and your own weakest lead, back pair and Pokémon. Only results at least 5 points under your
  overall win rate are listed. Tap a row for the full list.

## 0.68.1

- Full battle log: a spread move keeps its "spread" tag when one target protects itself and the other
  is hit, and when both block it. The damage estimate check uses the spread reduction in those cases too.

## 0.68.0

- Full battle log: a move's box now holds only its name, in its type's colour. The type name, category,
  power and priority no longer sit inside the box.
- Tapping a move shows those properties as coloured tags: type, category (Physical orange, Special
  blue, Status grey), power, accuracy (green, yellow or red), priority (green or red).

## 0.67.0

- Taps in the full battle log, in battles and replays. Tap a Pokémon's name for its details (the same window as holding it on the scene). Tap a move for what it does: type, category, power, accuracy, priority and effect. Tap a turn header to fold that turn to one line with its two biggest events; tap again to open it. Details in [docs/battle-log.md](docs/battle-log.md).

## 0.66.0

- Detailed battle log. The full log (Showdown's wording, in battles and replays) keeps every sentence and adds to it: who a move was aimed at; the move's type, category, power and priority in its box; a multiplier tag (4×, 2×, ½×, ¼×, 0×); what is left after every hit at the right edge of the line (exact HP for your Pokémon) with an HP bar; a move that did nothing crossed out with the reason; a fainted Pokémon's name and a used-up item crossed out; odds on critical hits, misses, flinches and side effects; stat changes as arrows with the running total; status badges; a blue or red edge on each action; Pokémon icons; nested cause and effect; a dotted underline on newly seen moves, items and abilities; coloured bands for faints (with the count left), weather, Trick Room, terrains, Mega Evolution, each game of a best-of-three and the result; the field and the Pokémon left in each turn header; how long each turn took; an end-of-turn rule; and the order things moved in. In live battles it also flags damage well outside the estimate, names your moves that are newly in knock-out range, flags an opposing Pokémon that moved first when it should not have, and shows the move you had chosen when your Pokémon could not move. **Options → Detailed battle log** turns it off. Every element is explained in [docs/battle-log.md](docs/battle-log.md).
- Wording: a 4× hit now reads "It's extremely effective!" and a ¼× hit "It's mostly ineffective...", in the log, in replays and in the scene's messages.
- Fix: damage estimates for opposing Pokémon in Champions random battles were far too high (move buttons, "Their moves" and the new estimate check).
- Fix: "fell" in "fell for the taunt" is no longer coloured as a stat drop.

## 0.65.0

- Their moves: ⋮ → "Show their moves" during a battle lays a table over the scene with what each move of the opposing Pokémon on the field would do to each of yours, before it is used. Moves are in boxes of their type's colour; "KO" marks one that would knock that Pokémon out from its current HP; status moves show no number. With an open team sheet all four moves are listed and the item, ability and alignment are the real ones. Without one, only the moves already used are listed. A tap on the table, or ⋮ → "Hide their moves", puts it away; it stays as you left it for the next battle.

## 0.64.0

- Damage estimates and the speed check use the open team sheet. An opposing Pokémon's item, ability and stat alignment are the real ones from its sheet instead of the ladder's most common, so estimates no longer assume a berry or an Assault Vest it doesn't hold, and its possible Speed range is narrower. How its stat points are spent is still taken from the ladder.
- Reports: each team version has "Compare with the version before". It shows what changed, then both versions side by side: dates, battles, record and win rate, the win rate with each changed Pokémon brought, and in plain words whether the gap is more than luck.
- Connection: the app asks the server to answer every 15 seconds and replaces a connection that has been silent for 45, instead of waiting for the phone to notice it is dead. When the phone changes network (Wi-Fi to mobile data or back), or the network returns, it reconnects at once.
- After a reconnect the app goes straight back into its battle instead of waiting for the server to put it there.
- Background battles also keep the processor awake while searching or in a battle, so the connection isn't stalled with the screen off.
- Logging back in after a drop respects the server's limit of three tries at a name in two minutes: two spaced retries, then a fresh connection. The first version of this (0.63.5) retried too fast and could lock itself out for two minutes. It now also applies while searching, not only during a battle.

## 0.63.5

- After a dropped connection during a battle, a name without a password could not log back in while the server still held the old connection ("Someone is already using the name…"), and the app gave up. That left you out of the battle, with the other player told you had disconnected, until you logged in by hand. The app now keeps trying every few seconds while the battle is on.
- When the connection is lost during a battle and comes back, the app says so: how long it was gone, whether the app was in the background at the time, and the reason the phone gave. Until now the only sign was the server's "disconnected" line in the log.

## 0.63.4

- Replays saved before 0.63.3 from a battle where you reconnected hold the start of the battle twice. The replay viewer now plays such a file once, and Reports reads its moves once.

## 0.63.3

- The start of the battle log no longer appears twice. When the connection drops and comes back, the server sends the battle's whole log again; the app added it on top of what it already had, so everything up to that moment showed twice (at team preview, that is the format and "Rated battle"). The battle is now started over from the log the server sends, which also stops knockouts and switches from being counted twice after a reconnect. No second "battle found" alert is given.
- "Rated battle" is left out of the log. A special notice in its place, such as a tournament's, is kept.

## 0.63.2

- The battle log leaves out two things that are the same every battle: the format's clauses ("Species Clause…", "Item Clause…") and the notice that the timer was turned on, including the other player asking for it too. The clock is still at the top, and the warnings that time is running low stay in the log. The same in the compact log and the replay viewer.

## 0.63.1

- Team sheet over the scene: when the sheet is shorter than the scene it now covers all of it with its rows in the middle, instead of sitting at the top with a strip of scene showing underneath.
- Which forms are "only looks" (and so shown without their suffix) now comes from the Champions data: every Pokémon with more than one form was compared on types, stats, abilities and moves. Three are identical to the plain Pokémon: Squawkabilly-Blue, Tatsugiri-Droopy and Tatsugiri-Stretchy. Every other form keeps its suffix.

## 0.63.0

- Open team sheets at team preview now lie over the battle scene instead of in a card that pushed your picks down. Two columns of three: each Pokémon's name and types, its item · ability · stat alignment, and its four moves in boxes of their type's colour, two to a row and all the same width.
- Nothing on the sheet wraps. A name too long for its space is cut with "…", keeping the part that tells variants apart: a form or gender that matters in battle (Lycanroc-Dusk, Basculegion-F) and a Mega Stone's letter (Charizardite X). A form that is only looks (the same types, stats and abilities as the plain Pokémon, such as Tatsugiri's) is shown without its suffix. Type labels and the alignment are never cut.
- Tap the sheet to hide it and see the field; a "Team sheet" pill on the scene brings it back. Hold a Pokémon on the sheet to see everything about it in full.

## 0.62.1

- The battle log says who was switched out, as Showdown's own does: "Lugia, come back!" for yours and "Alice withdrew Cramorant!" for theirs, on the line before the Pokémon that comes in. The server only names the one coming in; Showdown's client adds the other line itself, and this app wasn't doing that. Also in the replay viewer.

## 0.62.0

- Best-of-three: fixes "you've been typing too quickly". The server takes one message every 0.6 seconds and throws away anything past five waiting. Between games the app asked to join the set's rooms again every time the server's list of your games changed, although the server had already put you in them; with "I'm ready", the timer and your team order on top, that could pass the limit. The app now joins a game room only once and only if the server hasn't, and holds back any burst of its own messages so the server never has more than a few waiting. Nothing is dropped, your move included.
- Open team sheets: at team preview the other side's sheet is in a card above your picks, one row per Pokémon with its item, ability and four moves. Tap "Hide" to fold it away (it stays folded until you show it again). During the battle the same sheet is under the ⋮ menu as "Their team sheet".

## 0.61.1

- Choosing a team on Home: the link under the list is now "Edit team" and opens the team in use straight in its editor, instead of going to the Teams page.

## 0.61.0

- Reports is split into four views, each a screen or two long, in place of one page of eight screens: Summary (record, win rate over time, why you lost, by team, versions), Your team (your Pokémon, leads, back pairs, moves), Opponents (opposing Pokémon, leads, moves) and Sets.
- The format filter is now a pill in the same row as Team, Against and Period, so the top of Reports has one row of filters and one row of tabs.

## 0.60.0

- Five tabs: Battle, Teams, History, Reports, More. Reports is now one tap from anywhere, and Game plans is a button at the top of Reports instead of a row in History.
- New tab icons: a Poké Ball for Battle, a table for Teams, bars for Reports.
- Review your losses. A lost battle asks "Why did you lose?" with one tap for Lead, Misplay, Matchup, Luck or Timer: on the screen when the battle ends, on its card in History, and when you hold a card (with the note). History has a "To review" filter for losses not yet reviewed, and Reports has a "Why you lost" section that adds the reasons up for the battles in view.
- Replays: a "Key turn" button goes to the turn the battle was decided on, which is the first turn after which the winner had more Pokémon left and never gave the lead back. It is hidden when there is no such turn (a forfeit from an even position, a tie).
- The record on a team's card (Home, Teams, the team editor) goes by the team itself, so a renamed team keeps its record.

## 0.59.0

- The phone vibrates with two short pulses when a battle of yours starts, so you can look away while searching. On by default; the switch is next to "Alert sound" in Options, and the Vibration switch turns it off with everything else.

## 0.58.0

- Team versions belong to one team. Each saved team now has a hidden permanent id, and each version keeps the version it was made from, so a team's history stays together when it is renamed and "what changed" always compares with the version before.
- Reports: the versions section is now "Versions of <team>" and lists one team only: the team in use, the team chosen in the Team filter, or the team of the version you tapped. Choosing a version no longer widens the list to every team. With "Any team" the section is hidden; tap a team under By team to see its versions.
- A duplicated team keeps its own record from the copy on, and its first version says which team it was copied from. Changing a team back to an earlier version counts its battles with that version again. A team deleted and added again picks up its old history if its text is exactly a version it had.
- The Team filter and By team go by the team itself, not its name, so a renamed team is one entry.
- New option, off by default: Options → Display → Tap feedback, a light tick when you tap a button, row or sheet item. Scrolling and long presses don't tick. The existing Vibration switch now says what it does (the long-press buzz and the timer warnings) and still turns all vibration off.

## 0.57.0

- Reports can tell one version of a team from the next. The Team filter has "this exact version", and a new Team versions section lists each version these battles were played with: its dates, record, and what changed from the version before (a Pokémon replaced, an item, ability or move swapped, stats changed). Tap a version to see only its battles. Versions are known for battles from 0.56 on.
- A Zoroark's Illusion no longer counts the Pokémon it copied as brought or as a lead once the Illusion ends. Your own leads come from the game's own list, so your Zoroark is recorded as itself.
- Best-of sets: a set a player gave up is recorded as won or lost instead of staying "Unfinished", and sets longer than three games need the right number of wins. Applies to sets played from now on.
- Ties are left out of every win rate in Reports instead of counting as losses.
- "Delete match history" also deletes the moves and team versions kept for those battles, and moves of battles that have dropped out of the history are cleared.
- The win-rate chart's last point is always the newest stretch of battles.

## 0.56.0

- Reports start on the team in use, counted by its six Pokémon as they are now. Battles played with other Pokémon (an older line-up under the same name, another team, a random team) are left out until you choose "Any team" in the Team filter.
- A Pokémon that changed form in battle (Aegislash, Palafin, Mimikyu, Morpeko, Castform) no longer shows as a second Pokémon in Reports, and no longer drops the battle from back pairs and game-plan records.
- New battles record the Pokémon you picked at team preview, not only the ones that came in, so "Brought", back pairs and game-plan records include battles where a Pokémon stayed in the back. Older battles keep what they had.
- Each new battle also notes which exact version of the team it was played with (any change to a Pokémon, move, item or stat is a new version). Nothing shows this yet.

## 0.55.1

- History opens straight away. Its battle cards are now drawn as you scroll to them instead of all 150 before the page shows, and working out each battle's format name is much cheaper. (The same fix is in 0.54.4.)

## 0.55.0

Built on the `battle-ledger` branch. Reports and game plans are modelled on Battle Ledger.

- History now lives in its own file, not in the settings. The app no longer reads it at start, a finished battle adds one line to it, and it keeps up to 10,000 battles (was 1,000). Existing history moves over on the first run. Once moved, a build older than 0.55.0 will show an empty history.
- Reports (History → Reports): record, average length of wins and losses, win rate over time, your Pokémon's win rate when brought, led and Mega Evolved, your lead and back pairs, the win rate against every opposing Pokémon and lead pair, best-of sets, and move usage for both sides. Filters for format, team, opposing Pokémon and period.
- Game plans (History → Game plans): save a team you keep facing, from your history or the clipboard, and write plans against it (lead, back, notes). Each plan shows your real record when you played it that way, and the line-ups you have actually brought can be turned into plans with a tap.
- Team preview: when the opponent's team matches a saved one, its plans show above your picks, with a Use button that picks the plan's Pokémon.
- Each battle now also keeps who Mega Evolved, whether team sheets were open, its best-of set and every move used. Older battles get these from their saved replay file the first time Reports opens.
- History: hold a battle to add a note. Notes show on the row and are searchable. The Insights and By team cards moved into Reports.

## 0.54.4

- History opens straight away. With many battles stored there was a pause of up to about a second when switching to it, because every battle was read again and all 150 battle cards were drawn before the page showed. The battles are now read once, and cards are drawn as you scroll to them.

## 0.54.3

- The team in use has its blue border again on Home, and now on the Teams page too, so it is easy to spot among the others.

## 0.54.2

- Home: the team card no longer has a blue border.

## 0.54.1

- The team in use: a name too long for its card now scrolls through it on Home and on the Teams page, instead of being cut off.

## 0.54.0

- Choosing a team no longer looks like building one. Home's team card now opens a sheet over Home: one compact row per team with a radio mark, and a tap picks the team and closes the sheet. "Edit teams" at the bottom opens the Teams page.
- Teams page: every card says "Edit" where a tap leads, and the team in use is marked by its pill alone.

## 0.53.2

- History and Saved replay files: the tile behind each icon says what the Pokémon did. A filled tile in the side's colour led, an outlined tile came in later, and no tile stayed on the bench. Team order is kept and no icon is faded. Saved replay files now marks the leads too.

## 0.53.1

- History and Saved replay files: each team has its own row of icons (six fit at 40dp), labelled You and Foe. No icon is faded any more: a coloured line under an icon means it led, a grey line that it came in later, and no line that it stayed on the bench.

## 0.53.0

- History rows show how much the battle moved your rating, beside the rating ("1312 Elo +18"). New battles store the server's own figure; older rows work it out from the rated battle before, when the two are consecutive.
- History has a search box (player, Pokémon, team or format) and All / Won / Lost above the battles, as Saved replay files does. The record and insights above stay for the whole format.
- Saved replay files: rows show the turn count, and a file that has no result says "no result saved".
- History: the date and the turn count stay together when the line wraps.

## 0.52.0

- Replays: the log is coloured like the battle's (your side blue, the other red, moves on their type colour, each turn band showing what was on the field when that turn began). A switch in the log's header changes it to the compact log and back; it starts as Options → Compact battle log is set and remembers what you pick.
- Replays: the top bar shows who played, with the format under it in small type.
- History and Saved replay files: each row shows both teams in one strip, yours then theirs. Pokémon that stayed on the bench are faded, and a line marks the leads. One line above the list explains it.
- History: the date is shorter ("Dec 5 · 1:15 AM"), and "▶ Replay" sits at the right of the first line instead of taking a row.
- Compact log: a stat drop stopped by an ability reads "Scrappy: drop blocked" instead of "failed".

## 0.51.0

- Battle log, in colour. Showdown's wording is unchanged: your Pokémon are blue and the foe's red, each move sits on its type colour, the result lines are indented under the move, and the words that carry the outcome are coloured (super effective, not very effective, the damage figure, rose / fell, fainted). The turn band shows the weather, terrain, Trick Room, Tailwind and screens with the turns each has left.
- New option, Options → Log and chat → Compact battle log (off by default). During a turn the small log shows one line per action: who, the move, a drawn arrow to the target, the damage with the HP left as a bar, then chips for effectiveness (2×, ½×, immune, crit, miss), stat changes with the number of stages, status, and abilities and items (yellow the first time one is seen). Faints show how many Pokémon the side has left; switches show who left and who came in. Full log always keeps Showdown's wording.

## 0.50.2

- Rating changes: the arrow between the old and new rating is drawn centred on the digits, in the result banner and in the battle log. The "→" character sat below the middle of the numbers.
- The log's rating lines have the missing space back: "1000 → 1040 (+40 for winning)".

## 0.50.1

- The arrow at the right of a row (Home's team card, Challenge a player, More, Options, the Pokémon editor's item, Tera, nature and move rows) is now a drawn icon, centred on the row. It was the "›" character, which sits below the middle of its line.

## 0.50.0

Second round of the interface audit.

- Battle
  - The Left / Right tabs are the same pill at the same size through the whole turn. A picked Pokémon turns green with a dot (no tick); a name too long for its tab scrolls through it instead of being cut off. The Mega / Tera chip keeps its place for the turn when one of your Pokémon can use it, and takes no room when none can.
  - Target tiles look like switch tiles: icon, name, types or the damage estimate, HP bar. Foes are tinted red, your side blue.
  - Freeze-Dry no longer shows "½×" against Water types (Flying Press is handled the same way).
  - The speed line is in words: "Speed 129 · moves after Lopunny 209 · after Arcanine 199".
  - A move's detail line shrinks to fit, so "· spread" is never cut off.
  - The result banner says "You won" or "You lost" with the rating change under it, then Play again and Rematch, Back to menu and Add friend.
  - The timer pill has a clock, and a log line cut by the top edge fades out.
- Team builder
  - Invested stats are green in the Pokémon editor, as on the team card.
  - Team cards have a hairline under the name and ability; moves and stats run full width below it.
  - Pickers: items and moves show what they do, moves carry their type chip, the Pokémon list has a Most used sort (A–Z stays the default) and no battle-only forms, and the nature sheets tick the current stat.
  - Mega Stones are only offered where Mega Evolution exists.
  - A folded More section holds nickname, level, gender and shiny.
  - Type coverage: shorter legend, readable type names, and the Showdown text is no longer a box inside a card.
  - Light theme: sliders at zero keep a visible track.
- Home and navigation
  - Cards that open something use the darker surface; buttons that start something use the lighter one.
  - History rows say "Watch replay" when there is one; Saved replay files is reached from History and uses the same rows.
  - Account holds your ratings; Trainer card is gone. More is three rows.
  - Chat and log has the standard header and an empty-state hint.
- Options
  - Shorter groups (Scene and sound, Timer, Helpers above the moves, When a battle ends…), every two-state setting is a switch, volumes are sliders, and each option has a one-line explanation. About links to this change list.
  - Formats: a Doubles switch, ✕ to remove, hold and drag to reorder.
  - Challenge: one format per line; the friends hint wraps.

## 0.49.1

- Team preview: each Pokémon's types and item line is no longer cut off at the bottom. The icon now sits beside the name and the types line, and the HP bar is left out there (everything is at full health).
- Switch tiles use the same layout, with the HP bar under it.
- The music and sound effects stop the moment a match is over, and when you leave a battle. They come back when the next battle starts.

## 0.49.0

- Every page's title is the same size, at the same height, and the content under it starts at the same place, so switching tabs or opening a page no longer makes things jump.
  - Home's title is your name, set like the other titles, with the connection at its right. Tap it for Account.
  - Options' title and back arrow line up with the other pages'.
- Home's team card is the same card the Teams page shows for the team in use (name, icons, record), in the same position.
- Team editor: the Pokémon cards span the page like the cards on other pages; the extra frame around them is gone.
- Battle: the "Left · Name" and "Right · Name" chips always show the whole name. The text shrinks to fit, and the Mega chip is shorter ("Mega").

## 0.48.1

- Battle: the Mega / Tera chip no longer gains a tick when it is on. The tick made the chip wider and resized the Left and Right chips; the colour change alone shows it is on.

## 0.48.0

- Dialogs and menus are the app's own: a sheet that slides up from the bottom, in the app's colours, in place of Android's grey dialogs and popup menus. Buttons that remove, delete or forfeit are red.
  - This covers the team and Pokémon menus, the battle menu, every confirmation, the damage estimate, the team check and Rename.
- Pokémon editor:
  - The title is the Pokémon's name.
  - EVs / Stat Points: the Min and Max words are gone. Each stat has a wider slider and a number box; tap the box to type a number or choose None or Max.
  - Moves are plain rows with a labelled type chip. Tap a move to change it; "No move" at the top of the list removes it.
  - Item and Tera type are rows that open a list; clearing is in the list ("No item", "Default").
- Pickers slide up from the bottom and close with the back gesture. The current choice has a tick, usage is at the right ("53% use"), and a move's numbers say what they are ("100 power · 100% acc"). The Pokémon list can sort by stat total and searches types.
- Team editor: the type coverage says what its two numbers are, and types that are no problem are faded. The team menu's first item is "Check legality".
- Battle: bench Pokémon show their icon; the chat box hint is "Message or /command".
- A format's name is remembered, so Home no longer shows its raw id while offline.
- Light theme: the last played format is outlined, and New team and Sign in are filled.

## 0.47.0

- Navigation: four tabs at the bottom, Battle, Teams, History and More. Pages you go into have a back arrow at the top left; the separate Back and Done buttons are gone.
  - More holds Options, Account, Trainer card, Replays, and Chat and log.
  - Page titles are plain text at the same place on every page.
- Home, rearranged to fit one screen:
  - Your name with the connection in words (Online, Offline · reconnecting, Not signed in).
  - The team in use as a card; tap it to choose another.
  - Formats show a rating only once you have one. The format you played last is the filled one.
  - Tapping a format while offline says so.
- Teams: tap a team to edit it; "Use" makes another team the one in use. New team and Paste float above the tabs. Back up and Restore are in the ⋮ menu.
- Options: each section's settings share one card, and explanations sit on a second line under the title.
- Account: Sign in is the main button; the password help is its own line.
- Pokémon editor: the Done button is gone (changes are already saved to the team), and Remove from team asks first.

## 0.46.0

- Battle screen, rearranged so the battle log is always easy to read. The battle scene is unchanged.
  - Top bar: the opponent's name and the turn, then the turn timer (red under 30 seconds). Forfeit moved into the ⋮ menu.
  - Doubles: "Left · Name" and "Right · Name" chips show which Pokémon you are choosing for. Tap the ticked Left chip to change its choice. Mega / Tera is a chip on the same row.
  - Moves are two to a row. Each damaging move has one line per foe with its name and the damage estimate.
  - Targets are laid out like the field: the two foes above, your two below. Switch choices are two to a row.
  - The speed check is one line: your Speed, then ▲ (you move first) or ▼ (it does) and each foe's Speed. A "?" marks a likely order.
  - While waiting, the screen shows what you chose for each Pokémon.
  - The result is a banner: green for a win, red for a loss.
- Battle log: "Full log" expands it over the controls; it closes when your next turn starts.
  - The timer's countdown lines ("has 30 seconds left") no longer fill the log; the timer is in the top bar.
  - The log uses the app's dark panel colour, and turn headings are slimmer.
- The chat box still follows Options → Chat box.

## 0.45.0

- Team editor: each Pokémon's card is shorter, so all six fit on one screen.
  - The item is a chip beside the name; ability and nature sit under the name.
  - The four moves are on one line.
  - The six final stats are in one strip: HP, Atk, Def, SpA, SpD, Spe. Invested stats are still green and the nature's stats keep their arrow.

## 0.44.0

- Team editor: the team's name is the title in the top bar, as in VGC Dex. Tap it to rename the team; the Name field is gone.
- No more Save buttons in the team or Pokémon editor. The team saves automatically when you leave the editor or switch away from the app, and only if something changed.
  - A new team goes to the top and becomes the one in use.
  - An edited team keeps its place.
- Each Pokémon's ⋮ menu: Edit, Move up, Move down, Replace, Remove from team. Replace picks a new Pokémon for that slot, starting on its most used set. Remove asks before removing.

## 0.43.0

- Team editor cards are back to the compact 0.40.0 layout: name @ item, ability · nature and moves, then the stats in two rows.
- Kept from 0.41.0: every stat raised by Stat Points/EVs or by the nature is green, and only the nature's two stats get an arrow.

## 0.42.0

- Team editor cards: the name now has its own row across the top, with the ⋮ menu.
- Under the name are three columns:
  - the icon;
  - @ item, ability, a gap, then the four moves;
  - the alignment (e.g. "Careful +SpD −SpA"), then HP to Spe.
- Rows in the second and third columns line up, so each move sits beside a stat.

## 0.41.0

- Team editor cards have three columns: the icon; name @ item, ability, nature and the four moves (one per line); then HP, Atk, Def, SpA, SpD and Spe in a column.
- Every stat raised by Stat Points/EVs or by the nature is green, and the one the nature lowers is red. Only the nature's two stats get an arrow (▲/▼).

## 0.40.0

- Team editor: a mix of the old editor and VGC Dex's.
  - Unchanged: the name field and the member cards with their final stats.
  - Each member card has a ⋮ menu: Edit, Move up/down, Remove from team.
  - Every empty slot shows "+ Add member".
  - Check team, Copy Showdown text, Share on pokepast.es, Duplicate and Delete moved into the top bar's ⋮ menu. This replaces the buttons at the bottom.
  - Type coverage and Showdown text are collapsible sections, and the app remembers which are open.

## 0.39.0

- Reverted the team editor to its 0.37.0 look. The VGC Dex-style editor from 0.38.0 was rolled back.

## 0.37.0

- Battle tooltips (long press) list stat changes, e.g. "+2 Atk (2×), −1 Spe (0.67×)", including accuracy and evasion. Showdown only shows these on the scene's status bar.
- An opposing Pokémon's tooltip also gives its speed range after stat changes and paralysis.
- Your own Pokémon still show Showdown's exact "(After stat modifiers:)" stats.

## 0.36.0

- Teams: new, pasted, duplicated and restored teams go to the top of the list (you can still drag to reorder).
- Teams: Back, New, Paste, Back up and Restore are now icons in a bar fixed to the bottom of the page, so you don't scroll past every team to reach them.

## 0.35.0

- Team editor, Champions (Stat Points) teams: each Pokémon's moves are its Regulation M-D move pool from
  the champions-logic data (`tools/gen_champions_learnsets.py`). Before, the list mixed in Scarlet/Violet
  move pools from Showdown.
  - Added moves that were missing: Greninja-Bond's Flip Turn, Bounce, Brutal Swing, Dive, Round, Skitter
    Smack and Snore, and Tatsugiri-Stretchy's Triple Axel.
  - Removed 41 moves that 31 Pokémon can't learn in Champions (e.g. Incineroar's Knock Off and U-turn,
    Archaludon's Body Press, Metagross's Knock Off and Heavy Slam).
- The editor shows Champions' power, accuracy and type for moves on Champions teams.
- Other teams keep the Gen 9 move pools.

## 0.34.0

Damage estimates use Pokémon Champions' own rules in Champions battles:
- **Toxic Boost** is ×2 in Champions (×1.5 elsewhere). A poisoned Zangoose's Facade is now ×4 there:
  ×2 from Facade and ×2 from Toxic Boost.
- The 27 moves Champions changes use its values: power (Slash 80, Psyshield Bash 90, Trop Kick 85, Meteor
  Assault 170…), accuracy (Rock Slide 95, Make It Rain 95…), type (Snap Trap is Steel, Growth is Grass) and
  target. Made from Showdown's Champions data by `tools/gen_champions_moves.js`.
- Fix: Facade no longer doubles while the user is asleep.

## 0.33.0

Damage estimates follow more of the battle:
- **Toxic Boost** (Zangoose) and **Flare Boost**: ×1.5 power while poisoned or burned. Facade's ×2 still
  stacks on top.
- **Protosynthesis / Quark Drive** once active, for either side's raised stat, including Speed in the speed
  check.
- **Ruin abilities** (Tablets, Vessel, Sword and Beads of Ruin) of any Pokémon on the field.
- **Grassy Terrain** now also halves Magnitude, as it already did Earthquake and Bulldoze against grounded
  targets.
- Holding a move lists the stat stages (yours and each foe's: +2 Atk, −1 Def…), status and abilities the
  estimate counted.

## 0.32.0

- **Options → Battle** has a separate switch for each after-battle button: **Rematch button** and
  **Add friend button**. Both are on by default.

## 0.31.0

- After a battle, **Rematch** and **Add friend** sit side by side, so both stay on screen.
- New option **Options → Battle → Chat box**: turn it off to hide the text field and Send button under the
  battle log.

## 0.30.1

- Fix: with Tatsugiri inside Dondozo (Commander), the app asked for a Tatsugiri move and the server refused
  the turn ("You sent more choices than unfainted Pokémon"). Tatsugiri's slot is now passed automatically
  and you only pick Dondozo's move.

## 0.30.0

- **Champions VGC Reg M-D.** It goes on the main screen just above each Reg M-C format you have there
  (Bo1 and Bo3; the Bo3 one is green). M-C stays; take either off in the format list as usual. New installs
  start with M-D instead of M-C.
- Team editor data follows M-D: newly legal Pokémon (Heatran, Latias, Latios and their Megas, Tatsugiri and
  its Megas, the Regis, Cobalion, Terrakion, Virizion, Dondozo, Flygon, Porygon-Z, Kecleon and more) and
  newly allowed items (Choice Band, Choice Specs, Assault Vest, Weakness Policy, Mirror Herb, the Orbs,
  Heatranite, Latiasite, Latiosite, Tatsugirinite).
- Champions usage stats updated to November 2026 (main-series VGC stays on October's, which covers far more
  Pokémon).
- tools/gen_editor_data.js keeps moves.tsv's later columns when it rewrites the move names.

## 0.29.0
- Home: best-of-3 formats (e.g. Champions VGC Reg M-C Bo3) are green, so they stand apart from the Bo1
  version. Before, only the first format in the list was coloured (blue) and the rest were gray, which made
  Bo3 look secondary just because it came second. The first non-Bo3 format is still blue.

## 0.28.0
- **Damage estimates** (Options → Damage estimates, on by default): each attacking move shows how much it
  would do to each opposing Pokémon, e.g. "2× 45–53%", with **KO** (or **KO?** when only high rolls KO) for
  its HP left. The target buttons in doubles show it too. **Hold a move** for the details: HP numbers, hits
  to KO, and what was assumed about the target. It uses Showdown's damage formula with your Pokémon's exact
  stats; the opponent's spread, item and ability come from what it has shown this battle, otherwise its most
  used set on the ladder. Weather, terrain, screens, spread moves, Tera, Mega Evolution (when you've picked it),
  boosts, burn and the common items and abilities count. Helping Hand and Protosynthesis don't.
- **Speed check** (Options → Speed check, on by default): above the moves, whether your Pokémon moves before
  each foe (e.g. "▲ You move before Kingambit · 134 vs 63–112"), "probably" when it depends on the foe's
  spread or a likely Choice Scarf. Counts boosts, Tailwind, paralysis, weather abilities and Trick Room.
- **Record against an opponent:** when a battle starts, the log (and team preview) says your record against
  that player from match history, e.g. "You're 2–1 against Alice (last battle 3 days ago)".
- **Check team** (team page): asks the server whether the team is legal for one of your home formats, and
  shows its answer (or the reasons it was rejected).
- **Type coverage** (team page): weak / resist counts for every attacking type (abilities like Levitate and
  Mega formes count), warnings like "3 weak to Ground", and the types none of your moves hit super-effectively.
- **Team records:** each team on the Teams page (and its own page) shows its record, e.g. "12–5 · 71% won".
- **Match history → Insights:** win rate over time, the Pokémon you face most, the toughest ones (lowest win
  rate against them), the leads you see most and your own Pokémon's win rate when brought. Leads and
  brought Pokémon are recorded from this version on.
- **Options → Background battles** (on by default): while you search or battle, a quiet notification keeps the
  app running when you switch apps, so the connection, the battle timer and "Your move" notifications keep
  working. Before, Android froze the app within seconds of leaving it.

## 0.27.0

- **Best-of-3 sets work properly.** Before, the app treated each game as the whole match: it offered
  Rematch / Play again after game 1, Find again could queue a new search mid-set, and Showdown's "I'm ready
  for game 2" button never showed (it came through as hidden chat), so the next game only started when the
  40-second timer ran out.
  - The top bar shows **Game 2 of 3**, and between games the screen shows the score ("You 1–0 …"), an
    **I'm ready for game 2** button (then "Ready. Waiting for …"), **Forfeit the set** and **Back to menu**.
  - From the menu, home shows the same "game 2 is about to start · I'm ready", and the next game opens by
    itself when it starts.
  - When the set is decided: "You won the set 2–1!" (or "… by forfeit"), then Rematch / Play again as usual.
  - The set's games are unrated on their own, so the history's Elo is picked up after the set's last game.
  - Rejoining mid-set (app restarted) keeps the right game number and score.

## 0.26.0

- **Challenge and friends** (home): the light pop-up is now a page in the app's own theme. Type a name,
  pick the format with chips, and tap **Challenge**. A challenge you've sent shows there with **Cancel
  challenge**, and incoming challenges show with **Accept** / **Decline**.
- **Friends list** on the same page: add a name, see who's online (or in a battle), and tap a friend to
  challenge them in the chosen format; hold a friend to remove them. The home row shows how many are
  online. After a battle, **Add [opponent] as a friend** adds them in one tap. The list is kept on the
  phone (it isn't Showdown's account friends list), so it works for guest names too.
- **Options → Rematch** (on by default): turn it off and finished battles no longer offer or answer
  rematches (challenges still arrive on home as usual).

## 0.25.0

- **Rematch:** every finished battle offers **Rematch** with the same opponent (ladder battles too, next to
  **Play again**). While it's pending, the screen says so with **Cancel rematch**. When the opponent asks
  for a rematch, **Accept** and **Decline** show right on the finished battle. An outgoing challenge also
  shows on home with **Cancel challenge**.
- Fixed: a challenge that was accepted, declined or cancelled could stay listed on home, because the
  server's "challenge over" message can come addressed either way round.
- **Share on pokepast.es** (team page): uploads the team (after asking), copies the link and opens the share
  sheet. Sharing the same team again reuses its link instead of making a new paste.
- **Options → Turn summary** (off by default): a short "what changed last turn" above the move buttons, for
  your side and the foe's: HP changes, KOs, status, stat stages, berries and items used, Mega Evolution and
  Tera. During a forced switch after a KO it shows that turn so far.

## 0.24.0

- **Options → Vibration** (under Display): turn it off and the app never vibrates: no timer warnings, and no
  buzz on long-press tooltips, hold-to-drag or Save (Android's own long-press feedback is turned off on the
  app's screens too). The Timer warning option only shows while Vibration is on. Your keyboard's key
  vibration is the keyboard's own setting.
- Fix: holding a team or Pokémon to drag it buzzed twice; it buzzes once now.

## 0.23.0

- **Duplicate:** "Duplicate team" on a team's page saves a copy right after it and opens the copy; "Duplicate"
  on a Pokémon's page adds a copy of it to the team.
- **pokepast.es links:** "Paste team" (Teams) and "Paste" (a team's page) take a pokepast.es link as well as
  Showdown text: the team is downloaded, and the paste's title becomes the team's name.
- **Battle timer countdown:** while it's your move with the timer on, "⏱ 2:41 left this turn" shows above the
  buttons (red under 30 seconds), and the phone vibrates at 30 and 10 seconds left (a notification too when
  the app is in the background and Notify is on). **Options → Timer warning** turns the vibration off.
- **Opponent info on long-press:** an opposing Pokémon's tooltip also shows its possible abilities (the most
  used first), its most used items and moves with percentages, and its usual spread, from Showdown's usage
  stats (Champions VGC in Champions battles, else VGC).
- **Match history** (Account → Match history): every battle you finish is recorded with the format, the
  opponent and their Pokémon, the result, the team you used, the turns and, on rated ladders, your Elo after
  it. The page shows your record (and last 10) per format, an Elo-over-time chart, your record per team,
  and every battle; tap one to watch its replay (the saved file, or the uploaded one).
- **Replay search:** Account → Replays has a search box (player, Pokémon or format, e.g. "incineroar") and
  All / Won / Lost filters. Each replay's players and Pokémon are read once and remembered.
- **Usage stats update by themselves:** the app checks for a newer month of Showdown usage stats every 3
  days (and from **Options → Usage stats**), downloading `usage.tsv` from the repo; a monthly GitHub Action
  (`.github/workflows/usage.yml`) regenerates it there. No app update is needed for new stats.
- **Team backup and restore** (Teams): "Back up teams" saves all teams to one text file in Showdown's backup
  format, anywhere the phone's file picker reaches (Google Drive included); "Restore teams" adds the teams
  from such a file (or a backup from Showdown's teambuilder), skipping ones already here.
- README: brought up to date (the "Not yet" list still said there was no team builder).

## 0.22.1

- The app bar's **Save** now goes back to the previous screen after saving: from a Pokémon to its team,
  from the team to the Teams list.

## 0.22.0

- **App bar on the editors**, like ChampsDex: the team page and the Pokémon edit page have their header
  pinned above the page (← back, the title, and Save), so Save is always in reach however far down
  you've scrolled. A shadow appears under it once the page scrolls beneath.

## 0.21.0

- **Hold and drag to reorder.** On a team's page, hold a Pokémon's card and drag it to a new place (the
  Showdown text follows, so lead order changes too). On the Teams page, hold a team and drag it; the
  team in use stays in use. The page scrolls when you drag near its top or bottom edge. A tap still
  opens or selects as before.
- **Save button in the header** (disk icon) on the Pokémon edit page and the team page: saves the team
  right there, without going back or scrolling down to Save team. It shows "Saved" for a moment. A new
  team becomes a saved one, so later saves update it rather than making copies.

## 0.20.3

- Fix: team cards put two spaces before the "@" ("Incineroar  @ Sitrus Berry"); now one, as in
  Showdown's own text.

## 0.20.2

- Team cards: stat numbers are right-aligned in their columns, with a fixed slot after each for the
  ▲ / ▼ (empty when neutral), so the digits line up whether or not a stat has an arrow; a small gap
  separates each column from the next.

## 0.20.1

- Team cards: the stats sit in a grid of four columns, HP · Atk · Def · (blank) over (blank) · SpA ·
  SpD · Spe, so Atk is directly over SpA and Def directly over SpD, with a gap under HP and over Spe.
  Labels have a fixed width and the numbers are left-aligned after them, with room for the ▲ / ▼.

## 0.20.0

- The team page's "Stats are: Stat Points / EVs" switch is gone (Champions teams are Stat Points). A
  pasted classic EV team (a stat over 32, or over 66 in all) is still recognised from its text, so its
  stats stay right.
- Each Pokémon's card shows its final stats in two rows of three equal columns, HP · Atk · Def over
  SpA · SpD · Spe, so Atk lines up with SpA and Def with SpD. Raised stat green ▲, lowered red ▼.

## 0.19.0

- **Most used first.** The held item and move lists are sorted by how often Showdown players use them on
  that Pokémon, with the percentage shown ("Used by 65% of Incineroar"; "95% · Fire · Special …"). A
  **Sort** row switches to A–Z, and for moves also to Type or Power.
- **New Pokémon come with their most used set.** Adding a Pokémon to a team, or swapping one in with
  Change, fills in its most used ability, item, Stat Alignment / nature, spread and four moves (and Tera
  type on EV teams). If the most used item is already held by a teammate, it takes the next most used
  one (Item Clause). When the Mega form is used more, that's the set, with its Mega Stone (Charizard
  comes as Charizardite Y with Solar Power, Timid, 2/0/0/32/0/32).
- **Only the Pokémon's own Mega Stones** are listed; the others are behind "Show other Pokémon's Mega
  Stones" at the bottom of the list. Mega formes are no longer offered as separate Pokémon (they come
  from holding the stone).
- Usage data: Smogon's monthly Showdown ladder stats, rating 1500+, October 2026 (the latest published).
  Stat Points teams use Champions VGC 2026 Reg M-C (Bo1 and Bo3 ladders together); EV teams use the
  latest main-series VGC format in that month's stats (Reg G). A Pokémon with no data in one falls back
  to the other. Megas are counted with their base species. It is bundled with the app (250 KB) and
  refreshed by `node tools/gen_editor_data.js <showdown> app/src/main/assets --usage`.

## 0.18.0

- **Team editor with controls**, laid out like VGC Dex's build editor. The team page shows a card per
  Pokémon (icon, item, ability, nature, moves and final stats); tap one to edit it, or **+ Add
  Pokémon**. The set editor has:
  - the Pokémon (tap **Change** to pick another; Champions-legal ones in Stat Points mode);
  - **held item** (searchable; Champions items only in Stat Points mode), **ability** chips, and
    **Tera type** for EV teams;
  - **Stat Alignment** (nature) as Raise / Lower;
  - a slider per stat with **Min** / **Max**, the points used and left, and the **final stat**. The
    stat the alignment raises is **green with ▲**, the one it lowers is **red with ▼** (also on the
    team page's cards);
  - **moves** picked from the Pokémon's learnset, shown in their type's colour with type, category,
    power, accuracy and priority.
  Every change is written into the team's Showdown text, which still works as before (lines the
  editor doesn't know, such as "Gigantamax: Yes", are kept).
- **Stat Points or EVs:** Showdown's Champions formats read the EVs line as Stat Points (32 per stat,
  66 in all; stat = base + points + 20, HP + 75, then the alignment's ×1.1 / ×0.9). The team page
  says which the team uses, picks it from the text (a stat over 32 or a total over 66 means EVs),
  and can convert between them (1 point = 8 EVs). (The switch was removed in 0.20.0.) Final stats were checked against Showdown's own
  calculation.
- Fix: the team text box can be scrolled through. It used to stop at 18 lines and scroll inside
  itself, which the page's own scrolling kept taking over; it now grows with the team and the page
  scrolls. A **Copy** button sits next to Paste and Clear.
- The app now carries base stats, abilities and learnsets for 1,052 Pokémon (Gen 9 and Champions),
  made by `tools/gen_editor_data.js` from a Showdown server checkout.

## 0.17.0

- **Pokémon info on tap-and-hold.** Long-press anything in the battle scene to get the web client's
  hover tooltip (Showdown's own tooltip code and styling): a Pokémon on the field, a team icon at
  either side, or the turn counter (weather, terrain and side conditions). Works in live battles and
  in the replay viewer. Tap anywhere to close it.
  - In live battles your own Pokémon show their exact HP, stats (with Choice Scarf and boosts
    applied), item and ability, like on the website. Your own bench icons also show the exact set
    with its moves; the website only shows its guesses there.
  - Opponents show what Showdown knows or can infer: revealed item and moves, possible abilities, and
    the speed range.

## 0.16.1

- Fix: the team's Pokémon icons flickered a few times on startup. Home is rebuilt several times while
  the app starts (server formats, sign-in, ratings, update check), and every rebuild made fresh, empty
  icon slots that were filled a frame later from a background thread. Icons already cut out are now
  set immediately, and the team's icons are prepared as the app opens. On the emulator (30 fps
  recording of a cold start): the old build hid the icons for ~4 frames after showing them; the new
  build never does.

## 0.16.0

- **Starts up looking loaded.** Home shows your name from the last session straight away, while the
  automatic sign-in runs, instead of "-----" followed by the name. Your Elo on the format buttons
  and the Trainer card comes from the last ratings fetched (kept on the phone) and refreshes once
  you're signed in. The team was already stored on the phone. The connection dot still shows the
  real state (red → green). If the automatic sign-in fails, or you change name, the remembered name
  is dropped.
- **New app icon** (also used on the launch screen). The logo is cut out of its gradient and set inside
  Android's safe area on the same gradient, so round and rounded-square icon shapes don't clip it.
  Themed (monochrome) icons use the logo's outline.

## 0.15.1

- Replay viewer: old replays (saved before 0.14.1) that ended by knockouts now show the winner. Those
  files are missing the whole final turn, not just the result line, so 0.14.2's faint counting never
  fired on them. The viewer now works it out from who was left before the missing turn. If both sides
  could have been wiped out in that turn, it says the file can't tell who won instead of guessing.
  The replay also notes that its last turn wasn't saved. Checked against 401 real replays cut off the
  same way: 213 winners found, 188 "can't tell", 0 wrong.
- No more messages when a battle's replay is saved or uploaded: no "Replay saved" popup, no upload
  popup, and the upload link is no longer copied to the clipboard. The link is still written quietly
  in the battle log. A failed save still says so.

## 0.15.0

- **In-app updates.** The app checks the GitHub `latest` release when it opens (at most once an hour).
  When a newer version is out, an **Update to X.Y.Z** window shows at the top of home and in
  **Options → About**. Tapping it downloads the APK and Android asks you to confirm. The first time,
  Android also asks you to allow Showdown Lite to install apps.
- Options → About: **Check for updates** (manual check) and **Check on start** (on by default).
- The repository is now public, so the update check needs no token.

## 0.14.2

- Replay viewer: old replays that ended by knockouts now finish with "X won the battle!" too. When the
  saved log has no result, the viewer works out the winner from the faints: the side whose whole team
  fainted lost (team size from `|teamsize|`, which is 4 after VGC team preview). Checked against 46
  real KO-ended replays from VGC, random doubles/singles, OU and Doubles OU, with the result line
  removed: 46 correct.
- See BUGS.md for the replay-winner bug and why it took two releases.

## 0.14.1

- Fix: saved replays stopped just before the end, so the viewer never showed the winner. The replay was
  written before the battle's last message (the one with the result) had been added to it.
- Replays saved by older versions are repaired when opened, if the log shows who forfeited or ran out of
  time.

## 0.14.0

- Replay viewer:
  - Speed is now a slider with five notches: Very slow at the left end, then Slow, Normal, Fast and
    Hyper. Blue on the slow side, green in the middle, red on the fast side.
  - A **Music on/off** button in the top bar, in place of Close (Back closes the viewer).
  - Tapping the turn counter opens a picker to jump straight to any turn.
  - The turn slider is wider and sits right next to the turn counter.

## 0.13.0 — 2026-11-29
- New replay viewer built like the battle screen: Showdown's animated scene on top, controls under it
  (turn slider, back a turn, play/pause, forward a turn, Slow / Normal / Fast / Hyper, Switch sides),
  and the Showdown-styled log at the bottom, which follows playback and shows HP percentages. Opens
  from your side when it's your battle. Replaces the desktop-sized web viewer.

## 0.12.0 — 2026-11-29
- **Trainer card** and **Replays** moved into **Account** (the home window is always called Account
  now). Back from either returns to Account.

## 0.11.0 — 2026-11-29
- The dark theme now uses the battle screen's look: its colours, flat dark panels instead of framed
  windows, and filled rounded buttons. On the home screen the first format is blue (like Fight), a
  running search is red (like Forfeit) and the rest are grey (like Switch). The team in use has a blue
  outline. Options rows show their value on the right, with on/off switches for on/off settings.
  The light theme is unchanged.

## 0.10.1 — 2026-11-29
- Fix: **Nicknames: Hide** and **Foe names and chat: Hide** now hide nicknames everywhere. Before, only
  the log changed: the animated scene (Showdown's engine ignores its own setting), the battle cards,
  the "Left · …" header, move targets and switch buttons still showed nicknames. Hidden ones show the
  species instead.

## 0.10.0 — 2026-11-29
- The status bar (top) is visible again. Both system bars now take the colour of the screen behind
  them (the menu background, or the battle bar), with dark or light icons to suit light and dark
  themes.
- Team icons are about 40% larger (trimmed of their empty side margins and drawn taller).

## 0.9.1 — 2026-11-29
- The phone's navigation bar (bottom) stays visible again, and everything in the app sits above it.
  Only the status bar (top) is hidden. Same in the replay viewer.

## 0.9.0 — 2026-11-29
- Options is short again: choosing home-screen formats moved to its own **Formats** page (first row of
  Options). There, every format category starts collapsed; tap a category to open it, or search.
  Your home-screen formats stay listed at the top to reorder or remove. Done goes back to Options.

## 0.8.0 — 2026-11-29
- Replays (all off by default, under **Options → Replays**):
  - **Save replays** writes each finished battle as Showdown's own replay file (the same HTML as its
    "Download replay"; it also opens in any browser).
  - **Replay folder** picks where they go (any folder, through Android's folder picker); the default is
    the app's own folder.
  - **Upload replays** uploads each finished battle to replay.pokemonshowdown.com and copies the link.
- New **Replays** window on the home screen lists the saved replays, newest first; tap one to watch it
  in Showdown's replay viewer, long-press to delete.
- Picking a team after tapping **Change** on the home screen goes straight back to the home screen.
- The Teams, Options and Account windows no longer show a value on the right.

## 0.7.0 — 2026-11-29
- Removed the message window at the bottom of the menus. Notices (errors, messages, a cancelled
  search) now show as short pop-ups, and chat and the log open from a new **Chat and log** window on
  the home screen.

## 0.6.0 — 2026-11-29
- Dark theme for the menus, on by default (**Options → Display → Theme**); the light one is Showdown
  Advance's periwinkle look.
- App version shown in **Options → About**; this changelog and version numbering start.
- Team icons on the home screen and in Teams are spread evenly across the window.

## 0.5.1 — 2026-11-29 (`014dfbb`)
- Fix: locked-in moves in doubles (the second turn of Electro Shot, Meteor Beam, Outrage; also under
  Encore) no longer send a target, which the server rejected forever with "You can't choose a target".
- Menu screens switch instantly (the fade flashed black).

## 0.5.0 — 2026-11-29 (`d039252`)
- New home menu after Showdown Advance: a stack of windows. **Battle** (connection dot, name, team in use
  with icons, one button per format from Options with your Elo, challenges), then Teams, Options,
  Account, Trainer card, and a message window for help, notices and status (tap it for chat and the log).
- Teams saved on the phone with Showdown's party icons; one team in use for every format. Old
  per-format teams migrate automatically.
- Elo, GXE and record from pokemonshowdown.com.
- Searching doesn't block: the format's button shows a timer and cancels.
- Disconnect/reconnect no longer post in chat; the coloured dot shows it.
- The app draws into the camera cutout (no gap at the top).
- Fix: leaving a battle wiped the log.

## 0.4.0 — 2026-11-29 (`536481a`)
- Battle log uses Showdown's own text parser and log styling.
- Screen stays on; status and navigation bars hidden (navigation bar visible again since 0.9.1).
- Options from Showdown Advance: battle speed, battle timer, find again after battle, ladder bots, music
  and sound volume, hide nicknames / foe names / spectators / chat, streaming, notifications, alert sound,
  stay signed in.

## 0.3.0 — 2026-11-29 (`172b5ba`)
- Animated battle scene: Showdown's battle engine in a WebView.
- APK published to the rolling `latest` GitHub release.

## 0.2.0 — 2026-11-29 (`ae66a43`)
- Doubles-first: main screen of chosen formats, pasted teams, doubles battle UI, VGC team preview.

## 0.1.0 — 2026-11-29 (`4199e21`, `83a1785`)
- First version: fast portrait client, guest or registered login, singles battles, challenges, custom
  server.
