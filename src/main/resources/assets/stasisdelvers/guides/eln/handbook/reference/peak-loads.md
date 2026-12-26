---
navigation:
  title: Peak Loads and the Electrical Anvil
  parent: reference.md
  position: 9
  icon: eln:electrical_anvil
item_ids:
  - eln:electrical_anvil
  - eln:capacitor_bank
  - eln:capacitor_cell
  - eln:power_capacitor
  - eln:power_inductor
  - eln:dielectric
---

# Peak Loads, Capacitors and the Electrical Anvil

*Reference notes for [Peak Loads: The Desk That Eats a Plant](../diary/12-peak-loads.md).*

## The Electrical Anvil

The **400 V Electrical Anvil** is a workshop desk that repairs tools for **no XP**.

* **Repair only:** Mends a damaged tool (left slot) with its normal repair material or an unenchanted copy of the same tool (right slot). Refuses enchanted books and enchanted items in the material slot, and items whose bar shows electrical charge.
* **A quarter per unit**, as on a vanilla anvil. Unused fractions stay in the desk as **credit** for that material until the next repair (lost if the desk is broken).
* **No ratchet:** Each repair step lowers the tool's anvil penalty one vanilla notch along **31 → 15 → 7 → 3 → 1 → 0** and never raises it. The floor depends on how many enchantments the tool carries.
* **Engraving:** Type a name and press Enter for a **2 kJ** pulse; a blank name clears it.
* **Power:** One **400 V** connection on the lower back plate. The desk is a **32 Ω** load: **5 kW** at 400 V, less as the line sags (`P = U² ÷ 32`).
* **Burst cycle:** One unit of material takes **40 kJ** in **two 20 kJ bursts** (about 4 s each on a stiff line), resting at least **3 s** between bursts.
* **Start and stop:** Starts a burst at **380 V**, or at **372 V** once line voltage has held level for **2 s**. Below **360 V** it pauses with *Supply sagging*, keeping its progress, and waits at least **1 s** before retrying.
* **Overvoltage:** Burns out above **520 V** (1.3× rated voltage) like any 400 V machine.

### Status messages

Shown on the desk's screen and in the block overlay, except where marked *screen only*.

| Message | Meaning |
| :--- | :--- |
| `Waiting for 380 V (now x V)` | Ready to weld; waiting for 380 V, or 372 V level for 2 s. |
| `Supply sagging (x V): paused` | Voltage dropped below 360 V mid-burst. Progress is kept; holds off 1 s. |
| `Between bursts: waiting for 380 V (now x V)` | Resting at least 3 s and waiting for line voltage to climb back. |
| `Welding` | Arc active, drawing up to 5 kW. |
| `Idle` | Left slot is empty. |
| `Needs repair material` | Right slot needs the matching repair material or an unenchanted copy. |
| `Repaired` | Tool is at full durability. |
| `Cannot repair` | Item cannot be repaired here, or the material slot holds an enchanted item. |
| `No material credit` / `Credit: ...` | *Screen only.* Stored fraction of repair material left inside the desk. |
| `Anvil cost: N (min M)` | *Screen only.* Current vanilla penalty `N` and the lowest notch `M` its enchantments allow. |

## Capacitors

A pulse load asks for high power over a few seconds (`E = P × t`). A plant that cannot hold line voltage above 360 V under the full 5 kW needs local energy storage, such as capacitors, to carry the burst.

Energy stored in any capacitor is `E = 0.5 × C × U²`. Only the share between the starting voltage and the load's cut-off voltage is usable during a pulse.

### Capacitor Bank

* **Ratings:** **1.44 F**, rated **500 V**, ESR **0.1 Ω**.
* **Limits and repair:** Explodes above **650 V** or above **75 K** over ambient temperature. Under defaults it leaves an unrepairable wreck (break for scrap); if explosions are disabled it burns out instead and repairs with a **Dielectric**.
* **Polar:** As you face the front, the **`+`** plate (red band) is low on the left flank and the **`−`** plate (blue band) low on the right. Run **`−`** to a **Ground Cable**.
* **Inrush:** Has no internal current limit: an empty bank connected straight to a stiff line acts as a dead short and burns cables. Charging through a series resistance turns roughly as much energy into heat in the resistor as ends up stored in the bank. A **Rheostat** with nothing on its control pin sits at full resistance; at 0 V on the pin it drops to **1 %** of it.
* **Self-discharge:** RC time constant of **1800 s**, a leak of about **1.25 kΩ** (~128 W at 400 V); roughly 2 % remains after an hour. Because of this leak, too much series charging resistance forms a voltage divider and caps the steady voltage the bank can reach.

### Power Capacitor

* **Redstone (1–13, left slot)** sets capacitance. Each **Dielectric** adds **48 V** of voltage rating (fails at 1.3× rating) while dividing capacitance by the square of the Dielectric count, so maximum stored energy at full rating stays fixed at **11.5 kJ** (at 13 redstone).
* **Terminals:** Both ends of the can (one to the line, one to a Ground Cable).
* **Self-discharge:** Leaks on the same timescale as the Capacitor Bank.

## The Power Inductor

* **Copper Cable (1–19)** sets inductance (**0.1–100 H**). Requires a **Ferromagnetic Core** (open circuit without one). Cannot burn.
* Stores negligible energy; instead it resists **changes in current**, smoothing refill surges from a plant into a capacitor.
* Switching an empty capacitor through an inductor without damping resistance makes current and voltage ring well past safe limits; without a capacitor on the load side, an inductor starves a pulse load.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
