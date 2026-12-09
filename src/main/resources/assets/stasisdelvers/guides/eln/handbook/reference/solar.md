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

| Panel | Open circuit at 10 °C, full sun | Best point on a hot noon (45 °C panel) | Turns |
|---|---:|---:|---|
| **Small Solar Panel** | 14.25 V | 65 W at 11.0 V | no: lies flat |
| **Small Rotating Solar Panel** | 14.25 V | 65 W at 11.0 V | 45° each way |
| **2x3 Solar Panel** | 114 V | 520 W at 87.7 V | no: lies flat |
| **2x3 Rotating Solar Panel** | 114 V | 520 W at 87.7 V | 22.5° each way |

* **Terminals:** a panel floats: it has a **+** and a **−** and neither is grounded. A small panel has them at its foot on two opposite sides. A 2x3 has its **+** on the main block and its **−** on its own terminal one block over.
* **Tooltip:** best point on a hot noon, and the open-circuit voltage at 20 °C and at −20 °C.
* **Jade:** **Power** (watts at volts), **Best** (the best point of the curve right now, or *No light*), **Panel temperature**. Sneak for **Sun angle** and **Panel angle**.
* **Light:** full sun with the panel square to it. Rain halves it, a thunderstorm halves it again, and every block between the panel and the sun takes its share.

## The curve

A panel is not a battery. It gives about the same current whatever you ask, up to a knee, and then the current falls away to nothing at its **open-circuit voltage**. Power is volts times amps, so it has one **best point**, just below the knee.

![I-V and P-V curves of a 2x3 Solar Panel in full sun at -10, 10 and 45 °C, best points marked](solar-curves.png)

| 2x3 panel, full sun | −10 °C | 10 °C | 45 °C |
|---|---:|---:|---:|
| Open circuit | 121 V | 114 V | 102 V |
| Short-circuit current | 6.07 A | 6.13 A | 6.24 A |
| Best point | 634 W at 108 V | 593 W at 101 V | 520 W at 88 V |

* **Cold panels give more volts:** open-circuit voltage falls **0.35 % per kelvin**; current rises 0.05 % per kelvin. A cold panel makes more power, and more voltage than you planned for.
* **Weak light:** current falls in proportion to the light; voltage hardly falls (a quarter of the sun still gives over 90 % of the open-circuit voltage).
* **Straight onto a battery:** the panel is a current source: about its short-circuit current, as long as the battery sits well under the best point. A 2x3 on a 48 V bank gives about **300 W**, three fifths of its best, and it never stops pushing when the bank is full. A battery above the best point gets little.
* **Bypass diode:** below 0 V a panel conducts backwards through its bypass, so a shaded panel in a series string sits near 0 V and the sunny ones carry on.
* **Driven backwards hard** (a battery wired the wrong way round across it) it overheats and **burns at 150 °C**. A Small Solar Panel does on a reversed 48 V battery.

## Panel temperature

* Sunlight heats a panel to about **25 K over the air** at full sun while it delivers its rating, and about **30 K** when nothing takes its power. It takes about a minute (60 s time constant) to warm or cool.
* Rain cools it up to 1.6 times faster, wind up to 1.5 times.
* The air is the biome's: about 20 °C on plains, 0 °C on snowy plains, 50 °C in a desert, −17.5 °C on jagged peaks, cooler higher up. It doesn't change with the time of day. Sneak at a device to read it in Jade.
* So the **coldest a panel gets is the air**, at night. The highest voltage comes when strong light finds a panel that hasn't warmed yet and nothing is drawing from it.

## Trackers

The rotating panels turn east to west. Open one (right-click) for a **Panel angle** slider, or put a **Solar Tracker** in its slot and it follows the sun (*Auto-tracking*) as far as it turns. Light on a panel is the cosine of the angle between it and the sun:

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
| Input rating (open-circuit volts count) | **350 V** | **700 V** |
| Rated power | 2 kW | 8 kW |
| Efficiency | 94 % | 97 % |
| Tracker | perturb and observe: a step every second, hunts round the peak, follows changing light slowly | incremental conductance: sits on the peak, follows changing light quickly |
| Stripe | orange | gold |

**Terminals**, facing it: **top** panel +, **left** panel −, **bottom** battery +, **right** battery −. The + caps are red, the − caps blue.

**Screen:**
* **Charge voltage:** slider or typed, 5 V up to the input rating. Starts at **57.6 V**, a 48 V lead-acid bank's absorption voltage (see [batteries](batteries.md#voltage-and-charge)).
* **Max charge current:** typed, 0.5 to 400 A. Starts at **5 A**, about a 250 W block's worth on 48 V. **Set it for your bank.**
* Both are limits inside the converter, with the rated power. When one holds, it moves the panels **up** their curve, toward open circuit.

**States** (screen and Jade):

| State | Meaning |
|---|---|
| Tracking | On the peak. |
| At charge voltage | The battery is at the charge voltage. |
| At charge current | Held at the charge current. |
| At rated power | Held at its rating. |
| No input | No light, or nothing on the panel side. |
| Battery above charge voltage | Nothing flows: the bank stands above the setting (more cells than it is set for?). |
| Panels below battery voltage | Nothing flows: it only steps down. Put more panels in the string. |
| No battery | Lit panels, nothing on the battery side. |

The display glows while it converts. Jade also shows panel and battery watts at volts; sneak for the settings.

* **Over its input rating it burns**, with no 1.3× margin: in seconds just over, sooner the further over. The voltage across its panel terminals counts, so whenever it isn't drawing (bank full, current limit, rated power) your string sits near its **open-circuit** voltage.
* **Wired backwards** nothing flows.

![A string of three 2x3 panels in series wired to an Advanced MPPT controller's panel terminals, and a 48 V bank of four blocks on its battery terminals](solar-wiring.png)

## String design

Panels in series add their voltages. Rate a string on its **coldest panel in full sun** (the air temperature where it stands, no sun warming), open circuit:

`open-circuit voltage of a cold panel × panels in the string` must stay under **both** the controller's input rating **and** the trip voltage of every cable in the string (1.3× its tier).

A cable's insulation counts its volts **to ground**. Ground one end of a string (a Ground Cable on its −) and the other end stands at the whole string's voltage, so rate every cable on the full string. The controller counts the volts across its panel terminals.

| 2x3 panel at | Open circuit | 230 V cable (trips 299 V) | MPPT (350 V) | 400 V cable (trips 520 V) | Advanced MPPT (700 V) | 1 kV cable (trips 1.3 kV) |
|---|---:|---:|---:|---:|---:|---:|
| −20 °C | 124.7 V | 2 | 2 | 4 | 5 | 10 |
| −10 °C | 121.1 V | 2 | 2 | 4 | 5 | 10 |
| 0 °C | 117.6 V | 2 | 2 | 4 | 5 | 11 |
| 10 °C | 114.0 V | 2 | 3 | 4 | 6 | 11 |
| 20 °C | 110.4 V | 2 | 3 | 4 | 6 | 11 |

* **Two 2x3 panels** a string for the MPPT Charge Controller and **five** for the Advanced one stand any cold.
* Five in a string is over 520 V when cold: it needs the **1 kV Cable**.
* More power: strings in parallel (they add current, not volts) up to the controller's rating, then more controllers.
* Small panels open at about 15.6 V when cold (−20 °C): up to 22 in a string on 350 V.

### The 1 kV cable

Its own tier, between 400 V and 11 kV, made for panel strings. The **1kV Cable Kit** lays **1.5 mm²** copper (13 A) as hand-made, thicker from the 230 V wire drawing machine. It **trips at 1.3 kV**. Its jacket is a red and black twist.

## The field sun

* Panels, light sensors and streetlights read the sun **where they stand**. Inside a tower's field that is the **field's own clock**, not the world's: the field's day is the day the panels see.
* A new field's clock starts at sunset. It then runs at twice the field's rate while it is behind the world's time and half while it is ahead, until the two agree.
* Everyone inside a field sleeping moves that field's clock to morning, and its panels get morning sun while the world outside is still dark.
* In stopped land the panel is frozen with everything else; its sun stands at the grey's sunset.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
