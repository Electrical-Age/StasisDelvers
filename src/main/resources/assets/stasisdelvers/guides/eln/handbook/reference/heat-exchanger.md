---
navigation:
  title: The Counterflow Heat Exchanger
  parent: reference.md
  position: 10
  icon: eln:counterflow_heat_exchanger
item_ids:
  - eln:counterflow_heat_exchanger
---

# The Counterflow Heat Exchanger

*Reference notes for moving heat from one pipe stream to another without mixing them: feed-water heaters, coolers,
economizers, reheaters.*

## What it does

The exchanger has two sides, **A** and **B**. Each side is its own pipe path through the block. The fluids never mix:
only heat crosses, from the hotter side to the colder. Either side may hold water, steam, air or exhaust gas, and steam
may condense or water boil inside it.

* **Small inside.** Each side holds **1 B per block**. Water passes through it; it is not a tank and not a boiler drum.
* **Heat moves by area, not volume.** One block passes **12.5 W per kelvin** of difference between the sides. Four
  blocks in a **2 × 2 slice** pass **50 W/K**.
* **Stacking.** Blocks stacked 2 × 2 across and **up to 8 long**, all facing the same way, work as one exchanger: 2 × 2 × 2
  is 100 W/K, 2 × 2 × 4 is 200 W/K, 2 × 2 × 8 is 400 W/K. Any other shape (a lone block, a 1 × 2, a 3 × 3) works as
  separate blocks of 12.5 W/K each. Jade shows which one you have.

## Ports and flow directions

Both sides have a port on **each end face** (the faces along the way it was placed):

* **A** at the **centre** of the end face.
* **B** **up high** on the end face (in a stack, on the top row too; take steam off a stack's top row).

**Counterflow** is the point of the device: the two streams run in opposite directions.

* **A** goes in at the **back** end and out at the **front**.
* **B** goes in at the **front** end and out at the **back**.

The ports at the two ends look the same, so nothing stops you piping it the wrong way round. Walk along it before you
open the valves: the hot stream's inlet and the cold stream's outlet should be at the **same end**.

Block layout, seen from above (front to the east):

```
        back (west)                                  front (east)
 A in  ---->  [ HX ][ HX ][ HX ][ HX ]  ---->  A out   (hot stream)
 B out <----  [ HX ][ HX ][ HX ][ HX ]  <----  B in    (cold stream)
              (2 x 2 x 4: two more rows on top)
```

**Both streams must flow.** A side with no way out fills, warms up to the other side's temperature, and then takes almost
nothing.

## What to expect

From GameTests (EA 26.x, 1 B a side):

| Build | Hot side | Cold side | Duty | Notes |
|---|---|---|---|---|
| Feed heater, **one block** (12.5 W/K) | bleed steam, 2.4 bar (126 °C), condensate out through a trap | feed water, 20 °C, ~5 g/s | **0.9 kW** | feed out ~64 °C |
| Feed heater, **2 × 2 × 2** (100 W/K) | the same steam | feed water, 20 °C, ~10 g/s | **3.7 kW** | feed out ~110 °C, 15 K under the steam |
| Cooler, **2 × 2 × 4** (200 W/K), counterflow | hot water 90 °C, 23 g/s | cooling water 20 °C, 23 g/s | **4.0 kW** | hot out ~49 °C, cooling out ~61 °C |
| The same, both streams in at one end | | | **3.2 kW** | 20 % less; hot out 57 °C, cooling out 53 °C |
| The same, cooling outlet left off | | | **0.5 kW**, falling | its standing water has warmed to ~84 °C |
| Steam raiser **2 × 2 × 2** on a 10 kW gas turbine's exhaust | exhaust 500 °C | water boiling at 14 bar | **10.5 kW** | 89 % of what the exhaust could give; it needs feed water |
| Reheater **2 × 2 × 4** | live steam 18 bar, condensing | crossover steam 2.4 bar, 44 g/s | **6.2 kW** | crossover 126 → 194 °C |

A good counterflow exchanger can send the cold stream out **hotter than the hot stream leaves**. In the cooler above the
cooling water leaves at 61 °C while the hot water leaves at 49 °C. If your cold outlet is colder than your hot outlet,
the streams are probably running the same way.

Rules of thumb:

* `W/K of the exchanger ÷ (flow in kg/s × 4186)` for water is the **NTU**. Under about 1, more exchanger pays
  well. Over about 3, more exchanger adds little.
* A **lone block** is for small streams (a few g/s of water). For gas, or anything over about 10 g/s of water, build a
  2 × 2 stack.
* It is narrow inside: a stream loses a little pressure crossing it, more through a lone block than a stack. A
  reheater's 44 g/s of crossover steam needs about 1.5 kPa across a 2 × 2 × 4; a pump or a boiler covers that easily.

## Builds

### Feed-water heater (preheater)

Warm the boiler's feed with steam you would otherwise throw away, so the boiler spends less fuel on heating water.

1. Take steam from the turbine side: an HP turbine's exhaust or the crossover to the LP turbine (2 to 3 bar, about
   120 to 130 °C).
2. Steam into **A at the back**. From **A at the front**, a drain line to the condenser's hotwell or a tank, with a
   throttled valve as a trap (it should pass the condensate, not blow steam through).
3. The feed pump's outlet into **B at the front**; **B at the back** to the boiler's feed.
4. Expect a little under **1 kW from one block** on 5 g/s of feed (20 to 64 °C). A 2 × 2 × 2 stack heats 10 g/s of
   feed by about 90 K, to within 15 K of the steam.

### Cooler

Cool a hot water loop (or oil, or a condenser's outlet) with a cold stream.

1. The hot loop into **A at the back**, out at the front, back to its pump.
2. Cold water (from a pump or a lake) into **B at the front**, out at the back to a drain or a cooling pond.
3. A 2 × 2 × 4 takes about **4 kW** with 23 g/s on each side and 70 K between the streams.

### Economizer and steam raiser

On a gas turbine's exhaust: exhaust through one stack (A) and the feed water the other way (B). For steam, a separate
2 × 2 × 2 raiser whose B side boils; take steam off its top row into a separator tank. Its water side holds only 8 B,
under a minute of steaming at 10 kW, so it needs a **level circuit on its feed valve**: open more when the level drops,
less when it rises. Separate jobs are separate exchangers piped in series.

## Common mistakes

* **Both streams in at the same end** (parallel flow). It still works, but takes about 20 % less, and the cold stream
  can never leave hotter than the hot one.
* **One side dead-ended.** No outlet, no flow: the trapped water warms to the other side's temperature and the duty
  falls towards zero. Jade's "Heat A to B" shows it falling.
* **Using it as a buffer.** At 1 B a side a block it stores almost nothing. If the boiler runs short of feed, look at
  the feed pump and valve, not the exchanger.
* **A lone block on a big stream.** 12.5 W/K hardly warms 30 g/s of water (a few K). Stack it.
* **Wrong shape.** Only exact 2 × 2 × 1 to 2 × 2 × 8 boxes, all facing the same way, join up. Jade says "one block, a
  quarter slice" when they haven't.
* **Exchangers built before the resize** held 8 L (113 B) a side. On loading they keep 1 B at the same pressure and
  temperature, and vent the rest. Jade says how much ("Resized").

[Back to the reference](../reference.md)
