package com.judiraal.yammo.mods.minecraft;

import com.judiraal.yammo.util.CacheFiles;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Content-addressed DFU results only. The v1 namespace/path cache is never consulted. */
final class StructureStorage {
    private static final int MAX_FILE = 8 * 1024 * 1024;
    // Estimate before hashing, cloning or compressing. Avoid retaining outsized templates in the writer.
    static boolean eligible(CompoundTag tag) {
        int bytes = tag.sizeInBytes();
        return bytes >= 0 && bytes <= MAX_FILE;
    }

    private static final int CHECKSUM = 32;
    private final Path directory;

    StructureStorage(Path directory) {
        this.directory = directory;
    }

    Path key(CompoundTag source, int version, int target) throws IOException {
        MessageDigest hash = CacheFiles.sha256();
        try (var out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), hash))) {
            out.writeInt(version);
            out.writeInt(target);
            NbtIo.write(source, out);
        }
        String id = HexFormat.of().formatHex(hash.digest());
        return directory.resolve(id.substring(0, 2)).resolve(id + ".nbt");
    }

    private static byte[] checksum(Path key, byte[] file) {
        MessageDigest hash = CacheFiles.sha256();
        hash.update(key.getFileName().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        hash.update(file, CHECKSUM, file.length - CHECKSUM);
        return hash.digest();
    }

    CompoundTag read(Path key) throws IOException {
        if (!Files.isRegularFile(key)) return null;
        byte[] file;
        try (InputStream input = Files.newInputStream(key)) {
            file = input.readNBytes(MAX_FILE + 1);
        }
        if (file.length <= CHECKSUM || file.length > MAX_FILE ||
                !MessageDigest.isEqual(checksum(key, file), java.util.Arrays.copyOf(file, CHECKSUM))) {
            return null;
        }
        return NbtIo.readCompressed(new ByteArrayInputStream(file, CHECKSUM, file.length - CHECKSUM),
                NbtAccounter.create(64L * 1024 * 1024));
    }

    void write(Path key, CompoundTag converted) throws IOException {
        var buffer = new ByteArrayOutputStream();
        buffer.write(new byte[CHECKSUM]);
        NbtIo.writeCompressed(converted, buffer);
        if (buffer.size() > MAX_FILE) return;
        byte[] file = buffer.toByteArray();
        System.arraycopy(checksum(key, file), 0, file, 0, CHECKSUM);
        CacheFiles.publish(key, file);
    }
}
