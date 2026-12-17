package wiki.creeper.harbor.world.ship;

/** Continuous currents plus a world-wide wind. Angles follow Minecraft yaw. */
record SeaConditions(double wind, double current) {
    static SeaConditions at(double x, double z, long seconds, int period) {
        double phase = seconds / (double) Math.max(1, period);
        double wind = Math.toRadians(45 * Math.floorMod((long) Math.floor(phase) * 3, 8));
        double tide = Math.sin(x / 180.0) + Math.cos(z / 220.0) + phase * 0.5;
        return new SeaConditions(wind, tide);
    }

    static String arrow(double angle, float yaw) {
        return switch (Math.floorMod(Math.round((Math.toDegrees(angle) - yaw) / 45), 8)) {
            case 0 -> "↑";
            case 1 -> "↗";
            case 2 -> "→";
            case 3 -> "↘";
            case 4 -> "↓";
            case 5 -> "↙";
            case 6 -> "←";
            default -> "↖";
        };
    }

    static boolean steered(float yaw, float initial, boolean left) {
        return Math.sin(Math.toRadians(yaw - initial)) * (left ? -1 : 1) > 0.5;
    }

    static double passageEffect(
            double flow,
            double surge,
            boolean success,
            boolean warning,
            boolean icebreaker,
            double maxDrag) {
        // Leave ordinary sailing and the entire steering window to the client.
        if (surge <= 0 || warning || (!success && icebreaker)) return 0;
        if (success) return Math.clamp(surge + flow, surge * 0.5, 0.55);
        return Math.clamp(flow - surge, -maxDrag, 0);
    }

    static int warningTicks(int duration, int seconds) {
        return Math.clamp(seconds, 1, Math.max(1, duration / 20 - 1)) * 20;
    }

    double effect(String hull, float yaw, double windStrength, double tideStrength) {
        double heading = Math.toRadians(yaw);
        double breeze = Math.cos(wind - heading) * windStrength;
        double flow = Math.cos(current - heading) * tideStrength;
        return switch (hull) {
            case "icebreaker" -> Math.max(0, breeze) + Math.max(0, flow);
            case "ocean_explorer" -> breeze + flow + Math.max(0, breeze) * 0.75;
            case "rowboat" -> breeze * 0.5 + flow;
            default -> breeze + flow;
        };
    }
}
