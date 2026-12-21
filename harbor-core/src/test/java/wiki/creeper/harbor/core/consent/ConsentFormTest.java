package wiki.creeper.harbor.core.consent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.consent.ConsentForm.Choice;

class ConsentFormTest {
    @Test
    void onlyAllThreeAffirmativeChoicesAllowEntry() {
        for (int mask = 0; mask < 8; mask++) {
            var form = new ConsentForm();
            for (Choice choice : Choice.values()) {
                assertFalse(form.checked(choice));
            }
            if ((mask & 1) != 0) form.toggle(Choice.AGE);
            if ((mask & 2) != 0) form.toggle(Choice.TERMS);
            if ((mask & 4) != 0) form.toggle(Choice.PRIVACY);
            assertEquals(mask == 7, form.ready());
        }
    }

    @Test
    void uncheckingAnyChoiceDisablesEntryAndNewConnectionsStartEmpty() {
        var form = new ConsentForm();
        for (Choice choice : Choice.values()) form.toggle(choice);
        for (Choice choice : Choice.values()) {
            form.toggle(choice);
            assertFalse(form.ready());
            form.toggle(choice);
            assertTrue(form.ready());
        }
        assertFalse(new ConsentForm().ready());
    }

    @Test
    void previousAcceptanceRequiresBothCurrentVersionsAndAgeConfirmation() {
        var terms = ConsentForm.TERMS;
        var privacy = ConsentForm.PRIVACY;
        assertTrue(ConsentForm.current(terms, privacy, true));
        assertFalse(ConsentForm.current(terms.minusDays(1), privacy, true));
        assertFalse(ConsentForm.current(terms, privacy.minusDays(1), true));
        assertFalse(ConsentForm.current(terms, privacy, false));
    }
}
