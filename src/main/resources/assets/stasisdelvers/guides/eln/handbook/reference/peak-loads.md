---
navigation:
  title: Peak Loads and the Electrical Anvil
  parent: reference.md
  position: 5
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

## The electrical anvil

A workshop desk that repairs tools for **no experience**.

* **Repair only:** Mends a damaged tool with its normal repair material or an unenchanted copy of the same tool. Refuses enchanted books, enchanted materials, and items whose bar shows electrical charge (EA tools, batteries, suits).
* **A quarter per unit**, as on a vanilla anvil. Unused fractions stay in the desk as **credit** for that material until the next repair (lost if the desk is broken).
* **No ratchet:** Each repair lowers the tool's anvil penalty by one step, down to the base cost for its enchantments.
* **Engraving:** Type a name and press Enter for a 2 kJ pulse; a blank name clears it.
* **Power:** One **400 V** connection on the lower back plate. Draws **5 kW** while welding; one unit of material takes **40 kJ** in **two 20 kJ bursts** (4 s each on a stiff line), resting at least 3 s between bursts.
* **Start and stop:** Starts a burst at **380 V**, or at **372 V** or higher once line voltage stops rising for 2 s. Below **360 V** it pauses with *Supply too weak*, keeping its progress, and waits at least 1 s before retrying.
* **Overvoltage:** Burns out above 1.3× rated voltage like any 400 V machine.

## Capacitors

A pulse load asks for high power over a few seconds (`E = P × t`). A plant that cannot hold line voltage above 360 V under the full 5 kW needs local energy storage—such as capacitors—to carry the burst.

Energy stored in any capacitor is `E = ½ × C × U²`. Only the share between the starting voltage and the load's cut-off voltage is usable during a pulse.

### Capacitor Bank

* **Ratings:** **1.44 F**, rated **500 V** (fails above 650 V).
* **Polar:** **`+`** is low on the left flank of the front (HV-coloured band), **`−`** on the right (black band, to Ground).
* **Inrush:** Has no internal current limit—an empty bank connected straight to a stiff line acts as a dead short and burns cables. Charging through a series resistance dissipates roughly as much energy as heat in the resistor as ends up stored in the bank; note that an uncontrolled rheostat with no control signal sits at **1%** of its maximum resistance.
* **Self-discharge:** Leaks through **~1.25 kΩ** (~128 W at 400 V; nearly flat after an hour). Because of this leak, excessive series charging resistance forms a voltage divider and caps the steady voltage the bank can reach.

### Power Capacitor

* **Redstone (1–13, left slot)** sets capacitance. Each **Dielectric** adds **48 V** of voltage rating (fails at 1.3× rating) while dividing capacitance by the square of the dielectric count—so maximum stored energy at full rating stays fixed at **11.5 kJ** (at 13 redstone).
* **Terminals:** Both ends of the cylinder (one to the line, one to Ground).
* **Self-discharge:** Leaks at the same rate as the Capacitor Bank.

## The Power Inductor

* **Copper Cable (1–19)** sets inductance (**0.1–100 H**). Requires a **Ferromagnetic Core** (open circuit without one). Cannot burn.
* Stores negligible energy; instead, it resists **changes in current**, smoothing refill surges from a plant into a capacitor.
* Switching an empty capacitor through an inductor without damping resistance causes current and voltage to ring well past safe limits; without a capacitor on the load side, an inductor starves a pulse load rather than helping it.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
