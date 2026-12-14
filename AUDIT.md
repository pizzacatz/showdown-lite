# Showdown Lite — Project audit

**Overall assessment: 7.5/10.** I think this is an impressive independent Android project with a genuinely useful product behind it. Its biggest weakness is that the engineering infrastructure hasn't kept pace with the feature development.

You've built considerably more than a mobile Showdown client. The team builder, matchup preparation, battle reviews, historical analysis and replay integration make this a competitive Pokémon training companion. That's where I think its real potential lies.

I audited version **0.81.1**, commit `de9119d`, including the Java source, build configuration, storage, release tooling and documentation.

## Status after 0.82.9

What has been done about each finding since this audit was written (at 0.81.1). The audit text below is unchanged.

| Finding | Status | Version |
|---|---|---|
| Android 8 compatibility | Fixed; lint has no errors. Testing on an Android 8 device is a non-priority (owner's decision, 2026-12-14) | 0.81.2 |
| Deleting a team could select the wrong one | Fixed; the team in use is kept by id | 0.81.2, 0.82.1 |
| Team backups incomplete | Full backup and restore of everything | 0.82.0 |
| Update check said "latest" on failure | Fixed | 0.81.2 |
| Release signing | Same key, now named outside the repository and checked before each publish; `RELEASING.md` | 0.82.6 |
| `MainActivity` too large | 8,717 → about 2,300 lines; 12 classes split out | 0.82.2–0.82.8 |
| No unit tests | 63 tests, with battle-log fixtures; run on every push | 0.81.2–0.82.8 |
| History serialization | Off the calling thread | 0.82.1 |
| UI rebuilding | Measured: 2–21 ms a page on average with 1,051 battles. Left as it is | 0.82.7 |
| Release workflow | Dirty-tree, version, key and APK checks; versioned releases; checksums; changelog notes; no delete-and-recreate | 0.82.0–0.82.6 |
| Accessibility | Lint's touch warnings settled; replay sliders named; four labels fit at large text sizes. Not reviewed with TalkBack | 0.82.7, 0.82.9 |

Product ideas (section 8), not built:

- **Training dashboard:** its figures already exist, spread over the Battle tab's focus card, History and Reports. One page for them is a design decision.
- **Team version comparison:** exists (Reports → versions of a team).
- **Replay practice mode:** exists (the replay viewer's Train button).
- **A team per format:** goes against the app's "one team for all formats" design; left out on purpose.

## 1. Audit results

| Area | Rating | Assessment |
|---|---:|---|
| Features | 9/10 | Excellent breadth and competitive utility |
| Product direction | 9/10 | Clear purpose and differentiation |
| Performance design | 8/10 | Lightweight architecture, thoughtful caching |
| Code readability | 7/10 | Good explanatory comments, increasingly complex classes |
| Architecture | 5/10 | Too much responsibility concentrated in MainActivity |
| Data integrity | 6/10 | Good foundations with several preventable risks |
| Release engineering | 5/10 | Convenient publishing, fragile release management |
| Automated testing | 2/10 | Almost entirely reliant on manual testing |
| Documentation | 8/10 | Particularly good changelog and bug documentation |

### Build verification

I ran the project's Gradle checks locally.

| Check | Result |
|---|---|
| Debug APK build | ✅ Passed |
| Unit tests | ⚠️ No test sources |
| Android Lint | ❌ 5 errors, 59 warnings |
| Working tree | ✅ Clean |
| Java source | 20,071 lines across 36 files |

The audit was source-based, with build and static analysis verification. I haven't exercised the UI on a physical device or played live battles, so the performance and usability assessments remain provisional.

[View the generated Android Lint report](app/build/reports/lint-results-debug.html)

---

# 2. What you're doing particularly well

### The lightweight philosophy

I would absolutely preserve the pure Java, dependency-free approach.

For this particular application, it makes sense. You're building a responsive interface around a network protocol with relatively modest rendering requirements. You've avoided a considerable amount of framework overhead.

I wouldn't undertake a Kotlin or Jetpack Compose rewrite.

### The native and WebView combination

Using native controls for battle decisions while delegating animations to Showdown's existing rendering engine is a sensible architectural choice.

The native fallback, animation catch-up logic and background handling demonstrate that you've considered real gameplay conditions.

### The competitive analysis features

These are arguably the strongest parts of the application.

- Team version tracking
- Match history and Elo progression
- Opponent scouting
- Matchup game plans
- Replay annotations
- Key-turn identification
- Post-battle reviews
- Usage-based recommendations

Together, these give the application an identity beyond simply playing Showdown on a phone.

### Documentation and development history

I particularly like [BUGS.md](BUGS.md). Recording the symptom, underlying cause and eventual fix is excellent engineering practice.

Your [CHANGELOG.md](CHANGELOG.md) also provides a surprisingly detailed record of the project's evolution.

The next step is turning those historical bugs into permanent regression tests.

---

# 3. Issues I would fix immediately

## 🔴 1. Android compatibility problems

Your minimum supported Android API is 26, but several methods require newer Android versions.

| Location | Required API | Potential consequence |
|---|---:|---|
| [MainActivity.java:303](app/src/main/java/dev/showdown/lite/MainActivity.java#L303) | 28 | Startup crash on Android 8 |
| [Updater.java:59](app/src/main/java/dev/showdown/lite/Updater.java#L59) | 28 | Update-check crash on Android 8 |
| [Icons.java:132](app/src/main/java/dev/showdown/lite/Icons.java#L132) | 31 | Icon decoding crash on Android 8–11 |

The first is particularly important because `appVersion()` is called during startup when installing the crash handler.

The surrounding `catch (Exception)` won't catch a `NoSuchMethodError`.

For version handling, introduce a shared compatibility method.

```java
static long versionCode(PackageInfo info) {
    if (Build.VERSION.SDK_INT >= 28) {
        return info.getLongVersionCode();
    }
    return info.versionCode;
}
```

Use the older compatible `BitmapRegionDecoder` overload on devices below API 31.

The remaining two lint errors concern back navigation and broadcast receiver registration. Both already have explicit version-dependent handling, so I'd verify those paths and add narrowly scoped lint suppressions where justified.

**Priority: Fix before the next release.**

---

## 🔴 2. Deleting a team can select the wrong team

In [MainActivity.java:3692–3695](app/src/main/java/dev/showdown/lite/MainActivity.java#L3692), the selected team's index is retrieved after the team list has already been shortened.

`Teams.inUse()` clamps the index to the new list size. The deletion logic then decrements it again.

For example:

| Before deletion | After deleting Team A |
|---|---|
| Team A | Team B ← incorrectly selected |
| Team B | Team C |
| Team C ← selected | |

This could cause someone to enter matchmaking with the wrong team.

The immediate fix is to retrieve the selection before modifying the list.

The better long-term solution is already available in your data model. Every team has a permanent ID.

**Store the selected team using its ID instead of its list position.**

That also simplifies reordering, duplication, deletion and restoration.

---

## 🔴 3. Team backups are incomplete

Your teams contain several properties.

```java
String name;
String text;
String id;
String head;
String notes;
```

However, [Teams.backup()](app/src/main/java/dev/showdown/lite/Teams.java#L82) exports only the name and team text.

Restoring a backup therefore loses:

- Team notes
- Permanent team identities
- Team version references
- Associations with existing historical records that depend on those IDs

The application also disables Android automatic backups through `android:allowBackup="false"`.

That makes a comprehensive manual backup particularly valuable.

### My recommendation

Offer two distinct export options.

| Option | Contents |
|---|---|
| Export for Showdown | Existing compatible text format |
| Full Showdown Lite backup | Versioned archive containing application data |

The full backup should include teams, notes, match history, version history, game plans, replay annotations, friends and preferences.

Exclude authentication cookies and other session credentials. Make replay files optional because they may significantly increase archive size.

Include a restore preview and validation before changing existing data.

**Given how much personal competitive data the app now accumulates, I'd make this a major priority.**

---

## 🔴 4. Release builds use the debug signing key

In [app/build.gradle](app/build.gradle#L17):

```gradle
signingConfig signingConfigs.debug
```

This is understandable for an early prototype. At version 0.81.1, with an integrated updater and publicly distributed APKs, it's time to formalize signing.

The immediate concern is update continuity. Losing or changing the signing key can prevent existing installations from accepting future builds.

I recommend:

- Securely back up the existing signing key.
- Establish dedicated release signing configuration.
- Keep signing credentials outside the repository.
- Document the release and recovery process.
- Verify signing identity before publishing each APK.

**Don't simply replace the current key.** Existing users need a compatible update or migration path.

---

## 🟠 5. Update failures incorrectly report that the app is current

[Updater.java](app/src/main/java/dev/showdown/lite/Updater.java#L65) returns `null` for both a failed update request and a successful check with no available update.

[MainActivity.java:263](app/src/main/java/dev/showdown/lite/MainActivity.java#L263) interprets either outcome as:

> You have the latest version.

A disconnected device could therefore report that everything is up to date.

Introduce explicit outcomes.

```java
enum UpdateStatus {
    AVAILABLE,
    UP_TO_DATE,
    NETWORK_ERROR,
    INVALID_RESPONSE
}
```

Background checks can remain quiet. Manual checks should communicate failures accurately.

---

# 4. The biggest architectural problem

## MainActivity is becoming unmanageable

Your largest source files are:

| File | Lines |
|---|---:|
| `MainActivity.java` | **8,610** |
| `ReplayActivity.java` | 1,026 |
| `RichLog.java` | 1,017 |
| `PsLog.java` | 979 |
| `Battle.java` | 873 |
| `Ledger.java` | 760 |
| `SetEditor.java` | 720 |
| `Calc.java` | 716 |

**MainActivity alone contains approximately 43% of the project's Java code.**

It handles responsibilities including:

- Networking and connection lifecycle
- Authentication
- Matchmaking
- Battle protocol processing
- Battle controls
- Navigation
- Team editing
- Settings
- Match history
- Analytics
- Replay management
- Game plans
- Notifications
- Application updates

This makes changes increasingly difficult to isolate and test.

### How I'd restructure it

Keep the existing Java architecture and gradually extract responsibilities.

```text
dev.showdown.lite/
│
├── MainActivity.java
│
├── battle/
│   ├── Battle.java
│   ├── BattleController.java
│   ├── BattleChoices.java
│   ├── BattleTimer.java
│   └── BattleLog.java
│
├── network/
│   ├── WebSocket.java
│   ├── ConnectionManager.java
│   ├── Login.java
│   └── Matchmaking.java
│
├── teams/
│   ├── Team.java
│   ├── TeamRepository.java
│   ├── TeamEditor.java
│   └── TeamBackup.java
│
├── analysis/
│   ├── History.java
│   ├── Ledger.java
│   ├── Reports.java
│   └── GamePlans.java
│
├── replay/
│   ├── ReplayActivity.java
│   ├── ReplayFiles.java
│   └── ReplayRecorder.java
│
└── ui/
    ├── HomeScreen.java
    ├── SettingsScreen.java
    ├── BattleScreen.java
    └── TeamScreen.java
```

I'd extract one responsibility at a time, starting with settings and team management. Leave live battle processing until you have regression tests around it.

There's no need for a disruptive rewrite.

---

# 5. Automated testing is the most valuable investment

Your existing [test_bot.py](tools/test_bot.py) is useful for integration testing. However, Gradle confirmed that there are no application unit tests.

This project is particularly well suited to automated testing because so much of Pokémon Showdown is deterministic text processing.

### The first test suite I'd build

| Component | Tests |
|---|---|
| `Team` | Import, export, nicknames, forms, EVs, Champions stat points |
| `Teams` | Reorder, duplicate, delete, restore, preserve selection |
| `Battle` | Switching, fainting, requests, doubles, reconnects |
| `Calc` | Damage calculations, ability interactions, type changes |
| `ReplayFiles` | Duplicate openings, missing results, incomplete files |
| `History` | Persistence, deduplication, migration, ratings |
| `Ledger` | Team fingerprints and version relationships |
| `Updater` | Version comparison and failed requests |

### Use real replay fixtures

This would be particularly powerful.

```text
app/src/test/resources/battles/
├── doubles-forced-switch.txt
├── singles-reconnect.txt
├── mega-evolution.txt
├── ability-type-change.txt
├── best-of-three.txt
└── forfeit-final-turn.txt
```

Feed sanitized protocol logs through the battle parser and assert the resulting state.

Every time you encounter a new battle bug, add a fixture reproducing it before implementing the fix.

This would give you confidence to improve battle logic without accidentally breaking previously supported mechanics.

Test-only dependencies would preserve your zero-dependency production APK.

---

# 6. Performance improvements

Your performance-conscious design is apparent throughout the code. There are nevertheless several areas where the growing feature set could introduce slowdown.

## History serialization

[History.java:253](app/src/main/java/dev/showdown/lite/History.java#L253) performs JSON serialization synchronously before handing the resulting string to the background file writer.

The history limit is **10,000 battles**.

Saving a review or changing replay stars can therefore serialize thousands of records on the calling thread, including the UI thread.

I'd move serialization off the UI thread using a consistent snapshot and consolidate consecutive writes.

## Team storage

`Teams.current()` loads the entire team collection and then calls `inUse()`, which loads the entire collection again.

This produces unnecessary JSON parsing and allocations.

A small `TeamRepository` with an in-memory cache would solve this while also providing a single place to enforce selection and persistence rules.

## UI rebuilding

The recurring pattern of:

```java
builtMode = -1;
refresh();
```

is convenient, but it makes it difficult to predict how much work a minor state change will trigger.

Gradually introduce more specific updates for:

- Timer changes
- Connection status
- Battle buttons
- Team selection
- Search results
- History filters

Measure before making large rendering changes. I'd establish startup, battle-response and history-loading benchmarks first.

---

# 7. Release and development workflow

The current [publishing script](tools/publish_apk.sh) builds the APK, moves a rolling Git tag, deletes the existing latest release and creates a replacement.

It's convenient, but there are avoidable failure modes.

For example, if creating the replacement release fails after the previous one is deleted, the app's update source becomes temporarily unavailable.

### Recommended release pipeline

```text
Commit
  ↓
Compile
  ↓
Unit tests
  ↓
Android Lint
  ↓
Release build
  ↓
Verify APK version and signing identity
  ↓
Publish versioned release
  ↓
Update latest release reference
```

You already have GitHub Actions infrastructure for refreshing usage statistics. I'd add a separate workflow for compilation, testing and lint on every push.

Other worthwhile changes include:

- Prevent publishing from a dirty working tree.
- Validate that `versionCode` matches `versionName`.
- Preserve previous downloadable APKs.
- Generate APK checksums.
- Capture release notes from the changelog.
- Remove the deprecated Gradle configuration before upgrading to Gradle 10.

---

# 8. Product improvements I'd consider

These are the features I'd be most interested in as a competitive player.

## A. A unified training dashboard

You already collect much of the underlying information.

A dashboard could summarize:

| Metric | Illustrative display |
|---|---|
| Last 20 battles | 13–7 |
| Current win rate | 65% |
| Elo change | +82 |
| Best-performing lead | Incineroar + Rillaboom |
| Most difficult matchup | Rain |
| Battles awaiting review | 4 |
| Current training focus | Improve positioning |

These are illustrative values, not actual user statistics.

The application's existing analysis features would become more accessible through one consolidated view.

## B. Team version comparison

Your existing team fingerprint and version tracking makes this a natural extension.

Let users compare two versions of a team and see:

- Pokémon changes
- Move changes
- Item changes
- Stat changes
- Win rates
- Matchup performance
- Lead combinations
- Number of games played

Always display sample sizes so small amounts of data aren't overinterpreted.

## C. Replay practice mode

This would be my favorite new feature.

Allow a player to reopen a replay and pause immediately before a decision.

1. Display the information available at that turn.
2. Let the player choose moves and targets again.
3. Reveal their original decision.
4. Show what happened.
5. Allow them to record an alternative plan.

This builds directly on your existing replay viewer, key turns and review system. It could be useful without requiring an embedded battle simulator.

## D. Format-specific team selection

Your README explicitly describes one active team across all formats.

I'd make it possible to remember the last selected team for each format.

For example:

- Champions doubles → Team A
- Champions singles → Team B
- VGC → Team C

Keep a global default as a fallback.

This would reduce friction for players who regularly switch formats.

## E. Accessibility improvements

Lint identified six clickable-view accessibility warnings.

I'd also review:

- Information currently available exclusively through long presses
- Color-only indicators
- Large system font sizes
- TalkBack navigation
- Replay slider accessibility
- Haptic feedback alternatives
- Small-screen and foldable layouts

The emphasis on large battle buttons is already a good foundation.

---

# 9. My recommended roadmap

| Release | Focus | Main work |
|---|---|---|
| **0.82** | Reliability | API compatibility, team-selection bug, updater errors, lint |
| **0.83** | Testing | Unit tests, replay fixtures, CI |
| **0.84** | Data protection | Full backups, restore validation, stable team selection |
| **0.85** | Architecture | Extract team management, settings and networking |
| **0.86** | Performance | History persistence, caching, rendering benchmarks |
| **0.90** | Competitive tools | Training dashboard and team version comparison |
| **1.0** | Stability | Release signing, migration testing, accessibility, polish |

These are suggested milestones, not requirements.

---

# Final verdict

I think you've built something worth continuing.

The most impressive aspect is how many features reflect actual competitive Pokémon workflows. Someone clearly understands the friction involved in battling, preparing teams and reviewing losses on a phone.

Your biggest risk now is accumulated complexity. Every new feature adds another interaction with existing battle state, persistence, navigation and analytics.

**If this were my project, I would spend the next few releases consolidating what already exists.**

My top five priorities would be:

1. Fix the Android compatibility errors.
2. Add automated battle and team regression tests.
3. Implement comprehensive backups.
4. Break apart `MainActivity`.
5. Formalize release signing and continuous integration.

After that, I'd invest heavily in the competitive training features. That's where Showdown Lite has the strongest opportunity to distinguish itself.

No source files were modified during this audit.
