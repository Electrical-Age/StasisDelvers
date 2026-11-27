---
navigation:
  title: The Pot Still
  parent: reference.md
  position: 7
  icon: eln:still_pot
item_ids:
  - eln:still_pot
  - eln:condenser_coil
  - eln:pipe_breather_valve
---

# The Pot Still

*Reference notes for distilling crude oil into fuels, one batch at a time: the pot, the coil, the breathers, a sensible
batch and the ways a still punishes you.*

![A finished pot still: the pot on its furnace, the coil with two active dissipators, a receiver with its breather](pot-still.png)

## The idea

Crude is a mix. Heat it slowly and the light parts boil first: gasoline, then diesel, then the heavy cut, until only
residue is left. A pot still boils one charge of crude, condenses what comes off, and you send each cut to its own
tank as the pot gets hotter. The pot's temperature tells you which cut is coming over.

Clean cuts matter. Engines lose power on fuel that boils outside their window, foul on dirty fuel and choke on very
dirty fuel (see *Fuel quality* below).

## The parts

### Still Pot (2 × 2 × 2)

A copper kettle. It holds **32 B**; fill it with up to **24 B of crude** (buckets and a piped fill stop there). The rest
is headspace for the boil.

* **Heat:** one heat face, **back, low, right**. A Fuel Heat Furnace, an electric heater or a thermal cable goes there.
* **Vapour out:** top, rear left. Pipe it to the coil.
* **Temperature signal:** front, low left: **1 V per 100 °C** of the liquid.
* **Bottoms drain:** front, low right, at the floor; it drains the pot completely. Drain residue **hot**: cold residue
  barely moves.
* **Fill:** low on the rear left side. **Steam sparge:** low on the rear right side. Both are one-way.
* **Safety valve** on the crown: relieves at **0.5 bar** over the air outside, bursts past **2 bar**.

Jade shows pressure, temperature, the liquid ("N B, % full"), what is boiling now ("mostly gasoline") and the contents,
and warns: **Boiling over**, **Only residue left**, **Under vacuum**, **Relieving: outlet blocked**.

### Condenser Coil (1 × 1 × 2)

Vapour in at the **top**; gas out **front, high**; liquid out at the **bottom** or **front, low**.

Cool its back and sides with thermal dissipators. **Two powered active dissipators** handle about **3.5 kW**, enough for a
sensible batch. One passive dissipator takes about 8 W per kelvin: not enough. When it can't keep up, Jade says
**Vapour escaping, add cooling**.

### Pipe Breather Valve

A pipe valve that lets gas out and air in at outside pressure, and never lets liquid through. Put one on **every
receiver** (a top stub) and on the **coil's gas outlet**.

Natural gas leaves through it too. To keep the gas, pipe the gas outlet to a flare or a gas tank instead.

### Receivers

Ordinary tanks, fed at their low flange or top, each with a breather. Control valves on the coil's liquid line pick which
receiver gets the flow.

## Building it

```
   [furnace]  heat face (back, low, right)
       |
   [ STILL POT ] --vapour (top rear)--> [ COIL ] --gas--> breather (or flare)
       |  drain (front low)               |  liquid
       v                                  +--[valve A]--> [gasoline tank]+breather
   residue (drain hot)                    +--[valve B]--> [diesel tank]  +breather
                                          +--[valve C]--> [heavy tank]   +breather
```

* Run the vapour line **level or falling** to the coil inlet. A line that rises above the inlet traps liquid.
* Keep the layout lean: every extra pipe run or valve costs the server about 0.3 ms a step while a batch runs. Put the
  breathers on the feed lines rather than adding stubs.

## A sensible batch

From GameTests (16-24 B crude, 3-5 kW of heat):

| Pot temperature | Send it to | What you get |
|---|---|---|
| up to ~455 K (182 °C) | gasoline receiver | 97 %+ gasoline |
| ~455-550 K (182-277 °C) | diesel receiver | ~90 % diesel |
| ~550-640 K (277-367 °C) | heavy receiver | the heavy cut |
| ~700 K (427 °C) | stop the heat | residue stays in the pot: drain it hot |

Run the gasoline heart through the still a second time for **99.9 %**.

**Automate it:** the pot's temperature signal into op-amp comparators, one per cut, driving the control valves. At 1 V
per 100 °C the switch points are about 1.8 V, 2.8 V and 3.7 V.

## What a still punishes

* **Too much heat.** On a 760 K thermostat, 10 kW or more **boils over**: liquid and residue are carried into the
  distillate. That fuel fouls engines; a 25 kW overfire's fuel chokes a Fuel Generator. Turn the burner down.
* **Refilling a hot pot.** A fresh charge into a shell at ~700 K boils over at once. Let it cool between batches.
* **Running dry under heat.** With only residue left the pot climbs past 1000 K, and its watchdog breaks it at 850 K.
  Stop at ~700 K, or use a thermostat.
* **A rising vapour line.** It traps liquid before the coil.
* **A receiver without a breather.** It pushes back: a hot drain stalls, and a vacuum traps product in the coil.
* **All valves shut.** The coil floods, and the pot relieves through its safety valve (Jade: **Relieving: outlet
  blocked**) with a jet and a whistle, holding about 1.5 bar.

## Fuel quality

| Engine | Clean fuel | Dirty fuel |
|---|---|---|
| Gas turbine | full power on gasoline to heavy oil (about 330-720 K); 2 % less power per 1 % of its fuel outside that | fouls on dirty fuel, chokes only past coking 0.18 |
| Fuel Generator | full power on fuel boiling at 330-400 K; 2 % less power per 1 % of its fuel boiling outside that | chokes past coking 0.05: piston engines can't run heavy oil |

Pipes and tanks show a liquid's viscosity in Jade: thick oil explains itself.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
