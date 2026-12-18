package wiki.creeper.harbor.mahjong;

import net.kyori.adventure.key.Key;
import org.bukkit.entity.ItemDisplay;
import org.jspecify.annotations.Nullable;

/** Per-viewer camera state shared by the lobby's shader games. */
class CameraSeat {
    final int slot;
    final Key effect;
    @Nullable ItemDisplay camera;
    boolean leaving;

    CameraSeat(int slot, Key effect) {
        this.slot = slot;
        this.effect = effect;
    }
}
