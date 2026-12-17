# Bread and Bayonets: Ostrobothnia 1808

Operational prototype of a digital game about the Ostrobothnia campaign of the
Finnish War. Point-to-point road network (31 nodes), columns of battalions,
squadrons and guns under named commanders, 2-day order turns executed in four
half-day steps, hidden enemy with scouting reports, and logistics as the real
constraint: magazines with stock and milling/baking throughput, stage falloff
(knee at 3 days, stop at 6), district capacity and willingness, doctrine
parameters (Swedish magazine system vs Russian artels, cash and ten days at
the unit), sea supply after the ice goes out. Same engine both sides;
Russians playable. First slice: evening 28 April through June 1808.

Combat is a replaceable resolver (modifiers + random in v1), intended to be
swapped for a tactical battle game later, and to resolve battles the player
is not present at. Columns can shed detachments (vanguard, raid, screen or
garrison, no guns, automatic composition); small parties are hard to report,
eat on the road, may be joined by local volunteers and may surprise an
unwarned garrison, and a beaten isolated column can occasionally be captured.
Both AIs use detachments from their own reports only. The selection panel
shows the real bread arithmetic — effective baking, who shares a district,
halted and marching balance, magazine delivery and the limiting factor — from
the same view-only forecast the AI reasons with, never paper capacity alone.

## Run

Java 21, no external dependencies.

```bash
./run.sh play                 # Swing UI, Swedish vs AI, seed 1808
./run.sh play --seed 42 --side russian   # or --omniscient
./run.sh selftest             # core checks
./run.sh aitest               # AI/simulation checks
./run.sh uismoke              # headless UI smoke test
./run.sh sim --seeds 20       # headless AI vs AI
./run.sh measure              # measurements behind docs/MEASUREMENTS.md
./run.sh preview              # writes preview.png of the start position
python3 data/validate_data.py # data format/reference validation
```

## Architecture

Headless `core`, separate `ai`, Swing `ui` now — with the graphics/UI part
planned for replacement. Core and AI have no AWT/Swing dependencies; the UI
talks only through commands (orders), information views and events; map
coordinates are data. The AI receives only its own side's information view.
See `docs/ARCHITECTURE.md`.

## Docs

- `docs/CONTRACT.md` — build contract, data formats, decisions
- `docs/ARCHITECTURE.md` — engine interface for another shell, parameters
- `docs/DATA_SOURCES.md` — sources, midpoints, provisional values, gaps
- `docs/MEASUREMENTS.md` — measured success criteria, calibrations, honest gaps

Historical facts and figures are stated in our own words; provisional model
values are marked in the data. No scripted stops: if an army halts, the
arithmetic halted it.
