package wiki.creeper.harbor.fishing.present;

import java.util.Collection;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.fishing.content.FishingPresets;

/**
 * Approaching fish as a shadow only. A caster who sees the fishing shader gets no model at all: the
 * shader already draws the fish's dark shadow where ShadowControl says it is (SessionFx), so the
 * species rig on top would show the fish before it is caught. Everyone else gets the fallback
 * presenter (a darkened rig or the single display). Main thread only.
 */
public final class ShaderShadowPresenter implements ShadowPresenter {

    private final FxService fx;
    private final ShadowPresenter fallback;

    public ShaderShadowPresenter(FxService fx, ShadowPresenter fallback) {
        this.fx = fx;
        this.fallback = fallback;
    }

    @Override
    public Shadow spawn(
            Player viewer,
            Location at,
            FishDef fish,
            FishingPresets.GradePreset preset,
            boolean gradeGlow) {
        if (fx.view(viewer, FxOption.FISHING) == null) {
            return fallback.spawn(viewer, at, fish, preset, gradeGlow);
        }
        return new ShaderOnly(at);
    }

    /** No entity: only remembers where the fish is (the shader draws it). */
    private static final class ShaderOnly implements Shadow {

        private Location at;
        private boolean valid = true;

        ShaderOnly(Location at) {
            this.at = at.clone();
        }

        @Override
        public Location location() {
            return at.clone();
        }

        @Override
        public void moveTo(Location target, int ticks) {
            at = target.clone();
        }

        @Override
        public void jump(Collection<Player> extraViewers) {
            // The shader shadow stays under water; nothing to show
        }

        @Override
        public boolean isValid() {
            return valid;
        }

        @Override
        public void remove() {
            valid = false;
        }
    }
}
