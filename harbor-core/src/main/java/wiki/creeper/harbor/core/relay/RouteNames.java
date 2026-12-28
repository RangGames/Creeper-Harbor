package wiki.creeper.harbor.core.relay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Read only display hints at command registration. Play checks availability and permissions. */
record RouteNames(
        List<String> regions, List<String> bosses, List<String> raids, List<String> dungeons) {
    static RouteNames load(Path root) {
        var regions = new ArrayList<String>();
        var bosses = new ArrayList<String>();
        var raids = new ArrayList<String>();
        var dungeons = new ArrayList<String>();
        for (var row : rows(root.resolve("regions.yml"))) {
            String id = row.string("id", "");
            if (id.startsWith("region/")) regions.add(id.substring(7));
        }
        for (String folder : List.of("bosses", "dungeons")) {
            Path dir = root.resolve(folder);
            if (!Files.isDirectory(dir)) continue;
            try (var files = Files.list(dir)) {
                for (var file :
                        files.filter(p -> p.toString().endsWith(".yml")).sorted().toList()) {
                    for (var row : rows(file)) {
                        String name = MiniMessage.miniMessage().stripTags(row.string("name", ""));
                        if (name.isBlank()) continue;
                        if (folder.equals("dungeons")) dungeons.add(name);
                        else {
                            bosses.add(name);
                            if (row.string("type", "").equals("raid")) raids.add(name);
                        }
                    }
                }
            } catch (IOException ex) {
                LoggerFactory.getLogger(RouteNames.class)
                        .warn("Cannot load {} suggestions", folder, ex);
            }
        }
        return new RouteNames(regions, bosses, raids, dungeons);
    }

    private static List<YamlNode> rows(Path file) {
        if (!Files.isRegularFile(file)) return List.of();
        return YamlNode.read(file, file.toString(), new ValidationErrors())
                .map(YamlNode::asList)
                .orElse(List.of());
    }
}
