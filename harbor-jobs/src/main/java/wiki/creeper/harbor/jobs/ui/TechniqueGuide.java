package wiki.creeper.harbor.jobs.ui;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.jobs.api.Practice;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.content.Technique;
import wiki.creeper.harbor.jobs.service.JobsManager;
import wiki.creeper.harbor.jobs.service.Techniques;

/** Review both active timers and mastery goals before using a technique. */
record TechniqueGuide(HarborApi api, JobsManager jobs) {
    private static final String PREFIX = "jobs.technique.";

    private static TagResolver value(String key, long n) {
        return Placeholder.unparsed(key, Long.toString(n));
    }

    private Component effects(List<SkillNode.Effect> values) {
        var output = Component.text();
        for (var effect : values) {
            var description =
                    SkillEffectText.of(effect, api.messages().plainText("display_fallback.stat"));
            if (!output.children().isEmpty())
                output.append(Component.text(" · ", TextColor.color(0xB6C8D8)));
            output.append(Component.text(description.label() + " ", TextColor.color(0xAAD7E5)))
                    .append(Component.text(description.value(), TextColor.color(0x82EDC9)));
        }
        return output.build();
    }

    private Component name(Practice track) {
        return api.messages().get(Techniques.key(track, "name"));
    }

    void show(Player player) {
        var hp = api.players().get(player);
        var screen = new JobDialog(api, player);
        List<Component> body = new ArrayList<>();
        append(screen, body, Practice.ROD);
        body.add(Component.empty());
        jobs.techniques()
                .specialty(hp)
                .ifPresentOrElse(
                        t -> append(screen, body, t),
                        () ->
                                body.add(
                                        screen.text(
                                                "unlock",
                                                value(
                                                        "level",
                                                        jobs.balance()
                                                                .advanceLevel(
                                                                        wiki.creeper.harbor.common
                                                                                .model.JobTier
                                                                                .SECOND)))));
        screen.command("lines", "직업 목록");
        screen.command("effects", "직업 효과");
        screen.command("tree", "스킬");
        screen.command("refresh", "기술");
        screen.home();
        screen.show("techniques", body);
    }

    static String status(boolean lobby, long remaining, long wait) {
        return lobby ? "preview" : remaining > 0 ? "active" : wait > 0 ? "cooling" : "ready";
    }

    private void activate(Player player, Practice shown, int tier, Technique spec) {
        var hp = api.players().get(player);
        if (!shown.available(hp.jobTier().level(), hp.jobLine())
                || tier != hp.jobTier().level()
                || !spec.equals(jobs.techniques().spec(shown))) {
            show(player);
            return;
        }
        jobs.techniques().activate(player, shown == Practice.ROD);
    }

    private void append(JobDialog screen, List<Component> body, Practice track) {
        var player = screen.player();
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
        String state = status(lobby, remaining, wait);
        boolean ready = state.equals("ready");
        Component badge =
                ready
                        ? screen.text("ready")
                        : messages.get(
                                PREFIX + state, value("left", remaining), value("wait", wait));
        var instruction = messages.get(Techniques.key(track, "use"));
        if (ready)
            screen.menu()
                    .add(
                            screen.text("activate", Placeholder.component("name", name(track))),
                            instruction,
                            () -> activate(player, track, tier, skill));
        body.add(
                messages.get(
                        PREFIX + "status",
                        Placeholder.component("name", name(track)),
                        value("stage", stage),
                        value("duration", skill.durationAt(count)),
                        value("cooldown", skill.cooldown()),
                        Placeholder.component("button", badge)));
        body.add(
                messages.get(
                        PREFIX + "benefit",
                        Placeholder.component("effects", effects(skill.effectsAt(tier)))));
        body.add(instruction.color(TextColor.color(0xFFFFFF)));
        int target = skill.goals().get(Math.min(stage, skill.goals().size() - 1));
        body.add(
                messages.get(
                        stage >= skill.goals().size() ? PREFIX + "finished" : PREFIX + "goal",
                        Placeholder.component(
                                "action", messages.get(Techniques.key(track, "goal"))),
                        value("count", count),
                        value("target", target),
                        value("next", skill.durationAt(target)),
                        Placeholder.component("reward", effects(skill.mastery()))));
    }

    void preview(List<Component> rows, JobLine line) {
        var track = Practice.specialty(2, Optional.of(line)).orElseThrow();
        var spec = jobs.techniques().spec(track);
        rows.add(
                api.messages()
                        .get(
                                PREFIX + "specialty",
                                Placeholder.component("name", name(track)),
                                value("duration", spec.duration()),
                                value("cooldown", spec.cooldown()),
                                Placeholder.component("effects", effects(spec.active())),
                                Placeholder.component("third", effects(spec.third())),
                                Placeholder.component(
                                        "action",
                                        api.messages().get(Techniques.key(track, "goal"))),
                                Placeholder.component("reward", effects(spec.mastery()))));
        rows.add(api.messages().get(Techniques.key(track, "use")));
        rows.add(Component.empty());
        rows.add(api.messages().get(Techniques.key(track, "ultimate")));
    }
}
