package wiki.creeper.harbor.social.fortune;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Social;

/** Words and card items of a fortune reading. Main thread. */
final class FortuneText {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final Social social;

    FortuneText(Social social) {
        this.social = social;
    }

    FortuneRules rules() {
        return social.api().content().snapshot().single(FortuneRules.TYPE);
    }

    private MessageService msg() {
        return social.api().messages();
    }

    // ------------------------------------------------------------------ words

    Component gradeName(String gradeId) {
        FortuneRules.Grade g = rules().grade(gradeId).orElseThrow();
        TextColor color = TextColor.fromHexString(g.color());
        return Component.text(g.name(), color != null ? color : TextColor.color(0xF3EEE4))
                .decoration(TextDecoration.BOLD, gradeId.equals(FortuneRules.GREAT));
    }

    String gradePlain(String gradeId) {
        return rules().grade(gradeId).map(FortuneRules.Grade::name).orElse(gradeId);
    }

    String fieldName(String fieldId) {
        return rules().field(fieldId).map(FortuneRules.Field::name).orElse(fieldId);
    }

    static String stars(int n) {
        return "★".repeat(Math.clamp(n, 0, 5)) + "☆".repeat(5 - Math.clamp(n, 0, 5));
    }

    String fishName(@Nullable String fish) {
        if (fish == null) {
            return "-";
        }
        ContentSnapshot snap = social.api().content().snapshot();
        return HarborId.tryParse(fish)
                .flatMap(id -> snap.get(FishDef.TYPE, id))
                .map(FishDef::name)
                .map(FortuneText::plain)
                .orElse("-");
    }

    String placeName(@Nullable String place) {
        if (place == null) {
            return "-";
        }
        ContentSnapshot snap = social.api().content().snapshot();
        return HarborId.tryParse(place)
                .flatMap(id -> snap.get(RegionDef.TYPE, id))
                .map(RegionDef::name)
                .map(FortuneText::plain)
                .orElse("-");
    }

    static String hour(int h) {
        return String.format(Locale.ROOT, "%d시~%d시", h, (h + 1) % 24);
    }

    private static String plain(String mini) {
        return PlainTextComponentSerializer.plainText().serialize(MM.deserialize(mini));
    }

    private static Component line(String mini) {
        return MM.deserialize("<!italic><#F3EEE4>" + mini);
    }

    /** The reading: greeting, the focus line, the lucky things, closing, an NPC's word. */
    List<Component> reading(Fortune f) {
        FortuneRules r = rules();
        List<Component> out = new ArrayList<>();
        r.grade(f.grade())
                .ifPresent(g -> out.add(line(FortuneRules.pick(g.greetings(), f.greeting()))));
        r.field(f.focus()).ifPresent(fd -> out.add(line(FortuneRules.pick(fd.lines(), f.line()))));
        out.add(
                msg().get(
                                "social.fortune.lucky_line",
                                Social.text("fish", fishName(f.fish())),
                                Social.text("place", placeName(f.place()))));
        out.add(line(FortuneRules.pick(r.closings(), f.closing())));
        String npc = FortuneRules.npcLine(r.npcLines(), f.npc());
        if (npc != null && !npc.isBlank()) {
            out.add(line(npc));
        }
        out.removeIf(c -> PlainTextComponentSerializer.plainText().serialize(c).isBlank());
        return out;
    }

    /** A one-line summary for chat and Sora Talk. */
    String summary(Fortune f) {
        return plain(
                MM.serialize(
                        msg().get(
                                        "social.fortune.summary",
                                        Social.text("grade", gradePlain(f.effectiveGrade())),
                                        Social.text("field", fieldName(f.focus())),
                                        Social.text("stars", stars(f.stars(f.focus()))),
                                        Social.text("fish", fishName(f.fish())),
                                        Social.text("number", f.number()))));
    }

    // ------------------------------------------------------------------ cards

    ItemStack back() {
        ItemStack stack =
                Icons.of(
                        Material.PAPER,
                        msg().get("social.fortune.card_back"),
                        List.of(msg().get("social.fortune.card_back_tip")));
        ItemModels.apply(stack, rules().backModel(), social.api().content().snapshot());
        return stack;
    }

    private ItemStack card(FortuneRules.Card card, Component title, List<Component> lore) {
        Material m = Material.matchMaterial(card.icon());
        ItemStack stack = Icons.of(m == null || !m.isItem() ? Material.PAPER : m, title, lore);
        ItemModels.apply(stack, card.model(), social.api().content().snapshot());
        return stack;
    }

    /** First card: the grade. */
    ItemStack gradeCard(Fortune f) {
        FortuneRules.Grade g = rules().grade(f.grade()).orElseThrow();
        List<Component> lore = new ArrayList<>();
        lore.add(msg().get("social.fortune.card_grade_pos"));
        lore.add(
                msg().get(
                                "social.fortune.card_grade_value",
                                Placeholder.component("grade", gradeName(f.grade()))));
        if (f.charmUsed()) {
            lore.add(msg().get("social.fortune.charm_used"));
        }
        if (f.grade().equals(FortuneRules.BAD)) {
            lore.add(
                    f.cleared()
                            ? msg().get(
                                            "social.fortune.cleared_line",
                                            Placeholder.component(
                                                    "grade", gradeName(FortuneRules.GOOD)))
                            : msg().get("social.fortune.bad_line"));
        }
        return card(
                g.card(),
                msg().get("social.fortune.card_title", Social.text("card", g.card().name())),
                lore);
    }

    /** Second card: today's field and every field's stars. */
    ItemStack fieldCard(Fortune f) {
        FortuneRules.Field fd = rules().field(f.focus()).orElseThrow();
        List<Component> lore = new ArrayList<>();
        lore.add(msg().get("social.fortune.card_field_pos"));
        lore.add(
                msg().get(
                                "social.fortune.card_field_value",
                                Social.text("field", fd.name()),
                                Social.text("stars", stars(f.stars(fd.id())))));
        if (!fd.bonus().isBlank() && !f.grade().equals(FortuneRules.BAD)) {
            lore.add(
                    msg().get("social.fortune.card_field_bonus", Social.text("bonus", fd.bonus())));
        }
        lore.add(Component.empty());
        for (FortuneRules.Field other : rules().fields()) {
            lore.add(
                    msg().get(
                                    "social.fortune.field_row",
                                    Social.text("field", other.name()),
                                    Social.text("stars", stars(f.stars(other.id())))));
        }
        return card(
                fd.card(),
                msg().get("social.fortune.card_title", Social.text("card", fd.card().name())),
                lore);
    }

    /** Third card: the lucky things. */
    ItemStack luckCard(Fortune f) {
        FortuneRules.Card c = rules().luckCard();
        List<Component> lore =
                List.of(
                        msg().get("social.fortune.card_luck_pos"),
                        msg().get(
                                        "social.fortune.luck_fish",
                                        Social.text("fish", fishName(f.fish()))),
                        msg().get(
                                        "social.fortune.luck_place",
                                        Social.text("place", placeName(f.place()))),
                        msg().get("social.fortune.luck_hour", Social.text("hour", hour(f.hour()))),
                        msg().get("social.fortune.luck_number", Social.text("number", f.number())));
        return card(c, msg().get("social.fortune.card_title", Social.text("card", c.name())), lore);
    }

    /** The whole reading on one item. */
    ItemStack readingItem(Fortune f) {
        List<Component> lore = new ArrayList<>(reading(f));
        return Icons.of(
                Material.NAUTILUS_SHELL,
                msg().get(
                                "social.fortune.reading_title",
                                Placeholder.component("grade", gradeName(f.effectiveGrade()))),
                lore);
    }

    /** The bad-luck mission and its progress. */
    ItemStack missionItem(Fortune f) {
        String id = f.mission();
        FortuneRules.@Nullable Mission m = id == null ? null : rules().mission(id).orElse(null);
        String text = m == null ? "" : m.text();
        int count = m == null ? 1 : m.count();
        return Icons.of(
                f.cleared() ? Material.LIME_DYE : Material.GRAY_DYE,
                msg().get(f.cleared() ? "social.fortune.mission_done" : "social.fortune.mission"),
                List.of(
                        msg().get(
                                        "social.fortune.mission_text",
                                        Social.text("text", text),
                                        Social.text("progress", Math.min(f.progress(), count)),
                                        Social.text("count", count)),
                        msg().get("social.fortune.mission_tip")));
    }
}
