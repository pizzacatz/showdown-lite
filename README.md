# Showdown Lite

A fast, portrait-first Android client for [Pokémon Showdown](https://pokemonshowdown.com).

**Design goals**
- **Opens instantly.** Pure Java, zero dependencies (no AndroidX, no Kotlin stdlib, no OkHttp), views built in code with no XML inflation. The WebSocket connects *before* the UI is built, so login overlaps with first paint.
- **Portrait layout.** Battle field on top → full-width action buttons → battle log + chat at the bottom.
- **Big buttons.** Every move and switch is a full-width button, colored by type, with power/accuracy/PP and a type-effectiveness tag (2×, ½×, No effect) against the opponent's current Pokémon.

## Doubles-first
- **Home = a stack of windows** (after Showdown Advance's main menu): **Battle** (connection dot, your name, the team in use with its icons, one big button per format you picked in **Options** with your Elo from pokemonshowdown.com, and Challenge), then **Teams**, **Options** and **Account** (which holds the Trainer card and Replays). A **Chat and log** window opens chat and the battle log. While searching, the format's button shows a timer and cancels on tap.
- **Team editor:** edit each Pokémon with controls (item, ability, Stat Alignment, a slider per stat with the final stat in green ▲ / red ▼, moves from its learnset) or as Showdown text; Champions Stat Points (a pasted classic EV team is recognised too). Items and moves are sorted by Showdown usage on that Pokémon, and new Pokémon start with their most used set. Hold and drag to reorder Pokémon and teams; the pinned app bar's Save saves and goes back. Duplicate a Pokémon or a whole team, and share a team as a pokepast.es link.
- **Usage stats:** from Smogon's monthly Showdown stats (`usage.tsv`). A GitHub Action regenerates it each month and the app downloads the new month by itself (or **Options → Usage stats**), no app update needed.
- **Tooltips:** long-press a Pokémon, a team icon or the turn counter in the battle scene for the web client's hover info (exact stats for your own team). An opponent's Pokémon also shows what it usually runs: abilities, most used items and moves, and the usual spread.
- **Battle timer:** a countdown above the move buttons while it's your move, and a vibration at 30 and 10 seconds left (**Options → Timer warning**; **Options → Vibration** turns off all of the app's vibration).
- **Match history:** **Account → Match history** has every finished battle: filters for the player, format, team and period, a search, and your record over whatever they leave (so your record against one player is a tap away), your last 10, your Elo over time on rated ladders (a chart), and each battle's opponent, their Pokémon and its replay.
- **Replays:** optionally saved after each battle as Showdown replay files (folder of your choice) and/or uploaded to replay.pokemonshowdown.com; watch saved ones from **Account → Replays** in a viewer laid out like the battle screen (scene, turn slider with a go-to-turn picker, speed slider, music toggle, switch sides, log). **Full log** puts the whole battle in the log, with **Watch ▶** on each turn to play from there; double-tap the log to give it the whole screen and back. Search them by player, Pokémon or format, and filter to wins or losses.
- **Teams:** saved on the phone, with Showdown's party icons. One team is *in use* for every format that needs one (not a team per format). Build one in the app, paste a Showdown export, or paste a pokepast.es link. **Back up teams** writes all of them to one text file in Showdown's backup format (save it to the phone or Google Drive); **Restore teams** adds them back, here or in Showdown's teambuilder.
- **Doubles battles:** two-slot field, per-slot choices (Left → Right, with Back), target picker (auto-targets when only one foe is left), spread-move tags, effectiveness shown against each foe (`½× | 2×`), forced switches per slot, one Tera per turn.
- **Back:** Android's Back goes one step back: it closes the full log, the target picker or the Switch tab, and leaves a finished battle for the main menu. In Reports it undoes the last filter or tab. It never leaves a battle still being played.
- **VGC team preview:** shows the opponent's six with types; tap your four in order (first two lead).
- **Animated battle scene:** the field is Showdown's own battle animation engine (`battle.js`, MIT-licensed) running in a WebView: animated sprites, backgrounds, move effects, HP bars. It's created after the home screen is up, so it never slows app start; the client scripts come from `play.pokemonshowdown.com` and stay in the HTTP cache. If it falls 2+ turns behind (fast opponents), it plays fast until caught up; after backgrounding or a mid-battle rejoin it jumps to the current turn. A **Skip turn** button shows while a turn plays and jumps to its end (**Options → Skip turn button** hides it). Music and sound effects have volume options. Turn it off under **Options → Battle scene** to get the compact native cards instead (also the automatic fallback if the scene can't load).
- **Challenge-only formats** (e.g. VGC Reg I): tapping prompts for a username to challenge.
- **After a battle:** **Rematch** the same opponent (or accept their rematch right there; **Options → Rematch** turns this off), **Play again** on the ladder, or **Add as a friend**. **Options → Watch replay button** (off by default) adds a button that opens the replay of the battle that just ended, saved or not.
- **Best-of-3 sets:** the game number and score, an **I'm ready** button between games (also on home), and **Forfeit the set**.
- **Challenge and friends:** challenge a player by name in any of your formats, and keep a friends list that shows who's online; tap a friend to challenge them.
- **Turn summary** (**Options → Turn summary**): what changed last turn (HP, KOs, status, stat stages, items) above the move buttons.

## Private coaching

The app keeps a private record of your submitted choices, timing and team in every mode. This includes actions that never appeared in the battle log. These records stay separate from saved and uploaded replays.

Sending is off by default. In **Options → Private coaching**, enter the HTTPS address of a receiver you trust. Saving sends waiting records and future updates, including private notes and both player names. **Send now** retries pending deliveries. Clear the address to stop future sends. Backups contain private records, so store them carefully. Deleting match history removes local coaching files, including unsent updates. It cannot recall files already delivered.

See [What Showdown Lite records](docs/recorded-data.md) for the file format, limitations and receiver contract.

## Also
- Connect to the main server (`sim3.psim.us`), auto-reconnect with backoff.
- One tap to play: pick a format and you get a random guest name, or log in with your own name/password. Only a session cookie is saved, never the password.
- Any singles or doubles format the server lists (random teams or your pasted team).
- Moves, switching, forced switches, team preview, Tera, Mega, Dynamax toggles, undo, forfeit, play again.
- HP bars, status, stat boosts, weather, field and side conditions, remaining-team dots, sprites (cached on disk).
- Damage estimates on every move (hold a move for details) and a speed check for who moves first.
- Team page: type coverage, a legality check against the server, and each team's record.
- Readable battle log, battle chat, and raw `/commands` from the chat box.
- Accept or decline incoming challenges. Rejoins your battle automatically after a reconnect or app restart.
- Release APK is about 400 KB (most of it the editor's Pokédex and usage data). Cold start measured at about 1.0 s on a software-rendered emulator (the system Settings app took 1.6 s on the same emulator).

## Not yet
Triples, more than one battle at a time, spectating, lobby and chat rooms, and private messages.

## Screens
[`docs/screens`](docs/screens/README.md) has a screenshot of every main screen, each with a note on how to reach it, what it shows and which source files draw it (the same notes are in `docs/screens/screens.json`). The data in them is invented. `tools/screens/capture.sh` takes them again on an emulator, from fixed data and a stand-in server that replays one recorded battle.

## Testing against a local server
The main server won't pair two clients from the same IP, and fresh guest names can't send challenges. To test locally:
1. Run a local [pokemon-showdown](https://github.com/smogon/pokemon-showdown) server (`node pokemon-showdown start 8000`).
2. In the app's chat box, type `/server ws://10.0.2.2:8000/showdown/websocket` (emulator) or your LAN IP. `/server` with no argument switches back to the main server.
3. Run `python3 tools/test_bot.py <your app username> gen9randombattle ws://127.0.0.1:8000/showdown/websocket` (needs the Python `websockets` package). The bot challenges you and picks random moves.

## Versions
The app version is shown under **Options → About**. The app updates itself: when a newer build is on the `latest` release, an **Update** window appears on home; tap it and confirm. Every release and what changed is in [CHANGELOG.md](CHANGELOG.md), which also explains the numbering. Bugs found after release, with their causes and fixes, are in [BUGS.md](BUGS.md). How the features from 0.23 to 0.27 work (timer, history, rematch, friends, best-of-3 sets and more) is written up in [docs/features-0.23-0.27.md](docs/features-0.23-0.27.md). Everything the detailed battle log adds is explained in [docs/battle-log.md](docs/battle-log.md).

## Download
Latest APK: [Releases → latest](https://github.com/pizzacatz/showdown-lite/releases/tag/latest) (`showdown-lite.apk`). Republish with `tools/publish_apk.sh` (builds, moves the `latest` tag, replaces the asset).

## Build
```
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk (signed with the debug key, for sideloading)
./gradlew installDebug
```
Requires JDK 17+ and Android SDK 36.

Move and species tables (`app/src/main/assets/*.tsv`) are generated from Showdown's data by `tools/gen_assets.py`; the team editor's data (`species.tsv`, `items.tsv`, `usage.tsv`) by `tools/gen_editor_data.js` (run against a built pokemon-showdown checkout; `--usage` adds the usage stats, `--usage-only` writes only those). `.github/workflows/usage.yml` runs it monthly.
