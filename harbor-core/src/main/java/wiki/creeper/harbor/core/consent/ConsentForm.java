package wiki.creeper.harbor.core.consent;

import java.time.LocalDate;
import java.util.EnumSet;
import wiki.creeper.harbor.common.account.ConsentPolicy;

/** A new form for each connection. A receipt represents both affirmative choices. */
final class ConsentForm {
    static final LocalDate TERMS = ConsentPolicy.TERMS;
    static final LocalDate PRIVACY = ConsentPolicy.PRIVACY;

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
        return ConsentPolicy.current(terms, privacy, age);
    }
}
