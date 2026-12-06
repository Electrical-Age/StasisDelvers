package org.erisia.stasis;

import java.util.List;

/** The fields of the level the client is in, as last sent by the server (StasisNet.Fields). */
public final class ClientFields {
    private ClientFields() {
    }

    private static volatile List<Field> fields = List.of();
    private static volatile int deepSeed;

    public static int deepSeed() {
        return deepSeed;
    }

    static void deepSeed(int s) {
        deepSeed = s;
    }

    /** Is the point inside a (sphere) field's shield? (Weather stays out: WeatherEffectRendererMixin, ClientLevelMixin.) */
    public static boolean underShield(double x, double y, double z) {
        for (Field f : fields()) if (!f.column() && f.containsPoint(x, y, z)) return true;
        return false;
    }

    /**
     * Where weather falling towards (x, y, z) meets the shields over it: just above the top of every sphere field
     * holding the point (nested or overlapping ones too), or y itself outside them. The rain heard under a shield is
     * the rain there (ClientLevelMixin).
     */
    public static double aboveShields(double x, double y, double z) {
        return aboveShields(fields(), x, y, z);
    }

    static double aboveShields(List<Field> fs, double x, double y, double z) {
        for (int i = 0; i < 8; i++) {
            double top = Double.NEGATIVE_INFINITY;
            for (Field f : fs) {
                if (f.column() || !f.containsPoint(x, y, z)) continue;
                double t = f.shieldTop(x, z);
                top = Math.max(top, Double.isNaN(t) ? y : t);   // (NaN: on the rim, within rounding)
            }
            if (top == Double.NEGATIVE_INFINITY) break;
            y = Math.max(y, top) + 0.5;
        }
        return y;
    }

    public static List<Field> fields() {
        return fields;
    }

    /** Client code to tell when the fields change (old, now): chunk meshing re-meshes for frozen textures (StasisClient). */
    public static volatile java.util.function.BiConsumer<List<Field>, List<Field>> onChange = (a, b) -> {
    };

    /** Fields bound to an entity (field id -> entity network id), as last sent (FieldData.bound). */
    private static volatile java.util.Map<Integer, Integer> bound = java.util.Map.of();

    static void bind(List<Integer> fieldIds, List<Integer> entityIds) {
        java.util.Map<Integer, Integer> m = new java.util.HashMap<>();
        for (int i = 0; i < Math.min(fieldIds.size(), entityIds.size()); i++) m.put(fieldIds.get(i), entityIds.get(i));
        java.util.Map<Integer, Integer> was = bound;
        bound = m;
        // meshing leaves bound fields out (isBound): a field bound or let go where it stands is re-meshed once
        List<Field> turned = new java.util.ArrayList<>();
        for (Field f : fields) if (was.containsKey(f.id()) != m.containsKey(f.id())) turned.add(f);
        if (!turned.isEmpty()) onChange.accept(List.of(), turned);
    }

    /**
     * Is the field bound to an entity (a quern vehicle's: it moves)? Chunk meshing leaves these out (FrozenSprites;
     * λ-Nero: re-meshing the water round a moving Quern Boat each second flickered). Any thread.
     */
    public static boolean isBound(int fieldId) {
        return bound.containsKey(fieldId);
    }

    /** The fields as they stand now after the last follow(): those the flames were last relit for (Flames). */
    private static List<Field> meshed = List.of();
    private static long followTicks;
    /** Client ticks between flame relights for bound fields that moved (a moving quern vehicle). */
    public static final int FOLLOW_MESH_EVERY = 4;

    /**
     * Each client tick (StasisClient): move each bound field to its entity, where this client has it, so the rule
     * (stilled water, frozen blocks) follows a quern boat or cart on this side with no lag. The list is swapped whole
     * (meshing threads read it without a lock). Flames are relit every FOLLOW_MESH_EVERY ticks for what moved; chunk
     * meshing doesn't follow (isBound).
     */
    public static void follow(net.minecraft.world.level.Level level) {
        java.util.Map<Integer, Integer> b = bound;
        if (b.isEmpty() || level == null) return;
        List<Field> cur = fields;
        List<Field> next = null;
        for (int i = 0; i < cur.size(); i++) {
            Field f = cur.get(i);
            Integer eid = b.get(f.id());
            if (eid == null) continue;
            var e = level.getEntity(eid);
            if (e == null) continue;
            if (e.getX() == f.x() && e.getY() == f.y() && e.getZ() == f.z()) continue;
            if (next == null) next = new java.util.ArrayList<>(cur);
            next.set(i, f.withCentre(e.getX(), e.getY(), e.getZ()));
        }
        followTicks++;
        if (next != null) {
            fields = List.copyOf(next);
            Stasis.invalidate(level);
        }
        if (followTicks % FOLLOW_MESH_EVERY == 0 && meshed != fields) {
            List<Field> old = meshed;
            meshed = fields;
            Flames.fieldsChanged(level, old, meshed);
        }
    }

    static void set(List<Field> f, net.minecraft.world.level.Level level) {
        boolean newLevel = Flames.clientLevel(level);
        List<Field> old = newLevel ? List.of() : fields;
        fields = List.copyOf(f);
        if (level != null) {
            Stasis.invalidate(level);
            Flames.fieldsChanged(level, old, fields);
            onChange.accept(old, fields);
            meshed = fields;
        }
    }
}
