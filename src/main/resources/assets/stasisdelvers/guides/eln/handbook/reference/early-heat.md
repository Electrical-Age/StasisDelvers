---
navigation:
  title: Early Heat and the Compact Turbine
  parent: reference.md
  position: 2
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

## Building the bootstrap plant

Use this setup for your first 100–300 W of 48 V power before you have the rolled plates, pumps and regulators for a high-pressure boiler plant.

> **Picture to come:** Top-down and front isometric diagram of the 48V Compact Steam Turbine setup. Left block: Stone Heat Furnace (back face or heat face oriented into the turbine's left flank). Centre block: 48V Compact Steam Turbine. Right/Front: Low Voltage Cable connected to a Ground Cable and loads.

1. **Place the 48V Compact Steam Turbine.**
2. **Place the Stone Heat Furnace flush against the left side** of the Compact Turbine (heat-output back face against the turbine). To separate them, bridge the faces with **Copper Thermal Cable** (1000 °C limit; 0.001 K/W loss per block).
3. **Add water:** Right-click the Compact Turbine with a **Water Bucket**. Its built-in air-cooled condenser recycles most of its water; one bucket lasts for hours unless severely overheated.
4. **Scale the heat:** A bare furnace produces ~80 W of electricity through the turbine; add up to **4 Combustion Chambers** to reach ~270 W sustained.
5. **Wire the output:** Run **Low Voltage Cable** from the turbine's electrical port to your 48 V line and connect a **[Ground Cable](electricity.md#circuit-protection)** anywhere on the net for the 0 V return.

## Device numbers

| Device / Parameter | Value / Rating | Notes and Limits |
| :--- | :--- | :--- |
| **Stone Heat Furnace** | **1,000 W** base heat | ~800 W net into a boiler after shell losses. Burns solid vanilla fuel (burn time × **2.5**). ~30 s to kindle, ~180 s thermal lag. Goes out below 15% gain. |
| **Combustion Chamber slot** | **+500 W** per chamber | Max **4 chambers** = **3,000 W** total (~2.7 kW net). |
| **Thermal Insulation slot** | Halves heat loss | Consumes 1 insulation item whenever the furnace exceeds **520 °C**. |
| **Furnace failure limit** | **800 °C** | The set-point slider reaches 1000 °C; exceeding 800 °C burns the furnace and starts a fire (repair: 1 × Machine Block). |
| **48V Compact Steam Turbine** | **48 V**, **~270 W** sustained, **300 W** peak | **10% thermodynamic efficiency.** ~80 W on a bare furnace, ~270 W sustained (300 W brief surge) on a 4-chamber furnace. Idles at **~155 °C**; one water bucket lasts **~2.4 h** at no load. |
| **Wind Turbine** | **48 V** (57 V max), ~160 W at 10 m/s | 4 blocks tall. Scales by `min(y, 100)/100`. Needs a clear 15×5×5 air box (−7% per solid block past 3). Boosted in rain/thunder. Cannot fail. |
| **Water Turbine** | **48 V** (57 V max), **30 W** | Needs flowing water 1 block out and 1 block down from the front. Up to ~3× in rain (10 s lag). Cannot fail. |
| **Lamp Sockets** | **48 V** | Ships in wireless **Lamp Supply** mode; open its screen to switch to **Cable** for direct wiring. Suppresses monster spawns within **9 blocks** while lit (Endermen and Withers exempt). |

## Reading the gauges

* **`Short of heat` (on a regulated Heat Furnace):** Shown when the furnace has a Regulator installed, is burning at full fire, and still sits below its temperature set point. Either add Combustion Chambers or draw less heat.
* **High furnace temperature with low turbine power:** When electrical demand is light or disconnected, heat builds up. Without a Regulator item in the furnace's regulator slot, the furnace ignores its temperature slider and burns at its manual gain setting (see [regulators and control](steam.md#regulators-and-control)).
* **`Ambient: XX °C`:** Shown in expanded diagnostics on thermal devices. Devices cool towards local ambient (Plains 20 °C, Desert 50 °C, Snow 0 °C, Nether 90 °C; underground blends to `15 °C + 0.1 °C` per block of depth).

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
