---
navigation:
  title: Kits and the Toolbag
  parent: reference.md
  position: 16
  icon: eln:toolbag
item_ids:
  - eln:toolbag
  - eln:pipe_bender_48v
  - eln:pipe_bender_230v
  - eln:pipe_kit_large_alloy
---

# Kits and the Toolbag

*What a kit holds, how to fill, split and carry one. Laying a route is in [Voltage tiers and cables](electricity.md#voltage-tiers-and-cables) and [Plumbing and hardware](steam.md#plumbing-and-hardware).*

## Every kit

* **Stock:** A kit holds a length of cable or a stock of pipe metal. Laying a route spends it; the last of it uses the kit up.
* **Kits merge:** Kits of one kind merge wherever they meet: in your inventory, in the Toolbag, on shift-click, on pickup, kit clicked onto kit, and in a chest as you close it. In your inventory, the kit in your hand fills first. You only carry a second kit of a kind once the first is full.
* **Splitting:** A kit can't be split. To give someone stock, craft a new kit and press **Q** over the crafting result slot to drop it. Taken out by hand, it merges into your kit.
* **Filling:** In a crafting grid, fillable kits (below) take one unit per slot, whatever the stack size. To load a whole stack at once, click it onto the kit or the kit onto it; units that don't make a whole block stay behind.
* **Unrolling:** A kit that unrolls gives back one unit when alone in the grid and keeps the rest; shift-click unrolls it all.
* **Breaking:** A cable or pipe you break drops a kit of what it was. A burnt cable or a burst pipe drops nothing.

## Cable kits

* **Kind:** The item is the tier. A power kit also carries a cross-section and a colour, fixed when made. Hand recipes make the tier's preset; a **Wire Drawing Machine** makes any other. Kits that differ in cross-section or colour don't merge.
* **Loose cable:** Signal, Field Bus and Copper Thermal Cable, and old Low to Very High Voltage Cable from before kits, load into a preset kit of their tier, one block each. Only signal, bus and thermal kits unroll back to loose cable. Power kits don't unroll, and drawn kits take no loose cable.
* **1 kV:** Its own tier, for [solar strings](solar.md#the-1-kv-cable). The jacket is always red and black, so 1 kV kits of one cross-section always merge.

## Pipe kits

* **One kit per metal:** An **Iron Pipe Kit** or **Alloy Pipe Kit** holds metal, not pipe; what it lays is a setting on the kit. Kits of one metal merge whatever their settings, and the receiving kit keeps its setting. Merged in a crafting grid, the result takes the setting of the kit in the last slot.
* **Setting:** Sneak-right-click in the air for the radial: size from 0.5 to 2 or XL, then standard or light wall. Any kit takes any setting, whoever made it. Changing settings mid-route ends the route.
* **Cost:** A block of pipe takes **size²** blocks of size-1 stock. XL counts as size 6. A light wall uses **40 %** of the metal for 40 % of the pressure rating.
* **Getting it back:** Breaking a pipe returns exactly the stock it took.
* **By hand:** Rolled iron plates only, two per block of size-1 pipe; an odd plate crafts nothing. Alloy only goes into a kit at the 230 V Pipe Bender. Both kits unroll back into plates, at the bender's rate below.
* **Fittings:** A safety, purge or breather valve fitted on a tank's top stands on a half-block stub of pipe. The stub comes from a kit of the tank's metal anywhere in your inventory, Toolbag included.

## Pipe Benders

* **48 V Pipe Bender:** iron, up to size 1.25. That limits only the kit it hands you; the kit's stock can be set to any size afterwards.
* **230 V Pipe Bender:** iron and alloy, every size and XL. The only source of alloy pipe.
* **Running:** Power goes on the back. Set size, wall and length in its screen; the metal is whatever plates you load. It bends one kit per Start, topping up a kit of the same metal left in the output slot and setting it to the bender's pipe. Changing the pipe or the length scraps the kit in progress; a finished kit in the output slot is safe.
* **Cheaper:** Bending uses a third less metal than crafting by hand.
* **Unrolling:** Any pipe kit unrolls into plates at the bender's rate, so a hand-filled iron kit gives back two thirds of its plates. Less than one plate's worth stays in the kit.

## The Toolbag

* **What it's for:** Carry every kit in one slot and switch kind, size and colour from one radial. Holds cable kits, pipe kits and vanilla shears. Track Kits stay out.
* **Opening:** Right-click in the air for its screen. Sneak-right-click anywhere for its radial: pipe metal or cable tier, then cross-section or size, then colour or wall. Cables show only kits in the bag; pipe offers every size and wall for any metal in stock.
* **Laying:** Right-click an existing cable or pipe to match its kind and start there. With no route under way, right-click a signal, bus or thermal port and the bag starts with the kit that fits it. A pipe port or power terminal opens the radial with only the kits that fit, and any other block opens the full radial; the route starts there once you pick. All kits of that kind in the bag lay as one.
* **Mid-route:** Sneak-right-click opens the radial with **Undo** and **Cancel**, instead of undoing directly. Switching cable to cable or pipe to pipe keeps your waypoints; switching between cable and pipe starts over.
* **Shears:** Left-click a cable or pipe to start a cut. The red outline follows your aim along the run and stops at a junction, fitting or device. Left-click again to cut: stock returns to the bag as kits, and overflow drops at your feet. Each cut costs 1 durability. Right-click cancels. Left-clicking with the bag never breaks a block.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
