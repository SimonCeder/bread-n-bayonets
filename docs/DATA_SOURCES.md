# Data sources and provisional values

Where `data/network.txt` and `data/scenario.txt` come from, what was averaged,
what was invented as a model value, and what is still not known. The rule
throughout: intervals are entered at their midpoint and said so in the note
field; anything the sources do not quantify is marked `provisional` in the
data and listed here. Nothing is invented silently.

## Sources used

1. **Road-network research** (Ostrobothnia 1808, 2026-12-15): report plus the
   extended 31-node version embedded in its interactive space. The original
   report has 24 nodes; Kuopio/Toivala, Saarijärvi, Keuru, Ruovesi,
   Tammerfors, Tavastkyro and Björneborg were added afterwards, with Kuopio
   and Tammerfors as Russian base nodes. The space data is the primary source
   for nodes, edges, km, model days and layout; the report supplies context,
   bridges and uncertainties. Its own main sources are the General Staff
   history *Sveriges krig åren 1808 och 1809* (map portfolios digitised at
   Umeå UB in 2025, above all plate II e, the 1808 operations map of northern
   Finland, and II d), Hermelin's county maps of 1798 as a check that a road
   existed in 1808, a contemporary road description from about 1795, and the
   campaign histories.
2. **Start-position research, evening of 28 April 1808** (2026-12-15), report
   plus key-source notes, and the structured setup in its space: 15 formations,
   strengths as intervals, magazines, all 31 nodes, reinforcements to October.
   Behind it: General-Staff-derived strength returns (Swedish 15 April,
   Russian 20 March, 12 April and 2 May), Mankell, Nordensvan, Holm, van
   Suchtelen, Michailovskij-Danilevskij, Jahnukainen on the magazine system.
   **The General Staff plates and appendices were not examined directly**
   (the Umeå facsimile was not reachable with the tools used); that caveat
   carries over to every strength below.
3. **Hårdstedt's 2002 dissertation** on military supply and civil society in
   the Finnish War, through a brief in our own words: magazine places,
   rations, five against ten days at the unit, artels and cash, baking,
   transport. Facts and figures only, no text reproduced.
4. **Logistics calibration note**: the wagon equation, column length in
   half-days, a 73-ton ship as about 215 wagon loads, stage falloff with a
   knee at 3 days and a practical stop at 6. All its numbers are model values
   for calibration, not historical claims.

## Network

**Nodes and edges** are taken over unchanged: 31 nodes, 36 edges, the same
ids, names, km and model days. `halfDays` is model days × 2; every model-day
value was a whole or half day, so there was no rounding at all. Model days
assume about 20–22 km/day on a highway and 15 km/day on a poor road, a normal
army with artillery and train in good weather. Distances are model values —
modern geography rounded and checked against contemporary Swedish-mile
figures, **not measured or georeferenced on the plates**. `quality` maps the
research classes onto the contract's two: highway, cross highway and the new
Vasa–Närpes post road are `main`; everything the research calls poor,
including poor highways, is `poor`. Two deliberate omissions stay omitted:
direct Ilmola–Lappo and Etseri–Karstula edges, which may be drawn thin on the
completed Axelson map but were not used by 1808 columns with a train.

**Coordinates** are the research layout, affinely normalised to x 60–940 and
y 40–960 (y down = south). The layout is topological, not to scale, and the
two axes were scaled independently to fit the contract's 0–1000 box, so the
map is wider relative to its height than the research drawing. No historical
map image is involved.

**Kind and port.** Kind follows the research roles, squeezed into
town/village/junction. Ports are the coastal towns plus Lappfjärd, which has
Kristinestad's harbour folded into it. Kalajoki and Närpes are coastal church
villages, not scheduled harbours, and Kuopio is a lake port with no sea
supply, so all three are `port 0`.

**Bridges** (`bridge 1`) are the research's list of crossings that should be
game objects — the Uleå ferry and Hara, Siikajoki, Pyhäjoki, Lochteå, Kauko,
Esse and Nykarleby, Toby, Aro, Ruona, Alavo church, the Alavo–Virdois
bridges, Dunkars, Virta, the Ruovesi bridges, and the bridgeless Kumo river
at Björneborg — assigned to the edge that contains them. Three flags are
marked provisional where the crossing is certain geography but not named in
the research: Ilmola–Lillkyro, Lillkyro–Lappo and Siikajoki–Pulkkila.
Bridge condition date by date is not known; burnings later in the summer
(Nykarleby 24 June, Ruovesi/Visuvesi 19–20 July) are events for the engine or
the player, not start data.

### Local capacity, will, baking — the provisional method

No source gives parish populations or a rule for how long a district could
feed X men; the dissertation explicitly has no such thumb rule, and no
population densities. What exists: Vasa county about 123,000 people and
Uleåborg county about 66,000 in 1805, 5–6 % of them in towns; the Kyro valley
and southern Ostrobothnia comparatively prosperous, with better grain yields
in the south than the north; hardly any large surplus anywhere; a large
parish (Pyhäjoki) baking more than 120,000 rations in a month, about
4,000/day; a northern parish delivering almost 50,000 rations against a
larger demand; Gamla Karleby demanded 8,500 kg of bread, as much flour and
100 barrels of grain in late May and finally delivering 72 barrels.

So districts were put in classes, not computed per capita:

| Class | bakePerDay | localCapacity | Nodes |
|---|---:|---:|---|
| Rich town district | 3,500–4,000 | 50,000–60,000 | Uleåborg, Vasa, Gamla Karleby, Björneborg, Kalajoki, Lillkyro |
| Coastal town / large river parish | 2,500–3,200 | 35,000–50,000 | Brahestad, Jakobstad, Nykarleby, Närpes, Lappfjärd, Ilmola, Lappo, Siikajoki, Kuopio, Tammerfors |
| Inland church village | 1,400–2,000 | 20,000–30,000 | Oravais, Kauhajoki, Kuortane, Alavo, Pulkkila, Idensalmi, Ruovesi, Tavastkyro |
| Poor inland | 1,000–1,200 | 15,000–18,000 | Etseri, Virdois, Karstula, Perho, Saarijärvi, Keuru |
| Sparse inn/junction | 700 | 10,000 | Lintulaks |

`localCapacity` is set at roughly 12–16 days of the district's own baking
rate: it is April, before any harvest, the districts on the coast road have
already been marched through twice, and there was no large surplus to count
on. In practice a rich district can carry a brigade for about three weeks if
nothing else eats there, a poor inland one for about a week, and the main
body of 9,000 exhausts even Vasa in under a week of purely local supply —
which is the intended arithmetic, not a scripted stop. Kuopio and Tammerfors
sit a class below their size because Savolax and the inland were poor and
cash there often found nothing to buy.

`will` is initial cooperativeness with requisition in general, 50–75, not
loyalty to a side: highest around Uleåborg and the Swedish-held north,
lowest on the southern coast and in the poor inland, where transport duty
was already being neglected in Nykarleby on 29 April and the rising later
spread. If the engine wants side-dependent willingness, that modifier
belongs in the engine; the data only says where the district starts.

These three columns are the softest numbers in the game and the first thing
to tune against the success criteria. Parish-level population from the 1805
tables would replace the classes with something defensible.

## Parameters and doctrine

Source-based: Swedish ration about 1.45 kg/day; wagon load 340 kg; a 73-ton
ship about 215 wagon loads, hence `shipRations 50000` full rations (the same
ship is almost 13 days of dry bread alone for 10,000 men); field-bakery paper
capacity 14,340 rations/day, of which about a tenth was real; supply knee
3 days, stop 6, from the wagon equation; `brigadeMen 2500`, since column
length only bites above brigade size. Provisional: `iceOutDate 1808-06-01`
(Botnian ice often not gone until the turn of May–June; exact 1808 dates for
Uleåborg and Vasa unverified), `landingFromDate 1808-06-15`,
`mudUntil 1808-05-31` and `mudFactor 1.5`. The mud season is well attested —
thaw, floods, bridges torn away, summer vehicles only just being procured,
crisis in early May — but neither its end date nor a factor is in any source.
Note the tension: Sandels marched Pulkkila–Kuopio in seven days in the worst
mud, light and without a train, so the factor should punish trains and
artillery more than light columns, or he will not make it.

Doctrine, same engine with different values:

| Key | Swedish | Russian | Basis |
|---|---:|---:|---|
| carryDays | 5 | 10 | about five days at the Swedish unit, two on the soldier; ten days at Russian units as a rule |
| transportedShare | 1.0 | 0.6 | Russian official ration barely 700 g against 1.45 kg, about 50–65 % |
| cashShare | 0.10 | 0.5 | about a tenth of the Swedish 1808 allocation in cash; Russian cash high, at times nearly everything — 0.5 is a provisional middle |
| selfSupply | 0.0 | 0.4 | artels, purchase, trade and theft; the complement of transportedShare. Extra key, not read by core |
| coercion | 0.4 | 0.8 | provisional 0–1; the occupier's threats were more credible, Swedish receipts were paid years later or never |
| pacificationCap | 0.7 | 0.85 | provisional 0–1 ceiling on forced extraction; Russian pacification capped plunder because the long lines needed the population and its horses |
| scoutFactor | 1.2 | 0.9 | provisional; peasants informed Cronstedt and guided Fieandt, Russian couriers could not get through and strengths were grossly misjudged |

One integration warning: `transportedShare 0.6` and `cashShare 0.5` are
historical shares of different things (the ration that had to be moved, and
procurement paid in cash). If the engine adds them as shares of the same
ration, the Russians get 1.1 rations and one of the two must be rescaled.

## Magazines

Places are source-based; stocks are provisional model values, shaped by one
fact: grain was rarely the bottleneck, milling, baking and transport were.
Local milling supplied about two thirds of the flour, local private baking
52 % of the bread, field bakeries about 10 %, and in April–September the
whole Swedish magazine system held barely one day of bread in surplus, with
bread shortage in the south while stores sat in the north. Hence large
`grain`, low `bread`, and `throughputPerDay` near the district's baking rate
plus a field bakery at Uleåborg.

- **Uleåborg** (Swedish): planned for 10,000 men for three months, but stocks
  dwindling, new stores to be collected after Siikajoki/Revolax, crisis in
  early May. 600,000 grain, 25,000 bread — about two days for the army —
  throughput 7,000/day.
- **Pulkkila**: a large magazine; Sandels took supplies equal to 500
  cartloads. At 340 kg and 1.45 kg per ration that would be about 117,000
  rations if it were all food, so 70,000 in total is entered, fodder and
  stores making up the rest. This is what lets a light brigade live on
  captured magazines, as Sandels did.
- **Kuopio** and **Tammerfors**: Russian bases; Rajevskij was to base himself
  on Tammerfors. Low confidence for April stocks.
- **Perho**: depot attested 8 June, low confidence for 28 April.
- **Gamla Karleby**: magazine unverified in the research, entered small and
  marked low confidence.

Deliberately absent in April, and said so in the data: Lappo, Virdois and
Saarijärvi (built up during the summer; Saarijärvi becomes a depot with
Vlastov), Vasa, Björneborg (Swedish stores evacuated in March), and the
Swedish March orders for magazines at Ruovesi, Alavo and Lappo, which must
not be counted as stocked Russian magazines. Magazine size and duration are
on the research's own unverified list. Ammo points are provisional throughout
(100 = a column's full basic load); no verified ammunition or horse figures
exist for 28 April.

## Columns, 28 April evening

**Swedish, 7 columns, 12,320 men, 40 guns.** Named battalions, squadrons and
artillery come from the 15 April return, scaled proportionally within each
brigade to the research's field interval midpoint, officers included:
HQ about 370; 1st Palmfelt 2,200–2,500 → 2,350, 8–10 guns → 9; 2nd Döbeln
2,000–2,300 → 2,150, 8 guns; 3rd Gripenberg 1,900–2,100 → 2,000, 8–10 → 9;
4th Cronstedt 2,400–2,700 → 2,550, probably 8–12 pieces → 10; 5th Sandels
mobile 1,400–1,700 → 1,550, 4 guns; Uleåborg garrison 1,200–1,500 → 1,350.
Where the research gives only a regimental total, the unit row is aggregated
and says so — above all the 4th Brigade's 2-company half-battalions of about
200–300 men, which are not full battalions and have no individual strengths.
Positions follow the research, including its compressions: Limingo, Lumijoki,
Revolax and Temmes all fold into Siikajoki; Palmfelt is on the Uleåborg–
Siikajoki edge 4 of 6 half-days along and Sandels on Siikajoki–Pulkkila 3 of
9, both positions provisional (Sandels's exact place on 28 April is
unverified; 3 half-days leaves him three days from Pulkkila, which he fought
for on 2 May). Ehrenroth's battalion towards Olkijoki is not a separate
column. Sandels's 2 food days and low ammo are the one documented
calibration: 36 rounds per man and two days of provisions before Pulkkila.

A tension to know about: the midpoints sum to 12,320, close to the paper
totals (12,922 including Sandels in one account, 12,793 on 30 April in the
dissertation's appendix) although the research also suggests modelling
10–20 % sick in the main army. The field intervals already sit below the
return, but not by that much. Either the intervals are generous or the sick
are partly inside them; the data follows the intervals and does not deduct
sick twice. Depot guns at Uleåborg are unquantified and entered as 0.

**Russian, 13 columns, 7,792 men, 24 guns.** The northern corps total is the
firmest Russian number there is: 4,760 foot, 587 horse, 19 guns after
gathering Bulatov's remnants. The research recommends splitting it for play
into Kulnev's vanguard, Tuchkov's main body and Rajevskij as a subordinate
column in the same node, so the split here is provisional but reconciles
exactly: Kulnev 750 (600–900 midpoint, 2–4 guns → 3, one half-day out of
Siikajoki towards Brahestad, which he evacuated that day), Rajevskij 1,400
from his attested 12 companies, 1 hussar squadron, 40 cossacks and 5 guns,
and Tuchkov's main body the remaining 3,197 with 11 guns, its regiments
(Sevsk, Kaluga, 23rd and 24th jaegers, Perm/Mogilev remnants) aggregated
below their 20 March returns. Exact mutual positions of Kulnev, Rajevskij
and Turchaninov on 28 April are unverified.

The rest is a nearly empty inland, as it was: Obuhov at Pulkkila about 400
(sources 320–500) with 1 gun; Kuopio about 300, roughly half sick or wounded,
hence quality 2 and no guns entered; Perho about 100 of Perm, attested in
June, low confidence for April; Orlov-Denisov at Lappfjärd 350–450 → 400,
0–2 guns → 1, his 2 life-cossack squadrons, dragoon squadron and jaeger
company attested; Björneborg 600–900 → 750 and Tammerfors 200–300 → 250, both
low confidence with unidentified units, Bagration's main body off map towards
Åbo, Nystad and Raumo. The Nykarleby picket is exact — 25 hussars and 20
cossacks — but dated 29 April and entered at start. Three posts the research
recommends or lists without numbers are entered small and marked low
confidence: Gamla Karleby guard 60 (townspeople took 53 muskets from it),
Vasa 100, Närpes 40 cossacks. Demidov's 1,488 infantry at Vasa in June were
reinforced from the main army and are not moved back to April. Idensalmi's
transports and small posts are omitted as transports, not troops. Every
other node starts empty, which is the historical point.

`quality` is a provisional convention, the same for both sides: 4 jaeger and
guard, 3 regular line, cavalry, cossacks and artillery, 2 raw, remnants and
garrisons of sick, 1 armed peasants. No national quality bonus is hidden in
the data. `foodDays`, `ammo` and `fatigue` are provisional readings of the
research's state column (battle-worn, sick, retreat orders, isolated);
Russian columns start nearer their ten days than Swedish ones to their five,
but Tuchkov's drivers mutinied and abandoned wagons on the retreat, so the
northern corps starts at 5–6, not 10.

## Reinforcements, May–June

11,000 Russian reinforcements reached Finland in May; on this map that is
Barclay's corps and two 14th Division regiments, the rest staying in the
south. Sveaborg fell on 3 May, but troops intended for Barclay were used
elsewhere, so the siege corps is a delayed pipeline, not a column.

- **Fieandt, 1 June, Kalajoki, 200.** Formed at Himango (folded into
  Kalajoki) with 200 Tavastehus men, 654 with 2 guns by 27 June, 120–130
  peasants recruited at Kivijärvi/Perho. Only the attested 200 are entered;
  the growth is not modelled, and the 200 are a detachment from the main army
  that is not deducted from Gripenberg — a known small double count, kept
  because without the column the Perho/Lintulaks axis has no Swedish actor.
- **Petrovsk, 1 June, and Pernau, 20 June, Tammerfors, 1,100 each** (about
  1,000–1,200 per regiment). May–June in the research, Petrovsk with
  Rajevskij at Lappo on 14 July; both dates and the 4 attached guns each are
  provisional.
- **Barclay, 15 June, Kuopio, 4,300.** S:t Michel 26 May, Kuopio taken about
  20 June; entered on the map at Kuopio on 15 June as the approaching corps,
  since S:t Michel is off map and there is no entry edge. 6,000 rank and file
  of an intended 7,500, from a secondary order of battle: 6th Division,
  guard, garrison battalions, guard uhlans, cossacks, guard artillery.
- **Vlastov, 28 June, Saarijärvi, 1,700** (1,400–2,000), 3 regiments
  including Azov, later about 3,100 by 11 July. He was detached from Barclay,
  so Barclay's 6,000 are partitioned 4,300 + 1,700 here rather than counted
  twice; the cost is that Barclay at Kuopio is weaker than he was for the
  week before the detachment. Historically a Russian player choice within a
  historical frame, fixed in v1.
- **Bergenstråhle, 24 June, Vasa, 1,100 + 250 peasants, 4 guns.** Nearer
  1,100 men in the Swedish account, Russian figures higher; 200–300 armed
  peasants at the midpoint. Shipped from Umeå 14 June, held a week by
  headwind, landed north of Vasa 24/25 June. Fixed arrival in v1; the landing
  place within a window should become a player choice.

Not reinforcements: the Vasa regiment and a 6-pounder battery joining Sandels
in June (already in the Uleåborg garrison, and the battery is inside the
unquantified depot guns), Vegesack's failed Lemo landing 19–20 June (an
off-map diversion that bound Bagration), Jankovitsch and Demidov (internal
Russian regroupings), and Tuchkov's recall and Rajevskij taking the western
corps in May (a command change, exact date unverified).

Later arrivals, for the record and not in the data: Roth's partisans 15 July;
Kamenskij replaces Rajevskij 24/25 July; Gyllenbögel at Kaskö 30 July, about
900–1,000 landed and 1,587 assembled; Russian autumn reinforcements in waves
in early to mid-August (1st, 2nd and 4th Division regiments and more;
Kamenskij's corps about 10,500–11,000, the popular 16,000 being all Finland),
exact arrival dates unverified; Vegesack at Kristinestad 27/28 August, about
2,500–3,000; Dolgorukov about 1,300+ in September; the Lochteå armistice
29 September and Virta bridge 27 October as conditional events, never forced.

## Sea supply

One scheduled line: Swedish, Uleåborg, from 1 June, 50,000 rations a week —
about one 73-ton ship a week, provisional. Imports from southern Sweden were
too small and too late, for reasons in Stockholm rather than at the army, and
regular Swedish sea supply to the Ostrobothnian harbours began on 5 July,
outside this slice. Brahestad, Gamla Karleby, Jakobstad, Nykarleby, Vasa and
Lappfjärd are ports in the network but have no scheduled line, because in
May–June their use depends on who holds them; if the engine can make sea
supply control-dependent and player-directed, that is the historically honest
Swedish alternative — one ship a week to Vasa replaces the whole land
pipeline, and the choice sat in Stockholm, not in Klingspor's character.
Russian sea transport ran along the south coast to Helsingfors, off map.

## Known gaps, in the order they will hurt

1. **The General Staff plates, appendices and strength returns are not
   examined in the original.** Position maps for 18 and 27–28 April and early
   May, sick and detached categories, and the plate lists of parts 3:2 and
   4:2 must be checked before production. The derived transcriptions contain
   OCR and typographical errors.
2. **No parish populations, no district yields.** Local capacity, will and
   baking are classes, and they decide whether Himango happens.
3. **Magazine stocks and throughput are model values.** Places are attested,
   fill levels are not, inland least of all.
4. **Distances are not measured on the plates.** Exact courses of
   Salmi–Lintulaks, Perho–Gamla Karleby, Pulkkila–Idensalmi and
   Närpes–Kauhajoki, the Lintulaks–Perho distance, and the compressed
   Saarijärvi–Kuopio and Kauhajoki–Tavastkyro edges are the weak ones.
   Georeferencing plates II d/e against Hermelin 1798 is the next step.
5. **Unverified garrisons and posts**: Vasa, Björneborg, Tammerfors, Gamla
   Karleby, Närpes, Perho in April; Kulnev's, Rajevskij's and Turchaninov's
   mutual positions; Sandels's exact place and the 1st and 3rd Brigades'
   villages on 28 April.
6. **Guns, ammunition, horses, sick.** Brigade gun counts differ between
   return and organisation; ammunition and horses have no verified 28 April
   figures at all; hay, the real limit on horses and train, is not a separate
   resource in v1 data, although all hay was local and it could not be
   transported far.
7. **Dates.** Ice-out, the end of the mud season, Petrovsk/Pernau arrivals,
   Barclay's entry, Vlastov's detachment and the autumn regiments are
   provisional or windows. Russian dates in the sources may be Julian, twelve
   days behind; everything here is Gregorian.
8. **Peasants are not units in the data**, except Bergenstråhle's. The
   research's model — Swedish intelligence advantage and Russian transport
   insecurity from the start, armed rising triggered by Swedish successes and
   landings, strongest on the southern coast, at Perho/Lintulaks and
   Idensalmi/Kuopio — needs engine state on edges and nodes. Only
   `scoutFactor` and `will` hint at it here.
9. **Russian material is much weaker than Swedish**: no Russian war accounts,
   local against imported shares cannot be fixed quantitatively, artel trade
   left no accounts. Doctrine values for Russia are therefore reasoned, not
   measured.

## Validation

`data/validate_data.py` checks the contract: field counts, id syntax, 31
nodes, edges referencing real nodes with no duplicates, a connected graph,
columns, units, reinforcements, runits, magazines and sea lines all
referencing real nodes and columns, edge positions inside their edge, no
duplicate ids, sides, unit types, dates, scales and the doctrine keys core
reads. It also prints the order of battle totals, so a data edit that quietly
changes an army shows up in the output.

## Addendum, 2026-12-15: calibration from measurement

Two provisional model values were changed after the AI and the measurement
harness were built; full numbers and reasoning in `docs/MEASUREMENTS.md`. No
historical figure was invented, and no attested value was touched.

- **District `bakePerDay` raised 30% at every node, `localCapacity` set to
  about 28 days of the new baking rate** (rounded). The classes above anchored
  a node on a large *parish* — Pyhäjoki baking more than 120,000 rations in a
  month, about 4,000/day — and gave it 12–16 days of capacity, but a node is a
  multi-parish district (Kalajoki folds in Himango and Lochteå, Brahestad the
  Pyhäjoki stage). A district should not bake less than one of its parishes,
  nor hold a fortnight of what that parish is attested to have baked in a
  month. Relative classes are unchanged; willingness still scales the
  effective budget down and falls under extraction. Parish-level population
  from the 1805 tables remains the defensible replacement.
- **`mudFactor` 1.5 → 1.35**, `mudUntil` unchanged. Neither is in any source.
  Sandels' attested seven days Pulkkila–Kuopio, light and without a train in
  the worst mud, is not reproducible at either factor (the model distance is
  10 nominal days and LIGHT is only ×1.25); 1.35 is the compromise until mud
  can punish trains and artillery more than light columns in the engine.

Magazine throughput, supply falloff, starvation losses and doctrine were left
alone. The integration warning above was checked: Russian
`transportedShare 0.6` and `cashShare 0.5` are not added as shares of one
ration in the engine — the self-supplied 40% comes straight from district
capacity, the official 60% from the train, and cash only reduces the
willingness lost to extraction.
