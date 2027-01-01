package com.a8d4.ds1;

/**
 * Guided 5-step Wheel Speed Calibration Wizard using External GPS vs ECU raw wheel speed.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class WheelSpeedCalibrator {
    public static final int STATE_IDLE = 0;
    public static final int STATE_VERIFY_GPS = 1;
    public static final int STATE_VERIFY_CRUISE = 2;
    public static final int STATE_SAMPLING = 3;
    public static final int STATE_COMPLETE = 4;
    public static final int STATE_FAILED = 5;

    public static final double CRUISE_MIN_MPH = 40.0;
    public static final double CRUISE_MAX_MPH = 80.0;
    public static final double CRUISE_MAX_SPREAD_MPH = 1.5;
    public static final double CAR_GPS_CRUISE_MAX_SPREAD_MPH = 3.5;
    public static final double CRUISE_MAX_WHL_SPREAD_MPH = 1.8;
    public static final long CRUISE_SETTLE_MS = 3000L;
    public static final long SAMPLE_WINDOW_MS = 5000L;
    public static final long CAR_SAMPLE_WINDOW_MS = 8000L;
    public static final int MIN_SAMPLES = 20;

    private int state = STATE_IDLE;
    private long stepStartedAtMs = 0L;
    private long cruiseStableStartMs = 0L;
    private double cruiseMinGps = 0.0;
    private double cruiseMaxGps = 0.0;
    private double cruiseMinWhl = 0.0;
    private double cruiseMaxWhl = 0.0;
    private double anchorGpsMph = 0.0;
    private double anchorWhlMph = 0.0;

    private double sumGpsMph = 0.0;
    private double sumRawWhlMph = 0.0;
    private int sampleCount = 0;

    private double oldFactor = 1.000;
    private double computedFactor = 1.000;
    private String activeGpsSourceLabel = "External GPS";
    private String liveHint = "";
    private String failReason = "";

    public synchronized void start(long nowMs, Ds1Config cfg) {
        state = STATE_VERIFY_GPS;
        stepStartedAtMs = nowMs;
        cruiseStableStartMs = 0L;
        sumGpsMph = 0.0;
        sumRawWhlMph = 0.0;
        sampleCount = 0;
        oldFactor = (cfg != null) ? cfg.tireCircFactor : 1.000;
        computedFactor = oldFactor;
        activeGpsSourceLabel = (cfg != null && Ds1Config.CAL_GPS_CAR.equals(cfg.calGpsSource))
                ? "Car GPS" : "External GPS";
        failReason = "";
        liveHint = "Checking DS1 wheel speed & " + activeGpsSourceLabel + " fix...";
    }

    public synchronized void cancel() {
        state = STATE_IDLE;
        cruiseStableStartMs = 0L;
        sumGpsMph = 0.0;
        sumRawWhlMph = 0.0;
        sampleCount = 0;
        liveHint = "";
        failReason = "";
    }

    public synchronized int getState() { return state; }
    public synchronized double getOldFactor() { return oldFactor; }
    public synchronized double getComputedFactor() { return computedFactor; }
    public synchronized String getActiveGpsSourceLabel() { return activeGpsSourceLabel; }
    public synchronized int getSampleCount() { return sampleCount; }
    public synchronized String getLiveHint() { return liveHint; }
    public synchronized String getFailReason() { return failReason; }

    public synchronized double getAvgGpsMph() {
        return sampleCount > 0 ? (sumGpsMph / sampleCount) : 0.0;
    }

    public synchronized double getAvgRawWheelMph() {
        return sampleCount > 0 ? (sumRawWhlMph / sampleCount) : 0.0;
    }

    private boolean isCarGpsSource() {
        return "Car GPS".equals(activeGpsSourceLabel);
    }

    private long activeSampleWindowMs() {
        return isCarGpsSource() ? CAR_SAMPLE_WINDOW_MS : SAMPLE_WINDOW_MS;
    }

    private double activeCruiseMaxGpsSpread() {
        return isCarGpsSource() ? CAR_GPS_CRUISE_MAX_SPREAD_MPH : CRUISE_MAX_SPREAD_MPH;
    }

    private double activeSampleDriftLimitMph() {
        return isCarGpsSource() ? 4.5 : 2.5;
    }

    public synchronized double getProgressFrac(long nowMs) {
        if (state == STATE_VERIFY_CRUISE) {
            if (cruiseStableStartMs <= 0L) return 0.0;
            return clamp01((nowMs - cruiseStableStartMs) / (double) CRUISE_SETTLE_MS);
        }
        if (state == STATE_SAMPLING) {
            return clamp01((nowMs - stepStartedAtMs) / (double) activeSampleWindowMs());
        }
        if (state == STATE_COMPLETE) return 1.0;
        return 0.0;
    }

    public synchronized String getStepLabel() {
        switch (state) {
            case STATE_VERIFY_GPS: return "Step 1/3: Verify DS1 & GPS Signal";
            case STATE_VERIFY_CRUISE: return "Step 2/3: Set Steady Cruise (40-80 mph)";
            case STATE_SAMPLING: return "Step 3/3: Sampling Speed Ratio...";
            case STATE_COMPLETE: return "Calibration Complete & Saved";
            case STATE_FAILED: return "Calibration Aborted";
            default: return "Wheel Speed Calibration";
        }
    }

    public synchronized void update(long nowMs, boolean ds1Live, double rawWheelMph, double pedalPct,
                                    boolean gpsFixFresh, double gpsMph, int gpsHz, int gpsSats,
                                    Ds1Config cfg) {
        update(nowMs, ds1Live, rawWheelMph, pedalPct, gpsFixFresh, gpsMph, gpsHz, gpsSats,
                activeGpsSourceLabel, cfg);
    }

    public synchronized void update(long nowMs, boolean ds1Live, double rawWheelMph, double pedalPct,
                                    boolean gpsFixFresh, double gpsMph, int gpsHz, int gpsSats,
                                    String gpsSourceLabel, Ds1Config cfg) {
        if (state == STATE_IDLE || state == STATE_COMPLETE || state == STATE_FAILED) return;
        if (gpsSourceLabel != null && gpsSourceLabel.length() > 0) {
            activeGpsSourceLabel = gpsSourceLabel;
        }

        boolean hasWhl = ds1Live && !Double.isNaN(rawWheelMph) && rawWheelMph >= 0.0;
        boolean hasGps = gpsFixFresh && !Double.isNaN(gpsMph) && gpsMph >= 0.0;

        if (state == STATE_VERIFY_GPS) {
            if (hasWhl && hasGps) {
                state = STATE_VERIFY_CRUISE;
                stepStartedAtMs = nowMs;
                cruiseStableStartMs = 0L;
                liveHint = activeGpsSourceLabel + " OK (" + (gpsHz > 0 ? (gpsHz + "Hz") : "Lock")
                        + ", " + Math.max(0, gpsSats) + " sat). Set Cruise 40-80 mph.";
            } else if (!hasWhl && !hasGps) {
                liveHint = "Waiting for DS1 stream & " + activeGpsSourceLabel + " fix...";
            } else if (!hasWhl) {
                liveHint = activeGpsSourceLabel + " OK - waiting for DS1 wheel speed...";
            } else {
                liveHint = "DS1 OK - waiting for " + activeGpsSourceLabel + " fix...";
            }
            return;
        }

        if (state == STATE_VERIFY_CRUISE) {
            if (!hasWhl || !hasGps) {
                cruiseStableStartMs = 0L;
                liveHint = !hasGps ? "Waiting for GPS lock..." : "Waiting for DS1 connection...";
                return;
            }
            if (gpsMph < CRUISE_MIN_MPH || gpsMph > CRUISE_MAX_MPH) {
                cruiseStableStartMs = 0L;
                liveHint = "Accelerate to 40-80 mph & engage Cruise Control";
                return;
            }
            if (!Double.isNaN(pedalPct) && pedalPct >= 45.0) {
                cruiseStableStartMs = 0L;
                liveHint = "Release throttle pedal & let Cruise hold speed";
                return;
            }
            if (cruiseStableStartMs <= 0L) {
                resetCruiseWindow(nowMs, gpsMph, rawWheelMph);
            } else {
                if (gpsMph < cruiseMinGps) cruiseMinGps = gpsMph;
                if (gpsMph > cruiseMaxGps) cruiseMaxGps = gpsMph;
                if (rawWheelMph < cruiseMinWhl) cruiseMinWhl = rawWheelMph;
                if (rawWheelMph > cruiseMaxWhl) cruiseMaxWhl = rawWheelMph;
                if ((cruiseMaxGps - cruiseMinGps) > activeCruiseMaxGpsSpread()
                        || (cruiseMaxWhl - cruiseMinWhl) > CRUISE_MAX_WHL_SPREAD_MPH) {
                    resetCruiseWindow(nowMs, gpsMph, rawWheelMph);
                }
            }
            long heldMs = nowMs - cruiseStableStartMs;
            int tenthsLeft = (int) Math.max(0L, ((CRUISE_SETTLE_MS - heldMs) + 99L) / 100L);
            liveHint = "Steady cruise detected - hold " + (tenthsLeft / 10) + "." + (tenthsLeft % 10) + "s...";
            if (heldMs >= CRUISE_SETTLE_MS) {
                state = STATE_SAMPLING;
                stepStartedAtMs = nowMs;
                anchorGpsMph = (cruiseMinGps + cruiseMaxGps) * 0.5;
                anchorWhlMph = (cruiseMinWhl + cruiseMaxWhl) * 0.5;
                sumGpsMph = 0.0;
                sumRawWhlMph = 0.0;
                sampleCount = 0;
                long sampleWin = activeSampleWindowMs();
                liveHint = "Hold Cruise steady for " + (sampleWin / 1000L) + ".0s...";
            }
            return;
        }

        if (state == STATE_SAMPLING) {
            if (!hasWhl || !hasGps) {
                fail("Lost GPS or DS1 telemetry during sampling");
                return;
            }
            if (rawWheelMph < 20.0 || gpsMph < (CRUISE_MIN_MPH - 5.0) || gpsMph > (CRUISE_MAX_MPH + 5.0)) {
                fail("Speed dropped outside 35-85 mph window");
                return;
            }
            if (!Double.isNaN(pedalPct) && pedalPct >= 45.0) {
                fail("Heavy throttle interrupted Cruise sampling");
                return;
            }
            double driftLimit = activeSampleDriftLimitMph();
            if (Math.abs(gpsMph - anchorGpsMph) > driftLimit || Math.abs(rawWheelMph - anchorWhlMph) > 3.0) {
                fail("Speed changed > " + driftLimit + " mph during sampling");
                return;
            }
            sumGpsMph += gpsMph;
            sumRawWhlMph += rawWheelMph;
            sampleCount++;

            long sampleWin = activeSampleWindowMs();
            long elapsed = nowMs - stepStartedAtMs;
            int remTenths = (int) Math.max(0L, ((sampleWin - elapsed) + 99L) / 100L);
            liveHint = "Sampling (" + sampleCount + " pts) - " + (remTenths / 10) + "." + (remTenths % 10) + "s left";

            if (elapsed >= sampleWin) {
                if (sampleCount < MIN_SAMPLES || sumRawWhlMph <= 1.0) {
                    fail("Insufficient samples (" + sampleCount + ")");
                    return;
                }
                double rawFactor = sumGpsMph / sumRawWhlMph;
                if (rawFactor < Ds1Config.TIRE_FACTOR_MIN || rawFactor > Ds1Config.TIRE_FACTOR_MAX) {
                    fail("Factor " + Ds1Config.formatTireFactor(rawFactor) + " outside 0.850-1.150");
                    return;
                }
                computedFactor = Ds1Config.clampTireFactor(rawFactor);
                if (cfg != null) {
                    oldFactor = cfg.tireCircFactor;
                    cfg.tireCircFactor = computedFactor;
                    cfg.save();
                }
                state = STATE_COMPLETE;
                liveHint = "Saved Tire Factor " + Ds1Config.formatTireFactor(computedFactor);
            }
        }
    }

    private void resetCruiseWindow(long nowMs, double gpsMph, double rawWheelMph) {
        cruiseStableStartMs = nowMs;
        cruiseMinGps = gpsMph;
        cruiseMaxGps = gpsMph;
        cruiseMinWhl = rawWheelMph;
        cruiseMaxWhl = rawWheelMph;
    }

    private void fail(String reason) {
        state = STATE_FAILED;
        failReason = reason;
        liveHint = reason;
    }

    private static double clamp01(double v) {
        if (v < 0.0) return 0.0;
        if (v > 1.0) return 1.0;
        return v;
    }
}
