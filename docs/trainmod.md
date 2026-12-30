# jrddunbr's trainmod (optional)

Baughn 2026-12-06 (board #89): the field wagon is the only way a train runs through stopped time.

- **Build:** compileOnly on trainmod's public API jar (`jrddunbr:trainmod:<v>-mc26.3:api`, from its GitHub release assets
  through an ivy repository in build.gradle); the full jar goes into run/mods for the GameTests. NeoForge .119
  (trainmod needs .115+). The mod's dependency on trainmod is optional, ordered after it.
- **No trainmod class loads without trainmod.** `compat/trainmod/Trains.isCar` compares the class name; `Consists`,
  `FieldWagon` and `Trackside`
  (the only users of the API) are touched only for its cars, behind `ModList.isLoaded` or for blocks of its own tags.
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
- **Signals and defect detectors**: where time is stopped only Rift types work, plain ones wait like any block (Baughn and
  jrddunbr 2026-12-29). The types are data (`data/stasisdelvers/trainmod/*_type`; the signals copy trainmod's own with a
  violet collar under the head: in the grey only brightness tells, and a lighter housing drowned the lamps; they need every aspect trainmod has: if it adds one, add it), each crafted from its plain kit and a rift
  crystal. The tag `#stasisdelvers:rift` of each type registry says which run (`compat/trainmod/Trackside`): signals by
  block ticks (`UnboundTicks.runs`), detectors as block entities (`Stasis.exemptBlockEntity`). A recipe's result carries
  the type's name as `item_name`, or crafted and picked-up kits don't stack. trainmod's `color_position_signal` recipe is
  overridden to take only a plain searchlight (it took a Rift one and lost its crystal).
- **Switch stands and turnouts** all work in stopped land (Baughn 2026-12-30, "for now"): block tag
  `#stasisdelvers:unbound_ticks`. A turnout trainmod adds needs its id there. Branch `rift-stands` has the other rule
  (only a Rift stand throws there).
- **Unbound ticks:** a column is let through while one waits in it, each noted by position (one lamp gone mustn't shut out
  another); ticks saved with a chunk are noted as it starts ticking.
- **Catenary** recipes take a rift crystal (`#stasisdelvers:rift_crystals`; overrides in data/trainmod/recipe with a
  mod_loaded condition). It is trainmod's own grid, so it powers trains through stopped land; the crystal pays for that.
- **Tests:** `train_consist_one_body`, `field_wagon_holds_train`, `field_wagon_rider_held`, `field_wagon_dock_charges`,
  `trackside_*`. Without trainmod in run/mods only these fail (trainmod missing).
