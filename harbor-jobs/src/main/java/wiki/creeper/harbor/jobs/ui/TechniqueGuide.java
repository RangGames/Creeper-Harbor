package wiki.creeper.harbor.jobs.ui;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.jobs.api.Practice;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.service.JobsManager;
import wiki.creeper.harbor.jobs.service.Techniques;

/** Clickable handbook, calculated from the same values that are applied in the game. */
record TechniqueGuide(HarborApi api, JobsManager jobs) {
    private static final String PREFIX = "jobs.technique.";

    private static TagResolver value(String key, long n) {
        return Placeholder.unparsed(key, Long.toString(n));
    }

    private String effects(List<SkillNode.Effect> values) {
        return values.stream()
                .map(
                        effect -> {
                            var description =
                                    SkillEffectText.of(
                                            effect,
                                            api.messages().plainText("display_fallback.stat"));
                            return description.label() + " " + description.value();
                        })
                .collect(Collectors.joining(" · "));
    }

    private Component name(Practice track) {
        return api.messages().get(Techniques.key(track, "name"));
    }

    void show(Player player) {
        var hp = api.players().get(player);
        var specialty = jobs.techniques().specialty(hp);
        show(player, Practice.ROD);
        specialty.ifPresentOrElse(
                t -> show(player, t),
                () ->
                        player.sendMessage(
                                api.messages()
                                        .get(PREFIX + "choose")
                                        .clickEvent(ClickEvent.runCommand("/직업 목록"))));
    }

    private void show(Player player, Practice track) {
        var hp = api.players().get(player);
        var service = jobs.techniques();
        var skill = service.spec(track);
        int tier = hp.jobTier().level();
        int count = service.count(hp, track);
        var messages = api.messages();
        int stage = skill.stage(count);
        var now = Instant.now();
        var window = service.window(hp.uuid(), track).orElse(null);
        long wait = window == null ? 0 : Techniques.seconds(now, window.ready());
        long remaining =
                window != null && window.applies(track, tier, now)
                        ? Techniques.seconds(now, window.ends())
                        : 0;
        boolean lobby = api.infra().role() == ServerRole.LOBBY;
        String status =
                lobby ? "preview" : remaining > 0 ? "active" : wait > 0 ? "cooling" : "ready";
        var action = track == Practice.ROD ? "/기술 공통" : "/기술 전용";
        Component button =
                messages.get(
                        PREFIX + status,
                        value("left", remaining),
                        value("wait", wait),
                        Placeholder.unparsed("command", action));
        if (!lobby && wait == 0) button = button.clickEvent(ClickEvent.runCommand(action));
        player.sendMessage(
                messages.get(
                        PREFIX + "status",
                        Placeholder.component("name", name(track)),
                        value("stage", stage),
                        value("duration", skill.durationAt(count)),
                        value("cooldown", skill.cooldown()),
                        Placeholder.component("button", button)));
        messages.send(
                player,
                PREFIX + "benefit",
                Placeholder.unparsed("effects", effects(skill.effectsAt(tier))));
        messages.send(player, Techniques.key(track, "use"));
        int target = skill.goals().get(Math.min(stage, skill.goals().size() - 1));
        messages.send(
                player,
                stage >= skill.goals().size() ? PREFIX + "finished" : PREFIX + "goal",
                Placeholder.component("action", messages.get(Techniques.key(track, "goal"))),
                value("count", count),
                value("target", target),
                value("next", skill.durationAt(target)),
                Placeholder.unparsed("reward", effects(skill.mastery())));
    }

    void preview(Player player, JobLine line) {
        var track = Practice.specialty(2, Optional.of(line)).orElseThrow();
        var spec = jobs.techniques().spec(track);
        api.messages()
                .send(
                        player,
                        PREFIX + "specialty",
                        Placeholder.component("name", name(track)),
                        value("duration", spec.duration()),
                        value("cooldown", spec.cooldown()),
                        Placeholder.unparsed("effects", effects(spec.active())),
                        Placeholder.unparsed("third", effects(spec.third())),
                        Placeholder.component(
                                "action", api.messages().get(Techniques.key(track, "goal"))),
                        Placeholder.unparsed("reward", effects(spec.mastery())));
        api.messages().send(player, Techniques.key(track, "use"));
        api.messages().send(player, Techniques.key(track, "ultimate"));
    }
}
