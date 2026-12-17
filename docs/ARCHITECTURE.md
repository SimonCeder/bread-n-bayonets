# Architecture — Bread and Bayonets core

Java 21, no external dependencies, package `com.breadandbayonets`. The engine is
headless (`core`), the AI separate (`ai`), Swing (`ui`) only the first shell.
`core` imports no `java.awt`/`javax.swing` and knows nothing about presentation;
map coordinates are data (`network.txt` x/y). Another shell — other graphics,
a web front end, a measurement harness — attaches through exactly three things:
**commands** (orders), **information views**, and **events**.

## The shell/AI interface

```java
Game g = Game.load(Path.of("data"), seed);          // or new Game(scenario, seed[, resolver])
Views.SideView v = g.viewFor(Side.SWEDISH);         // all a player/AI may see
List<String> errors = g.submitOrders(Side.SWEDISH, List.of(
        Order.move("brigade5_sandels", "kuopio", MarchMode.LIGHT),
        Order.prepare("brigade2_dobeln"), Order.hold("hq_klingspor")));
Views.TurnResult r = g.executeTurn();               // events, stoppedForContact, finished
```

- `DataLoader.load(Path dir)` / `load(network, scenario)` / `parse(String, String)`
  -> `Scenario` (reusable across seeds; each `Game` deep-copies the initial state).
  Structural data errors are collected and thrown with file:line references;
  extra `param`/`doctrine` keys are ignored, missing ones defaulted.
- `Game`: `submitOrders(Side, List<Order>)` (returns errors for rejected orders),
  `executeTurn()`, `executeHalfDay()`, `viewFor(Side)`, `omniscientView()` (debug/
  spectator only, `side == null`), `copy()` (deep copy incl. RNG), `date()`,
  `turn()`, `finished()`, `halfDaysRemainingInTurn()`, `network()`, `params()`,
  `scenario()`, and `state()` — full mutable state for engine/debug/measurement
  tools only, never for an AI.
- `Order` is an object: `columnId, type (MOVE|HOLD|PREPARE|DETACH),
  destinationNodeId, mode, issuer, issuedHalfDay, executeHalfDay, spec`, factories
  `Order.move/hold/prepare/detach`, `withIssuer(...)`. V1 executes immediately
  (direct column control); the issuer and time fields exist so missions and courier
  delay layer on without a new interface. Orders persist across turns until replaced
  or the destination is reached. `DETACH` carries a `DetachSpec(men, composition,
  mission, objectiveNodeId, mode)`, executes at order time and leaves the parent's
  own order standing; `Game.detachProblem(columnId, men)` gives a shell the reason
  a detachment would be rejected.
- `Views.SideView(side, turn, date, halfDayInTurn, halfDaysRemainingInTurn, finished,
  network, params, doctrine, columns, enemyReports, magazines, knownNodes, events)`:
  own columns/magazines in full (`ColumnView` with units, position, interpolated x/y,
  food days, ammo, fatigue, preparation, hunger, current order, parent/mission/
  mission node for detachments), enemy only as
  `EnemyReport` (estimated men, uncertainty 0..1, age in half-days, observed date),
  district capacity/will only for nodes the side occupies or has a magazine at, and
  the log entries visible to that side. This plus the static `Network` is the AI's
  whole world.
- `GameEvent(turn, date, halfDay, type, side, columnId, nodeId, message)`;
  `side == null` is visible to both (battles, captures), otherwise that side only.
  Types: TURN, ORDER, ARRIVAL, CONTACT, COMBAT, SUPPLY, STARVATION, REINFORCEMENT,
  SEA, SCOUT, INFO.
- `Network`: `nodes()`, `edges()`, `node(id)`, `neighbours`, `edge(a,b)`,
  `distanceDays(a,b | node,Position | Position,Position)`, `path(a,b)`,
  `nearestNode(Position)`, `xy(Position)`. `Supply.falloff(days, params)` is public
  so a shell/AI can preview supply reach from view data.
- `CombatResolver` is the replaceable battle interface: the engine detects contact,
  builds a `Context` (date, node or road, defender, both sides' columns, network,
  params, RNG, surprise level and its reason) and applies the `Outcome` (winner, losses and ammunition per column,
  powers, notes, summary), including the loser's retreat. A tactical layer can
  implement it instead of `BasicCombatResolver`; inject via the `Game` constructor.

## Time and execution

2-day order turns, 4 half-days; turn 1 starts on `startDate` (29 April 1808, the
setup being the evening before) and the slice runs through `endDate`.
`executeTurn()` runs the rest of the turn but **stops after a half-day in which
contact led to battle** (`stoppedForContact`), leaving the remaining half-days for
fresh orders before the next call. Per half-day: reinforcements, movement, contact
and battle (screens may refuse; surprise and capture are assessed here), detachment
rejoining, volunteers leaving and joining, magazine capture, supply, scouting. Deterministic per seed (own
SplitMix64 `Rng`, sorted iteration everywhere).

## Movement

Shortest path by nominal half-days; continuous progress on edges, so a column can
be met on a road. March modes: NORMAL x1.0, LIGHT x1.25 (train shed to 60% of carry
at the start of a marching half-day), FORCED x1.5, RETREAT x1.4 (fights badly if
caught the same half-day); fatigue per half-day 3/5/11/9, HOLD rests 10, PREPARE
rests 5 and adds a preparation level (max 3, node only). Fatigue above 30 slows the
march. Column length: only above `brigadeMen`, and only at bridge edges (a delay of
up to 0.75 half-days, about a quarter half-day at 5,000 and a half at 9,000) and as
an undeployed tail in battle. Spring mud: until `mudUntil`, `mudFactor` is a
travel-time multiplier on poor roads, half effect on main roads. Ice gates sea
supply (`iceOutDate`). Ordering a column back to the node it came from reverses it
on the edge.

## Supply — the arithmetic is the rule

Once per half-day, in rations (1 = 1 man-day). No scripted stops anywhere.

1. **Sea**: lines deliver dry bread into a magazine at the port, not before the ice.
2. **Throughput**: a magazine's `throughputPerDay` caps both milling/baking
   (grain -> bread; grain is not food) and what can be issued per day.
3. **Stage falloff**: throughput is what is *sent*; `Supply.falloff` is the share
   that arrives as food, the rest being eaten by the transport itself — 1.0 at the
   magazine, `supplyKneeShare` (0.5) at `supplyKneeDays` (3), steep fall to 0 at
   `supplyStopDays` (6) one way. Sixteen model days by land delivers exactly zero,
   however large the stock; a brigade within reach, or on a district that can bake
   for it, is fine. Scarce throughput is shared between columns in proportion to
   requests (at most two days of food taken in per half-day), so nobody hogs a
   magazine. Ammunition rides the same line. A magazine with enemy troops on it is
   cut off, and changes hands if undefended.
4. **District**: the baking budget is a district budget. Official draw is the
   node's `bakePerDay` scaled by willingness, as an extraction-weighted pool
   (0.95 of nominal for halted Swedish columns, 1.15 for Russian) shared per
   man, moving columns at half weight, unused shares redistributed, capped by
   remaining `localCapacity` — a headquarters does not draw like a brigade and
   two moving columns do not draw a halted district's full budget. That is what
   makes a baking pause emerge instead of being scripted. Capacity depletes;
   willingness falls with unpaid extraction, capped per day by doctrine.
5. **Eating**: the self-supplied share (`1 - transportedShare`) comes out of what
   is left of that same nominal district budget, never a second one, and the
   rest from the train. Unmet need becomes fatigue and sickness/desertion
   (`starvationLossPerDay` at full hunger), and is visible as `hungerFraction`
   in the view.

`SupplyForecast.balance(view, column, nodeId, moving)` is the same arithmetic
from a side view only — magazine throughput and falloff shared by draw, the
district pool per man, self-supply in the budget, effective against paper
baking, who shares the district, net balance and a limiting factor — used by
both the shell's bread panel and the AI, so neither keeps a second copy. An
unknown district is reported unknown, not filled in from initial data. It is
one day with own columns where they stand: no march simulation or
last-observed district state yet.

The engine is symmetric; doctrine parameters are the only difference between the
sides (carry, transported share, cash, coercion, restraint, scouting).

## Contact, battle, scouting

Contact: same node, same road within 1.5 half-days, or a column within half a
half-day of an enemy-held node; groups fight one battle. The defender is the side
that stood still (else the better prepared, else the larger). V1 resolver:
effective strength (unit type/quality, guns) x fatigue x ammunition x preparation
and position (fort/town/chosen ground/river crossing, defender only) x arrival time
within the half-day and undeployed tail x retreat stance, times one random factor
per side. The defender holds unless clearly beaten; losses grow with closeness and
are heavier for the loser, ammunition and fatigue are spent, and the loser retreats
along a road toward its magazines (or back the way it came) under an engine-issued
retreat order, unless the capture check below takes it first.

Scouting after every half-day (and at setup): certain at a quarter day, likely to
1.5 days, possible to 3, better with jaeger/cavalry/cossack screens and the side's
`scoutFactor`; estimates carry uncertainty and reports age out after
`reportMaxAgeDays`. Battle reveals the enemy almost exactly, for that moment. The
target has a signature: log-scaled in men, plus guns and march mode, less when
halted, and a detachment in its own country is hidden by guides — so 150 jaegers
are no longer as easy to see at two days as a corps with a train.

## Detachments, surprise, capture, volunteers

A detachment is an ordinary `Column` with `parentColumnId`, `mission`
(VANGUARD|RAID|SCREEN|GARRISON) and `missionNodeId`, so movement, supply, contact,
views and deep copy need no second entity. Shed at a node only, 100–500 men by
default, at most a third of a parent of at least 800 keeping 600, one per parent
and four per side, no artillery, composition by preset (LIGHT jaeger then horse,
BALANCED proportional, FOOT infantry first) from real units, food in proportion,
ammunition copied, deterministic ids (`<parent>_det1`, …). Optional
`subcommander|columnId|name|quality|note` data names an officer once, where
attested; quality is a small term in scouting and surprise, never raw power.
Endurance, not speed: edge days, mode speeds and mud are untouched, but a
detachment without train or guns gathers march fatigue at
`detachmentFatigueFactor` (0.5). Its real speed is emergent — a moving
detachment eats its fill from almost any district, where a brigade must halt to
bake. A screen alone against at least twice its men reports and falls back
without battle, and is revealed. A detachment ending a half-day at its parent's
node rejoins it (not in the half-day it was shed); volunteers go home first. If
the parent is lost it becomes an ordinary column keeping its mission.

Surprise is an information state computed in `Game.fight` from the defender's
reports and handed to the resolver in `Context`, with a reason for the log and a
future tactical layer: a fresh report (at most two days old, placing the attacker
within two days) means never; otherwise attacker size/guns/mission/guides against
defender light troops, a screen within a day, works, recent battle, fatigue and
hunger set one bounded seeded check. Node battles only; COMPLETE only for at most
about 600 men without guns against at most 900. Works are not readiness: COMPLETE
ignores preparation, reduces position toward 1, puts
`surpriseReadinessComplete` (0.45) of the defender under arms and drops the
defender-holds threshold to parity; PARTIAL halves the works at 0.70 readiness.

Capture is deliberately uncommon. Completely cut off — every road out sealed
within `captureCutoffDays` (1.0) of the beaten column by at least
`captureCutoffShare` (0.5) of its men — surrenders deterministically; an enemy
days away at the next node, or a small detachment down one road, has encircled
nobody, and a column with every road occupied somewhere but none sealed breaks
out down the weakest road. Otherwise only a beaten column of at most 600 men,
without 300 friendly men within a day, runs a capped (6% per battle half-day)
risk from surprise, odds, isolation, close retreat quality, pursuit by light
troops, fatigue, hunger and ammunition; a narrow band above that loses
stragglers to pursuit.
Prisoners leave play and are counted per side in `GameState`, with volunteers
raised/lost and detachment losses; no escort or food burden yet.

Volunteers are a doctrine parameter (`volunteerFactor`, whose country this is),
not per-side will: a detachment of at most 500 in a willing district with no
enemy present may be joined by up to about 300 militia, quality 1, once per
district per side per fortnight. They eat, count in signature and caps, cost the
district capacity and will (more if killed), and leave after about a week, after
a defeat, on rejoining, or too far from home.

## Keys the engine reads

Scales: fatigue 0..100, column ammo 0..100 (a battle uses roughly 20-35), magazine
ammo in the same points, capacity/grain/bread in rations, will 0..100, quality 1..5.

`param` (default): `startDate`, `endDate`, `mudUntil` (generic defaults; scenarios
set their own), `mudFactor` 1.5 (travel-time multiplier), `iceOutDate` (none),
`brigadeMen` 2500, `supplyKneeDays` 3, `supplyStopDays` 6, `supplyKneeShare` 0.5,
`reportMaxAgeDays` 6, `willLossFactor` 0.6, `starvationLossPerDay` 0.012,
`combatLethality` 1.0, `detachParentMinMen` 800, `detachParentKeepMen` 600,
`detachMinMen` 100, `detachMaxMen` 500, `detachMaxShare` 0.34, `detachPerParent` 1,
`detachPerSide` 4, `detachmentFatigueFactor` 0.5, `surpriseReadinessComplete` 0.45,
`surpriseReadinessPartial` 0.70, `surpriseCompleteMaxMen` 600, `surpriseMaxMen` 1200,
`volunteerMaxMen` 300, `volunteerDays` 7, `volunteerMinWill` 50,
`volunteerCooldownDays` 14, `volunteerRangeDays` 7, `captureCutoffDays` 1.0, `captureCutoffShare` 0.5. Everything else in the data (wagon loads, ship rations, ...)
is documentation the engine ignores.

`doctrine` (Swedish/Russian defaults): `carryDays` 5/10, `transportedShare` 1.0/0.6,
`cashShare` 0.10/0.50, `coercion` 0.4/0.8 (0..1; extraction multiplier
0.75 + 0.5*coercion), `pacificationCap` 0.7/0.85 (0..1; willingness loses at most
8*cap points per day to that side), `scoutFactor` 1.1/1.0, `volunteerFactor` 1.0/0.05.

## Design choices and gaps (v1, honest)

- No forward-magazine building, magazine replenishment by purchase, or wagon/horse
  pools: magazines live on stock, throughput, capture and sea lines; districts are
  drawn on directly by columns. Hay/fodder, skjuts horses, guerrilla line costs,
  weather beyond mud/ice dates, landings as player choices, and cash as a stock are
  not modelled yet — cash is only the doctrine share that protects willingness.
- Supply lines are not interdicted en route (only a magazine with enemy on it is
  cut off); the best magazine by falloff is chosen automatically.
- One battle per contact group per half-day and no pursuit beyond the retreat step
  and the capture check. Detachments exist (above), but no artillery in them, no
  splitting on an edge, no prisoner escorts/exchange, no per-side district will,
  and surprise is node battles only. Combat losses still do not scale enough with
  odds and preparation is still very strong and fast; see docs/MEASUREMENTS.md.
- Orders execute immediately; missions, courier delay and commander character are
  prepared for in the order object, not implemented. No save file yet (deep copy
  exists; state is small enough to serialise later).
- Calibration is deliberately in data and params, not code: if measurement shows
  the army starving where it historically merely went hungry, the first knobs are
  magazine throughput, `supplyKneeShare`, district bake/capacity and
  `starvationLossPerDay`, in that order.
