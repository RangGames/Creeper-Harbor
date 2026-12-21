package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PassageTest {
    @Test
    void quarteringWindChangesByHull() {
        var sea = new SeaConditions(0, 0);
        assertEquals(0.14, sea.effect("rowboat", 0, 0.12, 0.08), 1e-8);
        assertEquals(0.20, sea.effect("harbor_trawler", 0, 0.12, 0.08), 1e-8);
        assertEquals(0.29, sea.effect("ocean_explorer", 0, 0.12, 0.08), 1e-8);
        assertEquals(0, sea.effect("icebreaker", 180, 0.12, 0.08), 1e-8);
        assertTrue(sea.effect("harbor_trawler", 180, 0.12, 0.08) < 0);
    }

    @Test
    void steeringHandlesYawWrap() {
        assertEquals("↑", SeaConditions.arrow(0, 360));
        assertEquals("←", SeaConditions.arrow(0, 90));
        assertTrue(SeaConditions.steered(-145, 170, false));
        assertFalse(SeaConditions.steered(-145, 170, true));
        assertTrue(SeaConditions.steered(145, -170, true));
        assertFalse(SeaConditions.steered(-175, 170, false));
    }

    @Test
    void warningAndDragLeaveRoomToSteer() {
        assertEquals(60, SeaConditions.warningTicks(240, 3));
        assertEquals(40, SeaConditions.warningTicks(60, 3));
        assertEquals(0, SeaConditions.passageEffect(0, .2, false, true, false, .12), 1e-8);
        assertEquals(-.12, SeaConditions.passageEffect(-.2, .2, false, false, false, .12), 1e-8);
        assertEquals(.2, SeaConditions.passageEffect(0, .2, true, false, false, .12), 1e-8);
        assertEquals(0, SeaConditions.passageEffect(0, .2, false, false, true, .12), 1e-8);
    }

    @Test
    void ordinarySailingAndWarningsNeverOverrideInput() {
        var cruise = new CruiseSpeed();
        for (int tick = 0; tick < 600; tick++) {
            double flow = Math.sin(tick * 0.01) * 0.2;
            double calm = SeaConditions.passageEffect(flow, 0, false, false, false, .12);
            assertEquals(0, calm);
            assertEquals(0, SeaConditions.passageEffect(flow, .2, false, true, false, .12));
            assertEquals(0, cruise.next(true, true, .36, .36, .04, 1 + calm));
        }
        assertTrue(SeaConditions.passageEffect(-.2, .2, true, false, false, .12) > 0);
        assertEquals(0, SeaConditions.passageEffect(.12, .2, false, false, true, .12));
    }

    @Test
    void assistedCruiseIgnoresJitterAndReleasesOnTurnOrStop() {
        var cruise = new CruiseSpeed();
        assertEquals(0, cruise.next(true, true, .08, .36, .04, 1.3));
        assertEquals(.372, cruise.next(true, true, .36, .36, .04, 1.3), 1e-8);
        for (int i = 0; i < 20; i++) {
            double measured = i % 2 == 0 ? .33 : .52;
            assertEquals(
                    Math.min(.468, .384 + i * .012),
                    cruise.next(true, true, measured, .36, .04, 1.3),
                    1e-8);
        }
        assertEquals(0, cruise.next(true, false, .32, .36, .04, 1.3));
        assertEquals(.468, cruise.next(true, true, .55, .36, .04, 1.3), 1e-8);
        assertEquals(0, cruise.next(false, true, .45, .36, .04, 1.3));
        assertEquals(0, cruise.next(true, true, .1, .36, .04, 1.3));
        assertEquals(0, cruise.next(true, true, .36, .36, .04, 1));
        assertEquals(.3552, cruise.next(true, true, .36, .36, .04, .88), 1e-8);
        assertEquals(0, cruise.next(true, true, .36, .36, .04, 1));
    }

    @Test
    void currentsAreLocalButWindIsShared() {
        var a = SeaConditions.at(0, 0, 500, 240);
        var b = SeaConditions.at(300, -50, 500, 240);
        assertEquals(a.wind(), b.wind());
        assertNotEquals(a.current(), b.current());
        assertNotEquals(a.wind(), SeaConditions.at(0, 0, 740, 240).wind());
    }

    @Test
    void contractHasOneReferencePerRouteAndDispatchDay() {
        var c = new Consignment(1, 12345, 1, "palm_island", false);
        assertEquals(c, Consignment.decode(c.encode(), 1));
        assertEquals(c.exchange(), Consignment.decode(c.exchange().encode(), 1));
        assertNull(Consignment.decode(c.encode(), 2));
        assertNull(Consignment.decode("1:bad:1:x:false", 1));
        assertEquals(c.reference(), c.exchange().reference());
        assertEquals(c.reference(), new Consignment(1, 12345, 2, "palm_island", false).reference());
        assertNotEquals(
                c.reference(), new Consignment(1, 12346, 1, "palm_island", false).reference());
        assertFalse(c.enough(0, 2100, 48));
        assertTrue(c.enough(2010, 2100, 48));
    }

    @Test
    void tradeRateIsBoundedAndBonusAppliesOnce() {
        for (int i = 0; i < 40; i++) {
            long price = Consignment.price(i, "seal_rock", 100, 0);
            assertTrue(price >= 90 && price <= 110);
            assertEquals(Math.round(price * 1.15), Consignment.price(i, "seal_rock", 100, 0.15));
        }
    }

    @Test
    void openWaterRunSurvivesRepeatedLatePacketsOnEveryHull() {
        assertEquals(.4, CruiseSpeed.waterSpeed(.04), 1e-8);
        for (double hull : new double[] {1, 1.15, 1.30, 1.60}) {
            var cruise = new CruiseSpeed();
            double last = .4;
            for (int tick = 1; tick <= 600; tick++) {
                boolean moved = tick % 10 != 0;
                double speed = cruise.update(true, moved, false, last, .04, hull);
                if (!moved) assertEquals(0, speed);
                if (speed > 0) {
                    assertTrue(speed >= last - 1e-8);
                    last = speed;
                }
                if (tick > 130) assertEquals(.4 * hull * 1.1, last, 1e-8);
            }
            assertEquals(10, cruise.boostPercent());
            assertEquals(0, cruise.update(true, false, false, 0, .04, hull));
            assertEquals(0, cruise.boostPercent());
            assertEquals(0, cruise.update(true, true, false, .1, .04, hull));
        }
    }

    @Test
    void delayedPairDoesNotDistortSpeedOrHideStops() {
        assertEquals(0, ShipFx.sampleScale(0, .4, .4));
        assertEquals(.4, .8 * ShipFx.sampleScale(.8, 0, .4));
        assertEquals(1, ShipFx.sampleScale(.4, 0, .4));
        assertEquals(1, ShipFx.sampleScale(0, 0, .4));
    }

    @Test
    void turnsAndStormsImmediatelyEndTheStraightBonus() {
        var cruise = new CruiseSpeed();
        for (int i = 0; i < 100; i++) cruise.update(true, true, false, .4, .04, 1);
        assertEquals(10, cruise.boostPercent());
        assertEquals(0, cruise.update(false, false, false, .4, .04, 1));
        assertEquals(0, cruise.boostPercent());
        for (int i = 0; i < 100; i++) cruise.update(true, true, false, .4, .04, 1);
        assertTrue(cruise.update(true, true, true, .4, .04, .88) < .44);
        assertEquals(0, cruise.boostPercent());
    }

    @Test
    void cruisePacketsKeepTheRequestedMotionThroughTheClientPhysicsStep() {
        var cruise = new CruiseSpeed();
        double speed = .4;
        for (int tick = 0; tick < 600; tick++) {
            double command = cruise.update(true, true, false, speed, .04, 1);
            if (tick < 60) assertEquals(0, command);
            else {
                assertTrue(command > 0);
                var packet = ShipNavigator.cruisePacket(73, -.6, .8, command, .01);
                assertEquals(73, packet.id());
                assertEquals(.01, packet.movement().y, 1e-8);
                assertEquals(-.6 * command, packet.movement().x, 1e-8);
                assertEquals(.8 * command, packet.movement().z, 1e-8);
                speed = packet.movement().horizontalDistance();
            }
            speed = speed * .9 + .04;
            assertTrue(speed >= .4 - 1e-8);
        }
        assertEquals(.436, speed, 1e-8);
    }
}
