package wiki.creeper.harbor.economy.content;

import java.util.List;
import java.util.Optional;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Read only the storefront fields from World's catalog on servers without Harbor-World. */
public record LobbyDecor(
        HarborId id, String name, Optional<HarborId> furniture, int amount, long price, int tier) {
    public static final ContentType.Entries<LobbyDecor> TYPE =
            new ContentType.Entries<>(
                    "lobby_decor",
                    List.of("world/housing_decor.yml"),
                    "decor/",
                    LobbyDecor::parse,
                    LobbyDecor::id);

    static LobbyDecor parse(YamlNode node, ParseContext ctx) {
        var id =
                node.require("id")
                        .flatMap(n -> n.asId("decor/"))
                        .orElse(HarborId.parse("decor/invalid"));
        Optional<HarborId> furniture =
                node.get("furniture").flatMap(n -> n.asId(FurnitureDef.PREFIX));
        furniture.ifPresent(
                key -> {
                    ctx.ref(FurnitureDef.TYPE.name(), key, node.pos());
                    if (!node.string("kind").equals("furniture"))
                        node.error("가구 항목의 kind는 furniture여야 합니다");
                });
        long price = node.longValue("price", 0);
        if (price <= 0) node.error("price는 0보다 커야 합니다");
        return new LobbyDecor(
                id,
                node.string("name"),
                furniture,
                node.integer("amount", 1, 1, 64),
                price,
                node.integer("reputation_min", 0, 0, 10));
    }

    public boolean available(int bestTier) {
        return furniture.isPresent() && bestTier >= tier;
    }
}
