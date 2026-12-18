---
navigation:
  title: Riftstone Rooms
  parent: reference.md
  position: 15
  icon: stasisdelvers:chronal_accelerator
item_ids:
  - stasisdelvers:riftstone
  - stasisdelvers:chronal_accelerator
  - stasisdelvers:chronal_damper
  - stasisdelvers:refined_riftstone
  - stasisdelvers:riftstone_glass
  - stasisdelvers:riftstone_door
---

# Riftstone Rooms: the Accelerator and the Damper

*A sealed room of riftstone keeps its own time. A **Chronal Accelerator** in its wall runs it fast, even in stopped land. A **Chronal Damper** runs it slow, or stops it, even where everything else runs.*

## The room

* **Walls:** Riftstone, Refined Riftstone, Riftstone Glass, shut Riftstone Doors, and the accelerators and dampers themselves. Anything else is a hole: vanilla glass, other doors, trapdoors, cables, Riftstone Vein and the riftstone ores.
* **Floor and ceiling** count as wall too: the room is a closed box, every side.
* **The machine** sits in the wall and takes the room on one of its sides: the first that is sealed, trying down, up, north, south, west, east in that order. In a wall shared by two rooms it may take the wrong one, so give each machine a wall with open air on its far side. A damper beside an accelerated room especially.
* **Size:** at most **16 blocks** inside along each axis. Everything inside counts towards the volume, furniture and machines too.
* **Volume cap:** **512 blocks** with plain walls. Each refined block in the walls raises it, up to **1728** with every wall block refined. Glass, doors and the machine aren't refined, so in practice the cap is a little under that.
* **What counts for the share:** only wall blocks that touch the inside by a face. The box's edges and corners don't count either way, so plain riftstone there costs nothing. Riftstone, glass or doors standing inside the room are wall too: they count in the share, not the volume.
* **Checks:** every **2 s**, and on every lever click. Breaking a wall block ends the room at the next check.

Clicking the lever shows the setting and the room's state on the action bar. There is no Jade line. Every click moves the lever. To read a room without leaving it changed: sneak-click at the bottom setting, where it stays put; sneak-click then click at the top; click then sneak-click anywhere else. Between the two clicks, the setting is a step off for a moment.

| Message | Meaning |
|---|---|
| `Set to 0.5× — no sealed riftstone room next to it.` | A hole, an open door, wider than 16, or more than 1728 blocks. Starts with `Off —` when off. |
| `Set to 0.5× — room too big: N blocks, max M (walls of Refined Riftstone allow more).` | Refine more of the walls, or make it smaller. `Off —` when off. |
| `Running at 2.0× in N blocks — W, S s stored.` | Working at its setting, then its draw and how long its store holds at that draw. |
| `Set to 3.0×, now at 2.0× in N blocks — needs W, S s stored.` | Short of power for its setting: it runs at the nearest setting its store carries. |
| `Time stopped in N blocks — W, S s stored.` | A damper holding the room stopped. |
| `Set to 0.5×, no power — needs W.` | Its store holds less than 2 s of its lowest setting. |
| `Set to 0.5×, power ran short — retrying in N s, needs W.` | Waiting after a shortage. |
| `Set to 0.5×, starting in N blocks — W, S s stored.` | It has power and is about to start. |
| `Off — N-block room.` | A damper at off. |

The machine glows while it holds its room.

## The lever

* **Right-click:** one step up. Past the top it goes round to the bottom.
* **Sneak + right-click:** one step down.

| Machine | Steps | Starts at |
|---|---|---|
| **Chronal Accelerator** | 1× to **10×**, in half steps | 2× |
| **Chronal Damper** | off, 0.5×, 0.25×, 0.1×, **stopped** | stopped |

## The Chronal Accelerator

* Everything in the room runs at its rate: crops, furnaces, mobs, and EA machines too, which draw that much more power.
* **In stopped land** the room runs, even at 1×. Outside its walls the land stays stopped.
* **In a tower's field** the room takes whichever is faster, the field or the room.
* **Players** inside run at most 3×. A full time suit or a chronal anchor keeps you at 1×.
* It does nothing in a rift.

## The Chronal Damper

* Its rate is a **ceiling** on the room, wherever the room is: running land, inside a tower's field, the Nether.
* **In stopped land** it does nothing by itself: the room is stopped already. With an accelerator on the same room, the room runs, at the damper's rate.
* **EA machines** in a slowed room run at their normal speed. In a stopped room they stop.
* **Players** in a slowed room move slowly. A full time suit keeps you at 1×, and so does any suit that would keep you going in stopped land: a charged chest piece, or a charged Rift Pendant in its place. Pieces out of charge just drop out.
* A **stopped** room is stopped land. That same suit keeps you going and draws its charge, as outside; a chronal anchor doesn't help. Walk in unsuited and you freeze at once: *Freezing!* on the action bar, a statue in about **5 s**.
* If the room stops while you are inside, you get **10 s**: *Time stops in this room. Get out, or wear a suit!*, then, unsuited, a countdown, *Time stops here: N s to safety*.

## Power

Forge Energy, from any side: put an EA **Energy Exporter** with its **back** against the machine, outside the wall. EA power goes into its front; FE comes out of its back only. The exporter gives 4/3 FE for every joule, the rate the machine counts in, so the watts below are what it takes from your EA line.

* **In stopped land** EA gear is frozen: cables, machines and exporters alike. It runs inside a tower's field, in the spawn area, on utility poles with a stasis anchor, and, for wiring only (cables, batteries, exporters, switches, relays, fuses), in a lance's yard. Set the machine's wall where the exporter behind it stands in one of those.
* **Machines inside** run with the room, but a cable through the wall is a hole. Power them from inside: carry in charged batteries (a mined battery keeps its charge), or generate in there.

`Draw (W) = 2 × room volume × factor × (1 − 0.5 × refined share of the walls)`

| Accelerator | factor | | Damper | factor |
|---|---:|---|---|---:|
| 1× | 1 | | 0.5× | 0.3 |
| 2× | 4 | | 0.25× | 0.6 |
| 5× | 25 | | 0.1× | 1 |
| 10× | 100 | | stopped | 2 |

An accelerator's factor is its rate squared (1.5×: 2.25; 3×: 9). A damper's is log10(1 ÷ rate) between 0.1× and 1×, and 2 when stopped.

* Example, an 18-block room with plain walls: accelerator 36 W at 1×, 144 W at 2×, 3.6 kW at 10×; damper 72 W stopped, 36 W at 0.1×.
* Refined walls halve the draw when every wall block is refined.
* **Store:** holds 10 s at its top setting, minimum 1000 FE. Charge persists across saves.
* **Starting**, or moving to a dearer setting, needs **2 s** of that setting's draw in store.
* **Short of power:** steps towards plain time—an accelerator down towards 1×, a damper towards 0.5×—then drops the room. It waits **60 s** before retrying, doubling on each shortage up to **10 min**. Moving the lever clears the wait.

## Pairing rooms

* **Each room keeps its own time.** Riftstone walls are walls to both machines, so a damper's room built **inside** or **beside** an accelerated room has its own blocks and its own rate. Time doesn't leak through a shut wall.
* A slow store room inside a fast workshop: the workshop's accelerator in its outer wall, the store's damper in the store's own wall.
* **Two machines on the same room:** the damper wins. Two dampers: the slower wins. Don't put two accelerators on one room: both draw power, and the room runs at whichever last changed, not the faster. Forming the room, moving a lever, stepping down for want of power, or changing shape all count as a change; after a restart the order starts afresh.

## Doors and airlocks

* **Time is by the block you stand in.** There is no blending at a wall: one step through the door and you are wholly in the other time.
* **An open door ends the room.** At the next check, within 2 s, the whole room drops—not just the doorway—and everything inside returns to the land's time.
  * An accelerated room in stopped land **freezes**, and anyone unsuited in it starts to freeze **with no warning**.
  * A damper's room in running land runs again.
* **Shut the door** and the room comes back within 2 s, if its store holds 2 s of draw.
* **The airlock:** a small vestibule, walled, floored and roofed in riftstone or riftstone glass, with a riftstone door to the room and a riftstone door out.
  * Shut the outer door before you open the inner one. While the inner door is open, the vestibule **joins the room** and the room stays up.
  * The joined room must still fit: 16 blocks across, under the volume cap, and the machine pays for the extra blocks. The vestibule's plain walls lower the refined share. If it can't, the room steps down or goes out.
  * **Never open both doors at once.**
  * Opening the inner door puts the vestibule in the room's time. Wear a suit before entering a stopped room.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
