package wiki.creeper.harbor.core.consent;

import java.time.LocalDate;
import java.util.EnumSet;

/** A new form for each connection. A receipt represents both affirmative choices. */
final class ConsentForm {
    // Bump the corresponding effective date when publishing a revised document.
    static final LocalDate TERMS = LocalDate.of(2026, 12, 1);
    static final LocalDate PRIVACY = LocalDate.of(2026, 12, 1);

    enum Choice {
        AGE,
        TERMS,
        PRIVACY
    }

    private final EnumSet<Choice> checked = EnumSet.noneOf(Choice.class);

    boolean checked(Choice choice) {
        return checked.contains(choice);
    }

    void toggle(Choice choice) {
        if (!checked.remove(choice)) checked.add(choice);
    }

    boolean ready() {
        return checked.size() == Choice.values().length;
    }

    static boolean current(LocalDate terms, LocalDate privacy, boolean age) {
        return age && TERMS.equals(terms) && PRIVACY.equals(privacy);
    }
}
