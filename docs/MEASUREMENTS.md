# Measurements — the four success criteria, 2026-12-15

Everything below is rerunnable: `./run.sh measure` prints the full tables
(criteria a–f, seeds 1–20 and held-out 101–140), `./run.sh sim --seeds 20` the one-line games,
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

## Detachments, surprise and capture — 2026-12-15 slice, measured honestly

Implemented in the sketch's order: signature in scouting; detachments in core
(ordinary columns, caps one per parent and four per side, 100–500 men, parent
at least 800 and keeping 600, automatic LIGHT/BALANCED/FOOT presets, no guns,
half march fatigue only — edge days, march speeds and `mudFactor` untouched);
surprise as an information state; uncommon capture; volunteers as a doctrine
parameter; AI both sides; UI. Named subcommanders are data (Malm only, where
attested). `./run.sh measure` now prints section e for tuning seeds 1–20 and
held-out seeds 101–140. Constants were tuned only on 1–20.

**Signature alone** (final formula isolated in a scratch copy with detachments,
surprise, capture and volunteers disabled and the old retreat blocking, seeds
1–20): Kalajoki 20/20 median 8 May (baseline 20/20, 8 May); Kuopio taken in
May 11/20 (9/20); coast baking pause 15/20 mean 2.4 days (19/20, 2.9); men at
1 July Swedish 9,880 (10,108), Russian 14,302 (14,506); battles 19.8 (17.6);
0 rejected orders. Size-blind scouting was hiding real friction: smaller
columns and posts are now found later, so contact happens more often.

| Sketch threshold | Seeds 1–20 | Held out 101–140 | Verdict |
|---|---|---|---|
| 1. Detachment fights at Kuopio before main body ≥12/20; taken by detachment 4–12/20 in 12–16 May | 8/20; 2 in window (3 at all, median 16 May) | 16/40; 0 in window (4 at all; one 17 May, rest June) | **Missed** |
| 2. Brigade still arrives about when it did, median 19–21 May | first main-body Kuopio battle median 22 May; Idensalmi 13 May | 22 May; Idensalmi 14 May | **Missed by a day** (see note) |
| 3. Kuopio Swedish by 23 May ≥14/20 | 5/20 | 14/40 | **Missed clearly** |
| 4. Obuhov captured/dispersed/not at first Kuopio battle ≥10/20 | 6/20; captured 4/20 | 11/40; captured 8/40 | **Missed**; capture a minority |
| 5. Complete surprise ≤ about 25% of battles, mostly detachments, reason in log | 31/543 (6%), 15 with a detachment; partial 10 | 92/1062 (9%), 53 with a detachment; partial 18 | Passed on rarity; "almost always a detachment" only half true (small scenario columns also surprise) |
| 6. Baselines | Kalajoki 20/20 median 8 May; Vasa controlled experiment byte-for-byte the old numbers (−1,539 men, 62% unmet; brigade unharmed); coast pause 18/20 mean 2.6 days; men 9,535 / 13,692 | 40/40, 8 May; pause 38/40, 2.6 days; men 9,558 / 13,681 | Kalajoki/Vasa/pause passed; **men outside ±700** (Swedish −573/−550 inside, Russian −814/−825 outside) |
| 7. Legality/determinism/caps | 20/20, 0 rejected, caps 20/20, fingerprints identical | 40/40, 0 rejected, caps 40/40 | Passed |
| 8. Both sides detach ≥15/20; prisoners both sides | 20/20 and 20/20; prisoners 4,818 Swedish-taken, 4,359 Russian-taken | 40/40 and 40/40; 11,215 / 11,234 | Passed, but see capture below |
| 9. No scenario name/date/node in core | SelfTest greps core for names and node ids; param date defaults made generic | same | Passed |

Note on threshold 2: the sketch says "reaches Kuopio or Idensalmi with median
19–21 May", which cannot be read literally — the baseline already reaches
Idensalmi about 12 May. The table therefore judges the first main-body battle
at Kuopio and reports Idensalmi separately.

What actually happens, and why the coup is rarer than the sketch hoped:
Malm is shed at Pulkkila when Sandels halts to bake, is joined by volunteers,
and reaches Idensalmi about 9–10 May — where Obuhov usually is, prepared, with
a gun. Complete surprise there is possible and does happen, but a fresh report
in the last two days, or a partial/none roll, means 400 tired men lose to 400
prepared men and the volunteers scatter. When he does get through, Obuhov
usually retreats toward Kuopio ahead of him, so the garrison is rarely the
300 sick alone. That is the model saying something defensible — historically
Obuhov was caught at Pulkkila, and capture here was deliberately made uncommon
at Simon's instruction (non-cut-off surrender capped at 12%, only at most 600
men, never with 300 friendly men within a day) — but it is not the sketch's
4–12/20 coup, and no constant was bent further to manufacture it. Kuopio by
23 May also got worse, not better: Sandels is weaker while his detachment is
away or beaten, and preparation (+45%) plus town still makes 660 defenders
roughly a tired brigade's equal. The known preparation and combat-loss gaps
above now dominate exactly as the sketch warned: battles rose 17.6 to 27.2
(26.6 held out), and because the winner loses at least about 2.5% of everyone
present, detachment and screen contacts bleed corps that brush them aside.
That, plus capture, explains the men at 1 July; Swedish hunger losses are
about unchanged (1,616/1,652 against 1,669).

Capture, plainly: 31 surrender events and 19 pursuit-prisoner events in 20
tuning games (65 and 20 in 40 held out), about 460 prisoners a game in total.
Most of the weight is deterministic cut-off under the new point-to-point
definition (a detachment on the other road now counts) and small posts, not
the capped surrender roll — but if "not so common" means rarer than about one
and a half surrenders a game, the cut-off clause is the lever to revisit, and
Sandels himself is cut off and taken in some June games.

AI detachments, honestly: Swedish 32 created in 20 games (4 lost, 24 rejoined,
2,505 men lost in battle/capture), Russian 66 (5 lost, 46 rejoined, 1,717);
held out 77 (11 lost, 59 rejoined, 6,413) and 132 (6 lost, 91 rejoined,
2,085). The Russian AI screens a lot and mostly gets its screens back; the
Swedish AI pays real men for vanguards that often fail. Volunteers raised
9,721 Swedish and 0 Russian in 20 games (22,049/0 held out), volunteer battle
losses 562/1,401 — several detachments in several districts, each capped and
expiring, but the aggregate is large and worth Simon's eye.

## Nykarleby: supply accounting, a bread forecast and rarer capture — 2026-12-15

Simon playtested the prototype and found the coast a trap rather than a
choice: split up and the food ran out at Nykarleby anyway, and what was split
could not push the Russians back. He was right. The diagnosis was run on a
copy of the prototype (`28f07d0`, before detachments), same seeds 1–20 for
every variant, with transparent human-proxy policies for the four coast
brigades (split one to a district, two brigades massed, a historical pause
and then two brigades, and others) beside AI against AI. Those policy numbers
below are the prototype's, kept separate from the integrated AI numbers at
the end; the policies are reproducible stress tests, not optimal play.

What was wrong, in short:

1. **Uleåborg's magazine does not reach.** Falloff is zero at six road days;
   Kalajoki is 7.5, Nykarleby 14.5. There are no forward magazines, no stage
   chain, and the only sea line runs from 1 June to Uleåborg, where stock was
   never the bottleneck.
2. **Districts are finite and the enemy eats first.** Nykarleby bakes 4,160 a
   day on paper but 3,224 at its starting willingness, 3,063 to halted
   Swedish columns together, half that on the march. Two brigades of 4,150
   men were about 900 rations a day short in a fresh district, before
   willingness fell; after twenty days of the Russian north corps there,
   23,907 of 116,000 capacity and willingness 24 remained.
3. **Russian self-supply bypassed the baking budget.** The 5,347-man north
   corps could take the district's 3,224 a day officially and about 1,906
   more as self-supply — some 159% of the budget — so it could stand
   concentrated, prepare, and eat the district out without hunger losses
   (AI baseline hunger losses 1,669 Swedish against 48 Russian a game).
   District sharing was also per column, not per man: a 370-man headquarters
   drew like a brigade, and two moving columns could draw a halted
   district's full budget.
4. **Concentration and preparation finished it.** The Russian AI kept
   Tuchkov, Rajevskij and Kulnev on one axis, often 4,300–4,500 men at
   Nykarleby at preparation 3 (+45%, reached in a day and a half), where
   historically about 1,400 men held the place in June. Two fresh Swedish
   brigades had 0.45 of the strength needed before random; the Swedish AI
   "managed" the coast only by arriving with 0.02 food days at fatigue 94
   and letting retreat thresholds, not battles, move the Russians. A human
   who paused historically was punished irreversibly: the district emptied
   and no inflow made waiting an investment. The UI meanwhile showed paper
   baking, so 4,150 men in a "4,160" district looked supplied.

Variants measured on the prototype, seeds 1–20. "Held" is Swedish men at
Nykarleby and no Russian, 24 June / 1 July; the historical policy is shown
by whether it reached Nykarleby at all.

| Variant | Split held | Two brigades held | Historical reached |
|---|---:|---:|---:|
| baseline | 0/20 / 1/20 | 0/20 / 2/20 | 0/20 |
| sea (controlled June lines, an upper test) | 0/20 / 2/20 | 0/20 / 2/20 | 0/20 |
| preparation (six days to max, +24%) | 0/20 / 0/20 | 0/20 / 1/20 | 0/20 |
| per-man sharing only | 0/20 / 1/20 | 0/20 / 2/20 | 0/20 |
| self-supply in budget only | 20/20 / 20/20 | 20/20 / 20/20 | 1/20 |
| **accounting (both)** | **20/20 / 20/20** | **20/20 / 20/20** | **12/20** |
| accounting + 35% soldier-baking allowance | 4/20 / 17/20 | 4/20 / 17/20 | 0/20 |
| sea + accounting | 20/20 / 20/20 | 20/20 / 20/20 | 11/20 |
| sea + preparation + accounting | 20/20 / 20/20 | 20/20 / 20/20 | 7/20 |

Self-supply in the budget is the driver; sharing alone made the Swedes worse
by removing their exploit while leaving the Russian bypass. Accounting is the
clean version, and mass still costs: all four brigades staged to Nykarleby
held it, at 2,850 Swedish hunger losses a game against split's 2,268. The
historical pause stayed hard — 12/20 reached, median 25 June, 3.46 food days
and fatigue 19 — which is the difference between impossible and difficult,
not a solved June. Causality, plainly: the concentrated Russian corps can no
longer eat nearly in full from one district, so it gives ground for food
earlier. That does not by itself recreate the historical 24 June battle;
Russian dispersion and a sensible detachment left at Nykarleby are still
missing, and in the integrated AI games below there are almost no battles
there at all.

### Applied, and deliberately not applied

Applied exactly as measured, pool formula untouched (one unused local
removed, tests rerun): district shares per man, moving columns at half
weight, doctrine extraction as a weight on the pool — an all-Swedish halted
district draws 0.95 of nominal budget, an all-Russian one 1.15 — unused
shares redistributed, and self-supply limited to what is left of the same
nominal half-day budget. No map data, march speed or paper baking changed.
Tests cover one brigade, two, and two plus a headquarters drawing the same
total; two moving columns drawing half; official draw plus self-supply never
exceeding the pool in a scarce district; redistribution from an almost-full
train; and the controlled Vasa experiment.

Not applied, because they are separate design choices and not Simon's to have
made silently: the preparation correction (arithmetically justified, weak
alone), June sea volume to held harbours (the test doubled scheduled June
sea rations; regular historical sea supply to Ostrobothnian harbours is
reported from 5 July in the project sources, and shipping should probably be
a limited pool the player allocates), and forward magazines, which do not
exist yet in any form. A +35% soldier-baking allowance was measured and was
too generous with the present districts and AI; if an allowance returns it
should be an explicit doctrine parameter, measured again.

The bread panel now uses `core/SupplyForecast`, one view-only arithmetic
shared with the AI: effective baking against paper, willingness, capacity
left and days at that draw, own men sharing the district and their need, the
selected column's expected district, self-supply and magazine rations a day
halted and on the march with the net balance and days until the train is
empty, magazine delivered a day or out of reach, ammunition in battles, and
an explicit limiting factor. Hovering a destination says what its district
can do or that its stocks are unknown; the node panel shows effective baking
and who is drawing on it. Hidden information is preserved — an unknown
district is unknown, not its initial data — and the AI's estimates are the
same forecast against the full ration, self-supply included, where before it
compared official income with the transported share only. Limitations, honestly:
one day's arithmetic with own columns where they stand, so an unseen enemy in
the district, movement and falling willingness will change it; no march
simulation with an arrival date, food and fatigue on arrival yet; and no
last-observed district state, so a district the player has left is forgotten
rather than remembered with a date. The AI still has older approximations
around the forecast (how much food a leg wants, capacity days, best magazine
falloff for ammunition), but its income and need are no longer a second copy.

### Capture, tightened

Simon's instruction was that taking prisoners should not be so common. The
detachments slice measured 31 surrender and 19 pursuit events in 20 games,
about 460 prisoners a game; integrated accounting before this fix was 28 and
11, 484 a game, most of the weight deterministic cut-off. Instrumenting those
games showed why: at two-road nodes any enemy on a neighbouring node or the
nearer half of a road counted, of any size. A brigade beaten by a corps, with
a 280-man detachment a day down one road and a garrison four days away at the
other end, surrendered whole; a vanguard beaten by a headquarters did the
same because brigades stood one and a half and three days away. Now a road is
sealed, for deterministic surrender, only by an enemy within a day of the
beaten column and at least half its men (`captureCutoffDays`,
`captureCutoffShare`); a column with every road occupied somewhere but none
sealed breaks out down the weakest road and fights the blocker when met,
instead of dispersing. The isolated-surrender roll also counted distant
roads as closed and ran at up to 12% every battle half-day — nearly 9% on
average over 259 eligible checks in 20 games, contact repeating — so closed
roads there are close ones and the roll is halved, capped at 6%. Kuopio was
not chased through commoner capture, and it shows below.

After: seeds 1–20, 10 cut-off events (2,082 men), 12 beaten and isolated
(2,530), 19 pursuit (1,056), **283 prisoners a game**; held out 101–140, 18
(4,261), 24 (5,136), 25 (1,066), **262 a game**. Cut-off events are not fewer
than the 9 before the fix in the tuning set, but they are small and close at
hand — 2,082 men against 5,911, no brigade given up to a detachment and a
distant garrison. About one surrender a game, mostly detachments and posts,
is still a judgement for Simon, not a finding.

### Integrated measurements

`./run.sh measure` sections e and f, accounting, forecast AI and capture
together. Constants were tuned only on seeds 1–20; 101–140 were not tuned on.
SelfTest 113 checks, AiSelfTest 36, UI smoke 30, all passing.

| Sketch threshold | Seeds 1–20 | Held out 101–140 | Verdict |
|---|---|---|---|
| 1. Detachment fights at Kuopio first ≥12/20; taken by detachment 4–12/20 in 12–16 May | 3/20; 0 at all | 10/40; 3 at all (all late June), 0 in window | **Missed, worse than the detachments slice** (8/20, 2 in window) |
| 2. Brigade about when it did, median 19–21 May | first main-body Kuopio battle 20 May; Idensalmi 14 May | 21 May; 14 May | Passed |
| 3. Kuopio Swedish by 23 May ≥14/20 | 5/20 | 14/40 | **Missed clearly** |
| 4. Obuhov captured/absent ≥10/20 | 2/20; captured 1/20 | 5/40; captured 2/40 | **Missed** |
| 5. Complete surprise ≤ about 25% | 34/576 (6%), 16 with a detachment; partial 12 | 62/1038 (6%), 38 with a detachment; partial 22 | Passed on rarity |
| 6. Baselines | Kalajoki 20/20 median 8 May; Vasa −1,565 men, 63% unmet, brigade unharmed there and at Lappfjärd; coast pause 17/20 mean 3.0 days; men 10,093 / 13,948 | 40/40, 8 May; pause 33/40, 3.4 days; men 9,979 / 13,962 | Kalajoki/Vasa passed; **pause count missed by one** (want 18/20), men inside about ±700 |
| 7. Legality/determinism/caps | 20/20, 0 rejected, caps 20/20, fingerprints identical | 40/40, 0 rejected, caps 40/40 | Passed |
| 8. Both sides detach; prisoners both sides | 20/20 and 20/20; 2,097 Swedish-taken, 3,571 Russian-taken | 40/40 and 40/40; 4,840 / 5,623 | Passed |
| 9. No scenario name/date/node in core | SelfTest greps core | same | Passed |

The coup regressed and no constant was bent to hide it. Two measured reasons
at least: Sandels' main body now fights at Kuopio on 20–21 May rather than
22, so a detachment has less room to be first, and Obuhov, captured in 4/20
before, is captured in 1/20 now that capture is uncommon, so he is usually
there. Preparation and combat-loss scaling still dominate: battles are 28.8
a game in the tuning set and 26.0 held out, Swedish battle losses 2,100 /
2,012, and volunteers raised are still large in aggregate (11,396 in 20
games, 22,864 in 40).

The coast in AI against AI, first coast brigade, is not the human-proxy
result and should not be read as it. Seeds 1–20: Kalajoki 20/20 median 8 May
(0.00 food days, fatigue 85), Gamla Karleby 20/20 21 May (0.27, 89),
Jakobstad 20/20 30 May (0.37, 82), **Nykarleby 20/20 median 5 June (0.99 food
days, fatigue 57)**, Lappo 16/20 17 June; Nykarleby Swedish-held 16/20 at the
end of 24 June and 18/20 at the end, 4 battles there in 20 games, max Russian
men there mean 4,373. Hunger losses 1,530 Swedish against 316 Russian.
Held out: Nykarleby 40/40 median 4 June but only 0.15 food days at fatigue
81, held 32/40 and 34/40, **no battles there in 40 games**, hunger 1,781
against 387. So accounting made the district arithmetic honest and the
human-proxy advance playable, and Russian hunger is now visible where it was
48 a game, but the AI still advances too fast and too hungry by accepting an
empty train and triggering retreats. That, Russian dispersion, preparation,
forward magazines or player-directed shipping, a march forecast with an
arrival date, and last-observed districts are the open work; none was
smuggled into this integration.
