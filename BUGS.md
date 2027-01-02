# Bug log

Bugs found after release: what happened, the cause, the fix, and anything learned. Newest first.

## Stat changes from items had no triangles in the log (fixed in 0.99.0)

- **Symptom:** a Mirror Herb boost showed without its triangles and "now +X". The same held for every
  stat change from an item.
- **Cause:** the detailed log puts those after the word "rose" or "fell". For an item, Showdown writes
  "The Mirror Herb raised Sneasler's Attack!", so the word was never found.
- **Fix:** for a change from an item, the log looks for "raised" or "lowered" (`RichLogTest`).

## The app closed when a search ended the instant it began (fixed in 0.95.1)

- **Symptom:** the app closed by itself just after a format was tapped. Seen on the emulator, with a
  stand-in server that ends the search at once; possible since 0.28.0 with Background battles on.
- **Cause:** `BattleService.stop` could run before Android had delivered the start. Android closes an app
  whose foreground service is stopped before it has called `startForeground`
  (`ForegroundServiceDidNotStartInTimeException`).
- **Fix:** a stop that comes that early is remembered, and the service stops itself once it is up.
- **Checked:** tapping a format while the app starts, 0.95.0 crashed in 2 of 8 runs, 0.95.1 in 0 of 32.

## Replays ended without showing the winner (fixed in 0.14.1, 0.14.2 and 0.15.1)

- **Symptom:** a replay played up to the last turn and then stopped. No "X won the battle!" in the
  scene or the log.
- **Cause:** `MainActivity.onBattleMessage` saved the replay (from `afterBattleUpdate`) *before* adding
  the current chunk of protocol lines to `battleRaw`. The chunk that ends a battle is the one holding
  `|win|`, so every replay the app saved stopped just before the result.
- **Fix, new replays (0.14.1):** add the chunk to `battleRaw` first, then save.
- **Fix, replays saved before 0.14.1:** the viewer (`ReplayActivity.addMissingWin`) adds the missing
  `|win|` line when it opens a file without one:
  - 0.14.1: from a forfeit or inactivity message ("X forfeited." / "X lost due to inactivity.").
  - 0.14.2: from the faints. The side whose whole team fainted loses. The team size comes from the
    last `|teamsize|` line (4 after VGC team preview), else the `|poke|` count, else 6. Each Pokémon
    counts once, and Revival Blessing takes one off. Checked against 46 real KO-ended replays with
    `|win|` removed: all correct.
- **What old files actually lack:** the server sends a battle's whole final turn as *one* message
  (checked with the simulator: the last chunk holds that turn's moves, its knockouts and `|win|`). So a
  replay saved before 0.14.1 is missing the entire last turn, not just the result line. For forfeits
  and timer losses it's only `|win|`, because the server sends the "X forfeited." notice on its own
  before it.
- **0.14.2's faint counting did nothing on real old files:** the knockouts that ended the battle were
  in the missing turn, so no side ever reached zero.
- **0.15.1:** the viewer works from who was left *before* the missing turn. Only Pokémon on the field
  can faint in one turn, so a side could only have lost if it had no more left than it has on the field
  (2 in doubles). If exactly one side was that low, it lost. If both were, the file can't say, and the
  viewer shows that instead of guessing. It also notes that the last turn wasn't saved. Checked against
  401 real replays cut off at their final turn: 213 winners found, 188 "can't tell", 0 wrong.
- **Why it took three releases:** 0.14.1 only handled forfeits and listed knockout endings as "can't be
  repaired", though the faints already in the log were enough to tell. 0.14.1 only handled forfeits and listed knockout endings as "can't be
  repaired", though the faints already in the log were enough to tell. 0.14.2 was tested on complete
  public replays with only the `|win|` line deleted. That is a guess at what the broken files look like,
  not what they are, so it passed while failing on the user's real files.
- **Lessons:**
  - Test a repair against the real broken data, or an exact reproduction of how it broke; here that
    means cutting the replay where the save actually stopped.
  - When a fix leaves a gap that the data on hand can close, close it in the same release instead of
    listing it as a limitation.
