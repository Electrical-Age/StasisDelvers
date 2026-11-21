---
navigation:
  title: "First Light: Bleeding the Trees"
  parent: diary.md
  position: 1
  icon: eln:tree_resin_collector
---

# First Light: Bleeding the Trees

*Rubber, copper, and the first lamp on the wall.*

**Day 2 — Stability at the fencepost: 79%**

Before I build anything that turns or boils, Kid, I am putting one honest lamp on the shed wall and writing down why it stays lit instead of turning the rafters to charcoal.

You knew how to solder a board and crimp a lug before you went down into the Bypass, which puts you ahead of most. Everybody else treats electricity as a cross between plumbing and witchcraft. They figure a bigger fuse makes a thin wire braver.

Today I bled the trees along the ridge, cooked rubber, wired a battery to a carbon bulb, and put light back in Substation 4. Here is the build from scratch, followed by the five rules of Direct Current written plainly enough for a cabinet minister.

## Bleeding the Trees and Rolling Cable

Craft **Tree Resin Collectors** from five planks apiece and slap them onto any live trunk that has at least four leaves within two blocks. Oak, spruce, birch — any leafy tree drips. Each log of trunk yields about 0.75 resin an hour, or 2.25 on a Rubber Fig. Two pots on the same face of a trunk split the sap between them, so put collectors on different faces or different trees. A five-log oak fills a two-resin pot in roughly thirty-two minutes. Clear the pots as you pass: they cap at two and waste anything after, and they stop dripping whenever you leave the chunk unloaded.

Smelt **Tree Resin** twice in a furnace: first into **Raw Rubber**, then into **Rubber**.

For the conductor, lay three copper ingots across a row in the bench to get three bare **Copper Cable**. Nearly every recipe on this workbench asks for it.

You never craft loose lengths of insulated wire; you lay cable from a **Low Voltage Cable Kit**. Put one Rubber over one Copper Cable for a single block of length, or pack three Rubber over three copper ingots over three Rubber for six blocks at once. If you will not wait on sap, **Leather** over Copper Cable makes a one-block kit too. A kit holds up to sixty-four blocks, and half-used kits merge in the crafting grid. Once you have spare iron and leather, a Toolbag crafted from leather, iron, and a chest lets you carry several kits on a radial menu.

## First Light: Battery, Switch, Lamp

Gather four parts before you touch the wall:

* **Single-use Battery:** three coal or charcoal across the top, three copper ingots across the middle, and three coal or charcoal across the bottom. It comes off the bench full at **48 V**, rated **500 W**, holding **120 kJ**. Never try to recharge it when it runs dry; pushing current back into it only cooks it until it burns. Inspect its opposite side faces along the bottom edge to find the **+** and **−** plugs.
* **Ground Cable:** five Copper Cable in an upside-down T — three across the bottom and two up the middle. It mounts on a block face and offers one pin.
* **Low Voltage Switch:** four Copper Cable and one Rubber. It connects at its front and back edges.
* **Lamp Socket and bulb:** place a **Simple Lamp Socket** or **Lamp Socket A**, then craft **Small 48V Carbon** bulbs at 15 W (four to a craft) if you are short on rubber, or a **48V Carbon** bulb at 25 W using one piece of rubber. Both take glass panes, coal or charcoal, and Copper Cable.

Set the battery down with both plugged faces reachable, then place the switch, the socket, and the Ground Cable nearby.

Right-click the Lamp Socket before you wire anything. Fresh sockets default to wireless Lamp Supply mode. Click the button reading **Powered by Lamp Supply** so it changes to **Powered by cable**, then put your bulb inside. Try to attach wire beforehand and the kit refuses, telling you to *switch it to Cable in its screen first*.

Blocks never connect merely by sitting next to each other; you always run cable. Hold your **Low Voltage Cable Kit** and right-click the starting face — or the floor right next to a terminal, which snaps to it — to start at the foot of that face. Click floor or wall faces along the path to turn corners; the action bar counts each **Waypoint** and, as you aim, says what the next click will do: add a waypoint, join a cable, connect to a device, or leave an open end. Clicking your last waypoint again ends the cable there. Click the destination device itself, not the floor beside it, to finish at its nearest edge or pin; a click on the floor only adds another waypoint. Sneak and right-click pulls back a waypoint or cancels the route. A route drops after a minute idle or if you switch items in your hand. If the kit runs short, it tells you how many blocks the route needs; if you try to finish where you started, it tells you so.

Lay three runs:

1. Battery **+** face to one edge of the Low Voltage Switch.
2. The switch's opposite edge to the Lamp Socket.
3. Battery **−** face to the Ground Cable pin.

> **Picture to come:** Single-lamp wall build. A Single-use Battery feeds a brown Low Voltage run from its + plug through a Low Voltage Switch to a Lamp Socket, while a second run ties its − plug down to a Ground Cable on the floor.

Flip the switch. A fresh battery sits a little over 48 V, so the bulb draws a touch over its rating. The bulb returns internally to 0 V, so the loop closes only when **−** is tied to ground. Forget the Ground Cable and the bulb stays dark. Starve a lamp of voltage and it stays dark too.

## 1. Pressure and Flow

Everything in this workshop runs on **DC**, Direct Current. Municipal grids slosh back and forth fifty times a second; DC pushes steadily in one direction, like water in a millrace.

Picture water in a closed loop of hose with a rotary pump in the middle:

* **Voltage**, `U` in Volts `V`, is **water pressure**. Close the nozzle and nothing moves, yet pressure still pushes against the hose. This starter bench runs at **48 V**.
* **Current**, `I` in Amperes or Amps `A`, is **flow rate** — gallons per second rushing through the pipe. Open the switch and voltage stays at 48 V while current drops to **0 A**.
* **Resistance**, `R` in Ohms `Ω`, is a **pinch in the pipe**. Every lamp, motor, and heater is a controlled constriction that makes current do work. Copper cable has friction too: about **0.023 Ω per block** for brown [Low Voltage cable](../reference/electricity.md#voltage-tiers-and-cables).
* **Power**, `P` in Watts `W`, is **how fast work happens right now**:

  `P = U × I`

  A **48V Macerator** needs **200 W** to crush iron ore. At **48 V**, it draws about **4.2 A**: `48 V × 4.2 A ≈ 200 W`.

## 2. Where the Water Analogy Lies

Every textbook hands you the garden hose and leaves out the three places it will fool you:

1. **A wire never starts empty.** You do not wait for electricity to fill a new cable from the battery to the bulb. Copper comes out of the ground packed full of movable charge, like a pipe delivered pre-filled from end to end. Push at one end and the whole column shifts at once.
2. **Current is never used up.** Push half an amp into a carbon bulb and half an amp leaves the far side. What drops across the bulb is **pressure**. Charge enters at 48 V, spends its pressure heating the carbon filament, and exits at **0 V**.
3. **You cannot spill electricity on the floor.** Cut a hose and your boots get soaked. Cut a wire and flow stops dead everywhere, because charge cannot pile up in mid-air. Every circuit must form a closed loop back to zero.

That is why you staked the battery's minus side to a **[Ground Cable](../reference/electricity.md#circuit-protection)**. It pins that net to the earth at **0 V** through a tiny resistance, turning the ground beneath us into a shared return so you only need one live wire running out to each load.

## 3. Series vs. Parallel

Suppose you hang two 48 V lamps:

* Wire them **in Series**, one after another in a single chain, and they have to split the 48 V pressure down the middle. Each lamp sees **24 V**. Because a resistive load's power falls with the square of voltage, `P = U² / R`, half voltage leaves each bulb with **one quarter** of its rated wattage. They barely glow.
* Wire them **in Parallel** instead: run one 48 V trunk down the wall and branch each device off it. Every load sees the full **48 V** between the trunk and Ground, and their **currents add up** along the trunk.

## 4. Why Cables Burn and Why High Voltage Exists

Adding currents on a trunk has a hard ceiling. Low Voltage cable is rated for **48 V** and **20.8 A**, roughly **1 kW**. As current `I` pushes through the cable's resistance `R`, it wastes power as heat:

`Heat = I² × R`

Mind that squared `I`, Kid. **Double the current and you get four times the heat.**

At **21 A** in a 20 °C room, LV cable warms to about **110 °C**. Push it to **25 A** and it climbs past **150 °C**; leave it there and the rubber bursts into flame, ignites nearby wood, and kills the run — sooner still in a hot desert or cavern. To mend a burnt run, right-click the charred wire with a matching cable kit and it draws that run's full length; look at the wire and your readout reminds you: *Repair with: a matching cable kit*.

Even below fire temperature, long runs lose pressure to **voltage drop**: `U_drop = I × R`. Push a full **21 A** trunk down 40 blocks of LV cable, about **0.92 Ω** of copper, and you drop **19 V** just fighting the wire. A 48V Macerator tapped at the far end sees only **29 V** and crawls.

To move serious power — or feed a Safeguard Tower across the valley — we **step up the voltage** with a **DC-DC Converter**. Take **2,000 W**:

* At **48 V**, Low Voltage, 2,000 W takes **42 A** and melts LV wire in seconds.
* At **230 V**, Medium Voltage, it takes **8.7 A**.
* At **400 V**, High Voltage, it takes **5 A**.
* At **11,000 V**, Very High Voltage, it drops to **0.18 A** — a trickle that crosses a moor barely warm.

Higher pressure demands thicker insulation. Put 230 V onto a 48 V cable or machine and you break the **[1.3× Overvoltage Rule](../reference/electricity.md#voltage-tiers-and-cables)**: past **62.4 V**, 48 V gear punches through its jacket and burns within seconds.

## 5. Power vs. Energy

One last split before I turn in: do not mix up **Power** with **Energy**.

* **Power**, in **Watts**, is how fast you spend electricity right now. One Watt is one Joule per second: `1 W = 1 J/s`.
* **Energy**, in **Joules** or **kilojoules**, is the total sitting in the tank.

That **Single-use Battery** on the wall holds **120 kJ** and carries a **500 W** rating. Pull all 500 W and it empties in **240 seconds**, four minutes flat: `120,000 J ÷ 500 W = 240 s`. Feed a single **25 W** carbon bulb instead and that same tank lights the shed for **eighty minutes**; on the **15 W** bulb, better than **two hours**.

Tomorrow I will put together a **[MultiMeter](../reference/electricity.md#circuit-protection)** — six Rubber around a glass pane, redstone, and an **Electrical Probe Chip** crafted from four redstone around one Copper Cable. Right-click any cable or machine with it to read volts and amps straight off the line. Until then, look at a block to read its first three lines on screen, and sneak if you want the rest. One standard spool of bare Copper Cable runs through every single Ministry blueprint on this bench. For once, somebody at the Ministry earned their tea.

*My tidied-up notes for this chapter: [Electrical Fundamentals, Cables and Protection](../reference/electricity.md), starting with [the four equations you actually need](../reference/electricity.md#the-four-equations).*

---

Previous: [The Workbench Ledger](00-front-matter.md) · Next: [Fire and the Kettle: A Kettle with a Dynamo](02-fire-and-kettle.md)

[Back to the contents](../index.md)
