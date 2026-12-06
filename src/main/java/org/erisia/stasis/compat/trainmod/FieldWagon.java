package org.erisia.stasis.compat.trainmod;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.erisia.stasis.StasisDelvers;
import org.ja4.trainmod.api.RailcarBehavior;
import org.ja4.trainmod.api.RailcarType;

import java.util.ArrayList;
import java.util.List;

/**
 * The field wagon (Baughn 2026-12-06, Discord 1579185120760434723, 1579186289448591413): "a set of batteries plus a
 * compact tower" on a trainmod car. It makes no field; it holds its whole train through stopped and slow time (Trains),
 * the only way a train runs there, paying 40 W per car of the consist (itself included) from its built-in rack-mount
 * batteries (960 kJ: four EA Capacity Oriented Batteries' worth, not detachable). Several wagons in one consist add their
 * stores and share the draw in proportion to their charge (no faster). Empty, the train freezes where it stands.
 * Charged at a Field Wagon Dock (FieldWagonDockBlockEntity) while it stands still beside it.
 *
 * <p>Registered only when trainmod is loaded (StasisDelvers): this class and the dock's load trainmod's API.
 */
public final class FieldWagon {
    private FieldWagon() {
    }

    /** Draw per car of the consist while holding it (W). */
    public static final double W_PER_CAR = 40;
    /** The store (J): 4 x EA's Capacity Oriented Battery, ~240 kJ each. */
    public static final double CAPACITY = 960_000;
    /** The share of the store below which riders are warned. */
    static final double LOW = 0.1;

    /** The car's state tag key for its charge (J, double). */
    public static final String ENERGY = "energy";

    static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(StasisDelvers.MODID);
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(StasisDelvers.MODID);
    static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(StasisDelvers.MODID);
    static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, StasisDelvers.MODID);

    /**
     * An FM flatcar's footprint (0.9 wide, 2.5 long), taller for its battery racks and mast (1.5: the model can't
     * reach higher, block models end at 32 units). The body box keeps clear of the couplers at the ends; the handbrake
     * wheel stands at the rear end, as on trainmod's own cars.
     */
    public static final RailcarType.Registration WAGON = RailcarType.register(ENTITIES, ITEMS, "field_wagon",
        new RailcarType.Definition(Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "field_wagon_body"), 0.9f, 1.5f, 2.5f,
            List.of(new AABB(-0.45, 0.25, -1.1, 0.45, 1.5, 1.1)),
            new AABB(0.12, 0.52, -1.25, 0.46, 0.86, -1.12)), Behavior::new);

    public static final DeferredBlock<FieldWagonDockBlock> DOCK = BLOCKS.registerBlock("field_wagon_dock", FieldWagonDockBlock::new,
        p -> p.mapColor(net.minecraft.world.level.material.MapColor.COLOR_PURPLE).strength(3.5f, 6f)
            .sound(net.minecraft.world.level.block.SoundType.METAL));
    public static final DeferredItem<BlockItem> DOCK_ITEM = ITEMS.registerSimpleBlockItem(DOCK);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FieldWagonDockBlockEntity>> DOCK_ENTITY =
        BLOCK_ENTITIES.register("field_wagon_dock", () -> new BlockEntityType<>(FieldWagonDockBlockEntity::new, DOCK.get()));

    /** Stasis's creative tab (StasisRegistry.TABS "main"), which lists only StasisRegistry's own items by itself. */
    private static final ResourceKey<CreativeModeTab> TAB = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
        Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "main"));

    /** From StasisDelvers' constructor, only when trainmod is loaded. */
    public static void register(IEventBus modBus) {
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        modBus.addListener(RegisterCapabilitiesEvent.class, e -> e.registerBlock(Capabilities.Energy.BLOCK,
            (level, pos, state, be, side) -> be instanceof FieldWagonDockBlockEntity d ? d.energy() : null, DOCK.get()));
        modBus.addListener(BuildCreativeModeTabContentsEvent.class, e -> {
            if (e.getTabKey().equals(TAB)) {
                e.accept(WAGON.item().get());
                e.accept(DOCK_ITEM.get());
            }
        });
        Trains.HOLDS.add(FieldWagon::hold);
    }

    /** A wagon's charge (J), 0 if it isn't a live wagon (a bad tag value reads as empty). */
    public static double energy(Entity car) {
        return WAGON.state(car).map(FieldWagon::energy).orElse(0.0);
    }

    static double energy(CompoundTag state) {
        double e = state.getDoubleOr(ENERGY, 0);
        return Double.isFinite(e) ? Math.max(0, Math.min(CAPACITY, e)) : 0;
    }

    /** Testing: set a wagon's charge (J). */
    public static void setEnergy(Entity car, double joules) {
        WAGON.state(car).ifPresent(s -> s.putDouble(ENERGY, joules));
    }

    /**
     * The Trains.Hold: the wagons among the members pay this tick's draw (W_PER_CAR x cars / 20 J), each its share in
     * proportion to its charge. If together they can't, the train isn't held and nothing is taken (it freezes where it
     * stands, Baughn). A consist with no wagon: false, nothing read.
     */
    static boolean hold(ServerLevel level, List<Entity> members) {
        List<CompoundTag> stores = null;
        double have = 0;
        for (Entity m : members) {
            if (!WAGON.matches(m)) continue;
            CompoundTag s = WAGON.state(m).orElse(null);
            if (s == null) continue;
            if (stores == null) stores = new ArrayList<>(2);
            stores.add(s);
            have += energy(s);
        }
        if (stores == null) return false;
        // 40 W a car, times each car's hazard factor (Freezing.trainDrain, judged once a second per car: the static zone,
        // deeps, mist, storms and Static drain a held train as they drain a suit; Baughn 2026-12-06, 1579204397827760242)
        double need = 0;
        for (Entity m : members) need += W_PER_CAR * drainOf(level, m) / 20;
        if (have < need || have <= 0) return false;
        for (CompoundTag s : stores) {
            double e = energy(s);
            s.putDouble(ENERGY, Math.max(0, e - need * e / have));
        }
        // (a warning as the store crosses 10 %, and every 10 s below it: riders know to head for a field or a dock
        // before it lets go, boarding at 5 % too)
        double cap = CAPACITY * stores.size();
        if (have - need < LOW * cap && (have >= LOW * cap || level.getGameTime() % 200 == 0))
            for (var p : Trains.riders(members))
                p.sendOverlayMessage(Component.translatable("message.stasisdelvers.field_wagon.low"));
        return true;
    }

    /** Each car's hazard factor, refreshed once a second (the hazard lookups are too dear for every car every tick). */
    private static final java.util.Map<Entity, long[]> DRAIN = new java.util.WeakHashMap<>();

    static int drainOf(ServerLevel level, Entity car) {
        long now = level.getGameTime();
        long[] d = DRAIN.get(car);
        if (d == null || now - d[1] >= 20 || now < d[1]) {
            d = new long[]{org.erisia.stasis.Freezing.trainDrain(level, car), now};
            DRAIN.put(car, d);
        }
        return (int) d[0];
    }

    /** The wagon's behaviour: a click shows its charge; its batteries are heavy. */
    static final class Behavior extends RailcarBehavior {
        Behavior(Entity entity) {
            super(entity);
        }

        @Override
        public void interact(RailcarType.Interaction click) {
            double e = energy(click.state());
            click.player().sendOverlayMessage(Component.translatable("message.stasisdelvers.field_wagon.charge",
                Math.round(100 * e / CAPACITY), mods.eln.api.Meters.joules(e), mods.eln.api.Meters.joules(CAPACITY)));
        }

        /** The rack-mount batteries (in empty boxcars, trainmod's unit). */
        @Override
        public double additionalMass(ServerLevel level, CompoundTag state) {
            return 1.5;
        }
    }
}
