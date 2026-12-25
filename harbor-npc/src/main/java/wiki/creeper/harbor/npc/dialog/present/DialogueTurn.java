package wiki.creeper.harbor.npc.dialog.present;

/** A short eased turn, sampled from the starting orientation rather than client feedback. */
record DialogueTurn(float yaw, float pitch, int start, int duration) {
    static float shortest(float degrees) {
        float delta = degrees % 360f;
        if (delta > 180) return delta - 360;
        if (delta < -180) return delta + 360;
        return delta;
    }

    static DialogueTurn begin(
            float yaw, float pitch, float targetYaw, float targetPitch, int tick) {
        double angle = Math.hypot(shortest(targetYaw - yaw), targetPitch - pitch);
        return new DialogueTurn(yaw, pitch, tick, Math.clamp(Math.round(7 + angle / 17), 7, 13));
    }

    float progress(int tick) {
        float u = Math.clamp((tick - start) / (float) duration, 0f, 1f);
        return u * u * (3 - 2 * u);
    }

    float yawAt(float target, int tick) {
        return yaw + shortest(target - yaw) * progress(tick);
    }

    float pitchAt(float target, int tick) {
        return pitch + (target - pitch) * progress(tick);
    }
}
