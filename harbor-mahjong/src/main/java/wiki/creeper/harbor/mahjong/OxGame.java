package wiki.creeper.harbor.mahjong;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** One shuffled pass through the lobby question bank. Time advances on server ticks. */
final class OxGame {
    record Question(int id, String type, String text, boolean answer, String explanation) {
        String symbol() {
            return answer ? "O" : "X";
        }
    }

    static List<Question> load(Path path) {
        try {
            return parse(Files.readAllLines(path));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static List<Question> parse(List<String> lines) {
        var bank = new ArrayList<Question>();
        var ids = new HashSet<Integer>();
        var texts = new HashSet<String>();
        for (String line : lines) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t", -1);
            if (f.length != 5
                    || f[1].isBlank()
                    || f[2].isBlank()
                    || f[4].isBlank()
                    || !(f[3].equals("1") || f[3].equals("0"))
                    || !ids.add(Integer.valueOf(f[0]))
                    || !texts.add(f[2])) {
                throw new IllegalArgumentException("Invalid OX row " + (bank.size() + 1));
            }
            bank.add(new Question(Integer.parseInt(f[0]), f[1], f[2], f[3].equals("1"), f[4]));
        }
        if (bank.isEmpty()) throw new IllegalArgumentException("Empty OX question bank");
        return List.copyOf(bank);
    }

    enum Phase {
        READY,
        QUESTION,
        EXPLANATION,
        WRONG,
        COMPLETE
    }

    static final int TIME = 7;
    static final int PAUSE = 3;
    private final List<Question> deck;
    private int index;
    private int ticks = PAUSE * 20;
    private Phase phase = Phase.READY;
    private @Nullable Boolean choice;

    OxGame(List<Question> bank) {
        deck = new ArrayList<>(bank);
        Collections.shuffle(deck);
    }

    Question current() {
        return deck.get(index);
    }

    Phase phase() {
        return phase;
    }

    OxTimer timer() {
        return OxTimer.frame(ticks, (phase == Phase.QUESTION ? TIME : PAUSE) * 20);
    }

    int seconds() {
        return (ticks + 19) / 20;
    }

    int score() {
        return index + (phase == Phase.EXPLANATION || phase == Phase.COMPLETE ? 1 : 0);
    }

    boolean selected(boolean answer) {
        return Boolean.valueOf(answer).equals(choice);
    }

    boolean unanswered() {
        return choice == null;
    }

    boolean choose(boolean value) {
        if (phase != Phase.QUESTION || selected(value)) return false;
        choice = value;
        return true;
    }

    /** Submit the selected answer immediately or dismiss an explanation. */
    boolean advance() {
        if (phase == Phase.QUESTION && choice != null) grade(true);
        else if (phase == Phase.EXPLANATION) next();
        else return false;
        return true;
    }

    private void next() {
        choice = null;
        if (index + 1 == deck.size()) {
            phase = Phase.COMPLETE;
            ticks = 0;
        } else {
            index++;
            phase = Phase.QUESTION;
            ticks = TIME * 20;
        }
    }

    private void grade(boolean skip) {
        if (!selected(current().answer())) {
            phase = Phase.WRONG;
            ticks = 0;
        } else if (skip) next();
        else {
            phase = Phase.EXPLANATION;
            ticks = PAUSE * 20;
        }
    }

    boolean tick() {
        if (ticks == 0 || --ticks % 20 != 0) return false;
        if (ticks > 0) return true;
        switch (phase) {
            case READY -> {
                phase = Phase.QUESTION;
                ticks = TIME * 20;
            }
            case EXPLANATION -> next();
            case QUESTION -> grade(false);
            default -> throw new IllegalStateException();
        }
        return true;
    }
}
