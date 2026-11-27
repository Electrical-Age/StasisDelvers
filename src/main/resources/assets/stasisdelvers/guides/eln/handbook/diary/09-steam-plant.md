---
navigation:
  title: "The Real Steam Plant: The Day the Valve Sang"
  parent: diary.md
  position: 3
  icon: eln:boiler
---

# The Real Steam Plant: The Day the Valve Sang

**Day 16 — Stability at the fencepost: 38%**

The grey took the creek bottom on Wednesday and crept halfway up the orchard wall before noon. There is a cow standing in the clover thirty yards from my south fence, head down, tongue curled around a tuft of grass that will never come up by the roots. From the kitchen window she looks completely normal until the wind blows and her tail doesn't twitch.

I needed more power. The Safeguard Tower up on the knoll is hungry now that the front is pressing against its perimeter, and my 48 V workshop was choking whenever the Macerator and the Compressor came on together. The little **[48V Compact Steam Turbine](../reference/early-heat.md)** got me on my feet, bless its stout little heart, but one furnace only sustains **270 W** on it, and its **10% thermodynamic efficiency** means ninety percent of my coal goes straight out the cooling fins into the shed air. That stops being funny when half the coal seams in the county are locked inside stopped stone.

So I built a real steam plant: two **Stone Heat Furnaces** (packed with four Combustion Chambers apiece) set flush against the back and left flank of an eight-litre **Boiler**, sitting directly on top of a **48V Steam Turbine** rated for a full **1,000 W**, with a **Small Steam Condenser** bolted to the turbine's right side and a **Submersible Pump** down in the cistern.

(A quick word on heaters: a **48V** or **230V Electric Heater** is for spending surplus power on process heat, not firing a steam power plant—turning electricity into heat to spin a turbine at 18% efficiency gives back less than a fifth of what you put in. A power plant runs on **fuel**: coal in Stone Heat Furnaces now, and oil cuts in a **Fuel Heat Furnace** later. See [heat sources](../reference/steam.md#heat-sources-and-fuel-engines).)

Even running on honest coal, for three solid hours this morning I stood in front of my new boiler like a first-year apprentice, watching the pressure gauge collapse to **2 bar of steam** while the turbine starved for pressure.

Three things have to work together in a steam plant, and it is easy to get them backwards: **Furnace Temperature**, **Boiler Pressure**, and **The Turbine Regulator**. Muddle them up and the plant either sits stone-cold or chokes itself on wet, flabby steam. (The short version is [regulators and control](../reference/steam.md#regulators-and-control).)

Here is what I did wrong on my first try.

I wanted **10 bar of steam**. A steam turbine works by **expansion**—it wants tightly packed, high-pressure steam pushing hard on its inlet blades and expanding down into a low-pressure exhaust. The gauge reports a **pressure efficiency** relative to its 10 bar open-air rating, which is not the same thing as true **[thermodynamic efficiency](../reference/steam.md#pressure-boiling-point-and-efficiency)** (heat in → electricity out):

* A **48V Steam Turbine** fed at its rated **10 bar** and venting to the open air has a pressure efficiency of **100%**—a true thermodynamic efficiency of **~10%** (about the same coal-to-watts ratio as the Compact Turbine, just capable of a full 1,000 W instead of 270 W).
* Let the boiler pressure sag to **2 bar**, and pressure efficiency drops to **29%**—meaning true thermodynamic efficiency falls below **3%**. You are shovelling coal into a black hole.
* Bolt a **Condenser** onto the exhaust at 10 bar, and pressure efficiency jumps to **176%** of the open-air rating—bringing true thermodynamic efficiency up to **~18%**, nearly **twice the electrical power from the same coal**.

So I checked my [boiling-point table](../reference/steam.md#pressure-boiling-point-and-efficiency). To boil water at **10 bar** of pressure, the water inside the boiler *must* reach **180 °C**.

"Right," I said to myself. I opened my **Stone Heat Furnaces**, dragged their temperature set-point sliders to **250 °C** (giving plenty of thermal head above 180 °C so heat would flow fast across the boiler shell—and staying well clear of the **800 °C** mark where a furnace burns itself down, even though the slider lets you dial it to 1000 °C), hooked my workshop loads to the turbine, and stoked the coal.

Two things happened:

1. The furnaces ignored my 250 °C slider completely and roared at full blast. Why? **Because I hadn't put a Regulator in the slot next to the slider.** Without a physical regulator (`On/Off Regulator (1%)`, `(10%)`, or `Analogue Regulator`) sitting in the furnace's regulator slot, the temperature set-point slider is disconnected; the fire only listens to the manual gain slider.
2. Even with the fires roaring, the moment my workshop machines kicked in and asked the turbine for heavy power, the boiler pressure plummeted from 9 bar down to **2.1 bar of steam**, steam flow spiked as the turbine gasped for vapour, the voltage sagged, and everything ground to a crawl.

Why did the pressure collapse when the furnaces were hot?

Think of the boiler as a lungs-and-bagpipe problem. You are blowing air into the bag with your mouth (**the furnaces**), and the horn is letting air out to make music (**the turbine**).

The **furnace temperature set point does not create pressure directly; it only sets the ceiling** on how high the pressure *could* climb if the bag were corked shut. If the turbine has its throttle wide open and gulps grams of steam per second faster than your furnaces can boil water, the steam rushes out of the boiler before it can ever pack itself up to 10 bar. And once the pressure drops to 2 bar, the steam is so thin and gutless (29% rated work per gram) that the turbine has to gulp *more than three times as much steam* to try to make the same wattage, which drags the boiler pressure down even harder. It’s a death spiral.

How do you break the spiral? Put an **Analogue Regulator** inside the **Steam Turbine's** slot—not just the furnace's—and switch the turbine screen to **"Hold the inlet at X bar"**.

> **Picture to come:** The 48V Steam Turbine GUI showing an Analog Regulator installed in its component slot, the control mode set to Internal, and the inlet pressure target set to "Hold the inlet at 10 bar".

I popped an Analogue Regulator into the turbine and set the target to **10 bar**.

Instantly, the turbine pinched its own inlet valve shut. With the exit corked, the boiler stopped bleeding steam. As the coal fires soaked into the drum, the water temperature climbed past 150 °C, 170 °C, **180 °C**—and the pressure gauge marched right up to **10 bar of steam**. Only *then* did the turbine regulator crack the throttle open, letting out only as many grams per second of steam as the furnaces could actually boil at 10 bar, never letting the boiler collapse.

Of course, five minutes later, the boiler water level dropped below the glass and the safety valve started screaming.

Because I had made mistake number two: I had put a **48V Submersible Pump** in the cistern to feed a **10 bar** boiler.

A 48V Submersible Pump will happily push 181 millilitres of water a second into an open tank. **It stalls dead at 6 bar.** Once my boiler hit 10 bar, the steam pressure inside the drum was pushing back against the check valve harder than the little 48 V pump could shove. I had to step a line up to 230 V with a **DC-DC Converter** and drop a **230V Submersible Pump** into the cistern—that one pushes all the way to **15 bar**—before the water glass finally rose back to the half-way mark. (Both shut-off pressures are marked in [the pressure table](../reference/steam.md#pressure-boiling-point-and-efficiency).)

> **Picture to come:** Complete fuel-fired condensing steam plant in a brick boiler room. Two Stone Heat Furnaces (with 4 Combustion Chambers each) sit flush against the back and left flank of a Boiler. The Boiler sits directly on top of a 48V Steam Turbine. A Small Steam Condenser is attached flush against the RIGHT side of the turbine. Iron Pipes with a Pipe Safety Valve (set to 10 bar) connect the condenser's front condensate pump flange and a 230V Submersible Pump (submerged in a floor water source block) into the boiler's right-flank feedwater port.

Then I bolted the **[Small Steam Condenser](../reference/steam.md#condensers)** onto the turbine’s right side (built with proper **rolled iron plates** from my Plate Machine—hammered plates won't hold up for steam gear or pipe kits), piped its front pump flange back into the boiler feed, and watched it settle in.

When a turbine vents to the room, the steam has to push against the outside atmosphere (1 bar). When it exhausts into a **Condenser**, the condenser cools that exhaust steam back into liquid water at **46 °C**, collapsing the exhaust pressure down to a near-vacuum (**0.1 bar of steam**). Instead of expanding from 10 bar down to 1 bar, the steam expands all the way down to 0.1 bar. My plant's true thermodynamic efficiency jumped from **~10% to ~18%**—nearly doubling my electrical output from the same coal, while pumping the condensed water straight back into the boiler in a closed loop.

The **[Pipe Safety Valve](../reference/steam.md#pipe-safety-valve)** on the top header let out one brief, ear-splitting whistle at 10.5 bar when I disconnected the macerator—I gave that white plume a four-block berth so it wouldn't scald me through my coat—and then the furnace regulators eased back and the whole room settled into a deep, steady purr.

For ten minutes I just stood there with my hands in my pockets, listening to the pump tick and watching the water bounce in the gauge glass. Half a mile away the birches are frozen in the middle of autumn, and the sky over the Bypass site is the colour of iodine, but in this room the water is 180 degrees and the needle is pinned on the mark.

*My tidied-up notes for this chapter: [Boilers, Pressure, Condensers and the Regulator](../reference/steam.md).*

---

Previous: [Fire and the Kettle: A Kettle with a Dynamo](02-fire-and-kettle.md) · Next: [The Signal Processor: Sixty-Four Grains of Red Dust](07-signal-processor.md)

[Reference index](../reference.md) · [Back to the contents](../index.md)
