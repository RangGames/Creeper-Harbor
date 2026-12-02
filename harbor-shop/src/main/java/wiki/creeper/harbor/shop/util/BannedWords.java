package wiki.creeper.harbor.shop.util;

import org.slf4j.Logger;
import wiki.creeper.harbor.common.chat.WordFilter;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * The proxy's chat banned-word list on this backend (proposed): the proxy publishes it to Redis
 * {@value WordFilter#REDIS_KEY} and this re-reads it off the main thread every minute. Names that
 * players choose (pet names, display names) are rejected when they {@link #blocks} it. If Redis is
 * unreachable the last list is kept (empty until the first successful read).
 */
public final class BannedWords {

    private static final long REFRESH_TICKS = 20L * 60;

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private volatile WordFilter filter = WordFilter.EMPTY;
    private volatile boolean warned;

    public BannedWords(HarborApi api, Tasks tasks, Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
    }

    public void start() {
        var _ = tasks.timer(1, REFRESH_TICKS, this::refresh);
    }

    private void refresh() {
        var _ =
                tasks.async(
                        () -> {
                            try {
                                filter = WordFilter.load(api.redis());
                                warned = false;
                            } catch (RuntimeException e) {
                                if (!warned) {
                                    warned = true;
                                    log.warn(
                                            "금칙어 목록을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
                                }
                            }
                        });
    }

    /** Whether a player-chosen name contains a banned word. Any thread. */
    public boolean blocks(String name) {
        return filter.matches(name);
    }
}
