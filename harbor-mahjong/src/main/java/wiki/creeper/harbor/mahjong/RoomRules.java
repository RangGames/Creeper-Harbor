package wiki.creeper.harbor.mahjong;

import wiki.creeper.harbor.mahjong.engine.BotLevel;
import wiki.creeper.harbor.mahjong.engine.Rules;

/** Rule toggles of the room screen. */
final class RoomRules {

    private RoomRules() {}

    static Rules apply(Rules r, RoomDialog.Action a) {
        return a.flag != 0 ? r.toggle(a.flag) : r;
    }

    static BotLevel nextLevel(BotLevel l) {
        return switch (l) {
            case EASY -> BotLevel.NORMAL;
            case NORMAL -> BotLevel.HARD;
            case HARD -> BotLevel.EASY;
        };
    }
}
