package com.judiraal.yammo.mods.minecraft;

import com.judiraal.yammo.Yammo;
import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.DataFixerBuilder;
import com.mojang.datafixers.schemas.Schema;
import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.util.datafix.DataFixTypes;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** A single deferred vanilla factory. Both schema lookups and migrations observe the same result. */
public final class LazyDataFixerBuilder implements DataFixer {
    private Supplier<DataFixerBuilder.Result> factory;
    private volatile DataFixerBuilder.Result result;
    private boolean initializing;

    public LazyDataFixerBuilder(Supplier<DataFixerBuilder.Result> factory) {
        this.factory = Objects.requireNonNull(factory);
    }

    public DataFixerBuilder.Result build() {
        var builder = new DataFixerBuilder(SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        return builder.new Result(null) {
            @Override
            public DataFixer fixer() {
                return LazyDataFixerBuilder.this;
            }

            @Override
            public CompletableFuture<?> optimize(Set<DSL.TypeReference> types, Executor executor) {
                // Skip only the optional world-list warmup before first use.
                if (result == null && (types.isEmpty() || types == DataFixTypes.TYPES_FOR_LEVEL_LIST)) {
                    return CompletableFuture.completedFuture(null);
                }
                return real().optimize(types, executor);
            }
        };
    }

    private DataFixerBuilder.Result real() {
        var value = result;
        return value != null ? value : initialize();
    }

    private synchronized DataFixerBuilder.Result initialize() {
        if (result != null) return result;
        if (initializing) throw new IllegalStateException("Recursive DFU initialization");
        initializing = true;
        try {
            Yammo.LOGGER.info("YAMO initializing Minecraft data fixers on demand");
            result = Objects.requireNonNull(factory.get());
            factory = null;
            return result;
        } finally {
            initializing = false;
        }
    }

    @Override
    public Schema getSchema(int key) {
        return real().fixer().getSchema(key);
    }

    @Override
    public <T> Dynamic<T> update(DSL.TypeReference type, Dynamic<T> input, int version, int target) {
        if (version >= target) return input;
        return real().fixer().update(type, input, version, target);
    }
}
