---
navigation:
  title: Boilers, Pressure and Condensers
  parent: reference.md
  position: 5
  icon: eln:50v_steam_turbine
item_ids:
  - eln:boiler
  - eln:50v_steam_turbine
  - eln:200v_steam_turbine
  - eln:steam_turbine
  - eln:lp_steam_turbine
  - eln:small_steam_condenser
  - eln:steam_condenser
  - eln:plant_steam_condenser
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
  - eln:small_fuel_burner
  - eln:medium_fuel_burner
  - eln:big_fuel_burner
  - eln:50v_electric_heater
  - eln:200v_electric_heater
  - eln:50v_fuel_generator
  - eln:200v_fuel_generator
  - eln:gas_turbine
---

# Boilers, Pressure, Condensers and the Regulator

*Reference notes for [The Real Steam Plant](../diary/09-steam-plant.md).*

## Pressure, boiling point and efficiency

In a closed boiler holding both water and steam, **pressure and boiling temperature are locked together**: water cannot build a given pressure until it reaches that boiling point, and if nothing takes steam out, pressure climbs until it matches the fire. Because heat flows through the metal shell, boiler water runs **~5 K cooler than the boiler shell per kW** transferred.

**Pressure efficiency** is the turbine's work per gram of steam relative to a 10 bar turbine venting to open air. It is not fuel-to-watts efficiency.

| Absolute Pressure | Boiling Temp | Pressure Eff. (Open Air) | Milestone / Limit |
| :--- | :--- | :--- | :--- |
| **0.04 bar** | ~29 °C | — | Condenser vacuum at part load, near air temperature. |
| **0.1 bar** | **46 °C** | — | Condenser vacuum at full rated load. |
| **1 bar** | **100 °C** | — | Boiling begins. |
| **2 bar** | **120 °C** | 29 % | Where an unregulated turbine collapses the boiler. |
| **4 bar** | ~144 °C | ~60 % | |
| **5 bar** | **152 °C** | — | Running loaded below 5 bar for 30 s earns the *Under Pressure* advancement. |
| **6 bar** | **159 °C** | — | **48 V Submersible Pump** shut-off. |
| **10 bar (Rated)** | **180 °C** | **100 %** | Rated inlet of the **48 V** and **230 V Steam Turbines**. |
| **15 bar** | **198 °C** | 119 % | **230 V Submersible Pump** shut-off; condenser pump rating. |
| **18 bar** | ~207 °C | — | Condenser return pump shut-off. |
| **20 bar** | **212 °C** | — | **Iron Pipe** working limit; **400 V HP Steam Turbine** operating pressure. |
| **25 bar** | **224 °C** | — | **Iron Pipe** burst; **48 V** and **230 V Steam Turbine** casings burst above this. |
| **60 bar** | ~276 °C | — | **400 V HP Steam Turbine** casing burst. |
| **100 bar** | **311 °C** | — | **Alloy Pipe** working limit (bursts at 300 bar). |
| **350 bar** | — | — | **Boiler** shell burst. Pipes and turbines fail long before this. |

* **Venting to open air at 10 bar:** Uses **3.5 g of steam per kJ**, about **52 mB/s of water per kW**. A venting plant drinks water fast: 6 buckets vanish in about 10 minutes.
* **With a condenser:** Exhaust drops to **0.1 bar at 46 °C** under full rated load, giving ~19 % ideal heat-to-work. At part load the condenser sits nearer air temperature, around **0.04 bar**, reading **~201 %** pressure efficiency and ~21 % ideal heat-to-work. After furnace losses, real coal-to-watts runs around **14 %**.
* **Furnace set point and pressure:** With no electrical load, the turbine governor shuts its valve and boiler water climbs straight towards your furnace set point; read the table to see what pressure that means. A low set point caps pressure but starves heat transfer under load.

## Plumbing and hardware

* **Connections:** Touching blocks connect directly: furnace backs to boiler flanks or back, boiler bottom onto a turbine below, condenser onto a turbine's right side. Cables and pipes are laid by hand.
* **Laying pipes:** Pipe Kits, Pipe Valves, Pipe Adapters and Steam Condensers need **rolled plates** from the **Plate Machine**, not hammered plates. Click a port to start, click block faces for waypoints, and click a port or existing pipe to finish. Click the last waypoint again to cap the pipe there, or to connect it to a free port right beside it. Sneak-click undoes. A pipe cannot end on the port it started from, and a port that already has a pipe takes no second one. Pipe and cable kits work the same way, and the action bar previews each click.
* **Pipe limits:** Iron Pipe works to **20 bar** and bursts at **25 bar**. Alloy Pipe works to **100 bar** and bursts at **300 bar**.
* **Submersible Pumps:** Stand the pump in a water source block. Pipe connects to the **top**, power to the **flanks**, and speed signal to the **front**. Flow drops linearly to zero at shut-off:
  * **48 V Submersible Pump:** 100 W, 181 mB/s max, shuts off at **6 bar**. Too weak to feed a 10 bar boiler directly, but feeds a near-vacuum condenser makeup port easily.
  * **230 V Submersible Pump:** 400 W, ~725 mB/s max, shuts off at **15 bar**. A later craft.

### Boiler

Holds **8 buckets** (8,000 mB); fill it by hand with water buckets on a cold start.

* **Heat in:** Back and both side flanks, touched by furnace backs.
* **Feedwater in:** Right flank (on your right as you face its front), behind a built-in check valve and a float that shuts at full.
* **Steam out:** Bottom dome port directly into a turbine below, or top port via EA pipe.
* **Level signal:** Front pin outputs **0 V** (empty) to **5 V** (full); 2.5 V at half full.
* **Failure and repair:** Boiling dry burns the shell out around **420 °C**. The pressure shell bursts only at **350 bar**. Repair with a **Copper Thermal Cable**.

### Steam turbines

**48 V Steam Turbine:** Rated **1,000 W**.

* **Ports:** Steam enters the **top port only**. Electrical power leaves the **front and back plates**. Control signal connects on the **left**.
* **Water hammer:** If liquid water in the inlet exceeds **10 %** while spinning above **20 %** speed, the turbine burns out. Let the boiler reach boiling before admitting steam.
* **Limits and repair:** Casing bursts above **25 bar**, destroying the turbine in an explosion. Repair water damage with a **Copper Thermal Cable**; repairing also drains the water.

**230 V Steam Turbine:** Rated **4,000 W** at the same **10 bar** inlet, onto a 230 V line. Ports, water hammer, casing burst and repair are as for the 48 V Steam Turbine.

**400 V HP Steam Turbine:** Rated **16 kW at 20 bar**, with a casing burst at **60 bar**. Steam enters through an **EA pipe on its top port**, and exhaust leaves out the **back**. Pairs at higher tiers with a **400 V LP Steam Turbine** and a **Plant Steam Condenser**.

### Condensers

The **Small Steam Condenser** is sized for the 48 V Steam Turbine and the **Steam Condenser** for the 230 V. The **Plant Steam Condenser** serves HP/LP installations.

* **Placement:** Flush against the turbine's **right side** (yours, facing its front), with its front port towards the boiler. A wrench rotates the turbine if needed.
* **Ports:** Condensate leaves the **front**; makeup water enters the **top**.
* **Pump and cold start:** The condensate return pump is driven by the turbine shaft and runs **only while the turbine turns**. It is rated for **15 bar** and shuts off at **18 bar**. Fill the boiler by hand on a cold start. Without condensate return, 8 buckets boil dry in about 5 minutes and the boiler burns out.
* **Makeup and flooding:** The internal makeup float opens at **15 %** and shuts at **25 %**. Flooding past **50 %** damages the turbine.

### Tanks

Iron and Alloy Tanks act as steam drums, separators or hotwells.

* **Ports:** Top and **high side ports** carry **vapour**; underside and **low side ports** carry **liquid**. A tank stands on its own frame and needs no floor block underneath.
* **Multiblock merging:** Adjacent tanks of the same tier filling a rectangular box merge into a single shared vessel.
* **Pressure limit:** Exceeding the tank's burst pressure bursts the vessel.

### Pipe safety valve

Boilers have no built-in relief; fit a **Pipe Safety Valve** on the steam pipe.

* **Placement:** Straight stretch of pipe only, with no bend within 2 voxels. One valve per block.
* **Setting:** Right-click with an empty hand to open a slider from **1.1 to 150 bar**. A fresh valve on iron pipe defaults to **10 bar**.
* **Relief behaviour:** Starts cracking open at the set point and is fully open at **+10 %** above it, for a steady bleed.
* **Scald hazard:** A venting safety valve throws a jet of steam up to **1 block**. A **burst pipe** throws steam up to **4 blocks**, straight through armour. Aim the valve outlet away from walkways.

## Regulators and control

1. **Empty regulator slot:** Furnaces and steam turbines both have a regulator slot. Without a regulator (`On/Off Regulator (1 %)`, `(10 %)`, or `Analogue Regulator`) in it, a furnace ignores its **Set point** slider and burns at its **Throttle** setting, and a turbine acts as a plain throttle, letting the boiler collapse to ~2 bar.
2. **Turbine regulator (pressure floor):** With an **Analogue Regulator** installed, a steam turbine holds a target inlet pressure, adjustable from **1 to 25 bar in 0.5 bar steps** (default **10 bar**). The valve stays shut until inlet pressure reaches the target, then passes steam. Set the target within what your heat source can actually boil, or the valve never opens.
3. **Furnace regulator:** Holds the furnace's own temperature, not the boiler's pressure. It eases the fire once the furnace reaches its set point, but it does not hold pressure up when steam draw outruns the fire, and it never reacts to boiler pressure or load directly.
4. **Safety valve (pressure ceiling):** Bleeds excess pressure whenever load drops. Set too low, it vents steadily at idle, costing coal and water.

## Heat sources and fuel engines

* **Stone Heat Furnace:** 1 kW base plus 500 W per Combustion Chamber, up to 4 chambers for **3 kW**. Heat leaves from its **back only**, so place backs flush against the boiler's back or flanks. Fails at **800 °C**; repair with **1 Combustion Chamber**. See [Early Heat](early-heat.md#device-numbers).
* **Fuel Heat Furnace:** Later-tier liquid-fuel furnace; its Small, Medium and Big Fuel Burners give **2 kW**, **5 kW** and **10 kW**. Fails at **800 °C**; repair with **1 Combustion Chamber**.
* **48 V (1 kW) / 230 V (4 kW) Electric Heaters:** Convert electricity 100 % to heat. Driving a steam turbine with one wastes over 80 % of the power on the round trip; they are for spending surplus power on process heat.
* **Fuel Generators and Gas Turbine:** Both rate liquid fuel against their optimal boiling window, losing **2 % power per 1 %** outside it. Heavy oil or residue gradually **fouls** output (without damaging the machine); running cleaner fuel clears fouling over time, and **wool** cleans it immediately. Excessively heavy fuel chokes the injectors or burner until diluted.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
