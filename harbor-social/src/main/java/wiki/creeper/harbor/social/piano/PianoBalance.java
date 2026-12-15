package wiki.creeper.harbor.social.piano;

import wiki.creeper.harbor.common.content.type.Balance;

/**
 * Numbers of the piano from balance.yml {@code social.piano.*} (all proposed values).
 *
 * @param furniture furniture id that opens the piano on right-click
 * @param range blocks within which the playing is heard (the pack's attenuation distance)
 * @param volumeStart starting loudness of the grand piano (0..1)
 * @param volumeStep loudness change of one press of p or f
 */
record PianoBalance(
        String furniture,
        double range,
        double volumeStart,
        double volumeStep,
        double volumeMin,
        double volumeMax) {

    static PianoBalance of(Balance b) {
        return new PianoBalance(
                b.string("social.piano.furniture").orElse("furniture/piano"),
                b.number("social.piano.range", 20),
                b.number("social.piano.volume_start", 0.5),
                b.number("social.piano.volume_step", 0.1),
                b.number("social.piano.volume_min", 0.1),
                b.number("social.piano.volume_max", 1.0));
    }
}
