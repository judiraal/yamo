package com.judiraal.yammo.util;

import com.judiraal.yammo.YammoConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.functions.CommandFunction;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;

public class DataPackUtil {
    public static Collection<CommandFunction<CommandSourceStack>> limitFunctions(Collection<CommandFunction<CommandSourceStack>> functions) {
        var namespaces = YammoConfig.options().namespaces();
        if (functions.isEmpty() || namespaces.isEmpty()) return functions;
        return functions.stream()
                .filter(function -> !namespaces.contains(function.id().getNamespace()))
                .toList();
    }

    public static boolean isFunctionLimited(ResourceLocation functionId) {
        return YammoConfig.options().namespaces().contains(functionId.getNamespace());
    }
}
