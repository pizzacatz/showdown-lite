# Bug log

Bugs found after release: what happened, the cause, the fix, and anything learned. Newest first.

## Replays ended without showing the winner (fixed in 0.14.1 and 0.14.2)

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
- **Why it took two releases:** 0.14.1 only handled forfeits and listed knockout endings as "can't be
  repaired", though the faints already in the log were enough to tell. Lesson: when a fix leaves a gap
  that the data on hand can close, close it in the same release instead of listing it as a limitation.
