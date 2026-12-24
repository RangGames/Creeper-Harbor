package wiki.creeper.harbor.collection;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.collection.api.CollectionEntry;
import wiki.creeper.harbor.collection.data.CollectionRepository;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.FishArgs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.OfflineAdmin;

record OfflineCollection(HarborApi api) implements OfflineAdmin {
    @Override
    public @Nullable Edit prepare(String[] a) {
        if (a.length < 5 || !a[0].equals("collection")) return null;
        boolean hint = a[1].equals("hint");
        if (!hint && !a[1].equals("entry")) return null;
        String name = hint ? a[3] : a[4];
        var def = FishArgs.resolve(api.content().snapshot(), name.replace("\"", ""));
        if (def.isEmpty()) return (c, id, season, ledger) -> "등록된 어종이 아닙니다.";
        var fish = def.get();
        return (c, id, season, ledger) -> {
            var key = fish.id();
            var sid = new SeasonId(season);
            if (hint) {
                int level = Integer.parseInt(a[4]);
                if (level > 0) CollectionRepository.upsertHint(c, id, key, level, "admin");
                return key + " · 힌트를 확인했습니다.";
            }
            if (a[3].equals("remove")) {
                CollectionRepository.deleteCollection(c, id, sid, key);
                return key + " · 도감에서 삭제했습니다.";
            }
            double size =
                    a.length == 7
                            ? Math.clamp(Double.parseDouble(a[5]), fish.sizeMin(), fish.sizeMax())
                            : fish.sizeMin();
            int quality = a.length == 7 ? Integer.parseInt(a[6]) : 1;
            var old = CollectionRepository.load(c, id, sid);
            var first = CollectionEntry.first(Instant.now(), size, quality);
            var total = old.total().get(key);
            var current = old.season().get(key);
            CollectionRepository.upsertCollection(
                    c, id, null, key, total == null ? first : total.merge(size, quality));
            CollectionRepository.upsertCollection(
                    c, id, sid, key, current == null ? first : current.merge(size, quality));
            return key + " · 도감에 등록했습니다.";
        };
    }
}
