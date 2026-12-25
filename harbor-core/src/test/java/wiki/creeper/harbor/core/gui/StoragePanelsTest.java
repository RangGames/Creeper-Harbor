package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class StoragePanelsTest {
    @Test
    void titles() {
        var plain = PlainTextComponentSerializer.plainText();
        for (int count = 0; count <= 54; count++) {
            var text = plain.serialize(StoragePanels.bag(count));
            assertTrue(text.contains("개인 가방"));
            assertTrue(text.contains(count + " / 54"));
        }
        var view = plain.serialize(StoragePanels.inspection("IRYUSE"));
        for (String word : new String[] {"IRYUSE의 인벤토리", "읽기 전용", "장비 · 보조 손", "단축 슬롯"})
            assertTrue(view.contains(word));
    }
}
