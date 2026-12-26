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

# Early Heat and the 48 V Compact Steam Turbine

*Reference notes for [Fire and the Kettle](../diary/02-fire-and-kettle.md).*

## Building the bootstrap plant

Use this setup for your first ~62–220 W of 48 V power, before you have the rolled plates, pumps and high-pressure boilers for a real steam plant.

1. **Place the 48 V Compact Steam Turbine.** Its generator end faces you; the copper heat pad sits on your left as you face it.
2. **Couple the furnace.** The Stone Heat Furnace gives heat only from its back. Place it directly against the copper heat pad so its back touches the pad. These devices connect by touching, block to block; no thermal cable is needed.
3. **Add water.** Right-click the turbine with Water Buckets. The tank holds 4 buckets (4000 mB) and takes a bucket whenever 1000 mB is free. The top flange also takes an EA water pipe, whose float valve refills to 3000 mB, or another mod's water pipe.
4. **Upgrade and regulate the furnace.** Insert up to 4 **Combustion Chambers** into the chamber slot. Fit an **On/Off Regulator** into the regulator slot and set its limit above the coupled furnace's running temperature and well below burnout, so the fire throttles back if the water ever runs out. A new furnace starts with **Fuel intake: On**; feed it coal or charcoal.
5. **Wire the output.** Lay a **Low Voltage Cable Kit** from the turbine's front or back terminal plate to your loads, and switch any **Lamp Socket**'s button to `Powered by cable` in its screen. **Never put a Ground Cable on a turbine line.** Unlike a battery, the turbine has no minus terminal; its output is grounded internally, so a Ground Cable shorts the rail dead.

## Device numbers

| Device / Parameter | Value / Rating | Behaviour and Limits |
| :--- | :--- | :--- |
| **Stone Heat Furnace** | **1 kW** base fire, **3 kW** max | Only **80 %** of the fire heats the furnace; the rest goes up the flue. Coal or charcoal gives **200 kJ**, about 1 min per coal at full 3 kW fire. See the notes below the table. |
| **Combustion Chamber** | **+500 W** fire each | Max **4 chambers** in the furnace for **3 kW** total fire. |
| **Furnace burnout** | **800 °C** failure | Burns out in place and sets fire nearby. Repair with **1 Combustion Chamber**; a repaired furnace comes back with **Fuel intake: Off**. A bare furnace never burns out, but a furnace with even 1 chamber at full fire burns out if the turbine runs dry or is not on the heat pad. |
| **Furnace regulators** | **Set point** **20–1,000 °C** | **On/Off Regulator (1 %)** or **(10 %)**: overshoots its set point by ~25 K when the load goes. **Analogue Regulator**: a tuned PID that settles within a few kelvin. See the notes below the table. |
| **Thermal Insulation** | Halves shell loss | Consumes 1 insulation item whenever the furnace exceeds **520 °C**. |
| **48 V Compact Steam Turbine** | **50.4 V** max, **~62–64 W** bare, **~218–220 W** upgraded | Converts **10 %** of received heat to electricity, capped at **300 W**; one Stone Heat Furnace cannot reach 300 W. Power begins at **105 °C** and reaches full output at **140 °C**. Built-in condenser bypass opens above **150 °C**, up to 3.5 kW at the cost of fuel; idle sits near **155 °C**. Safety valve vents water above **180 °C**, unreachable on one stone furnace while wet. Grounded internally; **no Ground Cable**. |
| **Turbine water use** | **4000 mB** tank, **3 %** makeup loss | Loses **~0.37 mB/s** with 4 chambers: about **45 min per bucket** loaded or idle, and **~2.4 h per bucket** bare. Dry: zero power and zero heat draw. Refilling above **180 °C** vents water until below 180 °C. |
| **Lamp Socket** | **48 V** load | Ships set to `Powered by Lamp Supply`; switch it to `Powered by cable` when wired directly. A **48 V Carbon Incandescent Light Bulb** draws **25 W** at 48 V and suppresses monster spawns within 9 blocks (Manhattan distance) whenever it gives any light; only a bulb starved out to light 0 (below ~26 V on that bulb) stops suppressing spawns, and Endermen and Withers ignore light. |
| **Wind Turbine** | **48 V** nominal, **57 V** max | Later tech. ~160 W at 10 m/s; 4 blocks tall; scales by `min(y, 100)/100`; needs a clear 15×5×5 air box. Cannot fail. |
| **Water Turbine** | **48 V** nominal, **57 V** max, **30 W** | Later tech. Needs flowing water 1 block out and 1 block down from the front; up to ~3× in local rain. Cannot fail. |

**The stone furnace's fire:**

* It kindles in ~30 s. Its air damper follows the Throttle or regulator in ~5 s; the coal bed takes ~3 min to spread to a bigger fire, and with the air shut it smoulders (3 % of its bed) for ~5 min until it is down to embers. A firebox over ~350 °C lights fresh coal at once.
* The stone weighs ~600 J/K: about a minute from cold to 250 °C at full fire.
* It starts with **Fuel intake: On**; the button on its screen toggles it Off and On.
* Two sliders: without a regulator in the slot, **Throttle** sets the fire directly, and a wet coupled turbine holds the furnace safe near **150–170 °C** on bypass. With a regulator, **Set point** sets the target temperature instead. The Analogue Regulator needs a Cheap Chip, so it comes later.
* A **5 V** signal on the furnace's left or right side can also set the fire externally.

## Reading the gauges

* **`Low heat`** (on the turbine): Your loads want more power than the furnace can supply, so output voltage sags. A severely starved bulb drops to light 0 and stops keeping monsters off. Add Combustion Chambers up to 4, check the fire and fuel, or cut load.
* **`Short of heat`** (on a regulated Stone Heat Furnace): The furnace has a regulator, is burning at full fire, and still sits below its set point. Add Combustion Chambers or draw less heat.
* **Voltage pinned near 0 V:** Check the net for a **[Ground Cable](electricity.md#circuit-protection)**. The turbine is grounded internally, so a Ground Cable on its line is a dead short and drags output below 1 V. Pull the Ground Cable off.
* **Turbine water level:** Shown in the turbine's expanded diagnostics. If the tank hits zero, output stops and the turbine stops taking heat, leaving any unregulated furnace with chambers to climb towards 800 °C.
* **Furnace climbing hot with little or no turbine power:** Either the furnace's back is not touching the copper heat pad on the turbine's left, or the turbine ran dry. Without a regulator in the slot, the furnace ignores its **Set point** and burns at its **Throttle** setting (see [regulators and control](steam.md#regulators-and-control)).
* **Repaired furnace ignoring coal:** A furnace repaired with a Combustion Chamber comes back with **Fuel intake: Off**. Open its screen and switch it back On.
* **`Ambient: XX °C`:** Shown in expanded diagnostics on thermal devices. Devices cool towards the local biome and depth temperature, so hotter biomes trim your cooling margin.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
