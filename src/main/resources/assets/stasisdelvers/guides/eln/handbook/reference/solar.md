---
navigation:
  title: Solar Panels and MPPT Controllers
  parent: reference.md
  position: 14
  icon: eln:2x3_solar_panel
item_ids:
  - eln:small_solar_panel
  - eln:small_rotating_solar_panel
  - eln:2x3_solar_panel
  - eln:2x3_rotating_solar_panel
  - eln:solar_tracker
  - eln:mppt_charge_controller
  - eln:advanced_mppt_charge_controller
  - eln:cable_kit_1kv
---

# Solar Panels, MPPT Controllers and String Design

*Reference notes for [The Array on the Knoll](../diary/14-solar.md). Read the string rules before you lay a metre of cable.*

## The panels

| Panel | Open circuit, 10 °C full sun | Best point, 45 °C noon | Tilt |
|---|---:|---:|---|
| **Small Solar Panel** | 14.25 V | 65 W at 11.0 V | fixed, flat |
| **Small Rotating Solar Panel** | 14.25 V | 65 W at 11.0 V | 45° each way |
| **2x3 Solar Panel** | 114 V | 520 W at 87.7 V | fixed, flat |
| **2x3 Rotating Solar Panel** | 114 V | 520 W at 87.7 V | 22.5° each way |

* **Terminals:** floating **+** and **−**, neither grounded. Small panels put them on opposite sides of the foot; 2x3 panels put **+** on the main block and **−** one block over.
* **Tooltip:** best point on a hot noon, and the open-circuit voltage at 20 °C and at −20 °C.
* **Jade:** **Power** in watts and volts, **Best** for the current peak or *No light*, and **Panel temperature**. Sneak for **Sun angle**, **Panel angle** and **Ambient**, the air temperature.
* **Multimeter:** volts, amps and watts. Only Jade shows the best point.
* **Light:** full sun with the panel square to it. Rain halves it, and a thunderstorm halves it again. Glass and other blocks that let light through cost nothing; solid blocks between the panel and the sun dim it.

## The curve

A panel is not a battery. It gives about the same current whatever you ask, up to a knee, and then the current falls away to nothing at its **open-circuit voltage**. Power is volts times amps, so it has one **best point**, just below the knee.

![I-V and P-V curves of a 2x3 Solar Panel in full sun at -10, 10 and 45 °C, best points marked](solar-curves.png)

| 2x3 panel, full sun | −10 °C | 10 °C | 45 °C |
|---|---:|---:|---:|
| Open circuit | 121 V | 114 V | 102 V |
| Short-circuit current | 6.07 A | 6.13 A | 6.24 A |
| Best point | 634 W at 108 V | 593 W at 101 V | 520 W at 88 V |

* **Cold panels give more volts:** open-circuit voltage falls **0.35 % per kelvin**; current rises 0.05 % per kelvin. A cold panel makes more power, and more voltage than you planned for.
* **Weak light:** current scales with light, while voltage barely drops—quarter sun still gives over 90 % of open-circuit voltage.
* **Straight onto a battery:** acts as a current source near short-circuit current while the battery sits well below the best point. A 2x3 on a 48 V bank pushes about **300 W**, three fifths of its best, and keeps pushing into a full bank. A battery above the best point draws little.
* **Bypass diode:** below 0 V a panel conducts backwards through its bypass, so a shaded panel in a series string sits near 0 V and the sunny ones carry on.
* **Driven backwards hard:** a battery wired backwards across a panel overheats it; it **burns at 150 °C**. A reversed 48 V battery will burn a Small Solar Panel.

## Panel temperature

* Full sun heats a panel about **25 K** above air temperature under load, and about **30 K** unloaded, with a **60 s** thermal time constant.
* Rain cools it up to 1.6 times faster, wind up to 1.5 times.
* Air temperature comes from biome and altitude, not time of day: about 20 °C on plains, 0 °C on snowy plains, 50 °C in a desert, −17.5 °C on jagged peaks. Sneak at a panel, or at any EA device with a temperature of its own, and Jade shows it as **Ambient**. The MPPT controller has none.
* So the **coldest a panel gets is the air**, at night. The highest voltage comes when strong light finds a panel that hasn't warmed yet and nothing is drawing from it.

## Trackers

Rotating panels tilt east to west. Right-click one for a **Panel angle** slider, or slot a **Solar Tracker** for *Auto-tracking* within its tilt limit. The tracker needs no power. Captured light is the cosine of the angle between panel and sun:

| Sun from overhead | Flat panel | Small Rotating + Tracker | 2x3 Rotating + Tracker |
|---|---:|---:|---:|
| 30° | 87 % | 100 % | 99 % |
| 45° | 71 % | 100 % | 92 % |
| 60° | 50 % | 97 % | 79 % |
| 75° | 26 % | 87 % | 61 % |

The fixed panels lie flat and take no tracker.

## MPPT charge controllers

A wall-mounted step-down converter between a panel string and a battery. It holds the panels at their best point and the battery at its charge voltage.

| | **MPPT Charge Controller** | **Advanced MPPT Charge Controller** |
|---|---|---|
| Input rating, open circuit | **350 V** | **700 V** |
| Rated power | 2 kW | 8 kW |
| Efficiency | 94 % | 97 % |
| Tracker | perturb and observe: a step every second, hunts round the peak, follows changing light slowly | incremental conductance: sits on the peak, follows changing light quickly |
| Stripe | orange | gold |

**Terminals**, facing it: **top** panel +, **left** panel −, **bottom** battery +, **right** battery −. The + caps are red, the − caps blue.

**Screen:**
* **Charge voltage:** slider or typed, 5 V up to the input rating. Starts at **57.6 V**, the absorption voltage for a 48 V lead-acid bank; see [batteries](batteries.md#voltage-and-charge).
* **Max charge current:** typed, 0.5 to 400 A. Starts at **5 A**, about a 250 W block's worth on 48 V. **Set it for your bank.**
* Charge voltage, max current, and rated power are all ceilings. When any of them binds, the controller walks the panels **up** their curve towards open circuit.

**States**, on screen and in Jade:

| State | Meaning |
|---|---|
| Tracking | On the peak. |
| At charge voltage | The battery is at the charge voltage. |
| At charge current | Held at the charge current. |
| At rated power | Held at its rating. |
| No input | No light, or nothing on the panel side. |
| Battery above charge voltage | Nothing flows: bank voltage exceeds the setting. Check cell count and charge voltage. |
| Panels below battery voltage | Nothing flows: it only steps down. Put more panels in the string. |
| No battery | Lit panels, nothing on the battery side. |

The display glows while it converts. Jade also shows panel and battery watts at volts; sneak for the settings.

* **Over its input rating it burns**, with no 1.3× margin, sooner the further over: a volt over takes a minute or more, 10 V over several seconds to half a minute, 50 V over a few seconds. It measures across its panel terminals, so whenever output is held back by a full bank, current limit, or rated power, your string sits near its **open-circuit** voltage.
* **Wired backwards:** nothing flows.

![A string of three 2x3 panels in series wired to an Advanced MPPT controller's panel terminals, and a 48 V battery on its battery terminals](solar-wiring.png)

## String design

Panels in series add voltages. Size a string for **open circuit in full sun at air temperature**, before sunlight warms the panels:

`cold open-circuit voltage × panels in string` must stay under both the controller's input rating and every cable's trip voltage, which is 1.3× its tier.

Cable insulation counts volts **to ground**. With a Ground Cable on the string's −, the + end stands at the full string voltage. Left ungrounded, the panels and the controller's panel side float, and a string's ends usually sit about half its voltage either side of ground. Nothing holds them there, though: a ground anywhere on the string, from a Ground Cable or a fault, puts the full voltage on one end. **Rate every cable for the full string.** The controller counts volts across its panel terminals.

Maximum 2x3 panels in one series string:

| 2x3 panel at | Open circuit | 230 V cable, 299 V trip | MPPT, 350 V | 400 V cable, 520 V trip | Advanced MPPT, 700 V | 1 kV cable, 1.3 kV trip |
|---|---:|---:|---:|---:|---:|---:|
| −20 °C | 124.7 V | 2 | 2 | 4 | 5 | 10 |
| −10 °C | 121.1 V | 2 | 2 | 4 | 5 | 10 |
| 0 °C | 117.6 V | 2 | 2 | 4 | 5 | 11 |
| 10 °C | 114.0 V | 2 | 3 | 4 | 6 | 11 |
| 20 °C | 110.4 V | 2 | 3 | 4 | 6 | 11 |

* **Two 2x3 panels** a string for the MPPT Charge Controller and **five** for the Advanced one stand any cold. The −20 °C row holds for the highest peaks too, which reach about −25 °C.
* Five in a string is over 520 V when cold: it needs the **1 kV Cable**.
* More power: wire strings in parallel to add current without adding volts, up to the controller's rating, then add controllers.
* **Parallel strings must match.** They all sit at one voltage. A shorter string beside a longer one gives little, or nothing once the voltage passes its open circuit. That does it no harm: above open circuit a panel takes no current.
* Small panels reach about 15.6 V open circuit at −20 °C: up to 22 in a string on a 350 V controller.

### The 1 kV cable

Its own tier, between 400 V and 11 kV, made for panel strings. The hand-made **1 kV Cable Kit** lays **1.5 mm²** copper rated for 13 A; draw thicker gauges on the **230 V Wire Drawing Machine**. It **trips at 1.3 kV** and wears a red-and-black twisted jacket.

## The field sun

* Panels, light sensors and streetlights read the sun **where they stand**. Inside a tower's field that is the **field's own clock**, not the world's: the field's day is the day the panels see.
* A new field's clock starts at sunset. It then runs at twice the field's rate while it is behind the world's time and half while it is ahead, until the two agree.
* Everyone inside a field sleeping moves that field's clock to morning, and its panels get morning sun while the world's clock still says night.
* In stopped land the panel is frozen with everything else; its sun stands at the grey's sunset.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
