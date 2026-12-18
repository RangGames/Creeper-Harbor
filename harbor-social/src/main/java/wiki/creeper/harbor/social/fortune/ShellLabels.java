package wiki.creeper.harbor.social.fortune;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;

/** One transient nameplate per loaded shell hitbox, independent of tarot access. */
public final class ShellLabels implements Listener {
    // Proposed clearance above the hitbox, including the model's upward bob.
    private static final double GAP = 0.9;
    private final ModuleContext ctx;
    private final FortuneService fortunes;
    private final Map<UUID, TextDisplay> labels = new HashMap<>();

    public ShellLabels(ModuleContext ctx, FortuneService fortunes) {
        this.ctx = ctx;
        this.fortunes = fortunes;
        ctx.listen(this);
        var _ = ctx.tasks().sync(this::refresh);
    }

    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        var _ = ctx.tasks().sync(this::refresh);
    }

    private void refresh() {
        clear();
        for (World world : Bukkit.getWorlds()) {
            world.getEntitiesByClass(Interaction.class).forEach(this::attach);
        }
    }

    @EventHandler
    public void onAdd(EntityAddToWorldEvent event) {
        if (event.getEntity() instanceof Interaction box) {
            // Finish placement or chunk loading before spawning a second entity.
            var _ = ctx.tasks().sync(() -> attach(box));
        }
    }

    private void attach(Interaction box) {
        if (!box.isValid() || labels.containsKey(box.getUniqueId())) return;
        var placed = ctx.api().furniture().placedOf(box);
        if (placed.isEmpty()
                || HarborId.tryParse(fortunes.bal().shellFurniture())
                        .filter(placed.get().id()::equals)
                        .isEmpty()) return;
        Location at = placed.get().location().add(0, box.getInteractionHeight() + GAP, 0);
        TextDisplay label =
                box.getWorld()
                        .spawn(
                                at,
                                TextDisplay.class,
                                t -> {
                                    t.setPersistent(false);
                                    t.addScoreboardTag("harbor_fortune_shell_auto");
                                    t.text(ctx.api().messages().get("social.fortune.shell_label"));
                                    t.setBillboard(Display.Billboard.CENTER);
                                    t.setBrightness(new Display.Brightness(15, 15));
                                    t.setShadowed(true);
                                    t.setDefaultBackground(false);
                                    t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                                });
        labels.put(box.getUniqueId(), label);
    }

    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent event) {
        if (!(event.getEntity() instanceof Interaction box)) return;
        TextDisplay label = labels.remove(box.getUniqueId());
        if (label != null) {
            var _ =
                    ctx.tasks()
                            .sync(
                                    () -> {
                                        if (label.isValid()) label.remove();
                                    });
        }
    }

    public void clear() {
        for (TextDisplay label : labels.values()) if (label.isValid()) label.remove();
        labels.clear();
    }
}
