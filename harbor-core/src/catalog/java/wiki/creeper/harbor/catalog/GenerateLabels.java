package wiki.creeper.harbor.catalog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Compile display names without exposing locations, rewards or other backend-specific data. */
public final class GenerateLabels {
    private GenerateLabels() {}

    public static void main(String[] args) throws IOException {
        var labels = new TreeMap<String, String>();
        var legacy = new TreeMap<String, String>();
        var yaml = new Yaml(new SafeConstructor(new LoaderOptions()));
        for (int i = 1; i < args.length; i++) {
            var file = Path.of(args[i]);
            var target = file.endsWith("legacy.yml") ? legacy : labels;
            List<Map<String, Object>> rows = yaml.load(Files.readString(file));
            if (rows == null) continue;
            for (var row : rows) {
                String id = (String) row.get("id");
                String name = (String) row.get("name");
                if (id == null
                        || name == null
                        || name.isBlank()
                        || name.contains("\n")
                        || name.contains("\t")) {
                    throw new IllegalArgumentException(
                            "Missing or invalid name " + id + " in " + file);
                }
                if (!id.contains(":")) id = "harbor:" + id;
                String previous = target.putIfAbsent(id, name);
                if (previous != null && !previous.equals(name))
                    throw new IllegalArgumentException("Conflicting names for " + id);
            }
        }
        legacy.forEach(labels::putIfAbsent);
        Path output = Path.of(args[0]);
        Files.createDirectories(output.getParent());
        try (var writer = Files.newBufferedWriter(output)) {
            for (var entry : labels.entrySet()) {
                writer.write(entry.getKey() + "\t" + entry.getValue() + "\n");
            }
        }
    }
}
