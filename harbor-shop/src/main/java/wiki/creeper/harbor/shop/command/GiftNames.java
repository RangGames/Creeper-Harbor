package wiki.creeper.harbor.shop.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;

/** Human-readable gift arguments. Only exact and unambiguous names reach confirmation. */
final class GiftNames {
    private GiftNames() {}

    static RequiredArgumentBuilder<CommandSourceStack, String> argument(
            ShopRuntime rt, Predicate<CosmeticDef> include) {
        return Commands.argument("상품명", StringArgumentType.greedyString())
                .suggests(
                        (ctx, b) -> {
                            suggest(b, rt.snapshot().all(CosmeticDef.TYPE), include);
                            return b.buildFuture();
                        });
    }

    private static String key(String s) {
        return s.replace(" ", "").toLowerCase(Locale.ROOT);
    }

    static void suggest(
            SuggestionsBuilder b, Map<HarborId, CosmeticDef> defs, Predicate<CosmeticDef> include) {
        String typed = key(b.getRemainingLowerCase());
        defs.forEach(
                (id, def) -> {
                    if ((key(def.name()).contains(typed)
                                    || id.name().startsWith(typed)
                                    || id.path().startsWith(typed)
                                    || id.toString().startsWith(typed))
                            && include.test(def)) b.suggest(def.name());
                });
    }

    static Optional<CosmeticDef> resolve(Map<HarborId, CosmeticDef> defs, String input) {
        String raw = input.strip();
        if (raw.isEmpty()) return Optional.empty();
        String path =
                raw.contains(":") || raw.startsWith(CosmeticDef.PREFIX)
                        ? raw
                        : CosmeticDef.PREFIX + raw;
        var legacy = HarborId.tryParse(path).map(defs::get);
        if (legacy.isPresent()) return legacy;
        String typed = key(raw);
        var matches =
                defs.values().stream().filter(d -> key(d.name()).equals(typed)).limit(2).toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }
}
