package com.judiraal.yammo.mods;

import com.electronwill.nightconfig.toml.TomlParser;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Read-only snapshot before Minecraft's static DFU bootstrap. NeoForge owns file creation and correction. */
public record StartupOptions(boolean lazyDFU, boolean offloadJars, boolean deduplicateZipIndexes) {
    public static final StartupOptions DEFAULTS = new StartupOptions(true, true, true);
    private static final StartupOptions DISABLED = new StartupOptions(false, false, false);

    private static class Holder {
        static final StartupOptions VALUE = load(FMLPaths.CONFIGDIR.get().resolve("yammo-common.toml"));
    }

    public static StartupOptions current() {
        return Holder.VALUE;
    }

    // Structurize needs the concrete DataFixerUpper for its startup schema check.
    // It immediately requests the latest schema, so deferral has no lasting benefit there.
    public boolean deferDfu(boolean structurizePresent) {
        return lazyDFU && !structurizePresent;
    }

    public static StartupOptions load(Path path) {
        try {
            if (Files.notExists(path)) return DEFAULTS;
            try (var reader = Files.newBufferedReader(path)) {
                var config = new TomlParser().parse(reader);
                return new StartupOptions(config.getOrElse("lazyDFU", DEFAULTS.lazyDFU),
                        config.getOrElse("offloadJars", DEFAULTS.offloadJars),
                        config.getOrElse("deduplicateZipIndexes", DEFAULTS.deduplicateZipIndexes));
            }
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().warn("YAMO cannot read {}. Skipping startup optimizations this run ({})", path, e.toString());
            return DISABLED;
        }
    }
}
