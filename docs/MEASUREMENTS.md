# Measurements — the four success criteria, 2026-12-15

Everything below is rerunnable: `./run.sh measure` prints the full tables
(criteria a–d, seeds 1–20), `./run.sh sim --seeds 20` the one-line games,
`./run.sh sim 2 --decisions|--events|--trace` one game in detail, and
`./run.sh aitest` the AI checks. No scripted stop exists in the engine or in
these experiments; controlled setups are built by the tool editing a loaded
state, never by changing data files.

## The AI that was measured

One code path for both sides (`ai/AiPlayer.java`), handed only its own side's
`Views.SideView` plus the static network inside it. It refuses the other
side's view and the omniscient view, and a reflection check in `AiSelfTest`
verifies that nothing in the AI package even mentions `Game`, `GameState` or a
mutable `Column`. What differs between the sides is data: doctrine parameters
and a per-column scenario bias (`ai/AiPlans.java`) — an axis of nodes, a role
(advance / delay / screen / garrison), an echelon lag and boldness. The axes
are the historical lines of operation used as a preference, not a script:
supply, scouting reports and crowding decide when a column marches, halts to
bake, masses, or gives ground, and a beaten or starving column departs from
its axis. Tuchkov's corps is cautious because it had retreat orders and no
magazine in reach, Sandels carries a smaller food reserve and accepts worse
odds; that is the whole of the personality modelling.

Supply reasoning mirrors the engine's arithmetic from view data only: magazine
throughput times `Supply.falloff`, shared between the columns drawing on that
magazine, plus the district's baking budget scaled by willingness where
known, shared between the columns in the district and halved on the march. A
column halts to bake only when halting runs a surplus and the train is short
for the next leg (a light column never bakes beyond the 60% of carry it will
shed at the first marching half-day); if its district cannot feed it, marching
to a fresh one beats starving in place. Brigades echelon one to a district
where possible and close up only when a reported enemy needs mass; an attack
is made only with the columns the reported ratio needs, and an army out of
food marches at parity rather than waiting for a textbook ratio. Enemy
judgements come from reports with age weighting — the test suite shows Tuchkov
giving ground to a reported 9,000 that is not there. Stateless and
deterministic: the same view always yields the same orders.

## Calibration done, and why

Two data changes, both provisional model values, neither an invented
historical figure (see also the addendum in `docs/DATA_SOURCES.md`):

1. **District baking +30%, district capacity set to about 28 days of it**
   (`data/network.txt`, all nodes, rounded). The original classes gave a rich
   district 3,500–4,000 rations/day and 12–16 days of capacity — but those
   numbers were anchored on a *parish* (a large parish, Pyhäjoki, attested
   baking over 120,000 rations in a month, about 4,000/day), while a node
   here is a multi-parish district: Kalajoki folds in Himango and Lochteå,
   Brahestad the Pyhäjoki stage. A district baking less than one of its
   parishes, and holding a fortnight of what that parish is attested to have
   baked in a month, was the soft spot the data notes themselves flagged
   first. Now Brahestad bakes 3,640/day with 102,000 capacity, Kalajoki
   4,550 / 127,000, Vasa 5,200 / 146,000, Lintulaks 910 / 25,000. Willingness
   still scales the budget down (Vasa at will 55 effectively bakes about
   4,030/day) and falls as the district is eaten.
2. **`mudFactor` 1.5 → 1.35** (`data/scenario.txt`, `mudUntil` unchanged).
   Neither number is in any source. Sandels is attested marching
   Pulkkila–Kuopio in seven days in the worst mud, light and without a train;
   the model distance is 10 nominal days, so even 1.35 does not reproduce
   that march (see below), but 1.5 made light columns pay nearly the full
   train penalty. The proper fix is mode-dependent mud in the engine — trains
   and artillery punished more than light columns — which was *not* done: it
   is a design change, not a bug.

Not changed: magazine throughput (Uleåborg 7,000/day), `supplyKneeShare`
(0.5 at 3 days), `starvationLossPerDay`, doctrine. The data author's warning
about Russian `transportedShare 0.6` and `cashShare 0.5` was checked against
the engine: they are **not** added as shares of one ration. The self-supplied
40% is taken straight from district capacity, the official 60% from the
train, and `cashShare` only reduces the willingness lost to extraction
(`1 - 0.7*cashShare`). No 1.1 rations.

Effect, same AI, seeds 1–20: uncalibrated data gave a mean 548 starvation
half-days per game, Kuopio taken in May in 2/20 and 8,402 Swedish men left at
1 July; calibrated, 316, 9/20 and 10,108. The Swedish army still goes hungry
— it is supposed to — but it no longer dissolves in May.

One core bug was fixed (`Game.retreat`, the only core change): a column beaten
on a road always retreated back to the node it came from, so Kulnev, already
retreating south from Siikajoki on 29 April, was sent north through his
pursuers and fought them again every half-day. A column on an edge now
retreats toward the endpoint farther from the enemy, ties to the origin.
`SelfTest` still 70/70.

## a. Kalajoki and Kuopio in May — yes for Kalajoki, half the time for Kuopio

AI against AI on the real scenario, seeds 1–20, resistance exactly as the
engine and the Russian AI provide it (no controlled enemy):

- **Kalajoki held by a Swedish brigade in May in 20/20**, 6–29 May, median
  **8 May**. That is if anything early, and the brigade usually arrives with
  **0.0–1.2 food days** in the train and 1,700–2,350 men: it gets there by
  massing against Tuchkov at Brahestad/Kalajoki and eating its train on the
  road, not by a comfortable staged advance. Kalajoki is 7.5 days from
  Uleåborg, beyond the 6-day magazine stop, so from there the army lives on
  train and district exactly as intended.
- **Sandels**: Pulkkila **2 May** in 20/20 (the magazine captured; Obuhov
  usually gives ground rather than being beaten in place), Idensalmi
  12–13 May, **first battle at Kuopio 19–22 May in 20/20**. Kuopio is
  **taken in May in 9/20** (20–23 May, 1,340–1,461 men, 2.2–3.2 food days),
  taken in early June in 4 more, and never in 7, where the first attack is
  repulsed by Obuhov plus the garrison in a prepared town position and
  Sandels cannot rebuild mass at Idensalmi before Barclay arrives. So the
  reach is historical, the outcome is a coin toss — largely because
  preparation is worth +45% and a town +15% in the v1 resolver, which makes
  660 prepared men roughly equal to Sandels' 1,450 tired ones.
- Tempo is much slower than the real Sandels: Pulkkila to a battle at Kuopio
  takes about 18 days here (a 2–3 day baking pause at Pulkkila, about a week
  on the poor Idensalmi road, a pause at Idensalmi) against the attested
  seven-day march. Nominal model days (10), LIGHT at only ×1.25, fatigue at
  10/day light and mud together make the attested march unreachable in the
  current engine, calibrated or not.

## b. The main body at Vasa — clearly yes, it cannot be held there

Controlled experiment, no enemy and no reinforcements, columns placed halted
with a full 5-day train on 29 April, land supply only. Uleåborg's magazine
falloff is 0.500 at Siikajoki (3 days), 0.218 at Brahestad (4.5) and
**exactly 0 at Kalajoki (7.5), Vasa (19) and beyond**, however large the
stock; there is no sea line to Vasa in the data. So Vasa's district is the
whole supply: 5,200/day on paper, about 4,030 at its starting willingness.

| | day 7 | day 14 | day 21 | day 31 (30 May) |
|---|---|---|---|---|
| **Main body, 9,420 men, at Vasa** | 9,420 men, 1.09 food days | 8,988 (−432), 61% of need unmet | 8,511 (−909), 61% unmet | **7,881 (−1,539), 62% unmet, fatigue 58, will 55→14** |
| 2nd Brigade, 2,150, at Vasa | 2,150, full train | 2,150 | 2,150 | **2,150, no losses, no hunger** |
| 2nd Brigade at Lappfjärd (beyond Vasa) | 2,150 | 2,150, 4.38 food days | 2,150, 3.83 | **2,150, no losses, 2.33 food days, will 13** |
| Main body at Kalajoki, for scale | 9,420, 1.00 food days | 8,972 (−448) | 8,473 (−947) | 7,835 (−1,585) |

The constraint is baking throughput, not stock: after a month Vasa still has
39,738 rations of capacity left, it simply cannot turn grain into bread for
9,420 men, and willingness collapses under the extraction. A brigade is
comfortable at Vasa and sustainable, though slowly eating the district down,
even at Lappfjärd. The arithmetic also says the main body cannot sit
concentrated *anywhere* beyond the magazine, Kalajoki included — which is
why the AI disperses it one brigade to a district, and why massing for battle
is paid for in hunger within days.

## c. A Himanko-like pause — it emerges, but short

From the AI's own decision log over the 20 games: **100 baking-pause
episodes** (a column halting because the train is short for the next leg and
the district runs a surplus; waiting for battle, echelon and rest are logged
separately and not counted). A coast brigade halted to bake in **19/20
games**, 37 episodes, mean **2.9 days**: Kalajoki 10 episodes of 1–4 days
(mean 2.5), Gamla Karleby 12 of 1–6 (2.7), Jakobstad 6 (3.3), Nykarleby 9
(3.7). The long pauses are inland, where baking is thin: Idensalmi 38
episodes of 3–14 days (mean 6.8), Pulkkila 20 of 2–3 days.

With no enemy at all (Swedish AI, Russians removed, seed 1) the same thing
happens unprovoked: Döbeln reaches Kalajoki 5 May with 2.5 food days, halts
**2 days to bake**, and goes on to Gamla Karleby 13 May, Jakobstad 17 May,
Nykarleby 21 May, Lappo 25 May; Gripenberg pauses 6 days at Jakobstad and 2
at Nykarleby, Döbeln 8 days at Lappo. The army ends that run with 10,424 of
10,770 men and only 69 starvation half-days — dispersion plus pauses works,
concentration is what starves it in the real games.

Honest qualification: these are 2–4 day brigade pauses, not a long
operational halt of the whole army at Himango. In the model a single brigade
in a rich coastal district runs a large baking surplus (Kalajoki effectively
about 3,670/day against 2,150 eaten), so it refills fast; the historical
halt presumably also involved assembling transport, horses, hay and a forward
magazine, none of which exist in v1, and a main body that was not free to
disperse one brigade to a district. If a longer pause is wanted, the lever is
those missing systems, not a scripted stop or thinner districts — thinner
districts were tried by the uncalibrated data and simply starved the army.

## d. AI vs AI, May–June — legal and deterministic, Swedes pay for the advance

Seeds 1–20, 29 April–30 June, orders at each 2-day turn and after every
battle half-day:

- **20/20 finished, 0 rejected AI orders**, no negative men or food.
  Determinism: seeds 1, 7 and 20 run twice give byte-identical end-state
  fingerprints (date, every column's position/men/food/ammo/fatigue, every
  magazine, every district's capacity and will); a different seed differs.
- Men at 1 July: Swedish mean **10,108** (9,462–11,518) of 13,870 who ever
  arrived; Russian **14,506** (13,987–15,233) of 15,992. Battles mean 17.6
  (11–24). Mean losses: Swedish **2,093 in battle and 1,669 sick/deserted
  from hunger**; Russian 1,387 in battle and **48 from hunger**. Starvation
  half-days, all columns, mean 316 (249–370), nearly all Swedish.
- Front at the end: furthest Swedish coast brigade at Lappo in 12/20,
  Kuortane 4/20, Nykarleby 4/20. Gamla Karleby is usually reached 13–31 May.
  Sandels ends at Saarijärvi in 13/20, Idensalmi 6/20, Pulkkila 1/20 (see
  gaps: Barclay's arrival at Kuopio and a beaten garrison behind him cut his
  road home). Bergenstråhle lands at Vasa 24 June and pushes to Lillkyro;
  Petrovsk and Pernau come north from Tammerfors, Vlastov appears at
  Saarijärvi on 28 June, too late to matter in this slice.

The shape is recognisable — a fast, hungry Swedish May, a Russian corps that
gives ground down the coast road and stiffens around Lappo/Kuortane as
reinforcements arrive — but Swedish hunger losses of about 1,700 in two
months are heavy, and they come mostly from massing several brigades in one
district against a prepared enemy and then marching on an empty train.

## Gaps and things the measurements exposed (not fixed here)

1. **Combat losses do not scale with odds enough.** The winner loses at least
   about 2.5% of everyone present, so 7,000 Swedes brushing Kulnev's 700 off
   a road lose more men than Kulnev does, and repeated half-day contacts on
   one road are each a full battle. Much of the Swedish battle loss above is
   this, not real battles.
2. **Preparation is very strong and very fast**: +1 level per half-day, max 3,
   +15% each, on top of town/chosen-ground. A corps that stands still for two
   days is nearly unattackable at any ratio the supply system lets the Swedes
   assemble; the advance works because the Russian AI gives ground for food
   and reported mass, not because attacks succeed.
3. **Retreat destinations can be strange.** A beaten garrison retreats to the
   neighbour nearest its magazines, which put Obuhov and the Kuopio garrison
   at Idensalmi behind Sandels; when Barclay then arrives at Kuopio, Sandels'
   only open road is the 9.5-day poor road to Saarijärvi. Plausible as a
   system outcome, odd as history, and worth a look with the tactical layer.
4. **No forward magazines, wagon/horse pools, hay or purchase**, so beyond
   Kalajoki the Swedish army lives hand to mouth on districts forever, and
   captured magazines (Gamla Karleby, Kuopio) are the only relief. This caps
   June more than the Russians do.
5. **Russian supply may be too kind**: 10 days carried, 40% self-supplied
   straight from capacity (bypassing baking entirely) and cash protecting
   willingness meant 48 hunger losses in 20 games. The doctrine values are
   reasoned, not measured, as the data notes say; the self-supplied share
   bypassing the baking budget is the part to question first.
6. **The AI is simple.** No lookahead, no detachments, no clearing its own
   rear, no counterattack planning beyond its axis, no use of sea supply
   choices (none exist yet), and its echelon can still put two brigades in one
   district when a beaten vanguard falls back through a follower. It plays
   legally and does not starve itself stupidly; it is not yet a good opponent
   for a human who disperses and stages properly.
7. Barclay enters *at* Kuopio on 15 June (data compression), so if Sandels
   holds it there is an instant battle with no approach march to react to.
