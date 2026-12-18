package com.judiraal.yammo.mods.minecraft;

import com.judiraal.yammo.Yammo;
import com.judiraal.yammo.YammoConfig;
import com.judiraal.yammo.util.CacheFiles;
import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.schemas.Schema;
import com.mojang.serialization.Dynamic;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Owned by one structure manager. Minecraft still selects the source, loads the template
 * and owns the mutable repository. Cache only the underlying DFU step, inside mod hooks
 * on DataFixTypes. Cached values are deserialized anew for every caller.
 */
@EventBusSubscriber(modid = Yammo.MOD_ID)
public final class StructureTemplateCache implements DataFixer {
    public interface Access {
        StructureTemplateCache yammo$cache();
        Optional<StructureTemplate> yammo$tryLoad(ResourceLocation id);
    }

    private final DataFixer delegate;
    private final StructureStorage storage;
    private final AtomicBoolean requested = new AtomicBoolean();
    private final AtomicBoolean warned = new AtomicBoolean();
    private volatile boolean closed;
    private ThreadPoolExecutor writer;
    // The following scan state belongs exclusively to the server thread.
    private Iterator<ResourceLocation> remaining;
    private int total;
    private int count;
    private boolean complete;

    public StructureTemplateCache(DataFixer delegate) {
        this(delegate, new StructureStorage(FMLPaths.GAMEDIR.get().resolve("cache/structures/v2").resolve(modFingerprint())));
    }

    StructureTemplateCache(DataFixer delegate, StructureStorage storage) {
        this.delegate = delegate;
        this.storage = storage;
    }

    private static String modFingerprint() {
        String versions = ModList.get().getMods().stream()
                .map(m -> m.getModId() + "=" + m.getVersion())
                .collect(Collectors.joining("\n"));
        return HexFormat.of().formatHex(CacheFiles.sha256().digest(versions.getBytes(StandardCharsets.UTF_8)));
    }

    @Override public Schema getSchema(int key) {
        return delegate.getSchema(key);
    }

    @Override
    public <T> Dynamic<T> update(DSL.TypeReference type, Dynamic<T> input, int version, int target) {
        if (closed || type != References.STRUCTURE || version >= target ||
                input.getOps() != NbtOps.INSTANCE || !(input.getValue() instanceof CompoundTag tag)) {
            return delegate.update(type, input, version, target);
        }
        Path key;
        try {
            key = StructureStorage.eligible(tag) ? storage.key(tag, version, target) : null;
            CompoundTag hit = key == null ? null : storage.read(key);
            if (hit != null) {
                // Ops identity above ensures T is Tag.
                @SuppressWarnings("unchecked") T value = (T)hit;
                return new Dynamic<>(input.getOps(), value);
            }
        } catch (IOException | RuntimeException e) {
            warn(e);
            return delegate.update(type, input, version, target);
        }

        // Do not swallow or retry a migration error.
        var converted = delegate.update(type, input, version, target);
        if (key != null && !closed && converted.getValue() instanceof CompoundTag data) {
            try {
                if (StructureStorage.eligible(data)) {
                    requested.set(true);
                    if (YammoConfig.options().async()) enqueue(key, data);
                    else store(key, data);
                }
            } catch (RuntimeException e) {
                warn(e);
            }
        }
        return converted;
    }

    private void store(Path key, CompoundTag data) {
        try {
            storage.write(key, data);
        } catch (IOException | RuntimeException e) {
            warn(e);
        }
    }

    private void warn(Exception e) {
        if (warned.compareAndSet(false, true)) Yammo.LOGGER.warn("YAMO structure cache unavailable, using normal conversion", e);
    }

    private synchronized void enqueue(Path key, CompoundTag value) {
        if (closed) return;
        if (writer == null) {
            writer = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS, new ArrayBlockingQueue<>(4),
                    Thread.ofPlatform().daemon().name("YAMO structure writer").factory());
        }
        // Under pressure skip optional writes. Never share mutable NBT with the caller.
        if (writer.getQueue().remainingCapacity() > 0) {
            CompoundTag snapshot = value.copy();
            writer.execute(() -> store(key, snapshot));
        }
    }

    public synchronized void close() {
        closed = true;
        remaining = null;
        if (writer != null) {
            writer.shutdownNow();
            try {
                if (!writer.awaitTermination(1, TimeUnit.SECONDS)) {
                    Yammo.LOGGER.warn("YAMO structure writer is still finishing a cache file");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            writer = null;
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        if (event.getServer().getStructureManager() instanceof Access access) {
            var cache = access.yammo$cache();
            if (cache != null) cache.close();
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (!YammoConfig.options().structures() || server.getTickCount() < 300 ||
                (server.getTickCount() & 1) != 0 || !event.hasTime()) return;
        var manager = server.getStructureManager();
        if (manager instanceof Access access) {
            var cache = access.yammo$cache();
            if (cache != null) cache.scan(event, manager, access);
        }
    }

    private void scan(ServerTickEvent.Post event, StructureTemplateManager manager, Access access) {
        if (closed || complete || !requested.get()) return;
        var server = event.getServer();
        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory();
        if (used > runtime.maxMemory() * 0.85 || server.getAverageTickTimeNanos() > 45_000_000L) return;
        if (remaining == null) {
            try (var ids = manager.listTemplates()) {
                var locations = ids.toList();
                total = locations.size();
                remaining = locations.iterator();
            } catch (RuntimeException e) {
                complete = true;
                warn(e);
                return;
            }
            report(server, "Checking " + total + " structure templates for older data");
            return;
        }
        long start = System.nanoTime();
        for (int i = 0; i < 8 && remaining.hasNext() && event.hasTime() && System.nanoTime() - start < 2_000_000L; i++) {
            var id = remaining.next();
            count++;
            try {
                access.yammo$tryLoad(id);
            } catch (RuntimeException e) {
                warn(e);
            }
        }
        if (!remaining.hasNext()) {
            complete = true;
            remaining = null;
            report(server, "Finished checking " + count + " structure templates");
        } else if (server.getTickCount() % 600 == 0) {
            report(server, "Checked " + count + " of " + total + " structure templates");
        }
    }

    private static void report(MinecraftServer server, String message) {
        Yammo.LOGGER.info("YAMO: {}", message);
        if (server.isSingleplayer() && YammoConfig.options().display()) {
            server.getPlayerList().getPlayers().stream().filter(p -> server.isSingleplayerOwner(p.getGameProfile()))
                    .forEach(p -> p.sendSystemMessage(Component.literal("YAMO: " + message)));
        }
    }
}
