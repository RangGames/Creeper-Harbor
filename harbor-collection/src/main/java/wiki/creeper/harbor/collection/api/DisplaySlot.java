package wiki.creeper.harbor.collection.api;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;

/*
 * One personal aquarium display slot (housing_display). A deposited rare specimen is held in custody. Other slots display the cumulative collection
 * record rather than an item, so it persists across seasons.
 *
 * Parameter slot tank spot number (World DisplayAnchor.slot)
 * Parameter size cumulative max size at the time of display
 * Parameter quality cumulative best quality at the time of display (proposed column)
 * Parameter firstCaught first catch time (proposed column)
 * Parameter theme aquarium theme of this slot (null means default theme; D14: only within the theme
 *     slot count)
 */
public record DisplaySlot(
        int slot,
        FishId fish,
        double size,
        int quality,
        Instant firstCaught,
        @Nullable HarborId theme,
        boolean yoonseul) {
    public DisplaySlot(
            int slot,
            FishId fish,
            double size,
            int quality,
            Instant firstCaught,
            @Nullable HarborId theme) {
        this(slot, fish, size, quality, firstCaught, theme, false);
    }
}
