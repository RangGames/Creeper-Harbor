package wiki.creeper.harbor.social.fortune;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;
import wiki.creeper.harbor.social.friend.FriendService;

/**
 * Today's fortune: drawing at the shell (lobby), the day's bonuses as modifiers until the daily
 * reset on every server, the lucky fish, place and hour, the bad-luck mission, stamps, bragging and
 * compatibility. Main thread.
 */
public final class FortuneService {

    private static final String SRC = "fortune";
    private static final String SRC_PLACE = "fortune_place";
    private static final String SRC_HOUR = "fortune_hour";
    private static final String SRC_MATCH = "fortune_match";

    private static final String HARBOR_REGION = "harbor:region/harbor";

    private final Social social;
    private final FortuneStore store;
    private final FortuneText text;
    private final FriendService friends;
    private final boolean collection;
    private final boolean world;
    private final boolean season;

    /** Today's fortune of players on this server. */
    private final Map<UUID, Fortune> today = new HashMap<>();

    /** Friends with a good match today. */
    private final Map<UUID, Set<UUID>> matched = new HashMap<>();

    /** Tick bonuses that are on now. */
    private final Map<UUID, Set<String>> on = new HashMap<>();

    public FortuneService(Social social, FortuneStore store, FriendService friends) {
        this.social = social;
        this.store = store;
        this.text = new FortuneText(social);
        this.friends = friends;
        this.collection = Bukkit.getPluginManager().isPluginEnabled("Harbor-Collection");
        this.world = Bukkit.getPluginManager().isPluginEnabled("Harbor-World");
        this.season = Bukkit.getPluginManager().isPluginEnabled("Harbor-Season");
    }

    FortuneText text() {
        return text;
    }

    FortuneStore store() {
        return store;
    }

    Social social() {
        return social;
    }

    FriendService friends() {
        return friends;
    }

    FortuneBalance bal() {
        return FortuneBalance.of(social.api().content().snapshot().single(Balance.TYPE));
    }

    LocalDate day() {
        return social.api().time().gameDay();
    }

    /** Whether this server's shells read fortunes. */
    public boolean shellServer() {
        return social.api().infra().serverId().equals(bal().shellServer());
    }

    /** Today's fortune if the player has drawn it (cached on this server). */
    public Optional<Fortune> cached(UUID player) {
        Fortune f = today.get(player);
        return f != null && f.day().equals(day()) ? Optional.of(f) : Optional.empty();
    }

    // ------------------------------------------------------------------ join · quit

    public void load(Player player) {
        UUID uuid = player.getUniqueId();
        LocalDate d = day();
        social.then(
                player,
                store.get(uuid, d),
                f -> {
                    if (f.isPresent()) {
                        today.put(uuid, f.get());
                        apply(player);
                    }
                });
        social.then(
                player,
                store.matches(uuid, d, bal().matchMinScore()),
                list -> {
                    Set<UUID> set = new HashSet<>();
                    list.forEach(m -> set.add(m.other()));
                    matched.put(uuid, set);
                });
    }

    public void quit(UUID player) {
        today.remove(player);
        matched.remove(player);
        on.remove(player);
    }

    // ------------------------------------------------------------------ drawing

    private record Loaded(Optional<Fortune> existing, Set<String> caught) {}

    /** Draws today's fortune (or reads the one drawn already). */
    void draw(Player player, Consumer<FortuneStore.Drawn> then) {
        UUID uuid = player.getUniqueId();
        LocalDate d = day();
        CompletableFuture<Set<String>> caught =
                collection
                        ? CollectionPool.caught(social.api(), uuid)
                        : CompletableFuture.completedFuture(Set.of());
        social.then(
                player,
                store.get(uuid, d).thenCombine(caught, Loaded::new),
                pair -> {
                    Optional<Fortune> existing = pair.existing();
                    if (existing.isPresent()) {
                        remember(player, existing.get());
                        then.accept(new FortuneStore.Drawn(existing.get(), false));
                        return;
                    }
                    Set<String> caughtIds = pair.caught();
                    Fortune rolled = roll(uuid, d, caughtIds);
                    CompletableFuture<Fortune> charmed =
                            rolled.grade().equals(FortuneRules.BAD)
                                    ? store.useCharm(uuid)
                                            .thenApply(
                                                    used ->
                                                            used
                                                                    ? FortuneRoll.charmed(rolled)
                                                                    : rolled)
                                    : CompletableFuture.completedFuture(rolled);
                    social.then(
                            player,
                            charmed.thenCompose(f -> store.insert(uuid, f)),
                            drawn -> {
                                remember(player, drawn.fortune());
                                if (drawn.fresh()) {
                                    stamp(player, drawn.fortune());
                                }
                                then.accept(drawn);
                            });
                });
    }

    private void remember(Player player, Fortune f) {
        today.put(player.getUniqueId(), f);
        apply(player);
    }

    private Fortune roll(UUID uuid, LocalDate d, Set<String> caught) {
        ContentSnapshot snap = social.api().content().snapshot();
        Map<String, FishDef> fish = new HashMap<>();
        snap.all(FishDef.TYPE).values().forEach(f -> fish.put(f.id().toString(), f));
        // Regions the player has fished in (the harbor always)
        Set<String> places = new TreeSet<>();
        places.add(HARBOR_REGION);
        for (String id : caught) {
            FishDef f = fish.get(id);
            if (f != null) {
                places.add(f.region().toString());
            }
        }
        List<String> pool = new ArrayList<>();
        for (FishDef f : fish.values()) {
            if (places.contains(f.region().toString())
                    && !f.grade().isAtLeast(Grade.EPIC)
                    && f.unlockFlag() == null
                    && !f.releaseOnly()
                    && f.season() == 0) {
                pool.add(f.id().toString());
            }
        }
        pool.sort(null);
        FortuneBalance b = bal();
        return FortuneRoll.roll(
                text.rules(),
                uuid,
                d,
                pool,
                new ArrayList<>(places),
                b.hourFrom(),
                b.hourTo(),
                b.numberMax());
    }

    /** A stamp for a fresh draw, and what the stamps give. */
    private void stamp(Player player, Fortune f) {
        UUID uuid = player.getUniqueId();
        FortuneBalance b = bal();
        boolean great = f.grade().equals(FortuneRules.GREAT);
        flag(uuid, "fortune/first");
        social.then(
                player,
                store.add(uuid, 1, 0, great ? 1 : 0, 0),
                s -> {
                    social.send(player, "social.fortune.stamp", Social.text("count", s.stamps()));
                    if (b.charmEvery() > 0 && s.stamps() % b.charmEvery() == 0) {
                        var _ = store.add(uuid, 0, 1, 0, 0);
                        social.send(player, "social.fortune.stamp_charm");
                    }
                    if (s.stamps() == b.titleAt() && season) {
                        SeasonTitleGrant.grant(social.api(), uuid, b.title(), "fortune:stamps");
                        social.send(player, "social.fortune.stamp_title");
                    }
                    if (s.stamps() == b.furnitureAt() && !b.furnitureItem().isBlank()) {
                        giveItem(player, b.furnitureItem());
                    }
                    if (great && s.great() >= b.achievementCount()) {
                        flag(uuid, "fortune/great_" + b.achievementCount());
                    }
                });
    }

    private void giveItem(Player player, String item) {
        social.api()
                .furniture()
                .furnitureItem(wiki.creeper.harbor.common.id.HarborId.parse(item))
                .ifPresent(
                        stack -> {
                            player.getInventory()
                                    .addItem(stack)
                                    .values()
                                    .forEach(
                                            left ->
                                                    player.getWorld()
                                                            .dropItemNaturally(
                                                                    player.getLocation(), left));
                            social.send(player, "social.fortune.stamp_furniture");
                        });
    }

    private void flag(UUID uuid, String name) {
        var _ = social.api().flags().setPlayer(uuid, FlagService.Scope.PERM, name);
    }

    // ------------------------------------------------------------------ bonuses

    private double multiplier(Fortune f) {
        return text.rules()
                .grade(f.effectiveGrade())
                .map(FortuneRules.Grade::multiplier)
                .orElse(1.0);
    }

    private Instant untilReset() {
        return social.api().time().nextDailyReset().toInstant();
    }

    /** Puts the day's focus bonus on (or takes it off). */
    void apply(Player player) {
        UUID uuid = player.getUniqueId();
        HarborApi api = social.api();
        api.modifiers().removeSource(uuid, SRC);
        Optional<Fortune> found = cached(uuid);
        if (found.isEmpty()) {
            return;
        }
        Fortune f = found.get();
        double m = multiplier(f);
        if (m <= 0) {
            return;
        }
        FortuneBalance b = bal();
        switch (f.focus()) {
            case "fishing" ->
                    api.modifiers()
                            .add(
                                    uuid,
                                    Modifier.add(
                                                    StatKey.of("size_luck"),
                                                    b.fishingSizeLuck() * m,
                                                    SRC)
                                            .until(untilReset()));
            case "wealth" ->
                    api.modifiers()
                            .add(
                                    uuid,
                                    Modifier.add(
                                                    StatKey.of("sell_price"),
                                                    b.wealthSellPrice() * m,
                                                    SRC)
                                            .until(untilReset()));
            default -> {
                // bond works on hearts; craft and adventure wait for cooking and treasure
            }
        }
    }

    /**
     * Every few seconds: lucky place, lucky hour, a matched friend nearby; the day rolling over.
     */
    public void tick() {
        LocalDate d = day();
        FortuneBalance b = bal();
        int hour = social.api().time().now().getHour();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID uuid = p.getUniqueId();
            Fortune f = today.get(uuid);
            if (f == null) {
                continue;
            }
            if (!f.day().equals(d)) {
                today.remove(uuid);
                matched.remove(uuid);
                social.api().modifiers().removeSource(uuid, SRC);
                set(p, SRC_PLACE, false, "rare_weight", 0);
                set(p, SRC_HOUR, false, "size_luck", 0);
                set(p, SRC_MATCH, false, "size_luck", 0);
                continue;
            }
            boolean lucky = !f.missionOpen();
            String place = f.place();
            boolean inPlace =
                    lucky
                            && world
                            && place != null
                            && WorldRegion.current(social.api(), uuid)
                                    .map(place::equals)
                                    .orElse(false);
            set(p, SRC_PLACE, inPlace, "rare_weight", b.placeRareWeight());
            set(p, SRC_HOUR, lucky && hour == f.hour(), "size_luck", b.hourSizeLuck());
            set(p, SRC_MATCH, nearMatch(p, b.matchRange()), "size_luck", b.matchSizeLuck());
        }
    }

    private boolean nearMatch(Player p, double range) {
        Set<UUID> set = matched.get(p.getUniqueId());
        if (set == null || set.isEmpty()) {
            return false;
        }
        for (UUID other : set) {
            Player o = Bukkit.getPlayer(other);
            if (o == null || !o.getWorld().equals(p.getWorld())) {
                continue;
            }
            double dx = o.getX() - p.getX();
            double dy = o.getY() - p.getY();
            double dz = o.getZ() - p.getZ();
            if (dx * dx + dy * dy + dz * dz <= range * range) {
                return true;
            }
        }
        return false;
    }

    private void set(Player p, String source, boolean wanted, String stat, double value) {
        UUID uuid = p.getUniqueId();
        Set<String> now = on.computeIfAbsent(uuid, k -> new HashSet<>());
        if (wanted == now.contains(source)) {
            return;
        }
        if (wanted) {
            social.api()
                    .modifiers()
                    .add(uuid, Modifier.add(StatKey.of(stat), value, source).until(untilReset()));
            now.add(source);
            social.api()
                    .ui()
                    .actionBar(p, social.api().messages().get("social.fortune.tick_" + source));
        } else {
            social.api().modifiers().removeSource(uuid, source);
            now.remove(source);
        }
    }

    // ------------------------------------------------------------------ mission · lucky fish

    /** Progress of the bad-luck mission (release · heart · talk). */
    public void mission(Player player, String kind, int n) {
        UUID uuid = player.getUniqueId();
        Optional<Fortune> found = cached(uuid);
        if (found.isEmpty() || !found.get().missionOpen() || !kind.equals(found.get().mission())) {
            return;
        }
        Fortune f = found.get();
        Optional<FortuneRules.Mission> mission = text.rules().mission(kind);
        if (mission.isEmpty()) {
            return;
        }
        FortuneRules.Mission m = mission.get();
        social.then(
                player,
                store.progress(uuid, f.day(), kind, n, m.count()),
                updated -> {
                    if (updated.isEmpty()) {
                        return;
                    }
                    Fortune u = updated.get();
                    today.put(uuid, u);
                    if (!u.cleared()) {
                        social.api()
                                .ui()
                                .actionBar(
                                        player,
                                        social.api()
                                                .messages()
                                                .get(
                                                        "social.fortune.mission_progress",
                                                        Social.text("progress", u.progress()),
                                                        Social.text("count", m.count())));
                        return;
                    }
                    apply(player);
                    social.send(player, "social.fortune.mission_cleared");
                    player.playSound(player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
                    FortuneBalance b = bal();
                    social.then(
                            player,
                            store.add(uuid, 0, 0, 0, 1),
                            s -> {
                                if (s.cleared() >= b.achievementCount()) {
                                    flag(uuid, "fortune/cleared_" + b.achievementCount());
                                }
                            });
                });
    }

    /** A catch: the lucky fish pays a few sea scales (a few times a day). */
    public void caught(Player player, String fishId) {
        UUID uuid = player.getUniqueId();
        Optional<Fortune> found = cached(uuid);
        if (found.isEmpty() || found.get().missionOpen() || !fishId.equals(found.get().fish())) {
            return;
        }
        Fortune f = found.get();
        FortuneBalance b = bal();
        social.then(
                player,
                store.luckyCatch(uuid, f.day(), b.luckyFishDailyMax()),
                n -> {
                    if (n <= 0) {
                        return;
                    }
                    today.put(uuid, f.withLuckyCatches(n));
                    var _ =
                            social.api()
                                    .currency()
                                    .give(
                                            uuid,
                                            Currency.MULBINEUL,
                                            b.luckyFishScales(),
                                            LedgerReason.FORTUNE,
                                            "fortune:" + uuid + ":" + f.day() + ":" + n);
                    social.send(
                            player,
                            "social.fortune.lucky_fish",
                            Social.text("fish", text.fishName(f.fish())),
                            Social.text("scales", b.luckyFishScales()));
                    player.playSound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.5f, 1.8f);
                });
    }

    /** A heart was given: the heart mission, and friendship points (more on a bond day). */
    public void heartGiven(Player giver, UUID target) {
        mission(giver, "heart", 1);
        if (!friends.areFriends(giver.getUniqueId(), target)) {
            return;
        }
        boolean bond =
                cached(giver.getUniqueId())
                        .map(f -> f.focus().equals("bond") && !f.missionOpen())
                        .orElse(false);
        var _ =
                friends.store()
                        .addPoints(giver.getUniqueId(), target, bond ? bal().bondPoints() : 1);
    }

    /** A Sora Talk message was sent. */
    public void talkSent(Player sender) {
        mission(sender, "talk", 1);
    }

    // ------------------------------------------------------------------ sharing

    /** Tells every server's chat about today's fortune (once a day). */
    void brag(Player player) {
        UUID uuid = player.getUniqueId();
        Optional<Fortune> found = cached(uuid);
        if (found.isEmpty()) {
            return;
        }
        Fortune f = found.get();
        social.then(
                player,
                store.brag(uuid, f.day()),
                ok -> {
                    if (!ok) {
                        social.send(player, "social.fortune.brag_already");
                        return;
                    }
                    today.put(uuid, f.withBragged());
                    social.api()
                            .bus()
                            .publish(
                                    SocialBus.FORTUNE,
                                    new SocialBus.FortuneBrag(player.getName(), text.summary(f)));
                });
    }

    public void onBrag(SocialBus.FortuneBrag event) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            social.send(
                    p,
                    "social.fortune.brag_broadcast",
                    Social.name(event.name()),
                    Social.text("text", event.text()));
        }
    }

    /** Compatibility with a friend; both must have drawn today. */
    void match(Player player, PlayerRef friend, Consumer<Integer> then) {
        UUID uuid = player.getUniqueId();
        Optional<Fortune> mine = cached(uuid);
        if (mine.isEmpty()) {
            return;
        }
        LocalDate d = mine.get().day();
        social.then(
                player,
                store.get(friend.uuid(), d),
                theirs -> {
                    if (theirs.isEmpty()) {
                        social.send(
                                player,
                                "social.fortune.match_not_drawn",
                                Social.name(friend.name()));
                        return;
                    }
                    int score = FortuneRoll.match(uuid, friend.uuid(), mine.get(), theirs.get());
                    var _ = store.match(d, uuid, friend.uuid(), score);
                    if (score >= bal().matchMinScore()) {
                        matched.computeIfAbsent(uuid, k -> new HashSet<>()).add(friend.uuid());
                        Set<UUID> other = matched.get(friend.uuid());
                        if (other != null) {
                            other.add(uuid);
                        }
                    }
                    then.accept(score);
                });
    }

    /** The bonus line of a compatibility score, or null below the threshold. */
    @Nullable String matchBonus(int score) {
        return score >= bal().matchMinScore() ? "social.fortune.match_bonus" : null;
    }
}
