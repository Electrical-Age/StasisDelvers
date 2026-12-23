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
  - eln:pipe_control_valve
---

# The Pot Still

*Reference notes for distilling crude oil into fuels, one batch at a time: the parts, the build, a batch from fill to
drain, steam, automation and what goes wrong.*

![A pot still: the Still Pot on a stone base, the Condenser Coil behind it, a receiver tank below](pot-still.png)

## The idea

Crude Oil is a mix. Heat it slowly and the light parts boil off first: Gasoline (boils at 97 °C), then Diesel (257 °C),
then Heavy Oil (427 °C). Residue never boils and stays in the pot. The Still Pot boils one charge, the Condenser Coil
turns the vapour back into liquid, and you send that liquid to a different tank as the pot gets hotter. Each tankful is
a **cut**. The pot's temperature tells you which cut is coming over.

## The parts

### Still Pot (2 × 2 × 2)

It holds 32 B. A charge is at most **24 B**; the rest is room for the boil.

The **front** is the side with the thermometer dial and the sight glass. Left and right below are as you face it. The
pot grows right, back and up from the block you place.

| Port | Where | What it does |
|---|---|---|
| Temperature signal | front, at the floor, left: a small plate | **1 V per 100 °C** of the liquid, up to 5 V |
| Drain | front, low, right: the flange with the handwheel | empties the pot completely; the handwheel is not a valve |
| Fill | left side, low, rear block | piped fill; one-way; a float shuts it at 24 B |
| Steam inlet | right side, low, rear block | steam in, for the heavy cut; one-way |
| Vapour out | top, rear left: the flange on the swan neck | to the coil |
| Heat face | back, low, right block: the copper plate | the only place heat goes in |
| Relief port | top, front right | the built-in safety valve's outlet: pipe it to a flare or a tank, or it vents to the air |

Buckets go in on the block you placed (front, bottom, left) and also stop at 24 B.

Jade shows **Temperature**, **Boiling now** ("mostly gasoline (97 %)") and **Liquid** ("12.0 B, 38 %"). Sneak for
**Pressure**, **Shell** (the metal's temperature), **Contents**, **Viscosity** and **Signal**. Pressures in Jade are
absolute: a pot at rest reads **1.01 bar**. The sight glass shows the real level, one colour per layer.

### Condenser Coil (1 × 1 × 2)

| Port | Where |
|---|---|
| Vapour in | top |
| Gas out | front, high |
| Liquid out | underside, or front, low |
| Cooling | back and both sides, both blocks |

Put thermal dissipators against the cooling faces. Two powered **230 V Active Thermal Dissipators** are enough for the
batch below. One Small Passive Thermal Dissipator takes about 8 W/K: not enough. The coil may stand on a pipe.
Jade shows **Temperature** (in → out) and **Condensing** (g/s). Over 60 °C it adds **Warning: Vapour escaping**.

### Pipe Breather Valve

It lets gas out and air in at the outside air's pressure, and never passes liquid. Without one a tank that fills
pushes back with its own air, and a tank that cools pulls a vacuum.

* **On a tank:** click the valve on the tank's **top face**. It builds a half-block pipe stub on the tank's top port with
  the valve on it. This takes half a block of pipe from a pipe kit in your inventory: an Iron Pipe Kit for an Iron
  Tank.
* **On a pipe:** click it on a straight stretch, or on a pipe end that points up.

Fit one on **every receiver**, on the **drain tank**, and on a short pipe from the coil's **gas outlet**. Natural gas
from the crude leaves at the gas outlet and is lost.

### Receivers and valves

Receivers are Iron Tanks (12 B each). The breather takes the top port, so feed each tank at a **low side flange**. One
valve per receiver, on its feed line, close to the coil:

* **Pipe Valve:** right-click to open or shut. Enough to run a batch by hand.
* **Pipe Control Valve:** opens with a signal, 0 V shut to 5 V open. Lay a Signal Cable to the pin on its actuator. A new valve points its pin towards you where it has room, else towards a surface a cable can reach (down first); the wrench turns it.

**Keep exactly one receiver valve open at a time.**

## Building it

What connects to what:

* **Pot, vapour out** → vapour line → **coil, top**.
* **Coil, gas out** → a short pipe with a breather.
* **Coil, liquid out** → one branch per receiver, a valve on each: Gasoline, slop, Diesel, heavy cut.
* **Pot, heat face** ← the furnace.
* **Pot, drain** → a Pipe Valve → the drain tank.

1. Stand the pot and the coil on the same level, **one block higher than the tanks**. Liquid runs down by gravity.
2. Lay the vapour line from the pot's top flange straight across and down into the coil's top. It must not rise higher
   than it needs to: liquid trapped in a high loop blocks the vapour.
3. Put a **Fuel Heat Furnace** with its back against the heat face. Give it a **Medium Fuel Burner** (5 kW), or a Big
   Fuel Burner (10 kW) to run at half throttle.
4. Pipe the coil's liquid outlet down to the receivers, a valve on each branch.
5. Pipe the drain down to a drain tank through a **Pipe Valve**, shut. An open drain line empties the pot. Thick oil
   wants a wide pipe, such as XL alloy pipe.
6. Fit the breathers.
7. Keep the plumbing short. Every extra pipe run holds back liquid and blurs the cuts.

## A batch, start to finish

1. **Check.** Drain valve shut. Gasoline valve open, the other receiver valves shut. Dissipators powered.
2. **Fill** with up to 24 B of Crude Oil: by pipe at the fill port, or by bucket.
3. **Light.** In the furnace screen set **Furnace: On** and **Throttle** to 100 % with a Medium burner, or 50 % with a
   Big one. Do not run a Big burner flat out.
4. **Wait.** Nothing comes over for the first few minutes. Then Jade says **Boiling now: mostly gasoline** and the
   Gasoline tank's glass starts to rise.
5. **Switch receivers** as the pot's temperature passes each line of the table: open the next valve, shut the last.
6. **Stop at 427 °C.** Set **Furnace: Off**. Do not wait for **Only residue left**.
7. **Drain while hot.** Open the drain valve. About 10 B runs out: two thirds Heavy Oil, one third Residue. At 250 °C it
   drains in seconds. Cold, it hardly moves, and Jade's Viscosity line says "heat or dilute".
8. **Cool** before the next charge. A fresh charge on a shell still near 427 °C boils over at once. A shell at
   170 °C takes a charge cleanly; an empty pot takes about 20 minutes to cool that far.

| Pot temperature | Signal | Receiver | From 24 B of crude |
|---|---|---|---|
| up to 182 °C | under 1.82 V | Gasoline | about 5 B, 97 % Gasoline |
| 182-277 °C | 1.82-2.77 V | slop | about 2 B, Gasoline and Diesel mixed |
| 277-367 °C | 2.77-3.67 V | Diesel | about 5 B, 90 % Diesel |
| 367-427 °C | 3.67-4.27 V | heavy cut | about 2 B, half Heavy Oil, half Diesel |
| 427 °C | 4.27 V | stop | about 10 B left in the pot |

The temperatures are the pot's, not the vapour's. The pot runs hotter than what is boiling off, because what is left
in it is still a mix: Gasoline boils at 97 °C by itself, but it keeps coming over until the pot reads 182 °C. **Slop**
is the mixed cut between two fuels. Keep it apart, and put it back in with the next charge.

A batch takes about 9 minutes at 5 kW and about 26 minutes at 2 kW. The cuts come out the same either way.

With a regulator in the furnace (an On/Off Regulator or an Analogue Regulator) the Throttle slider is replaced by a
**Set point**, which keeps the furnace from overheating the pot if you forget it.

### A purer Gasoline

Distil the Gasoline cut again. Charge a cool, empty pot with it and heat at 3 kW (a Medium burner at 60 %). Collect in one tank until the pot
reads **112 °C**, then switch to a second tank. The first tank is 98 % Gasoline or better and holds most of the charge.

## Steam

Even at 427 °C most of the Heavy Oil stays in the pot. Heavy Oil is more easily distilled with steam: blown in at the
steam inlet, it carries the oil over at a far lower temperature. The steam has to be above the pot's pressure to get
in. The coil condenses it too, so water ends up **under** the oil in the receiver, blue in the tank's sight glass.
Drain it from the tank's **underside port** before you use the oil.

## Automation

Two receivers, switching at 182 °C:

* Run a **Signal Cable** from the pot's signal plate to two **Op-Amps**. An Op-Amp's output goes to 5 V when its first
  input (the pin opposite the output) is above its second input (the side pin), and to 0 V otherwise.
* Set a **Signal Source** to **1.82 V**.
* **Op-Amp 1:** Signal Source on the first input, pot on the second. Output to the Gasoline tank's Pipe Control Valve. It
  is open below 182 °C.
* **Op-Amp 2:** pot on the first input, Signal Source on the second. Output to the next tank's valve. It is open above
  182 °C.

For more cuts use the Signal column of the table. Each middle valve must open only between its two thresholds.

## Troubles

| What you see | Why | What to do |
|---|---|---|
| Jade: **Boiling over**, "g/s liquid carry-over" | Too much heat: 10 kW or more. Liquid and Residue go over with the vapour and spoil the cuts. | Turn the Throttle down. |
| **Boiling over** straight after filling | The shell was still hot from the last batch. | Let the pot cool first. |
| Jade: **Only residue left**, "Shell overheating" | Nothing left to boil. The shell climbs fast and the pot breaks at 567 °C. | Furnace off at once. Stop at 427 °C next time. |
| Coil: **Warning: Vapour escaping** | The coil is over 60 °C. Product leaves by the gas outlet. | Power the dissipators, add one, or turn the heat down. |
| Little or nothing reaches a tank | No breather on it, a vapour line that rises, or the wrong valve open. | Fit the breather. Re-lay the line. Check the valves. |
| Jade: **Under vacuum** (below 0.90 bar) | The pot cooled with no way for air to get in. | Fit the breathers. Leave one receiver valve open. |
| Jet and whistle from the dome; Jade: **Relieving**, "Outlet blocked" | Vapour cannot leave. The safety valve holds the pot near 1.5 bar. | Open a receiver valve. Check the coil's breather. Turn the heat down. |
| Jade: **Pressure** "near bursting" | Over 2.6 bar. The pot bursts past 3.0 bar. | Furnace off. |

## What the cuts are for

| Cut | Fuel Generator | Gas Turbine |
|---|---|---|
| Gasoline | full power | full power |
| slop | under a quarter power | full power |
| Diesel | no power | full power; fouls very slowly |
| heavy cut | chokes | runs, and fouls |
| what the pot drains | chokes | chokes |

A **fouled** engine loses power bit by bit. Clean fuel clears it slowly and wool clears it at once. A **choked** engine
takes no fuel until better fuel dilutes what is in it. Nothing is damaged. A fuel that boils outside an engine's range
costs it 2 % of its power for each 1 % of the fuel: the Fuel Generator wants 57-127 °C, the Gas Turbine 57-447 °C.

The heavy cut and what the pot drains both burn in a Fuel Heat Furnace. They coke its burner over time; wool cleans it.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
