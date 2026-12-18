package com.judiraal.yammo.mods.minecraft;

import com.google.common.hash.HashCode;
import com.google.common.hash.Hashing;
import com.judiraal.yammo.Yammo;
import com.judiraal.yammo.mods.StartupOptions;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import sun.misc.Unsafe;

import java.io.File;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.spi.FileSystemProvider;
import java.util.*;
import java.util.concurrent.locks.ReadWriteLock;

/** One serialized pass after parallel mod construction. No process-wide cache of loader objects. */
public final class FixUnionFileSystemProvider {
    private final Map<HashCode, byte[]> directories = new HashMap<>();
    private final Set<String> failures = new HashSet<>();
    private final Path directory;
    private final StartupOptions options;
    private int moved;
    private long bytes;
    private long shared;

    FixUnionFileSystemProvider(Path directory, StartupOptions options) {
        this.directory = directory;
        this.options = options;
    }

    public static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> new FixUnionFileSystemProvider(
                FMLPaths.GAMEDIR.get().resolve("cache/mods"), StartupOptions.current()).run());
    }

    @FunctionalInterface
    private interface Attempt {
        void run() throws Throwable;
    }

    // MethodHandle.invoke declares Throwable. Unsupported internals must never prevent startup.
    @SuppressWarnings("removal")
    private void attempt(String feature, Attempt action) {
        try {
            action.run();
        } catch (VirtualMachineError | ThreadDeath fatal) {
            throw fatal;
        } catch (Throwable failure) {
            if (failures.add(feature)) Yammo.LOGGER.warn("YAMO skipped {}: {}", feature, failure.toString());
        }
    }

    private void run() {
        if (!options.offloadJars() && !options.deduplicateZipIndexes()) return;
        if (Runtime.version().feature() != 21) {
            Yammo.LOGGER.warn("YAMO skips private ZIP optimizations outside Java 21");
            return;
        }
        attempt("ZIP access", () -> {
            var lookup = privateLookup();
            if (options.offloadJars()) attempt("nested jar access", () -> visit(lookup, new StartupOptions(false, true, false)));
            if (options.deduplicateZipIndexes()) {
                attempt("ZIP index access", () -> visit(lookup, new StartupOptions(false, false, true)));
                attempt("ZipFile index", () -> sources(lookup));
            }
        });
        Yammo.LOGGER.info("YAMO moved {} nested jars ({} bytes), shared {} ZIP index bytes, skipped {}",
                moved, bytes, shared, failures);
    }

    private void visit(MethodHandles.Lookup lookup, StartupOptions features) throws Throwable {
        var access = new ZipAccess(lookup, features);
        for (var provider : FileSystemProvider.installedProviders()) {
            switch (provider.getClass().getName()) {
                case "cpw.mods.niofs.union.UnionFileSystemProvider" ->
                        attempt("UnionFileSystem", () -> unions(lookup, provider, access));
                case "net.neoforged.jarjar.nio.pathfs.PathFileSystemProvider" ->
                        attempt("PathFileSystem", () -> paths(lookup, provider, access));
            }
        }
    }

    private static MethodHandles.Lookup privateLookup() throws ReflectiveOperationException {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var unsafe = (Unsafe)field.get(null);
        var lookup = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
        return (MethodHandles.Lookup)unsafe.getObject(unsafe.staticFieldBase(lookup), unsafe.staticFieldOffset(lookup));
    }

    private static List<?> systems(MethodHandles.Lookup lookup, FileSystemProvider provider) throws Throwable {
        var getter = lookup.findGetter(provider.getClass(), "fileSystems", Map.class);
        return new ArrayList<>(((Map<?, ?>)getter.invoke(provider)).values());
    }

    private void paths(MethodHandles.Lookup lookup, FileSystemProvider provider, ZipAccess access) throws Throwable {
        var lazy = Class.forName("net.neoforged.jarjar.nio.util.Lazy");
        var inner = lookup.findGetter(Class.forName("net.neoforged.jarjar.nio.pathfs.PathFileSystem"), "innerSystem", lazy);
        var value = lookup.findGetter(lazy, "value", Object.class);
        for (var fs : systems(lookup, provider)) {
            // Do not initialize a dormant supplier for the sake of optimizing it.
            Object existing = value.invoke(inner.invoke(fs));
            if (existing instanceof FileSystem nested) optimize(access, nested, null);
        }
    }

    @FunctionalInterface
    interface Metadata {
        void install(SeekableByteChannel oldChannel, FileChannel newChannel) throws Throwable;
    }

    @SuppressWarnings("unchecked")
    private void unions(MethodHandles.Lookup lookup, FileSystemProvider provider, ZipAccess access) throws Throwable {
        var entries = lookup.findGetter(Class.forName("cpw.mods.niofs.union.UnionFileSystem"), "embeddedFileSystems", Map.class);
        var type = Class.forName("cpw.mods.niofs.union.UnionFileSystem$EmbeddedFileSystemMetadata");
        var fileSystem = lookup.findGetter(type, "fs", FileSystem.class);
        var channel = lookup.findGetter(type, "fsCh", SeekableByteChannel.class);
        var create = lookup.findConstructor(type, MethodType.methodType(void.class, Path.class, FileSystem.class, SeekableByteChannel.class));
        for (var union : systems(lookup, provider)) {
            var map = (Map<Path, Object>)entries.invoke(union);
            for (var entry : map.entrySet()) {
                Object previous = entry.getValue();
                var fs = (FileSystem)fileSystem.invoke(previous);
                optimize(access, fs, (old, next) -> {
                    if (channel.invoke(previous) != old) throw new IllegalStateException("Unexpected embedded channel");
                    var updated = create.invoke(entry.getKey(), fs, next);
                    if (!map.replace(entry.getKey(), previous, updated)) throw new IllegalStateException("Metadata changed");
                });
            }
        }
    }

    /** Resolve required handles before any change, scoped to this pass and the enabled features. */
    static final class ZipAccess {
        final Class<?> zip = Class.forName("jdk.nio.zipfs.ZipFileSystem");
        final MethodHandle lock, index, setIndex, channel, setChannel, buffer, uninterruptible;

        ZipAccess(StartupOptions options) throws ReflectiveOperationException {
            this(privateLookup(), options);
        }

        private ZipAccess(MethodHandles.Lookup lookup, StartupOptions options) throws ReflectiveOperationException {
            lock = lookup.findGetter(zip, "rwlock", ReadWriteLock.class);
            if (options.deduplicateZipIndexes()) {
                index = lookup.findGetter(zip, "cen", byte[].class);
                setIndex = lookup.findSetter(zip, "cen", byte[].class);
            } else index = setIndex = null;
            if (options.offloadJars()) {
                channel = lookup.findGetter(zip, "ch", SeekableByteChannel.class);
                setChannel = lookup.findSetter(zip, "ch", SeekableByteChannel.class);
                buffer = lookup.findGetter(Class.forName("jdk.nio.zipfs.ByteArrayChannel"), "buf", byte[].class);
                var impl = Class.forName("sun.nio.ch.FileChannelImpl");
                uninterruptible = lookup.findSpecial(impl, "setUninterruptible", MethodType.methodType(void.class), impl);
            } else channel = setChannel = buffer = uninterruptible = null;
        }
    }

    void optimize(ZipAccess access, FileSystem fs, Metadata metadata) {
        if (fs.getClass() != access.zip) return;
        attempt("ZIP lock", () -> {
            var lock = ((ReadWriteLock)access.lock.invoke(fs)).writeLock();
            if (!lock.tryLock()) return;
            try {
                if (!fs.isOpen()) return;
                if (access.channel != null) attempt("nested jar", () -> swap(access, fs, metadata));
                if (access.index != null) attempt("ZIP index",
                        () -> share(fs, access.index, access.setIndex));
            } finally {
                lock.unlock();
            }
        });
    }

    void swap(ZipAccess access, FileSystem fs, Metadata metadata) throws Throwable {
        var old = (SeekableByteChannel)access.channel.invoke(fs);
        if (!access.buffer.type().parameterType(0).isInstance(old) || !old.isOpen()) return;
        var buffer = (byte[])access.buffer.invoke(old);
        int length = Math.toIntExact(old.size());
        if (length <= 0 || length > buffer.length) return;
        var next = JarCache.open(directory, length == buffer.length ? buffer : Arrays.copyOf(buffer, length));
        boolean installed = false;
        try {
            access.uninterruptible.invoke(next);
            next.position(old.position());
            access.setChannel.invoke(fs, next);
            try {
                if (metadata != null) metadata.install(old, next);
                installed = true; // ZipFS now owns the open channel and closes it on shutdown.
                moved++;
                bytes += length;
            } finally {
                if (!installed) access.setChannel.invoke(fs, old);
            }
        } finally {
            if (!installed) next.close();
        }
    }

    private void sources(MethodHandles.Lookup lookup) throws Throwable {
        var source = Class.forName("java.util.zip.ZipFile$Source");
        var files = (Map<?, ?>)lookup.findStaticGetter(source, "files", HashMap.class).invoke();
        var keyFile = lookup.findGetter(Class.forName("java.util.zip.ZipFile$Source$Key"), "file", File.class);
        var index = lookup.findGetter(source, "cen", byte[].class);
        var setIndex = lookup.findSetter(source, "cen", byte[].class);
        synchronized (files) {
            for (var entry : files.entrySet()) {
                var file = (File)keyFile.invoke(entry.getKey());
                if (file.getName().endsWith(".jar")) share(entry.getValue(), index, setIndex);
            }
        }
    }

    private void share(Object owner, MethodHandle getter, MethodHandle setter) throws Throwable {
        var index = (byte[])getter.invoke(owner);
        if (index == null) return;
        var existing = directories.putIfAbsent(Hashing.murmur3_128().hashBytes(index), index);
        if (existing != null && existing != index && Arrays.equals(index, existing)) {
            setter.invoke(owner, existing);
            shared += index.length;
        }
    }
}
