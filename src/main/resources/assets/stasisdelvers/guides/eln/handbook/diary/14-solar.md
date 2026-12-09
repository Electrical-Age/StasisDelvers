---
navigation:
  title: "The Array on the Knoll: Sun Inside the Bubble"
  parent: diary.md
  position: 14
  icon: eln:2x3_solar_panel
---

# The Array on the Knoll: Sun Inside the Bubble

**Day 27 — Stability at the fencepost: 19%**

The last open coal seam on the east side went grey on Monday. I walked down to look at it this morning: the pick marks still bright in the face, a lamp hanging on its nail, and the whole gallery as still as a photograph. The steam plant has perhaps a fortnight of coal in the bunker, and then it is wood, and then it is nothing.

But the sun still comes up inside the tower's bubble. So today I built panels.

The **2x3 Solar Panel** is the big one: six cells on a frame the size of a garden shed roof. Its tooltip promises **520 W at 88 V** on a hot noon and an open-circuit voltage that climbs as the panel gets colder. I put the first one up on the knoll behind the shed, flat to the sky, and before I built anything clever I wired it straight onto the cellar bank to see what it would do.

It gave about six amps. Six amps at the bank's voltage is three hundred watts or so, and the Multimeter said the panel's best was nearly twice that. A solar panel is not a battery, Kid, and it is not a dynamo either. It pushes the same current whatever you ask of it, right up to a knee, and past the knee the current falls off a cliff. The best power sits just below that knee, near 88 V on a hot day. Wired straight onto 48 V I was taking the current at barely half the voltage it wanted. Worse, it never stops pushing. A full bank gets its six amps all the same, and you will remember what I wrote about gassing.

What sits between a panel and a battery is a **charge controller**. The Ministry drawings call it an **MPPT Charge Controller**, for maximum power point tracking. It is a step-down converter that feels its way to the top of the curve and holds the panels there, and holds the bank at its charge voltage. There are two. The plain one, orange stripe, takes **350 V** of panels and **2 kW**. The **Advanced** one, gold stripe, takes **700 V** and **8 kW**, and finds the peak properly instead of hunting round it. I built the Advanced one and bolted it to the shed wall.

Four terminals, facing it: panels **+** on top, panels **−** on the left, battery **+** at the bottom, battery **−** on the right. Red caps for plus, blue for minus. Wire it backwards and nothing flows, which is more mercy than most of this kit shows.

Then I got ambitious. Five 2x3 panels in a row on the knoll, plus of one to minus of the next, a single string. In series their voltages add, and a long string means few amps and thin wire. I had a spool of grey **400 V** cable left over from the anvil, and I did the sum on the back of an envelope while the panels baked in the afternoon sun. Jade said each one stood at about 102 V open circuit. Five of those is 510 V. Grey cable trips at 1.3 times 400, 520 V. Under it. Good enough, I said, and laid it.

I finished by lantern light after sundown, and out of pure habit from the cellar bank I staked a **Ground Cable** onto the string's minus end. Then I went in for my tea.

> **Picture to come:** Five 2x3 Solar Panels in a row on a grassy knoll, wired in series, a grey 400 V cable run down the slope to an Advanced MPPT Charge Controller (gold stripe, lit display) on a shed wall, and a cable from its bottom and right terminals to the cellar.

**Day 28 — Stability at the fencepost: 18%**

I woke to the smell of burning rubber and went out in my socks.

The grey run from the top of the string down to the controller's panel plus had burnt black along half its length, and the controller sat dark on the wall with *No input* on its screen. The controller itself was fine. The cable had gone.

Here is what I got wrong, and it took two mugs of tea to see all of it.

First, I measured on a **hot** afternoon. A panel's open-circuit voltage falls as it warms, about a third of a percent for every degree. Sunlight heats a panel some twenty-five degrees over the air, and the air on the knoll is not warm. Overnight the panels cooled right down to the air. The 2x3's tooltip says it plainly: **110 V** open circuit at 20 °C, **125 V** at −20 °C. On a 10 °C night it is **114 V** a panel in full sun, and five of those is **570 V**. Even half-lit at dawn, still cold, the string had more than 520 V in it.

Second, I left the controller's **charge current** where the factory set it, **5 A**. That is a small bank's worth, and five panels make far more, even at dawn. When the controller can't take what the panels offer, whether the bank is full, the current is at its limit or it is at its rated power, it doesn't throw the surplus away. It walks the panels up their curve toward open circuit, where they make less. When I came out, its screen had read **At charge current** since sunrise, and my string had been standing within a few volts of the most it could make.

Third, that Ground Cable. Insulation counts its volts to ground. With the minus end staked down, the plus end of the string stood at the whole string's voltage, and grey cable doesn't argue with that.

The rule, then, and I have written it on the shed door in chalk: **take the open-circuit voltage of a cold panel, times the panels in the string, and keep it under the controller's rating and under every cable's trip.** The coldest a panel gets is the air it stands in, at night, so that is the number. The Advanced controller's 700 V takes five 2x3 panels in the coldest weather the hills can throw, but grey cable takes four.

So I tore out the grey and laid the string again with the **1kV Cable Kit**, the red and black twist the Ministry made for solar strings. It trips at **1.3 kV**, and five cold panels don't come near that. Then I opened the controller and set the charge current for the cellar bank instead of leaving it on the factory's guess. The rest of what the array can make waits for a bigger bank. The full table of panels per string, by temperature and cable, is in the reference.

## The Sun That Isn't the World's

That evening something odd happened.

I had been up since four and I turned in at dusk. When I woke, the shed was full of light. I went out to the knoll and the array was making power, the controller **Tracking**, its display glowing. Beyond the tower's edge the grey still hung in its everlasting sunset over the stopped birches, and by the world's time it was the middle of the night. Morning in here, and nowhere else.

A tower's field keeps its own clock. When everyone inside it sleeps, only that field's clock moves on to morning; the world's doesn't. And the panels don't read the world's sun. They read the sun where they stand: the field's sun, the one I can see from the shed door. They got their dawn when I did.

I had also left a spare small panel out past the fence, in the stopped land, to see what it would do. It does nothing. It is frozen like the birches, under that same stuck sunset. Panels inside the bubble or not at all.

Tonight the steam plant is cold for the first time in a month, the bank is filling off the knoll, and the bunker of coal is a reserve instead of a countdown.

*My tidied-up notes for this chapter: [Solar Panels, MPPT Controllers and String Design](../reference/solar.md).*

---

Previous: [Peak Loads: The Desk That Eats a Plant](12-peak-loads.md)

[Reference index](../reference.md) · [Back to the contents](../index.md)
