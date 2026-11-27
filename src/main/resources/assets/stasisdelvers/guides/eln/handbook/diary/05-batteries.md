---
navigation:
  title: "Keeping It: The Bank in the Cellar"
  parent: diary.md
  position: 5
  icon: eln:cost_oriented_battery
---

# Keeping It: The Bank in the Cellar

**Day 11 — Stability at the fencepost: 52%**

Half the valley's clock has gone missing, Kid, and my stone furnace still cannot keep a lamp lit five minutes past the last shovel of coal.

The compact steam turbine from Day 5 does honest work while the grate is hot — two hundred and twenty watts, steady enough to see my bench by. The trouble with steam is that it has no memory. Let the fire drop while you fetch lead from the mine and the workshop goes black. Back on Day 1 I got a lamp going off a **Single-use Battery**, and it did its job, right up until it died. Do not try to push current back into one. It will not take a charge; it will only sit there getting hot until you regret it.

What I needed was a proper store in the cellar.

I started at the bench with lead ingots and **Copper Cable**, turning out a **Cost Oriented Battery** — 48 V, 250 W rated, 60 kJ. Four minutes at full pull. Fine for a test rig, useless for a night's lighting. So I packed eight lead ingots around each one to build four **Capacity Oriented Battery** blocks instead. They hold 240 kJ apiece, four times the energy, and trickle out 125 W for over half an hour.

That is where I got cocky.

Every other battery on my bench is 48 V, so my hands moved faster than my head. I set the first Capacity Oriented block on the cellar flags, tied its minus terminal to a **Ground Cable** — remember, unlike the turbine, a battery's minus floats and needs its own earth — and clipped the plus straight onto the 48 V bus to check the wiring.

Pop. A smell of cooked lead, a blackened casing, and the workshop lamps jumped.

Capacity Oriented blocks are **12 V**. Nothing in this valley runs on 12 V, which is the point: you are meant to wire four of them in series. Feed a 12 V battery 48 V and you are well past 1.4 times its rated voltage, which means it burns on the spot. I had to make a fifth block just to right-click the burnt casing and repair the mess. Cheap tuition, all things considered. A whole substation used to go up for less carelessness than that.

I wired the four survivors the right way: plus of the first to minus of the next, all the way along the rack, with only the bottom minus tied to ground. Four 12 V blocks in series give a 48 V string rated at 500 W and 960 kJ. Plenty to keep the house lit through the dark.

Then I fired up the furnace and hit the real snag.

A fresh rechargeable battery comes off the bench half charged. I stoked the boiler, watched the meter, and waited for the bank to climb. With the workshop lamps on, the turbine sat around 47.7 V, and the bank drifted down to roughly a third and stopped. Thinking the load was starving it, I killed every lamp in the place. The turbine rose to its idle of 50.4 V, the bank crept up to about 82 %, and stopped again. There it sat, stubborn as a mule, while the boiler burned good coal into the ceiling.

It took half a mug of tea to remember my own lesson from Day 1. Voltage is pressure. Water does not climb into a header tank that already stands as high as the supply pipe, and charge will not push into a battery that pushes back just as hard.

Lead-acid chemistry has a flat belly. A 48 V bank is twenty-four two-volt cells stacked end to end. At 10 % charge it rests around 46.8 V. By a third full it is already holding 48 V. At 82 % it pushes back at 50.4 V, and past 92 % the pressure climbs steeply. Drop it below 10 % and the floor gives out altogether. So on a plain 48 V bus, a loaded turbine has no spare pressure past a third, and even idling at 50.4 V it runs out of head four-fifths of the way up. A battery only charges from a higher voltage than it is holding.

In the old stations we held a 48 V bank at **float**: 54 V, or 2.25 V per cell. Sit a bank on 54 V and it settles around 97 %, draws nothing, and stays healthy forever. Push to **absorption** at 57.6 V — 2.40 V a cell — and it tops off to 100 % with the current tapering to zero. Go past 57.6 V, though, and a full battery starts gassing. The current has nowhere useful to go, so it turns into heat and wear. At 60 V a 48 V block nibbles roughly 8 W and warms up; much past 65 V it cooks itself to a cinder; at 67 V it dies outright.

I did not need 100 %. I needed 54 V float, and I already had the parts for the trick: a **Transformer (DC-DC)** between the 48 V bus and the bank, wound in a 9:8 ratio. I took a **Cheap Ferromagnetic Core**, wound 16 turns of 2.5 mm² wire on the primary on the left and 18 turns of the same wire on the secondary on the right. That runs at 3 V per turn against the core's 4 V limit and uses 85 of its 150 window. Straight maths: 48 V in makes 54 V out. When the lamps are off and the turbine idles at 50.4 V, the bank sees 56.7 V — still shy of the 57.6 V gassing ceiling, so it fills nearly to the brim without boiling its plates.

There is a catch, because there is always a catch. A transformer works both ways. Once the furnace dies and the bank carries the house, power flows back through those same windings at eight-ninths of the bank's voltage. A resting full bank around 51 V puts roughly 45 V onto the workshop line. The lamps stay lit, just a shade dimmer and warmer. I can live with warm light. I cannot live with a cellar full of half-empty lead.

Keeping a bank full is only half the battle; keeping it alive is the other half. Battery wear shows up as Life, and once it is gone it never comes back, dragging capacity down with it until you hit a 10 % floor. Wear climbs with the square of current — pull twice the rated load and you chew through the plates four times faster, and charging counts just as hard as discharging. Running a bank nearly empty makes it four times worse again, and heat doubles wear every ten degrees past 30 °C. At rated current a block settles near 60 °C; at 80 °C it catches fire and lights whatever is beside it. Good thing the cellar stays cool.

I was not about to babysit four blocks with a thermometer, so I slotted an **Overvoltage Protection** chip and an **Overheating Protection** chip into each battery's screen. The overvoltage chip stops charging once a block is full and refuses to let it discharge below 10 %, saving the plates from my own forgetfulness. The overheating chip caps charging to rated current and cuts the block out at 56 °C before anything scorches. If either trips, the gauge readout tells you flatly why: too hot, full, or charging only. All the exact limits and winding numbers are in [the battery reference](../reference/batteries.md#voltage-and-charge).

One quick warning while I think of it: do not wire a **Battery Charger** to a battery block. Those are only for handheld kit — a **Portable Battery**, a **Portable Battery Pack**, tools, and the belt.

Tonight the furnace is cold and the desk lamp is still burning. That feels like a small victory against whatever is freezing the fenceposts. One headache left: if I run heavy bench tools off the cellar bank until the low-voltage chips trip, the lights will die along with the tools. What I want is a switch that drops the workshop tools once the bank falls below 30 % and only brings them back past 60 %, leaving the lamps alone. That means reading voltage and making choices automatically. Tomorrow's work — assuming tomorrow arrives on schedule.

---

Previous: [Fire and the Kettle: A Kettle with a Dynamo](02-fire-and-kettle.md) · Next: [The Signal Processor: A Handful of Chips](07-signal-processor.md)

[Reference index](../reference.md) · [Back to the contents](../index.md)
