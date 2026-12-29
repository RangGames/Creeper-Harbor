package wiki.creeper.harbor.collection.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.slf4j.Logger;
import wiki.creeper.harbor.collection.api.AquariumService.Status;
import wiki.creeper.harbor.collection.api.event.AquariumStageChangedEvent;
import wiki.creeper.harbor.collection.aquarium.AquariumTanks;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.data.CollectionRepository;
import wiki.creeper.harbor.collection.data.CollectionRepository.AquariumState;
import wiki.creeper.harbor.collection.data.CollectionRepository.SpeciesRow;
import wiki.creeper.harbor.collection.service.AquariumManager.AquariumUpdated;
import wiki.creeper.harbor.collection.view.AquariumView;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.redis.Channels;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.task.Tasks;

/** Serializes aquarium snapshots and arbitrates stage changes under the donation row lock. */
final class AquariumProgress {
    private static final String SOURCE = "aquarium_stage";
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final AquariumTanks tanks;
    private boolean readOnly;
    private boolean stopped;
    private boolean queued;
    private boolean broadcast;
    private CompletableFuture<Boolean> tail = CompletableFuture.completedFuture(false);
    private volatile Status status = new Status(0, 0, 0, 0, 0);
    private volatile Set<FishId> donated = Set.of();

    record Participation(int goal, Map<FishId, Integer> credits, int earned, int total) {
        static Participation count(int goal, Set<FishId> visible, Map<FishId, Integer> donors) {
            var counts = new java.util.HashMap<FishId, Integer>();
            int earned = 0;
            for (var fish : visible) {
                int count = Math.min(goal, donors.getOrDefault(fish, 0));
                counts.put(fish, count);
                earned += count;
            }
            return new Participation(goal, Map.copyOf(counts), earned, visible.size() * goal);
        }

        double rate() {
            return total == 0 ? 0 : (double) earned / total;
        }

        boolean needed(FishId fish) {
            return credits.getOrDefault(fish, 0) < goal;
        }
    }

    private Participation participation = Participation.count(1, Set.of(), Map.of());

    Participation participation() {
        return participation;
    }

    record Snapshot(
            AquariumState state,
            List<SpeciesRow> species,
            Participation participation,
            boolean raised) {}

    AquariumProgress(HarborApi api, Tasks tasks, Logger log, AquariumTanks tanks) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.tanks = tanks;
    }

    void start(boolean readOnly) {
        this.readOnly = readOnly;
        refresh(false);
        api.bus()
                .subscribe(
                        AquariumManager.UPDATES,
                        envelope -> {
                            if (!envelope.server().equals(api.infra().serverId())) {
                                tasks.main().execute(() -> refresh(false));
                            }
                        });
        // Repair missed pub/sub updates and interrupted flag writes without a restart.
        var _ = tasks.timer(20L * 300, 20L * 300, () -> refresh(false));
    }

    void stop() {
        stopped = true;
        api.modifiers().removeGlobalSource(SOURCE);
    }

    Status status() {
        return status;
    }

    Set<FishId> donated() {
        return donated;
    }

    void note(List<AquariumTx.Specimen> batch) {
        Set<FishId> next = new HashSet<>(donated);
        batch.forEach(f -> next.add(f.fish()));
        donated = Set.copyOf(next);
        refresh(true);
    }

    /** Collapse simultaneous reloads, without losing the last update during an in-flight read. */
    void refresh(boolean publish) {
        if (stopped) return;
        broadcast |= publish;
        if (queued) return;
        queued = true;
        var _ = submit(false, 0, true);
    }

    CompletableFuture<Boolean> force(int target) {
        if (readOnly
                || target <= 0
                || rules().stages().stream().noneMatch(s -> s.stage() == target))
            return CompletableFuture.completedFuture(false);
        return submit(false, target, false);
    }

    CompletableFuture<Void> recount() {
        if (readOnly)
            return CompletableFuture.failedFuture(new IllegalStateException("View-only aquarium"));
        return submit(true, 0, false).thenAccept(ignored -> {});
    }

    private AquariumRules rules() {
        return api.content().snapshot().single(AquariumRules.TYPE);
    }

    private CompletableFuture<Boolean> submit(boolean recount, int force, boolean automatic) {
        tail =
                tail.handle((v, ex) -> false)
                        .thenComposeAsync(
                                ignored -> {
                                    if (stopped) return CompletableFuture.completedFuture(false);
                                    boolean publish = !automatic || broadcast;
                                    if (automatic) {
                                        queued = false;
                                        broadcast = false;
                                    }
                                    SeasonId season = api.infra().season();
                                    AquariumRules rules = rules();
                                    Set<FishId> visible = new HashSet<>();
                                    for (FishDef fish :
                                            api.content().snapshot().all(FishDef.TYPE).values()) {
                                        if (AquariumManager.donatableFish(fish, season.value()))
                                            visible.add(fish.id());
                                    }
                                    return api.database()
                                            .async(
                                                    c ->
                                                            load(
                                                                    c, season, rules, visible,
                                                                    readOnly, recount, force))
                                            .thenApplyAsync(
                                                    snapshot -> {
                                                        if (stopped
                                                                || !season.equals(
                                                                        api.infra().season()))
                                                            return false;
                                                        apply(season, rules, snapshot, publish);
                                                        return snapshot.raised();
                                                    },
                                                    tasks.main());
                                },
                                tasks.main());
        var _ =
                tail.whenComplete(
                        (ok, error) -> {
                            if (error != null) log.error("수족관 상태를 갱신하지 못했습니다.", error);
                        });
        return tail;
    }

    static Snapshot load(
            Connection c,
            SeasonId season,
            AquariumRules rules,
            Set<FishId> visible,
            boolean readOnly,
            boolean recount,
            int force)
            throws SQLException {
        if (!readOnly) {
            AquariumTx.lockSeason(c, season);
            if (recount) CollectionRepository.recount(c, season);
        }
        var current = CollectionRepository.aquarium(c, season);
        var rows =
                CollectionRepository.species(c, season).stream()
                        .filter(row -> visible.contains(row.fish()))
                        .toList();
        var tally =
                Participation.count(
                        CollectionRepository.donorGoal(c, season, rules.donorsPerSpecies()),
                        visible,
                        CollectionRepository.donorsByFish(c, season));
        int target = current.stage();
        if (!readOnly) {
            for (var stage : rules.stages()) {
                boolean earned =
                        tally.total() > 0
                                && tally.earned()
                                        >= AquariumView.needed(stage.rate(), tally.total());
                if (earned || stage.stage() == force) target = Math.max(target, stage.stage());
            }
        }
        boolean raised =
                target > current.stage() && CollectionRepository.raiseStage(c, season, target);
        return new Snapshot(
                new AquariumState(current.points(), rows.size(), raised ? target : current.stage()),
                rows,
                tally,
                raised);
    }

    private void apply(SeasonId season, AquariumRules rules, Snapshot snapshot, boolean publish) {
        var data = snapshot.state();
        int stage = data.stage();
        participation = snapshot.participation();
        status =
                new Status(
                        data.points(),
                        data.speciesCount(),
                        participation.credits().size(),
                        participation.rate(),
                        stage);
        Set<FishId> ids = new HashSet<>();
        snapshot.species().forEach(r -> ids.add(r.fish()));
        donated = Set.copyOf(ids);
        api.modifiers().removeGlobalSource(SOURCE);
        for (var s : rules.stages()) {
            if (s.stage() > stage) continue;
            for (var bonus : s.modifiers()) {
                api.modifiers().addGlobal(Modifier.add(bonus.stat(), bonus.value(), SOURCE));
            }
            if (!readOnly && !s.flag().isEmpty() && !api.flags().hasServer(s.flag())) {
                var _ =
                        api.flags()
                                .setServer(s.flag(), "1", true)
                                .exceptionally(
                                        ex -> {
                                            log.error("수족관 단계 플래그 갱신 실패: {}", s.flag(), ex);
                                            return null;
                                        });
            }
        }
        if (readOnly) return;
        if (snapshot.raised()) {
            Bukkit.getPluginManager()
                    .callEvent(new AquariumStageChangedEvent(season.value(), stage));
            var msg =
                    api.messages()
                            .get(
                                    "collection.announce.aquarium_stage",
                                    Placeholder.unparsed("stage", String.valueOf(stage)));
            api.bus()
                    .publish(
                            Channels.ANNOUNCEMENTS,
                            new Channels.Announcement(MiniMessage.miniMessage().serialize(msg)));
        }
        if (publish || snapshot.raised())
            api.bus()
                    .publish(
                            AquariumManager.UPDATES,
                            new AquariumUpdated(season.value(), data.speciesCount(), stage));
        tanks.update(snapshot.species(), stage);
    }
}
