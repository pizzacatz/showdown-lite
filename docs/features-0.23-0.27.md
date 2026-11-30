# Features added in 0.23–0.27

This file covers the features added in versions 0.23.0 to 0.27.0: what each one does for the player, how it
works, and how it was tested. Short release notes are in [CHANGELOG.md](../CHANGELOG.md).

## Contents

| Version | Features |
|---|---|
| 0.23.0 | Duplicate a Pokémon or team, pokepast.es import, turn timer, opponent usage tooltips, match history, replay search, automatic usage-data updates, team backup and restore |
| 0.24.0 | Options → Vibration |
| 0.25.0 | Rematch from the finished battle, Share on pokepast.es, Options → Turn summary |
| 0.26.0 | Challenge and friends page, friends list, Add friend after a battle, Options → Rematch |
| 0.27.0 | Best-of-3 sets |

All settings below are in **Options**. Each one is a key in the app's preferences file (`sd.xml`), shown in brackets
with its default.

---

## 0.23.0

### Duplicate and pokepast.es import
- **Duplicate team** (team page): saves first, then inserts "Name (copy)" right after the team and opens the
  copy.
- **Duplicate** (Pokémon page, shown while the team has fewer than 6): copies the set by exporting and
  re-parsing it, and puts the copy right after the original.
- **Paste team** also accepts a pokepast.es link. `Teams.pasteId` finds the paste id, and `Teams.fetchPaste`
  downloads `https://pokepast.es/<id>/json`. The paste's title becomes the team name if the name is empty.
  Carriage returns and trailing spaces are removed from every line.

### Turn timer
- Showdown sends the player `|inactive|Time left: N sec this turn | M sec total…` at the start of each turn,
  and `|inactive|Name has N seconds left.` while the timer counts down.
- `Battle.timerLine` keeps `timerSec` up to date. `timerTurn` remembers the amount the turn started with, so
  the "has 30 seconds left" messages can't cancel the 30-second warning. After rejoining mid-turn, the turn's
  start wasn't seen, so `timerTurn` is set to `MAX_VALUE`.
- A "⏱ m:ss left this turn" line shows above the move buttons and turns red at 30 seconds.
- The phone vibrates once at 30 seconds left and three times at 10. With the app in the background and
  notifications on, it also sends a notification.
- Setting: **Timer warning** [`timerBuzz`, on]. It's only shown while Vibration is on.

### Opponent info in tooltips
- `scene.html` marks tooltips for opposing Pokémon with `<!--foe:Species-->`.
- For active slots, the side index has to go through `viewpointSwitched`: `B.sides[(+B.viewpointSwitched) ^ side]`,
  as in battle-tooltips.js.
- `Tip.withUsage` adds a usage section from that month's Showdown stats (Champions VGC or main VGC):
  - abilities, most used first
  - the top 4 items and top 8 moves, with percentages
  - the usual nature and spread

### Match history (Account → Match history)
- `History.java` stores every finished battle in the `history` pref as JSON, newest first, up to 1000.
  Each battle is saved once (keyed by room). It records:
  - the format, the opponent and the result
  - the team you used, and both sides' Pokémon
  - the number of turns
  - the replay (a saved file or an uploaded link)
- **Elo:** `fetchRatings` runs 4 s and 20 s after a battle. `History.fillElo` then gives the newest battle of
  each format (within 6 hours) its new rating, but only once the format's W+L count is higher than
  `gamesBefore`, so the rating shown always includes that battle.
- **The page has:**
  - format chips
  - your record and your last 10 games
  - an Elo chart (`EloChart.java`), shown only for rated battles
  - your record per team
  - one row per battle. Tapping a row opens its replay: the saved file, or the uploaded one on
    replay.pokemonshowdown.com.

### Replay search
- A search box and All / Won / Lost chips on the Replays page.
- `ReplayFiles.info` reads each saved replay's battle log for the players, format, winner and every Pokémon
  seen, and caches the results in the `replayIdx` pref. That's why searching "scizor" finds a battle even
  when Scizor isn't in the file name.

### Usage data updates
- **On GitHub:** `.github/workflows/usage.yml` runs on the 2nd, 9th and 16th of each month and can also be
  started by hand. It runs `node tools/gen_editor_data.js <ps> app/src/main/assets --usage-only` and commits
  `usage.tsv` if it changed.
- **In the app:**
  - Every 3 days (`usageCheckedAt`), or on demand from **Options → Usage stats**, `Dex.refreshUsage` downloads
    the raw `usage.tsv` from the repo.
  - It keeps the file in `filesDir` only when its month is newer than the copy built into the APK.

### Team backup and restore
- **Back up teams** saves every team to one text file through the system file picker, which also reaches
  Google Drive. The file uses Showdown's backup format: `=== Name ===` followed by the team text, for each team.
- **Restore teams** reads that format (`Folder/Name` headers become `Name`) and adds the teams that aren't
  already saved. Showdown's own teambuilder can import the same file.

## 0.24.0: Options → Vibration
- Setting: **Vibration** [`vibration`, on], under Display.
- All of the app's haptics go through `Views.haptic()`, which does nothing while `Views.haptics` is off.
- Turning it off also calls `Views.applyHaptics(decorView)`, which runs `setHapticFeedbackEnabled(false)`
  over the whole view tree. Without that, Android's own long-press buzz would still fire.
- DragSort's extra buzz when a row lifts was removed. Android's long-click feedback already covers it, so
  drags used to buzz twice.
- Your keyboard's key vibration is the keyboard's own setting.

---

## 0.25.0

### Rematch
- A finished battle offers **Rematch [opponent]**. It sends `/challenge opp, format` and stays on the
  finished battle. **Play again** for ladder formats sits below it.
- While the rematch is pending, the screen shows "Rematch sent. Waiting for…" and **Cancel rematch**
  (`/cancelchallenge`).
- If the opponent asks first, **Accept** and **Decline** show on the finished battle.
- When the new battle's `|init|` arrives, the app leaves the old battle room and opens the new one.
- **How challenges are tracked:** newer servers send `|pm|` messages, not `|updatechallenges|`.
  - `/challenge format|…` opens a challenge and a bare `/challenge` ends it.
  - The bare one can come addressed either way round, so `onPm` works out "the other player" both ways.
  - This fixed accepted challenges that stayed listed on home.

### Share on pokepast.es
- The button is on the team page. After a confirm dialog (pastes are public and can't be deleted),
  `Teams.uploadPaste` posts pokepast.es's own form to `/create` with `title`, `author` (left empty), `notes`
  and `paste`.
- It reads the new paste's link from the redirect's `Location` header, copies the link and opens the share
  sheet.
- Links are remembered in the `pasteUrls` pref, keyed by a hash of the title and text. Sharing the same team
  again reuses the link instead of creating another paste.

### Turn summary
- Setting: **Turn summary** [`turnSummary`, off], under Battle.
- At each `|turn|` (and at `|win|`/`|tie|`), `Battle.closeTurn` compares every Pokémon with a snapshot taken at
  the start of the turn and lists, per side:
  - HP change ("−45% → 55%"), "fainted", status gained or cured
  - stat stage changes on active Pokémon ("stat changes cleared" after Haze and the like)
  - notes: "ate Sitrus Berry", "lost …", "Mega Evolved", "Tera Fire"
- It shows above the move buttons as "Turn N · You: … · Foe: …". The lead switch-ins before turn 1 are only
  shown when something changed (Intimidate, for example).
- During a forced switch after a KO, the turn isn't over yet, so it shows "Turn N so far" using
  `Battle.turnSoFar()`.

---

## 0.26.0

### Challenge and friends page
The light pop-up dialog was replaced by a page (`M_CHALLENGE`, `buildChallenge`) that uses the menu's theme
(dark by default). The home row reads **Challenge and friends**, with how many friends are online. It has:
- **Waiting:** your pending challenge, with **Cancel challenge**.
- **Challenge from:** incoming challenges, with **Accept** / **Decline**.
- **Player** name field, **Format** chips (your home formats, plus the challenge-only format you tapped) and
  **Challenge**.
- **Friends:**
  - an add field
  - one row per friend, with a green or grey dot and "Online", "In a battle" or "Offline", online friends first
  - tap a friend to challenge them in the selected format; hold to remove them

The page's text fields are kept between rebuilds so typing survives. The page is rebuilt when a challenge
changes or a friend's status arrives.

### Friends list
- `Friends.java` keeps the list on the phone in the `friends` pref.
  - It isn't Showdown's account friends list, so it works with guest names and needs no friend requests.
  - The flip side: it won't match the friends on your Showdown account.
- **Online status:**
  - `|/cmd userdetails <id>` is answered with `|queryresponse|userdetails|{json}`. `rooms: false` means
    offline. A room starting with `battle-` means "In a battle".
  - Queries are sent 120 ms apart, up to 50 friends, because the server rate-limits.
  - They go out after signing in, when the page opens, and from home at most once a minute.
- **Add [opponent] as a friend** shows on a finished battle when the opponent isn't already a friend.

### Options → Rematch
- Setting: **Rematch** [`rematch`, on].
- Off: finished battles don't offer, show or answer rematches. Challenges still arrive on home as usual.

---

## 0.27.0: Best-of-3 sets

### How Showdown runs a set
(server source: `server/room-battle-bestof.ts`)
- **The set** lives in a parent room `game-bestof3-<format>-N`. **Each game** is an ordinary
  `battle-<format>-M` room.
- **At the start of each game**, the battle room gets:
  - `|html|<table…>`: both players' names, then a row of `fa-circle` (won) / `fa-circle-o` (not yet won)
    icons. Some `</td>` tags are missing, so it's parsed row by row, not cell by cell.
  - `|uhtml|bestof|<h2><strong>Game N</strong> of <a href="/game-bestof3-…">a best-of-3</a></h2>`.
- **Between games**, the set room sends
  `|c|~|/uhtml controls,<div…>Are you ready for game N…<button … value="/msgroom <set room>,/confirmready">`.
  - After the player confirms, the button is `disabled` ("waiting for opponent").
  - An empty `/uhtml controls,` clears it.
- The next game starts when both players are ready, or after 40 seconds.
- **When the set is decided**, the set room gets `|win|Name` (or `|tie`).
- `/forfeit` in the set room forfeits the whole set. In a battle room it forfeits only that game.
- The games are unrated on their own. The rating changes once, after the set.

### What the app does
- **Routing:** `handleMessage` sends `game-bestof…` rooms to `onBestOfMessage`. It keeps track of:
  - the pending "ready" command and the next game number (`boRoom`, `boReadyCmd`, `boNextGame`, `boReadySent`)
  - which sets are over, and their winners (`boEnded`)
- **Battle.java:**
  - Reads the header and the wins table into `bestOfRoom`, `bestOf`, `game` and `winsBefore`.
  - Keeps the ready box and `tempnotify` lines out of the log.
  - `wins()` adds the current game's result, and `seriesOver()` checks it against the wins needed.
- **`setOver()`** is true when the games decide the set, or when the set room sent `|win|` (a forfeited set).
- **Top bar:** "Game 2 of 3".
- **Between games** (`renderSetControls`):
  - "You won game 1! / Best-of-3 · You 1–0 Opp"
  - **I'm ready for game 2** (sends the button's command), then "Ready. Waiting for…"
  - **Forfeit the set** (asks first)
  - **Back to menu (the next game still opens)**
- **Home** shows "Your best-of set: game N is about to start" with **I'm ready** while you're out of the
  battle. The next game's `|init|` opens it automatically.
- **When the set is decided:** "You won the set 2–1!" or "… won the set by forfeit (0–1).", then Rematch,
  Play again and Add friend as usual. Leaving also leaves the set room.
- **Find again** doesn't search during a set.
- **History:** every game is recorded. The set's last game gets `gamesBefore` so the set's Elo change is
  picked up.

---

## Testing setup
Everything above was tested on the Android emulator against a local Showdown server, with a Python test bot as
the opponent:
- **Server:** a pokemon-showdown checkout, started with `node pokemon-showdown start --no-security 8000`.
  `adb reverse tcp:8000 tcp:8000` lets the emulator reach it. In the app, `/server ws://localhost:8000/showdown/websocket`
  points it there.
- **`tools/test_bot.py`:** logs in as a guest, challenges the app's user and plays random moves. Variants of it
  were used for:
  - sending or accepting rematches
  - confirming "ready" between the games of a set
- **Best-of sets** were tested with `[Gen 9] Chimera 1v1 Random Battle (Bo5)`, which needs no team and uses the
  same set protocol as the Champions VGC Bo3 formats. One real Bo3 set was then played on Showdown and worked
  as expected.
- **Checks:** UI state was read with `uiautomator dump` and screenshots. Vibrations were checked with
  `dumpsys vibrator_manager`.
