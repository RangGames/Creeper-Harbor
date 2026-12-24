package wiki.creeper.harbor.jobs.api;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.JobLine;

/** Successful activity units (proposed). One practice track per signature skill. */
public enum Practice {
    ROD(null),
    HELM(JobLine.EXPLORE),
    RARE_CATCH(JobLine.COLLECT),
    PRODUCTION(JobLine.PRODUCE),
    SALE(JobLine.ECONOMY);

    private final @Nullable JobLine line;

    Practice(@Nullable JobLine line) {
        this.line = line;
    }

    public String key() {
        return line == null ? "common" : line.key();
    }

    public boolean available(int tier, Optional<JobLine> current) {
        return this == ROD || (tier >= 2 && current.filter(l -> l == line).isPresent());
    }

    public static Optional<Practice> specialty(int tier, Optional<JobLine> current) {
        if (tier < 2) return Optional.empty();
        return current.map(
                l ->
                        switch (l) {
                            case EXPLORE -> HELM;
                            case COLLECT -> RARE_CATCH;
                            case PRODUCE -> PRODUCTION;
                            case ECONOMY -> SALE;
                        });
    }
}
