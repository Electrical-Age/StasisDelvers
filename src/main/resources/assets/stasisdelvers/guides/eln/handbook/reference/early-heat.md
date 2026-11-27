---
navigation:
  title: Early Heat and the Compact Turbine
  parent: reference.md
  position: 4
  icon: eln:stone_heat_furnace
item_ids:
  - eln:stone_heat_furnace
  - eln:combustion_chamber
  - eln:thermal_insulation
  - eln:copper_thermal_cable
  - eln:cable_kit_thermal
  - eln:50v_compact_steam_turbine
  - eln:wind_turbine
  - eln:water_turbine
  - eln:lamp_socket_a
  - eln:50v_carbon_incandescent_light_bulb
---

# Early Heat and the 48V Compact Steam Turbine

*Reference notes for [Fire and the Kettle](../diary/02-fire-and-kettle.md).*

Tidied numbers for the kettle plant. Check the table before you stoke it, and check the gauges if the voltage sags or the masonry starts smelling hot.

## Building the bootstrap plant

Use this setup for your first ~62–220 W of 48 V power, before you have the rolled plates, pumps and high-pressure boilers for a real steam plant.

> **Picture to come:** Front isometric view of the bootstrap plant. Left block: Stone Heat Furnace with its back pressed directly to the turbine's left-side copper heat pad. Centre block: 48V Compact Steam Turbine facing the viewer. Front or back terminal plate: Low Voltage Cable Kit wired straight to a Lamp Socket with no Ground Cable on the line.

1. **Place the 48V Compact Steam Turbine.** Its generator end faces you; the copper heat pad sits on your left as you face it.
2. **Couple the furnace.** The Stone Heat Furnace gives heat only from its back. Place it directly against the copper heat pad so its back touches the pad. These devices connect by touching, block to block; no thermal cable is needed.
3. **Add water.** Right-click the turbine with Water Buckets. The tank holds 4 buckets (4000 mB) and takes a bucket whenever 1000 mB is free. The top flange also takes an EA water pipe, whose float valve refills to 3000 mB, or another mod's water pipe.
4. **Upgrade and regulate the furnace.** Insert up to 4 **Combustion Chambers** into the chamber slot. Fit an **On/Off Regulator** into the regulator slot and set its limit above the coupled furnace's running temperature and well below burnout, so the fire throttles back if the water ever runs out. A new furnace starts on **Taking fuel**; feed it coal or charcoal.
5. **Wire the output.** Lay a **Low Voltage Cable Kit** from the turbine's front or back terminal plate to your loads, and switch any **Lamp Socket** to **Cable** mode in its screen. **Never put a Ground Cable on a turbine line.** Unlike a battery, the turbine has no minus terminal; its output is grounded internally, so a Ground Cable shorts the rail dead.

## Device numbers

| Device / Parameter | Value / Rating | Behaviour and Limits |
| :--- | :--- | :--- |
| **Stone Heat Furnace** | **1 kW** base fire, **3 kW** max | Only **80%** of the fire heats the furnace; the rest goes up the flue. Coal or charcoal gives **200 kJ**, about 1 min per coal at full 3 kW fire. Kindles in ~30 s. Its air damper follows the slider or regulator in ~5 s; the coal bed takes ~3 min to spread to a bigger fire, and with the air shut it smoulders (3% of its bed) for ~5 min until it is down to embers. A firebox over ~350 °C lights fresh coal at once. The stone weighs ~600 J/K: about a minute from cold to 250 °C at full fire. Starts on **Taking fuel**; a button on its screen toggles Taking and Declining fuel. |
| **Combustion Chamber** | **+500 W** fire each | Max **4 chambers** in the furnace for **3 kW** total fire. Also repairs a burned-out furnace. |
| **Furnace burnout** | **800 °C** failure | Burns out in place and sets fire nearby. Repair with **1 Combustion Chamber**; a repaired furnace starts on **Declining fuel**. A bare furnace never burns out, but a furnace with even 1 chamber at full fire burns out if the turbine runs dry or is not on the heat pad. |
| **Furnace regulators** | **20–1000 °C** slider | Without a regulator item, the slider sets the fire directly; a wet coupled turbine holds the furnace safe near **150–170 °C** on bypass. With a regulator in the slot, the slider sets the target temperature. Early choice: an **On/Off Regulator (1%)** or **(10%)**, which overshoots its setting by ~25 K when the load goes. The **Analogue Regulator** is a tuned PID that settles on the setting within a few kelvin; it needs a Cheap Chip, so it comes later. A **5 V** signal on the furnace's left or right side can also set the fire externally. |
| **Thermal Insulation** | Halves shell loss | Consumes 1 insulation item whenever the furnace exceeds **520 °C**. |
| **48V Compact Steam Turbine** | **50.4 V** max, **~62–64 W** bare, **~218–220 W** upgraded | Converts **10%** of received heat to electricity, capped at **300 W**; one Stone Heat Furnace cannot reach 300 W. Power begins at **105 °C** and reaches full output at **140 °C**. Built-in condenser bypass opens above **150 °C**, up to 3.5 kW at the cost of fuel; idle sits near **155 °C**. Safety valve vents water above **180 °C**, unreachable on one stone furnace while wet. Grounded internally; **no Ground Cable**. |
| **Turbine water use** | **4000 mB** tank, **3%** makeup loss | Holds 4 buckets; accepts a bucket with 1000 mB free. Top flange takes EA pipes refilling to **3000 mB** via float valve, or another mod's water pipes. Loses **~0.37 mB/s** with 4 chambers: about **45 min per bucket** loaded or idle, and **~2.4 h per bucket** bare. Dry: zero power and zero heat draw. Refilling above **180 °C** vents water until below 180 °C. |
| **Lamp Socket** | **48 V** load | Ships in wireless **Lamp Supply** mode; switch it to **Cable** in its screen when wired directly. A **48V Carbon** bulb draws **25 W** at 48 V and suppresses monster spawns within 9 blocks only while lit; dim, starved bulbs do not stop spawns, and Endermen and Withers ignore light. |
| **Wind Turbine** | **48 V** nominal, **57 V** max | Later tech. ~160 W at 10 m/s; 4 blocks tall; scales by `min(y, 100)/100`; needs a clear 15×5×5 air box. Cannot fail. |
| **Water Turbine** | **48 V** nominal, **57 V** max, **30 W** | Later tech. Needs flowing water 1 block out and 1 block down from the front; up to ~3× in local rain. Cannot fail. |

## Reading the gauges

* **`short of heat: a hotter fire (more combustion chambers, if the furnace has room) or less load`** (on the turbine): Your loads want more power than the furnace can supply, so output voltage sags. A starved bulb goes dim, and a dim bulb will not keep monsters off. Add Combustion Chambers up to 4, check the fire and fuel, or cut load.
* **`Short of heat`** (on a regulated Stone Heat Furnace): The furnace has a regulator, is burning at full fire, and still sits below its set point. Add Combustion Chambers or draw less heat.
* **Voltage pinned near 0 V:** Check the net for a **[Ground Cable](electricity.md#circuit-protection)**. The turbine is grounded internally, so a Ground Cable on its line is a dead short and drags output below 1 V. Pull the Ground Cable off.
* **Turbine water level:** Shown in the turbine's expanded diagnostics. If the tank hits zero, output stops and the turbine stops taking heat, leaving any unregulated furnace with chambers to climb towards 800 °C. Refilling a turbine that is already above 180 °C vents water until it cools below 180 °C.
* **Furnace climbing hot with little or no turbine power:** Either the furnace's back is not touching the copper heat pad on the turbine's left, or the turbine ran dry. Without a regulator in the slot, the furnace ignores its temperature slider and burns straight at its fire setting (see [regulators and control](steam.md#regulators-and-control)).
* **Repaired furnace ignoring coal:** A furnace repaired with a Combustion Chamber resets to **Declining fuel**. Open its screen and toggle it back to **Taking fuel**.
* **`Ambient: XX °C`:** Shown in expanded diagnostics on thermal devices. Devices cool towards the local biome and depth temperature, so hotter biomes trim your cooling margin.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
