package wiki.creeper.harbor.core.message;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.type.Messages;

class ReceiptColorTest {
    @Test
    void receiptOverridesNestedColorsWithoutChangingOtherMessages() {
        var data =
                Messages.of(
                        Map.of(
                                "receipt.inventory",
                                "<receipt_gray><name> <amount> (inventory)",
                                "normal",
                                "<gold>normal"));
        var manager =
                new MessageManager(
                        () -> data,
                        TagResolver::empty,
                        LoggerFactory.getLogger(ReceiptColorTest.class));
        var name =
                Component.text("rod", NamedTextColor.RED)
                        .append(Component.text("+1", NamedTextColor.AQUA));
        var result =
                manager.get(
                        "receipt.inventory",
                        Placeholder.component("name", name),
                        Placeholder.unparsed("amount", "3"));
        checkColor(result);
        assertEquals(NamedTextColor.RED, name.color());
        assertEquals(NamedTextColor.GOLD, manager.get("normal").color());
    }

    private void checkColor(Component node) {
        assertEquals(TextColor.color(0xD3D3D3), node.color());
        node.children().forEach(this::checkColor);
    }
}
