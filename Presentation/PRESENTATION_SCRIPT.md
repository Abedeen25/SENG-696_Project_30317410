# Presentation script — Multi-Agent Snow Plowing Simulator for Calgary

SENG 696 · Iftekharul Abedeen (UCID 30317410) · 10 minutes including the live demo

Slides: the 13-slide deck “Multi-Agent Snow Plowing Simulator for Calgary — Presentation”
(the same words are in each slide's speaker notes). Backup screenshots: `Presentation/screenshots/`.

Every number in this script comes from a run of the current code (`codebase/`, 6 plows, Calgary
Beltline storm, seed 17) or from `scripts/experiments.sh` on the Beltline. Everything that differs
from Assignment 1 (A1) and Assignment 2 (A2) is listed in [What changed since the reports](#what-changed-since-the-reports).

---

## Timing at a glance

| # | Slide | Time | Duration | Purpose |
|---|---|---|---|---|
| 1 | Title | 0:00 | 0:30 | Who, what, and the plan for the talk |
| 2 | The problem | 0:30 | 0:40 | Why plowing plans break during a storm |
| 3 | What the software is | 1:10 | 0:50 | **It is a simulator**: inputs, outputs, purpose |
| 4 | Why it is agentic | 2:00 | 1:00 | Six agent types, each with its own decision |
| 5 | Ontology | 3:00 | 0:45 | SnowOntology-v1: concepts, actions, predicates |
| 6 | Message passing | 3:45 | 0:45 | Seven FIPA conversations |
| 7 | How a tick runs | 4:30 | 0:30 | Six phases, Contract Net, phase barrier |
| 8 | Fault handling | 5:00 | 0:50 | Detect → score → decide → repair → re-auction |
| 9 | **Live demo** | 5:50 | 2:50 | Ice, blocked street, breakdown, operator requests |
| 10 | What the demo showed | 8:40 | 0:15 | Recap with exact ticks (or the demo's fallback) |
| 11 | Results | 8:55 | 0:30 | Adaptive repair vs fixed-plan baseline |
| 12 | What changed since the reports | 9:25 | 0:25 | Coherence with A1 and A2 |
| 13 | Summary | 9:50 | 0:10 | Three takeaways, questions |

Spoken text is about 1,010 words outside the demo (about 140 words a minute), plus about 290 words of demo narration. If you run long,
shorten slide 7 (say only the last sentence) and slide 10 (skip it if the demo went well).

---

## Before the talk (15 minutes before)

1. On the presenting laptop, in `codebase/`: `scripts/doctor.sh` (all green), then one warm-up
   run, closed after the window appears: `scripts/run.sh --no-dialog --tick-ms 400`.
2. Set the screen to mirror; light theme (or press the theme button for **high contrast** on a
   weak projector).
3. Open the deck at slide 1. Keep a terminal ready in `codebase/` with the demo command typed:

   ```bash
   scripts/run.sh --no-dialog --tick-ms 400 --inspect plow-2
   ```

   At 400 ms a tick the 360-tick storm plays in about 2.5 minutes. Pausing (the Pause button) or
   moving the speed slider never changes what happens (A2 T11), so you can stop to explain.
4. Fallback, if the window cannot open: `scripts/run.sh --headless --tick-ms 0` (about 7 seconds),
   then show `output/<runId>/metrics.txt`, and present slide 10 and the screenshots instead.

---

## Script

### Slide 1 — Title (0:00–0:30)

> Good morning. I'm Iftekharul Abedeen. My project is a multi-agent snow plowing simulator for
> Calgary — the system I analysed with Gaia in Assignment 1 and designed in Assignment 2, now
> built in Java on JADE. I'll show what the simulator is for, why it is agentic, how its agents
> share an ontology and pass messages, and, live, how it repairs itself when plows or streets
> fail.

### Slide 2 — The problem (0:30–1:10)

> Calgary's priority snow plan clears Priority 1 routes within 18 hours and Priority 2 by hour
> 36. But a plan made before the storm rarely survives it: ice forms on a plowed road, a stalled
> bus blocks a lane, a truck breaks down mid-route. Today a dispatcher re-plans by hand, plows
> waste time driving without plowing, and nothing records whether the priority order was kept.
> My question: can cooperating software agents plan, allocate, execute and repair this work
> themselves — and explain every decision?

### Slide 3 — What the software is: a simulator (1:10–2:00)

> So what is this software? It is a **simulator**, not a city service. It reads three files: a
> street network — Calgary's Beltline, 288 directed streets in three priority classes; a fleet
> of three or six plows; and a scripted six-hour storm with its incidents and breakdowns. The
> agents plan and execute the plowing in simulated time, one tick per simulated minute, and
> produce a live monitor, an event log, a route-board history and a metrics file. Nothing drives
> a real truck. Because a run is deterministic for a given input and seed, I can compare
> adaptive repair with a fixed plan under exactly the same storm. That is its purpose.

### Slide 4 — Why it is agentic (2:00–3:00)

> Why is it agentic, and not just a program with threads? Each agent owns one decision and makes
> it itself. The **Orchestrator** plays two Gaia roles, coordinator and hazard reviewer: it
> opens the event, picks winning bids and decides whether a hazard is real, but never computes a
> route. The **Planner** decides how to group and order the work. Each **Plow** prices its own
> bid, refuses work when busy and never enters a blocked street. The **Hazard Monitor** scores
> evidence but may not verify it — that authority stays with the Orchestrator, as the Gaia rules
> require. **Weather** is reactive. The **Operator**, new since Assignment 2, represents the
> human. And no agent calls another's methods: they find each other in the Directory Facilitator
> and talk only in FIPA ACL, so a plow can join, leave or fail mid-run.

### Slide 5 — Ontology (3:00–3:45)

> To cooperate, agents need a shared vocabulary: SnowOntology-v1, a JADE bean ontology.
> **Concepts** are the things they talk about — a bid, a route package, an observation. **Agent
> actions** are requests — compute a plan, execute a package, publish a hazard assessment, and
> the new operator directive. **Predicates** are facts — the plan is ready, a bid is offered, a
> pass is done. On the right is a real message from the demo: at tick 100, plow-1 tells the
> Hazard Monitor it saw ice on 17th Avenue. It is FIPA-SL, encoded and checked by JADE, so a
> malformed message gets NOT-UNDERSTOOD and changes nothing.

### Slide 6 — Message passing (3:45–4:30)

> These terms travel in seven conversations, each a standard FIPA protocol. Weather publishes
> every tick by **Subscribe**. The Orchestrator gets plans from the Planner by **Request**.
> Packages are allocated by **Contract Net**: a call for proposals, bids or refusals, one
> accept. Progress and hazard reports are two streams with their own protocol names, so they
> never mix with the auction. Hazard review is a **Propose** that the Orchestrator accepts or
> rejects. And the new Directive is a Request from the Operator to whichever agent owns that
> decision. The demo run exchanged 4,550 messages, half of them auction traffic.

### Slide 7 — How a tick runs (4:30–5:00)

> All agents share one clock. Each simulated minute runs six ordered phases, plus a phase zero
> when an operator request is due. In allocation, each plow bids its deadhead distance, plus a
> penalty if it must refill; the cheapest wins, and class 2 waits until class 1 is awarded.
> After each phase the clock waits for every agent, so every run is repeatable at any speed.

### Slide 8 — Fault handling (5:00–5:50)

> Now the core: dynamic fault handling. **Detect**: a plow senses ice, the official feed reports
> a stalled vehicle, or a broken plow answers its Contract Net with FAILURE and its unfinished
> passes. **Score**: the Monitor groups reports by street, type and time and combines them with
> noisy-OR — one plow report gives 0.72. **Decide**: only the Orchestrator verifies, at 0.5 or
> critical severity; ice adds a class-1 pass, a stall or collision blocks the street.
> **Repair**: revoke only routes that need that street, keep completed passes, release
> unfinished ones. **Re-auction** the residual work. And plows re-check before every street, so
> none enters a blocked road. Let me show you.

### Slide 9 — Live demo (5:50–8:40)

Switch to the terminal and start the run. Narrate by the **simulated clock** (top-left tile,
hours:minutes; tick = minutes).

| Sim clock (tick) | Do | Say |
|---|---|---|
| start | Run the command. Splash screen, then the window. | “Six agents start and register with the Directory Facilitator. Left: every agent with its sent and received counters. Centre: the city map of the Beltline. Right: plow-2's property panel — what it currently believes about itself.” |
| 0:20 (20) | Watch the *Snow event* tile change; open **Live network**, then back to **City map**. | “The forecast reached 2 cm, so the Orchestrator opened the event, asked the Planner for a plan, and is auctioning six packages, class 1 first. Each label flying along a link is an ACL message: cfp ExecutePackage, propose BidOffered, refuse busy. On the map, blue lanes still need plowing, green lanes are done.” |
| 1:40 (100) | Point at 17 Ave SW near 8 St. | “plow-1 just sensed black ice on 17th Avenue and reported it. At the next review phase the Monitor proposes it at confidence 0.72 and the Orchestrator verifies it. The extra class-1 pass is awarded three ticks later, and the ice is resolved by tick 107.” |
| ≈1:50 (110–140) | Click **plow-1** in the agent list, press **Repair**. | “Now I'll act as the operator and ask plow-1 to repair itself. It hasn't failed, so it **refuses** — you can see the ✕ refused answer. The agent that owns the decision decides, not me.” |
| 2:30 (150) | Point at 8 St SW at 13 Ave. | “The official feed reports a stalled bus on 8th Street. Verified: the street turns red and dashed — blocked. No route had to enter it, so nothing was revoked; its pass simply waits.” |
| 3:20 (200) | Point at plow-2 (red ✕) and its panel. | “plow-2 broke down mid-route. It answered its Contract Net with FAILURE and its unfinished passes. The Orchestrator released only those three passes, and they were re-planned and re-awarded at tick 204.” |
| ≈3:30 (205–215) | plow-2's panel is open: press **Repair**. | “Now the same request to plow-2 is **applied**: it is towed to the depot, refilled, and bids again.” |
| 3:40 (220) | Point at 8 St SW. | “The bus is towed, the block is lifted, and the deferred pass is re-planned.” |
| 5:19 (319) | *Snow event* tile shows **Closed**. Open **Message log**, click one row. | “The event closed with every pass done. Here is one message's full envelope and FIPA-SL content — everything we saw is in the log.” |

If the run is ahead of you, press **Pause**; if behind, move the speed slider right. Neither
changes the outcome.

### Slide 10 — What the demo showed (8:40–8:55)

> To recap with the exact ticks from the log: the event opened at 20; ice at 100 was re-awarded
> at 104; the bus blocked a street at 150; plow-2's breakdown at 200 was re-awarded at 204; the
> bus was towed at 220; and the event closed at 319 with all 1,359 passes done.

(If the live demo failed, present this slide and the screenshots in its place.)

### Slide 11 — Results (8:55–9:25)

> Does adaptation pay off? These are Assignment 2's experiments on the Beltline storm. With six
> plows, adaptive repair closes the event with all 1,359 passes, recovering from the ice in 3
> ticks, the breakdown in 4 and the unblock in 3. The fixed baseline ends incomplete: the
> released work is never re-awarded. With three plows, adaptive still recovers every disruption
> but runs out of storm, and reports that honestly as incomplete. Runs are deterministic,
> replayed from the log, and covered by 114 tests.

### Slide 12 — What changed since the reports (9:25–9:50)

> For coherence with the reports: Assignment 1 assumed no human in the loop and a console only.
> I added the Operator agent with its Directive protocol, and a city-map monitor — but each
> request goes to the owning agent, which may refuse it. Local search and dynamic membership are
> done, and a failed plow can be repaired. Everything else follows Assignment 2.

### Slide 13 — Summary (9:50–10:00)

> To sum up: a simulator on real Calgary streets; agentic, with six autonomous agent types, one
> ontology and seven FIPA conversations; and self-repairing. Thank you — I'm happy to take
> questions.

---

## What changed since the reports

The presentation states these so that it matches the submitted reports. Section numbers refer to
A1 (proposal) and A2 (detailed design).

| Topic | A1 / A2 said | Implementation now | Where in the talk |
|---|---|---|---|
| Human in the loop | A1 assumption A10: no human in the loop; the Orchestrator replaces the dispatcher | Added an **Operator agent** (human-interface role, DF service `operator-console`). Each GUI action becomes a FIPA-REQUEST `OperatorDirective` to the agent that owns the decision, which answers INFORM `DirectiveResult` or REFUSE. Delivered in a new phase 0 at tick boundaries, saved to `operator-script.json`, replayable. Without directives the Orchestrator still decides everything, as designed. | Slides 4, 6, 7, 9, 12 |
| Agent and protocol count | Five agent types, six roles (A1 Table 8, A2 §3.1); six domain protocols (A2 §11.1) | Six agent types (five + Operator) for seven roles; seven conversations (+ Directive) | Slides 4, 6 |
| Interface | A1 Table 3: console, CSV and JADE Sniffer; no map dashboard | Swing monitor: KPI tiles, agent cards, live network, Calgary city map, message log, agent property panels, light/dark/high-contrast themes, splash screen and start dialog. The console, CSV and Sniffer (`--sniffer`) remain. | Slides 3, 9 |
| Local search | A2 §1.2: stretch goal | Implemented: 2-opt and relocate within packages and between packages of the same class; the independent validator still checks every plan (T4) | Slide 12 |
| Dynamic membership | FR14 is a Should (A2 §2.2, T10) | Implemented: scripted joins and leaves, plus operator Add plow and End shift | Slides 4, 12 |
| Failed plow | A2 §4.2: a failed plow remains unavailable; repair optional (§6.1.3) | `REPAIR` directive: the plow is towed to the depot, refilled, and bids again (the FSM's Failed state is no longer final) | Slides 9, 12 |
| Ontology encoding | A2 Listing 2: named slots directly on the predicate | Each predicate carries one concept whose slots are named, e.g. `(ProgressRecorded (ServiceProgress … :position (AtNode :nodeId 5)))`, because JADE's SL codec encodes predicate arguments by position | Slide 5 (speaker may mention) |
| Ontology terms | A2 §11.1 concepts, actions, predicates | Same terms, plus `OperatorDirective` (action) and `DirectiveResult` (predicate) | Slide 5 |
| Event closure | A2 Eq. 1: all demand done, no active packages, nothing pending | Same, and it also waits for 20 ticks without snowfall (`event.closeAfterQuietTicks`), so the event does not close between snow showers (snow generations, A2 §10.5) | — (Q&A) |
| District | About 300 directed edges (A1 assumption A1, A2 §12.2) | Calgary Beltline: 288 directed edges, all plowed, real street names and one-way pairs; plus a 5×5 test grid used by the tests | Slides 3, 12 |
| Storage | A1 Table 3: no database persistence | Runtime state stays in memory (A2 §10.1); SQLite is only an output index of runs and log records | Slide 12 |

Unchanged and shown as designed: the Gaia roles and organizational rules, the FIPA protocols of
A2 Table 8, noisy-OR scoring (A2 Eq. 5, weights 0.9 / 0.8, threshold 0.5 or CRITICAL), the repair
transaction (A2 §4.2), the award gate (FR6), the metrics (A2 Eq. 7–10) and acceptance checks T1–T12.

---

## Facts used in the talk (from the runs)

Demo run: `scripts/run.sh` defaults — Calgary Beltline, 6 plows, `data/calgary/storm-6h.json`, seed 17.

| Fact | Value | Source |
|---|---|---|
| Event opened / closed | tick 20 / tick 319, outcome CLOSED | `metrics.txt` |
| Passes | 1,359 of 1,359 (6 snow generations, 1 ice pass), coverage 1.000 | `metrics.txt` |
| Ice | sensed by plow-1 on edge 129 (17 Ave SW at 8 St) at tick 100; confidence 0.72; verified tick 101; extra pass awarded tick 104; resolved tick 107 | `events.csv` |
| Stalled bus | official feed, edge 197 (8 St SW at 13 Ave) at tick 150; verified, blocked; 0 passes released | `events.csv` |
| Breakdown | plow-2 at tick 200; 3 passes released; re-awarded tick 204 | `events.csv` |
| Tow / unblock | tick 220; deferred pass re-awarded tick 223 | `metrics.txt` |
| Messages | 4,550: 2,308 Contract Net, 1,359 progress, 724 subscribe, 150 request, 6 propose, 3 observations | `metrics.txt` |
| Award-order violations | 0 | `metrics.txt` |
| Live operator steps | Repair plow-1 at tick 120 → refused (“has not failed”); Repair plow-2 at tick 210 → applied; event still closes at tick 319 | rehearsal run with an operator script |
| Experiments (Beltline storm) | adaptive 6: CLOSED 1359/1359, R ice 3, breakdown 4, unblock 3 · fixed 6: INCOMPLETE 1330/1334 · adaptive 3: INCOMPLETE 913/945 (R 12/20/55) · fixed 3: INCOMPLETE 780/880 | `scripts/experiments.sh` |
| Tests | 114 automated tests (T1–T12, codec, operator, map, icons, start dialog) | `codebase/README.md` |

---

## Likely questions

- **Is it really autonomous if there is an Operator?** The Operator only sends requests. The agent
  that owns the decision applies or refuses it (the demo shows a refusal). Without any directive
  the run is fully automatic, as in A1.
- **Why does a plow bid deadhead distance?** It is the cost of reaching the package (A1 bidding
  rule); a refill penalty (2,000 m) makes a plow low on salt less attractive. Ties go to the
  lowest plow ID, so results are deterministic.
- **Why noisy-OR?** Independent sources each raise confidence: one plow report gives 0.72, an
  independent official report raises it to 0.9216 (A2 Eq. 5, tested in T7). Duplicate reports
  from the same reporter do not count twice.
- **Why did three plows end incomplete?** Capacity, not recovery: every disruption was recovered,
  but 32 passes were still in active packages at the six-hour horizon. Six plows close the event.
- **How do you know the results are right?** An independent validator checks every plan before it
  is auctioned, and an independent log replay reconstructs coverage and holder history (T9).
- **What would a real deployment need?** Live weather and 311 feeds instead of the Weather script,
  GPS-fed plow agents, and multi-host JADE containers — out of scope for this simulation (A1 Table 3).

---

## Rehearsal and backup files

- `Presentation/demo-rehearsal-operator.json`: the two operator steps of the live demo as a
  script. Rehearse the demo hands-free with
  `scripts/run.sh --no-dialog --tick-ms 400 --operator ../Presentation/demo-rehearsal-operator.json`
  (run from `codebase/`).
- `Presentation/screenshots/`: the monitor during the demo storm, for the fallback —
  city map, live network and message log at tick 205 (plow-2 failed, 8 St blocked, ice resolved),
  plow-2 repaired at tick 214, and the closed event.
