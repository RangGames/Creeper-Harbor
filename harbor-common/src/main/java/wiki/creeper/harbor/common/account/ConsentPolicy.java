package wiki.creeper.harbor.common.account;

import java.time.LocalDate;

/** Shared by the backend form and the proxy's conditional join log insert. */
public final class ConsentPolicy {
    // Bump the corresponding effective date when publishing a revised document.
    public static final LocalDate TERMS = LocalDate.of(2026, 12, 1);
    public static final LocalDate PRIVACY = LocalDate.of(2026, 12, 1);

    private ConsentPolicy() {}

    public static boolean current(LocalDate terms, LocalDate privacy, boolean age) {
        return age && TERMS.equals(terms) && PRIVACY.equals(privacy);
    }
}
