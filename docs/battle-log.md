# The detailed battle log

From 0.66.0 the full battle log (the one in Showdown's wording) carries much more than Showdown's sentences.
This file lists everything it adds, when each thing shows, where its numbers come from, and how it was built
and tested. Short release notes are in [CHANGELOG.md](../CHANGELOG.md).

## The rules it follows

- **Showdown's text is kept word for word.** Everything else is either put beside a sentence or is a change of
  colour, weight, crossing-out, indent or background. There is one exception, asked for on purpose: see
  [The one change of wording](#the-one-change-of-wording).
- Four conventions run through all of it:
  - **Crossed out** means gone, or did not happen (a fainted Pokémon, a used-up item, a move that did nothing,
    an effect that ended).
  - A **dotted underline** means new information (seen for the first time this battle).
  - **Colour** means whose side: blue is yours, red is the opponent's.
  - **Small tags** carry numbers and short facts.
- Where a number would be a guess, it is left out instead of shown.

## Where it shows, and how to turn it off

- In a battle: the log under the controls when **Options → Compact battle log** is off, and **Full log** at any time.
- In replays: the log in **Showdown wording** (the **Compact** switch shows the other one).
- **Options → Detailed battle log** (`richLog`, on by default) turns all of it off. The log then looks as it did
  in 0.65: Showdown's text with names, moves and outcomes coloured. The change of wording below stays on.
- The compact log is not changed.

## The one change of wording

| Hit | Showdown says | The app says |
|---|---|---|
| 4× | It's super effective! | It's **extremely effective**! |
| ¼× | It's not very effective... | It's **mostly ineffective**... |

The same goes for the spread-move forms ("It's extremely effective on Heatran!"). 2× and ½× keep Showdown's
words. This applies in the full log, in replays, and in the messages shown on the battle scene.

Where the multiplier comes from:

- **Champions formats:** the server says it itself (`|-supereffective|p1b: Ditto|2`), and Showdown's own text
  already uses these two sentences for it. The app's `4×` and `¼×` tags use the same figure, so they are exact
  even for a transformed or type-changed target.
- **Other formats:** the server does not say, so the app works it out from the move's type and the target's
  types at that moment (a Mega Evolved Pokémon's new types count) and rewords the sentence itself. A move whose
  type changes in battle (Weather Ball, Tera Blast and the like) is judged by its printed type; if that does
  not agree with what the server said, the plain wording is kept.

## What is added to each line

### Who and what

| Addition | Looks like | When |
|---|---|---|
| Side edge | A blue or red bar down the left of an action and every line that follows from it | Moves, switches, "can't move" lines, abilities acting on their own, Mega Evolution. Not at the end of the turn. |
| Icon | The Pokémon's icon ahead of its name | On the line where it acts: a move, a switch-in, a "can't move" line, a Mega Evolution. |
| Target | `→ Gallade` after the move, in the target's colour | Any move aimed at one other Pokémon. Showdown's text never says this in doubles. |
| Move colour | The move's box is filled with its type's colour | Every move. The box holds only the name: tap it for the type by name, category, power and the rest (removed from the box in 0.68.0). |
| Spread | `spread` tag | A move aimed at more than one Pokémon on the field (its damage is reduced). It stays a spread move when a target protects itself, is immune or is missed, and when every target blocks it. |
| Cause of HP loss or gain | A tag naming the cause: `Life Orb`, `Rough Skin`, `Grassy Terrain` | A Pokémon lost or regained HP to an item, ability, move effect or status, and Showdown's sentence does not name it ("lost some of its HP!", "was hurt!"). Red for a loss, green for a gain. Left off when the sentence already says it ("was hurt by its burn!"). |

### Did it work

| Addition | Looks like | When |
|---|---|---|
| Move crossed out | The move's box struck through, then a tag with the reason: `failed`, `missed`, `Protect` (or the blocking move's name), `0× immune`, `no target` | The move did nothing to anyone. A spread move that hit at least one target is not crossed out. |
| Multiplier | `4×` `2×` `½×` `¼×` `0×` after the effectiveness sentence | Every hit that is not neutral. Green when it favours you, red when it does not. |
| Protect in a row | `2nd in a row · 1 in 3` | Protect, Detect, Spiky Shield, King's Shield, Baneful Bunker, Burning Bulwark, Silk Trap, Obstruct or Endure used on the turn after one of them worked. Third in a row shows 1 in 9. |
| Locked | `locked · Choice Scarf` | The user holds a Choice item that is known: yours, one on the open team sheet, or one revealed in battle. |
| Moved first | `before Meowscarada` | **Live battles only.** An opposing Pokémon moved before one of yours at the same priority although the app's Speed figures say yours is faster (or slower, in Trick Room). Points at a Choice Scarf or unusual Speed. | The same turn order also narrows that Pokémon's Speed range above your moves for the rest of the battle.

### HP

| Addition | Looks like | When |
|---|---|---|
| What is left | At the right edge of the line: `129/143` for your Pokémon (exact HP), `22% left` for the opponent's, then a small HP bar | Every line where HP changes: hits, recoil, healing, poison, weather. |
| Damage colour | The "lost 78%" figure is green, yellow or red by the HP **left** (over half, over a fifth, less) | Every hit. Before 0.66 it was green or red by whose Pokémon it was. |
| HP on entry | A small HP bar after "sent out …" and "Go! …" | Every switch-in. |
| Estimate check | A line under the hit: `expected 43–50% · weaker than usual` | **Live battles only.** The hit was clearly outside the app's estimate. See [Estimate check](#estimate-check). |
| Now in range | A line under the hit: `Now in range of` and up to three of your moves | **Live battles only.** After a hit on an opposing Pokémon, the moves of your Pokémon on the field that are now sure to knock it out and were not before. |

### Fainting

| Addition | Looks like | When |
|---|---|---|
| Faint band | The faint sentence on a red band (yours) or green band (theirs), then `· you have 3 left` or `· Pyos has 2 left` | Every faint. |
| Name crossed out | The fainted Pokémon's name struck through | On its faint line and on any later line that names it. |

### Chance

| Addition | Looks like | When |
|---|---|---|
| Critical hit odds | `1 in 24`, or `1 in 8` for moves with a high critical-hit ratio | After "A critical hit!". Not shown for moves that always crit. |
| Miss odds | `missed · 10%` on the "avoided the attack" line | From the move's accuracy. Left out when accuracy or evasion has been changed, and for Blizzard, Thunder, Hurricane and the three storm moves in any weather. |
| Status odds | `10%` after the status badge | A status caused by a damaging move's side effect, from that move's description. Dire Claw shows `1 in 6`. |
| Stat drop odds | `20%` after the arrows | A stat change caused by a damaging move's side effect, when it is not certain. |
| Flinch odds | `30%` on "flinched and couldn't move!" | From the move that hit it this turn. Not shown for Fake Out (always). |
| Paralysis | `25%` on a full-paralysis line | Always. |

### Status, stats, items, abilities

| Addition | Looks like | When |
|---|---|---|
| Status badge | `BRN` `PAR` `SLP` `FRZ` `PSN` `TOX` after the sentence | Whenever a status is given. Red on your Pokémon, green on theirs. |
| Stat arrows and total | `▲▲` or `▼` (one per stage), then `now +2` | Every stat change. Green when it is good for you, red when it is not. |
| Items | Item names in gold italics | Wherever an item is named. |
| Item crossed out | The item's name struck through | When it is used, eaten or knocked off, and on later lines that name it. |
| Abilities | The ability's own line (`[The opposing Kingambit's Defiant]`) in its owner's colour, bold | Every ability line. |
| Cause and effect | Lines indented under what caused them, with a thin guide line | The stat drops under Intimidate; a berry eaten after a hit; anything a line says came from an ability or item. |
| New information | A dotted underline, plus a `new` tag for items and abilities | An opposing Pokémon's move, item or ability seen for the first time. **Only without an open team sheet**: with one, nothing is new. |
| Mega Evolution | Both Mega Evolution sentences on a purple band, then its new types and ability as tags | Every Mega Evolution. |
| The move you chose | `had chosen` and your move, crossed out | **Live battles only.** One of your Pokémon flinched, was fully paralysed or otherwise could not move. |

### The field

| Addition | Looks like | When |
|---|---|---|
| Field bands | The sentence on a band: blue for rain, orange for sun, tan for sand, pale blue for snow, pink for Trick Room, green for a terrain. Then `turn 1 of 5` | When it starts. |
| Side effects | Tailwind, Reflect, Light Screen and Aurora Veil named in the colour of the side they are on, then `turn 1 of 4` (Tailwind) or `turn 1 of 5` | When they start. |
| Ended effects | The effect's name struck through | Tailwind and screens ending, Taunt, Encore, confusion and other states ending, where the sentence names the effect. |

The turn counts assume the usual length. An item that makes weather or screens last longer is not counted.

## Lines the log adds on its own

| Line | Looks like | When |
|---|---|---|
| Turn header | `Turn 4`, then a tag per field effect (`Snow 4`, `Trick Room 3`, `Aurora Veil 4 (foe)` in red, yours in green), then the Pokémon each side has left as dots: `●●●○ v ●●○○` | Every turn. The numbers on the tags are turns left counting this one. |
| Key turn | `★ key turn` in the turn header | **Replays only**, on the turn the Key turn button jumps to. A live battle cannot know it until the end, so there it is on the result line instead. |
| Time | `Took 0:38 · you had 2:30` under the header | Every turn. "Took" is the time between the previous turn's result and this turn's first action, from the server's clock. "You had" is your timer at the start of the turn, when the timer is on. |
| End of turn | A dashed rule and `END OF TURN` | Before the first thing that happens at the end of a turn (weather, poison, Leftovers). Not shown when nothing happens. Those lines are dimmed; their HP bars are not. |
| Order | `Order: Sneasler › Incineroar › Gallade › Kingambit`, in side colours | At the end of each turn with two or more actions: the order they actually happened in. |
| Best-of-three | A blue band: `Game 2 of 3 · you lead 1–0` | At the start of each game of a set. |
| Result | The "won the battle!" sentence on a green band (you won) or red band, then `· 3 left to 0 · 9 turns · key turn 4` | The end of the battle. |

## Taps (from 0.67.0)

Three things in the full log answer a tap, in battles and in replays. They change no text, and they work
whether **Detailed battle log** is on or off.

| Tap | What happens |
|---|---|
| A Pokémon's name | Its details open: the same window as holding it on the battle scene (types, HP, ability, item, stat changes, moves seen, and for an opposing Pokémon what it usually runs). It shows the Pokémon as the scene has it at that moment. If the scene is not running, a short sheet from the app's own record opens instead. |
| A move | A sheet with what it does, as coloured tags: type (in the type's colour), category (Physical orange, Special blue, Status grey), power, accuracy (green at 100% or "never misses", yellow from 80%, red below), priority (green for +, red for −), whether it hits more than one Pokémon, then its effect in a sentence. This also works on the moves in "Now in range of" and "had chosen". |
| A turn header | The turn folds to its header plus a one-line summary of its two biggest events (`▸ Feraligatr −53% · Skeledirge −52%`, faints first). Tap again to open it. |

Notes on folding: the summary is damage from direct hits and faints only. In a live battle, folding the turn
in progress is allowed, and its later lines then appear under the folded header. In a replay, stepping
backwards writes the log out again, which opens every folded turn.

## Estimate check

For each direct hit between the two sides the app runs its damage estimate (the same one as on the move buttons
and in "Their moves") just before the hit lands, with the battle exactly as it was at that moment. It then
compares the damage actually done:

- your hit did clearly less than the lowest estimate: `bulkier than usual`
- your hit did clearly more than the highest: `frailer than usual`
- their hit did clearly less: `weaker than usual`
- their hit did clearly more: `stronger than usual`

"Clearly" means more than 7% of the bound plus 1.5 points outside the range. Nothing is shown inside the range.

It is not shown for critical hits, multi-hit moves, a hit that knocked the target out or left it at 1 HP, or
hits on your own side. In open team sheet formats the item, ability and alignment are the real ones, so a tag
there points at how the stat points are spent.

## What was offered but not built, and why

| Idea | Why not |
|---|---|
| "100% → 22%" in place of the damage sentence | It replaces text. The HP bar and what is left say the same. |
| Critical hit as a tag in place of its line | It replaces text. The line stays and gets its odds. |
| Multi-hit as a count in place of the hit lines | It replaces text. |
| Dropping "The opposing", "used" and the exclamation marks | It replaces text. |
| A switch as one "A ⇄ B" line | It replaces two lines. The HP bar on entry is kept. |

## Limits

- **Replays** have no record of your exact stats or your choices, so the estimate check, "now in range",
  "moved first" and "had chosen" show in live battles only. Everything else is the same in both.
- Odds are the plain ones. An ability or item that changes them (Serene Grace, Super Luck, Scope Lens,
  King's Rock) is not counted.
- "Moved first" does not know about abilities that change priority other than Prankster.
- The key turn is in the turn header in replays only.

## How it works

| Part | File | What it does |
|---|---|---|
| Notes | `RichLog.java` | Listens to the battle model line by line (`Battle.Tap`, called from `Battle.feed` just before and just after each protocol line changes the battle). For each line it builds a `Note`: what to put beside the text and how to restyle it. Seeing the battle before a hit is what makes the estimate check possible. |
| Text | `scene.html` (`psText`) | Showdown's own text parser still writes every sentence. Each entry now ends with the index of the protocol line it came from, and a line that prints nothing leaves a marker, so notes and sentences can be matched. |
| Drawing | `PsLog.java` | Draws the sentence as before, then applies the note: `decorate` (restyling and the tags after the sentence), `lineSpans` (edge, band, indent), `extras` (the lines the log adds on its own). New text spans: `MoveChip`, `Dotted`, `Icon`, `RightGroup` and `RightNote`, `Fill`, `Edge`, `Tree`, `Rule`. |
| Taps | `PsLog.java` | `Hit` marks names, moves and turn headers in the text (it draws nothing); `attach` finds the mark under a tap; `toggleFold` cuts a turn's lines out of the text and keeps them in its header's mark. `Scene.tipFor` and `psTipFor` build a Pokémon's details by name. |
| Live | `MainActivity.java` | One `RichLog` per battle; `noteChoice` records the move you sent for "had chosen". |
| Replays | `ReplayActivity.java` | One `RichLog` per load, given the whole log (for look-ahead) and the key turn. |
| Scene wording | `scene.html` (`patchParser`) | Rewords the 4× and ¼× sentences in the scene's own messages; it loads Showdown's type chart for that. |

Also fixed while testing: in Champions random battles the damage estimate for opposing Pokémon used far too
high stats (it read the random sets' 84 EVs as Champions stat points). `Calc.foe` now builds those the
mainline way. This affected the move buttons and "Their moves" in random battles too.

## How it was tested

On the emulator (Android 14, 945×1943), all in the release build:

- **Three live battles** in [Gen 9 Champions] Random Doubles Battle: edges, icons, targets, move details, crossed-out
  blocked moves with the reason, spread tag, multipliers, exact HP and bars at the right edge, HP on entry,
  crit and burn odds, miss odds, nested Intimidate drops and an eaten Sitrus Berry, new-information marks,
  "now in range", the estimate check, faint band, end-of-turn rule, order line, time line, turn header and
  the result line.
- **A scripted battle** (a hand-written Champions best-of-three game fed through a temporary hook, removed
  before release): the best-of-three band, Mega Evolution band with types and ability, snow and Trick Room
  bands, Aurora Veil and Tailwind in side colours, Protect twice with "2nd in a row · 1 in 3", an immune hit,
  a Choice Scarf found by Frisk and "locked" on the next move, Taunt and Tailwind ending crossed out, stat
  arrows with totals, a secondary stat drop with its odds, and both new wordings in the log and in the scene.
- **A replay** of one of the live battles: the same log, the sun band from Drought, the result line with its key turn.
- **Options → Detailed battle log off**: the same replay then shows the plain log as in 0.65, with the 4× wording kept.

One of the live battles had a 4× hit on a Ditto transformed into Noivern: the log read "It's extremely
effective!" with a `4×` tag (the app's own type chart would have said 2×).

The taps (0.67.0) were tested in a fourth live battle and in its replay: an opposing and an own Pokémon's
name, a move, and folding and reopening a turn. Not tested: the short sheet shown for a name when the scene
is not running.

Not tested: a live Champions VGC or best-of-three game with open team sheets; "moved first" and "had chosen"
(neither came up in the live battles); the key-turn mark in a replay's turn header; sand and terrain
bands (they use the same code as sun and snow).
