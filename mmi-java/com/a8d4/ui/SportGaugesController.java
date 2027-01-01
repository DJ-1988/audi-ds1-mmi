package com.a8d4.ui;

import com.a8d4.ds1.Ds1Config;
import com.a8d4.ds1.Ds1Logger;
import com.a8d4.ds1.Ds1Protocol;
import com.a8d4.ds1.Ds1State;

/**
 * Native 800x480 MMI 3G+ (d4) screen state, rotary-knob navigation,
 * unit formatting, readiness/fault evaluation, and DS1 control bridge.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class SportGaugesController {
    public static final int SCREEN_MAIN_MENU = 0;
    public static final int SCREEN_SPORT_GAUGES = 1;
    public static final int SCREEN_DATALOGS = 2;
    public static final int SCREEN_SETUP = 3;

    public static final int SHIFT_NONE = 0;
    public static final int SHIFT_ARMED = 1;
    public static final int SHIFT_SWEEP = 2;
    public static final int SHIFT_RED_FLASH = 3;
    public static final int SHIFT_LEAD_MAX_RPM = 600;

    public static final int WIDTH = 800;
    public static final int HEIGHT = 480;

    private final Ds1Config config;
    private final Ds1State ds1;
    private final Ds1Logger logger;

    private int activeScreen = SCREEN_MAIN_MENU;
    private int focusIndex = 0;
    private int volumeLevel = 14;
    private long volumeOverlayUntilMs = 0L;

    public SportGaugesController(Ds1Config config, Ds1State ds1, Ds1Logger logger) {
        this.config = config;
        this.ds1 = ds1;
        this.logger = logger;
    }

    public int getActiveScreen() { return activeScreen; }
    public int getFocusIndex() { return focusIndex; }

    public void openScreen(int screen) {
        this.activeScreen = screen;
        this.focusIndex = 0;
    }

    public void onBackPressed() {
        if (activeScreen != SCREEN_MAIN_MENU) {
            activeScreen = SCREEN_MAIN_MENU;
            focusIndex = 1; // Sport Gauges tile
        }
    }

    public void onKnobRotate(int delta) {
        int maxItems = itemCountForScreen(activeScreen);
        if (maxItems <= 0) return;
        focusIndex = (focusIndex + delta) % maxItems;
        if (focusIndex < 0) focusIndex += maxItems;
    }

    public void onKnobPress() {
        if (activeScreen == SCREEN_MAIN_MENU) {
            if (focusIndex == 1) openScreen(SCREEN_SPORT_GAUGES);
            else if (focusIndex == 2) openScreen(SCREEN_DATALOGS);
            else if (focusIndex == 3) openScreen(SCREEN_SETUP);
            else if (focusIndex == 4) ds1.toggleConnectRelease();
            return;
        }
        if (activeScreen == SCREEN_SPORT_GAUGES) {
            if (focusIndex == 0) {
                ds1.toggleConnectRelease();
            } else if (focusIndex == 1) {
                config.cycleLayout();
                config.save();
            } else if (focusIndex == 2) {
                toggleDatalog();
            } else if (focusIndex == 3) {
                openScreen(SCREEN_SETUP);
            }
            return;
        }
        if (activeScreen == SCREEN_DATALOGS) {
            if (focusIndex == 0) toggleDatalog();
            else if (focusIndex == 1) ds1.toggleConnectRelease();
            else if (focusIndex == 2) logger.scanHistory();
            else if (focusIndex == 3) onBackPressed();
            return;
        }
        if (activeScreen == SCREEN_SETUP) {
            handleSetupAction(focusIndex);
        }
    }

    public void onSoftKey(int corner) {
        // 0=NW, 1=NE, 2=SW, 3=SE
        if (corner == 1) {
            openScreen(SCREEN_SETUP);
        } else if (corner == 2) {
            if (activeScreen == SCREEN_SPORT_GAUGES) {
                config.cycleLayout();
                config.save();
            } else {
                openScreen(SCREEN_SPORT_GAUGES);
            }
        } else if (corner == 3) {
            ds1.toggleConnectRelease();
        } else if (corner == 0) {
            onBackPressed();
        }
    }

    public void onVolumeChange(int delta) {
        volumeLevel = Math.max(0, Math.min(30, volumeLevel + delta));
        volumeOverlayUntilMs = System.currentTimeMillis() + 2500L;
    }

    public boolean isVolumeOverlayVisible() {
        return System.currentTimeMillis() < volumeOverlayUntilMs;
    }

    public int getVolumeLevel() { return volumeLevel; }

    public void toggleDatalog() {
        if (logger.isActive()) {
            ds1.setUserPausedLog(true);
            logger.stop("Stopped by driver");
        } else if (ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING) {
            ds1.setUserPausedLog(false);
            logger.start(ds1.getChannels(), ds1.getEcuInfo());
        }
    }

    private void handleSetupAction(int idx) {
        if (idx == 0) config.cycleLayout();
        else if (idx == 1) config.tempUnit = "F".equals(config.tempUnit) ? "C" : "F";
        else if (idx == 2) config.boostUnit = "psi".equals(config.boostUnit) ? "bar" : "psi";
        else if (idx == 3) config.powerUnit = "hp".equals(config.powerUnit) ? "kw" : "hp";
        else if (idx == 4) config.torqueUnit = "lb-ft".equals(config.torqueUnit) ? "Nm" : "lb-ft";
        else if (idx == 5) config.fuelUnit = "lambda".equals(config.fuelUnit) ? "afr" : "lambda";
        else if (idx == 6) {
            if (Ds1Config.THEME_AUDI_RED.equals(config.themeAccent)) config.themeAccent = Ds1Config.THEME_ICE_BLUE;
            else if (Ds1Config.THEME_ICE_BLUE.equals(config.themeAccent)) config.themeAccent = Ds1Config.THEME_STEALTH;
            else if (Ds1Config.THEME_STEALTH.equals(config.themeAccent)) config.themeAccent = Ds1Config.THEME_OEM_AMBER;
            else config.themeAccent = Ds1Config.THEME_AUDI_RED;
        } else if (idx == 7) {
            config.volumeOverlayStyle = "custom".equals(config.volumeOverlayStyle) ? "stock" : "custom";
        } else if (idx == 8) {
            config.volumeOverlayStyle = "custom".equals(config.volumeOverlayStyle) ? "stock" : "custom";
        } else if (idx == 9) {
            config.autoConnect = !config.autoConnect;
        } else if (idx == 10) {
            config.uiMode = "custom".equals(config.uiMode) ? "oem" : "custom";
        } else if (idx == 11) {
            onBackPressed();
            return;
        }
        config.save();
    }

    private static int itemCountForScreen(int scr) {
        if (scr == SCREEN_MAIN_MENU) return 5;
        if (scr == SCREEN_SPORT_GAUGES) return 4;
        if (scr == SCREEN_DATALOGS) return 4;
        if (scr == SCREEN_SETUP) return 12;
        return 1;
    }

    private static final String[] EMPTY_ALERTS = new String[0];

    /** Returns formatted primary WOT-only data-based border alert text or null when nominal. */
    public String evaluateFaultAlert(Ds1Protocol.TelemetryFrame f) {
        String[] alerts = evaluateFaultAlerts(f);
        return alerts.length > 0 ? alerts[0] : null;
    }

    /** Returns all simultaneous WOT-only fault alert tags (empty array when nominal). */
    public String[] evaluateFaultAlerts(Ds1Protocol.TelemetryFrame f) {
        if (ds1.getState() != Ds1State.STATE_CONNECTED_STREAMING || f == null) return EMPTY_ALERTS;
        // Flashing screen border alerts only trigger during WOT (pedal >= 90%)
        if (Double.isNaN(f.pedalPct) || f.pedalPct < 90.0) return EMPTY_ALERTS;

        java.util.Vector out = null;
        boolean useAvgKnk = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(config.knockSource));
        double activeKnk = useAvgKnk ? f.knockAvgDeg : f.knockWorstDeg;
        if (config.warnKnockDeg > 0.0 && !Double.isNaN(activeKnk)
                && Math.abs(activeKnk) >= config.warnKnockDeg) {
            if (useAvgKnk) {
                out = appendAlert(out, "KNOCK AVG " + fixed(activeKnk, 1) + " deg");
            } else {
                out = appendAlert(out, "KNOCK " + fixed(activeKnk, 1) + " deg (CYL " + f.knockWorstCyl + ")");
            }
        }
        double stftMax = Math.max(
                Double.isNaN(f.stftB1Pct) ? 0.0 : Math.abs(f.stftB1Pct),
                Double.isNaN(f.stftB2Pct) ? 0.0 : Math.abs(f.stftB2Pct));
        if (config.warnStftPct > 0.0 && stftMax >= config.warnStftPct) {
            out = appendAlert(out, "STFT " + fixed(stftMax, 1) + "%");
        }
        if (config.warnLpfpMinBar > 0.0 && !Double.isNaN(f.lpfpBar) && f.lpfpBar < config.warnLpfpMinBar) {
            if ("psi".equals(config.fuelPressUnit)) {
                out = appendAlert(out, "LOW LPFP (" + fixed(f.lpfpBar * 14.5037738, 0) + " psi)");
            } else {
                out = appendAlert(out, "LOW LPFP (" + fixed(f.lpfpBar, 2) + " bar)");
            }
        }
        if (config.warnLpfpMinBar > 0.0 && !Double.isNaN(f.lpfpTargetBar) && !Double.isNaN(f.lpfpBar)
                && (f.lpfpTargetBar - f.lpfpBar) >= config.warnLpfpDevBar) {
            if ("psi".equals(config.fuelPressUnit)) {
                out = appendAlert(out, "LPFP DROP (" + fixed(f.lpfpBar * 14.5037738, 0) + " / " + fixed(f.lpfpTargetBar * 14.5037738, 0) + " psi)");
            } else {
                out = appendAlert(out, "LPFP DROP (" + fixed(f.lpfpBar, 2) + " / " + fixed(f.lpfpTargetBar, 2) + " bar)");
            }
        }
        if (config.warnHpfpMinMpa > 0.0 && !Double.isNaN(f.hpfpMpa) && f.boostPsi >= 5.0 && f.hpfpMpa < config.warnHpfpMinMpa) {
            if ("psi".equals(config.fuelPressUnit)) {
                out = appendAlert(out, "LOW HPFP (" + fixed(f.hpfpMpa * 145.037738, 0) + " psi)");
            } else if ("bar".equals(config.fuelPressUnit)) {
                out = appendAlert(out, "LOW HPFP (" + fixed(f.hpfpMpa * 10.0, 0) + " bar)");
            } else {
                out = appendAlert(out, "LOW HPFP (" + fixed(f.hpfpMpa, 1) + " MPa)");
            }
        }
        if (!Double.isNaN(f.boostPsi) && f.boostPsi >= config.warnOverboostPsi) {
            out = appendAlert(out, "OVERBOOST (" + formatBoost(f.boostPsi) + ")");
        }
        if (out == null) return EMPTY_ALERTS;
        String[] res = new String[out.size()];
        out.copyInto(res);
        return res;
    }

    private static java.util.Vector appendAlert(java.util.Vector list, String msg) {
        if (list == null) list = new java.util.Vector();
        list.addElement(msg);
        return list;
    }

    /** Returns true when any configured shift light row is armed (Mini Top/Bottom always, Auto Manual in Manual). */
    public boolean isShiftLightArmed(Ds1Protocol.TelemetryFrame f) {
        return config.miniTopShiftEnabled
                || config.miniBottomShiftEnabled
                || (config.autoManualShiftEnabled
                    && ds1.getState() == Ds1State.STATE_CONNECTED_STREAMING
                    && f != null && f.transManual);
    }

    /** Returns effective shift point for the active gear after applying configured low-gear offset. */
    public int effectiveShiftPointForGear(int gear) {
        int off = Ds1Config.shiftGearOffsetRpm(config.shiftGearOffset, gear);
        int target = config.shiftPointRpm - off;
        if (target < config.shiftStartRpm + 300) target = config.shiftStartRpm + 300;
        return target;
    }

    /**
     * Returns raw RPM + fixed time-based positive dRPM/dt lead (active above shiftStartRpm).
     * Used ONLY for triggering the final SHIFT_RED_FLASH; sequential bar sweep stays linear on true RPM.
     */
    public double computeShiftFlashRpm(Ds1Protocol.TelemetryFrame f) {
        if (f == null || Double.isNaN(f.rpm)) return Double.NaN;
        int leadMs = Ds1Config.validShiftLeadMs(config.shiftLeadMs);
        if (leadMs <= 0 || Double.isNaN(f.rpmRatePerSec) || f.rpmRatePerSec <= 0.0
                || f.rpm < config.shiftStartRpm) {
            return f.rpm;
        }
        double span = Math.max(100.0, (double) (effectiveShiftPointForGear(f.gear) - config.shiftStartRpm));
        double leadRpm = f.rpmRatePerSec * (leadMs / 1000.0);
        double maxCap = Math.min((double) SHIFT_LEAD_MAX_RPM, span * 0.35);
        if (leadRpm > maxCap) leadRpm = maxCap;
        return f.rpm + leadRpm;
    }

    /** Semantic compatibility alias for computeShiftFlashRpm. */
    public double computeEffectiveShiftRpm(Ds1Protocol.TelemetryFrame f) {
        return computeShiftFlashRpm(f);
    }

    /** Evaluates sequential shift-light state: None, Armed (corner Blues), Sweep, or Red Flash at Shift Point. */
    public int evaluateShiftState(Ds1Protocol.TelemetryFrame f) {
        if (!isShiftLightArmed(f)) return SHIFT_NONE;
        return evaluateShiftStateForcedArmed(f);
    }

    /** Evaluates shift-light state assuming the caller's slot is always armed (e.g. 4-Gauge Bottom Shift Light). */
    public int evaluateShiftStateForcedArmed(Ds1Protocol.TelemetryFrame f) {
        if (ds1.getState() != Ds1State.STATE_CONNECTED_STREAMING || f == null || Double.isNaN(f.rpm)) {
            return SHIFT_ARMED;
        }
        if (f.rpm < config.shiftStartRpm) {
            return SHIFT_ARMED;
        }
        int targetPoint = effectiveShiftPointForGear(f.gear);
        if (computeShiftFlashRpm(f) >= targetPoint) return SHIFT_RED_FLASH;
        return SHIFT_SWEEP;
    }

    /** Returns how many LED segments per side (1..perSide) should illuminate from corners inward. */
    public int evaluateShiftLitPerSide(Ds1Protocol.TelemetryFrame f, int perSide) {
        return evaluateShiftLitSteps(f, perSide, false);
    }

    /** Returns lit LED segments per side assuming the caller's slot is armed. */
    public int evaluateShiftLitPerSideForcedArmed(Ds1Protocol.TelemetryFrame f, int perSide) {
        return evaluateShiftLitSteps(f, perSide, true);
    }

    /**
     * Returns continuous true-RPM progress in [1.0 .. totalSteps] across shiftStartRpm .. effectiveShiftPointForGear
     * so bars track tachometer linearly and reach 100% right at shift point (0 when off/unarmed).
     */
    public double evaluateShiftProgress(Ds1Protocol.TelemetryFrame f, int totalSteps, boolean forcedArmed) {
        if (totalSteps <= 0) return 0.0;
        if (!forcedArmed && !isShiftLightArmed(f)) return 0.0;
        if (ds1.getState() != Ds1State.STATE_CONNECTED_STREAMING || f == null || Double.isNaN(f.rpm)
                || f.rpm < config.shiftStartRpm) {
            return 1.0; // Single Blue segment when armed
        }
        int targetPoint = effectiveShiftPointForGear(f.gear);
        if (f.rpm >= targetPoint) return (double) totalSteps;
        double span = Math.max(100.0, (double) (targetPoint - config.shiftStartRpm));
        double frac = (f.rpm - config.shiftStartRpm) / span;
        if (frac < 0.0) frac = 0.0;
        if (frac > 1.0) frac = 1.0;
        return 1.0 + frac * (totalSteps - 1);
    }

    /** Returns discrete lit step count (1..totalSteps) derived from true-RPM evaluateShiftProgress. */
    public int evaluateShiftLitSteps(Ds1Protocol.TelemetryFrame f, int totalSteps, boolean forcedArmed) {
        double prog = evaluateShiftProgress(f, totalSteps, forcedArmed);
        if (prog <= 0.0) return 0;
        if (prog <= 1.0001) return 1;
        int lit = (int) Math.ceil(prog - 0.0001);
        if (lit > totalSteps) lit = totalSteps;
        return lit;
    }

    public String formatOilReadiness(Ds1Protocol.TelemetryFrame f) {
        if (f == null || Double.isNaN(f.oilTempF)) return "OIL: --";
        int r = f.oilReadiness();
        if (r == Ds1Protocol.OIL_COLD) return "COLD (<160F)";
        if (r == Ds1Protocol.OIL_WARMING) return "WARMING (160-180F)";
        return "READY (>180F)";
    }

    public String formatBoost(double psi) {
        if (Double.isNaN(psi)) return "--";
        if ("bar".equals(config.boostUnit)) return fixed(psi * 0.0689476, 2) + " bar";
        return (psi >= 0 ? "+" : "") + fixed(psi, 1) + " psi";
    }

    public String formatTemp(double f) {
        if (Double.isNaN(f)) return "--";
        if ("C".equals(config.tempUnit)) return fixed((f - 32.0) / 1.8, 0) + " C";
        return fixed(f, 0) + " F";
    }

    public String formatPower(double hp) {
        if (Double.isNaN(hp)) return "--";
        if ("kw".equals(config.powerUnit)) return fixed(hp * 0.7457, 0) + " kW";
        return fixed(hp, 0) + " HP";
    }

    public String formatDynoPower(double hp, boolean crankMode) {
        if (Double.isNaN(hp)) return "--";
        if ("kw".equals(config.powerUnit)) return fixed(hp * 0.7457, 0) + " kW";
        return fixed(hp, 0) + (crankMode ? " HP" : " WHP");
    }

    public String formatTorque(double lbFt) {
        if (Double.isNaN(lbFt)) return "--";
        if ("Nm".equals(config.torqueUnit)) return fixed(lbFt * 1.3558, 0) + " Nm";
        return fixed(lbFt, 0) + " lb-ft";
    }

    public void cycleShiftLightMode() {
        if (config.autoManualShiftEnabled && !config.miniTopShiftEnabled) {
            config.autoManualShiftEnabled = false;
            config.miniTopShiftEnabled = true;
        } else if (!config.autoManualShiftEnabled && config.miniTopShiftEnabled) {
            config.autoManualShiftEnabled = false;
            config.miniTopShiftEnabled = false;
        } else {
            config.autoManualShiftEnabled = true;
            config.miniTopShiftEnabled = false;
        }
        config.save();
    }

    public void cycleShiftStartRpm() {
        int cur = config.shiftStartRpm;
        int next = (cur >= 6000 || cur < 3000) ? 3000 : (((cur + 100) / 100) * 100);
        config.shiftStartRpm = next;
        if (config.shiftStartRpm > config.shiftPointRpm - 500) {
            config.shiftPointRpm = Math.min(7200, config.shiftStartRpm + 500);
        }
        config.save();
    }

    public void cycleShiftPointRpm() {
        int cur = config.shiftPointRpm;
        int next = (cur >= 7200 || cur < 5500) ? 5500 : (((cur + 100) / 100) * 100);
        config.shiftPointRpm = next;
        if (config.shiftStartRpm > config.shiftPointRpm - 500) {
            config.shiftStartRpm = Math.max(3000, config.shiftPointRpm - 500);
        }
        config.save();
    }

    public void cycleShiftLightStyle() {
        config.shiftLightStyle = Ds1Config.stepShiftLightStyle(config.shiftLightStyle, 1);
        config.save();
    }

    public void cycleShiftLeadMs() {
        config.shiftLeadMs = Ds1Config.stepShiftLeadMs(config.shiftLeadMs, 1);
        config.save();
    }

    public void cycleWarnKnock() {
        double c = config.warnKnockDeg;
        config.warnKnockDeg = (c <= 0.0) ? 2.0 : (c >= 7.0 ? 0.0 : (Math.round((c + 0.5) * 2.0) / 2.0));
        config.save();
    }

    public void cycleWarnLpfp() {
        double c = config.warnLpfpMinBar;
        config.warnLpfpMinBar = (c <= 0.0) ? 2.50 : (c >= 5.0 ? 0.0 : (Math.round((c + 0.25) * 4.0) / 4.0));
        config.save();
    }

    public void cycleWarnHpfp() {
        double c = config.warnHpfpMinMpa;
        config.warnHpfpMinMpa = (c <= 0.0) ? 6.0 : (c >= 12.0 ? 0.0 : (Math.round((c + 0.5) * 2.0) / 2.0));
        config.save();
    }

    public void cycleWarnStft() {
        double c = config.warnStftPct;
        config.warnStftPct = (c <= 0.0) ? 10.0 : (c >= 25.0 ? 0.0 : (Math.round(c) + 1.0));
        config.save();
    }

    public void cycleFuelPressUnit() {
        if ("metric".equals(config.fuelPressUnit)) config.fuelPressUnit = "psi";
        else if ("psi".equals(config.fuelPressUnit)) config.fuelPressUnit = "bar";
        else config.fuelPressUnit = "metric";
        config.save();
    }

    public String formatLpf(double bar) {
        if (Double.isNaN(bar)) return "--";
        if ("psi".equals(config.fuelPressUnit)) return fixed(bar * 14.5037738, 0) + " psi";
        return fixed(bar, 1) + " bar";
    }

    public String formatHpf(double mpa) {
        if (Double.isNaN(mpa)) return "--";
        if ("psi".equals(config.fuelPressUnit)) return fixed(mpa * 145.037738, 0) + " psi";
        if ("bar".equals(config.fuelPressUnit)) return fixed(mpa * 10.0, 0) + " bar";
        return fixed(mpa, 1) + " MPa";
    }

    public String formatFuel(Ds1Protocol.TelemetryFrame f) {
        if (f == null || Double.isNaN(f.lambda)) return "--";
        if ("afr".equals(config.fuelUnit)) return fixed(f.afr, 1) + " AFR";
        return fixed(f.lambda, 2);
    }

    private static String fixed(double v, int digits) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "--";
        long p = 1;
        for (int i = 0; i < digits; i++) p *= 10;
        boolean neg = v < 0;
        long m = (long) Math.floor(Math.abs(v) * p + 0.5);
        StringBuffer sb = new StringBuffer();
        if (neg && m != 0) sb.append('-');
        sb.append(m / p);
        if (digits > 0) {
            String frac = String.valueOf(m % p);
            sb.append('.');
            for (int i = frac.length(); i < digits; i++) sb.append('0');
            sb.append(frac);
        }
        return sb.toString();
    }
}
