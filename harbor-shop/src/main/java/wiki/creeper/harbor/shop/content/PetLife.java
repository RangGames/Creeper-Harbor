package wiki.creeper.harbor.shop.content;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Pet ambient calls and catch reactions (shop.yml {@code pet.voice} and {@code pet.catch_reaction},
 * all proposed values).
 */
public record PetLife(Voice voice, CatchReaction reaction) {

    /**
     * Idle calls: each pet calls every {@code minSeconds..maxSeconds} at a random pitch, heard only
     * by the players who see it.
     *
     * @param sounds rig ID ({@code harbor:rig/...}) → sound key (harbor: through sounds.yml, or a
     *     vanilla key); rigs not listed use {@code defaultSound} (empty = silent)
     * @param happyChance chance that a call also plays the rig's {@code happy} animation
     */
    public record Voice(
            boolean enabled,
            int minSeconds,
            int maxSeconds,
            float volume,
            float pitchMin,
            float pitchMax,
            double happyChance,
            Map<String, String> sounds,
            String defaultSound) {

        public Voice {
            sounds = Map.copyOf(sounds);
        }

        public String sound(String rigId) {
            return sounds.getOrDefault(rigId, defaultSound);
        }
    }

    /**
     * Reaction when the owner catches a fish (only where Harbor-Fishing runs). A catch is "big"
     * when its grade is at least {@code bigGrade}, its quality has at least {@code bigStars} stars,
     * its size is in the top {@code 1 - bigSizeRatio} of the species' range, or it is a first
     * catch.
     *
     * @param hop how high the pet hops for a normal catch (blocks)
     * @param bigHop how high for a big catch
     * @param sound normal catch: sound the pet makes (empty = its voice sound)
     * @param bigSound big catch sound (empty = its voice sound)
     */
    public record CatchReaction(
            boolean enabled,
            Grade bigGrade,
            int bigStars,
            double bigSizeRatio,
            double hop,
            double bigHop,
            int hearts,
            int bigHearts,
            String sound,
            String bigSound,
            float volume) {}

    static PetLife parse(YamlNode pet) {
        YamlNode v = pet.get("voice").orElse(null);
        Voice voice;
        if (v == null) {
            voice = new Voice(true, 25, 70, 0.6f, 0.9f, 1.25f, 0.3, Map.of(), "");
        } else {
            v.allowOnly(
                    Set.of(
                            "enabled",
                            "min_seconds",
                            "max_seconds",
                            "volume",
                            "pitch_min",
                            "pitch_max",
                            "happy_chance",
                            "sounds",
                            "default"));
            Map<String, String> sounds = new LinkedHashMap<>();
            v.get("sounds")
                    .ifPresent(
                            s ->
                                    s.entries()
                                            .forEach(
                                                    (k, node) ->
                                                            HarborId.tryParse(k)
                                                                    .ifPresentOrElse(
                                                                            id ->
                                                                                    sounds.put(
                                                                                            id
                                                                                                    .toString(),
                                                                                            node
                                                                                                    .asString()),
                                                                            () ->
                                                                                    node.error(
                                                                                            "리그 ID가 아닙니다: "
                                                                                                    + k))));
            int min = v.integer("min_seconds", 25, 3, 3600);
            float pitchMin = (float) v.number("pitch_min", 0.9);
            voice =
                    new Voice(
                            v.bool("enabled", true),
                            min,
                            Math.max(min, v.integer("max_seconds", 70, 3, 3600)),
                            (float) v.number("volume", 0.6),
                            pitchMin,
                            Math.max(pitchMin, (float) v.number("pitch_max", 1.25)),
                            Math.min(1, Math.max(0, v.number("happy_chance", 0.3))),
                            sounds,
                            v.string("default", ""));
        }
        YamlNode c = pet.get("catch_reaction").orElse(null);
        CatchReaction reaction;
        if (c == null) {
            reaction = new CatchReaction(true, Grade.EPIC, 5, 0.9, 0.4, 0.9, 2, 6, "", "", 0.8f);
        } else {
            c.allowOnly(
                    Set.of(
                            "enabled",
                            "big_grade",
                            "big_stars",
                            "big_size_ratio",
                            "hop",
                            "big_hop",
                            "hearts",
                            "big_hearts",
                            "sound",
                            "big_sound",
                            "volume"));
            reaction =
                    new CatchReaction(
                            c.bool("enabled", true),
                            c.get("big_grade")
                                    .flatMap(g -> g.asEnum(Grade.class))
                                    .orElse(Grade.EPIC),
                            c.integer("big_stars", 5, 1, 6),
                            Math.min(1, Math.max(0, c.number("big_size_ratio", 0.9))),
                            Math.min(2, Math.max(0, c.number("hop", 0.4))),
                            Math.min(3, Math.max(0, c.number("big_hop", 0.9))),
                            c.integer("hearts", 2, 0, 20),
                            c.integer("big_hearts", 6, 0, 40),
                            c.string("sound", ""),
                            c.string("big_sound", ""),
                            (float) c.number("volume", 0.8));
        }
        return new PetLife(voice, reaction);
    }
}
