package eu.northsoft.bettermob.fabric;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

@SuppressWarnings("unchecked")
final class CommandCompatibility {
    private CommandCompatibility() {}

    static ArgumentType<String> word() {
        try {
            return (ArgumentType<String>) Class.forName("net.minecraft.commands.arguments.StringArgument").getMethod("word").invoke(null);
        } catch (ReflectiveOperationException olderThanMinecraft264) {
            return StringArgumentType.word();
        }
    }

    static <S> SuggestionProvider<S> suggestions(Function<SuggestionsBuilder, CompletableFuture<Suggestions>> source) {
        try {
            Class<?> type = Class.forName("net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion");
            Object suggestion = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> {
                if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, arguments);
                return switch (method.getName()) {
                    case "generate" -> source.apply((SuggestionsBuilder) arguments[arguments.length - 1]);
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "BetterMob suggestions";
                };
            });
            return (SuggestionProvider<S>) Class.forName("net.minecraft.commands.suggestions.SuggestionProviders")
                    .getMethod("serverOnly", type).invoke(null, suggestion);
        } catch (ReflectiveOperationException olderThanMinecraft264) {
            return (context, builder) -> source.apply(builder);
        }
    }
}
