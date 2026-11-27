---
navigation:
  title: Boilers, Pressure and Condensers
  parent: reference.md
  position: 3
  icon: eln:50v_steam_turbine
item_ids:
  - eln:boiler
  - eln:50v_steam_turbine
  - eln:200v_steam_turbine
  - eln:small_steam_condenser
  - eln:steam_condenser
  - eln:50v_submersible_pump
  - eln:200v_submersible_pump
  - eln:iron_tank
  - eln:alloy_tank
  - eln:pipe_kit_iron
  - eln:pipe_kit_alloy
  - eln:pipe_valve
  - eln:pipe_adapter
  - eln:pipe_safety_valve
  - eln:analogic_regulator
  - eln:on_off_regulator_1
  - eln:on_off_regulator_10
  - eln:fuel_heat_furnace
  - eln:50v_electric_heater
  - eln:200v_electric_heater
  - eln:50v_fuel_generator
  - eln:200v_fuel_generator
  - eln:gas_turbine
---

# Boilers, Pressure, Condensers and the Regulator

*Reference notes for [The Real Steam Plant](../diary/09-steam-plant.md).*

## Pressure, boiling point and efficiency

In a closed boiler holding both water and steam, **pressure and boiling temperature are locked together**: water cannot build a given pressure until it reaches that boiling point. Because heat flows through the metal shell, boiler water runs **~5 °C cooler than the boiler shell per kW** transferred.

Diagnostic **pressure efficiency** measures turbine work per gram of steam relative to its 10 bar open-air rating (`100%` open-air ≈ **~10%** true thermodynamic efficiency, requiring **3.5 g/s steam** or **52 mB/s feedwater** per kW; exhausting into a 0.1 bar / 46 °C condenser reaches `176%` pressure efficiency, or **~18%** thermodynamic efficiency).

| Absolute Pressure | Boiling Temp | Pressure Eff. (Air / Condensing) | Thermodynamic Eff. (Air / Condensing) | Milestone / Limit |
| :--- | :--- | :--- | :--- | :--- |
| **0.1 bar** | **46 °C** | — | — | Condenser vacuum (20 °C ambient). |
| **1 bar (~1 atm)** | **100 °C** | — | — | Boiling begins. |
| **2 bar** | **120 °C** | 29% / 111% | ~2.9% / ~11% | Minimum safety valve setting. |
| **5 bar** | **152 °C** | 69% / 148% | ~6.9% / ~15% | Low-pressure warning threshold. |
| **6 bar** | **159 °C** | — | — | **48V Submersible Pump** shut-off limit (0 mB/s). |
| **10 bar (Rated)** | **180 °C** | **100% / 176%** | **~10% / ~18%** | Rated small turbine inlet; **Iron Pipe** working rating. |
| **15 bar** | **198 °C** | 119% / — | ~12% / — | **230V Submersible Pump** shut-off limit. |
| **20 bar** | **212 °C** | 132% / 206% | ~13% / ~21% | High-pressure running. |
| **25 bar (Max)** | **224 °C** | 143% / — | — | Max small turbine inlet; casing bursts above 25 bar. |
| **40 bar** | **250 °C** | — | — | **Iron Pipe** burst pressure (derates above 300 °C). |
| **100 bar** | **311 °C** | — | — | **Alloy Pipe** working rating (bursts at 300 bar; softens above 600 °C). |

## Plumbing and hardware

Pipe Kits, Pipe Valves, Pipe Adapters, and Steam Condensers require **rolled plates** from the **Plate Machine** rather than hammered plates.

### Boiler

8,000 mB capacity.

* **Heat in:** Back and both side flanks (direct furnace/heater or Copper Thermal Cable).
* **Feedwater in:** Right flank flange (built-in check valve).
* **Steam out:** Bottom dome (place directly on top of a 48V/230V Steam Turbine) or top flange via **EA Pipes**.
* **Level output:** The **front pin** outputs gauge-glass level as a **0 V** (empty) to **5 V** (full) signal (2.5 V at half full).
* **Dry boil:** Running completely dry drives the shell past **420 °C** and burns out the boiler.

### Steam turbines

The 48V (1 kW) and 230V (4 kW) Steam Turbines:

* **Inlet:** Top port only, fed by a Boiler directly above or an EA Pipe. Uses **52 mB/s of feedwater per kW** at 10 bar.
* **Water hammer / flooding:** If liquid water in the inlet exceeds **10%** while spinning above **20%** speed, the turbine burns out (repair: 1 × Electrical Motor, which also drains the water). Let the boiler reach boiling before admitting steam.
* **Big Shaft Steam Turbine (16 kW):** Takes steam via fluid pipes (or an EA Pipe fitted with a **Pipe Adapter**). Overspeeds and bursts above **1,000 rad/s** if run unloaded.

### Condensers

The Small (4.2 kW) and Standard (16.9 kW) Steam Condensers:

* Mount flush against the **right flank** of a 48V or 230V Steam Turbine.
* **Cold start:** The return pump (front flange, 15 bar max) is shaft-driven and stops whenever the turbine stops. Fill the boiler directly on a cold start.
* **Makeup water:** Feed makeup water into the **top port** (internal float valve opens below 15% and shuts at 25%). Forcing fill past **50%** backs up and floods the turbine.

### Tanks

Iron and Alloy Tanks act as steam drums, separators, or hotwells.

* **Ports:** Top and **high side ports** carry **vapour**; underside and **low side ports** carry **liquid**. A tank stands on its own frame and needs no floor block underneath.
* **Multiblock merging:** Adjacent tanks of the same tier filling a rectangular box merge into a single shared vessel.
* **Pressure limit:** Exceeding the tank's burst pressure bursts the vessel.

### Pipe safety valve

* Boilers have no built-in safety valve; right-click a **Pipe Safety Valve** onto a straight stretch of steam pipe.
* An empty-hand click cycles its set point (`2, 5, 8, 10, 15, 20, 30, 50, 75, 100, 150 bar`; defaults to 10 bar on iron pipe).
* **Scald hazard:** Venting (+5% over set point) or a pipe burst throws a steam jet up to **4 blocks** long, dealing up to 8 damage every 0.25 s through all armour. Aim vents away from walkways.

## Regulators and control

1. **Empty regulator slot:** Without a Regulator (`On/Off Regulator (1%)`, `(10%)`, or `Analogue Regulator`) in its slot, a furnace ignores its temperature slider and runs on manual gain (an Electric Heater runs at 100%), and a steam turbine runs on a manual 0–100% throttle.
2. **Furnace regulator (pressure ceiling):** Holds the heat source at a chosen temperature, capping how high boiler pressure can climb under light load. It does not hold pressure up if steam draw outruns heat input.
3. **Turbine regulator (pressure floor):** With an **Analogue Regulator** installed, a steam turbine can hold a target inlet pressure, throttling back when demand exceeds boiler output instead of dragging boiler pressure down. (Set the target within what your heat source can actually boil, or the inlet stays closed.)

## Heat sources and fuel engines

* **Stone Heat Furnace:** Up to 3 kW with 4 Combustion Chambers (~2.7 kW net); see [Early Heat](early-heat.md#device-numbers).
* **Fuel Heat Furnace:** Burns piped gasoline, diesel, or heavy oil using a Small (**5 kW**), Medium (**10 kW**), or Big (**25 kW**) Fuel Burner. Holds a 25 mB internal buffer (needs continuous piping); 3 s to light, 20 s fire lag, burns out at **800 °C**. Mount against a boiler's back or flanks, or link with Copper Thermal Cable.
* **48V (1 kW) / 230V (4 kW) Electric Heaters:** Convert electricity 100% to heat for process heating or trim; they run **~25 °C hotter than boiler water per kW** transferred.
* **Fuel Generators & Gas Turbine:** Both rate liquid fuel against their optimal boiling window, losing **2% power per 1%** outside it. Heavy oil or residue gradually **fouls** output (without damaging the machine); running cleaner fuel clears fouling over time, and **wool** cleans it immediately. Excessively heavy fuel chokes the injectors or burner until diluted.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
