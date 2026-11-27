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

## The four equations

* **Power:** `P = U × I` *(Watts = Volts × Amps)*
* **Voltage drop along a cable:** `U_drop = I × R_cable` *(Current × Resistance per block × Length in blocks)*
* **Cable heating:** `Heat = I² × R_cable`
* **Stored energy:** `Energy (J) = Power (W) × Time (s)` *(`1 kJ = 1,000 J`)*

## Voltage tiers and cables

Power cables are laid with a **Cable Kit** (holds up to 64 blocks; right-click faces to route along solid surfaces via waypoints). **Burnt laid cables cannot be repaired** and drop nothing when broken.

Each power cable has an **insulation tier** (48 V, 230 V, 400 V or 11 kV), a **copper cross-section**, and a **colour**. At nominal current, a cable warms ~90 °C over ambient; at **1.2× nominal current**, it reaches **150 °C** (30 s thermal time constant) and burns, igniting nearby flammables. Over **1.3× rated voltage**, insulation breaks down within seconds. Crafted kits use the presets below; a **Wire Drawing Machine** draws any other specification, and a brush recolours a placed cable.

| Kit (preset) | Insulation (burns at 1.3×) | Copper | Rated current (burns at 1.2×) | Power | R per block | Colour |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Signal** | 5 V (6.5 V) | – | 0.1 A | 0.5 W | 0.1 Ω | black |
| **Low Voltage** | 48 V (62.4 V) | 2.5 mm² | 20.8 A (25 A) | 1 kW | 0.023 Ω | brown |
| **Medium Voltage** | 230 V (299 V) | 1.5 mm² | 13 A (15.7 A) | 3 kW | 0.038 Ω | black |
| **High Voltage** | 400 V (520 V) | 1.5 mm² | 13 A (15.7 A) | 5.2 kW | 0.038 Ω | grey |
| **Very High Voltage** | 11 kV (14.3 kV) | 0.5 mm² | 3 A (3.6 A) | 33 kW | 0.115 Ω | red |

**Copper ampacity by cross-section:** 0.5 mm² 3 A, 0.75 mm² 6 A, 1 mm² 10 A, 1.5 mm² 13 A, 2.5 mm² 21 A, 4 mm² 28 A, 6 mm² 36 A, 10 mm² 50 A, 16 mm² 66 A, 25 mm² 88 A, 35 mm² 109 A, 50 mm² 133 A, 70 mm² 170 A, 95 mm² 205 A. Resistance falls inversely with cross-section. Thicker copper lays a wider cable; a thinner cable may branch off a thicker one of the same insulation.

* **Bare crafting wires (not placeable):** **Copper Cable**, **Iron Cable**, and **Tungsten Cable** are crafting materials only. **Copper Coil** is fine winding wire for Heating Elements, Transformers, Resistors, Inductors, and Thermistors.
* **Wire Drawing Machines (48 V / 230 V):** Draw copper (ingots or dust) and rubber into custom cable kits, **Windings** (up to 1000 turns; 1 turn = 1/8 block of wire), or bare **Copper Cable** (no rubber). Uses roughly two-thirds the materials of hand-crafted kits; leftover material fractions stay in the machine, though changing the target scraps work in progress.
  * The **48 V** machine (400 W) draws up to 6 mm² and up to 230 V insulation.
  * The **230 V** machine (1.6 kW) draws all cross-sections and insulation tiers.
* **Chisel:** Hold the wrench key to open the radial menu (`1/2/4/8` voxel cube, flat, or **tunnel**). Carves cable and pipe pass-throughs in solid blocks while keeping their appearance.

## DC-DC converters

A **Transformer (DC-DC)** couples two voltage tiers. Each winding slot accepts either a **Cable Kit** (1 turn per block, up to 64) or a **Winding** from a Wire Drawing Machine (up to 1000 turns); its wire determines its current rating and insulation. The voltage ratio equals the turns ratio (`U_out / U_in = N_out / N_in`).

* **Core window:** Total `turns × mm²` across both windings must stay within the core's window, or the converter disconnects until corrected:
  * **Cheap** (solid iron): window **150**, max **4 V/turn**.
  * **Average** (laminated silicon steel): window **300**, max **8 V/turn**. Anneal **Silicon Steel Laminations** in an **Electrical Furnace** between **550 °C and 700 °C** (no progress below 550 °C; spoils to Iron Dust above 750 °C).
  * **Optimal** (nanocrystalline): window **800**, max **16 V/turn**. Anneal a **Nanocrystalline Core Blank** in a **Magnetiser** (200 kJ).
* **Core saturation:** Exceeding the core's volts-per-turn limit saturates the core (`SATURATED`), drawing heavy primary current and burning the converter within seconds. Add turns or fit a higher-grade core.
* **Winding heat:** Exceeding ~1.3× a winding's rated current overheats and burns the converter.
* **Variable Transformer (DC-DC):** A 0–5 V signal on its **front** selects how many secondary turns are active (0 V = 1 turn, 5 V = all turns). Always runs isolated.

## Circuit protection

When a network is overloaded, **only one failure occurs per tick—the single weakest component on the net**, which relieves the stress on everything else. Put a **Fuse** or **Breaker** at the head of a line so it trips before cables or machines burn.

> **Picture to come:** A wall distribution panel. A Low Voltage Cable enters from the left into an Electrical Fuse Holder (holding a Lead Fuse), passes through an Electrical Breaker and an inline Electrical Probe, and branches out via a Hub to workshop machines, with a Ground Cable fixed at the bottom.

* **Electrical Fuse Holder + Lead Fuse:** One fuse type fits any cable. Right-click the holder with a Lead Fuse to load it; an empty-hand click opens its screen to set its **rating** in amps or remove a fuse (including a blown one). Blows at **~1.08×** its set rating (defaults to 21 A if unset). The holder never burns.
* **Electrical Breaker:** Takes one block from a cable kit placed in its slot, setting contact resistance and default trip current (~1.05× nominal; overrideable in amps). Also trips outside its `U_min` / `U_max` voltage window. Default `U_max` is **48 V**—raise `U_max` in its screen before connecting a 230 V or 400 V line.
* **Ground Cable:** Required 0 V circuit return reference. Cannot burn.
* **Multimeter / AllMeter:** Right-click any device or cable to log voltage (`U`), current (`I`), and power (`P`) without opening its screen.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
