package wiki.creeper.harbor.mahjong;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The embedded timing files use centiseconds, lane and minimum difficulty. */
record RhythmTrack(int index, String sound, int length, List<Note> notes) {
    record Note(int time, int lane, int level) {}

    static List<RhythmTrack> load() {
        List<RhythmTrack> tracks = new ArrayList<>();
        for (String line : lines("tracks")) {
            String[] fields = line.split(" ", -1);
            int length = Integer.parseInt(fields[1]);
            List<Note> notes = new ArrayList<>();
            int prev = 0;
            for (String row : lines(fields[0])) {
                String[] n = row.split(" ", -1);
                Note note =
                        new Note(
                                Integer.parseInt(n[0]) * 10,
                                Integer.parseInt(n[1]),
                                Integer.parseInt(n[2]));
                if (note.time() - prev < 180
                        || note.time() > length - 300
                        || note.lane() < 0
                        || note.lane() > 3
                        || note.level() < 0
                        || note.level() > 2) throw new IllegalArgumentException(row);
                notes.add(note);
                prev = note.time();
            }
            tracks.add(
                    new RhythmTrack(
                            tracks.size(),
                            "harbor:rhythm." + fields[0],
                            length,
                            List.copyOf(notes)));
        }
        if (tracks.size() != 18) throw new IllegalArgumentException("Missing rhythm tracks");
        return List.copyOf(tracks);
    }

    private static List<String> lines(String file) {
        try (var in =
                Objects.requireNonNull(
                        RhythmTrack.class.getResourceAsStream("/rhythm/" + file + ".txt"))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
