package com.judiraal.yammo.util;

import com.judiraal.yammo.YammoConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.functions.CommandFunction;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.function.Predicate;

public class DataPackUtil {
    public static Collection<CommandFunction<CommandSourceStack>> limitFunctions(Collection<CommandFunction<CommandSourceStack>> functions) {
        if (functions.isEmpty() || YammoConfig.removeFunctionDatapacks.isEmpty()) return functions;
        return functions.stream()
                .filter(Predicate.not(DataPackUtil::isFunctionLimited))
                .toList();
    }

    public static boolean isFunctionLimited(CommandFunction<CommandSourceStack> function) {
        return isFunctionLimited(function.id());
    }

    public static boolean isFunctionLimited(ResourceLocation functionId) {
        return YammoConfig.removeFunctionDatapacks.contains(functionId.getNamespace());
    }
}
