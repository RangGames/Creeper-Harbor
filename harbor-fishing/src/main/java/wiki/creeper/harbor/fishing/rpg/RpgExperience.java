package wiki.creeper.harbor.fishing.rpg;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.fishing.api.event.RedCrabDefeatedEvent;
import wiki.creeper.harbor.fishing.session.FishingManager;
import wiki.creeper.harbor.jobs.api.ExpGrant;
import wiki.creeper.harbor.jobs.api.ExpSource;
import wiki.creeper.harbor.jobs.api.JobsService;

/** One encounter. Only effective damage counts, including the final hit. */
final class RpgExperience {
    private static final int CRAB_LEVEL = 1;
    private final Map<UUID, Integer> damage = new LinkedHashMap<>();

    void record(UUID player, int amount) {
        if (amount > 0) damage.merge(player, amount, Integer::sum);
    }

    // One roll for the whole fight. Ties go to the first contributor.
    @Nullable UUID dropWinner(Balance balance, int roll) {
        if (roll >= Math.clamp(balance.integer("rpg.crab_drop_percent", 30), 0, 100)) return null;
        UUID winner = null;
        int best = 0;
        for (var entry : damage.entrySet()) {
            if (entry.getValue() > best) {
                best = entry.getValue();
                winner = entry.getKey();
            }
        }
        return winner;
    }

    Share goldShare(Balance balance, UUID id, int maxHealth, int carry) {
        double pool = Math.clamp(balance.number("rpg.crab_gold", 1.5), 0.0, 1_000_000.0);
        long units =
                carry + Math.round(pool * Share.SCALE * damage.getOrDefault(id, 0) / maxHealth);
        return new Share(units / Share.SCALE, (int) (units % Share.SCALE));
    }

    void reset() {
        damage.clear();
    }

    record Share(long whole, int remainder) {
        static final int SCALE = 1_000_000;
    }

    static int percent(Balance b, int gap) {
        if (gap >= b.integer("rpg.exp.stop_gap", 16)) return 0;
        if (gap >= b.integer("rpg.exp.high_gap", 11))
            return Math.clamp(b.integer("rpg.exp.high_percent", 30), 0, 100);
        if (gap >= b.integer("rpg.exp.low_gap", 6))
            return Math.clamp(b.integer("rpg.exp.low_percent", 70), 0, 100);
        return 100;
    }

    Share share(Balance b, UUID id, int maxHealth, int level, boolean first, int carry) {
        int base = Math.clamp(b.integer("rpg.exp.crab", 1), 0, 1_000_000);
        int factor = first ? Math.clamp(b.integer("rpg.exp.first_multiplier", 5), 1, 100) : 1;
        double fraction = (double) damage.getOrDefault(id, 0) / maxHealth;
        long units =
                carry
                        + Math.round(
                                (double) base
                                        * factor
                                        * percent(b, level - CRAB_LEVEL)
                                        * fraction
                                        * (Share.SCALE / 100));
        return new Share(units / Share.SCALE, (int) (units % Share.SCALE));
    }

    void finish(
            HarborApi api,
            JobsService jobs,
            Balance b,
            Location center,
            int maxHealth,
            CrabLoot loot,
            UUID hitbox) {
        UUID winner = dropWinner(b, ThreadLocalRandom.current().nextInt(100));
        for (UUID id : damage.keySet()) {
            var player = Bukkit.getPlayer(id);
            if (player == null
                    || !player.isOnline()
                    || player.isDead()
                    || (player.getGameMode() != GameMode.SURVIVAL
                            && player.getGameMode() != GameMode.ADVENTURE)
                    || !player.getWorld().equals(center.getWorld())
                    || !CrabMotion.withinLeash(
                            Objects.requireNonNull(player.getLocation()).distanceSquared(center)))
                continue;
            var loaded = api.players().get(id);
            if (loaded.isEmpty()) continue;
            Bukkit.getPluginManager().callEvent(new RedCrabDefeatedEvent(player));
            // Loot is independent of level-based XP reduction and fractional XP carry.
            if (id.equals(winner)) loot.drop(player);
            var hp = loaded.get();
            var data = hp.get(FishingManager.COMPONENT);
            Share gold = goldShare(b, id, maxHealth, data.rpgGoldRemainder());
            if (gold.remainder() != data.rpgGoldRemainder())
                hp.set(FishingManager.COMPONENT, data.withGoldRemainder(gold.remainder()));
            if (gold.whole() > 0) loot.pay(player, gold.whole(), hitbox);
            boolean first = !data.crabDefeated();
            Share reward = share(b, id, maxHealth, hp.level(), first, data.rpgRemainder());
            if (reward.whole() == 0 && reward.remainder() == data.rpgRemainder()) continue;
            long granted =
                    reward.whole() == 0
                            ? 0
                            : jobs.grantExp(
                                    id, ExpGrant.of(ExpSource.RPG, (double) reward.whole()));
            if (reward.whole() > 0 && granted <= 0) continue;
            hp.set(
                    FishingManager.COMPONENT,
                    hp.get(FishingManager.COMPONENT).withCrabReward(reward.remainder()));
            if (first) api.players().saveSoon(id);
            if (granted > 0)
                api.ui()
                        .actionBar(
                                player,
                                api.messages()
                                        .get(
                                                first ? "rpg.first_exp" : "rpg.exp",
                                                Placeholder.unparsed(
                                                        "amount", Long.toString(granted))));
        }
        reset();
    }
}
