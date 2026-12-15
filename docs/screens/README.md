# Screens

What Showdown Lite 0.87.0 looks like, screen by screen, for anyone (or any agent) who needs to see the app without running it. Each screenshot has a note on how you reach it, what it shows and which source files draw it. The same notes are in [`screens.json`](screens.json) for tools.

The data is invented: the player "Alder", the opponents, the teams, the 127 battles and the calls come from a seeded generator, and the battle is one recording replayed by a stand-in server. None of it is anyone's real play.

## Regenerating

```sh
# with an Android emulator running (it erases the app's data there; it refuses a real phone)
tools/screens/capture.sh
```

The script builds the release APK if there is none, installs it, loads the fixture data, starts the stand-in server, walks the screens in a fixed order and rewrites every file in this folder. It needs `adb`, Python 3 and the `websockets` package; with Pillow installed the images are also shrunk to 256 colours.

| Fixed | By |
|---|---|
| Settings, teams, history, calls | `tools/screens/gen_fixtures.py`: a fixed seed and a fixed "now" (2026-12-14 12:00 UTC) |
| The battle | `tools/screens/fixtures/battle.json`, replayed by `tools/screens/fake_server.py` |
| Clock, status bar, screen size, text size | set on the emulator for the run, then put back |
| The order of taps | `tools/screens/capture.sh` |

Run twice, 17 of the 30 files come out identical byte for byte. The other 13 differ slightly: the ten battle screens, because the scene is Pokémon Showdown's own web scene (its backdrop, animation frame and sprites are not under the script's control); the two scrolled pages, which can stop a few pixels apart; and the review sheet, where the text cursor blinks. The content of every screen is the same each run.

To record a different battle, see `tools/screens/record_battle.py` (it needs a local Pokémon Showdown server).

## The screens

### Battle tab (home)

<img src="01-battle-tab.png" width="320" alt="Battle tab (home)">

- **File:** `01-battle-tab.png`
- **Reached by:** App start; first tab of the bottom bar
- **Shows:** Top: signed-in name, vibration switch, connection dot (green = online). Then the team in use with its six icons and record, today's focus, and one button per format (tap = search the ladder). Below the fold: Challenge a player. Bottom bar: Battle, Teams, History, Reports, More.
- **Source:** [`HomePage.java`](../../app/src/main/java/dev/showdown/lite/HomePage.java), [`MainActivity.java`](../../app/src/main/java/dev/showdown/lite/MainActivity.java)

### Choose a team (sheet)

<img src="02-team-chooser.png" width="320" alt="Choose a team (sheet)">

- **File:** `02-team-chooser.png`
- **Reached by:** Battle tab → tap the team card
- **Shows:** A sheet that only chooses the team in use: each team with its record and icons, a radio mark on the one in use, and 'Edit team' to open the editor.
- **Source:** [`TeamPages.java`](../../app/src/main/java/dev/showdown/lite/TeamPages.java)

### Teams tab

<img src="03-teams.png" width="320" alt="Teams tab">

- **File:** `03-teams.png`
- **Reached by:** Bottom bar → Teams
- **Shows:** Every saved team as a card (name, IN USE or USE, icons, record, Edit). Hold and drag reorders. Floating bar: Paste (clipboard text or a pokepast.es link) and New team. The ⋮ at the top backs up or restores teams.
- **Source:** [`TeamPages.java`](../../app/src/main/java/dev/showdown/lite/TeamPages.java), [`Teams.java`](../../app/src/main/java/dev/showdown/lite/Teams.java)

### Team editor

<img src="04-team-editor.png" width="320" alt="Team editor">

- **File:** `04-team-editor.png`
- **Reached by:** Teams → tap a team
- **Shows:** The team's name as the title (tap to rename), its record, then one card per Pokémon: item, ability and nature, the four moves, and final stats (green = invested or raised, red = lowered by the nature). Below: Notes, Type coverage, Showdown text. Changes save when you leave; there is no Save button.
- **Source:** [`TeamPages.java`](../../app/src/main/java/dev/showdown/lite/TeamPages.java), [`Team.java`](../../app/src/main/java/dev/showdown/lite/Team.java), [`Coverage.java`](../../app/src/main/java/dev/showdown/lite/Coverage.java)

### Pokémon editor

<img src="05-set-editor.png" width="320" alt="Pokémon editor">

- **File:** `05-set-editor.png`
- **Reached by:** Team editor → tap a Pokémon
- **Shows:** One Pokémon's set: held item, ability, nature (raise/lower), Stat Points per stat with the resulting stat, then the moves. Champions teams use Stat Points (66 in all, 32 a stat) rather than EVs.
- **Source:** [`SetEditor.java`](../../app/src/main/java/dev/showdown/lite/SetEditor.java), [`Picker.java`](../../app/src/main/java/dev/showdown/lite/Picker.java)

### History tab

<img src="06-history.png" width="320" alt="History tab">

- **File:** `06-history.png`
- **Reached by:** Bottom bar → History
- **Shows:** Record and Elo for the format, then every battle newest first: result, opponent, Elo and its change, format, team, date, turns, and both teams as icons (filled tile = led, outlined = came in later, none = stayed on the bench). A loss with no reason yet shows 'Why did you lose?'. Chips: All, Won, Lost, To review. Hold a battle to review it; tap it for its replay.
- **Source:** [`HistoryPages.java`](../../app/src/main/java/dev/showdown/lite/HistoryPages.java), [`History.java`](../../app/src/main/java/dev/showdown/lite/History.java)

### History: To review

<img src="07-history-to-review.png" width="320" alt="History: To review">

- **File:** `07-history-to-review.png`
- **Reached by:** History → To review chip
- **Shows:** Only battles that wait for review: losses with no reason given, and battles with starred turns whose replay has not been opened since. Looks through every battle, however old.
- **Source:** [`HistoryPages.java`](../../app/src/main/java/dev/showdown/lite/HistoryPages.java), [`Glance.java`](../../app/src/main/java/dev/showdown/lite/Glance.java)

### Review a battle (sheet)

<img src="08-battle-review.png" width="320" alt="Review a battle (sheet)">

- **File:** `08-battle-review.png`
- **Reached by:** History → hold a battle, or tap 'Why did you lose?'
- **Shows:** The review of one battle: why you lost (Lead, Misplay, Matchup, Luck, Timer), the turn that decided it, one correction ('Next time I will…'), and a longer note.
- **Source:** [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`Ledger.java`](../../app/src/main/java/dev/showdown/lite/Ledger.java)

### Reports: Summary (top)

<img src="09-reports-summary.png" width="320" alt="Reports: Summary (top)">

- **File:** `09-reports-summary.png`
- **Reached by:** Bottom bar → Reports
- **Shows:** Filters (format, team, opponent, period; the row scrolls sideways) and four tabs. Summary opens with two lists. 'These battles' follows the filters: the last 20 (filled mark = win, hollow = loss, oldest left), best lead, toughest Pokémon brought. 'Your training' covers all battles: Elo and its change, calls right in 7 days, battles to review, today's focus. Rows with a chevron lead to the detail.
- **Source:** [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`Glance.java`](../../app/src/main/java/dev/showdown/lite/Glance.java), [`Ledger.java`](../../app/src/main/java/dev/showdown/lite/Ledger.java)

### Reports: Summary (further down)

<img src="10-reports-summary-more.png" width="320" alt="Reports: Summary (further down)">

- **File:** `10-reports-summary-more.png`
- **Reached by:** Reports → scroll
- **Shows:** The rest of Summary: record and average length, win rate over time, why you lost (from your own reviews), where you lose, by team, and versions of the team.
- **Source:** [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`Ledger.java`](../../app/src/main/java/dev/showdown/lite/Ledger.java), [`EloChart.java`](../../app/src/main/java/dev/showdown/lite/EloChart.java)

### Reports: Your team

<img src="11-reports-your-team.png" width="320" alt="Reports: Your team">

- **File:** `11-reports-your-team.png`
- **Reached by:** Reports → Your team
- **Shows:** Each of your Pokémon: a bar of how often it came (filled = led, outlined = in back, empty = left at home) with the share under it, then win rate when brought, when leading and when in back (count under each rate). Below: your lead pairs, 'Your fours' (the four brought together, most brought first; tapping one filters every report to it) and your back pairs.
- **Source:** [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`Ledger.java`](../../app/src/main/java/dev/showdown/lite/Ledger.java)

### Reports: Opponents

<img src="12-reports-opponents.png" width="320" alt="Reports: Opponents">

- **File:** `12-reports-opponents.png`
- **Reached by:** Reports → Opponents
- **Shows:** Opposing Pokémon: your win rate when it was on their team, when they brought it, when it led. 'Most seen' or 'Toughest' order. Tap one to filter the report to it; hold to write a note that shows at team preview. Then opposing lead pairs.
- **Source:** [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`Ledger.java`](../../app/src/main/java/dev/showdown/lite/Ledger.java)

### Reports: Sets

<img src="13-reports-sets.png" width="320" alt="Reports: Sets">

- **File:** `13-reports-sets.png`
- **Reached by:** Reports → Sets
- **Shows:** Best-of-three sets: won and lost, and each set game by game.
- **Source:** [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`Ledger.java`](../../app/src/main/java/dev/showdown/lite/Ledger.java)

### Game plans

<img src="14-game-plans.png" width="320" alt="Game plans">

- **File:** `14-game-plans.png`
- **Reached by:** Reports → Game plans
- **Shows:** Plans against opposing teams you expect to meet: a named team of up to six, your leads and back for it, and notes. A plan shows at team preview when the opponent's team matches it.
- **Source:** [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`Ledger.java`](../../app/src/main/java/dev/showdown/lite/Ledger.java)

### More tab

<img src="15-more.png" width="320" alt="More tab">

- **File:** `15-more.png`
- **Reached by:** Bottom bar → More
- **Shows:** Options, Account, Chat and log, Training scorecard, and the app's version.
- **Source:** [`MainActivity.java`](../../app/src/main/java/dev/showdown/lite/MainActivity.java)

### Training scorecard (sheet)

<img src="16-scorecard.png" width="320" alt="Training scorecard (sheet)">

- **File:** `16-scorecard.png`
- **Reached by:** More → Training scorecard
- **Shows:** How your Train-mode calls have gone, by kind (damage you deal, their play, who moves first, their lead): last 7 days and all time, then what you miss most.
- **Source:** [`TrainCalls.java`](../../app/src/main/java/dev/showdown/lite/TrainCalls.java), [`Train.java`](../../app/src/main/java/dev/showdown/lite/Train.java)

### Options (top)

<img src="17-options.png" width="320" alt="Options (top)">

- **File:** `17-options.png`
- **Reached by:** More → Options
- **Shows:** Mode first (Study shows the numbers, Train asks for your call each turn, Event shows only what the game itself shows) with that mode's switches, then Formats on the home screen, Display, Scene and sound, Timer.
- **Source:** [`OptionsPage.java`](../../app/src/main/java/dev/showdown/lite/OptionsPage.java), [`TrainCalls.java`](../../app/src/main/java/dev/showdown/lite/TrainCalls.java), [`MainActivity.java`](../../app/src/main/java/dev/showdown/lite/MainActivity.java)

### Options (bottom)

<img src="18-options-data.png" width="320" alt="Options (bottom)">

- **File:** `18-options-data.png`
- **Reached by:** Options → scroll to the end
- **Shows:** Your data (back up everything to a file, restore from one), About (version, what's new, check for updates), usage data.
- **Source:** [`OptionsPage.java`](../../app/src/main/java/dev/showdown/lite/OptionsPage.java), [`Backup.java`](../../app/src/main/java/dev/showdown/lite/Backup.java), [`Updater.java`](../../app/src/main/java/dev/showdown/lite/Updater.java)

### Team preview

<img src="19-team-preview.png" width="320" alt="Team preview">

- **File:** `19-team-preview.png`
- **Reached by:** Battle tab → tap a format; the battle opens at team preview
- **Shows:** Top: opponent and timer (when on). Scene: both teams. Then a note link, Train mode's 'Call their lead', four places (two leads, two back; empty = dashed), and your six as tiles in two columns. Tap tiles in order; the team is sent on the fourth tap, with no confirm step.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java), [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java), [`TrainCalls.java`](../../app/src/main/java/dev/showdown/lite/TrainCalls.java), [`Scene.java`](../../app/src/main/java/dev/showdown/lite/Scene.java)

### Team preview: two leads picked

<img src="20-team-preview-picking.png" width="320" alt="Team preview: two leads picked">

- **File:** `20-team-preview-picking.png`
- **Reached by:** Team preview → tap two Pokémon
- **Shows:** A lead is a filled blue tile, in its place and in the grid (History's colour for who led). A back pick is an outlined tile. Tapping a filled place takes that Pokémon out and the later ones move up.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java)

### Battle: choosing a move (doubles)

<img src="21-battle-turn.png" width="320" alt="Battle: choosing a move (doubles)">

- **File:** `21-battle-turn.png`
- **Reached by:** Team preview → fourth pick
- **Shows:** Top: opponent, turn, ⋮ menu. Scene (long-press anything for details). Two tabs, one per Pokémon: the one being chosen for is outlined. Fight / Switch. Move buttons: name, PP, type · category · power · accuracy, and one chip per target with the effectiveness. Then the battle log and the chat box.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java), [`BattleCalc.java`](../../app/src/main/java/dev/showdown/lite/BattleCalc.java), [`Scene.java`](../../app/src/main/java/dev/showdown/lite/Scene.java), [`CompactLog.java`](../../app/src/main/java/dev/showdown/lite/CompactLog.java)

### Battle: choosing a target

<img src="22-battle-target.png" width="320" alt="Battle: choosing a target">

- **File:** `22-battle-target.png`
- **Reached by:** Battle → tap a move that needs a target
- **Shows:** The four positions as tiles: both foes, you, your ally, with type and HP. Tapping a foe picks it; Cancel goes back to the moves.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java)

### Battle: second Pokémon, first one's choice shown

<img src="23-battle-second.png" width="320" alt="Battle: second Pokémon, first one's choice shown">

- **File:** `23-battle-second.png`
- **Reached by:** Battle → after the first Pokémon's move and target
- **Shows:** The first tab now reads 'Hurricane → Torkoal' in green (a Train/Study option; Event never shows it). Tapping that tab takes the choice back. The second Pokémon's moves are below.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java)

### Train mode: call the turn

<img src="24-train-calls.png" width="320" alt="Train mode: call the turn">

- **File:** `24-train-calls.png`
- **Reached by:** Battle (Train mode) → after both choices
- **Shows:** Before the turn is sent, Train asks what you expect: how much each of your attacks does (KO, Half+, Less) and what each foe will do (Move, Protect, Switch). The last answer sends the turn; the calls are graded when it has played. 'Skip the calls' sends without them.
- **Source:** [`TrainCalls.java`](../../app/src/main/java/dev/showdown/lite/TrainCalls.java), [`Train.java`](../../app/src/main/java/dev/showdown/lite/Train.java)

### Battle: next turn, with the log

<img src="25-battle-turn-2.png" width="320" alt="Battle: next turn, with the log">

- **File:** `25-battle-turn-2.png`
- **Reached by:** Battle → after a turn has played
- **Shows:** Turn 2. The compact log under the controls has one line per action of turn 1. HP and status show in the scene.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java), [`CompactLog.java`](../../app/src/main/java/dev/showdown/lite/CompactLog.java), [`RichLog.java`](../../app/src/main/java/dev/showdown/lite/RichLog.java)

### Battle: Switch tab

<img src="26-battle-switch.png" width="320" alt="Battle: Switch tab">

- **File:** `26-battle-switch.png`
- **Reached by:** Battle → Switch
- **Shows:** Your bench as tiles: icon, name, types · item, HP. Tap one to switch the Pokémon being chosen for.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java)

### Battle menu (sheet)

<img src="27-battle-menu.png" width="320" alt="Battle menu (sheet)">

- **File:** `27-battle-menu.png`
- **Reached by:** Battle → ⋮
- **Shows:** Options, the mode, star this turn, add a note, forfeit. After the battle it also offers the damage tables.
- **Source:** [`MainActivity.java`](../../app/src/main/java/dev/showdown/lite/MainActivity.java), [`TrainCalls.java`](../../app/src/main/java/dev/showdown/lite/TrainCalls.java), [`Marks.java`](../../app/src/main/java/dev/showdown/lite/Marks.java)

### Battle: result

<img src="28-battle-result.png" width="320" alt="Battle: result">

- **File:** `28-battle-result.png`
- **Reached by:** Battle → the battle ends
- **Shows:** Result and rating change, then 'Why did you lose?' with reason chips and a note field, then Play again, Rematch, Back to menu, Add friend.
- **Source:** [`BattleControls.java`](../../app/src/main/java/dev/showdown/lite/BattleControls.java), [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java)

### Battle tab, light theme

<img src="29-light-battle-tab.png" width="320" alt="Battle tab, light theme">

- **File:** `29-light-battle-tab.png`
- **Reached by:** Options → Dark theme off
- **Shows:** The same Battle tab in the light theme: periwinkle page, white windows, navy text.
- **Source:** [`Emerald.java`](../../app/src/main/java/dev/showdown/lite/Emerald.java), [`HomePage.java`](../../app/src/main/java/dev/showdown/lite/HomePage.java)

### Reports, light theme

<img src="30-light-reports.png" width="320" alt="Reports, light theme">

- **File:** `30-light-reports.png`
- **Reached by:** Options → Dark theme off → Reports
- **Shows:** Reports → Summary in the light theme. Green and red are darker here than in the dark theme, for contrast on white.
- **Source:** [`Emerald.java`](../../app/src/main/java/dev/showdown/lite/Emerald.java), [`ReportPages.java`](../../app/src/main/java/dev/showdown/lite/ReportPages.java)
