package org.erisia.stasis.client.report;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client config (stasisdelvers-client.toml): bug reports, how far rifts are drawn, and how the stasis effect gets its
 *  data. Read when used; defaults until the file is loaded. */
public final class ReportConfig {
    private ReportConfig() {
    }

    public static final ModConfigSpec SPEC;
    static final ModConfigSpec.BooleanValue INCLUDE_CHAT;
    static final ModConfigSpec.BooleanValue CHAT_SYSTEM_ONLY;
    static final ModConfigSpec.BooleanValue INCLUDE_POST_DATA;
    static final ModConfigSpec.IntValue DISTANT_RIFTS;
    static final ModConfigSpec.ConfigValue<String> POST_DATA_PATH;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("bugReport");
        INCLUDE_CHAT = b.comment("Bug reports (F7) include the last 50 chat lines, and the game log keeps its chat lines. They can hold",
                "other players' messages, whispers too. Off: no chat anywhere in the report.")
            .define("includeChat", true);
        CHAT_SYSTEM_ONLY = b.comment("With includeChat: only system lines (server and client messages), no player chat. The game log's chat",
                "lines are left out then (the log can't tell system lines from player chat).")
            .define("chatSystemOnly", false);
        INCLUDE_POST_DATA = b.comment("Bug reports include a summary of the stasis effect's per-frame data (small).")
            .define("includePostData", true);
        b.pop();
        b.push("view");
        DISTANT_RIFTS = b.comment("The furthest (blocks) rifts are drawn: they show as far as terrain does (the render distance, or",
                "Distant Horizons' if installed), at least 200 and at most this. Lower it on a weak machine.")
            .defineInRange("distantRifts", 500, 0, 500);
        // (StasisPost.DataPath: the GPU profile for Isaarlk's old GPU, 2026-12-14)
        POST_DATA_PATH = b.comment("How the stasis effect gets its per-frame data: \"ubo\" (a uniform block, the default: fastest on",
                "most GPUs) or \"texture\" (a data texture, as before December 2026: may be faster on old GPUs).")
            .define("postDataPath", "ubo", ReportConfig::validDataPath);
        b.pop();
        SPEC = b.build();
    }

    /**
     * "ubo" or "texture". Null-safe: correcting a missing key validates null, and defineInList's List.of(...).contains
     * throws on null, which crashed every client at config load (AdventurAgent, 2026-12-15).
     */
    static boolean validDataPath(Object v) {
        return "ubo".equals(v) || "texture".equals(v);
    }

    static boolean includeChat() {
        return get(INCLUDE_CHAT, true);
    }

    static boolean chatSystemOnly() {
        return get(CHAT_SYSTEM_ONLY, false);
    }

    public static boolean includePostData() {
        return get(INCLUDE_POST_DATA, true);
    }

    /** How far rifts are drawn (blocks): the config with Distant Horizons (Baughn: they vanished at the vanilla fog line
     *  over DH's terrain), 200 without it. */
    public static int riftRange() {
        // Baughn: rifts are visible where terrain is, at most 500 blocks: Distant Horizons' terrain distance if it's
        // installed, else the render distance; never under 200 (the sky's rifts before), and the config may lower the cap
        int cap;
        try {
            cap = SPEC.isLoaded() ? DISTANT_RIFTS.get() : 500;
        } catch (RuntimeException e) {
            cap = 500;
        }
        int terrain = net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance() * 16;
        if (net.neoforged.fml.ModList.get().isLoaded("distanthorizons")) {
            int dh = dhRange();
            if (dh > 0) terrain = Math.max(terrain, dh);
        }
        return Math.max(200, Math.min(cap, terrain));
    }

    /** postDataPath is "texture" (StasisPost.dataPath; "ubo", the default, until the file is loaded). */
    public static boolean postDataTexture() {
        try {
            return SPEC.isLoaded() && "texture".equals(POST_DATA_PATH.get());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static long dhAsked;
    private static int dhBlocks = -1;

    /** Distant Horizons' LOD render distance in blocks (its API, by reflection: no build dependency), -1 if unknown;
     *  asked once a second. */
    public static int dhRange() {
        long now = System.currentTimeMillis();
        if (now - dhAsked < 1000) return dhBlocks;
        dhAsked = now;
        try {
            Class<?> delayed = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed");
            Object configs = delayed.getField("configs").get(null);
            if (configs == null) return dhBlocks = -1;
            Object graphics = configs.getClass().getMethod("graphics").invoke(configs);
            Object dist = graphics.getClass().getMethod("chunkRenderDistance").invoke(graphics);
            Object v = dist.getClass().getMethod("getValue").invoke(dist);
            int was = dhBlocks;
            dhBlocks = v instanceof Number n ? n.intValue() * 16 : -1;
            if (dhBlocks != was) org.erisia.stasis.StasisDelvers.LOG.info("Distant Horizons draws terrain to {} blocks ({}): rifts to {}", dhBlocks, v,
                Math.min(SPEC.isLoaded() ? DISTANT_RIFTS.get() : 500, dhBlocks));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            dhBlocks = -1;
        }
        return dhBlocks;
    }

    private static boolean get(ModConfigSpec.BooleanValue v, boolean def) {
        try {
            return SPEC.isLoaded() ? v.get() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }
}
