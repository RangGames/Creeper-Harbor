package wiki.creeper.harbor.boss.encounter;

import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.logic.FxBus;

/** Maps pattern looks and telegraph shapes to the {@link FxBus} codes (split from BossFx). */
final class BossFxStyles {

    private BossFxStyles() {}

    static int style(BossDef.TelegraphStyle s) {
        return switch (s) {
            case DANGER -> FxBus.T_DANGER;
            case MUD -> FxBus.T_MUD;
            case WATER -> FxBus.T_WATER;
            case SLASH -> FxBus.T_SLASH;
            case STORM -> FxBus.T_STORM;
            case FROST -> FxBus.T_FROST;
            case INK -> FxBus.T_INK;
            case LAVA -> FxBus.T_LAVA;
            case VOID -> FxBus.T_VOID;
        };
    }

    static int style(BossDef.ImpactStyle s) {
        return switch (s) {
            case NONE -> 0;
            case SHOCK -> FxBus.I_SHOCK;
            case MUD -> FxBus.I_MUD;
            case WAVE -> FxBus.I_WAVE;
            case SLASH -> FxBus.I_SLASH;
            case BOLT -> FxBus.I_BOLT;
            case SHATTER -> FxBus.I_SHATTER;
            case INK -> FxBus.I_INK;
            case ERUPT -> FxBus.I_ERUPT;
            case NEBULA -> FxBus.I_NEBULA;
        };
    }

    static int kind(BossDef.Shape shape) {
        return switch (shape) {
            case CIRCLE -> FxBus.K_CIRCLE;
            case RING -> FxBus.K_RING;
            case LINE -> FxBus.K_LINE;
            case CONE -> FxBus.K_CONE;
        };
    }
}
