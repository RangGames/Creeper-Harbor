package wiki.creeper.harbor.jobs.ui;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.HarborApi;

/** Job commands are available to players without a separate permission node. */
record JobDialog(HarborApi api, Player player, DialogMenu menu) {
    JobDialog(HarborApi api, Player player) {
        this(api, player, new DialogMenu(api, player).guide(GuideTopic.JOBS));
    }

    static TagResolver value(String name, Object argument) {
        return Placeholder.unparsed(name, String.valueOf(argument));
    }

    Component text(String key, TagResolver... tags) {
        return api.messages().get("jobs.dialog." + key, tags);
    }

    void command(String label, String command) {
        menu.add(text(label), () -> player.performCommand(command));
    }

    void home() {
        command("home", "직업");
    }

    void show(String title, List<Component> body) {
        menu.show(text(title), body, 2);
    }
}
