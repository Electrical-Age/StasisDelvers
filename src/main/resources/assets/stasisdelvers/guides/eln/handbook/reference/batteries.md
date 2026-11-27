---
navigation:
  title: Batteries
  parent: reference.md
  position: 3
  icon: eln:cost_oriented_battery
item_ids:
  - eln:cost_oriented_battery
  - eln:capacity_oriented_battery
  - eln:current_oriented_battery
  - eln:voltage_oriented_battery
  - eln:life_oriented_battery
  - eln:single_use_battery
  - eln:overvoltage_protection
  - eln:overheating_protection
  - eln:weak_50v_battery_charger
  - eln:50v_battery_charger
  - eln:200v_battery_charger
  - eln:portable_battery
  - eln:portable_battery_pack
---

# Batteries

*For the cellar bank build and the physics in plain English, see [Keeping It: The Bank in the Cellar](../diary/05-batteries.md).*

## Battery Blocks

| Block | Voltage | Rated power | Energy | Time at rated power | Recipe | Notes |
|---|---:|---:|---:|---:|---|---|
| **Cost Oriented Battery** | 48 V | 250 W | 60 kJ | 4 min | 2 Copper Cable over 6 lead ingots | Base block for all rechargeable upgrades |
| **Capacity Oriented Battery** | **12 V** | 125 W | 240 kJ | 32 min | 8 lead ingots around a Cost Oriented | Wire 4 in series for a 48 V bank: 500 W, 960 kJ |
| **Current Oriented Battery** | 48 V | 1000 W | 40 kJ | 40 s | 8 copper ingots around a Cost Oriented | High draw, short duration |
| **Voltage Oriented Battery** | 230 V | 250 W | 60 kJ | 4 min | 8 iron ingots around a Cost Oriented | High-voltage bus storage |
| **Life Oriented Battery** | 48 V | 250 W | 60 kJ | 4 min | 4 gold ingots around a Cost Oriented | Wears 8× slower |
| **Single-use Battery** | 48 V | 500 W | 120 kJ | 4 min | Coal or charcoal and copper ingots | Cannot be recharged; charging only heats it |

- **Peak output**: maximum power is **1.2× rated power**.
- **Starting charge**: newly crafted rechargeable blocks start half charged.
- **Terminals and grounding**: plus and minus sit at the bottom edge of two opposite side faces. Unlike turbines, a battery's minus floats — connect it to a **Ground Cable**.
- **Series strings**: wire plus of one block to minus of the next, and ground only the bottom minus of the string. Nothing in the mod runs on 12 V; always place **Capacity Oriented Battery** blocks in series of four for a 48 V string. A single 12 V block on a 48 V line burns immediately.
- **Moving and repair**: mining a battery preserves its charge and wear. Right-click a burnt battery with a battery of the same type to repair it.

## Voltage and Charge

Batteries follow a lead-acid curve built from 2 V cells — 24 cells for a 48 V block. A battery only charges when the supply voltage sits above its own resting voltage.

| State | 48 V block | Per cell | Multiple of nominal | Behaviour |
|---|---:|---:|---:|---|
| Empty, below 10 % | collapses to 0 V | — | — | Voltage drops out |
| 10 % charge | ~46.8 V | ~1.95 V | 0.975× | Near bottom of usable range |
| ~33 % charge | 48.0 V | 2.00 V | 1.00× | Resting nominal; where a loaded 48 V bus stalls |
| ~82 % charge | 50.4 V | 2.10 V | 1.05× | Matches a compact steam turbine at idle |
| 92 % charge | ~51.0 V | ~2.13 V | 1.06× | Curve rises steeply above this point |
| **Float** (~97 %) | **54.0 V** | **2.25 V** | **1.125×** | Settles near 97 %, draws nothing, safe indefinitely |
| **Absorption** (100 %) | **57.6 V** | **2.40 V** | **1.20×** | Reaches 100 %, current tapers to zero |
| **Gassing** | > 57.6 V | > 2.40 V | > 1.20× | Small current turns to heat and wear; ~0.13 A / ~8 W at 60 V; burns if held much past ~65 V |
| **Instant burn** | **67 V** | 2.80 V | **1.40×** | Burns immediately |

*Changed in November 2026: older builds read 48 V at 40 % charge and caught fire on overcharge at 62.4 V.*

## Charging a 48 V Bank

On a plain 48 V bus, a loaded compact steam turbine holds ~47.7 V, leaving a bank stuck around a third charged. With all loads off, the turbine idles at 50.4 V and reaches only ~82 %.

To float-charge a 48 V bank at 54 V, step the line voltage up by **9:8** with a **Transformer (DC-DC)** — see [the transformer reference](transformer.md).

**Example 9:8 winding on a Cheap Ferromagnetic Core**
- Core limits: 4 V per turn max, window 150 turns·mm².
- **Primary** on the left: 16 turns of 2.5 mm² wire — 48 V side.
- **Secondary** on the right: 18 turns of 2.5 mm² wire — 54 V bank side.
- Operating point: 3 V per turn, window 85 turns·mm².

**Two-way caveat**: a transformer conducts in both directions. When the generator stops, the bank feeds the line back through the transformer at **8/9** of its own voltage. A resting full bank near 51 V supplies roughly 45 V to the 48 V bus.

## Wear and Heat

### Wear
Wear is shown as **Life** in Jade and the item tooltip. Life is never restored, and lost Life reduces total energy capacity proportionally, down to a floor of **10 %**.

- **Current**: wear scales with the square of current over rated current. At rated current, a battery loses half its Life in ~20 hours; at twice rated current it wears 4× faster. Charging wears the battery just as much as discharging.
- **Temperature**: above 30 °C, wear doubles every 10 °C, up to **16×**.
- **Deep discharge**: running near empty increases wear by up to **4×**.
- **Life Oriented Battery**: wears **8× slower** than standard blocks.

### Heat
Batteries heat with current and settle around **60 °C** at rated current. At **80 °C** the block burns and sets fire to nearby blocks.

Devices cool towards the local biome ambient temperature — sneak while looking at a block to read ambient temperature in Jade. Hot biomes leave less thermal margin before throttling or burning.

## Protection Chips

Protection chips craft four per recipe and fit into the chip slots in a battery block's screen.

- **Overvoltage Protection** — Electrical Probe Chip + Cheap Chip + redstone:
  - Halts charging when full and resumes below 98 %.
  - Low-voltage disconnect blocks discharge below 10 % energy and reconnects above 15 %; charging still enters while disconnected.
- **Overheating Protection** — Thermal Probe Chip + Cheap Chip + redstone:
  - Caps charging to rated current, tapering down as the battery warms.
  - Disconnects the battery at **56 °C** and reconnects below **45 °C**.

## Gauges, Jade, and the Signal Processor

- **Jade**: displays **Charge** as a share of energy, **Energy**, and **Life**. Sneak to see local ambient temperature.
- **Battery screen**: displays Life, Energy as `x/y J`, current power in or out against rated power, and time to empty or full.
- **Protection status in Jade**:
  - `limiting charge to X A` — Overheating Protection is capping charge current to keep temperature down.
  - `cut: too hot` — Overheating Protection disconnected the block at 56 °C; waits until under 45 °C.
  - `cut: full (overvoltage)` — Overvoltage Protection stopped charging at 100 %; resumes under 98 %.
  - `low-voltage disconnect: charging only` — Overvoltage Protection blocked discharge under 10 %; resumes over 15 %.
- **Signal Processor**: `batteryCharge(u)` converts per-unit voltage — where `1.0` equals nominal — into estimated charge share. For a 48 V bank, read the bank with an **Electrical Probe** configured to **38.4–57.6 V** and evaluate `batteryCharge(0.8+0.4*A)`. Because the function assumes the resting voltage curve, it reads high while charging; treat the result as approximate.

## Battery Chargers and Portable Batteries

Battery chargers charge **items only** — portable batteries, Electrical Age tools, and the battery belt. They do not charge battery blocks.

| Item | Specs |
|---|---|
| **Weak 48V Battery Charger** | 48 V, 200 W |
| **48V Battery Charger** | 48 V, 400 W |
| **230V Battery Charger** | 230 V, 1000 W |
| **Portable Battery** | 40 kJ |
| **Portable Battery Pack** | 120 kJ — crafted from 3 Portable Batteries |

## Troubleshooting

- **Battery burns the instant you connect it**: voltage reached 1.4× nominal — 67 V on a 48 V block, or a 12 V Capacity Oriented block placed alone on a 48 V line. Wire Capacity Oriented blocks four in series. Right-click the burnt block with a matching battery to repair it.
- **Bank stalls around 33 % or ~82 % charge**: bus voltage matches the bank's resting voltage. Step charging voltage up toward 54 V float with a 9:8 Transformer (DC-DC).
- **Battery neither charges nor discharges**: its minus terminal floats; tie it to a Ground Cable. In a series string ground only the bottom minus: a Ground Cable anywhere else shorts the blocks below it.
- **Battery heats up without gaining charge**: you are trying to charge a Single-use Battery, or holding a full bank above 57.6 V in the gassing region.
- **Battery catches fire during heavy use**: current exceeds rated power, or hot biome ambient pushed it to 80 °C. Lower the load, install an Overheating Protection chip, or move the bank to a cooler biome.
- **Jade reads `low-voltage disconnect: charging only`**: Overvoltage Protection cut discharge below 10 %. Recharge above 15 % to restore output.
- **Jade reads `cut: too hot`**: Overheating Protection tripped at 56 °C. Wait for the block to cool below 45 °C and reduce load or charging current.
- **Jade reads `cut: full (overvoltage)`**: normal behaviour; Overvoltage Protection halted charging at 100 % and will resume under 98 %.
- **Lamps dim when the generator stops**: the bank is feeding back through a 9:8 transformer at 8/9 voltage — roughly 45 V from a 51 V bank.
- **Bank holds less energy than it used to**: Life wore down from high current, heat over 30 °C, or running flat. Life cannot be repaired; replace worn blocks, fit protection chips, or switch to Life Oriented blocks.
- **Signal Processor reads higher charge than Jade while charging**: `batteryCharge(u)` maps resting voltage, and charging raises terminal voltage. Check the reading at rest or pad your thresholds.
- **Battery Charger ignores a battery block**: chargers only charge handheld items. Charge battery blocks directly from a voltage bus.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
