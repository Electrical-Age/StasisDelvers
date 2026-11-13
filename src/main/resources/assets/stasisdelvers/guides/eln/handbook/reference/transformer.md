---
navigation:
  title: The Transformer (DC-DC)
  parent: reference.md
  position: 2
  icon: eln:dc_dc_converter
item_ids:
  - eln:dc_dc_converter
  - eln:variable_dc_dc_converter
  - eln:winding
  - eln:cheap_ferromagnetic_core
  - eln:average_ferromagnetic_core
  - eln:optimal_ferromagnetic_core
  - eln:nanocrystalline_core_blank
  - eln:wire_drawing_machine_48v
  - eln:wire_drawing_machine_230v
---

# The Transformer (DC-DC)

*Reference notes for stepping voltage up and down: 48 V to 230 V, 230 V to 400 V, 400 V to the 11 kV grid.*

## What it does

A Transformer (DC-DC) has two **windings** round one **ferromagnetic core**. The voltage changes by the ratio of the
windings' turns:

* `U_out = U_in × (secondary turns ÷ primary turns)`
* Power goes through (less the windings' losses): the current changes the other way, `I_out ≈ I_in × (primary ÷ secondary)`.

Facing it as you placed it: the **primary** connects on your **left**, the **secondary** on your **right** (bottom
edge). In the screen the primary slot is green, the secondary yellow, and the core goes in between.

## The two limits

Every transformer has to pass two checks. Its screen and Jade show both.

* **Volts per turn:** `U_in ÷ primary turns` must stay at or under the core's rating. Over **1.1 ×** the rating the core
  **saturates**: it draws a heavy magnetising current, heats, and **burns in about 10 seconds**. More turns on both
  sides (same ratio) lowers the volts per turn.
* **The window:** the core only holds so much copper: `turns × mm²` of **both** windings together. A transformer whose
  windings overfill the window stays **disconnected** until you fix it. Jade says `FULL`.

| Core | Volts per turn (rating) | Saturates over | Window (turns × mm²) | How you get it |
|---|---|---|---|---|
| Cheap Ferromagnetic Core | 4 V | 4.4 V | 150 | crafted |
| Average Ferromagnetic Core | 8 V | 8.8 V | 300 | anneal cheap cores' laminations in an Electrical Furnace (the item's tooltip gives the temperatures) |
| Optimal Ferromagnetic Core | 16 V | 17.6 V | 800 | a long pass of a Nanocrystalline Core Blank through a Magnetizer |

Windings also heat with current: at **1.3 ×** their wire's rated current they reach their burning temperature (about
30 s to get there). Use wire rated for the current on that side.

## Windings

A winding slot takes a **Winding** item only (cable kits are refused; ones already in old transformers stay).

* **By hand:** Copper Cable + leather or rubber in a crafting grid, one for one: each pair makes **8 turns** of
  1.5 mm² wire insulated for 230 V.
* **Merging:** windings of the **same wire** merge in a crafting grid, up to **64 turns** (you can add Copper Cable
  and insulation in the same grid).
* **Wire Drawing Machine:** any cross-section and insulation, **1 to 1000 turns** in one Winding (the 48V machine up to
  6 mm² and 230 V insulation; the 230V machine everything). This is the only way to the turn counts the 11 kV grid
  needs.

The wire's **insulation** must suit the voltage on its side (a 230 V winding on the 400 V side is asking for trouble),
and its **cross-section** both sets its current rating and fills the window.

## Worked windings

Copper presets: 48 V cable 2.5 mm², 230 V and 400 V 1.5 mm², 11 kV 0.5 mm².

| Step | Core | Primary | Secondary | Out | Volts per turn | Window used |
|---|---|---|---|---|---|---|
| 48 V → 230 V | Cheap | 12 turns, 2.5 mm² (48 V) | 58 turns, 1.5 mm² (230 V) | 232 V | 4.0 | 117 of 150 |
| 48 V → 230 V | Average | 6 turns, 2.5 mm² | 29 turns, 1.5 mm² | 232 V | 8.0 | 59 of 300 |
| 48 V → 230 V | Optimal | 5 turns, 2.5 mm² | 24 turns, 1.5 mm² | 230.4 V | 9.6 | 49 of 800 |
| 230 V → 400 V | Average | 27 turns, 1.5 mm² (230 V) | 47 turns, 1.5 mm² (400 V) | 400.4 V | 8.5 | 111 of 300 |
| 230 V → 400 V | Optimal | 23 turns, 1.5 mm² | 40 turns, 1.5 mm² | 400 V | 10.0 | 95 of 800 |
| 400 V → 11 kV | Optimal | 24 turns, 1.5 mm² (400 V) | 660 turns, 0.5 mm² (11 kV) | 11 kV | 16.7 | 366 of 800 |

A cheap core can't do 230 V → 400 V: it needs 53 turns on each side for its volts per turn, and that overfills its
window. Stepping **down** is the same table read right to left (swap the windings).

## Guide: your first step-up (48 V → 230 V)

1. Make a **Cheap Ferromagnetic Core** and the windings: 12 turns of 2.5 mm² wire and 58 turns of 1.5 mm² 230 V wire.
   By hand you only get 1.5 mm² (rated 13 A): fine for the 230 V side, but on the 48 V side it carries only about
   **620 W** (13 A × 48 V) before it overheats. For a full 1 kW, draw the 12-turn primary in 2.5 mm² (21 A) on a
   **Wire Drawing Machine**.
2. Place the transformer. It starts **disconnected**.
3. Put the core in the middle, the 12-turn winding in the green (primary) slot, the 58-turn winding in the yellow
   (secondary) slot. The screen shows the ratio, the expected output, the volts per turn and the window.
4. Lay your 48 V supply to the **left** side and the 230 V load to the **right** side (bottom edge).
5. Check the screen: **expected output about 232 V, volts per turn 4.0 (under 4.4), window 117 of 150**. If both sides
   are already live, it also says how far the ratio is from what's there.
6. Press **Connect**. Changing a winding, or a burn and repair, disconnects it again.

## Variable Transformer (DC-DC)

Made from a Transformer (DC-DC), an **Advanced Chip** and Signal Cable. A **signal** (0 to 5 V) on its front taps the
secondary: it uses `round(signal ÷ 5 × secondary turns)` of them, at least one. Use it to trim a supply or ramp a
voltage under program control. The same two limits apply.

## Ground

Both sides are referenced to ground, like every Electrical Age device: there is no isolated mode, and the plain
transformer's front and back connect nothing.

[Back to the reference](../reference.md)
