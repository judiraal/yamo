package com.judiraal.yammo.mods.minecraft;

import com.judiraal.yammo.util.CacheFiles;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HexFormat;

final class JarCache {
    private JarCache() {}

    /** Validate the open handle, including on a warm start. The caller owns a returned channel. */
    static FileChannel open(Path directory, byte[] source) throws IOException {
        var name = HexFormat.of().formatHex(CacheFiles.sha256().digest(source)) + ".jar";
        Path file = directory.resolve(name);
        if (Files.isRegularFile(file)) {
            var cached = verified(file, source);
            if (cached != null) return cached;
        }
        CacheFiles.publish(file, source);
        var replacement = verified(file, source);
        if (replacement == null) throw new IOException("Incomplete YAMO jar cache entry " + name);
        return replacement;
    }

    private static FileChannel verified(Path file, byte[] source) throws IOException {
        FileChannel channel = FileChannel.open(file, StandardOpenOption.READ);
        boolean valid = false;
        try {
            if (channel.size() != source.length) return null;
            ByteBuffer chunk = ByteBuffer.allocate(Math.min(65536, source.length));
            int offset = 0;
            while (offset < source.length) {
                chunk.clear().limit(Math.min(chunk.capacity(), source.length - offset));
                int n = channel.read(chunk);
                if (n <= 0 || !java.util.Arrays.equals(chunk.array(), 0, n, source, offset, offset + n)) return null;
                offset += n;
            }
            channel.position(0);
            valid = true;
            return channel;
        } finally {
            if (!valid) channel.close();
        }
    }
}
