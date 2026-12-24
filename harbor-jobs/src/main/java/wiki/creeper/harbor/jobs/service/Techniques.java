package wiki.creeper.harbor.jobs.service;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.jobs.api.Practice;
import wiki.creeper.harbor.jobs.api.event.JobAdvancedEvent;
import wiki.creeper.harbor.jobs.api.event.JobLineChangedEvent;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.content.Technique;
import wiki.creeper.harbor.jobs.data.PracticeTotals;

/** Main-thread job techniques, with independent common and shared specialty timers. */
public final class Techniques implements Listener {
    private static final String SOURCE = "job:techniques";
    private final JobsManager jobs;
    private final HarborApi api;
    private final Map<Practice, Technique> specs = new EnumMap<>(Practice.class);
    private final Map<UUID, Practice> saving = new java.util.HashMap<>();

    Techniques(JobsManager jobs) {
        this.jobs = jobs;
        this.api = jobs.api();
    }

    void reload() {
        specs.clear();
    }

    public Technique spec(Practice track) {
        return specs.computeIfAbsent(track, t -> Technique.read(jobs.balance().balance(), t));
    }

    public int count(HarborPlayer hp, Practice track) {
        return hp.get(PracticeTotals.COMPONENT).units(track);
    }

    public Optional<TechniqueWindow> window(UUID uuid, Practice track) {
        return api.flags()
                .playerValue(uuid, TechniqueWindow.flag(track))
                .flatMap(TechniqueWindow::decode);
    }

    public Optional<Practice> specialty(HarborPlayer hp) {
        return Practice.specialty(hp.jobTier().level(), hp.jobLine());
    }

    void record(UUID uuid, Practice track, int amount) {
        if (amount <= 0) return;
        var hp = api.players().get(uuid).orElse(null);
        if (hp == null || !track.available(hp.jobTier().level(), hp.jobLine())) return;
        Technique skill = spec(track);
        var old = hp.get(PracticeTotals.COMPONENT);
        int max = skill.goals().getLast();
        var next = old.advance(track, amount, max);
        if (old.equals(next)) return;
        hp.set(PracticeTotals.COMPONENT, next);
        int before = old.units(track);
        int total = next.units(track);
        boolean milestone = skill.stage(total) > skill.stage(before);
        if (total >= max) sync(hp);
        if (before != 0 && !milestone) return;
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) return;
        if (!milestone) {
            invite(player, track);
            return;
        }
        player.sendMessage(
                api.messages()
                        .get(
                                total >= max ? "jobs.technique.mastered" : "jobs.technique.growth",
                                Placeholder.component(
                                        "name", api.messages().get(key(track, "name"))),
                                Placeholder.unparsed(
                                        "duration", Integer.toString(skill.durationAt(total))),
                                Placeholder.unparsed("stage", Integer.toString(skill.stage(total))))
                        .clickEvent(ClickEvent.runCommand("/직업 기술")));
    }

    public static String key(Practice track, String field) {
        return "jobs.technique." + track.key() + "." + field;
    }

    void sync(HarborPlayer hp) {
        api.modifiers().removeSource(hp.uuid(), SOURCE);
        install(hp, Practice.ROD);
        specialty(hp).ifPresent(t -> install(hp, t));
    }

    private void install(HarborPlayer hp, Practice track) {
        Technique skill = spec(track);
        if (count(hp, track) >= skill.goals().getLast()) {
            add(hp.uuid(), skill.mastery(), Optional.empty());
        }
        if (api.infra().role() == ServerRole.LOBBY || saving.get(hp.uuid()) == track) return;
        window(hp.uuid(), track)
                .filter(w -> w.applies(track, hp.jobTier().level(), Instant.now()))
                .ifPresent(w -> add(hp.uuid(), skill.effectsAt(w.tier()), Optional.of(w.ends())));
    }

    private void add(UUID uuid, List<SkillNode.Effect> effects, Optional<Instant> end) {
        for (var effect : effects) {
            api.modifiers()
                    .add(
                            uuid,
                            new Modifier(
                                    effect.stat(),
                                    effect.op(),
                                    effect.valuePerRank(),
                                    SOURCE,
                                    end.orElse(null)));
        }
    }

    public void activate(Player player, boolean common) {
        var hp = api.players().get(player);
        var uuid = hp.uuid();
        var messages = api.messages();
        Practice track = common ? Practice.ROD : specialty(hp).orElse(null);
        if (track == null) {
            messages.send(player, "jobs.technique.unavailable");
            return;
        }
        if (api.infra().role() == ServerRole.LOBBY) {
            messages.send(player, "jobs.technique.lobby");
            return;
        }
        if (player.isDead()
                || player.getGameMode() == GameMode.SPECTATOR
                || api.players().frozen(uuid)
                || jobs.busy().contains(uuid)
                || saving.containsKey(uuid)) {
            messages.send(player, "jobs.invest.busy");
            return;
        }
        Instant now = Instant.now();
        var previous = window(uuid, track).orElse(null);
        if (previous != null && now.isBefore(previous.ready())) {
            messages.send(
                    player,
                    "jobs.technique.wait",
                    Placeholder.unparsed("time", String.valueOf(seconds(now, previous.ready()))));
            return;
        }
        var skill = spec(track);
        int tier = common ? 1 : hp.jobTier().level();
        int count = count(hp, track);
        var use = TechniqueWindow.start(skill, count, tier, now);
        saving.put(uuid, track);
        var _ =
                api.flags()
                        .setPlayer(
                                uuid,
                                FlagService.Scope.SEASON,
                                TechniqueWindow.flag(track),
                                use.encode())
                        .whenCompleteAsync(
                                (_, error) -> {
                                    saving.remove(uuid);
                                    if (error != null)
                                        jobs.log().warn("기술 사용 기록 저장 실패 {}", uuid, error);
                                    var current = api.players().get(uuid).orElse(null);
                                    if (current == null) return;
                                    sync(current);
                                    if (!player.isOnline() || !current.equals(hp)) return;
                                    if (error != null) {
                                        messages.send(player, "jobs.technique.failed");
                                    } else if (track.available(
                                            hp.jobTier().level(), hp.jobLine())) {
                                        messages.send(
                                                player,
                                                "jobs.technique.used",
                                                Placeholder.component(
                                                        "name", messages.get(key(track, "name"))),
                                                Placeholder.unparsed(
                                                        "duration",
                                                        String.valueOf(skill.durationAt(count))),
                                                Placeholder.unparsed(
                                                        "cooldown",
                                                        String.valueOf(skill.cooldown())));
                                        messages.send(player, key(track, "use"));
                                    }
                                },
                                jobs.tasks().main());
    }

    public static long seconds(Instant from, Instant until) {
        return Math.max(0, Math.ceilDiv(until.toEpochMilli() - from.toEpochMilli(), 1000L));
    }

    private void invite(Player player, Practice track) {
        player.sendMessage(
                api.messages()
                        .get(
                                "jobs.technique.invite",
                                Placeholder.component(
                                        "name", api.messages().get(key(track, "name"))),
                                Placeholder.component("use", api.messages().get(key(track, "use"))))
                        .clickEvent(ClickEvent.runCommand("/직업 기술")));
    }

    private void welcome(UUID id) {
        var player = Bukkit.getPlayer(id);
        if (player != null)
            specialty(api.players().get(player)).ifPresent(track -> invite(player, track));
    }

    @EventHandler
    public void advanced(JobAdvancedEvent event) {
        welcome(event.player());
    }

    @EventHandler
    public void changed(JobLineChangedEvent event) {
        welcome(event.player());
    }
}
