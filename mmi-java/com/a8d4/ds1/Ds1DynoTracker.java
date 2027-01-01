package com.a8d4.ds1;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Calendar;
import java.util.Properties;
import java.util.Vector;

/**
 * In-memory bounded WOT dyno pull recorder, Chrono performance timer, and WOT Min/Max tracker.
 * Collects background telemetry regardless of active MMI screen.
 * Caps stored dyno runs at MAX_RUNS (8) with oldest-first eviction so MMI J9 heap never grows unbounded.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1DynoTracker {
    public static final int MAX_RUNS = 8;
    public static final double LAUNCH_ROLLOUT_MPH = 1.0;
    public static final double ONE_FOOT_M = 0.3048;
    public static final double SIXTY_FT_M = 18.288;
    public static final double TRAP_ZONE_M = 20.1168;
    public static final double DRAG_VALID_MIN_SLOPE_PCT = -1.0;
    public static final int DRAG_IDLE = 0;
    public static final int DRAG_ARMED = 1;
    public static final int DRAG_ROLLING_1FT = 2;
    public static final int DRAG_RUNNING = 3;
    private static final double DRAG_SLOPE_MIN_DIST_M = 15.0;
    private static final double DRAG_SLOPE_MAX_ABS_PCT = 25.0;
    private static final long DRAG_DROPOUT_MAX_MS = 1500L;
    private static final long DRAG_MAX_RUN_MS = 35000L;
    private static final double DRAG_MAX_ALT_STD_SAMPLES = 25.0;
    public static final long POST_PULL_MIN_MS = 1500L;
    public static final long POST_PULL_SHOW_MS = 8000L;
    public static final int MAX_SAVED_TOOL_FILES = 12;
    public static final double CAR_FULL_WEIGHT_LB = 4550.0;
    public static final double DRIVER_WEIGHT_LB = 200.0;
    public static final double FULL_TOTAL_WEIGHT_LB = CAR_FULL_WEIGHT_LB + DRIVER_WEIGHT_LB;
    public static final double TANK_CAPACITY_GAL = 23.8;
    public static final double LITERS_PER_GAL = 3.785411784;
    public static final double TANK_CAPACITY_L = TANK_CAPACITY_GAL * LITERS_PER_GAL;
    public static final double AERO_CDA_M2 = 0.651;
    public static final double ROLL_CRR = 0.013;
    public static final double ROT_INERTIA_G3 = 1.03;
    public static final double PITCH_SQUAT_K = 0.025;
    public static final double DRIVETRAIN_LOSS_FRAC = 0.16;
    private static final double KG_PER_LB = 0.45359237;
    private static final double DEFAULT_FUEL_KG_PER_L = 0.745;
    private static final double GRAVITY_MPS2 = 9.80665;
    private static final double WATTS_PER_HP = 745.699872;
    private static final double GAS_CONST_AIR = 287.058;
    private static final int MAX_DYNO_SAMPLES = 2000;

    private static final double MPS_PER_MPH = 0.44704;
    private static final double EIGHTH_MILE_M = 201.168;
    private static final double QUARTER_MILE_M = 402.336;
    private static final double EIGHTH_TRAP_START_M = EIGHTH_MILE_M - TRAP_ZONE_M;
    private static final double QUARTER_TRAP_START_M = QUARTER_MILE_M - TRAP_ZONE_M;

    public static final class PullSummary {
        public int seq = 0;
        public long completedAtMs = 0L;
        public double durationSec = 0.0;
        public int startRpm = 0;
        public int maxRpm = 0;
        public int endRpm = 0;
        public double peakBoostPsi = 0.0;
        public double worstKnockDeg = 0.0;
        public int worstKnockCyl = 0;
        public double avgKnockDeg = 0.0;
        public double minLambda = 0.0;
        public double maxLambda = 0.0;
        public double minLpfpBar = 0.0;
        public double minHpfpMpa = 0.0;
        public double iatStartF = Double.NaN;
        public double iatEndF = Double.NaN;
        public double peakHp = 0.0;
        public double peakTq = 0.0;
        public double maxMph = 0.0;
        public double t060 = 0.0;
        public double t60130 = 0.0;
    }

    public static final class DynoRun {
        public int id;
        public int gear;
        public int minRpm;
        public int maxRpm;
        public boolean fullRange;
        public double peakHp;
        public int peakHpRpm;
        public double peakTq;
        public int peakTqRpm;
        public double weightLb;
        public double fuelLevelL = Double.NaN;
        public double avgGradePct;
        public double maxBoostPsi;
        public double iatF;
        public double maxMph;
        public double t60ft;
        public double t060;
        public double t0100;
        public double t60130;
        public double t18;
        public double t14;
        public double trap18;
        public double trap14;
        public double slope60ft = Double.NaN;
        public double slope060 = Double.NaN;
        public double slope0100 = Double.NaN;
        public double slope60130 = Double.NaN;
        public double slope18 = Double.NaN;
        public double slope14 = Double.NaN;
        public double dragSlopePct = Double.NaN;
        public String dragSlopeSrc = "";
        public boolean usedGps = false;
        public boolean dragDegraded = false;
        public int[] binRpm;
        public double[] binHp;
        public double[] binTq;
    }

    public static final class SavedDynoRun {
        public String fileName = "";
        public String dateStr = "";
        public String tuneName = "";
        public int mapSlot = 0;
        public double daFt = Double.NaN;
        public double oatF = Double.NaN;
        public double peakHp = 0.0;
        public double peakTq = 0.0;
        public double weightLb = Double.NaN;
        public double fuelLevelL = Double.NaN;
        public double avgGradePct = Double.NaN;
        public boolean isWheelBasis = false;
        public int[] binRpm = new int[0];
        public double[] binHp = new double[0];
        public double[] binTq = new double[0];
    }

    public static final class SavedDragSlip {
        public String fileName = "";
        public String dateStr = "";
        public String tuneName = "";
        public int mapSlot = 0;
        public double daFt = Double.NaN;
        public String speedSrc = "Wheel";
        public double t60ft = 0.0;
        public double t060 = 0.0;
        public double t0100 = 0.0;
        public double t60130 = 0.0;
        public double t18 = 0.0;
        public double trap18 = 0.0;
        public double t14 = 0.0;
        public double trap14 = 0.0;
        public double maxMph = 0.0;
        public double slopePct = Double.NaN;
        public String slopeSrc = "";
        public double slope60ft = Double.NaN;
        public double slope060 = Double.NaN;
        public double slope0100 = Double.NaN;
        public double slope60130 = Double.NaN;
        public double slope18 = Double.NaN;
        public double slope14 = Double.NaN;
        public boolean degraded = false;
    }

    // Stored newest-first (index 0 = newest, size - 1 = oldest)
    private final Vector runs = new Vector();
    private int nextRunId = 1;

    // Session peaks & WOT-only min/max latches
    private double peakBoostPsi = 0.0;
    private double peakHp = 0.0;
    private double peakTq = 0.0;
    private double maxTargetBoostPsi = 0.0;
    private double maxAchievedBoostPsi = 0.0;
    private double maxMph = 0.0;

    private boolean wotActive = false;
    private double wotLamMin = 0.0, wotLamMax = 0.0;
    private double wotLpfMin = 0.0, wotLpfMax = 0.0;
    private double wotHpfMin = 0.0, wotHpfMax = 0.0;
    private double wotWgdMax = 0.0, wotKnkMax = 0.0, wotKnkAvgMax = 0.0;
    private double wotIgnMin = 0.0, wotIgnMax = 0.0;
    private boolean hasWotIgn = false;
    private double wotIatMaxF = Double.NaN;
    private double wotStftMax = 0.0;
    private double wotLoadMax = 0.0;
    private double maxOilTempF = Double.NaN;
    private double maxCoolantTempF = Double.NaN;
    private double maxGboxTempF = Double.NaN;
    private double minBattV = Double.NaN, maxBattV = Double.NaN;
    private final double[] cylPeakKnock = new double[8];

    // On-demand gating (defaults true for standalone unit tests; UI disables unless Virtual Dyno / Drag page open)
    private volatile boolean dynoCaptureEnabled = true;
    private volatile boolean chronoCaptureEnabled = true;
    private volatile File toolsStorageBaseDir = null;
    private volatile File[] readableToolsRoots = null;
    private volatile String lastSaveError = "";

    public String getLastSaveError() { return lastSaveError; }

    // Active-pull accumulators for Post-Pull Summary card (zero heap alloc)
    private long pullStartWallMs = 0L;
    private int pullStartRpm = 0, pullMaxRpm = 0, pullEndRpm = 0;
    private double pullPeakBoostPsi = 0.0;
    private double pullWorstKnkDeg = 0.0;
    private int pullWorstKnkCyl = 0;
    private double pullAvgKnkDeg = 0.0;
    private double pullLamMin = 0.0, pullLamMax = 0.0;
    private double pullLpfMin = 0.0, pullHpfMin = 0.0;
    private double pullIatStartF = Double.NaN, pullIatEndF = Double.NaN;
    private double pullPeakHp = 0.0, pullPeakTq = 0.0;
    private double pullSummaryMaxMph = 0.0;
    private final PullSummary latestPullSummary = new PullSummary();
    private int pullSummarySeq = 0;

    private volatile int fullTotalWeightLb = Ds1Config.DEFAULT_DYNO_FULL_WEIGHT_LB;

    // Lazily allocated primitive ring for Method 5 3rd-gear road-load dyno capture (2000 samples = 20s @ 100 Hz, ~64 KB)
    private long[] dyTimeMs = null;
    private float[] dyRpm = null;
    private float[] dySpeedMps = null;
    private float[] dyAccelImu = null;
    private float[] dySlipKmh = null;
    private float[] dyBoostPsi = null;
    private float[] dyIatF = null;
    private int dySampleCount = 0;
    private double dyFuelSumL = 0.0;
    private int dyFuelCnt = 0;
    private double dyEthSum = 0.0;
    private int dyEthCnt = 0;
    private double dyBaroSumHpa = 0.0;
    private int dyBaroCnt = 0;
    private double dyOatSumC = 0.0;
    private int dyOatCnt = 0;

    public void setFullTotalWeightLb(int lb) {
        this.fullTotalWeightLb = Ds1Config.clampDynoWeightLbExact(lb);
    }

    public int getFullTotalWeightLb() {
        return fullTotalWeightLb;
    }

    public static double computeTotalWeightKg(double fullWeightLb, double fuelLevelL, double ethanolPct) {
        double baseLb = (fullWeightLb > 0.0) ? fullWeightLb : FULL_TOTAL_WEIGHT_LB;
        double fullKg = baseLb * KG_PER_LB;
        if (!Double.isNaN(fuelLevelL) && fuelLevelL >= 0.0 && fuelLevelL <= 110.0) {
            double clampedL = Math.max(0.0, Math.min(TANK_CAPACITY_L, fuelLevelL));
            double missingL = TANK_CAPACITY_L - clampedL;
            double rhoFuel = (!Double.isNaN(ethanolPct) && ethanolPct >= 0.0 && ethanolPct <= 100.0)
                    ? (0.740 + 0.00049 * ethanolPct) : DEFAULT_FUEL_KG_PER_L;
            return fullKg - (missingL * rhoFuel);
        }
        return fullKg;
    }

    public static double computeTotalWeightLb(double fullWeightLb, double fuelLevelL, double ethanolPct) {
        return computeTotalWeightKg(fullWeightLb, fuelLevelL, ethanolPct) / KG_PER_LB;
    }

    public static double computeTotalWeightKg(double fuelLevelL, double ethanolPct) {
        return computeTotalWeightKg(FULL_TOTAL_WEIGHT_LB, fuelLevelL, ethanolPct);
    }

    public static double computeTotalWeightLb(double fuelLevelL, double ethanolPct) {
        return computeTotalWeightKg(FULL_TOTAL_WEIGHT_LB, fuelLevelL, ethanolPct) / KG_PER_LB;
    }

    public static double displayScaleForMode(String dynoPowerMode, boolean isWheelBasis) {
        return (isWheelBasis && Ds1Config.DYNO_MODE_CRANK.equals(Ds1Config.validDynoPowerMode(dynoPowerMode)))
                ? (1.0 / (1.0 - DRIVETRAIN_LOSS_FRAC)) : 1.0;
    }

    private void ensureDynoBuffers() {
        if (dyTimeMs != null) return;
        dyTimeMs = new long[MAX_DYNO_SAMPLES];
        dyRpm = new float[MAX_DYNO_SAMPLES];
        dySpeedMps = new float[MAX_DYNO_SAMPLES];
        dyAccelImu = new float[MAX_DYNO_SAMPLES];
        dySlipKmh = new float[MAX_DYNO_SAMPLES];
        dyBoostPsi = new float[MAX_DYNO_SAMPLES];
        dyIatF = new float[MAX_DYNO_SAMPLES];
    }

    private void resetDynoBuffers() {
        dySampleCount = 0;
        dyFuelSumL = 0.0;
        dyFuelCnt = 0;
        dyEthSum = 0.0;
        dyEthCnt = 0;
        dyBaroSumHpa = 0.0;
        dyBaroCnt = 0;
        dyOatSumC = 0.0;
        dyOatCnt = 0;
    }

    public static boolean isDragSlopeValid(double slopePct) {
        return !Double.isNaN(slopePct) && slopePct >= DRAG_VALID_MIN_SLOPE_PCT;
    }

    private static boolean slopeAllowsBest(double slopePct) {
        return Double.isNaN(slopePct) || slopePct >= DRAG_VALID_MIN_SLOPE_PCT;
    }

    public static double selectPrimaryDragSlope(double s060, double s0100, double s60130, double s18, double s14) {
        if (!Double.isNaN(s14)) return s14;
        if (!Double.isNaN(s18)) return s18;
        if (!Double.isNaN(s60130)) return s60130;
        if (!Double.isNaN(s0100)) return s0100;
        if (!Double.isNaN(s060)) return s060;
        return Double.NaN;
    }

    public static double selectPrimaryDragSlope(double s60ft, double s060, double s0100, double s60130, double s18, double s14) {
        return selectPrimaryDragSlope(s060, s0100, s60130, s18, s14);
    }

    // Chrono integration & persistent BEST state (built-in 1-ft rollout, 60-ft split, NHRA 66-ft trap)
    private String chronoSpeedMode = Ds1Config.CHRONO_SRC_AUTO;
    private volatile boolean gpsSignalGood = true;
    private long lastGpsAtMs = 0L;
    private long lastGpsTimeMs = 0L;
    private double latestGpsMph = Double.NaN;
    private long lastGpsAltAtMs = 0L;
    private double latestGpsAltM = Double.NaN;
    private final double[] gpsAltRing = new double[5];
    private int gpsAltHead = 0;
    private int gpsAltCount = 0;
    private static final int GPS_ALT_TRACE_CAP = 1024;
    private final long[] gpsAltTraceGpsMs = new long[GPS_ALT_TRACE_CAP];
    private final long[] gpsAltTraceWallMs = new long[GPS_ALT_TRACE_CAP];
    private final float[] gpsAltTraceAltM = new float[GPS_ALT_TRACE_CAP];
    private int gpsAltTraceHead = 0;
    private int gpsAltTraceCount = 0;
    private double smoothedGpsAltM = Double.NaN;
    private double gpsAltStatSum = 0.0;
    private int gpsAltStatCnt = 0;
    private int dragState = DRAG_IDLE;
    private volatile int dragUiState = DRAG_IDLE;
    private volatile int dragCompletedSeq = 0;
    private volatile String lastCompletedDragSummary = "";
    private static final double DRAG_QUALIFY_PEAK_PEDAL_PCT = 65.0;
    private static final double DRAG_STANDING_ARM_PEDAL_PCT = 15.0;
    private static final double DRAG_ARMED_ABORT_PEDAL_PCT = 10.0;
    private boolean pullUsesGps = false;
    private boolean waitingForLaunch = false;
    private boolean dragDegraded = false;
    private boolean ecuBrakeHoldZero = false;
    private boolean dragRunWasStanding = false;
    private double dragRunPeakPedalPct = 0.0;
    private long dragRunStartWallMs = 0L;
    private long dragLowPedalSinceMs = 0L;
    private long dragSoftPedalSinceMs = 0L;
    private long dragMovingBrakeSinceMs = 0L;
    private boolean dragSoftLaunchAccelSeen = false;
    private long prevChronoMs = 0L;
    private long prevChronoWallMs = 0L;
    private double prevChronoSpeedMph = Double.NaN;
    private long pullLastMs = 0L;
    private long cross0Ms = 0L;
    private long cross0WallMs = 0L;
    private long cross60Ms = 0L;
    private long cross60WallMs = 0L;
    private long t060CrossMs = 0L, t060CrossWallMs = 0L;
    private double d060M = 0.0, curImuSlope060 = Double.NaN;
    private long t0100CrossMs = 0L, t0100CrossWallMs = 0L;
    private double d0100M = 0.0, curImuSlope0100 = Double.NaN;
    private long t60130CrossMs = 0L, t60130CrossWallMs = 0L;
    private double d60130EndM = 0.0, curImuSlope60130 = Double.NaN;
    private long t18CrossMs = 0L, t18CrossWallMs = 0L;
    private double curImuSlope18 = Double.NaN;
    private long t14CrossMs = 0L, t14CrossWallMs = 0L;
    private double curImuSlope14 = Double.NaN;
    private DynoRun lastFinalizedDynoRun = null;
    private long lastFinalizedDynoWallMs = 0L;
    private long t18TrapStartMs = 0L;
    private long t14TrapStartMs = 0L;
    private double rolloutDistM = 0.0;
    private double pullDistM = 0.0;
    private double curPullMaxMph = 0.0;
    private double curT60ft = 0.0, curT060 = 0.0, curT0100 = 0.0, curT60130 = 0.0, curT18 = 0.0, curT14 = 0.0, curTrap18 = 0.0, curTrap14 = 0.0;
    private double imuIdleBiasMps2 = 0.0;
    private boolean hasImuIdleBias = false;
    private double ecuFusedVMps = 0.0;
    private long ecuFusedPrevMs = 0L;
    private long ecuImuOnsetMs = 0L;
    private boolean ecuImuOnlyConfirmed = false;
    private long prevImuMs = 0L;
    private double prevImuVMps = Double.NaN;
    private boolean prevImuSlipClean = true;
    private int imuSpinCooldown = 0;
    private double prevImuAMean = Double.NaN;
    private double imuIntASum = 0.0;
    private int imuIntACnt = 0;
    private double imuWorkSum = 0.0;
    private double imuKeSum = 0.0;
    private double imuDistSum = 0.0;
    private double lastImuWorkBefore = 0.0;
    private double lastImuKeBefore = 0.0;
    private double lastImuDistBefore = 0.0;
    private int imuSampleCount = 0;
    private double start0ImuWork = 0.0, start0ImuKe = 0.0, start0ImuDist = 0.0;
    private boolean start0HasImu = false;
    private double start0GpsAltM = Double.NaN, start0GpsDistM = 0.0;
    private double start60ImuWork = 0.0, start60ImuKe = 0.0, start60ImuDist = 0.0;
    private boolean start60HasImu = false;
    private double start60GpsAltM = Double.NaN, start60GpsDistM = 0.0;
    private double curSlope60ft = Double.NaN, curSlope060 = Double.NaN, curSlope0100 = Double.NaN, curSlope60130 = Double.NaN;
    private double curSlope18 = Double.NaN, curSlope14 = Double.NaN;
    private String curSlopeSrc = "";
    private String lastComputedSlopeSrc = "";
    private DynoRun chronoSel = null;
    private double best60ft = 0.0, best060 = 0.0, best0100 = 0.0, best60130 = 0.0, best18 = 0.0, bestTrap18 = 0.0, best14 = 0.0, bestTrap14 = 0.0, bestMaxMph = 0.0;

    private void clearCurrentDragRunFields() {
        curT60ft = 0.0;
        curT060 = 0.0;
        curT0100 = 0.0;
        curT60130 = 0.0;
        curT18 = 0.0;
        curT14 = 0.0;
        curTrap18 = 0.0;
        curTrap14 = 0.0;
        curPullMaxMph = 0.0;
        dragDegraded = false;
        resetSlopeAccumulators();
    }

    public synchronized void setOnDemandCapture(boolean dynoEnabled, boolean chronoEnabled) {
        if (this.dynoCaptureEnabled && !dynoEnabled) {
            resetDynoBuffers();
        }
        if (this.chronoCaptureEnabled && !chronoEnabled) {
            waitingForLaunch = false;
            dragState = DRAG_IDLE;
            dragUiState = DRAG_IDLE;
            dragLowPedalSinceMs = 0L;
            dragSoftPedalSinceMs = 0L;
            dragMovingBrakeSinceMs = 0L;
            dragSoftLaunchAccelSeen = false;
            cross0Ms = 0L;
            cross60Ms = 0L;
            t18TrapStartMs = 0L;
            t14TrapStartMs = 0L;
            rolloutDistM = 0.0;
            pullUsesGps = false;
            ecuBrakeHoldZero = false;
            dragRunWasStanding = false;
            dragRunPeakPedalPct = 0.0;
            clearCurrentDragRunFields();
        }
        this.dynoCaptureEnabled = dynoEnabled;
        this.chronoCaptureEnabled = chronoEnabled;
    }

    public boolean isDynoCaptureEnabled() { return dynoCaptureEnabled; }
    public boolean isChronoCaptureEnabled() { return chronoCaptureEnabled; }
    public int getDragUiState() { return dragUiState; }
    public boolean isDragRunInProgress() {
        int s = dragUiState;
        return s == DRAG_ARMED || s == DRAG_ROLLING_1FT || s == DRAG_RUNNING;
    }
    public int getDragCompletedSeq() { return dragCompletedSeq; }
    public String getLastCompletedDragSummary() { return lastCompletedDragSummary; }

    public void setToolsStorageBaseDir(File dir) {
        this.toolsStorageBaseDir = dir;
    }

    public void setReadableToolsRoots(File[] roots) {
        this.readableToolsRoots = roots;
    }

    public synchronized double getCylPeakKnock(int cylIdx) {
        if (cylIdx < 0 || cylIdx >= 8) return 0.0;
        return cylPeakKnock[cylIdx];
    }

    public synchronized void resetCylPeakKnock() {
        for (int i = 0; i < 8; i++) cylPeakKnock[i] = 0.0;
    }

    private void resetSlopeAccumulators() {
        prevImuMs = 0L;
        prevImuVMps = Double.NaN;
        prevImuSlipClean = true;
        imuSpinCooldown = 0;
        prevImuAMean = Double.NaN;
        imuIntASum = 0.0;
        imuIntACnt = 0;
        imuWorkSum = 0.0;
        imuKeSum = 0.0;
        imuDistSum = 0.0;
        lastImuWorkBefore = 0.0;
        lastImuKeBefore = 0.0;
        lastImuDistBefore = 0.0;
        imuSampleCount = 0;
        start0ImuWork = 0.0;
        start0ImuKe = 0.0;
        start0ImuDist = 0.0;
        start0HasImu = false;
        start0GpsAltM = Double.NaN;
        start0GpsDistM = 0.0;
        start60ImuWork = 0.0;
        start60ImuKe = 0.0;
        start60ImuDist = 0.0;
        start60HasImu = false;
        start60GpsAltM = Double.NaN;
        start60GpsDistM = 0.0;
        curSlope60ft = Double.NaN;
        curSlope060 = Double.NaN;
        curSlope0100 = Double.NaN;
        curSlope60130 = Double.NaN;
        curSlope18 = Double.NaN;
        curSlope14 = Double.NaN;
        curSlopeSrc = "";
        lastComputedSlopeSrc = "";
        cross0WallMs = 0L;
        cross60WallMs = 0L;
        t060CrossMs = 0L; t060CrossWallMs = 0L; d060M = 0.0; curImuSlope060 = Double.NaN;
        t0100CrossMs = 0L; t0100CrossWallMs = 0L; d0100M = 0.0; curImuSlope0100 = Double.NaN;
        t60130CrossMs = 0L; t60130CrossWallMs = 0L; d60130EndM = 0.0; curImuSlope60130 = Double.NaN;
        t18CrossMs = 0L; t18CrossWallMs = 0L; curImuSlope18 = Double.NaN;
        t14CrossMs = 0L; t14CrossWallMs = 0L; curImuSlope14 = Double.NaN;
    }

    private void updateImuGradeIntegrator(long ecuNow, Ds1Protocol.TelemetryFrame f) {
        if (f.imuFresh && !Double.isNaN(f.accelLongMps2)
                && f.accelLongMps2 >= -5.0 && f.accelLongMps2 <= 18.0) {
            imuIntASum += f.accelLongMps2;
            imuIntACnt++;
        }
        if (!f.wheelFresh) return;
        double spdMph = !Double.isNaN(f.calWheelAvgMph) ? f.calWheelAvgMph : f.speedMph;
        if (Double.isNaN(spdMph) || spdMph < 0.0) return;
        double aMean = (imuIntACnt > 0) ? (imuIntASum / imuIntACnt) : f.accelLongMps2;
        imuIntASum = 0.0;
        imuIntACnt = 0;
        long wTs = (f.wheelStampMs > 0L) ? f.wheelStampMs : ecuNow;
        double vMps = spdMph * MPS_PER_MPH;
        boolean slipClean = Double.isNaN(f.wheelSlipKmh) || Math.abs(f.wheelSlipKmh) <= 2.5;
        if (!slipClean) {
            imuSpinCooldown = 3;
        } else if (imuSpinCooldown > 0) {
            imuSpinCooldown--;
        }
        lastImuWorkBefore = imuWorkSum;
        lastImuKeBefore = imuKeSum;
        lastImuDistBefore = imuDistSum;
        if (prevImuMs > 0L && wTs > prevImuMs && !Double.isNaN(prevImuVMps) && !Double.isNaN(aMean)
                && aMean >= -5.0 && aMean <= 18.0) {
            double dtSec = (wTs - prevImuMs) * 0.001;
            if (dtSec > 0.0 && dtSec <= 0.5 && slipClean && prevImuSlipClean && imuSpinCooldown == 0) {
                double aAligned = !Double.isNaN(prevImuAMean) ? (0.75 * prevImuAMean + 0.25 * aMean) : aMean;
                double ds = 0.5 * (prevImuVMps + vMps) * dtSec;
                imuWorkSum += aAligned * ds;
                imuKeSum += 0.5 * (1.0 + PITCH_SQUAT_K) * (vMps * vMps - prevImuVMps * prevImuVMps);
                imuDistSum += ds;
                imuSampleCount++;
            }
        }
        prevImuMs = wTs;
        prevImuVMps = vMps;
        prevImuSlipClean = slipClean;
        prevImuAMean = (!Double.isNaN(aMean) && aMean >= -5.0 && aMean <= 18.0) ? aMean : Double.NaN;
    }

    private double interpImuWork(double frac) {
        double c = frac < 0.0 ? 0.0 : (frac > 1.0 ? 1.0 : frac);
        return lastImuWorkBefore + c * (imuWorkSum - lastImuWorkBefore);
    }

    private double interpImuKe(double frac) {
        double c = frac < 0.0 ? 0.0 : (frac > 1.0 ? 1.0 : frac);
        return lastImuKeBefore + c * (imuKeSum - lastImuKeBefore);
    }

    private double interpImuDist(double frac) {
        double c = frac < 0.0 ? 0.0 : (frac > 1.0 ? 1.0 : frac);
        return lastImuDistBefore + c * (imuDistSum - lastImuDistBefore);
    }

    private double currentGpsAltForSlope() {
        return !Double.isNaN(smoothedGpsAltM) ? smoothedGpsAltM : latestGpsAltM;
    }

    private void snapshotSlopeStart0(long wallNow, double gpsDistM, double frac) {
        start0ImuWork = interpImuWork(frac);
        start0ImuKe = interpImuKe(frac);
        start0ImuDist = interpImuDist(frac);
        start0HasImu = !Double.isNaN(prevImuVMps);
        if (isUsingGpsAltitudeNow(wallNow)) {
            start0GpsAltM = (gpsAltStatCnt > 0) ? (gpsAltStatSum / gpsAltStatCnt) : currentGpsAltForSlope();
        } else {
            start0GpsAltM = Double.NaN;
        }
        start0GpsDistM = gpsDistM;
    }

    private void snapshotSlopeStart60(long wallNow, double gpsDistM, double frac) {
        start60ImuWork = interpImuWork(frac);
        start60ImuKe = interpImuKe(frac);
        start60ImuDist = interpImuDist(frac);
        start60HasImu = !Double.isNaN(prevImuVMps);
        start60GpsAltM = isUsingGpsAltitudeNow(wallNow) ? currentGpsAltForSlope() : Double.NaN;
        start60GpsDistM = gpsDistM;
    }

    private double computeImuSplitSlope(boolean from60, double frac) {
        boolean hasImu = from60 ? start60HasImu : start0HasImu;
        if (hasImu && !Double.isNaN(prevImuVMps) && imuSampleCount >= 4) {
            double startImuWork = from60 ? start60ImuWork : start0ImuWork;
            double startImuKe = from60 ? start60ImuKe : start0ImuKe;
            double startImuDist = from60 ? start60ImuDist : start0ImuDist;
            double dDist = interpImuDist(frac) - startImuDist;
            if (dDist >= DRAG_SLOPE_MIN_DIST_M) {
                double dWork = interpImuWork(frac) - startImuWork;
                double dKe = interpImuKe(frac) - startImuKe;
                double pct = (((dWork - dKe) / GRAVITY_MPS2) / dDist) * 100.0;
                if (Math.abs(pct) <= DRAG_SLOPE_MAX_ABS_PCT) {
                    return pct;
                }
            }
        }
        return Double.NaN;
    }

    private double computeSplitSlope(boolean from60, double endDistM, long wallNow, double frac) {
        lastComputedSlopeSrc = "";
        double startGpsAlt = from60 ? start60GpsAltM : start0GpsAltM;
        double startGpsDist = from60 ? start60GpsDistM : start0GpsDistM;
        if (!Double.isNaN(startGpsAlt) && isUsingGpsAltitudeNow(wallNow)) {
            double dGpsDist = endDistM - startGpsDist;
            if (dGpsDist >= DRAG_SLOPE_MIN_DIST_M) {
                double pct = ((currentGpsAltForSlope() - startGpsAlt) / dGpsDist) * 100.0;
                if (Math.abs(pct) <= DRAG_SLOPE_MAX_ABS_PCT) {
                    lastComputedSlopeSrc = "GPS";
                    curSlopeSrc = "GPS";
                    return pct;
                }
            }
        }
        double imuPct = computeImuSplitSlope(from60, frac);
        if (!Double.isNaN(imuPct)) {
            lastComputedSlopeSrc = "IMU";
            if (!"GPS".equals(curSlopeSrc)) curSlopeSrc = "IMU";
            return imuPct;
        }
        return Double.NaN;
    }

    private double estimateCenteredGpsAltM(long targetMs, boolean useGpsClock) {
        if (targetMs <= 0L || gpsAltTraceCount <= 0) return Double.NaN;
        int cap = GPS_ALT_TRACE_CAP;
        int n = 0;
        long minAbsDt = Long.MAX_VALUE;
        double minT = 0.0, maxT = 0.0;
        double sumT = 0.0, sumA = 0.0, sumTT = 0.0, sumTA = 0.0;
        boolean hasBefore = false;
        long bestBeforeDt = Long.MIN_VALUE;
        double bestBeforeAlt = Double.NaN;
        boolean hasAfter = false;
        long bestAfterDt = Long.MAX_VALUE;
        double bestAfterAlt = Double.NaN;
        int count = gpsAltTraceCount;
        int head = gpsAltTraceHead;
        for (int i = 0; i < count; i++) {
            int idx = (head - 1 - i + cap) % cap;
            long ts = useGpsClock ? gpsAltTraceGpsMs[idx] : gpsAltTraceWallMs[idx];
            long dtMs = ts - targetMs;
            if (dtMs > 1200L) continue;
            if (dtMs < -1200L) break;
            double a = (double) gpsAltTraceAltM[idx];
            if (dtMs <= 0L && (!hasBefore || dtMs > bestBeforeDt)) {
                hasBefore = true;
                bestBeforeDt = dtMs;
                bestBeforeAlt = a;
            }
            if (dtMs >= 0L && (!hasAfter || dtMs < bestAfterDt)) {
                hasAfter = true;
                bestAfterDt = dtMs;
                bestAfterAlt = a;
            }
            if (dtMs > 500L || dtMs < -500L) continue;
            long absDt = (dtMs < 0L) ? -dtMs : dtMs;
            if (absDt < minAbsDt) minAbsDt = absDt;
            double dtSec = dtMs * 0.001;
            if (n == 0 || dtSec < minT) minT = dtSec;
            if (n == 0 || dtSec > maxT) maxT = dtSec;
            sumT += dtSec;
            sumA += a;
            sumTT += dtSec * dtSec;
            sumTA += dtSec * a;
            n++;
        }
        if (n >= 3 && minAbsDt <= 350L) {
            double meanA = sumA / n;
            if ((maxT - minT) >= 0.200) {
                double meanT = sumT / n;
                double denom = sumTT - n * meanT * meanT;
                if (denom > 1.0e-6) {
                    double b = (sumTA - n * meanT * meanA) / denom;
                    if (b > 20.0) b = 20.0;
                    else if (b < -20.0) b = -20.0;
                    return meanA - b * meanT;
                }
            }
            return meanA;
        }
        // Fallback for 1-2 Hz GPS streams or brief gaps across a crossing
        if (hasBefore && hasAfter) {
            long span = bestAfterDt - bestBeforeDt;
            if (span == 0L) return bestBeforeAlt;
            if (span > 0L && span <= 2200L) {
                double frac = (double) (-bestBeforeDt) / (double) span;
                return bestBeforeAlt + frac * (bestAfterAlt - bestBeforeAlt);
            }
        }
        if (hasBefore && (-bestBeforeDt) <= 1100L) return bestBeforeAlt;
        if (hasAfter && bestAfterDt <= 1100L) return bestAfterAlt;
        return Double.NaN;
    }

    private double finalizeOneSplitSlope(boolean from60, long crossMs, long crossWallMs,
                                         double endDistM, double imuFallback, double liveFallback,
                                         boolean hadLiveGps) {
        long startT = from60 ? (pullUsesGps ? cross60Ms : cross60WallMs) : (pullUsesGps ? cross0Ms : cross0WallMs);
        long endT = pullUsesGps ? crossMs : crossWallMs;
        double startD = from60 ? start60GpsDistM : start0GpsDistM;
        double distM = endDistM - startD;
        if ((hadLiveGps || pullUsesGps) && startT > 0L && endT > 0L && distM >= DRAG_SLOPE_MIN_DIST_M && gpsAltTraceCount > 0) {
            double h0 = estimateCenteredGpsAltM(startT, pullUsesGps);
            double h1 = estimateCenteredGpsAltM(endT, pullUsesGps);
            if (!Double.isNaN(h0) && !Double.isNaN(h1)) {
                double pct = ((h1 - h0) / distM) * 100.0;
                if (Math.abs(pct) <= DRAG_SLOPE_MAX_ABS_PCT) {
                    curSlopeSrc = "GPS";
                    return pct;
                }
            }
        }
        if (hadLiveGps && !Double.isNaN(liveFallback)) {
            curSlopeSrc = "GPS";
            return liveFallback;
        }
        if (!Double.isNaN(imuFallback)) {
            if (!"GPS".equals(curSlopeSrc)) curSlopeSrc = "IMU";
            return imuFallback;
        }
        if (!Double.isNaN(liveFallback)) {
            if (curSlopeSrc.length() == 0 && hadLiveGps) curSlopeSrc = "GPS";
            return liveFallback;
        }
        return Double.NaN;
    }

    public synchronized void resetChronoSession() {
        dragState = DRAG_IDLE;
        dragUiState = DRAG_IDLE;
        waitingForLaunch = false;
        dragDegraded = false;
        pullUsesGps = false;
        ecuBrakeHoldZero = false;
        dragRunWasStanding = false;
        dragRunPeakPedalPct = 0.0;
        dragLowPedalSinceMs = 0L;
        dragSoftPedalSinceMs = 0L;
        dragMovingBrakeSinceMs = 0L;
        dragSoftLaunchAccelSeen = false;
        cross0Ms = 0L;
        cross60Ms = 0L;
        t18TrapStartMs = 0L;
        t14TrapStartMs = 0L;
        rolloutDistM = 0.0;
        pullDistM = 0.0;
        curPullMaxMph = 0.0;
        ecuFusedVMps = 0.0;
        ecuFusedPrevMs = 0L;
        ecuImuOnsetMs = 0L;
        ecuImuOnlyConfirmed = false;
        gpsAltStatSum = 0.0;
        gpsAltStatCnt = 0;
        curT60ft = 0.0; curT060 = 0.0; curT0100 = 0.0; curT60130 = 0.0;
        curT18 = 0.0; curT14 = 0.0; curTrap18 = 0.0; curTrap14 = 0.0;
        resetSlopeAccumulators();
        chronoSel = null;
        lastCompletedDragSummary = "";
    }

    public synchronized void setChronoSpeedMode(String mode) {
        this.chronoSpeedMode = Ds1Config.validChronoSpeedSource(mode);
    }

    public synchronized String getChronoSpeedMode() {
        return chronoSpeedMode;
    }

    public void setExternalGpsSignalGood(boolean good) {
        this.gpsSignalGood = good;
    }

    public boolean isExternalGpsSignalGood() {
        return gpsSignalGood;
    }

    public synchronized boolean isPullUsingGps() {
        return dragState != DRAG_IDLE && pullUsesGps;
    }

    public synchronized boolean isUsingGpsNow(long wallNowMs) {
        return Ds1Config.CHRONO_SRC_AUTO.equals(chronoSpeedMode)
                && gpsSignalGood
                && !Double.isNaN(latestGpsMph) && lastGpsAtMs > 0L
                && (wallNowMs - lastGpsAtMs) >= -500L
                && (wallNowMs - lastGpsAtMs) <= 2500L;
    }

    public synchronized void clearExternalGpsSpeed() {
        if (dragState != DRAG_IDLE && pullUsesGps) {
            dragDegraded = true;
        }
        latestGpsMph = Double.NaN;
        lastGpsAtMs = 0L;
        lastGpsTimeMs = 0L;
        gpsSignalGood = true;
        latestGpsAltM = Double.NaN;
        lastGpsAltAtMs = 0L;
        gpsAltHead = 0;
        gpsAltCount = 0;
        gpsAltTraceHead = 0;
        gpsAltTraceCount = 0;
        smoothedGpsAltM = Double.NaN;
        gpsAltStatSum = 0.0;
        gpsAltStatCnt = 0;
    }

    public synchronized void onGpsAltitudeSample(double altM, long nowMs) {
        onGpsAltitudeSample(altM, nowMs, nowMs);
    }

    public synchronized void onGpsAltitudeSample(double altM, long gpsTimeMs, long wallNowMs) {
        if (Double.isNaN(altM) || altM < -500.0 || altM > 9000.0) return;
        if (!gpsSignalGood && !(dragState != DRAG_IDLE && pullUsesGps)) return;
        long wallTs = wallNowMs > 0L ? wallNowMs : System.currentTimeMillis();
        long monoTs = gpsTimeMs > 0L ? gpsTimeMs : wallTs;
        latestGpsAltM = altM;
        lastGpsAltAtMs = wallTs;
        gpsAltTraceGpsMs[gpsAltTraceHead] = monoTs;
        gpsAltTraceWallMs[gpsAltTraceHead] = wallTs;
        gpsAltTraceAltM[gpsAltTraceHead] = (float) altM;
        gpsAltTraceHead = (gpsAltTraceHead + 1) % GPS_ALT_TRACE_CAP;
        if (gpsAltTraceCount < GPS_ALT_TRACE_CAP) gpsAltTraceCount++;
        gpsAltRing[gpsAltHead] = altM;
        gpsAltHead = (gpsAltHead + 1) % gpsAltRing.length;
        if (gpsAltCount < gpsAltRing.length) gpsAltCount++;
        // Zero-allocation median of 1..5 samples
        double a = gpsAltRing[0];
        double b = gpsAltCount > 1 ? gpsAltRing[1] : a;
        double c = gpsAltCount > 2 ? gpsAltRing[2] : a;
        double d = gpsAltCount > 3 ? gpsAltRing[3] : a;
        double e = gpsAltCount > 4 ? gpsAltRing[4] : a;
        if (gpsAltCount == 1) {
            smoothedGpsAltM = a;
        } else if (gpsAltCount == 2) {
            smoothedGpsAltM = 0.5 * (a + b);
        } else if (gpsAltCount == 3) {
            double t;
            if (a > b) { t = a; a = b; b = t; }
            if (b > c) { t = b; b = c; c = t; }
            if (a > b) { t = a; a = b; b = t; }
            smoothedGpsAltM = b;
        } else if (gpsAltCount == 4) {
            double t;
            if (a > b) { t = a; a = b; b = t; }
            if (c > d) { t = c; c = d; d = t; }
            if (a > c) { t = a; a = c; c = t; }
            if (b > d) { t = b; b = d; d = t; }
            smoothedGpsAltM = 0.5 * (b + c);
        } else {
            double t;
            if (a > b) { t = a; a = b; b = t; }
            if (c > d) { t = c; c = d; d = t; }
            if (a > c) { t = a; a = c; c = t; }
            if (b > d) { t = b; b = d; d = t; }
            if (b > e) { t = b; b = e; e = t; }
            if (b > c) { t = b; b = c; c = t; }
            if (c > e) { t = c; c = e; e = t; }
            smoothedGpsAltM = c;
        }
        boolean stationary = (dragState == DRAG_ARMED)
                || (dragState == DRAG_IDLE && (Double.isNaN(latestGpsMph) || latestGpsMph < 0.4));
        if (stationary) {
            if (gpsAltStatCnt < (int) DRAG_MAX_ALT_STD_SAMPLES) {
                gpsAltStatSum += altM;
                gpsAltStatCnt++;
            } else {
                double mean = gpsAltStatSum / gpsAltStatCnt;
                gpsAltStatSum = mean * (DRAG_MAX_ALT_STD_SAMPLES - 1.0) + altM;
            }
        }
    }

    public synchronized boolean isUsingGpsAltitudeNow(long wallNowMs) {
        return gpsSignalGood
                && !Double.isNaN(latestGpsAltM) && lastGpsAltAtMs > 0L
                && (wallNowMs - lastGpsAltAtMs) >= -500L
                && (wallNowMs - lastGpsAltAtMs) <= 4500L;
    }

    public synchronized void onGpsSpeedSample(double gpsMph, long nowMs) {
        onGpsSpeedSample(gpsMph, nowMs, nowMs);
    }

    public synchronized void onGpsSpeedSample(double gpsMph, long gpsTimeMs, long wallNowMs) {
        if (Double.isNaN(gpsMph) || gpsMph < 0.0) return;
        long wallTs = wallNowMs > 0L ? wallNowMs : System.currentTimeMillis();
        long monoTs = gpsTimeMs > 0L ? gpsTimeMs : wallTs;
        latestGpsMph = gpsMph;
        lastGpsAtMs = wallTs;
        lastGpsTimeMs = monoTs;
        if (gpsMph >= 0.4 && dragState == DRAG_IDLE) {
            gpsAltStatSum = 0.0;
            gpsAltStatCnt = 0;
        }
        if (Ds1Config.CHRONO_SRC_AUTO.equals(chronoSpeedMode)) {
            if (gpsSignalGood && gpsMph > maxMph) maxMph = gpsMph;
            if (chronoCaptureEnabled && dragState != DRAG_IDLE && pullUsesGps) {
                advanceChronoSpeed(gpsMph, monoTs, wallTs, false);
            }
        }
    }

    private static double selectEcuDragSpeedMph(Ds1Protocol.TelemetryFrame f) {
        boolean highSlip = !Double.isNaN(f.wheelSlipKmh) && Math.abs(f.wheelSlipKmh) >= 2.0;
        if (highSlip && !Double.isNaN(f.calWheelMin2Mph)) return f.calWheelMin2Mph;
        if (!Double.isNaN(f.calWheelAvgMph)) return f.calWheelAvgMph;
        if (!Double.isNaN(f.calWheelMin2Mph)) return f.calWheelMin2Mph;
        return f.speedMph;
    }

    public synchronized void onFrame(Ds1Protocol.TelemetryFrame f) {
        if (f == null) return;
        long wallNow = (f.receivedAtMs > 0L) ? f.receivedAtMs : ((f.timestampMs > 0L) ? f.timestampMs : System.currentTimeMillis());
        long ecuNow = (f.timestampMs > 0L) ? f.timestampMs : wallNow;
        boolean useGps = isUsingGpsNow(wallNow);
        double activeSpd = useGps ? latestGpsMph : f.speedMph;

        if (!Double.isNaN(f.targetBoostPsi) && f.targetBoostPsi > maxTargetBoostPsi) maxTargetBoostPsi = f.targetBoostPsi;
        if (!Double.isNaN(f.boostPsi)) {
            if (f.boostPsi > maxAchievedBoostPsi) maxAchievedBoostPsi = f.boostPsi;
        }
        if (!Double.isNaN(f.hp) && f.hp > peakHp) peakHp = f.hp;
        if (!Double.isNaN(f.torqueLbFt) && f.torqueLbFt > peakTq) peakTq = f.torqueLbFt;
        if (!Double.isNaN(activeSpd) && activeSpd > maxMph) maxMph = activeSpd;
        if (!Double.isNaN(f.oilTempF) && (Double.isNaN(maxOilTempF) || f.oilTempF > maxOilTempF)) maxOilTempF = f.oilTempF;
        if (!Double.isNaN(f.coolantTempF) && (Double.isNaN(maxCoolantTempF) || f.coolantTempF > maxCoolantTempF)) maxCoolantTempF = f.coolantTempF;
        if (!Double.isNaN(f.gearboxOilTempF) && (Double.isNaN(maxGboxTempF) || f.gearboxOilTempF > maxGboxTempF)) maxGboxTempF = f.gearboxOilTempF;
        if (!Double.isNaN(f.battVolts)) {
            if (Double.isNaN(minBattV) || f.battVolts < minBattV) minBattV = f.battVolts;
            if (Double.isNaN(maxBattV) || f.battVolts > maxBattV) maxBattV = f.battVolts;
        }
        for (int kc = 0; kc < 8; kc++) {
            double ck = f.knockCylDeg[kc];
            if (!Double.isNaN(ck)) {
                double ak = Math.abs(ck);
                if (ak > cylPeakKnock[kc]) cylPeakKnock[kc] = ak;
            }
        }
        double curStftMax = Math.max(
                Double.isNaN(f.stftB1Pct) ? 0.0 : Math.abs(f.stftB1Pct),
                Double.isNaN(f.stftB2Pct) ? 0.0 : Math.abs(f.stftB2Pct));

        // Update clean stationary idle Com_aLng bias strictly outside brake-boost (pedal < 5%)
        double rawEcuSpdForBias = !Double.isNaN(f.calWheelAvgMph) ? f.calWheelAvgMph : f.speedMph;
        if (f.imuFresh && !Double.isNaN(f.accelLongMps2)
                && !Double.isNaN(rawEcuSpdForBias) && rawEcuSpdForBias < 0.1
                && !Double.isNaN(f.pedalPct) && f.pedalPct < 5.0
                && Math.abs(f.accelLongMps2) < 1.5) {
            if (!hasImuIdleBias) {
                imuIdleBiasMps2 = f.accelLongMps2;
                hasImuIdleBias = true;
            } else {
                imuIdleBiasMps2 += 0.05 * (f.accelLongMps2 - imuIdleBiasMps2);
            }
            if (imuIdleBiasMps2 > 0.8) imuIdleBiasMps2 = 0.8;
            else if (imuIdleBiasMps2 < -0.8) imuIdleBiasMps2 = -0.8;
        }

        boolean isWot = !Double.isNaN(f.pedalPct) && f.pedalPct >= 90.0;
        if (isWot) {
            if (!Double.isNaN(f.boostPsi) && f.boostPsi > 0.0 && f.boostPsi > peakBoostPsi) {
                peakBoostPsi = f.boostPsi;
            }
            if (!wotActive) {
                wotActive = true;
                wotLamMin = validOrZero(f.lambda);
                wotLamMax = validOrZero(f.lambda);
                wotLpfMin = validOrZero(f.lpfpBar);
                wotLpfMax = validOrZero(f.lpfpBar);
                wotHpfMin = validOrZero(f.hpfpMpa);
                wotHpfMax = validOrZero(f.hpfpMpa);
                wotWgdMax = validOrZero(f.wgdPct);
                wotKnkMax = Double.isNaN(f.knockWorstDeg) ? 0.0 : Math.abs(f.knockWorstDeg);
                wotKnkAvgMax = Double.isNaN(f.knockAvgDeg) ? 0.0 : Math.abs(f.knockAvgDeg);
                if (!Double.isNaN(f.ignTimingDeg)) {
                    if (!hasWotIgn) { wotIgnMin = f.ignTimingDeg; wotIgnMax = f.ignTimingDeg; hasWotIgn = true; }
                    else {
                        if (f.ignTimingDeg < wotIgnMin) wotIgnMin = f.ignTimingDeg;
                        if (f.ignTimingDeg > wotIgnMax) wotIgnMax = f.ignTimingDeg;
                    }
                }
                if (!Double.isNaN(f.iatF) && (Double.isNaN(wotIatMaxF) || f.iatF > wotIatMaxF)) wotIatMaxF = f.iatF;
                if (curStftMax > wotStftMax) wotStftMax = curStftMax;
                if (!Double.isNaN(f.loadPct) && f.loadPct > wotLoadMax) wotLoadMax = f.loadPct;

                pullStartWallMs = wallNow;
                pullStartRpm = (!Double.isNaN(f.rpm) && f.rpm > 0.0) ? (int) Math.round(f.rpm) : 0;
                pullMaxRpm = pullStartRpm;
                pullEndRpm = pullStartRpm;
                pullPeakBoostPsi = (!Double.isNaN(f.boostPsi) && f.boostPsi > 0.0) ? f.boostPsi : 0.0;
                pullWorstKnkDeg = Double.isNaN(f.knockWorstDeg) ? 0.0 : Math.abs(f.knockWorstDeg);
                pullWorstKnkCyl = (pullWorstKnkDeg > 0.0) ? f.knockWorstCyl : 0;
                pullAvgKnkDeg = Double.isNaN(f.knockAvgDeg) ? 0.0 : Math.abs(f.knockAvgDeg);
                pullLamMin = (!Double.isNaN(f.lambda) && f.lambda > 0.0) ? f.lambda : 0.0;
                pullLamMax = pullLamMin;
                pullLpfMin = (!Double.isNaN(f.lpfpBar) && f.lpfpBar > 0.0) ? f.lpfpBar : 0.0;
                pullHpfMin = (!Double.isNaN(f.hpfpMpa) && f.hpfpMpa > 0.0) ? f.hpfpMpa : 0.0;
                pullIatStartF = f.iatF;
                pullIatEndF = f.iatF;
                pullPeakHp = 0.0;
                pullPeakTq = 0.0;
                pullSummaryMaxMph = validOrZero(activeSpd);
                if (!chronoCaptureEnabled) {
                    clearCurrentDragRunFields();
                }

                resetDynoBuffers();
            } else {
                if (!Double.isNaN(f.lambda)) {
                    if (wotLamMin == 0.0 || f.lambda < wotLamMin) wotLamMin = f.lambda;
                    if (f.lambda > wotLamMax) wotLamMax = f.lambda;
                }
                if (!Double.isNaN(f.lpfpBar)) {
                    if (wotLpfMin == 0.0 || f.lpfpBar < wotLpfMin) wotLpfMin = f.lpfpBar;
                    if (f.lpfpBar > wotLpfMax) wotLpfMax = f.lpfpBar;
                }
                if (!Double.isNaN(f.hpfpMpa)) {
                    if (wotHpfMin == 0.0 || f.hpfpMpa < wotHpfMin) wotHpfMin = f.hpfpMpa;
                    if (f.hpfpMpa > wotHpfMax) wotHpfMax = f.hpfpMpa;
                }
                if (!Double.isNaN(f.wgdPct) && f.wgdPct > wotWgdMax) wotWgdMax = f.wgdPct;
                if (!Double.isNaN(f.knockWorstDeg) && Math.abs(f.knockWorstDeg) > wotKnkMax) wotKnkMax = Math.abs(f.knockWorstDeg);
                if (!Double.isNaN(f.knockAvgDeg) && Math.abs(f.knockAvgDeg) > wotKnkAvgMax) wotKnkAvgMax = Math.abs(f.knockAvgDeg);
                if (!Double.isNaN(f.ignTimingDeg)) {
                    if (!hasWotIgn) { wotIgnMin = f.ignTimingDeg; wotIgnMax = f.ignTimingDeg; hasWotIgn = true; }
                    else {
                        if (f.ignTimingDeg < wotIgnMin) wotIgnMin = f.ignTimingDeg;
                        if (f.ignTimingDeg > wotIgnMax) wotIgnMax = f.ignTimingDeg;
                    }
                }
                if (!Double.isNaN(f.iatF) && (Double.isNaN(wotIatMaxF) || f.iatF > wotIatMaxF)) wotIatMaxF = f.iatF;
                if (curStftMax > wotStftMax) wotStftMax = curStftMax;
                if (!Double.isNaN(f.loadPct) && f.loadPct > wotLoadMax) wotLoadMax = f.loadPct;

                if (!Double.isNaN(f.rpm) && f.rpm > 0.0) {
                    int rNow = (int) Math.round(f.rpm);
                    if (pullStartRpm == 0) pullStartRpm = rNow;
                    if (rNow > pullMaxRpm) pullMaxRpm = rNow;
                    pullEndRpm = rNow;
                }
                if (!Double.isNaN(f.boostPsi) && f.boostPsi > pullPeakBoostPsi) pullPeakBoostPsi = f.boostPsi;
                if (!Double.isNaN(f.knockWorstDeg) && Math.abs(f.knockWorstDeg) > pullWorstKnkDeg) {
                    pullWorstKnkDeg = Math.abs(f.knockWorstDeg);
                    pullWorstKnkCyl = f.knockWorstCyl;
                }
                if (!Double.isNaN(f.knockAvgDeg) && Math.abs(f.knockAvgDeg) > pullAvgKnkDeg) {
                    pullAvgKnkDeg = Math.abs(f.knockAvgDeg);
                }
                if (!Double.isNaN(f.lambda) && f.lambda > 0.0) {
                    if (pullLamMin == 0.0 || f.lambda < pullLamMin) pullLamMin = f.lambda;
                    if (f.lambda > pullLamMax) pullLamMax = f.lambda;
                }
                if (!Double.isNaN(f.lpfpBar) && f.lpfpBar > 0.0 && (pullLpfMin == 0.0 || f.lpfpBar < pullLpfMin)) {
                    pullLpfMin = f.lpfpBar;
                }
                if (!Double.isNaN(f.hpfpMpa) && f.hpfpMpa > 0.0 && (pullHpfMin == 0.0 || f.hpfpMpa < pullHpfMin)) {
                    pullHpfMin = f.hpfpMpa;
                }
                if (!Double.isNaN(f.iatF)) {
                    if (Double.isNaN(pullIatStartF)) pullIatStartF = f.iatF;
                    pullIatEndF = f.iatF;
                }
                if (!Double.isNaN(activeSpd) && activeSpd > pullSummaryMaxMph) pullSummaryMaxMph = activeSpd;
            }

            if (dynoCaptureEnabled && f.gear == 3 && !Double.isNaN(f.rpm) && f.rpm >= 2000.0) {
                if (!Double.isNaN(f.fuelLevelL) && f.fuelLevelL >= 0.0 && f.fuelLevelL <= 110.0) {
                    dyFuelSumL += f.fuelLevelL;
                    dyFuelCnt++;
                }
                if (!Double.isNaN(f.ethanolPct) && f.ethanolPct >= 0.0 && f.ethanolPct <= 100.0) {
                    dyEthSum += f.ethanolPct;
                    dyEthCnt++;
                }
                if (!Double.isNaN(f.baroHpa) && f.baroHpa >= 500.0 && f.baroHpa <= 1100.0) {
                    dyBaroSumHpa += f.baroHpa;
                    dyBaroCnt++;
                }
                if (!Double.isNaN(f.outsideAirTempF)) {
                    double oatC = (f.outsideAirTempF - 32.0) / 1.8;
                    if (oatC >= -40.0 && oatC <= 60.0) {
                        dyOatSumC += oatC;
                        dyOatCnt++;
                    }
                }
                double spdMph = !Double.isNaN(f.calWheelAvgMph) ? f.calWheelAvgMph : f.speedMph;
                boolean throttleOpen = Double.isNaN(f.throttlePct) || f.throttlePct >= 80.0;
                if (throttleOpen && !Double.isNaN(spdMph) && spdMph >= 0.0 && !Double.isNaN(f.accelLongMps2)) {
                    recordDynoSample(ecuNow, f.rpm, spdMph * MPS_PER_MPH, f.accelLongMps2,
                            f.wheelSlipKmh, validOrZero(f.boostPsi), validOrZero(f.iatF));
                }
            }
        } else if (wotActive) {
            wotActive = false;
            finalizePull(wallNow);
        }

        if (chronoCaptureEnabled) {
            processDragFrame(f, ecuNow, wallNow, useGps, isWot);
        }
    }

    private static void diagDrag(String msg) {
        try {
            com.a8d4.mmi.Ds1HwgRenderer.diag(msg);
        } catch (Throwable ignored) {}
    }

    private void processDragFrame(Ds1Protocol.TelemetryFrame f, long ecuNow, long wallNow, boolean useGps, boolean isWot) {
        if (dragState == DRAG_IDLE) {
            boolean wantGps = useGps && lastGpsAtMs > 0L && (wallNow - lastGpsAtMs) <= DRAG_DROPOUT_MAX_MS;
            double startSpd = wantGps ? latestGpsMph : selectEcuDragSpeedMph(f);
            double ecuCheckSpd = selectEcuDragSpeedMph(f);
            boolean brkHoldNow = (!Double.isNaN(ecuCheckSpd) && ecuCheckSpd < 0.4
                    && !Double.isNaN(f.brakeMpa) && f.brakeMpa >= 0.8);
            boolean stoppedOnBrake = wantGps && brkHoldNow && !Double.isNaN(startSpd) && startSpd < 3.0;
            boolean standingStop = (!Double.isNaN(startSpd) && startSpd < 1.0) || stoppedOnBrake;
            // Standing starts arm on WOT OR soft/brake-boost/no-brake pedal >=15% so 1-ft rollout starts at 0.0 ft;
            // rolling starts (>=1 mph) still require WOT (>=90%) so normal cruising never false-triggers.
            boolean standingSoftStart = standingStop
                    && !Double.isNaN(f.pedalPct) && f.pedalPct >= DRAG_STANDING_ARM_PEDAL_PCT;
            if (!isWot && !standingSoftStart) return;

            pullUsesGps = wantGps;
            dragDegraded = false;
            dragRunStartWallMs = wallNow;
            dragLowPedalSinceMs = 0L;
            dragSoftPedalSinceMs = 0L;
            dragMovingBrakeSinceMs = 0L;
            dragSoftLaunchAccelSeen = false;
            dragRunPeakPedalPct = !Double.isNaN(f.pedalPct) ? f.pedalPct : 0.0;
            dragRunWasStanding = standingStop;
            curT60ft = 0.0; curT060 = 0.0; curT0100 = 0.0; curT60130 = 0.0;
            curT18 = 0.0; curT14 = 0.0; curTrap18 = 0.0; curTrap14 = 0.0;
            cross0Ms = 0L;
            cross60Ms = 0L;
            t18TrapStartMs = 0L;
            t14TrapStartMs = 0L;
            rolloutDistM = 0.0;
            pullDistM = 0.0;
            curPullMaxMph = 0.0;
            resetSlopeAccumulators();

            ecuBrakeHoldZero = brkHoldNow;
            if (!stoppedOnBrake && !Double.isNaN(startSpd) && startSpd > curPullMaxMph) curPullMaxMph = startSpd;
            long initWheelTs = (f.wheelStampMs > 0L) ? f.wheelStampMs : ecuNow;
            long initImuTs = (f.imuStampMs > 0L) ? f.imuStampMs : ecuNow;
            if (pullUsesGps) {
                long initGpsTs = (lastGpsTimeMs > 0L) ? lastGpsTimeMs : wallNow;
                pullLastMs = initGpsTs;
                prevChronoMs = initGpsTs;
                prevChronoWallMs = (lastGpsAtMs > 0L) ? lastGpsAtMs : wallNow;
                prevChronoSpeedMph = stoppedOnBrake ? 0.0 : startSpd;
                ecuFusedVMps = 0.0;
                ecuFusedPrevMs = 0L;
                ecuImuOnsetMs = 0L;
                ecuImuOnlyConfirmed = false;
            } else {
                long initEcuTs = !Double.isNaN(f.accelLongMps2)
                        ? ((f.wheelFresh && initWheelTs > initImuTs) ? initWheelTs : initImuTs)
                        : initWheelTs;
                pullLastMs = initEcuTs;
                prevChronoMs = initEcuTs;
                prevChronoWallMs = wallNow;
                prevChronoSpeedMph = startSpd;
                ecuFusedVMps = (!Double.isNaN(startSpd) && startSpd > 0.0) ? (startSpd * MPS_PER_MPH) : 0.0;
                ecuFusedPrevMs = initEcuTs;
                ecuImuOnsetMs = 0L;
                ecuImuOnlyConfirmed = (!Double.isNaN(startSpd) && startSpd >= 0.4);
            }
            updateImuGradeIntegrator(ecuNow, f);
            if (standingStop) {
                dragState = DRAG_ARMED;
                dragUiState = DRAG_ARMED;
                waitingForLaunch = true;
            } else {
                // Rolling start (>1 mph): standing splits stay disabled; 60-130 only arms crossing 60 upward
                dragState = DRAG_RUNNING;
                dragUiState = DRAG_RUNNING;
                waitingForLaunch = false;
                if (Double.isNaN(startSpd) || startSpd >= 60.0) {
                    cross60Ms = 0L;
                }
            }
            diagDrag("DRAG_START src=" + (pullUsesGps ? "GPS" : "ECU")
                    + " st=" + (dragState == DRAG_ARMED ? "ARMED" : "ROLL")
                    + " spd=" + (Double.isNaN(startSpd) ? "--" : format1(startSpd))
                    + " ped=" + (Double.isNaN(f.pedalPct) ? "--" : String.valueOf((int) Math.round(f.pedalPct)))
                    + " gpsAge=" + (lastGpsAtMs > 0L ? String.valueOf(wallNow - lastGpsAtMs) : "-1") + "ms");
            return;
        }

        // Active drag state
        if (!Double.isNaN(f.pedalPct) && f.pedalPct > dragRunPeakPedalPct) {
            dragRunPeakPedalPct = f.pedalPct;
        }
        double ecuChk = selectEcuDragSpeedMph(f);
        ecuBrakeHoldZero = (!Double.isNaN(ecuChk) && ecuChk < 0.4
                && !Double.isNaN(f.brakeMpa) && f.brakeMpa >= 0.8);
        updateImuGradeIntegrator(ecuNow, f);
        double curSpd = Double.NaN;
        if (!pullUsesGps) {
            double ecuSpd = selectEcuDragSpeedMph(f);
            long wTs = (f.wheelStampMs > 0L) ? f.wheelStampMs : ecuNow;
            long iTs = (f.imuStampMs > 0L) ? f.imuStampMs : ecuNow;
            long stepTs = f.wheelFresh ? ((wTs > iTs) ? wTs : iTs) : iTs;
            if (!Double.isNaN(f.accelLongMps2)) {
                if (f.imuFresh || f.wheelFresh) {
                    double bias = hasImuIdleBias ? imuIdleBiasMps2 : 0.0;
                    double aCorr = (f.accelLongMps2 - bias) / (1.0 + PITCH_SQUAT_K);
                    if (dragState == DRAG_ARMED) {
                        boolean imuOnset = f.imuFresh && aCorr >= 1.5;
                        boolean whlOnset = f.wheelFresh && !Double.isNaN(ecuSpd) && ecuSpd >= 0.4;
                        if (imuOnset || whlOnset) {
                            dragState = DRAG_ROLLING_1FT;
                            dragUiState = DRAG_ROLLING_1FT;
                            waitingForLaunch = true;
                            ecuImuOnsetMs = stepTs;
                            ecuImuOnlyConfirmed = whlOnset;
                            ecuFusedVMps = whlOnset ? (ecuSpd * MPS_PER_MPH) : 0.0;
                            ecuFusedPrevMs = stepTs;
                            rolloutDistM = 0.0;
                            if (whlOnset && prevChronoMs > 0L && stepTs > prevChronoMs) {
                                pullLastMs = stepTs;
                                advanceChronoSpeed(ecuSpd, stepTs, wallNow, true);
                            } else {
                                prevChronoMs = stepTs;
                                prevChronoWallMs = wallNow;
                                prevChronoSpeedMph = whlOnset ? ecuSpd : 0.0;
                            }
                        } else {
                            ecuFusedVMps = 0.0;
                            ecuFusedPrevMs = stepTs;
                            prevChronoMs = stepTs;
                            prevChronoWallMs = wallNow;
                            prevChronoSpeedMph = 0.0;
                        }
                    } else {
                        if (ecuFusedPrevMs > 0L && stepTs > ecuFusedPrevMs) {
                            long dtMs = stepTs - ecuFusedPrevMs;
                            if (dtMs > DRAG_DROPOUT_MAX_MS) {
                                dragDegraded = true;
                            } else if (f.imuFresh || (stepTs - iTs) <= 200L) {
                                ecuFusedVMps = Math.max(0.0, ecuFusedVMps + aCorr * (dtMs * 0.001));
                            }
                            ecuFusedPrevMs = stepTs;
                        } else if (ecuFusedPrevMs <= 0L) {
                            ecuFusedPrevMs = stepTs;
                        }
                        if (f.wheelFresh && !Double.isNaN(ecuSpd)) {
                            double wMps = ecuSpd * MPS_PER_MPH;
                            if (ecuSpd >= 0.4) {
                                ecuImuOnlyConfirmed = true;
                            }
                            if (dragState == DRAG_ROLLING_1FT && !ecuImuOnlyConfirmed
                                    && (stepTs - ecuImuOnsetMs) > 450L && ecuSpd < 0.3) {
                                // Cancel IMU-only false launch spike back to ARMED
                                dragState = DRAG_ARMED;
                                dragUiState = DRAG_ARMED;
                                waitingForLaunch = true;
                                ecuFusedVMps = 0.0;
                                rolloutDistM = 0.0;
                                prevChronoMs = stepTs;
                                prevChronoWallMs = wallNow;
                                prevChronoSpeedMph = 0.0;
                            } else if (ecuImuOnlyConfirmed) {
                                boolean spinning = !Double.isNaN(f.wheelSlipKmh) && Math.abs(f.wheelSlipKmh) >= 2.5;
                                double alpha = spinning ? 0.20 : 0.75;
                                ecuFusedVMps = alpha * wMps + (1.0 - alpha) * ecuFusedVMps;
                            }
                        }
                        if (dragState == DRAG_ROLLING_1FT || dragState == DRAG_RUNNING) {
                            pullLastMs = stepTs;
                            advanceChronoSpeed(ecuFusedVMps / MPS_PER_MPH, stepTs, wallNow, f.wheelFresh);
                        }
                    }
                }
                curSpd = ecuFusedVMps / MPS_PER_MPH;
            } else {
                if (f.wheelFresh && !Double.isNaN(ecuSpd)) {
                    pullLastMs = wTs;
                    advanceChronoSpeed(ecuSpd, wTs, wallNow, true);
                }
                curSpd = ecuSpd;
            }
        } else {
            if (lastGpsAtMs <= 0L || (wallNow - lastGpsAtMs) > DRAG_DROPOUT_MAX_MS) {
                dragDegraded = true;
            }
            curSpd = latestGpsMph;
        }

        // Pedal hysteresis & end-of-run triggers
        if (dragState == DRAG_ARMED && ecuBrakeHoldZero) {
            // Holding brake at 15-49% throttle during Launch Control spool-up must not time out before brake release
            dragSoftPedalSinceMs = 0L;
            dragRunStartWallMs = wallNow;
        }
        if (!Double.isNaN(f.pedalPct) && f.pedalPct < DRAG_STANDING_ARM_PEDAL_PCT) {
            if (dragLowPedalSinceMs <= 0L) dragLowPedalSinceMs = wallNow;
        } else {
            dragLowPedalSinceMs = 0L;
        }
        if (!(dragState == DRAG_ARMED && ecuBrakeHoldZero)) {
            if (!Double.isNaN(f.pedalPct) && f.pedalPct < 50.0) {
                if (dragSoftPedalSinceMs <= 0L) dragSoftPedalSinceMs = wallNow;
            } else {
                dragSoftPedalSinceMs = 0L;
            }
        }
        if (curPullMaxMph < 30.0
                && !Double.isNaN(f.pedalPct) && f.pedalPct >= 30.0
                && !Double.isNaN(f.accelLongMps2) && f.accelLongMps2 >= 2.0) {
            dragSoftLaunchAccelSeen = true;
        }
        boolean movingBrakeCond = (!Double.isNaN(f.brakeMpa) && f.brakeMpa > 0.5
                && !Double.isNaN(curSpd) && curSpd > 10.0
                && (Double.isNaN(ecuChk) || ecuChk > 8.0)
                && (Double.isNaN(f.accelLongMps2) || f.accelLongMps2 <= 0.5));
        if (movingBrakeCond) {
            if (dragMovingBrakeSinceMs <= 0L) dragMovingBrakeSinceMs = wallNow;
        } else {
            dragMovingBrakeSinceMs = 0L;
        }
        boolean abortArmed = (dragState == DRAG_ARMED && !Double.isNaN(f.pedalPct) && f.pedalPct < DRAG_ARMED_ABORT_PEDAL_PCT);
        boolean quarterDoneLift = (curT14 > 0.0 && !Double.isNaN(f.pedalPct) && f.pedalPct < 50.0);
        boolean fullCoastLift = (!Double.isNaN(f.pedalPct) && f.pedalPct <= 5.0
                && curPullMaxMph >= 20.0
                && (Double.isNaN(f.accelLongMps2) || f.accelLongMps2 <= 0.2));
        boolean sustainedLow = (dragLowPedalSinceMs > 0L && (wallNow - dragLowPedalSinceMs) >= 400L);
        long softPedalLimitMs = (curPullMaxMph < 30.0)
                ? ((dragSoftLaunchAccelSeen && !Double.isNaN(f.pedalPct) && f.pedalPct >= 25.0) ? 3000L : 1800L)
                : 1000L;
        boolean sustainedSoft = (dragSoftPedalSinceMs > 0L && (wallNow - dragSoftPedalSinceMs) >= softPedalLimitMs);
        boolean brakingMoving = movingBrakeCond
                && (Double.isNaN(f.pedalPct)
                    || f.pedalPct < 50.0
                    || (f.pedalPct < 70.0 && dragMovingBrakeSinceMs > 0L && (wallNow - dragMovingBrakeSinceMs) >= 200L));
        boolean clearDecel = (curPullMaxMph >= 15.0 && !Double.isNaN(curSpd)
                && curSpd < (curPullMaxMph - 3.0)
                && (Double.isNaN(f.pedalPct) || f.pedalPct < 60.0));
        boolean timedOut = (dragRunStartWallMs > 0L && (wallNow - dragRunStartWallMs) >= DRAG_MAX_RUN_MS);

        if (abortArmed || quarterDoneLift || fullCoastLift || sustainedLow || sustainedSoft
                || brakingMoving || clearDecel || timedOut) {
            String why = abortArmed ? "arm"
                    : (quarterDoneLift ? "qtr"
                    : (fullCoastLift ? "coast"
                    : (sustainedLow ? "low"
                    : (sustainedSoft ? "soft"
                    : (brakingMoving ? "brk"
                    : (clearDecel ? "decel" : "timeout"))))));
            finalizeDragRun(wallNow, why);
        }
    }

    private void advanceChronoSpeed(double spd, long now, long wallNow, boolean imuFracValid) {
        if (Double.isNaN(spd) || spd < 0.0) return;
        boolean brakeHoldSuppressed = (dragState == DRAG_ARMED
                && (spd < 0.4 || (pullUsesGps && ecuBrakeHoldZero && spd < 3.0)));
        if (!brakeHoldSuppressed) {
            if (spd > curPullMaxMph) curPullMaxMph = spd;
            if (!dragDegraded && (!dragRunWasStanding || dragRunPeakPedalPct >= DRAG_QUALIFY_PEAK_PEDAL_PCT)
                    && curPullMaxMph > bestMaxMph) {
                bestMaxMph = curPullMaxMph;
            }
        }
        if (prevChronoMs <= 0L) {
            prevChronoMs = now;
            prevChronoWallMs = wallNow;
            prevChronoSpeedMph = brakeHoldSuppressed ? 0.0 : spd;
            return;
        }
        if (now <= prevChronoMs) return;

        long dtMs = now - prevChronoMs;
        if (dtMs > DRAG_DROPOUT_MAX_MS) {
            dragDegraded = true;
            prevChronoMs = now;
            prevChronoWallMs = wallNow;
            prevChronoSpeedMph = brakeHoldSuppressed ? 0.0 : spd;
            return;
        }
        double dtSec = dtMs * 0.001;
        double prevV = (!Double.isNaN(prevChronoSpeedMph) && prevChronoSpeedMph >= 0.0) ? prevChronoSpeedMph : spd;
        double v0Mps = prevV * MPS_PER_MPH;
        double v1Mps = spd * MPS_PER_MPH;
        double ds = 0.5 * (v0Mps + v1Mps) * dtSec;

        if (dragState == DRAG_ARMED) {
            if (brakeHoldSuppressed) {
                rolloutDistM = 0.0;
                prevChronoMs = now;
                prevChronoWallMs = wallNow;
                prevChronoSpeedMph = 0.0;
                return;
            }
            dragState = DRAG_ROLLING_1FT;
            dragUiState = DRAG_ROLLING_1FT;
            waitingForLaunch = true;
            rolloutDistM = 0.0;
        }

        boolean justCrossed1ft = false;
        double prevDistM = pullDistM;
        if (dragState == DRAG_ROLLING_1FT) {
            double prevRoll = rolloutDistM;
            rolloutDistM += ds;
            if (rolloutDistM < ONE_FOOT_M) {
                prevChronoMs = now;
                prevChronoWallMs = wallNow;
                prevChronoSpeedMph = spd;
                return;
            }
            long tRoll = interpolateDistanceTimeQuadratic(prevChronoMs, now, prevRoll, rolloutDistM, prevV, spd, ONE_FOOT_M);
            double rollFrac = (now > prevChronoMs) ? ((double) (tRoll - prevChronoMs) / (double) (now - prevChronoMs)) : 1.0;
            if (rollFrac < 0.0) rollFrac = 0.0;
            else if (rollFrac > 1.0) rollFrac = 1.0;
            cross0Ms = tRoll;
            cross0WallMs = (prevChronoWallMs > 0L && wallNow > prevChronoWallMs)
                    ? (prevChronoWallMs + Math.round((wallNow - prevChronoWallMs) * rollFrac)) : wallNow;
            dragState = DRAG_RUNNING;
            dragUiState = DRAG_RUNNING;
            waitingForLaunch = false;
            prevDistM = 0.0;
            pullDistM = Math.max(0.0, rolloutDistM - ONE_FOOT_M);
            justCrossed1ft = true;
            snapshotSlopeStart0(wallNow, 0.0, imuFracValid ? rollFrac : 1.0);
        } else {
            pullDistM += ds;
        }

        double segDist = pullDistM - prevDistM;
        long distStartMs = justCrossed1ft ? cross0Ms : prevChronoMs;
        double distStartV = justCrossed1ft ? (prevV + (spd - prevV) * ((now > prevChronoMs)
                ? Math.max(0.0, Math.min(1.0, (double) (cross0Ms - prevChronoMs) / (double) (now - prevChronoMs))) : 1.0)) : prevV;

        if (!dragDegraded && cross0Ms > 0L && curT60ft == 0.0 && pullDistM >= SIXTY_FT_M) {
            long t60ft = interpolateDistanceTimeQuadratic(distStartMs, now, prevDistM, pullDistM, distStartV, spd, SIXTY_FT_M);
            curT60ft = Math.max(0.01, (t60ft - cross0Ms) * 0.001);
        }
        if (cross0Ms > 0L && curT060 == 0.0 && prevV < 60.0 && spd >= 60.0) {
            double f60 = interpolateFraction(prevV, spd, 60.0);
            long t60 = prevChronoMs + Math.round((now - prevChronoMs) * f60);
            double d60 = prevDistM + f60 * segDist;
            curT060 = Math.max(0.01, (t60 - cross0Ms) * 0.001);
            t060CrossMs = t60;
            t060CrossWallMs = (prevChronoWallMs > 0L && wallNow > prevChronoWallMs)
                    ? (prevChronoWallMs + Math.round((wallNow - prevChronoWallMs) * f60)) : wallNow;
            d060M = d60;
            curImuSlope060 = computeImuSplitSlope(false, imuFracValid ? f60 : 1.0);
            curSlope060 = computeSplitSlope(false, d60, wallNow, imuFracValid ? f60 : 1.0);
        }
        if (cross0Ms > 0L && curT0100 == 0.0 && prevV < 100.0 && spd >= 100.0) {
            double f100 = interpolateFraction(prevV, spd, 100.0);
            long t100 = prevChronoMs + Math.round((now - prevChronoMs) * f100);
            double d100 = prevDistM + f100 * segDist;
            curT0100 = Math.max(0.01, (t100 - cross0Ms) * 0.001);
            t0100CrossMs = t100;
            t0100CrossWallMs = (prevChronoWallMs > 0L && wallNow > prevChronoWallMs)
                    ? (prevChronoWallMs + Math.round((wallNow - prevChronoWallMs) * f100)) : wallNow;
            d0100M = d100;
            curImuSlope0100 = computeImuSplitSlope(false, imuFracValid ? f100 : 1.0);
            curSlope0100 = computeSplitSlope(false, d100, wallNow, imuFracValid ? f100 : 1.0);
        }
        if (cross60Ms == 0L && prevV < 60.0 && spd >= 60.0) {
            double f60 = interpolateFraction(prevV, spd, 60.0);
            cross60Ms = prevChronoMs + Math.round((now - prevChronoMs) * f60);
            cross60WallMs = (prevChronoWallMs > 0L && wallNow > prevChronoWallMs)
                    ? (prevChronoWallMs + Math.round((wallNow - prevChronoWallMs) * f60)) : wallNow;
            double d60 = prevDistM + f60 * segDist;
            snapshotSlopeStart60(wallNow, d60, imuFracValid ? f60 : 1.0);
        }
        if (cross60Ms > 0L && curT60130 == 0.0 && prevV < 130.0 && spd >= 130.0) {
            double f130 = interpolateFraction(prevV, spd, 130.0);
            long t130 = prevChronoMs + Math.round((now - prevChronoMs) * f130);
            double d130 = prevDistM + f130 * segDist;
            curT60130 = Math.max(0.01, (t130 - cross60Ms) * 0.001);
            t60130CrossMs = t130;
            t60130CrossWallMs = (prevChronoWallMs > 0L && wallNow > prevChronoWallMs)
                    ? (prevChronoWallMs + Math.round((wallNow - prevChronoWallMs) * f130)) : wallNow;
            d60130EndM = d130;
            curImuSlope60130 = computeImuSplitSlope(true, imuFracValid ? f130 : 1.0);
            curSlope60130 = computeSplitSlope(true, d130, wallNow, imuFracValid ? f130 : 1.0);
        }
        if (!dragDegraded && cross0Ms > 0L && t18TrapStartMs == 0L && pullDistM >= EIGHTH_TRAP_START_M) {
            t18TrapStartMs = interpolateDistanceTimeQuadratic(distStartMs, now, prevDistM, pullDistM, distStartV, spd, EIGHTH_TRAP_START_M);
        }
        if (!dragDegraded && cross0Ms > 0L && curT18 == 0.0 && pullDistM >= EIGHTH_MILE_M) {
            long t18 = interpolateDistanceTimeQuadratic(distStartMs, now, prevDistM, pullDistM, distStartV, spd, EIGHTH_MILE_M);
            double f18 = (now > prevChronoMs) ? ((double) (t18 - prevChronoMs) / (double) (now - prevChronoMs)) : 1.0;
            curT18 = Math.max(0.01, (t18 - cross0Ms) * 0.001);
            t18CrossMs = t18;
            t18CrossWallMs = (prevChronoWallMs > 0L && wallNow > prevChronoWallMs)
                    ? (prevChronoWallMs + Math.round((wallNow - prevChronoWallMs) * f18)) : wallNow;
            if (t18TrapStartMs > 0L && t18 > t18TrapStartMs) {
                curTrap18 = (TRAP_ZONE_M / ((t18 - t18TrapStartMs) * 0.001)) / MPS_PER_MPH;
            } else {
                curTrap18 = interpolateTrapSpeed(prevDistM, pullDistM, distStartV, spd, EIGHTH_MILE_M);
            }
            curImuSlope18 = computeImuSplitSlope(false, imuFracValid ? f18 : 1.0);
            curSlope18 = computeSplitSlope(false, EIGHTH_MILE_M, wallNow, imuFracValid ? f18 : 1.0);
        }
        if (!dragDegraded && cross0Ms > 0L && t14TrapStartMs == 0L && pullDistM >= QUARTER_TRAP_START_M) {
            t14TrapStartMs = interpolateDistanceTimeQuadratic(distStartMs, now, prevDistM, pullDistM, distStartV, spd, QUARTER_TRAP_START_M);
        }
        if (!dragDegraded && cross0Ms > 0L && curT14 == 0.0 && pullDistM >= QUARTER_MILE_M) {
            long t14 = interpolateDistanceTimeQuadratic(distStartMs, now, prevDistM, pullDistM, distStartV, spd, QUARTER_MILE_M);
            double f14 = (now > prevChronoMs) ? ((double) (t14 - prevChronoMs) / (double) (now - prevChronoMs)) : 1.0;
            curT14 = Math.max(0.01, (t14 - cross0Ms) * 0.001);
            t14CrossMs = t14;
            t14CrossWallMs = (prevChronoWallMs > 0L && wallNow > prevChronoWallMs)
                    ? (prevChronoWallMs + Math.round((wallNow - prevChronoWallMs) * f14)) : wallNow;
            if (t14TrapStartMs > 0L && t14 > t14TrapStartMs) {
                curTrap14 = (TRAP_ZONE_M / ((t14 - t14TrapStartMs) * 0.001)) / MPS_PER_MPH;
            } else {
                curTrap14 = interpolateTrapSpeed(prevDistM, pullDistM, distStartV, spd, QUARTER_MILE_M);
            }
            curImuSlope14 = computeImuSplitSlope(false, imuFracValid ? f14 : 1.0);
            curSlope14 = computeSplitSlope(false, QUARTER_MILE_M, wallNow, imuFracValid ? f14 : 1.0);
        }

        prevChronoMs = now;
        prevChronoWallMs = wallNow;
        prevChronoSpeedMph = spd;
    }

    private void finalizeDragRun(long wallNow) {
        finalizeDragRun(wallNow, "end");
    }

    private void finalizeDragRun(long wallNow, String abortWhy) {
        boolean hasAny = (curT60ft > 0.0 || curT060 > 0.0 || curT0100 > 0.0
                || curT60130 > 0.0 || curT18 > 0.0 || curT14 > 0.0);
        boolean qualified = !dragRunWasStanding || dragRunPeakPedalPct >= DRAG_QUALIFY_PEAK_PEDAL_PCT;
        if (hasAny && qualified) {
            boolean hadLiveGps = "GPS".equals(curSlopeSrc);
            boolean had0Gps = hadLiveGps && !Double.isNaN(start0GpsAltM);
            boolean had60Gps = hadLiveGps && !Double.isNaN(start60GpsAltM);
            curSlopeSrc = "";
            curSlope60ft = Double.NaN;
            if (curT060 > 0.0) {
                curSlope060 = finalizeOneSplitSlope(false, t060CrossMs, t060CrossWallMs, d060M, curImuSlope060, curSlope060, had0Gps);
            }
            if (curT0100 > 0.0) {
                curSlope0100 = finalizeOneSplitSlope(false, t0100CrossMs, t0100CrossWallMs, d0100M, curImuSlope0100, curSlope0100, had0Gps);
            }
            if (curT60130 > 0.0) {
                curSlope60130 = finalizeOneSplitSlope(true, t60130CrossMs, t60130CrossWallMs, d60130EndM, curImuSlope60130, curSlope60130, had60Gps);
            }
            if (curT18 > 0.0) {
                curSlope18 = finalizeOneSplitSlope(false, t18CrossMs, t18CrossWallMs, EIGHTH_MILE_M, curImuSlope18, curSlope18, had0Gps);
            }
            if (curT14 > 0.0) {
                curSlope14 = finalizeOneSplitSlope(false, t14CrossMs, t14CrossWallMs, QUARTER_MILE_M, curImuSlope14, curSlope14, had0Gps);
            }
            DynoRun cr = new DynoRun();
            cr.t60ft = curT60ft;
            cr.t060 = curT060; cr.t0100 = curT0100; cr.t60130 = curT60130;
            cr.t18 = curT18; cr.trap18 = curTrap18;
            cr.t14 = curT14; cr.trap14 = curTrap14;
            cr.maxMph = curPullMaxMph;
            cr.slope60ft = curSlope60ft;
            cr.slope060 = curSlope060;
            cr.slope0100 = curSlope0100;
            cr.slope60130 = curSlope60130;
            cr.slope18 = curSlope18;
            cr.slope14 = curSlope14;
            cr.dragSlopePct = selectPrimaryDragSlope(curSlope60ft, curSlope060, curSlope0100, curSlope60130, curSlope18, curSlope14);
            cr.dragSlopeSrc = curSlopeSrc;
            cr.usedGps = pullUsesGps;
            cr.dragDegraded = dragDegraded;
            chronoSel = cr;
            if (lastFinalizedDynoRun != null && Math.abs(wallNow - lastFinalizedDynoWallMs) <= 2000L) {
                lastFinalizedDynoRun.slope60ft = cr.slope60ft;
                lastFinalizedDynoRun.slope060 = cr.slope060;
                lastFinalizedDynoRun.slope0100 = cr.slope0100;
                lastFinalizedDynoRun.slope60130 = cr.slope60130;
                lastFinalizedDynoRun.slope18 = cr.slope18;
                lastFinalizedDynoRun.slope14 = cr.slope14;
                lastFinalizedDynoRun.dragSlopePct = cr.dragSlopePct;
                lastFinalizedDynoRun.dragSlopeSrc = cr.dragSlopeSrc;
            }
            lastFinalizedDynoRun = null;
            if (!dragDegraded && curPullMaxMph > bestMaxMph) bestMaxMph = curPullMaxMph;
            if (!dragDegraded) {
                double slopeFor60ft = !Double.isNaN(curSlope060) ? curSlope060
                        : (!Double.isNaN(curSlope0100) ? curSlope0100
                        : (!Double.isNaN(curSlope18) ? curSlope18 : curSlope14));
                if (slopeAllowsBest(slopeFor60ft) && curT60ft > 0.0 && (best60ft == 0.0 || curT60ft < best60ft)) best60ft = curT60ft;
                if (slopeAllowsBest(curSlope060) && curT060 > 0.0 && (best060 == 0.0 || curT060 < best060)) best060 = curT060;
                if (slopeAllowsBest(curSlope0100) && curT0100 > 0.0 && (best0100 == 0.0 || curT0100 < best0100)) best0100 = curT0100;
                if (slopeAllowsBest(curSlope60130) && curT60130 > 0.0 && (best60130 == 0.0 || curT60130 < best60130)) best60130 = curT60130;
                if (slopeAllowsBest(curSlope18)) {
                    if (curT18 > 0.0 && (best18 == 0.0 || curT18 < best18)) best18 = curT18;
                    if (curTrap18 > bestTrap18) bestTrap18 = curTrap18;
                }
                if (slopeAllowsBest(curSlope14)) {
                    if (curT14 > 0.0 && (best14 == 0.0 || curT14 < best14)) best14 = curT14;
                    if (curTrap14 > bestTrap14) bestTrap14 = curTrap14;
                }
            }
            StringBuffer sb = new StringBuffer("Drag:");
            if (curT14 > 0.0) {
                sb.append(" 1/4 ").append(format2(curT14)).append("s @").append(format1(curTrap14));
            } else if (curT060 > 0.0) {
                if (curT60ft > 0.0) sb.append(" 60ft ").append(format2(curT60ft)).append("s |");
                sb.append(" 0-60 ").append(format2(curT060)).append('s');
            } else if (curT60130 > 0.0) {
                sb.append(" 60-130 ").append(format2(curT60130)).append('s');
            } else if (curT60ft > 0.0) {
                sb.append(" 60ft ").append(format2(curT60ft)).append('s');
            }
            if (dragDegraded) sb.append(" (DEG)");
            lastCompletedDragSummary = sb.toString();
            dragCompletedSeq++;
            diagDrag("DRAG_DONE src=" + (pullUsesGps ? "GPS" : "ECU")
                    + " deg=" + (dragDegraded ? "1" : "0")
                    + " 60ft=" + format2(curT60ft)
                    + " 060=" + format2(curT060)
                    + " 18=" + format2(curT18)
                    + " 14=" + format2(curT14)
                    + " max=" + format1(curPullMaxMph));
        } else {
            String whyTag = (abortWhy != null && abortWhy.length() > 0) ? abortWhy : "nosplit";
            if (hasAny && !qualified) whyTag = whyTag + "/unqual";
            diagDrag("DRAG_ABORT src=" + (pullUsesGps ? "GPS" : "ECU")
                    + " st=" + dragState
                    + " why=" + whyTag
                    + " deg=" + (dragDegraded ? "1" : "0")
                    + " max=" + format1(curPullMaxMph)
                    + " peakPed=" + (int) Math.round(dragRunPeakPedalPct)
                    + " gpsAge=" + (lastGpsAtMs > 0L ? String.valueOf(wallNow - lastGpsAtMs) : "-1") + "ms");
            clearCurrentDragRunFields();
        }
        dragState = DRAG_IDLE;
        dragUiState = DRAG_IDLE;
        waitingForLaunch = false;
        pullUsesGps = false;
        ecuBrakeHoldZero = false;
        dragRunWasStanding = false;
        dragRunPeakPedalPct = 0.0;
        dragLowPedalSinceMs = 0L;
        dragSoftPedalSinceMs = 0L;
        dragMovingBrakeSinceMs = 0L;
        dragSoftLaunchAccelSeen = false;
        dragRunStartWallMs = 0L;
        gpsAltStatSum = 0.0;
        gpsAltStatCnt = 0;
    }

    private static String format2(double v) {
        long t = Math.round(v * 100.0);
        long whole = t / 100L;
        long frac = Math.abs(t % 100L);
        return whole + "." + (frac < 10L ? "0" : "") + frac;
    }

    private static String format1(double v) {
        long t = Math.round(v * 10.0);
        long whole = t / 10L;
        long frac = Math.abs(t % 10L);
        return whole + "." + frac;
    }

    private static double interpolateFraction(double v0, double v1, double target) {
        if (Double.isNaN(v0) || v1 <= v0 || v0 >= target) return 1.0;
        double frac = (target - v0) / (v1 - v0);
        if (frac < 0.0) return 0.0;
        if (frac > 1.0) return 1.0;
        return frac;
    }

    private static long interpolateDistanceTimeQuadratic(long t0, long t1, double d0, double d1,
                                                         double v0Mph, double v1Mph, double targetDist) {
        if (t1 <= t0 || d1 <= d0 || d0 >= targetDist) return t1;
        double dt = (t1 - t0) * 0.001;
        double rem = targetDist - d0;
        double v0 = (!Double.isNaN(v0Mph) && v0Mph >= 0.0) ? (v0Mph * MPS_PER_MPH) : 0.0;
        double v1 = (!Double.isNaN(v1Mph) && v1Mph >= 0.0) ? (v1Mph * MPS_PER_MPH) : v0;
        double a = (v1 - v0) / dt;
        double frac;
        if (Math.abs(a) > 1e-5) {
            double disc = v0 * v0 + 2.0 * a * rem;
            if (disc < 0.0) disc = 0.0;
            frac = ((-v0 + Math.sqrt(disc)) / a) / dt;
        } else {
            frac = rem / (d1 - d0);
        }
        if (frac < 0.0) frac = 0.0;
        else if (frac > 1.0) frac = 1.0;
        return t0 + Math.round((t1 - t0) * frac);
    }

    private static long interpolateThresholdTime(long t0, long t1, double v0, double v1, double target) {
        if (t1 <= t0 || Double.isNaN(v0) || v1 <= v0 || v0 >= target) return t1;
        double frac = (target - v0) / (v1 - v0);
        if (frac < 0.0) frac = 0.0;
        else if (frac > 1.0) frac = 1.0;
        return t0 + Math.round((t1 - t0) * frac);
    }

    private static long interpolateDistanceTime(long t0, long t1, double d0, double d1, double targetDist) {
        if (t1 <= t0 || d1 <= d0 || d0 >= targetDist) return t1;
        double frac = (targetDist - d0) / (d1 - d0);
        if (frac < 0.0) frac = 0.0;
        else if (frac > 1.0) frac = 1.0;
        return t0 + Math.round((t1 - t0) * frac);
    }

    private static double interpolateTrapSpeed(double d0, double d1, double v0, double v1, double targetDist) {
        if (Double.isNaN(v0) || d1 <= d0 || d0 >= targetDist) return v1;
        double frac = (targetDist - d0) / (d1 - d0);
        if (frac < 0.0) frac = 0.0;
        else if (frac > 1.0) frac = 1.0;
        return v0 + (v1 - v0) * frac;
    }

    private void recordDynoSample(long tsMs, double rpm, double speedMps, double accelImu,
                                  double slipKmh, double boostPsi, double iatF) {
        ensureDynoBuffers();
        if (dySampleCount > 0 && tsMs < dyTimeMs[dySampleCount - 1]) {
            return;
        }
        int idx;
        if (dySampleCount > 0 && tsMs == dyTimeMs[dySampleCount - 1]) {
            idx = dySampleCount - 1;
        } else if (dySampleCount < MAX_DYNO_SAMPLES) {
            idx = dySampleCount++;
        } else {
            return;
        }
        dyTimeMs[idx] = tsMs;
        dyRpm[idx] = (float) rpm;
        dySpeedMps[idx] = (float) speedMps;
        dyAccelImu[idx] = (float) accelImu;
        dySlipKmh[idx] = (float) slipKmh;
        dyBoostPsi[idx] = (float) boostPsi;
        dyIatF[idx] = (float) iatF;
    }

    private void finalizePull(long completedWallMs) {
        if (pullStartWallMs > 0L && (completedWallMs - pullStartWallMs) >= POST_PULL_MIN_MS) {
            pullSummarySeq++;
            latestPullSummary.seq = pullSummarySeq;
            latestPullSummary.completedAtMs = completedWallMs;
            latestPullSummary.durationSec = (completedWallMs - pullStartWallMs) / 1000.0;
            latestPullSummary.startRpm = pullStartRpm;
            latestPullSummary.maxRpm = pullMaxRpm;
            latestPullSummary.endRpm = pullEndRpm;
            latestPullSummary.peakBoostPsi = pullPeakBoostPsi;
            latestPullSummary.worstKnockDeg = pullWorstKnkDeg;
            latestPullSummary.worstKnockCyl = pullWorstKnkCyl;
            latestPullSummary.avgKnockDeg = pullAvgKnkDeg;
            latestPullSummary.minLambda = pullLamMin;
            latestPullSummary.maxLambda = pullLamMax;
            latestPullSummary.minLpfpBar = pullLpfMin;
            latestPullSummary.minHpfpMpa = pullHpfMin;
            latestPullSummary.iatStartF = pullIatStartF;
            latestPullSummary.iatEndF = pullIatEndF;
            latestPullSummary.peakHp = 0.0;
            latestPullSummary.peakTq = 0.0;
            latestPullSummary.maxMph = pullSummaryMaxMph;
            latestPullSummary.t060 = chronoCaptureEnabled ? curT060 : 0.0;
            latestPullSummary.t60130 = chronoCaptureEnabled ? curT60130 : 0.0;
        }
        pullStartWallMs = 0L;
        if (dynoCaptureEnabled && dySampleCount >= 12) {
            int n = dySampleCount;
            int minR = 99999, maxR = 0;
            double maxB = -99.0, sumIat = 0.0;
            for (int i = 0; i < n; i++) {
                int r = (int) dyRpm[i];
                if (r < minR) minR = r;
                if (r > maxR) maxR = r;
                if (dyBoostPsi[i] > maxB) maxB = dyBoostPsi[i];
                sumIat += dyIatF[i];
            }
            if (minR < 4000 && maxR > 6000) {
                double avgFuelL = (dyFuelCnt > 0) ? (dyFuelSumL / dyFuelCnt) : Double.NaN;
                double avgEth = (dyEthCnt > 0) ? (dyEthSum / dyEthCnt) : Double.NaN;
                double massKg = computeTotalWeightKg(fullTotalWeightLb, avgFuelL, avgEth);
                double massLb = massKg / KG_PER_LB;
                double baroHpa = (dyBaroCnt > 0) ? (dyBaroSumHpa / dyBaroCnt) : 1013.25;
                double oatC = (dyOatCnt > 0) ? (dyOatSumC / dyOatCnt) : 20.0;
                double rho = (baroHpa * 100.0) / (GAS_CONST_AIR * (oatC + 273.15));

                final int BIN_STEP = 125;
                final int BIN_COUNT = 45;
                int[] cnts = new int[BIN_COUNT];
                double[] whpSums = new double[BIN_COUNT];
                double gradeSum = 0.0;
                int gradeCnt = 0;

                long t0Ms = dyTimeMs[0];
                long t1Ms = dyTimeMs[n - 1];
                double totalDur = (t1Ms - t0Ms) * 0.001;
                boolean trimEdges = (totalDur >= 1.0);
                int lo = 0;
                int hi = 0;
                int aLo = 0;
                int aHi = 0;
                for (int i = 0; i < n; i++) {
                    long tiMs = dyTimeMs[i];
                    while (lo < n && (tiMs - dyTimeMs[lo]) > 250L) lo++;
                    while (hi + 1 < n && (dyTimeMs[hi + 1] - tiMs) <= 250L) hi++;
                    long aTargetMs = tiMs - 75L;
                    while (aLo < n && (aTargetMs - dyTimeMs[aLo]) > 250L) aLo++;
                    while (aHi + 1 < n && (dyTimeMs[aHi + 1] - aTargetMs) <= 250L) aHi++;
                    if (trimEdges) {
                        if ((tiMs - t0Ms) < 150L || (t1Ms - tiMs) < 50L) continue;
                    }
                    double slip = dySlipKmh[i];
                    if (!Double.isNaN(slip) && Math.abs(slip) > 2.5) continue;
                    double v = dySpeedMps[i];
                    if (v < 5.0) continue;
                    int winCount = hi - lo + 1;
                    if (winCount < 3) continue;
                    double winSpanSec = (dyTimeMs[hi] - dyTimeMs[lo]) * 0.001;
                    if (winSpanSec < 0.10 || winSpanSec > 0.60) continue;
                    int aCnt = aHi - aLo + 1;
                    if (aCnt < 1) continue;

                    double sumT = 0.0, sumV = 0.0;
                    for (int j = lo; j <= hi; j++) {
                        sumT += (dyTimeMs[j] - tiMs) * 0.001;
                        sumV += dySpeedMps[j];
                    }
                    double sumA = 0.0;
                    for (int j = aLo; j <= aHi; j++) {
                        sumA += dyAccelImu[j];
                    }
                    double mt = sumT / winCount;
                    double mv = sumV / winCount;
                    double num = 0.0, den = 0.0;
                    for (int j = lo; j <= hi; j++) {
                        double dt = ((dyTimeMs[j] - tiMs) * 0.001) - mt;
                        num += dt * (dySpeedMps[j] - mv);
                        den += dt * dt;
                    }
                    if (den < 1e-6) continue;
                    double aWhl = num / den;
                    double aImu = sumA / aCnt;
                    if (aImu < -2.0 || aImu > 15.0 || aWhl < -3.0 || aWhl > 15.0) continue;

                    double aGrade = aImu - (1.0 + PITCH_SQUAT_K) * aWhl;
                    double fInert = massKg * (ROT_INERTIA_G3 * aWhl + aGrade);
                    double fAero = 0.5 * rho * AERO_CDA_M2 * v * v;
                    double fRoll = ROLL_CRR * massKg * GRAVITY_MPS2;
                    double whp = ((fInert + fAero + fRoll) * v) / WATTS_PER_HP;
                    if (whp < 20.0 || whp > 1500.0) continue;

                    int b = ((int) dyRpm[i] - 2000) / BIN_STEP;
                    if (b >= 0 && b < BIN_COUNT) {
                        cnts[b]++;
                        whpSums[b] += whp;
                        gradeSum += (aGrade / GRAVITY_MPS2) * 100.0;
                        gradeCnt++;
                    }
                }

                int firstBin = -1, lastBin = -1;
                for (int b = 0; b < BIN_COUNT; b++) {
                    if (cnts[b] > 0) {
                        if (firstBin < 0) firstBin = b;
                        lastBin = b;
                    }
                }
                if (firstBin >= 0 && lastBin - firstBin >= 2) {
                    int span = lastBin - firstBin + 1;
                    double[] rawWhp = new double[span];
                    boolean[] valid = new boolean[span];
                    for (int k = 0; k < span; k++) {
                        int b = firstBin + k;
                        if (cnts[b] > 0) {
                            rawWhp[k] = whpSums[b] / cnts[b];
                            valid[k] = true;
                        }
                    }
                    // Linearly fill any empty interior 125-RPM buckets
                    for (int k = 0; k < span; k++) {
                        if (valid[k]) continue;
                        int prev = k - 1;
                        while (prev >= 0 && !valid[prev]) prev--;
                        int next = k + 1;
                        while (next < span && !valid[next]) next++;
                        if (prev >= 0 && next < span) {
                            double t = (double) (k - prev) / (double) (next - prev);
                            rawWhp[k] = rawWhp[prev] + (rawWhp[next] - rawWhp[prev]) * t;
                        } else if (prev >= 0) {
                            rawWhp[k] = rawWhp[prev];
                        } else if (next < span) {
                            rawWhp[k] = rawWhp[next];
                        }
                    }
                    // 5-point Savitzky-Golay quadratic smooth (degree-2/3 interior, degree-2 endpoints) preserves peaks cleanly
                    double[] smWhp = new double[span];
                    if (span >= 5) {
                        smWhp[0] = (31.0 * rawWhp[0] + 9.0 * rawWhp[1] - 3.0 * rawWhp[2] - 5.0 * rawWhp[3] + 3.0 * rawWhp[4]) / 35.0;
                        smWhp[1] = (9.0 * rawWhp[0] + 13.0 * rawWhp[1] + 12.0 * rawWhp[2] + 6.0 * rawWhp[3] - 5.0 * rawWhp[4]) / 35.0;
                        for (int k = 2; k < span - 2; k++) {
                            smWhp[k] = (-3.0 * rawWhp[k - 2] + 12.0 * rawWhp[k - 1] + 17.0 * rawWhp[k] + 12.0 * rawWhp[k + 1] - 3.0 * rawWhp[k + 2]) / 35.0;
                        }
                        smWhp[span - 2] = (-5.0 * rawWhp[span - 5] + 6.0 * rawWhp[span - 4] + 12.0 * rawWhp[span - 3] + 13.0 * rawWhp[span - 2] + 9.0 * rawWhp[span - 1]) / 35.0;
                        smWhp[span - 1] = (3.0 * rawWhp[span - 5] - 5.0 * rawWhp[span - 4] - 3.0 * rawWhp[span - 3] + 9.0 * rawWhp[span - 2] + 31.0 * rawWhp[span - 1]) / 35.0;
                    } else {
                        smWhp[0] = 0.75 * rawWhp[0] + 0.25 * rawWhp[1];
                        smWhp[span - 1] = 0.25 * rawWhp[span - 2] + 0.75 * rawWhp[span - 1];
                        for (int k = 1; k < span - 1; k++) {
                            smWhp[k] = 0.25 * rawWhp[k - 1] + 0.50 * rawWhp[k] + 0.25 * rawWhp[k + 1];
                        }
                    }

                    DynoRun run = new DynoRun();
                    run.id = nextRunId++;
                    run.gear = 3;
                    run.minRpm = minR;
                    run.maxRpm = maxR;
                    run.fullRange = (maxR >= 6200) && ((maxR - minR) >= 3000);
                    run.weightLb = massLb;
                    run.fuelLevelL = avgFuelL;
                    run.avgGradePct = (gradeCnt > 0) ? (gradeSum / gradeCnt) : 0.0;
                    run.maxBoostPsi = maxB;
                    run.iatF = sumIat / n;
                    run.maxMph = (chronoCaptureEnabled && curPullMaxMph > pullSummaryMaxMph) ? curPullMaxMph : pullSummaryMaxMph;
                    if (chronoCaptureEnabled) {
                        run.t60ft = curT60ft;
                        run.t060 = curT060;
                        run.t0100 = curT0100;
                        run.t60130 = curT60130;
                        run.t18 = curT18;
                        run.t14 = curT14;
                        run.trap18 = curTrap18;
                        run.trap14 = curTrap14;
                        run.slope60ft = curSlope60ft;
                        run.slope060 = curSlope060;
                        run.slope0100 = curSlope0100;
                        run.slope60130 = curSlope60130;
                        run.slope18 = curSlope18;
                        run.slope14 = curSlope14;
                        run.dragSlopePct = selectPrimaryDragSlope(curSlope60ft, curSlope060, curSlope0100, curSlope60130, curSlope18, curSlope14);
                        run.dragSlopeSrc = curSlopeSrc;
                        run.usedGps = pullUsesGps;
                        run.dragDegraded = dragDegraded;
                    }
                    run.binRpm = new int[span];
                    run.binHp = new double[span];
                    run.binTq = new double[span];

                    for (int k = 0; k < span; k++) {
                        int rpmMid = 2000 + ((firstBin + k) * BIN_STEP) + 62;
                        double h = (smWhp[k] > 0.0) ? smWhp[k] : 0.0;
                        // Strictly derive TQ from smoothed WHP so curves always cross at exactly 5252 RPM
                        double q = (h * 5252.0) / rpmMid;
                        run.binRpm[k] = rpmMid;
                        run.binHp[k] = h;
                        run.binTq[k] = q;
                        if (h > run.peakHp) { run.peakHp = h; run.peakHpRpm = rpmMid; }
                        if (q > run.peakTq) { run.peakTq = q; run.peakTqRpm = rpmMid; }
                    }

                    runs.insertElementAt(run, 0);
                    if (chronoCaptureEnabled) {
                        lastFinalizedDynoRun = run;
                        lastFinalizedDynoWallMs = completedWallMs;
                    }
                    // Oldest-first eviction when stored count exceeds MAX_RUNS
                    while (runs.size() > MAX_RUNS) {
                        runs.removeElementAt(runs.size() - 1);
                    }
                }
            }
        }
        resetDynoBuffers();
    }

    public synchronized DynoRun getChronoCurrent() {
        return chronoSel;
    }

    public synchronized DynoRun copyChronoDisplayInto(DynoRun out) {
        if (out != null && dragState == DRAG_RUNNING
                && (!dragRunWasStanding || dragRunPeakPedalPct >= DRAG_QUALIFY_PEAK_PEDAL_PCT)
                && (curT60ft > 0.0 || curT060 > 0.0 || curT0100 > 0.0 || curT60130 > 0.0 || curT18 > 0.0 || curT14 > 0.0)) {
            out.t60ft = curT60ft;
            out.t060 = curT060;
            out.t0100 = curT0100;
            out.t60130 = curT60130;
            out.t18 = curT18;
            out.trap18 = curTrap18;
            out.t14 = curT14;
            out.trap14 = curTrap14;
            out.maxMph = curPullMaxMph;
            out.slope60ft = curSlope60ft;
            out.slope060 = curSlope060;
            out.slope0100 = curSlope0100;
            out.slope60130 = curSlope60130;
            out.slope18 = curSlope18;
            out.slope14 = curSlope14;
            out.dragSlopePct = selectPrimaryDragSlope(curSlope60ft, curSlope060, curSlope0100, curSlope60130, curSlope18, curSlope14);
            out.dragSlopeSrc = curSlopeSrc;
            out.usedGps = pullUsesGps;
            out.dragDegraded = dragDegraded;
            return out;
        }
        return chronoSel;
    }

    public synchronized void resetPeaks() {
        peakBoostPsi = 0.0; peakHp = 0.0; peakTq = 0.0;
        maxTargetBoostPsi = 0.0; maxAchievedBoostPsi = 0.0; maxMph = 0.0;
        wotLamMin = 0.0; wotLamMax = 0.0;
        wotLpfMin = 0.0; wotLpfMax = 0.0;
        wotHpfMin = 0.0; wotHpfMax = 0.0;
        wotWgdMax = 0.0; wotKnkMax = 0.0; wotKnkAvgMax = 0.0;
        wotIgnMin = 0.0; wotIgnMax = 0.0; hasWotIgn = false;
        wotIatMaxF = Double.NaN;
        wotStftMax = 0.0; wotLoadMax = 0.0;
        maxOilTempF = Double.NaN; maxCoolantTempF = Double.NaN; maxGboxTempF = Double.NaN;
        minBattV = Double.NaN; maxBattV = Double.NaN;
        pullStartWallMs = 0L;
        latestPullSummary.seq = 0;
        latestPullSummary.completedAtMs = 0L;
        chronoSel = null;
        best60ft = 0.0; best060 = 0.0; best0100 = 0.0; best60130 = 0.0; best18 = 0.0; bestTrap18 = 0.0;
        best14 = 0.0; bestTrap14 = 0.0; bestMaxMph = 0.0;
        for (int i = 0; i < 8; i++) cylPeakKnock[i] = 0.0;
        runs.removeAllElements();
    }

    public synchronized void clearRuns() { runs.removeAllElements(); }

    public synchronized void deleteRun(int idx) {
        if (idx >= 0 && idx < runs.size()) runs.removeElementAt(idx);
    }

    public synchronized DynoRun[] getRuns() {
        DynoRun[] out = new DynoRun[runs.size()];
        runs.copyInto(out);
        return out;
    }

    public synchronized int getRunCount() {
        return runs.size();
    }

    public synchronized int getLatestRunId() {
        return runs.size() > 0 ? ((DynoRun) runs.elementAt(0)).id : 0;
    }

    /** Highest-gear full-range pull default selection (reverts to newest if none qualify). */
    public synchronized int pickDefaultRunIndex() {
        int bestIdx = -1;
        int bestGear = -1;
        for (int i = 0; i < runs.size(); i++) {
            DynoRun r = (DynoRun) runs.elementAt(i);
            if (!r.fullRange) continue;
            if (r.gear > bestGear) {
                bestGear = r.gear;
                bestIdx = i;
            }
        }
        return bestIdx >= 0 ? bestIdx : 0;
    }

    public synchronized double getBest60ft() {
        return best60ft;
    }

    public synchronized double getBest060() {
        return best060;
    }

    public synchronized double getBest0100() {
        return best0100;
    }

    public synchronized double getBest60130() {
        return best60130;
    }

    public synchronized double getBest18() {
        return best18;
    }

    public synchronized double getBest14() {
        return best14;
    }

    public synchronized double getOverallMaxMph() {
        return Math.max(maxMph, bestMaxMph);
    }

    public synchronized double getBestTrap18() {
        return bestTrap18;
    }

    public synchronized double getBestTrap14() {
        return bestTrap14;
    }

    public synchronized double getPeakBoostPsi() { return peakBoostPsi; }
    public synchronized double getPeakHp() { return peakHp; }
    public synchronized double getPeakTq() { return peakTq; }
    public synchronized double getMaxTargetBoostPsi() { return maxTargetBoostPsi; }
    public synchronized double getMaxAchievedBoostPsi() { return maxAchievedBoostPsi; }
    public synchronized double getWotLamMin() { return wotLamMin; }
    public synchronized double getWotLamMax() { return wotLamMax; }
    public synchronized double getWotLpfMin() { return wotLpfMin; }
    public synchronized double getWotLpfMax() { return wotLpfMax; }
    public synchronized double getWotHpfMin() { return wotHpfMin; }
    public synchronized double getWotHpfMax() { return wotHpfMax; }
    public synchronized double getWotWgdMax() { return wotWgdMax; }
    public synchronized double getWotKnkMax() { return wotKnkMax; }
    public synchronized double getWotKnkAvgMax() { return wotKnkAvgMax; }
    public synchronized boolean hasWotIgn() { return hasWotIgn; }
    public synchronized double getWotIgnMin() { return wotIgnMin; }
    public synchronized double getWotIgnMax() { return wotIgnMax; }
    public synchronized double getWotIatMaxF() { return wotIatMaxF; }
    public synchronized double getWotStftMax() { return wotStftMax; }
    public synchronized double getWotLoadMax() { return wotLoadMax; }
    public synchronized double getMaxOilTempF() { return maxOilTempF; }
    public synchronized double getMaxCoolantTempF() { return maxCoolantTempF; }
    public synchronized double getMaxGboxTempF() { return maxGboxTempF; }
    public synchronized double getMinBattV() { return minBattV; }
    public synchronized double getMaxBattV() { return maxBattV; }
    public synchronized boolean isWotActive() { return wotActive; }
    public synchronized int getLatestPullSummarySeq() { return pullSummarySeq; }

    public synchronized boolean copyLatestPullSummary(PullSummary out) {
        if (out == null || latestPullSummary.seq <= 0) return false;
        out.seq = latestPullSummary.seq;
        out.completedAtMs = latestPullSummary.completedAtMs;
        out.durationSec = latestPullSummary.durationSec;
        out.startRpm = latestPullSummary.startRpm;
        out.maxRpm = latestPullSummary.maxRpm;
        out.endRpm = latestPullSummary.endRpm;
        out.peakBoostPsi = latestPullSummary.peakBoostPsi;
        out.worstKnockDeg = latestPullSummary.worstKnockDeg;
        out.worstKnockCyl = latestPullSummary.worstKnockCyl;
        out.avgKnockDeg = latestPullSummary.avgKnockDeg;
        out.minLambda = latestPullSummary.minLambda;
        out.maxLambda = latestPullSummary.maxLambda;
        out.minLpfpBar = latestPullSummary.minLpfpBar;
        out.minHpfpMpa = latestPullSummary.minHpfpMpa;
        out.iatStartF = latestPullSummary.iatStartF;
        out.iatEndF = latestPullSummary.iatEndF;
        out.peakHp = latestPullSummary.peakHp;
        out.peakTq = latestPullSummary.peakTq;
        out.maxMph = latestPullSummary.maxMph;
        out.t060 = latestPullSummary.t060;
        out.t60130 = latestPullSummary.t60130;
        return true;
    }

    private static double validOrZero(double v) { return Double.isNaN(v) ? 0.0 : v; }

    private static boolean isInternalToolsPath(File f) {
        if (f == null) return true;
        String p = f.getPath().replace('\\', '/');
        return p.startsWith("/mnt/mediadisk") || p.startsWith("/mnt/efs-persist");
    }

    private File resolveToolSubDir(String subName) {
        File base = toolsStorageBaseDir;
        if (base == null || !Ds1Logger.isAllowedSdWritePath(base.getPath())) return null;
        File sub = new File(base, subName);
        if (!sub.exists()) {
            try { sub.mkdirs(); } catch (Throwable ignored) {}
        }
        if (sub.isDirectory()) return sub;
        long fb = Ds1Logger.queryFreeBytes(base);
        if (fb >= 0L && fb < 65536L) {
            lastSaveError = "SD card full (" + (fb / 1024L) + " KB free)";
        } else {
            lastSaveError = "Cannot create " + subName + " on SD";
        }
        return null;
    }

    private File[] resolveAllReadableSubDirs(String subName) {
        Vector candidateRoots = new Vector();
        File base = toolsStorageBaseDir;
        if (base != null && !isInternalToolsPath(base)) candidateRoots.addElement(base);
        File[] extra = readableToolsRoots;
        if (extra != null) {
            for (int i = 0; i < extra.length; i++) {
                if (extra[i] != null && !isInternalToolsPath(extra[i])) {
                    candidateRoots.addElement(extra[i]);
                }
            }
        }
        Vector out = new Vector();
        Vector seenCanon = new Vector();
        for (int i = 0; i < candidateRoots.size(); i++) {
            File root = (File) candidateRoots.elementAt(i);
            if (!root.isDirectory()) continue;
            if (addSubDirUnique(out, seenCanon, new File(root, subName))) {
                continue;
            }
            String[] names = root.list();
            if (names != null) {
                for (int j = 0; j < names.length; j++) {
                    if (names[j] != null && names[j].equalsIgnoreCase(subName)) {
                        addSubDirUnique(out, seenCanon, new File(root, names[j]));
                    }
                }
            }
        }
        File[] res = new File[out.size()];
        out.copyInto(res);
        return res;
    }

    private static boolean addSubDirUnique(Vector out, Vector seenCanon, File sub) {
        if (sub == null || isInternalToolsPath(sub) || !sub.isDirectory()) return false;
        String canon;
        try { canon = sub.getCanonicalPath(); } catch (Throwable ignored) { canon = sub.getAbsolutePath(); }
        String canonKey = canon.toLowerCase();
        if (!seenCanon.contains(canonKey)) {
            seenCanon.addElement(canonKey);
            out.addElement(sub);
        }
        return true;
    }

    private static File[] listSortedByExt(File dir, String ext) {
        if (dir == null || !dir.isDirectory()) return new File[0];
        return listSortedByExt(new File[] { dir }, ext);
    }

    private static File[] listSortedByExt(File[] dirs, String ext) {
        if (dirs == null || dirs.length == 0 || ext == null) return new File[0];
        String lowExt = ext.toLowerCase();
        Vector list = new Vector();
        Vector seenNames = new Vector();
        for (int d = 0; d < dirs.length; d++) {
            File dir = dirs[d];
            if (dir == null || !dir.isDirectory()) continue;
            String[] names = dir.list();
            if (names == null) continue;
            for (int i = 0; i < names.length; i++) {
                String n = names[i];
                if (n == null || n.length() == 0 || n.startsWith("._")) continue;
                String baseNm = Ds1Logger.stripLeadingDot(n);
                String lowBase = baseNm.toLowerCase();
                if (lowBase.endsWith(".tmp") || !lowBase.endsWith(lowExt)) continue;
                if (seenNames.contains(baseNm)) continue;
                File f = new File(dir, n);
                if (f.isFile()) {
                    seenNames.addElement(baseNm);
                    list.addElement(f);
                }
            }
        }
        int count = list.size();
        File[] arr = new File[count];
        list.copyInto(arr);
        long[] mods = new long[count];
        for (int i = 0; i < count; i++) {
            mods[i] = arr[i].lastModified();
        }
        for (int i = 1; i < count; i++) {
            File key = arr[i];
            long keyMod = mods[i];
            String keyNm = Ds1Logger.stripLeadingDot(key.getName());
            int j = i - 1;
            while (j >= 0) {
                if (mods[j] > keyMod || (mods[j] == keyMod && Ds1Logger.stripLeadingDot(arr[j].getName()).compareTo(keyNm) >= 0)) break;
                arr[j + 1] = arr[j];
                mods[j + 1] = mods[j];
                j--;
            }
            arr[j + 1] = key;
            mods[j + 1] = keyMod;
        }
        return arr;
    }

    private static boolean deleteFileWithQnxRemount(File f) {
        if (f == null || !f.isFile()) return false;
        boolean ok = false;
        try { ok = f.delete(); } catch (Throwable ignored) {}
        if (!ok && new File("/bin/ksh").isFile()) {
            try {
                String rootPath = Ds1Logger.extractMountRoot(f.getParent());
                if (rootPath != null && Ds1Logger.tryRemountRw(rootPath)) {
                    ok = f.delete();
                }
            } catch (Throwable ignored) {}
        }
        return ok;
    }

    private static String twoDigits(int v) {
        return (v < 10) ? ("0" + v) : Integer.toString(v);
    }

    private static long resolvePersistEpochMs() {
        Calendar cal = Ds1Logger.readCurrentCalendar();
        if (cal != null && cal.get(Calendar.YEAR) >= 2020) {
            return cal.getTime().getTime();
        }
        return System.currentTimeMillis();
    }

    private static String buildToolFileStamp() {
        Calendar cal = Ds1Logger.readCurrentCalendar();
        if (cal.get(Calendar.YEAR) >= 2020) {
            return cal.get(Calendar.YEAR) + "-"
                    + twoDigits(cal.get(Calendar.MONTH) + 1) + "-"
                    + twoDigits(cal.get(Calendar.DAY_OF_MONTH)) + "_"
                    + twoDigits(cal.get(Calendar.HOUR_OF_DAY)) + "-"
                    + twoDigits(cal.get(Calendar.MINUTE)) + "-"
                    + twoDigits(cal.get(Calendar.SECOND));
        }
        return String.valueOf(System.currentTimeMillis());
    }

    private static void pruneToolFiles(File dir, String ext, String keepFileName) {
        File[] arr = listSortedByExt(dir, ext);
        int extra = arr.length - MAX_SAVED_TOOL_FILES;
        for (int i = arr.length - 1; i >= 0 && extra > 0; i--) {
            String nm = arr[i].getName();
            if (keepFileName != null && keepFileName.equals(nm)) continue;
            try {
                if (arr[i].delete()) extra--;
            } catch (Throwable ignored) {}
        }
    }

    private boolean writePropertiesFile(File dst, Properties p, String comment) {
        FileOutputStream out = null;
        File tmp = new File(dst.getPath() + ".tmp");
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            p.store(buf, comment);
            byte[] data = buf.toByteArray();
            long freeBytes = Ds1Logger.queryFreeBytes(dst.getParentFile());
            if (freeBytes >= 0L && freeBytes < (long) data.length + 16384L) {
                lastSaveError = "SD card full (" + (freeBytes / 1024L) + " KB free)";
                return false;
            }
            out = new FileOutputStream(tmp);
            out.write(data);
            out.flush();
            try { out.getFD().sync(); } catch (Throwable ignored) {}
            out.close();
            out = null;
            boolean ok = tmp.renameTo(dst);
            if (!ok) {
                if (dst.exists()) dst.delete();
                ok = tmp.renameTo(dst);
            }
            if (!ok) {
                lastSaveError = "Save failed: rename error";
            }
            return ok;
        } catch (Throwable t) {
            lastSaveError = Ds1Logger.formatWriteError("Save failed", t);
            return false;
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
            if (tmp.exists()) try { tmp.delete(); } catch (Throwable ignored) {}
        }
    }

    private static Properties readPropertiesFile(File src) {
        Properties p = new Properties();
        FileInputStream fis = null;
        java.io.BufferedInputStream in = null;
        try {
            fis = new FileInputStream(src);
            in = new java.io.BufferedInputStream(fis, 4096);
            p.load(in);
            return p;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            else if (fis != null) try { fis.close(); } catch (Throwable ignored) {}
        }
    }

    private static double parsePropDouble(Properties p, String k, double defVal) {
        String s = p.getProperty(k);
        if (s == null) return defVal;
        try { return Double.parseDouble(s.trim()); } catch (Throwable ignored) { return defVal; }
    }

    private static int parsePropInt(Properties p, String k, int defVal) {
        String s = p.getProperty(k);
        if (s == null) return defVal;
        try { return Integer.parseInt(s.trim()); } catch (Throwable ignored) { return defVal; }
    }

    private synchronized DynoRun snapshotDefaultDynoRunLocked() {
        DynoRun[] arr = getRuns();
        if (arr.length == 0) return null;
        DynoRun sel = arr[pickDefaultRunIndex()];
        if (sel == null || sel.binRpm == null || sel.binRpm.length < 2) return null;
        DynoRun copy = new DynoRun();
        copy.peakHp = sel.peakHp;
        copy.peakTq = sel.peakTq;
        copy.weightLb = sel.weightLb;
        copy.fuelLevelL = sel.fuelLevelL;
        copy.avgGradePct = sel.avgGradePct;
        copy.binRpm = new int[sel.binRpm.length];
        copy.binHp = new double[sel.binHp.length];
        copy.binTq = new double[sel.binTq.length];
        System.arraycopy(sel.binRpm, 0, copy.binRpm, 0, sel.binRpm.length);
        System.arraycopy(sel.binHp, 0, copy.binHp, 0, sel.binHp.length);
        System.arraycopy(sel.binTq, 0, copy.binTq, 0, sel.binTq.length);
        return copy;
    }

    public String saveCurrentDynoRun(String tuneName, int mapSlot, double daFt, double oatF) {
        lastSaveError = "";
        DynoRun sel = snapshotDefaultDynoRunLocked();
        if (sel == null) return null;
        File dir = resolveToolSubDir("dyno_runs");
        if (dir == null) return null;
        long now = resolvePersistEpochMs();
        String stamp = buildToolFileStamp();
        String name = "dyno_" + stamp + ".dyno";
        File dst = new File(dir, name);
        int seq = 1;
        while (dst.exists() && seq < 100) {
            name = "dyno_" + stamp + "_" + (seq++) + ".dyno";
            dst = new File(dir, name);
        }
        Properties p = new Properties();
        p.setProperty("date", String.valueOf(now));
        p.setProperty("tune", tuneName != null ? tuneName : "");
        p.setProperty("mapSlot", String.valueOf(mapSlot));
        p.setProperty("daFt", Double.isNaN(daFt) ? "" : String.valueOf(Math.round(daFt)));
        p.setProperty("oatF", Double.isNaN(oatF) ? "" : String.valueOf(Math.round(oatF)));
        p.setProperty("peakHp", String.valueOf(Math.round(sel.peakHp * 10.0) / 10.0));
        p.setProperty("peakTq", String.valueOf(Math.round(sel.peakTq * 10.0) / 10.0));
        p.setProperty("calc", "roadload_v1");
        p.setProperty("weightLb", String.valueOf(Math.round(sel.weightLb)));
        if (!Double.isNaN(sel.fuelLevelL)) {
            p.setProperty("fuelL", String.valueOf(Math.round(sel.fuelLevelL * 10.0) / 10.0));
        }
        p.setProperty("gradePct", String.valueOf(Math.round(sel.avgGradePct * 10.0) / 10.0));
        StringBuffer rpmB = new StringBuffer();
        StringBuffer hpB = new StringBuffer();
        StringBuffer tqB = new StringBuffer();
        for (int i = 0; i < sel.binRpm.length; i++) {
            if (i > 0) { rpmB.append(','); hpB.append(','); tqB.append(','); }
            rpmB.append(sel.binRpm[i]);
            hpB.append(Math.round(sel.binHp[i] * 10.0) / 10.0);
            tqB.append(Math.round(sel.binTq[i] * 10.0) / 10.0);
        }
        p.setProperty("rpms", rpmB.toString());
        p.setProperty("hps", hpB.toString());
        p.setProperty("tqs", tqB.toString());
        if (!writePropertiesFile(dst, p, "A8 D4 DS1 Saved Dyno Run")) return null;
        pruneToolFiles(dir, ".dyno", name);
        return name;
    }

    public SavedDynoRun[] listSavedDynoRuns() {
        File[] dirs = resolveAllReadableSubDirs("dyno_runs");
        if (dirs.length == 0) return new SavedDynoRun[0];
        File[] files = listSortedByExt(dirs, ".dyno");
        Vector out = new Vector();
        for (int i = 0; i < files.length; i++) {
            Properties p = readPropertiesFile(files[i]);
            if (p == null) continue;
            SavedDynoRun r = new SavedDynoRun();
            r.fileName = files[i].getName();
            r.dateStr = p.getProperty("date", "");
            r.tuneName = p.getProperty("tune", "");
            r.mapSlot = parsePropInt(p, "mapSlot", 0);
            r.daFt = parsePropDouble(p, "daFt", Double.NaN);
            r.oatF = parsePropDouble(p, "oatF", Double.NaN);
            r.peakHp = parsePropDouble(p, "peakHp", 0.0);
            r.peakTq = parsePropDouble(p, "peakTq", 0.0);
            r.isWheelBasis = "roadload_v1".equals(p.getProperty("calc", ""));
            r.weightLb = parsePropDouble(p, "weightLb", Double.NaN);
            r.fuelLevelL = parsePropDouble(p, "fuelL", Double.NaN);
            r.avgGradePct = parsePropDouble(p, "gradePct", Double.NaN);
            int[] rpms = splitIntCsv(p.getProperty("rpms", ""));
            double[] hps = splitDoubleCsv(p.getProperty("hps", ""), rpms.length);
            double[] tqs = splitDoubleCsv(p.getProperty("tqs", ""), rpms.length);
            if (rpms.length >= 2 && hps.length == rpms.length && tqs.length == rpms.length) {
                r.binRpm = rpms;
                r.binHp = hps;
                r.binTq = tqs;
                out.addElement(r);
            }
        }
        SavedDynoRun[] res = new SavedDynoRun[out.size()];
        out.copyInto(res);
        return res;
    }

    public boolean deleteSavedDynoRun(String fileName) {
        if (fileName == null || fileName.length() == 0 || fileName.indexOf('/') >= 0
                || fileName.indexOf('\\') >= 0 || fileName.indexOf("..") >= 0
                || !Ds1Logger.stripLeadingDot(fileName).toLowerCase().endsWith(".dyno")) {
            return false;
        }
        File[] dirs = resolveAllReadableSubDirs("dyno_runs");
        String targetBase = Ds1Logger.stripLeadingDot(fileName);
        for (int i = 0; i < dirs.length; i++) {
            File direct = new File(dirs[i], fileName);
            if (direct.isFile()) return deleteFileWithQnxRemount(direct);
            File[] listed = listSortedByExt(dirs[i], ".dyno");
            for (int j = 0; j < listed.length; j++) {
                if (targetBase.equalsIgnoreCase(Ds1Logger.stripLeadingDot(listed[j].getName()))) {
                    return deleteFileWithQnxRemount(listed[j]);
                }
            }
        }
        return false;
    }

    public int deleteAllSavedDynoRuns() {
        File[] dirs = resolveAllReadableSubDirs("dyno_runs");
        if (dirs.length == 0) return 0;
        File[] files = listSortedByExt(dirs, ".dyno");
        int deleted = 0;
        for (int i = 0; i < files.length; i++) {
            try { if (deleteFileWithQnxRemount(files[i])) deleted++; } catch (Throwable ignored) {}
        }
        return deleted;
    }

    private synchronized SavedDragSlip snapshotDragSlipLocked() {
        DynoRun cur = chronoSel;
        if (cur == null && best60ft <= 0.0 && best060 <= 0.0 && best0100 <= 0.0 && best60130 <= 0.0 && best18 <= 0.0 && best14 <= 0.0 && curPullMaxMph <= 0.0) {
            return null;
        }
        SavedDragSlip s = new SavedDragSlip();
        s.t60ft = cur != null ? cur.t60ft : curT60ft;
        s.t060 = cur != null ? cur.t060 : curT060;
        s.t0100 = cur != null ? cur.t0100 : curT0100;
        s.t60130 = cur != null ? cur.t60130 : curT60130;
        s.t18 = cur != null ? cur.t18 : curT18;
        s.trap18 = cur != null ? cur.trap18 : curTrap18;
        s.t14 = cur != null ? cur.t14 : curT14;
        s.trap14 = cur != null ? cur.trap14 : curTrap14;
        s.maxMph = Math.max(cur != null ? cur.maxMph : 0.0, curPullMaxMph);
        s.slope60ft = cur != null ? cur.slope60ft : curSlope60ft;
        s.slope060 = cur != null ? cur.slope060 : curSlope060;
        s.slope0100 = cur != null ? cur.slope0100 : curSlope0100;
        s.slope60130 = cur != null ? cur.slope60130 : curSlope60130;
        s.slope18 = cur != null ? cur.slope18 : curSlope18;
        s.slope14 = cur != null ? cur.slope14 : curSlope14;
        s.slopePct = (cur != null && !Double.isNaN(cur.dragSlopePct))
                ? cur.dragSlopePct
                : selectPrimaryDragSlope(s.slope60ft, s.slope060, s.slope0100, s.slope60130, s.slope18, s.slope14);
        s.slopeSrc = (cur != null && cur.dragSlopeSrc != null && cur.dragSlopeSrc.length() > 0)
                ? cur.dragSlopeSrc : curSlopeSrc;
        s.degraded = cur != null ? cur.dragDegraded : dragDegraded;
        if (cur != null) {
            s.speedSrc = cur.usedGps ? "GPS" : "Wheel";
        } else {
            s.speedSrc = "";
        }
        return s;
    }

    public String saveCurrentDragSlip(String tuneName, int mapSlot, double daFt, boolean usedGps) {
        lastSaveError = "";
        SavedDragSlip snap = snapshotDragSlipLocked();
        if (snap == null) return null;
        if (snap.t60ft <= 0.0 && snap.t060 <= 0.0 && snap.t0100 <= 0.0 && snap.t60130 <= 0.0 && snap.t18 <= 0.0 && snap.t14 <= 0.0 && snap.maxMph <= 0.0) {
            return null;
        }
        File dir = resolveToolSubDir("drag_slips");
        if (dir == null) return null;
        long now = resolvePersistEpochMs();
        String stamp = buildToolFileStamp();
        String name = "drag_" + stamp + ".drag";
        File dst = new File(dir, name);
        int seq = 1;
        while (dst.exists() && seq < 100) {
            name = "drag_" + stamp + "_" + (seq++) + ".drag";
            dst = new File(dir, name);
        }
        Properties p = new Properties();
        p.setProperty("date", String.valueOf(now));
        p.setProperty("tune", tuneName != null ? tuneName : "");
        p.setProperty("mapSlot", String.valueOf(mapSlot));
        p.setProperty("daFt", Double.isNaN(daFt) ? "" : String.valueOf(Math.round(daFt)));
        String srcOut = (snap.speedSrc != null && snap.speedSrc.length() > 0) ? snap.speedSrc : (usedGps ? "GPS" : "Wheel");
        p.setProperty("speedSrc", srcOut);
        p.setProperty("rollout", "1ft");
        p.setProperty("degraded", snap.degraded ? "1" : "0");
        p.setProperty("t60ft", String.valueOf(snap.t60ft));
        p.setProperty("t060", String.valueOf(snap.t060));
        p.setProperty("t0100", String.valueOf(snap.t0100));
        p.setProperty("t60130", String.valueOf(snap.t60130));
        p.setProperty("t18", String.valueOf(snap.t18));
        p.setProperty("trap18", String.valueOf(snap.trap18));
        p.setProperty("t14", String.valueOf(snap.t14));
        p.setProperty("trap14", String.valueOf(snap.trap14));
        p.setProperty("maxMph", String.valueOf(snap.maxMph));
        p.setProperty("slopePct", Double.isNaN(snap.slopePct) ? "" : String.valueOf(snap.slopePct));
        p.setProperty("slopeSrc", snap.slopeSrc != null ? snap.slopeSrc : "");
        p.setProperty("slopeValid", Double.isNaN(snap.slopePct) ? "" : (isDragSlopeValid(snap.slopePct) ? "1" : "0"));
        p.setProperty("slope60ft", Double.isNaN(snap.slope60ft) ? "" : String.valueOf(snap.slope60ft));
        p.setProperty("slope060", Double.isNaN(snap.slope060) ? "" : String.valueOf(snap.slope060));
        p.setProperty("slope0100", Double.isNaN(snap.slope0100) ? "" : String.valueOf(snap.slope0100));
        p.setProperty("slope60130", Double.isNaN(snap.slope60130) ? "" : String.valueOf(snap.slope60130));
        p.setProperty("slope18", Double.isNaN(snap.slope18) ? "" : String.valueOf(snap.slope18));
        p.setProperty("slope14", Double.isNaN(snap.slope14) ? "" : String.valueOf(snap.slope14));
        if (!writePropertiesFile(dst, p, "A8 D4 DS1 Saved Drag Slip")) return null;
        pruneToolFiles(dir, ".drag", name);
        return name;
    }

    public SavedDragSlip[] listSavedDragSlips() {
        File[] dirs = resolveAllReadableSubDirs("drag_slips");
        if (dirs.length == 0) return new SavedDragSlip[0];
        File[] files = listSortedByExt(dirs, ".drag");
        Vector out = new Vector();
        for (int i = 0; i < files.length; i++) {
            Properties p = readPropertiesFile(files[i]);
            if (p == null) continue;
            SavedDragSlip s = new SavedDragSlip();
            s.fileName = files[i].getName();
            s.dateStr = p.getProperty("date", "");
            s.tuneName = p.getProperty("tune", "");
            s.mapSlot = parsePropInt(p, "mapSlot", 0);
            s.daFt = parsePropDouble(p, "daFt", Double.NaN);
            s.speedSrc = p.getProperty("speedSrc", "Wheel");
            s.degraded = "1".equals(p.getProperty("degraded", "0"));
            s.t60ft = parsePropDouble(p, "t60ft", 0.0);
            s.t060 = parsePropDouble(p, "t060", 0.0);
            s.t0100 = parsePropDouble(p, "t0100", 0.0);
            s.t60130 = parsePropDouble(p, "t60130", 0.0);
            s.t18 = parsePropDouble(p, "t18", 0.0);
            s.trap18 = parsePropDouble(p, "trap18", 0.0);
            s.t14 = parsePropDouble(p, "t14", 0.0);
            s.trap14 = parsePropDouble(p, "trap14", 0.0);
            s.maxMph = parsePropDouble(p, "maxMph", 0.0);
            s.slopePct = parsePropDouble(p, "slopePct", Double.NaN);
            s.slopeSrc = p.getProperty("slopeSrc", "");
            s.slope60ft = parsePropDouble(p, "slope60ft", Double.NaN);
            s.slope060 = parsePropDouble(p, "slope060", Double.NaN);
            s.slope0100 = parsePropDouble(p, "slope0100", Double.NaN);
            s.slope60130 = parsePropDouble(p, "slope60130", Double.NaN);
            s.slope18 = parsePropDouble(p, "slope18", Double.NaN);
            s.slope14 = parsePropDouble(p, "slope14", Double.NaN);
            out.addElement(s);
        }
        SavedDragSlip[] res = new SavedDragSlip[out.size()];
        out.copyInto(res);
        return res;
    }

    public boolean deleteSavedDragSlip(String fileName) {
        if (fileName == null || fileName.length() == 0 || fileName.indexOf('/') >= 0
                || fileName.indexOf('\\') >= 0 || fileName.indexOf("..") >= 0
                || !Ds1Logger.stripLeadingDot(fileName).toLowerCase().endsWith(".drag")) {
            return false;
        }
        File[] dirs = resolveAllReadableSubDirs("drag_slips");
        String targetBase = Ds1Logger.stripLeadingDot(fileName);
        for (int i = 0; i < dirs.length; i++) {
            File direct = new File(dirs[i], fileName);
            if (direct.isFile()) return deleteFileWithQnxRemount(direct);
            File[] listed = listSortedByExt(dirs[i], ".drag");
            for (int j = 0; j < listed.length; j++) {
                if (targetBase.equalsIgnoreCase(Ds1Logger.stripLeadingDot(listed[j].getName()))) {
                    return deleteFileWithQnxRemount(listed[j]);
                }
            }
        }
        return false;
    }

    public int deleteAllSavedDragSlips() {
        File[] dirs = resolveAllReadableSubDirs("drag_slips");
        if (dirs.length == 0) return 0;
        File[] files = listSortedByExt(dirs, ".drag");
        int deleted = 0;
        for (int i = 0; i < files.length; i++) {
            try { if (deleteFileWithQnxRemount(files[i])) deleted++; } catch (Throwable ignored) {}
        }
        return deleted;
    }

    private static int[] splitIntCsv(String s) {
        if (s == null || s.length() == 0) return new int[0];
        Vector v = new Vector();
        int start = 0;
        while (start <= s.length()) {
            int c = s.indexOf(',', start);
            String tok = (c < 0) ? s.substring(start) : s.substring(start, c);
            try { v.addElement(new Integer(Integer.parseInt(tok.trim()))); } catch (Throwable ignored) {}
            if (c < 0) break;
            start = c + 1;
        }
        int[] out = new int[v.size()];
        for (int i = 0; i < out.length; i++) out[i] = ((Integer) v.elementAt(i)).intValue();
        return out;
    }

    private static double[] splitDoubleCsv(String s, int expected) {
        if (s == null || s.length() == 0) return new double[0];
        Vector v = new Vector();
        int start = 0;
        while (start <= s.length()) {
            int c = s.indexOf(',', start);
            String tok = (c < 0) ? s.substring(start) : s.substring(start, c);
            try { v.addElement(new Double(Double.parseDouble(tok.trim()))); } catch (Throwable ignored) {}
            if (c < 0) break;
            start = c + 1;
        }
        if (expected > 0 && v.size() != expected) return new double[0];
        double[] out = new double[v.size()];
        for (int i = 0; i < out.length; i++) out[i] = ((Double) v.elementAt(i)).doubleValue();
        return out;
    }
}
