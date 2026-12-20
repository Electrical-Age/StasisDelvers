---
navigation:
  title: "Peak Loads: The Desk That Eats a Plant"
  parent: diary.md
  position: 12
  icon: eln:electrical_anvil
---

# Peak Loads: The Desk That Eats a Plant

**Day 24 — Stability at the fencepost: 22 %**

The stillness crept past the north culvert this morning. Twenty-two percent at the post now, and no spare steel coming up from the valley. That made it a bad morning for my good pick to hit its fourth life. Every time I took it to the old anvil the smith's price climbed, until today the iron simply refused with *Too expensive!* Steel does not get tired, Kid. That ratchet is a smith's superstition hammered into the block, and I was not about to lose a good pick to it.

So I built the **[Electrical Anvil](../reference/peak-loads.md#the-electrical-anvil)**: a proper workshop desk with a vice, an arc welder and a lamp over the plate. Lay the tool on the plate, put its material beside it, and the arc builds the worn steel back up. It spends no experience and has no ratchet. If anything, an old tool comes off the plate a little *easier* to work than it went on. It takes tougher metal than mild iron to build, so plan on a **Macerator** and a **Plate Machine** first.

The catch is the welder. It connects on its **back plate** and wants **400 V**, stepped up from the steam plant's 48 V bus. Push it past **520 V** and it burns. Electrically it is a **32 Ω** load, which means **five kilowatts** at 400 V and less as the line sags, falling with the square of the voltage. Five kilowatts is more than my whole steam plant makes.

The first time I struck an arc straight off the plant, the house lights went brown, the turbine moaned, and the desk quit after a second with *Supply sagging*. It held off a second, tried again, browned the shed out again, and quit again. All afternoon.

The welder is not greedy all the time, though. It works in bursts of **20 kJ**, roughly four seconds of arc, two bursts for each unit of repair material to restore a quarter of the tool. Between bursts it rests at least three seconds, and between tools it pulls nothing at all. Before each burst it waits for **380 V** on the line, or **372 V** once the voltage has sat steady for two seconds. If the line drops under **360 V**, it pauses with *Supply sagging*, keeps every bit of its progress, waits a second, and watches the voltage climb again.

My plant makes plenty of energy over a minute. It just cannot deliver it fast enough in those four seconds. That is a **peak load**, and there are two ways to meet one: a generator sized for the peak, or a store that fills slowly and empties fast.

A full station bus would shrug this off. Pity the Regional Grid is a museum piece now.

Batteries are built for a steady draw, and they wear when you yank on them. What handles a short, heavy punch is a **[capacitor](../reference/peak-loads.md#capacitors)**—a jar that fills while the desk rests and dumps its charge in a rush when the arc strikes. There is a catch: the desk only gets the energy a capacitor holds between 400 V and the 360 V where it lets go, a small slice of the whole.

The big one is the **[Capacitor Bank](../reference/peak-loads.md#capacitor-bank)**: six fat cans on a steel rack, **1.44 F** and rated **500 V**. Drive it above **650 V**, or cook it more than **75 K** over room air through its 0.1 Ω internal resistance, and it blows—leaving a wreck you can only break for scrap (only if explosions are switched off does it merely burn out for a **Dielectric** to patch). Its **plus** goes to the line and its **minus** to a **Ground Cable**.

Do not mistake it for a battery, mind. It leaks through roughly 1.25 kΩ inside, about **128 W** at 400 V. Leave it disconnected for an hour and two percent is left; by morning it is flat. It is for the punch, not the pantry.

Watch the inrush, too. The first time I hooked an empty capacitor straight to a stiff 400 V line, the cable went cherry red and burnt through before I could reach the lever. An empty capacitor is a dead short until it fills. A **Large Rheostat** in series is the obvious tamer, but know this about it: it scales with its control signal: with nothing on its control pin it sits at its full value, but drive the pin to 0 V and it drops to about **1 %** of it, barely more than bare wire.

At the bench itself, lay the worn tool in the **left** slot and its repair material in the **right**. A plain unenchanted copy of the tool works in the right slot as well. Enchanted books and enchanted gear are turned away there. If something is missing or wrong, the bench tells you plainly: *Idle*, *Needs repair material*, or *Cannot repair*. Once it has power and stock, it steps through *Waiting for 380 V*, *Welding*, *Between bursts: waiting for 380 V*, and finally *Repaired*.

Every repair step knocks the old anvil penalty down a notch, from 31 to 15, 7, 3, 1, and 0, stopping only at the floor set by the enchantments on the tool. It never raises the cost. If you want a name cut into the head, type it and press Enter. Engraving costs **2 kJ**.

Once I tamed the charging current and gave the desk enough capacitance to ride out the arc, the pick came off the plate whole again, its old name fresh on the steel. The house lights did not even flicker, and the quiet outside the fencepost can wait another day.

*My tidied-up notes for this chapter: [Peak Loads, Capacitors and the Electrical Anvil](../reference/peak-loads.md).*

---

Previous: [The Real Steam Plant: The Day the Valve Sang](09-steam-plant.md) · Next: [The Array on the Knoll: Sun Inside the Bubble](14-solar.md)

[Reference index](../reference.md) · [Back to the contents](../index.md)
