---
navigation:
  title: Electricity, Cables and Protection
  parent: reference.md
  position: 1
  icon: eln:low_voltage_cable
item_ids:
  - eln:copper_cable
  - eln:iron_cable
  - eln:tungsten_cable
  - eln:copper_coil
  - eln:signal_cable
  - eln:cable_kit_signal
  - eln:cable_kit_lv
  - eln:cable_kit_mv
  - eln:cable_kit_hv
  - eln:cable_kit_vhv
  - eln:winding
  - eln:wire_drawing_machine_48v
  - eln:wire_drawing_machine_230v
  - eln:dc_dc_converter
  - eln:variable_dc_dc_converter
  - eln:chisel
  - eln:ground_cable
  - eln:electrical_fuse_holder
  - eln:lead_fuse_for_low_voltage_cables
  - eln:lead_fuse_for_medium_voltage_cables
  - eln:lead_fuse_for_high_voltage_cables
  - eln:lead_fuse_for_very_high_voltage_cables
  - eln:blown_lead_fuse
  - eln:electrical_breaker
  - eln:multimeter
  - eln:universal_meter
  - eln:electrical_probe_chip
---

# Electrical Fundamentals, Cables and Protection

*Reference notes for [First Light](../diary/01-first-light.md).*

Tidied-up bench notes. When a line is already whistling, leave the diary shut and check the numbers here.

## The four equations

* **Power:** `P = U × I` *(Watts = Volts × Amps)*
* **Voltage drop along a cable:** `U_drop = I × R_cable` *(Current × Resistance per block × Length in blocks)*
* **Cable heating:** `Heat = I² × R_cable`
* **Stored energy:** `Energy (J) = Power (W) × Time (s)` *(`1 kJ = 1,000 J`)*

## First power, batteries and early wiring

* **Single-use Battery:** First power source. Delivers **48 V**, rated **500 W**, holds **120 kJ** (240 s at 500 W). Placed full and cannot be recharged; pushing current back into it heats it until it burns. Its `+` and `−` terminals sit at the bottom edge of opposite side faces. Tie its `−` terminal to a **Ground Cable**.
* **Rechargeable batteries:** All are made from a Cost Oriented battery, and runtime at rated load differs by type. Charging, wear and banks: [Batteries](batteries.md).
  * **Cost Oriented:** 48 V, 60 kJ, 250 W (240 s at rated load). Takes lead, so it comes later.
  * **Capacity Oriented:** 12 V, 240 kJ, 125 W (32 min at rated load).
  * **Current Oriented:** 48 V, 40 kJ, 1000 W (40 s at rated load), for heavy short bursts.
  * **Voltage Oriented:** 230 V, 60 kJ, 250 W. **Life Oriented:** as Cost Oriented, but wears 8× slower.
* **Low Voltage Switch:** Connects at its front and back edges.
* **Lamp sockets and early bulbs:** Simple Lamp Socket and Lamp Socket A are placed in wireless `Powered by Lamp Supply` mode. Right-click and switch the button to `Powered by cable` before wiring; a cable kit refuses to connect until you do. Early 48 V bulbs are the **Small 48V Carbon** (15 W) and the **48V Carbon** (25 W). Bulbs return internally to 0 V, so the circuit only closes through the battery's grounded minus. A lamp at too low a voltage stays dark.
* **Rubber and resin:** A **Tree Resin Collector** works on any trunk with at least 4 leaves within 2 blocks. Yield is 0.75 resin per hour per trunk log, or 2.25 on Rubber Fig, split among collectors on the same face. A pot holds 2 resin; anything past that is lost, and collection stops while the chunk is unloaded. Smelt **Tree Resin → Raw Rubber → Rubber** in a furnace.

## Voltage tiers and cables

There is no standalone **Low Voltage Cable** item: all power cable is laid from a **Cable Kit**. A kit holds up to 64 blocks (1024 voxels), and kits merge in the crafting grid.

* **Laying a run:** Right-click the starting face with a kit in hand; clicking the floor beside a terminal snaps to it. Optionally click floor or wall faces to place waypoints; the action bar counts them and previews what the next click does (`waypoint`, `joins`, `connects`, `open end`). Click the last waypoint again to end the cable there. Click the destination device itself (not the floor beside it, which adds a waypoint) to finish at its nearest edge or pin. Sneak + right-click undoes the last waypoint or cancels. Routes lapse after a minute idle or if you switch items, and a route cannot end where it started. If your kit is short, it reports how many blocks the route needs. Blocks never connect by sitting adjacent: lay a cable.
* **Toolbag:** Optional storage for kits; swaps between them from a radial menu. See [Kits and the Toolbag](kits.md).
* **Repairing burnt cable:** Right-click a burnt cable run with a matching kit to mend it. This spends that run's length from the kit.

Each power cable has an **insulation tier** (48 V, 230 V, 400 V, 1 kV or 11 kV), a **copper cross-section** and a **colour**. At nominal current, a cable warms ~90 °C over ambient; at **1.2× nominal current**, it reaches **150 °C** (30 s thermal time constant) and burns, sooner in hot biomes, igniting nearby flammables. Cables and devices burn past **1.3× nominal voltage**, sooner the further past: 5% of nominal past that mark takes about 5 s, 25% about 1 s, and reverse polarity below **−0.2× nominal** burns connected gear. Crafted kits use the presets below; a **Wire Drawing Machine** draws any other specification, and a brush recolours a placed cable.

| Kit | Insulation / burns at 1.3× | Copper | Rated current / burns at 1.2× | Power | R per block | Colour |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Signal** | 5 V / 6.5 V | – | 0.1 A | 0.5 W | 0.1 Ω | black |
| **Low Voltage** | 48 V / 62.4 V | 2.5 mm² | 20.8 A / 25 A | 1 kW | 0.023 Ω | brown |
| **Medium Voltage** | 230 V / 299 V | 1.5 mm² | 13 A / 15.7 A | 3 kW | 0.038 Ω | black |
| **High Voltage** | 400 V / 520 V | 1.5 mm² | 13 A / 15.7 A | 5.2 kW | 0.038 Ω | grey |
| **1kV** (for [solar strings](solar.md#the-1-kv-cable)) | 1 kV / 1.3 kV | 1.5 mm² | 13 A / 15.7 A | 13 kW | 0.038 Ω | red and black twist |
| **Very High Voltage** | 11 kV / 14.3 kV | 0.5 mm² | 3 A / 3.6 A | 33 kW | 0.115 Ω | red |

**Copper ampacity by cross-section:** 0.5 mm² 3 A, 0.75 mm² 6 A, 1 mm² 10 A, 1.5 mm² 13 A, 2.5 mm² 21 A, 4 mm² 28 A, 6 mm² 36 A, 10 mm² 50 A, 16 mm² 66 A, 25 mm² 88 A, 35 mm² 109 A, 50 mm² 133 A, 70 mm² 170 A, 95 mm² 205 A. Resistance falls inversely with cross-section, so the same power at a higher voltage loses less per block. Thicker copper lays a wider cable; a thinner cable may branch off a thicker one of the same insulation.

* **Bare crafting wires (not placeable):** **Copper Cable**, **Iron Cable** and **Tungsten Cable** are crafting materials only. **Copper Coil** is fine winding wire for Heating Elements, Transformers, Resistors, Inductors and Thermistors.
* **Wire Drawing Machines (48 V / 230 V):** Draw copper (ingots or dust) and rubber into custom cable kits, **Windings** (up to 1000 turns; 1 turn = 1/8 block of wire), or bare **Copper Cable** (no rubber). Uses roughly two thirds the materials of hand-crafted kits; leftover material fractions stay in the machine, though changing the target scraps work in progress.
  * The **48 V** machine (400 W) draws up to 6 mm² and up to 230 V insulation.
  * The **230 V** machine (1.6 kW) draws all cross-sections and insulation tiers.
* **Chisel:** Hold the wrench key (**C** by default) to open the radial menu (`1/2/4/8` voxel cube, flat, or **tunnel**). Carves cable and pipe pass-throughs in solid blocks while keeping their appearance.

## DC-DC converters

A **Transformer (DC-DC)** couples two voltage tiers. Each winding slot takes a **Winding** only, from a Wire Drawing Machine (up to 1000 turns) or [wound by hand](transformer.md#windings); cable kits are refused. Its wire determines its current rating and insulation. The voltage ratio equals the turns ratio (`U_out / U_in = N_out / N_in`).

* **Core window:** Total `turns × mm²` across both windings must stay within the core's window, or the converter disconnects until corrected:
  * **Cheap** (solid iron): window **150**, max **4 V/turn**.
  * **Average** (laminated silicon steel): window **300**, max **8 V/turn**. Anneal **Silicon Steel Laminations** in an **Electrical Furnace** between **550 °C and 700 °C** (no progress below 550 °C; spoils to Iron Dust above 750 °C).
  * **Optimal** (nanocrystalline): window **800**, max **16 V/turn**. Anneal a **Nanocrystalline Core Blank** in a **Magnetiser** (200 kJ).
* **Core saturation:** Exceeding the core's volts-per-turn limit saturates the core (`SATURATED`), drawing heavy primary current and burning the converter within seconds. Add turns or fit a higher-grade core.
* **Winding heat:** Exceeding ~1.3× a winding's rated current overheats and burns the converter.
* **Variable Transformer (DC-DC):** A 0–5 V signal on its **front** selects how many secondary turns are active (0 V = 1 turn, 5 V = all turns). Always runs isolated.

## Circuit protection

On an overloaded net, **only one failure occurs per tick: the single weakest component on the net**, relieving stress on everything else. Put a **Fuse** or **Breaker** at the head of each branch so it opens before cables or machines burn.

> **Picture to come:** A wall distribution panel. A low-voltage cable run enters from the left into an Electrical Fuse Holder holding a Lead Fuse, passes through an Electrical Breaker and an inline Electrical Probe, and branches out via a Hub to workshop machines, with a Ground Cable fixed at the bottom.

* **Electrical Fuse Holder + Lead Fuse:** One fuse type fits any cable. Right-click the holder with a Lead Fuse to load it; an empty-hand click opens its screen to set its **rating** in amps or remove a fuse (including a blown one). Blows at **~1.08×** its set rating (21 A if unset). The holder never burns.
* **Electrical Breaker:** Its screen sets its **trip current** in amps and its `U_min` / `U_max` voltage window. Default `U_max` is **48 V**: raise `U_max` before connecting a 230 V or 400 V line, or it trips at once.
* **Ground Cable:** Ties its net to 0 V through a tiny resistance. Place it on a face and end a cable on its pin. Cannot burn.
* **Multimeter / AllMeter:** Right-click any device or cable to log voltage (`U`), current (`I`) and power (`P`) without opening its screen.
* **Burnt devices:** A burnt device's expanded diagnostics list the repair parts it needs. Repairing a burnt machine never takes a Machine Block.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
