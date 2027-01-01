package wiki.creeper.harbor.core.furniture;

import java.util.Locale;
import org.bukkit.DyeColor;

final class FurnitureColor {
    private FurnitureColor() {}

    static int parse(String input) {
        String name = input.strip();
        if (name.matches("#?[a-fA-F0-9]{6}")) return Integer.parseInt(name.replace("#", ""), 16);
        String key = name.endsWith("색") ? name.substring(0, name.length() - 1) : name;
        String color =
                switch (key) {
                    case "하양", "흰", "화이트" -> "WHITE";
                    case "주황" -> "ORANGE";
                    case "자홍" -> "MAGENTA";
                    case "하늘", "연파랑" -> "LIGHT_BLUE";
                    case "노랑", "노란" -> "YELLOW";
                    case "연두" -> "LIME";
                    case "분홍", "핑크" -> "PINK";
                    case "회", "회색" -> "GRAY";
                    case "연회", "밝은 회" -> "LIGHT_GRAY";
                    case "청록" -> "CYAN";
                    case "보라" -> "PURPLE";
                    case "파랑", "파란" -> "BLUE";
                    case "갈", "갈색" -> "BROWN";
                    case "초록", "녹" -> "GREEN";
                    case "빨강", "빨간", "적" -> "RED";
                    case "검정", "검은", "검", "블랙" -> "BLACK";
                    default -> name.toUpperCase(Locale.ROOT).replace(' ', '_');
                };
        try {
            return DyeColor.valueOf(color).getColor().asRGB();
        } catch (IllegalArgumentException invalid) {
            return -1;
        }
    }
}
