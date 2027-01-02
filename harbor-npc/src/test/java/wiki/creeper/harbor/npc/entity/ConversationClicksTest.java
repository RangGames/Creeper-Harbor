package wiki.creeper.harbor.npc.entity;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.bukkit.block.BlockFace;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.DialogClicks;

class ConversationClicksTest {
    private final ConversationClicks clicks = new ConversationClicks();
    private final UUID viewer = UUID.randomUUID();

    @Test
    void rejectedNpcConsumesBothHandsWithoutAdvancingTheSpeakerOrRepeatingTheTilt() {
        assertTrue(clicks.reject(viewer, 10));
        assertTrue(clicks.captureUse(viewer, 10, true));
        assertFalse(clicks.turn(viewer, 10));
        assertFalse(clicks.reject(viewer, 11));
        assertFalse(clicks.turn(viewer, 12));
        assertTrue(clicks.turn(viewer, 13));
        assertTrue(clicks.reject(UUID.randomUUID(), 14));
        assertFalse(clicks.reject(viewer, 17));
        assertTrue(clicks.reject(viewer, 18));
        clicks.forget(viewer);
        assertTrue(clicks.reject(viewer, 19));
    }

    @Test
    void openingAndBothHandsAdvanceOnlyOnePage() {
        assertFalse(clicks.duplicate(viewer, 10, 10));
        assertFalse(clicks.turn(viewer, 10));
        assertFalse(clicks.turn(viewer, 11));
        assertTrue(clicks.turn(viewer, 12));
        assertFalse(clicks.turn(viewer, 12));
        assertTrue(clicks.turn(UUID.randomUUID(), 12));
        assertTrue(clicks.duplicate(viewer, 14, 10));
        assertFalse(clicks.duplicate(viewer, 22, 10));
    }

    @Test
    void suppressOnlyTheTailOfTheClickThatOpenedTheReplyScreen() {
        assertFalse(clicks.captureUse(viewer, 1, false));
        clicks.markUse(viewer, 2);
        assertTrue(clicks.captureUse(viewer, 2, false));
        assertTrue(clicks.captureUse(viewer, 5, true));
        assertTrue(clicks.captureUse(viewer, 6, false));
        assertFalse(clicks.captureUse(UUID.randomUUID(), 6, false));
        assertFalse(clicks.captureUse(viewer, 7, false));
        clicks.markUse(viewer, 8);
        assertTrue(clicks.turn(viewer, 8));
        clicks.forget(viewer);
        assertFalse(clicks.captureUse(viewer, 8, false));
        assertTrue(clicks.turn(viewer, 8));
    }

    @Test
    void equippedHandCannotUseAnItemOrBlockOnTheSameClick() {
        var held = new ItemStack() {};
        for (var hand : new EquipmentSlot[] {EquipmentSlot.HAND, EquipmentSlot.OFF_HAND}) {
            for (var target :
                    new Action[] {
                        Action.RIGHT_CLICK_AIR,
                        Action.RIGHT_CLICK_BLOCK,
                        Action.LEFT_CLICK_AIR,
                        Action.LEFT_CLICK_BLOCK
                    }) {
                var event = new PlayerInteractEvent(null, target, held, null, BlockFace.SELF, hand);
                var unrelated =
                        new PlayerInteractEvent(null, target, held, null, BlockFace.SELF, hand);
                unrelated.setCancelled(true);
                assertFalse(DialogClicks.consumed(event));
                DialogClicks.consume(event);
                assertTrue(DialogClicks.consumed(event));
                assertSame(held, event.getItem());
                assertEquals(Event.Result.DENY, event.useItemInHand());
                assertEquals(Event.Result.DENY, event.useInteractedBlock());
                assertFalse(DialogClicks.consumed(unrelated));
            }
        }
    }
}
