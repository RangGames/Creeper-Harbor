package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.sql.*;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.QualityStars;

record CookOrder(String recipe, String chef, int batch, int stars, String main, String effect) {
    record History(int count, int best, String firstDay) {
        History(int count, int best) {
            this(count, best, "");
        }
    }

    record Book(Map<String, History> history, int count) {
        boolean knows(String recipe) {
            return history.containsKey(recipe);
        }

        int level() {
            return CookRules.level(count);
        }

        String rank() {
            int level = level();
            if (level >= 50) return "항구의 명인";
            if (level >= 40) return "요리 장인";
            if (level >= 30) return "수석 요리사";
            if (level >= 20) return "전문 요리사";
            if (level >= 10) return "항구 요리사";
            if (level >= 5) return "견습 요리사";
            return "초보 요리사";
        }

        int untilNext() {
            return Math.max(0, (level() * level() + 4) / 5 - count);
        }

        History get(String name) {
            return history.getOrDefault(name, new History(0, 0));
        }
    }

    static Book read(Connection c, UUID id) throws SQLException {
        Map<String, History> history = new HashMap<>();
        int count = 0;
        try (var st =
                c.prepareStatement(
                        "SELECT recipe,cooked,best_stars,first_day FROM kitchen_recipe WHERE uuid=?")) {
            st.setString(1, id.toString());
            try (var rs = st.executeQuery()) {
                while (rs.next()) {
                    int n = rs.getInt(2);
                    count += n;
                    history.put(
                            rs.getString(1),
                            new History(n, rs.getInt(3), Objects.toString(rs.getString(4), "")));
                }
            }
        }
        return new Book(Map.copyOf(history), count);
    }

    // A zero-count row registers a recipe. Existing meals already have a row.
    static void learn(Connection c, UUID id, String recipe) throws SQLException {
        try (var st =
                c.prepareStatement(
                        "INSERT INTO kitchen_recipe(uuid,recipe,cooked,best_stars) VALUES(?,?,0,0) ON DUPLICATE KEY UPDATE cooked=cooked")) {
            st.setString(1, id.toString());
            st.setString(2, recipe);
            st.executeUpdate();
        }
    }

    void recordMeal(Connection c, UUID id) throws SQLException {
        try (var st =
                c.prepareStatement(
                        "UPDATE kitchen_recipe SET first_day=IF(cooked=0,DATE(UTC_TIMESTAMP()+INTERVAL 9 HOUR),first_day), cooked=cooked+?, best_stars=GREATEST(best_stars,?) WHERE uuid=? AND recipe=?")) {
            st.setInt(1, batch);
            st.setInt(2, stars);
            st.setString(3, id.toString());
            st.setString(4, recipe);
            if (st.executeUpdate() != 1) throw new SQLException("Recipe not learned");
        }
    }

    void finish(ItemStack stack, UUID chefId, boolean icons) {
        MealIdentity.mark(stack, chefId, stars);
        var lore = new ArrayList<Component>();
        ItemLore prev = stack.getData(DataComponentTypes.LORE);
        if (prev != null) lore.addAll(prev.lines());
        lore.add(Component.empty());
        String label =
                switch (stars) {
                    case 1 -> "서툰 한 접시";
                    case 2 -> "소박한 요리";
                    case 4 -> "일품요리";
                    case 5 -> "명인의 요리";
                    default -> "맛있는 요리";
                };
        lore.add(
                QualityStars.decorate(
                        Component.text(
                                Quality.of(stars).display() + "  " + label, NamedTextColor.GOLD),
                        icons));
        lore.add(Component.text("주재료  " + main, NamedTextColor.WHITE));
        lore.add(Component.text(MealIdentity.CHEF_LABEL + chef, NamedTextColor.YELLOW));
        lore.add(Component.text(effect, NamedTextColor.AQUA));
        if (!effect.equals("허기 회복"))
            lore.add(
                    Component.text(
                            "기본 지속 시간 × " + (stars == 2 ? 90 : 100 + (stars - 3) * 15) + "%",
                            NamedTextColor.GRAY));
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(
                        lore.stream()
                                .map(
                                        x ->
                                                x.decorationIfAbsent(
                                                        TextDecoration.ITALIC,
                                                        TextDecoration.State.FALSE))
                                .toList()));
    }
}
