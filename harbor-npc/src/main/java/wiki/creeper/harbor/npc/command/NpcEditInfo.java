package wiki.creeper.harbor.npc.command;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.entity.NpcManager;

/** /harbor npc info output for the selected NPC (split from {@link NpcEditCommands}). */
final class NpcEditInfo {

    private NpcEditInfo() {}

    static void send(HarborApi api, NpcManager npcs, CommandSender sender, NpcDef d) {
        api.messages()
                .send(
                        sender,
                        "npc.admin.edit.info_header",
                        Placeholder.unparsed("id", d.id().toString()),
                        Placeholder.parsed("name", d.name()));
        var location = d.location();
        line(api, sender, "title", d.title() == null ? "-" : d.title());
        line(api, sender, "role", d.role().key());
        line(api, sender, "server", d.server().key());
        line(
                api,
                sender,
                "location",
                location == null
                        ? "-"
                        : location.world()
                                + " "
                                + NpcEditCommands.round(location.x(), 100)
                                + " "
                                + NpcEditCommands.round(location.y(), 100)
                                + " "
                                + NpcEditCommands.round(location.z(), 100)
                                + " yaw "
                                + NpcEditCommands.round(location.yaw(), 10));
        line(api, sender, "skin", d.skin() == null ? "-" : describeSkin(d));
        line(api, sender, "pose", String.valueOf(d.pose() == null ? "-" : d.pose()));
        line(api, sender, "dialog", d.dialog() == null ? "-" : String.valueOf(d.dialog()));
        line(api, sender, "dialog_style", d.dialogStyle() == null ? "-" : describeStyle(d));
        line(api, sender, "shop", d.shop() == null ? "-" : String.valueOf(d.shop()));
        line(
                api,
                sender,
                "spawn_flag",
                String.valueOf(d.spawnFlag() == null ? "-" : d.spawnFlag()));
        line(api, sender, "hide_flag", String.valueOf(d.hideFlag() == null ? "-" : d.hideFlag()));
        line(api, sender, "look_radius", String.valueOf(d.lookRadius()));
        line(api, sender, "interact_radius", String.valueOf(d.interactRadius()));
        line(api, sender, "spawned", npcs.spawnedIds().contains(d.id()) ? "O" : "X");
    }

    private static String describeSkin(NpcDef d) {
        var skin = d.skin();
        if (skin == null) {
            return "-";
        }
        String texture = skin.texture();
        String player = skin.player();
        if (texture != null) {
            return texture + (skin.slim() ? " (slim)" : "");
        }
        if (player != null) {
            return player;
        }
        return "textures" + (skin.slim() ? " (slim)" : "");
    }

    private static String describeStyle(NpcDef d) {
        DialogStyle style = d.dialogStyle();
        return style == null ? "-" : style.key();
    }

    private static void line(HarborApi api, CommandSender sender, String key, String value) {
        api.messages()
                .send(
                        sender,
                        "npc.admin.edit.info_line",
                        Placeholder.unparsed("key", key),
                        Placeholder.unparsed("value", value));
    }
}
