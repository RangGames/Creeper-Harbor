package wiki.creeper.harbor.season.api;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.SeasonContentView;
import wiki.creeper.harbor.season.content.SeasonDef;

/** Storage season 1 is the closed beta. Public numbered seasons start at storage season 2. */
public final class SeasonNames {
    private SeasonNames() {}

    public static int storageId(int publicNumber) {
        return Math.addExact(publicNumber, 1);
    }

    static int publicNumber(int storageId) {
        return storageId - 1;
    }

    public static String name(HarborApi api, int id) {
        return SeasonContentView.defs(api.content().snapshot())
                .get(id)
                .map(SeasonDef::name)
                .filter(n -> !n.isBlank())
                .orElseGet(() -> fallback(api, id));
    }

    private static String fallback(HarborApi api, int id) {
        if (id <= 0) return api.messages().plainText("season.info.permanent");
        if (id == 1) return api.messages().plainText("season.info.beta");
        return PlainTextComponentSerializer.plainText()
                .serialize(
                        api.messages()
                                .get(
                                        "season.info.public_number",
                                        Placeholder.unparsed(
                                                "number", String.valueOf(publicNumber(id)))));
    }

    public static String shortName(HarborApi api, int id) {
        return compact(name(api, id));
    }

    static String compact(String name) {
        int split = name.indexOf(" · ");
        return split > 0 ? name.substring(0, split) : name;
    }
}
