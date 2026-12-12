package wiki.creeper.harbor.mahjong.engine;

@FunctionalInterface
public interface GameListener {
    /** A cue; {@code seat} is the acting seat. */
    void cue(Cue cue, int seat);
}
