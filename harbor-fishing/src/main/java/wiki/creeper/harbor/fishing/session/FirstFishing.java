package wiki.creeper.harbor.fishing.session;

/** Practice on the actual safe band without ticking health, patterns or escape clocks. */
final class FirstFishing {
    static final String DONE = "tutorial/fishing_practiced";

    enum Step {
        HOLD,
        RELEASE,
        AGAIN,
        PLAY
    }

    private Step step = Step.HOLD;
    private int age;
    int biteTicks;

    Step step() {
        return step;
    }

    boolean remind() {
        return age % 20 == 0;
    }

    void practice(Minigame game, boolean reeling) {
        double low = game.safeLow(), width = game.safeHigh() - low;
        double highMark = low + width * .90;
        double lowMark = low + width * .10;
        double target = game.tension();
        age++;
        switch (step) {
            case HOLD -> {
                if (reeling) target = Math.min(highMark, target + width / 30);
                if (reeling && target >= highMark) move(Step.RELEASE);
            }
            case RELEASE -> {
                if (!reeling) target = Math.max(lowMark, target - width / 30);
                if (!reeling && target <= lowMark) move(Step.AGAIN);
            }
            case AGAIN -> {
                if (reeling) target = Math.min(low + width * .45, target + width / 30);
                if (reeling && target >= low + width * .45) move(Step.PLAY);
            }
            case PLAY -> {
                return;
            }
        }
        game.addTension(target - game.tension());
    }

    private void move(Step next) {
        step = next;
        age = 0;
    }
}
