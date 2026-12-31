package wiki.creeper.harbor.fishing.session;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Location;
import org.bukkit.entity.FishHook;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.fishing.api.SessionState;
import wiki.creeper.harbor.fishing.roll.CatchHistory;

/** One player's fishing session (main thread only). */
final class FishingSession {

    /** Mythic server count reservation (DB counter, waits until confirmed). */
    static final class MythicHold {
        final String eventId;
        final String fishId;
        boolean confirmed;
        boolean released;

        MythicHold(String eventId, String fishId) {
            this.eventId = eventId;
            this.fishId = fishId;
        }
    }

    /**
     * Rolls of casts that ended before a result (kept 60 seconds, reused as is when cast again with
     * the same region and bait). Kept separately per region and bait combination: with only one,
     * alternating baits on every cast discarded the previous roll and rerolled, defeating the
     * reroll prevention.
     */
    record PendingRoll(
            RegionId region,
            @Nullable ItemId bait,
            FishDef fish,
            List<FishDef> legends,
            @Nullable MythicHold mythic,
            Instant expiresAt,
            @Nullable Runnable targetBite) {}

    double rodSizeLuck;
    SessionState state = SessionState.IDLE;
    @Nullable FishDef fish;
    @Nullable RegionId region;
    @Nullable ItemId bait;
    List<FishDef> legends = List.of();
    boolean pityCounted;
    @Nullable Runnable targetBite;
    long biteAtNanos;
    final CatchHistory catches = new CatchHistory();
    final Map<String, PendingRoll> pendings = new HashMap<>();

    static String pendingKey(RegionId region, @Nullable ItemId bait) {
        return region + "|" + (bait == null ? "-" : bait.toString());
    }

    @Nullable FirstFishing lesson;
    @Nullable Minigame minigame;
    @Nullable BossBar bar;

    // CAST → WAITING
    @Nullable FishHook hook;
    @Nullable Location hookLoc;
    int waitTicks;
    int castTicks;
    boolean school;
    @Nullable MythicHold mythic;
    @Nullable ShadowControl shadow;

    // Minigame
    boolean legendBait;

    /** Reverses the exact hook charge if the minigame is forcibly aborted. */
    @Nullable Runnable baitRefund;

    float baseYaw;
    int lastPhase = 1;
    boolean borderWarn;

    // Reel/release switch rhythm for MacroGuard (intervals in minigame ticks)
    boolean lastReeling;
    int lastSwitchTick = -1;
    final List<Integer> reelSwitches = new ArrayList<>();

    /** Reel looping sound (while reeling with Shift, "15. Sound" fishing.reel_loop). */
    HarborSounds.Loop reel = HarborSounds.Loop.NONE;

    /** Rod tension model (custom_model_data), restored when the fight ends. */
    final RodBend rod = new RodBend();

    Minigame.@Nullable Pattern lastActive;
    FishingSettings settings = FishingSettings.DEFAULT;

    // Latest input (PlayerInputEvent)
    boolean inputSneak;
    boolean inputLeft;
    boolean inputRight;

    // Admin forced roll (/harbor fishing force)
    @Nullable FishDef forcedFish;
    @Nullable Quality forcedQuality;

    /**
     * Vanilla keeps the bobber fishing after a miss. Only the first lesson can still reel it in.
     */
    boolean removeMissedHook(FishHook missed) {
        if (state != SessionState.BITE || lesson != null || !missed.equals(hook)) return false;
        hook = null;
        missed.remove();
        return true;
    }

    void clearCast() {
        rodSizeLuck = 0;
        state = SessionState.IDLE;
        fish = null;
        region = null;
        bait = null;
        legends = List.of();
        pityCounted = false;
        lesson = null;
        minigame = null;
        targetBite = null;
        hook = null;
        hookLoc = null;
        waitTicks = 0;
        castTicks = 0;
        school = false;
        mythic = null;
        shadow = null;
        legendBait = false;
        baitRefund = null;
        lastPhase = 1;
        borderWarn = false;
        lastActive = null;
        lastReeling = false;
        lastSwitchTick = -1;
        reelSwitches.clear();
    }
}
