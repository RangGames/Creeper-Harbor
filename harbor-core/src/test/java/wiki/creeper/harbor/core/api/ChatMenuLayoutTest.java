package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChatMenuLayoutTest {
    @Test
    void centerCloseAfterFullRowsOnly() {
        assertTrue(DialogMenu.separateClose(6, 2));
        assertFalse(DialogMenu.separateClose(7, 2));
        assertFalse(DialogMenu.separateClose(5, 2));
        assertFalse(DialogMenu.separateClose(1, 1));
        assertFalse(
                new Dialogs.Choice(
                                net.kyori.adventure.text.Component.empty(),
                                net.kyori.adventure.text.Component.empty())
                        .footer());
    }
}
