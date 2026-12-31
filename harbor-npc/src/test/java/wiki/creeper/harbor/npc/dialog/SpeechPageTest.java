package wiki.creeper.harbor.npc.dialog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.npc.api.Speech;

class SpeechPageTest {
    private static final Component PROMPT = Component.text("대답하기");
    private static final Component NAME = Component.text("다온");
    private static final Component LINE = Component.text("갯벌에서 뭘 건졌대.");
    private static final Dialogs.Choice A =
            new Dialogs.Choice(Component.text("어디서?"), Component.empty());
    private static final Dialogs.Choice B =
            new Dialogs.Choice(Component.text("가 보자."), Component.empty());

    @Test
    void onlyReadOnlyTutorialDirectionsCanBeDismissedFromAnywhere() {
        var tip = Speech.directions(LINE);
        assertTrue(tip.tutorial());
        assertTrue(tip.directionsOnly());
        var ordinary = new Speech(null, NAME, List.of(LINE), List.of());
        assertFalse(ordinary.tutorial());
        assertFalse(ordinary.directionsOnly());
        var prompt =
                new Speech(
                        null,
                        NAME,
                        List.of(LINE),
                        List.of(wiki.creeper.harbor.npc.api.SpeechChoice.of(NAME)),
                        true);
        assertTrue(prompt.tutorial());
        assertFalse(prompt.directionsOnly());
    }

    @Test
    void readingExtendsTheTimeoutButCannotReviveAnExpiredSpeech() {
        var session =
                new ActiveSession(
                        UUID.randomUUID(),
                        NpcId.parse("npc/bawi"),
                        new Speech(null, null, List.of(LINE), List.of()),
                        ignored -> {});
        var start = session.shownAt;
        session.touch(start.plusSeconds(55), 60);
        session.touch(start.plusSeconds(103), 60);
        assertEquals(start.plusSeconds(103), session.shownAt);
        session.touch(start.plusSeconds(164), 60);
        assertEquals(start.plusSeconds(103), session.shownAt);
    }

    @Test
    void cancelledGiftPromptRejectsLateConfirmAndReentryUsesAnIndependentCallback() {
        var player = UUID.randomUUID();
        var npc = NpcId.parse("npc/bawi");
        var prompt = new Speech(null, null, List.of(LINE), List.of());
        var results = new java.util.ArrayList<Integer>();
        var first = new ActiveSession(player, npc, prompt, results::add);
        first.resolve(-1);
        first.resolve(1);
        assertEquals(List.of(-1), results);
        assertNull(first.takeCallback());
        var second = new ActiveSession(player, npc, prompt, results::add);
        second.resolve(1);
        second.resolve(-1);
        assertEquals(List.of(-1, 1), results);
    }

    @Test
    void rightClickOnlyOpensRepliesAndPreservesFilteredIndexes() {
        var source =
                new SpeechPage(
                        NAME,
                        LINE,
                        List.of(A, B),
                        List.of(new ActiveSession.Choose(2), new ActiveSession.Choose(5)));
        var bubble = source.bubble(PROMPT, false);
        assertEquals(LINE, bubble.body());
        assertEquals(List.of(new Dialogs.Choice(PROMPT, Component.empty())), bubble.choices());
        var modal =
                assertInstanceOf(ActiveSession.Replies.class, bubble.buttons().getFirst()).page();
        assertEquals(NAME, modal.title());
        assertNull(modal.body());
        assertEquals(source.choices(), modal.choices());
        assertEquals(source.buttons(), modal.buttons());
    }

    @Test
    void offerContinuesWithoutAnExtraListAndNeverAcceptsAutomatically() {
        var review = new SpeechPage(NAME, LINE, List.of(A), List.of(new ActiveSession.Choose(0)));
        assertSame(review, review.bubble(PROMPT, true));
        assertInstanceOf(
                ActiveSession.Replies.class, review.bubble(PROMPT, false).buttons().getFirst());
        var decision =
                new SpeechPage(
                        NAME,
                        LINE,
                        List.of(A, B),
                        List.of(new ActiveSession.Choose(0), new ActiveSession.Choose(1)));
        assertInstanceOf(
                ActiveSession.Replies.class, decision.bubble(PROMPT, true).buttons().getFirst());
    }

    @Test
    void narrationAndContinuationNeverCreateChoiceScreens() {
        for (ActiveSession.Button button :
                List.of(new ActiveSession.Next(), new ActiveSession.CloseButton())) {
            var page = new SpeechPage(Component.empty(), LINE, List.of(A), List.of(button));
            assertSame(page, page.bubble(PROMPT, false));
        }
    }
}
