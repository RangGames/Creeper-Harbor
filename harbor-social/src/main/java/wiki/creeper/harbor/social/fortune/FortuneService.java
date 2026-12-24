package wiki.creeper.harbor.social.fortune;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemReceipt;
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
                store.reading(uuid, d, social.api().content().snapshot()),
                f -> {
                    if (f.isPresent() && d.equals(day()) && cached(uuid).isEmpty()) {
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

    /** Only shell interactions can create a reading. */
    void read(
            Player player,
            boolean atShell,
            Consumer<Fortune> existingReading,
            Consumer<LocalDate> ready) {
        Optional<Fortune> known = cached(player.getUniqueId());
        if (known.isPresent()) {
            existingReading.accept(known.get());
            return;
        }
        UUID uuid = player.getUniqueId();
        LocalDate d = day();
        social.then(
                player,
                store.reading(uuid, d, social.api().content().snapshot()),
                existing -> {
                    if (!d.equals(day())) return;
                    if (existing.isPresent()) {
                        Fortune f = cached(uuid).orElse(existing.get());
                        remember(player, f);
                        existingReading.accept(f);
                        return;
                    }
                    if (!atShell || !shellServer()) {
                        social.send(player, "social.fortune.not_drawn");
                        return;
                    }
                    ready.accept(d);
                });
    }

    private record Context(Set<String> caught, boolean twoFair) {}

    void draw(Player player, LocalDate d, FortuneRoll.Picks picks, Consumer<Fortune> reveal) {
        if (!shellServer() || !d.equals(day())) {
            social.send(player, "social.fortune.not_drawn");
            return;
        }
        UUID uuid = player.getUniqueId();
        CompletableFuture<Set<String>> caught =
                collection
                        ? CollectionPool.caught(social.api(), uuid)
                        : CompletableFuture.completedFuture(Set.of());
        social.then(
                player,
                caught.thenCombine(store.lastTwoFair(uuid, d), Context::new),
                ctx -> {
                    if (!d.equals(day())) return;
                    Fortune rolled = roll(uuid, d, ctx.caught(), picks, ctx.twoFair());
                    social.then(
                            player,
                            store.insert(uuid, rolled, bal().charmEvery()),
                            drawn -> {
                                if (!d.equals(day())) return;
                                remember(player, drawn.fortune());
                                if (drawn.fresh()) {
                                    stamp(player, drawn.fortune(), drawn.stats());
                                }
                                reveal.accept(drawn.fortune());
                            });
                });
    }

    private void remember(Player player, Fortune f) {
        today.put(player.getUniqueId(), f);
        apply(player);
    }

    private Fortune roll(
            UUID uuid, LocalDate d, Set<String> caught, FortuneRoll.Picks picks, boolean twoFair) {
        FortuneRoll.Target target =
                FortuneRoll.target(
                        social.api().content().snapshot().all(FishDef.TYPE).values(),
                        caught,
                        null,
                        uuid,
                        d);
        FortuneBalance b = bal();
        return FortuneRoll.roll(
                text.rules(),
                uuid,
                d,
                target.candidates(),
                List.of(target.region()),
                FortuneRoll.firstHour(b.hourFrom(), social.api().time().now().getHour()),
                b.hourTo(),
                b.numberMax(),
                picks,
                twoFair);
    }

    /** A stamp for a fresh draw, and what the stamps give. */
    private void stamp(Player player, Fortune f, FortuneStore.Stats s) {
        UUID uuid = player.getUniqueId();
        FortuneBalance b = bal();
        boolean great = f.grade().equals(FortuneRules.GREAT);
        flag(uuid, "fortune/first");
        social.send(player, "social.fortune.stamp", Social.text("count", s.stamps()));
        if (b.charmEvery() > 0 && s.stamps() % b.charmEvery() == 0) {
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
    }

    private void giveItem(Player player, String item) {
        social.api()
                .furniture()
                .furnitureItem(wiki.creeper.harbor.common.id.HarborId.parse(item))
                .ifPresent(
                        stack -> {
                            ItemReceipt.withDrop(social.api().messages(), player, stack)
                                    .values()
                                    .forEach(
                                            left ->
                                                    player.getWorld()
                                                            .dropItemNaturally(
                                                                    player.getLocation(), left));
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
        bal().bonus(f.focus(), multiplier(f))
                .ifPresent(
                        bonus ->
                                api.modifiers()
                                        .add(
                                                uuid,
                                                Modifier.add(
                                                                StatKey.of(bonus.stat()),
                                                                bonus.amount(),
                                                                SRC)
                                                        .until(untilReset())));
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
                    if (!u.day().equals(day())
                            || cached(uuid)
                                    .map(current -> current.progress() >= u.progress())
                                    .orElse(false)) return;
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
        if (f.luckyCatches() >= b.luckyFishDailyMax() || b.luckyFishScales() <= 0) return;
        AtomicInteger count = new AtomicInteger();
        LedgerEntry reward =
                new LedgerEntry(
                        uuid,
                        Currency.MULBINEUL,
                        b.luckyFishScales(),
                        LedgerReason.FORTUNE,
                        "fortune:" + f.day() + ":" + UUID.randomUUID());
        social.then(
                player,
                social.api()
                        .currency()
                        .atomic(
                                List.of(reward),
                                c ->
                                        count.set(
                                                FortuneStore.luckyCatch(
                                                        c,
                                                        uuid,
                                                        f.day(),
                                                        fishId,
                                                        b.luckyFishDailyMax()))),
                result -> {
                    if (result instanceof Result.Err<List<Long>, LedgerError> error) {
                        if (error.error() != LedgerError.REJECTED)
                            social.send(player, "social.error");
                        return;
                    }
                    int n = count.get();
                    cached(uuid)
                            .filter(current -> current.day().equals(f.day()))
                            .ifPresent(
                                    current ->
                                            today.put(
                                                    uuid,
                                                    current.withLuckyCatches(
                                                            Math.max(n, current.luckyCatches()))));
                    social.send(
                            player,
                            "social.fortune.lucky_fish",
                            Social.text("fish", text.fishName(f.fish())),
                            Social.text("scales", b.luckyFishScales()),
                            Social.text("count", n),
                            Social.text("max", b.luckyFishDailyMax()));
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
                    cached(uuid)
                            .filter(current -> current.day().equals(f.day()))
                            .ifPresent(current -> today.put(uuid, current.withBragged()));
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
