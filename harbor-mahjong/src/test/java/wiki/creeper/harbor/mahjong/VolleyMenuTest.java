package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ObjectComponent;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.object.PlayerHeadObjectContents;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.GlyphText;

class VolleyMenuTest {
    @Test
    void onlyTheCourtNoticeBoardMatchesTheResolvedAnchor() {
        var board = HarborId.parse("furniture/notice_board");
        assertTrue(VolleyBoard.matches(board, "world", -45, 100, -2));
        assertFalse(VolleyBoard.matches(board, "harbor_main", -45, 100, -2));
        assertFalse(VolleyBoard.matches(board, "world", -44, 100, -2));
        assertFalse(VolleyBoard.matches(board, "world", -45, 101, -2));
        assertFalse(VolleyBoard.matches(board, "world", -45, 100, -1));
        assertFalse(
                VolleyBoard.matches(HarborId.parse("furniture/signpost"), "world", -45, 100, -2));
    }

    @Test
    void allThreeButtonFacesCoverTheClickTargetWithoutASeam() throws Exception {
        var texture =
                ImageIO.read(
                        Path.of("../models-src/pack/assets/harbor/textures/font/volley.png")
                                .toFile());
        assertEquals(288, texture.getWidth());
        assertEquals(60, texture.getHeight());
        for (int n = 0; n < 3; n++) {
            for (int y = 20 * n; y < 20 * n + 20; y++) {
                assertEquals(255, texture.getRGB(143, y) >>> 24);
                assertEquals(texture.getRGB(143, y), texture.getRGB(144, y));
            }
            int rgb = texture.getRGB(100, n * 20 + 10);
            assertEquals(new int[] {0x89cdf8, 0xffb66e, 0xc4cbd3}[n], rgb & 0xffffff);
        }
    }

    private static float advanceSpace(TextComponent part) {
        float advance = 0;
        for (int cp : part.content().codePoints().toArray()) {
            int bits = cp & 15;
            advance += (cp < 0xe210 ? 1 : -1) * (bits == 15 ? 0.5f : 1 << bits);
        }
        return advance;
    }

    @Test
    void bothMarkersAndTheDashStayInTheirColumns() {
        for (boolean button : new boolean[] {true, false}) {
            for (int i = 0; i <= 3; i++) {
                verifyScore(button, i, 3 - i, 1, "■" + i + "-" + (3 - i) + "■");
            }
        }
        verifyScore(false, 11, 8, 2, "■11-08■");
        verifyScore(false, 10, 12, 2, "■10-12■");
        verifyScore(false, 13, 11, 2, "■13-11■");
        verifyScore(false, 0, 1, 2, "■00-01■");
        verifyScore(false, 103, 101, 3, "■103-101■");
    }

    @Test
    void stoppedSetsAlsoDetermineThePointColumns() {
        var scores = List.of(new VolleyRecords.Score(11, 8));
        var stopped = new VolleyRecords.Score(99, 100);
        assertEquals(
                2,
                VolleyMenu.pointDigits(
                        new VolleyRecords.Match(0, List.of(), 1, 11, scores, 0, null)));
        assertEquals(
                3,
                VolleyMenu.pointDigits(
                        new VolleyRecords.Match(0, List.of(), 2, 11, scores, 0, stopped)));
        assertEquals(
                3,
                VolleyMenu.pointDigits(
                        new VolleyRecords.Match(
                                0,
                                List.of(),
                                1,
                                11,
                                List.of(new VolleyRecords.Score(102, 100)),
                                0,
                                null)));
    }

    private static void verifyScore(
            boolean button, int blue, int orange, int digits, String expected) {
        var row = button ? VolleyMenu.Row.list() : VolleyMenu.Row.detail();
        int x = button ? 108 : 66;
        float pen = button ? 10 : -28;
        var glyphs = new StringBuilder();
        var marks = new ArrayList<Float>();
        var colors = new ArrayList<Integer>();
        for (var part : row.score(x, blue, orange, button, digits).build().children()) {
            var text = (TextComponent) part;
            if (GlyphText.SPACE_FONT.equals(text.font())) {
                pen += advanceSpace(text);
                continue;
            }
            glyphs.append(text.content());
            if (text.content().equals("■") || text.content().equals("-")) {
                marks.add(pen - x);
                colors.add(text.color().value());
            }
            pen += GlyphText.width(text);
        }
        assertEquals(expected, glyphs.toString());
        assertEquals(List.of(0f, 9f + 4.5f * digits, 15f + 9f * digits), marks);
        assertEquals(button ? 0x0056c8 : 0x57bfff, colors.getFirst());
        assertEquals(button ? 0xc64300 : 0xff9b40, colors.getLast());
        assertEquals(button ? 278 : 238, pen);
    }

    @Test
    void differentHeadCountsAndScoresKeepTheSameButtonAndColumnPositions() {
        for (int winner = -1; winner <= 1; winner++) {
            for (int count = 1; count <= 2; count++) {
                var row =
                        VolleyMenu.Row.list()
                                .background(winner)
                                .at(10, Component.text("08/08  00:00"))
                                .at(71, Component.text(count + "대" + count))
                                .score(108, 2, 1, true, 1)
                                .at(166, Component.text("파랑 팀 기권승"));
                var heads = new ArrayList<UUID>();
                for (int team = 0; team < 2; team++) {
                    for (int i = 0; i < count; i++) {
                        var player =
                                new VolleyRecords.PlayerInfo(
                                        UUID.randomUUID(), "Player", "skin", "signature");
                        heads.add(player.id());
                        row.face(231 + team * 28 + i * 11, player);
                    }
                }

                var positions = new ArrayList<Integer>();
                var actualHeads = new ArrayList<UUID>();
                int glyph = 0xe100 + (winner < 0 ? 4 : 2 * winner);
                float pen = 10;
                for (var part : row.build().children()) {
                    if (part instanceof ObjectComponent obj) {
                        var head = (PlayerHeadObjectContents) obj.contents();
                        actualHeads.add(head.id());
                        assertEquals("skin", head.profileProperties().getFirst().value());
                        positions.add((int) pen);
                        pen += 8;
                    } else if (part instanceof TextComponent text
                            && GlyphText.SPACE_FONT.equals(text.font())) {
                        pen += advanceSpace(text);
                    } else if (part instanceof TextComponent text
                            && part.font() != null
                            && part.font().value().equals("volley")) {
                        assertEquals(glyph++, text.content().charAt(0));
                        assertTrue(pen == 0 || pen == 144);
                        pen += 145;
                    } else {
                        assertTrue(pen >= 10);
                        pen += GlyphText.width(part);
                        assertTrue(pen <= 231);
                    }
                }
                assertEquals(278, pen);
                assertEquals(heads, actualHeads);
                assertEquals(
                        count == 1 ? List.of(231, 259) : List.of(231, 242, 259, 270), positions);
            }
        }
    }
}
