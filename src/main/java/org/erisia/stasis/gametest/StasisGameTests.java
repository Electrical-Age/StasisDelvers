package org.erisia.stasis.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.erisia.stasis.Field;
import org.erisia.stasis.Flames;
import org.erisia.stasis.Freezing;
import org.erisia.stasis.Statue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import org.erisia.stasis.FieldData;
import org.erisia.stasis.Stasis;
import org.erisia.stasis.StasisDelvers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Game tests of the stasis rule. Each test runs in a 16x6x8 box (stone floor at y = 0) far from spawn, so time is
 * stopped there by default; the test puts a field (sphere r 4.2 at local 3.5, 2.5, 4.5) over its west end. Local x
 * 0..6 is inside, x 7 at y 2 is cut by the boundary (outside by the whole-block rule), x >= 9 is outside.
 * Run headless: gradlew runGameTestServer.
 */
public final class StasisGameTests {
    private StasisGameTests() {
    }

    static final DeferredRegister<Consumer<GameTestHelper>> FUNCTIONS =
        DeferredRegister.create(BuiltInRegistries.TEST_FUNCTION, StasisDelvers.MODID);

    static final double R = 4.2;

    interface Case {
        /** Set up; return the check to run after `ticks`. */
        Runnable build(GameTestHelper h, Checks c);
    }

    /** isolated: runs in a batch of its own (towers make big fields that would reach the neighbouring tests). */
    record Spec(int ticks, Case body, boolean field, boolean isolated) {
        Spec(int ticks, Case body) {
            this(ticks, body, true, false);
        }

        Spec(int ticks, Case body, boolean field) {
            this(ticks, body, field, false);
        }
    }

    static final Map<String, Spec> CASES = new LinkedHashMap<>();

    /** Block changes that tell no neighbour, so load no chunk beside. */
    static final int QUIET = net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE;

    interface RimCase {
        /** (ex, fz): a chunk loaded in full whose neighbour east isn't; y: a height above the tests. */
        void run(ServerLevel level, int ex, int fz, int y);
    }

    /** Run r at the rim of a chunk forced alone, off chunks east of the tests (each test its own): ex is even. */
    static void rim(net.minecraft.gametest.framework.GameTestHelper h, int off, RimCase r) {
        ServerLevel level = h.getLevel();
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        // (loaded in full up to 2 chunks round the forced one, partial past that)
        int ex = (o.getX() >> 4) + off & ~1, fz = (o.getZ() >> 4) + 60;
        level.setChunkForced(ex - 2, fz, true);
        try {
            level.getChunk(ex, fz);
            level.getChunk(ex, fz - 1);
            level.getChunk(ex, fz + 1);
            r.run(level, ex, fz, o.getY() + 20);
        } finally {
            level.setChunkForced(ex - 2, fz, false);
        }
    }

    /** Take these blocks away, where they are loaded. */
    static void clear(ServerLevel level, BlockPos... at) {
        for (BlockPos p : at)
            if (level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) != null) level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), QUIET);
    }

    static {
        // Nero: every item has a name (the riftstone door showed its key): each of our items' and blocks' names is in en_us
        CASES.put("every_item_has_a_name", new Spec(1, (h, c) -> () -> {
            com.google.gson.JsonObject lang;
            try (var in = StasisGameTests.class.getResourceAsStream("/assets/stasisdelvers/lang/en_us.json")) {
                lang = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            java.util.List<String> missing = new java.util.ArrayList<>();
            for (var e : net.minecraft.core.registries.BuiltInRegistries.ITEM.entrySet())
                if (e.getKey().identifier().getNamespace().equals(org.erisia.stasis.StasisDelvers.MODID) && !lang.has(e.getValue().getDescriptionId()))
                    missing.add(e.getValue().getDescriptionId());
            for (var e : net.minecraft.core.registries.BuiltInRegistries.BLOCK.entrySet())
                if (e.getKey().identifier().getNamespace().equals(org.erisia.stasis.StasisDelvers.MODID) && !lang.has(e.getValue().getDescriptionId()))
                    missing.add(e.getValue().getDescriptionId());
            for (var e : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.entrySet())
                if (e.getKey().identifier().getNamespace().equals(org.erisia.stasis.StasisDelvers.MODID) && !lang.has(e.getValue().getDescriptionId()))
                    missing.add(e.getValue().getDescriptionId());
            c.check("every item, block and entity of ours has an English name; missing: " + missing, missing.isEmpty());
        }));
        CASES.put("rule_whole_block", new Spec(1, (h, c) -> () -> {
            Field f = new Field(0, 3.5, 2.5, 4.5, R);
            c.check("block at the centre inside", f.containsBlock(3, 2, 4));
            c.check("block cut by the boundary (centre inside, far corner outside) is outside",
                f.containsPoint(7.5, 2.5, 4.5) && !f.containsBlock(7, 2, 4));
            c.check("block well outside", !f.containsBlock(12, 2, 4));
            Field col = new Field(0, 3.5, 2.5, 4.5, R, true);
            c.check("column field: far above and below the centre is inside", col.containsBlock(3, 300, 4) && col.containsBlock(3, -60, 4));
            c.check("column field: outside its radius is outside", !col.containsBlock(12, 2, 4));
            ServerLevel level = h.getLevel();
            BlockPos out = h.absolutePos(new BlockPos(12, 2, 4));
            c.check("outside the field time is stopped here", !Stasis.isRunning(level, out));
            c.check("inside it runs", Stasis.isRunning(level, h.absolutePos(new BlockPos(3, 2, 4))));
        }));
        // Baughn: a tower's booms stretch its field towards their side (Field.Stretch; notes/tower/PLAN-stretch.md)
        CASES.put("stretched_field_shape", new Spec(1, (h, c) -> () -> {
            Field f = new Field(0, 0.5, 0.5, 0.5, 10).withStretch(new Field.Stretch(1.5, 1, 1, 1.25));
            c.check("east reaches 1.5 r (whole blocks to x 14)", f.containsBlock(14, 0, 0) && !f.containsBlock(15, 0, 0));
            c.check("west stays at r", f.containsBlock(-9, 0, 0) && !f.containsBlock(-10, 0, 0));
            c.check("north reaches 1.25 r, south r", f.containsBlock(0, 0, -11) && !f.containsBlock(0, 0, -12) && !f.containsBlock(0, 0, 10));
            c.check("up and down stay at r", f.containsBlock(0, 9, 0) && !f.containsBlock(0, 10, 0) && !f.containsBlock(0, -10, 0));
            c.check("points: on the stretched axis", f.containsPoint(15.4, 0.5, 0.5) && !f.containsPoint(15.6, 0.5, 0.5));
            c.check("a diagonal follows the ellipse", f.containsPoint(0.5 + 15 * 0.7, 0.5, 0.5 - 12.5 * 0.7) && !f.containsPoint(0.5 + 15 * 0.72, 0.5, 0.5 - 12.5 * 0.72));
            c.check("bounds", f.minX() == -9.5 && f.maxX() == 15.5 && f.minZ() == -12 && f.maxZ() == 10.5, f.minX() + " " + f.maxX() + " " + f.minZ() + " " + f.maxZ());
            var enc = Field.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, f).getOrThrow();
            c.check("codec round trip keeps the stretch", Field.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, enc).getOrThrow().equals(f), enc.toString());
            var old = enc.getAsJsonObject().deepCopy();
            old.remove("stretch");
            c.check("a field saved before stretch loads round", Field.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, old).getOrThrow().stretch().isOne());
            Field round = new Field(0, 0.5, 0.5, 0.5, 10);
            boolean same = true;
            for (int x = -12; x <= 12; x++) for (int y = -12; y <= 12; y++) for (int z = -12; z <= 12; z++) {
                double dx = (x + 0.5 >= 0.5 ? x + 1 : x) - 0.5, dy = (y + 0.5 >= 0.5 ? y + 1 : y) - 0.5, dz = (z + 0.5 >= 0.5 ? z + 1 : z) - 0.5;
                if (round.containsBlock(x, y, z) != (dx * dx + dy * dy + dz * dz <= 100)) same = false;
            }
            c.check("an unstretched field is the same sphere as before", same);
            var lay = new org.erisia.stasis.towergen.Layout(4, List.of(new org.erisia.stasis.towergen.Layout.Boom(2, 2, 2),
                new org.erisia.stasis.towergen.Layout.Boom(2, 3, 1)));
            var st = org.erisia.stasis.TowerBlockEntity.stretchFor(lay);
            c.check("booms: a full-length one stretches its side 1 + k, a half one 1 + k/2 (k " + org.erisia.stasis.StasisConfig.boomStretch() + ")",
                Math.abs(st.w() - (1 + org.erisia.stasis.StasisConfig.boomStretch())) < 1e-9 && Math.abs(st.n() - (1 + 0.5 * org.erisia.stasis.StasisConfig.boomStretch())) < 1e-9
                    && st.e() == 1 && st.s() == 1, st.toString());
        }));
        // scheduled block ticks and the falling-block entity
        CASES.put("sand_falls_only_inside", new Spec(40, (h, c) -> {
            h.setBlock(new BlockPos(3, 3, 4), Blocks.SAND);
            h.setBlock(new BlockPos(7, 2, 4), Blocks.SAND);
            h.setBlock(new BlockPos(12, 3, 4), Blocks.SAND);
            return () -> {
                StringBuilder col = new StringBuilder();
                for (int y = 0; y <= 4; y++) col.append(y).append('=').append(h.getBlockState(new BlockPos(3, y, 4)).getBlock().getName().getString()).append(' ');
                var falling = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.FallingBlockEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(BlockPos.ZERO)).inflate(20));
                for (var fe : falling) col.append("falling@").append(String.format("%.2f,%.2f,%.2f ", fe.getX(), fe.getY(), fe.getZ()));
                c.check("inside: the sand fell to the floor", h.getBlockState(new BlockPos(3, 3, 4)).isAir()
                    && h.getBlockState(new BlockPos(3, 1, 4)).is(Blocks.SAND), col.toString() + " origin " + h.absolutePos(BlockPos.ZERO));
                c.check("cut by the boundary: the sand hangs", h.getBlockState(new BlockPos(7, 2, 4)).is(Blocks.SAND));
                c.check("outside: the sand hangs", h.getBlockState(new BlockPos(12, 3, 4)).is(Blocks.SAND));
            };
        }));
        // Baughn: a newly generated chunk runs a few seconds before it stops (mobs generated on top of each other
        // walk apart): sand in its grace falls; once the grace is over, new sand hangs. Isolated: the grace is for a
        // whole chunk column, and the test grid (rows 15 apart) can put a neighbour's blocks in the same chunk (in
        // 1 run of 16, time_resumes' sand fell in this grace)
        CASES.put("new_chunk_grace", new Spec(60, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos a = new BlockPos(12, 3, 4), b = new BlockPos(13, 3, 4);
            long key = net.minecraft.world.level.ChunkPos.pack(h.absolutePos(a).getX() >> 4, h.absolutePos(a).getZ() >> 4);
            org.erisia.stasis.NewChunkGrace.grant(level, key, 25);
            h.setBlock(a, Blocks.SAND);
            h.runAfterDelay(30, () -> h.setBlock(b, Blocks.SAND));
            return () -> {
                c.check("in its grace, the new chunk ran: the sand fell", h.getBlockState(a).isAir() && h.getBlockState(new BlockPos(12, 1, 4)).is(Blocks.SAND),
                    h.getBlockState(a).toString());
                c.check("after the grace it stopped: new sand hangs", h.getBlockState(b).is(Blocks.SAND));
            };
        }, false, true));
        // scheduled fluid ticks
        CASES.put("water_flows_only_inside", new Spec(30, (h, c) -> {
            h.setBlock(new BlockPos(3, 1, 4), Blocks.WATER);
            h.setBlock(new BlockPos(12, 1, 4), Blocks.WATER);
            return () -> {
                c.check("inside: water spread to the next block", h.getBlockState(new BlockPos(3, 1, 3)).is(Blocks.WATER));
                c.check("outside: water stayed in its block", h.getBlockState(new BlockPos(12, 1, 3)).isAir());
            };
        }));
        // entity ticks: gravity
        CASES.put("items_fall_only_inside", new Spec(20, (h, c) -> {
            ItemEntity in = item(h, new Vec3(3.5, 4.0, 4.5)), out = item(h, new Vec3(12.5, 4.0, 4.5));
            double inY = in.getY(), outY = out.getY();
            return () -> {
                c.check("inside: the item fell", in.getY() < inY - 1.0, String.format("%.2f -> %.2f", inY, in.getY()));
                c.check("outside: the item hangs where it was", out.getY() == outY, String.format("%.2f -> %.2f", outY, out.getY()));
            };
        }));
        // Baughn 1572230687669620831: items frozen in stopped land still go, after 20 times what's left of their life
        CASES.put("frozen_items_time_out_at_twenty_times", new Spec(60, (h, c) -> {
            ItemEntity in = item(h, new Vec3(3.5, 2.0, 4.5)), out = item(h, new Vec3(12.5, 2.0, 4.5)), kept = item(h, new Vec3(13.5, 2.0, 4.5));
            in.lifespan = 2;
            out.lifespan = 2;   // (20 x 2 = 40 frozen ticks)
            kept.lifespan = 2;
            kept.setUnlimitedLifetime();
            return () -> {
                c.check("outside: gone after 40 frozen ticks", out.isRemoved(), "frozen ticks " + org.erisia.stasis.FrozenExpiry.count(out));
                c.check("inside: gone at its own lifespan (vanilla)", in.isRemoved(), "age " + in.getAge());
                c.check("a never-despawning item stays", !kept.isRemoved(), "");
                kept.discard();
            };
        }));
        // ErisiAgent 1572230749514637529: Occultism's thrown swords hung frozen for good; projectiles go after 2000 frozen ticks
        CASES.put("frozen_projectiles_time_out", new Spec(20, (h, c) -> {
            var ball = h.spawn(EntityTypes.SNOWBALL, new Vec3(12.5, 3.0, 4.5));
            ball.setNoGravity(true);
            var trident = h.spawn(EntityTypes.TRIDENT, new Vec3(13.5, 3.0, 4.5));
            // (stamped first seen frozen as it joined: moved back to 5 ticks short of its time)
            long t = h.getLevel().getGameTime() - org.erisia.stasis.FrozenExpiry.PROJECTILE + 5;
            ball.getPersistentData().putLong("stasisdelvers:frozen_since", t);
            trident.getPersistentData().putLong("stasisdelvers:frozen_since", t);
            return () -> {
                c.check("a frozen snowball goes", ball.isRemoved(), "frozen ticks " + org.erisia.stasis.FrozenExpiry.count(ball));
                c.check("a trident stays", !trident.isRemoved(), "");
                trident.discard();
            };
        }));
        // ErisiAgent 1572597379624992830: chunks beyond simulation distance never tick, so a frozen sword there never
        // counted down; a projectile frozen longer than PROJECTILE in game time doesn't come back when its chunk loads
        CASES.put("frozen_projectile_dropped_on_load", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 at = h.absoluteVec(new Vec3(12.5, 3.0, 4.5));
            var old = new net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball(EntityTypes.SNOWBALL, level);
            old.setPos(at.x, at.y, at.z);
            old.setNoGravity(true);
            old.getPersistentData().putLong("stasisdelvers:frozen_since", level.getGameTime() - org.erisia.stasis.FrozenExpiry.PROJECTILE - 1);
            boolean oldIn = level.addFreshEntity(old);
            var fresh = new net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball(EntityTypes.SNOWBALL, level);
            fresh.setPos(at.x, at.y, at.z + 1);
            fresh.setNoGravity(true);
            fresh.getPersistentData().putLong("stasisdelvers:frozen_since", level.getGameTime() - 100);
            boolean freshIn = level.addFreshEntity(fresh);
            // one saved by the version that counted ticks: taken as frozen that long
            var counted = new net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball(EntityTypes.SNOWBALL, level);
            counted.setPos(at.x, at.y, at.z - 1);
            counted.setNoGravity(true);
            counted.getPersistentData().putInt("stasisdelvers:frozen_ticks", org.erisia.stasis.FrozenExpiry.PROJECTILE);
            boolean countedIn = level.addFreshEntity(counted);
            return () -> {
                c.check("a projectile frozen past its time isn't added", !oldIn && level.getEntity(old.getUUID()) == null, "added " + oldIn);
                c.check("one frozen a short while is", freshIn && !fresh.isRemoved(), "added " + freshIn);
                c.check("one with an old tick count past its time isn't added", !countedIn, "added " + countedIn);
                fresh.discard();
            };
        }));
        // λ-Nero/Baughn: a furnace cart inside a field pushes a cart frozen at the border out (one tick's worth per push,
        // no momentum kept)
        CASES.put("furnace_cart_pushes_frozen_cart", new Spec(100, (h, c) -> {
            for (int x = 1; x <= 15; x++) h.setBlock(new BlockPos(x, 1, 4), Blocks.RAIL);
            ServerLevel level = h.getLevel();
            Vec3 cp = h.absoluteVec(new Vec3(7.3, 1.1, 4.5));   // (just past the border, in the first stopped block: frozen)
            var cart = new net.minecraft.world.entity.vehicle.minecart.Minecart(net.minecraft.world.entity.EntityTypes.MINECART, level);
            cart.setPos(cp.x, cp.y, cp.z);
            level.addFreshEntity(cart);
            Vec3 fp = h.absoluteVec(new Vec3(4.5, 1.1, 4.5));
            var furnace = new net.minecraft.world.entity.vehicle.minecart.MinecartFurnace(net.minecraft.world.entity.EntityTypes.FURNACE_MINECART, level);
            furnace.setPos(fp.x, fp.y, fp.z);
            level.addFreshEntity(furnace);
            furnace.addFuel(fp.add(-1, 0, 0), new ItemStack(Items.COAL));
            double x0 = cart.getX();
            return () -> {
                c.check("the frozen cart was pushed out (east)", cart.getX() > x0 + 0.5, String.format("%.2f -> %.2f; the furnace cart at %.2f, fuel push %s", x0, cart.getX(), furnace.getX(), furnace.push));
                c.check("it keeps no momentum", cart.getDeltaMovement().horizontalDistanceSqr() < 1e-6, cart.getDeltaMovement().toString());
                c.check("the server marks it frozen for the client", cart.getData(org.erisia.stasis.StasisRegistry.FROZEN.get()), "");
            };
        }));
        // jrddunbr's trainmod: a train is one body (Baughn 2026-12-06, board #89). Every car of a consist is frozen if
        // any car of it stands in stopped land, unless a field wagon holds the train; Grip Gloves hold no train car
        CASES.put("train_consist_one_body", new Spec(4, (h, c) -> {
            ServerLevel level = h.getLevel();
            var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                .getOptional(net.minecraft.resources.Identifier.fromNamespaceAndPath("trainmod", "flatcar"));
            c.check("trainmod is loaded (build.gradle copies it into run/mods)", type.isPresent(), "");
            if (type.isEmpty()) return () -> {};
            java.util.UUID ua = java.util.UUID.randomUUID(), ub = java.util.UUID.randomUUID();
            Entity a = trainCar(level, "trainmod:flatcar", ua, null, ub), b = trainCar(level, "trainmod:flatcar", ub, ua, null);
            Vec3 run = h.absoluteVec(new Vec3(3.5, 1.0, 4.5)), run2 = h.absoluteVec(new Vec3(1.5, 1.0, 4.5)),
                stopped = h.absoluteVec(new Vec3(12.5, 1.0, 4.5));
            a.setPos(run);
            b.setPos(run2);
            level.addFreshEntity(a);
            level.addFreshEntity(b);
            return () -> {
                c.check("the API reads the consist (two coupled cars)", org.ja4.trainmod.api.RailcarType.consist(a)
                    .map(k -> k.members().size()).orElse(0) == 2, "");
                c.check("both cars in running land: neither frozen", !Stasis.isFrozen(a) && !Stasis.isFrozen(b), "");
                b.setPos(stopped);
                c.check("one car in stopped land: the whole train is frozen", (org.erisia.stasis.compat.trainmod.Trains.forget() && Stasis.isFrozen(a)) && Stasis.isFrozen(b),
                    "a " + Stasis.isFrozen(a) + ", b " + Stasis.isFrozen(b));
                org.erisia.stasis.compat.trainmod.Trains.Hold wagon = (lv, members) -> members.contains(a);
                org.erisia.stasis.compat.trainmod.Trains.HOLDS.add(wagon);
                ServerPlayer rider = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
                try {
                    c.check("a parked train (standing, nobody aboard) isn't held: frozen",
                        org.erisia.stasis.compat.trainmod.Trains.forget() && Stasis.isFrozen(a) && !org.erisia.stasis.compat.trainmod.Trains.held(b), "");
                    rider.startRiding(a, true, false);
                    c.check("a car that holds the train (a field wagon): none frozen, both flagged held",
                        (org.erisia.stasis.compat.trainmod.Trains.forget() && !Stasis.isFrozen(a)) && !Stasis.isFrozen(b)
                            && org.erisia.stasis.compat.trainmod.Trains.held(a) && org.erisia.stasis.compat.trainmod.Trains.held(b), "");
                } finally {
                    org.erisia.stasis.compat.trainmod.Trains.HOLDS.remove(wagon);
                }
                rider.stopRiding();
                remove(h, rider);
                c.check("the hold gone: frozen again, not held", (org.erisia.stasis.compat.trainmod.Trains.forget() && Stasis.isFrozen(a))
                    && !org.erisia.stasis.compat.trainmod.Trains.held(b), "");
                c.check("Grip Gloves hold no train car (too large: only a field wagon holds a train)",
                    !org.erisia.stasis.Grip.holdable(a), "");
                a.discard();
                b.discard();
            };
        }));
        // the field wagon (Baughn 2026-12-06, Discord 1579185120760434723, 1579186289448591413): a charged wagon holds its
        // whole train in stopped land, paying 40 W per car; empty, the train freezes where it stands
        CASES.put("field_wagon_holds_train", new Spec(30, (h, c) -> {
            ServerLevel level = h.getLevel();
            boolean loaded = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath("stasisdelvers", "field_wagon")).isPresent();
            c.check("the field wagon is registered (trainmod loaded)", loaded, "");
            if (!loaded) return () -> {};
            java.util.UUID ua = java.util.UUID.randomUUID(), ub = java.util.UUID.randomUUID();
            Entity a = trainCar(level, "trainmod:flatcar", ua, null, ub), b = trainCar(level, "stasisdelvers:field_wagon", ub, ua, null);
            a.setPos(h.absoluteVec(new Vec3(10.5, 1.0, 4.5)));
            b.setPos(h.absoluteVec(new Vec3(13.5, 1.0, 4.5)));
            level.addFreshEntity(a);
            level.addFreshEntity(b);
            c.check("the wagon's state can be read", org.erisia.stasis.compat.trainmod.FieldWagon.WAGON.state(b).isPresent(), "");
            double e0 = 100_000;
            org.erisia.stasis.compat.trainmod.FieldWagon.setEnergy(b, e0);
            ServerPlayer rider = survivalPlayer(h, new Vec3(10.5, 1.0, 4.5), true);
            rider.startRiding(a, true, false);   // (aboard: a parked, empty train isn't held)
            var mob = h.spawn(EntityTypes.PIG, new Vec3(13.5, 1.0, 4.5));
            mob.startRiding(b, true, false);
            long t0 = level.getGameTime();
            return () -> {
                // (read first: each re-judgement below pays again)
                double e1 = org.erisia.stasis.compat.trainmod.FieldWagon.energy(b);
                long ticks = level.getGameTime() - t0;
                double perTick = org.erisia.stasis.compat.trainmod.FieldWagon.W_PER_CAR * 2 / 20;
                c.check("the API reads the consist (flatcar and wagon)", org.ja4.trainmod.api.RailcarType.consist(a)
                    .map(k -> k.members().size()).orElse(0) == 2, "");
                c.check("held in stopped land: neither car frozen", !Stasis.isFrozen(a) && !Stasis.isFrozen(b), "");
                c.check("both cars flagged held", org.erisia.stasis.compat.trainmod.Trains.held(a) && org.erisia.stasis.compat.trainmod.Trains.held(b), "");
                c.check("a mob riding the held train isn't frozen (a conductor rides its time)", mob.getVehicle() == b && !Stasis.isFrozen(mob), "");
                c.check("the wagon paid 40 W x 2 cars a tick", e0 - e1 >= perTick * (ticks - 1) - 1e-6 && e0 - e1 <= perTick * (ticks + 3) + 1e-6,
                    String.format("%.1f J over %d ticks (%.1f J a tick expected)", e0 - e1, ticks, perTick));
                c.check("no hazard where it stands: draw factor 1", org.erisia.stasis.Freezing.holdDrainUncached(level, a) == 1, "");
                var stat = h.spawn(org.erisia.stasis.StasisRegistry.RIFT_STATIC.get(), new Vec3(11.5, 1.0, 5.5));
                int withStatic = org.erisia.stasis.Freezing.holdDrainUncached(level, a);
                stat.discard();
                c.check("a Static beside the car drains the wagon faster, as it drains a suit (Baughn)", withStatic == 2, "factor " + withStatic);
                rider.stopRiding();
                c.check("only the pig aboard (a conductor stands for it): still held, not parked",
                    org.erisia.stasis.compat.trainmod.Trains.forget() && !Stasis.isFrozen(a), "");
                mob.stopRiding();
                double e2 = org.erisia.stasis.compat.trainmod.FieldWagon.energy(b);
                c.check("nobody aboard and standing (parked): not held, frozen, nothing drawn",
                    org.erisia.stasis.compat.trainmod.Trains.forget() && Stasis.isFrozen(a)
                        && org.erisia.stasis.compat.trainmod.FieldWagon.energy(b) == e2, "");
                rider.startRiding(a, true, false);
                mob.startRiding(b, true, false);
                org.erisia.stasis.compat.trainmod.FieldWagon.setEnergy(b, 1);
                c.check("a wagon that can't pay a tick: both frozen, not held, nothing taken",
                    org.erisia.stasis.compat.trainmod.Trains.forget() && Stasis.isFrozen(a) && Stasis.isFrozen(b)
                        && !org.erisia.stasis.compat.trainmod.Trains.held(a) && org.erisia.stasis.compat.trainmod.FieldWagon.energy(b) == 1, "");
                org.erisia.stasis.compat.trainmod.FieldWagon.setEnergy(b, 0);
                c.check("an empty wagon: both frozen", org.erisia.stasis.compat.trainmod.Trains.forget() && Stasis.isFrozen(a) && Stasis.isFrozen(b), "");
                rider.stopRiding();
                remove(h, rider);
                mob.discard();
                a.discard();
                b.discard();
            };
        }));
        // a held train carries its riders through stopped land: no freeze (Freezing, Trains.carries)
        CASES.put("field_wagon_rider_held", new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            boolean loaded = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath("stasisdelvers", "field_wagon")).isPresent();
            c.check("the field wagon is registered (trainmod loaded)", loaded, "");
            if (!loaded) return () -> {};
            java.util.UUID ua = java.util.UUID.randomUUID(), ub = java.util.UUID.randomUUID();
            Entity a = trainCar(level, "trainmod:flatcar", ua, null, ub), b = trainCar(level, "stasisdelvers:field_wagon", ub, ua, null);
            a.setPos(h.absoluteVec(new Vec3(10.5, 1.0, 4.5)));
            b.setPos(h.absoluteVec(new Vec3(13.5, 1.0, 4.5)));
            level.addFreshEntity(a);
            level.addFreshEntity(b);
            org.erisia.stasis.compat.trainmod.FieldWagon.setEnergy(b, 100_000);
            org.erisia.stasis.compat.trainmod.Trains.forget();
            Stasis.isFrozen(a);   // (judge it now: held before the rider's first tick)
            ServerPlayer p = survivalPlayer(h, new Vec3(10.5, 1.0, 4.5), true);
            boolean rode = p.startRiding(a, true, false);
            return () -> {
                c.check("the player rides the flatcar", rode && p.getVehicle() == a, "rode " + rode + ", vehicle " + p.getVehicle());
                c.check("the rider is in stopped land", !Stasis.isRunning(level, p.blockPosition()), p.blockPosition().toShortString());
                c.check("the train is held", org.erisia.stasis.compat.trainmod.Trains.forget() && !Stasis.isFrozen(a)
                    && org.erisia.stasis.compat.trainmod.Trains.carries(p), "");
                int before = Freezing.ticks(p);
                for (int i = 0; i < 40; i++) Freezing.tick(p);
                c.check("riding a held train: no freeze", p.isAlive() && before == 0 && Freezing.ticks(p) == 0,
                    "ticks " + before + " -> " + Freezing.ticks(p));
                org.erisia.stasis.compat.trainmod.FieldWagon.setEnergy(b, 0);
                c.check("the wagon empty: the train freezes, and carries no one", org.erisia.stasis.compat.trainmod.Trains.forget()
                    && Stasis.isFrozen(a) && !org.erisia.stasis.compat.trainmod.Trains.carries(p), "");
                c.check("the wagon let go in stopped land: its rider gets the grace period", Freezing.inGrace(p), "");
                Freezing.endGrace(p);
                for (int i = 0; i < 40; i++) Freezing.tick(p);
                c.check("riding a frozen train after the grace: the freeze starts", Freezing.ticks(p) > 0, "ticks " + Freezing.ticks(p));
                p.stopRiding();
                remove(h, p);
                a.discard();
                b.discard();
            };
        }));
        // the Field Wagon Dock charges a wagon standing still beside it at 1.6 kW from its FE store, up to the wagon's 960 kJ
        CASES.put("field_wagon_dock_charges", new Spec(100, (h, c) -> {
            ServerLevel level = h.getLevel();
            boolean loaded = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath("stasisdelvers", "field_wagon")).isPresent();
            c.check("the field wagon is registered (trainmod loaded)", loaded, "");
            if (!loaded) return () -> {};
            BlockPos dockAt = new BlockPos(3, 1, 2);
            h.setBlock(dockAt, org.erisia.stasis.compat.trainmod.FieldWagon.DOCK.get());
            var dock = (org.erisia.stasis.compat.trainmod.FieldWagonDockBlockEntity) level.getBlockEntity(h.absolutePos(dockAt));
            int full = (int) Math.ceil(org.erisia.stasis.compat.trainmod.FieldWagonDockBlockEntity.STORE_J * org.erisia.stasis.TowerBlockEntity.FE_PER_J);
            dock.testSetStore(full);
            Entity w = trainCar(level, "stasisdelvers:field_wagon", java.util.UUID.randomUUID(), null, null);
            w.setPos(h.absoluteVec(new Vec3(3.5, 1.0, 4.5)));
            level.addFreshEntity(w);
            org.erisia.stasis.compat.trainmod.FieldWagon.setEnergy(w, 0);
            long t0 = level.getGameTime();
            double[] mid = new double[2];
            h.runAtTickTime(60, () -> {
                mid[0] = org.erisia.stasis.compat.trainmod.FieldWagon.energy(w);
                mid[1] = level.getGameTime() - t0;
                c.check("the dock stands in running land", Stasis.isRunning(level, h.absolutePos(dockAt)), "");
                c.check("the wagon charged at 1.6 kW (1600 J a second)", mid[0] > 0 && mid[0] % 1600 == 0
                    && mid[0] <= 1600 * (Math.floor(mid[1] / 20) + 1), String.format("%.0f J after %.0f ticks", mid[0], mid[1]));
                c.check("the dock's store paid for it", Math.abs(full - dock.stored() - mid[0] * org.erisia.stasis.TowerBlockEntity.FE_PER_J) <= 3,
                    (full - dock.stored()) + " FE");
                org.erisia.stasis.compat.trainmod.FieldWagon.setEnergy(w, org.erisia.stasis.compat.trainmod.FieldWagon.CAPACITY - 500);
            });
            return () -> {
                // (the raw tag: FieldWagon.energy reads clamped to the capacity)
                double e = org.erisia.stasis.compat.trainmod.FieldWagon.WAGON.state(w)
                    .map(t -> t.getDoubleOr(org.erisia.stasis.compat.trainmod.FieldWagon.ENERGY, -1)).orElse(-1.0);
                c.check("charged to 960 kJ, not past", e == org.erisia.stasis.compat.trainmod.FieldWagon.CAPACITY,
                    String.format("%.1f J", e));
                w.discard();
            };
        }));
        // trainmod's signals: only Rift types work in stopped land (Baughn and jrddunbr 2026-12-29). They are made from the
        // crafted kits; a running one's tick puts a wrong aspect (Clear) back to Stop (it has no dispatcher). No field near:
        // the chunk column opens by the waiting ticks alone (UnboundTicks), and closes after the last
        CASES.put("trackside_signals", new Spec(16, (h, c) -> {
            ServerLevel level = h.getLevel();
            ServerPlayer p = survivalPlayer(h, new Vec3(7.5, 1.0, 0.5), true);
            BlockPos o = columnCorner(h);
            BlockPos plain = o, rift = o.east(2), gone = o.south(2), lampAt = o.offset(2, 0, 2);
            long key = net.minecraft.world.level.ChunkPos.pack(rift);
            c.check("the column is wholly stopped, and shut", !Stasis.mayRunInColumn(level, key) && !org.erisia.stasis.UnboundTicks.column(level, key), "");
            ItemStack kit = trackside(level, "rift_searchlight");
            ItemStack old = new ItemStack(trainmodItem("searchlight_signal"));
            old.remove(BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(Identifier.fromNamespaceAndPath("trainmod", "signal_type")));   // (a kit from before the types)
            placeOn(p, plain.below(), old);
            placeOn(p, rift.below(), kit.copy());
            placeOn(p, gone.below(), trackside(level, "rift_semaphore"));
            level.setBlock(lampAt, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT, true), 3);
            level.scheduleTick(lampAt, Blocks.REDSTONE_LAMP, 1);
            var signal = org.ja4.trainmod.api.TracksideEquipment.SIGNAL;
            for (int up = 0; up <= 2; up++) {
                BlockPos at = rift.above(up);
                c.check("the Rift mast's part " + up + " has the Rift type", signal.type(level, at).equals(java.util.Optional.of(Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "rift_searchlight"))), "" + signal.type(level, at));
                ItemStack pick = level.getBlockState(at).getCloneItemStack(at, level, false, p);
                c.check("a Rift signal picked from part " + up + " stacks with a crafted one", ItemStack.isSameItemSameComponents(pick, kit), pick.getComponentsPatch() + " / " + kit.getComponentsPatch());
            }
            var drops = net.minecraft.world.level.block.Block.getDrops(level.getBlockState(rift), level, rift, level.getBlockEntity(rift));
            c.check("a dropped one too", drops.size() == 1 && ItemStack.isSameItemSameComponents(drops.getFirst(), kit), "" + drops);
            for (BlockPos b : List.of(plain, rift, gone)) wrongAspect(level, b);
            h.runAfterDelay(5, () -> {
                c.check("the plain signal keeps its aspect", aspect(level, plain) == 3, "" + aspect(level, plain));
                c.check("the Rift signals follow at once", aspect(level, rift) == 0 && aspect(level, gone) == 0, aspect(level, rift) + " " + aspect(level, gone));
                level.destroyBlock(gone, false);
                wrongAspect(level, rift);
            });
            h.runAfterDelay(10, () -> {
                c.check("one Rift signal broken, the other in its column still follows", aspect(level, rift) == 0, "" + aspect(level, rift));
                c.check("another block's tick in the column stays held (the lamp stays lit)",
                    level.getBlockState(lampAt).getValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT), "");
                level.destroyBlock(rift, false);
            });
            return () -> {
                c.check("the last one broken, the column shuts", !Stasis.mayRunInColumn(level, key) && !org.erisia.stasis.UnboundTicks.column(level, key), "");
                c.check("the plain signal still keeps its aspect", aspect(level, plain) == 3, "" + aspect(level, plain));
                level.destroyBlock(plain, false);
                remove(h, p);
            };
        }, false, true));
        CASES.put("trackside_signal_in_field", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            ServerPlayer p = survivalPlayer(h, new Vec3(5.5, 1.0, 4.5), true);
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            placeOn(p, at.below(), new ItemStack(trainmodItem("signal_kit")));
            wrongAspect(level, at);
            return () -> {
                c.check("a plain signal in a field follows", Stasis.isRunning(level, at) && aspect(level, at) == 0, "" + aspect(level, at));
                level.destroyBlock(at, false);
                remove(h, p);
            };
        }));
        // every switch stand works in stopped land, by hand and by redstone (Baughn 2026-12-30, 1587708061970079805), in a
        // column no field opens; a tick saved with a chunk opens its column as the chunk starts ticking
        CASES.put("trackside_stands", new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            ServerPlayer p = survivalPlayer(h, new Vec3(7.5, 1.0, 0.5), true);
            var wye = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("trainmod", "wye_rail"));
            BlockPos o = columnCorner(h);
            long key = net.minecraft.world.level.ChunkPos.pack(o);
            c.check("the column is wholly stopped", !Stasis.mayRunInColumn(level, key), "");
            // two sets of points, each with a stand: one clicked, one powered
            BlockPos[] points = {o.east(), o.offset(1, 0, 2)};
            for (BlockPos at : points) {
                level.setBlock(at, wye.defaultBlockState(), 3);
                placeOn(p, at.west().below(), new ItemStack(trainmodItem("switch_stand")));
            }
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.gameMode.useItemOn(p, level, ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND,
                new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(o), net.minecraft.core.Direction.UP, o, false));
            level.setBlock(points[1].east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            java.util.function.IntPredicate thrown = i -> level.getBlockState(points[i]).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED);
            return () -> {
                c.check("a click throws the points", thrown.test(0), "");
                c.check("redstone throws them", thrown.test(1), "");
                c.check("nothing more to do: the column shuts", !org.erisia.stasis.UnboundTicks.column(level, key), "");
                level.scheduleTick(points[0], wye, 100);
                boolean open = org.erisia.stasis.UnboundTicks.column(level, key);
                org.erisia.stasis.UnboundTicks.cameUp(level, points[0], wye);
                c.check("a waiting tick isn't struck off while it's in the queue", open && org.erisia.stasis.UnboundTicks.column(level, key), "" + open);
                org.erisia.stasis.UnboundTicks.dropColumn(level, key);   // (as the chunk's unload does)
                boolean shut = !org.erisia.stasis.UnboundTicks.column(level, key);
                org.erisia.stasis.UnboundTicks.startTicking(level, level.getChunkAt(points[0]));
                c.check("a chunk that starts ticking with one in its queue opens its column", shut && org.erisia.stasis.UnboundTicks.column(level, key), "" + shut);
                for (BlockPos at : points) for (BlockPos b : List.of(at.west(), at, at.east())) level.setBlock(b, Blocks.AIR.defaultBlockState(), 2);
                remove(h, p);
            };
        }, false, true));
        // a Rift detector's block entity ticks in stopped land
        CASES.put("trackside_detector", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            BlockPos at = h.absolutePos(new BlockPos(12, 1, 4));
            level.setBlock(at, BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("trainmod", "defect_detector")).defaultBlockState(), 2);
            c.check("a plain detector is held in stopped land", !Stasis.isRunning(level, at) && !Stasis.exemptBlockEntity(level, at), "");
            level.getBlockEntity(at).applyComponentsFromItemStack(trackside(level, "rift_defect_detector"));
            c.check("a Rift one ticks", Stasis.exemptBlockEntity(level, at), "" + org.ja4.trainmod.api.TracksideEquipment.DEFECT_DETECTOR.type(level, at));
            level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
        }));
        // each Rift kit is made of its plain kit and a crystal, and only of the plain one; the catenary still takes a
        // crystal, the plain searchlight none
        CASES.put("trackside_recipes", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            ItemStack crystal = new ItemStack(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_SMALL.get());
            for (String n : StasisGameTests.RIFT_KITS.keySet()) {
                ItemStack kit = trackside(level, n);
                c.check(n + " can't be made from itself", !tracksideRecipe(level, n).matches(net.minecraft.world.item.crafting.CraftingInput.of(2, 1, List.of(kit, crystal)), level), "");
                c.check(n + " is named", kit.getHoverName().getString().startsWith("Rift "), kit.getHoverName().getString());
            }
            var recipes = level.getServer().getRecipeManager();
            List<String> bad = new ArrayList<>();
            for (String n : List.of("searchlight_signal", "catenary_single", "catenary_double", "catenary_gantry")) {
                var r = recipes.byKey(ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("trainmod", n)));
                boolean takes = r.isPresent() && r.get().value().placementInfo().ingredients().stream().anyMatch(i -> i.test(crystal));
                if (r.isEmpty() || takes == n.equals("searchlight_signal")) bad.add(n);
            }
            c.check("the catenary takes a rift crystal, the plain searchlight none", bad.isEmpty(), "wrong: " + bad);
            for (String n : List.of("field_wagon", "field_wagon_dock"))
                if (recipes.byKey(ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath(StasisDelvers.MODID, n))).isEmpty()) bad.add(n);
            var light = (net.minecraft.world.item.crafting.CraftingRecipe) recipes.byKey(ResourceKey.create(Registries.RECIPE,
                Identifier.fromNamespaceAndPath("trainmod", "color_position_signal"))).orElseThrow().value();
            java.util.function.Predicate<ItemStack> makesLight = s -> light.matches(net.minecraft.world.item.crafting.CraftingInput.of(3, 1,
                List.of(s, new ItemStack(Items.IRON_INGOT), new ItemStack(Items.GLASS_PANE))), level);
            c.check("a plain position light is made from a plain searchlight, not a Rift one (its crystal would be lost)",
                makesLight.test(new ItemStack(trainmodItem("searchlight_signal"))) && !makesLight.test(trackside(level, "rift_searchlight")), "");
            c.check("the wagon and dock recipes load", bad.isEmpty(), "missing " + bad);
        }));
        // Baughn 2026-11-08: the wither isn't stopped by stasis, nor are its skulls
        CASES.put("wither_unbound", new Spec(10, (h, c) -> {
            var w = h.spawn(EntityTypes.WITHER, new Vec3(12.5, 2.0, 4.5));
            var skull = h.spawn(EntityTypes.WITHER_SKULL, new Vec3(6.5, 3.0, 4.5));
            skull.setDeltaMovement(0.2, 0, 0);
            int t0 = w.tickCount, s0 = skull.tickCount;
            return () -> {
                c.check("the wither runs in stopped land", !Stasis.isFrozen(w) && w.tickCount > t0, "frozen " + Stasis.isFrozen(w) + ", ticks " + (w.tickCount - t0));
                c.check("so do its skulls", !Stasis.isFrozen(skull) && skull.tickCount > s0, "frozen " + Stasis.isFrozen(skull) + ", ticks " + (skull.tickCount - s0));
                w.discard();
                skull.discard();
            };
        }));
        // Baughn 2026-10-29: bumping a stilled pillager let it walk and shoot. A push slides a frozen mob; its AI stays off
        CASES.put("pushed_frozen_mob_runs_no_ai", new Spec(60, (h, c) -> {
            ServerLevel level = h.getLevel();
            var pill = (net.minecraft.world.entity.monster.illager.Pillager) h.spawn(EntityTypes.PILLAGER, new Vec3(12.5, 1.0, 4.5));
            pill.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 1.5), false);
            double x0 = pill.getX();
            h.onEachTick(() -> pill.push(0.02, 0, 0));
            return () -> {
                c.check("it is frozen", Stasis.isFrozen(pill));
                c.check("the pushes slid it east", pill.getX() > x0 + 0.3, String.format("%.2f -> %.2f", x0, pill.getX()));
                c.check("it took no target", pill.getTarget() == null, String.valueOf(pill.getTarget()));
                c.check("it didn't load its crossbow", !pill.isChargingCrossbow() && !pill.isUsingItem());
                c.check("no arrows", level.getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class,
                    new AABB(h.absolutePos(new BlockPos(8, 0, 0))).inflate(16)).isEmpty());
                pill.discard();
                p.discard();
            };
        }));
        // Baughn: mobs avoid stopped land: a step into it costs (a running mob's path), inside it doesn't
        // λ-Nero: blocks go against stopped water (the crosshair passes through it), so a hole in it isn't a trap
        CASES.put("place_against_stopped_water", new Spec(2, (h, c) -> {
            BlockPos w = new BlockPos(12, 1, 4);
            h.setBlock(w, Blocks.WATER);
            var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            Vec3 eye = h.absoluteVec(new Vec3(12.5, 1.5, 7.5));
            player.setPos(eye.x, eye.y - player.getEyeHeight(), eye.z);
            player.setYRot(180);   // (facing north, -z: at the water's south face)
            player.setXRot(0);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 4));
            var r = net.neoforged.neoforge.common.CommonHooks.onItemRightClick(player, net.minecraft.world.InteractionHand.MAIN_HAND);
            return () -> c.check("cobblestone went in front of the water's face", h.getBlockState(w.south()).is(Blocks.COBBLESTONE)
                && h.getBlockState(w).is(Blocks.WATER), r + " " + h.getBlockState(w.south()) + " / " + h.getBlockState(w));
        }));
        // λ-Nero: a lead lets a player drag a mob through stopped land (frozen, it moves only by the lead's pull)
        CASES.put("lead_drags_frozen_mob", new Spec(40, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 p = h.absoluteVec(new Vec3(14.5, 1.0, 4.5));
            var cow = new net.minecraft.world.entity.animal.cow.Cow(net.minecraft.world.entity.EntityTypes.COW, level);
            cow.setPos(p.x, p.y, p.z);
            level.addFreshEntity(cow);
            var player = h.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
            Vec3 pp = h.absoluteVec(new Vec3(6.5, 1.0, 4.5));
            player.setPos(pp.x, pp.y, pp.z);
            cow.setLeashedTo(player, true);
            double x0 = cow.getX();
            return () -> {
                c.check("the leashed cow was dragged towards the player", cow.getX() < x0 - 1, String.format("%.2f -> %.2f", x0 - p.x + 14.5, cow.getX() - p.x + 14.5));
                c.check("frozen, it keeps no momentum", cow.getX() < h.absoluteVec(new Vec3(7, 0, 0)).x
                    || cow.getDeltaMovement().horizontalDistanceSqr() < 1e-6, cow.getDeltaMovement().toString());
                cow.discard();
            };
        }));
        CASES.put("mobs_avoid_stopped_land", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 p = h.absoluteVec(new Vec3(3.5, 1.0, 4.5));
            var cow = new net.minecraft.world.entity.animal.cow.Cow(net.minecraft.world.entity.EntityTypes.COW, level);
            cow.setPos(p.x, p.y, p.z);
            level.addFreshEntity(cow);
            var ctx = new net.minecraft.world.level.pathfinder.PathfindingContext(level, cow);
            var in = net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getPathTypeStatic(ctx, h.absolutePos(new BlockPos(4, 1, 4)).mutable());
            var out = net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getPathTypeStatic(ctx, h.absolutePos(new BlockPos(13, 1, 4)).mutable());
            return () -> {
                c.check("inside: plain walkable", in == net.minecraft.world.level.pathfinder.PathType.WALKABLE, in.toString());
                c.check("outside: costly", out == net.minecraft.world.level.pathfinder.PathType.DAMAGING_IN_NEIGHBOR, out.toString());
                cow.discard();
            };
        }));
        // block entities
        CASES.put("furnace_burns_only_inside", new Spec(20, (h, c) -> {
            FurnaceBlockEntity in = furnace(h, new BlockPos(3, 1, 4)), out = furnace(h, new BlockPos(12, 1, 4));
            return () -> {
                c.check("inside: the furnace lit and took a coal", in.getItem(1).getCount() == 1, in.getItem(1).toString());
                c.check("outside: the furnace never lit", out.getItem(1).getCount() == 2, out.getItem(1).toString());
            };
        }));
        // a column with no field at all: LevelTicks keeps its scheduled ticks queued, and they run once a field
        // covers the block (time resumes where it stopped)
        CASES.put("time_resumes", new Spec(60, (h, c) -> {
            h.setBlock(new BlockPos(12, 3, 4), Blocks.SAND);
            ServerLevel level = h.getLevel();
            h.runAfterDelay(20, () -> {
                c.check("before the field: the sand hangs", h.getBlockState(new BlockPos(12, 3, 4)).is(Blocks.SAND));
                Vec3 p = h.absoluteVec(new Vec3(12.5, 2.5, 4.5));
                Field f = FieldData.get(level).add(level, p.x, p.y, p.z, 3.0);
                c.cleanup.add(() -> FieldData.get(level).remove(level, f.id()));
            });
            return () -> c.check("after the field came: the sand fell", h.getBlockState(new BlockPos(12, 1, 4)).is(Blocks.SAND)
                && h.getBlockState(new BlockPos(12, 3, 4)).isAir());
        }, false));
        // random ticks: cactus grows by random ticks only (no light needed); random tick speed raised for the test
        CASES.put("cactus_grows_only_inside", new Spec(40, (h, c) -> {
            ServerLevel level = h.getLevel();
            var rules = level.getGameRules();
            int speed = rules.get(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED);
            rules.set(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED, 4096, level.getServer());
            c.cleanup.add(() -> rules.set(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED, speed, level.getServer()));
            for (int x : new int[]{3, 12}) {
                h.setBlock(new BlockPos(x, 0, 4), Blocks.SAND);
                h.setBlock(new BlockPos(x, 1, 4), Blocks.CACTUS);
            }
            return () -> {
                var in = h.getBlockState(new BlockPos(3, 1, 4)); var out = h.getBlockState(new BlockPos(12, 1, 4));
                c.check("inside: the cactus grew", h.getBlockState(new BlockPos(3, 2, 4)).is(Blocks.CACTUS)
                    || in.getValue(net.minecraft.world.level.block.CactusBlock.AGE) > 0, in.toString());
                c.check("outside: the cactus didn't", out.is(Blocks.CACTUS) && out.getValue(net.minecraft.world.level.block.CactusBlock.AGE) == 0
                    && h.getBlockState(new BlockPos(12, 2, 4)).isAir(), out.toString());
            };
        }));
        // players: outside without a suit they freeze into a statue holding their things
        CASES.put("player_freezes_outside", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            p.getInventory().add(new ItemStack(Items.DIAMOND, 7));
            p.giveExperiencePoints(50);
            return () -> {
                var statues = h.getLevel().getEntitiesOfClass(Statue.class, new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(2));
                c.check("the player died", !p.isAlive(), "alive " + p.isAlive());
                c.check("one statue stands where the player froze", statues.size() == 1, statues.toString());
                if (statues.size() == 1) {
                    Statue s = statues.get(0);
                    c.check("the statue holds the diamonds", s.items().stream().anyMatch(i -> i.is(Items.DIAMOND) && i.getCount() == 7), s.items().toString());
                    c.check("the statue holds vanilla's share of the experience (level 4: 28)", s.xp() == 28, "xp " + s.xp());
                    c.check("the statue belongs to the player", s.owner().equals(p.getUUID()));
                    s.crumble(h.getLevel());
                    var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(2));
                    c.check("crumbling gives the diamonds back", drops.stream().anyMatch(d -> d.getItem().is(Items.DIAMOND)), drops.toString());
                    drops.forEach(Entity::discard);
                }
                remove(h, p);
            };
        }));
        // remains (Baughn: he died in running land and turned into items): any death leaves a statue holding the drops and
        // vanilla's share of the experience, no items or orbs on the ground; where time runs it falls and lies down
        CASES.put("remains_where_time_runs", new Spec(40, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 3.0, 4.5), true);
            p.getInventory().add(new ItemStack(Items.DIAMOND, 5));
            p.giveExperiencePoints(80);
            p.giveExperienceLevels(3);   // (levels as /xp add gives them count too: AdventurAgent)
            int points = org.erisia.stasis.Statue.points(p);
            kill(h, p);
            AABB box = new AABB(h.absolutePos(new BlockPos(3, 1, 4))).inflate(3);
            return () -> {
                var statues = h.getLevel().getEntitiesOfClass(Statue.class, box);
                c.check("the player died", !p.isAlive());
                c.check("one statue (remains)", statues.size() == 1, statues.toString());
                c.check("no items on the ground", h.getLevel().getEntitiesOfClass(ItemEntity.class, box).isEmpty());
                c.check("no experience orbs", h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, box).isEmpty());
                if (statues.size() == 1) {
                    Statue s = statues.get(0);
                    c.check("it holds the diamonds", s.items().stream().anyMatch(i -> i.is(Items.DIAMOND) && i.getCount() == 5), s.items().toString());
                    c.check("it holds vanilla's share of the experience (level x 7, at most 100)", s.xp() == points && points > 0, "xp " + s.xp() + ", expected " + points);
                    c.check("it belongs to the player", s.owner().equals(p.getUUID()));
                    c.check("it lies down", s.fallen());
                    c.check("it fell to the floor", s.onGround() && s.getY() < h.absoluteVec(new Vec3(3.5, 2.0, 4.5)).y, String.format("y %.2f", s.getY()));
                    s.discard();
                }
                remove(h, p);
            };
        }));
        // in stopped land the remains stand frozen where the player died (mid-air too); a field that comes over them later
        // lets them fall
        CASES.put("remains_in_stopped_land_fall_when_time_runs", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 3.0, 4.5), true);
            p.getInventory().add(new ItemStack(Items.EMERALD, 3));
            kill(h, p);
            AABB box = new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(3);
            double y0 = h.absoluteVec(new Vec3(12.5, 3.0, 4.5)).y;
            h.runAtTickTime(20, () -> {
                var statues = h.getLevel().getEntitiesOfClass(Statue.class, box);
                c.check("the player died", !p.isAlive(), "health " + p.getHealth() + " loaded " + p.connection.hasClientLoaded());
                c.check("one statue", statues.size() == 1, statues.toString());
                if (statues.size() == 1) {
                    Statue s = statues.get(0);
                    c.check("stopped: it stands", !s.fallen());
                    c.check("stopped: it hangs where the player died", Math.abs(s.getY() - y0) < 1e-6, String.format("y %.2f", s.getY()));
                }
                field(h, c, new Vec3(12.5, 2.5, 4.5), 3.5, 1.0);
            });
            return () -> {
                var statues = h.getLevel().getEntitiesOfClass(Statue.class, box);
                if (statues.size() == 1) {
                    Statue s = statues.get(0);
                    c.check("in the field: it lies down", s.fallen());
                    c.check("in the field: it fell", s.getY() < y0 - 1.0, String.format("y %.2f", s.getY()));
                    c.check("it still holds the emeralds", s.items().stream().anyMatch(i -> i.is(Items.EMERALD) && i.getCount() == 3), s.items().toString());
                    s.discard();
                }
                remove(h, p);
            };
        }));
        // Baughn 2026-11-10: a body left in a rift's core is always possessed, and its home is outside the rift, so it can be
        // reached legitimately (a stand-in rift: 3 blocks round the death spot)
        // nero 2026-11-27: always, wherever in the static rift: its outer zone and a strata pocket in a rift spell too, and a
        // freeze as much as any other death
        for (String where : List.of("core", "outer_zone", "strata_spell")) for (boolean freeze : new boolean[]{false, true})
        CASES.put("rift_body_always_possessed" + (where.equals("core") && !freeze ? "" : "_" + where + (freeze ? "_frozen" : "")), new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos spot = h.absolutePos(new BlockPos(12, 1, 4));
            BlockPos core = where.equals("outer_zone") ? spot.offset(6, 0, 0) : spot;   // (within the stand-in's reach, not its core)
            AABB pocket = new AABB(spot).inflate(3);
            if (where.equals("strata_spell")) {
                org.erisia.stasis.Remains.testRift = q -> false;
                org.erisia.stasis.Pockets.TEST.put(pocket, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.RIFT, 0.6f, 1000));
                c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(pocket));
            } else org.erisia.stasis.Remains.testRift = q -> Math.abs(q.getX() - core.getX()) <= 3 && Math.abs(q.getZ() - core.getZ()) <= 3
                && Math.abs(q.getY() - core.getY()) <= 3;
            c.cleanup.add(() -> org.erisia.stasis.Remains.testRift = null);
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            p.getInventory().add(new ItemStack(Items.EMERALD, 3));
            c.check("the spot is stopped", !Stasis.isRunning(level, spot));
            if (freeze) Freezing.freezeForTest(level, p);
            else kill(h, p);
            AABB box = new AABB(spot).inflate(6);
            return () -> {
                var statues = level.getEntitiesOfClass(Statue.class, box, x -> x.owner().equals(p.getUUID()));
                var taken = level.getEntitiesOfClass(org.erisia.stasis.PossessedStatue.class, box);
                c.check("no plain statue left in the rift", statues.isEmpty(), statues.toString());
                c.check("its body rose possessed", taken.size() == 1, taken.toString());
                if (taken.size() == 1) {
                    var ps = taken.get(0);
                    BlockPos home = ps.home();
                    c.check("its home is outside the rift and standable", !org.erisia.stasis.Remains.testRift.test(home)
                        && org.erisia.stasis.FaunaSpawner.standableForTest(level, home), home.toShortString());
                    // λ-Nero 2026-11-13: clear of the rift's reach, not just outside its core
                    c.check("its home is clear of the rift (no core within 8)", org.erisia.stasis.PossessedStatue.clearOfRiftForTest(level, home), home.toShortString());
                    c.check("its home is outside the strata's weather", org.erisia.stasis.Pockets.at(level, home.getX(), home.getY(), home.getZ()) == null, home.toShortString());
                    c.check("it carries the emeralds", ps.allItems().stream().anyMatch(i -> i.is(Items.EMERALD) && i.getCount() == 3), ps.allItems().toString());
                    // the owner's recovery compass points where the body stands again
                    BlockPos at = ps.blockPosition();
                    c.check("it stands again", ps.revert(false, "test"));
                    var dp = p.getLastDeathLocation();
                    c.check("the owner's death point is where it stands again", dp.isPresent() && dp.get().pos().distManhattan(at) <= 2,
                        dp.map(g -> g.pos().toShortString()).orElse("none") + " vs " + at.toShortString());
                    level.getEntitiesOfClass(Statue.class, box.inflate(4), x -> x.owner().equals(p.getUUID())).forEach(x -> {
                        x.items().clear();
                        x.discard();
                    });
                }
                remove(h, p);
            };
        }, false, true));   // (alone: the stand-in rift is one for the whole world)
        // but in a working field over a rift's outer zone the body is within reach: ordinary remains
        CASES.put("rift_zone_body_in_a_field_stays", new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos spot = h.absolutePos(new BlockPos(8, 1, 4)), core = spot.offset(40, 0, 0);
            org.erisia.stasis.Remains.testRift = q -> Math.abs(q.getX() - core.getX()) <= 34 && Math.abs(q.getZ() - core.getZ()) <= 34;
            c.cleanup.add(() -> org.erisia.stasis.Remains.testRift = null);
            field(h, c, new Vec3(8.5, 2.5, 4.5), 9, 1.0);
            c.check("the spot runs, in the outer zone", Stasis.isRunning(level, spot) && !org.erisia.stasis.Remains.testRift.test(spot)
                && !org.erisia.stasis.PossessedStatue.clearOfRiftForTest(level, spot));
            ServerPlayer p = survivalPlayer(h, new Vec3(8.5, 1.0, 4.5), true);
            p.getInventory().add(new ItemStack(Items.EMERALD, 3));
            kill(h, p);
            AABB box = new AABB(spot).inflate(6);
            // (at once: one taken in running land turns back into remains within a few ticks, half the time in place)
            c.check("nothing rose at the death", level.getEntitiesOfClass(org.erisia.stasis.PossessedStatue.class, box.inflate(16)).isEmpty());
            return () -> {
                var statues = level.getEntitiesOfClass(Statue.class, box, x -> x.owner().equals(p.getUUID()));
                c.check("its remains lie there", statues.size() == 1, statues.toString());
                var taken = level.getEntitiesOfClass(org.erisia.stasis.PossessedStatue.class, box.inflate(16));
                c.check("nothing rose", taken.isEmpty(), taken.toString());
                statues.forEach(x -> {
                    x.items().clear();
                    x.discard();
                });
                remove(h, p);
            };
        }, true, true));
        // remains lying on a block fall when it's taken away (AdventurAgent: they floated where a pillar had been)
        CASES.put("remains_fall_when_support_goes", new Spec(50, (h, c) -> {
            h.setBlock(new BlockPos(3, 2, 4), Blocks.STONE);
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 3.0, 4.5), true);
            p.getInventory().add(new ItemStack(Items.DIAMOND, 1));
            kill(h, p);
            AABB box = new AABB(h.absolutePos(new BlockPos(3, 1, 4))).inflate(3);
            double top = h.absoluteVec(new Vec3(3.5, 3.0, 4.5)).y;
            h.runAtTickTime(15, () -> {
                var statues = h.getLevel().getEntitiesOfClass(Statue.class, box);
                c.check("the player died", !p.isAlive(), "health " + p.getHealth() + " loaded " + p.connection.hasClientLoaded());
                c.check("one statue", statues.size() == 1, statues.toString());
                if (statues.size() == 1)
                    c.check("it lies on the block", statues.get(0).fallen() && Math.abs(statues.get(0).getY() - top) < 0.01,
                        String.format("y %.2f", statues.get(0).getY()));
                h.setBlock(new BlockPos(3, 2, 4), Blocks.AIR);
            });
            return () -> {
                var statues = h.getLevel().getEntitiesOfClass(Statue.class, box);
                if (statues.size() == 1) {
                    c.check("the block gone, it fell to the floor", statues.get(0).getY() < top - 0.9, String.format("y %.2f", statues.get(0).getY()));
                    statues.get(0).discard();
                }
                remove(h, p);
            };
        }));
        // keepInventory: nothing drops, so no remains. Isolated: the game rule is world-wide, and the other remains_* tests
        // in its batch found no drops
        CASES.put("remains_not_with_keep_inventory", new Spec(10, (h, c) -> {
            var rules = h.getLevel().getGameRules();
            var key = net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY;
            boolean was = rules.get(key);
            rules.set(key, true, h.getLevel().getServer());
            c.cleanup.add(() -> rules.set(key, was, h.getLevel().getServer()));
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            p.getInventory().add(new ItemStack(Items.DIAMOND, 2));
            p.giveExperiencePoints(30);
            kill(h, p);
            AABB box = new AABB(h.absolutePos(new BlockPos(3, 1, 4))).inflate(3);
            return () -> {
                c.check("the player died", !p.isAlive());
                c.check("no statue", h.getLevel().getEntitiesOfClass(Statue.class, box).isEmpty());
                c.check("the player kept the diamonds", p.getInventory().countItem(Items.DIAMOND) == 2);
                remove(h, p);
            };
        }, true, true));
        CASES.put("player_safe_inside", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            return () -> {
                c.check("inside the field the player is fine", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                remove(h, p);
            };
        }));
        // eddies (Baughn): a weak field has drifting stopped pockets; flames and EA keep the steady rule; an unsuited
        // player caught in one is held but never made a statue
        CASES.put("eddies_in_a_weak_field", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            Field f = field(h, c, new Vec3(8.5, 6.5, 4.5), 14, 1.0);
            int[] counts = new int[3];
            BlockPos[] pocket = {null};
            Runnable count = () -> {
                counts[0] = counts[1] = counts[2] = 0;
                Field now = FieldData.get(level).get(f.id()).orElseThrow();
                for (int x = -10; x <= 10; x++)
                    for (int y = -6; y <= 6; y++)
                        for (int z = -10; z <= 10; z++) {
                            BlockPos p = BlockPos.containing(now.x() + x, now.y() + y, now.z() + z);
                            if (!now.containsBlock(p.getX(), p.getY(), p.getZ())) continue;
                            counts[0]++;
                            if (!Stasis.isRunning(level, p)) {
                                counts[1]++;
                                if (Stasis.isRunningSteady(level, p)) counts[2]++;
                                if (pocket[0] == null && y == -6 + 2) pocket[0] = p;
                            }
                        }
            };
            return () -> {
                count.run();
                c.check("a healthy field has no pockets", counts[1] == 0, counts[1] + " of " + counts[0]);
                FieldData.get(level).update(level, f.id(), x -> x.withFailing(0.95));
                pocket[0] = null;
                count.run();
                // the share aimed at is 40% (Eddies.share at failing 0.95), but this box holds only ~85 four-block cells of a
                // noise whose blobs span several cells, so where the test lands moves it: over 20000 random places, seeds
                // and times it was 10-74% (mean 38%, 0.9% at or over 60%, the old bound, which failed 1 in 5 on 2026-10-30)
                c.check("a weak field: 5-80% of it in stopped pockets", counts[1] > 0.05 * counts[0] && counts[1] < 0.8 * counts[0], counts[1] + " of " + counts[0]);
                c.check("the steady rule (flames, EA) ignores them", counts[2] == counts[1], counts[2] + " vs " + counts[1]);
                if (pocket[0] != null) {
                    ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
                    p.teleportTo(pocket[0].getX() + 0.5, pocket[0].getY(), pocket[0].getZ() + 0.5);
                    for (int i = 0; i < 400; i++) Freezing.tick(p);
                    c.check("held in the pocket, never a statue", p.isAlive() && Freezing.ticks(p) > 0 && Freezing.ticks(p) < org.erisia.stasis.StasisConfig.freezeTicks(),
                        "alive " + p.isAlive() + ", ticks " + Freezing.ticks(p));
                    // the freeze is a slow field of the player's own (λ-Nero): nearly frozen, nearly still
                    double r = org.erisia.stasis.PlayerRates.rate(p);
                    c.check("held: the player runs at ~0.1x (their own slow field)", r > 0.05 && r < 0.2, "rate " + r);
                    remove(h, p);
                } else c.check("found a pocket at player height", false, "none");
            };
        }, false, true));
        // /stasis exempt (Baughn): the mechanic leaves the player alone in stopped land; off again, they freeze
        CASES.put("exempt_player_never_freezes", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            var server = h.getLevel().getServer();
            return () -> {
                org.erisia.stasis.Exempt.set(server, p.getUUID(), true);
                try {
                    for (int i = 0; i < 300; i++) Freezing.tick(p);
                    c.check("exempt: no freeze in stopped land", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                    c.check("exempt: full speed", org.erisia.stasis.PlayerRates.rate(p) == 1.0, "rate " + org.erisia.stasis.PlayerRates.rate(p));
                } finally {
                    org.erisia.stasis.Exempt.set(server, p.getUUID(), false);
                }
                for (int i = 0; i < 40; i++) Freezing.tick(p);
                c.check("not exempt: the freeze starts", Freezing.ticks(p) > 0, "ticks " + Freezing.ticks(p));
                remove(h, p);
            };
        }));
        // Baughn (like the Corpse mod): breaking your statue puts each thing back where it was
        CASES.put("statue_items_back_in_place", new Spec(20, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            return () -> {
                var inv = p.getInventory();
                inv.setItem(3, new ItemStack(net.minecraft.world.item.Items.DIAMOND_PICKAXE));
                inv.setItem(20, new ItemStack(net.minecraft.world.item.Items.BREAD, 7));
                p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
                int head = -1;
                for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(net.minecraft.world.item.Items.IRON_HELMET)) head = i;
                org.erisia.stasis.Statue st = org.erisia.stasis.Statue.of(h.getLevel(), p);
                c.check("the statue took everything", inv.isEmpty() && st.items().size() == 3, st.items().size() + " items");
                inv.setItem(0, new ItemStack(net.minecraft.world.item.Items.STICK));   // (something picked up since)
                st.crumble(h.getLevel(), p);
                c.check("pickaxe back in hotbar slot 3", inv.getItem(3).is(net.minecraft.world.item.Items.DIAMOND_PICKAXE), inv.getItem(3).toString());
                c.check("bread back in slot 20", inv.getItem(20).is(net.minecraft.world.item.Items.BREAD) && inv.getItem(20).getCount() == 7, inv.getItem(20).toString());
                c.check("helmet back on the head", head >= 0 && p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(net.minecraft.world.item.Items.IRON_HELMET),
                    "slot " + head + ": " + p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD));
                c.check("what was picked up since stays", inv.getItem(0).is(net.minecraft.world.item.Items.STICK), inv.getItem(0).toString());
                remove(h, p);
            };
        }));
        CASES.put("statue_keeps_what_doesnt_fit", new Spec(20, (h, c) -> {
            // Baughn 2026-11-07: a right click on his remains with a full inventory dropped the rest into lava
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            return () -> {
                var inv = p.getInventory();
                inv.setItem(3, new ItemStack(net.minecraft.world.item.Items.DIAMOND_PICKAXE));
                inv.setItem(20, new ItemStack(net.minecraft.world.item.Items.BREAD, 7));
                org.erisia.stasis.Statue st = org.erisia.stasis.Statue.of(h.getLevel(), p);
                for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 64));   // full since
                var near = new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(6);
                int before = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, near).size();
                boolean all = st.crumble(h.getLevel(), p);
                int dropped = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, near).size() - before;
                c.check("a full inventory: nothing given back, nothing dropped, the statue stays with both", !all && dropped == 0
                    && !st.isRemoved() && st.items().size() == 2, "all " + all + ", dropped " + dropped + ", left " + st.items().size());
                inv.setItem(3, ItemStack.EMPTY);
                all = st.crumble(h.getLevel(), p);
                c.check("one slot free (the pickaxe's): the pickaxe comes back to it, the bread stays", !all && inv.getItem(3).is(net.minecraft.world.item.Items.DIAMOND_PICKAXE)
                    && st.items().size() == 1 && st.items().get(0).is(net.minecraft.world.item.Items.BREAD), st.items().toString());
                inv.setItem(20, ItemStack.EMPTY);
                all = st.crumble(h.getLevel(), p);
                c.check("room for the bread: all back, the statue gone", all && st.isRemoved() && inv.getItem(20).is(net.minecraft.world.item.Items.BREAD), inv.getItem(20).toString());
                remove(h, p);
            };
        }));
        CASES.put("remains_mid_air_death_point_on_the_ground", new Spec(5, (h, c) -> {
            // λ-Nero 2026-11-07: a wormhole set with a recovery compass found no floor at remains frozen in mid-air
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 4.0, 4.5), true);
            ServerPlayer q = survivalPlayer(h, new Vec3(14.5, 1.0, 4.5), true);
            return () -> {
                p.getInventory().add(new ItemStack(Items.DIAMOND));
                q.getInventory().add(new ItemStack(Items.DIAMOND));
                org.erisia.stasis.Statue hung = org.erisia.stasis.Statue.of(h.getLevel(), p), low = org.erisia.stasis.Statue.of(h.getLevel(), q);
                var was = net.minecraft.core.GlobalPos.of(h.getLevel().dimension(), low.blockPosition());
                q.setLastDeathLocation(java.util.Optional.of(was));
                org.erisia.stasis.Remains.reachable(p, hung);
                org.erisia.stasis.Remains.reachable(q, low);
                var at = p.getLastDeathLocation().map(net.minecraft.core.GlobalPos::pos).orElse(null);
                BlockPos floorTop = h.absolutePos(new BlockPos(12, 1, 4));
                c.check("remains 3 blocks up: the death point is the ground under them", at != null && at.getX() == floorTop.getX()
                    && at.getZ() == floorTop.getZ() && at.getY() == floorTop.getY(), "at " + at + ", floor " + floorTop + ", remains " + hung.blockPosition());
                c.check("remains on the floor: the death point stays", q.getLastDeathLocation().orElse(null) == was, "" + q.getLastDeathLocation());
                hung.discard();
                low.discard();
                remove(h, p);
                remove(h, q);
            };
        }));
        CASES.put("suits_enchantable", new Spec(2, (h, c) -> () -> {
            // Baughn 2026-11-07: the Delver suit and the stasis armour take armour enchantments
            var reg = h.getLevel().registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
            var prot = reg.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION).value();
            var mending = reg.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.MENDING).value();
            for (var item : new net.minecraft.world.item.Item[]{org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get(),
                org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(), org.erisia.stasis.StasisRegistry.STASIS_LEGS.get()}) {
                ItemStack st = new ItemStack(item);
                var e = st.get(net.minecraft.core.component.DataComponents.ENCHANTABLE);
                c.check(item + ": enchantable at a table, Protection and Mending apply", e != null && e.value() >= 9 && prot.canEnchant(st) && mending.canEnchant(st),
                    "enchantable " + e);
            }
        }));
        CASES.put("player_grace_after_login", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), false);
            return () -> {
                c.check("just logged in: no freezing yet", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                remove(h, p);
            };
        }));
        // suits: a full charged set keeps its wearer going (and draws power); part of a set, or no charge, doesn't
        CASES.put("delver_suit_protects", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            return () -> {
                double e = ((org.erisia.stasis.DelverSuitItem) p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).getItem())
                    .getEnergy(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD));
                c.check("suited: no freezing", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                double full = org.erisia.stasis.StasisRegistry.DELVER_HELMET.get().getEnergyMax(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD));
                c.check("the suit drew power (10 W per piece)", e < full && e > full - 10 * 135 / 20.0 - 1, String.format("%.1f J", e));
                c.check("a full Delver suit lasts 30 minutes (Baughn)", Math.abs(full - 10 * 60 * 30) < 1e-6, full + " J");
                c.check("a full suit: no Mining Fatigue (Baughn)", !p.hasEffect(net.minecraft.world.effect.MobEffects.MINING_FATIGUE));
                var sealed = h.getLevel().getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", "guide/sealed_suit"));
                c.check("all four charged: Sealed Suit (λ-Nero's guide)", sealed != null && p.getAdvancements().getOrStartProgress(sealed).isDone());
                remove(h, p);
            };
        }));
        // λ-Nero, Baughn 2026-10-18: in the plain Grey a chest piece is enough (for other armour and enchantments), but it
        // carries the whole suit's draw; without one the suit doesn't work
        CASES.put("partial_suit_freezes", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), null,
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            return () -> {
                c.check("three pieces but no chest piece: the player froze", !p.isAlive());
                remove(h, p);
            };
        }));
        CASES.put("chest_piece_alone_protects", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, null, org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(), null, null);
            var chest = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            var item = (org.erisia.stasis.DelverSuitItem) chest.getItem();
            double full = item.getEnergy(chest);
            return () -> {
                c.check("a chest piece alone: no freezing in the plain Grey", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                c.check("but digging is slow (Mining Fatigue I: a full suit takes it away)", p.hasEffect(net.minecraft.world.effect.MobEffects.MINING_FATIGUE));
                double used = full - item.getEnergy(chest), perPiece = item.stasisDraw(chest) * 130 / 20.0;
                c.check("it draws for the whole suit (4 pieces' worth)", used > 3.8 * perPiece && used < 4.3 * perPiece,
                    String.format("%.1f J, one piece's share %.1f J", used, perPiece));
                remove(h, p);
            };
        }));
        CASES.put("chest_piece_alone_in_mist", new Spec(60, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 1000));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, null, org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(), null, null);
            var chest = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            var item = (org.erisia.stasis.StasisArmorItem) chest.getItem();
            double full = item.getEnergy(chest);
            return () -> {
                org.erisia.stasis.Pockets.TEST.remove(box);
                c.check("in mist a lone chest piece (even stasis armour) lets the freeze creep in", p.isAlive() && Freezing.ticks(p) > 20,
                    "ticks " + Freezing.ticks(p));
                double used = full - item.getEnergy(chest), plain = 4 * item.stasisDraw(chest) * 60 / 20.0;
                c.check("and drains x2 x (1 + 3 missing) over the whole suit's draw", used > 7 * plain, String.format("%.1f J vs %.1f", used, plain));
                remove(h, p);
            };
        }));
        // all four pieces worn, the boots run flat (nero 1575808065721340005: lashtear froze in a storm "with the whole
        // suit", no word on screen): the freeze creeps in, and the warning names the empty piece
        CASES.put("flat_boots_in_mist_warn", new Spec(60, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 1000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(box));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            wear(p, true, org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), null);
            wear(p, false, null, null, null, org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            // (a helmet drained to a residue below one tick's share, as the suit's own draw leaves a piece: flat too)
            var helmet = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
            ((mods.eln.item.electricalinterface.IItemEnergyBattery) helmet.getItem()).setEnergy(helmet, 0.001);
            return () -> {
                c.check("worn but empty boots let the freeze creep in, in mist", p.isAlive() && Freezing.ticks(p) > 5, "ticks " + Freezing.ticks(p));
                var weak = Freezing.weakPieces(p);
                c.check("the warning names the flat helmet and the empty boots", weak.size() == 2 && weak.get(0).endsWith(" empty")
                    && weak.get(1).endsWith(" empty") && !weak.get(0).startsWith("no "), String.valueOf(weak));
                c.check("both count as flat (the chat line's bits)", Freezing.flatPieces(p) == 9, "bits " + Freezing.flatPieces(p));
                String w = Freezing.creepWarning(false, java.util.List.of("no helmet", "boots empty"), true, 75.2);
                c.check("warning: why, what it ends in, when", w.equals("Suit: no helmet, boots empty. Turning to a statue in 1:16"), w);
            };
        }));
        // a full charged suit in a rift holds out ~8 s, then freezes: Overwhelmed and Saw the end of the universe, not It's
        // Damp, which is for a partial suit (lashtear 2026-11-27, frozen in a rift pocket with four charged pieces)
        CASES.put("full_suit_holds_out_in_a_rift", new Spec(200, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.RIFT, 1f, 1000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(box));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            wear(p, true, org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            var level = h.getLevel();
            java.util.function.Function<String, Boolean> has = k -> {
                var adv = level.getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", "deaths/" + k));
                return adv != null && p.getAdvancements().getOrStartProgress(adv).isDone();
            };
            h.runAtTickTime(40, () -> c.check("a full charged suit holds out in a rift: alive after 2 s, freezing", p.isAlive()
                && Freezing.ticks(p) > 10 && Freezing.ticks(p) < org.erisia.stasis.StasisConfig.freezeTicks(), "alive " + p.isAlive() + ", ticks " + Freezing.ticks(p)));
            return () -> {
                c.check("... then a rift freezes it (8 s)", !p.isAlive());
                c.check("frozen: Saw the end of the universe", has.apply("end_of_universe"));
                c.check("and Overwhelmed: the whole suit was working", has.apply("overwhelmed"));
                c.check("not It's Damp: all four pieces were worn and charged", !has.apply("its_damp"));
                level.getEntitiesOfClass(Statue.class, box.inflate(4)).forEach(Entity::discard);
            };
        }));
        // ... and three charged pieces frozen there: It's Damp, judged on what was worn at the freeze (it was judged after
        // the statue had taken the armour: none counted as worn, or a charged rift pendant stood in for the chest, so a
        // full suit got It's Damp: lashtear 2026-11-27)
        CASES.put("partial_suit_rift_death_damp", new Spec(160, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.RIFT, 1f, 1000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(box));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            wear(p, true, null, org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            var level = h.getLevel();
            java.util.function.Function<String, Boolean> has = k -> {
                var adv = level.getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", "deaths/" + k));
                return adv != null && p.getAdvancements().getOrStartProgress(adv).isDone();
            };
            h.runAtTickTime(80, () -> c.check("three pieces hold out 6 s: alive at 4 s", p.isAlive(), "ticks " + Freezing.ticks(p)));
            return () -> {
                c.check("a rift freezes three charged pieces", !p.isAlive());
                c.check("It's Damp: a piece was missing", has.apply("its_damp"));
                level.getEntitiesOfClass(Statue.class, box.inflate(4)).forEach(Entity::discard);
            };
        }));
        // the suit's countdown counts what drains it (review of 2026-11-09: it divided by the base draw, so in mist, x2, it
        // said twice the time left): the seconds it shows match the charge over the drain measured
        CASES.put("suit_countdown_counts_the_drain", new Spec(60, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 1000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(box));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            wear(p, true, org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            net.minecraft.world.entity.EquipmentSlot[] slots = {net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
                net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
            java.util.function.Supplier<double[]> energy = () -> {
                double[] e = new double[4];
                for (int i = 0; i < 4; i++) {
                    var st = p.getItemBySlot(slots[i]);
                    e[i] = ((mods.eln.item.electricalinterface.IItemEnergyBattery) st.getItem()).getEnergy(st);
                }
                return e;
            };
            double[][] at = new double[2][];
            double[] shown = new double[1];
            h.runAfterDelay(10, () -> at[0] = energy.get());
            h.runAfterDelay(50, () -> {
                at[1] = energy.get();
                shown[0] = Freezing.suitSecondsLeft(p);
            });
            return () -> {
                c.check("in mist a full stasis suit protects", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                double real = Double.MAX_VALUE;
                for (int i = 0; i < 4; i++) {
                    double perSecond = (at[0][i] - at[1][i]) / 2.0;
                    if (perSecond > 0) real = Math.min(real, at[1][i] / perSecond);
                }
                c.check("the countdown is the charge over the drain it has (x2 in mist)", Math.abs(shown[0] - real) < 0.06 * real,
                    String.format("shows %.0f s, the drain gives %.0f s", shown[0], real));
            };
        }));
        // Baughn: an empty piece should not be worse than not wearing it (it used to switch the whole suit off, with
        // charge left in the chest piece): a full suit with empty boots works like the three charged pieces
        CASES.put("empty_piece_counts_as_not_worn", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            var boots = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET);
            ((org.erisia.stasis.DelverSuitItem) boots.getItem()).setEnergy(boots, 0);
            var chest = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
            var item = (org.erisia.stasis.DelverSuitItem) chest.getItem();
            double full = item.getEnergy(chest);
            return () -> {
                c.check("empty boots, the rest charged: no freezing", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                double used = full - item.getEnergy(chest), perPiece = item.stasisDraw(chest) * 130 / 20.0;
                c.check("the three charged pieces carry the boots' share (4/3 each)", used > 1.25 * perPiece && used < 1.45 * perPiece,
                    String.format("%.1f J, one piece's share %.1f J", used, perPiece));
                c.check("an empty piece counts as missing (Mining Fatigue, as with three pieces)", p.hasEffect(net.minecraft.world.effect.MobEffects.MINING_FATIGUE));
                remove(h, p);
            };
        }));
        // Baughn's respawn chain: a bed in stopped land, world spawn stopped too: the nearest working field's surface,
        // else any field with room to stand
        CASES.put("respawn_into_a_field", new Spec(3, (h, c) -> {
            ServerLevel level = h.getLevel();
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            BlockPos bed = h.absolutePos(new BlockPos(14, 1, 6));
            var t = new net.minecraft.world.level.portal.TeleportTransition(level, Vec3.atBottomCenterOf(bed), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING);
            Vec3 small = h.absoluteVec(new Vec3(3.5, 2.5, 4.5)), big = h.absoluteVec(new Vec3(9.5, 1.0, 4.5));
            Field smallF = FieldData.get(level).add(level, small.x, small.y, small.z, 3.2);
            Field working = FieldData.get(level).add(level, big.x, big.y, big.z, 8.5);
            c.cleanup.add(() -> FieldData.get(level).remove(level, smallF.id()));
            c.cleanup.add(() -> FieldData.get(level).remove(level, working.id()));
            BlockPos inSmall = org.erisia.stasis.SafeRespawn.anywhereIn(level, smallF), inBig = org.erisia.stasis.SafeRespawn.anywhereIn(level, working);
            // (only this test's fields: other tests' run beside it; and the test area is roofed, so none is "above ground"
            // and the chain goes on to any field, the nearest to the bed first)
            var into = org.erisia.stasis.SafeRespawn.intoFields(p, t, List.of(smallF, working));
            BlockPos chosen = into == null ? null : BlockPos.containing(into.position());
            int floor = h.absolutePos(BlockPos.ZERO).getY();
            return () -> {
                c.check("a field: the highest spot with room to stand, by its centre", inSmall != null
                    && smallF.containsBlock(inSmall.getX(), inSmall.getY(), inSmall.getZ()) && inSmall.getY() == floor + 1, String.valueOf(inSmall));
                c.check("bed stopped: into the nearest field with room (its highest spot: the test area's roof is in it)",
                    chosen != null && chosen.equals(inBig) && working.containsBlock(chosen.getX(), chosen.getY(), chosen.getZ()),
                    chosen + " vs " + inBig);
                remove(h, p);
            };
        }, false, true));
        // a lull (Baughn 2026-10-21): time runs in its column, 1.0 at the core fading to 0.4 at the edge; an unsuited player
        // in it doesn't freeze; the respawn's last resort lands at its centre
        CASES.put("lull_runs_time", new Spec(130, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 ctr = h.absoluteVec(new Vec3(8.0, 1.0, 4.0));
            var lull = new org.erisia.stasis.Lulls.Lull((float) ctr.x, (float) ctr.z, 6.5f, 777);
            org.erisia.stasis.Lulls.TEST.add(lull);
            c.cleanup.add(() -> org.erisia.stasis.Lulls.TEST.remove(lull));
            ServerPlayer p = survivalPlayer(h, new Vec3(8.5, 1.0, 4.5), true);
            BlockPos core = h.absolutePos(new BlockPos(8, 1, 4)), edge = h.absolutePos(new BlockPos(13, 1, 4)), out = h.absolutePos(new BlockPos(15, 1, 4));
            String rates = String.format("%.2f %.2f %.2f", Stasis.rateAt(level, core), Stasis.rateAt(level, edge), Stasis.rateAt(level, out));
            BlockPos spot = org.erisia.stasis.SafeRespawn.intoLull(level, h.absolutePos(new BlockPos(1, 1, 1)));
            return () -> {
                c.check("core 1.0, near the edge slower (0.4-0.6), outside stopped", rates.startsWith("1.00 0.") && rates.endsWith(" 0.00")
                    && Double.parseDouble(rates.split(" ")[1]) <= 0.6, rates);
                c.check("an unsuited player in it doesn't freeze", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                c.check("the respawn's last resort: its core, standable, running", spot != null && Stasis.isRunning(level, spot)
                    && Math.hypot(spot.getX() + 0.5 - ctr.x, spot.getZ() + 0.5 - ctr.z) <= 6.5 * org.erisia.stasis.Lulls.CORE + 1, String.valueOf(spot));
                remove(h, p);
            };
        }, false, true));
        // λ-Nero's guide tab and the new deaths: every one loads (a bad trigger or predicate drops it silently)
        CASES.put("guide_advancements_load", new Spec(1, (h, c) -> () -> {
            var adv = h.getLevel().getServer().getAdvancements();
            java.util.List<String> missing = new java.util.ArrayList<>();
            for (String id : List.of("guide/root", "guide/the_cure", "guide/sealed_suit", "guide/fortified_suit", "guide/shards_of_time",
                "guide/safe_harbour", "guide/the_last_chance", "guide/breach", "deaths/its_damp", "deaths/overwhelmed", "deaths/lights_out", "deaths/were_then", "breaking_it"))
                if (adv.get(net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", id)) == null) missing.add(id);
            c.check("all the guide and new death advancements load", missing.isEmpty(), missing.toString());
        }, false));
        // λ-Nero: The Last Chance within ~5 blocks of a ruin's tower (some generate without the cottage)
        CASES.put("last_chance_near_a_ruined_tower", new Spec(45, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            t.ruined = true;
            ServerPlayer near = survivalPlayer(h, new Vec3(8.5, 1.0, 4.5), true), far = survivalPlayer(h, new Vec3(14.5, 1.0, 4.5), true);
            var adv = h.getLevel().getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", "guide/the_last_chance"));
            return () -> {
                c.check("5 blocks from the ruin's tower: The Last Chance; 11 away: not", adv != null && near.getAdvancements().getOrStartProgress(adv).isDone()
                    && !far.getAdvancements().getOrStartProgress(adv).isDone());
                remove(h, near);
                remove(h, far);
            };
        }, true));
        CASES.put("empty_suit_freezes", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, false, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            return () -> {
                c.check("an uncharged suit: the player froze", !p.isAlive());
                remove(h, p);
            };
        }));
        CASES.put("stasis_armor_protects", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            return () -> {
                c.check("stasis-proof E-Coal: no freezing", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                remove(h, p);
            };
        }));
        // the stasis suit's tooltip says why the armour bar is empty (lashtear), and that is true: no armour points, and a
        // charged piece absorbs a share of a hit, an empty one nothing; the Delver suit has armour points and no such line
        CASES.put("stasis_armor_tooltip", new Spec(1, (h, c) -> () -> {
            for (var i : java.util.List.of(org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get(),
                org.erisia.stasis.StasisRegistry.DELVER_CHEST.get())) {
                boolean stasis = i instanceof org.erisia.stasis.StasisArmorItem;
                var s = new net.minecraft.world.item.ItemStack(i);
                var lines = new java.util.ArrayList<String>();
                i.appendHoverText(s, net.minecraft.world.item.Item.TooltipContext.EMPTY, net.minecraft.world.item.component.TooltipDisplay.DEFAULT,
                    t -> lines.add(t.getString()), net.minecraft.world.item.TooltipFlag.NORMAL);
                String all = String.join(" | ", lines);
                c.check(i + ": says it has no armour points only if it is the stasis suit", all.contains("No base armour") == stasis, all);
                double[] points = {0};
                s.getOrDefault(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY)
                    .modifiers().forEach(m -> { if (m.attribute().is(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)) points[0] += m.modifier().amount(); });
                c.check(i + ": armour points " + points[0], points[0] > 0 != stasis, all);
                if (i instanceof org.erisia.stasis.StasisArmorItem a) {
                    double empty = a.absorbRatio(s);
                    a.setEnergy(s, a.getEnergyMax(s));
                    double full = a.absorbRatio(s);
                    c.check(i + ": empty absorbs nothing, charged a share", empty == 0 && full > 0 && full < 1, empty + ", " + full);
                }
            }
        }));
        // towers: height sets the radius; half a store starts the field; an empty store collapses it over 15 s
        // survey poles extend like scaffolding: the mast from anywhere on it, booms outward, sneaking starts a boom
        CASES.put("poles_extend_like_scaffolding", new Spec(25, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 6);   // poles y3..y8
            var player = h.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
            var pole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get();
            java.util.function.BiConsumer<BlockPos, net.minecraft.core.Direction> use = (local, face) -> {
                BlockPos a = h.absolutePos(local);
                var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(a).relative(face, 0.5), face, a, false);
                new ItemStack(pole).useOn(new net.minecraft.world.item.context.UseOnContext(h.getLevel(), player,
                    net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(pole), hit));
            };
            java.util.function.BiPredicate<BlockPos, net.minecraft.core.Direction.Axis> at = (local, axis) -> {
                var st = h.getBlockState(local);
                return st.is(pole) && st.getValue(org.erisia.stasis.TowerPoleBlock.AXIS) == axis;
            };
            var Y = net.minecraft.core.Direction.Axis.Y;
            var X = net.minecraft.core.Direction.Axis.X;
            use.accept(new BlockPos(3, 3, 4), net.minecraft.core.Direction.NORTH);
            c.check("side of the lowest mast pole: the mast grows at its top", at.test(new BlockPos(3, 9, 4), Y) && h.getBlockState(new BlockPos(3, 3, 3)).isAir());
            player.setShiftKeyDown(true);
            use.accept(new BlockPos(3, 3, 4), net.minecraft.core.Direction.EAST);
            c.check("sneaking on the mast's side: a boom starts", at.test(new BlockPos(4, 3, 4), X));
            player.setShiftKeyDown(false);
            use.accept(new BlockPos(4, 3, 4), net.minecraft.core.Direction.UP);
            use.accept(new BlockPos(4, 3, 4), net.minecraft.core.Direction.UP);
            c.check("on the boom: it grows outward, away from the mast", at.test(new BlockPos(5, 3, 4), X) && at.test(new BlockPos(6, 3, 4), X)
                && !h.getBlockState(new BlockPos(4, 4, 4)).is(pole));
            player.setShiftKeyDown(true);
            use.accept(new BlockPos(3, 3, 4), net.minecraft.core.Direction.EAST);
            c.check("sneaking on the mast's side again: that boom grows", at.test(new BlockPos(7, 3, 4), X));
            // a boom at the top is against the rules (it needs 2 mast poles above it): refused at placement
            use.accept(new BlockPos(3, 9, 4), net.minecraft.core.Direction.EAST);
            c.check("a boom at the mast top is refused", !h.getBlockState(new BlockPos(4, 9, 4)).is(pole));
            player.setShiftKeyDown(false);
            return () -> c.check("only the mast counts as segments", t.segments() == 7, "segments " + t.segments());
        }));
        // Baughn: a boom may start from the core's top block (y 2), e.g. a lopsided H 4 tower
        CASES.put("boom_from_core_top", new Spec(1, (h, c) -> {
            BlockPos base = new BlockPos(3, 1, 4);
            tower(h, base, 2);                                                     // H 4
            var boomPole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState()
                .setValue(org.erisia.stasis.TowerPoleBlock.AXIS, net.minecraft.core.Direction.Axis.X);
            h.setBlock(base.above().east(1), boomPole);
            h.setBlock(base.above().east(2), boomPole);
            var l = org.erisia.stasis.TowerStructure.scan(h.getLevel(), h.absolutePos(base), 100);
            return () -> c.check("H 4 with a boom E 2 at y 2, valid", l != null && l.H() == 4
                && l.booms().equals(List.of(new org.erisia.stasis.towergen.Layout.Boom(2, 0, 2))) && l.violations().isEmpty(), l + " " + (l == null ? "" : l.violations()));
        }, false, true));
        // P3d: the core reads its poles into a layout, builds it off-thread, then turns the poles into ladder / hidden
        CASES.put("tower_reads_poles", new Spec(1, (h, c) -> {
            BlockPos base = new BlockPos(3, 1, 4);
            tower(h, base, 12);
            var boomPole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState()
                .setValue(org.erisia.stasis.TowerPoleBlock.AXIS, net.minecraft.core.Direction.Axis.X);
            for (int i = 1; i <= 4; i++) h.setBlock(base.above(7).east(i), boomPole);
            h.setBlock(base.above(10).west(1), boomPole);
            h.setBlock(base.above(4).north(1), org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get());   // vertical: not a boom
            var l = org.erisia.stasis.TowerStructure.scan(h.getLevel(), h.absolutePos(base), 100);
            return () -> c.check("mast 12 (H 14), booms E 4 at y 8 and W 1 at y 11",
                l != null && l.H() == 14 && l.booms().equals(List.of(new org.erisia.stasis.towergen.Layout.Boom(8, 0, 4),
                    new org.erisia.stasis.towergen.Layout.Boom(11, 2, 1))), String.valueOf(l));
        }, false, true));
        // Baughn: a small tower's mast pole just above the core was invisible (its transition bay starts at the ground,
        // so there was no ladder, and the drawn pole starts higher up): the ladder now reaches the pole's socket
        CASES.put("small_tower_has_no_invisible_poles", new Spec(120, (h, c) -> {
            org.erisia.stasis.TowerStructure.syncBuild = true;
            c.cleanup.add(() -> org.erisia.stasis.TowerStructure.syncBuild = false);
            BlockPos base = new BlockPos(3, 1, 4);
            var t = tower(h, base, 5);
            return () -> {
                var s = t.structure;
                c.check("built OK", s.status == org.erisia.stasis.TowerStructure.Status.OK, s.status + " " + s.message);
                var first = h.getBlockState(base.above(2)).getValue(org.erisia.stasis.TowerPoleBlock.PART);
                c.check("the pole above the core is a ladder", first == org.erisia.stasis.TowerPoleBlock.Part.LADDER,
                    first + ", ladder top " + s.ladderTop);
                StringBuilder sb = new StringBuilder();
                for (int k = 1; k <= 5; k++) {
                    var part = h.getBlockState(base.above(1 + k)).getValue(org.erisia.stasis.TowerPoleBlock.PART);
                    var want = k + 2 <= s.ladderTop ? org.erisia.stasis.TowerPoleBlock.Part.LADDER : org.erisia.stasis.TowerPoleBlock.Part.HIDDEN;
                    if (part != want) sb.append(k).append('=').append(part).append(' ');
                }
                c.check("mast poles: ladder up to the ladder top, hidden above", sb.isEmpty(), sb.toString());
            };
        }, false, true));
        CASES.put("tower_builds_and_parts_poles", new Spec(120, (h, c) -> {
            org.erisia.stasis.TowerStructure.syncBuild = true;
            c.cleanup.add(() -> org.erisia.stasis.TowerStructure.syncBuild = false);
            BlockPos base = new BlockPos(3, 1, 4);
            var t = tower(h, base, 12);
            var boomPole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState()
                .setValue(org.erisia.stasis.TowerPoleBlock.AXIS, net.minecraft.core.Direction.Axis.X);
            for (int i = 1; i <= 4; i++) h.setBlock(base.above(7).east(i), boomPole);
            return () -> {
                var s = t.structure;
                c.check("built OK", s.status == org.erisia.stasis.TowerStructure.Status.OK, s.status + " " + s.message);
                double bk = org.erisia.stasis.StasisConfig.boomStretch();
                c.check("the boom E 4 at y 8 (of 6 allowed) stretches the field east only", Math.abs(t.stretch.e() - (1 + bk * 4 / 6.0)) < 1e-9
                    && t.stretch.s() == 1 && t.stretch.w() == 1 && t.stretch.n() == 1, t.stretch.toString());
                c.check("ladder top inside the mast", s.ladderTop > 2 && s.ladderTop <= 14, "ladder top " + s.ladderTop);
                boolean ok = true;
                StringBuilder sb = new StringBuilder();
                for (int k = 1; k <= 12; k++) {
                    var part = h.getBlockState(base.above(1 + k)).getValue(org.erisia.stasis.TowerPoleBlock.PART);
                    var want = k + 2 <= s.ladderTop ? org.erisia.stasis.TowerPoleBlock.Part.LADDER : org.erisia.stasis.TowerPoleBlock.Part.HIDDEN;
                    if (part != want) { ok = false; sb.append(k).append('=').append(part).append(' '); }
                }
                c.check("mast poles: ladder up to the ladder top, hidden above", ok, sb.toString());
                c.check("boom poles hidden", h.getBlockState(base.above(7).east(3)).getValue(org.erisia.stasis.TowerPoleBlock.PART)
                    == org.erisia.stasis.TowerPoleBlock.Part.HIDDEN);
            };
        }, false, true));
        CASES.put("tower_invalid_keeps_survey_poles", new Spec(120, (h, c) -> {
            BlockPos base = new BlockPos(3, 1, 4);
            var t = tower(h, base, 12);
            var boomPole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState()
                .setValue(org.erisia.stasis.TowerPoleBlock.AXIS, net.minecraft.core.Direction.Axis.X);
            h.setBlock(base.above(13).east(1), boomPole);       // a boom at the very top: y 14 > H - 2
            return () -> {
                c.check("invalid", t.structure.status == org.erisia.stasis.TowerStructure.Status.INVALID, t.structure.status + " " + t.structure.message);
                c.check("poles stay survey poles", h.getBlockState(base.above(6)).getValue(org.erisia.stasis.TowerPoleBlock.PART)
                    == org.erisia.stasis.TowerPoleBlock.Part.SURVEY);
            };
        }, false, true));
        // softlock audit 2: frozen items never count their pickup delay down; they must still be pickable
        CASES.put("items_pickable_in_stopped_land", new Spec(5, (h, c) -> {
            var item = new ItemEntity(h.getLevel(), h.absoluteVec(new Vec3(12.5, 1.5, 4.5)).x, h.absoluteVec(new Vec3(12.5, 1.5, 4.5)).y,
                h.absoluteVec(new Vec3(12.5, 1.5, 4.5)).z, new ItemStack(Items.COBBLESTONE, 3));
            item.setPickUpDelay(40);
            h.getLevel().addFreshEntity(item);
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1, 4.5), false);
            var thrown = new ItemEntity(h.getLevel(), h.absoluteVec(new Vec3(12.5, 1.5, 4.5)).x, h.absoluteVec(new Vec3(12.5, 1.5, 4.5)).y,
                h.absoluteVec(new Vec3(12.5, 1.5, 4.5)).z, new ItemStack(Items.COBBLESTONE, 2));
            thrown.setPickUpDelay(40);
            item.setPickUpDelay(4);
            h.runAfterDelay(1, () -> {
                h.getLevel().addFreshEntity(thrown);
                thrown.playerTouch(p);
                c.check("a fresh drop isn't picked up at once (Q-drop)", !thrown.isRemoved());
                thrown.discard();
            });
            return () -> {
                c.check("outside the field: stopped", !Stasis.isRunning(h.getLevel(), item.blockPosition()));
                item.playerTouch(p);
                c.check("picked up despite the frozen pickup delay", item.isRemoved() && p.getInventory().countItem(Items.COBBLESTONE) == 3,
                    "removed " + item.isRemoved() + ", in inventory " + p.getInventory().countItem(Items.COBBLESTONE));
                var fake = new ItemEntity(h.getLevel(), item.getX(), item.getY(), item.getZ(), new ItemStack(Items.DIRT));
                fake.makeFakeItem();
                h.getLevel().addFreshEntity(fake);
                fake.playerTouch(p);
                c.check("/give's fake item: not picked up (no dupe), and gone", p.getInventory().countItem(Items.DIRT) == 0 && fake.isRemoved());
                var never = new ItemEntity(h.getLevel(), item.getX(), item.getY(), item.getZ(), new ItemStack(Items.STICK));
                never.setNeverPickUp();
                h.getLevel().addFreshEntity(never);
                never.playerTouch(p);
                c.check("never-pickup item stays", p.getInventory().countItem(Items.STICK) == 0 && !never.isRemoved());
                never.discard();
                p.discard();
            };
        }));
        // softlock audit 4: a field that vanishes at once leaves its players a grace period, not just the 5 s freeze
        CASES.put("field_removed_gives_grace", new Spec(130, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 a = h.absoluteVec(new Vec3(3.5, 1, 4.5));
            Field f = FieldData.get(level).add(level, a.x, a.y, a.z, 6);
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1, 4.5), true);
            h.runAfterDelay(5, () -> FieldData.get(level).remove(level, f.id()));
            return () -> {
                c.check("still alive after more than the freeze time", p.isAlive() && Freezing.ticks(p) == 0, "alive " + p.isAlive() + " ticks " + Freezing.ticks(p));
                p.discard();
            };
        }, false, true));
        // core blocks: one broken out of a formed core drops itself; the other 17 fall back to loose core blocks
        CASES.put("core_breaks_into_loose_blocks", new Spec(5, (h, c) -> {
            BlockPos base = new BlockPos(3, 1, 4);
            tower(h, base, 0);
            ServerPlayer p = survivalPlayer(h, new Vec3(6.5, 1, 4.5), true);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            p.gameMode.destroyBlock(h.absolutePos(base.above()));
            return () -> {
                int loose = 0, formed = 0;
                for (int dy = 0; dy <= 1; dy++) {
                    var st = h.getBlockState(base.above(dy));
                    if (st.is(org.erisia.stasis.StasisRegistry.TOWER.get())) {
                        if (org.erisia.stasis.TowerBlock.formed(st)) formed++; else loose++;
                    }
                }
                int items = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(base)).inflate(4))
                    .stream().mapToInt(e -> e.getItem().is(org.erisia.stasis.StasisRegistry.TOWER_ITEM.get()) ? e.getItem().getCount() : 0).sum();
                c.check("1 loose block left, none formed", loose == 1 && formed == 0, loose + " loose, " + formed + " formed");
                c.check("the broken block dropped itself", items == 1, items + " dropped");
                var be = h.getLevel().getBlockEntity(h.absolutePos(base));
                c.check("no tower left: off, no structure", be instanceof org.erisia.stasis.TowerBlockEntity t
                    && t.state() == org.erisia.stasis.TowerBlockEntity.State.OFF && t.structure.status == org.erisia.stasis.TowerStructure.Status.NONE);
                p.discard();
            };
        }));
        // suit recipes load (they use EA's copper coil and coal plates)
        CASES.put("suit_recipes_load", new Spec(1, (h, c) -> {
            var recipes = h.getLevel().getServer().getRecipeManager();
            List<String> missing = new ArrayList<>();
            for (String n : List.of("delver_helmet", "delver_chestplate", "delver_leggings", "delver_boots",
                "stasis_helmet", "stasis_chestplate", "stasis_leggings", "stasis_boots", "stasis_tower", "stasis_tower_segment")) {
                var key = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath(StasisDelvers.MODID, n));
                if (recipes.byKey(key).isEmpty()) missing.add(n);
            }
            return () -> c.check("all suit and tower recipes loaded", missing.isEmpty(), "missing " + missing);
        }));
        // the spawn cottage: a template with a tower is placed on the surface, its tower starts full and runs a field
        CASES.put("spawn_cottage_places_a_running_tower", new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos base = new BlockPos(3, 1, 4);
            tower(h, base, 2);
            var t = new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate();
            BlockPos from = h.absolutePos(new BlockPos(2, 1, 3));
            t.fillFromWorld(level, from, new net.minecraft.core.Vec3i(3, 4, 3), false, List.of());
            for (int x = 2; x <= 4; x++) for (int y = 1; y <= 4; y++) for (int z = 3; z <= 5; z++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
            var saved = level.getRespawnData();
            c.cleanup.add(() -> level.setRespawnData(saved));
            BlockPos spawn = org.erisia.stasis.SpawnCottage.place(level, t, h.absolutePos(new BlockPos(11, 1, 4)));
            return () -> {
                BlockPos master = null;
                for (int x = -3; x <= 3; x++) for (int y = -6; y <= 0; y++) for (int z = -3; z <= 3; z++)
                    if (level.getBlockState(spawn.offset(x, y, z)).is(org.erisia.stasis.StasisRegistry.TOWER.get())
                        && level.getBlockState(spawn.offset(x, y, z)).getValue(org.erisia.stasis.TowerBlock.CELL) == org.erisia.stasis.TowerBlock.MASTER)
                        master = spawn.offset(x, y, z);
                c.check("the cottage's core arrived whole (2 cells)", master != null && countCore(level, master) == 2, "master " + master + " cells " + (master == null ? 0 : countCore(level, master)));
                var tb = master == null ? null : (org.erisia.stasis.TowerBlockEntity) level.getBlockEntity(master);
                c.check("its tower runs (full store)", tb != null && tb.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, tb == null ? "-" : tb.state() + " " + tb.storedJ());
                c.check("spawn set to the cottage", level.getRespawnData().pos().equals(spawn), spawn.toShortString());
                if (tb != null) tb.setRemoved();
                for (int x = -3; x <= 3; x++) for (int y = -6; y <= 1; y++) for (int z = -3; z <= 3; z++)
                    level.setBlock(spawn.offset(x, y, z), Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            };
        }, false, true));
        // placing the second core block on the first forms the core (master bottom)
        CASES.put("core_forms_from_2_blocks", new Spec(2, (h, c) -> {
            BlockPos base = new BlockPos(3, 1, 4);
            var loose = org.erisia.stasis.StasisRegistry.TOWER.get().defaultBlockState();
            h.setBlock(base, loose);
            boolean before = org.erisia.stasis.TowerBlock.formed(h.getBlockState(base));
            h.setBlock(base.above(), loose);
            return () -> {
                BlockPos master = h.absolutePos(base);
                c.check("1 block: no core yet", !before);
                c.check("2nd block on top: formed, tower entity at the bottom", h.getLevel().getBlockEntity(master)
                    instanceof org.erisia.stasis.TowerBlockEntity && countCore(h.getLevel(), master) == 2);
                c.check("every cell has the same entity type (client and server agree)", h.getLevel().getBlockEntity(master.above())
                    instanceof org.erisia.stasis.TowerBlockEntity);
                if (h.getLevel().getBlockEntity(master) instanceof org.erisia.stasis.TowerBlockEntity t) t.setRemoved();
            };
        }));
        // #180 (Baughn: a core with handholds): a player walks into a formed core's side and climbs its rungs onto the top
        // (where the mast's ladder starts), holds still on them by sneaking, slides down slowly without, and a plain
        // 2-high pillar or a loose core block gives no hold
        CASES.put("tower_core_handholds", new Spec(70, (h, c) -> {
            BlockPos base = new BlockPos(2, 1, 4), pillar = new BlockPos(5, 1, 4);
            org.erisia.stasis.TowerBlock.placeCore(h.getLevel(), h.absolutePos(base));
            h.setBlock(pillar, Blocks.STONE);
            h.setBlock(pillar.above(), Blocks.STONE);
            double top = h.absoluteVec(new Vec3(0, 3, 0)).y, ground = h.absoluteVec(new Vec3(0, 1, 0)).y;
            ServerPlayer climber = survivalPlayer(h, new Vec3(2.5, 1.0, 2.5), false);     // walks south into the core's north face
            ServerPlayer holder = survivalPlayer(h, new Vec3(1.3, 1.0, 4.5), false);      // walks east into its west face
            ServerPlayer control = survivalPlayer(h, new Vec3(5.5, 1.0, 2.5), false);     // walks south into the stone pillar
            climber.setYRot(0);
            control.setYRot(0);
            holder.setYRot(-90);
            int[] tick = {0}, topAt = {-1};
            double[] heldY = {0, 0}, slidY = {0, 0};
            float[] fall = {0};
            boolean[] gripped = {false, false};
            h.onEachTick(() -> {
                int t = tick[0]++;
                Vec3 fwd = new Vec3(0, 0, 1);
                // the climber only ever holds W, until it stands in the cell on the core (where the mast's ladder starts)
                if (topAt[0] < 0) climber.travel(fwd);
                control.travel(fwd);
                if (topAt[0] < 0 && climber.onGround() && climber.blockPosition().equals(h.absolutePos(base.above(2)))) topAt[0] = t;
                // the holder: W for 14 ticks (to mid-height), then sneaks without input for 20 (the first 4 spend the climb's
                // last upward speed), then lets go of sneak for 6
                if (t < 14) {
                    holder.travel(fwd);
                } else if (t < 34) {
                    holder.setShiftKeyDown(true);
                    holder.travel(Vec3.ZERO);
                    if (t == 18) {
                        heldY[0] = holder.getY();
                        gripped[0] = org.erisia.stasis.TowerBlock.handhold(holder) != null;
                    }
                    if (t == 33) heldY[1] = holder.getY();
                } else if (t < 40) {
                    if (t == 34) slidY[0] = holder.getY();
                    holder.setShiftKeyDown(false);
                    holder.travel(Vec3.ZERO);
                    if (t == 39) {
                        slidY[1] = holder.getY();
                        fall[0] = (float) holder.fallDistance;
                        gripped[1] = holder.onClimbable();
                    }
                }
            });
            return () -> {
                BlockPos m = h.absolutePos(base);
                c.check("holding W against the core's side took the player onto its top", topAt[0] >= 0
                    && climber.getY() == top, "at tick " + topAt[0] + ", y " + (climber.getY() - ground) + " " + climber.blockPosition() + " core " + m);
                c.check("the climb is a ladder's pace (2 blocks in under 2 s)", topAt[0] >= 0 && topAt[0] < 40, "tick " + topAt[0]);
                c.check("mid-climb the player holds the rungs above the ground", gripped[0] && heldY[0] > ground + 0.5 && heldY[0] < top,
                    "y " + (heldY[0] - ground));
                c.check("sneaking holds still on the rungs", Math.abs(heldY[1] - heldY[0]) < 1e-3 && heldY[1] > ground + 0.5,
                    (heldY[0] - ground) + " -> " + (heldY[1] - ground));
                c.check("without sneak the player slides down slowly, still on the rungs, building no fall", slidY[1] < slidY[0] - 0.2
                    && slidY[1] > slidY[0] - 6 * 0.16 && fall[0] < 0.2f && gripped[1], (slidY[0] - ground) + " -> " + (slidY[1] - ground) + " fall " + fall[0]);
                c.check("the modelled core still stops light (noOcclusion alone let it through)", h.getBlockState(base).getLightDampening() == 15
                    && h.getBlockState(base.above()).getLightDampening() == 15, String.valueOf(h.getBlockState(base).getLightDampening()));
                c.check("a plain 2-high pillar is not climbed", control.getY() < ground + 0.01 && !control.onClimbable(), "y " + (control.getY() - ground));
                h.setBlock(base.above(), Blocks.AIR);   // the core falls apart: a loose block is left
                c.check("a loose core block gives no hold", org.erisia.stasis.TowerBlock.handhold(holder) == null
                    && !org.erisia.stasis.TowerBlock.formed(h.getBlockState(base)), String.valueOf(h.getBlockState(base)));
                for (ServerPlayer p : List.of(climber, holder, control)) p.discard();
            };
        }));
        // #477 (Baughn: the mast's ladder holds on sneak and keeps you in until a deck): in the box ladder sneaking holds
        // your height, W climbs against the cage instead of walking out, you leave at a floor beside the ladder (also on
        // its top deck: here the structure's barrier ceiling; mast_ladder_top_keeps_in has none) and at the foot; without
        // input you slide down to the core's top
        CASES.put("mast_ladder_holds_and_keeps_in", new Spec(90, (h, c) -> {
            BlockPos base = new BlockPos(2, 1, 4);
            org.erisia.stasis.TowerBlock.placeCore(h.getLevel(), h.absolutePos(base));
            var pole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState();
            var PART = org.erisia.stasis.TowerPoleBlock.PART;
            for (int k = 2; k <= 5; k++) h.setBlock(base.above(k), pole.setValue(PART, org.erisia.stasis.TowerPoleBlock.Part.LADDER));
            h.setBlock(base.above(6), pole.setValue(PART, org.erisia.stasis.TowerPoleBlock.Part.HIDDEN));
            h.setBlock(base.above(2).east(), Blocks.STONE);   // a floor beside the ladder: its top is level with the ladder's second pole
            double ground = h.absoluteVec(new Vec3(0, 1, 0)).y;
            BlockPos col = h.absolutePos(base);
            Vec3 mid = new Vec3(2.5, 5.0, 4.5);   // feet in the ladder's third pole
            ServerPlayer climber = survivalPlayer(h, mid, false), slider = survivalPlayer(h, mid, false);
            ServerPlayer stepper = survivalPlayer(h, new Vec3(2.5, 4.0, 4.5), false);   // feet in the second pole (the test's own ceiling is too low a pole higher)
            climber.setYRot(0);
            slider.setYRot(0);
            stepper.setYRot(-90);
            int[] tick = {0}, deckAt = {-1}, footAt = {-1};
            double[] heldY = {0, 0}, stepY = {0};
            boolean[] strayed = {false}, leftTop = {false}, leftFoot = {false}, slidInside = {true};
            float[] fall = {0};
            java.util.function.Predicate<ServerPlayer> inColumn = p -> p.blockPosition().getX() == col.getX() && p.blockPosition().getZ() == col.getZ();
            h.onEachTick(() -> {
                int t = tick[0]++;
                Vec3 fwd = new Vec3(0, 0, 1);
                // the climber: sneaks without input for 16 ticks, then holds W
                if (t < 16) {
                    climber.setShiftKeyDown(true);
                    climber.travel(Vec3.ZERO);
                    if (t == 1) heldY[0] = climber.getY();
                    if (t == 15) heldY[1] = climber.getY();
                } else {
                    climber.setShiftKeyDown(false);
                    climber.travel(fwd);
                    if (deckAt[0] < 0 && climber.getY() >= ground + 6) deckAt[0] = t;
                    if (deckAt[0] < 0 && !inColumn.test(climber)) strayed[0] = true;
                    if (deckAt[0] >= 0 && !inColumn.test(climber)) leftTop[0] = true;
                }
                // the slider: no input until it stands on the core's top, then holds W
                if (footAt[0] < 0) {
                    slider.travel(Vec3.ZERO);
                    if (!inColumn.test(slider)) slidInside[0] = false;
                    if (slider.onGround()) {
                        footAt[0] = t;
                        fall[0] = (float) slider.fallDistance;
                    }
                } else {
                    slider.travel(fwd);
                    if (!inColumn.test(slider)) leftFoot[0] = true;
                }
                // the stepper: sneaks (holds its height) and walks east, where the stone is a floor
                stepper.setShiftKeyDown(true);
                stepper.travel(fwd);
                if (t == 40) stepY[0] = stepper.getY();
            });
            return () -> {
                c.check("sneaking holds your height in the ladder", Math.abs(heldY[1] - heldY[0]) < 1e-3 && Math.abs(heldY[0] - ground - 4) < 0.1,
                    (heldY[0] - ground) + " -> " + (heldY[1] - ground));
                c.check("holding W climbs the ladder to its top deck without leaving it", deckAt[0] >= 0 && !strayed[0], "deck at tick " + deckAt[0] + " strayed " + strayed[0]);
                c.check("from the top deck W walks you out onto a floor beside (the structure's barrier ceiling; with none it keeps you in: mast_ladder_top_keeps_in)",
                    leftTop[0], String.valueOf(climber.position()));
                c.check("without input you slide down inside to the core's top, building no fall", footAt[0] >= 10 && slidInside[0]
                    && fall[0] < 0.2f, "tick " + footAt[0] + " fall " + fall[0] + " y " + (slider.getY() - ground));
                c.check("at the foot W walks you off the core's top", leftFoot[0], String.valueOf(slider.position()));
                c.check("a floor beside the ladder opens that side: you step out onto it", stepper.blockPosition().getX() > col.getX() && stepper.onGround()
                    && Math.abs(stepY[0] - ground - 3) < 1e-3, stepper.position() + " y " + (stepY[0] - ground));
                for (ServerPlayer p : List.of(climber, slider, stepper)) p.discard();
            };
        }));
        // #477, the ladder's top (AdventurAgent's client look 2026-11-22: at the top of an 11-pole mast W or a strafe
        // carried you out of the cage, and letting go dropped you down the outside of the mast, 5-6 hp): with hidden
        // poles above the ladder (the drawn tower's pole), W and a sneaking strafe climb to the ladder's top deck and stay
        // in the column; jumping up the hidden poles' decks stays in it up to the mast's top deck, and only there (feet
        // above the top pole) W walks you out
        CASES.put("mast_ladder_top_keeps_in", new Spec(120, (h, c) -> {
            BlockPos base = new BlockPos(2, 1, 4);
            org.erisia.stasis.TowerBlock.placeCore(h.getLevel(), h.absolutePos(base));
            var pole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState();
            var PART = org.erisia.stasis.TowerPoleBlock.PART;
            for (int k = 2; k <= 4; k++) h.setBlock(base.above(k), pole.setValue(PART, org.erisia.stasis.TowerPoleBlock.Part.LADDER));
            for (int k = 5; k <= 6; k++) h.setBlock(base.above(k), pole.setValue(PART, org.erisia.stasis.TowerPoleBlock.Part.HIDDEN));
            // (the structure's ceiling is a barrier layer at y 6: no floor round the column's top, as in a real tower)
            for (int x = 0; x <= 4; x++) for (int z = 2; z <= 6; z++) if (x != 2 || z != 4) h.setBlock(new BlockPos(x, 6, z), Blocks.AIR);
            double ground = h.absoluteVec(new Vec3(0, 1, 0)).y;
            BlockPos col = h.absolutePos(base);
            ServerPlayer climber = survivalPlayer(h, new Vec3(2.5, 4.0, 4.68), false);   // feet in the second ladder pole, against its south wall
            ServerPlayer strafer = survivalPlayer(h, new Vec3(2.5, 5.0, 4.5), false);    // feet in the top ladder pole
            ServerPlayer jumper = survivalPlayer(h, new Vec3(2.5, 6.0, 4.5), false);     // on the ladder's top deck
            for (ServerPlayer p : List.of(climber, strafer, jumper)) p.setYRot(0);
            int[] tick = {0}, topAt = {-1};
            double[] highest = {0, 0};
            boolean[] out = {false, false, false}, outBeforeTop = {false};
            java.util.function.Predicate<ServerPlayer> inColumn = p -> p.blockPosition().getX() == col.getX() && p.blockPosition().getZ() == col.getZ();
            h.onEachTick(() -> {
                int t = tick[0]++;
                // the climber holds W; the strafer sneaks and holds D (east), as in the client look
                climber.travel(new Vec3(0, 0, 1));
                strafer.setShiftKeyDown(true);
                strafer.travel(new Vec3(-1, 0, 0));
                highest[0] = Math.max(highest[0], climber.getY() - ground);
                highest[1] = Math.max(highest[1], strafer.getY() - ground);
                if (!inColumn.test(climber)) out[0] = true;
                if (!inColumn.test(strafer)) out[1] = true;
                // the jumper: jumps (into the hidden poles' decks, as the jump key does) until it stands on the mast's top
                // deck, pressing W all the while; there W walks it out
                if (topAt[0] < 0) {
                    if (jumper.onGround()) jumper.jumpFromGround();
                    jumper.travel(new Vec3(0, 0, 1));
                    // (in the air above the top pole you are out of the cage: holding W there carries you past the top deck)
                    if (!inColumn.test(jumper) && jumper.getY() < ground + 7 - 1e-6) outBeforeTop[0] = true;
                    if (jumper.getY() >= ground + 7 - 1e-6) topAt[0] = t;
                } else {
                    jumper.travel(new Vec3(0, 0, 1));
                    if (!inColumn.test(jumper)) out[2] = true;
                }
            });
            return () -> {
                c.check("holding W climbs to the ladder's top deck and stays in the column", highest[0] >= 5 - 1e-6 && !out[0],
                    "highest " + highest[0] + ", out " + out[0] + " " + climber.position());
                c.check("a sneaking strafe at the ladder top stays in the column", highest[1] >= 4 && !out[1],
                    "highest " + highest[1] + ", out " + out[1] + " " + strafer.position());
                c.check("jumping up the hidden poles keeps you in the column up to the top", topAt[0] >= 0 && !outBeforeTop[0], "top at tick " + topAt[0] + ", y " + (jumper.getY() - ground));
                c.check("on the mast's top deck W walks you out", out[2], String.valueOf(jumper.position()));
                for (ServerPlayer p : List.of(climber, strafer, jumper)) p.discard();
            };
        }));
        // #180: the slit on the core shows the tower's state: dark while off, live while it runs, amber once the shield
        // has retreated; a core that falls apart leaves a plain (dark) loose block
        CASES.put("tower_core_slit_shows_state", new Spec(70, (h, c) -> {
            BlockPos base = new BlockPos(3, 1, 4);
            var t = tower(h, base, 3);
            BlockPos m = h.absolutePos(base);
            var glowProp = org.erisia.stasis.TowerBlock.GLOW;
            java.util.function.Supplier<String> glow = () -> h.getLevel().getBlockState(m).getValue(glowProp) + "/"
                + h.getLevel().getBlockState(m.above()).getValue(glowProp);
            String[] seen = new String[3];
            h.runAtTickTime(8, () -> {
                seen[0] = glow.get() + " " + t.state();
                t.testCharge(1.0);
            });
            h.runAtTickTime(32, () -> {
                seen[1] = glow.get() + " " + t.state();
                t.testCharge(0.5);
                t.testSafety(org.erisia.stasis.TowerBlockEntity.drawFor(24) / 0.9 + 1, 0.6);
            });
            h.runAtTickTime(58, () -> seen[2] = glow.get() + " " + t.retreating());
            return () -> {
                c.check("off: dark, both cells", "0/0 OFF".equals(seen[0]), seen[0]);
                c.check("running: live", "1/1 RUNNING".equals(seen[1]), seen[1]);
                c.check("retreated: amber", "2/2 true".equals(seen[2]), seen[2]);
                h.setBlock(base.above(), Blocks.AIR);
                c.check("fallen apart: a plain loose block", h.getBlockState(base) == org.erisia.stasis.StasisRegistry.TOWER.get().defaultBlockState(),
                    String.valueOf(h.getBlockState(base)));
                // a core saved before the slit had states (no "glow" in its saved state) loads as that cell, dark:
                // write a lit master with the codec chunk sections use, drop "glow" from what was written, read it back
                var codec = net.minecraft.world.level.block.state.BlockState.CODEC;
                var master = org.erisia.stasis.StasisRegistry.TOWER.get().defaultBlockState()
                    .setValue(org.erisia.stasis.TowerBlock.CELL, org.erisia.stasis.TowerBlock.MASTER);
                var saved = codec.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, master.setValue(org.erisia.stasis.TowerBlock.GLOW,
                    org.erisia.stasis.TowerBlock.LIVE)).result().orElse(null);
                boolean dropped = false;
                if (saved instanceof net.minecraft.nbt.CompoundTag tag)
                    for (String k : tag.keySet())
                        if (tag.get(k) instanceof net.minecraft.nbt.CompoundTag props && props.contains("glow")) {
                            props.remove("glow");
                            dropped = true;
                        }
                var loaded = saved == null ? null : codec.parse(net.minecraft.nbt.NbtOps.INSTANCE, saved);
                c.check("a core saved before this loads as its cell, dark", dropped && loaded != null && loaded.result().orElse(null) == master,
                    saved + " -> " + loaded);
                t.setRemoved();
            };
        }, false, true));
        // Baughn: animals in stopped land were found dead (with loot dropped). They must stay alive, frozen.
        CASES.put("animals_live_in_stopped_land", new Spec(200, (h, c) -> {
            var pig = (net.minecraft.world.entity.LivingEntity) h.spawn(EntityTypes.PIG, new Vec3(12.5, 1.0, 4.5));
            var cow = (net.minecraft.world.entity.LivingEntity) h.spawn(EntityTypes.COW, new Vec3(13.5, 1.0, 2.5));
            ServerPlayer p = survivalPlayer(h, new Vec3(10.5, 1, 6.5), false);
            float hp = pig.getHealth();
            return () -> {
                c.check("pig alive, unhurt", pig.isAlive() && pig.getHealth() == hp, "alive " + pig.isAlive() + " hp " + pig.getHealth() + " of " + hp
                    + " last damage " + pig.getLastDamageSource());
                c.check("cow alive", cow.isAlive(), "hp " + cow.getHealth() + " last damage " + cow.getLastDamageSource());
                pig.discard(); cow.discard(); p.discard();
            };
        }, false, true));
        // a frozen mob can be hit more than once (its hit cooldown counts down in level time)
        CASES.put("frozen_mob_takes_repeated_hits", new Spec(40, (h, c) -> {
            var pig = (net.minecraft.world.entity.LivingEntity) h.spawn(EntityTypes.PIG, new Vec3(12.5, 1.0, 4.5));
            h.runAfterDelay(2, () -> pig.hurtServer(h.getLevel(), h.getLevel().damageSources().generic(), 3f));
            h.runAfterDelay(20, () -> pig.hurtServer(h.getLevel(), h.getLevel().damageSources().generic(), 3f));
            return () -> {
                c.check("two hits 18 ticks apart both land", Math.abs(pig.getHealth() - 4f) < 0.01f, "hp " + pig.getHealth());
                pig.discard();
            };
        }, false, true));
        // a mob killed in stopped land finishes dying and goes (it used to lie there at 0 health, frozen mid-death)
        CASES.put("killed_mob_goes_in_stopped_land", new Spec(60, (h, c) -> {
            var pig = (net.minecraft.world.entity.LivingEntity) h.spawn(EntityTypes.PIG, new Vec3(12.5, 1.0, 4.5));
            h.runAfterDelay(5, () -> pig.hurtServer(h.getLevel(), h.getLevel().damageSources().generic(), 100f));
            return () -> c.check("the dead pig is gone", pig.isRemoved(), "removed " + pig.isRemoved() + " hp " + pig.getHealth() + " deathTime " + pig.deathTime);
        }, false, true));
        // local time (visual): a field's clock starts from the grey's and skews at 50-200% towards the world's; when the
        // field goes, so does its clock (Baughn: no per-chunk memory, the grey has one time)
        CASES.put("field_clock_skews_and_goes", new Spec(41, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 a = h.absoluteVec(new Vec3(3.5, 1, 4.5));
            Field f = FieldData.get(level).add(level, a.x, a.y, a.z, 12);   // r 12 always covers its own chunk's centre
            Field g = FieldData.get(level).add(level, a.x + 64, a.y, a.z, 12);
            double[] first = new double[3];
            h.runAfterDelay(1, () -> {
                first[0] = org.erisia.stasis.LocalTime.clockOf(level, f.id());
                // then far from the world's time both ways (6000 off: it can't meet the world's within the 40 ticks), so
                // the skew is the whole move (it used to start from the grey's sunset and meet the world's near a sunset:
                // queue #79). LocalTime.tick is the rule; this checks it in the world, not the arithmetic again.
                double world = org.erisia.stasis.LocalTime.wrap(level.getDefaultClockTime());
                org.erisia.stasis.LocalTime.setFieldClock(level, f, org.erisia.stasis.LocalTime.wrap(world - 6000));
                org.erisia.stasis.LocalTime.setFieldClock(level, g, org.erisia.stasis.LocalTime.wrap(world + 6000));
                first[1] = org.erisia.stasis.LocalTime.clockOf(level, f.id());
                first[2] = org.erisia.stasis.LocalTime.clockOf(level, g.id());
            });
            return () -> {
                double behind = org.erisia.stasis.LocalTime.wrapDiff(first[1], org.erisia.stasis.LocalTime.clockOf(level, f.id()));
                double ahead = org.erisia.stasis.LocalTime.wrapDiff(first[2], org.erisia.stasis.LocalTime.clockOf(level, g.id()));
                c.check("behind the world's, the clock runs at 2x (80 in 40 ticks)", Math.abs(behind - 80) < 2.5, "moved " + behind);
                c.check("ahead of the world's, the clock runs at 0.5x (20 in 40 ticks)", Math.abs(ahead - 20) < 2.5, "moved " + ahead);
                c.check("a new field starts from the grey's time (a sunset)", Math.abs(first[0] - org.erisia.stasis.LocalTime.DEFAULT_TOD) < 81, "first " + first[0]);
                FieldData.get(level).remove(level, f.id());
                FieldData.get(level).remove(level, g.id());
                c.check("when it goes, its clock goes (the land shows the grey's time again)", Double.isNaN(org.erisia.stasis.LocalTime.clockOf(level, f.id())));
            };
        }, false, true));
        // Occultism's dawn ritual inside a field moves that field's clock to the next dawn, forward, keeping its day count;
        // a field elsewhere keeps its own (λ-Nero 2026-11-08)
        CASES.put("ritual_moves_the_fields_clock", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            Vec3 a = h.absoluteVec(new Vec3(3.5, 1, 4.5));
            Field f = FieldData.get(level).add(level, a.x, a.y, a.z, 12), far = FieldData.get(level).add(level, a.x + 400, a.y, a.z, 12);
            try {
                double before = org.erisia.stasis.LocalTime.clockOf(level, f.id());
                if (Double.isNaN(before)) before = org.erisia.stasis.LocalTime.DEFAULT_TOD;
                double farBefore = org.erisia.stasis.LocalTime.clockOf(level, far.id());
                int n = org.erisia.stasis.RitualTime.apply(level, a.x, a.y, a.z, 5L * 24000);   // (a dawn: time of day 0)
                double after = org.erisia.stasis.LocalTime.clockOf(level, f.id());
                c.check("the ritual moves the field it's in (and only that one)", n == 1, "fields moved " + n);
                c.check("... to dawn", Math.abs(org.erisia.stasis.LocalTime.wrapDiff(0, org.erisia.stasis.LocalTime.wrap(after))) < 1e-6, "clock " + after);
                c.check("... forward, by less than a day", after > before && after - before <= 24000, before + " -> " + after);
                double farAfter = org.erisia.stasis.LocalTime.clockOf(level, far.id());
                c.check("a field elsewhere keeps its clock", Double.isNaN(farBefore) ? Double.isNaN(farAfter) || farAfter == org.erisia.stasis.LocalTime.DEFAULT_TOD
                    : farAfter == farBefore, farBefore + " -> " + farAfter);
            } finally {
                FieldData.get(level).remove(level, f.id());
                FieldData.get(level).remove(level, far.id());
            }
        }, false, true));
        // Baughn 2026-11-15: a tower throwing lightning while ~99.9% charged. Fed in big packets (a source that only
        // sends a whole packet once there's room for it), a full store reads as draining between packets; near full
        // that must throw no lightning over a minute. (The chance is asserted, not just the count: at most one bolt
        // in 25 s, a minute without one proves little.)
        CASES.put("tower_full_packets_no_lightning", new Spec(1220, (h, c) -> {
            double[] k0 = org.erisia.stasis.StasisConfig.testTowerConstants(1000.0 / 64, 100_000);   // 1 kW at r 16; 133 kFE
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testTowerConstants(k0[0], k0[1]));
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            int packet = 2000;   // 30 ticks' draw (1.5% of the store)
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert(Integer.MAX_VALUE, tx);
                tx.commit();
            }
            double[] low = {1};
            // (from 10 s in: past the start, steady packets)
            h.runAtTickTime(200, () -> {
                t.testMaxDrain = t.testMaxStarveChance = 0;
                t.testStarveBolts = 0;
            });
            h.onEachTick(() -> {
                var e = t.energy();
                if (e.getCapacityAsLong() - e.getAmountAsLong() >= packet)
                    try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                        e.insert(packet, tx);
                        tx.commit();
                    }
                if (t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING) low[0] = Math.min(low[0], t.storedJ() / t.storeMaxJ());
            });
            return () -> {
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                c.check("it stayed near full", low[0] > org.erisia.stasis.TowerBlockEntity.STARVE_BOLT_FULL, String.format("lowest %.4f", low[0]));
                c.check("the packets read as a drain between them (the reported case)", t.testMaxDrain > org.erisia.stasis.TowerBlockEntity.STARVE_BOLT_MIN_DRAIN, String.format("drain %.3f", t.testMaxDrain));
                c.check("no chance of a starvation bolt near full", t.testMaxStarveChance == 0, "chance " + t.testMaxStarveChance);
                c.check("and none thrown", t.testStarveBolts == 0, t.testStarveBolts + " bolts");
                double full = org.erisia.stasis.TowerBlockEntity.STARVE_BOLT_FULL, deep = org.erisia.stasis.TowerBlockEntity.STARVE_BOLT_DEEP;
                c.check("chance: none above the full mark, all of it below the deep mark at a full drain, some between, none at a small drain",
                    org.erisia.stasis.TowerBlockEntity.starveBoltChance(1, (1 + full) / 2) == 0 && org.erisia.stasis.TowerBlockEntity.starveBoltChance(1, full) == 0
                        && org.erisia.stasis.TowerBlockEntity.starveBoltChance(1, deep / 2) == org.erisia.stasis.TowerBlockEntity.STARVE_BOLT_MAX && org.erisia.stasis.TowerBlockEntity.starveBoltChance(org.erisia.stasis.TowerBlockEntity.STARVE_BOLT_MIN_DRAIN / 2, deep / 2) == 0
                        && org.erisia.stasis.TowerBlockEntity.starveBoltChance(1, (full + deep) / 2) > 0);
            };
        }, false, true));
        // ... while an under-powered tower (30% of its draw coming in, its store going down) still sparks
        CASES.put("tower_underpowered_lightning", new Spec(300, (h, c) -> {
            double[] k0 = org.erisia.stasis.StasisConfig.testTowerConstants(1000.0 / 64, 100_000);
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testTowerConstants(k0[0], k0[1]));
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (100_000 * 0.7 * 4 / 3), tx);
                tx.commit();
            }
            h.onEachTick(() -> {
                try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                    t.energy().insert(20, tx);   // (300 W of 1 kW)
                    tx.commit();
                }
            });
            h.runAtTickTime(150, () -> t.testMaxDrain = t.testMaxStarveChance = 0);
            return () -> {
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                c.check("draining hard", t.testMaxDrain > 0.5, String.format("drain %.3f", t.testMaxDrain));
                // (at 70% the store is past the deep mark: the chance is the drain's share of the most, by drain squared)
                c.check("it may throw lightning (the full chance at 70%)", t.testMaxStarveChance >= org.erisia.stasis.TowerBlockEntity.STARVE_BOLT_MAX * t.testMaxDrain * t.testMaxDrain - 1e-12
                    && t.testMaxStarveChance > 0, "chance " + t.testMaxStarveChance + " drain " + t.testMaxDrain);
            };
        }, false, true));
        // Baughn 2026-11-15 (#494): an overcharged tower (radius set past the preferred range) lashes lightning
        // outwards, about every 2 s at +25%, and those bolts don't cut the sound: "the bolts produced silence;
        // overcharge shouldn't do that, only a failing shield". Kept full (no starvation bolts, no strain); counted
        // from tick 200, past the lock-on bolt and the growth to +25%. (The client's AntiSound can't run here: the
        // test reads the hush flag on each bolt sent, which is all AntiSound.crack goes by.)
        CASES.put("tower_overcharge_bolts_no_silence", new Spec(1420, (h, c) -> {
            double[] k0 = org.erisia.stasis.StasisConfig.testTowerConstants(1000.0 / 64, 100_000);
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testTowerConstants(k0[0], k0[1]));
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            t.testWeather(0, 0);
            t.setControls(1000, false);   // (to the most: +25%)
            double[] r0 = {0};
            h.onEachTick(() -> {
                var e = t.energy();
                try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                    e.insert(Integer.MAX_VALUE, tx);
                    tx.commit();
                }
            });
            int[] from = {0};
            h.runAtTickTime(200, () -> {
                r0[0] = t.radius();
                t.testHushBolts = t.testLoudBolts = 0;
                t.testMaxOverChance = 0;
                from[0] = t.ticks;
            });
            return () -> {
                double max = t.maxRadius();
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                c.check("at +25% the whole time", Math.abs(r0[0] - max) < 1e-9 && Math.abs(t.radius() - max) < 1e-9, r0[0] + " / " + t.radius() + " of " + max);
                c.check("chance about one bolt per 2 s at +25%", Math.abs(t.testMaxOverChance - org.erisia.stasis.TowerBlockEntity.OVER_BOLT_MAX) < 1e-12, "chance " + t.testMaxOverChance);
                // the count is random (Poisson, mean ~30 over the ~1220 ticks counted): within 5 sigma of the mean, about one
                // false failure in 1.7 million runs; the old rate (0.1 a tick, ~120) and no bolts at all are both far outside
                int n = t.ticks - from[0];
                double mean = org.erisia.stasis.TowerBlockEntity.OVER_BOLT_MAX * n, band = 5 * Math.sqrt(mean);
                c.check("outward bolts at about one per 2 s", Math.abs(t.testLoudBolts - mean) <= band,
                    String.format("%d in %d ticks (mean %.1f +- %.1f)", t.testLoudBolts, n, mean, band));
                c.check("none of them cuts the sound", t.testHushBolts == 0, t.testHushBolts + " hushed bolts");
                c.check("no strain (nothing for the anti-sound to dull)", t.failing() < 1e-3, "failing " + t.failing());
                c.check("chance: none within the minimum, in proportion past it (about one per 8 s at +6%)",
                    org.erisia.stasis.TowerBlockEntity.overBoltChance(org.erisia.stasis.TowerBlockEntity.OVER_BOLT_MIN / 2) == 0 && org.erisia.stasis.TowerBlockEntity.overBoltChance(0) == 0
                        && Math.abs(org.erisia.stasis.TowerBlockEntity.overBoltChance(0.06) - org.erisia.stasis.TowerBlockEntity.OVER_BOLT_MAX * 0.06 / (org.erisia.stasis.TowerBlockEntity.MAX_EXPAND - 1)) < 1e-12);
            };
        }, false, true));
        // ... while a failing shield's lightning (here a collapse's bolts and its last three) does cut the sound
        CASES.put("tower_failing_bolts_silence", new Spec(680, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.6 * 4 / 3), tx);
                tx.commit();
            }
            h.runAfterDelay(80, () -> {   // (past the lock-on bolt; the collapse takes at most 25 s)
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                t.testHushBolts = t.testLoudBolts = 0;
                t.testDrawFactor = 1e6;   // empty the store in a tick
            });
            return () -> {
                c.check("collapsed", t.state() == org.erisia.stasis.TowerBlockEntity.State.OFF, t.state().name());
                c.check("its bolts cut the sound", t.testHushBolts >= 3, t.testHushBolts + " hushed bolts");
                c.check("all of them", t.testLoudBolts == 0, t.testLoudBolts + " unhushed bolts");
                var rem = t.remnant();
                c.check("the remnant's held bolts too", rem == null || rem.bolts().stream().allMatch(org.erisia.stasis.StasisNet.Bolt::hush), String.valueOf(rem));
            };
        }, false, true));
        // no mob spawns inside a tower's field (Baughn 2026-11-08); outside it, and with no tower, the usual rules
        CASES.put("tower_field_blocks_spawns", new Spec(10, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 3);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.8 * 4 / 3), tx);
                tx.commit();
            }
            return () -> {
                ServerLevel level = h.getLevel();
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                BlockPos in = h.absolutePos(new BlockPos(6, 1, 4)), out = h.absolutePos(new BlockPos(6 + 40, 1, 4));
                c.check("a block in its field blocks spawns", org.erisia.stasis.TowerSpawns.blocks(level, in));
                c.check("a block far outside doesn't", !org.erisia.stasis.TowerSpawns.blocks(level, out));
                var zombie = EntityTypes.ZOMBIE.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
                zombie.snapTo(in.getX() + 0.5, in.getY(), in.getZ() + 0.5, 0, 0);
                var ev = new net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck(zombie, level,
                    net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(ev);
                zombie.discard();
                c.check("a natural zombie spawn in the field fails", ev.getResult() == net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck.Result.FAIL, "" + ev.getResult());
                t.setRemoved();
                c.check("tower gone: spawns no longer blocked there", !org.erisia.stasis.TowerSpawns.blocks(level, in));
            };
        }, false, true));
        // a wild resonator against the core lets the field spawn again, by the field's own clock (Baughn 2026-11-08, #300)
        CASES.put("wild_resonator_spawns_by_field_clock", new Spec(10, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 3);
            h.setBlock(new BlockPos(4, 2, 4), org.erisia.stasis.StasisRegistry.WILD_RESONATOR_BLOCK.get().defaultBlockState());
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.8 * 4 / 3), tx);
                tx.commit();
            }
            return () -> {
                ServerLevel level = h.getLevel();
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                BlockPos in = h.absolutePos(new BlockPos(6, 1, 4)), out = h.absolutePos(new BlockPos(6 + 40, 1, 4));
                c.check("the field doesn't block spawns", !org.erisia.stasis.TowerSpawns.blocks(level, in));
                var f = org.erisia.stasis.TowerSpawns.wildAt(level, in);
                c.check("it is a wild field", f != null && f.id() == t.fieldId());
                c.check("outside isn't", org.erisia.stasis.TowerSpawns.wildAt(level, out) == null);
                var zombie = EntityTypes.ZOMBIE.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
                zombie.snapTo(in.getX() + 0.5, in.getY(), in.getZ() + 0.5, 0, 0);
                var ev = new net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck(zombie, level,
                    net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(ev);
                zombie.discard();
                c.check("a natural zombie spawn there goes to vanilla's rules", ev.getResult() == net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck.Result.DEFAULT, "" + ev.getResult());
                c.check("clock curve: noon is bright, midnight dark", org.erisia.stasis.FieldDaylight.darkenAt(6000) == 0
                    && org.erisia.stasis.FieldDaylight.darkenAt(18000) == 11 && org.erisia.stasis.FieldDaylight.darkenAt(24000 + 18000) == 11,
                    org.erisia.stasis.FieldDaylight.darkenAt(6000) + " / " + org.erisia.stasis.FieldDaylight.darkenAt(18000));
                if (f != null) {
                    int weather = Math.max(0, level.getSkyDarken() - org.erisia.stasis.FieldDaylight.darkenAt(level.getDefaultClockTime()));
                    org.erisia.stasis.LocalTime.setFieldClock(level, f, 18000);
                    int night = level.getMaxLocalRawBrightness(in.above(4)) , dn = org.erisia.stasis.FieldDaylight.skyDarken(level, in);
                    c.check("field midnight: dark (spawns, no burning)", dn == Math.min(15, 11 + weather), "darken " + dn + ", weather " + weather);
                    org.erisia.stasis.LocalTime.setFieldClock(level, f, 6000);
                    int dd = org.erisia.stasis.FieldDaylight.skyDarken(level, in), day = level.getMaxLocalRawBrightness(in.above(4));
                    c.check("field noon: light", dd == weather, "darken " + dd);
                    c.check("brightness follows (mixin)", day >= night && level.getMaxLocalRawBrightness(in.above(4))
                        == level.getMaxLocalRawBrightness(in.above(4), dd), night + " -> " + day);
                    c.check("outside: the level's darkening", org.erisia.stasis.FieldDaylight.skyDarken(level, out) == level.getSkyDarken());
                    // EA's solar panels, light sensors and streetlights: the field's sun, slept-through nights included (Dysnomia 12-06)
                    float[] eaDay = org.erisia.stasis.FieldDaylight.forEa(level, in);
                    org.erisia.stasis.LocalTime.setFieldClock(level, f, 18000);
                    float[] eaNight = org.erisia.stasis.FieldDaylight.forEa(level, in);
                    c.check("EA in the field: noon's sun and light", eaDay != null && Math.abs(eaDay[0]) < 0.01F && (int) eaDay[1] == weather,
                        eaDay == null ? "null" : eaDay[0] + "deg, darken " + eaDay[1]);
                    c.check("EA in the field: midnight's", eaNight != null && Math.abs(eaNight[0] - 180) < 0.5F && (int) eaNight[1] == Math.min(15, 11 + weather),
                        eaNight == null ? "null" : eaNight[0] + "deg, darken " + eaNight[1]);
                    float vanilla = level.environmentAttributes().getValue(net.minecraft.world.attribute.EnvironmentAttributes.SUN_ANGLE, in);
                    float ours = org.erisia.stasis.FieldDaylight.sunAngleAt(level.getDefaultClockTime());
                    c.check("sun angle as vanilla's track", Math.abs(ours - vanilla) < 0.01F,
                        ours + " vs " + vanilla);
                    float dawn = org.erisia.stasis.FieldDaylight.sunAngleAt(0), dusk = org.erisia.stasis.FieldDaylight.sunAngleAt(12000);
                    c.check("sun track: noon overhead, midnight under, dawn and dusk mirror", org.erisia.stasis.FieldDaylight.sunAngleAt(6000) == 0
                        && Math.abs(org.erisia.stasis.FieldDaylight.sunAngleAt(18000) - 180) < 0.01F && Math.abs(dawn + dusk - 360) < 0.01F && dusk > 60 && dusk < 90,
                        "dawn " + dawn + ", dusk " + dusk);
                    float[] eaOut = org.erisia.stasis.FieldDaylight.forEa(level, out);
                    c.check("EA outside in stopped land: the grey's sunset, else the world's", org.erisia.stasis.Stasis.isRunning(level, out)
                        ? eaOut == null : eaOut != null && Math.abs(eaOut[0] - org.erisia.stasis.FieldDaylight.sunAngleAt(org.erisia.stasis.LocalTime.DEFAULT_TOD)) < 0.01F,
                        eaOut == null ? "null" : eaOut[0] + "deg");
                }
                h.setBlock(new BlockPos(4, 2, 4), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                t.setRemoved();   // (its field goes: tower_runs_a_field looks for none left)
            };
        }, false, true));
        // against the lower core cell works as well; a plain tower beside it still blocks (Baughn 2026-11-08)
        CASES.put("wild_resonator_lower_cell", new Spec(10, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 3);
            h.setBlock(new BlockPos(2, 1, 4), org.erisia.stasis.StasisRegistry.WILD_RESONATOR_BLOCK.get().defaultBlockState());
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.8 * 4 / 3), tx);
                tx.commit();
            }
            return () -> {
                BlockPos in = h.absolutePos(new BlockPos(6, 1, 4));
                c.check("wild", org.erisia.stasis.TowerSpawns.wildAt(h.getLevel(), in) != null && !org.erisia.stasis.TowerSpawns.blocks(h.getLevel(), in));
                h.setBlock(new BlockPos(2, 1, 4), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                t.setRemoved();
            };
        }, false, true));
        // the bound rift pendant (Baughn 2026-11-08, option A): rechargeable, ~20% dearer than the Delver suit, never crumbles
        CASES.put("bound_rift_pendant", new Spec(1, (h, c) -> () -> {
            var st = new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.BOUND_RIFT_PENDANT.get());
            var b = org.erisia.stasis.StasisRegistry.BOUND_RIFT_PENDANT.get();
            var chest = new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.DELVER_CHEST.get());
            var d = org.erisia.stasis.StasisRegistry.DELVER_CHEST.get();
            c.check("made empty", b.getEnergy(st) == 0, "" + b.getEnergy(st));
            c.check("charges in EA chargers (charge power)", b.getChargePower(st) > 0, "" + b.getChargePower(st));
            b.setEnergy(st, 1e9);
            c.check("holds 15 min worn alone", Math.abs(b.getEnergy(st) / (4 * b.stasisDraw(st)) - 15 * 60) < 1, b.getEnergy(st) + " J");
            double ratio = b.stasisDraw(st) / d.stasisDraw(chest);
            c.check("about 20% less efficient than the suit", Math.abs(ratio - 1.2) < 1e-9, "" + ratio);
            c.check("doesn't crumble", !b.crumbles() && org.erisia.stasis.StasisRegistry.RIFT_PENDANT.get().crumbles());
            b.setEnergy(st, -5);
            c.check("empties to zero", b.getEnergy(st) == 0);
        }));
        // storm crystals pile up just outside a field's edge where storm rift presses on it, never inside (λ-Nero 2026-11-09)
        CASES.put("storm_crystals_at_the_shell", new Spec(10, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.8 * 4 / 3), tx);
                tx.commit();
            }
            ServerPlayer p = survivalPlayer(h, new Vec3(5.5, 1.0, 4.5), true);
            return () -> {
                ServerLevel level = h.getLevel();
                var f = FieldData.get(level).get(t.fieldId()).orElse(null);
                c.check("running", f != null && t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                if (f == null) return;
                var box = new net.minecraft.world.phys.AABB(f.x() - 60, f.y() - 40, f.z() - 60, f.x() + 60, f.y() + 40, f.z() + 60);
                org.erisia.stasis.Storms.TEST.put(box, 2);
                try {
                    java.util.Set<Long> before = new java.util.HashSet<>(org.erisia.stasis.StormCrystals.testEdges(level, 0, -2));
                    // three seeds: the seed only feeds the keep-half hash, so each open spot is kept 7/8 of the time and
                    // fewer than 4 is about 1e-11 (one seed kept half: 3 of ~16 in ~1.5 % of runs, #617)
                    var placed = new java.util.HashSet<Long>();
                    for (int seed : new int[]{12345, 23456, 34567}) placed.addAll(org.erisia.stasis.StormCrystals.testEdges(level, seed, f.id()));
                    placed.removeAll(before);
                    int inside = 0, far = 0;
                    for (long l : placed) {
                        BlockPos q = BlockPos.of(l);
                        if (f.containsBlock(q.getX(), q.getY(), q.getZ())) inside++;
                        double d = Math.hypot(q.getX() + 0.5 - f.x(), q.getZ() + 0.5 - f.z());
                        if (d > f.reach() + 4) far++;
                    }
                    // ~16 edge spots have open ground and a per-block hash keeps half, so the count is a coin-flip lottery
                    // decided by where the test lands (4-15 in 200 runs, 3 in ~1.5%); 2 or more misses ~1 in 4000
                    c.check("crystals formed at the edge (most of the open spots round it, over three seeds)", placed.size() >= 4, placed.size() + " placed");
                    c.check("none inside the field, none away from its edge", inside == 0 && far == 0, inside + " inside, " + far + " far");
                } finally {
                    org.erisia.stasis.Storms.TEST.remove(box);
                    org.erisia.stasis.StormCrystals.testSweep(level);
                    remove(h, p);
                    t.setRemoved();
                }
            };
        }, false, true));
        CASES.put("tower_runs_a_field", new Spec(10, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 3);
            var store = t.energy();
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                store.insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.4 * 4 / 3), tx);
                tx.commit();
            }
            h.runAfterDelay(3, () -> c.check("40% charged: still off", t.state() == org.erisia.stasis.TowerBlockEntity.State.OFF, t.state().name()));
            h.runAfterDelay(4, () -> {
                try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                    store.insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.3 * 4 / 3), tx);   // (70%: over the safety's 60%)
                    tx.commit();
                }
            });
            return () -> {
                c.check("three segments: radius " + org.erisia.stasis.TowerBlockEntity.radiusFor(3), t.radius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3), "r " + t.radius());
                c.check("over half charged: running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name()
                    + " stored " + t.storedJ() + " of " + t.storeMaxJ() + " J, ticks " + t.ticks + ", same BE " + (h.getLevel().getBlockEntity(h.absolutePos(new BlockPos(3, 1, 4))) == t));
                var fields = FieldData.get(h.getLevel()).fields();
                c.check("its field is up, r " + org.erisia.stasis.TowerBlockEntity.radiusFor(3), fields.stream().anyMatch(f -> f.radius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3)
                    && f.containsPoint(h.absoluteVec(new Vec3(3.5, 1.5, 4.5)).x, h.absoluteVec(new Vec3(3.5, 1.5, 4.5)).y, h.absoluteVec(new Vec3(3.5, 1.5, 4.5)).z)), fields.toString());
                c.check("time runs next to the tower", Stasis.isRunning(h.getLevel(), h.absolutePos(new BlockPos(6, 1, 4))));
                t.setRemoved();   // breaking the tower takes its field down
                c.check("tower gone: field gone", FieldData.get(h.getLevel()).fields().stream().noneMatch(f -> f.radius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3)));
            };
        }, false, true));
        // λ-Nero, variant B: a chronal accelerator in the wall of a sealed riftstone room runs it (in stopped land too) at
        // its setting while it has power; a hole in the wall ends it; no power, no room
        CASES.put("chronal_room", new Spec(150, (h, c) -> {
            ServerLevel level = h.getLevel();
            riftstoneRoom(h);   // (outside the test's field)
            h.setBlock(new BlockPos(9, 2, 3), org.erisia.stasis.StasisRegistry.CHRONAL_ACCELERATOR.get().defaultBlockState()
                .setValue(org.erisia.stasis.ChronalAcceleratorBlock.STEP, 2));   // (2x)
            var acc = (org.erisia.stasis.ChronalAcceleratorBlockEntity) level.getBlockEntity(h.absolutePos(new BlockPos(9, 2, 3)));
            BlockPos in = h.absolutePos(new BlockPos(11, 2, 3)), out = h.absolutePos(new BlockPos(15, 2, 3));
            boolean[] unpowered = new boolean[1], glassRoom = new boolean[1], doorOpen = new boolean[1];
            double[] seen = new double[4];
            // a pane of riftstone glass in a wall and a shut riftstone door still seal it (Baughn 2026-10-23)
            h.setBlock(new BlockPos(11, 3, 5), org.erisia.stasis.StasisRegistry.RIFTSTONE_GLASS.get());
            h.setBlock(new BlockPos(11, 2, 1), org.erisia.stasis.StasisRegistry.RIFTSTONE_DOOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
            h.setBlock(new BlockPos(11, 3, 1), org.erisia.stasis.StasisRegistry.RIFTSTONE_DOOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
            h.runAfterDelay(5, () -> {
                unpowered[0] = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ()) == null && Stasis.rateAt(level, in) == 0.0;
                try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                    acc.energy().insert(2_000_000, tx);
                    tx.commit();
                }
            });
            h.runAfterDelay(50, () -> {
                var room = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ());
                glassRoom[0] = room != null;
                seen[0] = room == null ? -1 : room.volume();
                seen[1] = Stasis.rateAt(level, in);
                seen[2] = Stasis.speedAt(level, in);
                seen[3] = Stasis.rateAt(level, out);
                // the door opened: the room is gone at its next fill (2 s)
                for (int y = 2; y <= 3; y++) {
                    BlockPos dp = new BlockPos(11, y, 1);
                    h.setBlock(dp, h.getBlockState(dp).setValue(net.minecraft.world.level.block.DoorBlock.OPEN, true));
                }
            });
            h.runAfterDelay(95, () -> doorOpen[0] = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ()) == null);
            h.runAfterDelay(96, () -> {
                for (int y = 2; y <= 3; y++) {
                    BlockPos dp = new BlockPos(11, y, 1);
                    h.setBlock(dp, h.getBlockState(dp).setValue(net.minecraft.world.level.block.DoorBlock.OPEN, false));
                }
                h.setBlock(new BlockPos(13, 3, 3), Blocks.AIR);   // (a hole in the far wall)
            });
            return () -> {
                c.check("no power: no room, stopped inside", unpowered[0]);
                c.check("powered: an 18-block room", seen[0] == 18, "volume " + seen[0] + "; " + acc.status());
                c.check("time runs inside (rateAt 1) at 2x (speedAt), stopped outside", seen[1] == 1.0 && seen[2] == 2.0 && seen[3] == 0.0,
                    seen[1] + " " + seen[2] + " " + seen[3]);
                c.check("riftstone glass and a shut riftstone door seal the room", glassRoom[0]);
                c.check("an open door: the room is gone", doorOpen[0], acc.status());
                c.check("a hole in the wall: the room is gone", org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ()) == null
                    && Stasis.rateAt(level, in) == 0.0, acc.status());
                c.check("riftstone macerates to dust (EA)", mods.eln.Eln.maceratorRecipes.getRecipe(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFTSTONE.get())) != null);
                var shard = mods.eln.Eln.maceratorRecipes.getRecipe(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
                c.check("a rift shard macerates to two rift dust (EA)", shard != null && shard.getOutputCopy().length == 1
                    && shard.getOutputCopy()[0].is(org.erisia.stasis.StasisRegistry.RIFT_DUST.get()) && shard.getOutputCopy()[0].getCount() == 2,
                    String.valueOf(shard));
                c.check("max volume: 512 plain walls, 1728 all refined", org.erisia.stasis.ChronalAcceleratorBlockEntity.maxVolumeForTests(0) == 512
                    && org.erisia.stasis.ChronalAcceleratorBlockEntity.maxVolumeForTests(1) == 1728);
                level.setBlock(h.absolutePos(new BlockPos(9, 2, 3)), Blocks.AIR.defaultBlockState(), 3);
            };
        }));
        // Baughn 2026-12-05 (λ-Nero's inversion of the accelerator): a chronal damper in the wall of a sealed riftstone room
        // stops it (or slows it) inside running land, for power: 0.1x pays an accelerator's 1x, stopped twice that; short of
        // power it steps back toward plain time; an open door lets the room out, as for the accelerator
        CASES.put("chronal_damper_room", new Spec(160, (h, c) -> {
            ServerLevel level = h.getLevel();
            // running land round it: a full-rate field over the whole build
            field(h, c, new Vec3(11.5, 2.5, 3.5), 9, 1.0);
            riftstoneRoom(h);
            BlockPos at = new BlockPos(9, 2, 3);
            h.setBlock(at, org.erisia.stasis.StasisRegistry.CHRONAL_DAMPER.get().defaultBlockState());   // (default: stopped)
            BlockPos abs = h.absolutePos(at);
            var damper = (org.erisia.stasis.RoomMachineBlockEntity) level.getBlockEntity(abs);
            h.setBlock(new BlockPos(11, 2, 1), org.erisia.stasis.StasisRegistry.RIFTSTONE_DOOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
            h.setBlock(new BlockPos(11, 3, 1), org.erisia.stasis.StasisRegistry.RIFTSTONE_DOOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
            BlockPos in = h.absolutePos(new BlockPos(11, 2, 3)), out = h.absolutePos(new BlockPos(15, 2, 3));
            var cowIn = h.spawn(EntityTypes.COW, new Vec3(11.5, 2.0, 3.5));
            var cowOut = h.spawn(EntityTypes.COW, new Vec3(15.5, 1.0, 3.5));
            boolean[] unpowered = new boolean[1], stopped = new boolean[1], cows = new boolean[1], lit = new boolean[1], doorGone = new boolean[1];
            double[] seen = new double[6];
            int[] cowTicks = new int[2];
            String[] said = new String[1];
            h.runAfterDelay(5, () -> {
                unpowered[0] = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ()) == null && Stasis.rateAt(level, in) == 1.0;
                try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                    damper.energy().insert(2_000_000, tx);
                    tx.commit();
                }
            });
            h.runAfterDelay(50, () -> {
                var room = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ());
                seen[0] = room == null ? -1 : room.volume();
                stopped[0] = room != null && room.rate() == 0 && Stasis.rateAt(level, in) == 0.0 && Stasis.rateAtSteady(level, in.getX(), in.getY(), in.getZ()) == 0.0
                    && Stasis.speedAt(level, in) == 1.0 && Stasis.rateAt(level, out) == 1.0;
                lit[0] = level.getBlockState(abs).getValue(org.erisia.stasis.RoomMachineBlock.LIT);
                cows[0] = Stasis.isFrozen(cowIn) && !Stasis.isFrozen(cowOut);
                cowTicks[0] = cowIn.tickCount;
                cowTicks[1] = cowOut.tickCount;
                seen[1] = damper.drawW(0);
                seen[2] = damper.drawW(0.1);
                seen[3] = damper.drawW(0.5);
                said[0] = damper.status();
                level.setBlock(abs, level.getBlockState(abs).setValue(org.erisia.stasis.ChronalDamperBlock.STEP, 1), 3);   // (0.5x)
            });
            h.runAfterDelay(70, () -> {
                cowTicks[0] = cowIn.tickCount - cowTicks[0];
                cowTicks[1] = cowOut.tickCount - cowTicks[1];
                seen[4] = Stasis.rateAt(level, in);
                // the door opened: the room is gone at its next fill (2 s)
                for (int y = 2; y <= 3; y++) {
                    BlockPos dp = new BlockPos(11, y, 1);
                    h.setBlock(dp, h.getBlockState(dp).setValue(net.minecraft.world.level.block.DoorBlock.OPEN, true));
                }
            });
            h.runAfterDelay(115, () -> doorGone[0] = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ()) == null && Stasis.rateAt(level, in) == 1.0);
            return () -> {
                c.check("no power: no room, time runs (the field)", unpowered[0]);
                c.check("powered: an 18-block room", seen[0] == 18, "volume " + seen[0] + "; " + damper.status());
                c.check("stopped inside (rateAt, steady, no speed-up), running outside", stopped[0], damper.status());
                // (the click's one sentence, no setting repeated: consolidation 2026-12-12 D8)
                c.check("the click says it in one sentence", said[0].startsWith("Time stopped in 18 blocks \u2014 ") && said[0].endsWith(" s stored."), said[0]);
                c.check("the damper is lit while it holds the room", lit[0]);
                c.check("a cow inside is frozen, one outside isn't", cows[0]);
                c.check("draw: stopped 72 W, 0.1x 36 W, 0.5x ~10.8 W (18 blocks, plain walls)",
                    Math.abs(seen[1] - 72) < 1e-6 && Math.abs(seen[2] - 36) < 1e-6 && Math.abs(seen[3] - 36 * Math.log10(2)) < 1e-6, seen[1] + " " + seen[2] + " " + seen[3]);
                c.check("0.5x: the room runs at half rate", seen[4] == 0.5, "" + seen[4]);
                c.check("0.5x: the cow inside ticks about half as often", cowTicks[0] >= 7 && cowTicks[0] <= 13 && cowTicks[1] >= 19,
                    cowTicks[0] + " vs " + cowTicks[1]);
                c.check("an open door: the room is gone, time runs again", doorGone[0], damper.status());
                cowIn.discard();
                cowOut.discard();
                level.setBlock(abs, Blocks.AIR.defaultBlockState(), 3);
            };
        }, false));
        // the damper short of power steps back toward plain time (0.1x, 0.25x, 0.5x), then lets the room go; an input
        // between two settings' draws holds the cheaper one, not a flip between them every tick (review 2026-12-05)
        CASES.put("chronal_damper_power_fallback", new Spec(110, (h, c) -> {
            ServerLevel level = h.getLevel();
            riftstoneRoom(h);
            BlockPos at = new BlockPos(9, 2, 3);
            h.setBlock(at, org.erisia.stasis.StasisRegistry.CHRONAL_DAMPER.get().defaultBlockState());
            BlockPos abs = h.absolutePos(at);
            var damper = (org.erisia.stasis.RoomMachineBlockEntity) level.getBlockEntity(abs);
            BlockPos in = h.absolutePos(new BlockPos(11, 2, 3));
            java.util.List<Double> changes = new java.util.ArrayList<>();
            // this room's draw a tick: stopped 5 FE, 0.1x 3, 0.25x 2, 0.5x 1. A full store, then emptied with an input of
            // 4, 2, 1 and 0 FE a tick
            for (int t = 2; t < 105; t++) {
                int tt = t, feed = t < 10 ? 0 : t < 50 ? 4 : t < 70 ? 2 : t < 90 ? 1 : 0;
                h.runAfterDelay(t, () -> {
                    if (tt == 2) damper.testSetStore(1000);
                    if (tt == 10 || tt == 50 || tt == 70) damper.testSetStore(0);
                    if (feed > 0)
                        try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                            damper.energy().insert(feed, tx);
                            tx.commit();
                        }
                    var room = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ());
                    double r = room == null ? -1 : room.rate();
                    if (changes.isEmpty() || changes.get(changes.size() - 1) != r) changes.add(r);
                });
            }
            return () -> {
                c.check("stopped, then 0.1x, 0.25x, 0.5x as the input fell, each held (no flipping), then let go",
                    changes.equals(java.util.List.of(-1.0, 0.0, 0.1, 0.25, 0.5, -1.0)) || changes.equals(java.util.List.of(0.0, 0.1, 0.25, 0.5, -1.0)), changes.toString());
                c.check("the click says why", damper.status().contains("no power"), damper.status());
                level.setBlock(h.absolutePos(at), Blocks.AIR.defaultBlockState(), 3);
            };
        }, false));
        // an input steady between two settings' draws (4 FE a tick: stopped costs 5, 0.1x 3) holds 0.1x, though the store
        // fills past 2 s of stopped's draw: after a shortage it waits 60 s (doubling) before it steps up (review 2026-12-05)
        CASES.put("chronal_damper_holds_between_draws", new Spec(320, (h, c) -> {
            ServerLevel level = h.getLevel();
            riftstoneRoom(h);
            BlockPos at = new BlockPos(9, 2, 3);
            h.setBlock(at, org.erisia.stasis.StasisRegistry.CHRONAL_DAMPER.get().defaultBlockState());
            var damper = (org.erisia.stasis.RoomMachineBlockEntity) level.getBlockEntity(h.absolutePos(at));
            BlockPos in = h.absolutePos(new BlockPos(11, 2, 3));
            java.util.List<Double> changes = new java.util.ArrayList<>();
            int[] storeSeen = new int[1];
            for (int t = 2; t < 315; t++) {
                int tt = t;
                h.runAfterDelay(t, () -> {
                    if (tt == 2) damper.testSetStore(1000);
                    if (tt == 10) damper.testSetStore(0);
                    if (tt >= 10)
                        try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                            damper.energy().insert(4, tx);
                            tx.commit();
                        }
                    var room = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ());
                    double r = room == null ? -1 : room.rate();
                    if (tt > 12 && (changes.isEmpty() || changes.get(changes.size() - 1) != r)) changes.add(r);
                    if (tt > 12) storeSeen[0] = Math.max(storeSeen[0], damper.energy().getAmountAsInt());
                });
            }
            return () -> {
                c.check("0.1x held for 15 s, no step up to stopped", changes.equals(java.util.List.of(0.1)), changes.toString());
                c.check("though the store passed 2 s of stopped's draw (200 FE)", storeSeen[0] > 200, "" + storeSeen[0]);
                level.setBlock(h.absolutePos(at), Blocks.AIR.defaultBlockState(), 3);
            };
        }, false));
        // a full store starts a room again after the door was opened and shut, steps up when the lever goes up, and
        // /stasis room charge (testFill) starts one (review 2026-12-05: a full store takes no input, so nothing may wait
        // on measuring one)
        CASES.put("chronal_damper_restarts", new Spec(180, (h, c) -> {
            ServerLevel level = h.getLevel();
            riftstoneRoom(h);
            BlockPos at = new BlockPos(9, 2, 3);
            h.setBlock(at, org.erisia.stasis.StasisRegistry.CHRONAL_DAMPER.get().defaultBlockState());
            BlockPos abs = h.absolutePos(at);
            var damper = (org.erisia.stasis.RoomMachineBlockEntity) level.getBlockEntity(abs);
            h.setBlock(new BlockPos(11, 2, 1), org.erisia.stasis.StasisRegistry.RIFTSTONE_DOOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
            h.setBlock(new BlockPos(11, 3, 1), org.erisia.stasis.StasisRegistry.RIFTSTONE_DOOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
            BlockPos in = h.absolutePos(new BlockPos(11, 2, 3));
            java.util.function.DoubleSupplier rate = () -> {
                var room = org.erisia.stasis.Rooms.at(level, in.getX(), in.getY(), in.getZ());
                return room == null ? -1 : room.rate();
            };
            java.util.function.Consumer<Boolean> door = open -> {
                for (int y = 2; y <= 3; y++) {
                    BlockPos dp = new BlockPos(11, y, 1);
                    h.setBlock(dp, h.getBlockState(dp).setValue(net.minecraft.world.level.block.DoorBlock.OPEN, open));
                }
            };
            double[] seen = new double[5];
            h.runAfterDelay(3, () -> {
                damper.refill(level);
                damper.testFill();   // (what /stasis room charge does)
            });
            h.runAfterDelay(10, () -> {
                seen[0] = rate.getAsDouble();
                door.accept(true);
            });
            h.runAfterDelay(55, () -> {
                seen[1] = rate.getAsDouble();
                door.accept(false);
            });
            h.runAfterDelay(100, () -> {
                seen[2] = rate.getAsDouble();
                level.setBlock(abs, level.getBlockState(abs).setValue(org.erisia.stasis.ChronalDamperBlock.STEP, 1), 3);
                damper.testFill();
            });
            h.runAfterDelay(110, () -> {
                seen[3] = rate.getAsDouble();
                level.setBlock(abs, level.getBlockState(abs).setValue(org.erisia.stasis.ChronalDamperBlock.STEP, 4), 3);
            });
            h.runAfterDelay(120, () -> seen[4] = rate.getAsDouble());
            return () -> {
                c.check("charged by the command: stopped", seen[0] == 0.0, "" + seen[0]);
                c.check("door open: no room", seen[1] == -1, "" + seen[1]);
                c.check("door shut, store full: stopped again", seen[2] == 0.0, seen[2] + "; " + damper.status());
                c.check("lever down to 0.5x, back up to stopped at a full store", seen[3] == 0.5 && seen[4] == 0.0, seen[3] + " " + seen[4] + "; " + damper.status());
                level.setBlock(abs, Blocks.AIR.defaultBlockState(), 3);
            };
        }, false));
        // a damper's room in a level that never stops (the Nether; Baughn 2026-12-05): stopped inside, running round it;
        // it wins over an accelerator's room on the same cells and over an acceleration field
        CASES.put("chronal_damper_other_level", new Spec(1, (h, c) -> () -> {
            // (the test config stops every level: let the Nether run for this check, which runs and cleans up in one go)
            var stoppedWas = org.erisia.stasis.StasisConfig.testStopped(java.util.Set.of(net.minecraft.world.level.Level.OVERWORLD, net.minecraft.world.level.Level.END));
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testStopped(stoppedWas));
            ServerLevel lv = h.getLevel().getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            if (lv == null || Stasis.stops(lv)) {
                c.check("the Nether, running", false);
                return;
            }
            final ServerLevel lvl = lv;
            final BlockPos q = new BlockPos(1000, 80, 1000);
            long[] bits = new long[1];
            for (int i = 0; i < 27; i++) bits[0] |= 1L << i;   // (3 x 3 x 3 cells from q)
            c.check("no damper: the level isn't gated", !Stasis.gated(lvl));
            org.erisia.stasis.Rooms.testPut(lvl, 1L, new org.erisia.stasis.Rooms.Room(1L, q.getX(), q.getY(), q.getZ(), 3, 3, 3, bits, 3.0));
            org.erisia.stasis.Rooms.testPut(lvl, 2L, new org.erisia.stasis.Rooms.Room(2L, q.getX(), q.getY(), q.getZ(), 3, 3, 3, bits, 0.0));
            c.cleanup.add(() -> {
                org.erisia.stasis.Rooms.testPut(lvl, 1L, null);
                org.erisia.stasis.Rooms.testPut(lvl, 2L, null);
            });
            Field f = FieldData.get(lvl).add(lvl, q.getX() + 1.5, q.getY() + 1.5, q.getZ() + 1.5, 6, false, 2.0);
            c.cleanup.add(() -> FieldData.get(lvl).remove(lvl, f.id()));
            BlockPos mid = q.offset(1, 1, 1), beside = q.offset(4, 1, 1);
            c.check("gated with a damper", Stasis.gated(lvl));
            c.check("stopped inside, over an accelerator's room and an acceleration field", Stasis.rateAt(lvl, mid) == 0.0 && Stasis.speedAt(lvl, mid) == 1.0,
                Stasis.rateAt(lvl, mid) + " " + Stasis.speedAt(lvl, mid));
            c.check("running beside it (the field's speed-up too)", Stasis.rateAt(lvl, beside) == 1.0 && Stasis.speedAt(lvl, beside) == 2.0,
                Stasis.rateAt(lvl, beside) + " " + Stasis.speedAt(lvl, beside));
            c.check("sectionState: MIXED there, RUNNING far off", Stasis.sectionState(lvl, mid.getX() >> 4, mid.getY() >> 4, mid.getZ() >> 4) == Stasis.SECTION_MIXED
                && Stasis.sectionState(lvl, (mid.getX() >> 4) + 4, mid.getY() >> 4, mid.getZ() >> 4) == Stasis.SECTION_RUNNING);
            // the per-block code behind Stasis.gated: a mob in the room is frozen, one beside it isn't
            var cowIn = net.minecraft.world.entity.EntityTypes.COW.create(lvl, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            var cowOut = net.minecraft.world.entity.EntityTypes.COW.create(lvl, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            cowIn.setPos(mid.getX() + 0.5, mid.getY(), mid.getZ() + 0.5);
            cowOut.setPos(beside.getX() + 0.5, beside.getY(), beside.getZ() + 0.5);
            c.check("a mob in the room is frozen, one beside it isn't", Stasis.isFrozen(cowIn) && !Stasis.isFrozen(cowOut));
            // in stopped land, a 0.5x damper on an accelerator's room: the accelerator runs it, the damper caps it at 0.5;
            // two dampers on one room: the slower wins
            ServerLevel ow = h.getLevel();
            BlockPos p = h.absolutePos(new BlockPos(200, 1, 200));
            long[] bits1 = {1L};
            org.erisia.stasis.Rooms.testPut(ow, 11L, new org.erisia.stasis.Rooms.Room(11L, p.getX(), p.getY(), p.getZ(), 1, 1, 1, bits1, 2.0));
            org.erisia.stasis.Rooms.testPut(ow, 12L, new org.erisia.stasis.Rooms.Room(12L, p.getX(), p.getY(), p.getZ(), 1, 1, 1, bits1, 0.5));
            c.cleanup.add(() -> {
                org.erisia.stasis.Rooms.testPut(ow, 11L, null);
                org.erisia.stasis.Rooms.testPut(ow, 12L, null);
                org.erisia.stasis.Rooms.testPut(ow, 13L, null);
            });
            double half = Stasis.rateAt(ow, p);
            org.erisia.stasis.Rooms.testPut(ow, 13L, new org.erisia.stasis.Rooms.Room(13L, p.getX(), p.getY(), p.getZ(), 1, 1, 1, bits1, 0.25));
            double quarter = Stasis.rateAt(ow, p);
            c.check("stopped land: an accelerator's room under a 0.5x damper runs at 0.5; a second damper at 0.25 wins", half == 0.5 && quarter == 0.25, half + " " + quarter);
        }));
        // Baughn: the accelerators' lever: a right-click raises the setting (round from the top), a sneak-right-click lowers
        // it even with something in hand; the lever moves to the face clicked
        CASES.put("accelerator_lever", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            BlockPos at = new BlockPos(12, 2, 4);
            h.setBlock(at, org.erisia.stasis.StasisRegistry.CHRONAL_ACCELERATOR.get().defaultBlockState().setValue(org.erisia.stasis.ChronalAcceleratorBlock.STEP, 2));
            BlockPos abs = h.absolutePos(at);
            ServerPlayer p = survivalPlayer(h, new Vec3(10.5, 1.0, 4.5), true);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            var hit = new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(abs).add(-0.5, 0, 0), net.minecraft.core.Direction.WEST, abs, false);
            java.util.function.IntSupplier step = () -> level.getBlockState(abs).getValue(org.erisia.stasis.ChronalAcceleratorBlock.STEP);
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hit);
            int up = step.getAsInt();
            p.setShiftKeyDown(true);
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hit);
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hit);
            int down = step.getAsInt();
            p.setShiftKeyDown(false);
            level.setBlock(abs, level.getBlockState(abs).setValue(org.erisia.stasis.ChronalAcceleratorBlock.STEP, 18), 3);
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hit);
            int wrapped = step.getAsInt();
            int face = ((org.erisia.stasis.AcceleratorLevers.Lever) level.getBlockEntity(abs)).leverFace();
            c.check("a click raises, a sneak-click with a stick in hand lowers, 10x wraps to 1x", up == 3 && down == 1 && wrapped == 0, up + " " + down + " " + wrapped);
            c.check("the lever is on the face clicked (west)", face == net.minecraft.core.Direction.WEST.get3DDataValue(), "" + face);
            remove(h, p);
            level.setBlock(abs, Blocks.AIR.defaultBlockState(), 3);
        }));
        // λ-Nero: a temporal accelerator against the core runs the tower's field at its setting, for the rate squared in
        // power; with nothing coming in, the power carries only the tower's own rate; taking it away puts the field back
        CASES.put("tower_temporal_accelerator", new Spec(70, (h, c) -> {
            double[] k0 = org.erisia.stasis.StasisConfig.testTowerConstants(10, 1225 * 16 * 16);
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testTowerConstants(k0[0], k0[1]));
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.9 * 4 / 3), tx);
                tx.commit();
            }
            h.setBlock(new BlockPos(4, 2, 4), org.erisia.stasis.StasisRegistry.TEMPORAL_ACCELERATOR_BLOCK.get().defaultBlockState()
                .setValue(org.erisia.stasis.TemporalAcceleratorBlock.STEP, 2));   // (2x, against the core's top cell)
            double[] at = new double[2];
            double[] rate = new double[2];
            h.runAfterDelay(30, () -> {
                at[0] = t.storedJ();
                rate[0] = FieldData.get(h.getLevel()).fields().stream().filter(f -> f.radius() == 16.0 && Math.abs(f.x() - t.getBlockPos().getX() - 0.5) < 2 && Math.abs(f.z() - t.getBlockPos().getZ() - 0.5) < 2).mapToDouble(Field::rate).max().orElse(-1);
            });
            h.runAfterDelay(50, () -> {
                at[1] = t.storedJ();
                h.setBlock(new BlockPos(4, 2, 4), Blocks.AIR);
            });
            return () -> {
                c.check("the field runs at the accelerator's 2x", rate[0] == 2.0, "rate " + rate[0]);
                double up = 2.0 / org.erisia.stasis.StasisConfig.towerFieldRate();
                double used = at[0] - at[1], expect = org.erisia.stasis.TowerBlockEntity.drawFor(16) * up * up / 20 * 20;
                c.check("2x draws (2 / the tower's own rate)² (Baughn: 0.6 -> 1.5 is 2.5²)", Math.abs(used - expect) < 0.05 * expect, String.format("%.0f J vs %.0f J", used, expect));
                // the carried rate: the highest half step whose draw (x weather) is within 90% of the input
                double cr = t.carryRate(16, 10), in = t.inAvgW();
                boolean carryOk = (cr <= org.erisia.stasis.StasisConfig.towerFieldRate() + 1e-9 || t.drawAt(16, cr) <= 0.9 * in + 1e-6) && (cr == 10 || t.drawAt(16, cr + 0.5) > 0.9 * in - 1e-6);
                c.check("the power carries the highest rate it can", carryOk, String.format("carry %.1f at %.0f W in", cr, in));
                double now = FieldData.get(h.getLevel()).fields().stream().filter(f -> f.radius() == 16.0 && Math.abs(f.x() - t.getBlockPos().getX() - 0.5) < 2 && Math.abs(f.z() - t.getBlockPos().getZ() - 0.5) < 2).mapToDouble(Field::rate).max().orElse(-1);
                c.check("accelerator gone: back to the tower's rate", now == org.erisia.stasis.StasisConfig.towerFieldRate(), "rate " + now);
                c.check("rate steps: 1 + step / 2", org.erisia.stasis.TemporalAcceleratorBlock.rate(1) == 1.5 && org.erisia.stasis.TemporalAcceleratorBlock.rate(18) == 10.0);
            };
        }, false, true));
        // Baughn 2026-10-30: an accelerator at its lowest setting runs the field at 1x (no slowness inside), for
        // (1 / the tower's own rate)² in power; the console reads and sets it, and says when there is none
        CASES.put("tower_accelerator_1x_and_console", new Spec(50, (h, c) -> {
            double[] k0 = org.erisia.stasis.StasisConfig.testTowerConstants(10, 1225 * 16 * 16);
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testTowerConstants(k0[0], k0[1]));
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.9 * 4 / 3), tx);
                tx.commit();
            }
            java.util.List<Double>[] none = new java.util.List[1];
            boolean[] noop = new boolean[1];
            h.runAfterDelay(5, () -> {
                none[0] = t.consoleState().v();
                t.setAccelStep(4);   // (no accelerator: nothing to set)
                noop[0] = !(h.getBlockState(new BlockPos(4, 2, 4)).getBlock() instanceof org.erisia.stasis.TemporalAcceleratorBlock);
                h.setBlock(new BlockPos(4, 2, 4), org.erisia.stasis.StasisRegistry.TEMPORAL_ACCELERATOR_BLOCK.get().defaultBlockState()
                    .setValue(org.erisia.stasis.TemporalAcceleratorBlock.STEP, 0));
            });
            double[] rate = new double[1], draw = new double[1];
            java.util.List<Double>[] one = new java.util.List[1];
            h.runAfterDelay(30, () -> {
                rate[0] = FieldData.get(h.getLevel()).fields().stream().filter(f -> f.radius() == 16.0 && Math.abs(f.x() - t.getBlockPos().getX() - 0.5) < 2 && Math.abs(f.z() - t.getBlockPos().getZ() - 0.5) < 2).mapToDouble(Field::rate).max().orElse(-1);
                draw[0] = t.drawAt(16);
                one[0] = t.consoleState().v();
                t.setAccelStep(4);
            });
            return () -> {
                double base = org.erisia.stasis.StasisConfig.towerFieldRate();
                c.check("without an accelerator the console says so (step -1, the tower's own rate)", none[0].get(20) == -1 && none[0].get(21) == base, none[0].subList(20, 23).toString());
                c.check("the console's slider sets nothing without an accelerator", noop[0]);
                c.check("an accelerator at its lowest setting runs the field at 1x", rate[0] == 1.0, "rate " + rate[0]);
                double expect = org.erisia.stasis.TowerBlockEntity.drawFor(16) / (base * base);
                c.check("1x draws (1 / the tower's own rate)²", Math.abs(draw[0] - expect) < 0.01 * expect, String.format("%.0f W vs %.0f W", draw[0], expect));
                c.check("the console reads step 0, 1x asked, 1x running", one[0].get(20) == 0 && one[0].get(21) == 1.0 && one[0].get(22) == 1.0, one[0].subList(20, 23).toString());
                c.check("the console's slider sets the accelerator", h.getBlockState(new BlockPos(4, 2, 4)).getValue(org.erisia.stasis.TemporalAcceleratorBlock.STEP) == 4);
            };
        }, false, true));
        // the tower's readouts show what its store is charged (review of 2026-11-09: the status line left out the
        // over-extension penalty and acceleration, and the store was charged each tick rounded up): pushed past its
        // preferred radius, the store pays exactly the draw the console and the status line show; the console's values
        // all have names
        CASES.put("tower_readouts_are_its_charge", new Spec(165, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.9 * 4 / 3), tx);
                tx.commit();
            }
            t.setControls(t.maxRadius(), true);   // (override: no retreat with no input)
            double[] j = new double[2], expect = new double[1], r = new double[2];
            long[] gt = new long[1];
            h.runAfterDelay(120, () -> {
                j[0] = t.storedJ();
                r[0] = t.radius();
                gt[0] = h.getLevel().getGameTime();
            });
            String[] status = new String[1];
            java.util.List<Double>[] v = new java.util.List[1];
            h.runAfterDelay(160, () -> {
                // (settled: one draw over the whole span, as many store charges as game ticks)
                expect[0] = t.drawW(t.radius()) * (h.getLevel().getGameTime() - gt[0]) / 20;
                j[1] = t.storedJ();
                r[1] = t.radius();
                status[0] = t.statusText().getString();
                v[0] = t.consoleState().v();
            });
            return () -> {
                try {
                    c.check("pushed to its largest radius and settled there", r[0] == t.maxRadius() && r[1] == r[0] && r[0] > t.designRadius(),
                        "radius " + r[0] + " -> " + r[1] + " of " + t.maxRadius());
                    double used = j[0] - j[1];
                    c.check("the store pays the draw, not more (no rounding up each tick)", Math.abs(used - expect[0]) < 0.005 * expect[0],
                        String.format("%.1f J used, %.1f J drawn", used, expect[0]));
                    String shown = mods.eln.api.Meters.watts(t.drawW(r[1]));   // (EA's Meters, as every EA readout)
                    c.check("the status line shows that draw, as the console does", status[0].contains("draw " + shown)
                        && shown.equals(mods.eln.api.Meters.watts(v[0].get(4))),
                        status[0] + " / console " + v[0].get(4));
                    c.check("every console value has a name", org.erisia.stasis.TowerBlockEntity.CONSOLE_NAMES.size() == v[0].size(),
                        org.erisia.stasis.TowerBlockEntity.CONSOLE_NAMES.size() + " names, " + v[0].size() + " values");
                } finally {
                    t.setRemoved();
                }
            };
        }, false, true));
        // Baughn: booms stretch the running tower's field their way, and the draw follows the volume
        CASES.put("tower_booms_stretch_field", new Spec(80, (h, c) -> {
            org.erisia.stasis.TowerStructure.syncBuild = true;
            c.cleanup.add(() -> org.erisia.stasis.TowerStructure.syncBuild = false);
            BlockPos base = new BlockPos(3, 1, 4);
            var t = tower(h, base, 3);                                             // H 5, r 32
            var boomPole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState()
                .setValue(org.erisia.stasis.TowerPoleBlock.AXIS, net.minecraft.core.Direction.Axis.X);
            h.setBlock(base.above().west(1), boomPole);
            h.setBlock(base.above().west(2), boomPole);                            // W 2 at y 2: 2 of 3 allowed
            t.testCharge(1.0);
            return () -> {
                double k = org.erisia.stasis.StasisConfig.boomStretch(), want = 1 + k * 2 / 3.0;
                c.check("built", t.structure.status == org.erisia.stasis.TowerStructure.Status.OK, t.structure.status + " " + t.structure.message);
                var f = FieldData.get(h.getLevel()).get(t.fieldId()).orElse(null);
                c.check("its field reaches further west", f != null && Math.abs(f.stretch().w() - want) < 1e-9 && f.stretch().e() == 1
                    && f.stretch().n() == 1 && f.stretch().s() == 1, String.valueOf(f));
                Vec3 cp = h.absoluteVec(new Vec3(3.5, 1.5, 4.5));
                double far = t.designRadius() * (1 + want) / 2;   // (past its radius east, inside its stretched reach west)
                c.check("a point " + Math.round(far) + " west is inside, as far east isn't", f != null && f.containsPoint(cp.x - far, cp.y, cp.z) && !f.containsPoint(cp.x + far, cp.y, cp.z));
                double vs = Math.cbrt((1 + want + want + 1) / 4);
                c.check("draw by volume", Math.abs(t.volumeScale() - vs) < 1e-9 && Math.abs(t.drawAt(t.designRadius()) - org.erisia.stasis.TowerBlockEntity.drawFor(t.designRadius() * vs)) < 1e-6,
                    t.volumeScale() + " vs " + vs);
                t.setRemoved();
            };
        }, false, true));
        // the tower's range (console): the preferred range from the mast; a target from the tower's own size up to +25%
        // at (R/Rd)^6 draw; below 60% charge the safety shrinks it in proportion, in 2-block steps; OVERRIDE holds it
        CASES.put("tower_range", new Spec(10, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 3);
            t.testCharge(1.0);
            return () -> {
                c.check("preferred range " + org.erisia.stasis.TowerBlockEntity.radiusFor(3), t.designRadius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3) && t.goalRadius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3), t.designRadius() + " / " + t.goalRadius());
                c.check("the minimum covers the tower", t.minRadius() == 7, String.valueOf(t.minRadius()));
                t.setControls(1000, false);
                c.check("expansion stops at +25%", Math.abs(t.target() - 1.25 * org.erisia.stasis.TowerBlockEntity.radiusFor(3)) < 1e-9, String.valueOf(t.target()));
                c.check("at +25% the draw is ~3.8x", Math.abs(t.drawPenalty(1.25 * org.erisia.stasis.TowerBlockEntity.radiusFor(3)) - Math.pow(1.25, 6)) < 1e-9, String.valueOf(t.drawPenalty(1.25 * org.erisia.stasis.TowerBlockEntity.radiusFor(3))));
                c.check("below the preferred range, no penalty", t.drawPenalty(30) == 1);
                t.setControls(20, false);
                c.check("a smaller target", t.goalRadius() == 20, String.valueOf(t.goalRadius()));
                t.setControls(Double.NaN, false);
                // the failure cycle: no input, half charge, failing: no retreat (nothing would carry it)
                t.testCharge(0.5);
                t.testSafety(0, 0.6);
                c.check("no input: it holds on at full size", !t.retreating() && t.goalRadius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3), t.goalRadius() + "");
                // some input: it retreats to what the input carries
                double w = org.erisia.stasis.TowerBlockEntity.drawFor(24) / 0.9 + 1;
                t.testSafety(w, 0.6);
                c.check("with input: it retreats to what the input carries", t.retreating() && Math.abs(t.goalRadius() - 24) <= 1, t.goalRadius() + "");
                t.testCharge(0.85);
                t.testSafety(w, 0.3);
                c.check("recharged past 80%: it grows back", !t.retreating() && t.goalRadius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3));
                t.testCharge(0.1);
                t.testSafety(0, 0.7);
                c.check("the last ditch below 15%: down to the minimum", t.retreating() && t.goalRadius() == t.minRadius(), t.goalRadius() + "");
                t.setControls(Double.NaN, true);
                t.testSafety(0, 0.7);
                c.check("OVERRIDE holds the full range", !t.retreating() && t.goalRadius() == org.erisia.stasis.TowerBlockEntity.radiusFor(3), String.valueOf(t.goalRadius()));
                c.check("the store never shrinks with the target", t.storeMaxJ() == org.erisia.stasis.TowerBlockEntity.storeJ());
                // Baughn 2026-10-25: the two Cost Oriented Batteries of its recipe (60 kJ each), whatever its size
                c.check("the store is its recipe's two batteries", Math.abs(t.storeMaxJ() - 120_000) < 1, String.format("%.0f J", t.storeMaxJ()));
                t.setControls(Double.NaN, false);
                t.setRemoved();   // (its 40-block field would reach the next tests)
            };
        }, false, true));
        // the console answers players at the tower (within 8 blocks), not from afar; its readout has the radii
        CASES.put("tower_console_access", new Spec(5, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 2);
            ServerPlayer near = survivalPlayer(h, new Vec3(5.5, 1.0, 4.5), true), far = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            return () -> {
                far.setPos(far.getX() + 20, far.getY(), far.getZ());
                c.check("near: the console answers", org.erisia.stasis.StasisNet.consoleTower(near, t.getBlockPos()) == t);
                c.check("20 blocks off: refused", org.erisia.stasis.StasisNet.consoleTower(far, t.getBlockPos()) == null);
                var st = t.consoleState();
                c.check("the readout has the preferred range", st.v().get(6) == org.erisia.stasis.TowerBlockEntity.radiusFor(2), st.v().toString());
                remove(h, near);
                remove(h, far);
                t.setRemoved();
            };
        }, false, true));
        // early game (Baughn 2026-10-17): a charged Delver suit on the first join, once
        CASES.put("starter_suit_once", new Spec(5, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(5.5, 1.0, 4.5), false, true);
            return () -> {
                int worn = 0;
                for (var slot : new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD,
                        net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET}) {
                    var st = p.getItemBySlot(slot);
                    if (st.getItem() instanceof org.erisia.stasis.DelverSuitItem d && d.getEnergy(st) >= d.getEnergyMax(st) - 1e-6) worn++;
                }
                c.check("first join: a full charged Delver suit, worn", worn == 4, worn + " pieces");
                org.erisia.stasis.StarterKit.login(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent(p));
                int inv = 0;
                for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                    if (p.getInventory().getItem(i).getItem() instanceof org.erisia.stasis.DelverSuitItem) inv++;
                c.check("the next login: no second suit", inv == 4, inv + " suit items in all");
                remove(h, p);
            };
        }, false, true));
        // a ruined tower's core (coreDrop 0) breaks into scrap, which smelts into an iron nugget
        CASES.put("ruined_core_scrap", new Spec(2, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            return () -> {
                var level = h.getLevel();
                var pos = t.getBlockPos();
                var tool = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
                var whole = net.minecraft.world.level.block.Block.getDrops(level.getBlockState(pos), level, pos, t, null, tool);
                c.check("a working core drops itself", whole.stream().anyMatch(st -> st.is(org.erisia.stasis.StasisRegistry.TOWER_ITEM.get())), whole.toString());
                t.coreDrop = 0;
                var ruined = net.minecraft.world.level.block.Block.getDrops(level.getBlockState(pos), level, pos, t, null, tool);
                c.check("a ruined core drops scrap only", !ruined.isEmpty() && ruined.stream().allMatch(st -> st.is(org.erisia.stasis.StasisRegistry.SCRAP.get())),
                    ruined.toString());
                var in = new net.minecraft.world.item.crafting.SingleRecipeInput(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.SCRAP.get()));
                var r = level.recipeAccess().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.SMELTING, in, level);
                c.check("scrap smelts into an iron nugget", r.isPresent() && r.get().value().assemble(in).is(net.minecraft.world.item.Items.IRON_NUGGET),
                    String.valueOf(r));
                t.setRemoved();
            };
        }, false, true));
        // water poured in stopped land freezes as it lands (only crash-time water shows the water lines)
        CASES.put("poured_water_freezes", new Spec(2, (h, c) -> () -> {
            BlockPos at = h.absolutePos(new BlockPos(12, 1, 4));
            ((net.minecraft.world.item.BucketItem) net.minecraft.world.item.Items.WATER_BUCKET).emptyContents(null, h.getLevel(), at, null, null);
            c.check("stopped land: stilled water", h.getLevel().getBlockState(at).is(org.erisia.stasis.StasisRegistry.STILLED_WATER_BLOCK.get()),
                h.getLevel().getBlockState(at).toString());
        }, false));
        // the End (Baughn): end cities (and their ships) no longer generate; tower and airship sites do
        CASES.put("end_sites_replace_cities", new Spec(1, (h, c) -> () -> {
            var reg = h.getLevel().registryAccess();
            var cityBiomes = reg.lookupOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .get(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME, Identifier.withDefaultNamespace("has_structure/end_city")));
            c.check("no biome has end cities", cityBiomes.map(t -> t.size() == 0).orElse(true), String.valueOf(cityBiomes.map(t -> t.size())));
            var structures = reg.lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
            for (String n : new String[]{"end_tower_site", "airship_site"})
                c.check(n + " registered", structures.get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE,
                    Identifier.fromNamespaceAndPath(org.erisia.stasis.StasisDelvers.MODID, n))).isPresent());
        }, false));
        // a whole time suit keeps its wearer at full speed in a slow field (Baughn 2026-10-17)
        CASES.put("suit_full_speed_in_slow_field", new Spec(2, (h, c) -> {
            var level = h.getLevel();
            Vec3 a = h.absoluteVec(new Vec3(4.5, 1.0, 4.5));
            var f = org.erisia.stasis.FieldData.get(level).add(level, a.x, a.y, a.z, 6, false, 0.5);
            ServerPlayer bare = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true), suited = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(suited, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            // (Nero 2026-11-08: one charged chest piece is enough, as in stopped land; a flat one, or boots alone, isn't)
            ServerPlayer chest = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true), flat = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true),
                boots = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(chest, true, null, org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(), null, null);
            wear(flat, false, null, org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(), null, null);
            wear(boots, true, null, null, null, org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            return () -> {
                c.check("unsuited in the 0.5 field: half speed", org.erisia.stasis.PlayerRates.rate(bare) == 0.5, "" + org.erisia.stasis.PlayerRates.rate(bare));
                c.check("suited: full speed", org.erisia.stasis.PlayerRates.rate(suited) == 1.0, "" + org.erisia.stasis.PlayerRates.rate(suited));
                c.check("a charged chest piece alone: full speed (Nero)", org.erisia.stasis.PlayerRates.rate(chest) == 1.0, "" + org.erisia.stasis.PlayerRates.rate(chest));
                c.check("a flat chest piece: half speed", org.erisia.stasis.PlayerRates.rate(flat) == 0.5, "" + org.erisia.stasis.PlayerRates.rate(flat));
                c.check("boots alone: half speed (no chest piece: no suit, as in stopped land)", org.erisia.stasis.PlayerRates.rate(boots) == 0.5,
                    "" + org.erisia.stasis.PlayerRates.rate(boots));
                org.erisia.stasis.FieldData.get(level).remove(level, f.id());
                for (ServerPlayer q : new ServerPlayer[]{bare, suited, chest, flat, boots}) remove(h, q);
            };
        }, false, true));
        // a ruined cottage's tower comes dead and never drops as a core (the template processor)
        CASES.put("ruined_cottage_core", new Spec(1, (h, c) -> () -> {
            var nbt = new net.minecraft.nbt.CompoundTag();
            nbt.putString("state", "RUNNING");
            nbt.putInt("field", 7);
            nbt.putInt("energy", 5000);
            var info = new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(BlockPos.ZERO,
                org.erisia.stasis.StasisRegistry.TOWER.get().defaultBlockState(), nbt);
            var out = org.erisia.stasis.RuinedCottages.RuinedCore.CODEC.codec().parse(com.mojang.serialization.JsonOps.INSTANCE,
                new com.google.gson.JsonObject()).getOrThrow().process(h.getLevel(), BlockPos.ZERO, BlockPos.ZERO, info, info,
                new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings(), null);
            var o = out.nbt();
            c.check("dead: off, empty, no field", "OFF".equals(o.getStringOr("state", "")) && o.getIntOr("field", -1) == 0 && o.getIntOr("energy", -1) == 0, o.toString());
            c.check("coreDrop 0", o.getDoubleOr("coreDrop", 1) == 0, o.toString());
            var dirt = new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(BlockPos.ZERO,
                net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState(), null);
            c.check("other blocks untouched", org.erisia.stasis.RuinedCottages.RuinedCore.CODEC.codec().parse(com.mojang.serialization.JsonOps.INSTANCE,
                new com.google.gson.JsonObject()).getOrThrow().process(h.getLevel(), BlockPos.ZERO, BlockPos.ZERO, dirt, dirt,
                new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings(), null) == dirt);
        }, false));
        // every ruined-cottage template places a dead, ruined core: no tower is read or drawn (the bare poles show the
        // damage) until it runs; then its tower is read anew on the spot (valid, built)
        CASES.put("ruined_cottage_templates", new Spec(160, (h, c) -> {
            ServerLevel level = h.getLevel();
            var m = level.getStructureTemplateManager();
            var ids = org.erisia.stasis.RuinedCottages.templates(m);
            c.check("there are cottage templates", !ids.isEmpty(), "" + ids);
            boolean sync = org.erisia.stasis.TowerStructure.syncBuild;
            org.erisia.stasis.TowerStructure.syncBuild = true;
            c.cleanup.add(() -> org.erisia.stasis.TowerStructure.syncBuild = sync);
            List<BlockPos> at = new ArrayList<>();
            for (int i = 0; i < ids.size(); i++) {
                BlockPos p = h.absolutePos(new BlockPos(16 + 14 * (i % 2), 1, -6 + 14 * (i / 2)));   // (apart: booms mustn't meet; near: ticking)
                var rot = net.minecraft.world.level.block.Rotation.values()[i % 4];
                m.getOrCreate(ids.get(i)).placeInWorld(level, p, p, org.erisia.stasis.RuinedCottages.Piece.settings(rot), level.getRandom(), 2);
                at.add(p);
            }
            java.util.function.Function<BlockPos, org.erisia.stasis.TowerBlockEntity> core = p -> {
                for (BlockPos q : BlockPos.betweenClosed(p.offset(-5, 0, -5), p.offset(5, 13, 5)))
                    if (level.getBlockEntity(q) instanceof org.erisia.stasis.TowerBlockEntity t
                        && level.getBlockState(q).getValue(org.erisia.stasis.TowerBlock.CELL) == org.erisia.stasis.TowerBlock.MASTER) return t;
                return null;
            };
            h.runAfterDelay(70, () -> {
                for (int i = 0; i < ids.size(); i++) {
                    var tb = core.apply(at.get(i));
                    String n = ids.get(i).getPath();
                    c.check(n + ": a dead ruin", tb != null && tb.ruined && tb.coreDrop == 0 && tb.state() == org.erisia.stasis.TowerBlockEntity.State.OFF && tb.storedJ() == 0,
                        tb == null ? "no core" : tb.ruined + " " + tb.state() + " " + tb.storedJ());
                    if (tb == null) continue;
                    c.check(n + ": no tower read or drawn while ruined", tb.structure.status == org.erisia.stasis.TowerStructure.Status.NONE, tb.structure.status.name());
                    tb.ruined = false;   // (as when it first runs)
                }
            });
            return () -> {
                for (int i = 0; i < ids.size(); i++) {
                    var tb = core.apply(at.get(i));
                    if (tb == null) continue;
                    // (built if its chunk ticked; the far ones sometimes don't in the test grid: then read the layout here)
                    var l = org.erisia.stasis.TowerStructure.scan(level, tb.getBlockPos(), 30);
                    boolean ok = tb.structure.status == org.erisia.stasis.TowerStructure.Status.OK
                        || tb.structure.status == org.erisia.stasis.TowerStructure.Status.NONE && l != null && l.violations().isEmpty();
                    c.check(ids.get(i).getPath() + ": once running, its tower is read and valid here", ok,
                        tb.structure.status + " " + tb.structure.message + " " + l + " " + (l == null ? "" : l.violations()));
                }
                for (BlockPos p : at)
                    for (BlockPos q : BlockPos.betweenClosed(p.offset(-5, -1, -5), p.offset(5, 14, 5)))
                        level.setBlock(q, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            };
        }, false, true));
        // a locked tower (the spawn tower) keeps its settings; anyone can feed a tower from their suit (a jump-start)
        CASES.put("tower_lock_and_feed", new Spec(200, (h, c) -> {
            double[] k0 = org.erisia.stasis.StasisConfig.testTowerConstants(10, 1225 * 16 * 16);   // (the values it was written for)
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testTowerConstants(k0[0], k0[1]));
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            ServerPlayer p = survivalPlayer(h, new Vec3(5.5, 1.0, 4.5), false);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            t.locked = true;
            double before = t.target();
            t.setControls(before + 8, true);
            c.check("locked: the console can't change the radius or OVERRIDE", t.target() == before && !t.override(), t.target() + " " + t.override());
            ServerPlayer poor = survivalPlayer(h, new Vec3(1.5, 1.0, 4.5), false);
            wear(poor, false, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            t.toggleFeed(poor);
            c.check("a dead tower refuses a feed that can't start it", t.consoleState(poor).v().get(18) == 0.0);
            remove(h, poor);
            t.testCharge(0.45);   // (a dead tower a few kJ short of starting)
            t.toggleFeed(p);
            c.check("a suit that can start it may feed it", t.consoleState(p).v().get(18) == 1.0, String.format("store %.0f of %.0f J", t.storedJ(), t.storeMaxJ()));
            {   // the console shows the feeder's suit (λ-Nero): full, and a dead tower's feed keeps nothing back
                var v = t.consoleState(p).v();
                var hd = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                double max = 4 * ((org.erisia.stasis.DelverSuitItem) hd.getItem()).getEnergyMax(hd);
                c.check("console: the suit's charge and store", v.size() > 26 && Math.abs(v.get(24) - max) < 1 && Math.abs(v.get(23) - max) < 1
                    && v.get(26) == 0.0, v.size() > 26 ? v.subList(23, 27).toString() : "size " + v.size());
            }
            return () -> {
                var head = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                var d = (org.erisia.stasis.DelverSuitItem) head.getItem();
                double given = 4 * (d.getEnergyMax(head) - d.getEnergy(head));
                var v = t.consoleState(p).v();
                c.check("console: the suit's charge after feeding", Math.abs(v.get(23) - (4 * d.getEnergyMax(head) - given)) < 1,
                    v.get(23) + " vs " + (4 * d.getEnergyMax(head) - given));
                c.check("the feed stopped as the tower started: the suit kept the rest", given > 4000 && given < 0.5 * 4 * d.getEnergyMax(head),
                    String.format("suit gave %.0f J", given));
                c.check("feeding: the suit gave its charge and the tower started", given > 4000
                        && t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, String.format("suit gave %.0f J, %s", given, t.state()));
                remove(h, p);
                t.setRemoved();
            };
        }, false, true));
        // Baughn: the shield shows the charge only while the store drains, averaged (no flicker at break-even)
        CASES.put("tower_shield_shows_drain", new Spec(120, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.6 * 4 / 3), tx);
                tx.commit();
            }
            double[] early = {-1};
            h.runAfterDelay(3, () -> early[0] = t.failing());
            return () -> {
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                c.check("just started: no dropout", early[0] < 0.05, "" + early[0]);
                c.check("no input: draining, and the shield shows it", t.draining() && t.failing() > 0.2 && t.failing() < 0.85,
                    "draining " + t.draining() + ", failing " + t.failing());
                t.setRemoved();   // take its field down (other tower tests look for an r 16 field)
            };
        }, false, true));
        // frozen textures (client): the still copies' names and the UV move onto them
        CASES.put("frozen_texture_math", new Spec(1, (h, c) -> () -> {
            var id = net.minecraft.resources.Identifier.withDefaultNamespace("block/lava_still");
            c.check("frozen id", org.erisia.stasis.FrozenTextures.frozenId(id).toString().equals("stasisdelvers:frozen/minecraft/block/lava_still"),
                org.erisia.stasis.FrozenTextures.frozenId(id).toString());
            long uv = org.erisia.stasis.FrozenTextures.packUV(0.25f, 0.75f);
            c.check("UV packing as UVPair (u high, v low)", uv == ((long) Float.floatToIntBits(0.25f) << 32 | (Float.floatToIntBits(0.75f) & 0xFFFFFFFFL))
                && org.erisia.stasis.FrozenTextures.unpackU(uv) == 0.25f && org.erisia.stasis.FrozenTextures.unpackV(uv) == 0.75f);
            // a quad corner a quarter into a sprite at (0.5..0.5625, 0.25..0.3125) lands a quarter into (0.125..0.1875, 0.0..0.0625)
            long in = org.erisia.stasis.FrozenTextures.packUV(0.515625f, 0.265625f);
            long out = org.erisia.stasis.FrozenTextures.remapUV(in, 0.5f, 0.25f, 0.5625f, 0.3125f, 0.125f, 0f, 0.1875f, 0.0625f);
            float u = org.erisia.stasis.FrozenTextures.unpackU(out), v = org.erisia.stasis.FrozenTextures.unpackV(out);
            c.check("UV remap keeps the place in the sprite", Math.abs(u - 0.140625f) < 1e-6 && Math.abs(v - 0.015625f) < 1e-6, u + "," + v);
            long corner = org.erisia.stasis.FrozenTextures.remapUV(org.erisia.stasis.FrozenTextures.packUV(0.5625f, 0.25f), 0.5f, 0.25f, 0.5625f, 0.3125f, 0.125f, 0f, 0.1875f, 0.0625f);
            c.check("corners map to corners", org.erisia.stasis.FrozenTextures.unpackU(corner) == 0.1875f && org.erisia.stasis.FrozenTextures.unpackV(corner) == 0f);
            Field a = new Field(1, 0, 0, 0, 10), b = new Field(2, 50, 0, 0, 10);
            var changed = Field.changedShapes(List.of(a, b), List.of(a.withFailing(0.5), b.withRadius(12), new Field(3, 0, 50, 0, 5)));
            c.check("re-mesh: shape changes and new fields count, failing doesn't", changed.size() == 3
                && changed.stream().noneMatch(f -> f.id() == 1), changed.toString());
        }, false));
        // frozen textures mesh per section where they can: a section said to be all stopped / all running must be
        for (boolean stretched : new boolean[]{false, true})
        CASES.put(stretched ? "section_state_matches_stretched" : "section_state_matches_blocks", new Spec(1, (h, c) -> {
            // centred on the middle of a chunk section (within the padding round the test, at most 8 blocks out), so one
            // whole section always lies inside: where the test sat in the section grid decided whether any did
            BlockPos sc = h.absolutePos(new BlockPos(3, 2, 4));
            Vec3 mid = h.relativeVec(new Vec3((sc.getX() & ~15) + 8, (sc.getY() & ~15) + 8, (sc.getZ() & ~15) + 8));
            Field f0 = field(h, c, mid, stretched ? 22 : 30, 1.0);
            if (stretched) FieldData.get(h.getLevel()).update(h.getLevel(), f0.id(), x -> x.withStretch(new Field.Stretch(1.5, 1.2, 1, 1.4)));
            Field f = FieldData.get(h.getLevel()).get(f0.id()).orElse(f0);
            return () -> {
                ServerLevel level = h.getLevel();
                int sx = (int) Math.floor(f.x()) >> 4, sy = (int) Math.floor(f.y()) >> 4, sz = (int) Math.floor(f.z()) >> 4;
                int[] n = new int[3];
                int wrong = 0;
                String first = "";
                for (int x = sx - 3; x <= sx + 3; x++)
                    for (int y = sy - 3; y <= sy + 3; y++)
                        for (int z = sz - 3; z <= sz + 3; z++) {
                            int st = Stasis.sectionState(level, x, y, z);
                            n[st]++;
                            if (st == Stasis.SECTION_MIXED) continue;
                            for (int bx = x << 4; bx < (x << 4) + 16; bx++)
                                for (int by = y << 4; by < (y << 4) + 16; by++)
                                    for (int bz = z << 4; bz < (z << 4) + 16; bz++)
                                        if ((Stasis.rateAtLand(level, bx, by, bz) > 0) != (st == Stasis.SECTION_RUNNING)) {
                                            if (wrong++ == 0) first = "section " + x + "," + y + "," + z + " state " + st + " block " + bx + "," + by + "," + bz;
                                        }
                        }
                c.check("whole-section answers agree with every block", wrong == 0, wrong + " blocks; first " + first);
                c.check("stopped, running and mixed sections all occur", n[0] > 0 && n[1] > 0 && n[2] > 0,
                    "stopped " + n[0] + " running " + n[1] + " mixed " + n[2]);
            };
        }, false, true));
        // Baughn: no two collapses alike; the outside still tends to go first
        CASES.put("collapse_differs_by_seed", new Spec(1, (h, c) -> () -> {
            Field a = new Field(1, 0.5, 0.5, 0.5, 20).withSeed(12345).withCollapse(0.25), b = a.withSeed(987654);   // (collapses end by 0.5)
            int differ = 0, n = 0, outerA = 0, outerN = 0, innerA = 0, innerN = 0;
            for (int x = -19; x <= 19; x += 2)
                for (int y = -19; y <= 19; y += 2)
                    for (int z = -19; z <= 19; z += 2) {
                        double d = Math.sqrt(x * x + y * y + z * z);
                        if (d > 18) continue;
                        boolean ia = a.containsBlock(x, y, z), ib = b.containsBlock(x, y, z);
                        n++;
                        if (ia != ib) differ++;
                        if (d > 13) { outerN++; if (!ia) outerA++; }
                        if (d < 6) { innerN++; if (!ia) innerA++; }
                    }
            c.check("two seeds stop different blocks (>15% differ)", differ > 0.15 * n, differ + " of " + n);
            c.check("outer blocks stop more often than inner ones", outerA / (double) outerN > innerA / (double) Math.max(1, innerN),
                outerA + "/" + outerN + " vs " + innerA + "/" + innerN);
        }, false));
        // rift strata (Strata): every shape is a pure function, makes rock and open space inside its bounds at a small and
        // a large radius, and nothing outside them; the weighted pick follows the config list
        CASES.put("strata_shapes", new Spec(1, (h, c) -> () -> {
            java.util.Random rng = new java.util.Random(7);
            for (float R : new float[]{12, 40})
                for (var shape : org.erisia.stasis.Strata.Shape.values()) {
                    var d = new org.erisia.stasis.StaticDeeps.Deep(1000, 100, -2000, R, 4242);
                    var b = org.erisia.stasis.Strata.bounds(shape, d);
                    int[] count = new int[6];
                    boolean pure = true;
                    for (int i = 0; i < 20000; i++) {
                        double a = rng.nextDouble() * 2 * Math.PI, r = Math.sqrt(rng.nextDouble()) * b.radius();
                        int x = (int) Math.floor(d.x() + r * Math.cos(a)), z = (int) Math.floor(d.z() + r * Math.sin(a));
                        int y = b.minY() + rng.nextInt(Math.max(1, b.maxY() - b.minY()));
                        int k = org.erisia.stasis.Strata.at(shape, d, x, y, z);
                        count[k]++;
                        pure &= k == org.erisia.stasis.Strata.at(shape, d, x, y, z);
                    }
                    String tag = shape.id() + " r" + (int) R;
                    c.check(tag + " deterministic", pure);
                    c.check(tag + " has rock", count[1] + count[4] + count[5] > 0, java.util.Arrays.toString(count));
                    c.check(tag + " has open space", count[2] + count[3] > 0, java.util.Arrays.toString(count));
                    int outside = 0;
                    for (int i = 0; i < 2000; i++) {
                        double a = rng.nextDouble() * 2 * Math.PI, r = b.radius() + 1 + rng.nextDouble() * 50;
                        int x = (int) Math.floor(d.x() + r * Math.cos(a)), z = (int) Math.floor(d.z() + r * Math.sin(a));
                        int y = b.minY() - 40 + rng.nextInt(b.maxY() - b.minY() + 80);
                        if (org.erisia.stasis.Strata.at(shape, d, x, y, z) != org.erisia.stasis.Strata.OUT) outside++;
                        int y2 = rng.nextBoolean() ? b.minY() - 1 - rng.nextInt(30) : b.maxY() + 1 + rng.nextInt(30);
                        if (org.erisia.stasis.Strata.at(shape, d, (int) d.x(), y2, (int) d.z()) != org.erisia.stasis.Strata.OUT) outside++;
                    }
                    c.check(tag + " nothing outside its bounds", outside == 0, outside + " hits");
                }
            try {
                org.erisia.stasis.Strata.setWeights(java.util.List.of("pods:1"));
                boolean all = true;
                for (int i = 0; i < 200; i++)
                    all &= org.erisia.stasis.Strata.shapeOf(new org.erisia.stasis.StaticDeeps.Deep(0, 0, 0, 30, i * 7919)) == org.erisia.stasis.Strata.Shape.PODS;
                c.check("a one-entry list forces that shape", all);
                org.erisia.stasis.Strata.setWeights(java.util.List.of("saddle:1", "staircase:1", "splash:1", "pods:1"));
                int[] n = new int[4];
                for (int i = 0; i < 4000; i++) n[org.erisia.stasis.Strata.shapeOf(new org.erisia.stasis.StaticDeeps.Deep(0, 0, 0, 30, i * 7919 & 0xFFFFFF)).ordinal()]++;
                boolean even = true;
                for (int v : n) even &= v > 800 && v < 1200;
                c.check("equal weights pick about evenly", even, java.util.Arrays.toString(n));
            } finally {
                org.erisia.stasis.Strata.setWeights(java.util.List.of("saddle:1", "staircase:1", "splash:1", "pods:1"));
            }
        }, false));
        // strata weather (Pockets): the cycle's shares, a 20 s violet warning before every rift, untilNext and exposure
        // agree with a brute-force walk, and the mask is the strata's cells
        CASES.put("strata_pockets", new Spec(1, (h, c) -> () -> {
            double[] share = new double[4];
            int samples = 0;
            java.util.Random rng = new java.util.Random(11);
            for (int i = 0; i < 200000; i++) {
                var w = org.erisia.stasis.Pockets.weather(4242, rng.nextInt(200) - 100, rng.nextInt(20), rng.nextInt(200) - 100, rng.nextDouble() * 3.0e6);
                share[w.state().ordinal()]++;
                samples++;
            }
            for (int i = 0; i < 4; i++) share[i] /= samples;
            String sh = String.format("clear %.3f mist %.3f violet %.3f rift %.3f", share[0], share[1], share[2], share[3]);
            c.check("clear ~25%", Math.abs(share[0] - 0.25) < 0.01, sh);
            c.check("rift ~15%", Math.abs(share[3] - 0.15) < 0.015, sh);
            c.check("mist ~58%", share[1] > 0.54 && share[1] < 0.62, sh);
            boolean det = org.erisia.stasis.Pockets.weather(77, 3, 4, 5, 123456.7).equals(org.erisia.stasis.Pockets.weather(77, 3, 4, 5, 123456.7));
            c.check("deterministic", det);
            // walk a few pockets second by second over many cycles
            int rifts = 0, badWarn = 0, badUntil = 0;
            double expoErr = 0;
            for (int k = 0; k < 6; k++) {
                int px = 10 * k - 7, py = k, pz = 3 - k;
                double t0 = 5.0e6 + k * 777, grey = 0;
                var prev = org.erisia.stasis.Pockets.weather(99, px, py, pz, t0);
                double violetSince = -1;
                for (int s = 1; s <= 30000; s++) {
                    double t = t0 + s;
                    var w = org.erisia.stasis.Pockets.weather(99, px, py, pz, t);
                    if (prev.state() != org.erisia.stasis.Pockets.State.CLEAR) grey += 1;
                    if (w.state() == org.erisia.stasis.Pockets.State.VIOLET && prev.state() != w.state()) violetSince = t;
                    if (w.state() == org.erisia.stasis.Pockets.State.RIFT && prev.state() != w.state()) {
                        rifts++;
                        if (prev.state() != org.erisia.stasis.Pockets.State.VIOLET || Math.abs(t - violetSince - 20) > 1.01) badWarn++;
                    }
                    if (prev.state() == w.state() && Math.abs(prev.untilNext() - 1 - w.untilNext()) > 1e-6) badUntil++;
                    prev = w;
                }
                double e = org.erisia.stasis.Pockets.exposure(99, px, py, pz, t0, t0 + 30000);
                expoErr = Math.max(expoErr, Math.abs(e - grey));
            }
            c.check("rifts seen", rifts > 50, String.valueOf(rifts));
            c.check("every rift comes after 20 s of violet", badWarn == 0, badWarn + " of " + rifts);
            c.check("untilNext counts down", badUntil == 0, String.valueOf(badUntil));
            c.check("exposure matches the walk", expoErr <= 6, String.format("%.1f s", expoErr));
            // the mask: strata blocks are masked; far outside the bounds nothing is
            var d = new org.erisia.stasis.StaticDeeps.Deep(1000, 100, -2000, 40, 4242);
            var b = org.erisia.stasis.Strata.bounds(d);
            int hits = 0, missed = 0, outside = 0;
            for (int i = 0; i < 20000; i++) {
                double a = rng.nextDouble() * 2 * Math.PI, r = Math.sqrt(rng.nextDouble()) * b.radius();
                int x = (int) Math.floor(d.x() + r * Math.cos(a)), z = (int) Math.floor(d.z() + r * Math.sin(a));
                int y = b.minY() + rng.nextInt(b.maxY() - b.minY());
                if (!org.erisia.stasis.Pockets.open(org.erisia.stasis.Strata.at(d, x, y, z))) continue;
                hits++;
                int cx = Math.floorDiv(x, 4) * 4, cy = Math.floorDiv(y, 4) * 4, cz = Math.floorDiv(z, 4) * 4;
                // a strata block inside a cell is not always a corner, so check that most cells with strata are masked
                if (!org.erisia.stasis.Pockets.masked(d, cx, cy, cz)) missed++;
            }
            for (int i = 0; i < 2000; i++) {
                double a = rng.nextDouble() * 2 * Math.PI, r = b.radius() + 8 + rng.nextDouble() * 50;
                if (org.erisia.stasis.Pockets.masked(d, (int) Math.floor(d.x() + r * Math.cos(a)) & ~3, b.minY() + rng.nextInt(b.maxY() - b.minY()) & ~3,
                    (int) Math.floor(d.z() + r * Math.sin(a)) & ~3)) outside++;
            }
            c.check("strata cavity cells are masked", hits > 30 && missed < hits / 10, missed + " of " + hits + " missed");
            c.check("nothing masked outside the bounds", outside == 0, String.valueOf(outside));
        }, false));
        // a rift pocket (forced) freezes even a stasis-armoured player outside a field (after its hold); a field holds it; mist drains
        // a Delver suit at x2
        CASES.put("strata_rift_pocket", new Spec(200, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.RIFT, 1, 100));
            ServerPlayer out = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true), in = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            for (ServerPlayer p : new ServerPlayer[]{out, in})
                wear(p, true, org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                    org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            return () -> {
                org.erisia.stasis.Pockets.TEST.remove(box);
                c.check("a rift pocket: stasis armour holds out 8 s, then freezes", !out.isAlive());
                c.check("inside a field the rift pocket is held", in.isAlive() && Freezing.ticks(in) == 0, "ticks " + Freezing.ticks(in));
                remove(h, out);
                remove(h, in);
            };
        }));
        // a rift capacitor (λ-Nero) takes the mist's surcharge on the suit and a Delver suit's slow freeze there
        CASES.put("capacitor_takes_mist", new Spec(130, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 1000));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack cap = new ItemStack(org.erisia.stasis.StasisRegistry.RIFT_CAPACITOR.get());
            var ci = (org.erisia.stasis.CapacitorItem) cap.getItem();
            ci.setEnergy(cap, ci.getEnergyMax(cap));
            p.getInventory().add(cap);
            double capFull = ci.getEnergyMax(cap);
            return () -> {
                org.erisia.stasis.Pockets.TEST.remove(box);
                var head = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                double e = ((org.erisia.stasis.DelverSuitItem) head.getItem()).getEnergy(head);
                double full = org.erisia.stasis.StasisRegistry.DELVER_HELMET.get().getEnergyMax(head);
                ItemStack held = ItemStack.EMPTY;
                for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                    if (p.getInventory().getItem(i).getItem() instanceof org.erisia.stasis.CapacitorItem) held = p.getInventory().getItem(i);
                double left = held.isEmpty() ? 0 : ci.getEnergy(held);
                c.check("with a capacitor the Delver suit doesn't freeze in mist", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                c.check("and drains only at the plain rate (10 W)", e > full - 10 * 135 / 20.0 - 1, String.format("%.1f J of %.0f", e, full));
                c.check("the capacitor took it", left < capFull - 1000, String.format("%.0f of %.0f J", left, capFull));
                remove(h, p);
            };
        }, false, true));
        // the battery belt (Baughn 2026-10-27): its pockets, as an EA item battery, feeding a suit, a capacitor in it
        CASES.put("battery_belt_pockets_and_charge", new Spec(5, (h, c) -> {
            var beltItem = mods.eln.registry.ElnRegistry.BATTERY_BELT.get();
            ItemStack belt = new ItemStack(beltItem);
            ItemStack bat = new ItemStack(mods.eln.Eln.itemsByName.get("Portable Battery"));
            ItemStack cap = new ItemStack(org.erisia.stasis.StasisRegistry.RIFT_CAPACITOR.get());
            var bb = (mods.eln.item.electricalinterface.IItemEnergyBattery) mods.eln.misc.Utils.getItemObject(bat);
            var cb = (org.erisia.stasis.CapacitorItem) cap.getItem();
            bb.setEnergy(bat, 0);
            cb.setEnergy(cap, cb.getEnergyMax(cap) / 2);
            boolean accepts = mods.eln.item.belt.BatteryBeltItem.accepts(bat) && mods.eln.item.belt.BatteryBeltItem.accepts(cap)
                && !mods.eln.item.belt.BatteryBeltItem.accepts(new ItemStack(Items.DIRT)) && !mods.eln.item.belt.BatteryBeltItem.accepts(belt.copy())
                && !mods.eln.item.belt.BatteryBeltItem.accepts(new ItemStack(org.erisia.stasis.StasisRegistry.DELVER_CHEST.get()));
            mods.eln.item.belt.BatteryBeltItem.setContents(belt, java.util.List.of(bat, cap, ItemStack.EMPTY, ItemStack.EMPTY));
            double max = beltItem.getEnergyMax(belt), before = beltItem.getEnergy(belt);
            beltItem.setEnergy(belt, max);   // (an EA charger filling it)
            var full = mods.eln.item.belt.BatteryBeltItem.contents(belt);
            boolean charged = Math.abs(bb.getEnergy(full.get(0)) - bb.getEnergyMax(full.get(0))) < 1 && Math.abs(cb.getEnergy(full.get(1)) - cb.getEnergyMax(full.get(1))) < 1;
            beltItem.setEnergy(belt, beltItem.getEnergy(belt) - 1000);   // (something drawing on it)
            var drawn = mods.eln.item.belt.BatteryBeltItem.contents(belt);
            boolean fromBattery = Math.abs(cb.getEnergy(drawn.get(1)) - cb.getEnergyMax(drawn.get(1))) < 1 && bb.getEnergy(drawn.get(0)) < bb.getEnergyMax(drawn.get(0)) - 999;
            // (the belt moved to EA: a belt saved as ours loads as EA's)
            boolean alias = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", "battery_belt")) == beltItem;
            return () -> {
                c.check("stasisdelvers:battery_belt is EA's belt now (alias)", alias);
                c.check("the belt takes EA portable batteries and rift capacitors, nothing else", accepts);
                c.check("charged as an EA item battery, it fills its battery and vents its capacitor", charged, before + " -> " + max);
                c.check("drawn on, it gives from its battery, never its capacitor", fromBattery);
            };
        }, true));
        CASES.put("battery_belt_feeds_the_suit", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(p, false, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack belt = new ItemStack(mods.eln.registry.ElnRegistry.BATTERY_BELT.get());
            ItemStack bat = new ItemStack(mods.eln.Eln.itemsByName.get("Portable Battery"));
            var bb = (mods.eln.item.electricalinterface.IItemEnergyBattery) mods.eln.misc.Utils.getItemObject(bat);
            bb.setEnergy(bat, bb.getEnergyMax(bat));
            double batFull = bb.getEnergyMax(bat);
            mods.eln.item.belt.BatteryBeltItem.setContents(belt, java.util.List.of(bat, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
            mods.eln.item.belt.BatteryBeltItem.TEST_WORN.put(p.getUUID(), belt);
            // and one carried as well
            ItemStack loose = belt.copy();
            p.getInventory().add(loose);
            return () -> {
                mods.eln.item.belt.BatteryBeltItem.TEST_WORN.remove(p.getUUID());
                var head = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                double e = ((org.erisia.stasis.DelverSuitItem) head.getItem()).getEnergy(head);
                double left = bb.getEnergy(mods.eln.item.belt.BatteryBeltItem.contents(belt).get(0));
                ItemStack carried = ItemStack.EMPTY;
                for (int i = 0; i < p.getInventory().getContainerSize(); i++)
                    if (p.getInventory().getItem(i).getItem() instanceof mods.eln.item.belt.BatteryBeltItem) carried = p.getInventory().getItem(i);
                double looseLeft = carried.isEmpty() ? -1 : bb.getEnergy(mods.eln.item.belt.BatteryBeltItem.contents(carried).get(0));
                c.check("a worn belt's battery charges the suit", e > 0 && left < batFull - 1, String.format("suit %.0f J, belt battery %.0f of %.0f", e, left, batFull));
                // every piece at once (AdventurAgent: with EA's item energy in charge, one piece at a time)
                double lo = Double.MAX_VALUE, hi = 0;
                for (var slot : new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
                    net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET}) {
                    var st = p.getItemBySlot(slot);
                    double pe = ((org.erisia.stasis.DelverSuitItem) st.getItem()).getEnergy(st);
                    lo = Math.min(lo, pe);
                    hi = Math.max(hi, pe);
                }
                c.check("the suit's pieces charge together", lo > 0 && lo > 0.8 * hi, String.format("%.0f-%.0f J", lo, hi));
                // (since the belt is EA's, EA's item energy treats a carried belt as a battery pack, as a carried Portable
                // Battery: it may feed the suit too; only check it stays sane)
                c.check("a carried belt is a battery pack: sane", looseLeft >= 0 && looseLeft <= batFull + 1, String.format("%.0f", looseLeft));
                remove(h, p);
            };
        }, true));
        CASES.put("battery_belt_capacitor_takes_mist", new Spec(130, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 1000));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack cap = new ItemStack(org.erisia.stasis.StasisRegistry.RIFT_CAPACITOR.get());
            var ci = (org.erisia.stasis.CapacitorItem) cap.getItem();
            ci.setEnergy(cap, ci.getEnergyMax(cap));
            double capFull = ci.getEnergyMax(cap);
            ItemStack belt = new ItemStack(mods.eln.registry.ElnRegistry.BATTERY_BELT.get());
            mods.eln.item.belt.BatteryBeltItem.setContents(belt, java.util.List.of(cap, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
            mods.eln.item.belt.BatteryBeltItem.TEST_WORN.put(p.getUUID(), belt);
            return () -> {
                org.erisia.stasis.Pockets.TEST.remove(box);
                mods.eln.item.belt.BatteryBeltItem.TEST_WORN.remove(p.getUUID());
                var head = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                double e = ((org.erisia.stasis.DelverSuitItem) head.getItem()).getEnergy(head);
                double full = org.erisia.stasis.StasisRegistry.DELVER_HELMET.get().getEnergyMax(head);
                double left = ci.getEnergy(mods.eln.item.belt.BatteryBeltItem.contents(belt).get(0));
                c.check("with a capacitor in the worn belt the Delver suit doesn't freeze in mist", p.isAlive() && Freezing.ticks(p) == 0, "ticks " + Freezing.ticks(p));
                c.check("and drains only at the plain rate", e > full - 10 * 135 / 20.0 - 1, String.format("%.1f J of %.0f", e, full));
                c.check("the belt's capacitor took it", left < capFull - 1000, String.format("%.0f of %.0f J", left, capFull));
                remove(h, p);
            };
        }, false, true));
        CASES.put("strata_mist_pocket", new Spec(130, (h, c) -> {
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 1000));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            return () -> {
                org.erisia.stasis.Pockets.TEST.remove(box);
                double e = ((org.erisia.stasis.DelverSuitItem) p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).getItem())
                    .getEnergy(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD));
                c.check("in a mist pocket the Delver suit freezes slowly", p.isAlive() && Freezing.ticks(p) > 0, "ticks " + Freezing.ticks(p));
                double full = org.erisia.stasis.StasisRegistry.DELVER_HELMET.get().getEnergyMax(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD));
                c.check("and drains x2 (20 W per piece)", e < full - 10 * 135 / 20.0 - 1, String.format("%.1f J", e));
                remove(h, p);
            };
        }));
        // rift crystals grow from the strata weather (Crystals): a chunk's first sweep keeps generated buds; an unloaded
        // gap is bridged by the closed form; a mined bud starts over; a field stops growth
        for (boolean inField : new boolean[]{false, true})
            CASES.put(inField ? "rift_crystals_no_growth_in_field" : "rift_crystals_grow", new Spec(1, (h, c) -> () -> {
                var level = h.getLevel();
                BlockPos bud0 = h.absolutePos(inField ? new BlockPos(3, 3, 4) : new BlockPos(12, 3, 4));
                var box = new AABB(bud0).inflate(3);
                org.erisia.stasis.Pockets.TEST_STRATA.put(box, 4242);
                try {
                    level.setBlockAndUpdate(bud0, org.erisia.stasis.StasisRegistry.BUDDING_RIFT_CRYSTAL.get().defaultBlockState());
                    for (var dir : net.minecraft.core.Direction.values()) level.setBlockAndUpdate(bud0.relative(dir), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    BlockPos gen = bud0.relative(net.minecraft.core.Direction.EAST);
                    level.setBlockAndUpdate(gen, org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_MEDIUM.get().defaultBlockState()
                        .setValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING, net.minecraft.core.Direction.EAST));
                    // (the buds may lie in a neighbouring chunk: sweep all around)
                    var cp0 = net.minecraft.world.level.ChunkPos.containing(bud0);
                    java.util.List<net.minecraft.world.level.ChunkPos> cps = new java.util.ArrayList<>();
                    for (int ddx = -1; ddx <= 1; ddx++)
                        for (int ddz = -1; ddz <= 1; ddz++) cps.add(new net.minecraft.world.level.ChunkPos(cp0.x() + ddx, cp0.z() + ddz));
                    Runnable sweepAll = () -> cps.forEach(k -> org.erisia.stasis.Crystals.sweep(level, k));
                    cps.forEach(k -> org.erisia.stasis.Crystals.testForget(level, k));
                    org.erisia.stasis.Crystals.FACE_SHARE = 1f;
                    try {
                        sweepAll.run();
                    } finally {
                        org.erisia.stasis.Crystals.FACE_SHARE = 0.6f;
                    }
                    int stage = org.erisia.stasis.StasisConfig.crystalStageSeconds;
                    c.check("a generated bud keeps its stage", level.getBlockState(gen).is(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_MEDIUM.get())
                        && org.erisia.stasis.Crystals.testExposure(level, gen, 0) == 2.0 * stage, String.valueOf(org.erisia.stasis.Crystals.testExposure(level, gen, 0)));
                    BlockPos face = null;
                    net.minecraft.core.Direction fd = null;
                    for (var dir : net.minecraft.core.Direction.values())
                        if (dir != net.minecraft.core.Direction.EAST && !Double.isNaN(org.erisia.stasis.Crystals.testExposure(level, bud0.relative(dir), 0))) {
                            face = bud0.relative(dir);
                            fd = dir;
                            break;
                        }
                    c.check("an open face can grow a bud", face != null);
                    if (face == null) return;
                    double t = org.erisia.stasis.Deeps.time(level);
                    org.erisia.stasis.Crystals.testExposure(level, face, 10000);
                    sweepAll.run();
                    double e = org.erisia.stasis.Crystals.testExposure(level, face, 0);
                    int px = Math.floorDiv(face.getX(), 12), py = Math.floorDiv(face.getY(), 12), pz = Math.floorDiv(face.getZ(), 12);
                    double want = org.erisia.stasis.Pockets.exposure(4242, px, py, pz, t - 10000, t);
                    if (inField) {
                        c.check("in a field: no growth", e == 0 && level.getBlockState(face).isAir(), String.format("%.1f s", e));
                        return;
                    }
                    c.check("the gap is bridged by the closed form", Math.abs(e - want) < 2 && want > 5000, String.format("%.1f vs %.1f", e, want));
                    var st = level.getBlockState(face);
                    c.check("it grew to a cluster facing out", st.is(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get())
                        && st.getValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING) == fd, st.toString());
                    level.setBlockAndUpdate(face, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    sweepAll.run();
                    c.check("mined: it starts over", org.erisia.stasis.Crystals.testExposure(level, face, 0) < 5 && level.getBlockState(face).isAir());
                    // a bud owed a cluster whose budding block is gone grows nothing on the air (ErisiAgent: floating clusters)
                    org.erisia.stasis.Crystals.testExposure(level, face, 10000);
                    level.setBlockAndUpdate(bud0, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                    sweepAll.run();
                    c.check("the budding block gone: its buds are forgotten", Double.isNaN(org.erisia.stasis.Crystals.testExposure(level, gen, 0)));
                    c.check("the budding block gone: nothing grows on the air", level.getBlockState(face).isAir(), level.getBlockState(face).toString());
                } finally {
                    org.erisia.stasis.Pockets.TEST_STRATA.remove(box);
                }
            }, inField));
        // a bud owed a stage beside a chunk that isn't loaded waits (#671: its shape updates loaded the partial chunk there,
        // generating it), and grows, telling the block beside it, once that chunk is loaded
        CASES.put("rift_crystals_wait_for_the_next_chunk", new Spec(1, (h, c) -> () -> rim(h, 60, (level, ex, fz, y) -> {
            var src = level.getChunkSource();
            BlockPos bud = new BlockPos((ex << 4) + 15, y, (fz << 4) + 8), base = bud.below(), beside = bud.east();
            var box = new AABB(bud).inflate(3);
            var cp = net.minecraft.world.level.ChunkPos.containing(bud);
            org.erisia.stasis.Pockets.TEST_STRATA.put(box, 4242);
            try {
                level.setBlock(base, org.erisia.stasis.StasisRegistry.BUDDING_RIFT_CRYSTAL.get().defaultBlockState(), QUIET);
                level.setBlock(bud, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), QUIET);
                org.erisia.stasis.Crystals.testForget(level, cp);
                org.erisia.stasis.Crystals.FACE_SHARE = 1f;
                try {
                    org.erisia.stasis.Crystals.sweep(level, cp);
                } finally {
                    org.erisia.stasis.Crystals.FACE_SHARE = 0.6f;
                }
                c.check("the bud on the chunk's edge is registered", org.erisia.stasis.Crystals.testExposure(level, bud, 10000) == 0);
                c.check("the next chunk isn't loaded", src.getChunkNow(ex + 1, fz) == null && !src.hasChunk(ex + 1, fz));
                org.erisia.stasis.Crystals.sweep(level, cp);
                c.check("the sweep didn't load the next chunk", src.getChunkNow(ex + 1, fz) == null && !src.hasChunk(ex + 1, fz));
                double e = org.erisia.stasis.Crystals.testExposure(level, bud, 0);
                c.check("its exposure counts while it waits", e > 5000 && level.getBlockState(bud).isAir(), e + " s, " + level.getBlockState(bud));
                level.getChunk(ex + 1, fz);
                level.setBlock(beside, net.minecraft.world.level.block.Blocks.OBSERVER.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.ObserverBlock.FACING, net.minecraft.core.Direction.WEST), QUIET);
                c.check("the observer beside it is idle", !level.getBlockTicks().hasScheduledTick(beside, net.minecraft.world.level.block.Blocks.OBSERVER));
                org.erisia.stasis.Crystals.sweep(level, cp);
                c.check("with the next chunk loaded it grows to a cluster", level.getBlockState(bud).is(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get()),
                    level.getBlockState(bud).toString());
                c.check("the observer beside it saw it grow", level.getBlockTicks().hasScheduledTick(beside, net.minecraft.world.level.block.Blocks.OBSERVER));
            } finally {
                org.erisia.stasis.Pockets.TEST_STRATA.remove(box);
                clear(level, beside, bud, base);
                org.erisia.stasis.Crystals.testForget(level, cp);
            }
        }), false));
        // a budding block at its chunk's edge: the bud on the face lying in the next chunk is registered once that is loaded
        // (the chunk's only stamping skipped it for good), and only once
        CASES.put("rift_crystals_next_door_faces", new Spec(1, (h, c) -> () -> rim(h, 90, (level, ex, fz, y) -> {
            var src = level.getChunkSource();
            BlockPos base = new BlockPos((ex << 4) + 15, y, (fz << 4) + 8), next = base.east(), inside = base.west();
            var cp = net.minecraft.world.level.ChunkPos.containing(base);
            var box = new AABB(base).inflate(3);
            org.erisia.stasis.Pockets.TEST_STRATA.put(box, 4242);
            org.erisia.stasis.Crystals.FACE_SHARE = 1f;
            try {
                level.setBlock(inside, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), QUIET);
                level.setBlock(base, org.erisia.stasis.StasisRegistry.BUDDING_RIFT_CRYSTAL.get().defaultBlockState(), QUIET);
                org.erisia.stasis.Crystals.testForget(level, cp);
                org.erisia.stasis.Crystals.sweep(level, cp);
                c.check("the face inside the chunk is registered", org.erisia.stasis.Crystals.testExposure(level, inside, 0) == 0);
                c.check("the next chunk isn't loaded by it", src.getChunkNow(ex + 1, fz) == null && !src.hasChunk(ex + 1, fz));
                level.getChunk(ex + 1, fz);
                level.setBlock(next, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), QUIET);
                org.erisia.stasis.Crystals.sweep(level, cp);
                double e = org.erisia.stasis.Crystals.testExposure(level, next, 10000);
                c.check("with the next chunk loaded, the face there is registered", e == 0, e + " s");
                org.erisia.stasis.Crystals.sweep(level, cp);   // (would start it over if it stamped again)
                org.erisia.stasis.Crystals.sweep(level, net.minecraft.world.level.ChunkPos.containing(next));
                e = org.erisia.stasis.Crystals.testExposure(level, next, 0);
                c.check("it grows like any other", e > 5000, e + " s");
                c.check("and to a cluster", level.getBlockState(next).is(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get()), level.getBlockState(next).toString());
            } finally {
                org.erisia.stasis.Crystals.FACE_SHARE = 0.6f;
                org.erisia.stasis.Pockets.TEST_STRATA.remove(box);
                clear(level, next, inside, base);
                org.erisia.stasis.Crystals.testForget(level, cp);
                org.erisia.stasis.Crystals.testForget(level, net.minecraft.world.level.ChunkPos.containing(next));
            }
        }), false));
        // a sweep beside a chunk still being generated doesn't wait for it (hasChunkAt is true of it already, and reading a
        // block there held the server until it was done)
        CASES.put("rift_crystals_dont_wait_for_generation", new Spec(40, (h, c) -> {
            var level = h.getLevel();
            var src = level.getChunkSource();
            var at = net.minecraft.world.level.ChunkPos.containing(h.absolutePos(BlockPos.ZERO));
            int az = at.z() + 60, y = h.absolutePos(BlockPos.ZERO).getY() + 20;
            int[] beside = {0, 0};   // (the chunk asked for, and how many were)
            boolean[] seen = {false};
            h.onEachTick(() -> {
                if (seen[0]) return;
                int bx = beside[0];
                if (beside[1] == 0 || !src.hasChunk(bx, az) || src.getChunkNow(bx, az) != null || src.getChunkNow(bx - 1, az) == null) {
                    // (not caught between: another test that loads chunks this tick may have had it finished; the next one,
                    // asked for without waiting, as when a player comes near)
                    bx = beside[0] = at.x() + 220 + 8 * beside[1]++;
                    for (int x = bx - 1; x <= bx; x++) {
                        src.addTicketWithRadius(net.minecraft.server.level.TicketType.PORTAL, new net.minecraft.world.level.ChunkPos(x, az), 0);
                        if (x < bx) level.getChunk(x, az);
                    }
                    return;
                }
                seen[0] = true;
                BlockPos base = new BlockPos((bx << 4) - 1, y, (az << 4) + 8), bud = base.above(4);
                // (nor does asking whether weather's height band covers a block in it)
                org.erisia.stasis.Deeps.inBand(level, (bx << 4) + 8, y, (az << 4) + 8);
                c.check("the weather's height band didn't wait for it", src.getChunkNow(bx, az) == null && !Stasis.loaded(level, bx << 4, az << 4));
                var cp = net.minecraft.world.level.ChunkPos.containing(base);
                try {
                    level.setBlock(base, org.erisia.stasis.StasisRegistry.BUDDING_RIFT_CRYSTAL.get().defaultBlockState(), QUIET);
                    org.erisia.stasis.Crystals.testForget(level, cp);
                    org.erisia.stasis.Crystals.sweep(level, cp);
                    c.check("the first sweep didn't wait for the chunk beside", src.getChunkNow(bx, az) == null);
                } finally {
                    clear(level, base);
                    org.erisia.stasis.Crystals.testForget(level, cp);
                }
                try {
                    org.erisia.stasis.Crystals.sweep(level, cp);
                    org.erisia.stasis.Crystals.testRegister(level, bud, net.minecraft.core.Direction.WEST);
                    org.erisia.stasis.Crystals.sweep(level, cp);
                    c.check("nor for a bud whose budding block lies there, which is kept", src.getChunkNow(bx, az) == null
                        && org.erisia.stasis.Crystals.testExposure(level, bud, 0) == 0);
                } finally {
                    org.erisia.stasis.Crystals.testForget(level, cp);
                }
            });
            return () -> c.check("a chunk was seen while it was being generated", seen[0], beside[1] + " asked for");
        }, false));
        // the storm over, a crystal beside a chunk that isn't loaded stays, recorded, until it is, then goes
        CASES.put("storm_crystals_evaporate_with_the_next_chunk", new Spec(1, (h, c) -> () -> rim(h, 150, (level, ex, fz, y) -> {
            var src = level.getChunkSource();
            BlockPos at = new BlockPos((ex << 4) + 15, y, (fz << 4) + 8);
            try {
                level.setBlock(at.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), QUIET);
                level.setBlock(at, org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get().defaultBlockState(), QUIET);
                org.erisia.stasis.StormCrystals.testRecord(level, at);
                org.erisia.stasis.StormCrystals.testSweep(level);
                c.check("the next chunk isn't loaded by it", src.getChunkNow(ex + 1, fz) == null && !src.hasChunk(ex + 1, fz));
                c.check("the crystal waits, still recorded", !level.getBlockState(at).isAir() && org.erisia.stasis.StormCrystals.testRecorded(level, at));
                level.getChunk(ex + 1, fz);
                org.erisia.stasis.StormCrystals.testSweep(level);
                c.check("with the next chunk loaded it goes", level.getBlockState(at).isAir() && !org.erisia.stasis.StormCrystals.testRecorded(level, at),
                    level.getBlockState(at).toString());
            } finally {
                clear(level, at, at.below());
            }
        }), false));
        // a storm's formation reaching a chunk that isn't loaded waits for it, then comes whole
        CASES.put("storm_crystals_form_with_the_next_chunk", new Spec(1, (h, c) -> () -> rim(h, 180, (level, ex, fz, y) -> {
            var src = level.getChunkSource();
            int cx = Math.floorDiv(ex << 4, 32), cz = Math.floorDiv(fz << 4, 32), seed = 1;
            int[] s = null;
            // (a deep seed that puts the cell's spot in this chunk's last column but one, away from its other sides)
            for (; seed < 200000; seed++) {
                s = org.erisia.stasis.StormCrystals.testSpot(seed, cx, cz);
                if (s != null && s[0] == (ex << 4) + 14 && s[1] >> 4 == fz && (s[1] & 15) >= 4 && (s[1] & 15) <= 11) break;
                s = null;
            }
            c.check("a spot by the edge", s != null);
            if (s == null) return;
            int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, s[0], s[1]);
            BlockPos at = new BlockPos(s[0], top + 1, s[1]);
            var box = new AABB(at).inflate(8, 60, 8);
            org.erisia.stasis.Storms.TEST.put(box, 2);
            try {
                level.setBlock(at.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), QUIET);
                org.erisia.stasis.StormCrystals.testFormation(level, seed, cx, cz);
                c.check("the next chunk isn't loaded by it", src.getChunkNow(ex + 1, fz) == null && !src.hasChunk(ex + 1, fz));
                c.check("nothing stands there yet", level.getBlockState(at).isAir() && !org.erisia.stasis.StormCrystals.testRecorded(level, at));
                level.getChunk(ex + 1, fz);
                org.erisia.stasis.StormCrystals.testFormation(level, seed, cx, cz);
                c.check("with the next chunk loaded the formation comes", level.getBlockState(at).is(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get())
                    && org.erisia.stasis.StormCrystals.testRecorded(level, at), level.getBlockState(at).toString());
            } finally {
                org.erisia.stasis.Storms.TEST.remove(box);
                org.erisia.stasis.StormCrystals.testSweep(level);
                clear(level, at, at.below());
            }
        }), false));
        // grades: a cluster broken in a violet pocket gives charged shards, otherwise shards; small buds give dust; with
        // silk touch every crystal drops itself (in a violet pocket too), the budding block nothing
        CASES.put("rift_crystal_grades", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            var pos = h.absolutePos(new net.minecraft.core.BlockPos(12, 2, 4));
            var box = new AABB(pos).inflate(1);
            var tool = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
            var cluster = org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get().defaultBlockState();
            try {
                int charged = 0, plain = 0;
                org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.VIOLET, 0.8f, 10));
                for (var st : net.minecraft.world.level.block.Block.getDrops(cluster, level, pos, null, null, tool)) {
                    if (st.is(org.erisia.stasis.StasisRegistry.CHARGED_RIFT_SHARD.get())) charged += st.getCount();
                    if (st.is(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get())) plain += st.getCount();
                }
                c.check("violet: charged shards", charged >= 2 && plain == 0, charged + "/" + plain);
                org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 10));
                charged = plain = 0;
                for (var st : net.minecraft.world.level.block.Block.getDrops(cluster, level, pos, null, null, tool)) {
                    if (st.is(org.erisia.stasis.StasisRegistry.CHARGED_RIFT_SHARD.get())) charged += st.getCount();
                    if (st.is(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get())) plain += st.getCount();
                }
                c.check("mist: plain shards", charged == 0 && plain >= 2, charged + "/" + plain);
                int dust = 0;
                for (var st : net.minecraft.world.level.block.Block.getDrops(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_SMALL.get().defaultBlockState(), level, pos, null, null, tool))
                    if (st.is(org.erisia.stasis.StasisRegistry.RIFT_DUST.get())) dust += st.getCount();
                c.check("a small bud gives dust", dust == 1, String.valueOf(dust));
                // silk touch: every bud and the cluster drop themselves, as amethyst does; the budding block nothing (nero
                // 1579984039002251315: the trainmod recipes take #stasisdelvers:rift_crystals, which nothing gave)
                var silk = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
                silk.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH), 1);
                for (var b : java.util.List.of(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_SMALL, org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_MEDIUM,
                    org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_LARGE, org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER)) {
                    var drops = net.minecraft.world.level.block.Block.getDrops(b.get().defaultBlockState(), level, pos, null, null, silk);
                    c.check("silk touch: " + b.getId().getPath() + " drops itself", drops.size() == 1 && drops.get(0).is(b.get().asItem()) && drops.get(0).getCount() == 1,
                        drops.toString());
                }
                org.erisia.stasis.Pockets.TEST.put(box, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.VIOLET, 0.8f, 10));
                var violetSilk = net.minecraft.world.level.block.Block.getDrops(cluster, level, pos, null, null, silk);
                c.check("silk touch in a violet pocket: the cluster still drops itself", violetSilk.size() == 1
                    && violetSilk.get(0).is(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get().asItem()), violetSilk.toString());
                var budding = net.minecraft.world.level.block.Block.getDrops(org.erisia.stasis.StasisRegistry.BUDDING_RIFT_CRYSTAL.get().defaultBlockState(), level, pos, null, null, silk);
                c.check("silk touch: the budding block drops nothing (as budding amethyst)", budding.isEmpty(), budding.toString());
            } finally {
                org.erisia.stasis.Pockets.TEST.remove(box);
            }
        }, false));
        // upwellings: every rift breathes out puffs (drifting deeps) that ride the wind from its hole, grow and fade
        CASES.put("rift_upwellings", new Spec(1, (h, c) -> () -> {
            int seed = 777;
            org.erisia.stasis.StaticDeeps.Deep sd = null;
            for (int i = -4; i < 4 && sd == null; i++)
                for (int k = -4; k < 4 && sd == null; k++) {
                    var d = org.erisia.stasis.StaticDeeps.cell(i, 0, k, seed);
                    if (d != null && d.y() > 0) sd = d;
                }
            c.check("a rift to test", sd != null);
            if (sd == null) return;
            int seen = 0, moved = 0, felt = 0;
            double t0 = 2.0e6;
            for (int s = 0; s < 3600; s += 30) {
                double t = t0 + s;
                var a = org.erisia.stasis.Deeps.near(sd.x(), sd.z(), t, seed);
                var b = org.erisia.stasis.Deeps.near(sd.x(), sd.z(), t + 10, seed);
                for (var pa : a) {
                    for (var pb : b)
                        if (pa.id() == pb.id() && pa.radius() < 25) {
                            // after 10 s a puff has moved with the wind (0.65-1.35 b/s), give or take its growth
                            double m = Math.hypot(pb.x() - pa.x(), pb.z() - pa.z());
                            if (Math.hypot(pa.x() - sd.x(), pa.z() - sd.z()) < 500) {
                                seen++;
                                if (m > 5 && m < 15) moved++;
                                if (pa.strength() > 0.6f && org.erisia.stasis.Deeps.horizontal(pa.x(), pa.z(), t, seed) > 0.5f) felt++;
                            }
                        }
                }
            }
            c.check("puffs come out", seen > 50, String.valueOf(seen));
            c.check("they ride the wind", moved > seen * 0.6, moved + " of " + seen);
            c.check("they are deeps where they are", felt > 10, String.valueOf(felt));
            var x1 = org.erisia.stasis.Deeps.near(sd.x(), sd.z(), t0, seed);
            var x2 = org.erisia.stasis.Deeps.near(sd.x(), sd.z(), t0, seed);
            c.check("deterministic", x1.equals(x2));
        }, false));
        // gates (Baughn): rifts lead to the End or the Nether at 2:1; Nether rifts have netherrack and soul sand in their
        // rock, End rifts none; a gate rift (stronghold portal room) is a static deep with a rift core and no strata
        CASES.put("rift_gates", new Spec(1, (h, c) -> () -> {
            int end = 0, nether = 0, other = 0;
            for (int i = 0; i < 3000; i++) {
                String dest = org.erisia.stasis.Gates.destination(new org.erisia.stasis.StaticDeeps.Deep(0, 0, 0, 30, i * 7919 & 0xFFFFFF));
                if (dest.equals("minecraft:the_end")) end++;
                else if (dest.equals("minecraft:the_nether")) nether++;
                else other++;
            }
            c.check("End 2 : Nether 1", other == 0 && Math.abs(end / (double) (end + nether) - 2 / 3.0) < 0.03, end + "/" + nether + "/" + other);
            org.erisia.stasis.StaticDeeps.Deep netherDeep = null, endDeep = null;
            for (int i = 1; netherDeep == null || endDeep == null; i++) {
                var d = new org.erisia.stasis.StaticDeeps.Deep(0, 0, 0, 30, i * 7919 & 0xFFFFFF);
                if (org.erisia.stasis.Gates.destination(d).equals("minecraft:the_nether")) netherDeep = d;
                else endDeep = d;
            }
            int scattered = 0, bad = 0, endScatter = 0;
            for (int x = 0; x < 40; x++)
                for (int y = 0; y < 40; y++)
                    for (int z = 0; z < 10; z++) {
                        var b = org.erisia.stasis.Gates.scatterForTest(netherDeep, x, y, z);
                        if (b != null) {
                            scattered++;
                            if (!b.is(net.minecraft.world.level.block.Blocks.NETHERRACK) && !b.is(net.minecraft.world.level.block.Blocks.SOUL_SAND)) bad++;
                        }
                        if (org.erisia.stasis.Gates.scatterForTest(endDeep, x, y, z) != null) endScatter++;
                    }
            c.check("a Nether rift: some netherrack and soul sand", scattered > 200 && scattered < 3200 && bad == 0, scattered + " of 16000, " + bad + " other");
            c.check("an End rift: no scatter", endScatter == 0, String.valueOf(endScatter));
            int seed = 31337;
            var centre = new net.minecraft.core.BlockPos(5000, 20, -7000);
            try {
                org.erisia.stasis.StaticDeeps.setGates(seed, java.util.List.of(centre.asLong()));
                var near = org.erisia.stasis.StaticDeeps.near(5000, 20, -7000, 10, seed);
                var gate = near.stream().filter(org.erisia.stasis.StaticDeeps::isGate).findFirst().orElse(null);
                c.check("the gate rift is a static deep", gate != null, near.toString());
                c.check("its core is rift", org.erisia.stasis.StaticDeeps.zone(seed, 5000.5f, 20.5f, -6999.5f) == 2,
                    gate == null ? "-" : String.format("shape %.3f", org.erisia.stasis.StaticDeeps.shape(gate, 5000.5f, 20.5f, -6999.5f)));
                c.check("it leads to the End", gate != null && org.erisia.stasis.Gates.destination(gate).equals("minecraft:the_end"));
                c.check("no strata around it", org.erisia.stasis.Pockets.strataAt(seed, 5000, 10, -7000) == null);
                // another level (its own deep seed) with no gates leaves this one's alone (the End loads after the Overworld)
                org.erisia.stasis.StaticDeeps.setGates(seed + 1, java.util.List.of());
                c.check("another level's gates don't clear these", org.erisia.stasis.StaticDeeps.zone(seed, 5000.5f, 20.5f, -6999.5f) == 2);
            } finally {
                org.erisia.stasis.StaticDeeps.setGates(seed, java.util.List.of());
            }
        }, false));
        // storms (stage 3): about one per block of stormEveryHours, 20 min, ramped; the warped clock is continuous,
        // monotone and runs 10x at full intensity
        CASES.put("storm_schedule", new Spec(1, (h, c) -> () -> {
            int seed = 4242;
            double B = 10 * 3600.0;
            double gaps = 0, prev = -1;
            int n = 0;
            boolean inBlock = true;
            for (long k = 0; k < 400; k++) {
                var st = org.erisia.stasis.Storms.scheduled(seed, k);
                inBlock &= st.start() >= k * B && st.start() + st.length() <= (k + 1) * B;
                if (prev >= 0) {
                    gaps += st.start() - prev;
                    n++;
                }
                prev = st.start();
            }
            c.check("each storm lies in its block", inBlock);
            c.check("mean gap ~10 h", Math.abs(gaps / n / 3600 - 10) < 0.6, String.format("%.2f h", gaps / n / 3600));
            var s0 = org.erisia.stasis.Storms.scheduled(seed, 3);
            double mid = s0.start() + s0.length() / 2;
            c.check("full intensity mid-storm", org.erisia.stasis.Storms.intensity(seed, null, mid) > 0.999);
            c.check("none before it", org.erisia.stasis.Storms.intensity(seed, null, s0.start() - 1) == 0);
            double r = (org.erisia.stasis.Storms.tau(seed, null, mid + 0.5) - org.erisia.stasis.Storms.tau(seed, null, mid - 0.5));
            c.check("10x mid-storm", Math.abs(r - 10) < 1e-6, String.format("%.4f", r));
            double r2 = org.erisia.stasis.Storms.tau(seed, null, s0.start() - 100) - org.erisia.stasis.Storms.tau(seed, null, s0.start() - 101);
            c.check("1x outside", Math.abs(r2 - 1) < 1e-6, String.format("%.4f", r2));
            // continuous and monotone across many storms, and across block edges
            double worst = 0, last = org.erisia.stasis.Storms.tau(seed, null, 0);
            boolean mono = true;
            for (double t = 1; t < 50 * B; t += 7.3) {
                double v = org.erisia.stasis.Storms.tau(seed, null, t);
                double d = v - last;
                mono &= d > 0;
                worst = Math.max(worst, d);
                last = v;
            }
            c.check("tau monotone", mono);
            c.check("tau continuous (a 7.3 s step moves at most 73 s)", worst <= 73.001, String.format("%.3f", worst));
            // an override (test storm) adds to tau without jumps, also after it ends and is folded
            double[] ov = {1000, 1000 + 1200, 0};
            double a = org.erisia.stasis.Storms.tau(seed, ov, 1500), b = org.erisia.stasis.Storms.tau(seed, ov, 1501);
            c.check("a test storm speeds the clock", b - a > 9.9, String.format("%.3f", b - a));
        }, false));
        // storm coverage: at full intensity about half the land in storm mist, a tenth of that rift; ramping with it
        CASES.put("storm_coverage", new Spec(1, (h, c) -> () -> {
            int seed = 4242;
            java.util.Random rng = new java.util.Random(5);
            for (double i : new double[]{1.0, 0.5}) {
                int mist = 0, rift = 0, n = 20000;
                for (int k = 0; k < n; k++) {
                    int kind = org.erisia.stasis.Storms.kind(seed, i, rng.nextFloat() * 20000 - 10000, rng.nextFloat() * 20000 - 10000, 123456.0);
                    if (kind >= 1) mist++;
                    if (kind == 2) rift++;
                }
                double m = mist / (double) n, r = rift / (double) n;
                c.check("covered share at " + i, Math.abs(m - org.erisia.stasis.Storms.mistShare(i)) < 0.04, String.format("%.3f", m));
                c.check("rift share at " + i, Math.abs(r - org.erisia.stasis.Storms.riftShare(i)) < 0.015, String.format("%.3f", r));
            }
            c.check("no storm, no cover", org.erisia.stasis.Storms.kind(seed, 0, 5, 5, 1) == 0);
        }, false));
        // in a storm a tower draws x2 in mist and x3 in rift (Baughn), and a field holds a storm rift
        CASES.put("storm_draw_and_rules", new Spec(200, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            double fm = t.testStorm(1f, 0f), fr = t.testStorm(0f, 1f), fh = t.testStorm(0.5f, 0.5f);
            c.check("storm mist: x2", Math.abs(fm - 2) < 1e-9, String.valueOf(fm));
            c.check("storm rift: x3", Math.abs(fr - 3) < 1e-9, String.valueOf(fr));
            c.check("half and half: x2.5", Math.abs(fh - 2.5) < 1e-9, String.valueOf(fh));
            var box = new AABB(h.absolutePos(new BlockPos(0, 0, 0))).expandTowards(16, 6, 9);
            org.erisia.stasis.Storms.TEST.put(box, 2);
            ServerPlayer out = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true), in = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            for (ServerPlayer p : new ServerPlayer[]{out, in})
                wear(p, true, org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                    org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            return () -> {
                org.erisia.stasis.Storms.TEST.remove(box);
                c.check("storm rift: a suit holds out 8 s, then freezes", !out.isAlive());
                c.check("a field holds a storm rift", in.isAlive() && Freezing.ticks(in) == 0, "ticks " + Freezing.ticks(in));
                remove(h, out);
                remove(h, in);
            };
        }));
        // stilled liquids thaw where time runs (inside the field) and stay solid in stopped land; crops after the crash
        // stand at all stages
        CASES.put("stilled_liquids_and_crops", new Spec(80, (h, c) -> {
            var level = h.getLevel();
            BlockPos in = h.absolutePos(new BlockPos(3, 2, 4)), out = h.absolutePos(new BlockPos(12, 2, 4));
            level.setBlockAndUpdate(in, org.erisia.stasis.StasisRegistry.STILLED_WATER_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(out, org.erisia.stasis.StasisRegistry.STILLED_LAVA_BLOCK.get().defaultBlockState());
            return () -> {
                c.check("in a field it thaws to water", level.getBlockState(in).is(net.minecraft.world.level.block.Blocks.WATER), level.getBlockState(in).toString());
                c.check("in stopped land it stays stilled", level.getBlockState(out).is(org.erisia.stasis.StasisRegistry.STILLED_LAVA_BLOCK.get()), level.getBlockState(out).toString());
                c.check("stilled lava stacks to 4", new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.STILLED_LAVA.get()).getMaxStackSize() == 4);
                level.setBlockAndUpdate(in, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(out, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                var wheat = (net.minecraft.world.level.block.CropBlock) net.minecraft.world.level.block.Blocks.WHEAT;
                java.util.Set<Integer> ages = new java.util.HashSet<>();
                for (int i = 0; i < 200; i++)
                    ages.add(wheat.getAge(org.erisia.stasis.TimeScars.cropAge(wheat, wheat.defaultBlockState(), new BlockPos(i * 7, 64, i * 3))));
                c.check("crops at every stage", ages.size() == wheat.getMaxAge() + 1, ages.toString());
            };
        }));
        // nero 2026-11-10: every stopped liquid cell is solid, so each can be dug: bubble columns give stilled water, a
        // flowing edge goes but gives nothing (no farming), and the shovel's tick shows for all of them (Jade)
        CASES.put("stilled_liquid_cells_dig", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            player.getInventory().clearContent();
            ItemStack shovel = new ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL);
            BlockPos col = h.absolutePos(new BlockPos(12, 3, 9)), flow = h.absolutePos(new BlockPos(13, 3, 9)), src = h.absolutePos(new BlockPos(17, 3, 13));
            c.check("the spot is stopped", !Stasis.isRunning(level, col));
            level.setBlock(col, net.minecraft.world.level.block.Blocks.BUBBLE_COLUMN.defaultBlockState(), 2);
            level.setBlock(flow, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState().setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 3), 2);
            level.setBlock(src, net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState(), 2);
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            for (BlockPos at : new BlockPos[]{col, flow, src})
                c.check("a liquid cell: " + level.getBlockState(at), org.erisia.stasis.StilledLiquids.isLiquidCell(level.getBlockState(at)));
            c.check("a bubble column is dug", org.erisia.stasis.StilledLiquids.take(player, level, col, shovel, hand) && level.getBlockState(col).isAir());
            c.check("... into stilled water", player.getInventory().countItem(org.erisia.stasis.StasisRegistry.STILLED_WATER.get()) == 1);
            c.check("a flowing edge is dug", org.erisia.stasis.StilledLiquids.take(player, level, flow, shovel, hand) && level.getBlockState(flow).isAir());
            c.check("... and gives nothing", player.getInventory().countItem(org.erisia.stasis.StasisRegistry.STILLED_WATER.get()) == 1);
            c.check("lava is dug into stilled lava", org.erisia.stasis.StilledLiquids.take(player, level, src, shovel, hand)
                && player.getInventory().countItem(org.erisia.stasis.StasisRegistry.STILLED_LAVA.get()) == 1);
            c.check("kelp isn't a liquid cell", !org.erisia.stasis.StilledLiquids.isLiquidCell(net.minecraft.world.level.block.Blocks.KELP.defaultBlockState()));
            player.getInventory().clearContent();
        }, false));
        // Electrical Age's crude, fuels and latex are stopped liquids too, but there is no stilled block of them: a shovel
        // clears them away and gives nothing (they gave stilled water, which thaws into water)
        CASES.put("other_stopped_liquids_give_nothing", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            player.getInventory().clearContent();
            ItemStack shovel = new ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL);
            net.minecraft.world.level.block.state.BlockState crude = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse("eln:crude_oil")).defaultBlockState();
            BlockPos src = h.absolutePos(new BlockPos(12, 3, 9)), fall = h.absolutePos(new BlockPos(13, 3, 9)), water = h.absolutePos(new BlockPos(17, 3, 13));
            c.check("the spot is stopped", !Stasis.isRunning(level, src));
            level.setBlock(src, crude, 2);
            level.setBlock(fall, crude.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 8), 2);
            level.setBlock(water, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(), 2);
            var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
            c.check("crude is a liquid cell", org.erisia.stasis.StilledLiquids.isLiquidCell(level.getBlockState(src)), "" + level.getBlockState(src));
            String wet = org.erisia.stasis.StilledLiquids.hint(level.getBlockState(water)), oily = org.erisia.stasis.StilledLiquids.hint(level.getBlockState(src));
            c.check("Jade says so", wet.equals("jade.stasisdelvers.stilled_liquid") && oily.equals("jade.stasisdelvers.stopped_liquid"), wet + ", " + oily);
            c.check("crude and a fall of it are dug", org.erisia.stasis.StilledLiquids.take(player, level, src, shovel, hand)
                && org.erisia.stasis.StilledLiquids.take(player, level, fall, shovel, hand) && level.getBlockState(src).isAir() && level.getBlockState(fall).isAir());
            c.check("... and give nothing", player.getInventory().isEmpty(), "" + player.getInventory().getItem(0));
            c.check("water still gives stilled water", org.erisia.stasis.StilledLiquids.take(player, level, water, shovel, hand)
                && player.getInventory().countItem(org.erisia.stasis.StasisRegistry.STILLED_WATER.get()) == 1);
            player.getInventory().clearContent();
        }, false));
        // crafting a stasis-suit piece from a charged Delver piece keeps the charge
        CASES.put("suit_craft_keeps_charge", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
                net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", "stasis_helmet"));
            var holder = level.getServer().getRecipeManager().byKey(key);
            c.check("the stasis helmet recipe is a suit upgrade", holder.isPresent() && holder.get().value() instanceof org.erisia.stasis.SuitUpgradeRecipe,
                holder.map(r -> r.value().getClass().getSimpleName()).orElse("missing"));
            if (holder.isEmpty()) return;
            ItemStack delver = new ItemStack(org.erisia.stasis.StasisRegistry.DELVER_HELMET.get());
            ((org.erisia.stasis.DelverSuitItem) delver.getItem()).setEnergy(delver, 5000);
            java.util.List<ItemStack> items = new java.util.ArrayList<>(java.util.Collections.nCopies(9, ItemStack.EMPTY));
            items.set(7, delver);
            ItemStack result = ((net.minecraft.world.item.crafting.CraftingRecipe) holder.get().value()).assemble(
                net.minecraft.world.item.crafting.CraftingInput.of(3, 3, items));
            double e = result.getItem() instanceof org.erisia.stasis.StasisArmorItem a ? a.getEnergy(result) : -1;
            c.check("the charge carried over", Math.abs(e - 5000) < 1e-6, String.valueOf(e));
        }, false));
        // a rift crystal cluster mined with a pickaxe drops 2-4 shards (26.x loot format: "modifier", not "functions")
        CASES.put("rift_crystal_drops", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            var pos = h.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1));
            var state = org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get().defaultBlockState();
            var tool = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE);
            int min = 99, max = 0;
            for (int i = 0; i < 40; i++) {
                int n = 0;
                for (var st : net.minecraft.world.level.block.Block.getDrops(state, level, pos, null, null, tool))
                    if (st.is(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get())) n += st.getCount();
                min = Math.min(min, n);
                max = Math.max(max, n);
            }
            c.check("2-4 shards per cluster", min >= 2 && max <= 4 && max > min, min + ".." + max);
            int stone = 0;
            for (var st : net.minecraft.world.level.block.Block.getDrops(org.erisia.stasis.StasisRegistry.RIFTSTONE.get().defaultBlockState(), level, pos, null, null, tool))
                stone += st.getCount();
            c.check("riftstone drops itself", stone == 1, String.valueOf(stone));
        }, false));
        // riftstone ores (λ-Nero): each drops what its stone source drops (Fortune too), silk touch gives the riftstone
        // ore itself, and it carries the source's tags (not the scatter's c:ores_in_ground/stone|deepslate)
        CASES.put("riftstone_ore_drops", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            var pos = h.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1));
            var ench = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
            var plain = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_PICKAXE);
            var silk = plain.copy();
            silk.enchant(ench.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH), 1);
            var fortune = plain.copy();
            fortune.enchant(ench.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.FORTUNE), 3);
            var inGround = java.util.List.of("ores_in_ground/stone", "ores_in_ground/deepslate").stream()
                .map(t -> net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.Identifier.fromNamespaceAndPath("c", t))).toList();
            var riftTag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.Identifier.fromNamespaceAndPath("c", "ores_in_ground/riftstone"));
            int tested = 0;
            for (var b : org.erisia.stasis.RiftOres.BLOCKS) {
                var variant = b.get();
                var name = b.getId().getPath();
                var srcId = net.minecraft.resources.Identifier.parse(org.erisia.stasis.RiftOres.stoneSource(variant));
                var source = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(srcId).orElse(null);
                c.check(name + ": riftstone ore tag, not the scatter's", variant.defaultBlockState().is(riftTag)
                    && inGround.stream().noneMatch(t -> variant.defaultBlockState().is(t)));
                if (source == null) continue;   // a pack mod's ore (tin, silver, sal ammoniac): not in the dev run
                tested++;
                var vs = variant.defaultBlockState();
                var ss = source.defaultBlockState();
                // drops: the same items, counts in the source's range (from many draws)
                java.util.Map<net.minecraft.world.item.Item, int[]> want = new java.util.HashMap<>(), got = new java.util.HashMap<>();
                for (int i = 0; i < 200; i++) {
                    tally(want, net.minecraft.world.level.block.Block.getDrops(ss, level, pos, null, null, plain));
                    tally(got, net.minecraft.world.level.block.Block.getDrops(vs, level, pos, null, null, plain));
                }
                boolean same = want.keySet().equals(got.keySet()) && got.entrySet().stream().allMatch(e -> e.getValue()[0] >= want.get(e.getKey())[0] && e.getValue()[1] <= want.get(e.getKey())[1]);
                c.check(name + " drops what " + srcId + " drops", same && !got.isEmpty(), show(got) + " vs " + show(want));
                var st = net.minecraft.world.level.block.Block.getDrops(vs, level, pos, null, null, silk);
                c.check(name + ": silk touch gives itself", st.size() == 1 && st.get(0).is(variant.asItem()) && st.get(0).getCount() == 1, st.toString());
                if (name.equals("riftstone_diamond_ore")) {
                    int more = 0;
                    for (int i = 0; i < 100; i++)
                        for (var d : net.minecraft.world.level.block.Block.getDrops(vs, level, pos, null, null, fortune)) if (d.getCount() > 1) more++;
                    c.check("fortune III: sometimes more than one diamond", more > 10, more + " of 100");
                    c.check("no fortune: one diamond", got.get(net.minecraft.world.item.Items.DIAMOND) != null && got.get(net.minecraft.world.item.Items.DIAMOND)[1] == 1);
                }
                // the source's tags, block and item, except the scatter's own and other mods' world-shape tags
                var missing = new java.util.ArrayList<String>();
                source.builtInRegistryHolder().tags().filter(t -> !inGround.contains(t) && !t.location().getPath().equals("snaps_goat_horn") && !t.location().getNamespace().equals("terralith"))
                    .filter(t -> !vs.is(t)).forEach(t -> missing.add(t.location().toString()));
                source.asItem().builtInRegistryHolder().tags().filter(t -> !t.location().getPath().startsWith("ores_in_ground/"))
                    .filter(t -> !variant.asItem().builtInRegistryHolder().is(t)).forEach(t -> missing.add("item " + t.location()));
                c.check(name + " has " + srcId + "'s tags", missing.isEmpty(), missing.toString());
                c.check(name + ": the source's hardness", vs.getDestroySpeed(level, pos) == ss.getDestroySpeed(level, pos)
                    && variant.getExplosionResistance() == source.getExplosionResistance());
            }
            c.check("the vanilla and EA ores' riftstone ores tested (8 + lead, tungsten, cinnabar)", tested == 11, String.valueOf(tested));
        }, false));
        // the rift scatter places riftstone ores, never the stone or deepslate ores (new chunks; λ-Nero): a test rift in
        // a stone-filled chunk far from the test grid, carved through a recording writer
        CASES.put("riftstone_ore_scatter", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            int n = 0, other = 0;
            java.util.Set<net.minecraft.world.level.block.Block> riftOres = new java.util.HashSet<>();
            org.erisia.stasis.RiftOres.BLOCKS.forEach(b -> riftOres.add(b.get()));
            for (int i = 0; i < 200000; i++) {
                var o = org.erisia.stasis.DeepFeature.oreForTest(i % 97, i / 97 % 61, i / 5917, 0x5A0);
                if (o == null) continue;
                n++;
                if (!riftOres.contains(o.getBlock())) other++;
            }
            c.check("the draw gives riftstone ores only", n > 400 && other == 0, n + " ores, " + other + " not riftstone");
            // veins (Baughn: veins, 6-8 times the old 0.6 %): about riftOreShare of the rock, and most ore blocks touch
            // another of the same ore
            int touching = 0, inner = 0;
            for (int x = 1; x < 96; x++)
                for (int y = 1; y < 60; y++)
                    for (int z = 1; z < 32; z++) {
                        var o = org.erisia.stasis.DeepFeature.oreForTest(x, y, z, 0x5A0);
                        if (o == null) continue;
                        inner++;
                        boolean t = false;
                        for (var dir : net.minecraft.core.Direction.values())
                            t |= org.erisia.stasis.DeepFeature.oreForTest(x + dir.getStepX(), y + dir.getStepY(), z + dir.getStepZ(), 0x5A0) == o;
                        if (t) touching++;
                    }
            double share = n / 200000.0;
            c.check("rift ore is ~4 % of the rock, in veins", share > 0.03 && share < 0.055 && touching > 0.8 * inner,
                String.format("%.4f of the rock, %d of %d ore blocks touch their own kind", share, touching, inner));
            int cx = 40000, cz = 40000, cy = 100;
            var d = new org.erisia.stasis.StaticDeeps.Deep(cx + 8.5f, cy + 0.5f, cz + 8.5f, 30, 0x2B0E5);
            level.getChunk(cx >> 4, cz >> 4);
            var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            var filled = new java.util.ArrayList<net.minecraft.core.BlockPos>();
            for (int x = cx; x < cx + 16; x++)
                for (int z = cz; z < cz + 16; z++)
                    for (int y = cy - 40; y <= cy + 40; y++) {
                        float s = org.erisia.stasis.StaticDeeps.shape(d, x + 0.5f, y + 0.5f, z + 0.5f);
                        if (s < 0.30f || s >= 0.42f) continue;
                        var p = new net.minecraft.core.BlockPos(x, y, z);
                        level.setBlock(p, stone, 2);
                        filled.add(p);
                    }
            java.util.Map<net.minecraft.world.level.block.Block, Integer> placed = new java.util.HashMap<>();
            try {
                org.erisia.stasis.DeepFeature.apply(level, (p, st) -> {
                    if (riftOres.contains(st.getBlock()) || st.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,
                        net.minecraft.resources.Identifier.fromNamespaceAndPath("c", "ores")))) placed.merge(st.getBlock(), 1, Integer::sum);
                }, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, d, cx, cz, false);
            } finally {
                for (var p : filled) level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
            }
            int ore = placed.values().stream().mapToInt(Integer::intValue).sum();
            boolean onlyRift = placed.keySet().stream().allMatch(riftOres::contains);
            c.check("ores in the test rift's shell, all riftstone ores", ore > 0 && onlyRift, filled.size() + " shell blocks, " + placed);
        }, false));
        // every rift crystal worldgen leaves has its support (ErisiAgent, live: clusters floating at y ~200 over a sky
        // rift, their budding wall never written): test rifts in the sky and near the ground, each written chunk by chunk
        // over every chunk it reaches (as worldgen would, in no particular order), as worldgen writes (no shape updates)
        CASES.put("rift_crystals_supported", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> before = new java.util.HashMap<>();
            java.util.Set<BlockPos> crystals = new java.util.HashSet<>();
            var stages = java.util.List.of(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_SMALL.get(), org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_MEDIUM.get(),
                org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_LARGE.get(), org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_CLUSTER.get());
            org.erisia.stasis.DeepFeature.Writer w = (p, st) -> {
                BlockPos k = p.immutable();
                before.putIfAbsent(k, level.getBlockState(k));
                if (stages.contains(st.getBlock())) crystals.add(k);
                level.setBlock(k, st, 2 | 16);
            };
            int present = 0, floating = 0;
            java.util.Set<org.erisia.stasis.Strata.Shape> shapes = java.util.EnumSet.noneOf(org.erisia.stasis.Strata.Shape.class);
            StringBuilder bad = new StringBuilder();
            try {
                for (int i = 0; i < 8; i++) {
                    int bx = 52000 + 400 * i, bz = 52000;
                    level.getChunk(bx >> 4, bz >> 4);
                    int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, bx, bz);
                    // most high in the sky (the live case), every third low enough for its strata to reach the ground
                    var d = new org.erisia.stasis.StaticDeeps.Deep(bx + 3.5f, ground + (i % 3 == 2 ? 24 : 80) + 0.5f, bz + 11.5f, 16 + 2 * (i % 4), 0x51C00 + 7919 * i);
                    shapes.add(org.erisia.stasis.Strata.shapeOf(d));
                    double reach = org.erisia.stasis.Strata.bounds(d).radius() + 2 + 16;
                    // the chunks in a scrambled order: worldgen order is anyone's
                    java.util.List<int[]> chunks = new java.util.ArrayList<>();
                    for (int cx = (int) Math.floor((d.x() - reach) / 16); cx <= (int) Math.floor((d.x() + reach) / 16); cx++)
                        for (int cz = (int) Math.floor((d.z() - reach) / 16); cz <= (int) Math.floor((d.z() + reach) / 16); cz++)
                            if (org.erisia.stasis.DeepFeature.reaches(d, cx << 4, cz << 4, true)) chunks.add(new int[]{cx, cz});
                    java.util.Collections.shuffle(chunks, new java.util.Random(i));
                    for (int[] ch : chunks) {
                        level.getChunk(ch[0], ch[1]);
                        org.erisia.stasis.DeepFeature.apply(level, w, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, d, ch[0] << 4, ch[1] << 4, true);
                    }
                }
                for (BlockPos p : crystals) {
                    var st = level.getBlockState(p);
                    if (!stages.contains(st.getBlock())) continue;
                    present++;
                    if (!st.canSurvive(level, p)) {
                        floating++;
                        if (bad.length() < 300) bad.append(p.toShortString()).append(' ').append(st.getValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING)).append("; ");
                    }
                }
            } finally {
                before.forEach((p, st) -> level.setBlock(p, st, 2 | 16));
            }
            c.check("the test rifts grew crystals", present > 20, present + " crystals, shapes " + shapes);
            c.check("every crystal has its support", floating == 0, floating + " of " + present + " floating: " + bad);
        }, false));
        // a splash rift's crown spires (λ-Nero: a sky rift's spires stood on the saucer's rim, 140 blocks over the land):
        // high in the sky they hang thin at the foot; with the foot just above the ground they're rooted down into it
        CASES.put("splash_spires_grounded_or_hanging", new Spec(1, (h, c) -> () -> {
            var level = h.getLevel();
            java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> before = new java.util.HashMap<>();
            java.util.Set<BlockPos> written = new java.util.HashSet<>();
            org.erisia.stasis.DeepFeature.Writer w = (p, st) -> {
                BlockPos k = p.immutable();
                before.putIfAbsent(k, level.getBlockState(k));
                written.add(k);
                level.setBlock(k, st, 2 | 16);
            };
            var rock = org.erisia.stasis.StasisRegistry.RIFTSTONE.get();
            try {
                // (i 2: the low rift over 5 blocks of water: its spires stand through the water into the floor, λ-Nero 2026-11-08)
                for (int i = 0; i < 3; i++) {
                    boolean high = i == 0, wetCase = i == 2;
                    int bx = 60000 + 600 * i, bz = 60000;
                    level.getChunk(bx >> 4, bz >> 4);
                    int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, bx, bz);
                    float r = 20;
                    // a splash deep: the shape is a hash of the id
                    org.erisia.stasis.StaticDeeps.Deep d = null;
                    for (int id = 0x5B000; d == null; id++) {
                        var t = new org.erisia.stasis.StaticDeeps.Deep(bx + 0.5f, 0, bz + 0.5f, r, id);
                        if (org.erisia.stasis.Strata.shapeOf(t) == org.erisia.stasis.Strata.Shape.SPLASH) d = t;
                    }
                    // the foot at ~100 above the ground (the live case), or ~10 above it
                    double foot0 = org.erisia.stasis.Strata.spireFoot(d) - d.y();
                    d = new org.erisia.stasis.StaticDeeps.Deep(d.x(), (float) (ground + (high ? 100 : wetCase ? 11 : 10) - foot0), d.z(), r, d.id());
                    int footY = (int) Math.ceil(org.erisia.stasis.Strata.spireFoot(d) - 0.5);
                    double reach = org.erisia.stasis.Strata.bounds(d).radius() + 2;
                    java.util.Map<Long, Integer> surface = new java.util.HashMap<>();
                    java.util.List<int[]> chunks = new java.util.ArrayList<>();
                    for (int cx = (int) Math.floor((d.x() - reach) / 16); cx <= (int) Math.floor((d.x() + reach) / 16); cx++)
                        for (int cz = (int) Math.floor((d.z() - reach) / 16); cz <= (int) Math.floor((d.z() + reach) / 16); cz++)
                            if (org.erisia.stasis.DeepFeature.reaches(d, cx << 4, cz << 4, true)) chunks.add(new int[]{cx, cz});
                    for (int[] ch : chunks) {
                        level.getChunk(ch[0], ch[1]);
                        for (int x = ch[0] << 4; x < (ch[0] << 4) + 16; x++)
                            for (int z = ch[1] << 4; z < (ch[1] << 4) + 16; z++)
                                surface.put(BlockPos.asLong(x, 0, z), level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z));
                    }
                    if (wetCase) {   // a 5-deep sea over the ground under the crown's rim
                        double rb = 1.7 * r;
                        for (var e : surface.entrySet()) {
                            int x = BlockPos.getX(e.getKey()), z = BlockPos.getZ(e.getKey());
                            if (Math.abs(Math.hypot(x + 0.5 - d.x(), z + 0.5 - d.z()) - rb) > 8) continue;
                            for (int y = e.getValue(); y < e.getValue() + 5; y++) w.set(new BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
                        }
                        written.clear();
                    }
                    java.util.Collections.shuffle(chunks, new java.util.Random(i));
                    for (int[] ch : chunks)
                        org.erisia.stasis.DeepFeature.apply(level, w, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, d, ch[0] << 4, ch[1] << 4, true);
                    int spire = 0, fatFoot = 0, footCols = 0, gaps = 0, wetRoots = 0, shortRoots = 0;
                    StringBuilder bad = new StringBuilder();
                    for (BlockPos p : written) {
                        if (!level.getBlockState(p).is(rock) && !level.getBlockState(p).is(org.erisia.stasis.StasisRegistry.RIFTSTONE_VEIN.get())) continue;
                        if (org.erisia.stasis.Strata.at(d, p.getX(), p.getY(), p.getZ()) != org.erisia.stasis.Strata.SPIRE) continue;
                        double[] sp = org.erisia.stasis.Strata.spire(d, p.getX(), p.getY(), p.getZ());
                        if (sp == null) continue;
                        spire++;
                        if (high && sp[0] < 0.05 && sp[1] > 0.35) {
                            fatFoot++;
                            if (bad.length() < 200) bad.append(p.toShortString()).append(String.format(" q %.2f; ", sp[1]));
                        }
                        if (!high && p.getY() == footY) {
                            int g = surface.getOrDefault(BlockPos.asLong(p.getX(), 0, p.getZ()), footY);
                            if (footY - g <= 0 || footY - g > org.erisia.stasis.DeepFeature.SPIRE_ROOT + (wetCase ? 5 : 0)) continue;
                            footCols++;
                            if (wetCase) {   // under the water the root may narrow and stop (Baughn): count how far it goes
                                if (level.getBlockState(new BlockPos(p.getX(), g + 4, p.getZ())).is(rock)) wetRoots++;
                                if (!level.getBlockState(new BlockPos(p.getX(), g, p.getZ())).is(rock)) shortRoots++;
                            }
                            for (int y = wetCase ? g + 5 : g; y < footY; y++)
                                if (level.getBlockState(new BlockPos(p.getX(), y, p.getZ())).isAir()
                                    || !level.getBlockState(new BlockPos(p.getX(), y, p.getZ())).getFluidState().isEmpty()) {
                                    gaps++;
                                    if (bad.length() < 200) bad.append(p.getX()).append(' ').append(y).append(' ').append(p.getZ()).append("; ");
                                    break;
                                }
                        }
                    }
                    if (high) {
                        c.check("a hanging splash rift has spires", spire > 100, spire + " spire blocks");
                        c.check("hanging spires are thin at the foot", fatFoot == 0, fatFoot + " wide foot blocks: " + bad);
                    } else if (!wetCase) {
                        c.check("a low splash rift's spire feet over the ground", footCols > 10, footCols + " columns");
                        c.check("its spires are rooted in the ground", gaps == 0, gaps + " columns with air under the foot: " + bad);
                    } else {
                        c.check("a low splash rift's spire feet over water", footCols > 10, footCols + " columns");
                        c.check("its spires are rooted down to the water (λ-Nero)", gaps == 0, gaps + " columns with air between the water and the foot: " + bad);
                        c.check("... and go on down into it, narrowing: some roots in the water, some stopping short of the floor (Baughn)",
                            wetRoots > 0 && shortRoots > 0 && shortRoots < footCols, wetRoots + " in the water, " + shortRoots + " short of the floor, of " + footCols);
                    }
                    written.clear();
                    before.forEach((p, st) -> level.setBlock(p, st, 2 | 16));
                    before.clear();
                }
            } finally {
                before.forEach((p, st) -> level.setBlock(p, st, 2 | 16));
            }
        }, false));
        // the drifting deeps' clock never wraps: a deep moves smoothly (< 0.2 blocks in 0.05 s, but it moves) across the
        // old 14.5 h wrap of Eddies.time and weeks or a year into a world
        CASES.put("deeps_clock_continuous", new Spec(1, (h, c) -> () -> {
            for (double t : new double[]{1048576 / 20.0, 3.0e6, 3.0e7}) {
                var a = org.erisia.stasis.Deeps.near(0, 0, t - 0.025, 777);
                var b = org.erisia.stasis.Deeps.near(0, 0, t + 0.025, 777);
                int matched = 0;
                double worst = 0, moved = 0;
                for (var da : a)
                    for (var db : b)
                        if (da.id() == db.id()) {
                            matched++;
                            double m = Math.hypot(db.x() - da.x(), db.z() - da.z());
                            worst = Math.max(worst, m);
                            moved = Math.max(moved, m);
                        }
                c.check("deeps found at t=" + t, matched > 0, a.size() + "/" + b.size());
                c.check("smooth at t=" + t, worst < 0.2, String.format("%.3f blocks", worst));
                c.check("moving at t=" + t, moved > 0.005, String.format("%.4f blocks", moved));
            }
        }, false));
        // static deeps (Baughn): about a quarter of grid cells; organic; a rift core at the centre, outer zone around
        CASES.put("static_deeps_shape", new Spec(1, (h, c) -> () -> {
            int seed = 4242, found = 0, cells = 0;
            org.erisia.stasis.StaticDeeps.Deep d0 = null;
            for (int i = -6; i < 6; i++)
                for (int k = -6; k < 6; k++) {
                    cells++;
                    var d = org.erisia.stasis.StaticDeeps.cell(i, 0, k, seed);
                    if (d != null) {
                        found++;
                        if (d0 == null) d0 = d;
                    }
                }
            c.check("about a quarter of the cells hold one", found > 0.12 * cells && found < 0.4 * cells, found + " of " + cells);
            if (d0 != null) {
                var d = d0;
                c.check("the centre is rift", org.erisia.stasis.StaticDeeps.zone(seed, d.x(), d.y(), d.z()) == 2);
                int outer = 0, n = 0;
                for (int a = 0; a < 16; a++) {
                    double ang = a * Math.PI / 8;
                    float x = (float) (d.x() + Math.cos(ang) * d.radius() * 0.7), z = (float) (d.z() + Math.sin(ang) * d.radius() * 0.7);
                    n++;
                    if (org.erisia.stasis.StaticDeeps.zone(seed, x, d.y(), z) == 1) outer++;
                }
                c.check("most of a ring at 0.7 r is the outer zone (organic: not all)", outer >= n / 3 && outer <= n, outer + " of " + n);
                c.check("far outside is nothing", org.erisia.stasis.StaticDeeps.zone(seed, d.x() + d.radius() * 2.5f, d.y(), d.z()) == 0);
            }
        }, false));
        // weather (Baughn): a deep over a field raises the tower's draw (+50% at full drifting overlap); the overlap
        // measure sees a deep at its centre and nothing far from any
        CASES.put("tower_weather_raises_draw", new Spec(45, (h, c) -> {
            double[] k0 = org.erisia.stasis.StasisConfig.testTowerConstants(10, 1225 * 16 * 16);   // (the values it was written for)
            c.cleanup.add(() -> org.erisia.stasis.StasisConfig.testTowerConstants(k0[0], k0[1]));
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.9 * 4 / 3), tx);
                tx.commit();
            }
            double[] at = new double[2];
            h.runAfterDelay(4, () -> {
                t.testWeather(1.0f, 0f);
                at[0] = t.storedJ();
            });
            h.runAfterDelay(44, () -> at[1] = t.storedJ());
            return () -> {
                double used = at[0] - at[1], expect = org.erisia.stasis.TowerBlockEntity.drawFor(16) * 1.5 / 20 * 40;
                c.check("full drifting overlap: 1.5x the draw", Math.abs(used - expect) < 0.05 * expect, String.format("%.0f J vs %.0f J", used, expect));
                // the overlap measure, with deeps on and a known seed
                ServerLevel level = h.getLevel();
                int old = org.erisia.stasis.Deeps.seed(level);
                org.erisia.stasis.Deeps.testDeeps = true;
                try {
                    FieldData.get(level).testDeepSeed(777);
                    var near = org.erisia.stasis.Deeps.near(0, 0, org.erisia.stasis.Deeps.time(level), 777);
                    var d = near.stream().filter(x -> x.strength() > 0.9f && x.radius() > 20).findFirst();
                    if (d.isEmpty()) c.check("found a strong deep to measure", false, near.toString());
                    else {
                        int bx = (int) d.get().x(), bz = (int) d.get().z();
                        for (int cx = -1; cx <= 1; cx++)
                            for (int cz = -1; cz <= 1; cz++) level.getChunk((bx >> 4) + cx, (bz >> 4) + cz);
                        int surf = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                        Field in = new Field(1, bx + 0.5, surf + 4.5, bz + 0.5, 10), out = new Field(2, bx + 0.5 + 2000, surf + 4.5, bz + 0.5, 10);
                        float oi = org.erisia.stasis.Deeps.overlap(level, in), oo = org.erisia.stasis.Deeps.overlap(level, out);
                        c.check("a field at a deep's centre is mostly in it", oi > 0.5f, "" + oi);
                        c.check("far away: nothing (unless another deep happens to be there)", oo < 0.5f || oo == oi, "" + oo);
                    }
                } finally {
                    org.erisia.stasis.Deeps.testDeeps = false;
                    FieldData.get(level).testDeepSeed(old);
                }
                t.setRemoved();
            };
        }, false, true));
        // eddies stop mobs in a pocket (and only there)
        CASES.put("eddies_stop_mobs", new Spec(4, (h, c) -> {
            ServerLevel level = h.getLevel();
            Field f = field(h, c, new Vec3(8.5, 3.5, 4.5), 12, 1.0);
            FieldData.get(level).update(level, f.id(), x -> x.withFailing(0.95));
            BlockPos inPocket = null, inField = null;
            // (the field's seed is random and the pockets drift with game time: about 1 time in 100 the box holds no pocket
            // at all (queue #65, #73). Then try seeds 1, 2, ... in turn, so the test never rests on the level's RNG)
            for (int tries = 0; tries < 16 && (inPocket == null || inField == null); tries++) {
                if (tries > 0) {
                    int seed = tries;
                    FieldData.get(level).update(level, f.id(), x -> x.withSeed(seed));
                    inPocket = inField = null;
                }
                // (any height in the field: at some moments the drifting pockets miss the floor row)
                for (int y = 1; y <= 6 && (inPocket == null || inField == null); y++)
                for (int x = 1; x < 16 && (inPocket == null || inField == null); x++)
                    for (int z = 1; z < 8; z++) {
                        BlockPos p = h.absolutePos(new BlockPos(x, y, z));
                        if (inPocket != null && inField != null) break;
                        if (!h.getLevel().getBlockState(p).isAir()) continue;
                        if (!f.containsBlock(p.getX(), p.getY(), p.getZ())) continue;
                        boolean run = Stasis.isRunning(level, p), steady = Stasis.isRunningSteady(level, p);
                        if (!run && steady && inPocket == null) inPocket = p;
                        if (run && inField == null) inField = p;
                    }
            }
            if (inPocket == null || inField == null) {
                c.check("found a pocket and running land at floor level (16 field seeds)", false, inPocket + " / " + inField);
                return () -> { };
            }
            var held = (net.minecraft.world.entity.Mob) EntityTypes.PIG.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            var free = (net.minecraft.world.entity.Mob) EntityTypes.PIG.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            held.setPos(Vec3.atBottomCenterOf(inPocket));
            free.setPos(Vec3.atBottomCenterOf(inField));
            level.addFreshEntity(held);
            level.addFreshEntity(free);
            int h0 = held.tickCount, f0 = free.tickCount;
            BlockPos hp = inPocket, fp = inField;
            // (eddies drift: the free pig's spot may turn into a pocket during the test; only require ticks while it ran)
            boolean[] ranSometime = {false};
            for (int d = 1; d <= 3; d++) h.runAfterDelay(d, () -> ranSometime[0] |= Stasis.isRunning(level, fp));
            return () -> {
                boolean stillPocket = !Stasis.isRunning(level, hp);
                c.check("the pig in running land ticked", !ranSometime[0] || free.tickCount > f0, f0 + " -> " + free.tickCount);
                c.check("the pig in the pocket didn't (while the pocket stayed)", !stillPocket || held.tickCount == h0, h0 + " -> " + held.tickCount);
                held.discard();
                free.discard();
            };
        }, false, true));
        CASES.put("tower_collapses_when_empty", new Spec(560, (h, c) -> {
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.6 * 4 / 3), tx);
                tx.commit();
            }
            int[] fid = {0};
            h.runAfterDelay(5, () -> {
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                fid[0] = t.fieldId();   // (by id: the safety may shrink it below 16 as it empties)
                t.testDrawFactor = 1e6;   // empty the store in a tick
            });
            h.runAfterDelay(160, () -> {
                c.check("halfway through the collapse", t.state() == org.erisia.stasis.TowerBlockEntity.State.COLLAPSING, t.state().name());
                var f = FieldData.get(h.getLevel()).fields().stream().filter(x -> x.id() == fid[0]).findFirst();
                c.check("its field is partly collapsed", f.isPresent() && f.get().collapse() > 0.02 && f.get().collapse() < 0.5, f.toString());
            });
            return () -> {
                c.check("collapsed: off", t.state() == org.erisia.stasis.TowerBlockEntity.State.OFF, t.state().name());
                c.check("collapsed: the field is gone", FieldData.get(h.getLevel()).fields().stream().noneMatch(f -> f.id() == fid[0]));
                // Baughn: its last moment stays, frozen (three held bolts, a few hexes), stopped just as half of the
                // shield's hexes are lost (dropout + collapse)
                var rem = t.remnant();
                c.check("collapsed: a frozen remnant at half the hexes lost", rem != null && rem.bolts().size() == 3
                        && Math.abs(rem.collapse() + rem.dropout() - 0.5) < 1e-6,
                    String.valueOf(rem));
            };
        }, false, true));
        // λ-Nero: a tower depowered where time runs anyway (here another field over it) leaves no frozen lightning
        CASES.put("tower_collapse_in_running_land_leaves_no_remnant", new Spec(560, (h, c) -> {
            ServerLevel level = h.getLevel();
            var t = tower(h, new BlockPos(3, 1, 4), 0);
            Vec3 p = h.absoluteVec(new Vec3(3.5, 1.5, 4.5));
            Field other = FieldData.get(level).add(level, p.x, p.y, p.z, 4.0);
            c.cleanup.add(() -> FieldData.get(level).remove(level, other.id()));
            try (var tx = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                t.energy().insert((int) (org.erisia.stasis.TowerBlockEntity.storeJ() * 0.6 * 4 / 3), tx);
                tx.commit();
            }
            h.runAfterDelay(5, () -> {
                c.check("running", t.state() == org.erisia.stasis.TowerBlockEntity.State.RUNNING, t.state().name());
                t.testDrawFactor = 1e6;
            });
            return () -> {
                c.check("collapsed: off", t.state() == org.erisia.stasis.TowerBlockEntity.State.OFF, t.state().name());
                c.check("time runs at its foot", Stasis.isRunningLand(level, t.getBlockPos()));
                c.check("no frozen remnant", t.remnant() == null, String.valueOf(t.remnant()));
            };
        }, false, true));
        // Electrical Age: nodes in stopped land leave the simulation; inside a field they run; cables and batteries in
        // a tower's chunk run even outside its field
        CASES.put("ea_nodes_stop_outside", new Spec(30, (h, c) -> {
            var inSrc = eaSix(h, new BlockPos(3, 1, 4), 0 + (3 << 6));           // Electrical Source, inside the field
            var outSrc = eaSix(h, new BlockPos(12, 1, 4), 0 + (3 << 6));         // outside
            var outCable = eaSix(h, new BlockPos(12, 1, 2), 4 + (32 << 6));      // Low Voltage Cable, outside
            ServerLevel level = h.getLevel();
            h.runAfterDelay(10, () -> {
                org.erisia.stasis.NodeFreezer.pass();
                c.check("inside: the source runs", !org.erisia.stasis.NodeFreezer.isFrozen(inSrc.sixNode)
                    && inSrc.electricalLoadList.get(0).getSubSystem() != null);
                c.check("outside: the source is out of the simulation", org.erisia.stasis.NodeFreezer.isFrozen(outSrc.sixNode)
                    && outSrc.electricalLoadList.get(0).getSubSystem() == null);
                c.check("outside: the cable too", org.erisia.stasis.NodeFreezer.isFrozen(outCable.sixNode));
                // time comes back: a field over the outside source puts it back
                Vec3 p = h.absoluteVec(new Vec3(12.5, 1.5, 4.5));
                Field f = FieldData.get(level).add(level, p.x, p.y, p.z, 3.0);
                c.cleanup.add(() -> FieldData.get(level).remove(level, f.id()));
                org.erisia.stasis.NodeFreezer.pass();
            });
            return () -> c.check("a field arrived: the source runs again", !org.erisia.stasis.NodeFreezer.isFrozen(outSrc.sixNode)
                && outSrc.electricalLoadList.get(0).getSubSystem() != null);
        }, true, true));
        // Baughn 2026-11-08: a utility pole with a stasis anchor (EA's NodeBase.timeExempt) runs in stopped land; a bare one
        // beside it doesn't, and the span between them carries nothing
        CASES.put("ea_anchored_pole_runs_in_stopped_land", new Spec(20, (h, c) -> {
            var anchored = eaPole(h, new BlockPos(4, 1, 4));
            var bare = eaPole(h, new BlockPos(10, 1, 4));
            anchored.getInventory().setItem(mods.eln.gridnode.electricalpole.ElectricalPoleElement.ANCHOR,
                new net.minecraft.world.item.ItemStack(mods.eln.registry.ElnRegistry.POLE_ANCHOR.get()));
            anchored.getInventory().setChanged();
            var spec = new mods.eln.node.voxel.CableSpec(6, mods.eln.node.voxel.CableSpec.preset(4).colour());
            mods.eln.gridnode.GridLink.addLink(anchored, bare, mods.eln.misc.Direction.XP, mods.eln.misc.Direction.XN,
                mods.eln.node.voxel.CableKitItem.kit(4, spec, 6 * 16), 6 * spec.descriptor(4).electricalRs);
            h.runAfterDelay(10, () -> org.erisia.stasis.NodeFreezer.pass());
            return () -> {
                c.check("stopped land: the anchored pole runs", anchored.timeExempt() && !org.erisia.stasis.NodeFreezer.isFrozen(anchored.node)
                    && anchored.node.isAdded());
                c.check("... the bare one doesn't", org.erisia.stasis.NodeFreezer.isFrozen(bare.node) && !bare.node.isAdded());
                var link = anchored.gridLinkList.stream().findFirst();
                c.check("... and their span is kept but carries nothing", link.isPresent() && !link.get().isConnected(), String.valueOf(link));
            };
        }, false, true));
        // acceleration fields: EA's time-scale hook (NodeBase.timeScale) reads Stasis.speedAt at the node
        CASES.put("ea_time_scale_hook", new Spec(1, (h, c) -> {
            halfField(h, c, 3.0);
            var fast = eaSix(h, new BlockPos(12, 1, 4), 0 + (3 << 6));
            var normal = eaSix(h, new BlockPos(3, 1, 4), 0 + (3 << 6));
            return () -> c.check("EA nodes: time scale 3 in a 3x field, 1 in a normal one",
                fast.sixNode.timeScale() == 3.0 && normal.sixNode.timeScale() == 1.0, fast.sixNode.timeScale() + " / " + normal.sixNode.timeScale());
        }));
        // a trailer's bed (EA): its blocks are kept far off in stopped land, and run where the bed stands
        CASES.put("ea_trailer_bed_runs_where_it_stands", new Spec(60, (h, c) -> {
            ServerLevel l = h.getLevel();
            var bed = mods.eln.registry.ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(l, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            Vec3 outside = h.absoluteVec(new Vec3(12.5, 1, 4.5)), inside = h.absoluteVec(new Vec3(3.5, 1, 4.5));
            bed.snapTo(outside.x, outside.y, outside.z, 33, 0);
            l.addFreshEntity(bed);
            c.cleanup.add(bed::discard);
            var node = new mods.eln.node.NodeBase[1];
            var at = new BlockPos[1];
            h.runAfterDelay(5, () -> {
                var chunk = mods.eln.bed.PlotGrid.chunk(bed.carried().bed().plot);
                l.getChunk(chunk.x(), chunk.z());
                org.erisia.stasis.NewChunkGrace.grant(l, chunk.pack(), 0);
            });
            h.runAfterDelay(15, () -> {
                at[0] = mods.eln.bed.PlotGrid.anchor(bed.carried().bed().plot).above();
                var d = mods.eln.Eln.sixNodeItem.getDescriptor(0 + (3 << 6));
                c.check("a source goes on the bed", ((mods.eln.node.six.SixNodeItem) d.parentItem).placeAt(d.newItemStack(),
                    net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(l), l, at[0], mods.eln.misc.Direction.YN));
                node[0] = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(at[0], l));
                org.erisia.stasis.NodeFreezer.pass();
                c.check("time is stopped where its plot is", !Stasis.isRunningSteady(l, at[0].offset(2048, 0, 0)));
                c.check("the bed in stopped land: it stands still", org.erisia.stasis.NodeFreezer.isFrozen(node[0]) && !node[0].isAdded() && !Stasis.isRunning(l, at[0]));
                bed.snapTo(inside.x, inside.y, inside.z, 33, 0);
            });
            h.runAfterDelay(20, () -> {
                org.erisia.stasis.NodeFreezer.pass();
                c.check("... and any other block on it", Stasis.isRunning(l, at[0]) && Stasis.mayRunInColumn(l, net.minecraft.world.level.ChunkPos.pack(at[0])));
                c.check("the bed in a field: it runs", !org.erisia.stasis.NodeFreezer.isFrozen(node[0]) && node[0].isAdded());
            });
            h.runAfterDelay(35, () -> bed.snapTo(outside.x, outside.y, outside.z, 33, 0));
            return () -> {
                org.erisia.stasis.NodeFreezer.pass();
                c.check("out again: it stops", org.erisia.stasis.NodeFreezer.isFrozen(node[0]) && !node[0].isAdded());
            };
        }));
        CASES.put("ea_trailer_bed_in_a_fast_field", new Spec(30, (h, c) -> {
            halfField(h, c, 3.0);
            ServerLevel l = h.getLevel();
            var bed = mods.eln.registry.ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(l, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            Vec3 fast = h.absoluteVec(new Vec3(12.5, 1, 4.5)), normal = h.absoluteVec(new Vec3(3.5, 1, 4.5));
            bed.snapTo(fast.x, fast.y, fast.z, 33, 0);
            l.addFreshEntity(bed);
            c.cleanup.add(bed::discard);
            var node = new mods.eln.node.NodeBase[1];
            h.runAfterDelay(15, () -> {
                BlockPos at = mods.eln.bed.PlotGrid.anchor(bed.carried().bed().plot).above();
                var d = mods.eln.Eln.sixNodeItem.getDescriptor(0 + (3 << 6));
                ((mods.eln.node.six.SixNodeItem) d.parentItem).placeAt(d.newItemStack(), net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(l), l, at,
                    mods.eln.misc.Direction.YN);
                node[0] = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(at, l));
                c.check("a trailer in a 3x field: EA's machines on it run three times as fast", node[0].timeScale() == 3, node[0].timeScale() + "");
                c.check("... and other blocks", Stasis.speedAt(l, at) == 3, Stasis.speedAt(l, at) + "");
                bed.snapTo(normal.x, normal.y, normal.z, 33, 0);
            });
            return () -> c.check("beside it, as fast as anything", node[0].timeScale() == 1, node[0].timeScale() + "");
        }));
        // EA's robots stop before stopped land (RobotBogie.timeStops, set in StasisDelvers)
        CASES.put("ea_robot_stops_before_stopped_land", new Spec(1, (h, c) -> {
            var rail = mods.eln.robotics.Robotics.ROBOT_RAIL.get();
            int arms = mods.eln.robotics.rail.RailGraph.bit(net.minecraft.core.Direction.WEST) | mods.eln.robotics.rail.RailGraph.bit(net.minecraft.core.Direction.EAST);
            for (int x = 1; x <= 15; x++) h.setBlock(new BlockPos(x, 1, 4), rail.state(net.minecraft.core.Direction.DOWN, arms));
            var robot = mods.eln.robotics.Robotics.ROBOT_BOGIE.get().create(h.getLevel(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            robot.standOn(h.absolutePos(new BlockPos(1, 1, 4)), net.minecraft.core.Direction.EAST);
            h.getLevel().addFreshEntity(robot);
            return () -> {
                StringBuilder wrong = new StringBuilder();
                int runs = 0, stopped = 0;
                for (int x = 1; x < 15; x++) {
                    BlockPos at = h.absolutePos(new BlockPos(x, 1, 4));
                    var r = robot.next(at, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.EAST);
                    boolean time = Stasis.isRunningSteady(h.getLevel(), at.east());
                    if (time) runs++;
                    else stopped++;
                    if (r != (time ? mods.eln.robotics.bogie.Protocol.Result.OK : mods.eln.robotics.bogie.Protocol.Result.STASIS)) wrong.append(" x=").append(x).append(": ").append(r);
                }
                robot.discard();
                c.check("a robot goes on where time runs, and not into stopped land", wrong.isEmpty() && runs > 0 && stopped > 0, runs + " run, " + stopped + " stopped;" + wrong);
            };
        }, true, true));
        // frozen cables still show their connections (Baughn: they looked cut), while staying out of the simulation
        CASES.put("ea_frozen_cables_look_connected", new Spec(20, (h, c) -> {
            var a = eaSix(h, new BlockPos(12, 1, 2), 4 + (32 << 6));
            var b = eaSix(h, new BlockPos(12, 1, 3), 4 + (32 << 6));
            return () -> {
                org.erisia.stasis.NodeFreezer.pass();
                var na = (mods.eln.node.six.SixNode) a.sixNode;
                var nb = (mods.eln.node.six.SixNode) b.sixNode;
                c.check("both frozen", org.erisia.stasis.NodeFreezer.isFrozen(na) && org.erisia.stasis.NodeFreezer.isFrozen(nb));
                c.check("both show a connection", na.lrduElementMask.get(mods.eln.misc.Direction.YN).mask != 0
                    && nb.lrduElementMask.get(mods.eln.misc.Direction.YN).mask != 0,
                    na.lrduElementMask.get(mods.eln.misc.Direction.YN).mask + " / " + nb.lrduElementMask.get(mods.eln.misc.Direction.YN).mask);
                c.check("no electrical link", na.nodeConnectionList.isEmpty() && nb.nodeConnectionList.isEmpty());
                na.reconnect();   // as EA does when a device is added, toggled, burnt or repaired
                c.check("an EA reconnect keeps a frozen node out of the simulation (the veto)", !na.isAdded()
                    && na.lrduElementMask.get(mods.eln.misc.Direction.YN).mask != 0);
            };
        }, false, true));
        // EA infrastructure within 6 blocks of a tower core runs in stopped land (a battery can start the tower)
        // flames (Baughn): no light in stopped land; light comes back when a field covers them; guttering dims and
        // recovers; the overworld lets monsters spawn up to block light 7
        CASES.put("flames_dark_in_the_grey", new Spec(20, (h, c) -> {
            h.setBlock(new BlockPos(1, 1, 4), Blocks.TORCH);       // in the field
            h.setBlock(new BlockPos(15, 1, 4), Blocks.TORCH);      // stopped land, 14 blocks from the other
            h.setBlock(new BlockPos(15, 1, 7), Blocks.LANTERN);
            return () -> {
                var light = settledLight(h);
                BlockPos tp = h.absolutePos(new BlockPos(1, 1, 4)), op = h.absolutePos(new BlockPos(15, 1, 4));
                // (or it's guttering: random ticks may dim a flame at any time, Flames.gutterChance)
                c.check("a torch in the field gives light 14", light.getLightValue(tp) == 14 || Flames.guttering(h.getLevel(), tp), "" + light.getLightValue(tp));
                c.check("a torch in stopped land gives none", light.getLightValue(op) == 0, "" + light.getLightValue(op));
                c.check("a lantern in stopped land gives none", light.getLightValue(h.absolutePos(new BlockPos(15, 1, 7))) == 0);
                c.check("the overworld's monster spawn block light limit is 7", h.getLevel().dimensionType().monsterSpawnBlockLightLimit() == 7,
                    "" + h.getLevel().dimensionType().monsterSpawnBlockLightLimit());
            };
        }, true, true));
        CASES.put("flames_light_up_when_a_field_comes", new Spec(20, (h, c) -> {
            h.setBlock(new BlockPos(12, 1, 4), Blocks.TORCH);
            h.runAfterDelay(5, () -> halfField(h, c, 1.0));
            return () -> {
                int l = settledLight(h).getLightValue(h.absolutePos(new BlockPos(12, 1, 4)));
                BlockPos tp = h.absolutePos(new BlockPos(12, 1, 4));
                c.check("the torch the new field covers gives light 14", l == 14 || Flames.guttering(h.getLevel(), tp), l + " emission " + Flames.emission(h.getLevel().getBlockState(tp), h.getLevel(), tp)
                    + " running " + Stasis.isRunning(h.getLevel(), tp));
            };
        }, true, true));
        CASES.put("flames_go_dark_when_the_field_goes", new Spec(20, (h, c) -> {
            ServerLevel level = h.getLevel();
            h.setBlock(new BlockPos(12, 1, 4), Blocks.TORCH);
            Field f = halfField(h, c, 1.0);
            h.runAfterDelay(5, () -> FieldData.get(level).remove(level, f.id()));
            return () -> {
                int l = settledLight(h).getLightValue(h.absolutePos(new BlockPos(12, 1, 4)));
                // (a little light can leak in from a neighbouring test's torches)
                c.check("the torch the removed field covered gives no light", l <= 3, "" + l);
            };
        }, true, true));
        CASES.put("flames_gutter_and_recover", new Spec(40, (h, c) -> {
            BlockPos local = new BlockPos(3, 1, 4);
            h.setBlock(local, Blocks.TORCH);
            int[] dimmed = {-1};
            h.runAfterDelay(2, () -> Flames.gutter(h.getLevel(), h.absolutePos(local), 5, 15));
            h.runAfterDelay(10, () -> dimmed[0] = settledLight(h).getLightValue(h.absolutePos(local)));
            return () -> {
                var light = settledLight(h);
                c.check("while guttering the torch gives light 5", dimmed[0] == 5, "" + dimmed[0]);
                int l = light.getLightValue(h.absolutePos(local));
                c.check("after the gutter it gives 14 again", l == 14 && !Flames.guttering(h.getLevel(), h.absolutePos(local)), "" + l);
            };
        }, true, true));
        // Baughn: a flame doesn't gutter while two or more right next to it (diagonals too) do; one is fine
        CASES.put("flames_gutter_not_beside_two", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            // a and b gutter; z touches only a (diagonally), x touches both
            BlockPos a = new BlockPos(2, 1, 3), b = new BlockPos(3, 1, 4), x = new BlockPos(2, 1, 4), z = new BlockPos(1, 1, 2);
            for (BlockPos p : List.of(a, b, x, z)) h.setBlock(p, Blocks.TORCH);
            return () -> {
                var rnd = net.minecraft.util.RandomSource.create(1);
                Flames.gutter(level, h.absolutePos(a), 5, 200);
                Flames.gutter(level, h.absolutePos(b), 5, 200);
                Flames.tryGutter(level.getBlockState(h.absolutePos(z)), level, h.absolutePos(z), rnd, 1.0);
                Flames.tryGutter(level.getBlockState(h.absolutePos(x)), level, h.absolutePos(x), rnd, 1.0);
                c.check("beside one guttering torch it gutters", Flames.guttering(level, h.absolutePos(z)));
                c.check("beside two guttering torches it doesn't", !Flames.guttering(level, h.absolutePos(x)));
                for (BlockPos p : List.of(a, b, x, z)) c.cleanup.add(() -> Flames.gutter(level, h.absolutePos(p), 5, 0));
            };
        }, true, true));
        // random ticks gutter flames where time runs (here: very fast random ticks), never in stopped land
        CASES.put("flames_gutter_on_random_ticks", new Spec(60, (h, c) -> {
            ServerLevel level = h.getLevel();
            var rules = level.getGameRules();
            int speed = rules.get(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED);
            rules.set(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED, 4096, level.getServer());
            c.cleanup.add(() -> rules.set(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED, speed, level.getServer()));
            h.setBlock(new BlockPos(3, 1, 4), Blocks.TORCH);
            h.setBlock(new BlockPos(12, 1, 4), Blocks.TORCH);
            return () -> {
                BlockPos in = h.absolutePos(new BlockPos(3, 1, 4)), out = h.absolutePos(new BlockPos(12, 1, 4));
                int e = Flames.emission(level.getBlockState(in), level, in);
                c.check("the torch in the field guttered (light 4-7)", e >= 4 && e <= 7, "" + e);
                c.check("the torch in stopped land has no gutter", !Flames.guttering(level, out));
                c.cleanup.add(() -> Flames.gutter(level, in, 5, 0));
            };
        }, true, true));
        // EA lamps light the world inside a field (Baughn: "EA lights don't work"): a Lamp Supply powering a Robust Lamp
        // Socket by channel, all in the field
        CASES.put("ea_lamp_lights_in_a_field", new Spec(100, (h, c) -> {
            var src = (mods.eln.sixnode.electricalsource.ElectricalSourceElement) eaSix(h, new BlockPos(1, 1, 4), 0 + (3 << 6));
            src.networkUnserialize(eaStream(o -> {
                o.writeByte(mods.eln.sixnode.electricalsource.ElectricalSourceElement.setVoltageId);
                o.writeFloat(50f);
            }));
            eaSix(h, new BlockPos(2, 1, 4), 4 + (32 << 6));
            var supply = (mods.eln.sixnode.lampsupply.LampSupplyElement) eaSix(h, new BlockPos(3, 1, 4), 0 + (65 << 6));
            for (var f : mods.eln.misc.LRDU.values())
                if (supply.side.applyLRDU(f) == mods.eln.misc.Direction.XN) {
                    supply.front = f;
                    supply.sixNode.reconnect();
                }
            supply.getInventory().setItem(0, mods.eln.Eln.sixNodeItem.getDescriptor(4 + (32 << 6)).newItemStack(1));
            supply.getInventory().setChanged();
            String ch = "stasis lamp " + System.nanoTime();
            supply.networkUnserialize(eaStream(o -> {
                o.writeByte(mods.eln.sixnode.lampsupply.LampSupplyElement.setPowerName);
                o.writeByte(0);
                o.writeUTF(ch);
            }));
            var lamp = (mods.eln.sixnode.lampsocket.LampSocketElement) eaSix(h, new BlockPos(5, 1, 4), 4 + (64 << 6));
            lamp.getInventory().setItem(0, mods.eln.Eln.sharedItem.getDescriptor(0 + (4 << 6)).newItemStack());
            lamp.getInventory().setItem(1, mods.eln.Eln.sixNodeItem.getDescriptor(4 + (32 << 6)).newItemStack(1));
            lamp.getInventory().setChanged();
            lamp.networkUnserialize(eaStream(o -> {
                o.writeByte(4);   // LampSocketElement.setChannel
                o.writeUTF(ch);
            }));
            return () -> {
                var light = settledLight(h);
                int max = 0;
                BlockPos lp = h.absolutePos(new BlockPos(5, 1, 4));
                for (BlockPos q : BlockPos.betweenClosed(lp.offset(-1, 0, -1), lp.offset(1, 4, 1))) max = Math.max(max, light.getLightValue(q));
                c.check("the lamp lights the world in the field", max >= 12, "max block light around the lamp " + max
                    + ", lamp U " + String.format("%.1f", lamp.positiveLoad.getU()));
            };
        }));
        // the rift quern (Baughn 2026-10-21): grinding a shard holds a field r 4 at 0.4 round it, which runs EA there; a
        // charged shard first (10 min), then the plain one (5 min)
        CASES.put("quern_grinds_a_field", new Spec(14, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos qp = new BlockPos(8, 1, 4);
            h.setBlock(qp, org.erisia.stasis.StasisRegistry.QUERN.get());
            var q = (org.erisia.stasis.QuernBlockEntity) level.getBlockEntity(h.absolutePos(qp));
            boolean took = q.offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.CHARGED_RIFT_SHARD.get()))
                && q.offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()))
                && !q.offer(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
            var cable = eaSix(h, new BlockPos(9, 1, 4), 4 + (32 << 6));
            var far = eaSix(h, new BlockPos(14, 1, 4), 4 + (32 << 6));
            String[] mid = new String[1];
            h.runAtTickTime(5, () -> {
                BlockPos a = h.absolutePos(qp);
                var f = FieldData.get(level).get(q.fieldId());
                org.erisia.stasis.NodeFreezer.pass();
                mid[0] = "grinding " + q.grinding() + ", charged " + q.burning().is(org.erisia.stasis.StasisRegistry.CHARGED_RIFT_SHARD.get())
                    + ", field " + f.map(x -> x.radius() + "@" + x.rate()).orElse("none")
                    + ", rate 2 off " + Stasis.rateAt(level, a.east(2)) + ", 5 off " + Stasis.rateAt(level, a.east(5))
                    + ", cable runs " + !org.erisia.stasis.NodeFreezer.isFrozen(cable.sixNode) + ", far frozen " + org.erisia.stasis.NodeFreezer.isFrozen(far.sixNode);
                q.setBurnLeftForTests(1);
            });
            return () -> {
                c.check("the quern takes shards, not sticks", took);
                c.check("grinding the charged shard: a field r 4 at 0.4; EA runs inside it only", mid[0] != null
                    && mid[0].equals("grinding true, charged true, field 4.0@0.4, rate 2 off 0.4, 5 off 0.0, cable runs true, far frozen true"), mid[0]);
                c.check("spent, the plain shard follows (5 minutes)", q.grinding() && q.burning().is(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get())
                    && q.left() > 0.99 && q.queueEmpty(), q.statusText().getString());
                c.check("its status: the field time left in all its shards (Baughn)", q.ticksLeft() > org.erisia.stasis.QuernBlockEntity.PLAIN_TICKS - 20
                    && q.statusText().getString().matches("Rift quern: 4:5\\d of field left\\."), q.statusText().getString());
                h.setBlock(qp, Blocks.AIR);
                c.check("broken: its field goes", FieldData.get(level).get(q.fieldId()).isEmpty() && q.fieldId() == Stasis.NO_FIELD, "field " + q.fieldId());
            };
        }, false, true));
        // the Quern Minecart (λ-Nero 2026-11-09): in stopped land it starts its own field, which moves with it (bound,
        // no resend), and goes when the cart does; the queue drops
        CASES.put("quern_cart_field_follows", new Spec(30, (h, c) -> {
            ServerLevel level = h.getLevel();
            for (int x = 1; x <= 14; x++) h.setBlock(new BlockPos(x, 1, 4), Blocks.RAIL);   // (in the 16-wide test area: past it chunks may not tick)
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            var cart = org.erisia.stasis.StasisRegistry.QUERN_MINECART_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            cart.setPos(at.getX() + 0.5, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(cart);
            boolean took = cart.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()))
                && cart.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
            String[] mid = new String[2];
            int[] fid = new int[1];
            h.runAtTickTime(5, () -> {
                var fd = FieldData.get(level);
                fid[0] = cart.quern().fieldId();
                mid[0] = "grinding " + cart.quern().grinding() + ", bound " + (fd.bound().get(fid[0]) != null && fd.bound().get(fid[0]) == cart.getId())
                    + ", here " + Stasis.rateAt(level, at) + ", 10 east " + Stasis.rateAt(level, at.east(10));
                cart.setPos(cart.getX() + 10, cart.getY(), cart.getZ());
            });
            h.runAtTickTime(8, () -> {
                var f = FieldData.get(level).get(fid[0]).orElse(null);
                mid[1] = "field x " + (f == null ? "none" : String.format("%.1f", f.x() - at.getX())) + ", here " + Stasis.rateAt(level, at)
                    + ", 10 east " + Stasis.rateAt(level, at.east(10));
                cart.kill(level);
            });
            return () -> {
                c.check("the cart takes shards", took);
                c.check("in stopped land it starts its field, bound to it: 0.4 round it, stopped 10 off",
                    "grinding true, bound true, here 0.4, 10 east 0.0".equals(mid[0]), mid[0]);
                c.check("moved 10 blocks, its field moved with it", "field x 10.5, here 0.0, 10 east 0.4".equals(mid[1]), mid[1]);
                int dropped = 0;
                for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(14))) {
                    if (e.getItem().is(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get())) dropped += e.getItem().getCount();
                    e.discard();
                }
                c.check("destroyed: its field and binding go, the queued shard drops", FieldData.get(level).get(fid[0]).isEmpty()
                    && !FieldData.get(level).bound().containsKey(fid[0]) && dropped == 1, "dropped " + dropped);
            };
        }, false, true));
        // the stasis rig on EA's quad bike (Baughn 2026-12-30): parked it makes a field 5 blocks out and 2 up and down, on the
        // move it keeps the bike running (no gloves, nobody aboard), without fuel or switched off the bike stops with the land
        CASES.put("stasis_rig_on_a_quad_bike", new Spec(420, (h, c) -> {
            ServerLevel level = h.getLevel();
            var frame = mods.eln.quadbike.VehicleModule.Place.FRAME;
            var q = quadBike(h, new BlockPos(6, 1, 4), 2, true);
            var bare = quadBike(h, new BlockPos(1, 1, 1), 2, false);
            var dry = quadBike(h, new BlockPos(14, 1, 7), 0, true);
            BlockPos at = q.blockPosition();
            int settle = org.erisia.stasis.StasisConfig.freezeTicks();
            double[] fuel = new double[2];
            h.runAtTickTime(settle - 10, () -> {
                c.check("the module fits its place", q.has(frame), "");
                c.check("not parked for long enough yet: no field, but it runs", rigFields(level, at) == 0 && !Stasis.isFrozen(q), rigFields(level, at) + " fields");
                c.check("a bike without the module stands still", Stasis.isFrozen(bare), "");
                c.check("so does one with it and no fuel, and its screen says why", Stasis.isFrozen(dry) && !dry.working(frame) && says(dry, "no_power"), dry.status(frame).toString());
                fuel[0] = q.fuelMb();
            });
            h.runAtTickTime(settle + 30, () -> {
                int running = 0;
                for (BlockPos p : BlockPos.betweenClosed(at.offset(-7, -4, -7), at.offset(7, 5, 7))) if (Stasis.rateAt(level, p) > 0) running++;
                c.check("parked: its field, at a tower's rate, in the two layers over the ground", rigFields(level, at) == 1 && q.working(frame)
                    && Stasis.rateAt(level, at) == org.erisia.stasis.StasisConfig.towerFieldRate() && Stasis.isRunning(level, at.offset(3, 1, 0)) && Stasis.isRunning(level, at.offset(0, 0, -3))
                    && !Stasis.isRunning(level, at.below()) && !Stasis.isRunning(level, at.above(2)) && !Stasis.isRunning(level, at.east(5)), rigFields(level, at) + " fields, working " + q.working(frame));
                c.check("90 blocks run", running == 90, running + "");
                fuel[1] = q.fuelMb();
                c.check("the engine pays for it", q.engineRunning() && fuel[1] < fuel[0], fuel[0] + " -> " + fuel[1]);
                fill(dry, 1);
                c.check("fuel poured into a bike that stands still frees it", !Stasis.isFrozen(dry), "");
                q.setPos(q.getX() + 0.3, q.getY(), q.getZ());
            });
            h.runAtTickTime(settle + 34, () -> {
                c.check("a nudge leaves the field up", rigFields(level, at) == 1 && q.working(frame), "");
                q.setPos(q.getX() + 2, q.getY(), q.getZ());
            });
            h.runAtTickTime(settle + 38, () -> c.check("moved off: the field goes, the bike runs on", rigFields(level, at) == 0 && !q.working(frame) && !Stasis.isFrozen(q), rigFields(level, at) + " fields"));
            // (kept from settling for longer than the engine runs on after its last need)
            h.runAtTickTime(settle + 100, () -> q.setPos(q.getX() + 1, q.getY(), q.getZ()));
            h.runAtTickTime(settle + 102, () -> q.setPos(q.getX() + 0.4, q.getY(), q.getZ()));   // (rolling to a stop)
            h.runAtTickTime(settle + 170, () -> {
                c.check("holding itself alone keeps the engine running", rigFields(level, q.blockPosition()) == 0 && q.engineRunning() && says(q, "settling"), q.status(frame).toString());
                q.setSwitch(frame, false);
            });
            h.runAtTickTime(settle + 174, () -> {
                c.check("switched off: the bike stands still, its engine off, and its screen says so", Stasis.isFrozen(q) && !q.engineRunning() && says(q, "off"), q.status(frame).toString());
                q.setSwitch(frame, true);
            });
            h.runAtTickTime(2 * settle + 185, () -> {
                c.check("switched on and parked: a field again", rigFields(level, q.blockPosition()) == 1 && !Stasis.isFrozen(q) && q.engineRunning(), "");
                c.check("its middle is where the bike came to rest", FieldData.get(level).leased(q.getUUID()) instanceof Field f && Math.abs(f.x() - q.getX()) < 1e-6, q.getX() + "");
                q.setSwitch(frame, false);
            });
            h.runAtTickTime(2 * settle + 190, () -> {
                c.check("switched off with its field up: no field, and it stands still", rigFields(level, q.blockPosition()) == 0 && Stasis.isFrozen(q), "");
                q.setSwitch(frame, true);
            });
            h.runAtTickTime(2 * settle + 195, () -> {
                c.check("switched on where it stood: the field is back at once", rigFields(level, q.blockPosition()) == 1 && !Stasis.isFrozen(q), "");
                q.drain(1e6);
            });
            return () -> {
                c.check("out of fuel: no field, and the bike stands still", rigFields(level, q.blockPosition()) == 0 && Stasis.isFrozen(q) && !q.working(frame), rigFields(level, q.blockPosition()) + " fields");
                q.discard();
                bare.discard();
                dry.discard();
            };
        }, false, true));
        // ... who has no suit still freezes on it: its field never gives a grace period as it goes, whatever took it down, and
        // it takes as long to come up as a freeze does; on a path (15/16 high) the field still covers who stands beside it
        CASES.put("stasis_rig_is_no_suit", new Spec(260, (h, c) -> {
            ServerLevel level = h.getLevel();
            for (int x = 3; x <= 13; x++) for (int z = 1; z <= 7; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.DIRT_PATH);
            var frame = mods.eln.quadbike.VehicleModule.Place.FRAME;
            var q = quadBike(h, new BlockPos(8, 1, 4), 1, true);
            q.setPos(q.getX() + 0.4, q.getY() + 15 / 16.0, q.getZ() + 0.4);
            BlockPos beside = q.blockPosition().east(3);
            int settle = org.erisia.stasis.StasisConfig.freezeTicks();
            ServerPlayer[] p = new ServerPlayer[1];
            h.runAtTickTime(settle + 20, () -> {
                c.check("on a path: the field holds the bike and who stands beside it", rigFields(level, q.blockPosition()) == 1 && Stasis.isRunning(level, q.blockPosition())
                    && Stasis.isRunning(level, beside) && Stasis.isRunning(level, beside.above()), rigFields(level, q.blockPosition()) + " fields");
                p[0] = survivalPlayer(h, new Vec3(11.5, 1.9375, 4.5), true);
            });
            h.runAtTickTime(settle + 25, () -> {
                c.check("the player stands in it", Stasis.isRunning(level, p[0].blockPosition()), p[0].position().toString());
                q.setSwitch(frame, false);
            });
            h.runAtTickTime(settle + 40, () -> c.check("the field gone: no grace period", rigFields(level, q.blockPosition()) == 0 && !Stasis.isRunning(level, p[0].blockPosition())
                && !Freezing.inGrace(p[0]), ""));
            h.runAtTickTime(settle + 41, () -> {
                q.drain(q.fuelMb() - 12);   // (half a minute or less)
                q.setSwitch(frame, true);
            });
            h.runAtTickTime(settle + 75, () -> {
                c.check("switched on where it stood: up again, and the screen warns of the fuel", Stasis.isRunning(level, p[0].blockPosition()) && says(q, "low_fuel"),
                    q.status(frame) + ", " + q.secondsLeft() + " s left");
                q.drain(q.fuelMb() - 0.5);   // (it burns the rest: about a second)
            });
            return () -> {
                c.check("run dry: no field, and no grace period either", rigFields(level, q.blockPosition()) == 0 && !Freezing.inGrace(p[0]), q.fuelMb() + " mB left");
                q.discard();
            };
        }, false, true));
        // ... it leaves no field behind when the bike is unloaded, taken apart or sent to another level, and a loaded bike has its field at once
        CASES.put("stasis_rig_leaves_no_field_behind", new Spec(220, (h, c) -> {
            ServerLevel level = h.getLevel();
            ServerLevel end = level.getServer().getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return () -> { };
            }
            var frame = mods.eln.quadbike.VehicleModule.Place.FRAME;
            var unloads = quadBike(h, new BlockPos(3, 1, 4), 1, true);
            var travels = quadBike(h, new BlockPos(13, 1, 4), 1, true);
            BlockPos a = unloads.blockPosition(), b = travels.blockPosition();
            Entity[] copy = new Entity[2];
            end.setChunkForced(300 >> 4, 0, true);
            c.cleanup.add(() -> {
                for (Entity e : copy) if (e != null) e.discard();
                end.setChunkForced(300 >> 4, 0, false);
            });
            h.runAtTickTime(110, () -> {
                c.check("both have a field", rigFields(level, a) == 1 && rigFields(level, b) == 1, rigFields(level, a) + " " + rigFields(level, b));
                var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess());
                unloads.saveWithoutId(out);
                unloads.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                c.check("unloaded: its field goes", rigFields(level, a) == 0, "");
                var back = unloads.getType().create(level, net.minecraft.world.entity.EntitySpawnReason.LOAD);
                back.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), out.buildResult()));
                back.setUUID(java.util.UUID.randomUUID());
                level.addFreshEntity(back);
                copy[0] = back;
                copy[1] = travels.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(300.5, 4.0625, 0.5), Vec3.ZERO, 0, 0,
                    net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
                c.check("sent to the End: its field goes", rigFields(level, b) == 0 && copy[1] != null, "");
            });
            h.runAtTickTime(116, () -> {
                c.check("loaded: its field is back at once", rigFields(level, a) == 1 && ((mods.eln.quadbike.QuadBike) copy[0]).working(frame), rigFields(level, a) + "");
                ((mods.eln.quadbike.QuadBike) copy[0]).trunk.setItem(mods.eln.quadbike.QuadBike.MODULES + frame.ordinal(), ItemStack.EMPTY);
                c.check("the module taken out: its field goes", rigFields(level, a) == 0, "");
                FieldData.get(level).lease(level, java.util.UUID.randomUUID(), 20, a.getX() + 0.5, a.getY() + 1, a.getZ() + 0.5, org.erisia.stasis.StasisRigItem.RADIUS,
                    new Field.Stretch(2.5, 2.5, 2.5, 2.5), 0.6);
                c.check("a field on lease isn't saved", rigFields(level, a) == 1 && FieldData.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, FieldData.get(level)).getOrThrow()
                    .toString().split("stretch").length - 1 == FieldData.get(level).fields().stream().filter(f -> !f.stretch().isOne()).count() - 1, "");
            });
            return () -> c.check("a lease nobody renews ends", rigFields(level, a) == 0, "");
        }, false, true));
        // ... and where time runs it does nothing, and burns nothing
        // with a trailer its field reaches over a full load, and shrinks again as the trailer is let go
        CASES.put("stasis_rig_covers_a_trailer", new Spec(190, (h, c) -> {
            ServerLevel level = h.getLevel();
            var q = quadBike(h, new BlockPos(12, 1, 4), 2, true);
            q.setYRot(-90);
            BlockPos at = q.blockPosition();
            var t = mods.eln.registry.ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            t.snapTo(q.getX() - 4.7, q.getY(), q.getZ(), -120, 0);
            level.addFreshEntity(t);
            int settle = org.erisia.stasis.StasisConfig.freezeTicks();
            h.runAtTickTime(5, () -> t.hitch(q));
            h.runAtTickTime(settle + 30, () -> {
                int stopped = 0;
                for (BlockPos p : mods.eln.bed.PlotGrid.room(t.carried().bed().plot)) if (!Stasis.isRunning(level, p)) stopped++;
                c.check("the whole deck runs, three high", t.bike() == q && stopped == 0, stopped + " stopped, bike " + t.bike());
                Field f = FieldData.get(level).leased(q.getUUID());
                c.check("so do the bike and who stands beside it, but not the ground", f != null && f.radius() == org.erisia.stasis.StasisRigItem.TRAILER_RADIUS
                    && Stasis.isRunning(level, at) && Stasis.isRunning(level, at.south(2)) && Stasis.isRunning(level, at.east(2)) && !Stasis.isRunning(level, at.below()), f + "");
                t.letGo();
            });
            return () -> {
                c.check("let go: the small field at once", rigFields(level, at) == 1 && q.working(mods.eln.quadbike.VehicleModule.Place.FRAME) && !Stasis.isRunning(level, at.west(6)), rigFields(level, at) + "");
                t.discard();
                q.discard();
            };
        }, false, true));
        CASES.put("stasis_trailer_on_stopped_water", new Spec(60, (h, c) -> {
            ServerLevel level = h.getLevel();
            for (int x = 3; x < 14; x++) for (int z = 1; z < 9; z++) level.setBlockAndUpdate(h.absolutePos(new BlockPos(x, 1, z)), Blocks.WATER.defaultBlockState());
            BlockPos over = h.absolutePos(new BlockPos(8, 2, 4));
            var t = mods.eln.registry.ElnRegistry.QUAD_BIKE_TRAILER_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            t.snapTo(over.getX() + 0.5, over.getY(), over.getZ() + 0.5, -90, 0);
            level.addFreshEntity(t);
            return () -> {
                c.check("stopped", !Stasis.isRunning(level, over.below()), "");
                c.check("a trailer stands on stopped water, as a bike does", t.standing() && Math.abs(t.getY() - over.getY()) < 0.01, t.getY() - over.getY() + " " + t.standing());
                t.discard();
            };
        }, false, true));
        CASES.put("stasis_rig_idle_where_time_runs", new Spec(130, (h, c) -> {
            ServerLevel level = h.getLevel();
            var q = quadBike(h, new BlockPos(3, 2, 4), 1, true);
            double fuel = q.fuelMb();
            return () -> {
                c.check("in a running field: none of its own, the engine off", rigFields(level, q.blockPosition()) == 0 && !q.engineRunning() && q.fuelMb() == fuel,
                    rigFields(level, q.blockPosition()) + " fields, engine " + q.engineRunning() + ", " + fuel + " -> " + q.fuelMb());
                q.discard();
            };
        }));
        // pistons in stopped land (Baughn: "we'll have the piston fail to push"): block events have no time gate, so a
        // piston there fired and its blocks became moving_piston for good (unbreakable: the review of 2026-11-09 saw it
        // in the lab). It doesn't move when it, its head or any block it would move (or the place it would go) is
        // stopped; in running land it works
        CASES.put("pistons_refuse_in_stopped_land", new Spec(30, (h, c) -> {
            ServerLevel level = h.getLevel();
            var up = Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, net.minecraft.core.Direction.UP);
            var east = Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, net.minecraft.core.Direction.EAST);
            BlockPos aBase = new BlockPos(12, 1, 2), bBase = new BlockPos(5, 1, 4), cBase = new BlockPos(2, 1, 2), dBase = new BlockPos(12, 1, 6),
                eBase = new BlockPos(5, 1, 5);
            String where = "running: b base " + Stasis.isRunning(level, h.absolutePos(bBase)) + ", b head " + Stasis.isRunning(level, h.absolutePos(bBase.east()))
                + ", b goal " + Stasis.isRunning(level, h.absolutePos(bBase.east(2))) + ", e base " + Stasis.isRunning(level, h.absolutePos(eBase))
                + ", e head " + Stasis.isRunning(level, h.absolutePos(eBase.east())) + ", e stone " + Stasis.isRunning(level, h.absolutePos(eBase.east(2)))
                + ", a " + Stasis.isRunning(level, h.absolutePos(aBase)) + ", c " + Stasis.isRunning(level, h.absolutePos(cBase.above(2)));
            // a: the lab's case, in stopped land: an upward piston, stone on it, a redstone block put beside it
            h.setBlock(aBase, up);
            h.setBlock(aBase.above(), Blocks.STONE);
            h.setBlock(aBase.east(), Blocks.REDSTONE_BLOCK);
            // b: in the field, pushing a stone across its edge into stopped land
            h.setBlock(bBase, east);
            h.setBlock(bBase.east(), Blocks.STONE);
            h.setBlock(bBase.north(), Blocks.REDSTONE_BLOCK);
            // c: the control, in the field: it pushes
            h.setBlock(cBase, up);
            h.setBlock(cBase.above(), Blocks.STONE);
            h.setBlock(cBase.west(), Blocks.REDSTONE_BLOCK);
            // d: an extended sticky piston in stopped land, unpowered: it keeps its head (and its stone) instead of retracting
            h.setBlock(dBase.above(), Blocks.PISTON_HEAD.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonHeadBlock.FACING,
                net.minecraft.core.Direction.UP).setValue(net.minecraft.world.level.block.piston.PistonHeadBlock.TYPE,
                net.minecraft.world.level.block.state.properties.PistonType.STICKY));
            h.setBlock(dBase.above(2), Blocks.STONE);
            h.setBlock(dBase, Blocks.STICKY_PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING,
                net.minecraft.core.Direction.UP).setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.EXTENDED, true));
            // e: an extended sticky piston in the field whose stone sits across the edge: let go, it retracts without the stone
            h.setBlock(eBase.west(), Blocks.REDSTONE_BLOCK);
            h.setBlock(eBase.east(), Blocks.PISTON_HEAD.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonHeadBlock.FACING,
                net.minecraft.core.Direction.EAST).setValue(net.minecraft.world.level.block.piston.PistonHeadBlock.TYPE,
                net.minecraft.world.level.block.state.properties.PistonType.STICKY));
            h.setBlock(eBase.east(2), Blocks.STONE);
            h.setBlock(eBase, Blocks.STICKY_PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING,
                net.minecraft.core.Direction.EAST).setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.EXTENDED, true));
            h.runAtTickTime(3, () -> h.setBlock(eBase.west(), Blocks.AIR));
            java.util.function.Function<BlockPos, String> at = q -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(h.getBlockState(q).getBlock()).getPath()
                + (h.getBlockState(q).hasProperty(net.minecraft.world.level.block.piston.PistonBaseBlock.EXTENDED)
                    && h.getBlockState(q).getValue(net.minecraft.world.level.block.piston.PistonBaseBlock.EXTENDED) ? "(extended)" : "");
            java.util.function.Function<List<BlockPos>, String> row = l -> String.join(" ", l.stream().map(at).toList());
            return () -> {
                c.check("the layout: b and e's bases and heads run, their far blocks are stopped; a stopped; c runs",
                    "running: b base true, b head true, b goal false, e base true, e head true, e stone false, a false, c true".equals(where), where);
                c.check("a: in stopped land the piston doesn't push; the stone stays", "piston stone air".equals(row.apply(List.of(aBase, aBase.above(), aBase.above(2)))),
                    row.apply(List.of(aBase, aBase.above(), aBase.above(2))));
                c.check("b: in the field it won't push a block into stopped land", "piston stone air".equals(row.apply(List.of(bBase, bBase.east(), bBase.east(2)))),
                    row.apply(List.of(bBase, bBase.east(), bBase.east(2))));
                c.check("c: in the field a piston pushes", "piston(extended) piston_head stone".equals(row.apply(List.of(cBase, cBase.above(), cBase.above(2)))),
                    row.apply(List.of(cBase, cBase.above(), cBase.above(2))));
                c.check("d: in stopped land an extended piston keeps its head", "sticky_piston(extended) piston_head stone".equals(row.apply(List.of(dBase, dBase.above(), dBase.above(2)))),
                    row.apply(List.of(dBase, dBase.above(), dBase.above(2))));
                c.check("e: in the field it retracts but won't pull a stone out of stopped land", "sticky_piston air stone".equals(row.apply(List.of(eBase, eBase.east(), eBase.east(2)))),
                    row.apply(List.of(eBase, eBase.east(), eBase.east(2))));
            };
        }));
        // a grinding quern cart taken to another level leaves no field behind (vanilla's dimension change removes the old
        // entity with setRemoved(CHANGED_DIMENSION), not remove(): its field stayed, free, for ever; review of 2026-11-09);
        // unloaded with its chunk, its field stays and the cart binds it again when it loads
        CASES.put("quern_cart_field_leaves_with_it", new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            ServerLevel end = level.getServer().getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return () -> { };
            }
            java.util.function.Function<BlockPos, org.erisia.stasis.QuernMinecart> grinding = local -> {
                BlockPos at = h.absolutePos(local);
                var cart = org.erisia.stasis.StasisRegistry.QUERN_MINECART_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                cart.setPos(at.getX() + 0.5, at.getY() + 0.0625, at.getZ() + 0.5);
                level.addFreshEntity(cart);
                cart.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
                return cart;
            };
            var travels = grinding.apply(new BlockPos(3, 1, 2));
            var unloads = grinding.apply(new BlockPos(12, 1, 6));
            int[] fid = {Stasis.NO_FIELD, Stasis.NO_FIELD};
            net.minecraft.world.entity.Entity[] copy = new net.minecraft.world.entity.Entity[1];
            Vec3 there = new Vec3(300.5, 4.0625, 0.5);
            end.setChunkForced(300 >> 4, 0, true);
            c.cleanup.add(() -> {
                for (int id : fid) if (id != Stasis.NO_FIELD) FieldData.get(level).remove(level, id);
                if (copy[0] instanceof org.erisia.stasis.QuernMinecart q) {
                    q.quern().takeQueue();
                    q.quern().field(end, false);
                    q.discard();
                }
                if (!travels.isRemoved()) travels.discard();
                end.setChunkForced(300 >> 4, 0, false);
            });
            String[] mid = new String[1];
            h.runAtTickTime(5, () -> {
                fid[0] = travels.quern().fieldId();
                fid[1] = unloads.quern().fieldId();
                mid[0] = "fields " + FieldData.get(level).get(fid[0]).isPresent() + " " + FieldData.get(level).get(fid[1]).isPresent();
                copy[0] = travels.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, there, Vec3.ZERO, 0, 0,
                    net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
                unloads.setRemoved(net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
            });
            return () -> {
                c.check("both carts grind a field in stopped land", "fields true true".equals(mid[0]), mid[0]);
                c.check("the cart arrived in the End", copy[0] != null && copy[0].level() == end && travels.isRemoved(),
                    copy[0] == null ? "no copy" : copy[0].level().dimension().toString());
                c.check("taken to the End: no field left behind here, nor its binding", FieldData.get(level).get(fid[0]).isEmpty()
                    && !FieldData.get(level).bound().containsKey(fid[0]), "field " + fid[0] + " still at "
                    + FieldData.get(level).get(fid[0]).map(f -> f.x() + ", " + f.z()).orElse("-"));
                c.check("unloaded with its chunk: its field stays (it binds it again on load)", FieldData.get(level).get(fid[1]).isPresent());
            };
        }, false, true));
        // a player safe beside a quern cart that drives off gets the usual grace, not an instant statue (FieldData.move)
        CASES.put("quern_cart_move_grace", new Spec(12, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            var cart = org.erisia.stasis.StasisRegistry.QUERN_MINECART_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            cart.setPos(at.getX() + 0.5, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(cart);
            cart.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
            ServerPlayer[] p = {survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), false)};   // (made here: survivalPlayer schedules ticks itself)
            c.cleanup.add(() -> remove(h, p[0]));
            String[] mid = new String[1];
            h.runAtTickTime(6, () -> {
                mid[0] = "safe " + Stasis.isRunning(level, p[0].blockPosition()) + ", grace " + org.erisia.stasis.Freezing.inGrace(p[0]);
                cart.setPos(cart.getX() + 8, cart.getY(), cart.getZ());   // (in the 16-wide test area: past it chunks may not tick)
            });
            return () -> {
                c.check("beside the grinding cart the player is where time runs", mid[0] != null && mid[0].startsWith("safe true"), mid[0]);
                c.check("the cart gone 8 blocks on: stopped there, with grace", !Stasis.isRunning(level, p[0].blockPosition())
                    && org.erisia.stasis.Freezing.inGrace(p[0]), "running " + Stasis.isRunning(level, p[0].blockPosition()) + " at " + p[0].blockPosition().subtract(at).toShortString()
                    + ", cart " + String.format("%.1f", cart.getX() - at.getX()) + ", field " + FieldData.get(level).get(cart.quern().fieldId()).map(f -> String.format("%.1f", f.x() - at.getX())).orElse("none")
                    + ", fields " + FieldData.get(level).fields().size());
                cart.discard();
            };
        }, false, true));
        // a quern cart's train rides along: minecarts near its field's centre aren't frozen even past the field (a furnace
        // cart pushing from behind fell out of its back and froze: AdventurAgent)
        CASES.put("quern_cart_carries_its_train", new Spec(8, (h, c) -> {
            ServerLevel level = h.getLevel();
            for (int x = 1; x <= 14; x++) h.setBlock(new BlockPos(x, 1, 4), Blocks.RAIL);
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            var cart = org.erisia.stasis.StasisRegistry.QUERN_MINECART_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            cart.setPos(at.getX() + 0.5, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(cart);
            cart.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
            var near = net.minecraft.world.entity.EntityTypes.FURNACE_MINECART.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            near.setPos(at.getX() + 5.0, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(near);
            var far = net.minecraft.world.entity.EntityTypes.MINECART.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            far.setPos(at.getX() + 10.5, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(far);
            return () -> {
                c.check("4.5 blocks behind, outside the field, the furnace cart rides along unfrozen", !Stasis.isRunning(level, near.blockPosition())
                    && !Stasis.isFrozen(near), "running " + Stasis.isRunning(level, near.blockPosition()));
                c.check("10 blocks off a minecart stays frozen", Stasis.isFrozen(far));
                cart.discard();
                near.discard();
                far.discard();
            };
        }, false, true));
        // Nero's train in stopped land: a furnace cart pushing a minecart and a quern cart keeps up with them and pushes the
        // whole way (the quern cart is as slow as a furnace cart; the furnace cart rides along unfrozen)
        CASES.put("quern_train_furnace_pushes", new Spec(80, (h, c) -> {
            ServerLevel level = h.getLevel();
            for (int x = 0; x <= 15; x++) h.setBlock(new BlockPos(x, 1, 4), Blocks.RAIL);
            BlockPos at = h.absolutePos(new BlockPos(0, 1, 4));
            var q = org.erisia.stasis.StasisRegistry.QUERN_MINECART_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            q.setPos(at.getX() + 4.5, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(q);
            var m = net.minecraft.world.entity.EntityTypes.MINECART.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            m.setPos(at.getX() + 3.0, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(m);
            var f = net.minecraft.world.entity.EntityTypes.FURNACE_MINECART.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            f.setPos(at.getX() + 1.5, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(f);
            q.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
            StringBuilder tr = new StringBuilder();
            boolean[] froze = new boolean[1];
            h.runAtTickTime(20, () -> f.addFuel(new net.minecraft.world.phys.Vec3(f.getX() - 1, f.getY(), f.getZ()), new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COAL)));
            for (int t = 2; t < 78; t += 4) {
                int tt = t;
                h.runAtTickTime(t, () -> froze[0] |= tt > 22 && Stasis.isFrozen(f));
                h.runAtTickTime(t, () -> tr.append(String.format(" t%d q%.2f(%.2f) m%.2f(%.2f) f%.2f(%.2f%s)", tt, q.getX() - at.getX(), q.getDeltaMovement().x,
                    m.getX() - at.getX(), m.getDeltaMovement().x, f.getX() - at.getX(), f.getDeltaMovement().x, Stasis.isFrozen(f) ? " FROZEN" : "")));
            }
            return () -> {
                c.check("the furnace cart pushes the whole way: never frozen, the train 7+ blocks on, the carts still together",
                    !froze[0] && q.getX() - at.getX() > 11.5 && q.getX() - f.getX() < 3.5, tr.toString());
                q.discard(); m.discard(); f.discard();
            };
        }, false, true));
        // the Quern Boat (λ-Nero 2026-11-09): on stopped water it thaws the water round it and sails, its field going along
        CASES.put("quern_boat_thaws_water", new Spec(60, (h, c) -> {
            ServerLevel level = h.getLevel();
            for (int x = 0; x <= 15; x++)   // (the 16-wide test area: past it chunks may not tick)
                for (int z = 1; z <= 7; z++) {
                    h.setBlock(new BlockPos(x, 1, z), Blocks.WATER);
                    h.setBlock(new BlockPos(x, 2, z), Blocks.AIR);
                }
            BlockPos at = h.absolutePos(new BlockPos(2, 1, 4));
            var boat = org.erisia.stasis.StasisRegistry.QUERN_BOAT_ENTITIES.get("oak").get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            boat.setPos(at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5);
            level.addFreshEntity(boat);
            boat.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.CHARGED_RIFT_SHARD.get()));
            String[] mid = new String[1];
            double[] x0 = new double[1];
            h.runAtTickTime(10, () -> {
                x0[0] = boat.getX();
                mid[0] = "grinding " + boat.quern().grinding() + ", water 2 ahead " + Stasis.rateAt(level, at.east(2)) + ", 10 ahead " + Stasis.rateAt(level, at.east(10));
            });
            for (int t = 11; t < 40; t++) h.runAtTickTime(t, () -> boat.setDeltaMovement(0.35, boat.getDeltaMovement().y, 0));
            return () -> {
                double went = boat.getX() - x0[0];
                BlockPos now = boat.blockPosition();
                c.check("on stopped water it grinds, the water round it runs and farther off it's still",
                    "grinding true, water 2 ahead 0.4, 10 ahead 0.0".equals(mid[0]), mid[0]);
                c.check("pushed along, it sails (not stuck on stilled water) and floats", went > 8 && Math.abs(boat.getY() - (at.getY() + 0.9)) < 0.5,
                    String.format("went %.1f, y %.2f over the water's floor %d", went, boat.getY(), at.getY()));
                c.check("its field went with it: the water ahead of it runs, where it started is still", Stasis.rateAt(level, now.east(2)) > 0
                    && Stasis.rateAt(level, at) == 0, "ahead " + Stasis.rateAt(level, now.east(2)) + ", start " + Stasis.rateAt(level, at));
                boat.discard();
            };
        }, false, true));
        // every vanilla chest boat and raft has a Quern Boat (a new wood in an update would otherwise be left out)
        CASES.put("quern_boat_every_wood", new Spec(1, (h, c) -> {
            List<String> missing = new java.util.ArrayList<>();
            for (var key : net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet()) {
                String p = key.getPath();
                if (!key.getNamespace().equals("minecraft") || !(p.endsWith("_chest_boat") || p.endsWith("_chest_raft"))) continue;
                String wood = p.replaceAll("_chest_(boat|raft)$", "");
                if (!org.erisia.stasis.StasisRegistry.QUERN_BOATS.containsKey(wood)) missing.add(p);
            }
            return () -> c.check("every vanilla chest boat has a Quern Boat", missing.isEmpty(), missing.toString());
        }));
        // a quern cart with no shard in stopped land is a frozen cart; in running land (a tower's field) it waits
        CASES.put("quern_cart_waits_in_a_field", new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));   // (in the test's field)
            h.setBlock(new BlockPos(3, 1, 4), Blocks.RAIL);
            var cart = org.erisia.stasis.StasisRegistry.QUERN_MINECART_ENTITY.get().create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            cart.setPos(at.getX() + 0.5, at.getY() + 0.0625, at.getZ() + 0.5);
            level.addFreshEntity(cart);
            cart.quern().offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
            return () -> {
                c.check("in a running field it waits: no field, nothing spent", !cart.quern().grinding() && cart.quern().fieldId() == Stasis.NO_FIELD
                    && !cart.quern().queueEmpty(), cart.quern().statusText("Quern minecart").getString());
                cart.discard();
            };
        }));
        // inside a faster field (a base) it doesn't spend shards; a hopper fills the queue (4, plus the one ground)
        CASES.put("quern_idle_in_a_field", new Spec(12, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos qp = new BlockPos(3, 1, 4);   // (in the test's field)
            org.erisia.stasis.QuernBlockEntity[] q = new org.erisia.stasis.QuernBlockEntity[1];
            h.setBlock(qp, org.erisia.stasis.StasisRegistry.QUERN.get());
            q[0] = (org.erisia.stasis.QuernBlockEntity) level.getBlockEntity(h.absolutePos(qp));
            q[0].offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
            return () -> {
                c.check("in a running field it waits: no field, nothing spent", q[0] != null && !q[0].grinding() && q[0].fieldId() == Stasis.NO_FIELD
                    && q[0].burning().isEmpty() && !q[0].queueEmpty(), q[0] == null ? "no quern" : q[0].statusText().getString());
                h.setBlock(qp, Blocks.AIR);
            };
        }));
        CASES.put("quern_hopper_and_break", new Spec(130, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos qp = new BlockPos(8, 1, 4);
            h.setBlock(qp, org.erisia.stasis.StasisRegistry.QUERN.get());
            h.setBlock(qp.above(), Blocks.HOPPER);
            var hopper = (net.minecraft.world.level.block.entity.HopperBlockEntity) level.getBlockEntity(h.absolutePos(qp.above()));
            hopper.setItem(0, new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get(), 7));
            var q = (org.erisia.stasis.QuernBlockEntity) level.getBlockEntity(h.absolutePos(qp));
            // the first by hand: the hopper is stopped until the quern's field holds it (then at 0.4: 20 ticks a shard)
            q.offer(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get()));
            String[] mid = new String[1];
            h.runAtTickTime(120, () -> {
                int n = 0;
                for (int i = 0; i < 4; i++) if (!q.queued(i).isEmpty()) n++;
                mid[0] = "grinding " + q.grinding() + ", queued " + n + ", hopper keeps " + hopper.getItem(0).getCount()
                    + ", comparator " + level.getBlockState(h.absolutePos(qp)).getAnalogOutputSignal(level, h.absolutePos(qp), net.minecraft.core.Direction.NORTH);
                level.destroyBlock(h.absolutePos(qp), true);
            });
            return () -> {
                c.check("then a hopper in its field fills the queue: 1 ground + 4 queued, 3 left", "grinding true, queued 4, hopper keeps 3, comparator 15".equals(mid[0]), mid[0]);
                int dropped = 0;
                for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(qp)).inflate(3)))
                    if (e.getItem().is(org.erisia.stasis.StasisRegistry.RIFT_SHARD.get())) dropped += e.getItem().getCount();
                    else if (e.getItem().is(org.erisia.stasis.StasisRegistry.QUERN_ITEM.get())) e.discard();
                c.check("broken: the 4 queued drop, the one ground is spent", dropped == 4, dropped + " dropped");
                c.check("and its field goes", q.fieldId() == Stasis.NO_FIELD);
                for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(h.absolutePos(qp)).inflate(3))) e.discard();
                h.setBlock(qp.above(), Blocks.AIR);
            };
        }, false, true));
        // Baughn 2026-10-21: no tower yard (the option was removed 2026-11-21); a lance core keeps its yard
        CASES.put("tower_yard_off_lance_yard_on", new Spec(20, (h, c) -> {
            tower(h, new BlockPos(12, 1, 6), 0);                                   // unpowered: no field
            var nearTower = eaSix(h, new BlockPos(12, 1, 4), 4 + (32 << 6));
            var lanceCore = lance(h, c, new BlockPos(3, 1, 4), 2, Direction.WEST, 1);
            var nearLance = eaSix(h, new BlockPos(4, 1, 4), 4 + (32 << 6));
            return () -> {
                org.erisia.stasis.NodeFreezer.pass();
                c.check("a cable beside an unpowered tower stays stopped", org.erisia.stasis.NodeFreezer.isFrozen(nearTower.sixNode));
                c.check("a cable beside a lance core runs", lanceCore != null && !org.erisia.stasis.NodeFreezer.isFrozen(nearLance.sixNode));
            };
        }, false, true));
        // the yard keeps wiring, not machinery, and reaches 6 blocks (a bare lance core: the yard needs no rift)
        CASES.put("ea_lance_yard_keeps_cables", new Spec(30, (h, c) -> {
            lance(h, c, new BlockPos(12, 1, 6), 0, Direction.WEST, 0);
            var cable = eaSix(h, new BlockPos(12, 1, 4), 4 + (32 << 6));
            var src = eaSix(h, new BlockPos(11, 1, 4), 0 + (3 << 6));
            var far = eaSix(h, new BlockPos(3, 1, 2), 4 + (32 << 6));            // 9 blocks from the core
            return () -> {
                org.erisia.stasis.NodeFreezer.pass();
                c.check("next to the core the cable runs", !org.erisia.stasis.NodeFreezer.isFrozen(cable.sixNode));
                c.check("a source is machinery: stopped", org.erisia.stasis.NodeFreezer.isFrozen(src.sixNode));
                c.check("9 blocks away a cable is stopped", org.erisia.stasis.NodeFreezer.isFrozen(far.sixNode));
            };
        }, false, true));
        // a player's report: an energy exporter powering the tower from its signal-input side set the radius by signal (any
        // EA node there counted as a signal); only a real signal connection does now: an EA Signal Source there does
        CASES.put("ea_tower_signal_input_only_by_signal", new Spec(30, (h, c) -> {
            BlockPos base = new BlockPos(6, 1, 6);
            var tower = tower(h, base, 0);
            ServerLevel level = h.getLevel();
            BlockPos core = h.absolutePos(base), in = core.relative(tower.facing().getClockWise());
            var d = mods.eln.registry.batch.Wp11Content.elnToOtherLvu;
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            var towards = net.minecraft.core.Direction.getApproximateNearest(core.getX() - in.getX(), 0, core.getZ() - in.getZ());
            float yaw = player.getYRot(), pitch = player.getXRot();
            player.setYRot(towards.toYRot());
            player.setXRot(0f);
            try {
                if (((mods.eln.node.transparent.TransparentNodeItem) d.parentItem).placeAt(d.newItemStack(), player, level, in, mods.eln.misc.Direction.YN) == null)
                    throw new IllegalStateException("placing the exporter failed");
            } finally {
                player.setYRot(yaw);
                player.setXRot(pitch);
            }
            boolean[] exporterSets = {true};
            h.runAtTickTime(12, () -> {
                exporterSets[0] = tower.signalSetForTests();
                level.removeBlock(in, false);
                var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(in, level));
                if (n != null) n.onBreakBlock();
                eaSix(h, h.relativePos(in), 1 + (3 << 6));   // (a Signal Source)
            });
            return () -> {
                c.check("an energy exporter on the input side doesn't set the radius", !exporterSets[0]);
                c.check("a signal source there does", tower.signalSetForTests());
            };
        }));
        // stopped water and lava are solid; stopped lava hurts like magma and doesn't ignite. An enderman (unbound,
        // so it moves) dropped onto each; outside the field both fluids are stopped
        // Builder's report (Baughn msg 1567710882534789132): a waterlogged EA energy exporter broken in stopped time didn't
        // drop. It did, into the block of water it left, which is solid in stopped land: frozen in there, out of reach.
        // An item appearing inside a stopped liquid now moves to the nearest free space beside it
        CASES.put("drop_from_a_waterlogged_block_is_reachable", new Spec(10, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos p = h.absolutePos(new BlockPos(12, 1, 4));
            level.setBlockAndUpdate(p, Blocks.WATER.defaultBlockState());
            var d = mods.eln.registry.batch.Wp11Content.elnToOtherLvu;
            var fake = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            var n = ((mods.eln.node.transparent.TransparentNodeItem) d.parentItem).placeAt(d.newItemStack(), fake, level, p, mods.eln.misc.Direction.YN);
            if (n == null) throw new IllegalStateException("placing the exporter failed");
            boolean waterlogged = level.getBlockState(p).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED);
            ServerPlayer player = survivalPlayer(h, new Vec3(10.5, 1.0, 4.5), true);
            player.gameMode.destroyBlock(p);
            return () -> {
                var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(p).inflate(2));
                c.check("the exporter stood waterlogged in stopped land", waterlogged && !Stasis.isRunning(level, p));
                c.check("breaking it left its water", !level.getFluidState(p).isEmpty(), level.getBlockState(p).toString());
                c.check("it dropped", drops.size() == 1, drops.toString());
                if (drops.size() == 1) {
                    var at = drops.get(0).blockPosition();
                    c.check("the drop isn't inside the stopped water", level.getFluidState(at).isEmpty()
                        && level.getBlockState(at).getCollisionShape(level, at).isEmpty(), at + " " + level.getBlockState(at));
                    c.check("beside where it stood, on the breaker's side", at.distManhattan(p) == 1 && at.getX() < p.getX(), at.toString());
                }
                drops.forEach(Entity::discard);
                remove(h, player);
            };
        }));
        CASES.put("stopped_fluids_are_solid", new Spec(5, (h, c) -> {
            h.setBlock(new BlockPos(12, 1, 2), Blocks.WATER);
            h.setBlock(new BlockPos(12, 1, 6), Blocks.LAVA);
            h.setBlock(new BlockPos(3, 1, 2), Blocks.WATER);
            h.setBlock(new BlockPos(12, 1, 4), Blocks.SEAGRASS);
            h.setBlock(new BlockPos(3, 1, 4), Blocks.SEAGRASS);
            var pig = (net.minecraft.world.entity.LivingEntity) h.spawn(EntityTypes.PIG, new Vec3(12.5, 2.0, 6.5));
            return () -> {
                ServerLevel level = h.getLevel();
                var ctx = net.minecraft.world.phys.shapes.CollisionContext.of(pig);
                BlockPos water = h.absolutePos(new BlockPos(12, 1, 2)), lava = h.absolutePos(new BlockPos(12, 1, 6));
                BlockPos waterIn = h.absolutePos(new BlockPos(3, 1, 2));
                BlockPos grass = h.absolutePos(new BlockPos(12, 1, 4)), grassIn = h.absolutePos(new BlockPos(3, 1, 4));
                var full = net.minecraft.world.phys.shapes.Shapes.block();
                c.check("stopped water is solid to entities", level.getBlockState(water).getCollisionShape(level, water, ctx).equals(full));
                c.check("stopped lava is solid to entities", level.getBlockState(lava).getCollisionShape(level, lava, ctx).equals(full));
                c.check("running water isn't", level.getBlockState(waterIn).getCollisionShape(level, waterIn, ctx).isEmpty());
                // Baughn 2026-10-29: stilled EA reservoir cells weren't walkable: any stopped fluid cell without a shape of its own
                c.check("stopped seagrass is solid to entities", level.getBlockState(grass).getCollisionShape(level, grass, ctx).equals(full));
                c.check("running seagrass isn't", level.getBlockState(grassIn).getCollisionShape(level, grassIn, ctx).isEmpty());
                // the reported block: an EA reservoir's partial surface cell (only in EA builds with reservoirs)
                var res = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.Identifier.parse("eln:reservoir_water"));
                if (res.isPresent()) {
                    BlockPos cell = h.absolutePos(new BlockPos(13, 1, 4));
                    net.minecraft.world.level.block.state.BlockState st = res.get().defaultBlockState();
                    if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.LEVEL_FLOWING))
                        st = st.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LEVEL_FLOWING, 4);
                    level.setBlock(cell, st, 2);
                    c.check("a stopped EA reservoir surface cell is solid to entities", level.getBlockState(cell).getCollisionShape(level, cell, ctx).equals(full),
                        level.getBlockState(cell).toString());
                }
                float before = pig.getHealth();
                level.getBlockState(lava).getBlock().stepOn(level, lava, level.getBlockState(lava), pig);
                c.check("standing on stopped lava hurts like magma", pig.getHealth() < before, before + " -> " + pig.getHealth());
                c.check("and doesn't set it on fire", !pig.isOnFire());
                pig.discard();
            };
        }));
        // endermen, the dragon and the warden ignore stasis
        CASES.put("enderman_unbound", new Spec(20, (h, c) -> {
            // with AI on: a mob without AI doesn't fall at all, stopped or not
            Entity ender = h.spawn(EntityTypes.ENDERMAN, new Vec3(12.5, 3.0, 2.5));
            Entity pig = h.spawn(EntityTypes.PIG, new Vec3(12.5, 3.0, 6.0));
            double ey = ender.getY(), py = pig.getY();
            return () -> {
                c.check("outside: the enderman fell (not stopped)", ender.getY() < ey - 1.0, String.format("%.2f -> %.2f", ey, ender.getY()));
                c.check("outside: the pig hangs", pig.getY() == py, String.format("%.2f -> %.2f", py, pig.getY()));
                ender.discard();
                pig.discard();
            };
        }));

        // unbound types spawn naturally in stopped land (a zombie still can't), and endermen don't take blocks there
        CASES.put("enderman_spawns_and_doesnt_grief_in_stopped_land", new Spec(2, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            Vec3 out = h.absoluteVec(new Vec3(12.5, 1.0, 2.5)), in = h.absoluteVec(new Vec3(3.5, 1.0, 2.5));
            var ender = EntityTypes.ENDERMAN.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
            var zombie = EntityTypes.ZOMBIE.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
            ender.snapTo(out.x, out.y, out.z, 0, 0);
            zombie.snapTo(out.x, out.y, out.z, 0, 0);
            var diff = level.getCurrentDifficultyAt(BlockPos.containing(out));
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(ender, level, diff, net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(zombie, level, diff, net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
            c.check("stopped land: an enderman may spawn", !ender.isSpawnCancelled());
            // ... but only a few near each other (else endermen fill the monster cap): the cap's worth of them already here
            var crowd = new java.util.ArrayList<net.minecraft.world.entity.Entity>();
            for (int i = 0; i < org.erisia.stasis.StasisConfig.stoppedLandEndermenForTests(); i++)
                crowd.add(h.spawn(EntityTypes.ENDERMAN, new Vec3(13.5, 1.0, 6.5)));
            var late = EntityTypes.ENDERMAN.create(level, net.minecraft.world.entity.EntitySpawnReason.SPAWNER);
            late.snapTo(out.x + 20, out.y, out.z + 20, 0, 0);
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(late, level, diff, net.minecraft.world.entity.EntitySpawnReason.SPAWNER, null);
            c.check("stopped land: not past the cap nearby (" + crowd.size() + ")", late.isSpawnCancelled());
            crowd.forEach(net.minecraft.world.entity.Entity::discard);
            late.discard();
            c.check("stopped land: a zombie may not", zombie.isSpawnCancelled());
            var rules = level.getGameRules();
            boolean was = rules.get(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING);
            rules.set(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING, true, level.getServer());
            c.cleanup.add(() -> rules.set(net.minecraft.world.level.gamerules.GameRules.MOB_GRIEFING, was, level.getServer()));
            c.check("stopped land: the enderman can't take blocks", !net.neoforged.neoforge.event.EventHooks.canEntityGrief(level, ender));
            ender.snapTo(in.x, in.y, in.z, 0, 0);
            c.check("in the field: it can", net.neoforged.neoforge.event.EventHooks.canEntityGrief(level, ender));
            ender.discard();
            zombie.discard();
        }));

        // Baughn: phantoms belong to stopped time: unbound, spawned only over players out in stopped land, they never
        // target anyone in a field and turn away from it
        CASES.put("phantoms_belong_to_stopped_land", new Spec(100, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 out = h.absoluteVec(new Vec3(13.5, 2.0, 4.5)), in = h.absoluteVec(new Vec3(3.5, 2.0, 4.5));
            var diff = level.getCurrentDifficultyAt(BlockPos.containing(out));
            var a = EntityTypes.PHANTOM.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
            var b = EntityTypes.PHANTOM.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
            a.snapTo(out.x, out.y, out.z, 0, 0);
            b.snapTo(in.x, in.y, in.z, 0, 0);
            org.erisia.stasis.StasisEvents.testForgetUnboundCounts();
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(a, level, diff, net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
            net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(b, level, diff, net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
            c.check("a phantom may spawn in stopped land", !a.isSpawnCancelled());
            c.check("not in a field", b.isSpawnCancelled());
            c.check("it is unbound (never frozen)", !Stasis.isFrozen(a));
            a.discard();
            b.discard();
            ServerPlayer inside = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            ServerPlayer outside = survivalPlayer(h, new Vec3(13.5, 1.0, 6.5), true);
            var evIn = new net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent(inside, 1);
            var evOut = new net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent(outside, 1);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(evIn);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(evOut);
            c.check("no phantoms for a player in a field", evIn.getResult() == net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent.Result.DENY);
            c.check("vanilla's rules for one out in stopped land", evOut.getResult() == net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent.Result.DEFAULT);
            // one flying at the field from outside: it never gets in, and can't target the player inside
            var ph = h.spawn(EntityTypes.PHANTOM, new Vec3(14.5, 2.5, 4.5));
            ph.setDeltaMovement(-0.8, 0, 0);
            ph.anchorPoint = h.absolutePos(new BlockPos(3, 3, 4));   // (it circles a point inside the field)
            ph.moveTargetPoint = h.absoluteVec(new Vec3(3.5, 3, 4.5));
            ph.setTarget(inside);
            c.check("it can't target a player in the field", ph.getTarget() == null);
            boolean[] got = {false};
            double[] minX = {Double.MAX_VALUE}, moved = {0};
            int[] ticks = {0};
            Vec3 start = ph.position();
            h.onEachTick(() -> {
                ticks[0]++;
                if (ph.isRemoved()) return;
                minX[0] = Math.min(minX[0], ph.getX() - h.absoluteVec(Vec3.ZERO).x);
                moved[0] = Math.max(moved[0], ph.position().distanceTo(start));
                if (Stasis.isRunning(level, ph.blockPosition())) got[0] = true;
            });
            return () -> {
                // (where it flies is its AI's random circling round an anchor that Stasis moves away from the field: so
                // "toward the field" was a coin toss; that it flies at all is what says it isn't frozen)
                c.check("it flew (it isn't frozen)", moved[0] > 1, String.format("at most %.2f blocks from its start in %d ticks, nearest x %.2f", moved[0], ticks[0], minX[0]));
                c.check("it never flew into the field", !got[0], String.format("nearest x %.2f (local; the field ends near 7.7)", minX[0]));
                ph.discard();
                remove(h, inside);
                remove(h, outside);
            };
        }, true, true));

        // ---- rift fauna (notes/fauna/PLAN.md, F1) ----
        // dread: 0 where time runs, the pocket's weight in strata mist, a storm's in storm rift; nothing in plain stopped land
        // λ-Nero: endermen near rifts ignore the light rule (a rift stopped at noon); elsewhere in stopped land vanilla's
        // rules (dark only). A violet pocket (dread 0.7) in daylight, open sky over the test floor
        // Baughn: frozen mobs take at most half the mob cap; the extra go, farthest from players first, none near one
        CASES.put("frozen_mobs_trimmed_far_from_players", new Spec(2, (h, c) -> {
            ServerLevel level = h.getLevel();
            // (as natural spawns: the test helper's spawn makes them persistent, which vanilla doesn't count either)
            java.util.function.Function<Vec3, net.minecraft.world.entity.Mob> zombie = at -> {
                var z = EntityTypes.ZOMBIE.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
                Vec3 w = h.absoluteVec(at);
                z.snapTo(w.x, w.y, w.z, 0, 0);
                level.addFreshEntity(z);
                return z;
            };
            net.minecraft.world.entity.Mob near = zombie.apply(new Vec3(13.5, 1.0, 2.5));
            net.minecraft.world.entity.Mob far1 = zombie.apply(new Vec3(14.5, 1.0, 6.5));
            net.minecraft.world.entity.Mob named = zombie.apply(new Vec3(12.5, 1.0, 6.5));
            named.setCustomName(net.minecraft.network.chat.Component.literal("Kept"));
            // far from any real player: move far1 well away (no chunk needed for the check); a test player beside "near"
            ServerPlayer p = survivalPlayer(h, new Vec3(13.5, 1.0, 1.5), true);
            c.cleanup.add(() -> remove(h, p));
            c.cleanup.add(() -> { near.discard(); far1.discard(); named.discard(); });
            return () -> {
                c.check("all three frozen", org.erisia.stasis.Stasis.isFrozen(near) && org.erisia.stasis.Stasis.isFrozen(far1),
                    org.erisia.stasis.Stasis.isFrozen(near) + " " + org.erisia.stasis.Stasis.isFrozen(far1));
                c.check("a named one doesn't count", !org.erisia.stasis.FrozenMobCap.counts(named) && org.erisia.stasis.FrozenMobCap.counts(far1));
                far1.setPos(far1.getX() + 200, far1.getY(), far1.getZ());   // (out of the player's reach)
                // keep none of this test's two (only these: other tests' frozen mobs are left out)
                int gone = org.erisia.stasis.FrozenMobCap.trim(java.util.List.of(near, far1), 0, java.util.List.of(p));
                c.check("the far one went", far1.isRemoved() && gone == 1, "" + gone);
                c.check("the one near a player stays", !near.isRemoved());
            };
        }));
        CASES.put("enderman_ignores_light_near_rifts", new Spec(2, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB violet = new AABB(h.absoluteVec(new Vec3(10, 1, 0)), h.absoluteVec(new Vec3(14, 4, 4)));
            org.erisia.stasis.Pockets.TEST.put(violet, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.VIOLET, 0.6f, 1000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(violet));
            return () -> {
                java.util.function.BiFunction<Vec3, Boolean, net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck.Result> check = (at, light) -> {
                    var ender = EntityTypes.ENDERMAN.create(level, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
                    ender.snapTo(at.x, at.y, at.z, 0, 0);
                    var ev = new net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck(ender, level,
                        net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(ev);
                    ender.discard();
                    return ev.getResult();
                };
                Vec3 near = h.absoluteVec(new Vec3(12.5, 1.0, 2.5)), plain = h.absoluteVec(new Vec3(6.5, 1.0, 6.5));
                BlockPos np = BlockPos.containing(near);
                c.check("the pocket is dread >= 0.5", org.erisia.stasis.Dread.at(level, np.getX(), np.getY(), np.getZ()) >= 0.5f,
                    "" + org.erisia.stasis.Dread.at(level, np.getX(), np.getY(), np.getZ()));
                // (a neighbouring test's endermen may share the 32-block cell and fill its count: room for these two)
                int cap = org.erisia.stasis.StasisConfig.testUnboundCap(1000);
                org.erisia.stasis.StasisEvents.testForgetUnboundCounts();
                var r = check.apply(near, true);
                c.check("near the rift: an enderman spawns whatever the light", r == net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck.Result.SUCCEED, "" + r);
                var r2 = check.apply(plain, true);
                c.check("plain stopped land: vanilla's rules (not forced)", r2 != net.neoforged.neoforge.event.entity.living.MobSpawnEvent.PositionCheck.Result.SUCCEED, "" + r2);
                org.erisia.stasis.StasisConfig.testUnboundCap(cap);
                org.erisia.stasis.StasisEvents.testForgetUnboundCounts();
            };
        }));
        CASES.put("fauna_dread", new Spec(2, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB mist = new AABB(h.absoluteVec(new Vec3(10, 1, 0)), h.absoluteVec(new Vec3(12, 3, 3)));
            AABB storm = new AABB(h.absoluteVec(new Vec3(13, 1, 5)), h.absoluteVec(new Vec3(16, 3, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 1000));
            org.erisia.stasis.Storms.TEST.put(storm, 2);
            c.cleanup.add(() -> { org.erisia.stasis.Pockets.TEST.remove(mist); org.erisia.stasis.Storms.TEST.remove(storm); });
            return () -> {
                BlockPos in = h.absolutePos(new BlockPos(3, 1, 4)), plain = h.absolutePos(new BlockPos(12, 1, 4));
                BlockPos m = h.absolutePos(new BlockPos(11, 1, 1)), st = h.absolutePos(new BlockPos(14, 1, 6));
                c.check("in the field: none", org.erisia.stasis.Dread.at(level, in.getX(), in.getY(), in.getZ()) == 0);
                c.check("plain stopped land: none", org.erisia.stasis.Dread.at(level, plain.getX(), plain.getY(), plain.getZ()) == 0);
                float dm = org.erisia.stasis.Dread.at(level, m.getX(), m.getY(), m.getZ()), ds = org.erisia.stasis.Dread.at(level, st.getX(), st.getY(), st.getZ());
                c.check("strata mist: 0.35", Math.abs(dm - 0.35f) < 1e-4, "" + dm);
                c.check("storm rift: 0.9", Math.abs(ds - 0.9f) < 1e-4, "" + ds);
            };
        }));
        // a healthy field is a wall: Static after a player inside never gets in (λ-Nero), and presses on the shield
        CASES.put("fauna_field_is_a_wall", new Spec(100, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));   // (dread, so it doesn't fade)
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            var f = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(11, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            boolean[] got = {false};
            h.onEachTick(() -> {
                if (!f.isRemoved() && Stasis.isRunning(level, f.blockPosition())) got[0] = true;
            });
            return () -> {
                c.check("it's still there", !f.isRemoved());
                c.check("it never stood where time runs", !got[0]);
                c.check("it came up to the shield", f.getX() < h.absoluteVec(new Vec3(10.5, 0, 0)).x, String.format("x %.2f (local)", f.getX() - h.absoluteVec(Vec3.ZERO).x));
                f.discard();
                remove(h, p);
            };
        }, true, true));   // (isolated: a player freezing in a neighbouring test dissolves fauna within 48 blocks)
        // a failing field lets them in (λ-Nero)
        CASES.put("fauna_failing_field_lets_in", new Spec(30, (h, c) -> {
            ServerLevel level = h.getLevel();
            var fd = FieldData.get(level);
            Field def = fd.fields().stream().filter(x -> x.containsBlock(h.absolutePos(new BlockPos(3, 1, 4)).getX(), h.absolutePos(new BlockPos(3, 1, 4)).getY(),
                h.absolutePos(new BlockPos(3, 1, 4)).getZ())).findFirst().orElseThrow();
            fd.update(level, def.id(), x -> x.withFailing(0.8));
            var f = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(3, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            Vec3 at = f.position();
            return () -> {
                c.check("inside the failing field it stays", !f.isRemoved() && f.position().distanceTo(at) < 3, f.position().toString());
                f.discard();
            };
        }, true, true));   // (isolated: a player freezing in a neighbouring test, within 48 blocks, dissolves it)
        // a field growing over them: they escape outward or dissolve, never stay where time runs (Baughn)
        CASES.put("fauna_field_grows_over_them", new Spec(30, (h, c) -> {
            ServerLevel level = h.getLevel();
            var list = new java.util.ArrayList<org.erisia.stasis.RiftFauna>();
            for (int i = 0; i < 6; i++) list.add(org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(9 + (i % 3), 1, 2 + (i / 3) * 3)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get()));
            h.runAtTickTime(5, () -> field(h, c, new Vec3(3.5, 2.5, 4.5), 9.5, 1.0));
            return () -> {
                long inRunning = list.stream().filter(f -> !f.isRemoved() && Stasis.isRunning(level, f.blockPosition())).count();
                long gone = list.stream().filter(net.minecraft.world.entity.Entity::isRemoved).count();
                c.check("none stand where time runs", inRunning == 0, inRunning + " of 6");
                c.check("some escaped or dissolved", gone + list.stream().filter(f -> !f.isRemoved()).count() == 6, gone + " dissolved");
                list.forEach(net.minecraft.world.entity.Entity::discard);
            };
        }));
        // no dread under it (plain stopped land): it dissolves after FADE_TICKS
        CASES.put("fauna_fades_without_dread", new Spec(org.erisia.stasis.RiftFauna.FADE_TICKS + 40, (h, c) -> {
            var f = org.erisia.stasis.FaunaSpawner.spawn(h.getLevel(), h.absolutePos(new BlockPos(12, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            return () -> {
                c.check("it dissolved", f.isRemoved());
                f.discard();
            };
        }));
        // the spawner: spawns in dread, up to the cap, nothing past it
        CASES.put("fauna_spawner_caps", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            Vec3 o = h.absoluteVec(new Vec3(12.5, 1.0, 4.5));
            AABB mist = new AABB(o, o).inflate(60, 20, 60);
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.RIFT, 1f, 100000));
            org.erisia.stasis.FaunaSpawner.testChance = 1.0;
            org.erisia.stasis.FaunaSpawner.testSpot = pl -> h.absolutePos(new BlockPos(10 + pl.getRandom().nextInt(6), 1, 1 + pl.getRandom().nextInt(6)));
            c.cleanup.add(() -> {
                org.erisia.stasis.Pockets.TEST.remove(mist);
                org.erisia.stasis.FaunaSpawner.testChance = Double.NaN;
                org.erisia.stasis.FaunaSpawner.testSpot = null;
            });
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), false);
            return () -> {
                // (fauna left from earlier tests nearby would count against the cap)
                level.getEntitiesOfClass(org.erisia.stasis.RiftFauna.class, new AABB(p.blockPosition()).inflate(64)).forEach(Entity::discard);
                int made = 0;
                for (int i = 0; i < 20; i++) made += org.erisia.stasis.FaunaSpawner.step(level, p, level.getGameTime());
                var near = level.getEntitiesOfClass(org.erisia.stasis.RiftFauna.class, new AABB(p.blockPosition()).inflate(64));
                c.check("it spawned some", made > 0, "made " + made);
                c.check("no more than the cap (2) near the player", near.size() <= 2, near.size() + " near");
                near.forEach(net.minecraft.world.entity.Entity::discard);
                remove(h, p);
            };
        }, true, true));   // (isolated: the other fauna tests' Static would count against the cap)
        // fauna by the shield raise the tower's draw (λ-Nero): 0.5 each, outside the field only
        CASES.put("fauna_press_on_the_shield", new Spec(3, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos in = h.absolutePos(new BlockPos(3, 1, 4));
            Field def = FieldData.get(level).fields().stream().filter(x -> x.containsBlock(in.getX(), in.getY(), in.getZ())).findFirst().orElseThrow();
            var a = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(9, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            var b = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(9, 1, 2)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            var far = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(15, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            return () -> {
                double pr = org.erisia.stasis.TowerBlockEntity.faunaPressureForTests(level, def);
                c.check("two by the shield: +1.0", Math.abs(pr - 1.0) < 1e-9, "" + pr);
                a.discard(); b.discard(); far.discard();
            };
        }, true, true));   // (isolated: a player freezing in a neighbouring test, within 48 blocks, dissolves them)
        // Grip Gloves (todo #160): the thing a suited, gloved player rides ticks in stopped land; nothing else does.
        // (The mock player doesn't steer: an unsaddled mount is the server's to move, so "it ticks" shows as "it falls".)
        CASES.put("grip_mount_ticks_in_stopped_land", new Spec(60, (h, c) -> {
            java.util.function.BiFunction<Double, Double, ServerPlayer> rider = (x, charge) -> {
                ServerPlayer p = survivalPlayer(h, new Vec3(x, 4.0, 4.5), true);
                wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                    org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
                if (charge >= 0) {
                    ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
                    org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, charge);
                    p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
                }
                return p;
            };
            double full = org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergyMax(ItemStack.EMPTY);
            ServerPlayer gloved = rider.apply(2.5, full), bare = rider.apply(5.5, -1.0), flat = rider.apply(8.5, 0.0);
            var pigs = new net.minecraft.world.entity.Entity[4];
            double[] y0 = new double[4];
            ServerPlayer[] riders = {gloved, bare, flat, null};
            for (int i = 0; i < 4; i++) {
                pigs[i] = h.spawn(EntityTypes.PIG, new Vec3(2.5 + 3 * i, 4.0, 4.5));
                y0[i] = pigs[i].getY();
                if (riders[i] != null) riders[i].startRiding(pigs[i], true, false);
            }
            return () -> {
                double[] fell = new double[4];
                for (int i = 0; i < 4; i++) fell[i] = y0[i] - pigs[i].getY();
                var fr = org.erisia.stasis.StasisRegistry.FROZEN.get();
                ItemStack g = gloved.getOffhandItem();
                double used = full - org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(g);
                c.check("the gloved rider's mount ticks: it fell, and is not frozen", fell[0] > 2 && !pigs[0].getData(fr) && gloved.getVehicle() == pigs[0],
                    String.format("fell %.2f, frozen %s", fell[0], pigs[0].getData(fr)));
                c.check("without gloves the mount stays frozen", Math.abs(fell[1]) < 0.01 && pigs[1].getData(fr), String.format("fell %.2f, frozen %s", fell[1], pigs[1].getData(fr)));
                c.check("with empty gloves the mount stays frozen", Math.abs(fell[2]) < 0.01 && pigs[2].getData(fr), String.format("fell %.2f, frozen %s", fell[2], pigs[2].getData(fr)));
                c.check("an unridden pig nearby stays frozen", Math.abs(fell[3]) < 0.01 && pigs[3].getData(fr), String.format("fell %.2f, frozen %s", fell[3], pigs[3].getData(fr)));
                c.check("the gloves paid LIVING_W for the living mount (2 to 4 s in 60 ticks)", used >= 2 * org.erisia.stasis.GripGlovesItem.LIVING_W - 1 && used <= 4 * org.erisia.stasis.GripGlovesItem.LIVING_W + 1,
                    String.format("%.1f J at %.0f W", used, org.erisia.stasis.GripGlovesItem.LIVING_W));
                for (var p : pigs) p.discard();
                remove(h, gloved); remove(h, bare); remove(h, flat);
            };
        }, false, true));
        // a second passenger that is not a player stays frozen, and is carried
        CASES.put("grip_passenger_stays_frozen", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 3.5, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, org.erisia.stasis.GripGlovesItem.STORE_J);
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            var camel = h.spawn(EntityTypes.CAMEL, new Vec3(4.5, 3.5, 4.5));
            var pig = h.spawn(EntityTypes.PIG, new Vec3(4.5, 3.5, 4.5));
            double y0 = camel.getY();
            p.startRiding(camel, true, false);
            pig.startRiding(camel, true, false);
            double[] seated = new double[1];   // (the pig's height once it sits on the camel, before the camel has fallen far)
            h.runAtTickTime(1, () -> seated[0] = pig.getY());
            return () -> {
                var fr = org.erisia.stasis.StasisRegistry.FROZEN.get();
                c.check("the camel is the player's mount and ticks: it fell", camel.getFirstPassenger() == p && y0 - camel.getY() > 1.5 && !camel.getData(fr),
                    String.format("fell %.2f, frozen %s, first passenger %s", y0 - camel.getY(), camel.getData(fr), camel.getFirstPassenger()));
                c.check("the pig behind stays frozen, and is carried down", pig.getVehicle() == camel && pig.getData(fr) && seated[0] - pig.getY() > 1.5,
                    String.format("frozen %s, went down %.2f from its seat, vehicle %s", pig.getData(fr), seated[0] - pig.getY(), pig.getVehicle()));
                pig.discard(); camel.discard();
                remove(h, p);
            };
        }, false, true));
        // run-out: gloves with less than a second's charge hold the mount until the first draw, then it freezes
        CASES.put("grip_runs_out", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, 30);
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            var pig = h.spawn(EntityTypes.PIG, new Vec3(4.5, 1.0, 4.5));
            p.startRiding(pig, true, false);
            var fr = org.erisia.stasis.StasisRegistry.FROZEN.get();
            boolean[] early = new boolean[1];
            h.runAtTickTime(5, () -> early[0] = pig.getData(fr));
            return () -> {
                double e = org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(p.getOffhandItem());
                c.check("with charge the mount runs", !early[0]);
                c.check("at zero the mount is frozen where it is; the rider is still on it", e == 0 && pig.getData(fr) && p.getVehicle() == pig,
                    String.format("%.1f J, frozen %s", e, pig.getData(fr)));
                pig.discard();
                remove(h, p);
            };
        }, false, true));
        // the first charged pair counts (AdventurAgent 2026-11-22: an empty pair in the off hand stopped the mount while
        // full pairs were worn in Curios): an empty off-hand pair and a charged main-hand pair hold the mount, and the
        // charged pair pays. (No Curios on the test server: its slots take the same rule, after the hands.)
        CASES.put("grip_first_charged_pair", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            var gloves = org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get();
            ItemStack empty = new ItemStack(gloves), full = new ItemStack(gloves);
            gloves.setEnergy(full, org.erisia.stasis.GripGlovesItem.STORE_J);
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, empty);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, full);
            var pig = h.spawn(EntityTypes.PIG, new Vec3(4.5, 4.0, 4.5));
            p.startRiding(pig, true, false);
            var fr = org.erisia.stasis.StasisRegistry.FROZEN.get();
            double y0 = pig.getY();
            return () -> {
                c.check("the charged pair in the main hand holds the mount past the empty one in the off hand",
                    !pig.getData(fr) && y0 - pig.getY() > 1, String.format("frozen %s, fell %.2f", pig.getData(fr), y0 - pig.getY()));
                c.check("and pays for it", gloves.getEnergy(p.getMainHandItem()) < org.erisia.stasis.GripGlovesItem.STORE_J && gloves.getEnergy(p.getOffhandItem()) == 0,
                    String.format("main %.0f J, off %.0f J", gloves.getEnergy(p.getMainHandItem()), gloves.getEnergy(p.getOffhandItem())));
                pig.discard();
                remove(h, p);
            };
        }, false, true));
        // the battery belt is the real supply: empty gloves fill from a worn belt's battery, and a mount then runs
        CASES.put("grip_gloves_top_up_from_the_belt", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            ItemStack belt = new ItemStack(mods.eln.registry.ElnRegistry.BATTERY_BELT.get());
            ItemStack bat = new ItemStack(mods.eln.Eln.itemsByName.get("Portable Battery"));
            var bb = (mods.eln.item.electricalinterface.IItemEnergyBattery) mods.eln.misc.Utils.getItemObject(bat);
            bb.setEnergy(bat, bb.getEnergyMax(bat));
            double batFull = bb.getEnergyMax(bat);
            mods.eln.item.belt.BatteryBeltItem.setContents(belt, java.util.List.of(bat, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
            mods.eln.item.belt.BatteryBeltItem.TEST_WORN.put(p.getUUID(), belt);
            // a second, charged pair carried in the inventory must not be drained into the suit or the worn pair
            ItemStack spare = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(spare, 1000);
            p.getInventory().setItem(9, spare);   // (in the bag, not the hand: a held pair is worn, Grip.gloves)
            var pig = h.spawn(EntityTypes.PIG, new Vec3(4.5, 1.0, 4.5));
            p.startRiding(pig, true, false);
            return () -> {
                mods.eln.item.belt.BatteryBeltItem.TEST_WORN.remove(p.getUUID());
                double e = org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(p.getOffhandItem());
                double left = bb.getEnergy(mods.eln.item.belt.BatteryBeltItem.contents(belt).get(0));
                double spareE = -1;
                for (int i = 0; i < 36; i++) if (p.getInventory().getItem(i).getItem() instanceof org.erisia.stasis.GripGlovesItem gi) spareE = gi.getEnergy(p.getInventory().getItem(i));
                // (the battery gives what its discharge power allows, the suit first: about 100 J/s reached the gloves, 40 J/s went to the pig)
                c.check("the gloves filled from the belt's battery", e > 100 && left < batFull - 100, String.format("gloves %.0f J, battery %.0f of %.0f", e, left, batFull));
                c.check("and the mount runs", !pig.getData(org.erisia.stasis.StasisRegistry.FROZEN.get()));
                c.check("a spare pair in the inventory is not a battery", spareE == 1000, spareE + " J");
                pig.discard();
                remove(h, p);
            };
        }, false, true));
        // boats sail stopped water (Baughn, #160): a boat item used on a stopped pool places a boat (AdventurAgent
        // 2026-11-22: nothing happened; the stopped water was solid to the boat's free-space test), while the water stays
        // solid to a player and never to a boat
        CASES.put("grip_boat_placed_on_stopped_water", new Spec(10, (h, c) -> {
            for (int x = 3; x <= 5; x++) for (int z = 3; z <= 5; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.WATER);
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.0, 1.5), true);
            p.setYRot(0);   // facing south, over the pool
            p.setXRot(31.4f);   // looking down at its middle, about 3.4 blocks away
            ItemStack boat = new ItemStack(Items.OAK_BOAT);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, boat);
            BlockPos mid = h.absolutePos(new BlockPos(4, 0, 4));
            var level = h.getLevel();
            boolean stopped = !org.erisia.stasis.Stasis.isRunning(level, mid);
            var result = boat.use(level, p, net.minecraft.world.InteractionHand.MAIN_HAND);
            var boats = level.getEntitiesOfClass(net.minecraft.world.entity.vehicle.boat.AbstractBoat.class, new AABB(mid).inflate(2));
            return () -> {
                c.check("the pool is stopped water", stopped && level.getBlockState(mid).is(Blocks.WATER));
                c.check("the boat item placed a boat on it", result.consumesAction() && boats.size() == 1 && p.getMainHandItem().isEmpty(),
                    result + ", " + boats.size() + " boats");
                c.check("the water stays solid to a player", !level.getBlockState(mid).getCollisionShape(level, mid,
                    net.minecraft.world.phys.shapes.CollisionContext.of(p)).isEmpty());
                c.check("and is not solid to the boat", boats.isEmpty() || level.getBlockState(mid).getCollisionShape(level, mid,
                    net.minecraft.world.phys.shapes.CollisionContext.of(boats.get(0))).isEmpty());
                boats.forEach(Entity::discard);
                remove(h, p);
            };
        }, false, true));
        // the server refuses a client's move of a frozen vehicle (review of #160): a suited rider without gloves sits in a
        // boat on stopped water, a gloved one in another; each client asks to move its boat 0.3 blocks. The frozen boat
        // stays (it used to go: the water isn't solid to a boat, and the server took the client's word), the held one
        // moves. (The test player's connection never ticks, so its vehicle bookkeeping is set as its tick would.)
        CASES.put("grip_frozen_boat_refuses_client_moves", new Spec(10, (h, c) -> {
            for (int x : new int[]{3, 4, 5, 10, 11, 12}) for (int z = 3; z <= 5; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.WATER);
            double surface = 8.0 / 9;
            var bare = h.spawn(EntityTypes.OAK_BOAT, new Vec3(4.5, surface, 4.5));
            var held = h.spawn(EntityTypes.OAK_BOAT, new Vec3(11.5, surface, 4.5));
            ServerPlayer a = survivalPlayer(h, new Vec3(4.5, 1.5, 1.5), true), b = survivalPlayer(h, new Vec3(11.5, 1.5, 1.5), true);
            for (ServerPlayer p : List.of(a, b))
                wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                    org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, org.erisia.stasis.GripGlovesItem.STORE_J);
            b.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            a.startRiding(bare, true, false);
            b.startRiding(held, true, false);
            double[] moved = {-1, -1};
            boolean[] frozen = new boolean[2];
            h.runAtTickTime(4, () -> {
                var boats = List.of(bare, held);
                var riders = List.of(a, b);
                for (int i = 0; i < 2; i++) {
                    var boat = boats.get(i);
                    var conn = riders.get(i).connection;
                    frozen[i] = org.erisia.stasis.Stasis.isFrozen(boat);
                    try {
                        var cls = net.minecraft.server.network.ServerGamePacketListenerImpl.class;
                        java.util.function.BiConsumer<String, Object> set = (name, v) -> {
                            try {
                                var f = cls.getDeclaredField(name);
                                f.setAccessible(true);
                                f.set(conn, v);
                            } catch (ReflectiveOperationException e) {
                                throw new IllegalStateException(e);
                            }
                        };
                        set.accept("awaitingPositionFromClient", null);
                        set.accept("lastVehicle", boat);
                        for (String k : List.of("vehicleFirstGood", "vehicleLastGood")) {
                            set.accept(k + "X", boat.getX());
                            set.accept(k + "Y", boat.getY());
                            set.accept(k + "Z", boat.getZ());
                        }
                    } catch (IllegalStateException e) {
                        c.check("the connection's fields are there", false, String.valueOf(e.getCause()));
                        return;
                    }
                    conn.markClientLoaded();
                    Vec3 from = boat.position();
                    conn.handleMoveVehicle(new net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket(
                        net.minecraft.core.PositionAndRotation.of(from.add(0.3, 0, 0), boat.getYRot(), boat.getXRot()), false));
                    moved[i] = boat.position().distanceTo(from);
                }
            });
            return () -> {
                c.check("the bare rider's boat is frozen, the gloved rider's is held", frozen[0] && !frozen[1], frozen[0] + " " + frozen[1]);
                c.check("the server refuses the frozen boat's move", moved[0] == 0, String.format("moved %.3f", moved[0]));
                c.check("and takes the held boat's", Math.abs(moved[1] - 0.3) < 1e-6, String.format("moved %.3f", moved[1]));
                bare.discard();
                held.discard();
                remove(h, a);
                remove(h, b);
            };
        }, false, true));
        // getting out of a boat mid-pool (review of #160): you stand on the boat (vanilla puts a rider over water on its top),
        // and walking off it you stand on the stopped water, not in it (where you could swim through it)
        CASES.put("grip_boat_dismount_on_top", new Spec(50, (h, c) -> {
            for (int x = 3; x <= 5; x++) for (int z = 3; z <= 5; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.WATER);
            var boat = h.spawn(EntityTypes.OAK_BOAT, new Vec3(4.5, 8.0 / 9, 4.5));
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.5, 1.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            p.setYRot(0);
            double top = h.absoluteVec(new Vec3(0, 1, 0)).y;   // the water's top face (stopped: solid to a player)
            int[] t = {0};
            double[] off = {0};
            boolean[] wet = {false};
            h.onEachTick(() -> {
                int k = t[0]++;
                if (k == 2) p.startRiding(boat, true, false);
                if (k == 8) {
                    p.stopRiding();
                    off[0] = p.getY();
                }
                if (k > 8) {
                    p.travel(new Vec3(0, 0, 1));
                    if (p.isInLiquid() || p.getY() < top - 1e-6) wet[0] = true;
                }
            });
            return () -> {
                c.check("off the boat you stand on its top", off[0] >= boat.getBoundingBox().maxY - 1e-6, String.format("y %.3f, boat top %.3f", off[0], boat.getBoundingBox().maxY));
                c.check("walking off it you stand on the stopped water, never in it", !wet[0] && Math.abs(p.getY() - top) < 1e-6,
                    String.format("y %.3f (top %.3f), in liquid %s", p.getY(), top, wet[0]));
                boat.discard();
                remove(h, p);
            };
        }, false, true));
        // a ridden thing (a boat) costs 20 W; the server shows it only as "not frozen" (a boat with a rider is the client's to move)
        CASES.put("grip_thing_draws_20w", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, org.erisia.stasis.GripGlovesItem.STORE_J);
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            var boat = h.spawn(EntityTypes.OAK_BOAT, new Vec3(4.5, 1.0, 4.5));
            var other = h.spawn(EntityTypes.OAK_BOAT, new Vec3(10.5, 1.0, 4.5));
            p.startRiding(boat, true, false);
            return () -> {
                var fr = org.erisia.stasis.StasisRegistry.FROZEN.get();
                double used = org.erisia.stasis.GripGlovesItem.STORE_J - org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(p.getOffhandItem());
                c.check("the ridden boat is not frozen, the empty one is", !boat.getData(fr) && other.getData(fr), boat.getData(fr) + " / " + other.getData(fr));
                c.check("the gloves paid THING_W (2 to 4 s in 60 ticks)", used >= 2 * org.erisia.stasis.GripGlovesItem.THING_W - 1 && used <= 4 * org.erisia.stasis.GripGlovesItem.THING_W + 1, String.format("%.1f J at %.0f W", used, org.erisia.stasis.GripGlovesItem.THING_W));
                boat.discard(); other.discard();
                remove(h, p);
            };
        }, false, true));
        // in a field the mount runs anyway: the gloves pay nothing
        CASES.put("grip_draws_nothing_in_a_field", new Spec(60, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(4.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, org.erisia.stasis.GripGlovesItem.STORE_J);
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            var pig = h.spawn(EntityTypes.PIG, new Vec3(4.5, 1.0, 4.5));
            p.startRiding(pig, true, false);
            return () -> {
                double used = org.erisia.stasis.GripGlovesItem.STORE_J - org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(p.getOffhandItem());
                boolean running = Stasis.isRunning(h.getLevel(), pig.blockPosition());
                c.check("the pig is in running land and the gloves paid nothing", running && used == 0, String.format("running %s, %.1f J", running, used));
                pig.discard();
                remove(h, p);
            };
        }, true, true));
        // the grip needs a working suit, and ends when the rider gets off
        CASES.put("grip_needs_a_suit_and_a_rider", new Spec(60, (h, c) -> {
            ServerPlayer flat = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true), off = survivalPlayer(h, new Vec3(9.5, 1.0, 4.5), true);
            wear(flat, false, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            wear(off, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            for (ServerPlayer p : new ServerPlayer[]{flat, off}) {
                ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
                org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, org.erisia.stasis.GripGlovesItem.STORE_J);
                p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            }
            var a = h.spawn(EntityTypes.PIG, new Vec3(3.5, 1.0, 4.5));
            var b = h.spawn(EntityTypes.PIG, new Vec3(9.5, 1.0, 4.5));
            flat.startRiding(a, true, false);
            off.startRiding(b, true, false);
            var fr = org.erisia.stasis.StasisRegistry.FROZEN.get();
            boolean[] riding = new boolean[1];
            h.runAtTickTime(10, () -> {
                riding[0] = !b.getData(fr);
                off.stopRiding();
            });
            return () -> {
                double usedA = org.erisia.stasis.GripGlovesItem.STORE_J - org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(flat.getOffhandItem());
                double usedB = org.erisia.stasis.GripGlovesItem.STORE_J - org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(off.getOffhandItem());
                c.check("charged gloves on a rider whose suit is flat: the mount stays frozen, the gloves pay nothing", a.getData(fr) && usedA == 0,
                    String.format("frozen %s, %.1f J", a.getData(fr), usedA));
                c.check("ridden it ran; after the rider got off it is frozen, and the gloves stopped paying", riding[0] && b.getData(fr) && off.getVehicle() == null && usedB == 0,
                    String.format("ran %s, frozen %s, %.1f J", riding[0], b.getData(fr), usedB));
                a.discard(); b.discard();
                remove(h, flat); remove(h, off);
            };
        }, false, true));
        // the weather factor: in mist (deep stillness, x2) a living mount costs 80 W
        CASES.put("grip_weather_factor", new Spec(60, (h, c) -> {
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            ItemStack g = new ItemStack(org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get());
            org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().setEnergy(g, org.erisia.stasis.GripGlovesItem.STORE_J);
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, g);
            var pig = h.spawn(EntityTypes.PIG, new Vec3(12.5, 1.0, 4.5));
            // (the test is about the price, not the walk: a pig with its AI strolls about with the rider, up to the mist box's
            // edge blocks, and most likely once carried it out for a second, which paid x1, queue #69)
            pig.setNoAi(true);
            p.startRiding(pig, true, false);
            return () -> {
                double used = org.erisia.stasis.GripGlovesItem.STORE_J - org.erisia.stasis.StasisRegistry.GRIP_GLOVES.get().getEnergy(p.getOffhandItem());
                // (mist is the stillness of a deep: the suit's drain factor 2, Freezing.drainFactor)
                double w = 2 * org.erisia.stasis.GripGlovesItem.LIVING_W;
                c.check("in mist the gloves paid twice LIVING_W (2 to 4 s in 60 ticks)", used >= 2 * w - 1 && used <= 4 * w + 1 && Math.round(used) % Math.round(w) == 0,
                    String.format("%.1f J at %.0f W; the rider at local %s", used, w, h.relativePos(p.blockPosition()).toShortString()));
                pig.discard();
                remove(h, p);
            };
        }, true, true));
        // Static feeds on suits: one within 4 blocks doubles the draw (F2); a player out of its reach draws the plain rate
        CASES.put("static_drains_suits", new Spec(60, (h, c) -> {
            ServerPlayer a = survivalPlayer(h, new Vec3(10.5, 1.0, 1.5), true), b = survivalPlayer(h, new Vec3(15.5, 1.0, 6.5), true);
            for (ServerPlayer p : new ServerPlayer[]{a, b})
                wear(p, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                    org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            var f = org.erisia.stasis.FaunaSpawner.spawn(h.getLevel(), h.absolutePos(new BlockPos(12, 1, 1)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            java.util.function.ToDoubleFunction<ServerPlayer> used = p -> {
                var st = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                return org.erisia.stasis.StasisRegistry.DELVER_HELMET.get().getEnergyMax(st)
                    - ((org.erisia.stasis.DelverSuitItem) st.getItem()).getEnergy(st);
            };
            return () -> {
                double ua = used.applyAsDouble(a), ub = used.applyAsDouble(b);
                c.check("both suits drew", ua > 0 && ub > 0, String.format("%.1f / %.1f J", ua, ub));
                c.check("next to Static: about twice the draw", ua / ub > 1.6 && ua / ub < 2.4, String.format("%.1f / %.1f J = %.2f", ua, ub, ua / ub));
                f.discard();
                remove(h, a);
                remove(h, b);
            };
        }));
        // the Puppeteer pours into a frozen mob next to it (F3)
        CASES.put("puppeteer_pours_into_a_frozen_mob", new Spec(60, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            var pig = (net.minecraft.world.entity.Mob) h.spawn(EntityTypes.PIG, new Vec3(13.5, 1.0, 4.5));
            var pup = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(11, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_PUPPETEER.get());
            return () -> {
                c.check("the pig is possessed", org.erisia.stasis.Possession.possessed(pig));
                c.check("the Puppeteer went into it", pup.isRemoved());
                c.check("the pig shows it (synced)", pig.getData(org.erisia.stasis.StasisRegistry.POSSESSED.get()));
                org.erisia.stasis.Possession.release(level, pig, false);
                pig.discard();
                pup.discard();
            };
        }, true, true));
        // a host moves in stutter bursts towards the nearest survival player, frozen between; hits on it go to the grip,
        // and at 0 the static bursts out and the host freezes again, unhurt
        CASES.put("possessed_mob_stutters_and_lets_go", new Spec(140, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            var pig = (net.minecraft.world.entity.Mob) h.spawn(EntityTypes.PIG, new Vec3(15.5, 1.0, 6.5));
            ServerPlayer p = survivalPlayer(h, new Vec3(10.5, 1.0, 1.5), false);   // (in grace: no statue during the test)
            double d0 = Math.sqrt(pig.distanceToSqr(p));
            int[] ran = {0, 0};
            float[] hp0 = {0};
            h.runAtTickTime(2, () -> org.erisia.stasis.Possession.start(level, pig));
            h.onEachTick(() -> {
                if (!org.erisia.stasis.Possession.possessed(pig)) return;
                ran[1]++;
                if (!Stasis.isFrozen(pig)) ran[0]++;
            });
            h.runAtTickTime(100, () -> {
                double d1 = Math.sqrt(pig.distanceToSqr(p));
                // (how far depends on the bursts' luck: with few, short ones it got 0.6 closer in the 100 ticks, 1 run in 48;
                // most runs get 3 to 7)
                c.check("it came closer", d1 < d0 - 0.3, String.format("%.1f -> %.1f", d0, d1));
                double share = ran[0] / (double) Math.max(1, ran[1]);
                c.check("it ran in bursts, frozen most of the time", share > 0.05 && share < 0.6, String.format("ran %d of %d ticks", ran[0], ran[1]));
                hp0[0] = pig.getHealth();
            });
            // three fist-sized hits, a swing apart (one swing counts once), break the grip of 6
            for (int t : new int[]{100, 110, 120}) h.runAtTickTime(t, () -> pig.hurtServer(level, level.damageSources().generic(), 1f));
            h.runAtTickTime(122, () -> {
                c.check("hits went to the grip: the pig is unhurt", pig.getHealth() == hp0[0], pig.getHealth() + " of " + hp0[0]);
                c.check("the grip broke: it let go", !org.erisia.stasis.Possession.possessed(pig));
                c.check("the static burst out", !level.getEntitiesOfClass(org.erisia.stasis.RiftPuppeteer.class, pig.getBoundingBox().inflate(3)).isEmpty());
            });
            return () -> {
                c.check("the pig is frozen again", Stasis.isFrozen(pig));
                level.getEntitiesOfClass(org.erisia.stasis.RiftFauna.class, new AABB(h.absolutePos(new BlockPos(8, 1, 4))).inflate(12)).forEach(Entity::discard);
                pig.discard();
                remove(h, p);
            };
        }, true, true));
        // a host keeps the fauna wall: a player inside the field, the host waits outside
        CASES.put("possessed_mob_keeps_out_of_fields", new Spec(100, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            var pig = (net.minecraft.world.entity.Mob) h.spawn(EntityTypes.PIG, new Vec3(12.5, 1.0, 4.5));
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            h.runAtTickTime(2, () -> org.erisia.stasis.Possession.start(level, pig));
            return () -> {
                c.check("still possessed", org.erisia.stasis.Possession.possessed(pig));
                c.check("never into running land", !Stasis.isRunning(level, pig.blockPosition()), pig.blockPosition().toShortString());
                org.erisia.stasis.Possession.release(level, pig, false);
                pig.discard();
                remove(h, p);
            };
        }, true, true));
        // a field growing over a host: out, or the Puppeteer goes; never left chasing inside running land (advisor)
        CASES.put("possessed_mob_field_grows_over_it", new Spec(40, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            var pig = (net.minecraft.world.entity.Mob) h.spawn(EntityTypes.PIG, new Vec3(10.5, 1.0, 4.5));
            h.runAtTickTime(2, () -> org.erisia.stasis.Possession.start(level, pig));
            h.runAtTickTime(10, () -> field(h, c, new Vec3(3.5, 2.5, 4.5), 9.5, 1.0));
            return () -> {
                boolean held = org.erisia.stasis.Possession.possessed(pig);
                c.check("possessed only where time is stopped", !held || !Stasis.isRunning(level, pig.blockPosition()),
                    (held ? "held" : "let go") + " at " + pig.blockPosition().toShortString());
                org.erisia.stasis.Possession.release(level, pig, false);
                pig.discard();
            };
        }, true, true));
        // a player freezing sends possessed mobs' Puppeteers away too
        CASES.put("possessed_mob_leaves_a_fresh_statue", new Spec(130, (h, c) -> {
            ServerLevel level = h.getLevel();
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            var pig = (net.minecraft.world.entity.Mob) h.spawn(EntityTypes.PIG, new Vec3(15.5, 1.0, 1.5));
            h.runAtTickTime(2, () -> org.erisia.stasis.Possession.start(level, pig));
            return () -> {
                c.check("the player froze", !p.isAlive());
                c.check("the pig was let go", !org.erisia.stasis.Possession.possessed(pig));
                pig.discard();
                level.getEntitiesOfClass(Statue.class, new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(4)).forEach(Entity::discard);
                remove(h, p);
            };
        }, true, true));
        // ---- possessed statues (F4; notes/fauna/F4-DESIGN.md). Every test checks the gear (gearAccountedFor).
        // a Puppeteer next to a statue takes it: same items (the chestplate worn, the sword not held), same xp, the statue gone
        CASES.put("possessed_statue_taken", new Spec(70, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer o = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(13.5, 1.0, 4.5));
            var pup = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(11, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_PUPPETEER.get());
            return () -> {
                var ps = level.getEntitiesOfClass(org.erisia.stasis.PossessedStatue.class, new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(12));
                c.check("possessed", ps.size() == 1 && s.isRemoved() && pup.isRemoved(), ps.size() + " possessed, statue removed " + s.isRemoved());
                if (ps.size() == 1) {
                    var p = ps.get(0);
                    c.check("the chestplate is worn", p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE));
                    c.check("no weapon in hand", p.getMainHandItem().isEmpty());
                    c.check("registered, with its eyes", org.erisia.stasis.PossessedStatue.registered(p) && p.getData(org.erisia.stasis.StasisRegistry.POSSESSED.get())
                        && org.erisia.stasis.PossessedStatue.Data.get(level).has(p.getUUID()));
                }
                gearAccountedFor(h, c, o.getUUID(), "possessed");
                clearGear(h, o.getUUID());
                remove(h, o);
            };
        }, true, true));
        // only players hurt it, only in its owner's chunk (λ-Nero); killed, it lies as remains with everything; /kill too
        CASES.put("possessed_statue_damage_and_death", new Spec(20, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer o = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), false);
            o.connection.markClientLoaded();
            return () -> {
                Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(13.5, 1.0, 4.5));
                var p = org.erisia.stasis.PossessedStatue.take(level, s);
                c.check("taken", p != null);
                if (p == null) return;
                float hp = p.getHealth();
                p.hurtServer(level, level.damageSources().generic(), 5f);
                c.check("no harm from a non-player", p.getHealth() == hp, p.getHealth() + "");
                Vec3 far = h.absoluteVec(new Vec3(12.5, 1.0, 4.5)).add(40, 0, 0);
                o.teleportTo(far.x, far.y, far.z);
                p.hurtServer(level, level.damageSources().playerAttack(o), 5f);
                c.check("no harm with the owner in another chunk", p.getHealth() == hp, p.getHealth() + "");
                o.teleportTo(p.getX(), p.getY(), p.getZ());
                p.hurtServer(level, level.damageSources().playerAttack(o), 5f);
                c.check("harm from a player in the owner's chunk", p.getHealth() < hp, p.getHealth() + "");
                p.hurtServer(level, level.damageSources().playerAttack(o), 1000f);
                c.check("killed: gone", p.isRemoved());
                var rem = level.getEntitiesOfClass(Statue.class, p.getBoundingBox().inflate(3), x -> x.owner().equals(o.getUUID()));
                c.check("killed: remains", rem.size() == 1 && rem.get(0).fallen());
                c.check("its tickets and entry gone", !org.erisia.stasis.PossessedStatue.Data.get(level).has(p.getUUID()));
                gearAccountedFor(h, c, o.getUUID(), "killed");
                // /kill
                Statue s2 = rem.isEmpty() ? null : rem.get(0);
                var p2 = s2 == null ? null : org.erisia.stasis.PossessedStatue.take(level, s2);
                if (p2 != null) {
                    p2.kill(level);
                    c.check("/kill: remains", p2.isRemoved());
                    gearAccountedFor(h, c, o.getUUID(), "/kill");
                }
                clearGear(h, o.getUUID());
                remove(h, o);
            };
        }, true, true));
        // the owner logs out: it goes home and stands there again; the owner hears where at their next login
        CASES.put("possessed_statue_owner_leaves", new Spec(30, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer o = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), false);
            Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(13.5, 1.0, 4.5));
            BlockPos home = s.blockPosition();
            var p = org.erisia.stasis.PossessedStatue.take(level, s);
            h.runAtTickTime(3, () -> {
                if (p != null) p.setPos(p.getX() - 2, p.getY(), p.getZ() + 2);
                remove(h, o);
            });
            return () -> {
                c.check("it reverted", p != null && p.isRemoved());
                var st = level.getEntitiesOfClass(Statue.class, new AABB(home).inflate(2), x -> x.owner().equals(o.getUUID()));
                c.check("standing at home", st.size() == 1 && !st.get(0).fallen() && st.get(0).blockPosition().equals(home),
                    st.isEmpty() ? "none" : st.get(0).blockPosition().toShortString() + " vs " + home.toShortString());
                c.check("a notice waits for the owner", org.erisia.stasis.PossessedStatue.Data.get(level.getServer().overworld()).noticeFor(o.getUUID()) != null);
                gearAccountedFor(h, c, o.getUUID(), "home");
                clearGear(h, o.getUUID());
            };
        }, true, true));
        // the owner dies: the roll (forced here) sends it home, or it hunts on
        for (boolean hunt : new boolean[]{false, true})
            CASES.put("possessed_statue_owner_dies_" + (hunt ? "hunt" : "home"), new Spec(30, (h, c) -> {
                ServerLevel level = h.getLevel();
                eastDread(h, c);
                org.erisia.stasis.PossessedStatue.testHunt = hunt;
                c.cleanup.add(() -> org.erisia.stasis.PossessedStatue.testHunt = null);
                ServerPlayer o = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), false);
                Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(13.5, 1.0, 4.5));
                var p = org.erisia.stasis.PossessedStatue.take(level, s);
                h.runAtTickTime(3, () -> {   // (not kill(): registering a callback inside one breaks the test's sequence)
                    o.connection.markClientLoaded();
                    o.hurtServer(level, level.damageSources().genericKill(), Float.MAX_VALUE);
                });
                return () -> {
                    c.check(hunt ? "it hunts on" : "it went home", p != null && (hunt ? !p.isRemoved() : p.isRemoved()));
                    gearAccountedFor(h, c, o.getUUID(), hunt ? "hunting" : "home");
                    clearGear(h, o.getUUID());
                    remove(h, o);
                };
            }, true, true));
        // a field growing over it: out, or remains; the gear either way
        CASES.put("possessed_statue_field_grows_over_it", new Spec(30, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer o = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), false);
            Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(10.5, 1.0, 4.5));
            var p = org.erisia.stasis.PossessedStatue.take(level, s);
            h.runAtTickTime(5, () -> field(h, c, new Vec3(3.5, 2.5, 4.5), 9.5, 1.0));
            return () -> {
                c.check("not left in running land", p == null || p.isRemoved() || !Stasis.isRunning(level, p.blockPosition()));
                gearAccountedFor(h, c, o.getUUID(), "field");
                clearGear(h, o.getUUID());
                remove(h, o);
            };
        }, true, true));
        // saved and loaded: the same owner, home, items and xp; joining registers it and shows its eyes (advisor)
        CASES.put("possessed_statue_save_load", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer o = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), false);
            return () -> {
                Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(13.5, 1.0, 4.5));
                var p = org.erisia.stasis.PossessedStatue.take(level, s);
                c.check("taken", p != null);
                if (p == null) return;
                var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess());
                p.saveWithoutId(out);
                var copy = new org.erisia.stasis.PossessedStatue(org.erisia.stasis.StasisRegistry.POSSESSED_STATUE.get(), level);
                copy.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), out.buildResult()));
                c.check("the same owner and home", copy.owner().equals(p.owner()) && copy.home().equals(p.home()));
                c.check("the same items and xp", copy.allItems().size() == p.allItems().size() && copy.xp() == p.xp(),
                    copy.allItems() + " / " + p.allItems());
                clearGear(h, o.getUUID());
                remove(h, o);
            };
        }, true, true));
        // stuck in a pit with its owner above: it blinks out (λ-Nero's cheat teleport)
        CASES.put("possessed_statue_climbs_out", new Spec(300, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            for (int x = 11; x <= 15; x++)
                for (int z = 2; z <= 6; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            for (int y = 1; y <= 3; y++)
                for (int x = 11; x <= 15; x++)
                    for (int z = 2; z <= 6; z++)
                        h.setBlock(new BlockPos(x, y, z), x == 13 && z == 4 ? Blocks.AIR : Blocks.STONE);
            c.cleanup.add(() -> {
                for (int y = 1; y <= 3; y++)
                    for (int x = 11; x <= 15; x++)
                        for (int z = 2; z <= 6; z++) h.setBlock(new BlockPos(x, y, z), Blocks.AIR);
            });
            ServerPlayer o = survivalPlayer(h, new Vec3(9.5, 1.0, 4.5), false);
            // (a stasis suit: the test outlasts the login grace, and an owner frozen into a statue would send it home)
            wear(o, true, org.erisia.stasis.StasisRegistry.STASIS_HELMET.get(), org.erisia.stasis.StasisRegistry.STASIS_CHEST.get(),
                org.erisia.stasis.StasisRegistry.STASIS_LEGS.get(), org.erisia.stasis.StasisRegistry.STASIS_BOOTS.get());
            Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(13.5, 1.0, 4.5));
            var p = org.erisia.stasis.PossessedStatue.take(level, s);
            double y0 = p == null ? 0 : p.getY();
            return () -> {
                BlockPos hole = h.absolutePos(new BlockPos(13, 1, 4));
                boolean inHole = p != null && p.getBlockX() == hole.getX() && p.getBlockZ() == hole.getZ() && p.getY() < y0 + 2.5;
                c.check("out of the pit", p != null && !p.isRemoved() && (!inHole || p.distanceTo(o) < 3),
                    p == null ? "none" : String.format("y %.1f -> %.1f, at %s, %.1f from the owner", y0, p.getY(), p.blockPosition().toShortString(), p.distanceTo(o)));
                gearAccountedFor(h, c, o.getUUID(), "pit");
                clearGear(h, o.getUUID());
                remove(h, o);
            };
        }, true, true));
        // the wall: its owner inside a field, it never steps into running land
        CASES.put("possessed_statue_keeps_out_of_fields", new Spec(120, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer o = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            Statue s = gearStatue(h, o.getUUID(), "owner", new Vec3(12.5, 1.0, 4.5));
            var p = org.erisia.stasis.PossessedStatue.take(level, s);
            return () -> {
                c.check("still possessed, outside", p != null && !p.isRemoved() && !Stasis.isRunning(level, p.blockPosition()),
                    p == null ? "none" : p.blockPosition().toShortString());
                gearAccountedFor(h, c, o.getUUID(), "wall");
                clearGear(h, o.getUUID());
                remove(h, o);
            };
        }, true, true));

        // deaths to fauna are hidden advancements (Baughn): a possessed pig is still a pig; your own statue; frozen with Static on you
        CASES.put("fauna_death_advancements", new Spec(130, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer a = survivalPlayer(h, new Vec3(10.5, 1.0, 1.5), false), b = survivalPlayer(h, new Vec3(10.5, 1.0, 6.5), false),
                d = survivalPlayer(h, new Vec3(14.5, 1.0, 4.5), true);
            var pig = (net.minecraft.world.entity.Mob) h.spawn(EntityTypes.PIG, new Vec3(12.5, 1.0, 1.5));
            Statue s = gearStatue(h, b.getUUID(), "owner", new Vec3(13.5, 1.0, 6.5));
            var st = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(15, 1, 3)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            h.runAtTickTime(2, () -> {
                org.erisia.stasis.Possession.start(level, pig);
                var ps = org.erisia.stasis.PossessedStatue.take(level, s);
                a.connection.markClientLoaded();
                b.connection.markClientLoaded();
                a.hurtServer(level, level.damageSources().mobAttack(pig), 1000f);
                if (ps != null) b.hurtServer(level, level.damageSources().mobAttack(ps), 1000f);
            });
            java.util.function.BiFunction<ServerPlayer, String, Boolean> has = (p, k) -> {
                var adv = level.getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("stasisdelvers", "deaths/" + k));
                return adv != null && p.getAdvancements().getOrStartProgress(adv).isDone();
            };
            return () -> {
                c.check("killed by a possessed pig: Just a Pig", has.apply(a, "pig"));
                c.check("killed by your own statue: Self Made", has.apply(b, "self_made"));
                c.check("frozen with Static on you: Low Battery", !d.isAlive() && has.apply(d, "low_battery"), "alive " + d.isAlive());
                c.check("frozen: Saw the end of the universe (Baughn); killed otherwise: not", has.apply(d, "end_of_universe") && !has.apply(a, "end_of_universe"));
                c.check("nothing else", !has.apply(a, "cow") && !has.apply(a, "self_made"));
                org.erisia.stasis.Possession.release(level, pig, false);
                pig.discard();
                st.discard();
                clearGear(h, b.getUUID());
                level.getEntitiesOfClass(Statue.class, new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(8)).forEach(Entity::discard);
                for (ServerPlayer p : new ServerPlayer[]{a, b, d}) remove(h, p);
            };
        }, true, true));
        // the Askew: held by a stare, it comes on when you look away (F5)
        CASES.put("askew_held_by_a_stare", new Spec(140, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer p = survivalPlayer(h, new Vec3(8.5, 1.0, 4.5), false);
            p.setYRot(-90f);   // (facing east, at it)
            p.setXRot(0f);
            var a = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(15, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_ASKEW.get());
            Vec3 at = a.position();
            double[] d = new double[2];
            h.runAtTickTime(60, () -> {
                d[0] = a.position().distanceTo(at);
                p.setYRot(90f);   // (looking away, west)
            });
            return () -> {
                c.check("watched: it didn't move", d[0] < 0.01, String.format("moved %.2f", d[0]));
                c.check("unwatched: it came on", a.isRemoved() || a.distanceTo(p) < 15.5 - 8.5 - 1, String.format("%.1f from the player", a.distanceTo(p)));
                a.discard();
                remove(h, p);
            };
        }, true, true));
        // next to an unwatching player it throws them 6-12 blocks off onto stopped ground, and leaves
        CASES.put("askew_displaces", new Spec(40, (h, c) -> {
            ServerLevel level = h.getLevel();
            eastDread(h, c);
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), false);
            p.setYRot(-90f);   // (facing east, away from it)
            Vec3 from = p.position();
            var a = org.erisia.stasis.FaunaSpawner.spawn(level, h.absolutePos(new BlockPos(11, 1, 4)), org.erisia.stasis.StasisRegistry.RIFT_ASKEW.get());
            return () -> {
                double moved = p.position().distanceTo(from);
                c.check("the player was thrown 5-13 blocks", moved > 5 && moved < 13, String.format("%.1f", moved));
                c.check("onto stopped ground", !Stasis.isRunning(level, p.blockPosition()));
                c.check("unhurt", p.getHealth() == p.getMaxHealth(), p.getHealth() + "");
                a.discard();
                remove(h, p);
            };
        }, false, true));
        // a player freezing sends the fauna near them away (no camping statues)
        CASES.put("fauna_leave_a_fresh_statue", new Spec(130, (h, c) -> {
            ServerPlayer p = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
            org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
            c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
            var f = org.erisia.stasis.FaunaSpawner.spawn(h.getLevel(), h.absolutePos(new BlockPos(15, 1, 6)), org.erisia.stasis.StasisRegistry.RIFT_STATIC.get());
            return () -> {
                c.check("the player froze", !p.isAlive());
                c.check("the fauna went", f.isRemoved());
                f.discard();
                h.getLevel().getEntitiesOfClass(Statue.class, new AABB(h.absolutePos(new BlockPos(12, 1, 4))).inflate(3)).forEach(Entity::discard);
                remove(h, p);
            };
        }));

        // ---- field tick rates (rate = share of 20 TPS; stopped land = 0; overlapping fields: the fastest) ----
        // the gate and the scheduled-tick delay, exactly
        CASES.put("rate_math", new Spec(1, (h, c) -> () -> {
            for (double r : new double[]{0, 0.001, 0.25, 0.5, 0.6, 0.75, 1}) {
                int n = 0;
                for (long t = 123456789L; t < 123456789L + 1000; t++) if (Stasis.runs(r, t)) n++;
                c.check("rate " + r + ": " + Math.round(r * 1000) + " of 1000 ticks run", n == Math.round(r * 1000), "ran " + n);
            }
            boolean ok = true;
            String bad = "";
            for (double r : new double[]{0.1, 0.5, 0.6, 0.7, 0.999, 1})
                for (long now = 1000; now < 1040; now++)
                    for (int d = 1; d <= 25; d++) {
                        long due = Stasis.dueTick(r, now, d);
                        int n = 0;
                        for (long t = now + 1; t <= due; t++) if (Stasis.runs(r, t)) n++;
                        if (n != d || !Stasis.runs(r, due)) {
                            ok = false;
                            bad = "r " + r + " now " + now + " d " + d + " due " + due + " ran " + n;
                        }
                    }
            c.check("a scheduled tick falls due `delay` running ticks later, on a running tick", ok, bad);
            c.check("rate 1: vanilla's now + delay", Stasis.dueTick(1.0, 5000, 7) == 5007);
            ServerLevel level = h.getLevel();
            Field half = halfField(h, c, 0.5);
            BlockPos in = h.absolutePos(new BlockPos(12, 1, 4)), full = h.absolutePos(new BlockPos(3, 1, 4));
            long d = level.createTick(in, Blocks.STONE, 10).triggerTick() - level.getGameTime();
            long d1 = level.createTick(full, Blocks.STONE, 10).triggerTick() - level.getGameTime();
            c.check("createTick in a 0.5 field: delay 10 -> ~20", d >= 19 && d <= 21, "delay " + d + ", field " + half);
            c.check("createTick in a full-speed field: delay 10", d1 == 10, "delay " + d1);
            c.check("rateAt: 0.5 / 1 / 0 (stopped)", Stasis.rateAt(level, in) == 0.5 && Stasis.rateAt(level, full) == 1.0
                && Stasis.rateAt(level, h.absolutePos(new BlockPos(15, 1, 0))) == 0.0);
        }));
        // block entities: a hopper pulls an item every 8 of its ticks; 160 game ticks give 20 / 10 / 0 items
        CASES.put("rate_hopper", new Spec(160, (h, c) -> {
            halfField(h, c, 0.5);
            var full = hopper(h, new BlockPos(3, 1, 4)); var half = hopper(h, new BlockPos(12, 1, 4)); var out = hopper(h, new BlockPos(15, 1, 1));
            return () -> {
                int n1 = count(full), n05 = count(half), n0 = count(out);
                c.check("full speed: about 20 items", n1 >= 18 && n1 <= 21, "items " + n1);
                c.check("0.5 field: half as many", n05 * 2 >= n1 - 2 && n05 * 2 <= n1 + 2, n05 + " vs " + n1);
                c.check("stopped: none", n0 == 0, "items " + n0);
            };
        }));
        // scheduled ticks: a stone button stays pressed 20 ticks (40 in a 0.5 field, forever outside)
        CASES.put("rate_scheduled_button", new Spec(50, (h, c) -> {
            halfField(h, c, 0.5);
            BlockPos b1 = new BlockPos(3, 1, 2), b05 = new BlockPos(12, 1, 4), b0 = new BlockPos(15, 1, 6);
            var button = Blocks.STONE_BUTTON.defaultBlockState().setValue(net.minecraft.world.level.block.ButtonBlock.FACE,
                net.minecraft.world.level.block.state.properties.AttachFace.FLOOR);
            for (BlockPos b : new BlockPos[]{b1, b05, b0}) {
                h.setBlock(b, button);
                h.pressButton(b);
            }
            h.runAfterDelay(30, () -> {
                c.check("30 ticks: full speed released", !pressed(h, b1));
                c.check("30 ticks: 0.5 field still pressed", pressed(h, b05));
            });
            return () -> {
                c.check("50 ticks: 0.5 field released", !pressed(h, b05));
                c.check("50 ticks: stopped still pressed", pressed(h, b0));
            };
        }));
        // random ticks: cactus age counts the random ticks a block got. Raised tick speed, four rounds of 24 ticks
        CASES.put("rate_random_ticks", new Spec(100, (h, c) -> {
            ServerLevel level = h.getLevel();
            var rules = level.getGameRules();
            int speed = rules.get(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED);
            rules.set(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED, 1024, level.getServer());
            c.cleanup.add(() -> rules.set(net.minecraft.world.level.gamerules.GameRules.RANDOM_TICK_SPEED, speed, level.getServer()));
            halfField(h, c, 0.5);
            int[][] spots = {{11, 3}, {13, 3}, {11, 5}, {13, 5}, {12, 4}, {10, 4}, {14, 4}, {12, 2}, {12, 6}};
            List<BlockPos> half = new ArrayList<>(), full = new ArrayList<>(), out = List.of(new BlockPos(15, 1, 0), new BlockPos(15, 1, 7));
            for (int[] s : spots) {
                half.add(new BlockPos(s[0], 1, s[1]));
                full.add(new BlockPos(s[0] - 9, 1, s[1]));
            }
            for (List<BlockPos> l : List.of(half, full, out))
                for (BlockPos b : l) {
                    h.setBlock(b.below(), Blocks.SAND);
                    h.setBlock(b, Blocks.CACTUS);
                }
            int[] sums = new int[3];
            for (int round = 1; round <= 4; round++)
                h.runAfterDelay(24 * round, () -> {
                    sums[0] += cactusTicks(h, full);
                    sums[1] += cactusTicks(h, half);
                    sums[2] += cactusTicks(h, out);
                });
            return () -> {
                double ratio = sums[1] / (double) Math.max(1, sums[0]);
                c.check("full speed: random ticks (~216 expected)", sums[0] > 120, "ticks " + sums[0]);
                // (random ticks are Poisson: ~150 samples a side wander; once 0.72 was seen)
                c.check("0.5 field: about half", ratio > 0.28 && ratio < 0.78, sums[1] + " vs " + sums[0] + String.format(" (%.2f)", ratio));
                c.check("stopped: none", sums[2] == 0, "ticks " + sums[2]);
            };
        }, true, true));
        // a plant at the field's edge doesn't grow into stopped land (Baughn: "bamboo grows slightly inside stopped
        // land"): sugar cane's top in the field's last whole block, the block above it stopped, ticked through the
        // random-tick bracket (Stasis.randomTicking, as ServerLevelMixin does); a cane wholly inside grows (control).
        // Bamboo is stopped earlier, at CropGrowEvent (its top names itself; the stopped block is the one above).
        CASES.put("no_growth_into_stopped_land", new Spec(2, (h, c) -> {
            // (the structure's ceiling is a barrier at y 6, so a small field low down: its last whole block in column
            // x 3 is y 2, y 3 is stopped; at x 4, y 2 still runs)
            field(h, c, new Vec3(3.5, 1.0, 4.5), 3.0, 1.0);
            // edge cane: sand at (3, 0, 4), water at (2, 0, 4) in a stone cup, cane at y 1 and 2
            h.setBlock(new BlockPos(3, 0, 4), Blocks.SAND);
            for (BlockPos q : List.of(new BlockPos(1, 0, 4), new BlockPos(2, 0, 3), new BlockPos(2, 0, 5), new BlockPos(2, -1, 4)))
                h.setBlock(q, Blocks.STONE);
            h.setBlock(new BlockPos(2, 0, 4), Blocks.WATER);
            h.setBlock(new BlockPos(3, 1, 4), Blocks.SUGAR_CANE);
            h.setBlock(new BlockPos(3, 2, 4), Blocks.SUGAR_CANE);
            // control cane: sand at (4, 0, 4), water at (5, 0, 4) in a stone cup, cane at y 1
            h.setBlock(new BlockPos(4, 0, 4), Blocks.SAND);
            for (BlockPos q : List.of(new BlockPos(6, 0, 4), new BlockPos(5, 0, 3), new BlockPos(5, 0, 5), new BlockPos(5, -1, 4)))
                h.setBlock(q, Blocks.STONE);
            h.setBlock(new BlockPos(5, 0, 4), Blocks.WATER);
            h.setBlock(new BlockPos(4, 1, 4), Blocks.SUGAR_CANE);
            return () -> {
                ServerLevel level = h.getLevel();
                BlockPos edgeTop = h.absolutePos(new BlockPos(3, 2, 4)), inTop = h.absolutePos(new BlockPos(4, 1, 4));
                c.check("setup: the edge cane's top runs, the block above is stopped, the control's above runs",
                    Stasis.rateAt(level, edgeTop) == 1.0 && Stasis.rateAt(level, edgeTop.above()) == 0.0 && Stasis.rateAt(level, inTop.above()) == 1.0,
                    Stasis.rateAt(level, edgeTop) + " " + Stasis.rateAt(level, edgeTop.above()) + " " + Stasis.rateAt(level, inTop.above()));
                c.check("setup: both canes stand", level.getBlockState(edgeTop).is(Blocks.SUGAR_CANE) && level.getBlockState(inTop).is(Blocks.SUGAR_CANE));
                for (BlockPos top : List.of(edgeTop, inTop))
                    for (int i = 0; i < 20; i++) {
                        var st = level.getBlockState(top);
                        if (!st.is(Blocks.SUGAR_CANE)) break;
                        Stasis.randomTicking(level, top);
                        try {
                            st.randomTick(level, top, level.getRandom());
                        } finally {
                            Stasis.randomTicking(level, null);
                        }
                    }
                c.check("the cane wholly inside grew (control)", level.getBlockState(inTop.above()).is(Blocks.SUGAR_CANE),
                    "" + level.getBlockState(inTop.above()));
                c.check("the edge cane didn't grow into stopped land", level.getBlockState(edgeTop.above()).isAir(),
                    "" + level.getBlockState(edgeTop.above()));
                // the write rule itself: only while a random tick runs, only into stopped blocks
                BlockPos out = h.absolutePos(new BlockPos(12, 2, 1)), in = h.absolutePos(new BlockPos(3, 1, 5));
                Stasis.randomTicking(level, h.absolutePos(new BlockPos(3, 1, 3)));
                boolean wroteOut, wroteIn;
                try {
                    wroteOut = level.setBlockAndUpdate(out, Blocks.STONE.defaultBlockState());
                    wroteIn = level.setBlockAndUpdate(in, Blocks.STONE.defaultBlockState());
                } finally {
                    Stasis.randomTicking(level, null);
                }
                c.check("a random tick writes into running land, not into stopped land", wroteIn && !wroteOut && level.getBlockState(out).isAir(),
                    wroteIn + " " + wroteOut + " " + level.getBlockState(out));
                c.check("outside a random tick, stopped land takes writes (players, commands, the tests)",
                    level.setBlockAndUpdate(out, Blocks.STONE.defaultBlockState()) && level.getBlockState(out).is(Blocks.STONE));
                // bamboo: CropGrowEvent says no when the block above its top is stopped, yes inside
                var bamboo = Blocks.BAMBOO.defaultBlockState();
                c.check("bamboo: no growth when the block above its top is stopped, growth inside",
                    !net.neoforged.neoforge.common.CommonHooks.canCropGrow(level, edgeTop, bamboo, true)
                        && net.neoforged.neoforge.common.CommonHooks.canCropGrow(level, inTop, bamboo, true));
            };
        }, false));
        // overlapping fields: the fastest wins; changing a rate takes effect at once
        CASES.put("rate_overlap_max", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            Field a = field(h, c, new Vec3(11.5, 2.5, 4.5), 3.0, 0.3);
            Field b = field(h, c, new Vec3(13.5, 2.5, 4.5), 3.0, 0.7);
            field(h, c, new Vec3(6.5, 2.5, 4.5), 2.0, 0.3);
            c.check("in both: 0.7", Stasis.rateAt(level, h.absolutePos(new BlockPos(12, 1, 4))) == 0.7);
            c.check("only the 0.3 one: 0.3", Stasis.rateAt(level, h.absolutePos(new BlockPos(10, 1, 4))) == 0.3);
            c.check("only the 0.7 one: 0.7", Stasis.rateAt(level, h.absolutePos(new BlockPos(15, 1, 4))) == 0.7);
            c.check("a 0.3 field inside a full-speed one: 1", Stasis.rateAt(level, h.absolutePos(new BlockPos(6, 1, 4))) == 1.0);
            c.check("in neither: stopped", Stasis.rateAt(level, h.absolutePos(new BlockPos(15, 1, 0))) == 0.0);
            FieldData.get(level).update(level, a.id(), f -> f.withRate(0.9));
            c.check("raised the 0.3 field to 0.9: now the fastest", Stasis.rateAt(level, h.absolutePos(new BlockPos(12, 1, 4))) == 0.9);
            c.check("rates clamp into (0, MAX_RATE]", b.withRate(50).rate() == Field.MAX_RATE && b.withRate(0).rate() > 0);
        }));
        // acceleration fields (λ-Nero; notes/timestop/ACCEL-PART1.md): rate above 1 counts as 1 for the rule, and its
        // blocks get speedAt ticks: scheduled delays shrink (never below 1), and the speed shows nowhere else
        CASES.put("accel_rule_and_scheduled", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            Field f = halfField(h, c, 3.0);
            BlockPos in = h.absolutePos(new BlockPos(12, 1, 4)), full = h.absolutePos(new BlockPos(3, 1, 4)), out = h.absolutePos(new BlockPos(15, 1, 0));
            c.check("the rule: a 3x field runs its blocks at rate 1", Stasis.rateAt(level, in) == 1.0, "" + Stasis.rateAt(level, in));
            c.check("speedAt: 3 inside, 1 in a normal field, 1 outside", Stasis.speedAt(level, in) == 3.0 && Stasis.speedAt(level, full) == 1.0
                && Stasis.speedAt(level, out) == 1.0, Stasis.speedAt(level, in) + " " + Stasis.speedAt(level, full) + " " + Stasis.speedAt(level, out));
            long d10 = level.createTick(in, Blocks.STONE, 10).triggerTick() - level.getGameTime();
            long d1 = level.createTick(in, Blocks.STONE, 1).triggerTick() - level.getGameTime();
            long dFull = level.createTick(full, Blocks.STONE, 10).triggerTick() - level.getGameTime();
            c.check("scheduled: delay 10 -> 4 at 3x", d10 == 4, "delay " + d10);
            c.check("scheduled: a 1-tick delay stays 1 (λ-Nero: the redstone limit)", d1 == 1, "delay " + d1);
            c.check("scheduled: delay 10 in a normal field", dFull == 10, "delay " + dFull);
            boolean ok = true;
            String bad = "";
            for (double sp : new double[]{1, 1.5, 2, 2.5, 3, 7.3, 10}) {
                long n = 0;
                for (long t = 987654321L; t < 987654321L + 1000; t++) n += Stasis.ticksThisTurn(sp, t);
                if (n != Math.round(sp * 1000)) {
                    ok = false;
                    bad = "speed " + sp + ": " + n + " ticks in 1000";
                }
            }
            c.check("ticksThisTurn: speed x 1000 ticks in 1000 game ticks", ok, bad);
            c.check("ticksThisTurn: 1 at speed 1 or below", Stasis.ticksThisTurn(1, 5) == 1 && Stasis.ticksThisTurn(0.5, 5) == 1);
        }));
        // furnaces in a 3x field smelt three times as fast; items in it age three times as fast
        CASES.put("accel_furnace_and_items", new Spec(100, (h, c) -> {
            ServerLevel level = h.getLevel();
            halfField(h, c, 3.0);
            FurnaceBlockEntity fast = furnace(h, new BlockPos(12, 1, 4)), slow = furnace(h, new BlockPos(3, 1, 4));
            var itemFast = new net.minecraft.world.entity.item.ItemEntity(level, h.absoluteVec(new Vec3(12.5, 1.2, 3.5)).x, h.absoluteVec(new Vec3(12.5, 1.2, 3.5)).y,
                h.absoluteVec(new Vec3(12.5, 1.2, 3.5)).z, new ItemStack(Items.STICK));
            var itemSlow = new net.minecraft.world.entity.item.ItemEntity(level, h.absoluteVec(new Vec3(3.5, 1.2, 3.5)).x, h.absoluteVec(new Vec3(3.5, 1.2, 3.5)).y,
                h.absoluteVec(new Vec3(3.5, 1.2, 3.5)).z, new ItemStack(Items.STICK));
            itemFast.setDeltaMovement(Vec3.ZERO);   // (a spawned item's random toss, three times as fast, takes it out of the field)
            itemSlow.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(itemFast);
            level.addFreshEntity(itemSlow);
            // an unbound enderman in the 3x half runs at 1x (Baughn 2026-11-10: unbound mobs ignore fields)
            var ender = net.minecraft.world.entity.EntityTypes.ENDERMAN.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
            var ep = h.absoluteVec(new Vec3(12.5, 1, 5.5));
            ender.snapTo(ep.x, ep.y, ep.z, 0, 0);
            ender.setNoAi(true);
            ender.setPersistenceRequired();   // (else it despawns when another test's player is over 128 blocks away)
            level.addFreshEntity(ender);
            int e0 = ender.tickCount;
            c.cleanup.add(() -> {
                itemFast.discard();
                itemSlow.discard();
                ender.discard();
            });
            return () -> {
                int et = ender.tickCount - e0;
                c.check("3x: an unbound enderman still ticks at 1x", et >= 95 && et <= 101, "ticks " + et + " in 100");
                // 100 ticks: a normal furnace is half way through its first ingot (200 ticks); a 3x one has one done
                c.check("3x: the furnace smelted an ingot", fast.getItem(2).getCount() >= 1, fast.getItem(2) + ", raw left " + fast.getItem(0));
                c.check("1x: not yet", slow.getItem(2).isEmpty(), slow.getItem(2).toString());
                int af = itemFast.getAge(), as = itemSlow.getAge();
                c.check("3x: an item ages ~3x as fast", as > 0 && af >= 2.6 * as && af <= 3.2 * as, "ages " + af + " / " + as);
            };
        }));
        // Baughn 2026-11-10: mobs in a 0.6x field run at 0.6x; unbound ones (endermen) at 1x
        CASES.put("slow_field_slows_mobs", new Spec(100, (h, c) -> {
            ServerLevel level = h.getLevel();
            halfField(h, c, 0.6);
            var pig = net.minecraft.world.entity.EntityTypes.PIG.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
            var ender = net.minecraft.world.entity.EntityTypes.ENDERMAN.create(level, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
            var pp = h.absoluteVec(new Vec3(12.5, 1, 3.5)); var ep = h.absoluteVec(new Vec3(12.5, 1, 5.5));
            pig.snapTo(pp.x, pp.y, pp.z, 0, 0);
            ender.snapTo(ep.x, ep.y, ep.z, 0, 0);
            pig.setNoAi(true);
            ender.setNoAi(true);
            ender.setPersistenceRequired();   // (as in accel_furnace_and_items)
            level.addFreshEntity(pig);
            level.addFreshEntity(ender);
            int p0 = pig.tickCount, e0 = ender.tickCount;
            c.cleanup.add(() -> {
                pig.discard();
                ender.discard();
            });
            return () -> {
                int pt = pig.tickCount - p0, et = ender.tickCount - e0;
                c.check("0.6x: a pig ticks ~60 of 100", pt >= 55 && pt <= 63, "ticks " + pt);
                c.check("0.6x: an unbound enderman ticks at 1x", et >= 95, "ticks " + et);
            };
        }));
        // Baughn 2026-11-10: a player's thrown snowball in stopped land eases from the player's rate to a halt over
        // Launches.EASE ticks; one nobody threw stops at once
        CASES.put("thrown_eases_to_a_halt", new Spec(20, (h, c) -> {
            ServerLevel level = h.getLevel();
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            org.erisia.stasis.Exempt.set(level.getServer(), player.getUUID(), true);   // (a thrower at rate 1, as a suited one)
            var a = h.absoluteVec(new Vec3(14.5, 3.5, 2.5)); var b = h.absoluteVec(new Vec3(14.5, 3.5, 6.5));
            var thrown = new net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball(level, a.x, a.y, a.z, new ItemStack(Items.SNOWBALL));
            thrown.setOwner(player);
            thrown.setDeltaMovement(0.5, 0, 0);
            var loose = new net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball(level, b.x, b.y, b.z, new ItemStack(Items.SNOWBALL));
            loose.setDeltaMovement(0.5, 0, 0);
            c.check("the spot is stopped", !Stasis.isRunning(level, BlockPos.containing(a)) && !Stasis.isRunning(level, BlockPos.containing(b)));
            level.addFreshEntity(thrown);
            level.addFreshEntity(loose);
            c.cleanup.add(() -> {
                thrown.discard();
                loose.discard();
                org.erisia.stasis.Exempt.set(level.getServer(), player.getUUID(), false);
            });
            return () -> {
                double moved = thrown.getX() - a.x;
                c.check("the thrown snowball flew on two ticks' worth (eased over 5 ticks)", moved > 0.9 && moved < 1.1, String.format("moved %.2f", moved));
                c.check("... and is frozen now", Stasis.isFrozen(thrown));
                c.check("the loose one never moved", Math.abs(loose.getX() - b.x) < 1e-6, String.format("moved %.3f", loose.getX() - b.x));
            };
        }, false));
        // the budget: a field holding more than accelBudget allows runs slower than its rate (Speeds)
        CASES.put("accel_budget", new Spec(1, (h, c) -> {
            ServerLevel level = h.getLevel();
            Field f = halfField(h, c, 3.0);
            for (int x = 11; x <= 13; x++) furnace(h, new BlockPos(x, 1, 4));
            furnace(h, new BlockPos(12, 1, 3));
            return () -> {
                int old = org.erisia.stasis.StasisConfig.setAccelBudgetForTests(2);
                try {
                    org.erisia.stasis.Speeds.recount(level.getServer());
                    double held = org.erisia.stasis.Speeds.held(level, f), a = org.erisia.stasis.Speeds.achieved(level, f);
                    c.check("it counts its 4 furnaces", held == 4, "held " + held);
                    c.check("budget 2 extra ticks for 4: 1.5x", Math.abs(a - 1.5) < 1e-9, "achieved " + a);
                    c.check("speedAt follows the achieved rate", Math.abs(Stasis.speedAt(level, h.absolutePos(new BlockPos(12, 1, 4))) - 1.5) < 1e-9);
                } finally {
                    org.erisia.stasis.StasisConfig.setAccelBudgetForTests(old);
                    org.erisia.stasis.Speeds.recount(level.getServer());
                }
                c.check("back to the default budget: 3x", Math.abs(org.erisia.stasis.Speeds.achieved(level, f) - 3.0) < 1e-9);
            };
        }));
        // an acceleration field works where time isn't stopped at all (spreading mode's running land, the Nether)
        CASES.put("accel_in_running_land", new Spec(1, (h, c) -> () -> {
            // a level whose time doesn't stop (the Nether, unless the test config stops it)
            ServerLevel lv = null;
            for (ServerLevel l : h.getLevel().getServer().getAllLevels()) if (!Stasis.stops(l)) lv = l;
            if (lv == null) {
                c.check("a level that doesn't stop (skipped: none)", true);
                return;
            }
            final BlockPos q = new BlockPos(1000, 80, 1000);
            final ServerLevel lvl = lv;
            Field f = FieldData.get(lvl).add(lvl, q.getX() + 0.5, q.getY() + 0.5, q.getZ() + 0.5, 3, false, 2.0);
            c.cleanup.add(() -> FieldData.get(lvl).remove(lvl, f.id()));
            c.check("running land: speedAt 2 inside, rateAt 1", Stasis.speedAt(lvl, q) == 2.0 && Stasis.rateAt(lvl, q) == 1.0,
                Stasis.speedAt(lvl, q) + " " + Stasis.rateAt(lvl, q));
            long d = lvl.createTick(q, Blocks.STONE, 10).triggerTick() - lvl.getGameTime();
            c.check("running land: delay 10 -> 5 at 2x", d == 5, "delay " + d);
        }));
        // spreading mode (Baughn 2026-10-19; Spread): a column the stillness hasn't reached runs at rate 1 with or without
        // a field; a stilled one follows the base rules (stopped, or its field's rate); P moving on changes the answer
        // (the server keeps no P-dependent cache: Stasis.version is the client's); the Nether runs until the spread is
        // complete; sectionState agrees with the blocks
        CASES.put("spread_rates", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            BlockPos spawn = h.absolutePos(new BlockPos(3, 1, 4));
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, spawn.getX(), spawn.getZ(), 200);
            // the centre column of the first cell to still (rank 0)
            BlockPos still = null;
            for (int i = 0; i < m.n && still == null; i++)
                for (int k = 0; k < m.n && still == null; k++)
                    if (m.rank(m.cellX0 + i, m.cellZ0 + k) == 0)
                        still = new BlockPos((m.cellX0 + i) * org.erisia.stasis.SpreadMap.CELL + 16, spawn.getY(), (m.cellZ0 + k) * org.erisia.stasis.SpreadMap.CELL + 16);
            if (still == null) {
                c.check("the map has a rank 0 cell", false);
                return;
            }
            BlockPos b = still;
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            int v0 = Stasis.version();
            // (below the split, where every running low cell, spawn's among them, is connected to spawn; and below the spawn
            // column's own value: it is a blend of spawn's cell and its neighbours, and spawn's cell is only guaranteed a
            // rank >= split - 1, so near a cell edge the column can still before a third: the test failed now and then.
            // Live, the spawn area holds it; the test server has none)
            int pTest = (int) Math.min(m.count / 3, Math.max(1, org.erisia.stasis.SpreadMap.rank1024(m, spawn.getX(), spawn.getZ()) / org.erisia.stasis.SpreadMap.SCALE - 1));
            org.erisia.stasis.Spread.testInstall(m, pTest);
            c.check("installing bumps the version", Stasis.version() != v0);
            c.check("spawn column runs (no field needed)", Stasis.rateAt(level, spawn) == 1.0 && Stasis.rateAt(level, spawn.above(40)) == 1.0,
                String.format("rate %.2f / %.2f, active %b, runs %b, stilled %b", Stasis.rateAt(level, spawn), Stasis.rateAt(level, spawn.above(40)),
                    org.erisia.stasis.Spread.active(level), Stasis.spreadRuns(level, spawn.getX(), spawn.getZ()),
                    org.erisia.stasis.SpreadMap.stilled(m, spawn.getX(), spawn.getZ(), pTest)));
            c.check("a stilled column is stopped", Stasis.rateAt(level, b) == 0.0 && !Stasis.isRunning(level, b.below(30)));
            c.check("mayRunInColumn: spawn's chunk", Stasis.mayRunInColumn(level, net.minecraft.world.level.ChunkPos.pack(spawn.getX() >> 4, spawn.getZ() >> 4)));
            Field slow = field(h, c, h.relativeVec(Vec3.atCenterOf(spawn)), 3.0, 0.3);
            c.check("a slow field in running land: still 1", Stasis.rateAt(level, spawn) == 1.0, "" + Stasis.rateAt(level, spawn));
            Field f = FieldData.get(level).add(level, b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5, 3.0, false, 0.6);
            c.cleanup.add(0, () -> FieldData.get(level).remove(level, f.id()));
            c.check("a field in stilled land runs at its rate", Stasis.rateAt(level, b) == 0.6, "" + Stasis.rateAt(level, b));
            c.check("just outside it: stopped", Stasis.rateAt(level, b.east(5)) == 0.0 || !org.erisia.stasis.SpreadMap.stilled(m, b.getX() + 5, b.getZ(), pTest));
            // sectionState never claims RUNNING or STOPPED for a section with a block that disagrees
            for (BlockPos at : new BlockPos[]{spawn, b}) {
                int sx = at.getX() >> 4, sy = at.getY() >> 4, sz = at.getZ() >> 4;
                int st = Stasis.sectionState(level, sx, sy, sz);
                boolean any = false, all = true;
                for (int x = 0; x < 16; x++)
                    for (int y = 0; y < 16; y++)
                        for (int z = 0; z < 16; z++) {
                            boolean r = Stasis.isRunningLand(level, new BlockPos((sx << 4) + x, (sy << 4) + y, (sz << 4) + z));
                            any |= r;
                            all &= r;
                        }
                c.check("sectionState agrees with the blocks at " + at.toShortString(),
                    st == Stasis.SECTION_MIXED || (st == Stasis.SECTION_RUNNING) == all && (st == Stasis.SECTION_STOPPED) == !any, "state " + st + " any " + any + " all " + all);
            }
            var nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            if (nether != null) c.check("the Nether runs until the spread is complete", !Stasis.stops(nether) && Stasis.rateAt(nether, BlockPos.ZERO) == 1.0);
            // P back to 0: nothing inside the map is stilled
            org.erisia.stasis.Spread.testInstall(m, 0);
            c.check("P 0: the stilled column runs again, at 1 (over its field's 0.6)", Stasis.rateAt(level, b) == 1.0);
            // P = N: everything is stilled, spawn too (Baughn: decision 2), fields still work
            org.erisia.stasis.Spread.testInstall(m, m.count);
            c.check("P N: spawn is stilled; its slow field runs it at 0.3", Stasis.rateAt(level, spawn) == 0.3 && Stasis.rateAt(level, spawn.above(40)) == 0.0);
            c.check("outside the map: stilled from the start", Stasis.rateAt(level, spawn.east(500)) == 0.0);
            org.erisia.stasis.Spread.testReset();
            c.check("back in stopped mode: the stilled column is stopped, its field runs", Stasis.rateAt(level, b) == 0.6 && Stasis.rateAt(level, b.east(9)) == 0.0);
            if (nether != null) c.check("back in stopped mode the Nether stops", Stasis.stops(nether));
            c.check("slow field", slow.rate() == 0.3);
        }, false, true));
        // spreading mode, drifting deeps (Baughn 2026-10-19): a drifting deep stops time on running land it passes over
        // where no field holds it (rateAt 0, so a block tick doesn't run); the land's own rate (flames, meshing) stays 1;
        // an unsuited player caught in one is held, not made a statue (Freezing.SPREAD_DEEP_HOLDS)
        // Baughn 2026-10-22: before hard mode no stasis clouds on land at or above min(80 %, coverage + 20 %) stability
        CASES.put("spread_calm_keeps_deeps_off_stable_land", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            int old = org.erisia.stasis.Deeps.seed(level);
            org.erisia.stasis.Deeps.testDeeps = true;
            FieldData.get(level).testDeepSeed(777);
            c.cleanup.add(() -> {
                org.erisia.stasis.Deeps.testDeeps = false;
                FieldData.get(level).testDeepSeed(old);
            });
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            var near = org.erisia.stasis.Deeps.near(0, 0, org.erisia.stasis.Deeps.time(level), 777);
            var d = near.stream().filter(x -> x.strength() > 0.9f && x.radius() > 20 && !x.puff()).findFirst();
            if (d.isEmpty()) {
                c.check("found a strong deep", false, near.toString());
                return;
            }
            int bx = (int) Math.floor(d.get().x()), bz = (int) Math.floor(d.get().z());
            // spawn on the deep: its land is the map's most stable (spawn's raise), far above 20 % at P 0
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(777, bx, bz, 600);
            org.erisia.stasis.Spread.testInstall(m, 0);
            double st = org.erisia.stasis.SpreadMap.rank1024(m, bx, bz) / (double) org.erisia.stasis.SpreadMap.SCALE / m.count;
            float calm = org.erisia.stasis.Deeps.calm(level, d.get());
            c.check("the deep's land is stable (> 25 %)", st > 0.25, "stability " + st);
            c.check("so the deep is calmed away before hard mode", calm == 0f, "calm " + calm);
            org.erisia.stasis.Deeps.calmOff = true;
            c.check("(calm off: the deep is back)", org.erisia.stasis.Deeps.calm(level, d.get()) == 1f, "");
            org.erisia.stasis.Deeps.calmOff = false;
        }, false, true));
        CASES.put("spread_deep_stops_running_land", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            int old = org.erisia.stasis.Deeps.seed(level);
            org.erisia.stasis.Deeps.testDeeps = true;
            FieldData.get(level).testDeepSeed(777);
            c.cleanup.add(() -> {
                org.erisia.stasis.Deeps.testDeeps = false;
                FieldData.get(level).testDeepSeed(old);
            });
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            // (this test is about the stop: the deep sits on spawn's high ground, which calm() would keep it off)
            org.erisia.stasis.Deeps.calmOff = true;
            c.cleanup.add(() -> org.erisia.stasis.Deeps.calmOff = false);
            var near = org.erisia.stasis.Deeps.near(0, 0, org.erisia.stasis.Deeps.time(level), 777);
            // (a lull holds a drifting deep off by design (Stasis.heldOff), and seed 777's lulls drift too: skip a deep whose
            // centre one covers now. Queue #31 ran at game tick ~20580, inside such a window)
            var d = near.stream().filter(x -> x.strength() > 0.9f && x.radius() > 20 && !x.puff()
                && org.erisia.stasis.Lulls.rateAt(level, (int) Math.floor(x.x()), (int) Math.floor(x.z())) <= 0).findFirst();
            if (d.isEmpty()) {
                c.check("found a strong deep outside a lull", false, near.toString());
                return;
            }
            int bx = (int) Math.floor(d.get().x()), bz = (int) Math.floor(d.get().z());
            for (int cx = -1; cx <= 1; cx++)
                for (int cz = -1; cz <= 1; cz++) level.getChunk((bx >> 4) + cx, (bz >> 4) + cz);
            int surf = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            BlockPos in = new BlockPos(bx, surf + 1, bz);
            // a map round the deep at P 0: every column inside it runs
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(777, bx, bz, 600);
            org.erisia.stasis.Spread.testInstall(m, 0);
            c.check("the deep's centre column is running spread land", Stasis.spreadRuns(level, bx, bz));
            c.check("the deep is there", org.erisia.stasis.Deeps.at(level, in.getX(), in.getY(), in.getZ()) > org.erisia.stasis.Deeps.THRESHOLD,
                "" + org.erisia.stasis.Deeps.at(level, in.getX(), in.getY(), in.getZ()));
            c.check("a drifting deep stops running land", Stasis.rateAt(level, in) == 0.0 && Stasis.rateAtSteady(level, in.getX(), in.getY(), in.getZ()) == 0.0);
            c.check("so a block tick there doesn't run", !Stasis.ticksNow(level, in));
            c.check("the land itself still runs (flame light, meshing)", Stasis.rateAtLand(level, in.getX(), in.getY(), in.getZ()) == 1.0);
            c.check("caves far under it run", Stasis.rateAt(level, in.below(40)) == 1.0 || org.erisia.stasis.StaticDeeps.inRift(level, bx, in.getY() - 40, bz));
            BlockPos far = in.east((int) d.get().radius() + 80);
            if (org.erisia.stasis.Deeps.at(level, far.getX(), far.getY(), far.getZ()) <= 0)
                c.check("outside the deep: running", Stasis.rateAt(level, far) == 1.0);
            Field f = FieldData.get(level).add(level, bx + 0.5, surf + 1.5, bz + 0.5, 4.0, false, 0.5);
            c.cleanup.add(0, () -> FieldData.get(level).remove(level, f.id()));
            c.check("a field holds the deep off: rate 1 (running land)", Stasis.rateAt(level, in) == 1.0, "" + Stasis.rateAt(level, in));
            FieldData.get(level).remove(level, f.id());
            // an unsuited player caught in it is held (one game tick: the deep stands still meanwhile)
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            p.teleportTo(in.getX() + 0.5, in.getY(), in.getZ() + 0.5);
            boolean was = Freezing.SPREAD_DEEP_HOLDS;
            Freezing.SPREAD_DEEP_HOLDS = true;
            for (int i = 0; i < org.erisia.stasis.StasisConfig.freezeTicks() + 50; i++) Freezing.tick(p);
            Freezing.SPREAD_DEEP_HOLDS = was;
            c.check("held by the deep, not a statue", p.isAlive() && Freezing.describe(p).contains("held by a deep"),
                "alive " + p.isAlive() + ", " + Freezing.describe(p));
            remove(h, p);
        }, false, true));
        // spreading mode's front warnings (FrontWarnings; Baughn, spread-DESIGN.md step 3): a player in running land
        // hears on the action bar how long until the stillness reaches this column (Argon: the time until it stills, not
        // the distance), once per threshold crossed, then a countdown under 30 s; nothing inside a field, nothing once
        // stilled (Freezing's messages then). The clock is set so P sits just below the player's column's rank.
        CASES.put("spread_front_warnings", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            var savedSpawn = level.getRespawnData();
            c.cleanup.add(() -> level.setRespawnData(savedSpawn));
            // the spawn area keeps its land running when stilled, so it gets no warnings: put spawn far away
            level.setRespawnData(net.minecraft.world.level.storage.LevelData.RespawnData.of(net.minecraft.world.level.Level.OVERWORLD,
                at.offset(100_000, 0, 100_000), 0f, 0f));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, at.getX(), at.getZ(), 200);
            org.erisia.stasis.Spread.testInstall(m, 0);
            double[] was = org.erisia.stasis.Spread.testClock(server, 0, false, 0);
            c.cleanup.add(0, () -> org.erisia.stasis.Spread.testClockRestore(server, was));
            double tAt = org.erisia.stasis.Spread.testSecondsUntilStill(server, at.getX(), at.getZ());
            boolean hard = Double.isInfinite(tAt);
            if (hard) {   // above the cap: only hard mode stills it
                org.erisia.stasis.Spread.testClock(server, 0, true, 0);
                tAt = org.erisia.stasis.Spread.testSecondsUntilStill(server, at.getX(), at.getZ());
            }
            if (!(tAt > 1200)) {
                c.check("the column stills later than 20 min in", false, "" + tAt);
                return;
            }
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            double t = tAt;
            java.util.function.DoubleFunction<String> before = left -> {
                org.erisia.stasis.Spread.testClock(server, t - left, hard, 0);
                org.erisia.stasis.FrontWarnings.check(p);
                return org.erisia.stasis.FrontWarnings.describe(p);
            };
            c.check("the player's spot runs", Stasis.spreadRuns(level, p.getBlockX(), p.getBlockZ()) && Stasis.isRunning(level, p.blockPosition()));
            c.check("20 min out: nothing", before.apply(1200).equals("none"), before.apply(1200));
            c.check("250 s out: about 5 minutes", before.apply(250).equals("sent 1: The stillness reaches this spot in about 5 minutes"), org.erisia.stasis.FrontWarnings.describe(p));
            c.check("again: no repeat", before.apply(240).startsWith("sent 1:"), org.erisia.stasis.FrontWarnings.describe(p));
            c.check("100 s out: about 2 minutes", before.apply(100).equals("sent 2: The stillness reaches this spot in about 2 minutes"), org.erisia.stasis.FrontWarnings.describe(p));
            c.check("20 s out: the countdown", before.apply(20).equals("sent 3: The stillness reaches this spot in 20 s"), org.erisia.stasis.FrontWarnings.describe(p));
            c.check("each second", before.apply(19).equals("sent 4: The stillness reaches this spot in 19 s"), org.erisia.stasis.FrontWarnings.describe(p));
            // back to safer ground (here: the clock back) forgets the marks, so a later approach warns again
            before.apply(1000);
            c.check("approaching again warns again", before.apply(250).equals("sent 5: The stillness reaches this spot in about 5 minutes"), org.erisia.stasis.FrontWarnings.describe(p));
            // a field holds the spot: it keeps running, so no warning
            Field f = FieldData.get(level).add(level, p.getX(), p.getY() + 1, p.getZ(), 3.0, false, 0.6);
            c.cleanup.add(0, () -> FieldData.get(level).remove(level, f.id()));
            c.check("inside a field: no countdown", before.apply(20).startsWith("sent 5:"), org.erisia.stasis.FrontWarnings.describe(p));
            FieldData.get(level).remove(level, f.id());
            // stilled: Freezing's messages own the action bar
            c.check("once stilled: nothing (Freezing's turn)", before.apply(-5).equals("none") && !Stasis.spreadRuns(level, p.getBlockX(), p.getBlockZ()),
                org.erisia.stasis.FrontWarnings.describe(p));
        }, false, true));
        // spreading mode's hard mode (step 4a; Baughn's brief: the dragon's death starts it): the one entry point (the
        // dragon's death through EnderDragonFightMixin, and the command) sets it once; the coverage goes on from where it
        // stood, P doesn't jump; storms are off before and scheduled from the instant after (tau = t up to it); the End
        // keeps running until the flash, when its players are sent home with the advancement; a death in the End meanwhile
        // is a teleport instead; then the End is stilled and the way in is closed. Players stay beyond 192 blocks of the
        // island's centre so the test End's dragon fight doesn't wake.
        CASES.put("spread_hard_mode_entry", new Spec((int) org.erisia.stasis.HardMode.flashTicks() + 30, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            ServerLevel ow = server.overworld(), end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return () -> { };
            }
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, at.getX(), at.getZ(), 400);
            org.erisia.stasis.Spread.testInstall(m, 0);
            // a fifth of spreadHours online: coverage a fifth of the cap, well short of it
            double secs = 0.2 * org.erisia.stasis.StasisConfig.spreadHoursForTests() * 3600;
            double[] was = org.erisia.stasis.Spread.testClock(server, secs, false, 0);
            var before = org.erisia.stasis.Spread.testServerState();
            List<ServerPlayer> ps = new ArrayList<>();
            c.cleanup.add(() -> ps.forEach(p -> remove(h, p)));
            c.cleanup.add(org.erisia.stasis.HardMode::testReset);
            c.cleanup.add(() -> org.erisia.stasis.Spread.testClockRestore(server, was));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            c.check("before: not hard, storms off (no origin)", !org.erisia.stasis.Spread.hard(server) && Double.isNaN(org.erisia.stasis.Storms.origin(ow))
                && org.erisia.stasis.Storms.intensity(12345, null, org.erisia.stasis.Storms.origin(ow), 1e6) == 0);
            c.check("before: the End runs", !Stasis.stops(end));
            ServerPlayer stays = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true), dies = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            ps.add(stays);
            ps.add(dies);
            for (ServerPlayer p : ps)
                p.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(300.5, 4, 0.5 + 10 * ps.indexOf(p)), Vec3.ZERO, 0, 0,
                    net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            c.check("both players are in the End", ps.stream().allMatch(p -> p.level() == end));
            double now = ow.getGameTime() / 20.0;
            // (the End rift's work would rebuild the test End for minutes: off here, EndRift has its own tests)
            org.erisia.stasis.EndRift.testOff = true;
            c.cleanup.add(() -> org.erisia.stasis.EndRift.testOff = false);
            // a dragon still alive at the command's entry (AdventurAgent): it goes at the flash, with no XP and the fight ended
            var dragon = net.minecraft.world.entity.EntityTypes.ENDER_DRAGON.create(end, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            if (dragon != null) {
                // (above the players, its chunk held loaded: a dragon added to an unloaded chunk isn't in the level's lookups)
                if (end.setChunkForced(300 >> 4, 0, true)) c.cleanup.add(() -> end.setChunkForced(300 >> 4, 0, false));
                // Wait (here, at most 10 s) until the chunk's entities are tracked. The test server runs ticks as fast as it
                // can, so a fresh End chunk could still be generating at the flash 6 s of game time later: a dragon added
                // before the chunk's full promotion is hidden from getEntities, the flash missed it, and it showed up
                // after (failed 1 in 5 on 2026-10-30, "removed false, 1 dragons"; 185 ms in setChunkForced that run).
                var dragonChunk = new net.minecraft.world.level.ChunkPos(300 >> 4, 0);
                long until = System.nanoTime() + 10_000_000_000L;
                while (!end.areEntitiesActuallyLoadedAndTicking(dragonChunk) && System.nanoTime() < until)
                    if (!end.getChunkSource().pollTask()) java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
                dragon.setPos(300.5, 30, 5.5);
                dragon.setNoAi(true);   // (it would fly about the test End for the 6 s)
                boolean added = end.addFreshEntity(dragon);
                c.cleanup.add(dragon::discard);
                boolean seen = end.getEntities(net.minecraft.world.entity.EntityTypes.ENDER_DRAGON, x -> x == dragon).size() == 1;
                c.check("a dragon is alive in the End at the entry, in the level's lookups", added && !dragon.isRemoved() && seen,
                    "added " + added + ", seen " + seen);
            }
            boolean first = org.erisia.stasis.HardMode.enter(server, "test"), again = org.erisia.stasis.HardMode.enter(server, "test again");
            c.check("the entry point enters once", first && !again && org.erisia.stasis.Spread.hard(server), first + " " + again);
            var after = org.erisia.stasis.Spread.testServerState();
            c.check("P doesn't jump at the instant", after.p() == before.p() && after.hard(), before.p() + " -> " + after.p());
            c.check("status: from the coverage of the instant", org.erisia.stasis.Spread.status(server, null).contains("from coverage 0.") 
                && !org.erisia.stasis.Spread.status(server, null).contains("from coverage 0.8"), org.erisia.stasis.Spread.status(server, null));
            double o = org.erisia.stasis.Storms.origin(ow);
            c.check("storms: the origin is the instant", Math.abs(o - now) < 0.051, o + " vs " + now);
            c.check("tau is the real clock up to the origin and on from it", org.erisia.stasis.Storms.tau(ow, o - 100) == o - 100
                && Math.abs(org.erisia.stasis.Storms.tau(ow, o) - o) < 1e-9);
            var next = org.erisia.stasis.Storms.next(12345, o, o);
            c.check("after: storms are scheduled from the origin", next != null && next.start() >= o
                && org.erisia.stasis.Storms.intensity(12345, null, o, next.start() + next.length() / 2) > 0.99, String.valueOf(next));
            c.check("the End keeps running until the flash", !Stasis.stops(end) && Boolean.FALSE.equals(org.erisia.stasis.HardMode.testFlashed()));
            // the finale hurts nobody (AdventurAgent took 10.5 before the flash); /kill still works
            var ds = end.damageSources();
            c.check("until the flash no damage in the End", org.erisia.stasis.HardMode.shields(stays, ds.explosion(null, null))
                && org.erisia.stasis.HardMode.shields(stays, ds.fall()) && org.erisia.stasis.HardMode.shields(stays, ds.generic())
                && !org.erisia.stasis.HardMode.shields(stays, ds.genericKill()));
            // a death in the End before the flash: sent home instead
            // (die directly: a mock player has no loaded client, so ServerPlayer.isInvulnerableTo turns all damage away)
            dies.setHealth(0);
            dies.die(end.damageSources().fellOutOfWorld());
            boolean[] diedOk = {dies.isAlive() && dies.level().dimension() == net.minecraft.world.level.Level.OVERWORLD && hasBreakingIt(dies)};
            boolean[] stillThere = {stays.level() == end};
            boolean[] flashed = new boolean[1], endStopped = new boolean[1], blocked = new boolean[1], shieldAfter = new boolean[1],
                dragonGone = new boolean[1], fightOver = new boolean[1], fightSeen = new boolean[1];
            String[] dragonInfo = {""};
            h.runAfterDelay(org.erisia.stasis.HardMode.flashTicks() + 5, () -> {
                flashed[0] = Boolean.TRUE.equals(org.erisia.stasis.HardMode.testFlashed());
                endStopped[0] = Stasis.stops(end) && org.erisia.stasis.Spread.testServerState().endStill();
                shieldAfter[0] = org.erisia.stasis.HardMode.shields(stays, end.damageSources().generic());
                int dragons = end.getEntities(net.minecraft.world.entity.EntityTypes.ENDER_DRAGON, x -> true).size();
                var orbs = end.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class, new net.minecraft.world.phys.AABB(-400, -64, -400, 400, 320, 400));
                dragonGone[0] = dragon != null && dragon.isRemoved() && dragons == 0 && orbs.isEmpty();
                dragonInfo[0] = dragons + " dragons, " + orbs.size() + " orbs" + (orbs.isEmpty() ? "" : " at " + orbs.get(0).position());
                var fight = end.getDragonFight();
                fightOver[0] = fight == null || fight.hasPreviouslyKilledDragon() && fight.dragonKilled && !fight.dragonEvent.isVisible();
                fightSeen[0] = fight != null;
                // the way back is closed for survival players
                var into = new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(300.5, 4, 0.5), Vec3.ZERO, 0, 0,
                    net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING);
                blocked[0] = stays.teleport(into) == null && stays.level() != end;
            });
            return () -> {
                c.check("a death in the End meanwhile: alive, at home, with the advancement", diedOk[0],
                    "alive " + dies.isAlive() + " in " + dies.level().dimension().identifier());
                c.check("the other stayed until the flash", stillThere[0]);
                c.check("the flash: sent home with the advancement", stays.isAlive() && stays.level().dimension() == net.minecraft.world.level.Level.OVERWORLD
                    && hasBreakingIt(stays), "in " + stays.level().dimension().identifier() + ", advancement " + hasBreakingIt(stays));
                c.check("the flash came, then the End stilled", flashed[0] && endStopped[0], flashed[0] + " " + endStopped[0]);
                c.check("after hard mode the End can't be entered", blocked[0]);
                c.check("after the flash damage counts again", !shieldAfter[0]);
                c.check("the flash removes a dragon still alive, no XP", dragonGone[0], dragon == null ? "no dragon made" : "removed " + dragon.isRemoved() + ", " + dragonInfo[0]);
                c.check("and ends the fight as a kill would (killed, no boss bar)", fightOver[0], fightSeen[0] ? "the test End's fight" : "no fight in the test End");
            };
        }, false, true));
        // the End rift's pieces (EndRift, step 5), in the test area: a pillar sector's column loses only its end stone and a
        // core column also the pillars' obsidian (a player's chest stays, floating); a shard flies and lands its block in air
        // only, then goes; the saved state round-trips with defaults for an older save
        CASES.put("end_rift_lift_and_shards", new Spec(org.erisia.stasis.EndRift.FLIGHT_MAX + 10, (h, c) -> {
            ServerLevel level = h.getLevel();
            c.check("the saved state's codec round-trips, with defaults for an empty tag", org.erisia.stasis.EndRift.testCodecRoundTrip());
            BlockPos a = h.absolutePos(new BlockPos(2, 1, 2));
            net.minecraft.world.level.block.Block[] col = {Blocks.END_STONE, Blocks.COBBLESTONE, Blocks.END_STONE, Blocks.OBSIDIAN, Blocks.END_STONE};
            for (int i = 0; i < col.length; i++) level.setBlock(a.above(i), col[i].defaultBlockState(), 2);
            int n = org.erisia.stasis.EndRift.testLiftColumn(level, a.getX(), a.getZ(), false, a.getY());
            c.check("a sector's column: only the end stone goes, the rest floats", n == 3 && level.getBlockState(a).isAir() && level.getBlockState(a.above(1)).is(Blocks.COBBLESTONE)
                && level.getBlockState(a.above(2)).isAir() && level.getBlockState(a.above(3)).is(Blocks.OBSIDIAN) && level.getBlockState(a.above(4)).isAir(), "removed " + n);
            BlockPos b = h.absolutePos(new BlockPos(4, 1, 2));
            net.minecraft.world.level.block.Block[] core = {Blocks.END_STONE, Blocks.OBSIDIAN, Blocks.CHEST, Blocks.END_STONE};
            for (int i = 0; i < core.length; i++) level.setBlock(b.above(i), core[i].defaultBlockState(), 2);
            n = org.erisia.stasis.EndRift.testLiftColumn(level, b.getX(), b.getZ(), true, b.getY());
            c.check("a core column: the obsidian goes too, a chest stays", n == 3 && level.getBlockState(b.above(1)).isAir() && level.getBlockState(b.above(2)).is(Blocks.CHEST),
                "removed " + n);
            BlockPos from = h.absolutePos(new BlockPos(2, 3, 6)), to = h.absolutePos(new BlockPos(10, 4, 6)), busy = h.absolutePos(new BlockPos(12, 2, 6));
            level.setBlock(busy, Blocks.COBBLESTONE.defaultBlockState(), 2);
            int before = org.erisia.stasis.EndRift.testShards();
            org.erisia.stasis.EndRift.testShard(level, from, to, Blocks.END_STONE.defaultBlockState());
            org.erisia.stasis.EndRift.testShard(level, from.east(), busy, Blocks.END_STONE.defaultBlockState());
            net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(h.absolutePos(BlockPos.ZERO)).inflate(24);
            java.util.function.IntSupplier displays = () -> level.getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class, area,
                x -> x.entityTags().contains("stasisdelvers_end_shard")).size();
            c.check("two shards in the air", org.erisia.stasis.EndRift.testShards() == before + 2 && displays.getAsInt() == 2,
                org.erisia.stasis.EndRift.testShards() + " shards, " + displays.getAsInt() + " displays");
            boolean[] midway = new boolean[1];
            h.runAfterDelay(30, () -> midway[0] = level.getBlockState(to).isAir() && displays.getAsInt() == 2);
            return () -> {
                c.check("midway: still flying, nothing placed", midway[0]);
                c.check("landed: its block is there", level.getBlockState(to).is(Blocks.END_STONE), level.getBlockState(to).toString());
                c.check("into air only: the block in the way stays", level.getBlockState(busy).is(Blocks.COBBLESTONE));
                c.check("the shards are gone", displays.getAsInt() == 0 && org.erisia.stasis.EndRift.testShards() == before,
                    displays.getAsInt() + " displays, " + org.erisia.stasis.EndRift.testShards() + " shards");
            };
        }));
        // the End's stages (EndRift; Baughn: each pillar crystal broken lifts part of the island): in the test End, a pillar's
        // own crystal destroyed records its pillar once; a player's crystal (no bottom) on a pillar and a crystal away from
        // the pillars don't count; the command's path records another; the lifts are queued (no block is written: paused)
        CASES.put("end_rift_crystal_stages", new Spec(12, (h, c) -> {
            var server = h.getLevel().getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return () -> { };
            }
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, 0, 0, 200);
            org.erisia.stasis.Spread.testInstall(m, 0);
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            org.erisia.stasis.EndRift.testPaused = true;
            org.erisia.stasis.EndRift.testReset(end);
            c.cleanup.add(() -> {
                org.erisia.stasis.EndRift.testReset(end);
                org.erisia.stasis.EndRift.testPaused = false;
            });
            var spikes = net.minecraft.world.level.levelgen.feature.EndSpikeFeature.getSpikesForLevel(end);
            c.check("the End has its ten pillars", spikes.size() == 10, String.valueOf(spikes.size()));
            if (spikes.size() < 3) return () -> { };
            var s0 = spikes.get(0);
            var s1 = spikes.get(1);
            List<long[]> forced = new ArrayList<>();
            for (int[] k : new int[][]{{s0.getCenterX() >> 4, s0.getCenterZ() >> 4}, {s1.getCenterX() >> 4, s1.getCenterZ() >> 4}, {0, 0}}) {
                end.getChunk(k[0], k[1]);
                if (end.setChunkForced(k[0], k[1], true)) forced.add(new long[]{k[0], k[1]});
            }
            c.cleanup.add(() -> forced.forEach(k -> end.setChunkForced((int) k[0], (int) k[1], false)));
            int[] after = new int[5];
            boolean[] cmd = new boolean[2];
            String[] jobs = {""};
            h.runAfterDelay(5, () -> {
                java.util.function.Function<double[], net.minecraft.world.entity.boss.enderdragon.EndCrystal> crystal = at -> {
                    var k = new net.minecraft.world.entity.boss.enderdragon.EndCrystal(end, at[0], at[1], at[2]);
                    end.addFreshEntity(k);
                    return k;
                };
                crystal.apply(new double[]{s0.getCenterX() + 0.5, s0.getHeight() + 1, s0.getCenterZ() + 0.5}).discard();
                after[0] = org.erisia.stasis.EndRift.testBroken(end);
                crystal.apply(new double[]{s0.getCenterX() + 0.5, s0.getHeight() + 1, s0.getCenterZ() + 0.5}).kill(end);
                after[1] = org.erisia.stasis.EndRift.testBroken(end);
                var mine = crystal.apply(new double[]{s1.getCenterX() + 0.5, s1.getHeight() + 1, s1.getCenterZ() + 0.5});
                mine.setShowBottom(false);
                mine.discard();
                after[2] = org.erisia.stasis.EndRift.testBroken(end);
                crystal.apply(new double[]{0.5, 90, 0.5}).discard();
                after[3] = org.erisia.stasis.EndRift.testBroken(end);
                cmd[0] = org.erisia.stasis.EndRift.crystalBroken(end, 2);
                cmd[1] = org.erisia.stasis.EndRift.crystalBroken(end, 2);
                after[4] = org.erisia.stasis.EndRift.testBroken(end);
                jobs[0] = org.erisia.stasis.EndRift.testJobs(end);
            });
            return () -> {
                c.check("a pillar's crystal destroyed: its pillar is recorded", after[0] == 1, Integer.toBinaryString(after[0]));
                c.check("again on the same pillar: once only", after[1] == 1, Integer.toBinaryString(after[1]));
                c.check("a player's crystal on a pillar doesn't count", after[2] == 1, Integer.toBinaryString(after[2]));
                c.check("a crystal away from the pillars doesn't count", after[3] == 1, Integer.toBinaryString(after[3]));
                c.check("the command's path records another, once", cmd[0] && !cmd[1] && after[4] == 0b101, cmd[0] + " " + cmd[1] + " " + Integer.toBinaryString(after[4]));
                c.check("their lifts are queued", jobs[0].contains("part 0 lift") && jobs[0].contains("part 2 lift"), jobs[0]);
            };
        }, false, true));
        // two of the End's stages carried out whole in the test End with nobody there (EndRift: the build's pace, its own
        // chunk tickets): a restart midway (the memory dropped) resumes from the saved state; then each sector's columns hold
        // no end stone, its islands stand, the core is untouched and no chunk stays forced
        CASES.put("end_rift_stage_builds", new Spec(1500, (h, c) -> {
            var server = h.getLevel().getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return () -> { };
            }
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, 0, 0, 200);
            org.erisia.stasis.Spread.testInstall(m, 0);
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            org.erisia.stasis.EndRift.testReset(end);
            c.cleanup.add(() -> org.erisia.stasis.EndRift.testReset(end));
            var pl = org.erisia.stasis.EndRift.testPlan(end);
            // (the islands may hang over their own sector's columns: their blocks aren't the island's)
            java.util.Set<Long> islands = new java.util.HashSet<>();
            for (int p = 0; p < pl.parts; p++) for (long b : pl.blocks(p)) islands.add(b);
            java.util.function.BiFunction<Integer, Integer, Integer> stone = (x, z) -> {
                int n = 0;
                for (int y = end.getMinY(); y < 128; y++)
                    if (end.getBlockState(new BlockPos(x, y, z)).is(Blocks.END_STONE) && !islands.contains(BlockPos.asLong(x, y, z))) n++;
                return n;
            };
            c.cleanup.add(() -> restoreFlatEnd(end, islands));
            int coreBefore = stone.apply(20, 12);
            long[] cols3 = pl.columns(3);
            int sectorBefore = 0;
            for (int i = 0; i < cols3.length; i += 97) sectorBefore += stone.apply(BlockPos.getX(cols3[i]), BlockPos.getZ(cols3[i]));
            c.check("before: the core and the sector have end stone", coreBefore > 0 && sectorBefore > 0, coreBefore + " " + sectorBefore);
            // slowly at first, so the restart finds them midway
            org.erisia.stasis.EndRift.testWrites = 200;
            c.cleanup.add(() -> org.erisia.stasis.EndRift.testWrites = 0);
            boolean ok = org.erisia.stasis.EndRift.crystalBroken(end, 3) && org.erisia.stasis.EndRift.crystalBroken(end, 5);
            c.check("two stages begin", ok);
            int[] mid = new int[4];
            h.runAfterDelay(25, () -> {
                int[] st = org.erisia.stasis.EndRift.testState(end);
                mid[0] = st[1];
                mid[1] = st[4];
                org.erisia.stasis.EndRift.testRestart(end);
                org.erisia.stasis.EndRift.testWrites = 0;
            });
            return () -> {
                int[] st = org.erisia.stasis.EndRift.testState(end);
                c.check("a restart came midway, with some chunks done and saved", mid[0] != 0b101000 && mid[1] > 0,
                    Integer.toBinaryString(mid[0]) + ", " + mid[1] + " chunks");
                c.check("both lifted and placed", (st[1] & 0b101000) == 0b101000 && (st[2] & 0b101000) == 0b101000,
                    Integer.toBinaryString(st[1]) + " " + Integer.toBinaryString(st[2]));
                c.check("no chunk stays forced", st[3] == 0, String.valueOf(st[3]));
                int left = 0;
                for (int p : new int[]{3, 5}) {
                    long[] cs = pl.columns(p);
                    for (int i = 0; i < cs.length; i += 37) left += stone.apply(BlockPos.getX(cs[i]), BlockPos.getZ(cs[i]));
                }
                c.check("the sectors' columns hold no end stone", left == 0, String.valueOf(left));
                int missing = 0, n = 0;
                for (int p : new int[]{3, 5})
                    for (long b : pl.blocks(p)) {
                        n++;
                        if (end.getBlockState(BlockPos.of(b)).isAir()) missing++;
                    }
                c.check("their islands stand", n > 0 && missing == 0, missing + " of " + n + " missing");
                c.check("the core is untouched", stone.apply(20, 12) == coreBefore, coreBefore + " -> " + stone.apply(20, 12));
            };
        }, false, true));
        // the dragon's death in the test End with nobody there (EndRift.finale, as HardMode.explodeEnd calls it): every part
        // is lifted and every island placed; the island's columns hold no end stone (the core no pillar obsidian or fountain
        // bedrock either) but the islands'; the End rift's core is registered; no chunk stays forced
        CASES.put("end_rift_finale_builds", new Spec(3000, (h, c) -> {
            var server = h.getLevel().getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return () -> { };
            }
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, 0, 0, 200);
            org.erisia.stasis.Spread.testInstall(m, 0);
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            org.erisia.stasis.EndRift.testReset(end);
            c.cleanup.add(() -> org.erisia.stasis.EndRift.testReset(end));
            var pl = org.erisia.stasis.EndRift.testPlan(end);
            java.util.Set<Long> islands = new java.util.HashSet<>();
            for (int p = 0; p < pl.parts; p++) for (long b : pl.blocks(p)) islands.add(b);
            var spike = net.minecraft.world.level.levelgen.feature.EndSpikeFeature.getSpikesForLevel(end).get(0);
            java.util.function.BiFunction<Integer, Integer, int[]> column = (x, z) -> {
                int[] n = new int[2];
                for (int y = end.getMinY(); y < 128; y++) {
                    var st = end.getBlockState(new BlockPos(x, y, z));
                    if (islands.contains(BlockPos.asLong(x, y, z))) continue;
                    if (st.is(Blocks.END_STONE)) n[0]++;
                    if (st.is(Blocks.OBSIDIAN) || st.is(Blocks.BEDROCK)) n[1]++;
                }
                return n;
            };
            c.cleanup.add(() -> restoreFlatEnd(end, islands));
            // (the test End is flat: bedrock and three end stone; a pillar's stump, the fountain's bedrock and a player's block)
            for (int y = 4; y < 12; y++) end.setBlock(new BlockPos(spike.getCenterX(), y, spike.getCenterZ()), Blocks.OBSIDIAN.defaultBlockState(), 2);
            end.setBlock(new BlockPos(0, 4, 0), Blocks.BEDROCK.defaultBlockState(), 2);
            BlockPos mine = new BlockPos(30, 5, 30);
            end.setBlock(mine, Blocks.COBBLESTONE.defaultBlockState(), 2);
            int[] pillar = column.apply(spike.getCenterX(), spike.getCenterZ()), mid = column.apply(20, 12);
            c.check("before: a pillar and island under it", pillar[1] >= 8 && mid[0] >= 3, pillar[1] + " obsidian, " + mid[0] + " end stone");
            // as after the flash: hard mode (no End event) and the End stilled; the build happens in stopped time
            double[] was = org.erisia.stasis.Spread.testClock(server, 100, true, 50);
            c.cleanup.add(0, () -> org.erisia.stasis.Spread.testClockRestore(server, was));
            c.check("the End is stilled", Stasis.stops(end));
            // a pillar's crystal still standing, and a shard flying in the stilled End
            var standing = new net.minecraft.world.entity.boss.enderdragon.EndCrystal(end, spike.getCenterX() + 0.5, 12, spike.getCenterZ() + 0.5);
            end.addFreshEntity(standing);
            // (beyond the island's columns, so no lift takes its block again)
            BlockPos shardTo = new BlockPos(org.erisia.stasis.EndRiftPlan.ISLAND_RADIUS + 5, 30, 0);
            end.getChunk(shardTo.getX() >> 4, 0);
            if (end.setChunkForced(shardTo.getX() >> 4, 0, true)) c.cleanup.add(() -> end.setChunkForced(shardTo.getX() >> 4, 0, false));
            org.erisia.stasis.EndRift.testShard(end, new BlockPos(org.erisia.stasis.EndRiftPlan.ISLAND_RADIUS + 5, 8, 0), shardTo, Blocks.END_STONE.defaultBlockState());
            org.erisia.stasis.EndRift.testFinale(end);
            return () -> {
                int[] st = org.erisia.stasis.EndRift.testState(end);
                c.check("built: every part lifted and placed", org.erisia.stasis.EndRift.testBuilt(end),
                    Integer.toBinaryString(st[1]) + " " + Integer.toBinaryString(st[2]));
                c.check("no chunk stays forced", st[3] == 0, String.valueOf(st[3]));
                int stoneLeft = 0, pillarsLeft = 0;
                for (int x = -150; x <= 150; x += 9)
                    for (int z = -150; z <= 150; z += 9)
                        if (x * x + z * z <= org.erisia.stasis.EndRiftPlan.ISLAND_RADIUS * org.erisia.stasis.EndRiftPlan.ISLAND_RADIUS)
                            stoneLeft += column.apply(x, z)[0];
                pillarsLeft = column.apply(spike.getCenterX(), spike.getCenterZ())[1] + column.apply(0, 0)[1];
                c.check("the island is gone", stoneLeft == 0, stoneLeft + " end stone left");
                c.check("its pillar and the fountain too", pillarsLeft == 0, pillarsLeft + " obsidian/bedrock left");
                c.check("a player's block stays, floating", end.getBlockState(mine).is(Blocks.COBBLESTONE));
                c.check("the pillar's crystal went with it", standing.isRemoved());
                c.check("a shard flew and landed in the stilled End", end.getBlockState(shardTo).is(Blocks.END_STONE) && org.erisia.stasis.EndRift.testShards() == 0,
                    end.getBlockState(shardTo) + ", " + org.erisia.stasis.EndRift.testShards() + " shards");
                end.setBlock(shardTo, Blocks.AIR.defaultBlockState(), 2);
                int missing = 0;
                for (long b : islands) if (end.getBlockState(BlockPos.of(b)).isAir()) missing++;
                c.check("the rift's islands stand", missing == 0, missing + " of " + islands.size() + " missing");
                int seed = org.erisia.stasis.FieldData.get(end).deepSeed();
                c.check("the End rift's core is registered", org.erisia.stasis.StaticDeeps.hasEndRift(seed)
                    && org.erisia.stasis.StaticDeeps.near(0, 64, 0, 4, seed).stream().anyMatch(org.erisia.stasis.StaticDeeps::isGate));
            };
        }, false, true));
        // spreading mode's End wall (EndBarrier; λ-Nero): a survival player past endBarrierRadius is put back where they
        // last stood on the ground inside (or just inside the wall without one); creative players pass; in the stopped mode
        // there is no wall. The check is driven directly (a mock player gets no tick events), within one tick and beyond
        // 192 blocks of the centre where possible, so the test End's dragon fight doesn't wake.
        CASES.put("spread_end_barrier", new Spec(1, (h, c) -> () -> {
            var server = h.getLevel().getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return;
            }
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, 0, 0, 200);
            org.erisia.stasis.Spread.testInstall(m, 0);
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            int r = org.erisia.stasis.EndBarrier.radius();
            p.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(r + 100.5, 4, 0.5), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            c.check("in the End, outside the wall", p.level() == end && Math.hypot(p.getX(), p.getZ()) > r);
            boolean pushed = org.erisia.stasis.EndBarrier.check(p);
            double d = Math.hypot(p.getX(), p.getZ());
            c.check("no ground on record: put just inside the wall, on the ground", pushed && d <= r && d > r - 10 && p.getY() >= 4, d + " y " + p.getY());
            // standing on the ground inside: that's where a later crossing goes back to
            p.teleportTo(r - 20.5, 4, 0.5);
            p.setOnGround(true);
            c.check("inside: left alone", !org.erisia.stasis.EndBarrier.check(p) && Math.abs(p.getX() - (r - 20.5)) < 1e-6);
            p.setOnGround(false);
            p.teleportTo(r + 3.5, 30, 0.5);   // (a pearl, flying, a jump off the edge)
            c.check("past the wall: back where they last stood", org.erisia.stasis.EndBarrier.check(p)
                && Math.abs(p.getX() - (r - 20.5)) < 1e-6 && Math.abs(p.getY() - 4) < 1e-6, p.position().toString());
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            p.teleportTo(r + 100.5, 4, 0.5);
            c.check("creative players pass", !org.erisia.stasis.EndBarrier.check(p) && p.getX() > r);
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            org.erisia.stasis.Spread.testReset();
            c.check("the stopped mode has no wall", !org.erisia.stasis.EndBarrier.active(end) && !org.erisia.stasis.EndBarrier.check(p) && p.getX() > r);
        }, false, true));
        // the End's wall stops a player like a world border (EndBarrier.clamp via EndBarrierMixin; AdventurAgent: the old
        // put-back rubber-banded): a survival player walking or sprint-jumping into it ends at it, never past it, and is
        // never put back; one pressing along it slides round it; creative players pass. Within one tick (the dragon fight).
        CASES.put("spread_end_barrier_stops", new Spec(1, (h, c) -> () -> {
            var server = h.getLevel().getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return;
            }
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, 0, 0, 200);
            org.erisia.stasis.Spread.testInstall(m, 0);
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            int r = org.erisia.stasis.EndBarrier.radius();
            p.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(r - 3.5, 4, 0.5), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            java.util.function.DoubleSupplier d = () -> Math.hypot(p.getX(), p.getZ());
            double wall = r - p.getBbWidth() / 2;
            double max = 0;
            int putBack = 0;
            for (int i = 0; i < 30; i++) {
                p.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.28, 0, 0.02));   // walking
                max = Math.max(max, d.getAsDouble());
                if (org.erisia.stasis.EndBarrier.check(p)) putBack++;
            }
            for (int i = 0; i < 10; i++) {
                p.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.7, 0, -0.1));   // sprint-jumping
                max = Math.max(max, d.getAsDouble());
                if (org.erisia.stasis.EndBarrier.check(p)) putBack++;
            }
            c.check("walking and sprinting into the wall: never past it", max <= wall + 1e-6, max + " > " + wall);
            c.check("stopped at the wall", d.getAsDouble() > wall - 0.05, String.valueOf(d.getAsDouble()));
            c.check("never put back (no teleport)", putBack == 0, String.valueOf(putBack));
            double a0 = Math.atan2(p.getZ(), p.getX());
            for (int i = 0; i < 20; i++) {
                p.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.1, 0, 0.25));   // along it, pressing outward
                max = Math.max(max, d.getAsDouble());
            }
            double moved = (Math.atan2(p.getZ(), p.getX()) - a0) * r;
            c.check("pressing along the wall: slides round it, inside", moved > 3 && max <= wall + 1e-6, moved + " blocks, max " + max);
            // already outside (lag, a pearl): only inward or along, never further out
            p.teleportTo(r + 1.0, 4, 0.5);
            double out = d.getAsDouble();
            p.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.3, 0, 0));
            c.check("outside: no further out", d.getAsDouble() <= out + 1e-6, out + " -> " + d.getAsDouble());
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            p.teleportTo(r - 1.0, 4, 0.5);
            for (int i = 0; i < 10; i++) p.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0.5, 0, 0));
            c.check("creative players pass", d.getAsDouble() > r + 2, String.valueOf(d.getAsDouble()));
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        }, false, true));
        // a fall into the void during the End event (HardMode.voidRescue; AdventurAgent fell through a crumbling sector and
        // died): not before the first stage; after it a survival player below the floor is put on the core's top by the
        // fountain with slow falling; creative players aren't. In the test End, within one tick (the dragon fight).
        CASES.put("end_event_void_rescue", new Spec(1, (h, c) -> () -> {
            var server = h.getLevel().getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null) {
                c.check("the test server has the End", false);
                return;
            }
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, 0, 0, 200);
            org.erisia.stasis.Spread.testInstall(m, 0);
            org.erisia.stasis.EndRift.testPaused = true;
            org.erisia.stasis.EndRift.testReset(end);
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            c.cleanup.add(() -> {
                org.erisia.stasis.EndRift.testReset(end);
                org.erisia.stasis.EndRift.testPaused = false;
            });
            p.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(40.5, -5, 30.5), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            c.check("before any stage: no rescue", !org.erisia.stasis.HardMode.voidRescue(p) && p.getY() < 0, String.valueOf(p.getY()));
            c.check("a stage begins the End event, told to the clients", org.erisia.stasis.EndRift.crystalBroken(end, 1)
                && org.erisia.stasis.HardMode.endEventOn(server) && org.erisia.stasis.Spread.endEventNow());
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            c.check("creative: no rescue", !org.erisia.stasis.HardMode.voidRescue(p));
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.fallDistance = 40;
            boolean saved = org.erisia.stasis.HardMode.voidRescue(p);
            double d = Math.hypot(p.getX(), p.getZ());
            c.check("rescued onto the core's top by the fountain", saved && p.getY() >= end.getMinY() + 1 && d < 32
                && end.getBlockState(BlockPos.containing(p.getX(), p.getY() - 1, p.getZ())).isSolid(), p.position() + " " + saved);
            c.check("with slow falling, the fall forgotten", p.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING) && p.fallDistance == 0);
        }, false, true));
        // spreading mode's client sync (SpreadSync): the server sends the rank tiles round an overworld player out to its
        // range, nearest first, and forgets the far ones when the player moves away (a mock player gets no packets, but
        // the server's list of what it sent is what a client would hold)
        CASES.put("spread_tiles_follow_player", new Spec(90, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos spawn = h.absolutePos(new BlockPos(3, 1, 4));
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(11, spawn.getX(), spawn.getZ(), 3000);
            org.erisia.stasis.Spread.testInstall(m, m.count / 3);
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            c.cleanup.add(() -> remove(h, p));
            int range = org.erisia.stasis.SpreadSync.range(level.getServer());
            java.util.function.IntSupplier want = () -> {
                int[] tx = org.erisia.stasis.SpreadTiles.tilesFor(p.getBlockX() - range, p.getBlockX() + range);
                int[] tz = org.erisia.stasis.SpreadTiles.tilesFor(p.getBlockZ() - range, p.getBlockZ() + range);
                return (tx[1] - tx[0] + 1) * (tz[1] - tz[0] + 1);
            };
            int[] seen = new int[3];
            h.runAfterDelay(40, () -> {   // (~90 tiles at SpreadSync.PER_TICK a tick)
                seen[0] = org.erisia.stasis.SpreadSync.tilesSent(p);
                seen[1] = want.getAsInt();
                // (setPos: the server's tile choice reads the position; no chunk loading needed out there. Far enough that
                // no old tile is within the new range plus the keep margin: the range is at least SpreadSync.DISTANT)
                p.setPos(p.getX() + 2 * range + 3 * org.erisia.stasis.SpreadTiles.TILE * 32, p.getY(), p.getZ());
            });
            return () -> {
                c.check("every tile round the player was sent", seen[0] == seen[1], seen[0] + " of " + seen[1]);
                c.check("after a long move only the new place's tiles are held", org.erisia.stasis.SpreadSync.tilesSent(p) == want.getAsInt(),
                    org.erisia.stasis.SpreadSync.tilesSent(p) + " vs " + want.getAsInt());
            };
        }, false, true));
        // spreading mode's spawn move (Baughn 2026-10-19, SpawnMove): once the stillness reaches the world spawn's column,
        // the world spawn moves to the nearest place of stability >= 90 % that runs, on solid dry ground; once only, so a
        // second crossing (over the new spawn) leaves it where it is
        CASES.put("spread_spawn_moves_once", new Spec(160, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            var savedSpawn = level.getRespawnData();
            c.cleanup.add(() -> level.setRespawnData(savedSpawn));
            int[] savedMove = org.erisia.stasis.Spread.Clock.testSpawnMove(server, new int[6]);
            c.cleanup.add(() -> org.erisia.stasis.Spread.Clock.testSpawnMove(server, savedMove));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            level.setRespawnData(net.minecraft.world.level.storage.LevelData.RespawnData.of(net.minecraft.world.level.Level.OVERWORLD, at, 0f, 0f));
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(31, at.getX(), at.getZ(), 250);
            long sr = m.rank1024(at.getX(), at.getZ());
            int pPast = (int) (sr / org.erisia.stasis.SpreadMap.SCALE) + 1;   // the least P that stills spawn's column
            int min = Math.max((int) Math.ceil(org.erisia.stasis.StabilityCompassItem.TARGET * m.count), pPast + 1);
            org.erisia.stasis.Spread.testInstall(m, pPast - 1);
            org.erisia.stasis.SpawnMove.testArm(true);
            BlockPos[] moved = new BlockPos[1];
            h.runAfterDelay(5, () -> {
                c.check("while spawn's column runs, spawn stays", level.getRespawnData().pos().equals(at), level.getRespawnData().pos().toShortString());
                org.erisia.stasis.Spread.testInstall(m, pPast);
            });
            h.runAfterDelay(110, () -> {
                BlockPos np = level.getRespawnData().pos();
                moved[0] = np;
                c.check("the stilled spawn moved", !np.equals(at), np.toShortString());
                c.check("to stability >= 90 % and above P", m.rank1024(np.getX(), np.getZ()) >= (long) min * org.erisia.stasis.SpreadMap.SCALE,
                    "rank " + m.rank1024(np.getX(), np.getZ()) / org.erisia.stasis.SpreadMap.SCALE + " of " + m.count + ", min " + min);
                c.check("a running column", Stasis.spreadRuns(level, np.getX(), np.getZ()));
                var ground = level.getBlockState(np.below());
                c.check("on solid dry ground with room above", !ground.isAir() && ground.getFluidState().isEmpty() && level.getBlockState(np).isAir()
                    && level.getBlockState(np.above()).isAir(), ground + " / " + level.getBlockState(np));
                // the stillness over the new spawn too: it stays (once only)
                org.erisia.stasis.Spread.testInstall(m, (int) (m.rank1024(np.getX(), np.getZ()) / org.erisia.stasis.SpreadMap.SCALE) + 1);
            });
            return () -> {
                c.check("the second crossing doesn't move it again", moved[0] != null && level.getRespawnData().pos().equals(moved[0]),
                    level.getRespawnData().pos().toShortString());
                c.check("status says it moved", org.erisia.stasis.Spread.status(server, null).contains("spawn moved once"),
                    org.erisia.stasis.Spread.status(server, null));
            };
        }, false, true));
        // spreading mode's strongholds (spread-DESIGN.md step 3; Baughn 2026-10-19): each library gets one surveyor's
        // desk on its floor (and a floor under it where a cave ate the library's), none in stopped mode; the portal room
        // stays a working End portal room (12 frames, the portal only if every frame rolled an eye) and is recorded once
        // in pending_gates with its whole box, though postProcess runs once per chunk it touches (twice here). The pieces
        // are built as worldgen does, chunk by chunk, each straddling four chunks.
        CASES.put("spread_stronghold_rooms", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            BlockPos base = h.absolutePos(new BlockPos(0, 20, 0));
            List<net.minecraft.world.level.levelgen.structure.BoundingBox> boxes = new ArrayList<>();
            // a piece's box with its min corner at chunk-relative (8, 8), so it touches four chunks
            java.util.function.BiFunction<net.minecraft.world.level.levelgen.structure.BoundingBox, Integer, net.minecraft.world.level.levelgen.structure.BoundingBox> place = (b, dx) -> {
                int x = ((base.getX() + dx) & ~15) + 8, z = (base.getZ() & ~15) + 8;
                var m = b.moved(x - b.minX(), base.getY() - b.minY(), z - b.minZ());
                boxes.add(m);
                return m;
            };
            java.util.function.BiConsumer<net.minecraft.world.level.levelgen.structure.BoundingBox, net.minecraft.world.level.block.state.BlockState> fill = (b, st) -> {
                for (BlockPos q : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) level.setBlock(q, st, 2 | 16);
            };
            java.util.function.Consumer<net.minecraft.world.level.levelgen.structure.StructurePiece> gen = piece -> {
                var b = piece.getBoundingBox();
                for (int cx = b.minX() >> 4; cx <= b.maxX() >> 4; cx++)
                    for (int cz = b.minZ() >> 4; cz <= b.maxZ() >> 4; cz++) {
                        var chunkBB = new net.minecraft.world.level.levelgen.structure.BoundingBox(cx << 4, level.getMinY(), cz << 4, (cx << 4) + 15, level.getMaxY(), (cz << 4) + 15);
                        piece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), net.minecraft.util.RandomSource.create(cx * 31L + cz),
                            chunkBB, new net.minecraft.world.level.ChunkPos(cx, cz), b.getCenter());
                    }
            };
            java.util.function.ToIntFunction<net.minecraft.world.level.levelgen.structure.BoundingBox> desks = b -> {
                int n = 0;
                for (BlockPos q : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()))
                    if (level.getBlockState(q).is(org.erisia.stasis.StasisRegistry.MAP_DESK_BLOCK.get())) n++;
                return n;
            };
            var stone = Blocks.STONE.defaultBlockState();
            // stopped mode: a library, no desk
            var b0 = place.apply(net.minecraft.world.level.levelgen.structure.BoundingBox.orientBox(0, 0, 0, -4, -1, 0, 14, 11, 15, net.minecraft.core.Direction.WEST), 0);
            fill.accept(b0, stone);
            gen.accept(new net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.Library(1, net.minecraft.util.RandomSource.create(1), b0, net.minecraft.core.Direction.WEST));
            c.check("stopped mode: no desk in the library", desks.applyAsInt(b0) == 0);
            c.cleanup.add(() -> {
                for (var b : boxes) fill.accept(b.inflatedBy(1), Blocks.AIR.defaultBlockState());
            });
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            org.erisia.stasis.Spread.testInstall(org.erisia.stasis.SpreadMap.build(7, base.getX(), base.getZ(), 200), 0);
            // a tall library in rock, a short one in a cave (air: its floor has holes)
            var b1 = place.apply(net.minecraft.world.level.levelgen.structure.BoundingBox.orientBox(0, 0, 0, -4, -1, 0, 14, 11, 15, net.minecraft.core.Direction.NORTH), 32);
            fill.accept(b1, stone);
            var lib1 = new net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.Library(1, net.minecraft.util.RandomSource.create(2), b1, net.minecraft.core.Direction.NORTH);
            gen.accept(lib1);
            var b2 = place.apply(net.minecraft.world.level.levelgen.structure.BoundingBox.orientBox(0, 0, 0, -4, -1, 0, 14, 6, 15, net.minecraft.core.Direction.EAST), 64);
            var lib2 = new net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.Library(1, net.minecraft.util.RandomSource.create(3), b2, net.minecraft.core.Direction.EAST);
            gen.accept(lib2);
            for (var lib : List.of(lib1, lib2)) {
                var b = lib.getBoundingBox();
                BlockPos d = lib.getWorldPos(6, 1, 13);
                c.check("one desk in the library at " + b, desks.applyAsInt(b) == 1, String.valueOf(desks.applyAsInt(b)));
                c.check("at the back wall, on a floor", level.getBlockState(d).is(org.erisia.stasis.StasisRegistry.MAP_DESK_BLOCK.get())
                    && level.getBlockState(d.below()).isFaceSturdy(level, d.below(), net.minecraft.core.Direction.UP), d.toShortString());
                c.check("the way from the door is clear", level.getBlockState(lib.getWorldPos(6, 1, 12)).isAir() || level.getBlockState(lib.getWorldPos(6, 1, 12)).is(Blocks.COBWEB));
            }
            // the portal room, generated twice over
            var b3 = place.apply(net.minecraft.world.level.levelgen.structure.BoundingBox.orientBox(0, 0, 0, -4, -1, 0, 11, 8, 16, net.minecraft.core.Direction.SOUTH), 96);
            fill.accept(b3, stone);
            var room = new net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.PortalRoom(1, b3, net.minecraft.core.Direction.SOUTH);
            gen.accept(room);
            gen.accept(room);
            BlockPos centre = room.getWorldPos(5, 4, 10).immutable();
            c.cleanup.add(() -> org.erisia.stasis.PendingGates.testForget(level, centre));
            int frames = 0, eyes = 0, portal = 0;
            for (BlockPos q : BlockPos.betweenClosed(b3.minX(), b3.minY(), b3.minZ(), b3.maxX(), b3.maxY(), b3.maxZ())) {
                var st = level.getBlockState(q);
                if (st.is(Blocks.END_PORTAL_FRAME)) {
                    frames++;
                    if (st.getValue(net.minecraft.world.level.block.EndPortalFrameBlock.HAS_EYE)) eyes++;
                }
                if (st.is(Blocks.END_PORTAL)) portal++;
            }
            c.check("the portal room keeps its 12 frames", frames == 12, String.valueOf(frames));
            c.check("and its portal if every eye is in", portal == (eyes == 12 ? 9 : 0), eyes + " eyes, " + portal + " portal");
            c.check("no shards or debris (not a gate room)", level.getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class, AABB.of(b3).inflate(4)).isEmpty());
            return () -> {
                var rooms = org.erisia.stasis.PendingGates.list(level).stream().filter(r -> r.centre().equals(centre)).toList();
                c.check("the portal room is recorded once", rooms.size() == 1, rooms.toString());
                c.check("with the whole piece's box", rooms.size() == 1 && rooms.get(0).box().equals(b3), rooms + " vs " + b3);
                c.check("its centre is over the portal", centre.getY() == b3.minY() + 4, centre.toShortString());
            };
        }, false, true));
        // hard mode's stronghold rewrite (step 4b; Baughn's decision 6, the full gate rift): a portal room recorded before
        // hard mode becomes a gate room (no frames, shards) with its gate rift registered, and the rift's carve hollows
        // its core; the chunks loaded at the instant are written paced, not at once; an EA node and a chest in the way go
        // with their blocks (the node removed, the chest's items not dropped); a running player the new rift stops gets
        // the grace; each chunk is written once, also after the progress was saved and read back and the chunks loaded
        // again. A room generated after the instant gets stopped mode's room at worldgen and isn't recorded.
        CASES.put("spread_hard_mode_gate_rooms", new Spec(1300, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            BlockPos base = h.absolutePos(new BlockPos(0, 24, 0));
            org.erisia.stasis.Spread.testInstall(org.erisia.stasis.SpreadMap.build(7, base.getX(), base.getZ(), 400), 0);
            double[] was = org.erisia.stasis.Spread.testClock(server, 0, false, 0);   // coverage 0: everything runs
            c.cleanup.add(org.erisia.stasis.HardMode::testReset);
            c.cleanup.add(() -> org.erisia.stasis.Spread.testClockRestore(server, was));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            java.util.function.BiConsumer<net.minecraft.world.level.levelgen.structure.BoundingBox, net.minecraft.world.level.block.state.BlockState> fill = (b, st) -> {
                for (BlockPos q : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) level.setBlock(q, st, 2 | 16);
            };
            java.util.function.Consumer<net.minecraft.world.level.levelgen.structure.StructurePiece> gen = piece -> {
                var b = piece.getBoundingBox();
                for (int cx = b.minX() >> 4; cx <= b.maxX() >> 4; cx++)
                    for (int cz = b.minZ() >> 4; cz <= b.maxZ() >> 4; cz++) {
                        var chunkBB = new net.minecraft.world.level.levelgen.structure.BoundingBox(cx << 4, level.getMinY(), cz << 4, (cx << 4) + 15, level.getMaxY(), (cz << 4) + 15);
                        piece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), net.minecraft.util.RandomSource.create(cx * 31L + cz),
                            chunkBB, new net.minecraft.world.level.ChunkPos(cx, cz), b.getCenter());
                    }
            };
            // the room straddles four chunks, in a block of rock big enough for the carve
            int rx = ((base.getX() + 64) & ~15) + 8, rz = (base.getZ() & ~15) + 8;
            var b0 = net.minecraft.world.level.levelgen.structure.BoundingBox.orientBox(0, 0, 0, -4, -1, 0, 11, 8, 16, net.minecraft.core.Direction.SOUTH);
            var box = b0.moved(rx - b0.minX(), base.getY() - b0.minY(), rz - b0.minZ());
            var room = new net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.PortalRoom(1, box, net.minecraft.core.Direction.SOUTH);
            BlockPos centre = room.getWorldPos(5, 4, 10).immutable();
            // rooms recorded before the orientation was kept: it follows from the box and centre, for all four
            for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                var ob = net.minecraft.world.level.levelgen.structure.BoundingBox.orientBox(rx, base.getY(), rz, -4, -1, 0, 11, 8, 16, dir);
                var or = new net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.PortalRoom(1, ob, dir);
                c.check("the orientation follows from box and centre: " + dir, org.erisia.stasis.PendingGates.orientationOf(ob, or.getWorldPos(5, 4, 10)) == dir);
            }
            var rock = new net.minecraft.world.level.levelgen.structure.BoundingBox(centre.getX() - 22, centre.getY() - 18, centre.getZ() - 22,
                centre.getX() + 22, centre.getY() + 14, centre.getZ() + 22);
            var deep = org.erisia.stasis.Gates.gateForTest(centre);
            List<Long> chunks = org.erisia.stasis.HardRifts.testChunks(new org.erisia.stasis.PendingGates.Room(box, centre, net.minecraft.core.Direction.SOUTH));
            for (long k : chunks) level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(k), net.minecraft.world.level.ChunkPos.getZ(k), true);
            BlockPos[] centre2 = new BlockPos[1];
            var clearBox = rock.inflatedBy(4);
            c.cleanup.add(() -> {
                org.erisia.stasis.PendingGates.testForget(level, centre);
                org.erisia.stasis.Gates.testForget(level, centre);
                if (centre2[0] != null) org.erisia.stasis.Gates.testForget(level, centre2[0]);
                fill.accept(clearBox, Blocks.AIR.defaultBlockState());
                for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, AABB.of(clearBox).inflate(8), e -> !(e instanceof ServerPlayer)))
                    e.discard();
                for (long k : chunks) level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(k), net.minecraft.world.level.ChunkPos.getZ(k), false);
            });
            fill.accept(rock, Blocks.STONE.defaultBlockState());
            gen.accept(room);
            c.check("before: a working portal room (12 frames)", count(level, box, Blocks.END_PORTAL_FRAME) == 12, String.valueOf(count(level, box, Blocks.END_PORTAL_FRAME)));
            // in the rift's hollow: an EA node, a chest with an item, a player (running land: no grace yet)
            // (blocks deep in the hollow, s < 0.22, with air above: the shatter's debris and dripstone stay outside it)
            java.util.function.Function<BlockPos, BlockPos> hollow = not -> {
                for (BlockPos q : BlockPos.betweenClosed(centre.offset(-3, -2, -3), centre.offset(3, 2, 3)))
                    if (org.erisia.stasis.StaticDeeps.shape(deep, q.getX() + 0.5f, q.getY() + 0.5f, q.getZ() + 0.5f) < 0.22f
                        && !q.equals(centre) && level.getBlockState(q).isAir() && level.getBlockState(q.above()).isAir()
                        && (not == null || Math.abs(q.getX() - not.getX()) + Math.abs(q.getZ() - not.getZ()) >= 2)) return q.immutable();
                return null;
            };
            BlockPos ea = hollow.apply(null), chest = ea == null ? null : hollow.apply(ea);
            c.check("the hollow has room for the EA node and the chest", ea != null && chest != null && !ea.equals(chest),
                ea + " " + chest + String.format(" shape at the centre %.3f, %s", org.erisia.stasis.StaticDeeps.shape(deep, centre.getX() + 0.5f, centre.getY() + 0.5f,
                    centre.getZ() + 0.5f), level.getBlockState(centre)));
            if (ea == null || chest == null || ea.equals(chest)) return () -> { };
            level.setBlock(ea.below(), Blocks.STONE.defaultBlockState(), 2);
            eaSix(h, ea.subtract(h.absolutePos(BlockPos.ZERO)), 0 + (3 << 6));   // an Electrical Source
            var eaAt = new mods.eln.misc.Coordonate(ea, level);
            c.check("before: the EA node is there", mods.eln.node.NodeManager.instance.getNodeFromCoordonate(eaAt) != null);
            level.setBlock(chest, Blocks.CHEST.defaultBlockState(), 2);
            if (level.getBlockEntity(chest) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity cb) cb.setItem(0, new ItemStack(Items.DIAMOND, 7));
            Vec3 standAt = Vec3.atBottomCenterOf(centre).subtract(Vec3.atLowerCornerOf(h.absolutePos(BlockPos.ZERO)));
            ServerPlayer p = survivalPlayer(h, standAt, true);
            c.cleanup.add(0, () -> remove(h, p));
            c.check("before: the player runs, no grace", Stasis.isRunning(level, p.blockPosition()) && !org.erisia.stasis.Freezing.describe(p).contains("in grace"),
                org.erisia.stasis.Freezing.describe(p));

            // static deeps on from here (GameTests run without; before, a drifting deep could stop the player's spot)
            org.erisia.stasis.Deeps.testDeeps = true;
            c.cleanup.add(() -> org.erisia.stasis.Deeps.testDeeps = false);
            org.erisia.stasis.EndRift.testOff = true;   // (the End rift's work: not in this test)
            c.cleanup.add(() -> org.erisia.stasis.EndRift.testOff = false);
            boolean entered = org.erisia.stasis.HardMode.enter(server, "test");
            c.check("hard mode begins", entered);
            c.check("the gate rift is registered at once", org.erisia.stasis.Gates.list(level).contains(centre.asLong())
                && org.erisia.stasis.StaticDeeps.near(centre.getX(), centre.getY(), centre.getZ(), 4, org.erisia.stasis.Deeps.seed(level))
                .stream().anyMatch(org.erisia.stasis.StaticDeeps::isGate));
            c.check("its core is a rift now; the player there has the grace", org.erisia.stasis.StaticDeeps.inRift(level, centre.getX(), centre.getY(), centre.getZ())
                && org.erisia.stasis.Freezing.describe(p).contains("in grace"), org.erisia.stasis.Freezing.describe(p));
            var live = org.erisia.stasis.PendingGates.testRoom(level, centre);
            c.check("paced: the loaded chunks are queued, not written at once", live != null && live.carved().isEmpty()
                && org.erisia.stasis.HardRifts.testQueued(level) >= chunks.size() - 2, org.erisia.stasis.HardRifts.testQueued(level) + " of " + chunks.size());
            int[] hollowAir = new int[2];
            boolean[] sentinelKept = new boolean[1];
            BlockPos sentinel = ea.above(2);
            // (the test server ticks unthrottled, and a chunk near the room waits for its neighbours to be made and its
            // entities to load, which takes real time: look each tick until every chunk is done, for at most 1200 ticks,
            // the later ones slowed. 420 and 1200 unthrottled ticks were sometimes over first: "no entities, not ticking")
            boolean[] phase2 = new boolean[1];
            Runnable second = () -> {
                var r = org.erisia.stasis.PendingGates.testRoom(level, centre);
                c.check("every chunk is shattered and carved", r != null && r.carved().containsAll(chunks) && r.shattered().containsAll(chunks),
                    r == null ? "no room" : r.carved().size() + "/" + r.shattered().size() + " of " + chunks.size() + ", left: " + chunks.stream()
                        .filter(k -> !r.carved().contains(k)).map(k -> net.minecraft.world.level.ChunkPos.unpack(k) + (level.hasChunk(net.minecraft.world.level.ChunkPos.getX(k),
                            net.minecraft.world.level.ChunkPos.getZ(k)) ? " loaded" : " unloaded") + (level.areEntitiesLoaded(k) ? " entities" : " no entities")
                        + (level.getChunkSource().isPositionTicking(k) ? " ticking" : " not ticking")).toList()
                        + ", queued " + org.erisia.stasis.HardRifts.testQueued(level));
                c.check("the room is shattered: no frames, no portal", count(level, box, Blocks.END_PORTAL_FRAME) == 0 && count(level, box, Blocks.END_PORTAL) == 0);
                c.check("its shards hang there", !level.getEntitiesOfClass(net.minecraft.world.entity.Display.BlockDisplay.class, AABB.of(box).inflate(4),
                    e -> e.entityTags().contains(org.erisia.stasis.GateRoom.DEBRIS)).isEmpty());
                // (what is left in the hollow, for the failure message: queue #36 and #48 failed on 1-4 blocks of pointed
                // dripstone grown into it, which DeepFeature.speleothem no longer does; that has a check of its own. Any
                // dripstone here is the mod's: the test server's world is superflat without decoration, and the rock is
                // filled in by the test, so vanilla's dripstone caves never reach it)
                // (the hollow's size goes by the place: 29 to 104 blocks in 61 logged runs)
                List<String> leftover = new ArrayList<>();
                int dripstone = 0;
                for (BlockPos q : BlockPos.betweenClosed(centre.offset(-6, -6, -6), centre.offset(6, 6, 6))) {
                    float s = org.erisia.stasis.StaticDeeps.shape(deep, q.getX() + 0.5f, q.getY() + 0.5f, q.getZ() + 0.5f);
                    if (s < org.erisia.stasis.StaticDeeps.HOLLOW) {
                        hollowAir[1]++;
                        var st = level.getBlockState(q);
                        if (st.isAir()) hollowAir[0]++;
                        if (st.is(Blocks.POINTED_DRIPSTONE)) dripstone++;
                        if (!st.isAir()) leftover.add(q.subtract(centre).toShortString() + " " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock())
                            + String.format(" s %.2f", s));
                    }
                }
                c.check("the rift's core is carved hollow", hollowAir[1] >= 20 && hollowAir[0] >= hollowAir[1] * 0.95,
                    hollowAir[0] + " of " + hollowAir[1] + (leftover.isEmpty() ? "" : "; left (from the centre): " + leftover));
                c.check("no dripstone grew into the hollow (it stops at the edge, StaticDeeps.HOLLOW)", dripstone == 0, leftover.toString());
                c.check("the EA node went with its block", mods.eln.node.NodeManager.instance.getNodeFromCoordonate(eaAt) == null
                    && !level.getBlockState(ea).is(mods.eln.Eln.sixNodeBlock), level.getBlockState(ea).toString());
                c.check("the chest went, its items not dropped", !level.getBlockState(chest).is(Blocks.CHEST)
                    && level.getEntitiesOfClass(ItemEntity.class, AABB.of(clearBox).inflate(4), e -> e.getItem().is(Items.DIAMOND)).isEmpty());
                // once only: a block put into the hollow stays through a reload of the progress and the chunks loading again
                level.setBlock(sentinel, Blocks.GLASS.defaultBlockState(), 2);
                org.erisia.stasis.PendingGates.testReload(level);
                var copy = org.erisia.stasis.PendingGates.testRoom(level, centre);
                c.check("the progress survives a save and load", copy != null && copy != r && copy.carved().containsAll(chunks)
                    && copy.shattered().containsAll(chunks) && copy.dir() == net.minecraft.core.Direction.SOUTH);
                if (copy != null) org.erisia.stasis.HardRifts.testReload(level, copy);
                // a room generated after the instant: stopped mode's room at worldgen, not recorded
                var b2 = b0.moved(rx - b0.minX(), base.getY() - b0.minY(), rz + 64 - b0.minZ());
                fill.accept(b2, Blocks.STONE.defaultBlockState());
                var room2 = new net.minecraft.world.level.levelgen.structure.structures.StrongholdPieces.PortalRoom(1, b2, net.minecraft.core.Direction.SOUTH);
                centre2[0] = room2.getWorldPos(5, 4, 10).immutable();
                c.cleanup.add(() -> fill.accept(b2.inflatedBy(4), Blocks.AIR.defaultBlockState()));
                c.cleanup.add(() -> {
                    for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.Entity.class, AABB.of(b2).inflate(20), e -> !(e instanceof ServerPlayer)))
                        e.discard();
                });
                gen.accept(room2);
                c.check("after the instant a new room is shattered at worldgen", count(level, b2, Blocks.END_PORTAL_FRAME) == 0
                    && org.erisia.stasis.PendingGates.testRoom(level, centre2[0]) == null);
            };
            for (int t = 1; t <= 1200; t++) {
                boolean last = t == 1200;
                int late = t;
                h.runAfterDelay(t, () -> {
                    if (phase2[0]) return;
                    var r = org.erisia.stasis.PendingGates.testRoom(level, centre);
                    if (!last && (r == null || !r.carved().containsAll(chunks) || !r.shattered().containsAll(chunks))) {
                        if (late > 200) java.util.concurrent.locks.LockSupport.parkNanos(10_000_000);   // (making and loading chunks needs time, not ticks: up to 10 s more)
                        return;
                    }
                    phase2[0] = true;
                    second.run();
                });
            }
            h.runAfterDelay(1260, () -> sentinelKept[0] = level.getBlockState(sentinel).is(Blocks.GLASS));
            return () -> {
                c.check("each chunk written once (the block put in the hollow stayed)", sentinelKept[0]);
                c.check("the new room's gate rift is registered", centre2[0] != null && org.erisia.stasis.Gates.list(level).contains(centre2[0].asLong()));
            };
        }, false, true));
        // the stability compass (Baughn 2026-10-19): in spreading mode it points at the nearest cell of stability >= 90 %
        // (rank >= 0.9 N); in stopped mode it spins
        CASES.put("stability_compass_target", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(23, at.getX(), at.getZ(), 300);
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            org.erisia.stasis.Spread.testInstall(m, m.count / 4);
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            c.cleanup.add(0, () -> remove(h, p));
            ItemStack compass = new ItemStack(org.erisia.stasis.StasisRegistry.STABILITY_COMPASS.get());
            org.erisia.stasis.StabilityCompassItem.update(compass, level, p);
            var tr = compass.get(net.minecraft.core.component.DataComponents.LODESTONE_TRACKER);
            int min = (int) Math.ceil(org.erisia.stasis.StabilityCompassItem.TARGET * m.count);
            int[] near = org.erisia.stasis.SpreadMap.nearestAtLeast(m, p.getBlockX(), p.getBlockZ(), min, m.n * 2);
            int[] want = near == null ? null : org.erisia.stasis.SpreadMap.climb(m, near[0], near[1]);
            c.check("a target is set", tr != null && tr.target().isPresent(), "" + tr);
            if (tr != null && tr.target().isPresent()) {
                BlockPos t = tr.target().get().pos();
                c.check("the target's stability is >= 90 %", m.rank1024(t.getX(), t.getZ()) >= (long) min * org.erisia.stasis.SpreadMap.SCALE,
                    "rank " + m.rank1024(t.getX(), t.getZ()) / org.erisia.stasis.SpreadMap.SCALE + " of " + m.count);
                c.check("it is the peak of the nearest such island", want != null && t.getX() == want[0] && t.getZ() == want[1], t.toShortString());
                c.check("in the overworld", tr.target().get().dimension() == net.minecraft.world.level.Level.OVERWORLD);
            }
            org.erisia.stasis.Spread.testReset();
            org.erisia.stasis.StabilityCompassItem.update(compass, level, p);
            var spin = compass.get(net.minecraft.core.component.DataComponents.LODESTONE_TRACKER);
            c.check("stopped mode: the needle spins", spin != null && spin.target().isEmpty(), "" + spin);
        }, false, true));
        // spreading mode's first join (Baughn 2026-10-19): exactly one stability compass, no suit, not again on the next
        // login
        CASES.put("stability_compass_first_join", new Spec(1, (h, c) -> () -> {
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(29, at.getX(), at.getZ(), 200);
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            org.erisia.stasis.Spread.testInstall(m, 0);
            // (survivalPlayer marks the suit as given: so would a suit come, it would be the starterSuit path's fault)
            ServerPlayer p = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            c.cleanup.add(0, () -> remove(h, p));
            org.erisia.stasis.StarterKit.login(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent(p));
            int compasses = 0, other = 0, pamphlets = 0;
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack st = p.getInventory().getItem(i);
                if (st.isEmpty()) continue;
                if (st.is(org.erisia.stasis.StasisRegistry.STABILITY_COMPASS.get())) compasses += st.getCount();
                else if (st.is(net.minecraft.world.item.Items.WRITTEN_BOOK)) pamphlets += st.getCount();   // (the rift-safety pamphlet: Baughn)
                else other++;
            }
            c.check("exactly one stability compass after joining and logging in again", compasses == 1, compasses + " compasses");
            c.check("and one rift-safety pamphlet", pamphlets == 1, pamphlets + " pamphlets");
            var pm = org.erisia.stasis.StarterKit.pamphlet().get(net.minecraft.core.component.DataComponents.ITEM_MODEL);
            c.check("the pamphlet has its own icon (Baughn)", pm != null && pm.getPath().equals("pamphlet"), String.valueOf(pm));
            // one handed out before the icon gets it at the next login
            ItemStack old = org.erisia.stasis.StarterKit.pamphlet();
            old.remove(net.minecraft.core.component.DataComponents.ITEM_MODEL);
            p.getInventory().setItem(20, old);
            org.erisia.stasis.StarterKit.login(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent(p));
            var om = p.getInventory().getItem(20).get(net.minecraft.core.component.DataComponents.ITEM_MODEL);
            c.check("an old pamphlet gets the icon at login", om != null && om.getPath().equals("pamphlet"), String.valueOf(om));
            // one from before a page was added (rule 6, endermen and phantoms: Baughn) gets the new edition
            ItemStack eight = org.erisia.stasis.StarterKit.pamphlet();
            var wb = eight.get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT);
            eight.set(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT, new net.minecraft.world.item.component.WrittenBookContent(
                wb.title(), wb.author(), 0, wb.pages().subList(0, 8), true));
            p.getInventory().setItem(21, eight);
            org.erisia.stasis.StarterKit.login(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent(p));
            var nb = p.getInventory().getItem(21).get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT);
            c.check("an old 8-page pamphlet gets all 9 pages at login", nb != null && nb.pages().size() == 9,
                nb == null ? "no book" : nb.pages().size() + " pages");
            c.check("nothing else", other == 0, other + " other stacks");
        }, false, true));
        // the commands: add with a rate (and column), set a rate, refuse rates out of range
        CASES.put("rate_command", new Spec(1, (h, c) -> () -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            var src = server.createCommandSourceStack().withLevel(level).withSuppressedOutput();
            BlockPos p = h.absolutePos(new BlockPos(12, 2, 4));
            String at = p.getX() + " " + p.getY() + " " + p.getZ();
            var before = new java.util.HashSet<Integer>();
            FieldData.get(level).fields().forEach(f -> before.add(f.id()));
            server.getCommands().performPrefixedCommand(src, "stasis field add " + at + " 2 0.25");
            server.getCommands().performPrefixedCommand(src, "stasis field add " + at + " 2 column 0.4");
            server.getCommands().performPrefixedCommand(src, "stasis field add " + at + " 2");
            var added = FieldData.get(level).fields().stream().filter(f -> !before.contains(f.id())).toList();
            for (Field f : added) c.cleanup.add(() -> FieldData.get(level).remove(level, f.id()));
            c.check("three fields added", added.size() == 3, added.toString());
            if (added.size() != 3) return;
            c.check("add ... 0.25: rate 0.25", added.get(0).rate() == 0.25 && !added.get(0).column(), added.get(0).toString());
            c.check("add ... column 0.4: a column at 0.4", added.get(1).rate() == 0.4 && added.get(1).column(), added.get(1).toString());
            c.check("add without a rate: 1", added.get(2).rate() == 1.0, added.get(2).toString());
            int id = added.get(0).id();
            server.getCommands().performPrefixedCommand(src, "stasis field rate " + id + " 0.5");
            c.check("field rate <id> 0.5", FieldData.get(level).get(id).map(Field::rate).orElse(-1.0) == 0.5);
            server.getCommands().performPrefixedCommand(src, "stasis field rate " + id + " 11");
            server.getCommands().performPrefixedCommand(src, "stasis field rate " + id + " 0");
            c.check("rates above MAX_RATE (10) or at 0 are refused", FieldData.get(level).get(id).map(Field::rate).orElse(-1.0) == 0.5);
            server.getCommands().performPrefixedCommand(src, "stasis field rate " + id + " 2.5");
            c.check("an acceleration field: field rate <id> 2.5", FieldData.get(level).get(id).map(Field::rate).orElse(-1.0) == 2.5);
        }));
        // players: in a 0.5 field the client is sent 10 TPS, and eating (32 ticks for bread), mining progress
        // (gameTicks) and the attack cooldown count at half speed
        // λ-Nero: in an acceleration field players run fast too, capped at 3x (here a 5x field), their client sent 60 TPS and
        // their own clocks (eating, mining) counting 3 a tick; a whole time suit or a chronal anchor keeps them at 1x
        CASES.put("rate_player_fast", new Spec(30, (h, c) -> {
            halfField(h, c, 5.0);
            ServerPlayer full = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            ServerPlayer fast = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            ServerPlayer anchored = survivalPlayer(h, new Vec3(11.5, 1.0, 4.5), true);
            ServerPlayer suited = survivalPlayer(h, new Vec3(13.5, 1.0, 4.5), true);
            anchored.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new ItemStack(org.erisia.stasis.StasisRegistry.CHRONAL_ANCHOR.get()));
            wear(suited, true, org.erisia.stasis.StasisRegistry.DELVER_HELMET.get(), org.erisia.stasis.StasisRegistry.DELVER_CHEST.get(),
                org.erisia.stasis.StasisRegistry.DELVER_LEGS.get(), org.erisia.stasis.StasisRegistry.DELVER_BOOTS.get());
            int[] ticks0 = new int[2];
            for (ServerPlayer p : new ServerPlayer[]{full, fast}) {
                p.getFoodData().setFoodLevel(10);
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD));
                p.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
                h.onEachTick(() -> {
                    if (p.isAlive() && !p.isRemoved()) p.doTick();
                });
            }
            ticks0[0] = gameTicks(full);
            ticks0[1] = gameTicks(fast);
            h.runAfterDelay(15, () -> {
                c.check("15 ticks: at 3x the bread is eaten (32 ticks at 1x)", fast.getMainHandItem().isEmpty() && fast.getFoodData().getFoodLevel() > 10,
                    fast.getMainHandItem() + " food " + fast.getFoodData().getFoodLevel());
                c.check("15 ticks: at 1x still eating", full.isUsingItem(), full.getMainHandItem() + " remaining " + full.getUseItemRemainingTicks());
                // (vanilla never ticks a client above 20 TPS: a fast player's speed is attributes, AdventurAgent)
                double sp = fast.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED),
                    sp1 = full.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
                c.check("3x the movement speed in a 5x field (the cap)", Math.abs(sp / sp1 - 3) < 1e-6, sp + " vs " + sp1);
                c.check("no tick rate sent to a fast player", org.erisia.stasis.PlayerRates.sent(fast) == 0f, "" + org.erisia.stasis.PlayerRates.sent(fast));
            });
            return () -> {
                c.check("anchored: normal movement speed", anchored.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                    == full.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED));
                c.check("player rate: 3 (capped), anchored 1, suited 1", org.erisia.stasis.PlayerRates.rate(fast) == 3.0
                    && org.erisia.stasis.PlayerRates.rate(anchored) == 1.0 && org.erisia.stasis.PlayerRates.rate(suited) == 1.0,
                    org.erisia.stasis.PlayerRates.rate(fast) + " " + org.erisia.stasis.PlayerRates.rate(anchored) + " " + org.erisia.stasis.PlayerRates.rate(suited));
                for (ServerPlayer p : new ServerPlayer[]{full, fast, anchored, suited}) remove(h, p);
            };
        }));
        CASES.put("rate_player_eats_slowly", new Spec(80, (h, c) -> {
            halfField(h, c, 0.5);
            ServerPlayer full = survivalPlayer(h, new Vec3(3.5, 1.0, 4.5), true);
            ServerPlayer half = survivalPlayer(h, new Vec3(12.5, 1.0, 4.5), true);
            int[] ticks0 = new int[2];
            for (ServerPlayer p : new ServerPlayer[]{full, half}) {
                p.getFoodData().setFoodLevel(10);
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD));
                p.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
                // the mock player's connection isn't ticked: drive the connection half of its tick
                h.onEachTick(() -> {
                    if (p.isAlive() && !p.isRemoved()) p.doTick();
                });
            }
            ticks0[0] = gameTicks(full);
            ticks0[1] = gameTicks(half);
            h.runAfterDelay(40, () -> {
                c.check("40 ticks: full speed has eaten", full.getMainHandItem().isEmpty() && full.getFoodData().getFoodLevel() > 10,
                    full.getMainHandItem() + " food " + full.getFoodData().getFoodLevel());
                c.check("40 ticks: in the 0.5 field still eating", half.isUsingItem() && half.getMainHandItem().is(Items.BREAD),
                    half.getMainHandItem() + " remaining " + half.getUseItemRemainingTicks());
                int g1 = gameTicks(full) - ticks0[0], g05 = gameTicks(half) - ticks0[1];
                c.check("mining clock: half speed in the field", Math.abs(g05 * 2 - g1) <= 2, g05 + " vs " + g1);
                c.check("client rate: 10 TPS sent in the field, nothing at full speed",
                    org.erisia.stasis.PlayerRates.sent(half) == 10f && org.erisia.stasis.PlayerRates.sent(full) == 0f,
                    org.erisia.stasis.PlayerRates.sent(half) + " / " + org.erisia.stasis.PlayerRates.sent(full));
            });
            return () -> {
                c.check("80 ticks: the 0.5 field has eaten too", half.getMainHandItem().isEmpty() && half.getFoodData().getFoodLevel() > 10,
                    half.getMainHandItem() + " food " + half.getFoodData().getFoodLevel());
                // leaving the field: back to the server's rate
                Vec3 a = h.absoluteVec(new Vec3(3.5, 1.0, 4.5));
                half.teleportTo(a.x, a.y, a.z);
                org.erisia.stasis.PlayerRates.update(h.getLevel().getServer(), half, false);
                c.check("left the field: rate restored", org.erisia.stasis.PlayerRates.sent(half) == 0f);
                remove(h, full);
                remove(h, half);
            };
        }));
        // MSPT with block entities in fields (logged, not checked): 512 hoppers in chains of four passing cobblestone
        // down, 100 ticks per setup, all setups twice (the first pass warms the JIT; the second is the one to read)
        CASES.put("rate_perf", new Spec(1120, (h, c) -> {
            ServerLevel level = h.getLevel();
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 8; z++)
                    for (int y = 1; y <= 4; y++) {
                        h.setBlock(new BlockPos(x, y, z), Blocks.HOPPER);
                        if (y == 4) ((net.minecraft.world.level.block.entity.HopperBlockEntity) level.getBlockEntity(h.absolutePos(new BlockPos(x, y, z))))
                            .setItem(0, new ItemStack(Items.COBBLESTONE, 64));
                    }
            Vec3 o = h.absoluteVec(new Vec3(8, 2.5, 4));
            List<Field> made = new ArrayList<>();
            Runnable clear = () -> {
                made.forEach(f -> FieldData.get(level).remove(level, f.id()));
                made.clear();
            };
            c.cleanup.add(clear);
            String[] names = {"no field (all stopped)", "one r 20 field over all, rate 1",
                "one r 20 field, rate 0.5", "three overlapping r 20 fields 0.5/0.6/0.7", "three overlapping r 20 fields, rate 1"};
            double[][] setups = {{}, {1}, {0.5}, {0.5, 0.6, 0.7}, {1, 1, 1}};
            StringBuilder log = new StringBuilder();
            for (int i = 0; i < 2 * setups.length; i++) {
                int k = i % setups.length, pass = i / setups.length;
                h.runAfterDelay(10 + 110 * i, () -> {
                    clear.run();
                    for (int j = 0; j < setups[k].length; j++)
                        made.add(FieldData.get(level).add(level, o.x + 3 * j, o.y, o.z, 20, false, setups[k][j]));
                });
                h.runAfterDelay(10 + 110 * i + 105, () -> {
                    long t0 = System.nanoTime();
                    int n = 0;
                    BlockPos base = h.absolutePos(BlockPos.ZERO);
                    for (int rep = 0; rep < 2000; rep++)
                        for (int x = 0; x < 16; x++)
                            for (int z = 0; z < 8; z++) if (Stasis.ticksNow(level, base.offset(x, 1 + (rep & 3), z))) n++;
                    double ns = (System.nanoTime() - t0) / (2000.0 * 128);
                    String l = String.format("pass %d, %s: MSPT %.3f, ticksNow %.1f ns/call", pass + 1, names[k],
                        level.getServer().getAverageTickTimeNanos() / 1e6, ns);
                    StasisDelvers.LOG.info("[rate_perf] {}", l);
                    if (pass == 1) log.append(l).append("; ");
                });
            }
            return () -> c.check("measured", true, log.toString());
        }, false, true));
        // bug reports (client/report/Redactor): no paths, addresses, user names or tokens leave the player's machine,
        // while versions, class names and log times stay readable
        CASES.put("bugreport_redaction", new Spec(1, (h, c) -> () -> {
            var r = new org.erisia.stasis.client.report.Redactor(java.util.List.of("/home/alice/.local/share/PrismLauncher/instances/Incognito/minecraft/.",
                "/mnt/games/Incognito/minecraft", "C:\\Users\\Alice\\curseforge\\minecraft\\Instances\\Incognito"), "play.example.org:25565", "alice");
            java.util.function.BiConsumer<String, String> eq = (in, want) -> {
                String got = r.redact(in);
                c.check("redact: " + in, got.equals(want), "got '" + got + "', want '" + want + "'");
            };
            eq.accept("Loading /home/alice/.local/share/PrismLauncher/instances/Incognito/minecraft/mods/eln.jar",
                "Loading <game>/mods/eln.jar");
            eq.accept("real path /mnt/games/Incognito/minecraft/logs/latest.log", "real path <game>/logs/latest.log");
            eq.accept("C:\\Users\\Alice\\curseforge\\minecraft\\Instances\\Incognito\\config\\x.toml", "<game>\\config\\x.toml");
            eq.accept("url file:///C:/Users/Alice/curseforge/minecraft/Instances/Incognito/mods/a.jar", "url <game>/mods/a.jar");
            eq.accept("at /home/alice/.gradle/caches/foo-1.2.jar", "at <path>/foo-1.2.jar");
            eq.accept("jar:file:/opt/java/lib/rt.jar!/java/lang/Object.class", "<path>/rt.jar!/java/lang/Object.class");
            eq.accept("tmp /tmp/hsperf_x/123 done", "tmp <path> done");
            eq.accept("D:\\Games\\notes.txt here", "<path> here");
            eq.accept("share \\\\nas\\mc\\x", "share <path>");
            eq.accept("Connecting to play.example.org, 25565", "Connecting to <server>, 25565");
            eq.accept("Connecting to play.example.org:25565", "Connecting to <server>");
            eq.accept("from /192.168.1.10:25565 ok", "from /<ip> ok");
            eq.accept("peer 10.0.0.5.", "peer <ip>.");
            eq.accept("ipv6 [2001:db8::1]:25565 and fe80::1%eth0 and 2001:0db8:85a3:0000:0000:8a2e:0370:7334",
                "ipv6 <ip> and <ip>%eth0 and <ip>");
            eq.accept("neoforge-26.3.0.75-beta, version 1.2.3.400, mod v1.2.3.4", "neoforge-26.3.0.75-beta, version 1.2.3.400, mod v1.2.3.4");
            eq.accept("[12:34:56] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: Bob",
                "[12:34:56] [Render thread/INFO] [net.minecraft.client.Minecraft/]: Setting user: Bob");
            eq.accept("at net.minecraft.client.renderer.GameRenderer.render(GameRenderer.java:827)",
                "at net.minecraft.client.renderer.GameRenderer.render(GameRenderer.java:827)");
            eq.accept("user Alice and ALICE but not Alicesmith", "user <user> and <user> but not Alicesmith");
            eq.accept("--username Bob --accessToken eyJhbGciOi.xyz --version 26.3", "--username Bob --accessToken <redacted> --version 26.3");
            eq.accept("password=hunter2 token: abc session=s1", "password=<redacted> token: <redacted> session=<redacted>");
            var shortServer = new org.erisia.stasis.client.report.Redactor(java.util.List.of(), "home", null);
            c.check("a short server name only as a whole word", shortServer.redact("welcome home, homeward").equals("welcome <server>, homeward"),
                shortServer.redact("welcome home, homeward"));
            var shortUser = new org.erisia.stasis.client.report.Redactor(java.util.List.of(), null, "bob");
            c.check("a user name under 4 characters stays", shortUser.redact("bob builds").equals("bob builds"));
            c.check("no game dir, no server: plain text unchanged", shortUser.redact("Stasis tower at 12, 64, -30").equals("Stasis tower at 12, 64, -30"));
        }, false));
        // GPU profiles (ProfileStore, Baughn 2026-12-14): a mock player's complete upload, through the server's own
        // store, lands as one file in <server dir>/stasis-profiles with a name the server made (the file is removed after)
        CASES.put("profile_upload_stored", new Spec(1, (h, c) -> () -> {
            var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            var server = h.getLevel().getServer();
            byte[] all = new byte[65_000];   // 3 chunks
            for (int i = 0; i < all.length; i++) all[i] = (byte) (i * 7);
            all[0] = 0x1f;
            all[1] = (byte) 0x8b;
            org.erisia.stasis.ProfileStore.Reply r = null;
            int replies = 0;
            for (var chunk : org.erisia.stasis.StasisNet.ProfileChunk.split(42, all)) {
                r = org.erisia.stasis.ProfileStore.receive(server, player.getUUID(), player.getName().getString(), chunk);
                if (r != null) replies++;
            }
            java.nio.file.Path dir = org.erisia.stasis.ProfileStore.of(server).dir();
            c.check("one reply, ok", replies == 1 && r != null && r.status().equals(org.erisia.stasis.ProfileStore.OK), String.valueOf(r));
            if (r == null || !r.status().equals(org.erisia.stasis.ProfileStore.OK)) return;
            String uuid8 = player.getUUID().toString().substring(0, 8);
            c.check("the name is the server's: time + the player's UUID prefix", r.id().matches("\\d{8}-\\d{6}-" + uuid8 + "(-\\d+)?"), r.id());
            java.nio.file.Path f = dir.resolve(r.id() + ".json.gz");
            try {
                c.check("stored under <server dir>/stasis-profiles", dir.equals(server.getServerDirectory().resolve("stasis-profiles")), dir.toString());
                c.check("the file holds the upload's bytes", java.nio.file.Files.exists(f) && java.util.Arrays.equals(all, java.nio.file.Files.readAllBytes(f)));
                try (var s = java.nio.file.Files.list(dir)) {
                    var mine = s.map(p -> p.getFileName().toString()).filter(n -> n.contains(uuid8) || n.endsWith(".tmp")).toList();
                    c.check("one file of this player's, no tmp left", mine.equals(java.util.List.of(r.id() + ".json.gz")), mine.toString());
                }
            } catch (java.io.IOException e) {
                c.check("read back: " + e, false);
            } finally {
                try {
                    java.nio.file.Files.deleteIfExists(f);
                } catch (java.io.IOException ignored) {
                }
            }
        }, false));
    }

    /** Place an EA six-node device (1.12 id) on the floor at a local position, as a player would. */
    /** An EA Utility Pole at local. */
    static mods.eln.gridnode.electricalpole.ElectricalPoleElement eaPole(GameTestHelper h, BlockPos local) {
        var d = mods.eln.Eln.transparentNodeItem.getDescriptor(4 + (123 << 6));
        ServerLevel level = h.getLevel();
        BlockPos p = h.absolutePos(local);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        var node = ((mods.eln.node.transparent.TransparentNodeItem) d.parentItem).placeAt(d.newItemStack(), player, level, p, mods.eln.misc.Direction.YN);
        if (node == null) throw new IllegalStateException("placing a utility pole failed");
        return (mods.eln.gridnode.electricalpole.ElectricalPoleElement) node.element;
    }

    static mods.eln.node.six.SixNodeElement eaSix(GameTestHelper h, BlockPos local, int damage) {
        mods.eln.node.six.SixNodeDescriptor d = mods.eln.Eln.sixNodeItem.getDescriptor(damage);
        ServerLevel level = h.getLevel();
        BlockPos p = h.absolutePos(local);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        if (!((mods.eln.node.six.SixNodeItem) d.parentItem).placeAt(d.newItemStack(), player, level, p, mods.eln.misc.Direction.YN))
            throw new IllegalStateException("placing " + d.name + " failed");
        var node = (mods.eln.node.six.SixNode) mods.eln.node.NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(p, level));
        return node.getElement(mods.eln.misc.Direction.YN);
    }

    static java.io.DataInputStream eaStream(EaWriter w) {
        var bos = new java.io.ByteArrayOutputStream();
        try {
            w.write(new java.io.DataOutputStream(bos));
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        return new java.io.DataInputStream(new java.io.ByteArrayInputStream(bos.toByteArray()));
    }

    /** Per item: [min, max] count in one drop list (0 when absent in a draw is not counted). */
    static void tally(java.util.Map<net.minecraft.world.item.Item, int[]> m, java.util.List<ItemStack> drops) {
        java.util.Map<net.minecraft.world.item.Item, Integer> one = new java.util.HashMap<>();
        for (var d : drops) one.merge(d.getItem(), d.getCount(), Integer::sum);
        one.forEach((i, n) -> {
            int[] r = m.computeIfAbsent(i, k -> new int[]{Integer.MAX_VALUE, 0});
            r[0] = Math.min(r[0], n);
            r[1] = Math.max(r[1], n);
        });
    }

    static String show(java.util.Map<net.minecraft.world.item.Item, int[]> m) {
        var sb = new StringBuilder();
        m.forEach((i, r) -> sb.append(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i)).append(' ').append(r[0]).append("..").append(r[1]).append(' '));
        return sb.toString().trim();
    }

    interface EaWriter {
        void write(java.io.DataOutputStream out) throws java.io.IOException;
    }

    static int countCore(ServerLevel level, BlockPos master) {
        int n = 0;
        for (int dy = 0; dy <= 1; dy++)
            if (level.getBlockState(master.above(dy)).is(org.erisia.stasis.StasisRegistry.TOWER.get())
                && org.erisia.stasis.TowerBlock.formed(level.getBlockState(master.above(dy)))) n++;
        return n;
    }

    // ---- the lance, L1: travel (Lance, docs/lance.md)

    /** A gate rift (r 9) registered at a local position and opened; forgotten with its arrivals afterwards. */
    static org.erisia.stasis.StaticDeeps.Deep lanceGate(GameTestHelper h, Checks c, BlockPos local, List<ServerLevel> dests) {
        ServerLevel level = h.getLevel();
        BlockPos centre = h.absolutePos(local);
        org.erisia.stasis.Gates.testRegister(level, centre);
        var d = org.erisia.stasis.Gates.gateForTest(centre);
        org.erisia.stasis.Lance.setOpen(level, d, true);
        c.cleanup.add(() -> {
            org.erisia.stasis.Gates.testForget(level, centre);
            for (ServerLevel dest : dests) {
                for (var a : org.erisia.stasis.Lance.ArrivalData.get(dest).all())
                    if (a.homeId() == d.id()) for (BlockPos q : org.erisia.stasis.Lance.testPad(a)) dest.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
                org.erisia.stasis.Lance.testForget(level, d.id(), dest);
            }
        });
        return d;
    }

    /** Put the player in the disc's centre (feet just under the core) and take one step. */
    static boolean stepIntoCore(ServerPlayer p, ServerLevel level, org.erisia.stasis.StaticDeeps.Deep d) {
        float[] k = org.erisia.stasis.StaticDeeps.core(d);
        if (p.level() != level)
            p.teleport(new net.minecraft.world.level.portal.TeleportTransition(level, new Vec3(k[0], k[1] - 0.9, k[2]), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
        else p.teleportTo(k[0], k[1] - 0.9, k[2]);
        org.erisia.stasis.Lance.testCooldown(p);
        return org.erisia.stasis.Lance.step(p);
    }

    static {
        // stopped mode: a stronghold gate rift opened by the test command's code; a player at the rift's edge stays, one
        // stepping into the disc's centre arrives on a pad in the End with grace; the pad and its return rift are made
        // once (a second trip only clears the foot pocket); the return rift sends them to the rim of the home rift; with
        // the home gate closed to another open gate leading there, and with none open home regardless (Baughn's Q3 order)
        CASES.put("lance_travel_and_return", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null || org.erisia.stasis.Spread.status(server, null).startsWith("mode spreading")) {
                c.check("the test server has the End, in stopped mode", false);
                return () -> { };
            }
            var gate = lanceGate(h, c, new BlockPos(8, 2, 4), List.of(end));
            ServerPlayer p = survivalPlayer(h, new Vec3(1.5, 1.0, 1.5), true);
            c.cleanup.add(() -> remove(h, p));
            c.check("a stronghold gate leads to the End near the island", org.erisia.stasis.Lance.kind(false, false, true, "minecraft:the_end")
                == org.erisia.stasis.Lance.Kind.STRONGHOLD_END && org.erisia.stasis.StaticDeeps.isStrongholdGate(gate));
            float[] k = org.erisia.stasis.StaticDeeps.core(gate);
            // the rift's edge is not the disc
            p.teleportTo(k[0] + 3.5, k[1] - 0.9, k[2]);
            org.erisia.stasis.Lance.testCooldown(p);
            c.check("at the rift's edge: no trip", !org.erisia.stasis.Lance.step(p) && p.level() == level);
            p.teleportTo(k[0], k[1] - 0.9, k[2]);
            c.check("the open gate's disc spares the player the rift's statue", org.erisia.stasis.Lance.spares(level, p));
            boolean went = stepIntoCore(p, level, gate);
            var arrivals = org.erisia.stasis.Lance.ArrivalData.get(end).all().stream().filter(a -> a.homeId() == gate.id()).toList();
            c.check("into the disc's centre: in the End", went && p.level() == end, p.level().dimension().toString());
            c.check("one arrival made", arrivals.size() == 1, arrivals.toString());
            if (arrivals.size() != 1) return () -> { };
            var a = arrivals.get(0);
            BlockPos foot = a.footPos();
            c.check("on the pad", p.blockPosition().equals(foot) && end.getBlockState(foot.below()).is(org.erisia.stasis.StasisRegistry.RIFTSTONE.get()),
                p.blockPosition().toShortString() + " vs " + foot.toShortString());
            double fromCentre = Math.hypot(foot.getX(), foot.getZ());
            c.check("150-200 blocks from the island's middle", fromCentre >= 148 && fromCentre <= 202, String.valueOf(fromCentre));
            c.check("with grace on arrival", org.erisia.stasis.Freezing.inGrace(p) && org.erisia.stasis.Freezing.ticks(p) == 0);
            int endSeed = FieldData.get(end).deepSeed();
            BlockPos ret = a.retPos();
            c.check("a return rift beside the pad, registered", org.erisia.stasis.StaticDeeps.near(ret.getX(), ret.getY(), ret.getZ(), 2, endSeed).stream()
                .anyMatch(org.erisia.stasis.StaticDeeps::isReturn) && org.erisia.stasis.Lance.returns(end).contains(ret.asLong()));
            c.check("the cooldown holds the player on the pad", !org.erisia.stasis.Lance.step(p) && p.level() == end);
            // a second trip: no new pad, the foot pocket cleared
            end.setBlock(foot, Blocks.END_STONE.defaultBlockState(), 3);
            end.setBlock(foot.above(), Blocks.END_STONE.defaultBlockState(), 3);
            boolean again = stepIntoCore(p, level, gate);
            c.check("a second trip: same arrival, pocket cleared", again && p.level() == end && p.blockPosition().equals(foot)
                && end.getBlockState(foot).isAir() && end.getBlockState(foot.above()).isAir()
                && org.erisia.stasis.Lance.ArrivalData.get(end).all().stream().filter(x -> x.homeId() == gate.id()).count() == 1);
            // home: into the return rift's core
            int seed = FieldData.get(level).deepSeed();
            java.util.function.BiFunction<org.erisia.stasis.StaticDeeps.Deep, ServerPlayer, String> rimCheck = (d, pl) -> {
                float[] q = org.erisia.stasis.StaticDeeps.core(d);
                double hd = Math.hypot(pl.getX() - q[0], pl.getZ() - q[2]);
                boolean ok = pl.level() == level && hd >= d.radius() * 0.35 && hd <= d.radius() + 14
                    && org.erisia.stasis.StaticDeeps.zone(seed, (float) pl.getX(), (float) pl.getY() + 0.5f, (float) pl.getZ()) != 2;
                return ok ? null : pl.level().dimension() + " " + pl.position() + " " + hd;
            };
            java.util.function.Supplier<Boolean> takeReturn = () -> {
                if (p.level() != end) p.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, Vec3.atBottomCenterOf(foot), Vec3.ZERO, 0, 0,
                    net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
                p.teleportTo(ret.getX() + 0.5, foot.getY(), ret.getZ() + 0.5);
                org.erisia.stasis.Lance.testCooldown(p);
                return org.erisia.stasis.Lance.step(p);
            };
            boolean home = takeReturn.get();
            String bad = rimCheck.apply(gate, p);
            c.check("the return rift: home to the rift's rim", home && bad == null, String.valueOf(bad));
            c.check("home with grace", org.erisia.stasis.Freezing.inGrace(p));
            // the home gate closed, another open one leading to the End (over a platform above the test): there
            BlockPos other = new BlockPos(8, 40, 4);
            for (int dx = -14; dx <= 14; dx++)
                for (int dz = -14; dz <= 14; dz++) h.setBlock(other.offset(dx, -2, dz), Blocks.STONE);
            c.cleanup.add(() -> {
                for (int dx = -14; dx <= 14; dx++)
                    for (int dz = -14; dz <= 14; dz++) h.setBlock(other.offset(dx, -2, dz), Blocks.AIR);
            });
            var gate2 = lanceGate(h, c, other, List.of(end));
            org.erisia.stasis.Lance.setOpen(level, gate, false);
            boolean toOther = takeReturn.get();
            bad = rimCheck.apply(gate2, p);
            c.check("home gate closed: to another open gate's rim", toOther && bad == null, String.valueOf(bad));
            org.erisia.stasis.Lance.setOpen(level, gate2, false);
            boolean regardless = takeReturn.get();
            bad = rimCheck.apply(gate, p);
            c.check("none open: home regardless", regardless && bad == null, String.valueOf(bad));
            // a closed gate takes nobody
            c.check("a closed gate's disc: no trip", !stepIntoCore(p, level, gate) && p.level() == level);
            c.check("a closed gate spares nobody", !org.erisia.stasis.Lance.spares(level, p));
            return () -> { };
        }, false, true));
        // a return rift waits for its traveller (review of 2026-11-09): its home lance dismantled 15 min ago, nobody within
        // 256 blocks of it, but the player who came through is elsewhere in that level: it stays awake. With them gone home
        // (out of the level) it sleeps; when they're in the level again it wakes. Taking it home clears their tag
        CASES.put("lance_return_waits_for_traveller", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null || org.erisia.stasis.Spread.status(server, null).startsWith("mode spreading")) {
                c.check("the test server has the End, in stopped mode", false);
                return () -> { };
            }
            var gate = lanceGate(h, c, new BlockPos(8, 2, 4), List.of(end));
            BlockPos core = h.absolutePos(new BlockPos(1, 1, 1));
            c.check("a (stand-in) lance core binds the gate", org.erisia.stasis.Lance.bind(level, gate, core) == null);
            ServerPlayer p = survivalPlayer(h, new Vec3(1.5, 1.0, 1.5), true);
            c.cleanup.add(() -> remove(h, p));
            boolean went = stepIntoCore(p, level, gate);
            var arrivals = org.erisia.stasis.Lance.ArrivalData.get(end).all().stream().filter(a -> a.homeId() == gate.id()).toList();
            c.check("through the gate into the End, the gate on record", went && p.level() == end && arrivals.size() == 1
                && new org.erisia.stasis.Lance.Ref(level.dimension().identifier().toString(), gate.id()).equals(org.erisia.stasis.Lance.from(p)),
                "in " + p.level().dimension() + ", arrivals " + arrivals.size() + ", from " + org.erisia.stasis.Lance.from(p));
            if (arrivals.size() != 1) return () -> { };
            String key = arrivals.get(0).key();
            BlockPos foot = arrivals.get(0).footPos(), ret = arrivals.get(0).retPos();
            java.util.function.Supplier<Boolean> asleep = () -> org.erisia.stasis.Lance.ArrivalData.get(end).all().stream()
                .anyMatch(a -> a.key().equals(key) && a.dormant());
            org.erisia.stasis.Lance.unbind(level, gate.id(), core);
            long later = org.erisia.stasis.Lance.DORMANT_AFTER + 20;
            // exploring 400 blocks off
            p.teleportTo(foot.getX() + 400.5, foot.getY(), foot.getZ() + 0.5);
            org.erisia.stasis.Lance.testDormancy(server, later);
            c.check("its traveller 400 blocks off in the End: the return rift stays awake", !asleep.get());
            // gone home some other way: nobody in the End came through it
            p.teleport(new net.minecraft.world.level.portal.TeleportTransition(level, h.absoluteVec(new Vec3(1.5, 1.0, 1.5)), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            org.erisia.stasis.Lance.testDormancy(server, later);
            c.check("the traveller out of the End: it goes dormant (not drawn, not a door)", asleep.get()
                && !org.erisia.stasis.Lance.returns(end).contains(ret.asLong()));
            // back in the End (as after a login there)
            p.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(foot.getX() + 400.5, foot.getY(), foot.getZ() + 0.5), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            org.erisia.stasis.Lance.testDormancy(server, later);
            c.check("the traveller in the End again: it wakes", !asleep.get() && org.erisia.stasis.Lance.returns(end).contains(ret.asLong()));
            // home through it: the tag goes, and with it the rift's reason to stay awake
            p.teleportTo(ret.getX() + 0.5, foot.getY(), ret.getZ() + 0.5);
            org.erisia.stasis.Lance.testCooldown(p);
            boolean home = org.erisia.stasis.Lance.step(p);
            c.check("home through the return rift: the gate is off their record", home && p.level() == level && org.erisia.stasis.Lance.from(p) == null,
                "home " + home + ", from " + org.erisia.stasis.Lance.from(p));
            return () -> { };
        }, false, true));
        // a later trip through a gate whose arrival pad was mined away gets a floor again (review of 2026-11-09: the End's
        // fallback pad floats, so the next traveller arrived over the void)
        CASES.put("lance_pad_stamped_again", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null || org.erisia.stasis.Spread.status(server, null).startsWith("mode spreading")) {
                c.check("the test server has the End, in stopped mode", false);
                return () -> { };
            }
            var gate = lanceGate(h, c, new BlockPos(8, 2, 4), List.of(end));
            ServerPlayer p = survivalPlayer(h, new Vec3(1.5, 1.0, 1.5), true);
            c.cleanup.add(() -> remove(h, p));
            boolean went = stepIntoCore(p, level, gate);
            var arrivals = org.erisia.stasis.Lance.ArrivalData.get(end).all().stream().filter(a -> a.homeId() == gate.id()).toList();
            c.check("through the gate into the End", went && p.level() == end && arrivals.size() == 1);
            if (arrivals.size() != 1) return () -> { };
            var a = arrivals.get(0);
            BlockPos foot = a.footPos();
            for (BlockPos q : org.erisia.stasis.Lance.testPad(a)) end.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
            // (and whatever lay under the pad: the floor is what's gone)
            c.check("the pad is gone", end.getBlockState(foot.below()).isAir());
            boolean again = stepIntoCore(p, level, gate);
            var under = end.getBlockState(foot.below());
            c.check("the next trip: the pad is stamped again under the foot", again && p.level() == end && p.blockPosition().equals(foot)
                && under.is(org.erisia.stasis.StasisRegistry.RIFTSTONE.get())
                && org.erisia.stasis.Lance.testPad(a).stream().allMatch(q -> !end.getBlockState(q).isAir()),
                "under the foot " + under + ", player at " + p.blockPosition().toShortString() + " vs " + foot.toShortString());
            return () -> { };
        }, false, true));
        // stopped mode, a wild End-bound rift: to the outer End (>= 1024 out, beside an End site's placement), on a pad
        CASES.put("lance_outer_end", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END);
            if (end == null || org.erisia.stasis.Spread.status(server, null).startsWith("mode spreading")) {
                c.check("the test server has the End, in stopped mode", false);
                return () -> { };
            }
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            org.erisia.stasis.StaticDeeps.Deep wild = null;
            for (var d : org.erisia.stasis.StaticDeeps.near(at.getX(), at.getY(), at.getZ(), 2048, FieldData.get(level).deepSeed()))
                if (!org.erisia.stasis.StaticDeeps.isGate(d) && org.erisia.stasis.Gates.destination(d).equals("minecraft:the_end")) {
                    wild = d;
                    break;
                }
            if (wild == null) {
                c.check("an End-bound wild rift within 2 km", false);
                return () -> { };
            }
            var d = wild;
            org.erisia.stasis.Lance.setOpen(level, d, true);
            c.cleanup.add(() -> {
                for (var a : org.erisia.stasis.Lance.ArrivalData.get(end).all())
                    if (a.homeId() == d.id()) for (BlockPos q : org.erisia.stasis.Lance.testPad(a)) end.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
                org.erisia.stasis.Lance.testForget(level, d.id(), end);
            });
            ServerPlayer p = survivalPlayer(h, new Vec3(1.5, 1.0, 1.5), true);
            c.cleanup.add(() -> remove(h, p));
            boolean went = stepIntoCore(p, level, d);
            var ea = org.erisia.stasis.Lance.ArrivalData.get(end).all().stream().filter(a -> a.homeId() == d.id()).toList();
            c.check("through the gate into the End", went && p.level() == end, p.level().dimension().toString());
            c.check("an outer-End pad >= 1024 out", ea.size() == 1 && Math.hypot(ea.get(0).footPos().getX(), ea.get(0).footPos().getZ()) >= 1024
                && end.getBlockState(ea.get(0).footPos().below()).is(org.erisia.stasis.StasisRegistry.RIFTSTONE.get())
                && p.blockPosition().equals(ea.get(0).footPos()), ea.toString());
            return () -> { };
        }, false, true));
        // spreading mode (Baughn's decisions 5-7): before hard mode a gate leads to the Nether, whatever the rift; after it a
        // stronghold gate leads onto the End rift's islands (the closed End lets the lance through, and only it), the
        // player isn't evicted at login, and the End's wall is down
        CASES.put("lance_spreading_rules", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            ServerLevel end = server.getLevel(net.minecraft.world.level.Level.END), nether = server.getLevel(net.minecraft.world.level.Level.NETHER);
            if (end == null || nether == null) {
                c.check("the test server has the End and the Nether", false);
                return () -> { };
            }
            BlockPos at = h.absolutePos(new BlockPos(3, 1, 4));
            org.erisia.stasis.SpreadMap m = org.erisia.stasis.SpreadMap.build(7, at.getX(), at.getZ(), 400);
            org.erisia.stasis.Spread.testInstall(m, 0);
            double[] was = org.erisia.stasis.Spread.testClock(server, 60, false, 0);
            org.erisia.stasis.EndRift.testOff = true;   // (hard mode below would start rebuilding the test End)
            c.cleanup.add(() -> org.erisia.stasis.EndRift.testOff = false);
            c.cleanup.add(() -> org.erisia.stasis.Spread.testClockRestore(server, was));
            c.cleanup.add(org.erisia.stasis.Spread::testReset);
            var gate = lanceGate(h, c, new BlockPos(8, 2, 4), List.of(end, nether));
            ServerPlayer p = survivalPlayer(h, new Vec3(1.5, 1.0, 1.5), true), q = survivalPlayer(h, new Vec3(1.5, 1.0, 2.5), true);
            c.cleanup.add(() -> remove(h, p));
            c.cleanup.add(() -> remove(h, q));
            c.check("before hard mode: the wall stands", org.erisia.stasis.EndBarrier.active(end));
            boolean went = stepIntoCore(p, level, gate);
            c.check("before hard mode: a stronghold gate leads to the Nether", went && p.level() == nether, p.level().dimension().toString());
            var na = org.erisia.stasis.Lance.ArrivalData.get(nether).all().stream().filter(a -> a.homeId() == gate.id()).toList();
            c.check("a Nether pad, over the lava sea", na.size() == 1 && na.get(0).footPos().getY() > nether.getSeaLevel()
                && p.blockPosition().equals(na.get(0).footPos()), na.toString());
            org.erisia.stasis.Spread.testClock(server, 60, true, 30);
            c.check("after hard mode: the wall is down", !org.erisia.stasis.EndBarrier.active(end));
            q.teleport(new net.minecraft.world.level.portal.TeleportTransition(end, new Vec3(300.5, 10, 0.5), Vec3.ZERO, 0, 0,
                net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
            c.check("a plain teleport into the closed End is turned away", q.level() != end);
            boolean toEnd = stepIntoCore(p, level, gate);
            var ea = org.erisia.stasis.Lance.ArrivalData.get(end).all().stream().filter(a -> a.homeId() == gate.id()).toList();
            c.check("after hard mode: through the lance into the End", toEnd && p.level() == end, p.level().dimension().toString());
            c.check("onto one of the rift's islands", ea.size() == 1 && ea.get(0).central() && ea.get(0).key().startsWith("island:")
                && end.getBlockState(ea.get(0).footPos().below()).is(org.erisia.stasis.StasisRegistry.RIFTSTONE.get()), ea.toString());
            if (ea.size() == 1) {
                var plan = org.erisia.stasis.EndRift.testPlan(end);
                long buried = org.erisia.stasis.Lance.testPad(ea.get(0)).stream()
                    .flatMap(b -> java.util.stream.Stream.of(b.above(), b.above(2), b.above(3))).filter(b -> plan.isIsland(b.asLong())).count();
                c.check("nothing the rift's islands will place lands on the pad or in the return rift", buried == 0, String.valueOf(buried));
            }
            c.check("arrived by lance: login leaves them in the End", org.erisia.stasis.Lance.arrivedByLance(p)
                && !org.erisia.stasis.HardMode.evictsOnLogin(p));
            // the central return rift: back to the gate the player came out of (open)
            if (ea.size() == 1) {
                BlockPos ret = ea.get(0).retPos();
                p.teleportTo(ret.getX() + 0.5, ea.get(0).footPos().getY(), ret.getZ() + 0.5);
                org.erisia.stasis.Lance.testCooldown(p);
                boolean home = org.erisia.stasis.Lance.step(p);
                c.check("the islands' return rift: home to the lance came out of", home && p.level() == level, p.level().dimension().toString());
                c.check("left the End: no longer 'arrived by lance'", !org.erisia.stasis.Lance.arrivedByLance(p));
            }
            return () -> { };
        }, false, true));
    }

    // ---- the lance, L2: the multiblock, power, breach, hold and relax (LanceBlockEntity, Lance; docs/lance.md)

    /** A gate rift (r 9) registered at a local position, not opened; forgotten (with its gate) afterwards. */
    /** Why a lance probe check failed: the zone, the gate's shape and strength there, and every deep near the probe. */
    static String lanceProbeWhy(int seed, org.erisia.stasis.StaticDeeps.Deep d, float[] probe, float[] core) {
        if (probe == null) {
            StringBuilder sb = new StringBuilder("no probe; shape along +x:");
            for (float dx = 0; dx < 4; dx += 0.5f) sb.append(String.format(" %.2f", org.erisia.stasis.StaticDeeps.shape(d, core[0] + dx, core[1], core[2])));
            return sb.toString();
        }
        StringBuilder sb = new StringBuilder(String.format("zone %d, shape %.3f, strength %.3f, gate %b; near:",
            org.erisia.stasis.StaticDeeps.zone(seed, probe[0], probe[1], probe[2]), org.erisia.stasis.StaticDeeps.shape(d, probe[0], probe[1], probe[2]),
            org.erisia.stasis.StaticDeeps.strength(seed, d), org.erisia.stasis.StaticDeeps.isGate(d)));
        for (var x : org.erisia.stasis.StaticDeeps.near(probe[0], probe[1], probe[2], 100, seed))
            sb.append(String.format(" [id %d r %.0f at %.0f %.0f %.0f shape %.2f str %.2f]", x.id(), x.radius(), x.x(), x.y(), x.z(),
                org.erisia.stasis.StaticDeeps.shape(x, probe[0], probe[1], probe[2]), org.erisia.stasis.StaticDeeps.strength(seed, x)));
        return sb.toString();
    }

    static org.erisia.stasis.StaticDeeps.Deep lanceRift(GameTestHelper h, Checks c, BlockPos local) {
        ServerLevel level = h.getLevel();
        BlockPos centre = h.absolutePos(local);
        org.erisia.stasis.Gates.testRegister(level, centre);
        var d = org.erisia.stasis.Gates.gateForTest(centre);
        c.cleanup.add(() -> {
            org.erisia.stasis.Gates.testForget(level, centre);
            org.erisia.stasis.Lance.testForget(level, d.id(), null);
            org.erisia.stasis.Lance.publishAndSend(level);
        });
        return d;
    }

    /** A lance core at local `core` with a mast of `mast` poles and a boom of `boom` poles off its top towards `dir`. */
    static org.erisia.stasis.LanceBlockEntity lance(GameTestHelper h, Checks c, BlockPos core, int mast, Direction dir, int boom) {
        h.setBlock(core, org.erisia.stasis.StasisRegistry.LANCE.get());
        var pole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState();
        for (int i = 1; i <= mast; i++) h.setBlock(core.above(i), pole);
        for (int i = 1; i <= boom; i++)
            h.setBlock(core.above(mast).relative(dir, i), pole.setValue(org.erisia.stasis.TowerPoleBlock.AXIS, dir.getAxis()));
        var t = (org.erisia.stasis.LanceBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(core));
        c.cleanup.add(() -> {
            for (int i = 1; i <= boom; i++) h.setBlock(core.above(mast).relative(dir, i), Blocks.AIR);
            for (int i = 1; i <= mast; i++) h.setBlock(core.above(i), Blocks.AIR);
            h.setBlock(core, Blocks.AIR);
        });
        return t;
    }

    static {
        // the multiblock binds to the rift whose eye the boom's tip covers (within 1.5 r, above it); one lance per rift;
        // dismantled, the rift is free for another; the base (where return trips land) is beside the core
        CASES.put("lance_multiblock_binds", new Spec(5, (h, c) -> {
            ServerLevel level = h.getLevel();
            var d = lanceRift(h, c, new BlockPos(13, 2, 4));
            var g0 = (java.util.function.Supplier<org.erisia.stasis.Lance.Gate>) () -> org.erisia.stasis.Lance.GateData.get(level).gate(d.id());
            // a bare core, then a short mast: unbound
            h.setBlock(new BlockPos(1, 1, 4), org.erisia.stasis.StasisRegistry.LANCE.get());
            var t = (org.erisia.stasis.LanceBlockEntity) level.getBlockEntity(h.absolutePos(new BlockPos(1, 1, 4)));
            t.testTick();
            c.check("a bare core: unbound, asks for a mast", t.boundId() == 0 && t.problem().contains("mast"), t.problem());
            h.setBlock(new BlockPos(1, 1, 4), Blocks.AIR);
            // a boom pointing away: its tip is over no eye
            var away = lance(h, c, new BlockPos(1, 1, 4), 3, Direction.WEST, 6);
            away.testTick();
            // (not bound to this rift; the test world's own deeps may put a natural rift under that tip now and then)
            c.check("a boom away from the rift: not bound to it", away.boundId() != d.id()
                && (away.boundId() != 0 || away.problem().contains("isn't over a rift's eye")), away.boundId() + " " + away.problem());
            for (int i = 1; i <= 6; i++) h.setBlock(new BlockPos(1 - i, 4, 4), Blocks.AIR);
            // the boom out over the eye: bound
            var pole = org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState().setValue(org.erisia.stasis.TowerPoleBlock.AXIS, Direction.Axis.X);
            for (int i = 1; i <= 12; i++) h.setBlock(new BlockPos(1 + i, 4, 4), pole);
            c.cleanup.add(() -> {
                for (int i = 1; i <= 12; i++) h.setBlock(new BlockPos(1 + i, 4, 4), Blocks.AIR);
            });
            away.testTick();
            BlockPos core = h.absolutePos(new BlockPos(1, 1, 4));
            c.check("the boom's tip over the eye: bound to that rift", away.boundId() == d.id() && g0.get() != null && g0.get().lance() == core.asLong(),
                away.problem() + " " + g0.get());
            c.check("the tip is the boom's last pole", h.absolutePos(new BlockPos(13, 4, 4)).equals(away.tip()), String.valueOf(away.tip()));
            BlockPos base = org.erisia.stasis.Lance.basePosition(level, g0.get());
            c.check("home is the lance's base: beside the core", Math.abs(base.getX() - core.getX()) <= 1 && Math.abs(base.getZ() - core.getZ()) <= 1
                && Math.abs(base.getY() - core.getY()) <= 1, base.toShortString() + " core " + core.toShortString());
            // a second lance over the same rift: refused
            var second = lance(h, c, new BlockPos(1, 1, 1), 3, Direction.EAST, 12);
            second.testTick();
            c.check("one lance per rift: the second is refused", second.boundId() == 0 && second.problem().contains("already"), second.problem());
            // two booms: not a lance
            h.setBlock(new BlockPos(1, 4, 5), org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get().defaultBlockState()
                .setValue(org.erisia.stasis.TowerPoleBlock.AXIS, Direction.Axis.Z));
            away.testTick();
            c.check("two booms: unbound, the rift let go", away.boundId() == 0 && away.problem().contains("one boom") && !g0.get().hasLance()
                && g0.get().dismantled() >= 0, away.problem());
            h.setBlock(new BlockPos(1, 4, 5), Blocks.AIR);
            // the first lance dismantled: the second takes the rift
            h.setBlock(new BlockPos(1, 1, 4), Blocks.AIR);
            second.testTick();
            c.check("the rift free: the second lance binds", second.boundId() == d.id() && g0.get().lance() == h.absolutePos(new BlockPos(1, 1, 1)).asLong(),
                second.problem());
            return () -> { };
        }, false, true));

        // powered with a fitting focus: the rift steps down a step at a time to a quarter (zones and the client's strength
        // follow), latches OPEN, holds on the hold draw; a storm over it stalls the breach at twice the draw; without power
        // the klaxon's grace, then it unlatches and relaxes back a step at a time (Baughn, LANCE-v2 decisions)
        CASES.put("lance_breach_hold_relax", new Spec(40, (h, c) -> {
            ServerLevel level = h.getLevel();
            var server = level.getServer();
            if (org.erisia.stasis.Spread.status(server, null).startsWith("mode spreading")) {
                c.check("the test server is in stopped mode", false);
                return () -> { };
            }
            var d = lanceRift(h, c, new BlockPos(13, 2, 4));
            var t = lance(h, c, new BlockPos(1, 1, 4), 3, Direction.EAST, 12);
            int seed = FieldData.get(level).deepSeed();
            java.util.function.Supplier<org.erisia.stasis.Lance.Gate> gs = () -> org.erisia.stasis.Lance.GateData.get(level).gate(d.id());
            t.testSpeed = 100;   // r 9: a step in 3 ticks, the grace 6, a relax step 6
            t.testSupplyW = 1e9;
            t.testStorm = false;
            t.testTick();
            c.check("bound", t.boundId() == d.id(), t.problem());
            // a probe inside the whole rift (shape <= RIFT 0.35) and, once breached to a quarter, inside the shrunk outer
            // zone but outside its rift: shape / 0.25 in (0.35, 1], so shape in (0.0875, 0.25]; 0.095..0.24 for margin
            // (it was 0.15..0.3, and a probe past 0.25 lands outside the shrunk zone; the shape moves in steps of about a
            // block, so the search goes out in six directions: the test failed now and then)
            float[] k = org.erisia.stasis.StaticDeeps.core(d);
            float[] probe = null;
            int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
            for (int[] dv : dirs)
                for (float u = 0; u < 4 && probe == null; u += 0.125f) {
                    float px = k[0] + dv[0] * u, py = k[1] + dv[1] * u, pz = k[2] + dv[2] * u;
                    float s = org.erisia.stasis.StaticDeeps.shape(d, px, py, pz);
                    if (s > 0.095f && s < 0.24f) probe = new float[]{px, py, pz};
                }
            c.check("a probe in the rift's body", probe != null && org.erisia.stasis.StaticDeeps.zone(seed, probe[0], probe[1], probe[2]) == 2,
                lanceProbeWhy(seed, d, probe, k));
            // no focus, then a tier-1 focus on an End-bound stronghold gate: nothing moves
            for (int i = 0; i < 20; i++) t.testTick();
            c.check("no focus: no breach, no draw", gs.get().step() == 0 && t.drawW() == 0);
            t.setFocus(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.RIFT_FOCUS.get()));
            for (int i = 0; i < 20; i++) t.testTick();
            c.check("a rift focus can't breach an End gate", gs.get().step() == 0 && t.statusText().getString().contains("too weak"), t.statusText().getString());
            t.setFocus(new net.minecraft.world.item.ItemStack(org.erisia.stasis.StasisRegistry.CHARGED_RIFT_FOCUS.get()));
            // the breach
            int last = 0, ticks = 0;
            boolean oneAtATime = true, followed = true;
            while (!gs.get().open() && ticks++ < 200) {
                t.testTick();
                int st = gs.get().step();
                if (st < last || st > last + 1) oneAtATime = false;
                if (org.erisia.stasis.StaticDeeps.strength(seed, d) != org.erisia.stasis.Lance.strength(st)) followed = false;
                last = st;
            }
            c.check("the breach steps one at a time to the floor and latches OPEN", oneAtATime && gs.get().step() == org.erisia.stasis.Lance.STEPS
                && org.erisia.stasis.Lance.isOpen(level, d.id()), "step " + gs.get().step() + " after " + ticks + " ticks");
            c.check("the zones follow each step", followed && org.erisia.stasis.Lance.effectiveRadius(level, d) == d.radius() * 0.25f);
            if (probe != null) c.check("the rift's body shrank: the probe is outer zone now", org.erisia.stasis.StaticDeeps.zone(seed, probe[0], probe[1], probe[2]) == 1,
                lanceProbeWhy(seed, d, probe, k));
            // (at a quarter a r 9 rift's black is under a block across: somewhere at the eye, if not its exact solved centre)
            boolean riftAtEye = false;
            for (float dx = -1; dx <= 1; dx += 0.5f)
                for (float dy = -1; dy <= 1; dy += 0.5f)
                    for (float dz = -1; dz <= 1; dz += 0.5f)
                        if (org.erisia.stasis.StaticDeeps.zone(seed, k[0] + dx, k[1] + dy, k[2] + dz) == 2) riftAtEye = true;
            c.check("the eye is still rift", riftAtEye);
            c.check("the beam is on", t.beam());
            var forced = org.erisia.stasis.LanceTickets.forced(level, t.getBlockPos());
            c.check("the core's and the rift core's chunks are forced", forced.contains(net.minecraft.world.level.ChunkPos.pack((int) Math.floor(k[0]) >> 4,
                (int) Math.floor(k[2]) >> 4)) && forced.contains(net.minecraft.world.level.ChunkPos.pack(t.getBlockPos().getX() >> 4, t.getBlockPos().getZ() >> 4)),
                forced.toString());
            // the hold: the hold draw, and it stays
            for (int i = 0; i < 40; i++) t.testTick();
            c.check("held open on the hold draw", gs.get().open() && t.drawW() == org.erisia.stasis.Lance.holdW(d.radius()), "draw " + t.drawW());
            // power fails: the grace (klaxon), then unlatched and a step back at a time, never a snap
            t.testSupplyW = Double.NaN;
            t.energy().set(0);
            for (int i = 0; i < 4; i++) t.testTick();
            c.check("in the grace: still open, the klaxon", gs.get().open() && org.erisia.stasis.Lance.klaxon(gs.get(), 6), gs.get().toString());
            last = gs.get().step();
            ticks = 0;
            oneAtATime = true;
            boolean unlatched = false, klaxonInRelax = false;
            while ((gs.get().step() > 0 || gs.get().progress() > 0) && ticks++ < 200) {
                t.testTick();
                int st = gs.get().step();
                if (st > last || st < last - 1) oneAtATime = false;
                if (!gs.get().open()) unlatched = true;
                if (!gs.get().open() && org.erisia.stasis.Lance.klaxon(gs.get(), 6)) klaxonInRelax = true;
                last = st;
            }
            c.check("then unlatched, relaxing a step at a time to the whole rift", unlatched && oneAtATime && gs.get().step() == 0 && !gs.get().open()
                && ticks >= 6 * org.erisia.stasis.Lance.STEPS, "after " + ticks + " ticks: " + gs.get());
            c.check("the klaxon only in the grace, not in the relax (AdventurAgent)", !klaxonInRelax);
            c.check("the zones are whole again", org.erisia.stasis.StaticDeeps.strength(seed, d) == 1f
                && (probe == null || org.erisia.stasis.StaticDeeps.zone(seed, probe[0], probe[1], probe[2]) == 2));
            for (int i = 0; i < 3; i++) t.testTick();
            c.check("at rest: the tickets released, the beam off", org.erisia.stasis.LanceTickets.forced(level, t.getBlockPos()).isEmpty() && !t.beam());
            // a storm over the rift (at the boom's tip): no progress, twice the draw
            t.testStorm = null;
            t.testSupplyW = 1e9;
            BlockPos tip = t.tip();
            var box = new net.minecraft.world.phys.AABB(tip).inflate(1);
            for (int i = 0; i < 8; i++) t.testTick();
            int before = gs.get().step();
            org.erisia.stasis.Storms.TEST.put(box, 1);
            c.cleanup.add(() -> org.erisia.stasis.Storms.TEST.remove(box));
            t.testTick();
            float pr = gs.get().progress();
            for (int i = 0; i < 30; i++) t.testTick();
            c.check("a storm over the rift stalls the breach", before > 0 && gs.get().step() == before && gs.get().progress() == pr, gs.get().toString());
            c.check("at twice the breach draw", t.drawW() == 2 * org.erisia.stasis.Lance.breachW(d.radius()), "draw " + t.drawW());
            org.erisia.stasis.Storms.TEST.remove(box);
            for (int i = 0; i < 6; i++) t.testTick();
            c.check("the storm gone: on again", gs.get().step() > before);
            // dismantled mid-breach: the orphan relaxes by itself (Lance.tick), its grace first
            h.setBlock(new BlockPos(1, 1, 4), Blocks.AIR);
            c.check("dismantled: the rift is let go", !gs.get().hasLance() && gs.get().dismantled() >= 0);
            org.erisia.stasis.Lance.testSpeed = 100;
            c.cleanup.add(() -> org.erisia.stasis.Lance.testSpeed = 1);
            return () -> c.check("the orphan relaxed back to whole", gs.get() == null || gs.get().step() == 0, String.valueOf(gs.get()));
        }, false, true));
    }

    static org.erisia.stasis.TowerBlockEntity tower(GameTestHelper h, BlockPos base, int segments) {
        for (int i = 1; i <= segments; i++) h.setBlock(base.above(1 + i), org.erisia.stasis.StasisRegistry.TOWER_SEGMENT.get());
        if (!org.erisia.stasis.TowerBlock.placeCore(h.getLevel(), h.absolutePos(base))) throw new IllegalStateException("no room for the core");
        return (org.erisia.stasis.TowerBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(base));
    }

    /** Our Rift trackside kits and the trainmod item each is made from. */
    static final Map<String, String> RIFT_KITS = Map.of("rift_searchlight", "searchlight_signal", "rift_color_position_light", "color_position_signal",
        "rift_semaphore", "signal_kit",
        "rift_defect_detector", "defect_detector");

    static net.minecraft.world.item.Item trainmodItem(String name) {
        return BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("trainmod", name));
    }

    static net.minecraft.world.item.crafting.CraftingRecipe tracksideRecipe(ServerLevel level, String kit) {
        return (net.minecraft.world.item.crafting.CraftingRecipe) level.getServer().getRecipeManager()
            .byKey(ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath(StasisDelvers.MODID, kit))).orElseThrow().value();
    }

    /** A Rift kit as crafted: the plain one and a small rift crystal. */
    static ItemStack trackside(ServerLevel level, String kit) {
        var in = net.minecraft.world.item.crafting.CraftingInput.of(2, 1, List.of(new ItemStack(trainmodItem(RIFT_KITS.get(kit))),
            new ItemStack(org.erisia.stasis.StasisRegistry.RIFT_CRYSTAL_SMALL.get())));
        var recipe = tracksideRecipe(level, kit);
        if (!recipe.matches(in, level)) throw new IllegalStateException(kit + ": its recipe doesn't take the plain kit and a crystal");
        return recipe.assemble(in);
    }

    /** A 3x3 patch above the floor in one chunk column: its north-west corner (absolute). For a test with no field. */
    static BlockPos columnCorner(GameTestHelper h) {
        for (int x = 9; x <= 12; x++)
            for (int z = 1; z <= 5; z++) {
                BlockPos a = h.absolutePos(new BlockPos(x, 1, z));
                if ((a.getX() & 15) <= 13 && (a.getZ() & 15) <= 13) return a;
            }
        throw new IllegalStateException("no 3x3 patch in one chunk");
    }

    /** The player uses this item on the top of the block at ground (absolute). */
    static void placeOn(ServerPlayer p, BlockPos ground, ItemStack stack) {
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
        p.gameMode.useItemOn(p, p.level(), stack, net.minecraft.world.InteractionHand.MAIN_HAND,
            new net.minecraft.world.phys.BlockHitResult(Vec3.atBottomCenterOf(ground.above()), net.minecraft.core.Direction.UP, ground, false));
    }

    private static net.minecraft.world.level.block.state.properties.IntegerProperty aspectOf(net.minecraft.world.level.block.state.BlockState signal) {
        return (net.minecraft.world.level.block.state.properties.IntegerProperty) signal.getBlock().getStateDefinition().getProperty("aspect");
    }

    /** The aspect a trainmod signal shows (0: Stop, 3: Clear). */
    static int aspect(ServerLevel level, BlockPos at) {
        var s = level.getBlockState(at);
        return s.getValue(aspectOf(s));
    }

    /** Make a signal show Clear, which it isn't: its next tick puts it right. */
    static void wrongAspect(ServerLevel level, BlockPos at) {
        var s = level.getBlockState(at);
        level.setBlock(at, s.setValue(aspectOf(s), 3), QUIET);
    }

    /** A trainmod car built from NBT (id: its entity type), coupled by UUID to front and rear (null: none). */
    static Entity trainCar(ServerLevel level, String id, java.util.UUID uuid, java.util.UUID front, java.util.UUID rear) {
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("id", id);
        tag.store("UUID", net.minecraft.core.UUIDUtil.CODEC, uuid);
        if (front != null) tag.store("Front", net.minecraft.core.UUIDUtil.CODEC, front);
        if (rear != null) tag.store("Rear", net.minecraft.core.UUIDUtil.CODEC, rear);
        return net.minecraft.world.entity.EntityType.loadEntityRecursive(net.minecraft.world.level.storage.TagValueInput.create(
            net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), tag), level,
            net.minecraft.world.entity.EntitySpawnReason.COMMAND, x -> x);
    }

    /** EA's quad bike at a block of the test, with this many buckets of gasoline, and a stasis rig or not. */
    static mods.eln.quadbike.QuadBike quadBike(GameTestHelper h, BlockPos local, int buckets, boolean tower) {
        BlockPos at = h.absolutePos(local);
        var q = mods.eln.registry.ElnRegistry.QUAD_BIKE_ENTITY.get().create(h.getLevel(), net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        q.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        fill(q, buckets);
        if (tower) q.trunk.setItem(mods.eln.quadbike.QuadBike.MODULES + mods.eln.quadbike.VehicleModule.Place.FRAME.ordinal(), new ItemStack(org.erisia.stasis.StasisRegistry.STASIS_RIG.get()));
        h.getLevel().addFreshEntity(q);
        return q;
    }

    static void fill(mods.eln.quadbike.QuadBike q, int buckets) {
        var bucket = BuiltInRegistries.FLUID.getValue(Identifier.fromNamespaceAndPath("eln", "gasoline")).getBucket();
        for (int i = 0; i < buckets; i++) q.trunk.setItem(mods.eln.quadbike.QuadBike.POWER_SLOT, new ItemStack(bucket));
        q.trunk.setItem(mods.eln.quadbike.QuadBike.POWER_SLOT, ItemStack.EMPTY);
    }

    /** The stasis rigs' fields within 2 blocks of at. */
    static int rigFields(ServerLevel level, BlockPos at) {
        return (int) FieldData.get(level).fields().stream().filter(f -> f.radius() == org.erisia.stasis.StasisRigItem.RADIUS
            && f.stretch().e() == org.erisia.stasis.StasisRigItem.STRETCH && Math.hypot(f.x() - at.getX() - 0.5, f.z() - at.getZ() - 0.5) < 2).count();
    }

    /** Does the bike's screen say this of its stasis rig (message.stasisdelvers.stasis_rig.WHAT)? */
    static boolean says(mods.eln.quadbike.QuadBike q, String what) {
        return q.status(mods.eln.quadbike.VehicleModule.Place.FRAME).map(t -> t.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
            && tc.getKey().equals("message.stasisdelvers.stasis_rig." + what)).orElse(false);
    }

    /** A survival-mode player placed at a local position (the vanilla mock player is in creative). */
    static ServerPlayer survivalPlayer(GameTestHelper h, Vec3 local, boolean endGrace) {
        return survivalPlayer(h, local, endGrace, false);
    }

    /** starterSuit: let the first-join suit come (else the test player counts as having had it). */
    static ServerPlayer survivalPlayer(GameTestHelper h, Vec3 local, boolean endGrace, boolean starterSuit) {
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(
            new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "stasis-test"), false);
        ServerPlayer p = new ServerPlayer(h.getLevel().getServer(), h.getLevel(), cookie.gameProfile(), cookie.clientInformation());
        if (!starterSuit) {
            var persisted = new net.minecraft.nbt.CompoundTag();
            persisted.putBoolean(org.erisia.stasis.StarterKit.TAG, true);
            p.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
        }
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        h.getLevel().getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
        PLAYERS.computeIfAbsent(h, k -> {
            h.testInfo.addListener(new net.minecraft.gametest.framework.GameTestListener() {
                public void testStructureLoaded(net.minecraft.gametest.framework.GameTestInfo info) {
                }

                public void testPassed(net.minecraft.gametest.framework.GameTestInfo info, net.minecraft.gametest.framework.GameTestRunner runner) {
                    removePlayers(h);
                }

                public void testFailed(net.minecraft.gametest.framework.GameTestInfo info, net.minecraft.gametest.framework.GameTestRunner runner) {
                    removePlayers(h);
                }

                public void testAddedForRerun(net.minecraft.gametest.framework.GameTestInfo original, net.minecraft.gametest.framework.GameTestInfo copy,
                                              net.minecraft.gametest.framework.GameTestRunner runner) {
                }
            });
            return new ArrayList<>();
        }).add(p);
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        Vec3 a = h.absoluteVec(local);
        p.teleportTo(a.x, a.y, a.z);
        if (endGrace) Freezing.endGrace(p);
        return p;
    }

    /** Put suit pieces on (null: leave the slot empty), charged full or empty. */
    static void wear(ServerPlayer p, boolean charged, net.minecraft.world.item.Item head, net.minecraft.world.item.Item chest,
                     net.minecraft.world.item.Item legs, net.minecraft.world.item.Item feet) {
        net.minecraft.world.item.Item[] items = {head, chest, legs, feet};
        net.minecraft.world.entity.EquipmentSlot[] slots = {net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST,
            net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
        for (int i = 0; i < 4; i++) {
            if (items[i] == null) continue;
            ItemStack st = new ItemStack(items[i]);
            var b = (mods.eln.item.electricalinterface.IItemEnergyBattery) items[i];
            b.setEnergy(st, charged ? b.getEnergyMax(st) : 0);
            p.setItemSlot(slots[i], st);
        }
    }

    /** How many blocks of this kind in the box. */
    static int count(ServerLevel level, net.minecraft.world.level.levelgen.structure.BoundingBox b, net.minecraft.world.level.block.Block block) {
        int n = 0;
        for (BlockPos q : BlockPos.betweenClosed(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ())) if (level.getBlockState(q).is(block)) n++;
        return n;
    }

    /** Has the player "Good job breaking it, hero" (HardMode)? */
    static boolean hasBreakingIt(ServerPlayer p) {
        var a = p.level().getServer().getAdvancements().get(org.erisia.stasis.HardMode.ADVANCEMENT);
        return a != null && p.getAdvancements().getOrStartProgress(a).isDone();
    }

    /**
     * Kill a mock player (not a freeze), now and on each tick until it's dead: a fresh one is invulnerable until its
     * client "loaded".
     */
    static void kill(GameTestHelper h, ServerPlayer p) {
        Runnable blow = () -> {
            if (!p.isAlive() || p.isRemoved()) return;
            p.connection.markClientLoaded();
            p.hurtServer(h.getLevel(), h.getLevel().damageSources().genericKill(), Float.MAX_VALUE);
        };
        blow.run();
        h.onEachTick(blow);
    }


    // ---- possessed statues (F4): the gear invariant (λ-Nero: the mechanic never loses a player's gear)

    /** A statue of {@code owner} at a local position, holding a sword (a tool), an iron chestplate (worn when possessed),
     *  32 cobblestone and 20 xp. */
    static Statue gearStatue(GameTestHelper h, java.util.UUID owner, String name, Vec3 local) {
        Vec3 a = h.absoluteVec(local);
        var items = new java.util.ArrayList<ItemStack>(List.of(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.IRON_CHESTPLATE),
            new ItemStack(Items.COBBLESTONE, 32)));
        Statue s = Statue.restore(h.getLevel(), owner, name, items, 20, a.x, a.y, a.z, 0f, false);
        h.getLevel().addFreshEntity(s);
        return s;
    }

    /** The gear check: exactly one statue or possessed statue of this owner within 96 blocks, holding exactly these items
     *  (by item, components and count; worn ones included) and this xp. */
    static void gearAccountedFor(GameTestHelper h, Checks c, java.util.UUID owner, String when) {
        var box = new AABB(h.absolutePos(new BlockPos(8, 1, 4))).inflate(96);
        var statues = h.getLevel().getEntitiesOfClass(Statue.class, box, s -> s.owner().equals(owner));
        var possessed = h.getLevel().getEntitiesOfClass(org.erisia.stasis.PossessedStatue.class, box, p -> p.owner().equals(owner) && !p.isRemoved());
        c.check(when + ": exactly one holder of the gear", statues.size() + possessed.size() == 1, statues.size() + " statues, " + possessed.size() + " possessed");
        if (statues.size() + possessed.size() != 1) return;
        List<ItemStack> got = statues.isEmpty() ? possessed.get(0).allItems() : statues.get(0).items();
        int xp = statues.isEmpty() ? possessed.get(0).xp() : statues.get(0).xp();
        java.util.Map<String, Integer> count = new java.util.TreeMap<>();
        for (ItemStack st : got) count.merge(st.getItem().toString() + st.getComponentsPatch(), st.getCount(), Integer::sum);
        java.util.Map<String, Integer> want = new java.util.TreeMap<>();
        for (ItemStack st : List.of(new ItemStack(Items.DIAMOND_SWORD), new ItemStack(Items.IRON_CHESTPLATE), new ItemStack(Items.COBBLESTONE, 32)))
            want.merge(st.getItem().toString() + st.getComponentsPatch(), st.getCount(), Integer::sum);
        c.check(when + ": every item, nothing more", count.equals(want), count.toString());
        c.check(when + ": the experience", xp == 20, "xp " + xp);
    }

    /** Stopped-land dread over the test's east end (fauna and possessed statues stay). */
    static void eastDread(GameTestHelper h, Checks c) {
        AABB mist = new AABB(h.absoluteVec(new Vec3(7, 0, 0)), h.absoluteVec(new Vec3(16, 4, 8)));
        org.erisia.stasis.Pockets.TEST.put(mist, new org.erisia.stasis.Pockets.Weather(org.erisia.stasis.Pockets.State.MIST, 0.6f, 100000));
        c.cleanup.add(() -> org.erisia.stasis.Pockets.TEST.remove(mist));
    }

    /** Clean up a test's possessed statues and statues of this owner (without the gear check's complaint). */
    static void clearGear(GameTestHelper h, java.util.UUID owner) {
        var box = new AABB(h.absolutePos(new BlockPos(8, 1, 4))).inflate(96);
        for (var p : h.getLevel().getEntitiesOfClass(org.erisia.stasis.PossessedStatue.class, box, p -> p.owner().equals(owner))) p.revert(false, "test end");
        h.getLevel().getEntitiesOfClass(Statue.class, box, s -> s.owner().equals(owner)).forEach(Entity::discard);
    }

    static void remove(GameTestHelper h, ServerPlayer p) {
        h.getLevel().getServer().getPlayerList().remove(p);
    }

    /**
     * Each running test's players from survivalPlayer, removed when the test passes or fails (a listener on the test,
     * so also when a callback throws), so tests needn't call remove(h, p) at the end. Left in the level they piled up
     * across batches and steered later tests: a possessed mob chases the nearest player within 32 blocks, which could
     * be a leftover 21 blocks away (possessed_mob_stutters_and_lets_go). Players of tests running at the same time
     * still count for anything vanilla does near players: a monster over 128 blocks from the nearest one despawns in
     * its first tick, so a test's own monsters must be persistent. Baughn: the order of the tests must not matter.
     * (Server thread only.)
     */
    static final java.util.Map<GameTestHelper, List<ServerPlayer>> PLAYERS = new java.util.IdentityHashMap<>();

    static void removePlayers(GameTestHelper h) {
        var list = PLAYERS.remove(h);
        if (list == null) return;
        var players = h.getLevel().getServer().getPlayerList();
        for (var p : list) if (players.getPlayer(p.getUUID()) == p) players.remove(p);
    }

    static ItemEntity item(GameTestHelper h, Vec3 local) {
        Vec3 p = h.absoluteVec(local);
        ItemEntity e = new ItemEntity(h.getLevel(), p.x, p.y, p.z, new ItemStack(Items.STONE));
        e.setDeltaMovement(Vec3.ZERO);
        h.getLevel().addFreshEntity(e);
        return e;
    }

    static FurnaceBlockEntity furnace(GameTestHelper h, BlockPos local) {
        h.setBlock(local, Blocks.FURNACE);
        FurnaceBlockEntity f = (FurnaceBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(local));
        f.setItem(0, new ItemStack(Items.RAW_IRON, 4));
        f.setItem(1, new ItemStack(Items.COAL, 2));
        return f;
    }

    /**
     * Wait for the light engine (its own thread; the test server runs ticks without pause, so light can lag many ticks
     * behind) to finish what is queued for the test's chunk.
     */
    static net.minecraft.world.level.lighting.LayerLightEventListener settledLight(GameTestHelper h) {
        var engine = (net.minecraft.server.level.ThreadedLevelLightEngine) h.getLevel().getChunkSource().getLightEngine();
        BlockPos o = h.absolutePos(BlockPos.ZERO);
        for (int round = 0; round < 2; round++) {   // twice: a relight can queue more work
            var f = engine.waitForPendingTasks(o.getX() >> 4, o.getZ() >> 4);
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (!f.isDone() && System.nanoTime() < deadline) {
                engine.tryScheduleUpdate();
                Thread.onSpinWait();
            }
        }
        return h.getLevel().getLightEngine().getLayerListener(net.minecraft.world.level.LightLayer.BLOCK);
    }

    /** A field at a local position (cleaned up after the test). */
    /** A riftstone box x 9..13, y 1..4, z 1..5 (inside: x 10..12, y 2..3, z 2..4: 18 blocks), for the room machines. */
    static void riftstoneRoom(GameTestHelper h) {
        for (int x = 9; x <= 13; x++)
            for (int y = 1; y <= 4; y++)
                for (int z = 1; z <= 5; z++) {
                    boolean wall = x == 9 || x == 13 || y == 1 || y == 4 || z == 1 || z == 5;
                    h.setBlock(new BlockPos(x, y, z), wall ? org.erisia.stasis.StasisRegistry.RIFTSTONE.get().defaultBlockState() : Blocks.AIR.defaultBlockState());
                }
    }

    static Field field(GameTestHelper h, Checks c, Vec3 local, double r, double rate) {
        ServerLevel level = h.getLevel();
        Vec3 p = h.absoluteVec(local);
        Field f = FieldData.get(level).add(level, p.x, p.y, p.z, r, false, rate);
        c.cleanup.add(() -> FieldData.get(level).remove(level, f.id()));
        return f;
    }

    /** A slow field (r 3 at local 12.5, 2.5, 4.5) over the east end: (10..14, 1, 4) and (11..13, 1, 3..5) are inside. */
    static Field halfField(GameTestHelper h, Checks c, double rate) {
        return field(h, c, new Vec3(12.5, 2.5, 4.5), 3.0, rate);
    }

    /** A hopper on the floor under a chest of 64 cobblestone. */
    static net.minecraft.world.level.block.entity.HopperBlockEntity hopper(GameTestHelper h, BlockPos local) {
        h.setBlock(local.above(), Blocks.CHEST);
        ((net.minecraft.world.level.block.entity.ChestBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(local.above())))
            .setItem(0, new ItemStack(Items.COBBLESTONE, 64));
        h.setBlock(local, Blocks.HOPPER);
        return (net.minecraft.world.level.block.entity.HopperBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(local));
    }

    static int count(net.minecraft.world.Container c) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) n += c.getItem(i).getCount();
        return n;
    }

    static boolean pressed(GameTestHelper h, BlockPos local) {
        return h.getBlockState(local).getValue(net.minecraft.world.level.block.ButtonBlock.POWERED);
    }

    /** Random ticks the cacti got since the last call (age, 16 per block grown), and reset them. */
    static int cactusTicks(GameTestHelper h, List<BlockPos> spots) {
        int n = 0;
        for (BlockPos b : spots) {
            var st = h.getBlockState(b);
            if (!st.is(Blocks.CACTUS)) continue;
            n += st.getValue(net.minecraft.world.level.block.CactusBlock.AGE);
            for (int y = 1; y <= 2; y++) {
                var above = h.getBlockState(b.above(y));
                if (above.is(Blocks.CACTUS)) n += 16 + above.getValue(net.minecraft.world.level.block.CactusBlock.AGE);
                if (!above.isAir()) h.setBlock(b.above(y), Blocks.AIR);
            }
            h.setBlock(b, Blocks.CACTUS);
        }
        return n;
    }

    /** ServerPlayerGameMode's tick count (what mining progress is measured against). */
    static int gameTicks(ServerPlayer p) {
        return p.gameMode.gameTicks;
    }

    /** Collected checks; the test fails at the end listing every failed one. */
    /**
     * After an End rift test: the test End's flat ground (bedrock and three end stone) back under the main island's columns
     * and the rift's islands gone, so other tests in the End (the wall's) find it as it was.
     */
    static void restoreFlatEnd(ServerLevel end, java.util.Set<Long> islands) {
        int r = org.erisia.stasis.EndRiftPlan.ISLAND_RADIUS;
        for (long b : islands) end.setBlock(BlockPos.of(b), Blocks.AIR.defaultBlockState(), 2 | 16);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++) {
                if (x * x + z * z > r * r) continue;
                end.setBlock(p.set(x, 0, z), Blocks.BEDROCK.defaultBlockState(), 2 | 16);
                for (int y = 1; y < 4; y++) end.setBlock(p.set(x, y, z), Blocks.END_STONE.defaultBlockState(), 2 | 16);
            }
    }

    static final class Checks {
        final List<String> failures = new ArrayList<>();
        final List<Runnable> cleanup = new ArrayList<>();
        final String id;

        Checks(String id) {
            this.id = id;
        }

        void check(String what, boolean ok) {
            check(what, ok, "");
        }

        void check(String what, boolean ok, String detail) {
            String l = (ok ? "PASS " : "FAIL ") + what + (detail.isEmpty() ? "" : ": " + detail);
            StasisDelvers.LOG.info("[{}] {}", id, l);
            if (!ok) failures.add(l);
        }
    }

    /**
     * Empty blocks round every test structure. The test server lays every batch's structures out in one grid and
     * keeps the old ones, 5 blocks apart: a neighbour's torch lit this test's lantern (flames_dark_in_the_grey, an
     * isolated test, beside the last batch's), and the outcome hung on which tests ran beside it. 2 x 8 + 5 = 21
     * blocks is past a light's reach (15). Baughn: the order of the tests must not matter.
     */
    static final int PADDING = 8;

    static void run(GameTestHelper h, String id, Spec spec) {
        ServerLevel level = h.getLevel();
        // the padding's chunks stay loaded too (the server forces only the structure's; the runner releases every
        // forced chunk after the batch)
        var pb = h.getBoundsWithPadding();
        for (int cx = (int) Math.floor(pb.minX) >> 4; cx <= (int) Math.floor(pb.maxX) >> 4; cx++)
            for (int cz = (int) Math.floor(pb.minZ) >> 4; cz <= (int) Math.floor(pb.maxZ) >> 4; cz++) level.setChunkForced(cx, cz, true);
        // the padding is on every side, below too, and the server clears it all to air: fill the part under the
        // structure with stone again, so the test stands on ground (as without padding), not on a floating floor
        int floorY = (int) Math.floor(h.getBounds().minY);
        for (BlockPos q : BlockPos.betweenClosed((int) Math.floor(pb.minX), (int) Math.floor(pb.minY), (int) Math.floor(pb.minZ),
            (int) Math.ceil(pb.maxX) - 1, floorY - 1, (int) Math.ceil(pb.maxZ) - 1))
            level.setBlock(q, Blocks.STONE.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        // test areas are new chunks: no grace for them (new_chunk_grace grants its own)
        org.erisia.stasis.NewChunkGrace.testsStarted(level);
        // the stone floor (the structure template only gives the empty box)
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 8; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        Vec3 centre = h.absoluteVec(new Vec3(3.5, 2.5, 4.5));
        Checks c = new Checks(id);
        if (spec.field()) {
            Field field = FieldData.get(level).add(level, centre.x, centre.y, centre.z, R);
            c.cleanup.add(() -> FieldData.get(level).remove(level, field.id()));
        }
        // the mock players' connections aren't ticked by the server, so no PlayerTickEvent: drive their freezing here (not from
        // survivalPlayer: what runs at a tick must not schedule more, which breaks vanilla's walk over the schedule by chance)
        h.onEachTick(() -> {
            for (ServerPlayer p : PLAYERS.getOrDefault(h, List.of())) if (p.isAlive() && !p.isRemoved()) Freezing.tick(p);
        });
        Runnable check;
        try {
            check = spec.body().build(h, c);
        } catch (RuntimeException e) {
            c.cleanup.forEach(Runnable::run);
            h.fail(id + " build: " + e);
            return;
        }
        h.runAfterDelay(spec.ticks(), () -> {
            try {
                check.run();
            } catch (RuntimeException e) {
                c.check(id + " measure", false, e.toString());
            } finally {
                c.cleanup.forEach(Runnable::run);
            }
            if (c.failures.isEmpty()) h.succeed();
            else h.fail(String.join("\n", c.failures));
        });
    }

    public static void register(IEventBus modBus) {
        for (var e : CASES.entrySet()) FUNCTIONS.register(e.getKey(), () -> h -> run(h, e.getKey(), e.getValue()));
        FUNCTIONS.register(modBus);
        modBus.addListener(RegisterGameTestsEvent.class, StasisGameTests::registerTests);
    }

    static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> env = event.registerEnvironment(
            Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "default"), new TestEnvironmentDefinition.AllOf(List.of()));
        // -PstasisShard=1/3: every third test only, so the suite can run in parts side by side
        String[] shard = System.getProperty("stasisdelvers.testShard", "1/1").split("/");
        int part = Integer.parseInt(shard[0]), parts = Integer.parseInt(shard[1]), nth = 0;
        if (part < 1 || part > parts) throw new IllegalArgumentException("no part " + part + " of " + parts);
        for (var e : CASES.entrySet()) {
            if (nth++ % parts != part - 1) continue;
            Identifier id = Identifier.fromNamespaceAndPath(StasisDelvers.MODID, e.getKey());
            // a test environment of its own puts an isolated test in a batch of its own
            Holder<TestEnvironmentDefinition<?>> testEnv = !e.getValue().isolated() ? env : event.registerEnvironment(
                Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "alone_" + e.getKey()), new TestEnvironmentDefinition.AllOf(List.of()));
            ResourceKey<Consumer<GameTestHelper>> fn = ResourceKey.create(Registries.TEST_FUNCTION, id);
            event.registerTest(id, new FunctionGameTestInstance(fn, new TestData<>(testEnv, net.minecraft.world.level.Level.OVERWORLD,
                Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "floor_16x6x8"), e.getValue().ticks() + 40, 0, true,
                net.minecraft.world.level.block.Rotation.NONE, false, 1, 1, false, PADDING)));
        }
    }
}
