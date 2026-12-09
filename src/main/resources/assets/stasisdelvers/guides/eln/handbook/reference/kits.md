---
navigation:
  title: Kits and the Toolbag
  parent: reference.md
  position: 16
  icon: eln:toolbag
item_ids:
  - eln:toolbag
  - eln:pipe_kit_iron
  - eln:pipe_kit_alloy
  - eln:pipe_bender_48v
  - eln:pipe_bender_230v
  - eln:cable_kit_signal
  - eln:cable_kit_lv
  - eln:cable_kit_mv
  - eln:cable_kit_hv
  - eln:cable_kit_vhv
  - eln:cable_kit_1kv
  - eln:cable_kit_thermal
  - eln:cable_kit_bus
---

# Kits and the Toolbag

*What a kit holds, how to fill, split and carry one. Laying a route is in [Voltage tiers and cables](electricity.md#voltage-tiers-and-cables) and [Plumbing and hardware](steam.md#plumbing-and-hardware).*

## Every kit

* **Stock:** A kit is one item holding a length of cable, or a stock of pipe metal. A route takes what it lays; laying the last of it uses the kit up.
* **Kits merge:** Kits of one kind pour into each other wherever they meet: in your inventory (into the one in your hand first), in the Toolbag, on shift-click, in a chest as you close it, kit clicked onto kit, and on pickup. You only carry a second kit of a kind once the first is full.
* **Splitting:** To give someone stock, craft a new kit and throw it. A kit left in your inventory merges into yours within a second.
* **Filling:** Kits that take loose units (below) take one from each grid slot, whatever its stack size. To pour in a whole stack, click it onto the kit, or the kit onto it.
* **Unrolling:** A kit that unrolls gives back one unit when alone in the grid and keeps the rest; shift-click unrolls it all.
* **Breaking:** A cable or pipe you break drops a kit of what it was. A burnt cable or a burst pipe drops nothing.

## Cable kits

* **Kind:** The item is the tier. A power kit also carries a cross-section and a colour, fixed when it is made: the hand recipes make the tier's preset, and a **Wire Drawing Machine** makes any other. Kits that differ in either are different kinds and don't merge.
* **Loose cable:** Signal, Field Bus and Copper Thermal Cable, and any leftover Low to Very High Voltage Cable, go into a preset kit of their tier, a block each. Only signal, bus and thermal kits unroll back into them. Power kits don't unroll, and drawn kits take no loose cable.
* **1 kV:** Its own tier, for [solar strings](solar.md#the-1-kv-cable). The jacket is always red and black, so 1 kV kits of one cross-section always merge.

## Pipe kits

* **One kit per metal:** An **Iron Pipe Kit** or **Alloy Pipe Kit** holds metal, not pipe. What it lays is a setting on the kit. Kits of one metal merge whatever their settings; the kit poured into keeps its own.
* **Setting:** Sneak-right-click in the air with the kit for its radial: size (0.5 to 2, or XL), then wall (standard or light). Any kit takes any setting; the benders' limits apply only to what they bend. A change mid-route ends the route.
* **Cost:** A block of pipe takes **size²** blocks of size-1 stock. XL counts as size 6. A light wall takes **40 %** of the metal and is rated at 40 % of the pressure.
* **Getting it back:** Breaking a pipe returns exactly the stock it took.
* **By hand:** Rolled iron plates only, two per block of size-1 pipe (an odd plate in the grid crafts nothing). Alloy goes into a kit only at the 230V Pipe Bender. Either kit unrolls into its plates.
* **Fittings:** A fitting that builds its own stub of pipe takes it from a kit of that metal anywhere in your inventory, Toolbag included.

## Pipe Benders

* **48V Pipe Bender:** iron, up to size 1.25.
* **230V Pipe Bender:** iron and alloy, every size and XL. The only source of alloy pipe.
* **Running:** Power goes on the back. Set size, wall and length in its screen; the metal is whatever plates you load. It bends one kit per Start, topping up a kit of the same metal left in the output slot. Changing the pipe or the length scraps what it has bent.
* **Cheaper:** A plate goes half as far again as by hand: a block of pipe costs a third less metal.
* **Unrolling:** Any pipe kit unrolls into plates at the bender's rate, so a hand-filled iron kit gives back two thirds of its plates.

## The Toolbag

* **What it's for:** Carry every kit in one slot, and switch kind, size and colour from one radial. It takes cable and pipe kits and a pair of vanilla shears. Track Kits stay out.
* **Opening:** Right-click in the air for its screen. Sneak-right-click anywhere for its radial: kind (pipe metal or cable voltage), then cross-section or size, then colour or wall. Cables offer only the kits in the bag; pipe offers every size and wall from that metal's stock.
* **Laying:** Right-click a cable or pipe already laid and the bag takes that kind and starts there. Right-click any other block and the radial opens; the route starts there once you pick. All the bag's kits of the kind lay as one.
* **Mid-route:** Sneak-click opens the radial, with **Undo** and **Cancel**, instead of undoing. Switching kind keeps your waypoints, cable to cable or pipe to pipe; switching between cable and pipe starts over.
* **Shears:** Left-click a cable or pipe to start a cut. The red outline follows your aim along the run and stops at a junction, fitting or device. Left-click again to cut: the length goes back into the bag as kits, and what doesn't fit drops at your feet. Each cut costs the shears a point of wear. Right-click cancels. A left-click with the bag never breaks a block.
