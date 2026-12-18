package com.judiraal.yammo;

import com.judiraal.yammo.mods.StartupOptions;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;
import java.util.Set;

public final class YammoConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.BooleanValue LAZY = startup("lazyDFU", "Defer DFU until needed. Structurize requires Minecraft to build DFU at startup.", StartupOptions.DEFAULTS.lazyDFU());
    private static final ModConfigSpec.BooleanValue JARS = startup("offloadJars", "Move supported in-memory nested jars to disk.", StartupOptions.DEFAULTS.offloadJars());
    private static final ModConfigSpec.BooleanValue ZIP = startup("deduplicateZipIndexes", "Share identical ZIP central directories.", StartupOptions.DEFAULTS.deduplicateZipIndexes());
    private static final ModConfigSpec.BooleanValue STRUCTURES = BUILDER.comment("Cache older structure conversions when lazyDFU is enabled, including with Structurize.")
            .define("autoStructureUpgrade", true);
    private static final ModConfigSpec.BooleanValue ASYNC = BUILDER.comment("Offload scan compression and disk writes. World access stays on the server thread.")
            .define("asyncStructureUpgrade", false);
    private static final ModConfigSpec.BooleanValue DISPLAY = BUILDER.comment("Show structure scan progress in singleplayer.")
            .define("displayStructureUpgradeMessage", true);
    private static final ModConfigSpec.BooleanValue FIXES = BUILDER.comment("Master switch for optional Curios and Iron's Spells optimizations.")
            .define("fixMemoryIssues", true);
    private static final ModConfigSpec.BooleanValue CURIOS = BUILDER.define("optimizeCuriosLookup", true);
    private static final ModConfigSpec.BooleanValue RING = BUILDER.define("optimizeInvisibilityRing", true);
    private static final ModConfigSpec.ConfigValue<List<? extends String>> FILTER = BUILDER
            .comment("Namespaces to omit from function tags and scheduled function callbacks. Empty keeps everything.")
            .defineListAllowEmpty("removeFunctionDatapacks", List.of(), () -> "", value -> value instanceof String);
    static final ModConfigSpec SPEC = BUILDER.build();

    private static ModConfigSpec.BooleanValue startup(String name, String description, boolean defaultValue) {
        return BUILDER.comment(description + " Requires restart.").gameRestart().define(name, defaultValue);
    }

    /** Early callbacks see inert behavior. Reload publishes a complete immutable set of options. */
    public record Options(boolean structures, boolean async, boolean display, boolean curios, boolean ring, Set<String> namespaces) {}
    private static volatile Options options = new Options(false, false, false, false, false, Set.of());

    public static Options options() {
        return options;
    }

    static void configure(ModConfigEvent event) {
        if (event.getConfig().getSpec() != SPEC || event instanceof ModConfigEvent.Unloading) return;
        var startup = StartupOptions.current();
        boolean fixes = FIXES.get();
        options = new Options(STRUCTURES.get() && startup.lazyDFU(), ASYNC.get(), DISPLAY.get(),
                fixes && CURIOS.get(), fixes && RING.get(), Set.copyOf(FILTER.get()));
        boolean deferred = startup.deferDfu(ModList.get().isLoaded("structurize"));
        String mode = deferred ? "deferred" : startup.lazyDFU() ? "Minecraft (Structurize)" : "Minecraft";
        Yammo.LOGGER.info("YAMO DFU={}, structure cache={}, async writes={}, Curios={}, ring={}, filtered namespaces={}",
                mode, options.structures(), options.async(), options.curios(), options.ring(), options.namespaces());
        if (!startup.equals(new StartupOptions(LAZY.get(), JARS.get(), ZIP.get()))) {
            Yammo.LOGGER.info("YAMO startup options differ from the loaded configuration. Restart to apply changes.");
        }
    }
}
