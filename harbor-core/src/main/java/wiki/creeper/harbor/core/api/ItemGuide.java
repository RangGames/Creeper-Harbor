package wiki.creeper.harbor.core.api;

import java.util.List;
import net.kyori.adventure.text.Component;
import wiki.creeper.harbor.common.content.type.ItemDef;

/** Module-owned facts for item tooltips. Implementations must not create item stacks. */
@FunctionalInterface
public interface ItemGuide {
    List<Component> describe(ItemDef def);
}
