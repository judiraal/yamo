package com.judiraal.yammo.mods.minecraft;

import com.judiraal.yammo.mods.StartupOptions;
import com.mojang.datafixers.*;
import com.mojang.datafixers.schemas.Schema;
import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.util.datafix.schemas.NamespacedSchema;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ContractTests {
    public static void main(String[] args) throws Throwable {
        SharedConstants.tryDetectVersion();
        Path root = Files.createTempDirectory("yammo-contracts-");
        try {
            options(root.resolve("yammo-common.toml"));
            lazy();
            structures(root.resolve("structures"));
            jars(root.resolve("mods"));
            System.out.println("YAMO contract checks passed");
        } finally {
            try (var files = Files.walk(root)) {
                for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }

    private static void options(Path file) throws IOException {
        var defaults = StartupOptions.load(file);
        check(defaults.equals(StartupOptions.DEFAULTS), "fresh config");
        check(defaults.deferDfu(false), "ordinary startup defers DFU");
        check(!defaults.deferDfu(true) && defaults.lazyDFU(), "Structurize keeps concrete DFU and permits structure caching");
        check(Files.notExists(file), "bootstrap must not write a config");
        Files.writeString(file, "lazyDFU = false # legacy opt-out\nautoStructureUpgrade = true\nremoveFunctionDatapacks = []");
        var disabled = StartupOptions.load(file);
        check(disabled.equals(new StartupOptions(false, true, true)), "legacy config");
        check(!disabled.deferDfu(false) && !disabled.deferDfu(true), "explicit opt-out in both environments");
        Files.writeString(file, "lazyDFU = true\noffloadJars = false\ndeduplicateZipIndexes = false");
        check(StartupOptions.load(file).equals(new StartupOptions(true, false, false)), "independent jar switches");
        Files.writeString(file, "lazyDFU = 42");
        check(!StartupOptions.load(file).lazyDFU(), "invalid bootstrap config");
    }

    private static void lazy() throws Exception {
        int current = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        var vanilla = DataFixers.getDataFixer();
        var calls = new AtomicInteger();
        var result = new LazyDataFixerBuilder(() -> {
            calls.incrementAndGet();
            return new DataFixerBuilder(current).new Result(null) {
                @Override public DataFixer fixer() { return vanilla; }
            };
        }).build();
        var fixer = result.fixer();
        result.optimize(DataFixTypes.TYPES_FOR_LEVEL_LIST, Runnable::run).join();
        Dynamic<Tag> input = new Dynamic<>(NbtOps.INSTANCE, new CompoundTag());
        check(fixer.update(References.OPTIONS, input, current, current) == input, "current NBT");
        check(fixer.update(References.OPTIONS, input, current + 1, current) == input, "future NBT");
        check(calls.get() == 0, "lazy before first use");
        int key = DataFixUtils.makeKey(current);
        try (var pool = Executors.newFixedThreadPool(8)) {
            var barrier = new CyclicBarrier(8);
            List<Future<Schema>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) futures.add(pool.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return fixer.getSchema(key);
            }));
            for (var answer : futures) check(answer.get(10, TimeUnit.SECONDS) == vanilla.getSchema(key), "concurrent schema");
        }
        check(fixer.getSchema(1000) == vanilla.getSchema(1000), "historical schema");
        // Parent types are essential to Railways and Brewin' and Chewin'.
        new NamespacedSchema(0, fixer.getSchema(key));
        new DataFixerBuilder(100).addSchema(0, (v, parent) -> new Schema(v, fixer.getSchema(key)));
        var before = new CompoundTag();
        before.putString("key_key.inventory", "23");
        before.putString("fov", "0.5");
        var expected = DataFixTypes.OPTIONS.updateToCurrentVersion(vanilla, before.copy(), 1343);
        check("key.keyboard.i".equals(expected.getString("key_key.inventory")), "legacy binding");
        check(expected.equals(DataFixTypes.OPTIONS.updateToCurrentVersion(fixer, before.copy(), 1343)), "options upgrade");
        check(calls.get() == 1, "one actual fixer");
    }

    private static void structures(Path directory) throws Exception {
        var calls = new AtomicInteger();
        var delegate = new DataFixer() {
            @Override public Schema getSchema(int key) { throw new AssertionError(); }
            @Override public <T> Dynamic<T> update(DSL.TypeReference type, Dynamic<T> input, int version, int target) {
                calls.incrementAndGet();
                if (version == 13) throw new IllegalStateException("migration failed");
                return input.set("result", input.createInt(target));
            }
        };
        var storage = new StructureStorage(directory);
        var cache = new StructureTemplateCache(delegate, storage);
        var first = new CompoundTag();
        first.putString("block", "minecraft:vault");
        var second = first.copy();
        second.putString("block", "irons_spellbooks:cinderous_vault");
        var migrated = DataFixTypes.STRUCTURE.update(cache, first.copy(), 100, 200);
        check(migrated.getInt("result") == 200, "first conversion");
        migrated.putString("block", "changed");
        var warm = new StructureTemplateCache(delegate, new StructureStorage(directory));
        check(DataFixTypes.STRUCTURE.update(warm, first.copy(), 100, 200).getString("block").equals("minecraft:vault"), "fresh snapshot");
        check(calls.get() == 1, "warm cache avoided conversion");
        check(DataFixTypes.STRUCTURE.update(warm, second, 100, 200).getString("block").equals("irons_spellbooks:cinderous_vault"), "new source wins");
        DataFixTypes.STRUCTURE.update(warm, first.copy(), 100, 201);
        DataFixTypes.STRUCTURE.update(warm, first.copy(), 101, 200);
        check(calls.get() == 4, "source and version identity");
        Path key = storage.key(first, 100, 200);
        Files.write(key, new byte[55]);
        DataFixTypes.STRUCTURE.update(warm, first.copy(), 100, 200);
        check(calls.get() == 5 && storage.read(key) != null, "corruption recovered");
        check(!Files.exists(storage.key(first, 201, 200)), "no future entry before read");
        DataFixTypes.STRUCTURE.update(warm, first.copy(), 201, 200);
        check(!Files.exists(storage.key(first, 201, 200)), "future data never cached");
        try {
            DataFixTypes.STRUCTURE.update(warm, first.copy(), 13, 200);
            throw new AssertionError("lost migration failure");
        } catch (IllegalStateException expected) {
            check(calls.get() == 7, "conversion failures propagate once");
        }
        // An intact entry copied to another source key is still invalid.
        Files.copy(storage.key(first, 100, 201), key, StandardCopyOption.REPLACE_EXISTING);
        check(storage.read(key) == null, "checksum bound to source identity");
        warm.close();
        DataFixTypes.STRUCTURE.update(warm, first.copy(), 100, 200);
        check(calls.get() == 8, "closed cache delegates");
        cache.close();

        var oversized = new CompoundTag();
        oversized.putByteArray("huge", new byte[8 * 1024 * 1024]);
        var bounded = new StructureTemplateCache(delegate, storage);
        for (int i = 0; i < 2; i++) {
            check(DataFixTypes.STRUCTURE.update(bounded, oversized, 100, 200).getInt("result") == 200,
                    "oversize conversion");
        }
        check(calls.get() == 10, "oversize inputs bypass caching");
        bounded.close();

        // Simulate an unusable directory even when running with filesystem privileges.
        Path blocked = Files.createFile(directory.resolve("blocked"));
        var offline = new StructureTemplateCache(delegate, new StructureStorage(blocked));
        check(DataFixTypes.STRUCTURE.update(offline, first.copy(), 100, 200).getInt("result") == 200,
                "failed write preserves conversion");
        check(calls.get() == 11, "failed cache does not repeat conversion");
        offline.close();
    }

    private static void jars(Path directory) throws Throwable {
        byte[] source = {4, 8, 15, 16, 23, 42};
        try (var first = JarCache.open(directory, source)) {
            check(first.position() == 0 && first.size() == source.length, "cold jar");
        }
        Path entry;
        try (var list = Files.list(directory)) { entry = list.findFirst().orElseThrow(); }
        for (byte[] bad : List.of(new byte[1], new byte[source.length])) {
            Files.write(entry, bad);
            try (var repaired = JarCache.open(directory, source)) {
                var out = ByteBuffer.allocate(source.length);
                check(repaired.read(out) == source.length && Arrays.equals(source, out.array()), "corrupt jar recovered");
            }
        }

        // Real nested JDK zipfs. Exercise partial installation failure, readback and normal close.
        Path outer = directory.resolve("outer.zip");
        var inner = new java.io.ByteArrayOutputStream();
        try (var z = new ZipOutputStream(inner)) {
            z.putNextEntry(new ZipEntry("marker"));
            z.write(source);
        }
        try (var z = new ZipOutputStream(Files.newOutputStream(outer))) {
            z.putNextEntry(new ZipEntry("inner.jar"));
            z.write(inner.toByteArray());
        }
        var optimizer = new FixUnionFileSystemProvider(directory, StartupOptions.DEFAULTS);
        var access = new FixUnionFileSystemProvider.ZipAccess(StartupOptions.DEFAULTS);
        try (var outerFs = FileSystems.newFileSystem(outer); var fs = FileSystems.newFileSystem(outerFs.getPath("inner.jar"))) {
            var original = access.channel.invoke(fs);
            var indexOnly = new FixUnionFileSystemProvider.ZipAccess(new StartupOptions(false, false, true));
            try (var duplicate = FileSystems.newFileSystem(outerFs.getPath("inner.jar"))) {
                optimizer.optimize(indexOnly, fs, null);
                optimizer.optimize(indexOnly, duplicate, null);
                check(access.index.invoke(fs) == access.index.invoke(duplicate), "identical ZIP indexes shared");
                check(access.channel.invoke(fs) == original, "index deduplication without offload");
            }
            try {
                optimizer.swap(access, fs, (old, next) -> { throw new IOException("test metadata failure"); });
                throw new AssertionError("metadata callback was not invoked");
            } catch (IOException expected) {
                check(access.channel.invoke(fs) == original, "channel rollback");
            }
            check(Arrays.equals(source, Files.readAllBytes(fs.getPath("marker"))), "read after rollback");
            var blocked = Files.createFile(directory.resolve("blocked"));
            var offline = new FixUnionFileSystemProvider(blocked, StartupOptions.DEFAULTS);
            offline.optimize(access, fs, null);
            check(access.channel.invoke(fs) == original, "unwritable cache keeps original channel");
            check(Arrays.equals(source, Files.readAllBytes(fs.getPath("marker"))), "read after failed offload");
            var channelOnly = new FixUnionFileSystemProvider.ZipAccess(new StartupOptions(false, true, false));
            optimizer.optimize(channelOnly, fs, null);
            check(access.channel.invoke(fs) instanceof java.nio.channels.FileChannel, "offloaded");
            check(Arrays.equals(source, Files.readAllBytes(fs.getPath("marker"))), "read after offloading");
        }
    }

    private static void check(boolean success, String label) {
        if (!success) throw new AssertionError(label);
    }
}
