# What Showdown Lite records

A reference for coaching and skill metrics: every item the Android app stores, its field name, when it is written, and how far it can be trusted.

- **Source:** the Android code at version 0.88.0. No data from a phone was inspected.
- **Scope:** this describes the data; it does not contain any. To get the data, use **Options → Back up app data to a file**.
- **Upkeep:** check this file again when `CoachCapture`, `CoachStore`, `History`, `Ledger`, `Train`, `Marks`, `Focus`, `Backup` or `ReplayFiles` changes.

## 1. Where everything lives

Paths are inside the app's private files folder unless noted.

| Store | Holds | Written | In the backup zip |
|---|---|---|---|
| `coach/` | Private decision journals, battle JSON and delivery state | Automatically in every mode | Yes |
| `history.jsonl` | One row per finished battle | Automatically | Yes |
| `moves.jsonl` | Move counts per battle, both sides | Automatically | Yes |
| `teamvers.jsonl` | Full text of each team version played | Automatically | Yes |
| `calls.tsv` | Graded predictions (the scorecard) | When you make calls | Yes |
| `marks/<room>.tsv` | Stars, notes, calls and deductions by turn | Both | Yes |
| Settings (`sd`) | Teams, plans, notes, focus, options | Both | Yes, except the items in section 8 |
| `Replays/*.html`, or your chosen folder | Full battle logs | Only if **Save replays** is on (off by default) | **No** |
| `review-YYYY-MM-DD.md`, beside the replays | A summary of the day's reviews | When you save a battle review | **No** |

In the backup zip, data files are under `files/` and settings are in `prefs.json`.

### Joining the files

- **Battle:** `history.room` = `moves.r` = column 8 of `calls.tsv` = the `marks` file name (without `.tsv`).
- **Team version:** `history.ti` + `history.tv` = `teamvers.id` + `teamvers.v`.
- **Replay:** `history.rp` = the replay's file name.
- **Best-of set:** battles that share `history.set`, ordered by `history.g`.

## 2. Battle history: `history.jsonl`

One JSON object per line, oldest first, up to 10,000 battles. Past that, the oldest are dropped. Only battles you played to an end are recorded.

### Recorded automatically

| Field | Meaning | Notes |
|---|---|---|
| `t` | When the battle **ended** | Phone clock, milliseconds since 1970 |
| `room` | Battle room ID | |
| `f`, `fn` | Format ID and name | |
| `o` | Opponent's name | |
| `r` | Result: `W`, `L` or `T` | |
| `turns` | Last turn reached | |
| `team`, `ti`, `tv` | Your team's name, permanent ID and version | Empty for random formats; the team as sent for that battle |
| `m`, `th` | Your and their Pokémon | From team preview; without preview, only those seen |
| `mb` | Pokémon you brought | Your actual picks when the game lists them, including any that never came in |
| `ob` | Pokémon they brought | **Only those that appeared**, so it can be incomplete |
| `ml`, `ol` | Your and their leads | |
| `mg`, `omg` | Who Mega Evolved on each side | Absent if nobody did |
| `ots` | Open team sheets were shown | Absent means no |
| `elo` | Your rating after the battle | `-1` if unknown |
| `d` | Rating change | `-2147483648` if unknown |
| `gb` | Ladder games in the format before this one | `-1` if not applicable |
| `set`, `g` | Best-of set's room and game number | Absent outside sets |
| `sw` | Set result: `W`, `L` or `T` | On the game that ended the set, when known |
| `md` | Mode: `0` Study, `1` Train, `2` Event | The mode when the battle **ended**; absent on old rows |
| `fo`, `fk` | Your focus, and the key saying which calls relate to it | The focus when the battle **ended** |
| `rp` | Saved replay's file name | Empty if not saved |
| `up` | Replay upload was switched on | Not proof that the upload succeeded |
| `sc` | Moves were read from the log | Internal flag |

### Added by you

| Field | Meaning | Values |
|---|---|---|
| `why` | Why you lost | `lead`, `misplay`, `matchup`, `luck`, `timer` |
| `fh` | Whether you held your focus | `h` held, `p` partly, `l` lost |
| `fx` | One correction for next time | Free text |
| `n` | What happened | Free text |
| `kt` | The turn that decided the battle | Turn number |
| `st` | Number of turns starred or noted | |
| `ss` | Replay opened since they were starred | |

A missing review field means "not reviewed", not "no problem".

## 3. Move use: `moves.jsonl`

One object per battle: `r` is the room, `m` your moves, `o` the opponent's. Each is Pokémon → move → times used.

- **Totals only:** no turn, target, damage or order.
- **Counts uses, not hits:** a move that missed or was blocked still counts.
- **Excludes called moves:** those triggered by another move or an ability.
- **Shows revealed moves only** for opponents, not their full set.
- If a room appears twice, the last line wins. Rows for battles no longer in the history may be pruned.

## 4. Team versions: `teamvers.jsonl`

A row is added the first time a saved team is played in a new exact form.

| Field | Meaning |
|---|---|
| `id` | Team's permanent ID |
| `v` | Version fingerprint; any change to a Pokémon, move, item or stat makes a new one, reordering doesn't |
| `p` | The version it came from, as `id/v` |
| `name` | Team name at the time |
| `t` | When it was first played |
| `text` | The full team in Showdown format |

Edits you never played are not recorded as versions.

## 5. Predictions

### Scorecard: `calls.tsv`

Tab-separated, no header, one row per graded call:

| # | Column | Notes |
|---|---|---|
| 1 | Time | Milliseconds since 1970 |
| 2 | Format | `replay` for calls made while watching a replay |
| 3 | Kind | See below |
| 4 | Subject | What the call was about |
| 5 | Your call | |
| 6 | What happened | Can be empty when void |
| 7 | Grade | See below |
| 8 | Room | Empty for replay calls; missing on older rows |
| 9 | Turn | `0` for replay calls; missing on older rows |
| 10 | Mode | As `md` above. Replay calls are always `1`; missing on older rows |

| Kind | Question | Answers | Subject | Asked by default |
|---|---|---|---|---|
| `lead` | Which Pokémon will they lead? | Pokémon | Their team | Train |
| `play` | What will this opponent do? | Move, Protect, Switch | Their Pokémon | Train |
| `dmg` | How much will your move do? | KO, Half+, Less | `yours\|move\|target` | Train |
| `live` | Will yours survive the turn? | Lives, Faints | Yours vs theirs | No |
| `order` | Who moves first? | Pokémon | Everyone on the field | No |

`lead` and `play` can also be switched on in Study. Replay training asks `play` only.

| Grade | Meaning | Count in accuracy? |
|---|---|---|
| `right`, `wrong` | Clear result | Yes |
| `luck` | Your answer and the result were both possible from the damage roll | No |
| `void` | The turn never tested it (missed, blocked, critical hit, didn't move) | No |
| `open` | The Speed ranges overlap, so no answer is certain | No |

**Limits**
- Event battles add no calls to the scorecard.
- Skipped calls leave no trace. Calls are also skipped with under 20 seconds left.
- Calls waiting on a turn can be lost if the connection drops.
- `order` is graded against the app's Speed estimate, not the order seen in battle.
- A partly right lead is graded `wrong`; column 6 shows how many were right.
- The damage estimate is not in this file. For live battles it is in the `call` line in `marks`.

### Turn marks: `marks/<room>.tsv`

Tab-separated: turn, kind, text.

| Kind | Meaning | Source |
|---|---|---|
| `star` | Turn you want to revisit | You |
| `note` | Your note on the turn | You |
| `call` | A graded call in words, with the estimate for damage calls | App |
| `learn` | Something the app deduced | App |

`learn` lines cover narrowed ranges for an opponent's stats, first-turn-only moves that no longer work, and the odds of repeating a protecting move. They are saved **in every mode, including Event**. They show what could be known, not what you noticed.

## 6. Full replays

Off by default. This is the **full turn-by-turn record of battle events**; without it, the log is discarded once you leave the battle.

**Includes**, when the server sends it:
- Every move, target, switch, faint, miss, critical hit and Mega Evolution, in order.
- HP after each change: exact for your side, a percentage for theirs.
- Status, stat changes, weather, terrain and side conditions.
- Items and abilities as revealed, and open team sheets.
- Server timestamps, timer messages, player ratings and battle chat.

**Leaves out:** the choices you had each turn, and the choice you submitted.

The app also keeps an index of saved replays (`replayIdx`): players, winner, format, turns, teams, brought and leads.

## 7. Your preparation (settings)

| Key | Holds |
|---|---|
| `teams` | Each saved team's name, text, ID, last-played version and your notes |
| `plans` | Opposing teams, with leads, backs and notes for each plan |
| `monNotes` | Your notes on opposing Pokémon |
| `focusText`, `focusKey` | Current focus only; past ones are on each battle's row |
| `friends` | Friends' names |
| `teamInUse`, `teamInUseId` | Team in use |
| `teamRecId` | Win/loss/tie summary per team |
| `teamIdsByName` | Links old battles to team IDs |
| `pasteUrls` | pokepast.es links you made |

The **daily review note** gathers that day's focus, results, loss reasons, key turns, call accuracy, corrections and notes. It is built from the files above, so treat it as a summary, not a separate source.

## 8. Account, options and caches

Little coaching value; listed for completeness.

- **Account:** `name` (username) and `sid` (session cookie, **a secret**). The password is never stored.
- **Ratings:** `ratingsUser` and `ratingsCache`, the latest Elo, GXE, wins and losses per format. Each fetch replaces the last, so **GXE has no history**.
- **Modes and training:** `mode`, `trDmg`, `trPlay`, `trLead`, `trLive`, `trOrder`, `stPlay`, `stLead`.
- **Battle aids:** `calc`, `speedCheck`, `turnSummary`, `theirMoves`, `timer`, `timerBuzz`.
- **Display and sound:** `dark`, `anim`, `fastAnim`, `musicVol`, `seVol`, `vibration`, `tapHaptic`, `startBuzz`, `alertSound`.
- **Log and chat:** `compactLog`, `richLog`, `chatBox`, `ignoreNicks`, `ignoreOpp`, `ignoreSpects`, `hideChat`, `streaming`, `allowBots`.
- **Replays:** `replaySave`, `replayUpload`, `replayTree`, `replayCompact`, `replayNotes`, `replaySpeed2`, `replayMusic`.
- **Other options:** `rematch`, `addFriend`, `findAgain`, `notify`, `bgBattles`, `staySignedIn`, `autoUpdate`, `homeFormats`, `homeRegMD`, `lastFormat`, `archMatch`, `teCov`, `server`.
- **Caches:** `formatsRaw`, `fn_<format>`, `usageCheckedAt`, usage stats, sprites, icons and web files.
- **Temporary:** `sentTeam` (last team sent), `restoreToken`, and `crash.txt` (one crash report, shown at the next start, then deleted).

Left out of the backup: the coaching address and its display settings, `sid`, `replayTree`, `formatsRaw`, `usageCheckedAt`, `restoreToken`, `sentTeam`, files not listed as included in section 1, and the downloaded caches.

## 9. What is not recorded

- Pure thinking time. Request-to-submission time can include animations, interruptions and training.
- Alternatives you only considered in your head, or your reasoning, unless you write a note.
- Which aids you looked at during a turn.
- The opponent's unseen picks, moves, items or stats.
- The opponent's rating, except where a saved replay includes it.
- App usage, such as session length or time in the team builder.
- Tilt, fatigue or confidence.

## 10. What this supports for coaching

| Skill | Metric | Needs | Caution |
|---|---|---|---|
| Results | Win rate by format, team version or mode | History | Show the number of games; small samples mislead |
| Progress | Elo over time | History | Leave out unknown values |
| Team preview | Win rate by lead or by four brought | History | Results aren't proof of a good choice |
| Matchups | Win rate against each Pokémon | History | `ob` misses unseen Pokémon |
| Team changes | Before and after a version change | History, versions | Opponents and rating also change |
| Lead reads | `lead` accuracy | Calls | Train or Study only |
| Prediction | `play` accuracy, by Pokémon | Calls | Compare with always answering "Move" |
| Damage knowledge | `dmg` accuracy, by matchup | Calls | Exclude `luck` and `void` |
| Deliberate practice | Focus held, and calls on the focus | History, calls | Focus held is self-reported |
| Loss causes | Share of each `why` | History | Self-reported; show how many losses were reviewed |
| Adaptation | Results in games 2 and 3 of a set | History | Best-of sets only |
| Turn quality | Missed KOs, poor switches, wasted Protects | **Saved replays** | Needs analysis the app doesn't store |

**Rules for a coach reading this data**
1. Treat automatic fields as fact, except for the limits noted above.
2. Treat `why`, `fh`, `fx` and notes as the player's opinion.
3. Treat `learn` lines as the app's deductions.
4. Count only `right` and `wrong` in call accuracy, and keep live and replay calls separate.
5. Never read missing data as zero or "no".
6. State the sample size with every rate.

## 11. Deletion

- **Deleting the match history** removes local coaching files and pending deliveries, `history.jsonl` rows, `moves.jsonl` and `teamvers.jsonl`. It leaves calls, marks, replays and review notes, so those can refer to battles that no longer have a row.
- **Restoring a backup** replaces the app's current data; it does not merge.

## 12. Private coaching records

From 0.88.0, the app records decisions locally in Study, Train and Event without adding questions. Playing back a replay does not create live decisions. The record contains private team and review data. Keep backups private. These fields are never added to a replay.

Under the app's private `files/coach/` folder, each battle has a journal (`.jsonl`), a snapshot (`.json`) and delivery state (`.status`). A background writer appends and syncs submissions as they happen. A process kill before the writer runs can still lose the newest event. The app checks journals on startup. If it has choices but never saw the result, the record can lack `history`. This is **not** a loss. A later result can complete it. A server-selected timeout action isn't a submitted choice.

### Sending and receiving

In **Options → Private coaching**, saving an HTTPS address enables sending. It starts empty. **Send now** retries the queue. Clearing the field stops new sends. An in-flight request cannot be recalled. The address is excluded from backups and restoring a backup turns sending off. Restoring an older backup can replace unsent edits. Deleting history removes the local coaching folder, including its queue, but does not delete remote copies.

The app POSTs one UTF-8 JSON object (Content-Type `application/json`, maximum 1,000,000 bytes) to the configured address. It does not follow redirects or attach the Showdown sign-in. A receiver should identify each battle by `room`, keep its highest `rev`, and acknowledge duplicates safely. It should accept additional fields within version 1.

- Only HTTP 200 with a JSON boolean `{"ok":true}` acknowledges that revision.
- HTTP 400 or 413, or exceeding the size limit locally, blocks that revision until the battle changes. Blocked files count as waiting.
- Other failures remain queued for the next app opening, battle or manual retry. Edits, stars and late ratings can cause a new submission.
- Restoring an older version of a battle still on the phone advances its revision above the local copy. A different device cannot know a receiver's latest revision.

### Snapshot fields

| Field | Meaning |
|---|---|
| `v`, `app`, `rev` | Contract version 1, app version and battle revision starting at 1 |
| `room`, `start`, `p1`, `p2`, `side` | Room ID, first server timestamp in seconds or null, player names and your side |
| `team` | Sent team ID, version and Showdown text as `id`, `v`, `text`. Empty object for random teams, absent when unavailable |
| `choices` | Submitted attempts in order, including cancelled and rejected ones |
| `history` | Same row as section 2 when available |
| `marks`, `calls` | Section 5 rows for this room. Marks use a numeric turn, kind and text. Call columns are strings |

For each request ID (`rqid`), use the last attempt whose `state` is `sent`. An attempt can instead be `undone` or `rejected`, including a local send failure. Sent means submitted, not proof of execution. A turn can have multiple requests. Missing data is unknown.

| Choice field | Meaning |
|---|---|
| `kind`, `turn`, `raw` | `preview` (turn 0), `turn`, `replace` after a faint or `pivot` mid-turn, turn number and the submitted choice text |
| `picks`, `options` | At preview, selected species in order and the roster and pick count from the request |
| `slots` | Left first. Each gives `mon` and `do` (move, switch or pass), plus move name, `mega` and `target`, or switch destination `to`. Targets 1, 2, -1, -2 map to foe-1, foe-2, ally-1, ally-2. Null means no explicit target |
| `slots[].options` | Individual slot's move list, PP, disabled flags, target types, bench candidates and known restrictions. A candidate may conflict with the partner's choice or a hidden restriction |
| `at`, `ms`, `left` | Submission time in epoch milliseconds, elapsed milliseconds since that request arrived, and timer seconds left when known. Undo keeps the original clock. A new request ID starts a new clock |
| `firstSelectionMs`, `selectionChanges` | Time to first recorded pick and count of pre-submission reversals. These don't measure unexpressed thoughts |
| `calls`, `trainingMs` | Whether a training prompt appeared and time spent in the separate turn questions. Preview lead questions share the pick screen, so no separate duration is available |
| `interrupted`, `mode`, `focus`, `focusKey`, `update` | Possible interruption, training context at submission and whether the server flagged a corrected request |

Compare decision times within similar request types and modes. Separate interrupted decisions and account for training time. The request clock can include animations. Use the replay to check what resolved and which opponent information was available.
