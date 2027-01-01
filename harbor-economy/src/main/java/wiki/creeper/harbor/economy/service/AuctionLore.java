package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;

/** Public item description and allowlisted stats. Never export arbitrary item text or events. */
final class AuctionLore {
    private AuctionLore() {}

    private static final Pattern STAT =
            Pattern.compile(
                    "(?:공격력|공격 간격|입질 대기|입질까지 걸리는 시간|밤 입질까지 걸리는 시간|제련 한도|항구 제련|감는 속도|안전 구간 넓이|텐션 흔들림|던지는 거리|희귀 이상 가중치|영웅 이상 가중치|전설 확률|사용) [−+\\-]?[0-9]{1,7}(?:[.][0-9]{1,4})?[%초회]?"
                            + "|줄 강도 [−+\\-]?[0-9.]{1,8} [(]버티는 힘 [−+\\-]?[0-9.]{1,8}%[)]"
                            + "|(?:공격력 강화|조류 읽기|단단한 매듭) [IVX]{1,6}"
                            + "|이빨 있는 물고기에도 줄이 안 약해짐");

    static boolean publicStat(String line, Set<String> parts) {
        return line.length() <= 160 && (STAT.matcher(line).matches() || parts.contains(line));
    }

    static List<String> read(HarborApi api, ContentSnapshot snapshot, AuctionHouse.Row row) {
        var id = HarborId.parse(row.itemId());
        var lines = new ArrayList<String>();
        List<String> description;
        if (row.category().equals("fish")) {
            var def = snapshot.get(FishDef.TYPE, id).orElseThrow();
            lines.add("등급 " + def.grade().name());
            description = def.lore();
            if (api.items().read(row.item()).orElse(null) instanceof HarborItem.Fish fish
                    && fish.species().id().equals(id)) {
                lines.add("품질 ★" + fish.quality().stars());
                lines.add(String.format(Locale.ROOT, "크기 %.1fcm", fish.sizeCm()));
                if (fish.yoonseul()) lines.add("윤슬");
                if (row.trapSrc()) lines.add("통발 수확");
            }
        } else {
            var def = snapshot.get(ItemDef.TYPE, id).orElseThrow();
            if (!def.tradeable()) return List.of();
            lines.add("등급 " + def.grade().name());
            description = def.lore();
            var lore = row.item().getData(DataComponentTypes.LORE);
            if (lore != null) {
                Set<String> parts = new java.util.HashSet<>();
                if (def.type() == ItemDef.Type.ROD) {
                    for (var part : snapshot.all(ItemDef.TYPE).values()) {
                        switch (part.type()) {
                            case LINE -> parts.add("낚싯줄: " + part.name());
                            case FLOAT -> parts.add("찌: " + part.name());
                            case REEL -> parts.add("릴: " + part.name());
                            default -> {}
                        }
                    }
                }
                for (var component : lore.lines()) {
                    String text =
                            PlainTextComponentSerializer.plainText().serialize(component).strip();
                    if (publicStat(text, parts)) lines.add(text);
                }
            }
        }
        return finish(lines, description);
    }

    static List<String> finish(List<String> lines, List<String> description) {
        var result = new ArrayList<>(lines);
        for (String text : description) {
            String plain = MiniMessage.miniMessage().stripTags(text);
            plain.lines().map(String::strip).filter(s -> !s.isEmpty()).forEach(result::add);
        }
        return result.stream()
                .map(s -> s.replaceAll("[\\p{Cc}\\p{Cf}\\p{Co}]", "").strip())
                .filter(s -> !s.isEmpty())
                .distinct()
                .limit(24)
                .map(
                        s ->
                                s.substring(
                                        0,
                                        s.offsetByCodePoints(
                                                0, Math.min(160, s.codePointCount(0, s.length())))))
                .toList();
    }
}
