package org.erisia.stasis.client.profile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.neoforged.fml.ModList;
import org.erisia.stasis.Stasis;
import org.erisia.stasis.StasisDelvers;
import org.erisia.stasis.client.StasisPost;
import org.erisia.stasis.client.StasisReport;
import org.erisia.stasis.client.report.ClientCollector;
import org.erisia.stasis.client.report.ReportConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The profile's system section (docs/gpu-profile.md): the GPU as renderpearl reports it (and GL's uniform limits), the
 * window, the video options, Distant Horizons and Iris, the machine, every mod's id and version, the Stasis client config,
 * where the player is and what the post shader loops over there. Each part is caught on its own (an error lands in the
 * part and in errors, as in the bug report). Render thread.
 */
final class SystemInfo {
    private SystemInfo() {
    }

    static JsonObject collect(Minecraft mc, List<String> errors) {
        JsonObject o = new JsonObject();
        part(o, errors, "device", SystemInfo::device);
        part(o, errors, "gl", SystemInfo::gl);
        part(o, errors, "window", () -> window(mc));
        part(o, errors, "client", () -> ClientCollector.client(mc));
        part(o, errors, "options", () -> options(mc));
        part(o, errors, "dh", SystemInfo::dh);
        part(o, errors, "iris", SystemInfo::iris);
        part(o, errors, "machine", SystemInfo::machine);
        part(o, errors, "mods", SystemInfo::mods);
        part(o, errors, "stasis", () -> stasis(mc));
        return o;
    }

    static void part(JsonObject o, List<String> errors, String name, Supplier<JsonElement> s) {
        try {
            o.add(name, s.get());
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.warn("GPU profile: system part {} failed", name, t);
            errors.add("system." + name + ": " + t);
            JsonObject e = new JsonObject();
            e.addProperty("error", t.toString());
            o.add(name, e);
        }
    }

    /** renderpearl's DeviceInfo, every field (records: their components by reflection, so new fields come along). */
    static JsonElement device() {
        var di = RenderSystem.getDevice().getDeviceInfo();
        JsonObject o = new JsonObject();
        o.addProperty("name", di.name());
        o.addProperty("vendor", di.vendorName());
        o.addProperty("driver", di.driverInfo());
        o.addProperty("backend", di.backendName());
        o.addProperty("z_zero_to_one", di.isZZeroToOne());
        o.addProperty("timestamp_period_ns", di.timestampPeriod());
        o.addProperty("type", String.valueOf(di.type()));
        o.add("limits", record(di.limits()));
        o.add("features", record(di.features()));
        o.add("hints", record(di.hintsAndWorkarounds()));
        JsonArray ext = new JsonArray();
        if (di.underlyingExtensions() != null) di.underlyingExtensions().stream().sorted().forEach(ext::add);
        o.add("extensions", ext);
        return o;
    }

    static JsonObject record(Record r) {
        JsonObject o = new JsonObject();
        if (r == null) return o;
        for (var c : r.getClass().getRecordComponents()) {
            try {
                Object v = c.getAccessor().invoke(r);
                if (v instanceof Number n) o.addProperty(c.getName(), n);
                else if (v instanceof Boolean b) o.addProperty(c.getName(), b);
                else o.addProperty(c.getName(), String.valueOf(v));
            } catch (ReflectiveOperationException | RuntimeException e) {
                o.addProperty(c.getName(), "error: " + e);
            }
        }
        return o;
    }

    /**
     * On OpenGL: the uniform block limits (the StasisData block is 20 KB; GL only promises 16 KB) and the GLSL version.
     * Not asked on Vulkan (the GL calls would have no context).
     */
    static JsonElement gl() {
        JsonObject o = new JsonObject();
        String backend = RenderSystem.getDevice().getDeviceInfo().backendName();
        if (backend == null || !backend.toLowerCase(java.util.Locale.ROOT).contains("gl")) {
            o.addProperty("skipped", "backend " + backend);
            return o;
        }
        o.addProperty("max_uniform_block_size", org.lwjgl.opengl.GL11C.glGetInteger(org.lwjgl.opengl.GL31C.GL_MAX_UNIFORM_BLOCK_SIZE));
        o.addProperty("max_fragment_uniform_components", org.lwjgl.opengl.GL11C.glGetInteger(org.lwjgl.opengl.GL20C.GL_MAX_FRAGMENT_UNIFORM_COMPONENTS));
        o.addProperty("max_fragment_uniform_blocks", org.lwjgl.opengl.GL11C.glGetInteger(org.lwjgl.opengl.GL31C.GL_MAX_FRAGMENT_UNIFORM_BLOCKS));
        o.addProperty("glsl", org.lwjgl.opengl.GL11C.glGetString(org.lwjgl.opengl.GL20C.GL_SHADING_LANGUAGE_VERSION));
        o.addProperty("version", org.lwjgl.opengl.GL11C.glGetString(org.lwjgl.opengl.GL11C.GL_VERSION));
        return o;
    }

    static JsonElement window(Minecraft mc) {
        var w = mc.getWindow();
        JsonObject o = new JsonObject();
        o.addProperty("framebuffer_width", w.getWidth());
        o.addProperty("framebuffer_height", w.getHeight());
        o.addProperty("gui_scale", w.getGuiScale());
        o.addProperty("fullscreen", mc.options.fullscreen().get());
        o.addProperty("focused", mc.isWindowActive());
        o.addProperty("fps_limit_effective", mc.getFramerateLimitTracker().getFramerateLimit());
        return o;
    }

    /**
     * The options that change what or how much is drawn (Options' video settings, 26.3), by name. An allow-list, not
     * every OptionInstance (review of 040b9f6): the rest (the sound device's name, chat, controls, accessibility) say
     * nothing about the GPU and needn't leave the player's machine. A new video option needs adding here.
     */
    static Map<String, OptionInstance<?>> videoOptions(Options o) {
        Map<String, OptionInstance<?>> m = new LinkedHashMap<>();
        m.put("renderDistance", o.renderDistance());
        m.put("simulationDistance", o.simulationDistance());
        m.put("entityDistanceScaling", o.entityDistanceScaling());
        m.put("framerateLimit", o.framerateLimit());
        m.put("enableVsync", o.enableVsync());
        m.put("inactivityFpsLimit", o.inactivityFpsLimit());
        m.put("preferredGraphicsBackend", o.preferredGraphicsBackend());
        m.put("graphicsPreset", o.graphicsPreset());
        m.put("cloudStatus", o.cloudStatus());
        m.put("cloudRange", o.cloudRange());
        m.put("weatherRadius", o.weatherRadius());
        m.put("cutoutLeaves", o.cutoutLeaves());
        m.put("vignette", o.vignette());
        m.put("improvedTransparency", o.improvedTransparency());
        m.put("ambientOcclusion", o.ambientOcclusion());
        m.put("chunkSectionFadeInTime", o.chunkSectionFadeInTime());
        m.put("prioritizeChunkUpdates", o.prioritizeChunkUpdates());
        m.put("biomeBlendRadius", o.biomeBlendRadius());
        m.put("mipmapLevels", o.mipmapLevels());
        m.put("maxAnisotropyBit", o.maxAnisotropyBit());
        m.put("textureFiltering", o.textureFiltering());
        m.put("entityShadows", o.entityShadows());
        m.put("particles", o.particles());
        m.put("fullscreen", o.fullscreen());
        m.put("exclusiveFullscreen", o.exclusiveFullscreen());
        m.put("guiScale", o.guiScale());
        m.put("fov", o.fov());
        m.put("gamma", o.gamma());
        m.put("bobView", o.bobView());
        m.put("screenEffectScale", o.screenEffectScale());
        m.put("fovEffectScale", o.fovEffectScale());
        m.put("darknessEffectScale", o.darknessEffectScale());
        m.put("hideLightningFlash", o.hideLightningFlash());
        m.put("glintSpeed", o.glintSpeed());
        m.put("glintStrength", o.glintStrength());
        m.put("menuBackgroundBlurriness", o.menuBackgroundBlurriness());
        return m;
    }

    static JsonElement options(Minecraft mc) {
        JsonObject o = new JsonObject();
        for (var e : videoOptions(mc.options).entrySet()) {
            try {
                Object v = e.getValue().get();
                if (v instanceof Number n) o.addProperty(e.getKey(), n);
                else if (v instanceof Boolean b) o.addProperty(e.getKey(), b);
                else o.addProperty(e.getKey(), String.valueOf(v));
            } catch (RuntimeException ex) {
                o.addProperty(e.getKey(), "error: " + ex);
            }
        }
        o.addProperty("effective_render_distance", mc.options.getEffectiveRenderDistance());
        return o;
    }

    static JsonElement dh() {
        JsonObject o = new JsonObject();
        boolean present = ModList.get().isLoaded("distanthorizons");
        o.addProperty("present", present);
        if (present) {
            o.addProperty("render_distance_blocks", ReportConfig.dhRange());
            Integer drew = StasisPost.slotCounts().get("dh");
            o.addProperty("drawing", drew != null && drew > 0);
        }
        return o;
    }

    static JsonElement iris() {
        JsonObject o = new JsonObject();
        o.addProperty("present", ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus"));
        o.addProperty("shaderpack_in_use", StasisReport.shaderPackInUse());
        return o;
    }

    static JsonElement machine() {
        JsonObject o = new JsonObject();
        o.addProperty("os", System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch"));
        o.addProperty("cpu", cpuName());
        o.addProperty("cores", Runtime.getRuntime().availableProcessors());
        try {
            var os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) o.addProperty("ram_MB", sun.getTotalMemorySize() >> 20);
        } catch (RuntimeException | LinkageError e) {
            o.addProperty("ram_MB", "error: " + e);
        }
        o.addProperty("java", System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ", " + System.getProperty("java.vm.name") + ")");
        Runtime rt = Runtime.getRuntime();
        o.addProperty("heap_max_MB", rt.maxMemory() >> 20);
        o.addProperty("heap_total_MB", rt.totalMemory() >> 20);
        o.addProperty("heap_free_MB", rt.freeMemory() >> 20);
        return o;
    }

    /** The CPU's name where the OS says it cheaply: /proc/cpuinfo (Linux), PROCESSOR_IDENTIFIER (Windows); else null. */
    static String cpuName() {
        try {
            Path p = Path.of("/proc/cpuinfo");
            if (Files.isReadable(p))
                try (var lines = Files.lines(p)) {
                    var m = lines.filter(l -> l.startsWith("model name")).findFirst();
                    if (m.isPresent()) return m.get().substring(m.get().indexOf(':') + 1).strip();
                }
        } catch (Exception e) {
            // (fall through)
        }
        String w = System.getenv("PROCESSOR_IDENTIFIER");
        return w != null ? w : System.getProperty("os.arch");
    }

    /** Every loaded mod: id and version (Baughn: a non-Stasis cause, like a mod update the same day, must be visible). */
    static JsonElement mods() {
        JsonArray out = new JsonArray();
        for (JsonElement e : ClientCollector.mods()) {
            JsonObject m = e.getAsJsonObject(), o = new JsonObject();
            o.add("id", m.get("id"));
            o.add("version", m.get("version"));
            out.add(o);
        }
        return out;
    }

    static JsonElement stasis(Minecraft mc) {
        JsonObject o = new JsonObject();
        o.addProperty("data_path_config", ReportConfig.postDataTexture() ? "texture" : "ubo");
        o.addProperty("data_path", StasisPost.dataPath().name().toLowerCase(java.util.Locale.ROOT));
        o.addProperty("chain_requested", StasisPost.activePath());
        o.addProperty("include_post_data", ReportConfig.includePostData());
        o.addProperty("rift_range", ReportConfig.riftRange());
        if (mc.level != null) {
            o.addProperty("dimension", mc.level.dimension().identifier().toString());
            o.addProperty("time_stops_here", Stasis.stops(mc.level));
        }
        o.addProperty("effect_on", StasisPost.effectOn());
        JsonObject slots = new JsonObject();
        StasisPost.slotCounts().forEach(slots::addProperty);
        o.add("slot_counts", slots);
        return o;
    }
}
