# Showdown Lite (v0 prototype)

A fast, portrait-first Android client for [Pokémon Showdown](https://pokemonshowdown.com).

**Design goals**
- **Opens instantly.** Pure Java, zero dependencies (no AndroidX, no Kotlin stdlib, no OkHttp), views built in code with no XML inflation. The WebSocket connects *before* the UI is built, so login overlaps with first paint.
- **Portrait layout.** Battle field on top → full-width action buttons → battle log + chat at the bottom.
- **Big buttons.** Every move and switch is a full-width button, colored by type, with power/accuracy/PP and a type-effectiveness tag (2×, ½×, No effect) against the opponent's current Pokémon.

## What works in v0
- Connect to the main server (`sim3.psim.us`), auto-reconnect with backoff.
- One tap to play: pick a format and you get a random guest name, or log in with your own name/password. Only a session cookie is saved, never the password.
- Random-team singles formats: Gen 9/8/7 Random Battle, Hackmons Cup.
- Moves, switching, forced switches, team preview, Tera, Mega, Dynamax toggles, undo, forfeit, play again.
- HP bars, status, stat boosts, weather, field and side conditions, remaining-team dots, sprites (cached on disk).
- Readable battle log, battle chat, and raw `/commands` from the chat box.
- Accept or decline incoming challenges. Rejoins your battle automatically after a reconnect or app restart.
- Release APK is about 75 KB. Cold start measured at about 1.0 s on a software-rendered emulator (the system Settings app took 1.6 s on the same emulator).

## Not yet
Doubles, team builder and non-random formats, more than one battle at a time, lobby and chat rooms, challenges, animations, timer controls.

## Testing against a local server
The main server won't pair two clients from the same IP, and fresh guest names can't send challenges. To test locally:
1. Run a local [pokemon-showdown](https://github.com/smogon/pokemon-showdown) server (`node pokemon-showdown start 8000`).
2. In the app's chat box, type `/server ws://10.0.2.2:8000/showdown/websocket` (emulator) or your LAN IP. `/server` with no argument switches back to the main server.
3. Run `python3 tools/test_bot.py <your app username> gen9randombattle ws://127.0.0.1:8000/showdown/websocket` (needs the Python `websockets` package). The bot challenges you and picks random moves.

## Build
```
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk (signed with the debug key, for sideloading)
./gradlew installDebug
```
Requires JDK 17+ and Android SDK 36.

Move and species tables (`app/src/main/assets/*.tsv`) are generated from Showdown's data by `tools/gen_assets.py`.
