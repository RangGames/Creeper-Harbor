package wiki.creeper.harbor.npc.content;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** A resident's extra taste table (proposed), independent of placement and dialog edits. */
public record ResidentDef(HarborId id, Map<HarborId, Integer> gifts) {
    public static final ContentType.Entries<ResidentDef> TYPE =
            new ContentType.Entries<>(
                    "resident",
                    List.of("residents/*.yml"),
                    NpcId.PREFIX,
                    ResidentDef::parse,
                    ResidentDef::id);
    public static final List<String> STORY_KEYS =
            List.of("ask", "line", "a", "reply_a", "b", "reply_b");
    public static final int STORIES = 4;

    public ResidentDef {
        gifts = Map.copyOf(gifts);
    }

    static ResidentDef parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(Set.of("id", "gifts"));
        HarborId id =
                node.require("id")
                        .flatMap(n -> n.asId(NpcId.PREFIX))
                        .orElse(HarborId.parse("npc/invalid"));
        ctx.ref("npc", id, node.pos());
        return new ResidentDef(id, NpcDef.parseGifts(node, ctx));
    }

    public String lines() {
        return "resident_lines." + id.path().substring(NpcId.PREFIX.length()).replace('/', '.');
    }

    /** Explicit per-NPC overrides keep their authored values. */
    public Map<HarborId, Integer> tastes(NpcDef npc) {
        if (npc.gifts().isEmpty()) return gifts;
        Map<HarborId, Integer> table = new LinkedHashMap<>(gifts);
        table.putAll(npc.gifts());
        return Map.copyOf(table);
    }
}
