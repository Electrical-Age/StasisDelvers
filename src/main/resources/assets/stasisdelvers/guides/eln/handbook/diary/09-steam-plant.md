---
navigation:
  title: "The Real Steam Plant: The Day the Valve Sang"
  parent: diary.md
  position: 9
  icon: eln:boiler
---

# The Real Steam Plant: The Day the Valve Sang

**Day 21 — Stability at the fencepost: 26%**

The grey took the creek bottom on Wednesday and crept halfway up the orchard wall before noon. There is a cow standing in the clover thirty yards past my south fence, head down, tongue curled around a tuft of grass that will never come up by the roots. From the kitchen window she looks ordinary until the wind hits the pasture and her tail stays dead still.

I needed more power. The Safeguard Tower up on the knoll is drinking harder now that the front presses against its border, and my 48 V workshop was gasping whenever two machines came on together. The little **[48V Compact Steam Turbine](../reference/early-heat.md)** from Day 5 got me on my feet, bless its stout iron heart, but one stone furnace only holds roughly **220 W** on it, and at **10% thermodynamic efficiency** nine-tenths of my coal goes straight out the fins into the shed air. That stops being funny when half the coal seams in the county are locked inside stopped stone.

Before you touch a crafting table, one warning. You will see Electric Heaters in the recipes. Do not build one to fire a power plant. Burning electricity to boil water so a turbine can give you back a fifth of those watts is a mug's game. Save heaters for surplus grid power or process heat later. A real steam plant runs on fuel: coal in **Stone Heat Furnaces** today, and oil in **Fuel Heat Furnaces** rated at 2, 5, and 10 kW once we drill for it. See [firing the boiler](../reference/steam.md#firing-the-boiler).

And read this whole page before you light a match, Kid. A real boiler has teeth, and the Ministry's old substation handbook left out the one valve that keeps your turbine from turning into shrapnel.

## Laying out the safe plant

Block machines that feed one another—furnace to boiler, condenser to turbine—connect simply by touching. Pipes and cables are laid by hand. Here is the layout sitting in my brick shed right now, built so it cannot blow itself apart when the workshop drops off the line.

Left and right below are yours as you stand facing a machine's front, the way the furnace's heat pad was on your left in the kettle chapter.

1. **The Boiler.** Five iron ingots, a bucket, a cauldron, and a Copper Thermal Cable. Set it down with clear air above it and room on all four sides. Heat enters on its **back** and **both flanks**. Feed water goes in on its **right flank** through a built-in check valve and a float that shuts when full. Its front gives a 0 to 5 V water-level signal if you wire a gauge later. Steam leaves through the **top port**, or the bottom dome port if you ever stack a turbine beneath it. Before you strike a match, fill the drum by hand with **8 buckets of water**.
2. **Two Stone Heat Furnaces.** Each starts at 1 kW and gains 500 W per Combustion Chamber up to four chambers, giving **3 kW** apiece. Heat leaves from the **back only**. Set one flush against the boiler's back and the second against its **left flank**, backs pressed tight to the iron drum. Put a regulator item—an On/Off or Analogic Regulator—into the regulator slot of **each** furnace and set both to **230–250 °C**. Don't light them yet: fit and set the Safety Valve in step 4 first, because its default 10 bar is the very pressure the turbine works at, and it would hiss the whole time.
3. **The 48V Steam Turbine.** Electrical Motor, Machine Block, two iron ingots, rubber, and Copper Cable, rated for **1,000 W**. Place it **one block beside the boiler**, not underneath it. Turn it with a wrench if needed so its **right side** faces open space for the condenser; power comes off its front and back plates, and its control signal sits on the left. Ignore the plate stamped on the casing claiming steam enters from any side—some Ministry clerk copied the wrong sheet. **Steam enters the top port only.** Drop an **Analogic Regulator** made from two redstone, a Cheap Chip, and an iron ingot into the turbine's regulator slot and set it to **"Hold the inlet at: 10 bar"**.
4. **The overhead steam pipe and mandatory Safety Valve.** Iron Pipe Kits take two high-quality iron plates per block from the Plate Machine—hammered plates will not do. Click a port to start a run, click surfaces for waypoints, and finish on another port or pipe; clicking your last waypoint again caps the line there, and sneak-clicking undoes a step. Never try to end a pipe back on the port it started from. Run an inverted-U line from the **boiler's top port**, up, one block across, and down into the **turbine's top port**.
   That flat horizontal block in the middle is the whole reason we placed the turbine beside the boiler. Craft a **[Pipe Safety Valve](../reference/steam.md#pipe-safety-valve)** from a Pipe Valve—two iron plates and a lever—plus one gold nugget and one iron nugget. It only fits on a straight pipe stretch with no bend within two voxels, one valve per block. Fit it onto that middle horizontal block with its outlet **aimed at a wall**. Right-click it empty-handed to open the slider—it runs from 1.1 to 150 bar and starts at 10 on iron pipe—and set it to **15 bar**.
5. **The Small Steam Condenser and water return.** Iron and copper plates, a Machine Block, and an Electrical Motor. Bolt the **[Small Steam Condenser](../reference/steam.md#condensers)** flush against the turbine's **right side**. Place it while standing on the boiler's side, so that its front, the condensate port, faces the boiler; placed the other way round, the port hides against the wall and a pipe kit finds nothing to connect to. Pipe its **front condensate port** straight into the **boiler's right-flank feed** with iron pipe. Do not skip that pipe—without it, the boiler's 8 buckets vanish in roughly five minutes under load, and a dry boiler cooks itself.
6. **Makeup water.** Drop a **48V Submersible Pump** into a water source block: a one-block basin built up on the floor is easiest, because power goes on its flanks, and sunk into the floor those are underground until you dig a trench beside it for the cable. The speed signal goes on its front and the pipe on top. Run an iron pipe from the top of the pump into the **top makeup port of the condenser**.

> **Picture to come:** Complete condensing steam plant in the brick shed. Boiler with two four-chamber Stone Heat Furnaces flush against its back and left flank; 48V Steam Turbine one block beside the boiler; an inverted-U iron pipe linking their top ports with a Pipe Safety Valve on the straight middle block set to 15 bar and aimed at a wall; Small Steam Condenser bolted to the turbine's right side with its front condensate port piped to the boiler's right flank; 48V Submersible Pump in a floor water source block piping into the condenser's top port.

That build holds steady under load and stays safely below 14 bar even when every load drops off at once. Now let me tell you why every single setting above had to be learned the hard way.

## Pressure, boiling, and why the turbine needs its own brain

I spent three hours on my first firing standing in front of that boiler like a first-year apprentice while the pressure collapsed to **2 bar** and a little notice flashed in my visor after half a minute under load: *Under Pressure*, triggered whenever a loaded turbine runs under 5 bar for thirty seconds.

Get these three things straight, because I have watched credentialed grid men tangle them up: **Furnace Temperature**, **Boiler Pressure**, and the **Turbine Regulator**. The short version sits in [the three-part control rule](../reference/steam.md#the-three-part-control-rule).

A steam turbine works by expansion. It wants dense, high-pressure steam pushing hard on the inlet blades and expanding into low pressure at the tail. Check [the boiling-point table](../reference/steam.md#the-boiling-point-table): water boils at **120 °C** under **2 bar**, **180 °C** at **10 bar**, and **198 °C** at **15 bar**.

In the diagnostic visor, Jade prints a "pressure efficiency" figure. Do not mistake it for true **[thermodynamic efficiency](../reference/steam.md#thermodynamic-efficiency)**, which is electrical watts out divided by fuel heat in. Venting to open air:

* At **2 bar**, Jade reads **29%**—thin, gutless vapour.
* At **4 bar**, roughly **60%**.
* At **10 bar**, **100%**, the turbine's open-air rating.
* At **15 bar**, **119%**.

Without an **Analogic Regulator** in the turbine's slot, the turbine acts like a wide-open throttle. Think of the boiler as a bagpipe. The furnaces blow air into the bag; the turbine lets it out through the chanter. If the turbine gulps grams of steam faster than your coal can boil water, pressure never climbs. It crashes straight down to 2 bar, where each gram delivers barely 29% of rated work, so the turbine gulps three times harder to chase the wattage and drags the drum even lower. It is a death spiral.

> **Picture to come:** The 48V Steam Turbine screen with an Analogic Regulator in its component slot, set to "Hold the inlet at: 10 bar".

Slide the Analogic Regulator into the turbine slot and set **"Hold the inlet at: 10 bar"**—it adjusts from 1 to 25 bar in half-bar steps, defaulting to 10. The moment I did that, the turbine pinched its inlet shut. With the exit corked, the boiler stopped bleeding vapour. Water temperature climbed past 150 °C, 170 °C, **180 °C**, and pressure marched right to **10 bar**. Only then did the regulator crack open, metering out just what the fires could actually sustain. My two furnaces settled straight into **700–800 W** without a flicker.

## The furnace trap, and why the valve is mandatory

Here is the trap that nearly put a crater in my shed floor.

First: **a Stone Heat Furnace ignores its temperature slider completely unless a regulator item sits in its regulator slot.** Leave that slot empty and the fire roars flat out until the masonry fails at **800 °C**, which costs you a **Combustion Chamber** to patch up.

Second: suppose you put regulators in both furnaces, set them hot to push plenty of heat across the boiler wall, and skip the Safety Valve. Everything looks fine while your machines are running. Then the Macerator finishes its batch and electrical load drops to zero.

The turbine's governor shuts its valve. Steam stops leaving the drum. The water inside has nowhere to send its heat, so it keeps climbing right toward whatever temperature your furnaces are set to:

* **200 °C** pushes the drum to **15.5 bar**.
* **210 °C** climbs to **19 bar**.
* **224 °C** hits **25 bar**—and at **25 bar**, iron pipe bursts and the **48V Steam Turbine casing explodes**, gone for good.
* **250 °C** would drive it to **40 bar**; **260 °C** to **47 bar**, long after the room is scrap.

The boiler drum itself holds to 350 bar, and alloy pipe later works to 100 bar and bursts at 300. None of that saves you here. Iron pipe works to **20 bar** and bursts at **25 bar**, and the 48V turbine casing shares that 25 bar cliff.

You might think, "Fine, I will cap the furnaces at 200 °C so the boiler can never pass 15.5 bar." I tried that. With 200 °C fires pushing against 180 °C water, there is barely enough temperature head to move heat through the iron wall—under load, the plant starved down to roughly **7% output** at 10 bar.

To get honest wattage out of a 180 °C boiler, your furnaces need to sit at **230–250 °C**. And the moment you run furnaces that hot, the **Pipe Safety Valve** is not an optional luxury. It is the only thing standing between an idle workshop and a dead turbine.

We set the valve to **15 bar** for a reason. It starts cracking open at the set point and opens fully ten percent above it: well above our 10 bar working line, below the condenser pump's 18 bar cut-out, clear of iron pipe's 20 bar ceiling, and miles shy of the 25 bar cliff. Keep that outlet pointed at solid brick: a venting safety valve throws a jet of scalding steam **one block** out, and if you ever let a pipe actually burst, the blast reaches **four blocks** straight through armour.

## Closing the loop: condenser, vacuum, and the pump trick

You can run a turbine venting straight to open air for a test, but it will rob you blind in coal and water. At 10 bar open air, the turbine drinks 3.5 grams of steam per kilowatt-second—about **52 mB of water every second per kilowatt**. Even on my modest test load, a venting plant emptied six buckets in ten minutes. Let the boiler boil dry and the shell burns out around **420 °C**, needing a **Copper Thermal Cable** to repair.

My next bright idea was dropping a **48V Submersible Pump** into the cistern and piping it straight to the boiler's right-flank feed. Five minutes later the glass was empty. A 48V pump pulls 100 W and pushes **181 mB/s** into an open bucket, but its flow drops steadily with back-pressure and **stalls dead at 6 bar**. Against a 10 bar boiler, it could not force a single drop past the check valve. The **230V Submersible Pump** pushes 400 W, roughly **725 mB/s**, all the way to **15 bar**—except its recipe asks for four Alloy Ingots made with tungsten and an Advanced Electrical Motor built with Magnetizer magnets, neither of which sits on my bench yet.

The **Small Steam Condenser** solves water and coal in one stroke.

Bolt it to the turbine's right side and it cools the exhaust steam back into water, collapsing the back-pressure from 1 bar of shed air down into near-vacuum: **0.1 bar at 46 °C** under full rated load, and at part load nearer shed temperature, around **0.04 bar**. Instead of expanding from 10 bar to 1 bar, the steam expands all the way down into that vacuum.

Watch Jade when it kicks in: pressure efficiency jumps past 100% all the way to roughly **201%** at 0.04 bar. Ideal heat-to-work sits around **19%** at 0.1 bar and **21%** at 0.04 bar; on honest coal in the shed, I measured roughly **14% coal-to-watts**—just shy of **800 W** out of nearly **5.8 kW** of coal heat, almost twice the electricity from the same shovel of fuel.

Better still, the condenser's own internal pump runs whenever the turbine spins, rated to **15 bar** and shutting off at **18 bar**. Pipe its front port back to the boiler's right flank and it shoves that hot condensate straight back against 10 bar without breaking a sweat. Meanwhile, the condenser's top makeup port sits in near-vacuum, so my little **48V Submersible Pump** tops it up effortlessly. The condenser's makeup float opens at **15%** and shuts at **25%**; let it do its job, because flooding the condenser past **50%** pushes liquid water into the spinning blades. If you ever flood a turbine or scorch a boiler shell, the fix is a **Copper Thermal Cable**—never waste a Machine Block on repairs, and remember a burned furnace only takes a **Combustion Chamber**.

When I flipped off the Macerator an hour ago to test the cut-out, the boiler climbed cleanly and the Safety Valve began to sing against the brick wall. Mind what it is doing, Kid: nothing in this plant turns the fires down for an idle shed. The furnace regulators hold *the furnaces* at their 250 °C, not the boiler, so with the turbine shut the drum keeps climbing until the valve lifts, and a valve set too low hisses away coal and water for as long as the workshop stands idle. That is why it sits at 15 bar and not lower: high enough that an idle drum has room to settle under it. If yours still sings, your fires are hotter than an idle plant needs. Turn the regulators down while the workshop stands, or, once you are feeling clever, build the logic yourself: a Thermal Probe on the drum and the Signal Processor from the last chapter, driving the furnaces' control ports. Nobody at the Ministry is going to do it for you.

For ten minutes I just stood there with my hands in my pockets, listening to the condensate tick back into the drum and watching the water bounce in the glass. Half a mile away the birches are frozen in the middle of autumn, and the sky over the Bypass site is the colour of iodine, but in this shed the water is 180 degrees and the needle is pinned on the mark.

*My tidied-up notes for this chapter: [Boilers, Pressure, Condensers and the Regulator](../reference/steam.md).*

---

Previous: [The Signal Processor: A Handful of Chips](07-signal-processor.md) · Next: [Peak Loads: The Desk That Eats a Plant](12-peak-loads.md)

[Back to the contents](../index.md)
