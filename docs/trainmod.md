# jrddunbr's trainmod (optional)

Baughn 2026-12-06 (board #89): the field wagon is the only way a train runs through stopped time.

- **Build:** compileOnly on trainmod's public API jar (`jrddunbr:trainmod:<v>:api`, from its GitHub release assets
  through an ivy repository in build.gradle); the full jar goes into run/mods for the GameTests. NeoForge .119
  (trainmod needs .115+). The mod's dependency on trainmod is optional, ordered after it.
- **No trainmod class loads without trainmod.** `compat/trainmod/Trains.isCar` compares the class name; `Consists`
  and `FieldWagon` (the only users of the API) are touched only for its cars or behind `ModList.isLoaded`.
- **One body** (`Trains.state`, once a tick per consist per level): trainmod moves a whole consist from one car's tick,
  so every car is frozen if any car would be by its own place, unless a `Trains.Hold` holds the train (HELD: runs 1x
  everywhere, even in slow fields). A parked train (standing, nothing aboard, conductors count) isn't held. Riders and
  mobs aboard a held train ride its time (`Freezing`, `PlayerRates`, `Stasis.frozenUnheld`); when a hold lets go in
  stopped land, riders get the grace period (`Freezing.trainLetGo`). Grip Gloves hold no train car (`Grip.holdable`).
  The cars' `HELD` attachment is synced for the St. Elmo's fire (`client/HeldTrains`).
- **Field wagon** (`FieldWagon`, a railcar registered with trainmod's `RailcarType`): 960 kJ built-in store (state tag
  `energy`), pays 40 W × each car's hazard factor (`Freezing.trainDrain`: outer zone ×3, deep/mist/storm ×2,
  ×(1 + Static feeding)) while it holds; several wagons share the draw by charge. Warns riders below 10 %.
  **Field Wagon Dock**: FE store (insert-only, Energy.BLOCK), charges standing wagons within 3 blocks at 1.6 kW,
  counting its own ticks (slow fields: the field's share).
- **Signal lamps** tick in stopped land: block tag `#stasisdelvers:unbound_ticks` (`UnboundTicks`: the tick, not
  the place; the column gate lets through columns holding one). Signal and catenary recipes take a rift crystal
  (`#stasisdelvers:rift_crystals`; overrides in data/trainmod/recipe with a mod_loaded condition). The catenary is
  trainmod's own grid, so it powers trains through stopped land; the crystal pays for that.
- **Tests:** `train_consist_one_body`, `field_wagon_holds_train`, `field_wagon_rider_held`, `field_wagon_dock_charges`,
  `train_signals_unbound`. Without trainmod in run/mods only these fail (trainmod missing).
