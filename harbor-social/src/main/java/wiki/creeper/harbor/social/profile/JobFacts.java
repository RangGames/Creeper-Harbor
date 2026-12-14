package wiki.creeper.harbor.social.profile;

import java.util.Map;
import java.util.UUID;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.jobs.api.JobState;
import wiki.creeper.harbor.jobs.api.JobsService;
import wiki.creeper.harbor.jobs.content.JobLineDef;

/** Bridge (loaded only when Harbor-Jobs is enabled): job name and level. */
final class JobFacts {

    private JobFacts() {}

    static void put(HarborApi api, UUID player, Map<String, String> out) {
        JobsService jobs = api.service(JobsService.class).orElse(null);
        if (jobs == null) {
            return;
        }
        JobState state = jobs.state(player);
        int tier = state.tier().level();
        String name = null;
        for (JobLineDef def : api.content().snapshot().all(JobLineDef.TYPE).values()) {
            if (state.line().isEmpty() || state.line().get() == def.line()) {
                name = def.name(state.line().isEmpty() ? 1 : tier);
                break;
            }
        }
        if (name != null) {
            out.put("job", name);
        }
        out.put("level", String.valueOf(state.level()));
    }
}
