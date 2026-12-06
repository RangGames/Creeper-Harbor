package wiki.creeper.harbor.jobs.service;

import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.entity.Dummy;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import com.ticxo.modelengine.api.model.bone.BoneBehaviorTypes;
import com.ticxo.modelengine.api.model.bone.ModelBone;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/**
 * The job selection screen's posed character (proposed): the Model Engine model {@code job_pose}
 * (blueprint {@code job_pose.bbmodel}, classic player limb bones {@code phead_ pbody_ prarm_ plarm_
 * prleg_ plleg_}) wearing the viewer's own skin, shown to that viewer only. One looping animation
 * per job line, named by the line key. Loaded only while Model Engine is installed.
 */
final class JobPoseModel {

    static final String MODEL = "job_pose";

    private final Dummy<?> dummy;
    private final ActiveModel model;
    private @Nullable String playing;

    private JobPoseModel(Dummy<?> dummy, ActiveModel model) {
        this.dummy = dummy;
        this.model = model;
    }

    /**
     * Spawns the model at {@code at} (yaw = facing) for {@code viewer}; null if it is not loaded.
     */
    static @Nullable JobPoseModel spawn(Player viewer, Location at) {
        ActiveModel model;
        try {
            model = ModelEngineAPI.createActiveModel(MODEL);
        } catch (RuntimeException e) {
            return null;
        }
        if (model == null) {
            return null;
        }
        Dummy<?> dummy = new Dummy<>();
        dummy.setLocation(at);
        dummy.setYBodyRot(at.getYaw());
        dummy.setYHeadRot(at.getYaw());
        // Not shown to whoever is near: only to the viewer
        dummy.setDetectingPlayers(false);
        ModeledEntity entity = ModelEngineAPI.createModeledEntity(dummy);
        entity.addModel(model, true);
        for (ModelBone bone : model.getBones().values()) {
            bone.getBoneBehavior(BoneBehaviorTypes.PLAYER_LIMB)
                    .ifPresent(limb -> limb.setTexture(viewer));
        }
        dummy.setForceViewing(viewer, true);
        return new JobPoseModel(dummy, model);
    }

    /** Switches to the looping pose animation of that name. */
    void pose(String animation) {
        if (animation.equals(playing)) {
            return;
        }
        if (playing != null) {
            model.getAnimationHandler().stopAnimation(playing);
        }
        model.getAnimationHandler().playAnimation(animation, 0.25, 0.25, 1, true);
        playing = animation;
    }

    void remove() {
        dummy.setRemoved(true);
    }
}
