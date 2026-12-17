package wiki.creeper.harbor.common.content;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.util.SourcePos;

/**
 * Collects references to other content during parsing. They are checked all at once after every
 * file is read.
 */
public final class ParseContext {

    /** One reference: which ID of which type was referenced from where. */
    public record Reference(
            String targetType, HarborId id, SourcePos pos, @Nullable HarborId owner) {
        public Reference(String targetType, HarborId id, SourcePos pos) {
            this(targetType, id, pos, null);
        }
    }

    private @Nullable HarborId owner;

    void owner(@Nullable HarborId id) {
        owner = id;
    }

    private final List<Reference> references = new ArrayList<>();

    /**
     * Registers a reference. If the target type is not registered with the loader (that module is
     * not present yet), the check is skipped.
     *
     * @param targetType target type name (e.g. {@code region})
     */
    public void ref(String targetType, HarborId id, SourcePos pos) {
        references.add(new Reference(targetType, id, pos, owner));
    }

    List<Reference> references() {
        return Collections.unmodifiableList(references);
    }
}
