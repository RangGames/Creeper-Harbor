package wiki.creeper.harbor.boss.encounter;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;

/**
 * Where the boss rework (proposed) plugs into {@link Encounter}'s life: departure (hard mode HP,
 * this week's twist), the per-tick work of knock-downs, the moving deck, camera shots, role actions
 * and the signature mechanic, a player leaving, the cleanup, and the HUD's right bar. The
 * collaborators live on the encounter ({@code downs}, {@code roles}, {@code ship}, {@code
 * mechanic}, {@code camera}, {@code tug}); {@code hard} is the leader's choice in the role Dialog
 * (unlocked by a clear), {@code counters} counts posture breaks and staggers for the clear rank.
 * Main thread only.
 */
final class ReworkHooks {

    private ReworkHooks() {}

    static void launch(Encounter e) {
        if (e.hard) {
            e.fight.rescale(e.fight.maxHp() * e.bb.tuning().hardHpMult());
        }
        if (e.catfish.enabled()) return;
        e.broadcast(
                "boss.affix.announce",
                Placeholder.component("affix", e.msg("boss.affix." + e.affix.key())),
                Placeholder.component("desc", e.msg("boss.affix_desc." + e.affix.key())));
    }

    static void tick(Encounter e, long now) {
        e.ship.tick(now);
        e.camera.tick(now);
        e.downs.tick(now);
        if (e.finished() || e.catfish.enabled()) return;
        e.roles.tick(now);
        e.mechanic.tick(now);
    }

    static void quit(Encounter e, Player p) {
        e.camera.release(p.getUniqueId());
        e.member(p.getUniqueId()).ifPresent(m -> e.downs.standUp(m, null));
        Downs.unfreeze(p);
    }

    static void cleanup(Encounter e) {
        e.camera.releaseAll();
        e.tug.end();
        e.downs.clear();
        e.roles.remove();
        e.mechanic.clear();
        e.ship.remove();
    }

    /** The HUD's right bar: rope progress in the tug, the posture gauge in the counter phase. */
    static double hudHeat(Encounter e, long now) {
        if (e.catfish.enabled()) return e.catfish.progress();
        return switch (e.fight.state()) {
            case FINAL_TUG -> tugHeat(e, now);
            case COUNTER -> e.combat.posture.value();
            default -> 0;
        };
    }

    /** Tension of the final tug (shader heat). */
    static double tugHeat(Encounter e, long now) {
        if (e.catfish.enabled()) return 0;
        return e.bb.tuning().tugMinigame() ? e.tug.heat(now) : e.qte.heat(now);
    }
}
