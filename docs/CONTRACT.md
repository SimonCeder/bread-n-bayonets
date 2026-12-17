# Bread and Bayonets — build contract (v1)

Java 21, no external dependencies, English code/UI. Package `com.breadandbayonets`.
Architecture (Simon's decision): headless `core`, separate `ai`, Swing `ui` now,
**planned replacement of the graphics/UI part later**. Therefore:
- `core` and `ai` must not import `java.awt`/`javax.swing` or assume any presentation.
- UI talks to core only through commands (orders), information views, and events/log.
- Map coordinates/layout are data (network.txt x/y), never hard-coded in the engine.
- `docs/ARCHITECTURE.md` documents this interface so another shell can attach.

## Time
2-day order turns, 4 half-day steps. Start: evening 28 April 1808 (turn 1 = 29-30 April).
First slice playable/measurable through 30 June 1808. Deterministic seeded RNG.

## Data files (UTF-8, `|` separated, `#` comments, blank lines ignored)
Names may contain spaces/åäö but not `|`. Ids are lowercase ascii `[a-z0-9_]`.
Unknown/provisional values: put `provisional` in the flags/note field; never invent silently.

### data/network.txt
```
node|id|name|x|y|kind|port|localCapacity|will|bakePerDay|note
edge|a|b|km|halfDays|quality|bridge|note
```
- x,y: layout coordinates, roughly 0..1000 x, 0..1000 y (y down = south), data only.
- kind: town|village|junction|fort (free text ok, keep small set). port: 0/1.
- localCapacity: local food/fodder capacity in ration-days the district can yield before
  depletion (provisional model value, documented). will: 0..100 initial willingness.
- bakePerDay: bread rations/day the district can bake (provisional, calibrated:
  a large parish ~4000/day).
- halfDays: integer half-days for a normal column (model days x2). quality: main|poor.
- bridge: 0/1 (major river crossing where column length matters).

### data/scenario.txt
```
param|key|value|note
doctrine|side|key|value|note
magazine|side|node|grain|bread|ammo|throughputPerDay|note
column|id|side|name|commander|node|edgeTo|edgeProgressHalfDays|foodDays|ammo|fatigue|note
unit|columnId|type|name|men|guns|quality|note
reinforcement|date|side|columnId|name|commander|node|note
runit|columnId|type|name|men|guns|quality|note
sea|side|node|fromDate|rationsPerWeek|note
subcommander|columnId|name|quality|note
```
- side: swedish|russian. date: YYYY-MM-DD.
- column at a node: edgeTo empty or `-`, progress 0. On an edge: node=from, edgeTo=to,
  progress = half-days already travelled.
- foodDays: days of food carried with the column (double ok). ammo: abstract points.
- unit type: infantry|jaeger|cavalry|cossack|artillery|militia. quality: 1..5 provisional.
- reinforcement + its runit lines define an arriving column (May-June only in v1;
  later arrivals may be listed in docs, not necessarily data).
- magazine grain/bread in rations, ammo in points, throughputPerDay = rations/day that
  milling/baking/transport at that magazine can turn into issued bread.
- param/doctrine keys are defined by core; data author proposes documented values for:
  iceOutDate, mudUntil, mudFactor, shipRations, wagonLoadKg etc. Core must tolerate
  extra keys and default missing ones.

Doctrine parameters expected (same engine, different values):
- carryDays (swedish 5, russian 10), transportedShare (1.0 vs ~0.6),
  cashShare / selfSupply (artels), coercion, pacificationCap — core chooses exact keys
  and documents them; data file must contain them once core keys are known (coordinate
  via this file: core author appends the key list here).

## Core responsibilities
State, orders (move to node / hold / prepare / retreat stance, march mode
normal|light|forced|retreat), half-day execution with contact detection and stop
events, column length penalty only above brigade size (bridges/deployment),
supply: consumption, magazine stock+throughput, stage falloff (knee 3 days, stop 6),
local capacity/will depletion, cash/artel self-supply, sea supply after ice,
weather/mud/ice by date, scouting and per-side information views (enemy hidden;
reports with age/uncertainty), omniscient view for debug only, replaceable combat
resolver interface (v1: modifiers + random: strength, position/terrain, preparation,
arrival times from edge position, ammo, fatigue) producing losses/retreat/consumption,
reinforcements, events/log, save of state as text if cheap.
Order model must allow missions + courier delay later without rewrite (orders are
objects with issuer, issued/execute time fields, even if v1 executes immediately).

## AI
Separate package, receives ONLY its side's information view + static network data.
Simple legal play both sides, supply-aware enough not to starve itself stupidly.

## Success criteria to measure (no scripted stops in engine)
1. Swedes can historically reach Kalajoki and Kuopio in May.
2. Main body cannot be sustained at Vasa in May by land; a brigade can go further.
3. Himanko-like pause emerges at historical tempo, or honest report why not.
4. AI vs AI May-June completes legally, deterministic per seed.

## Core keys and scales (appended by core author)
Scales: fatigue 0..100 (0 fresh); column ammo 0..100 points (a battle uses roughly
20-35); magazine ammo in the same points; localCapacity/grain/bread in rations
(1 ration = 1 man-day); will 0..100; preparation is engine state, not data.
Params read by core (all optional, defaults in docs/ARCHITECTURE.md):
startDate (first day of turn 1), endDate, mudUntil, mudFactor,
iceOutDate, brigadeMen, supplyKneeDays, supplyStopDays, supplyKneeShare, reportMaxAgeDays,
willLossFactor, starvationLossPerDay, combatLethality, and the detachment/surprise/
volunteer keys listed in docs/ARCHITECTURE.md.
Doctrine keys read by core: carryDays, transportedShare, cashShare, coercion,
pacificationCap, scoutFactor, volunteerFactor. Extra param/doctrine keys are ignored.
A subcommander line names a detachment officer for a column, only where attested.
