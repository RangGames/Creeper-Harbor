package wiki.creeper.harbor.shop.cosmetic;

import java.util.Collection;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.PetLife;
import wiki.creeper.harbor.shop.util.Locs;

/**
 * Pet life on top of {@link PetManager}'s movement (proposed): idle calls now and then (rig sound
 * from shop.yml {@code pet.voice}, random interval and pitch, sometimes the {@code happy}
 * animation) and a reaction when the owner catches a fish (hop, hearts or a splash, a call; bigger
 * for big catches). Sounds and particles go only to the pet's viewers. Main thread only.
 */
public final class PetReactions {

    private static final int HOP_TICKS = 5;
    private static final int BIG_HOP_TICKS = 8;

    /** Ticks after the catch event before the pet reacts (lets the fish land first). */
    private static final long CATCH_DELAY_TICKS = 8;

    private final ShopRuntime rt;
    private final PetManager pets;

    /** Pet → manager tick of its next idle call. Weak: despawned pets drop out on their own. */
    private final Map<PetState.Pet, Long> nextCall = new WeakHashMap<>();

    PetReactions(ShopRuntime rt, PetManager pets) {
        this.rt = rt;
        this.pets = pets;
    }

    private PetLife life() {
        return rt.settings().petLife();
    }

    // ------------------------------------------------------------------ idle calls

    /** Called once a second by {@link PetManager}. */
    void idle(Collection<PetState.Pet> all, long now) {
        PetLife.Voice voice = life().voice();
        if (!voice.enabled()) {
            return;
        }
        for (PetState.Pet pet : all) {
            Long due = nextCall.get(pet);
            if (due == null || now >= due) {
                nextCall.put(pet, now + delay(voice));
                if (due == null || pet.viewers.isEmpty() || pet.moving || now < pet.happyUntil) {
                    continue; // just spawned, nobody listening, or busy: wait for the next one
                }
                ThreadLocalRandom random = ThreadLocalRandom.current();
                float pitch =
                        voice.pitchMin()
                                + random.nextFloat() * (voice.pitchMax() - voice.pitchMin());
                play(pet, voice.sound(pet.rig.rig().toString()), voice.volume(), pitch);
                if (random.nextDouble() < voice.happyChance()) {
                    pets.happy(pet);
                }
            }
        }
    }

    private static long delay(PetLife.Voice voice) {
        int seconds =
                ThreadLocalRandom.current().nextInt(voice.minSeconds(), voice.maxSeconds() + 1);
        return seconds * 20L;
    }

    // ------------------------------------------------------------------ catch reaction

    /**
     * The owner caught a fish (Harbor-Fishing bridge). Nothing happens if they have no pet out.
     *
     * @param big a rare grade, a high-star or near-maximum-size fish, or a first catch
     */
    public void caught(Player owner, boolean big) {
        PetLife.CatchReaction cfg = life().reaction();
        if (!cfg.enabled() || pets.pet(owner.getUniqueId()) == null) {
            return;
        }
        var _ =
                rt.tasks()
                        .later(
                                CATCH_DELAY_TICKS,
                                () -> {
                                    PetState.Pet pet = pets.pet(owner.getUniqueId());
                                    if (pet != null && owner.isOnline()) {
                                        react(owner, pet, cfg, big);
                                    }
                                });
    }

    private void react(Player owner, PetState.Pet pet, PetLife.CatchReaction cfg, boolean big) {
        long now = pets.now();
        Location at = pet.pos;
        String sound = big ? cfg.bigSound() : cfg.sound();
        if (sound.isBlank()) {
            sound = life().voice().sound(pet.rig.rig().toString());
        }
        play(pet, sound, cfg.volume(), big ? 1.3f : 1.1f);
        int hearts = big ? cfg.bigHearts() : cfg.hearts();
        if (hearts > 0) {
            Particle.HEART
                    .builder()
                    .location(at.clone().add(0, 0.5, 0))
                    .count(hearts)
                    .offset(0.3, 0.2, 0.3)
                    .receivers(pet.viewers)
                    .spawn();
        }
        if (pet.mode == PetState.Mode.WATER) {
            Particle.SPLASH
                    .builder()
                    .location(at)
                    .count(big ? 24 : 10)
                    .offset(0.3, 0.05, 0.3)
                    .receivers(pet.viewers)
                    .spawn();
        }
        if (big) {
            Particle.HAPPY_VILLAGER
                    .builder()
                    .location(at.clone().add(0, 0.4, 0))
                    .count(8)
                    .offset(0.4, 0.3, 0.4)
                    .receivers(pet.viewers)
                    .spawn();
        }
        double height = big ? cfg.bigHop() : cfg.hop();
        if (pet.mode != PetState.Mode.PERCH && height > 0 && now >= pet.holdUntil) {
            // Face the owner and hop; PetManager puts it back down after holdUntil.
            Location o = Locs.of(owner);
            pet.rig.setHeading(PetTerrain.yawOf(o.getX() - at.getX(), o.getZ() - at.getZ()), 0);
            int ticks = big ? BIG_HOP_TICKS : HOP_TICKS;
            pet.rig.moveTo(at.clone().add(0, height, 0), ticks - 1);
            pet.holdUntil = now + ticks;
            pet.lifted = true;
        }
        pets.happy(pet);
        nextCall.put(pet, now + delay(life().voice())); // no idle call right after
    }

    // ------------------------------------------------------------------ sound

    /** Sound key (harbor: through sounds.yml, or vanilla) at the pet, to its viewers only. */
    private static void play(PetState.Pet pet, String key, float volume, float pitch) {
        if (key.isBlank() || pet.viewers.isEmpty()) {
            return;
        }
        Location at = pet.pos;
        HarborSounds.resolve(
                        key,
                        HarborSounds.Options.DEFAULT
                                .withSource(Sound.Source.NEUTRAL)
                                .withVolume(volume)
                                .withPitch(pitch))
                .ifPresent(
                        s -> {
                            for (Player v : pet.viewers) {
                                if (v.isOnline() && v.getWorld().equals(at.getWorld())) {
                                    v.playSound(s, at.getX(), at.getY(), at.getZ());
                                }
                            }
                        });
    }
}
