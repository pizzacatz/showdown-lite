#!/bin/bash
# Takes the screenshots in docs/screens and writes their descriptions (screens.json, README.md).
#
# It drives the app on a RUNNING ANDROID EMULATOR, from fixed data: tools/screens/gen_fixtures.py writes the
# settings, history and calls from a fixed seed, tools/screens/fake_server.py replays one recorded battle,
# and the emulator's clock and status bar are pinned. See docs/screens/README.md for what still varies.
#
# IT ERASES THE APP'S DATA ON THE DEVICE IT RUNS AGAINST, so it refuses anything that is not an emulator.
#
# usage: tools/screens/capture.sh            (builds the release APK first if there is none)
#   ADB=/path/to/adb SERIAL=emulator-5554 PORT=8813 tools/screens/capture.sh
set -euo pipefail
cd "$(dirname "$0")/../.."
ADB_BIN=${ADB:-${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb}
adb() { "$ADB_BIN" ${SERIAL:+-s "$SERIAL"} "$@"; }
PKG=dev.showdown.lite
PORT=${PORT:-8813}
OUT=docs/screens
WORK=$(mktemp -d)
NOW=1797249600   # 2026-12-14 12:00:00 UTC, as in gen_fixtures.py

[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ] || [ "$(adb shell getprop ro.boot.qemu | tr -d '\r')" = 1 ] \
  || { echo "not an emulator: refusing to erase the app's data on a real phone" >&2; exit 1; }
APK=app/build/outputs/apk/release/app-release.apk
[ -f "$APK" ] || ./gradlew -q assembleRelease
VERSION=$(sed -n "s/.*versionName = '\(.*\)'.*/\1/p" app/build.gradle)

cleanup() {
  [ -n "${SRV:-}" ] && kill "$SRV" 2>/dev/null || true
  adb shell am broadcast -a com.android.systemui.demo -e command exit >/dev/null 2>&1 || true
  adb shell settings put global auto_time 1 >/dev/null 2>&1 || true
  adb shell wm size reset >/dev/null 2>&1 || true
  rm -r "$WORK" 2>/dev/null || true
}
trap cleanup EXIT

# ---- the device: one size, a pinned clock, a plain status bar
adb root >/dev/null; sleep 2; adb wait-for-device
adb shell wm size 945x1943
adb shell settings put system font_scale 1.0
adb shell settings put global auto_time 0
adb shell setprop persist.sys.timezone UTC
adb shell date "@$NOW" >/dev/null
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo "$@" >/dev/null; }
demo -e command enter
demo -e command clock -e hhmm 1200
demo -e command battery -e level 100 -e plugged false
demo -e command network -e wifi show -e level 4 -e mobile hide
demo -e command notifications -e visible false

# ---- the app, with the fixture data and nothing else
python3 tools/screens/gen_fixtures.py "$WORK" "ws://10.0.2.2:$PORT/showdown/websocket"
adb install -r -d "$APK" >/dev/null
adb shell am force-stop $PKG
adb shell pm clear $PKG >/dev/null
D=/data/data/$PKG
APPUID=$(adb shell stat -c %u $D | tr -d '\r')
adb shell "mkdir -p $D/shared_prefs $D/files"
adb push "$WORK/sd.xml" /data/local/tmp/sd.xml >/dev/null
adb push "$WORK/history.jsonl" /data/local/tmp/history.jsonl >/dev/null
adb push "$WORK/calls.tsv" /data/local/tmp/calls.tsv >/dev/null
adb shell "cp /data/local/tmp/sd.xml $D/shared_prefs/sd.xml; cp /data/local/tmp/history.jsonl /data/local/tmp/calls.tsv $D/files/; chown -R $APPUID:$APPUID $D/shared_prefs $D/files; restorecon -R $D >/dev/null 2>&1"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true

python3 tools/screens/fake_server.py "$PORT" > "$WORK/server.log" 2>&1 &
SRV=$!
sleep 1.5
kill -0 "$SRV" 2>/dev/null || { echo "the stand-in server did not start (is port $PORT taken? set PORT=...):" >&2; cat "$WORK/server.log" >&2; exit 1; }

# ---- reading and tapping the screen by its text
nodes() {  # one line per text on screen: text|left|top|right|bottom
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb shell cat /sdcard/u.xml | tr '>' '\n' | grep 'text="[^"]' \
    | sed -E 's/.*text="([^"]*)".*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\].*/\1|\2|\3|\4|\5/'
}
tap_line() { IFS='|' read -r _ a b c d <<<"$1"; adb shell input tap $(((a + c) / 2)) $(((b + d) / 2)); sleep "${PAUSE:-1.3}"; }
tap() {      # tap "Exact text" [which]   which: first (default) or last match on screen
  local l=""   # reading the screen fails now and then while the scene is moving: look again before giving up
  for _ in 1 2 3 4; do
    l=$(nodes | awk -F'|' -v t="$1" '$1==t' | { [ "${2:-first}" = last ] && tail -1 || head -1; })
    [ -n "$l" ] && break; sleep 1
  done
  [ -n "$l" ] || { echo "capture: no \"$1\" on screen" >&2; return 1; }
  tap_line "$l"
}
tap_prefix() { local l; l=$(nodes | awk -F'|' -v t="$1" 'index($1,t)==1' | head -1); [ -n "$l" ] || { echo "capture: nothing starts with \"$1\"" >&2; return 1; }; tap_line "$l"; }
wait_for() { for _ in $(seq 40); do nodes | awk -F'|' -v t="$1" 'index($1,t)==1{f=1} END{exit !f}' && return 0; sleep 0.7; done; echo "capture: \"$1\" never showed" >&2; return 1; }
back() { adb shell input keyevent 4; sleep 1.2; }
# a slow drag, so the page stops where the finger does (a flick lands somewhere new each time); then the scrollbar fades
up() { adb shell input swipe 470 1500 470 ${1:-700} 1500; sleep 2.2; }

# ---- taking a shot and writing down what it shows
rm -f "$OUT"/*.png
echo '[' > "$WORK/screens.json"
N=0
shot() {   # shot name "Title" "How you get here" "What it shows" "Source files"
  sleep "${SETTLE:-0.8}"
  N=$((N + 1))
  local file; file=$(printf '%02d-%s.png' "$N" "$1")
  adb exec-out screencap -p > "$OUT/$file"
  [ "$N" -gt 1 ] && echo ',' >> "$WORK/screens.json"
  python3 - "$file" "$2" "$3" "$4" "$5" >> "$WORK/screens.json" <<'PY'
import json, sys
f, title, where, shows, src = sys.argv[1:6]
print(json.dumps({"file": f, "title": title, "reached_by": where, "shows": shows, "source": src.split()}, ensure_ascii=False, indent=1), end='')
PY
  echo "  $file"
}

adb shell am start -W -n $PKG/.MainActivity >/dev/null
wait_for "Alder"
sleep 4   # the icon sheet's first download

shot battle-tab "Battle tab (home)" "App start; first tab of the bottom bar" \
  "Top: signed-in name, vibration switch, connection dot (green = online). Then the team in use with its six icons and record, today's focus, and one button per format (tap = search the ladder). Below the fold: Challenge a player. Bottom bar: Battle, Teams, History, Reports, More." \
  "HomePage.java MainActivity.java"

tap "Rain"
shot team-chooser "Choose a team (sheet)" "Battle tab → tap the team card" \
  "A sheet that only chooses the team in use: each team with its record and icons, a radio mark on the one in use, and 'Edit team' to open the editor." \
  "TeamPages.java"
back

tap "Teams" last
shot teams "Teams tab" "Bottom bar → Teams" \
  "Every saved team as a card (name, IN USE or USE, icons, record, Edit). Hold and drag reorders. Floating bar: Paste (clipboard text or a pokepast.es link) and New team. The ⋮ at the top backs up or restores teams." \
  "TeamPages.java Teams.java"

tap "Rain"
wait_for "Pelipper"
shot team-editor "Team editor" "Teams → tap a team" \
  "The team's name as the title (tap to rename), its record, then one card per Pokémon: item, ability and nature, the four moves, and final stats (green = invested or raised, red = lowered by the nature). Below: Notes, Type coverage, Showdown text. Changes save when you leave; there is no Save button." \
  "TeamPages.java Team.java Coverage.java"

tap "Pelipper"
wait_for "HELD ITEM"
shot set-editor "Pokémon editor" "Team editor → tap a Pokémon" \
  "One Pokémon's set: held item, ability, nature (raise/lower), Stat Points per stat with the resulting stat, then the moves. Champions teams use Stat Points (66 in all, 32 a stat) rather than EVs." \
  "SetEditor.java Picker.java"
back; back

tap "History" last
wait_for "RECORD"
shot history "History tab" "Bottom bar → History" \
  "Record and Elo for the format, then every battle newest first: result, opponent, Elo and its change, format, team, date, turns, and both teams as icons (filled tile = led, outlined = came in later, none = stayed on the bench). A loss with no reason yet shows 'Why did you lose?'. Chips: All, Won, Lost, To review. Hold a battle to review it; tap it for its replay." \
  "HistoryPages.java History.java"

tap "To review"
shot history-to-review "History: To review" "History → To review chip" \
  "Only battles that wait for review: losses with no reason given, and battles with starred turns whose replay has not been opened since. Looks through every battle, however old." \
  "HistoryPages.java Glance.java"

tap_prefix "Why did you lose?"
wait_for "Review this battle"
back   # the keyboard that opens with the sheet
shot battle-review "Review a battle (sheet)" "History → hold a battle, or tap 'Why did you lose?'" \
  "The review of one battle: why you lost (Lead, Misplay, Matchup, Luck, Timer), the turn that decided it, one correction ('Next time I will…'), and a longer note." \
  "ReportPages.java Ledger.java"
back
tap "All"

tap "Reports" last
wait_for "These battles"
shot reports-summary "Reports: Summary (top)" "Bottom bar → Reports" \
  "Filters (format, team, opponent, period; the row scrolls sideways) and four tabs. Summary opens with two lists. 'These battles' follows the filters: the last 20 (filled mark = win, hollow = loss, oldest left), best lead, toughest Pokémon brought. 'Your training' covers all battles: Elo and its change, calls right in 7 days, battles to review, today's focus. Rows with a chevron lead to the detail." \
  "ReportPages.java Glance.java Ledger.java"
up
shot reports-summary-more "Reports: Summary (further down)" "Reports → scroll" \
  "The rest of Summary: record and average length, win rate over time, why you lost (from your own reviews), where you lose, by team, and versions of the team." \
  "ReportPages.java Ledger.java EloChart.java"
adb shell input swipe 470 700 470 1700 200; sleep 1; adb shell input swipe 470 700 470 1700 200; sleep 2.2

tap "Your team"
shot reports-your-team "Reports: Your team" "Reports → Your team" \
  "Each of your Pokémon: a bar of how often it came (filled = led, outlined = in back, empty = left at home) with the share under it, then win rate when brought, when leading and when in back (count under each rate). Below: your lead pairs, 'Your fours' (the four brought together, most brought first; tapping one filters every report to it) and your back pairs." \
  "ReportPages.java Ledger.java"
tap "Opponents"
shot reports-opponents "Reports: Opponents" "Reports → Opponents" \
  "Opposing Pokémon: your win rate when it was on their team, when they brought it, when it led. 'Most seen' or 'Toughest' order. Tap one to filter the report to it; hold to write a note that shows at team preview. Then opposing lead pairs." \
  "ReportPages.java Ledger.java"
tap "Sets"
shot reports-sets "Reports: Sets" "Reports → Sets" \
  "Best-of-three sets: won and lost, and each set game by game." \
  "ReportPages.java Ledger.java"
tap "Summary"

tap "Game plans"
shot game-plans "Game plans" "Reports → Game plans" \
  "Plans against opposing teams you expect to meet: a named team of up to six, your leads and back for it, and notes. A plan shows at team preview when the opponent's team matches it." \
  "ReportPages.java Ledger.java"
back

tap "More" last
shot more "More tab" "Bottom bar → More" \
  "Options, Account, Chat and log, Training scorecard, and the app's version." \
  "MainActivity.java"
tap "Training scorecard"
shot scorecard "Training scorecard (sheet)" "More → Training scorecard" \
  "How your Train-mode calls have gone, by kind (damage you deal, their play, who moves first, their lead): last 7 days and all time, then what you miss most." \
  "TrainCalls.java Train.java"
back
tap "Options"
wait_for "MODE"
shot options "Options (top)" "More → Options" \
  "Mode first (Study shows the numbers, Train asks for your call each turn, Event shows only what the game itself shows) with that mode's switches, then Formats on the home screen, Display, Scene and sound, Timer." \
  "OptionsPage.java TrainCalls.java MainActivity.java"
up 300; up 300; up 300; up 300; up 300
shot options-data "Options (bottom)" "Options → scroll to the end" \
  "Your data (back up everything to a file, restore from one), About (version, what's new, check for updates), usage data." \
  "OptionsPage.java Backup.java Updater.java"
back

# ---- a battle, replayed by the fake server
tap "Battle" last
tap_prefix "Champions · VGC 2026 Reg M-D"
wait_for "Leads"
SETTLE=4 shot team-preview "Team preview" "Battle tab → tap a format; the battle opens at team preview" \
  "Top: opponent and timer (when on). Scene: both teams. Then a note link, Train mode's 'Call their lead', four places (two leads, two back; empty = dashed), and your six as tiles in two columns. Tap tiles in order; the team is sent on the fourth tap, with no confirm step." \
  "BattleControls.java ReportPages.java TrainCalls.java Scene.java"
tap "Pelipper" last
tap "Archaludon" last
shot team-preview-picking "Team preview: two leads picked" "Team preview → tap two Pokémon" \
  "A lead is a filled blue tile, in its place and in the grid (History's colour for who led). A back pick is an outlined tile. Tapping a filled place takes that Pokémon out and the later ones move up." \
  "BattleControls.java"
tap "Incineroar" last
tap "Sneasler" last
wait_for "Fight"
SETTLE=5 shot battle-turn "Battle: choosing a move (doubles)" "Team preview → fourth pick" \
  "Top: opponent, turn, ⋮ menu. Scene (long-press anything for details). Two tabs, one per Pokémon: the one being chosen for is outlined. Fight / Switch. Move buttons: name, PP, type · category · power · accuracy, and one chip per target with the effectiveness. Then the battle log and the chat box." \
  "BattleControls.java BattleCalc.java Scene.java CompactLog.java"
tap "Hurricane"
shot battle-target "Battle: choosing a target" "Battle → tap a move that needs a target" \
  "The four positions as tiles: both foes, you, your ally, with type and HP. Tapping a foe picks it; Cancel goes back to the moves." \
  "BattleControls.java"
tap "Torkoal" last
shot battle-second "Battle: second Pokémon, first one's choice shown" "Battle → after the first Pokémon's move and target" \
  "The first tab now reads 'Hurricane → Torkoal' in green (a Train/Study option; Event never shows it). Tapping that tab takes the choice back. The second Pokémon's moves are below." \
  "BattleControls.java"
tap "Electro Shot"
tap "Torkoal" last
wait_for "Call the turn"
shot train-calls "Train mode: call the turn" "Battle (Train mode) → after both choices" \
  "Before the turn is sent, Train asks what you expect: how much each of your attacks does (KO, Half+, Less) and what each foe will do (Move, Protect, Switch). The last answer sends the turn; the calls are graded when it has played. 'Skip the calls' sends without them." \
  "TrainCalls.java Train.java"
tap "Skip the calls"
wait_for "Fight"
SETTLE=6 shot battle-turn-2 "Battle: next turn, with the log" "Battle → after a turn has played" \
  "Turn 2. The compact log under the controls has one line per action of turn 1. HP and status show in the scene." \
  "BattleControls.java CompactLog.java RichLog.java"
tap "Switch · 2"
shot battle-switch "Battle: Switch tab" "Battle → Switch" \
  "Your bench as tiles: icon, name, types · item, HP. Tap one to switch the Pokémon being chosen for." \
  "BattleControls.java"
tap "Fight"
tap "⋮" last
shot battle-menu "Battle menu (sheet)" "Battle → ⋮" \
  "Options, the mode, star this turn, add a note, forfeit. After the battle it also offers the damage tables." \
  "MainActivity.java TrainCalls.java Marks.java"
tap "Forfeit"
tap "Forfeit" last
wait_for "You lost"
SETTLE=3 shot battle-result "Battle: result" "Battle → the battle ends" \
  "Result and rating change, then 'Why did you lose?' with reason chips and a note field, then Play again, Rematch, Back to menu, Add friend." \
  "BattleControls.java ReportPages.java"
tap "Back to menu"

# ---- the light theme, for two screens
tap "More" last; tap "Options"; wait_for "MODE"; up 500; tap_prefix "Dark theme"; back
tap "Battle" last
shot light-battle-tab "Battle tab, light theme" "Options → Dark theme off" \
  "The same Battle tab in the light theme: periwinkle page, white windows, navy text." \
  "Emerald.java HomePage.java"
tap "Reports" last; wait_for "These battles"
shot light-reports "Reports, light theme" "Options → Dark theme off → Reports" \
  "Reports → Summary in the light theme. Green and red are darker here than in the dark theme, for contrast on white." \
  "Emerald.java ReportPages.java"

echo ']' >> "$WORK/screens.json"
python3 tools/screens/write_readme.py "$WORK/screens.json" "$OUT" "$VERSION"
echo "wrote $N screenshots to $OUT"
