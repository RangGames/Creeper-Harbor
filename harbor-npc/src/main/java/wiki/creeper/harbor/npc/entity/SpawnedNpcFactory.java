package wiki.creeper.harbor.npc.entity;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.TextDisplay;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.NpcKeys;
import wiki.creeper.harbor.npc.api.QuestMarker;
import wiki.creeper.harbor.npc.content.NpcBalance;
import wiki.creeper.harbor.npc.content.NpcDef;

/** Builds the entities of one spawned NPC: body, hitbox, name lines, and quest markers. */
final class SpawnedNpcFactory {

    private SpawnedNpcFactory() {}

    static SpawnedNpc create(HarborApi api, NpcDef def, Location at, NpcBalance balance) {
        String tag = def.id().toString();
        boolean hasVariants = !def.nameVariants().isEmpty();
        NpcBody body =
                MannequinBody.spawn(
                        at, def.skin(), def.pose(), m -> NpcKeys.tag(m, NpcKeys.NPC, tag));
        Interaction hitbox =
                at.getWorld()
                        .spawn(
                                at,
                                Interaction.class,
                                i -> {
                                    i.setPersistent(false);
                                    i.setInteractionWidth((float) balance.interactionWidth());
                                    i.setInteractionHeight((float) balance.interactionHeight());
                                    i.setResponsive(true);
                                    NpcKeys.tag(i, NpcKeys.NPC, tag);
                                });
        List<TextDisplay> names = new ArrayList<>();
        Location nameAt = at.clone().add(0, balance.nameOffset(), 0);
        String prefix = balance.namePrefix();
        names.add(text(nameAt, tagText(prefix, def.title(), def.name()), !hasVariants, tag));
        boolean titled = def.title() != null;
        for (NpcDef.NameVariant v : def.nameVariants()) {
            String title = v.title() != null ? v.title() : def.title();
            titled |= title != null;
            names.add(text(nameAt, tagText(prefix, title, v.name()), false, tag));
        }
        Map<QuestMarker, TextDisplay> markers = new EnumMap<>(QuestMarker.class);
        double markerY = balance.markerOffset() + (titled ? balance.titleLineHeight() : 0);
        Location markerAt = at.clone().add(0, markerY, 0);
        for (QuestMarker m : QuestMarker.values()) {
            if (m != QuestMarker.NONE) {
                markers.put(
                        m,
                        text(
                                markerAt,
                                m == QuestMarker.TALK
                                        ? NpcManager.mini(
                                                "<!shadow><white><font:harbor:quest_talk>\ue004")
                                        : api.messages()
                                                .get(
                                                        "npc.marker."
                                                                + m.name()
                                                                        .toLowerCase(
                                                                                java.util.Locale
                                                                                        .ROOT)),
                                false,
                                tag));
            }
        }
        return new SpawnedNpc(def, at.clone(), body, hitbox, names, markers);
    }

    /**
     * Name tag text: the title on its own line above the name. A text display grows upward from its
     * position, so the name line stays at name_offset.
     */
    static Component tagText(String prefix, @Nullable String title, String name) {
        String body = prefix + name;
        return NpcManager.mini(title == null ? body : title + "<reset>\n" + body);
    }

    private static TextDisplay text(Location at, Component text, boolean visible, String tag) {
        return at.getWorld()
                .spawn(
                        at,
                        TextDisplay.class,
                        t -> {
                            t.setPersistent(false);
                            t.text(text);
                            t.setBillboard(Display.Billboard.CENTER);
                            // Full brightness so the name stays readable at night
                            t.setBrightness(new Display.Brightness(15, 15));
                            t.setShadowed(true);
                            t.setDefaultBackground(false);
                            t.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
                            t.setVisibleByDefault(visible);
                            NpcKeys.tag(t, NpcKeys.NPC, tag);
                        });
    }
}
