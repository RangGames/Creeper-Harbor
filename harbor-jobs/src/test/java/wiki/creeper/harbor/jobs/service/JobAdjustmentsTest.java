package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static wiki.creeper.harbor.jobs.service.JobAdjustments.Operation.*;
import static wiki.creeper.harbor.jobs.service.JobAdjustments.edit;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.jobs.service.JobProgression.Progress;

class JobAdjustmentsTest {
    private final LevelCurve curve = new LevelCurve(2, 2.05, 10, 70);
    private final Progress current = new Progress(20, 50, 0);

    @Test
    void levels() {
        assertEquals(new Progress(25, 0, 0), edit(curve, 30, current, true, SET, 25));
        assertEquals(new Progress(70, 0, 0), edit(curve, 30, current, true, ADD, 70));
        assertEquals(new Progress(1, 0, 0), edit(curve, 30, current, true, REMOVE, 70));
        assertEquals(new Progress(1, 0, 0), edit(curve, 30, current, true, RESET, 0));
        var first = new Progress(1, 0, 5);
        assertEquals(first, edit(curve, 30, first, true, REMOVE, 1));
    }

    @Test
    void experience() {
        assertEquals(new Progress(20, 25, 0), edit(curve, 30, current, false, SET, 25));
        assertEquals(
                new Progress(20, curve.need(20) - 1, 0),
                edit(curve, 30, current, false, SET, Long.MAX_VALUE));
        assertEquals(
                new Progress(20, 0, 0), edit(curve, 30, current, false, REMOVE, Long.MAX_VALUE));
        var capped = new Progress(30, 0, 100);
        assertEquals(new Progress(30, 0, 80), edit(curve, 30, capped, false, REMOVE, 20));
        assertEquals(new Progress(30, 0, 0), edit(curve, 30, capped, false, RESET, 0));
        assertEquals(
                new Progress(30, 0, curve.need(30)),
                edit(curve, 30, capped, false, SET, Long.MAX_VALUE));
        assertEquals(
                new Progress(30, 0, curve.need(30)),
                JobProgression.advance(curve, 20, 50, 0, Long.MAX_VALUE, 30));
    }
}
