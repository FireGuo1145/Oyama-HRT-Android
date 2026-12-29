package uk.mahiro.hrt.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PkEngineTest {

    @Test
    fun evInjectionProducesExpectedSteadyStateRange() {
        val baseH = 490000.0
        val events = (0 until 8).map { i ->
            DoseEvent(
                id = "ev_$i",
                route = Route.INJECTION,
                timeH = baseH + i * 7.0 * 24.0,
                doseMG = 4.0,
                ester = Ester.EV,
            )
        }
        val sim = PkEngine.runSimulation(events, bodyWeightKG = 60.0, nowH = baseH + 7 * 7.0 * 24.0 + 48.0)
        assertNotNull(sim)
        val peak = PkEngine.e2At(sim, baseH + 7 * 7.0 * 24.0 + 48.0)
        val trough = PkEngine.e2At(sim, baseH + 7 * 7.0 * 24.0 - 1.0)
        assertTrue("Expected EV 4mg/7d peak > 200 pg/mL, got $peak", peak > 200.0)
        assertTrue("Expected EV 4mg/7d trough > 40 pg/mL, got $trough", trough > 40.0)
        assertTrue("Expected peak > trough", peak > trough)
    }

    @Test
    fun cpaOralTwoPhaseMatchesAndrocurSmpcPeak() {
        // Androcur SmPC: 100 mg single dose at 70 kg peaks around ~285 ng/mL at ~3 h
        val baseH = 490000.0
        val events = listOf(
            DoseEvent("cpa_1", Route.ORAL, baseH, 100.0, Ester.CPA),
        )
        val sim = PkEngine.runSimulation(events, bodyWeightKG = 70.0, nowH = baseH + 3.0)
        assertNotNull(sim)
        val peak3h = PkEngine.cpaAt(sim, baseH + 3.0)
        val day2 = PkEngine.cpaAt(sim, baseH + 48.0)
        assertTrue("Expected CPA 100mg 3h peak near 285 ng/mL (220..350), got $peak3h", peak3h in 220.0..350.0)
        assertTrue("Expected CPA 48h level still > 5 ng/mL, got $day2", day2 > 5.0)
        assertEquals(peak3h, PkEngine.adjunctAt(sim, Ester.CPA, baseH + 3.0), 1e-6)
    }

    @Test
    fun cpaAdvisoryFlagsExcessDailyAndAllowsEveryOtherDay25mg() {
        val nowH = 490500.0
        // 25 mg every other day = 12.5 mg/day (at ceiling, should NOT warn)
        val okEvents = listOf(
            DoseEvent("c1", Route.ORAL, nowH - 48.0, 25.0, Ester.CPA),
            DoseEvent("c2", Route.ORAL, nowH, 25.0, Ester.CPA),
        )
        assertNull(AdvisoriesEngine.getDoseAdvisory(okEvents, nowH))

        // 25 mg daily = 25 mg/day (> 12.5 ceiling, MUST warn CPA)
        val highEvents = listOf(
            DoseEvent("c1", Route.ORAL, nowH - 24.0, 25.0, Ester.CPA),
            DoseEvent("c2", Route.ORAL, nowH, 25.0, Ester.CPA),
        )
        assertEquals(DoseAdvisoryKind.CPA, AdvisoriesEngine.getDoseAdvisory(highEvents, nowH))

        // High E2 + High CPA -> E2_CPA combined warning
        val bothHigh = highEvents + DoseEvent("e1", Route.ORAL, nowH, 16.0, Ester.E2)
        assertEquals(DoseAdvisoryKind.E2_CPA, AdvisoriesEngine.getDoseAdvisory(bothHigh, nowH))
    }

    @Test
    fun testosteroneEnanthateInjectionProducesExpectedLevels() {
        val baseH = 490000.0
        val events = (0 until 10).map { i ->
            DoseEvent(
                id = "te_$i",
                route = Route.INJECTION,
                timeH = baseH + i * 7.0 * 24.0,
                doseMG = 75.0,
                ester = Ester.TE,
            )
        }
        val sim = PkEngine.runSimulation(events, bodyWeightKG = 70.0, nowH = baseH + 9 * 7.0 * 24.0 + 72.0)
        assertNotNull(sim)
        val mid = PkEngine.tAt(sim, baseH + 9 * 7.0 * 24.0 + 72.0)
        assertTrue("Expected TE 75mg/wk mid-week level between 300 and 1200 ng/dL, got $mid", mid in 300.0..1200.0)
    }

    @Test
    fun allCalibrationMethodsWorkAndProduceValidScales() {
        val baseH = 490000.0
        val events = (0 until 8).map { i ->
            DoseEvent("ev_$i", Route.INJECTION, baseH + i * 7.0 * 24.0, 4.0, Ester.EV)
        }
        val sim = PkEngine.runSimulation(events, bodyWeightKG = 60.0, nowH = baseH + 7 * 7.0 * 24.0 + 72.0)!!
        val labs = listOf(
            LabResult("l1", baseH + 5 * 7.0 * 24.0 + 48.0, PkEngine.e2At(sim, baseH + 5 * 7.0 * 24.0 + 48.0) * 1.25, "pg/ml"),
            LabResult("l2", baseH + 6 * 7.0 * 24.0 + 96.0, PkEngine.e2At(sim, baseH + 6 * 7.0 * 24.0 + 96.0) * 1.30, "pg/ml"),
            LabResult("l3", baseH + 7 * 7.0 * 24.0 + 144.0, PkEngine.e2At(sim, baseH + 7 * 7.0 * 24.0 + 144.0) * 1.28, "pg/ml"),
        )
        for (method in listOf(CalibrationMethod.MIPD, CalibrationMethod.EKF, CalibrationMethod.OU_KALMAN, CalibrationMethod.BAYES, CalibrationMethod.MCMC)) {
            val cal = CalibrationEngine.fitCalibration(sim, labs, HRTMode.TRANSFEM, method, events = events, bodyWeightKG = 60.0)
            assertEquals(3, cal.n)
            assertTrue("Method $method scale expected > 1.05, got ${cal.scale}", cal.scale > 1.05)
            assertNotNull("Method $method errorSdFn expected non-null with 3 labs", cal.errorSdFn)
        }
    }
}
