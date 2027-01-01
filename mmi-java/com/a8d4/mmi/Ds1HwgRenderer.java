package com.a8d4.mmi;

import com.a8d4.ds1.CarGpsMonitor;
import com.a8d4.ds1.Ds1Config;
import com.a8d4.ds1.Ds1DiagLog;
import com.a8d4.ds1.Ds1DynoTracker;
import com.a8d4.ds1.Ds1Logger;
import com.a8d4.ds1.Ds1Protocol;
import com.a8d4.ds1.Ds1State;
import com.a8d4.ds1.WheelSpeedCalibrator;
import com.a8d4.net.ExternalGpsClient;
import com.a8d4.ui.SportGaugesController;
import de.audi.atip.hmi.IRootWindow;
import de.audi.atip.hmi.event.TimerSyncer;
import de.audi.atip.timer.Timer;
import de.audi.atip.timer.TimerListener;
import de.audi.tghu.hmi.view.FontLoader;
import de.audi.tghu.hmi.view.HWGManager;
import de.audi.tghu.hmi.view.HMITerminalImpl;
import fi.hybrid.a2dg.Graphics2D;
import fi.hybrid.a2dg.Path;
import fi.hybrid.a2dg.SolidPaint;
import fi.hybrid.hwg.Bitmap;
import fi.hybrid.hwg.Composite;
import fi.hybrid.hwg.Drawable;
import fi.hybrid.hwg.Font;
import fi.hybrid.hwg.Graphics;
import fi.hybrid.hwg.TextElement;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Vector;

/**
 * Full 800x480 Audi MMI 3G+ HWG / A2DG native 1:1 renderer matching the approved
 * desktop simulator layout (Audi Performance header, 4 corner tabs + red brackets,
 * side HP/TQ bars, silver-ring Boost dial with needle & 35 ticks, 3x2 circular
 * mini-gauges, Graph, Full-Width Dyno + Chrono, Settings, MAP popup, Speller,
 * Metallic Wing Bottom Bar, and Shift/WOT perimeter alerts).
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1HwgRenderer implements TimerListener {
    public static final int W = 800;
    public static final int H = 480;
    private static final int POOL_SIZE = 96;

    // Exact Audi Performance Simulator Palette
    private static final int COL_BG = 0xFF000000;
    private static final int COL_DIAL_BG = 0xFF08090C;
    private static final int COL_SILVER = 0xFFC8CDD6;
    private static final int COL_RED = 0xFFE6201C;
    private static final int COL_ARC_RED = 0xFFD93228;
    private static final int COL_BLUE = 0xFF3B82F6;
    private static final int COL_CREAM = 0xFFF2E7DC;
    private static final int COL_MUTED = 0xFF8C929D;
    private static final int COL_DIM = 0xFF4F545E;
    private static final int COL_WHITE = 0xFFE8EAEE;
    private static final int COL_GREEN = 0xFF22C55E;
    private static final int COL_AMBER = 0xFFFACC15;
    private static final int COL_WING = 0xFF23262B;
    private static final int COL_TRAY = 0xFF07080B;
    private static final int COL_LINE = 0xFF262932;
    private static boolean clockSourceLogged = false;

    private final Ds1HwgApp app;
    private final Object renderLock = new Object();

    private volatile HMITerminalImpl terminal;
    private volatile int terminalId = 0;
    private int parentCompId = 0;
    private int attachedCompId = -1;
    private HWGManager hwg;
    private Graphics gfx;

    private Composite rootComp;
    private Bitmap bgSolidBmp;
    private Bitmap staticBmp;
    private Bitmap dynBmp;
    private TextElement[] textPool;
    private String[] textCacheStr;
    private int[] textCacheColor;
    private int[] textCacheX;
    private int[] textCacheY;
    private Font[] textCacheFont;
    private int[] textCacheWidth;
    private boolean[] textCacheVis;
    private int staticTextUsed = 0;
    private int lastDynTextEnd = 0;
    private int textUsed = 0;

    private Font fontLg; // 32 bold (Big Boost)
    private Font fontMd; // 24 bold (Titles & Mini-Gauge values)
    private Font fontSm; // 20 bold (Medium readouts & headers)
    private Font fontXs; // 16 plain (Labels, scale ticks, metrics)
    private Font fontSub; // 13 plain (Mini-gauge inside min/max)
    private Font cornerFont; // Captured live from factory Car SoftKeyWidgetD4 LabelWidget

    private final Bitmap[] cornerBmps = new Bitmap[4];
    private final Composite[] cornerComps = new Composite[4];
    private static final int[] CORNER_IMG_IDS = new int[] { 8089, 8094, 8104, 8099 };
    private static final int CORNER_INSET_X = 12;
    private static final int[] cachedCornerBmpX = new int[] { 12, 12, 592, 592 };
    private static final int[] cachedCornerBmpY = new int[] { 39, 390, 39, 390 };
    private static final int[] cachedCornerTextX = new int[] { 24, 24, 776, 776 };
    private static final int[] cachedCornerTextY = new int[] { 13, 415, 13, 415 };
    private static volatile Font cachedCornerFont = null;
    private boolean cornerDiskAttempted = false;
    private static boolean cornerDiagLogged = false;
    private int cornerProbeTick = 0;

    // Pre-baked 1:1 DS1 .har metallic dial & 38px bottom bar plates loaded on rootComp
    private Bitmap bottomBarBmp;
    private Bitmap bigDialBmp;
    private Bitmap dangerManifoldBmp;
    private int lastDrawnToolConfirm = -1;
    private int lastDrawnToolPickerKey = 0;
    private int lastDrawnDragModalKey = 0;
    private int lastDrawnCalFlashSt = 0;
    private int lastDrawnCalFlashSeq = -1;
    private boolean lastDrawnWsConn = false;
    private boolean lastDrawnLedConnected = false;
    private boolean lastDrawnHideCorners = false;
    private int chromeDrawCountForTest = 0;
    private long dynDrawCountForTest = 0L;

    public int getChromeDrawCountForTest() {
        return chromeDrawCountForTest;
    }

    public long getDynDrawCountForTest() {
        return dynDrawCountForTest;
    }

    public static long getShiftOnlyRepaintCountForTest() {
        return shiftOnlyRepaintCount;
    }

    public static long getGaugeFastRepaintCountForTest() {
        return gaugeFastRepaintCount;
    }

    public static long getDragFastRepaintCountForTest() {
        return dragFastRepaintCount;
    }

    public boolean isStatusBarSpritesVisibleForTest() {
        return statusBarSpritesVisible;
    }

    public boolean isShiftSpritesReadyForTest() {
        return shiftSpritesReady;
    }

    public boolean isGaugeSpritesReadyForTest() {
        return gaugeSpritesReady;
    }

    public int getShiftLedBakeCountForTest() {
        return shiftLedBakeCountForTest;
    }

    private final Bitmap[] miniDialBmps = new Bitmap[4];
    private final Bitmap[] miniDial6Bmps = new Bitmap[6];
    private final Bitmap[] mapDialBmps = new Bitmap[8];
    private final Bitmap[] mapDialDimBmps = new Bitmap[8];
    private boolean ds1PlatesLoaded = false;
    private boolean miniDial6Loaded = false;
    private boolean mapDialsLoaded = false;
    private boolean dangerPlateLoaded = false;
    private final Bitmap[] shiftBgTopBmps = new Bitmap[4];
    private final Bitmap[] shiftBgBotBmps = new Bitmap[4];
    private final Bitmap[] shiftFgTopBmps = new Bitmap[4];
    private final Bitmap[] shiftFgBotBmps = new Bitmap[4];
    private final boolean[] shiftStyleLoaded = new boolean[4];
    private final Bitmap[] shiftCompactBgTopBmps = new Bitmap[4];
    private final Bitmap[] shiftCompactFgTopBmps = new Bitmap[4];
    private final boolean[] shiftCompactStyleLoaded = new boolean[4];
    private final Bitmap[] shiftBotWideBgBmps = new Bitmap[4];
    private final Bitmap[] shiftBotWideFgBmps = new Bitmap[4];
    private final boolean[] shiftBotWideLoaded = new boolean[4];
    private final Bitmap[] shiftLtrBgTopBmps = new Bitmap[4];
    private final Bitmap[] shiftLtrBgBotBmps = new Bitmap[4];
    private final Bitmap[] shiftLtrFgTopBmps = new Bitmap[4];
    private final Bitmap[] shiftLtrFgBotBmps = new Bitmap[4];
    private final boolean[] shiftLtrStyleLoaded = new boolean[4];
    private final Bitmap[] shiftCompactLtrBgTopBmps = new Bitmap[4];
    private final Bitmap[] shiftCompactLtrFgTopBmps = new Bitmap[4];
    private final boolean[] shiftCompactLtrStyleLoaded = new boolean[4];
    private final Bitmap[] shiftBotWideLtrBgBmps = new Bitmap[4];
    private final Bitmap[] shiftBotWideLtrFgBmps = new Bitmap[4];
    private final boolean[] shiftBotWideLtrLoaded = new boolean[4];
    private int activeTopSpriteKey = Integer.MIN_VALUE;
    private int activeBotSpriteKey = Integer.MIN_VALUE;
    private boolean shiftSpritesReady = false;
    private boolean committedShiftValid = false;
    private boolean committedShiftFullEdge = false;
    private boolean committedShiftTopCompact = false;
    private boolean committedShiftBotCompact = false;
    private int committedShiftStyleCode = 1;
    private boolean committedShiftLtr = false;
    private int shiftLedBakeCountForTest = 0;
    private final Bitmap[] shiftTopLedA = new Bitmap[18];
    private final Bitmap[] shiftTopLedB = new Bitmap[18];
    private final float[] shiftTopLedOp = new float[18];
    private int shiftTopStepCount = 0;
    private final Bitmap[] shiftBotLedA = new Bitmap[18];
    private final Bitmap[] shiftBotLedB = new Bitmap[18];
    private final float[] shiftBotLedOp = new float[18];
    private int shiftBotStepCount = 0;
    private Bitmap shiftFlashTopBmp = null;
    private Bitmap shiftFlashBotBmp = null;
    private float lastTopFlashOp = -1.0f;
    private float lastBotFlashOp = -1.0f;
    private float lastTopLeadAlpha = 0.0f;
    private int lastTopLitCount = 0;
    private float activeStripLeadAlpha = 1.0f;
    private final int[] reuseLedBounds = new int[2];
    private final float[] reuseQuadPts = new float[8];
    private final float[][] reuseCurvePtsCache = new float[65][];
    private final double[] reuseDynoRange = new double[4]; // [0]=minPwr, [1]=maxPwr, [2]=minTq, [3]=maxTq
    private final DynoAxisScale reuseDynoAxis = new DynoAxisScale();
    private final double[] reuseDragCur = new double[8];
    private final double[] reuseDragBest = new double[8];
    private final double[] reuseDragSlope = new double[8];
    private final Ds1DynoTracker.DynoRun liveDragScratch = new Ds1DynoTracker.DynoRun();

    public static final int MATCHED_SHIFT_X = 158;
    public static final int MATCHED_SHIFT_W = 484;

    private static final int BOOST_CX = 400;
    private static final int BOOST_CY = 224;
    private static final int BOOST_R = 147;
    private static final int BOOST_LBL_R = 111;
    // 4-gauge layout: 0=Lambda (TL), 1=KNK (BL), 2=HPF (TR), 3=LPF (BR)
    private static final int MINI_DIAL_R = 68;
    private static final int[] GAUGE_MINI_XS = new int[] { 128, 128, 672, 672 };
    private static final int[] GAUGE_MINI_YS = new int[] { 140, 308, 140, 308 };
    // 6-gauge classic V1 layout: left Boost + 3x2 compact mini gauges matching 4-gauge style
    private static final int BOOST_CX_6 = 178;
    private static final int BOOST_CY_6 = 207;
    private static final int MINI_DIAL_R_6 = 56;
    private static final int[] GAUGE_MINI6_XS = new int[] { 412, 553, 694 };
    private static final int[] GAUGE_MINI6_YS = new int[] { 133, 293 };
    // 5-gauge layout: left Boost + 3 upper small (same as 6-gauge) + 2 lower larger mini gauges
    private static final int[] GAUGE_MINI5_BOT_XS = new int[] { 465, 641 };
    private static final int GAUGE_MINI5_BOT_Y = 304;
    private static final int[] MAP_DIAL_XS = new int[] { 130, 310, 490, 670 };
    private static final int[] MAP_DIAL_YS = new int[] { 150, 304 };

    private volatile boolean wasCameraActive = false;
    private volatile boolean wasStandbySuspended = false;
    private volatile boolean cameraSuspended = false;
    private volatile long screenMismatchSinceMs = 0L;
    private volatile long lastCameraActiveMs = 0L;
    private volatile boolean lastWizardDetached = false;
    private volatile boolean softKeyHiddenByUs = false;

    private Timer refreshTimer;
    private Timer shiftBurstTimer;
    private static volatile boolean anyVisible = false;
    private volatile boolean visible = false;
    private volatile long lastFrameWallMs = 0L;
    private volatile boolean inRenderFrame = false;
    private volatile long renderEnterWallMs = 0L;
    private final long[] reassertAtMs = new long[16];
    private boolean prevEngineRunning = false;
    private boolean prevRenderLive = false;
    private int prevRenderCalStage = Ds1State.CAL_IDLE;
    private volatile long bootResumeGraceUntilMs = 0L;
    private volatile long bootResumeMaxGraceUntilMs = 0L;
    private volatile boolean bootResumeSystemPending = false;
    private volatile long bootResumeOpenedAtMs = 0L;
    private volatile boolean openedOnMainMenu = false;
    private volatile boolean systemHoldActive = false;
    private volatile de.audi.atip.hmi.view.Screen openedScreen = null;
    private volatile String openedFactoryName = null;
    private static final int DIAG_BOOT_PIN = 8;
    private static final int DIAG_RING_SIZE = 40;
    private static final String[] diagBoot = new String[DIAG_BOOT_PIN];
    private static int diagBootCount = 0;
    private static final String[] diagRing = new String[DIAG_RING_SIZE];
    private static int diagRingHead = 0;
    private static int diagRingCount = 0;
    private static long renderCount = 0L;
    private static long fastRepaintCount = 0L;
    private static long shiftOnlyRepaintCount = 0L;
    private static long gaugeFastRepaintCount = 0L;
    private static long dragFastRepaintCount = 0L;
    private static long fullRepaintCount = 0L;

    // V6.32 GPU-accelerated Gauges fast path (cropped 284x284 boost layer + pre-baked 16-wedge mini-gauge opacity sprites)
    private static final int BOOST_DYN_SZ = 284;
    private static final int BOOST_DYN_HALF = BOOST_DYN_SZ / 2;
    private static final int MINI_ARC_SEGS = 16;
    private Bitmap boostDynBmp;
    private int lastBoostDynCx = -1;
    private int lastBoostDynCy = -1;
    private double lastBoostDynNeedle = Double.NaN;
    private double lastBoostDynPeak = Double.NaN;
    private double lastBoostDynTarget = Double.NaN;
    private double lastBoostDynMax = Double.NaN;
    private boolean lastBoostDynLive = false;
    private final Bitmap[][] miniArcBmps = new Bitmap[6][MINI_ARC_SEGS];
    private final float[][] miniArcOp = new float[6][MINI_ARC_SEGS];
    private int bakedMiniGaugeCount = -1;
    private boolean bakedMiniPlateReady = false;
    private final Bitmap[] statusLedBmps = new Bitmap[3];
    private int lastStatusLedIdx = -1;
    private int lastStatusLedX = -1;
    private Bitmap oilPillBmp;
    private boolean lastOilPillVis = false;
    private boolean statusBarSpritesReady = false;
    private boolean statusBarSpritesVisible = false;
    private boolean gaugeSpritesReady = false;
    private boolean gaugeSpritesVisible = false;
    private boolean boostDynBmpShown = false;
    private boolean dynBmpHiddenForFast = false;
    private static long over33MsCount = 0L;
    private static long over50MsCount = 0L;
    private static long totalG2dMs = 0L;
    private static long totalRepaintMs = 0L;
    private static long lastG2dMs = 0L;
    private static long maxG2dMs = 0L;
    private static long lastRepaintMs = 0L;
    private static long maxRepaintMs = 0L;
    private static long lastRenderMs = 0L;
    private static long maxRenderMs = 0L;
    private static volatile int lastDiagDs1State = -1;
    private static volatile int lastDiagDs1Hz = 0;
    private static volatile String lastDiagSummary = "";
    private volatile boolean staticDirty = true;
    private int tickCount = 0;

    private SolidPaint reuseFillPaint;
    private SolidPaint reuseStrokePaint;
    private Path reuseRectPath;
    private Path reuseLinePath;
    private Path reusePolyPath;
    private final float[][] reuseArcCache = new float[61][];
    private final float[][] reuseGraphCache = new float[Ds1HwgApp.GRAPH_WINDOW + 1][];
    private final int[] reuseGraphSnap = new int[2];
    private final float[] reuseNeedlePts = new float[8];
    private final Ds1Protocol.TelemetryFrame uiFrameScratch = new Ds1Protocol.TelemetryFrame();
    private final Ds1DynoTracker.PullSummary pullSummaryScratch = new Ds1DynoTracker.PullSummary();
    private final float[] reuseCirclePts = new float[96];
    private final float[] reuseSmallCirclePts = new float[32];
    private static final float[] UNIT_COS_48 = new float[48];
    private static final float[] UNIT_SIN_48 = new float[48];
    private static final float[] UNIT_COS_16 = new float[16];
    private static final float[] UNIT_SIN_16 = new float[16];
    private static final int CHROME_SEGS = 72;
    private static final int ARC_LUT_N = 1024;
    private static final float[] ARC_COS_LUT = new float[ARC_LUT_N];
    private static final float[] ARC_SIN_LUT = new float[ARC_LUT_N];
    private static final float[] CHROME_COS0 = new float[CHROME_SEGS];
    private static final float[] CHROME_SIN0 = new float[CHROME_SEGS];
    private static final float[] CHROME_COS1 = new float[CHROME_SEGS];
    private static final float[] CHROME_SIN1 = new float[CHROME_SEGS];
    private static final int[] CHROME_COL_OUTER = new int[CHROME_SEGS];
    private static final int[] CHROME_COL_CROWN = new int[CHROME_SEGS];
    private static final int[] CHROME_COL_INNER = new int[CHROME_SEGS];

    private static int chromeArgb(double normLum, int rBias, int gBias, int bBias) {
        double v = Math.max(0.08, Math.min(1.0, normLum));
        double shaped = Math.pow(v, 1.05);
        int base = (int) Math.round(28.0 + shaped * 218.0);
        int r = Math.max(0, Math.min(255, base + rBias));
        int gr = Math.max(0, Math.min(255, base + gBias));
        int b = Math.max(0, Math.min(255, base + bBias));
        return 0xFF000000 | (r << 16) | (gr << 8) | b;
    }

    static {
        for (int i = 0; i < 48; i++) {
            double a = (i * 2.0 * Math.PI) / 48.0;
            UNIT_COS_48[i] = (float) Math.cos(a);
            UNIT_SIN_48[i] = (float) Math.sin(a);
        }
        for (int i = 0; i < 16; i++) {
            double a = (i * 2.0 * Math.PI) / 16.0;
            UNIT_COS_16[i] = (float) Math.cos(a);
            UNIT_SIN_16[i] = (float) Math.sin(a);
        }
        double stepRad = (2.0 * Math.PI) / CHROME_SEGS;
        double overlap = 0.015;
        double lightAng = -2.3561945; // 10:30 o'clock studio key light
        for (int i = 0; i < CHROME_SEGS; i++) {
            double aStart = i * stepRad - overlap;
            double aEnd = (i + 1) * stepRad + overlap;
            double aMid = (i + 0.5) * stepRad;
            double d = aMid - lightAng;
            double dir = Math.cos(d);
            double aniso = Math.cos(2.0 * d);
            double spec = Math.pow(Math.max(0.0, dir), 6.0);
            double bounce = Math.pow(Math.max(0.0, -dir), 4.0);
            CHROME_COS0[i] = (float) Math.cos(aStart);
            CHROME_SIN0[i] = (float) Math.sin(aStart);
            CHROME_COS1[i] = (float) Math.cos(aEnd);
            CHROME_SIN1[i] = (float) Math.sin(aEnd);
            CHROME_COL_OUTER[i] = chromeArgb(0.46 + 0.34 * dir + 0.18 * aniso + 0.22 * spec, 2, 5, 12);
            CHROME_COL_CROWN[i] = chromeArgb(0.56 + 0.14 * dir + 0.30 * aniso + 0.26 * spec + 0.14 * bounce, 3, 6, 14);
            CHROME_COL_INNER[i] = chromeArgb(0.44 - 0.34 * dir + 0.16 * aniso + 0.20 * bounce, 2, 5, 12);
        }
        for (int i = 0; i < ARC_LUT_N; i++) {
            double a = (i * 2.0 * Math.PI) / ARC_LUT_N;
            ARC_COS_LUT[i] = (float) Math.cos(a);
            ARC_SIN_LUT[i] = (float) Math.sin(a);
        }
    }
    private static final int BORDER_INSET = 8;
    private static final long STICKY_WARN_MS = 6000L;
    private static final int MAX_STICKY_WARNS = 7;
    private final String[] stickyWarnKeys = new String[MAX_STICKY_WARNS];
    private final String[] stickyWarnMsgs = new String[MAX_STICKY_WARNS];
    private final long[] stickyWarnUntil = new long[MAX_STICKY_WARNS];
    private String[] frameAlerts = new String[0];
    private int frameShift = SportGaugesController.SHIFT_NONE;
    private boolean frameShiftArmed = false;
    private boolean frameShiftFastWatch = false;
    private boolean frameShiftFullEdge = false;
    private boolean frameShiftTopCompact = false;
    private boolean frameShiftBotCompact = false;
    private int frameShiftStyleCode = 1;
    private boolean frameShiftLtr = false;
    private int frameShiftLit = 0;
    private double frameShiftProgress = 0.0;
    private boolean frameHideCorners = false;
    private boolean framePostPullOpen = false;
    private boolean needInitialFullRepaint = true;
    private long lastPopupCheckMs = 0L;
    private long frameNowMs = 0L;
    private long shiftFlashStartMs = 0L;
    private long lastGaugeDynDrawMs = 0L;
    private double dispBoostPsi = 0.0;
    private boolean dispBoostInit = false;
    private int lastClkBoxW = 74;

    private static boolean clockInitDone = false;
    private static Object cachedClockMetric = null;
    private static Method cachedGetDateMethod = null;
    private static Method cachedGetCurTimeMethod = null;
    private static final Object CLOCK_LOCK = new Object();
    private static long lastClockSyncMs = 0L;
    private static long lastClockDateMs = 0L;
    private static long lastClockPollMs = 0L;

    private long cachedClockCheckMs = 0L;
    private int cachedClockMinute = -1;
    private String cachedClockStr = "--:--";
    private long lastPlateVisKey = Long.MIN_VALUE;

    private int lastDrawnTab = -1;
    private int lastDrawnStaticKey = -1;
    private int lastDrawnDynKey = -1;
    private int lastDrawnToolStaticKey = -1;
    private int lastDrawnToolDynKey = -1;
    private int lastDrawnVerSeq = -1;
    private int lastDrawnDirSeq = -1;
    private int lastDrawnFailoverSeq = -1;
    private int lastDrawnScrubKey = -1;
    private int lastDrawnModalKey = -1;
    private int lastDrawnShiftModalKey = -1;
    private int lastDrawnState = -1;
    private long lastDrawnTs = -1L;
    private int lastDrawnGraphSeq = -1;
    private long lastGraphPlotDrawMs = 0L;
    private long lastAuxTabDrawMs = 0L;
    private long lastDrawnRows = -1L;
    private int lastDrawnShift = -1;
    private int lastDrawnShiftStaticKey = -1;
    private int lastDrawnShiftLit = -1;
    private int lastDrawnShiftQuant = -1;
    private boolean lastDrawnFlashOn = false;
    private int lastDrawnGraphStaticKey = -1;
    private int lastDrawnGaugeCount = 0;
    private int lastDrawnGaugeSlotsKey = 0;
    private int lastDrawnPostPullKey = 0;
    private boolean lastDrawnOilNotReady = false;
    private int lastDrawnWarnSig = 0;
    private int lastDrawnWarnCatSig = 0;
    private int lastDrawnCalKey = -1;
    private int lastDrawnEthModalKey = -1;
    private int lastDrawnLaunchGaugeKey = -1;
    private int lastDrawnLaunchExtraKey = -1;
    private boolean lastDrawnAnyModal = false;
    private String lastDrawnGpsStatus = "";
    private int lastDrawnDragSigKey = 0;
    private int lastFormattedDragSigKey = Integer.MIN_VALUE;
    private String lastFormattedDragSigText = "";
    private int lastFormattedDragSigColor = 0xFF9AA0AC;
    private boolean frameDragSigShow = false;
    private String frameDragSigText = "";
    private int frameDragSigColor = 0xFF9AA0AC;
    private String lastDrawnAlert = null;
    private String lastDrawnStatus = "";
    private String lastDrawnExport = "";
    private String lastDrawnToolStatus = "";
    private int lastDrawnMinute = -1;
    private int lastMapDrawnSlot = -2;

    public Ds1HwgRenderer(Ds1HwgApp app) {
        this.app = app;
    }

    public static boolean isAnyVisible() {
        return anyVisible;
    }

    public boolean isVisible() {
        return visible;
    }

    public long getLastFrameWallMs() {
        return lastFrameWallMs;
    }

    public boolean isActivelyRendering(long nowMs) {
        long entered = renderEnterWallMs;
        return inRenderFrame && entered > 0L && (nowMs - entered) < 15000L;
    }

    public boolean isCameraSuspended() {
        return cameraSuspended || wasCameraActive;
    }

    public static boolean hasCachedCornerFont() {
        return cachedCornerFont != null;
    }

    public static void seedCachedCornerFont(Font f) {
        if (f != null && cachedCornerFont == null) {
            cachedCornerFont = f;
        }
    }

    public boolean openForBootResume(HMITerminalImpl term, int parentCompositeId) {
        long nowOpen = System.currentTimeMillis();
        this.bootResumeGraceUntilMs = nowOpen + 25000L;
        this.bootResumeMaxGraceUntilMs = nowOpen + 40000L;
        boolean ok = openInternal(term, parentCompositeId, true);
        if (!ok) {
            this.bootResumeGraceUntilMs = 0L;
            this.bootResumeMaxGraceUntilMs = 0L;
            this.bootResumeSystemPending = false;
            this.bootResumeOpenedAtMs = 0L;
        } else {
            boolean sysStart = Ds1RuntimeHook.isSystemFactoryName(this.openedFactoryName);
            this.bootResumeSystemPending = sysStart;
            this.bootResumeOpenedAtMs = sysStart ? nowOpen : 0L;
            clearReassertQueue();
            scheduleReassertDelay(System.currentTimeMillis(), 750L);
        }
        return ok;
    }

    public boolean isInputActive() {
        HMITerminalImpl term = terminal;
        if (!visible || term == null || cameraSuspended || wasCameraActive) return false;
        if (isCameraOrVideoActive(term)) return false;
        return true;
    }

    public void bindTerminal(HMITerminalImpl term) {
        if (term != null) {
            this.terminal = term;
            try { this.terminalId = term.getTerminalID(); } catch (Throwable ignored) {}
        }
    }

    public void markStaticDirty() {
        staticDirty = true;
    }

    public boolean open(HMITerminalImpl term, int parentCompositeId) {
        return openInternal(term, parentCompositeId, false);
    }

    private boolean openInternal(HMITerminalImpl term, int parentCompositeId, boolean bootResume) {
        if (term == null) term = this.terminal;
        if (term == null) return false;
        this.terminal = term;
        try { this.terminalId = term.getTerminalID(); } catch (Throwable ignored) {}

        if (visible && rootComp != null) {
            if ((cameraSuspended || wasCameraActive || wasStandbySuspended)
                    && !isCameraOrVideoActive(term)
                    && !Ds1RuntimeHook.isStandbyOrPowerScreen(term)) {
                resumeOverlay(term, "OPEN_REANCHOR");
            }
            if (!bootResume) {
                app.getDs1().exitShutoffSilence("OVERLAY_OPEN", false);
            }
            staticDirty = true;
            renderFrame();
            markLastOpenPersist(true);
            return true;
        }

        diag("OPEN_START parent=" + parentCompositeId);
        this.app.onOverlayOpened();

        synchronized (renderLock) {
            if (visible && rootComp != null) {
                staticDirty = true;
            } else {
                try {
                    HWGManager nextHwg = term.getHWGManager();
                    FontLoader fl = term.getFontLoader();
                    if (nextHwg == null || fl == null) return false;
                    if (this.rootComp != null && this.hwg != null && this.hwg != nextHwg) {
                        releaseResourcesLocked();
                    }
                    this.hwg = nextHwg;
                    this.gfx = this.hwg.getGraphicsHWG();
                    if (this.gfx == null) return false;

                    this.parentCompId = parentCompositeId;
                    if (this.rootComp == null) {
                        this.fontLg = fl.getATIPFont(FontLoader.STANDARD_FONT_BOLD, 0, 32).getFont();
                        this.fontMd = fl.getATIPFont(FontLoader.STANDARD_FONT_BOLD, 0, 24).getFont();
                        this.fontSm = fl.getATIPFont(FontLoader.STANDARD_FONT_BOLD, 0, 20).getFont();
                        this.fontXs = fl.getATIPFont(FontLoader.STANDARD_FONT_PLAIN, 0, 16).getFont();
                        this.fontSub = fl.getATIPFont(FontLoader.STANDARD_FONT_PLAIN, 0, 13).getFont();

                        this.rootComp = this.hwg.getComposite(W, H);
                        this.bgSolidBmp = createSolidBgBitmap(this.gfx, COL_BG);
                        this.staticBmp = this.gfx.createBitmap(1, W, H, 9);
                        this.dynBmp = this.gfx.createBitmap(1, W, H, 9);
                        if (this.rootComp == null || this.bgSolidBmp == null || this.staticBmp == null || this.dynBmp == null) {
                            releaseResourcesLocked();
                            return false;
                        }

                        this.bgSolidBmp.setPosition(0, 0);
                        this.bgSolidBmp.setScale((float) W, (float) H);
                        this.staticBmp.setPosition(0, 0);
                        this.dynBmp.setPosition(0, 0);
                        this.rootComp.setPosition(0, 0);
                        // HWG Z-order: lower = front, higher = back
                        this.rootComp.addDrawable(this.bgSolidBmp, 100);
                        loadDs1UiPlatesLocked();
                        preloadActiveShiftStyleLocked();
                        this.rootComp.addDrawable(this.staticBmp, 60);
                        this.rootComp.addDrawable(this.dynBmp, 40);

                        this.textPool = new TextElement[POOL_SIZE];
                        this.textCacheStr = new String[POOL_SIZE];
                        this.textCacheColor = new int[POOL_SIZE];
                        this.textCacheX = new int[POOL_SIZE];
                        this.textCacheY = new int[POOL_SIZE];
                        this.textCacheFont = new Font[POOL_SIZE];
                        this.textCacheWidth = new int[POOL_SIZE];
                        for (int wi = 0; wi < POOL_SIZE; wi++) this.textCacheWidth[wi] = -1;
                        this.textCacheVis = new boolean[POOL_SIZE];
                        for (int i = 0; i < POOL_SIZE; i++) {
                            TextElement te = this.hwg.getTextElement(this.fontXs, "", COL_WHITE);
                            if (te != null) {
                                te.setOpacity(0.0f);
                                this.rootComp.addDrawable(te, 15);
                            }
                            this.textPool[i] = te;
                        }
                    }

                    this.rootComp.setOpacity(1.0f);
                    int targetId = 2;
                    try {
                        this.hwg.addDrawable(this.rootComp, 0, 2);
                    } catch (Throwable firstErr) {
                        if (parentCompositeId < 0) throw firstErr;
                        targetId = parentCompositeId;
                        this.hwg.addDrawable(this.rootComp, 0, targetId);
                    }
                    this.attachedCompId = targetId;
                    this.openedScreen = null;
                    this.openedFactoryName = null;
                    try {
                        IRootWindow rw0 = term.getRootWindow();
                        if (rw0 != null) {
                            this.openedScreen = rw0.getCurrentScreen();
                            this.openedFactoryName = safeFactoryName(this.openedScreen);
                            this.openedOnMainMenu = Ds1RuntimeHook.getInstance().isCurrentScreenMainMenu(term);
                        }
                    } catch (Throwable ignored) {}
                    this.wasCameraActive = false;
                    this.wasStandbySuspended = false;
                    this.cameraSuspended = false;
                    this.systemHoldActive = false;
                    this.screenMismatchSinceMs = 0L;
                    this.lastCameraActiveMs = 0L;
                    this.lastWizardDetached = false;
                    this.softKeyHiddenByUs = true;
                    this.visible = true;
                    anyVisible = true;
                    this.lastFrameWallMs = System.currentTimeMillis();
                    this.prevEngineRunning = false;
                    this.prevRenderLive = false;
                    this.prevRenderCalStage = Ds1State.CAL_IDLE;
                    clearReassertQueue();
                    scheduleReassertDelay(this.lastFrameWallMs, 600L);
                    if (!bootResume || !Ds1RuntimeHook.isSystemFactoryName(this.openedFactoryName) || this.openedOnMainMenu) {
                        app.getDs1().exitShutoffSilence("OVERLAY_OPEN", false);
                        app.getDs1().setStandbySuspended(false);
                    } else {
                        app.getDs1().setSystemHoldHint(false);
                    }
                    this.staticDirty = true;
                    this.needInitialFullRepaint = true;
                    this.lastDrawnTab = -1;
                    this.lastPlateVisKey = Long.MIN_VALUE;
                    diag("OPEN_ATTACH id=" + targetId + " scr=" + (this.openedScreen != null ? this.openedScreen.getClass().getName() : "null"));
                } catch (Throwable t) {
                    diag("OPEN_ERR " + t.toString());
                    releaseResourcesLocked();
                    return false;
                }
            }
        }

        setSoftKeyPopupHidden(this.terminalId, true);
        softKeyHiddenByUs = true;
        renderFrame();

        synchronized (renderLock) {
            if (!visible) return false;
            if (this.refreshTimer != null) {
                try { this.refreshTimer.cancel(); } catch (Throwable ignored) {}
            }
            if (this.shiftBurstTimer != null) {
                try { this.shiftBurstTimer.cancel(); } catch (Throwable ignored) {}
            }
            // singleShot=true prevents ATIP TimerDispatcher queue pileups and >=50ms EventQueue stalls;
            // 45ms (~22 Hz) base timer pairs with V6.32 GPU gauge fast path; 25ms (~40 Hz) shift burst timer
            this.refreshTimer = new Timer(45L, true, new TimerSyncer(this));
            this.shiftBurstTimer = new Timer(25L, true, new TimerSyncer(this));
            this.refreshTimer.start();
        }
        diag("OPEN_OK");
        markLastOpenPersist(true);
        return true;
    }

    public void close() {
        close(true);
    }

    public void closeKeepMarker() {
        close(false);
    }

    private void close(boolean clearLastOpenMarker) {
        visible = false;
        anyVisible = false;
        lastFrameWallMs = 0L;
        inRenderFrame = false;
        renderEnterWallMs = 0L;
        committedShiftValid = false;
        clearReassertQueue();
        prevEngineRunning = false;
        prevRenderLive = false;
        prevRenderCalStage = Ds1State.CAL_IDLE;
        bootResumeGraceUntilMs = 0L;
        bootResumeMaxGraceUntilMs = 0L;
        bootResumeSystemPending = false;
        bootResumeOpenedAtMs = 0L;
        cornerDiskAttempted = false;
        try {
            ExternalGpsClient gcClose = app.getGpsClient();
            gcClose.setSignalMonitorEnabled(false);
            gcClose.setSignalCapturePaused(false);
        } catch (Throwable ignored) {}
        synchronized (renderLock) {
            app.onOverlayClosed();
            if (refreshTimer != null) {
                try { refreshTimer.cancel(); } catch (Throwable ignored) {}
                refreshTimer = null;
            }
            if (shiftBurstTimer != null) {
                try { shiftBurstTimer.cancel(); } catch (Throwable ignored) {}
                shiftBurstTimer = null;
            }
            if (rootComp != null) {
                try { rootComp.setOpacity(0.0f); } catch (Throwable ignored) {}
                if (hwg != null && attachedCompId >= 0) {
                    try { hwg.releaseDrawable(rootComp, attachedCompId); } catch (Throwable ignored) {}
                }
                attachedCompId = -1;
            }
        }
        openedScreen = null;
        openedFactoryName = null;
        openedOnMainMenu = false;
        systemHoldActive = false;
        try { app.getDs1().setSystemHoldHint(false); } catch (Throwable ignored) {}
        wasCameraActive = false;
        wasStandbySuspended = false;
        cameraSuspended = false;
        screenMismatchSinceMs = 0L;
        lastCameraActiveMs = 0L;
        lastWizardDetached = false;
        softKeyHiddenByUs = false;
        if (clearLastOpenMarker) {
            markLastOpenPersist(false);
        }
        int tid = this.terminalId;
        setSoftKeyPopupHidden(tid, false);
        requestRepaint();
    }

    private void markLastOpenPersist(boolean active) {
        FileOutputStream fos = null;
        try {
            Ds1Config cfg = app.getConfig();
            File marker = (cfg != null) ? cfg.getLastOpenMarkerFile() : null;
            if (marker == null) return;
            if (active) {
                if (marker.isFile()) return;
                File p = marker.getParentFile();
                if (p != null && !p.exists()) p.mkdirs();
                fos = new FileOutputStream(marker);
                fos.write("1\n".getBytes("ISO-8859-1"));
                fos.flush();
            } else if (marker.exists()) {
                marker.delete();
            }
        } catch (Throwable ignored) {
        } finally {
            if (fos != null) try { fos.close(); } catch (Throwable ignored2) {}
        }
    }

    private static void setSoftKeyPopupHidden(int tid, boolean hidden) {
        // Pure stock MMI uses Ds1RuntimeHook.dismissStrayPopups() rather than modified widget hooks.
    }

    private void releaseResourcesLocked() {
        if (hwg != null) {
            if (rootComp != null) {
                try { rootComp.setOpacity(0.0f); } catch (Throwable ignored) {}
                try { rootComp.clearDrawables(); } catch (Throwable ignored) {}
                if (attachedCompId >= 0) {
                    try { hwg.releaseDrawable(rootComp, attachedCompId); } catch (Throwable ignored) {}
                }
            }
            if (textPool != null) {
                for (int i = 0; i < textPool.length; i++) {
                    if (textPool[i] != null) destroyQuiet(textPool[i]);
                }
                textPool = null;
            }
            destroyQuiet(dynBmp);
            destroyQuiet(staticBmp);
            destroyQuiet(bgSolidBmp);
            destroyQuiet(bottomBarBmp); bottomBarBmp = null;
            destroyQuiet(bigDialBmp); bigDialBmp = null;
            destroyQuiet(dangerManifoldBmp); dangerManifoldBmp = null;
            for (int i = 0; i < 4; i++) { destroyQuiet(miniDialBmps[i]); miniDialBmps[i] = null; }
            for (int i = 0; i < 6; i++) { destroyQuiet(miniDial6Bmps[i]); miniDial6Bmps[i] = null; }
            for (int i = 0; i < 8; i++) {
                destroyQuiet(mapDialBmps[i]); mapDialBmps[i] = null;
                destroyQuiet(mapDialDimBmps[i]); mapDialDimBmps[i] = null;
            }
            for (int s = 0; s < 4; s++) {
                destroyQuiet(shiftBgTopBmps[s]); shiftBgTopBmps[s] = null;
                destroyQuiet(shiftBgBotBmps[s]); shiftBgBotBmps[s] = null;
                destroyQuiet(shiftFgTopBmps[s]); shiftFgTopBmps[s] = null;
                destroyQuiet(shiftFgBotBmps[s]); shiftFgBotBmps[s] = null;
                shiftStyleLoaded[s] = false;
                destroyQuiet(shiftCompactBgTopBmps[s]); shiftCompactBgTopBmps[s] = null;
                destroyQuiet(shiftCompactFgTopBmps[s]); shiftCompactFgTopBmps[s] = null;
                shiftCompactStyleLoaded[s] = false;
                destroyQuiet(shiftBotWideBgBmps[s]); shiftBotWideBgBmps[s] = null;
                destroyQuiet(shiftBotWideFgBmps[s]); shiftBotWideFgBmps[s] = null;
                shiftBotWideLoaded[s] = false;
                destroyQuiet(shiftLtrBgTopBmps[s]); shiftLtrBgTopBmps[s] = null;
                destroyQuiet(shiftLtrBgBotBmps[s]); shiftLtrBgBotBmps[s] = null;
                destroyQuiet(shiftLtrFgTopBmps[s]); shiftLtrFgTopBmps[s] = null;
                destroyQuiet(shiftLtrFgBotBmps[s]); shiftLtrFgBotBmps[s] = null;
                shiftLtrStyleLoaded[s] = false;
                destroyQuiet(shiftCompactLtrBgTopBmps[s]); shiftCompactLtrBgTopBmps[s] = null;
                destroyQuiet(shiftCompactLtrFgTopBmps[s]); shiftCompactLtrFgTopBmps[s] = null;
                shiftCompactLtrStyleLoaded[s] = false;
                destroyQuiet(shiftBotWideLtrBgBmps[s]); shiftBotWideLtrBgBmps[s] = null;
                destroyQuiet(shiftBotWideLtrFgBmps[s]); shiftBotWideLtrFgBmps[s] = null;
                shiftBotWideLtrLoaded[s] = false;
            }
            destroyActiveShiftSpritesLocked();
            committedShiftValid = false;
            destroyGaugeSpritesLocked();
            ds1PlatesLoaded = false;
            miniDial6Loaded = false;
            mapDialsLoaded = false;
            dangerPlateLoaded = false;
            lastDrawnCalFlashSeq = -1;
            destroyQuiet(rootComp);
        }
        if (reuseFillPaint != null) {
            try { reuseFillPaint.dispose(); } catch (Throwable ignored) {}
            reuseFillPaint = null;
        }
        if (reuseStrokePaint != null) {
            try { reuseStrokePaint.dispose(); } catch (Throwable ignored) {}
            reuseStrokePaint = null;
        }
        if (reuseRectPath != null) {
            try { reuseRectPath.dispose(); } catch (Throwable ignored) {}
            reuseRectPath = null;
        }
        if (reuseLinePath != null) {
            try { reuseLinePath.dispose(); } catch (Throwable ignored) {}
            reuseLinePath = null;
        }
        if (reusePolyPath != null) {
            try { reusePolyPath.dispose(); } catch (Throwable ignored) {}
            reusePolyPath = null;
        }
        for (int q = 0; q < 4; q++) {
            if (cornerComps[q] != null && rootComp != null) {
                try { cornerComps[q].clearDrawables(); } catch (Throwable ignored) {}
                try { rootComp.removeDrawable(cornerComps[q]); } catch (Throwable ignored) {}
                destroyQuiet(cornerComps[q]);
                cornerComps[q] = null;
            }
            if (cornerBmps[q] != null) {
                destroyQuiet(cornerBmps[q]);
                cornerBmps[q] = null;
            }
        }
        staticTextUsed = 0;
        lastDynTextEnd = 0;
        textCacheStr = null;
        textCacheColor = null;
        textCacheX = null;
        textCacheY = null;
        textCacheFont = null;
        textCacheWidth = null;
        textCacheVis = null;
        attachedCompId = -1;
        lastPlateVisKey = Long.MIN_VALUE;
        needInitialFullRepaint = true;
        dynBmp = null;
        staticBmp = null;
        bgSolidBmp = null;
        rootComp = null;
    }

    private static Bitmap createSolidBgBitmap(Graphics gfx, int argb) {
        Bitmap bmp = gfx.createBitmap(1, 1, 1, 9);
        if (bmp == null) return null;
        Graphics2D g = Graphics2D.getInstance();
        g.bindTarget(bmp);
        try {
            g.clear(argb);
        } finally {
            g.releaseTarget();
        }
        return bmp;
    }

    private void destroyQuiet(Drawable d) {
        if (d == null || hwg == null) return;
        try { hwg.destroyDrawable(d); } catch (Throwable ignored) {}
    }

    public void fireTimer(Timer timer) {
        if (!visible) return;
        synchronized (renderLock) {
            if (!visible || (timer != refreshTimer && timer != shiftBurstTimer)) return;
            tickCount++;
        }
        try {
            renderFrame();
        } finally {
            synchronized (renderLock) {
                if (visible) {
                    boolean wantFast = !app.isMapPopupOpen()
                            && !app.isUnitsModalOpen()
                            && !app.isCustomizeGaugesModalOpen()
                            && !app.isShiftModalOpen()
                            && !app.isDragSettingsModalOpen()
                            && !app.isCalibrationModalOpen()
                            && !app.isEthanolModalOpen()
                            && !framePostPullOpen
                            && app.getSpellerSlot() < 0
                            && app.getMapPresetSlot() < 0
                            && frameShiftArmed
                            && (frameShiftFastWatch
                                || frameShift == SportGaugesController.SHIFT_SWEEP
                                || frameShift == SportGaugesController.SHIFT_RED_FLASH);
                    Timer next = (wantFast && shiftBurstTimer != null) ? shiftBurstTimer : refreshTimer;
                    if (next != null) {
                        if (next == timer) {
                            try { next.restart(); } catch (Throwable ignored) {}
                        } else {
                            try { next.cancel(); } catch (Throwable ignored) {}
                            try {
                                next.start();
                            } catch (Throwable t1) {
                                try { next.restart(); } catch (Throwable ignored) {}
                            }
                        }
                    }
                }
            }
        }
    }

    public void cancelTimer(Timer timer) {
    }

    public void requestRepaint() {
        HMITerminalImpl term = this.terminal;
        if (term == null) return;
        try {
            IRootWindow rw = term.getRootWindow();
            if (rw != null) rw.repaint();
        } catch (Throwable ignored) {}
    }

    /**
     * When our full-screen rootComp is already painted and only dynamic HWG textures changed,
     * composite & swap directly via HWGManager instead of re-painting the hidden OEM screen underneath.
     */
    private void requestFastRepaint(boolean forceFull) {
        HMITerminalImpl term = this.terminal;
        HWGManager mgr = this.hwg;
        if (forceFull || !visible || cameraSuspended || mgr == null || !mgr.screenWasPainted()) {
            fullRepaintCount++;
            requestRepaint();
            return;
        }
        IRootWindow rw = (term != null) ? term.getRootWindow() : null;
        try {
            if (rw != null) {
                synchronized (rw) {
                    mgr.draw();
                    mgr.swapBuffers();
                }
            } else {
                mgr.draw();
                mgr.swapBuffers();
            }
            fastRepaintCount++;
        } catch (Throwable t) {
            fullRepaintCount++;
            requestRepaint();
        }
    }

    private static String safeFactoryName(de.audi.atip.hmi.view.Screen s) {
        if (s == null) return null;
        try {
            Object sf = s.getScreenFactory();
            return (sf != null) ? sf.getClass().getName() : s.getClass().getName();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String safeCurrentFactoryName(HMITerminalImpl term) {
        if (term == null) return null;
        try {
            IRootWindow rw = term.getRootWindow();
            return rw != null ? safeFactoryName(rw.getCurrentScreen()) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isCameraOrVideoActive(HMITerminalImpl term) {
        if (term == null) return false;
        return Ds1RuntimeHook.isCameraOrVideoScreen(term);
    }

    private void suspendOverlayLocked(boolean isCamera) {
        if (isCamera) {
            wasCameraActive = true;
            lastCameraActiveMs = System.currentTimeMillis();
        }
        cameraSuspended = true;
        clearReassertQueue();
        try {
            ExternalGpsClient gcSusp = app.getGpsClient();
            gcSusp.setSignalMonitorEnabled(false);
            gcSusp.setSignalCapturePaused(false);
        } catch (Throwable ignored) {}
        synchronized (renderLock) {
            if (rootComp != null) {
                try { rootComp.setOpacity(0.0f); } catch (Throwable ignored) {}
            }
        }
        if (softKeyHiddenByUs) {
            softKeyHiddenByUs = false;
            setSoftKeyPopupHidden(this.terminalId, false);
        }
    }

    private void resumeOverlay(HMITerminalImpl term, String reason) {
        if (!visible) return;
        try {
            IRootWindow rw = term != null ? term.getRootWindow() : null;
            if (rw != null && rw.getCurrentScreen() != null) {
                this.openedScreen = rw.getCurrentScreen();
                String cf = safeFactoryName(this.openedScreen);
                boolean curMm = Ds1RuntimeHook.getInstance().isCurrentScreenMainMenu(term);
                boolean keepSysHoldAnchor = this.systemHoldActive
                        && Ds1RuntimeHook.isSystemFactoryName(cf) && !curMm;
                if (!keepSysHoldAnchor) {
                    if (cf != null) this.openedFactoryName = cf;
                    this.openedOnMainMenu = curMm;
                    this.systemHoldActive = false;
                    try { app.getDs1().exitShutoffSilence(reason, true); } catch (Throwable ignored) {}
                    try { app.getDs1().setStandbySuspended(false); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        wasCameraActive = false;
        wasStandbySuspended = false;
        cameraSuspended = false;
        screenMismatchSinceMs = 0L;
        lastWizardDetached = false;
        diag("OVERLAY_RESUME reason=" + reason + " scr=" + safeCurrentFactoryName(term));
        synchronized (renderLock) {
            if (rootComp != null) {
                if (hwg != null && attachedCompId >= 0) {
                    try { hwg.releaseDrawable(rootComp, attachedCompId); } catch (Throwable ignored) {}
                    try { hwg.addDrawable(rootComp, 0, attachedCompId); } catch (Throwable ignored) {}
                }
                try { rootComp.setOpacity(1.0f); } catch (Throwable ignored) {}
                staticDirty = true;
                needInitialFullRepaint = true;
            }
        }
        softKeyHiddenByUs = true;
        setSoftKeyPopupHidden(this.terminalId, true);
        requestRepaint();
    }

    public boolean reassertOverlayTop(String reason) {
        HMITerminalImpl term = this.terminal;
        if (!visible || cameraSuspended || wasCameraActive || wasStandbySuspended) return false;
        if (term != null && (isCameraOrVideoActive(term) || Ds1RuntimeHook.isStandbyOrPowerScreen(term))) {
            return false;
        }
        boolean reattached = false;
        synchronized (renderLock) {
            if (visible && rootComp != null && hwg != null && attachedCompId >= 0) {
                try { hwg.releaseDrawable(rootComp, attachedCompId); } catch (Throwable ignored) {}
                try { hwg.addDrawable(rootComp, 0, attachedCompId); } catch (Throwable ignored) {}
                try { rootComp.setOpacity(1.0f); } catch (Throwable ignored) {}
                staticDirty = true;
                needInitialFullRepaint = true;
                reattached = true;
            }
        }
        if (reattached) {
            softKeyHiddenByUs = true;
            setSoftKeyPopupHidden(this.terminalId, true);
            scheduleReassertDelay(System.currentTimeMillis(), 600L);
            if (reason != null && reason.length() > 0) {
                diag("OVERLAY_REASSERT reason=" + reason);
            }
            requestRepaint();
        }
        return reattached;
    }

    public void onHostWizardDetached() {
        if (!visible) return;
        HMITerminalImpl term = this.terminal;
        boolean cam = isCameraOrVideoActive(term);
        long now = System.currentTimeMillis();
        if (!lastWizardDetached) {
            lastWizardDetached = true;
            diag("WIZ_DETACH cam=" + cam + " scr=" + safeCurrentFactoryName(term));
        }
        if (screenMismatchSinceMs == 0L) screenMismatchSinceMs = now;
        suspendOverlayLocked(cam);
    }

    public void onHostWizardRendered(HMITerminalImpl term) {
        if (!visible || !cameraSuspended) return;
        if (isCameraOrVideoActive(term)) return;
        if (lastWizardDetached || wasCameraActive) {
            resumeOverlay(term != null ? term : this.terminal, "WIZ_RET");
        }
    }

    public boolean autoCloseIfScreenChanged() {
        return autoCloseIfScreenChanged(false);
    }

    private boolean autoCloseIfScreenChanged(boolean skipCameraCheck) {
        if (!visible || openedScreen == null) return false;
        HMITerminalImpl term = this.terminal;
        if (term == null) return false;
        if (!skipCameraCheck && isCameraOrVideoActive(term)) {
            suspendOverlayLocked(true);
            return false;
        }
        if (!skipCameraCheck && Ds1RuntimeHook.isStandbyOrPowerScreen(term)) {
            wasStandbySuspended = true;
            try { app.disarmDragOnShutoff(); } catch (Throwable ignored) {}
            try { app.getDs1().setStandbySuspended(true); } catch (Throwable ignored) {}
            suspendOverlayLocked(false);
            return false;
        }
        if (wasStandbySuspended) {
            try {
                if (Ds1RuntimeHook.isStandbyOrPowerScreen(term)) {
                    return false;
                }
                IRootWindow rw = term.getRootWindow();
                de.audi.atip.hmi.view.Screen cur = rw != null ? rw.getCurrentScreen() : null;
                if (cur != null) {
                    String curFact = safeFactoryName(cur);
                    boolean curIsMainMenu = Ds1RuntimeHook.getInstance().isCurrentScreenMainMenu(term);
                    boolean sameFactory = openedFactoryName != null && openedFactoryName.equals(curFact)
                            && !(openedOnMainMenu && Ds1RuntimeHook.isSystemFactoryName(curFact) && !curIsMainMenu);
                    if ((!systemHoldActive && cur == openedScreen) || sameFactory) {
                        resumeOverlay(term, "STANDBY_EXIT");
                        return false;
                    }
                    diag("STANDBY_WAKE_SCR " + cur.getClass().getName() + " sf=" + curFact);
                    boolean sysStandby = Ds1RuntimeHook.isSystemFactoryName(curFact) && !curIsMainMenu;
                    Ds1RuntimeHook.getInstance().onAutoScreenClose(curFact, true, sysStandby ? cur : null);
                    return true;
                }
            } catch (Throwable ignored) {}
            return false;
        }
        if (wasCameraActive || cameraSuspended) {
            try {
                IRootWindow rw = term.getRootWindow();
                de.audi.atip.hmi.view.Screen cur = rw != null ? rw.getCurrentScreen() : null;
                if (cur == null) {
                    if (wasCameraActive) {
                        resumeOverlay(term, "CAM_EXIT");
                        try { app.getDs1().exitShutoffSilence("CAM_EXIT", true); } catch (Throwable ignored) {}
                        return false;
                    }
                } else {
                    String curFact = safeFactoryName(cur);
                    boolean curIsMainMenu = Ds1RuntimeHook.getInstance().isCurrentScreenMainMenu(term);
                    boolean sameFactory = openedFactoryName != null && openedFactoryName.equals(curFact)
                            && !(openedOnMainMenu && Ds1RuntimeHook.isSystemFactoryName(curFact) && !curIsMainMenu);
                    boolean backToSysCam = Ds1RuntimeHook.isSystemFactoryName(curFact)
                            && (!Ds1RuntimeHook.isSystemFactoryName(openedFactoryName) || openedOnMainMenu)
                            && !curIsMainMenu;
                    if ((wasCameraActive || (cameraSuspended && systemHoldActive)) && backToSysCam) {
                        if (wasCameraActive || !lastWizardDetached || (System.currentTimeMillis() - screenMismatchSinceMs) >= 120L) {
                            boolean fromCam = wasCameraActive;
                            this.systemHoldActive = true;
                            clearReassertQueue();
                            long nowCamSys = System.currentTimeMillis();
                            scheduleReassertBurst(nowCamSys, 600L, 1500L, 3200L);
                            scheduleReassertDelay(nowCamSys, 5000L);
                            try { app.getDs1().setSystemHoldHint(true); } catch (Throwable ignored) {}
                            try { app.disarmDragOnShutoff(); } catch (Throwable ignored) {}
                            diag("SCR_HOLD_SYS cur=" + cur.getClass().getName() + " sf=" + curFact);
                            resumeOverlay(term, fromCam ? "CAM_EXIT_SYS_HOLD" : "SCR_RET_SYS_HOLD");
                            return false;
                        }
                    } else if ((!systemHoldActive && cur == openedScreen) || sameFactory) {
                        if (wasCameraActive || !lastWizardDetached || (System.currentTimeMillis() - screenMismatchSinceMs) >= 120L) {
                            boolean fromCam = wasCameraActive;
                            resumeOverlay(term, fromCam ? "CAM_EXIT" : "SCR_RET");
                            if (fromCam) {
                                try { app.getDs1().exitShutoffSilence("CAM_EXIT", true); } catch (Throwable ignored) {}
                            }
                            return false;
                        }
                    } else if (wasCameraActive) {
                        wasCameraActive = false;
                    }
                }
            } catch (Throwable ignored) {}
        }
        try {
            IRootWindow rw = term.getRootWindow();
            if (rw != null) {
                de.audi.atip.hmi.view.Screen cur = rw.getCurrentScreen();
                if (cur != null && cur != openedScreen) {
                    String curFact = safeFactoryName(cur);
                    boolean curIsMainMenu = Ds1RuntimeHook.getInstance().isCurrentScreenMainMenu(term);
                    if (openedFactoryName != null && openedFactoryName.equals(curFact)
                            && !(openedOnMainMenu && Ds1RuntimeHook.isSystemFactoryName(curFact) && !curIsMainMenu)) {
                        this.openedScreen = cur;
                        this.systemHoldActive = false;
                        try {
                            app.getDs1().exitShutoffSilence(cameraSuspended ? "FACT_MATCH" : "FACT_REATTACH", true);
                        } catch (Throwable ignored) {}
                        screenMismatchSinceMs = 0L;
                        lastWizardDetached = false;
                        long nowReattach = System.currentTimeMillis();
                        clearReassertQueue();
                        scheduleReassertBurst(nowReattach, 600L, 1500L, 3200L);
                        scheduleReassertDelay(nowReattach, 5000L);
                        resumeOverlay(term, cameraSuspended ? "FACT_MATCH" : "FACT_REATTACH");
                        return false;
                    }
                    long now = System.currentTimeMillis();
                    boolean backToSystemStandby = Ds1RuntimeHook.isSystemFactoryName(curFact)
                            && (!Ds1RuntimeHook.isSystemFactoryName(openedFactoryName) || openedOnMainMenu)
                            && !curIsMainMenu;
                    if (backToSystemStandby) {
                        // V6.80: 1-click ignition off (engine off, MMI still on — including Cal Flash 10s wait)
                        // switches the underlying screen to non-Main-Menu SystemScreenFactory. Hold and re-assert
                        // Z-order on top instead of closing to the Car screen; OEM hardkeys still close immediately,
                        // and true standby/camera/nav/phone still suspend/close normally.
                        this.systemHoldActive = true;
                        this.openedScreen = cur;
                        this.screenMismatchSinceMs = 0L;
                        this.lastWizardDetached = false;
                        clearReassertQueue();
                        scheduleReassertBurst(now, 600L, 1500L, 3200L);
                        scheduleReassertDelay(now, 5000L);
                        try { app.getDs1().setSystemHoldHint(true); } catch (Throwable ignored) {}
                        try { app.disarmDragOnShutoff(); } catch (Throwable ignored) {}
                        diag("SCR_HOLD_SYS cur=" + cur.getClass().getName() + " sf=" + curFact);
                        resumeOverlay(term, "SCR_HOLD_SYS");
                        return false;
                    }
                    boolean sysHoldReturn = this.systemHoldActive
                            && !Ds1RuntimeHook.isStandbyOrPowerScreen(term)
                            && (curIsMainMenu || (curFact != null && curFact.indexOf("CarScreenFactory") >= 0));
                    if (sysHoldReturn) {
                        this.systemHoldActive = false;
                        this.openedScreen = cur;
                        this.openedFactoryName = curFact;
                        this.openedOnMainMenu = curIsMainMenu;
                        this.screenMismatchSinceMs = 0L;
                        this.lastWizardDetached = false;
                        clearReassertQueue();
                        scheduleReassertBurst(now, 600L, 1500L, 3200L);
                        scheduleReassertDelay(now, 5000L);
                        try {
                            app.getDs1().exitShutoffSilence("SYS_HOLD_RETURN", true);
                        } catch (Throwable ignored) {}
                        resumeOverlay(term, "SYS_HOLD_RETURN");
                        return false;
                    }
                    boolean delayedBootCarHandoff = bootResumeSystemPending
                            && Ds1RuntimeHook.isSystemFactoryName(openedFactoryName)
                            && !Ds1RuntimeHook.isSystemFactoryName(curFact)
                            && curFact != null && curFact.indexOf("CarScreenFactory") >= 0
                            && !Ds1RuntimeHook.isStandbyOrPowerScreen(term)
                            && (now - bootResumeOpenedAtMs) <= 300000L
                            && (Ds1KeyEventDistributor.getLastAnyKeyPressMs() < bootResumeOpenedAtMs);
                    if (((bootResumeGraceUntilMs > 0L && now < bootResumeGraceUntilMs) || delayedBootCarHandoff)
                            && !Ds1RuntimeHook.isStandbyOrPowerScreen(term)) {
                        this.openedScreen = cur;
                        this.openedFactoryName = curFact;
                        this.openedOnMainMenu = curIsMainMenu;
                        if (!Ds1RuntimeHook.isSystemFactoryName(curFact)) {
                            this.bootResumeSystemPending = false;
                        }
                        this.screenMismatchSinceMs = 0L;
                        this.lastWizardDetached = false;
                        long ext = now + 15000L;
                        this.bootResumeGraceUntilMs = (bootResumeMaxGraceUntilMs > 0L && ext > bootResumeMaxGraceUntilMs)
                                ? bootResumeMaxGraceUntilMs : ext;
                        resumeOverlay(term, "BOOT_REANCHOR");
                        diag(delayedBootCarHandoff ? ("BOOT_REANCHOR_DELAYED sf=" + curFact) : ("BOOT_REANCHOR sf=" + curFact));
                        return false;
                    }
                    if (screenMismatchSinceMs == 0L) {
                        screenMismatchSinceMs = now;
                        diag("SCR_SUSPEND cur=" + cur.getClass().getName() + " sf=" + curFact);
                    }
                    suspendOverlayLocked(false);
                    if ((now - screenMismatchSinceMs) < 1500L
                            || (lastCameraActiveMs > 0L && (now - lastCameraActiveMs) < 1500L)) {
                        return false;
                    }
                    diag("AUTO_CLOSE_SCR " + cur.getClass().getName() + " sf=" + curFact);
                    Ds1RuntimeHook.getInstance().onAutoScreenClose(curFact, false, cur);
                    return true;
                } else {
                    screenMismatchSinceMs = 0L;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void clearReassertQueue() {
        synchronized (reassertAtMs) {
            for (int i = 0; i < reassertAtMs.length; i++) {
                reassertAtMs[i] = 0L;
            }
        }
    }

    private void scheduleReassertDelay(long nowMs, long delayMs) {
        if (delayMs <= 0L) return;
        long target = nowMs + delayMs;
        synchronized (reassertAtMs) {
            for (int i = 0; i < reassertAtMs.length; i++) {
                long cur = reassertAtMs[i];
                if (cur > 0L && Math.abs(cur - target) < 80L) {
                    if (target < cur) reassertAtMs[i] = target;
                    return;
                }
            }
            int emptyIdx = -1;
            int latestIdx = 0;
            for (int i = 0; i < reassertAtMs.length; i++) {
                if (reassertAtMs[i] <= 0L) {
                    emptyIdx = i;
                    break;
                }
                if (reassertAtMs[i] > reassertAtMs[latestIdx]) latestIdx = i;
            }
            if (emptyIdx >= 0) {
                reassertAtMs[emptyIdx] = target;
            } else if (target < reassertAtMs[latestIdx]) {
                reassertAtMs[latestIdx] = target;
            }
        }
    }

    private void scheduleReassertBurst(long nowMs, long d1, long d2, long d3) {
        scheduleReassertDelay(nowMs, d1);
        scheduleReassertDelay(nowMs, d2);
        scheduleReassertDelay(nowMs, d3);
    }

    private boolean consumeDueReassert(long nowMs) {
        boolean due = false;
        synchronized (reassertAtMs) {
            for (int i = 0; i < reassertAtMs.length; i++) {
                if (reassertAtMs[i] > 0L && (nowMs >= reassertAtMs[i] || (reassertAtMs[i] - nowMs) > 10000L)) {
                    reassertAtMs[i] = 0L;
                    due = true;
                }
            }
        }
        return due;
    }

    public void recoverFromWakeOrStall(HMITerminalImpl term, String reason) {
        if (!visible || cameraSuspended || wasCameraActive) return;
        HMITerminalImpl t = (term != null) ? term : this.terminal;
        HWGManager nextHwg = null;
        try { nextHwg = (t != null) ? t.getHWGManager() : null; } catch (Throwable ignored) {}
        if (t == null || nextHwg == null || (this.hwg != null && nextHwg != this.hwg)) {
            diag("WAKE_CLOSE_MISMATCH " + reason);
            Ds1RuntimeHook.getInstance().onAutoScreenClose("WAKE_CLOSE_MISMATCH");
            return;
        }
        if (autoCloseIfScreenChanged(false)) return;
        this.lastFrameWallMs = System.currentTimeMillis();
        if (!visible) return;
        if (!cameraSuspended && !wasCameraActive && !wasStandbySuspended && screenMismatchSinceMs == 0L) {
            clearReassertQueue();
            resumeOverlay(t, reason);
        }
        synchronized (renderLock) {
            if (visible && this.refreshTimer != null) {
                try { this.refreshTimer.cancel(); } catch (Throwable ignored) {}
                try {
                    this.refreshTimer.start();
                } catch (Throwable t1) {
                    try { this.refreshTimer.restart(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    public void renderFrame() {
        HMITerminalImpl term = this.terminal;
        if (!visible) return;
        long nowWall = System.currentTimeMillis();
        renderEnterWallMs = nowWall;
        inRenderFrame = true;
        try {
        if (!cameraSuspended && !wasCameraActive && lastFrameWallMs > 0L && (nowWall - lastFrameWallMs) >= 6000L) {
            recoverFromWakeOrStall(term, "WAKE_GAP");
            if (!visible) return;
        }
        lastFrameWallMs = nowWall;
        boolean screenChecked = false;

        try {
            if (isCameraOrVideoActive(term)) {
                if (!wasCameraActive) {
                    diag("CAM_ACTIVE scr=" + safeCurrentFactoryName(term));
                }
                suspendOverlayLocked(true);
                return;
            }
            if (Ds1RuntimeHook.isStandbyOrPowerScreen(term)) {
                if (!wasStandbySuspended) {
                    diag("STANDBY_ACTIVE scr=" + safeCurrentFactoryName(term));
                    try { app.disarmDragOnShutoff(); } catch (Throwable ignored) {}
                }
                try { app.getDs1().setStandbySuspended(true); } catch (Throwable ignored) {}
                wasStandbySuspended = true;
                suspendOverlayLocked(false);
                return;
            }
            if (wasCameraActive || wasStandbySuspended || cameraSuspended) {
                if (autoCloseIfScreenChanged(true)) return;
                screenChecked = true;
                if ((tickCount % 5) == 0) Ds1RuntimeHook.dismissStrayPopups(term);
                if (cameraSuspended) return;
            }
        } catch (Throwable ignored) {}

        if (!screenChecked && autoCloseIfScreenChanged(true)) return;
        // V6.81: Execute queued Z-order reasserts strictly AFTER camera/standby/screen-mismatch guards
        if (visible && !cameraSuspended && !wasCameraActive && !wasStandbySuspended
                && screenMismatchSinceMs == 0L && consumeDueReassert(nowWall)) {
            synchronized (renderLock) {
                if (visible && rootComp != null && hwg != null && attachedCompId >= 0) {
                    try { hwg.releaseDrawable(rootComp, attachedCompId); } catch (Throwable ignored) {}
                    try { hwg.addDrawable(rootComp, 0, attachedCompId); } catch (Throwable ignored) {}
                    try { rootComp.setOpacity(1.0f); } catch (Throwable ignored) {}
                }
            }
            softKeyHiddenByUs = true;
            setSoftKeyPopupHidden(this.terminalId, true);
            requestRepaint();
        }
        if (staticDirty || (nowWall - lastPopupCheckMs) >= 350L) {
            lastPopupCheckMs = nowWall;
            Ds1RuntimeHook.dismissStrayPopups(term);
        }

        long t0 = System.currentTimeMillis();
        app.getDs1().copyLatestTelemetryInto(uiFrameScratch);
        Ds1Protocol.TelemetryFrame f = uiFrameScratch;
        Ds1DynoTracker tracker = app.getDs1().getDynoTracker();
        Ds1Config cfg = app.getConfig();
        SportGaugesController ctrl = app.getController();

        int tab = app.getActiveTab();
        int focus = app.getFocusIdx();
        int ds1St = app.getDs1().getState();
        if (ds1St == Ds1State.STATE_CONNECTED_STREAMING) {
            app.syncGraphStartedFromDs1();
        }
        lastDiagDs1State = ds1St;
        lastDiagDs1Hz = app.getDs1().getPacketsPerSec();
        boolean liveNow = (ds1St == Ds1State.STATE_CONNECTED_STREAMING);
        long fastRpmTs = liveNow ? app.getDs1().getFastRpmWallMs() : 0L;
        if (liveNow) {
            double fastRpmVal = app.getDs1().getFastRpm();
            if (fastRpmTs > f.receivedAtMs && !Double.isNaN(fastRpmVal)) {
                f.rpm = fastRpmVal;
                f.receivedAtMs = fastRpmTs;
            }
        }
        // V6.81: Re-assert overlay Z-order on in-place CarScreenFactory engine-off / MED17 stall / key-off flash wait
        if (!cameraSuspended && !wasCameraActive && !wasStandbySuspended && screenMismatchSinceMs == 0L) {
            int calStageNow = app.getDs1().getCalFlashStage();
            boolean rpmStallPause = !app.getDs1().isEcuOpHoldingTelemetry() && !app.getDs1().isEthanolOpBusy();
            if (liveNow && !Double.isNaN(f.rpm) && (fastRpmTs <= 0L || (t0 - fastRpmTs) < 450L) && f.rpm >= 450.0) {
                prevEngineRunning = true;
            } else if (prevEngineRunning && (!liveNow || Double.isNaN(f.rpm) || f.rpm < 250.0
                    || (rpmStallPause && fastRpmTs > 0L && (t0 - fastRpmTs) >= 450L))) {
                prevEngineRunning = false;
                scheduleReassertBurst(t0, 150L, 750L, 1600L);
            }
            if (prevRenderLive && !liveNow && (systemHoldActive || Double.isNaN(f.speedMph) || f.speedMph < 3.0)) {
                scheduleReassertBurst(t0, 150L, 750L, 1600L);
            }
            if (calStageNow == Ds1State.CAL_WAIT_IGN_OFF && prevRenderCalStage != Ds1State.CAL_WAIT_IGN_OFF) {
                scheduleReassertBurst(t0, 150L, 750L, 1600L);
            }
            prevRenderLive = liveNow;
            prevRenderCalStage = calStageNow;
        }
        long rows = app.getLogger().getRows();
        int curGraphSeq = app.getGraphSeq();
        refreshCachedClock(t0);
        int minuteNow = cachedClockMinute;
        boolean mapOpen = app.isMapPopupOpen();
        int mpSlot = app.getMapPresetSlot();
        int spSlot = app.getSpellerSlot();
        boolean unitsOpen = app.isUnitsModalOpen();
        boolean custOpen = app.isCustomizeGaugesModalOpen();
        boolean shiftOpen = app.isShiftModalOpen();
        boolean calOpen = app.isCalibrationModalOpen();
        boolean dragSetOpen = app.isDragSettingsModalOpen();
        int ethStage = app.getEthanolModalStage();
        boolean ethOpen = (ethStage > 0);
        int launchGaugeIdx = findCustomLaunchGaugeIndex(cfg);
        int lcTempClass = Ds1State.classifyLaunchGearOilTemp(f.gearboxOilTempF);
        boolean lcSyncing = app.getDs1().isLaunchSyncingUi();
        boolean lcTelemReady = app.getDs1().isLaunchTelemetryReadyForUi(t0);
        boolean lcEngineOk = !Double.isNaN(f.rpm) && f.rpm >= 450.0;
        boolean lcGboxPresent = !(app.getDs1().hasGearboxOilTempChannel() && Double.isNaN(f.gearboxOilTempF));
        boolean lcSynced = app.getDs1().isLaunchSynced(cfg.launchUnlockNm, cfg.launchBoostNm);
        boolean lcEffectOn = !(Ds1Config.clampLaunchUnlockNm(cfg.launchUnlockNm) == 0
                && Ds1Config.clampLaunchBoostNm(cfg.launchBoostNm) == 0);
        boolean lcOffAct = Ds1Config.LAUNCH_ACT_OFF.equals(Ds1Config.validLaunchActivationMode(cfg.launchActivationMode));
        boolean lcDoneBanner = app.getDs1().isLaunchManualDoneBannerActiveWall(t0);
        boolean lcHotCool = app.getDs1().isLaunchAutoHotCooldown();
        boolean lcStopped = Ds1State.isLaunchFrameStopped(f);
        boolean lcMapOk = (f.mapSlot >= 0 && f.mapSlot <= 3)
                || (f.mapSlot < 0 && !app.getDs1().hasMapSwitchChannel());
        boolean lcHoldNow = !lcOffAct && lcSynced && lcEffectOn && lcTelemReady && lcStopped
                && lcEngineOk && lcMapOk && lcGboxPresent
                && !Double.isNaN(f.brakeMpa) && f.brakeMpa >= Ds1State.LC_BOSCH_BRAKE_GATE_MPA
                && !Double.isNaN(f.pedalPct) && f.pedalPct >= 50.0;
        boolean lcSilentDisarm = app.getDs1().isLaunchManualSilentDisarm();
        int dragBannerCode = 0;
        if (tab == Ds1HwgApp.TAB_GAUGES && app.isDragBgArmed()) {
            int dSt = tracker.getDragUiState();
            dragBannerCode = (dSt == Ds1DynoTracker.DRAG_RUNNING) ? 3
                    : ((dSt == Ds1DynoTracker.DRAG_ARMED || dSt == Ds1DynoTracker.DRAG_ROLLING_1FT) ? 2 : 1);
        }
        int launchExtraKey = ((tab == Ds1HwgApp.TAB_GAUGES && launchGaugeIdx >= 0)
                ? ((lcStopped ? 1 : 0) | (lcMapOk ? 2 : 0) | (lcHoldNow ? 4 : 0) | (lcSilentDisarm ? 8 : 0)
                    | (lcTelemReady ? 16 : 0) | (lcEngineOk ? 32 : 0) | (lcGboxPresent ? 64 : 0)
                    | (lcSynced ? 128 : 0) | (lcEffectOn ? 256 : 0))
                : 0) | (dragBannerCode << 9);
        int launchGaugeKey = (tab == Ds1HwgApp.TAB_GAUGES && launchGaugeIdx >= 0)
                ? ((app.getDs1().getLaunchSeq() & 0x3F)
                    | (((Ds1Config.clampLaunchBoostNm(cfg.launchBoostNm) / Ds1Config.STEP_LAUNCH_BOOST_NM) & 0x1F) << 6)
                    | ((Ds1Config.launchUnlockSlot(cfg.launchUnlockNm) & 0x1F) << 11)
                    | (app.getDs1().isLaunchBank1Active() ? (1 << 16) : 0)
                    | (lcSyncing ? (1 << 17) : 0)
                    | (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(Ds1Config.validLaunchActivationMode(cfg.launchActivationMode)) ? (1 << 18) : 0)
                    | (Ds1Config.LAUNCH_ACT_OFF.equals(Ds1Config.validLaunchActivationMode(cfg.launchActivationMode)) ? (1 << 19) : 0)
                    | (lcDoneBanner ? (1 << 20) : 0)
                    | (((lcTempClass + 1) & 0x03) << 21)
                    | (((lcTempClass != Ds1State.LC_TEMP_OK || lcHotCool) && !Double.isNaN(f.gearboxOilTempF))
                        ? (((int) Math.round(f.gearboxOilTempF) & 0xFF) << 23) : 0)
                    | (lcHotCool ? (1 << 31) : 0))
                : 0;
        boolean postPullOpen = false;
        int postPullKey = 0;
        if (app.isPostPullSummaryVisible(t0) && tracker.copyLatestPullSummary(pullSummaryScratch)) {
            postPullOpen = true;
            int remSec = (int) Math.max(1L, ((cfg.getPostPullDurationMs() - (t0 - pullSummaryScratch.completedAtMs) + 999L) / 1000L));
            postPullKey = ((pullSummaryScratch.seq & 0xFFFF) << 6) | (remSec & 0x3F);
        }
        boolean anyModal = (spSlot >= 0 || mpSlot >= 0 || unitsOpen || custOpen || shiftOpen || dragSetOpen || calOpen || ethOpen || postPullOpen);
        int dragModalKey = (dragSetOpen ? 1 : 0)
                | ((app.getDragSettingsRow() & 0x0F) << 1)
                | (app.isDragSettingsEditing() ? (1 << 5) : 0);
        boolean ethAdj = app.getDs1().isManualEthanolAdjustable();
        int ethModalKey = (ethStage & 0x03)
                | ((app.getEthanolDraftPct() & 0x7F) << 2)
                | ((app.getEthanolConfirmBtn() & 0x01) << 9)
                | (ethAdj ? (1 << 10) : 0);
        int sCat = app.getSettingsCat();
        boolean sDrilled = app.isSettingsDrilledIn();
        boolean gStarted = app.isGraphStarted();
        boolean gExp = app.isGraphChannelsExpanded();
        int gCur = app.getGraphChannelCursor();
        boolean fv = app.isFocusHighlightVisible();
        int gaugeCount = Ds1Config.validGaugeCount(cfg.gaugeCount);
        int toolPage = app.getActiveToolPage();
        if (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DYNO) {
            if (app.consumeFreshDynoPullForView()) {
                lastDrawnToolStaticKey = -1;
            }
        }
        int toolConfirmAct = (tab == Ds1HwgApp.TAB_TOOLS) ? app.getToolConfirmAction() : 0;
        int calFlashSt = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_TUNE_MGR) ? app.getDs1().getCalFlashStage() : 0;
        int calFlashSeq = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_TUNE_MGR) ? app.getDs1().getCalFlashSeq() : 0;
        boolean wsConn = app.getDs1().isWsConnected();
        boolean ledConnected = liveNow || (ds1St == Ds1State.STATE_CONNECTING && wsConn && app.getDs1().isEcuOpHoldingTelemetry());
        int dtcSeq = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DTC) ? app.getDs1().getDtcOpSeq() : 0;
        int verSeq = app.getDs1().getVerSeq();
        int dirSeq = app.getDs1().getDirSeq();
        int failoverSeq = app.getDs1().getFailoverSeq();
        int toolStaticKey = (tab == Ds1HwgApp.TAB_TOOLS)
                ? (((toolPage + 2) & 0x0F)
                    | ((app.getToolsHubIdx() & 0x0F) << 4)
                    | ((app.getToolFocusIdx() & 0x0F) << 8)
                    | ((app.getToolSubTab() & 0x07) << 12)
                    | (app.isToolEditing() ? (1 << 15) : 0)
                    | (app.getDs1().isFailoverLatched() ? (1 << 16) : 0)
                    | ((app.getToolConfirmAction() & 0x07) << 18)
                    | ((app.getToolConfirmCursor() & 0x01) << 21)
                    | (app.isToolListMode() ? (1 << 22) : 0)
                    | (((app.getDynoSavedViewIdx() + 2) & 0x0F) << 23)
                    | (((app.getDragRecallIdx() + 2) & 0x07) << 27)
                    | (app.isDynoScrubActive() ? (1 << 30) : 0)
                    | (app.isDragBgArmed() ? (1 << 31) : 0))
                : 0;
        boolean dynoPickerOpen = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DYNO && app.isDynoPickerModalOpen());
        int dynoPickerMode = dynoPickerOpen ? app.getDynoPickerMode() : Ds1HwgApp.DYNO_PICKER_CLOSED;
        boolean dynoWeightOpen = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DYNO && app.isDynoWeightModalOpen());
        boolean metricWt = Ds1Config.isMetricWeight(cfg);
        boolean dragPickerOpen = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DRAG && app.isDragPickerModalOpen());
        boolean dynoCrankMode = Ds1Config.DYNO_MODE_CRANK.equals(Ds1Config.validDynoPowerMode(cfg.dynoPowerMode));
        boolean dynoUnitKw = "kw".equals(cfg.powerUnit);
        boolean dynoUnitNm = "Nm".equals(cfg.torqueUnit);
        int toolPickerKey = (tab == Ds1HwgApp.TAB_TOOLS)
                ? ((dynoPickerMode & 0x03)
                    | (dragPickerOpen ? (1 << 2) : 0)
                    | (((app.getDynoSavedViewIdx() + 2) & 0x1F) << 3)
                    | (((app.getDragRecallIdx() + 2) & 0x1F) << 8)
                    | (dynoCrankMode ? (1 << 13) : 0)
                    | (dynoWeightOpen ? (1 << 14) : 0)
                    | (metricWt ? (1 << 15) : 0))
                : 0;
        int lcBSlot = 0;
        int lcUSlot = 0;
        if (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DYNO) {
            toolPickerKey = toolPickerKey * 31 + ((app.getDynoCompareFirstIdx() + 2) & 0x1F);
            toolPickerKey = toolPickerKey * 31 + ((app.getDynoCompareSecondIdx() + 3) & 0x1F);
            toolPickerKey = toolPickerKey * 31 + ((dynoUnitKw ? 1 : 0) | (dynoUnitNm ? 2 : 0));
            if (!dynoWeightOpen) {
                toolPickerKey = toolPickerKey * 31 + Ds1Config.clampDynoWeightLbExact(cfg.dynoFullWeightLb);
            }
        }
        if (tab == Ds1HwgApp.TAB_TOOLS && (toolPage == Ds1HwgApp.TOOL_LAUNCH || toolPage == Ds1HwgApp.TOOL_HUB)) {
            Ds1State lcP = app.getDs1();
            lcBSlot = (Ds1Config.clampLaunchBoostNm(cfg.launchBoostNm) / Ds1Config.STEP_LAUNCH_BOOST_NM) & 0x1F;
            lcUSlot = Ds1Config.launchUnlockSlot(cfg.launchUnlockNm) & 0x1F;
            String am = Ds1Config.validLaunchActivationMode(cfg.launchActivationMode);
            int aBits = Ds1Config.LAUNCH_ACT_OFF.equals(am) ? 0 : (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(am) ? 2 : 1);
            toolPickerKey ^= (lcP.isLaunchBank1Active() ? (1 << 15) : 0)
                    ^ (lcP.isLaunchSyncingUi() ? (1 << 16) : 0)
                    ^ (lcP.isLaunchSynced(cfg.launchUnlockNm, cfg.launchBoostNm) ? (1 << 17) : 0)
                    ^ (aBits << 18)
                    ^ ("C".equals(cfg.tempUnit) ? (1 << 20) : 0)
                    ^ (lcP.isLaunchTelemetryReadyForUi(t0) ? (1 << 21) : 0)
                    ^ (lcP.isLaunchDs2ResumeStuck(t0) ? (1 << 22) : 0)
                    ^ ((lcP.getLaunchSeq() & 0x03) << 30);
        }
        int toolDynKey = (tab == Ds1HwgApp.TAB_TOOLS)
                ? ((app.getToolListIdx() & 0x3F)
                    | ((app.getToolListScroll() & 0x3F) << 6)
                    | ((app.getToolStatusSeq() & 0x3F) << 12)
                    | ((dtcSeq & 0x0F) << 18)
                    | ((calFlashSeq & 0x0F) << 22)
                    | ((calFlashSt & 0x0F) << 26)
                    | ((app.getToolCalModalBtn() & 0x01) << 30)
                    | (((tracker.getLatestRunId() ^ tracker.getRunCount()) & 0x01) << 31))
                : 0;
        if (dynoWeightOpen) {
            toolDynKey ^= ((Ds1Config.clampDynoWeightLbExact(cfg.dynoFullWeightLb) & 0x1FFF) << 15);
        }
        if (dynoPickerOpen) {
            toolDynKey = toolDynKey * 31 + (app.getDynoPickerCursor() & 0x3F);
            toolDynKey = toolDynKey * 31 + (dynoPickerMode & 0x03);
            toolDynKey = toolDynKey * 31 + ((app.getDynoComparePendingFirstIdx() + 2) & 0x1F);
        }
        if (dragPickerOpen) toolDynKey ^= ((app.getDragPickerCursor() & 0x3F) << 7);
        if (tab == Ds1HwgApp.TAB_TOOLS) toolDynKey ^= ((failoverSeq & 0x1F) << 13);
        if (tab == Ds1HwgApp.TAB_TOOLS && (toolPage == Ds1HwgApp.TOOL_LAUNCH || toolPage == Ds1HwgApp.TOOL_HUB)) {
            toolDynKey ^= (lcBSlot << 1)
                    ^ (lcUSlot << 6)
                    ^ ((app.getDs1().getLaunchSeq() & 0x3F) << 18);
        }

        int staticDs1Bucket = (ds1St == Ds1State.STATE_CONNECTED_STREAMING) ? 2
                : (ds1St == Ds1State.STATE_PAUSED_RELEASED ? 3 : 0);
        int staticKey = tab
                | (mapOpen ? (1 << 4) : 0)
                | ((spSlot + 2) << 5)
                | (sCat << 10)
                | (sDrilled ? (1 << 13) : 0)
                | (gStarted ? (1 << 14) : 0)
                | (tab == Ds1HwgApp.TAB_SETTINGS ? ((focus & 0x3F) << 15) : 0)
                | (app.isEditingSetting() ? (1 << 21) : 0)
                | (staticDs1Bucket << 22)
                | ((cfg.maxBoostPsi & 0x3F) << 25);
        int modalKey = ((mpSlot + 2) & 0x0F)
                | ((app.getMapPresetCursor() & 0x3F) << 4)
                | ((app.getSpellerCursor() & 0x3F) << 10)
                | (app.isSpellerLowercase() ? (1 << 16) : 0)
                | (calOpen ? (1 << 17) : 0)
                | (shiftOpen ? (1 << 18) : 0)
                | (unitsOpen ? (1 << 19) : 0)
                | (custOpen ? (1 << 20) : 0)
                | ((app.getUnitsModalRow() & 0x07) << 21)
                | ((app.getCustomizeGaugesRow() & 0x07) << 24)
                | (app.isCustomizeGaugesEditing() ? (1 << 27) : 0)
                | ((app.getShiftModalRow() & 0x0F) << 28);
        int shiftModalKey = shiftOpen
                ? (1
                    | ((app.getShiftModalRow() & 0x0F) << 1)
                    | (app.isShiftModalEditing() ? (1 << 5) : 0)
                    | (cfg.autoManualShiftEnabled ? (1 << 6) : 0)
                    | (cfg.miniTopShiftEnabled ? (1 << 7) : 0)
                    | (cfg.miniBottomShiftEnabled ? (1 << 8) : 0)
                    | ((shiftStyleToCode(Ds1Config.validShiftLightStyle(cfg.shiftLightStyle)) & 0x03) << 9)
                    | (Ds1Config.SHIFT_DIR_LTR.equals(Ds1Config.validShiftLightDirection(cfg.shiftLightDirection)) ? (1 << 11) : 0)
                    | (((cfg.shiftStartRpm / 100) & 0x7F) << 12)
                    | (((cfg.shiftPointRpm / 100) & 0x7F) << 19)
                    | (((cfg.shiftLeadMs / 50) & 0x0F) << 26)
                    | ((shiftGearOffsetToCode(Ds1Config.validShiftGearOffset(cfg.shiftGearOffset)) & 0x03) << 30))
                : 0;
        WheelSpeedCalibrator cal = app.getCalibrator();
        int calKey = calOpen
                ? ((cal.getState() & 0x0F)
                    | ((cal.getSampleCount() & 0xFF) << 4)
                    | (((int) ((t0 / 200L) & 0xFFL)) << 12))
                : 0;
        int dynKey = (focus & 0x3F)
                | (app.getMapPopupCursor() << 6)
                | (app.getSpellerCursor() << 10)
                | (app.getSelectedRunIdx() << 17)
                | (fv ? (1 << 22) : 0)
                | (gExp ? (1 << 23) : 0)
                | ((gCur & 0x0F) << 24)
                | ((app.getGraphPanOffset() & 0x1F) << 28);
        int scrubKey = (app.isGraphScrubActive() ? 1 : 0)
                | ((app.getGraphScrubPos() & 0x3FF) << 1)
                | ((app.getGraphPanOffset() & 0x7FF) << 11)
                | (app.isDynoScrubActive() ? (1 << 22) : 0)
                | (((app.getRawDynoCursorIdx() + 2) & 0xFF) << 23);
        boolean manualActive = liveNow && f != null && f.transManual;
        boolean cfgShiftFullEdge = cfg.autoManualShiftEnabled && manualActive;
        boolean cfgShiftTopCompact = !cfgShiftFullEdge && cfg.miniTopShiftEnabled;
        boolean cfgShiftBotCompact = !cfgShiftFullEdge && cfg.miniBottomShiftEnabled;
        int cfgShiftStyleCode = shiftStyleToCode(Ds1Config.validShiftLightStyle(cfg.shiftLightStyle));
        boolean cfgShiftLtr = Ds1Config.SHIFT_DIR_LTR.equals(Ds1Config.validShiftLightDirection(cfg.shiftLightDirection));
        if (!shiftOpen || !committedShiftValid) {
            committedShiftFullEdge = cfgShiftFullEdge;
            committedShiftTopCompact = cfgShiftTopCompact;
            committedShiftBotCompact = cfgShiftBotCompact;
            committedShiftStyleCode = cfgShiftStyleCode;
            committedShiftLtr = cfgShiftLtr;
            committedShiftValid = true;
        }
        boolean shiftFullEdge = committedShiftFullEdge;
        boolean shiftTopCompact = committedShiftTopCompact;
        boolean shiftBotCompact = committedShiftBotCompact;
        int shiftStyleCode = committedShiftStyleCode;
        boolean shiftLtr = committedShiftLtr;
        boolean shiftArmed = shiftFullEdge || shiftTopCompact || shiftBotCompact;
        int shiftPerSide = (shiftStyleCode == 2) ? 9 : 8;
        int shiftSteps = shiftLtr ? (shiftPerSide * 2) : shiftPerSide;
        int shift;
        double shiftProgress;
        if (shiftArmed) {
            shift = ctrl.evaluateShiftStateForcedArmed(f);
            shiftProgress = ctrl.evaluateShiftProgress(f, shiftSteps, true);
        } else {
            shift = SportGaugesController.SHIFT_NONE;
            shiftProgress = 0.0;
        }
        int shiftLit;
        if (shiftProgress <= 0.0) shiftLit = 0;
        else if (shiftProgress <= 1.0001) shiftLit = 1;
        else shiftLit = Math.min(shiftSteps, (int) Math.ceil(shiftProgress - 0.0001));
        int shiftQuant = shiftArmed ? (int) Math.round(shiftProgress * 20.0) : 0;
        boolean allRedFlash = (shift == SportGaugesController.SHIFT_RED_FLASH);
        int shiftStaticKey = (shiftFullEdge ? 1 : 0)
                | (shiftTopCompact ? (1 << 1) : 0)
                | (shiftBotCompact ? (1 << 2) : 0)
                | (shiftStyleCode << 3)
                | (shiftLtr ? (1 << 5) : 0);
        int graphStaticKey = computeGraphStaticKey(cfg);
        int gaugeSlotsKey = computeGaugeSlotsStaticKey(cfg);
        boolean shiftFastWatch = shiftArmed && liveNow && !Double.isNaN(f.rpm)
                && (f.rpm >= Math.max(2000, cfg.shiftStartRpm - 1500)
                    || (!Double.isNaN(f.pedalPct) && f.pedalPct >= 45.0)
                    || shift != SportGaugesController.SHIFT_ARMED);
        boolean oilNotReady = isOilNotReady(f, cfg, liveNow);
        boolean hideCorners = shiftFullEdge && (shiftStyleCode == 2);
        String[] alerts = ctrl.evaluateFaultAlerts(f);
        String foBanner = app.getDs1().getActiveFailoverBanner(t0);
        if (foBanner != null) {
            if (alerts.length == 0) {
                alerts = new String[] { foBanner };
            } else {
                String[] merged = new String[alerts.length + 1];
                merged[0] = foBanner;
                System.arraycopy(alerts, 0, merged, 1, alerts.length);
                alerts = merged;
            }
        }
        String alert = alerts.length > 0 ? alerts[0] : null;
        String statusStr = (tab == Ds1HwgApp.TAB_GAUGES)
                ? app.getDs1().getStatusDetail()
                : ((tab == Ds1HwgApp.TAB_SETTINGS && sCat == 0)
                    ? app.getDs1().getStatusDetail()
                    : "");
        String gpsStatusStr = (dragSetOpen && !calOpen)
                ? (app.getGpsClient().getStatusText()
                    + "|" + app.getCarGps().getStatusText(t0)
                    + "|" + (app.getGpsClient().hasFreshSpeed(t0) ? fixed(app.getGpsClient().getSpeedMph(), 1) : "--")
                    + "|" + (app.getCarGps().hasFreshSpeed(t0) ? fixed(app.getCarGps().getAutoHaversineMph(), 1) : "--")
                    + "|" + (tracker.isUsingGpsNow(t0) ? "G" : "W")
                    + "|" + (app.getGpsClient().hasFreshPacket(t0) ? (app.getGpsClient().isSignalGoodForTiming(t0) ? "2" : "1") : "0"))
                : (tab == Ds1HwgApp.TAB_TOOLS ? (tracker.isUsingGpsNow(t0) ? "G" : "W") : "");
        String exportStr = app.getLastExportMsg();
        String toolStatusStr = (tab == Ds1HwgApp.TAB_TOOLS) ? app.getToolStatusMsg() : "";
        boolean dragSigPaused = (!Double.isNaN(f.pedalPct) && f.pedalPct >= 65.0)
                || (shiftArmed && (shiftLit > 1 || allRedFlash))
                || tracker.isDragRunInProgress();
        boolean wantDragSigDraw = (visible && !cameraSuspended && !wasCameraActive
                && tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DRAG
                && !anyModal && !mapOpen && !dragPickerOpen && !dragSigPaused);
        boolean wantSigMon = wantDragSigDraw
                || (visible && !cameraSuspended && !wasCameraActive
                    && dragSetOpen && !calOpen && !dragSigPaused);
        ExternalGpsClient gpsCli = app.getGpsClient();
        gpsCli.setSignalCapturePaused(dragSigPaused);
        gpsCli.setSignalMonitorEnabled(wantSigMon);
        int dragSigKey = 0;
        boolean dragSigConnected = false;
        if (wantDragSigDraw) {
            boolean gpsEn = cfg.isGpsEnabled();
            boolean gpsRun = gpsCli.isRunning();
            boolean gpsFreshPkt = gpsCli.hasFreshPacket(t0);
            dragSigConnected = gpsEn && gpsRun && gpsFreshPkt;
            if (dragSigConnected) {
                int gpsSats = gpsCli.getFreshSatellites(t0);
                if (gpsSats < 0) gpsSats = 0;
                if (gpsSats > 63) gpsSats = 63;
                boolean sigGood = gpsCli.isSignalGoodForTiming(t0);
                dragSigKey = 1 | (sigGood ? 2 : 0) | (gpsSats << 2);
                if (dragSigKey != lastFormattedDragSigKey) {
                    lastFormattedDragSigKey = dragSigKey;
                    lastFormattedDragSigText = "Sig: " + gpsSats + " sat | " + (sigGood ? "Good" : "Bad");
                    lastFormattedDragSigColor = sigGood ? COL_GREEN : COL_RED;
                }
            }
        }
        boolean inActiveShiftBand = shiftArmed && liveNow && tab == Ds1HwgApp.TAB_GAUGES
                && !anyModal && !mapOpen
                && (shiftLit > 1 || allRedFlash
                    || (!Double.isNaN(f.rpm)
                        && (f.rpm >= Math.max(2500, cfg.shiftStartRpm - 600)
                            || (!Double.isNaN(f.pedalPct) && f.pedalPct >= 65.0))));
        boolean gaugeBandTickReady = !inActiveShiftBand
                || (lastDrawnTab != Ds1HwgApp.TAB_GAUGES)
                || ((t0 - lastGaugeDynDrawMs) >= 250L);
        boolean boostLive = (ds1St == Ds1State.STATE_CONNECTED_STREAMING && !Double.isNaN(f.boostPsi));
        double targetBoostDisp = boostLive ? f.boostPsi : 0.0;
        if (!dispBoostInit || !boostLive || inActiveShiftBand) {
            dispBoostPsi = targetBoostDisp;
            dispBoostInit = true;
        } else {
            double diff = targetBoostDisp - dispBoostPsi;
            if (Math.abs(diff) < 0.15) dispBoostPsi = targetBoostDisp;
            else dispBoostPsi += diff * 0.65;
        }
        boolean needleMoving = boostLive && !inActiveShiftBand && tab == Ds1HwgApp.TAB_GAUGES && !mapOpen && !anyModal && Math.abs(targetBoostDisp - dispBoostPsi) >= 0.15;

        boolean needStatic = false;
        boolean hideCornersChanged = (hideCorners != lastDrawnHideCorners);
        boolean shiftOnlyFastDone = false;
        boolean gaugeFastDone = false;
        boolean dragFastDone = false;
        synchronized (renderLock) {
            if (!visible || staticBmp == null || dynBmp == null) return;
            captureFactoryCornersLocked();
            int curWarnSig = updateAndHashStickyWarnings(alerts, t0);
            int curWarnCatSig = computeWarnCatSig(alerts, t0);
            boolean alertSame = (alert == null ? lastDrawnAlert == null : alert.equals(lastDrawnAlert));
            boolean statusSame = (statusStr == null ? lastDrawnStatus == null : statusStr.equals(lastDrawnStatus));
            boolean exportSame = (exportStr == null ? lastDrawnExport == null : exportStr.equals(lastDrawnExport));
            boolean toolStatusSame = toolStatusStr.equals(lastDrawnToolStatus);
            boolean gpsStatusSame = gpsStatusStr.equals(lastDrawnGpsStatus);
            // Pace TAB_GRAPH to 2 Hz (500ms); Drag to 5 Hz (200ms) idle / 4 Hz (250ms) active/WOT; Dyno to 2 Hz; static Tools/Settings to 1 Hz (1000ms)
            boolean graphTickReady = (lastDrawnTab != Ds1HwgApp.TAB_GRAPH) || ((t0 - lastGraphPlotDrawMs) >= 500L);
            boolean dragActivePaced = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DRAG && liveNow
                    && (tracker.isDragRunInProgress()
                        || (shiftArmed && (shiftLit > 1 || allRedFlash))
                        || (!Double.isNaN(f.pedalPct) && f.pedalPct >= 65.0)));
            long auxMinMs;
            if (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DRAG) {
                auxMinMs = dragActivePaced ? 250L : 200L;
            } else if (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DYNO) {
                auxMinMs = 500L;
            } else {
                auxMinMs = 1000L;
            }
            boolean postPullPaced = (tab == Ds1HwgApp.TAB_GAUGES && postPullOpen && !mapOpen);
            boolean auxTickReady = (lastDrawnTab != tab)
                    || (postPullPaced && (!lastDrawnAnyModal || postPullKey != lastDrawnPostPullKey))
                    || ((t0 - lastAuxTabDrawMs) >= auxMinMs);
            boolean dataChanged;
            if (tab == Ds1HwgApp.TAB_GRAPH) {
                dataChanged = (curGraphSeq != lastDrawnGraphSeq && (!gStarted || graphTickReady));
            } else if (((tab == Ds1HwgApp.TAB_TOOLS || tab == Ds1HwgApp.TAB_SETTINGS) && !anyModal && !mapOpen) || postPullPaced) {
                dataChanged = (f.receivedAtMs != lastDrawnTs) && auxTickReady;
            } else {
                dataChanged = (f.receivedAtMs != lastDrawnTs);
            }
            boolean rowsChanged = (tab == Ds1HwgApp.TAB_GRAPH)
                    && (rows != lastDrawnRows)
                    && (!gStarted || rows == 0L || graphTickReady);
            long effFlashStart = (allRedFlash && lastDrawnShift != SportGaugesController.SHIFT_RED_FLASH) ? t0 : shiftFlashStartMs;
            boolean flashOn = !allRedFlash || (effFlashStart <= 0L)
                    || (((Math.max(0L, t0 - effFlashStart) / 75L) & 1L) == 0L);
            boolean shiftChanged = (shift != lastDrawnShift)
                    || (shiftStaticKey != lastDrawnShiftStaticKey)
                    || (shiftQuant != lastDrawnShiftQuant)
                    || (allRedFlash && flashOn != lastDrawnFlashOn);
            boolean shiftNeedsDynFallback = shiftChanged && !shiftSpritesReady;
            boolean alertTickReady = (tab == Ds1HwgApp.TAB_GAUGES)
                    ? gaugeBandTickReady
                    : ((tab == Ds1HwgApp.TAB_TOOLS && !anyModal && !mapOpen) ? auxTickReady : true);
            boolean warnCatChanged = (curWarnCatSig != lastDrawnWarnCatSig);
            boolean alertRedraw = warnCatChanged
                    || ((alerts.length > 0 || !alertSame || curWarnSig != lastDrawnWarnSig) && alertTickReady);
            boolean nonShiftDirty = staticDirty || alertRedraw || needleMoving
                    || tab != lastDrawnTab
                    || staticKey != lastDrawnStaticKey
                    || dynKey != lastDrawnDynKey
                    || toolStaticKey != lastDrawnToolStaticKey
                    || toolPickerKey != lastDrawnToolPickerKey
                    || toolDynKey != lastDrawnToolDynKey
                    || toolConfirmAct != lastDrawnToolConfirm
                    || calFlashSt != lastDrawnCalFlashSt
                    || calFlashSeq != lastDrawnCalFlashSeq
                    || wsConn != lastDrawnWsConn
                    || ledConnected != lastDrawnLedConnected
                    || dragModalKey != lastDrawnDragModalKey
                    || verSeq != lastDrawnVerSeq
                    || dirSeq != lastDrawnDirSeq
                    || failoverSeq != lastDrawnFailoverSeq
                    || scrubKey != lastDrawnScrubKey
                    || modalKey != lastDrawnModalKey
                    || shiftModalKey != lastDrawnShiftModalKey
                    || anyModal != lastDrawnAnyModal
                    || calKey != lastDrawnCalKey
                    || ethModalKey != lastDrawnEthModalKey
                    || launchGaugeKey != lastDrawnLaunchGaugeKey
                    || launchExtraKey != lastDrawnLaunchExtraKey
                    || !gpsStatusSame
                    || (dragSigKey != lastDrawnDragSigKey && auxTickReady)
                    || ds1St != lastDrawnState
                    || (dataChanged && gaugeBandTickReady)
                    || rowsChanged
                    || shiftStaticKey != lastDrawnShiftStaticKey
                    || graphStaticKey != lastDrawnGraphStaticKey
                    || gaugeCount != lastDrawnGaugeCount
                    || gaugeSlotsKey != lastDrawnGaugeSlotsKey
                    || postPullKey != lastDrawnPostPullKey
                    || oilNotReady != lastDrawnOilNotReady
                    || minuteNow != lastDrawnMinute
                    || !statusSame
                    || !exportSame
                    || !toolStatusSame
                    || shiftNeedsDynFallback;
            if (!nonShiftDirty && !shiftChanged) {
                return;
            }
            frameAlerts = alerts;
            frameShift = shift;
            frameShiftArmed = shiftArmed;
            frameShiftFastWatch = shiftFastWatch;
            frameShiftFullEdge = shiftFullEdge;
            frameShiftTopCompact = shiftTopCompact;
            frameShiftBotCompact = shiftBotCompact;
            frameShiftStyleCode = shiftStyleCode;
            frameShiftLtr = shiftLtr;
            frameShiftLit = shiftLit;
            frameShiftProgress = shiftProgress;
            frameHideCorners = hideCorners;
            framePostPullOpen = postPullOpen;
            frameNowMs = t0;
            frameDragSigShow = dragSigConnected;
            frameDragSigText = dragSigConnected ? lastFormattedDragSigText : "";
            frameDragSigColor = lastFormattedDragSigColor;
            if (!nonShiftDirty && shiftChanged && shiftSpritesReady && !needInitialFullRepaint && !hideCornersChanged) {
                if (allRedFlash && lastDrawnShift != SportGaugesController.SHIFT_RED_FLASH) {
                    shiftFlashStartMs = t0;
                } else if (!allRedFlash) {
                    shiftFlashStartMs = 0L;
                }
                lastDrawnShift = shift;
                lastDrawnShiftLit = shiftLit;
                lastDrawnShiftQuant = shiftQuant;
                lastDrawnFlashOn = flashOn;
                updateShiftSpriteOpacitiesLocked(shiftArmed, shiftFullEdge, shiftTopCompact, shiftBotCompact,
                        shiftStyleCode, shiftLtr, shiftSteps, shiftProgress, allRedFlash, flashOn);
                shiftOnlyFastDone = true;
            } else {
            if (tab == Ds1HwgApp.TAB_GRAPH && (dataChanged || rowsChanged || staticDirty || lastDrawnTab != Ds1HwgApp.TAB_GRAPH)) {
                lastGraphPlotDrawMs = t0;
            } else if (((tab == Ds1HwgApp.TAB_TOOLS || tab == Ds1HwgApp.TAB_SETTINGS) || postPullPaced)
                    && (dataChanged || alertRedraw || staticDirty || lastDrawnTab != tab || dragSigKey != lastDrawnDragSigKey
                        || (postPullPaced && (!lastDrawnAnyModal || postPullKey != lastDrawnPostPullKey)))) {
                lastAuxTabDrawMs = t0;
            }
            if (tab == Ds1HwgApp.TAB_GAUGES && (dataChanged || alertRedraw || staticDirty || lastDrawnTab != Ds1HwgApp.TAB_GAUGES)) {
                lastGaugeDynDrawMs = t0;
            }

            boolean modalChanged = (anyModal != lastDrawnAnyModal)
                    || (ethOpen && (((ethModalKey & 0x03) != (lastDrawnEthModalKey & 0x03))
                        || (ethStage == 2 && ethModalKey != lastDrawnEthModalKey)))
                    || (dragSetOpen && dragModalKey != lastDrawnDragModalKey)
                    || ((spSlot >= 0 || mpSlot >= 0 || unitsOpen || custOpen || shiftOpen) && modalKey != lastDrawnModalKey)
                    || (shiftOpen && ((shiftModalKey & 0x3F) != (lastDrawnShiftModalKey & 0x3F)));
            needStatic = staticDirty || modalChanged || (tab != lastDrawnTab) || (staticKey != lastDrawnStaticKey)
                    || (toolStaticKey != lastDrawnToolStaticKey)
                    || (toolPickerKey != lastDrawnToolPickerKey)
                    || (toolConfirmAct != lastDrawnToolConfirm)
                    || (calFlashSeq != lastDrawnCalFlashSeq)
                    || (calFlashSt != 0 && !toolStatusSame)
                    || (calFlashSt != 0 && ((toolDynKey & (1 << 30)) != (lastDrawnToolDynKey & (1 << 30))))
                    || (calFlashSt != lastDrawnCalFlashSt)
                    || (tab == Ds1HwgApp.TAB_TOOLS && (toolPage == Ds1HwgApp.TOOL_TUNE_MGR || toolPage == Ds1HwgApp.TOOL_DTC) && wsConn != lastDrawnWsConn)
                    || (dragModalKey != lastDrawnDragModalKey)
                    || (shiftStaticKey != lastDrawnShiftStaticKey)
                    || (graphStaticKey != lastDrawnGraphStaticKey)
                    || (gaugeCount != lastDrawnGaugeCount)
                    || (!custOpen && gaugeSlotsKey != lastDrawnGaugeSlotsKey)
                    || (mapOpen && ((dynKey & (0xF << 6)) != (lastDrawnDynKey & (0xF << 6)) || f.mapSlot != lastMapDrawnSlot));
            if (mapOpen) lastMapDrawnSlot = f.mapSlot;
            updateDs1PlateVisibilityLocked(tab, mapOpen, anyModal, f.mapSlot, app.getMapPopupCursor(), gaugeCount,
                    shiftFullEdge, shiftTopCompact, shiftBotCompact, shiftStyleCode, shiftLtr);
            ensureActiveShiftSpritesLocked(shiftArmed, shiftFullEdge, shiftTopCompact, shiftBotCompact,
                    shiftStyleCode, shiftLtr);
            updateShiftSpriteOpacitiesLocked(shiftArmed, shiftFullEdge, shiftTopCompact, shiftBotCompact,
                    shiftStyleCode, shiftLtr, shiftSteps, shiftProgress, allRedFlash, flashOn);

            lastDrawnTab = tab;
            lastDrawnStaticKey = staticKey;
            lastDrawnDynKey = dynKey;
            lastDrawnToolStaticKey = toolStaticKey;
            lastDrawnToolPickerKey = toolPickerKey;
            lastDrawnToolDynKey = toolDynKey;
            lastDrawnToolConfirm = toolConfirmAct;
            lastDrawnCalFlashSt = calFlashSt;
            lastDrawnCalFlashSeq = calFlashSeq;
            lastDrawnWsConn = wsConn;
            lastDrawnLedConnected = ledConnected;
            lastDrawnHideCorners = hideCorners;
            lastDrawnDragModalKey = dragModalKey;
            lastDrawnVerSeq = verSeq;
            lastDrawnDirSeq = dirSeq;
            lastDrawnFailoverSeq = failoverSeq;
            lastDrawnScrubKey = scrubKey;
            lastDrawnModalKey = modalKey;
            lastDrawnShiftModalKey = shiftModalKey;
            lastDrawnAnyModal = anyModal;
            lastDrawnCalKey = calKey;
            lastDrawnEthModalKey = ethModalKey;
            lastDrawnLaunchGaugeKey = launchGaugeKey;
            lastDrawnLaunchExtraKey = launchExtraKey;
            lastDrawnGpsStatus = gpsStatusStr;
            lastDrawnDragSigKey = dragSigKey;
            lastDrawnState = ds1St;
            lastDrawnTs = f.receivedAtMs;
            lastDrawnGraphSeq = curGraphSeq;
            lastDrawnRows = rows;
            if (allRedFlash && lastDrawnShift != SportGaugesController.SHIFT_RED_FLASH) {
                shiftFlashStartMs = t0;
            } else if (!allRedFlash) {
                shiftFlashStartMs = 0L;
            }
            lastDrawnShift = shift;
            lastDrawnShiftStaticKey = shiftStaticKey;
            lastDrawnShiftLit = shiftLit;
            lastDrawnShiftQuant = shiftQuant;
            lastDrawnFlashOn = flashOn;
            lastDrawnGraphStaticKey = graphStaticKey;
            lastDrawnGaugeCount = gaugeCount;
            lastDrawnGaugeSlotsKey = gaugeSlotsKey;
            lastDrawnPostPullKey = postPullKey;
            lastDrawnOilNotReady = oilNotReady;
            lastDrawnWarnSig = curWarnSig;
            lastDrawnWarnCatSig = curWarnCatSig;
            lastDrawnAlert = alert;
            lastDrawnStatus = statusStr;
            lastDrawnExport = exportStr;
            lastDrawnToolStatus = toolStatusStr;
            lastDrawnMinute = minuteNow;
            staticDirty = false;

            Graphics2D g = Graphics2D.getInstance();

            if (needStatic) {
                resetAllTexts();
                float prevW = 1.0f;
                int prevCap = 5889;
                int prevJoin = 6145;
                g.bindTarget(staticBmp);
                try {
                    try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
                    try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
                    try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
                    g.setStrokeCapStyle(5889);
                    g.setStrokeLineJoinStyle(6145);
                    g.clear(0x00000000);
                    drawStaticShellAndDials(g, cfg);
                } catch (Throwable t) {
                    diag("STATIC_ERR " + t.toString());
                } finally {
                    try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
                    try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
                    try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
                    g.releaseTarget();
                }
                addStaticTexts(cfg);
                staticTextUsed = textUsed;
                lastDynTextEnd = staticTextUsed;
            } else {
                textUsed = staticTextUsed;
            }

            boolean canUseGaugeFast = (tab == Ds1HwgApp.TAB_GAUGES && !anyModal && !mapOpen
                    && !hideCornersChanged && alerts.length == 0 && curWarnSig == 0 && !fv
                    && !(frameShiftArmed && !shiftSpritesReady));
            boolean canUseDragFast = (tab == Ds1HwgApp.TAB_TOOLS && toolPage == Ds1HwgApp.TOOL_DRAG
                    && !anyModal && !mapOpen && !dragPickerOpen && !hideCornersChanged
                    && alerts.length == 0 && curWarnSig == 0
                    && !(frameShiftArmed && !shiftSpritesReady));
            if (canUseGaugeFast) {
                ensureGaugeSpritesLocked(gaugeCount);
            } else if (canUseDragFast) {
                ensureStatusBarSpritesLocked();
            }
            if (canUseGaugeFast && gaugeSpritesReady) {
                if (dangerManifoldBmp != null) {
                    try { dangerManifoldBmp.setOpacity(0.0f); } catch (Throwable ignored) {}
                }
                if (!dynBmpHiddenForFast) {
                    try { dynBmp.setOpacity(0.0f); } catch (Throwable ignored) {}
                    dynBmpHiddenForFast = true;
                }
                gaugeSpritesVisible = true;
                statusBarSpritesVisible = true;
                try {
                    drawGaugesDynamic(null, f, tracker, cfg, ctrl, liveNow);
                    drawStatusBarDynamic(null, f, cfg, ds1St, liveNow, ctrl);
                } catch (Throwable t) {
                    diag("GFAST_ERR " + t.toString());
                }
                hideUnusedDynTexts();
                gaugeFastDone = true;
            } else if (canUseDragFast && statusBarSpritesReady) {
                hideGaugeOnlySpritesLocked();
                if (dangerManifoldBmp != null) {
                    try { dangerManifoldBmp.setOpacity(0.0f); } catch (Throwable ignored) {}
                }
                if (!dynBmpHiddenForFast) {
                    try { dynBmp.setOpacity(0.0f); } catch (Throwable ignored) {}
                    dynBmpHiddenForFast = true;
                }
                statusBarSpritesVisible = true;
                try {
                    drawToolsDynamic(null, f, tracker, cfg, ctrl, liveNow);
                    drawStatusBarDynamic(null, f, cfg, ds1St, liveNow, ctrl);
                } catch (Throwable t) {
                    diag("DFAST_ERR " + t.toString());
                }
                hideUnusedDynTexts();
                dragFastDone = true;
            } else {
                hideGaugeSpritesLocked();
                float prevW = 1.0f;
                int prevCap = 5889;
                int prevJoin = 6145;
                g.bindTarget(dynBmp);
                dynDrawCountForTest++;
                try {
                    try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
                    try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
                    try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
                    g.setStrokeCapStyle(5889);
                    g.setStrokeLineJoinStyle(6145);
                    g.clear(0x00000000);
                    drawDynamicContents(g, f, tracker, cfg, ctrl);
                } catch (Throwable t) {
                    diag("DYN_ERR " + t.toString());
                } finally {
                    try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
                    try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
                    try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
                    g.releaseTarget();
                }
                hideUnusedDynTexts();
            }
            }
        }
        if (shiftOnlyFastDone) {
            long tRepStart = System.currentTimeMillis();
            requestFastRepaint(false);
            long tEnd = System.currentTimeMillis();
            long g2dMs = tRepStart - t0;
            long repMs = tEnd - tRepStart;
            long totMs = tEnd - t0;
            renderCount++;
            shiftOnlyRepaintCount++;
            lastG2dMs = g2dMs;
            totalG2dMs += g2dMs;
            if (g2dMs > maxG2dMs) maxG2dMs = g2dMs;
            lastRepaintMs = repMs;
            totalRepaintMs += repMs;
            if (repMs > maxRepaintMs) maxRepaintMs = repMs;
            lastRenderMs = totMs;
            if (totMs > maxRenderMs) maxRenderMs = totMs;
            if (totMs >= 33L) over33MsCount++;
            if (totMs >= 50L) over50MsCount++;
            return;
        }
        long tRepStart = System.currentTimeMillis();
        boolean forceFull = needInitialFullRepaint || hideCornersChanged;
        requestFastRepaint(forceFull);
        if (forceFull) needInitialFullRepaint = false;
        long tEnd = System.currentTimeMillis();
        long g2dMs = tRepStart - t0;
        long repMs = tEnd - tRepStart;
        long totMs = tEnd - t0;
        renderCount++;
        if (gaugeFastDone) gaugeFastRepaintCount++;
        if (dragFastDone) dragFastRepaintCount++;
        lastG2dMs = g2dMs;
        totalG2dMs += g2dMs;
        if (g2dMs > maxG2dMs) maxG2dMs = g2dMs;
        lastRepaintMs = repMs;
        totalRepaintMs += repMs;
        if (repMs > maxRepaintMs) maxRepaintMs = repMs;
        lastRenderMs = totMs;
        if (totMs > maxRenderMs) maxRenderMs = totMs;
        if (totMs >= 33L) over33MsCount++;
        if (totMs >= 50L) over50MsCount++;
        } finally {
            inRenderFrame = false;
            if (visible && !cameraSuspended && !wasCameraActive) {
                lastFrameWallMs = System.currentTimeMillis();
            }
        }
    }

    private void drawStaticShellAndDials(Graphics2D g, Ds1Config cfg) {
        int tab = app.getActiveTab();
        int focus = app.getFocusIdx();

        // Use genuine factory Car corner graphics when captured; fall back only if missing for a corner
        if (!frameHideCorners) {
            for (int q = 0; q < 4; q++) {
                if (cornerComps[q] == null) {
                    int cx = (q == 0 || q == 1) ? CORNER_INSET_X : (W - 196 - CORNER_INSET_X);
                    int cy = (q == 0 || q == 2) ? 41 : 401;
                    drawCornerBracket(g, cx, cy, 196, (q == 0 || q == 1));
                }
            }
        }

        boolean modalActive = (app.getSpellerSlot() >= 0 || app.getMapPresetSlot() >= 0 || app.isUnitsModalOpen()
                || app.isCustomizeGaugesModalOpen() || app.isShiftModalOpen() || app.isDragSettingsModalOpen()
                || app.isCalibrationModalOpen() || app.isEthanolModalOpen() || framePostPullOpen);
        if (app.isMapPopupOpen()) {
            // Circular DS1 MAP Switching page (fallback circles drawn only if PNG plates missing)
            if (mapDialBmps[0] == null) {
                for (int m = 0; m < 8; m++) {
                    drawCircleGaugeFrame(g, MAP_DIAL_XS[m % 4], MAP_DIAL_YS[m / 4], 65, COL_DIAL_BG, COL_SILVER, 2.0f);
                }
            }
        } else if (!modalActive && tab == Ds1HwgApp.TAB_GAUGES) {
            int gc = Ds1Config.validGaugeCount(cfg.gaugeCount);
            boolean leftBoost = (gc == 5 || gc == 6);
            int boostCx = leftBoost ? BOOST_CX_6 : BOOST_CX;
            int boostCy = leftBoost ? BOOST_CY_6 : BOOST_CY;
            // Main Boost Dial ticks (center bezel & face come from baked 1:1 big_dial_ds1.png when loaded)
            drawMainBoostDialStatic(g, boostCx, boostCy, BOOST_R, cfg);
            if (gc == 6) {
                for (int i = 0; i < 6; i++) {
                    int gx = GAUGE_MINI6_XS[i % 3];
                    int gy = GAUGE_MINI6_YS[i / 3];
                    if (miniDial6Bmps[0] == null) {
                        drawFilledCircle(g, gx, gy, MINI_DIAL_R_6, COL_DIAL_BG);
                        drawChromeBevelRing(g, gx, gy, 54.0f, 4.3f);
                    }
                }
            } else if (gc == 5) {
                for (int i = 0; i < 3; i++) {
                    int gx = GAUGE_MINI6_XS[i];
                    int gy = GAUGE_MINI6_YS[0];
                    if (miniDial6Bmps[0] == null) {
                        drawFilledCircle(g, gx, gy, MINI_DIAL_R_6, COL_DIAL_BG);
                        drawChromeBevelRing(g, gx, gy, 54.0f, 4.3f);
                    }
                }
                for (int i = 0; i < 2; i++) {
                    int gx = GAUGE_MINI5_BOT_XS[i];
                    int gy = GAUGE_MINI5_BOT_Y;
                    if (miniDialBmps[0] == null) {
                        drawFilledCircle(g, gx, gy, MINI_DIAL_R, COL_DIAL_BG);
                        drawChromeBevelRing(g, gx, gy, 66.0f, 4.5f);
                    }
                }
            } else {
                for (int i = 0; i < 4; i++) {
                    int gx = GAUGE_MINI_XS[i];
                    int gy = GAUGE_MINI_YS[i];
                    if (miniDialBmps[0] == null) {
                        drawFilledCircle(g, gx, gy, MINI_DIAL_R, COL_DIAL_BG);
                        drawChromeBevelRing(g, gx, gy, 66.0f, 4.5f);
                    }
                }
            }
        } else if (!modalActive && tab == Ds1HwgApp.TAB_GRAPH) {
            // Option 7 Graph Plot: WOT Lambda highlight band + 3-band grid + adjustable dashed Knock line + Left/Right axis pills
            drawBox(g, 16, 66, 582, 304, 0xFF050608, 0xFF22262F, 1.0f);
            if (cfg.graphLamZoneEnabled) {
                double nMin = Math.max(0.0, Math.min(1.0, (cfg.graphLamMin - 0.60) / 0.60));
                double nMax = Math.max(0.0, Math.min(1.0, (cfg.graphLamMax - 0.60) / 0.60));
                int yBandTop = Math.round(366.0f - (float) (nMax * 296.0));
                int yBandBot = Math.round(366.0f - (float) (nMin * 296.0));
                fillRect(g, 17, yBandTop, 580, Math.max(4, yBandBot - yBandTop), 0x2410B981);
            }
            if (cfg.graphGridLinesEnabled) {
                int[] minorYs = new int[] { 119, 218, 317 };
                for (int gi = 0; gi < minorYs.length; gi++) {
                    drawLine(g, 17, minorYs[gi], 597, minorYs[gi], 0xFF3A404B, 1.0f);
                }
                drawLine(g, 17, 169, 597, 169, 0xFF606875, 1.0f);
                drawLine(g, 17, 267, 597, 267, 0xFF606875, 1.0f);
            }
            if (cfg.graphKnockLineEnabled) {
                int yKnk = computeKnockLineY(cfg);
                for (int dx = 18; dx < 596; dx += 14) {
                    drawLine(g, dx, yKnk, Math.min(596, dx + 8), yKnk, 0x99F59E0B, 1.4f);
                }
                int knkLblY = computeKnockLabelY(yKnk);
                fillRect(g, 64, knkLblY, 68, 17, 0xD8120D04);
            }
            int leftCh = graphChannelIndexForAxis(cfg.graphLeftAxis);
            int rightCh = graphChannelIndexForAxis(cfg.graphRightAxis);
            int[] axisYs = new int[] { 70, 149, 251 };
            for (int ai = 0; ai < axisYs.length; ai++) {
                if (leftCh >= 0) fillRect(g, 20, axisYs[ai], 42, 18, 0xCC050609);
                if (rightCh >= 0) fillRect(g, 552, axisYs[ai], 42, 18, 0xCC050609);
            }
            drawBox(g, 606, 324, 86, 22, 0xFF101216, 0xFF353942, 1.0f);
            drawBox(g, 698, 324, 86, 22, 0xFF101216, 0xFF353942, 1.0f);
            drawBox(g, 606, 350, 178, 22, 0xFF101216, 0xFF353942, 1.0f);
        } else if (!modalActive && tab == Ds1HwgApp.TAB_TOOLS) {
            drawToolsStaticShell(g, cfg);
        } else if (!modalActive && tab == Ds1HwgApp.TAB_SETTINGS) {
            boolean drilled = app.isSettingsDrilledIn();
            int cat = app.getSettingsCat();
            for (int c = 0; c < Ds1HwgApp.SETTINGS_CAT_COUNT; c++) {
                int y = 66 + c * 58;
                boolean act = (cat == c);
                boolean fcat = (!drilled && focus == c);
                drawBox(g, 56, y, 224, 48, fcat ? 0xFF2B090C : (act ? 0xFF180709 : 0xFF0D0E12),
                        fcat || act ? COL_RED : 0xFF282C34, fcat ? 2.0f : 1.0f);
            }
            drawBox(g, 296, 66, 446, 314, 0xFF08090C, 0xFF22262E, 1.0f);
            int rows = app.settingsRowCount(cat);
            int maxDraw = Math.min(rows, 12);
            int startY = settingsRowStartY(cat, rows);
            int rowStep = settingsRowStep(cat, rows);
            int rowH = settingsRowHeight(cat, rows);
            for (int r = 0; r < maxDraw; r++) {
                int ry = startY + r * rowStep;
                boolean fr = (drilled && focus == r);
                boolean ed = (fr && app.isEditingSetting());
                drawBox(g, 304, ry, 430, rowH,
                        ed ? 0xFF3A2408 : (fr ? 0xFF2B090C : 0xFF0D0E12),
                        ed ? COL_AMBER : (fr ? COL_RED : 0xFF282C34), fr ? 2.0f : 1.0f);
            }
        }

        // Shrunk 38px Bottom Bar fallback (used only if baked bottom_bar_ds1.png was not loaded)
        if (bottomBarBmp == null) {
            drawMetallicStatusBarStatic(g, false);
        }

        if (app.isUnitsModalOpen()) {
            drawBox(g, 150, 72, 500, 310, 0xFF0A0C10, COL_RED, 2.0f);
            int uRow = app.getUnitsModalRow();
            for (int r = 0; r < 7; r++) {
                int ry = 114 + r * 32;
                boolean fr = (uRow == r);
                drawBox(g, 174, ry, 452, 27, fr ? 0xFF2B090C : 0xFF12151C, fr ? COL_RED : 0xFF282C34, fr ? 2.0f : 1.0f);
            }
        } else if (app.isCustomizeGaugesModalOpen()) {
            int slots = Ds1Config.validGaugeCount(cfg.gaugeCount);
            int totalRows = slots + 1;
            int modalTop = 70;
            int modalH = (slots == 6) ? 310 : ((slots == 5) ? 286 : 254);
            drawBox(g, 120, modalTop, 560, modalH, 0xFF0A0C10, COL_RED, 2.0f);
            int cRow = app.getCustomizeGaugesRow();
            boolean cEd = app.isCustomizeGaugesEditing();
            int rowStart = modalTop + 42;
            int rowStep = (slots == 6) ? 34 : ((slots == 5) ? 35 : 36);
            int rowH = (slots == 6) ? 28 : ((slots == 5) ? 29 : 30);
            for (int r = 0; r < totalRows; r++) {
                int ry = rowStart + r * rowStep;
                boolean fr = (cRow == r);
                boolean ed = (fr && cEd && r < slots);
                drawBox(g, 144, ry, 512, rowH,
                        ed ? 0xFF3A2408 : (fr ? 0xFF2B090C : 0xFF12151C),
                        ed ? COL_AMBER : (fr ? COL_RED : 0xFF282C34), fr ? 2.0f : 1.0f);
            }
        } else if (app.getEthanolModalStage() == 1) {
            drawBox(g, 160, 108, 480, 232, 0xFF0A0C10, COL_RED, 2.0f);
            drawBox(g, 280, 178, 240, 68, 0xFF1E080B, COL_RED, 2.0f);
        } else if (app.getEthanolModalStage() == 2) {
            drawBox(g, 130, 96, 540, 256, 0xFF0A0C10, COL_AMBER, 2.0f);
            drawLine(g, 150, 140, 650, 140, 0xFF3A2A10, 1.2f);
            int btn = app.getEthanolConfirmBtn();
            drawBox(g, 176, 260, 180, 42, btn == 0 ? 0xFF2B090C : 0xFF12151C, btn == 0 ? COL_RED : 0xFF282C34, btn == 0 ? 2.0f : 1.0f);
            drawBox(g, 444, 260, 180, 42, btn == 1 ? 0xFF3A2408 : 0xFF12151C, btn == 1 ? COL_AMBER : 0xFF282C34, btn == 1 ? 2.0f : 1.0f);
        } else if (app.isShiftModalOpen()) {
            drawBox(g, 120, 66, 560, 310, 0xFF0A0C10, COL_RED, 2.0f);
            int sRow = app.getShiftModalRow();
            boolean sEd = app.isShiftModalEditing();
            for (int r = 0; r < Ds1HwgApp.SHIFT_MODAL_ROW_COUNT; r++) {
                int ry = 100 + r * 31;
                boolean fr = (sRow == r);
                boolean ed = (fr && sEd && (r >= 4 && r <= 6));
                drawBox(g, 144, ry, 512, 27,
                        ed ? 0xFF3A2408 : (fr ? 0xFF2B090C : 0xFF12151C),
                        ed ? COL_AMBER : (fr ? COL_RED : 0xFF282C34), fr ? 2.0f : 1.0f);
            }
        } else if (app.isCalibrationModalOpen()) {
            drawBox(g, 90, 74, 620, 308, 0xFF0A0C10, COL_RED, 2.0f);
        } else if (app.isDragSettingsModalOpen()) {
            drawBox(g, 90, 66, 620, 316, 0xFF0A0C10, COL_RED, 2.0f);
            int dRow = app.getDragSettingsRow();
            boolean dEd = app.isDragSettingsEditing();
            for (int r = 0; r < 8; r++) {
                int ry = 102 + r * 26;
                boolean fr = (dRow == r);
                boolean ed = (fr && dEd && r == 5);
                drawBox(g, 112, ry, 576, 23,
                        ed ? 0xFF3A2408 : (fr ? 0xFF2B090C : 0xFF12151C),
                        ed ? COL_AMBER : (fr ? COL_RED : 0xFF282C34), fr ? 2.0f : 1.0f);
            }
            drawLine(g, 112, 314, 688, 314, 0xFF22262E, 1.0f);
        } else if (framePostPullOpen) {
            drawBox(g, 90, 92, 620, 268, 0xFF0A0C10, COL_RED, 2.0f);
            drawLine(g, 106, 134, 694, 134, 0xFF282D38, 1.2f);
        } else if (app.getMapPresetSlot() >= 0) {
            drawBox(g, 90, 68, 620, 322, 0xFF0A0C10, COL_RED, 2.0f);
            String[] presets = Ds1HwgApp.getMapPresets();
            int cur = app.getMapPresetCursor();
            for (int p = 0; p < presets.length; p++) {
                int col = p % 3;
                int row = p / 3;
                int kx = 114 + col * 194;
                int ky = 118 + row * 43;
                boolean fk = (cur == p);
                boolean isCustom = (p == presets.length - 1);
                int bg = fk ? COL_RED : (isCustom ? 0xFF1F1619 : 0xFF151820);
                int brd = fk ? COL_RED : (isCustom ? 0xFFB91C1C : 0xFF303542);
                drawBox(g, kx, ky, 184, 35, bg, brd, fk ? 2.0f : 1.0f);
            }
        } else if (app.getSpellerSlot() >= 0) {
            drawBox(g, 90, 74, 620, 316, 0xFF0A0C10, COL_RED, 2.0f);
            drawBox(g, 114, 114, 572, 36, 0xFF06070A, 0xFF3A3F4A, 1.5f);
            String chars = app.getActiveSpellerChars();
            int charLen = chars.length();
            int total = charLen + 4; // chars + abc/ABC + CLR + DEL + OK (44 keys = 4x11)
            int cur = app.getSpellerCursor();
            for (int k = 0; k < total; k++) {
                int col = k % 11;
                int row = k / 11;
                int kx = 112 + col * 53;
                int ky = 164 + row * 52;
                boolean fk = (cur == k);
                int bg = fk ? COL_RED : (k == charLen ? 0xFF182232 : 0xFF151820);
                int brd = fk ? COL_RED : (k == charLen ? 0xFF3B82F6 : 0xFF303542);
                drawBox(g, kx, ky, 47, 42, bg, brd, 1.0f);
            }
        }
    }

    private void drawCornerBracket(Graphics2D g, int x, int y, int len, boolean fadeRight) {
        fillRect(g, x, y, len, 3, COL_RED);
        if (fadeRight) {
            fillRect(g, x + len - 55, y, 55, 3, 0xFF881210);
        } else {
            fillRect(g, x, y, 55, 3, 0xFF881210);
        }
    }

    /**
     * Loads genuine factory Audi corner graphics (HMISystemD4/8089,8094,8099,8104.png or
     * live SoftKeyWidgetD4 bitmaps) and corner button LabelWidget font (Car screen Raise /
     * Car Systems / Set Individual / Owner's Manual), keeping symmetric clean corner positions.
     */
    private void captureFactoryCornersLocked() {
        if (hwg == null || rootComp == null) return;
        boolean allBmpsReady = true;
        for (int q = 0; q < 4; q++) {
            if (cornerComps[q] == null) { allBmpsReady = false; break; }
        }
        if (allBmpsReady && cachedCornerFont != null) {
            if (this.cornerFont == null) this.cornerFont = cachedCornerFont;
            return;
        }
        if (cachedCornerFont != null && this.cornerFont == null) {
            this.cornerFont = cachedCornerFont;
        }
        if ((cornerProbeTick++ % 8) != 0) return;

        try {
            // 1. Load all 4 genuine 196x15 factory corner bracket PNGs directly once if available
            if (!cornerDiskAttempted && gfx != null) {
                cornerDiskAttempted = true;
                for (int q = 0; q < 4; q++) {
                    if (cornerComps[q] != null) continue;
                    Bitmap diskBmp = loadCornerPngFromDisk(gfx, CORNER_IMG_IDS[q] + ".png");
                    if (isValidCornerBitmap(diskBmp)) {
                        attachCornerBitmapLocked(q, diskBmp);
                    }
                }
            }

            // 2. Capture genuine factory SoftKey LabelWidget font via pure-stock reflection
            if (cachedCornerFont == null && this.terminal != null) {
                Font f = Ds1RuntimeHook.findLiveSoftKeyFont(this.terminal);
                if (f != null) {
                    cachedCornerFont = f;
                    this.cornerFont = cachedCornerFont;
                    staticDirty = true;
                }
            }
            if (cachedCornerFont != null && this.cornerFont == null) {
                this.cornerFont = cachedCornerFont;
            }
            if (!cornerDiagLogged && (cornerComps[0] != null || cornerComps[1] != null || cachedCornerFont != null)) {
                cornerDiagLogged = true;
                StringBuffer sb = new StringBuffer("CORNER_CAP");
                for (int q = 0; q < 4; q++) {
                    sb.append(" q").append(q).append("=").append(cornerComps[q] != null ? "Y" : "N");
                }
                diag(sb.toString());
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isValidCornerBitmap(Bitmap bmp) {
        if (bmp == null) return false;
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        return bw >= 140 && bw <= 230 && bh >= 6 && bh <= 28;
    }

    private void attachCornerBitmapLocked(int q, Bitmap freshBmp) {
        int bw = freshBmp.getWidth() > 0 ? freshBmp.getWidth() : 196;
        int bh = freshBmp.getHeight() > 0 ? freshBmp.getHeight() : 15;
        if (cornerComps[q] != null) {
            try { cornerComps[q].clearDrawables(); } catch (Throwable ignored) {}
            try { rootComp.removeDrawable(cornerComps[q]); } catch (Throwable ignored) {}
            destroyQuiet(cornerComps[q]);
            cornerComps[q] = null;
        }
        if (cornerBmps[q] != null) {
            destroyQuiet(cornerBmps[q]);
            cornerBmps[q] = null;
        }
        Composite comp = hwg.getComposite(bw, bh);
        if (comp != null) {
            freshBmp.setPosition(0, 0);
            freshBmp.setOpacity(1.0f);
            comp.addDrawable(freshBmp, 0);
            comp.setModulateColor(0xFFFF2420);
            int px = (q >= 2) ? (W - bw - CORNER_INSET_X) : CORNER_INSET_X;
            int py = cachedCornerBmpY[q];
            comp.setPosition(px, py);
            comp.setOpacity(frameHideCorners ? 0.0f : 1.0f);
            rootComp.addDrawable(comp, 55);
            cornerBmps[q] = freshBmp;
            cornerComps[q] = comp;
            staticDirty = true;
        }
    }

    private static Bitmap loadCornerPngFromDisk(Graphics gfx, String filename) {
        String imgRoot = System.getProperty("ImageRoot");
        String[] roots = new String[] {
            imgRoot,
            "/mnt/mediadisk/ds1gauges/active-images",
            "/mnt/mediadisk/ds1gauges/images",
            "/lsd/images"
        };
        for (int i = 0; i < roots.length; i++) {
            String r = roots[i];
            if (r == null || r.length() == 0) continue;
            while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
            String full = r + "/HMISystemD4/" + filename;
            if (!(new File(full).isFile())) continue;
            try {
                Bitmap b = gfx.createBitmap(1, full, 0);
                if (b != null) return b;
            } catch (Throwable ignored) {}
            try {
                Method m = gfx.getClass().getMethod("createBitmap", new Class[] {
                    Integer.TYPE, String.class, Boolean.TYPE
                });
                Object res = m.invoke(gfx, new Object[] { new Integer(1), full, Boolean.FALSE });
                if (res instanceof Bitmap) return (Bitmap) res;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Bitmap invokeGetBitmapFresh(Object sk) {
        try {
            Class cls = sk.getClass();
            while (cls != null && !"java.lang.Object".equals(cls.getName())) {
                try {
                    Method m = cls.getDeclaredMethod("getBitmap", new Class[] {
                        Integer.TYPE, Integer.TYPE, Integer.TYPE, Boolean.TYPE
                    });
                    m.setAccessible(true);
                    Object b = m.invoke(sk, new Object[] {
                        new Integer(0), new Integer(3), new Integer(0), Boolean.FALSE
                    });
                    if (b instanceof Bitmap) return (Bitmap) b;
                } catch (NoSuchMethodException nsme) {}
                cls = cls.getSuperclass();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object readFieldHier(Object target, String name) {
        Class cls = target.getClass();
        while (cls != null) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (Throwable ignored) {}
            cls = cls.getSuperclass();
        }
        return null;
    }

    private static int readIntHier(Object target, String getter, String field, int defVal) {
        try {
            Method m = target.getClass().getMethod(getter, new Class[0]);
            Object res = m.invoke(target, new Object[0]);
            if (res instanceof Integer) return ((Integer) res).intValue();
        } catch (Throwable ignored) {}
        Object fv = readFieldHier(target, field);
        return (fv instanceof Integer) ? ((Integer) fv).intValue() : defVal;
    }

    private static boolean readBoolHier(Object target, String getter, String field, boolean defVal) {
        try {
            Method m = target.getClass().getMethod(getter, new Class[0]);
            Object res = m.invoke(target, new Object[0]);
            if (res instanceof Boolean) return ((Boolean) res).booleanValue();
        } catch (Throwable ignored) {}
        Object fv = readFieldHier(target, field);
        return (fv instanceof Boolean) ? ((Boolean) fv).booleanValue() : defVal;
    }

    private void loadDs1UiPlatesLocked() {
        if (ds1PlatesLoaded || gfx == null || rootComp == null) return;
        ds1PlatesLoaded = true;
        bottomBarBmp = loadA8d4Image("bottom_bar_ds1.png");
        if (bottomBarBmp != null) {
            bottomBarBmp.setPosition(0, 442);
            bottomBarBmp.setOpacity(1.0f);
            rootComp.addDrawable(bottomBarBmp, 50);
        }
        bigDialBmp = loadA8d4Image("big_dial_ds1.png");
        if (bigDialBmp != null) {
            bigDialBmp.setPosition(BOOST_CX - 150, BOOST_CY - 150);
            bigDialBmp.setOpacity(0.0f);
            rootComp.addDrawable(bigDialBmp, 75);
        }
        for (int i = 0; i < 4; i++) {
            miniDialBmps[i] = loadA8d4Image("mini_dial_ds1.png");
            if (miniDialBmps[i] != null) {
                miniDialBmps[i].setPosition(GAUGE_MINI_XS[i] - 70, GAUGE_MINI_YS[i] - 70);
                miniDialBmps[i].setOpacity(0.0f);
                rootComp.addDrawable(miniDialBmps[i], 75);
            }
        }
    }

    private void ensureMapDialPlatesLocked() {
        if (mapDialsLoaded || gfx == null || rootComp == null) return;
        mapDialsLoaded = true;
        for (int m = 0; m < 8; m++) {
            int mx = MAP_DIAL_XS[m % 4] - 67;
            int my = MAP_DIAL_YS[m / 4] - 67;
            mapDialBmps[m] = loadA8d4Image("map_dial_ds1.png");
            if (mapDialBmps[m] != null) {
                mapDialBmps[m].setPosition(mx, my);
                mapDialBmps[m].setOpacity(0.0f);
                rootComp.addDrawable(mapDialBmps[m], 75);
            }
            mapDialDimBmps[m] = loadA8d4Image("map_dial_dim_ds1.png");
            if (mapDialDimBmps[m] != null) {
                mapDialDimBmps[m].setPosition(mx, my);
                mapDialDimBmps[m].setOpacity(0.0f);
                rootComp.addDrawable(mapDialDimBmps[m], 75);
            }
        }
    }

    private void ensureDangerManifoldPlateLocked() {
        if (dangerPlateLoaded || gfx == null || rootComp == null) return;
        dangerPlateLoaded = true;
        dangerManifoldBmp = loadA8d4Image("danger_manifold_ds1.png");
        if (dangerManifoldBmp != null) {
            dangerManifoldBmp.setPosition(116, 90);
            dangerManifoldBmp.setOpacity(0.0f);
            rootComp.addDrawable(dangerManifoldBmp, 5);
        }
    }

    private void ensureMiniDial6PlatesLocked() {
        if (miniDial6Loaded || gfx == null || rootComp == null) return;
        miniDial6Loaded = true;
        for (int i = 0; i < 6; i++) {
            miniDial6Bmps[i] = loadA8d4Image("mini_dial_6_ds1.png");
            if (miniDial6Bmps[i] != null) {
                miniDial6Bmps[i].setPosition(GAUGE_MINI6_XS[i % 3] - 58, GAUGE_MINI6_YS[i / 3] - 58);
                miniDial6Bmps[i].setOpacity(0.0f);
                rootComp.addDrawable(miniDial6Bmps[i], 75);
            }
        }
    }

    private static int shiftStyleToCode(String style) {
        if (Ds1Config.SHIFT_STYLE_UNITRONIC.equals(style)) return 0;
        if (Ds1Config.SHIFT_STYLE_SLINE_WING.equals(style)) return 2;
        if (Ds1Config.SHIFT_STYLE_CLASSIC_F1.equals(style)) return 3;
        return 1; // 2e S-line Bevel default
    }

    private static int shiftGearOffsetToCode(String off) {
        if (Ds1Config.SHIFT_GEAR_OFFSET_MILD.equals(off)) return 1;
        if (Ds1Config.SHIFT_GEAR_OFFSET_SPORT.equals(off)) return 2;
        if (Ds1Config.SHIFT_GEAR_OFFSET_TRACK.equals(off)) return 3;
        return 0; // off default
    }

    private void ensureShiftStylePlatesLocked(int code) {
        if (code < 0 || code >= 4 || shiftStyleLoaded[code] || gfx == null || rootComp == null) return;
        shiftStyleLoaded[code] = true;
        String bgName = null;
        String fgName = null;
        int topY = 7;
        int botY = 407;
        if (code == 0) {
            bgName = "shift_2c_bg_ds1.png";
            topY = 7; botY = 406;
        } else if (code == 1) {
            bgName = "shift_2e_bg_ds1.png";
            fgName = "shift_2e_fg_ds1.png";
            topY = 7; botY = 407;
        } else if (code == 2) {
            bgName = "shift_2f_bg_ds1.png";
            fgName = "shift_2f_fg_ds1.png";
            topY = 9; botY = 403;
        } else {
            bgName = "shift_f1_bg_ds1.png";
            topY = 9; botY = 407;
        }
        shiftBgTopBmps[code] = loadA8d4Image(bgName);
        if (shiftBgTopBmps[code] != null) {
            shiftBgTopBmps[code].setPosition(0, topY);
            shiftBgTopBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftBgTopBmps[code], 45);
        }
        shiftBgBotBmps[code] = loadA8d4Image(bgName);
        if (shiftBgBotBmps[code] != null) {
            shiftBgBotBmps[code].setPosition(0, botY);
            shiftBgBotBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftBgBotBmps[code], 45);
        }
        if (fgName != null) {
            shiftFgTopBmps[code] = loadA8d4Image(fgName);
            if (shiftFgTopBmps[code] != null) {
                shiftFgTopBmps[code].setPosition(0, topY);
                shiftFgTopBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftFgTopBmps[code], 35);
            }
            shiftFgBotBmps[code] = loadA8d4Image(fgName);
            if (shiftFgBotBmps[code] != null) {
                shiftFgBotBmps[code].setPosition(0, botY);
                shiftFgBotBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftFgBotBmps[code], 35);
            }
        }
    }

    private Bitmap bakeMatchedShiftPlateLocked(int code, boolean isFg) {
        return bakeShiftPlateLocked(MATCHED_SHIFT_W, code, isFg, false, false);
    }

    private Bitmap bakeShiftPlateLocked(int width, int code, boolean isFg, boolean fullEdge, boolean leftToRight) {
        if (gfx == null) return null;
        Bitmap bmp = null;
        try {
            bmp = gfx.createBitmap(1, width, 28, 9);
        } catch (Throwable ignored) {}
        if (bmp == null) return null;
        Graphics2D g = Graphics2D.getInstance();
        float prevW = 1.0f;
        int prevCap = 5889;
        int prevJoin = 6145;
        g.bindTarget(bmp);
        try {
            try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
            try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
            try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
            g.setStrokeCapStyle(5889);
            g.setStrokeLineJoinStyle(6145);
            g.clear(0x00000000);
            drawStripLayout(g, code, width, 0, 0, fullEdge, leftToRight, 0, false, false,
                    !isFg, isFg && (code == 1 || code == 2), -1, -1, 0.0f, 0.0f, null);
        } catch (Throwable ignored) {
            destroyQuiet(bmp);
            bmp = null;
        } finally {
            try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
            try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
            try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
            g.releaseTarget();
        }
        return bmp;
    }

    private static int shiftRowBaseY(boolean isTop, boolean fullEdge, int code) {
        if (!fullEdge) return isTop ? 8 : 408;
        if (isTop) return (code == 2 || code == 3) ? 9 : 7;
        if (code == 0) return 406;
        if (code == 2) return 403;
        return 407;
    }

    private void destroyShiftLedArrayLocked(Bitmap[] arr) {
        if (arr == null) return;
        for (int i = 0; i < arr.length; i++) {
            Bitmap b = arr[i];
            if (b != null) {
                if (rootComp != null) {
                    try { rootComp.removeDrawable(b); } catch (Throwable ignored) {}
                }
                destroyQuiet(b);
                arr[i] = null;
            }
        }
    }

    private void destroyShiftRowFlashLocked(Bitmap flashBmp) {
        if (flashBmp != null) {
            if (rootComp != null) {
                try { rootComp.removeDrawable(flashBmp); } catch (Throwable ignored) {}
            }
            destroyQuiet(flashBmp);
        }
    }

    private void destroyShiftRowSpritesLocked(boolean isTop) {
        if (isTop) {
            destroyShiftLedArrayLocked(shiftTopLedA);
            destroyShiftLedArrayLocked(shiftTopLedB);
            for (int i = 0; i < 18; i++) shiftTopLedOp[i] = -1.0f;
            shiftTopStepCount = 0;
            destroyShiftRowFlashLocked(shiftFlashTopBmp);
            shiftFlashTopBmp = null;
            lastTopFlashOp = -1.0f;
            activeTopSpriteKey = Integer.MIN_VALUE;
        } else {
            destroyShiftLedArrayLocked(shiftBotLedA);
            destroyShiftLedArrayLocked(shiftBotLedB);
            for (int i = 0; i < 18; i++) shiftBotLedOp[i] = -1.0f;
            shiftBotStepCount = 0;
            destroyShiftRowFlashLocked(shiftFlashBotBmp);
            shiftFlashBotBmp = null;
            lastBotFlashOp = -1.0f;
            activeBotSpriteKey = Integer.MIN_VALUE;
        }
    }

    private void destroyActiveShiftSpritesLocked() {
        destroyShiftRowSpritesLocked(true);
        destroyShiftRowSpritesLocked(false);
        lastTopLeadAlpha = 0.0f;
        lastTopLitCount = 0;
        shiftSpritesReady = false;
    }

    private void destroyGaugeSpritesLocked() {
        if (boostDynBmp != null) {
            if (rootComp != null) {
                try { rootComp.removeDrawable(boostDynBmp); } catch (Throwable ignored) {}
            }
            destroyQuiet(boostDynBmp);
            boostDynBmp = null;
        }
        destroyMiniArcSpritesLocked();
        for (int i = 0; i < 3; i++) {
            if (statusLedBmps[i] != null) {
                if (rootComp != null) {
                    try { rootComp.removeDrawable(statusLedBmps[i]); } catch (Throwable ignored) {}
                }
                destroyQuiet(statusLedBmps[i]);
                statusLedBmps[i] = null;
            }
        }
        if (oilPillBmp != null) {
            if (rootComp != null) {
                try { rootComp.removeDrawable(oilPillBmp); } catch (Throwable ignored) {}
            }
            destroyQuiet(oilPillBmp);
            oilPillBmp = null;
        }
        lastBoostDynCx = -1;
        lastBoostDynCy = -1;
        lastBoostDynNeedle = Double.NaN;
        lastBoostDynPeak = Double.NaN;
        lastBoostDynTarget = Double.NaN;
        lastBoostDynMax = Double.NaN;
        lastBoostDynLive = false;
        lastStatusLedIdx = -1;
        lastStatusLedX = -1;
        lastOilPillVis = false;
        statusBarSpritesReady = false;
        statusBarSpritesVisible = false;
        gaugeSpritesReady = false;
        gaugeSpritesVisible = false;
        boostDynBmpShown = false;
        dynBmpHiddenForFast = false;
    }

    private void destroyMiniArcSpritesLocked() {
        for (int s = 0; s < 6; s++) {
            for (int k = 0; k < MINI_ARC_SEGS; k++) {
                Bitmap b = miniArcBmps[s][k];
                if (b != null) {
                    if (rootComp != null) {
                        try { rootComp.removeDrawable(b); } catch (Throwable ignored) {}
                    }
                    destroyQuiet(b);
                    miniArcBmps[s][k] = null;
                }
                miniArcOp[s][k] = -1.0f;
            }
        }
        bakedMiniGaugeCount = -1;
        bakedMiniPlateReady = false;
    }

    private void hideGaugeOnlySpritesLocked() {
        if (gaugeSpritesVisible) {
            if (boostDynBmp != null && boostDynBmpShown) {
                try { boostDynBmp.setOpacity(0.0f); } catch (Throwable ignored) {}
            }
            boostDynBmpShown = false;
            for (int s = 0; s < 6; s++) {
                for (int k = 0; k < MINI_ARC_SEGS; k++) {
                    if (miniArcBmps[s][k] != null && miniArcOp[s][k] != 0.0f) {
                        try { miniArcBmps[s][k].setOpacity(0.0f); } catch (Throwable ignored) {}
                    }
                    miniArcOp[s][k] = 0.0f;
                }
            }
            gaugeSpritesVisible = false;
        }
    }

    private void hideGaugeSpritesLocked() {
        hideGaugeOnlySpritesLocked();
        if (statusBarSpritesVisible) {
            for (int i = 0; i < 3; i++) {
                if (statusLedBmps[i] != null) {
                    try { statusLedBmps[i].setOpacity(0.0f); } catch (Throwable ignored) {}
                }
            }
            lastStatusLedIdx = -1;
            if (oilPillBmp != null && lastOilPillVis) {
                try { oilPillBmp.setOpacity(0.0f); } catch (Throwable ignored) {}
            }
            lastOilPillVis = false;
            statusBarSpritesVisible = false;
        }
        if (dynBmpHiddenForFast) {
            if (dynBmp != null) {
                try { dynBmp.setOpacity(1.0f); } catch (Throwable ignored) {}
            }
            dynBmpHiddenForFast = false;
        }
    }

    private Bitmap bakeStatusLedSpriteLocked(int dotCol, boolean withHalo) {
        if (gfx == null) return null;
        Bitmap bmp = null;
        try {
            bmp = gfx.createBitmap(1, 18, 18, 9);
        } catch (Throwable ignored) {}
        if (bmp == null) return null;
        Graphics2D g = Graphics2D.getInstance();
        g.bindTarget(bmp);
        try {
            g.clear(0x00000000);
            if (withHalo) {
                drawFilledCircle(g, 9, 9, 7, 0xFF134E29);
            }
            drawFilledCircle(g, 9, 9, 5, dotCol);
        } catch (Throwable ignored) {
            destroyQuiet(bmp);
            bmp = null;
        } finally {
            g.releaseTarget();
        }
        return bmp;
    }

    private Bitmap bakeOilPillSpriteLocked() {
        if (gfx == null) return null;
        Bitmap bmp = null;
        try {
            bmp = gfx.createBitmap(1, 158, 32, 9);
        } catch (Throwable ignored) {}
        if (bmp == null) return null;
        Graphics2D g = Graphics2D.getInstance();
        float prevW = 1.0f;
        int prevCap = 5889;
        int prevJoin = 6145;
        g.bindTarget(bmp);
        try {
            try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
            try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
            try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
            g.setStrokeCapStyle(5889);
            g.setStrokeLineJoinStyle(6145);
            g.clear(0x00000000);
            drawCircleGaugeFrame(g, 16, 16, 14, 0xFF2E86C1, 0xFF7DD3FC, 1.2f);
            drawCircleGaugeFrame(g, 140, 16, 14, 0xFF2E86C1, 0xFF7DD3FC, 1.2f);
            fillRect(g, 16, 2, 124, 28, 0xFF2E86C1);
            fillRect(g, 16, 2, 124, 1, 0xFF7DD3FC);
            fillRect(g, 16, 29, 124, 1, 0xFF7DD3FC);
            drawGearThermometerIcon(g, 44, 5, 0xFFE8F4FF);
        } catch (Throwable ignored) {
            destroyQuiet(bmp);
            bmp = null;
        } finally {
            try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
            try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
            try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
            g.releaseTarget();
        }
        return bmp;
    }

    private Bitmap bakeMiniArcWedgeLocked(int cx, int cy, int rArcMid, float arcW, int segIdx) {
        if (gfx == null) return null;
        double segStep = (2.0 * Math.PI) / MINI_ARC_SEGS;
        double aStart = 0.5 * Math.PI + (segIdx * segStep);
        double sweep = segStep + 0.012;
        double rIn = Math.max(4.0, rArcMid - (arcW * 0.5) - 2.0);
        double rOut = rArcMid + (arcW * 0.5) + 2.0;
        double minXd = 1e9, maxXd = -1e9, minYd = 1e9, maxYd = -1e9;
        for (int p = 0; p <= 4; p++) {
            double a = aStart + (sweep * p / 4.0);
            double ca = Math.cos(a);
            double sa = Math.sin(a);
            double x1 = cx + ca * rIn;
            double y1 = cy + sa * rIn;
            double x2 = cx + ca * rOut;
            double y2 = cy + sa * rOut;
            if (x1 < minXd) minXd = x1;
            if (x1 > maxXd) maxXd = x1;
            if (y1 < minYd) minYd = y1;
            if (y1 > maxYd) maxYd = y1;
            if (x2 < minXd) minXd = x2;
            if (x2 > maxXd) maxXd = x2;
            if (y2 < minYd) minYd = y2;
            if (y2 > maxYd) maxYd = y2;
        }
        int bx = Math.max(0, ((int) Math.floor(minXd)) - 1);
        int by = Math.max(0, ((int) Math.floor(minYd)) - 1);
        int bw = Math.max(8, Math.min(W - bx, ((int) Math.ceil(maxXd)) + 2 - bx));
        int bh = Math.max(8, Math.min(H - by, ((int) Math.ceil(maxYd)) + 2 - by));
        Bitmap bmp = null;
        try {
            bmp = gfx.createBitmap(1, bw, bh, 9);
        } catch (Throwable ignored) {}
        if (bmp == null) return null;
        Graphics2D g = Graphics2D.getInstance();
        float prevW = 1.0f;
        int prevCap = 5889;
        int prevJoin = 6145;
        g.bindTarget(bmp);
        try {
            try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
            try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
            try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
            g.setStrokeCapStyle(5888);
            g.setStrokeLineJoinStyle(6145);
            g.clear(0x00000000);
            drawArcSegments(g, cx - bx, cy - by, rArcMid, aStart, sweep, 4, 0xFFC41423, arcW);
        } catch (Throwable ignored) {
            destroyQuiet(bmp);
            bmp = null;
        } finally {
            try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
            try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
            try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
            g.releaseTarget();
        }
        if (bmp != null) {
            bmp.setPosition(bx, by);
            bmp.setOpacity(0.0f);
        }
        return bmp;
    }

    private void ensureStatusBarSpritesLocked() {
        if (gfx == null || rootComp == null) {
            statusBarSpritesReady = false;
            return;
        }
        if (statusLedBmps[0] == null) {
            statusLedBmps[0] = bakeStatusLedSpriteLocked(COL_RED, false);
            statusLedBmps[1] = bakeStatusLedSpriteLocked(COL_AMBER, false);
            statusLedBmps[2] = bakeStatusLedSpriteLocked(COL_GREEN, true);
            for (int i = 0; i < 3; i++) {
                if (statusLedBmps[i] != null) {
                    statusLedBmps[i].setOpacity(0.0f);
                    rootComp.addDrawable(statusLedBmps[i], 42);
                }
            }
            lastStatusLedIdx = -1;
            lastStatusLedX = -1;
        }
        if (oilPillBmp == null) {
            oilPillBmp = bakeOilPillSpriteLocked();
            if (oilPillBmp != null) {
                oilPillBmp.setPosition(636, 445);
                oilPillBmp.setOpacity(0.0f);
                rootComp.addDrawable(oilPillBmp, 42);
            }
            lastOilPillVis = false;
        }
        statusBarSpritesReady = (statusLedBmps[0] != null && statusLedBmps[1] != null
                && statusLedBmps[2] != null && oilPillBmp != null);
    }

    private void ensureGaugeSpritesLocked(int gc) {
        if (gfx == null || rootComp == null) {
            gaugeSpritesReady = false;
            statusBarSpritesReady = false;
            return;
        }
        int vc = Ds1Config.validGaugeCount(gc);
        boolean platesReady = (vc == 4) ? (miniDialBmps[0] != null) : (miniDial6Bmps[0] != null);
        if (boostDynBmp == null) {
            try {
                boostDynBmp = gfx.createBitmap(1, BOOST_DYN_SZ, BOOST_DYN_SZ, 9);
                if (boostDynBmp != null) {
                    boostDynBmp.setOpacity(0.0f);
                    rootComp.addDrawable(boostDynBmp, 42);
                }
            } catch (Throwable ignored) {
                boostDynBmp = null;
            }
        }
        ensureStatusBarSpritesLocked();
        if (bakedMiniGaugeCount != vc || bakedMiniPlateReady != platesReady) {
            destroyMiniArcSpritesLocked();
            boolean ok = true;
            for (int s = 0; s < vc && ok; s++) {
                int cx, cy, rArcMid;
                float arcW;
                if (vc == 6) {
                    cx = GAUGE_MINI6_XS[s % 3];
                    cy = GAUGE_MINI6_YS[s / 3];
                    rArcMid = (miniDial6Bmps[0] != null) ? 47 : (MINI_DIAL_R_6 - 6);
                    arcW = (miniDial6Bmps[0] != null) ? 8.0f : 4.5f;
                } else if (vc == 5) {
                    if (s < 3) {
                        cx = GAUGE_MINI6_XS[s];
                        cy = GAUGE_MINI6_YS[0];
                        rArcMid = (miniDial6Bmps[0] != null) ? 47 : (MINI_DIAL_R_6 - 6);
                        arcW = (miniDial6Bmps[0] != null) ? 8.0f : 4.5f;
                    } else {
                        cx = GAUGE_MINI5_BOT_XS[s - 3];
                        cy = GAUGE_MINI5_BOT_Y;
                        rArcMid = (miniDialBmps[0] != null) ? 57 : (MINI_DIAL_R - 6);
                        arcW = (miniDialBmps[0] != null) ? 9.0f : 4.5f;
                    }
                } else {
                    cx = GAUGE_MINI_XS[s];
                    cy = GAUGE_MINI_YS[s];
                    rArcMid = (miniDialBmps[0] != null) ? 57 : (MINI_DIAL_R - 6);
                    arcW = (miniDialBmps[0] != null) ? 9.0f : 4.5f;
                }
                for (int k = 0; k < MINI_ARC_SEGS; k++) {
                    Bitmap w = bakeMiniArcWedgeLocked(cx, cy, rArcMid, arcW, k);
                    if (w == null) {
                        ok = false;
                        break;
                    }
                    miniArcBmps[s][k] = w;
                    miniArcOp[s][k] = 0.0f;
                    rootComp.addDrawable(w, 42);
                }
            }
            if (ok) {
                bakedMiniGaugeCount = vc;
                bakedMiniPlateReady = platesReady;
            } else {
                destroyMiniArcSpritesLocked();
            }
        }
        gaugeSpritesReady = (boostDynBmp != null && statusBarSpritesReady && bakedMiniGaugeCount == vc);
    }

    private void updateBoostDynBmpLocked(int cx, int cy, int r, double needlePsi, double peakPsi,
                                         double targetPsi, double maxPsi, boolean live) {
        if (boostDynBmp == null) return;
        boolean posChanged = (cx != lastBoostDynCx || cy != lastBoostDynCy);
        if (posChanged) {
            boostDynBmp.setPosition(cx - BOOST_DYN_HALF, cy - BOOST_DYN_HALF);
        }
        if (!boostDynBmpShown) {
            boostDynBmp.setOpacity(1.0f);
            boostDynBmpShown = true;
        }
        boolean targetChanged;
        if (Double.isNaN(targetPsi) && Double.isNaN(lastBoostDynTarget)) {
            targetChanged = false;
        } else if (Double.isNaN(targetPsi) != Double.isNaN(lastBoostDynTarget)) {
            targetChanged = true;
        } else {
            targetChanged = Math.abs(targetPsi - lastBoostDynTarget) >= 0.15;
        }
        boolean valChanged = posChanged
                || (live != lastBoostDynLive)
                || Double.isNaN(lastBoostDynNeedle)
                || Math.abs(needlePsi - lastBoostDynNeedle) >= 0.05
                || Double.isNaN(lastBoostDynPeak)
                || Math.abs(peakPsi - lastBoostDynPeak) >= 0.05
                || Double.isNaN(lastBoostDynMax)
                || Math.abs(maxPsi - lastBoostDynMax) >= 0.1
                || targetChanged;
        if (!valChanged) return;

        lastBoostDynCx = cx;
        lastBoostDynCy = cy;
        lastBoostDynNeedle = needlePsi;
        lastBoostDynPeak = peakPsi;
        lastBoostDynTarget = targetPsi;
        lastBoostDynMax = maxPsi;
        lastBoostDynLive = live;

        Graphics2D g = Graphics2D.getInstance();
        float prevW = 1.0f;
        int prevCap = 5889;
        int prevJoin = 6145;
        g.bindTarget(boostDynBmp);
        try {
            try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
            try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
            try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
            g.setStrokeCapStyle(5889);
            g.setStrokeLineJoinStyle(6145);
            g.clear(0x00000000);
            drawBoostArcAndNeedle(g, BOOST_DYN_HALF, BOOST_DYN_HALF, r, needlePsi, peakPsi, targetPsi, maxPsi, live);
        } catch (Throwable t) {
            diag("BOOST_SPR_ERR " + t.toString());
        } finally {
            try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
            try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
            try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
            g.releaseTarget();
        }
    }

    private void drawBoostArcAndNeedle(Graphics2D g, int cx, int cy, int r, double needlePsi, double peakPsi,
                                       double targetPsi, double maxPsi, boolean live) {
        double a0 = 0.72 * Math.PI;
        double aZero = 1.24 * Math.PI;
        double a1 = 2.28 * Math.PI;
        double ba = mapBoostToAngle(needlePsi, a0, aZero, a1, maxPsi);

        float rChannelArc = 77.5f;
        float channelArcW = 8.0f;
        if (peakPsi > 0.2) {
            double peakAngle = mapBoostToAngle(peakPsi, a0, aZero, a1, maxPsi);
            double peakSweep = Math.max(0.03, peakAngle - a0);
            int peakSegs = Math.min(28, Math.max(5, (int) Math.ceil(peakSweep / 0.17)));
            drawArcSegments(g, cx, cy, rChannelArc, a0, peakSweep, peakSegs, 0xFF580501, channelArcW);
        }
        if (live) {
            double redSweep = Math.max(0.03, ba - a0);
            int redSegs = Math.min(28, Math.max(5, (int) Math.ceil(redSweep / 0.17)));
            drawArcSegments(g, cx, cy, rChannelArc, a0, redSweep, redSegs, 0xFFC41423, channelArcW);
            if (!Double.isNaN(targetPsi)) {
                double ta = mapBoostToAngle(targetPsi, a0, aZero, a1, maxPsi);
                drawArcSegments(g, cx, cy, rChannelArc, ta - 0.04, 0.08, 4, 0xFFFF948F, channelArcW);
            }
        }

        float cosA = (float) Math.cos(ba);
        float sinA = (float) Math.sin(ba);
        float bx = cx + cosA * 72.5f;
        float by = cy + sinA * 72.5f;
        float tipX = cx + cosA * (r - 11);
        float tipY = cy + sinA * (r - 11);
        float perpX = -sinA;
        float perpY = cosA;
        float baseHalf = 3.8f;
        float tipHalf = 1.1f;
        Path np = polyPath(8, 16);
        reuseNeedlePts[0] = bx + perpX * baseHalf;
        reuseNeedlePts[1] = by + perpY * baseHalf;
        reuseNeedlePts[2] = tipX + perpX * tipHalf;
        reuseNeedlePts[3] = tipY + perpY * tipHalf;
        reuseNeedlePts[4] = tipX - perpX * tipHalf;
        reuseNeedlePts[5] = tipY - perpY * tipHalf;
        reuseNeedlePts[6] = bx - perpX * baseHalf;
        reuseNeedlePts[7] = by - perpY * baseHalf;
        np.appendPolygon(reuseNeedlePts, true);
        g.setFill(fillPaint(0xFFC41423));
        g.fillPath(np);
    }

    private void updateMiniGaugeArcSpritesLocked(int slotIdx, double frac, double peakFrac) {
        if (slotIdx < 0 || slotIdx >= 6) return;
        double litF = (frac < 0.0) ? 0.0 : (Math.max(0.03, Math.min(1.0, frac)) * MINI_ARC_SEGS);
        double peakF = (peakFrac > frac && peakFrac > 0.01) ? (Math.min(1.0, peakFrac) * MINI_ARC_SEGS) : 0.0;
        for (int k = 0; k < MINI_ARC_SEGS; k++) {
            Bitmap b = miniArcBmps[slotIdx][k];
            if (b == null) continue;
            double actOp = litF - k;
            if (actOp < 0.0) actOp = 0.0;
            else if (actOp > 1.0) actOp = 1.0;
            double pkOp = 0.0;
            if (peakF > k) {
                double pf = peakF - k;
                if (pf > 1.0) pf = 1.0;
                pkOp = 0.40 * pf;
            }
            float op = (float) Math.max(actOp, pkOp);
            if (Math.abs(op - miniArcOp[slotIdx][k]) > 0.015f) {
                b.setOpacity(op);
                miniArcOp[slotIdx][k] = op;
            }
        }
    }

    private void updateStatusBarSpritesLocked(boolean live, int ds1St, int ledX, boolean oilNotReady) {
        int ledIdx = live ? 2 : (ds1St == Ds1State.STATE_CONNECTING ? 1 : 0);
        if (ledIdx != lastStatusLedIdx || ledX != lastStatusLedX) {
            for (int i = 0; i < 3; i++) {
                if (statusLedBmps[i] == null) continue;
                if (i == ledIdx) {
                    statusLedBmps[i].setPosition(ledX - 9, 452);
                    statusLedBmps[i].setOpacity(1.0f);
                } else {
                    statusLedBmps[i].setOpacity(0.0f);
                }
            }
            lastStatusLedIdx = ledIdx;
            lastStatusLedX = ledX;
        }
        if (oilPillBmp != null && oilNotReady != lastOilPillVis) {
            oilPillBmp.setOpacity(oilNotReady ? 1.0f : 0.0f);
            lastOilPillVis = oilNotReady;
        }
    }

    private void hideActiveShiftSpritesLocked() {
        for (int i = 0; i < shiftTopStepCount; i++) {
            if (shiftTopLedA[i] != null && shiftTopLedOp[i] != 0.0f) shiftTopLedA[i].setOpacity(0.0f);
            if (shiftTopLedB[i] != null && shiftTopLedOp[i] != 0.0f) shiftTopLedB[i].setOpacity(0.0f);
            shiftTopLedOp[i] = 0.0f;
        }
        for (int i = 0; i < shiftBotStepCount; i++) {
            if (shiftBotLedA[i] != null && shiftBotLedOp[i] != 0.0f) shiftBotLedA[i].setOpacity(0.0f);
            if (shiftBotLedB[i] != null && shiftBotLedOp[i] != 0.0f) shiftBotLedB[i].setOpacity(0.0f);
            shiftBotLedOp[i] = 0.0f;
        }
        if (shiftFlashTopBmp != null && lastTopFlashOp != 0.0f) shiftFlashTopBmp.setOpacity(0.0f);
        if (shiftFlashBotBmp != null && lastBotFlashOp != 0.0f) shiftFlashBotBmp.setOpacity(0.0f);
        lastTopFlashOp = 0.0f;
        lastBotFlashOp = 0.0f;
    }

    private Bitmap bakeShiftFlashSpriteLocked(int code, int stripW, boolean fullEdge, boolean ltr) {
        if (gfx == null) return null;
        Bitmap bmp = null;
        try {
            bmp = gfx.createBitmap(1, stripW, 32, 9);
        } catch (Throwable ignored) {}
        if (bmp == null) return null;
        Graphics2D g = Graphics2D.getInstance();
        float prevW = 1.0f;
        int prevCap = 5889;
        int prevJoin = 6145;
        g.bindTarget(bmp);
        try {
            try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
            try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
            try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
            g.setStrokeCapStyle(5889);
            g.setStrokeLineJoinStyle(6145);
            g.clear(0x00000000);
            // Bitmap is placed at rowY - 2, so local yShift = -2.0f shifts strip down +2 px
            drawStripLayout(g, code, stripW, 0, 0, fullEdge, ltr, 100, true, true, false, false,
                    -1, -1, 0.0f, -2.0f, null);
        } catch (Throwable ignored) {
            destroyQuiet(bmp);
            bmp = null;
        } finally {
            try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
            try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
            try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
            g.releaseTarget();
        }
        return bmp;
    }

    private Bitmap bakeSingleShiftLedLocked(int code, int stripW, boolean fullEdge, boolean ltr,
                                            int filterSide, int filterIdx, int originX, int rowY) {
        reuseLedBounds[0] = -1;
        reuseLedBounds[1] = -1;
        drawStripLayout(null, code, stripW, 0, 0, fullEdge, ltr, 100, false, false, false, false,
                filterSide, filterIdx, 0.0f, 0.0f, reuseLedBounds);
        if (reuseLedBounds[0] < 0 || reuseLedBounds[1] <= reuseLedBounds[0]) return null;
        int minX = Math.max(0, reuseLedBounds[0]);
        int maxX = Math.min(stripW, reuseLedBounds[1]);
        int bw = Math.max(8, maxX - minX);
        int bh = 28;
        Bitmap ledBmp = null;
        try {
            ledBmp = gfx.createBitmap(1, bw, bh, 9);
        } catch (Throwable ignored) {}
        if (ledBmp == null) return null;
        Graphics2D g = Graphics2D.getInstance();
        float prevW = 1.0f;
        int prevCap = 5889;
        int prevJoin = 6145;
        g.bindTarget(ledBmp);
        try {
            try { prevW = g.getStrokeWidth(); } catch (Throwable ignored) {}
            try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
            try { prevJoin = g.getStrokeLineJoinStyle(); } catch (Throwable ignored) {}
            g.setStrokeCapStyle(5889);
            g.setStrokeLineJoinStyle(6145);
            g.clear(0x00000000);
            activeStripLeadAlpha = 1.0f;
            drawStripLayout(g, code, stripW, 0, 0, fullEdge, ltr, 100, false, false, false, false,
                    filterSide, filterIdx, (float) minX, 0.0f, null);
        } catch (Throwable ignored) {
            destroyQuiet(ledBmp);
            ledBmp = null;
        } finally {
            activeStripLeadAlpha = 1.0f;
            try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
            try { g.setStrokeLineJoinStyle(prevJoin); } catch (Throwable ignored) {}
            try { g.setStrokeWidth(prevW); } catch (Throwable ignored) {}
            g.releaseTarget();
        }
        if (ledBmp == null) return null;
        ledBmp.setPosition(originX + minX, rowY);
        ledBmp.setOpacity(0.0f);
        rootComp.addDrawable(ledBmp, 38);
        return ledBmp;
    }

    private boolean buildShiftRowSpritesLocked(boolean isTop, int code, boolean fullEdge, boolean ltr) {
        int originX = fullEdge ? 0 : MATCHED_SHIFT_X;
        int stripW = fullEdge ? W : MATCHED_SHIFT_W;
        int rowY = shiftRowBaseY(isTop, fullEdge, code);
        int perSide = (code == 2) ? 9 : 8;
        int stepCount = ltr ? (perSide * 2) : perSide;
        Bitmap[] arrA = isTop ? shiftTopLedA : shiftBotLedA;
        Bitmap[] arrB = isTop ? shiftTopLedB : shiftBotLedB;
        float[] ops = isTop ? shiftTopLedOp : shiftBotLedOp;
        for (int i = 0; i < 18; i++) {
            arrA[i] = null;
            arrB[i] = null;
            ops[i] = 0.0f;
        }
        for (int k = 0; k < stepCount; k++) {
            if (ltr) {
                Bitmap b = bakeSingleShiftLedLocked(code, stripW, fullEdge, true, -1, k, originX, rowY);
                if (b == null) {
                    destroyShiftLedArrayLocked(arrA);
                    return false;
                }
                arrA[k] = b;
            } else {
                Bitmap bL = bakeSingleShiftLedLocked(code, stripW, fullEdge, false, 0, k, originX, rowY);
                Bitmap bR = (bL != null) ? bakeSingleShiftLedLocked(code, stripW, fullEdge, false, 1, k, originX, rowY) : null;
                if (bL == null || bR == null) {
                    if (bL != null) {
                        try { rootComp.removeDrawable(bL); } catch (Throwable ignored) {}
                        destroyQuiet(bL);
                    }
                    if (bR != null) {
                        try { rootComp.removeDrawable(bR); } catch (Throwable ignored) {}
                        destroyQuiet(bR);
                    }
                    destroyShiftLedArrayLocked(arrA);
                    destroyShiftLedArrayLocked(arrB);
                    return false;
                }
                arrA[k] = bL;
                arrB[k] = bR;
            }
        }
        Bitmap flash = bakeShiftFlashSpriteLocked(code, stripW, fullEdge, ltr);
        if (flash == null) {
            destroyShiftLedArrayLocked(arrA);
            destroyShiftLedArrayLocked(arrB);
            return false;
        }
        flash.setPosition(originX, rowY - 2);
        flash.setOpacity(0.0f);
        rootComp.addDrawable(flash, 37);
        if (isTop) {
            shiftTopStepCount = stepCount;
            shiftFlashTopBmp = flash;
            lastTopFlashOp = 0.0f;
        } else {
            shiftBotStepCount = stepCount;
            shiftFlashBotBmp = flash;
            lastBotFlashOp = 0.0f;
        }
        shiftLedBakeCountForTest++;
        return true;
    }

    private void preloadActiveShiftStyleLocked() {
        Ds1Config cfg = app.getConfig();
        if (cfg == null || gfx == null || rootComp == null) return;
        boolean autoMan = cfg.autoManualShiftEnabled;
        boolean miniTop = cfg.miniTopShiftEnabled;
        boolean miniBot = cfg.miniBottomShiftEnabled;
        if (!autoMan && !miniTop && !miniBot) return;
        int code = shiftStyleToCode(Ds1Config.validShiftLightStyle(cfg.shiftLightStyle));
        boolean ltr = Ds1Config.SHIFT_DIR_LTR.equals(Ds1Config.validShiftLightDirection(cfg.shiftLightDirection));
        if (autoMan) {
            if (ltr) ensureShiftLtrStylePlatesLocked(code);
            else ensureShiftStylePlatesLocked(code);
        }
        if (miniTop) {
            if (ltr) ensureCompactShiftLtrStylePlatesLocked(code);
            else ensureCompactShiftStylePlatesLocked(code);
        }
        if (miniBot) {
            if (ltr) ensureBotWideShiftLtrStylePlatesLocked(code);
            else ensureBotWideShiftStylePlatesLocked(code);
        }
        boolean preFull = autoMan && !miniTop && !miniBot;
        boolean preTopComp = !preFull && miniTop;
        boolean preBotComp = !preFull && miniBot;
        ensureActiveShiftSpritesLocked(true, preFull, preTopComp, preBotComp, code, ltr);
    }

    private void ensureActiveShiftSpritesLocked(boolean shiftArmed, boolean fullEdge, boolean topCompact,
                                                boolean botCompact, int code, boolean ltr) {
        if (!shiftArmed) {
            if (shiftSpritesReady) hideActiveShiftSpritesLocked();
            return;
        }
        if (gfx == null || rootComp == null) {
            shiftSpritesReady = false;
            return;
        }
        boolean needTop = fullEdge || topCompact;
        boolean needBot = fullEdge || botCompact;
        int wantTopKey = needTop ? ((fullEdge ? 1 : 0) | ((code & 0x07) << 1) | (ltr ? (1 << 4) : 0)) : Integer.MIN_VALUE;
        int wantBotKey = needBot ? ((fullEdge ? 1 : 0) | ((code & 0x07) << 1) | (ltr ? (1 << 4) : 0)) : Integer.MIN_VALUE;
        if (needTop) {
            if (activeTopSpriteKey != wantTopKey) {
                destroyShiftRowSpritesLocked(true);
                if (!buildShiftRowSpritesLocked(true, code, fullEdge, ltr)) {
                    destroyActiveShiftSpritesLocked();
                    return;
                }
                activeTopSpriteKey = wantTopKey;
            }
        } else if (activeTopSpriteKey != Integer.MIN_VALUE) {
            destroyShiftRowSpritesLocked(true);
        }
        if (needBot) {
            if (activeBotSpriteKey != wantBotKey) {
                destroyShiftRowSpritesLocked(false);
                if (!buildShiftRowSpritesLocked(false, code, fullEdge, ltr)) {
                    destroyActiveShiftSpritesLocked();
                    return;
                }
                activeBotSpriteKey = wantBotKey;
            }
        } else if (activeBotSpriteKey != Integer.MIN_VALUE) {
            destroyShiftRowSpritesLocked(false);
        }
        shiftSpritesReady = true;
    }

    private float applyShiftRowOpacitiesLocked(Bitmap[] ledA, Bitmap[] ledB, float[] prevOp, int stepCount,
                                               Bitmap flashBmp, float prevFlashOp,
                                               int lit, float leadAlpha,
                                               boolean allRedFlash, boolean flashOn) {
        if (allRedFlash) {
            for (int k = 0; k < stepCount; k++) {
                if (prevOp[k] != 0.0f) {
                    if (ledA[k] != null) ledA[k].setOpacity(0.0f);
                    if (ledB[k] != null) ledB[k].setOpacity(0.0f);
                    prevOp[k] = 0.0f;
                }
            }
            float fOp = flashOn ? 1.0f : 0.0f;
            if (flashBmp != null && Math.abs(fOp - prevFlashOp) > 0.005f) {
                flashBmp.setOpacity(fOp);
            }
            return fOp;
        }
        if (flashBmp != null && prevFlashOp != 0.0f) {
            flashBmp.setOpacity(0.0f);
        }
        for (int k = 0; k < stepCount; k++) {
            float op;
            if (k < lit - 1) op = 1.0f;
            else if (k == lit - 1) op = leadAlpha;
            else op = 0.0f;
            if (Math.abs(op - prevOp[k]) > 0.01f) {
                if (ledA[k] != null) ledA[k].setOpacity(op);
                if (ledB[k] != null) ledB[k].setOpacity(op);
                prevOp[k] = op;
            }
        }
        return 0.0f;
    }

    private void updateShiftSpriteOpacitiesLocked(boolean shiftArmed, boolean fullEdge, boolean topCompact,
                                                  boolean botCompact, int code, boolean ltr, int steps, double progress,
                                                  boolean allRedFlash, boolean flashOn) {
        if (!shiftSpritesReady) return;
        if (!shiftArmed) {
            hideActiveShiftSpritesLocked();
            return;
        }
        int lit;
        float leadAlpha;
        if (progress <= 0.0) {
            lit = 0;
            leadAlpha = 0.0f;
        } else if (progress <= 1.0001) {
            lit = 1;
            leadAlpha = 1.0f;
        } else {
            lit = Math.min(steps, (int) Math.ceil(progress - 0.0001));
            double frac = progress - (double) (lit - 1);
            int q20 = (int) Math.round(Math.max(0.20, Math.min(1.0, frac)) * 20.0);
            leadAlpha = Math.max(0.20f, Math.min(1.0f, q20 * 0.05f));
        }
        lastTopLitCount = lit;
        lastTopLeadAlpha = leadAlpha;
        if (fullEdge || topCompact) {
            lastTopFlashOp = applyShiftRowOpacitiesLocked(shiftTopLedA, shiftTopLedB, shiftTopLedOp, shiftTopStepCount,
                    shiftFlashTopBmp, lastTopFlashOp, lit, leadAlpha, allRedFlash, flashOn);
        }
        if (fullEdge || botCompact) {
            lastBotFlashOp = applyShiftRowOpacitiesLocked(shiftBotLedA, shiftBotLedB, shiftBotLedOp, shiftBotStepCount,
                    shiftFlashBotBmp, lastBotFlashOp, lit, leadAlpha, allRedFlash, flashOn);
        }
    }

    private void ensureShiftLtrStylePlatesLocked(int code) {
        if (code < 0 || code >= 4 || shiftLtrStyleLoaded[code] || gfx == null || rootComp == null) return;
        shiftLtrStyleLoaded[code] = true;
        int topY = (code == 2) ? 9 : ((code == 3) ? 9 : 7);
        int botY = (code == 0) ? 406 : ((code == 2) ? 403 : 407);
        shiftLtrBgTopBmps[code] = bakeShiftPlateLocked(W, code, false, true, true);
        if (shiftLtrBgTopBmps[code] != null) {
            shiftLtrBgTopBmps[code].setPosition(0, topY);
            shiftLtrBgTopBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftLtrBgTopBmps[code], 45);
        }
        shiftLtrBgBotBmps[code] = bakeShiftPlateLocked(W, code, false, true, true);
        if (shiftLtrBgBotBmps[code] != null) {
            shiftLtrBgBotBmps[code].setPosition(0, botY);
            shiftLtrBgBotBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftLtrBgBotBmps[code], 45);
        }
        if (code == 1 || code == 2) {
            shiftLtrFgTopBmps[code] = bakeShiftPlateLocked(W, code, true, true, true);
            if (shiftLtrFgTopBmps[code] != null) {
                shiftLtrFgTopBmps[code].setPosition(0, topY);
                shiftLtrFgTopBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftLtrFgTopBmps[code], 35);
            }
            shiftLtrFgBotBmps[code] = bakeShiftPlateLocked(W, code, true, true, true);
            if (shiftLtrFgBotBmps[code] != null) {
                shiftLtrFgBotBmps[code].setPosition(0, botY);
                shiftLtrFgBotBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftLtrFgBotBmps[code], 35);
            }
        }
    }

    private void ensureCompactShiftLtrStylePlatesLocked(int code) {
        if (code < 0 || code >= 4 || shiftCompactLtrStyleLoaded[code] || gfx == null || rootComp == null) return;
        shiftCompactLtrStyleLoaded[code] = true;
        int topY = 8;
        shiftCompactLtrBgTopBmps[code] = bakeShiftPlateLocked(MATCHED_SHIFT_W, code, false, false, true);
        if (shiftCompactLtrBgTopBmps[code] != null) {
            shiftCompactLtrBgTopBmps[code].setPosition(MATCHED_SHIFT_X, topY);
            shiftCompactLtrBgTopBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftCompactLtrBgTopBmps[code], 45);
        }
        if (code == 1 || code == 2) {
            shiftCompactLtrFgTopBmps[code] = bakeShiftPlateLocked(MATCHED_SHIFT_W, code, true, false, true);
            if (shiftCompactLtrFgTopBmps[code] != null) {
                shiftCompactLtrFgTopBmps[code].setPosition(MATCHED_SHIFT_X, topY);
                shiftCompactLtrFgTopBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftCompactLtrFgTopBmps[code], 35);
            }
        }
    }

    private void ensureBotWideShiftLtrStylePlatesLocked(int code) {
        if (code < 0 || code >= 4 || shiftBotWideLtrLoaded[code] || gfx == null || rootComp == null) return;
        shiftBotWideLtrLoaded[code] = true;
        int botY = 408;
        shiftBotWideLtrBgBmps[code] = bakeShiftPlateLocked(MATCHED_SHIFT_W, code, false, false, true);
        if (shiftBotWideLtrBgBmps[code] != null) {
            shiftBotWideLtrBgBmps[code].setPosition(MATCHED_SHIFT_X, botY);
            shiftBotWideLtrBgBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftBotWideLtrBgBmps[code], 45);
        }
        if (code == 1 || code == 2) {
            shiftBotWideLtrFgBmps[code] = bakeShiftPlateLocked(MATCHED_SHIFT_W, code, true, false, true);
            if (shiftBotWideLtrFgBmps[code] != null) {
                shiftBotWideLtrFgBmps[code].setPosition(MATCHED_SHIFT_X, botY);
                shiftBotWideLtrFgBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftBotWideLtrFgBmps[code], 35);
            }
        }
    }

    private void ensureCompactShiftStylePlatesLocked(int code) {
        if (code < 0 || code >= 4 || shiftCompactStyleLoaded[code] || gfx == null || rootComp == null) return;
        shiftCompactStyleLoaded[code] = true;
        String bgName = null;
        String fgName = null;
        int topY = 8;
        if (code == 0) {
            bgName = "shift_c_2c_bg_ds1.png";
        } else if (code == 1) {
            bgName = "shift_c_2e_bg_ds1.png";
            fgName = "shift_c_2e_fg_ds1.png";
        } else if (code == 2) {
            bgName = "shift_c_2f_bg_ds1.png";
            fgName = "shift_c_2f_fg_ds1.png";
        } else {
            bgName = "shift_c_f1_bg_ds1.png";
        }
        shiftCompactBgTopBmps[code] = loadA8d4Image(bgName);
        if (shiftCompactBgTopBmps[code] != null && shiftCompactBgTopBmps[code].getWidth() != MATCHED_SHIFT_W) {
            destroyQuiet(shiftCompactBgTopBmps[code]);
            shiftCompactBgTopBmps[code] = null;
        }
        if (shiftCompactBgTopBmps[code] == null) {
            shiftCompactBgTopBmps[code] = bakeMatchedShiftPlateLocked(code, false);
        }
        if (shiftCompactBgTopBmps[code] != null) {
            shiftCompactBgTopBmps[code].setPosition(MATCHED_SHIFT_X, topY);
            shiftCompactBgTopBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftCompactBgTopBmps[code], 45);
        }
        if (fgName != null) {
            shiftCompactFgTopBmps[code] = loadA8d4Image(fgName);
            if (shiftCompactFgTopBmps[code] != null && shiftCompactFgTopBmps[code].getWidth() != MATCHED_SHIFT_W) {
                destroyQuiet(shiftCompactFgTopBmps[code]);
                shiftCompactFgTopBmps[code] = null;
            }
            if (shiftCompactFgTopBmps[code] == null) {
                shiftCompactFgTopBmps[code] = bakeMatchedShiftPlateLocked(code, true);
            }
            if (shiftCompactFgTopBmps[code] != null) {
                shiftCompactFgTopBmps[code].setPosition(MATCHED_SHIFT_X, topY);
                shiftCompactFgTopBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftCompactFgTopBmps[code], 35);
            }
        }
    }

    private void ensureBotWideShiftStylePlatesLocked(int code) {
        if (code < 0 || code >= 4 || shiftBotWideLoaded[code] || gfx == null || rootComp == null) return;
        shiftBotWideLoaded[code] = true;
        String bgName = null;
        String fgName = null;
        int botY = 408;
        if (code == 0) {
            bgName = "shift_b_2c_bg_ds1.png";
        } else if (code == 1) {
            bgName = "shift_b_2e_bg_ds1.png";
            fgName = "shift_b_2e_fg_ds1.png";
        } else if (code == 2) {
            bgName = "shift_b_2f_bg_ds1.png";
            fgName = "shift_b_2f_fg_ds1.png";
        } else {
            bgName = "shift_b_f1_bg_ds1.png";
        }
        shiftBotWideBgBmps[code] = loadA8d4Image(bgName);
        if (shiftBotWideBgBmps[code] != null && shiftBotWideBgBmps[code].getWidth() != MATCHED_SHIFT_W) {
            destroyQuiet(shiftBotWideBgBmps[code]);
            shiftBotWideBgBmps[code] = null;
        }
        if (shiftBotWideBgBmps[code] == null) {
            shiftBotWideBgBmps[code] = bakeMatchedShiftPlateLocked(code, false);
        }
        if (shiftBotWideBgBmps[code] != null) {
            shiftBotWideBgBmps[code].setPosition(MATCHED_SHIFT_X, botY);
            shiftBotWideBgBmps[code].setOpacity(0.0f);
            rootComp.addDrawable(shiftBotWideBgBmps[code], 45);
        }
        if (fgName != null) {
            shiftBotWideFgBmps[code] = loadA8d4Image(fgName);
            if (shiftBotWideFgBmps[code] != null && shiftBotWideFgBmps[code].getWidth() != MATCHED_SHIFT_W) {
                destroyQuiet(shiftBotWideFgBmps[code]);
                shiftBotWideFgBmps[code] = null;
            }
            if (shiftBotWideFgBmps[code] == null) {
                shiftBotWideFgBmps[code] = bakeMatchedShiftPlateLocked(code, true);
            }
            if (shiftBotWideFgBmps[code] != null) {
                shiftBotWideFgBmps[code].setPosition(MATCHED_SHIFT_X, botY);
                shiftBotWideFgBmps[code].setOpacity(0.0f);
                rootComp.addDrawable(shiftBotWideFgBmps[code], 35);
            }
        }
    }

    private boolean updateDs1PlateVisibilityLocked(int tab, boolean mapOpen, boolean spellerOpen,
                                                  int activeMapSlot, int focusMapSlot, int gaugeCount,
                                                  boolean shiftFullEdge, boolean shiftTopCompact, boolean shiftBotCompact,
                                                  int shiftStyleCode, boolean shiftLtr) {
        int vc = Ds1Config.validGaugeCount(gaugeCount);
        long visKey = (tab & 0x07L)
                | (mapOpen ? (1L << 3) : 0L)
                | (spellerOpen ? (1L << 4) : 0L)
                | (((activeMapSlot + 2) & 0x0FL) << 5)
                | (((focusMapSlot + 2) & 0x0FL) << 9)
                | ((vc & 0x07L) << 21)
                | (shiftFullEdge ? (1L << 14) : 0L)
                | (shiftTopCompact ? (1L << 15) : 0L)
                | (shiftBotCompact ? (1L << 16) : 0L)
                | ((shiftStyleCode & 0x07L) << 17)
                | (shiftLtr ? (1L << 20) : 0L);
        if (visKey == lastPlateVisKey) return false;
        lastPlateVisKey = visKey;

        boolean showGauges = (tab == Ds1HwgApp.TAB_GAUGES && !mapOpen && !spellerOpen);
        boolean showMap = (mapOpen && !spellerOpen);
        boolean leftBoost = (vc == 5 || vc == 6);
        if (showMap) {
            ensureMapDialPlatesLocked();
        }
        if (showGauges && leftBoost) {
            ensureMiniDial6PlatesLocked();
        }
        if (shiftFullEdge) {
            if (shiftLtr) ensureShiftLtrStylePlatesLocked(shiftStyleCode);
            else ensureShiftStylePlatesLocked(shiftStyleCode);
        }
        if (shiftTopCompact) {
            if (shiftLtr) ensureCompactShiftLtrStylePlatesLocked(shiftStyleCode);
            else ensureCompactShiftStylePlatesLocked(shiftStyleCode);
        }
        if (shiftBotCompact) {
            if (shiftLtr) ensureBotWideShiftLtrStylePlatesLocked(shiftStyleCode);
            else ensureBotWideShiftStylePlatesLocked(shiftStyleCode);
        }
        for (int s = 0; s < 4; s++) {
            float fullCenterOp = (!shiftLtr && shiftFullEdge && s == shiftStyleCode) ? 1.0f : 0.0f;
            if (shiftBgTopBmps[s] != null) shiftBgTopBmps[s].setOpacity(fullCenterOp);
            if (shiftBgBotBmps[s] != null) shiftBgBotBmps[s].setOpacity(fullCenterOp);
            if (shiftFgTopBmps[s] != null) shiftFgTopBmps[s].setOpacity(fullCenterOp);
            if (shiftFgBotBmps[s] != null) shiftFgBotBmps[s].setOpacity(fullCenterOp);

            float topCompCenterOp = (!shiftLtr && shiftTopCompact && s == shiftStyleCode) ? 1.0f : 0.0f;
            float botCompCenterOp = (!shiftLtr && shiftBotCompact && s == shiftStyleCode) ? 1.0f : 0.0f;
            if (shiftCompactBgTopBmps[s] != null) shiftCompactBgTopBmps[s].setOpacity(topCompCenterOp);
            if (shiftCompactFgTopBmps[s] != null) shiftCompactFgTopBmps[s].setOpacity(topCompCenterOp);
            if (shiftBotWideBgBmps[s] != null) shiftBotWideBgBmps[s].setOpacity(botCompCenterOp);
            if (shiftBotWideFgBmps[s] != null) shiftBotWideFgBmps[s].setOpacity(botCompCenterOp);

            float fullLtrOp = (shiftLtr && shiftFullEdge && s == shiftStyleCode) ? 1.0f : 0.0f;
            if (shiftLtrBgTopBmps[s] != null) shiftLtrBgTopBmps[s].setOpacity(fullLtrOp);
            if (shiftLtrBgBotBmps[s] != null) shiftLtrBgBotBmps[s].setOpacity(fullLtrOp);
            if (shiftLtrFgTopBmps[s] != null) shiftLtrFgTopBmps[s].setOpacity(fullLtrOp);
            if (shiftLtrFgBotBmps[s] != null) shiftLtrFgBotBmps[s].setOpacity(fullLtrOp);

            float topCompLtrOp = (shiftLtr && shiftTopCompact && s == shiftStyleCode) ? 1.0f : 0.0f;
            float botCompLtrOp = (shiftLtr && shiftBotCompact && s == shiftStyleCode) ? 1.0f : 0.0f;
            if (shiftCompactLtrBgTopBmps[s] != null) shiftCompactLtrBgTopBmps[s].setOpacity(topCompLtrOp);
            if (shiftCompactLtrFgTopBmps[s] != null) shiftCompactLtrFgTopBmps[s].setOpacity(topCompLtrOp);
            if (shiftBotWideLtrBgBmps[s] != null) shiftBotWideLtrBgBmps[s].setOpacity(botCompLtrOp);
            if (shiftBotWideLtrFgBmps[s] != null) shiftBotWideLtrFgBmps[s].setOpacity(botCompLtrOp);
        }
        boolean hideCorners = shiftFullEdge && (shiftStyleCode == 2);
        for (int q = 0; q < 4; q++) {
            if (cornerComps[q] != null) {
                cornerComps[q].setOpacity(hideCorners ? 0.0f : 1.0f);
            }
        }
        if (bottomBarBmp != null) bottomBarBmp.setOpacity(1.0f);
        if (bigDialBmp != null) {
            if (showGauges) {
                bigDialBmp.setPosition((leftBoost ? BOOST_CX_6 : BOOST_CX) - 150, (leftBoost ? BOOST_CY_6 : BOOST_CY) - 150);
            }
            bigDialBmp.setOpacity(showGauges ? 1.0f : 0.0f);
        }
        for (int i = 0; i < 4; i++) {
            if (miniDialBmps[i] == null) continue;
            if (showGauges && vc == 4) {
                miniDialBmps[i].setPosition(GAUGE_MINI_XS[i] - 70, GAUGE_MINI_YS[i] - 70);
                miniDialBmps[i].setOpacity(1.0f);
            } else if (showGauges && vc == 5 && i < 2) {
                miniDialBmps[i].setPosition(GAUGE_MINI5_BOT_XS[i] - 70, GAUGE_MINI5_BOT_Y - 70);
                miniDialBmps[i].setOpacity(1.0f);
            } else {
                miniDialBmps[i].setOpacity(0.0f);
            }
        }
        for (int i = 0; i < 6; i++) {
            if (miniDial6Bmps[i] == null) continue;
            boolean vis6 = showGauges && ((vc == 6) || (vc == 5 && i < 3));
            miniDial6Bmps[i].setOpacity(vis6 ? 1.0f : 0.0f);
        }
        for (int m = 0; m < 8; m++) {
            boolean bright = (m == activeMapSlot || m == focusMapSlot);
            if (mapDialBmps[m] != null) mapDialBmps[m].setOpacity((showMap && bright) ? 1.0f : 0.0f);
            if (mapDialDimBmps[m] != null) mapDialDimBmps[m].setOpacity((showMap && !bright) ? 1.0f : 0.0f);
        }
        return true;
    }

    private Bitmap loadA8d4Image(String filename) {
        if (gfx == null) return null;
        String imgRoot = System.getProperty("ImageRoot");
        String[] roots = new String[] {
            imgRoot,
            "/mnt/mediadisk/ds1gauges/active-images",
            "/mnt/mediadisk/ds1gauges/images",
            "/lsd/images"
        };
        for (int i = 0; i < roots.length; i++) {
            String r = roots[i];
            if (r == null || r.length() == 0) continue;
            while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
            String full = r + "/a8d4/" + filename;
            if (!(new File(full).isFile())) continue;
            try {
                Bitmap b = gfx.createBitmap(1, full, 0);
                if (b != null) return b;
            } catch (Throwable ignored) {}
            try {
                Method m = gfx.getClass().getMethod("createBitmap", new Class[] {
                    Integer.TYPE, String.class, Boolean.TYPE
                });
                Object res = m.invoke(gfx, new Object[] { new Integer(1), full, Boolean.FALSE });
                if (res instanceof Bitmap) return (Bitmap) res;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public boolean isMapDialsLoadedForTest() { return mapDialsLoaded; }
    public boolean isDangerPlateLoadedForTest() { return dangerPlateLoaded; }

    private static double mapBoostToAngle(double psi, double a0, double aZero, double a1, double maxPsi) {
        if (psi < 0.0) {
            double inHgAbs = Math.min(30.0, (-psi) * 2.03602);
            return aZero - (inHgAbs / 30.0) * (aZero - a0);
        }
        double frac = Math.min(1.0, psi / Math.max(20.0, maxPsi));
        return aZero + frac * (a1 - aZero);
    }

    private void drawMainBoostDialStatic(Graphics2D g, int cx, int cy, int r, Ds1Config cfg) {
        if (bigDialBmp == null) {
            drawFilledCircle(g, cx, cy, r, COL_DIAL_BG);
            drawCircleGaugeFrame(g, cx, cy, 83, 0xFF171819, COL_LINE, 1.8f);
            drawChromeBevelRing(g, cx, cy, 144.8f, 4.5f);
        }
        double a0 = 0.72 * Math.PI;
        double aZero = 1.24 * Math.PI;
        double a1 = 2.28 * Math.PI;
        // Left side: vacuum 30..0 inHg (2.5 inHg steps; major at 10/20/30, medium at 5/15/25)
        for (int k = 1; k <= 12; k++) {
            double inhg = k * 2.5;
            double a = aZero - (inhg / 30.0) * (aZero - a0);
            int kind = (k % 4 == 0) ? 2 : ((k % 2 == 0) ? 1 : 0);
            float rOuter = r - 7.0f;
            float rInner = r - (kind == 2 ? 16.0f : (kind == 1 ? 13.0f : 10.5f));
            drawLine(g,
                    cx + (float) (Math.cos(a) * rOuter), cy + (float) (Math.sin(a) * rOuter),
                    cx + (float) (Math.cos(a) * rInner), cy + (float) (Math.sin(a) * rInner),
                    kind == 2 ? 0xFFA8A8AE : (kind == 1 ? 0xFF82858D : 0xFF60626A),
                    kind == 2 ? 2.2f : (kind == 1 ? 1.5f : 1.0f));
        }
        // Right side: positive pressure 0..maxBoostPsi (or bar)
        if ("bar".equals(cfg.boostUnit)) {
            int subTicks = 24;
            for (int i = 0; i <= subTicks; i++) {
                double a = aZero + (i / (double) subTicks) * (a1 - aZero);
                int kind = (i % 6 == 0) ? 2 : ((i % 3 == 0) ? 1 : 0);
                float rOuter = r - 7.0f;
                float rInner = r - (kind == 2 ? 16.0f : (kind == 1 ? 13.0f : 10.5f));
                drawLine(g,
                        cx + (float) (Math.cos(a) * rOuter), cy + (float) (Math.sin(a) * rOuter),
                        cx + (float) (Math.cos(a) * rInner), cy + (float) (Math.sin(a) * rInner),
                        kind == 2 ? 0xFFA8A8AE : (kind == 1 ? 0xFF82858D : 0xFF60626A),
                        kind == 2 ? 2.2f : (kind == 1 ? 1.5f : 1.0f));
            }
        } else {
            int maxPsi = Math.max(20, cfg.maxBoostPsi);
            for (int i = 0; i <= maxPsi; i++) {
                double a = aZero + (i / (double) maxPsi) * (a1 - aZero);
                int kind = (i % 10 == 0) ? 2 : ((i % 5 == 0) ? 1 : 0);
                float rOuter = r - 7.0f;
                float rInner = r - (kind == 2 ? 16.0f : (kind == 1 ? 13.0f : 10.5f));
                drawLine(g,
                        cx + (float) (Math.cos(a) * rOuter), cy + (float) (Math.sin(a) * rOuter),
                        cx + (float) (Math.cos(a) * rInner), cy + (float) (Math.sin(a) * rInner),
                        kind == 2 ? 0xFFA8A8AE : (kind == 1 ? 0xFF82858D : 0xFF60626A),
                        kind == 2 ? 2.2f : (kind == 1 ? 1.5f : 1.0f));
            }
        }
        // Static machined chrome-bevel inner dark cup drawn once into staticBmp instead of every frame
        drawFilledCircle(g, cx, cy, 68, 0xFF0A0B0D);
        drawChromeBevelRing(g, cx, cy, 70.0f, 4.5f);
    }

    private void drawMetallicStatusBarStatic(Graphics2D g, boolean connFocused) {
        // Fallback shrunk 38px metallic wing framing DS1 trapezoid center tray (y=442..480)
        fillRect(g, 0, 442, W, 38, COL_WING);
        Path tray = new Path(8, 16);
        try {
            tray.appendPolygon(new float[] {
                163, 480, 192, 446, 608, 446, 637, 480
            }, true);
            g.setFill(fillPaint(COL_TRAY));
            g.fillPath(tray);
            g.setStroke(strokePaint(0xFF363940));
            g.setStrokeWidth(1.2f);
            g.strokePath(tray);
        } finally {
            tray.dispose();
        }
        fillRect(g, 0, 442, W, 1, 0xFF222222);
        drawAirThermometerIcon(g, 55, 450);
        drawCornEthanolIcon(g, 536, 451);
        drawGearThermometerIcon(g, 680, 450, 0xFF7D828B);
    }

    private static int computeGaugeSlotsStaticKey(Ds1Config cfg) {
        if (cfg == null) return 0;
        int h = Ds1Config.validGaugeCount(cfg.gaugeCount);
        String[] s4 = cfg.gaugeSlots4;
        for (int i = 0; s4 != null && i < s4.length; i++) {
            h = (h * 31) ^ (s4[i] != null ? s4[i].hashCode() : 0);
        }
        String[] s5 = cfg.gaugeSlots5;
        for (int i = 0; s5 != null && i < s5.length; i++) {
            h = (h * 31) ^ (s5[i] != null ? s5[i].hashCode() : 0);
        }
        String[] s6 = cfg.gaugeSlots6;
        for (int i = 0; s6 != null && i < s6.length; i++) {
            h = (h * 31) ^ (s6[i] != null ? s6[i].hashCode() : 0);
        }
        h = (h * 31) ^ (cfg.tempUnit != null ? cfg.tempUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.boostUnit != null ? cfg.boostUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.powerUnit != null ? cfg.powerUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.torqueUnit != null ? cfg.torqueUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.weightUnit != null ? cfg.weightUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.fuelUnit != null ? cfg.fuelUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.fuelPressUnit != null ? cfg.fuelPressUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.knockSource != null ? cfg.knockSource.hashCode() : 0);
        h = (h * 31) ^ (cfg.autoManualShiftEnabled ? 1231 : 1237);
        h = (h * 31) ^ (cfg.miniTopShiftEnabled ? 1231 : 1237);
        h = (h * 31) ^ (cfg.miniBottomShiftEnabled ? 1231 : 1237);
        return h;
    }

    public static boolean isOilNotReady(Ds1Protocol.TelemetryFrame f, Ds1Config cfg, boolean live) {
        if (!live || f == null || cfg == null || !cfg.oilReadyPillEnabled) return false;
        if (Double.isNaN(f.gearboxOilTempF)) return false;
        return f.gearboxOilTempF < (double) Ds1Config.validOilReadyTempF(cfg.oilReadyTempF);
    }

    private void drawCustomGaugeStaticLabel(int cx, int cy, int r, String metric, Ds1Config cfg) {
        String m = Ds1Config.validGaugeMetric(metric, "lambda");
        int ly = cy - r - 20;
        if ("lambda".equals(m)) {
            boolean afr = "afr".equals(cfg.fuelUnit);
            addDualLabelCentered(cx, ly, "Lambda", 0xFFD0D5DF, afr ? "AFR" : null, 0xFF989CA6, fontXs);
        } else if ("knk".equals(m)) {
            boolean avgKnk = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(cfg.knockSource));
            addDualLabelCentered(cx, ly, "KNK", 0xFFD0D5DF, avgKnk ? "avg" : "deg", 0xFF989CA6, fontXs);
        } else if ("hpf".equals(m)) {
            String u = "psi".equals(cfg.fuelPressUnit) ? "psi" : ("bar".equals(cfg.fuelPressUnit) ? "bar" : "MPa");
            addDualLabelCentered(cx, ly, "HPF", 0xFFD0D5DF, u, 0xFF989CA6, fontXs);
        } else if ("lpf".equals(m)) {
            String u = "psi".equals(cfg.fuelPressUnit) ? "psi" : "bar";
            addDualLabelCentered(cx, ly, "LPF", 0xFFD0D5DF, u, 0xFF989CA6, fontXs);
        } else if ("wgd".equals(m)) {
            addDualLabelCentered(cx, ly, "WGD", 0xFFD0D5DF, "%", 0xFF989CA6, fontXs);
        } else if ("ign".equals(m)) {
            addDualLabelCentered(cx, ly, "IGN", 0xFFD0D5DF, "deg", 0xFF989CA6, fontXs);
        } else if ("iat".equals(m)) {
            addDualLabelCentered(cx, ly, "IAT", 0xFFD0D5DF, "C".equals(cfg.tempUnit) ? "C" : "F", 0xFF989CA6, fontXs);
        } else if ("oil".equals(m)) {
            addDualLabelCentered(cx, ly, "OIL", 0xFFD0D5DF, "C".equals(cfg.tempUnit) ? "C" : "F", 0xFF989CA6, fontXs);
        } else if ("cool".equals(m)) {
            addDualLabelCentered(cx, ly, "COOL", 0xFFD0D5DF, "C".equals(cfg.tempUnit) ? "C" : "F", 0xFF989CA6, fontXs);
        } else if ("gbox".equals(m)) {
            addDualLabelCentered(cx, ly, "GBOX", 0xFFD0D5DF, "C".equals(cfg.tempUnit) ? "C" : "F", 0xFF989CA6, fontXs);
        } else if ("stft".equals(m)) {
            addDualLabelCentered(cx, ly, "STFT", 0xFFD0D5DF, "%", 0xFF989CA6, fontXs);
        } else if ("load".equals(m)) {
            addDualLabelCentered(cx, ly, "LOAD", 0xFFD0D5DF, "%", 0xFF989CA6, fontXs);
        } else if ("batt".equals(m)) {
            addDualLabelCentered(cx, ly, "BATT", 0xFFD0D5DF, "V", 0xFF989CA6, fontXs);
        } else if ("tgt".equals(m)) {
            addDualLabelCentered(cx, ly, "TGT", 0xFFD0D5DF, "bar".equals(cfg.boostUnit) ? "bar" : "psi", 0xFF989CA6, fontXs);
        } else if ("hp".equals(m)) {
            addDualLabelCentered(cx, ly, "HP", 0xFFD0D5DF, "kw".equals(cfg.powerUnit) ? "kW" : "est", 0xFF989CA6, fontXs);
        } else if ("tq".equals(m)) {
            addDualLabelCentered(cx, ly, "TQ", 0xFFD0D5DF, "Nm".equals(cfg.torqueUnit) ? "Nm" : "lb", 0xFF989CA6, fontXs);
        } else if ("launch".equals(m)) {
            addDualLabelCentered(cx, ly, "Launch", 0xFFD0D5DF, null, 0xFF989CA6, fontXs);
        } else {
            addDualLabelCentered(cx, ly, "MAP", 0xFFD0D5DF, null, 0xFF989CA6, fontXs);
        }
    }

    private void addStaticTexts(Ds1Config cfg) {
        int tab = app.getActiveTab();
        if (!frameShiftFullEdge) {
            if (!frameShiftTopCompact) {
                String hdrTitle = "Audi Performance";
                if (tab == Ds1HwgApp.TAB_TOOLS && !app.isMapPopupOpen()) {
                    int tp = app.getActiveToolPage();
                    hdrTitle = (tp >= 0 && tp < Ds1HwgApp.TOOL_COUNT) ? Ds1HwgApp.TOOL_NAMES[tp] : "Tools";
                }
                addCenteredText(400, 14, hdrTitle, fontMd, COL_RED);
            }
            Font cf = (cornerFont != null) ? cornerFont : fontSm;
            drawCornerTabText(0, "Gauges", cf, tab == Ds1HwgApp.TAB_GAUGES ? COL_CREAM : 0xFFB8BEC8, false);
            drawCornerTabText(1, "Graph", cf, tab == Ds1HwgApp.TAB_GRAPH ? COL_CREAM : 0xFFB8BEC8, false);
            drawCornerTabText(3, "Tools", cf, tab == Ds1HwgApp.TAB_TOOLS ? COL_CREAM : 0xFFB8BEC8, true);
            drawCornerTabText(2, "Settings", cf, tab == Ds1HwgApp.TAB_SETTINGS ? COL_CREAM : 0xFFB8BEC8, true);
        }

        boolean modalActive = (app.getSpellerSlot() >= 0 || app.getMapPresetSlot() >= 0 || app.isUnitsModalOpen()
                || app.isCustomizeGaugesModalOpen() || app.isShiftModalOpen() || app.isDragSettingsModalOpen()
                || app.isCalibrationModalOpen() || app.isEthanolModalOpen() || framePostPullOpen);
        if (app.isMapPopupOpen()) {
            // Match DS1 #maps: Max Cool = Blue, No Start = Red, everything else = White
            for (int m = 0; m < 8; m++) {
                int cx = MAP_DIAL_XS[m % 4];
                int cy = MAP_DIAL_YS[m / 4];
                String lbl = cfg.mapLabels[m];
                if (lbl == null) lbl = "MAP " + m;
                int col = mapTileTextColor(lbl);
                addCenteredText(cx, cy - 30, "MAP " + m, fontXs, 0xFF888888);
                addCenteredText(cx, cy - 4, lbl, lbl.length() > 6 ? fontXs : fontMd, col);
            }
        } else if (!modalActive && tab == Ds1HwgApp.TAB_GAUGES) {
            int gc = Ds1Config.validGaugeCount(cfg.gaugeCount);
            boolean leftBoost = (gc == 5 || gc == 6);
            int cx = leftBoost ? BOOST_CX_6 : BOOST_CX;
            int cy = leftBoost ? BOOST_CY_6 : BOOST_CY;
            addCenteredText(cx, cy - 44, "Boost", fontXs, 0xFFD0D5DF);
            addCenteredText(cx, cy + 20, "bar".equals(cfg.boostUnit) ? "inHg/bar" : "inHg/PSI", fontXs, COL_MUTED);
            double a0 = 0.72 * Math.PI;
            double aZero = 1.24 * Math.PI;
            double a1 = 2.28 * Math.PI;
            for (int v = 10; v <= 30; v += 10) {
                double ang = aZero - (v / 30.0) * (aZero - a0);
                int lx = cx + (int) Math.round(Math.cos(ang) * BOOST_LBL_R);
                int ly = cy + (int) Math.round(Math.sin(ang) * BOOST_LBL_R) - 7;
                addCenteredText(lx, ly, String.valueOf(v), fontXs, 0xFFD4D4D8);
            }
            if ("bar".equals(cfg.boostUnit)) {
                double maxBar = Math.max(1.5, cfg.maxBoostPsi * 0.0689476);
                for (int j = 0; j <= 4; j++) {
                    double frac = j / 4.0;
                    double ang = aZero + frac * (a1 - aZero);
                    int lx = cx + (int) Math.round(Math.cos(ang) * BOOST_LBL_R);
                    int ly = cy + (int) Math.round(Math.sin(ang) * BOOST_LBL_R) - 7;
                    addCenteredText(lx, ly, (j == 0) ? "0" : fixed(maxBar * frac, 1), fontXs, 0xFFD4D4D8);
                }
            } else {
                int maxPsi = Math.max(20, cfg.maxBoostPsi);
                for (int t = 0; t <= maxPsi; t += 10) {
                    double ang = aZero + (t / (double) maxPsi) * (a1 - aZero);
                    int lx = cx + (int) Math.round(Math.cos(ang) * BOOST_LBL_R);
                    int ly = cy + (int) Math.round(Math.sin(ang) * BOOST_LBL_R) - 7;
                    addCenteredText(lx, ly, String.valueOf(t), fontXs, 0xFFD4D4D8);
                }
            }
            if (gc == 6) {
                for (int i = 0; i < 6; i++) {
                    String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots6[i], Ds1Config.DEFAULT_GAUGE_SLOTS_6[i]);
                    drawCustomGaugeStaticLabel(GAUGE_MINI6_XS[i % 3], GAUGE_MINI6_YS[i / 3], MINI_DIAL_R_6, m, cfg);
                }
            } else if (gc == 5) {
                for (int i = 0; i < 3; i++) {
                    String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots5[i], Ds1Config.DEFAULT_GAUGE_SLOTS_5[i]);
                    drawCustomGaugeStaticLabel(GAUGE_MINI6_XS[i], GAUGE_MINI6_YS[0], MINI_DIAL_R_6, m, cfg);
                }
                for (int i = 3; i < 5; i++) {
                    String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots5[i], Ds1Config.DEFAULT_GAUGE_SLOTS_5[i]);
                    drawCustomGaugeStaticLabel(GAUGE_MINI5_BOT_XS[i - 3], GAUGE_MINI5_BOT_Y, MINI_DIAL_R, m, cfg);
                }
            } else {
                for (int i = 0; i < 4; i++) {
                    String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots4[i], Ds1Config.DEFAULT_GAUGE_SLOTS_4[i]);
                    drawCustomGaugeStaticLabel(GAUGE_MINI_XS[i], GAUGE_MINI_YS[i], MINI_DIAL_R, m, cfg);
                }
            }
        } else if (!modalActive && tab == Ds1HwgApp.TAB_GRAPH) {
            int leftCh = graphChannelIndexForAxis(cfg.graphLeftAxis);
            int rightCh = graphChannelIndexForAxis(cfg.graphRightAxis);
            int[] axisTextYs = new int[] { 71, 150, 252 };
            double[] fracs = new double[] { 1.0, 2.0 / 3.0, 1.0 / 3.0 };
            if (leftCh >= 0) {
                double minV = graphChannelMin(leftCh, cfg);
                double maxV = graphChannelMax(leftCh, cfg);
                int col = Ds1HwgApp.GRAPH_COLORS[leftCh];
                for (int ai = 0; ai < 3; ai++) {
                    double v = minV + fracs[ai] * (maxV - minV);
                    addText(24, axisTextYs[ai], formatAxisTick(leftCh, v, cfg), fontXs, col);
                }
            }
            if (rightCh >= 0) {
                double minV = graphChannelMin(rightCh, cfg);
                double maxV = graphChannelMax(rightCh, cfg);
                int col = Ds1HwgApp.GRAPH_COLORS[rightCh];
                for (int ai = 0; ai < 3; ai++) {
                    double v = minV + fracs[ai] * (maxV - minV);
                    addRightText(590, axisTextYs[ai], formatAxisTick(rightCh, v, cfg), fontXs, col);
                }
            }
            if (cfg.graphKnockLineEnabled) {
                int knkLblY = computeKnockLabelY(computeKnockLineY(cfg));
                addText(68, knkLblY + 1, "KNK " + fixed(cfg.graphKnockLineDeg, 1), fontXs, 0xFFF59E0B);
            }
            for (int c = 0; c < Ds1HwgApp.GRAPH_CHANNEL_COUNT; c++) {
                int ry = 66 + c * 22;
                boolean on = app.getGraphEnabled()[c];
                addText(624, ry + 2, Ds1HwgApp.GRAPH_NAMES[c], fontXs, on ? COL_WHITE : COL_DIM);
            }
            addCenteredText(649, 327, app.isGraphStarted() ? "Stop" : "Start", fontXs, app.isGraphStarted() ? COL_RED : COL_WHITE);
            addCenteredText(741, 327, "Reset", fontXs, COL_WHITE);
        } else if (!modalActive && tab == Ds1HwgApp.TAB_TOOLS) {
            addToolsStaticTexts(cfg);
        } else if (!modalActive && tab == Ds1HwgApp.TAB_SETTINGS) {
            drawSettingsStaticTexts(cfg);
        }
    }

    public static int mapTileTextColor(String label) {
        if (label == null) return COL_WHITE;
        String low = label.toLowerCase();
        if (low.indexOf("cool") >= 0) return 0xFF3B82F6;
        if (low.indexOf("no start") >= 0) return 0xFFE6201C;
        return COL_WHITE;
    }

    private void drawDynamicContents(Graphics2D g, Ds1Protocol.TelemetryFrame f, Ds1DynoTracker tracker, Ds1Config cfg, SportGaugesController ctrl) {
        int tab = app.getActiveTab();
        int ds1St = app.getDs1().getState();
        boolean live = (ds1St == Ds1State.STATE_CONNECTED_STREAMING);
        boolean unitsOpen = app.isUnitsModalOpen();
        boolean custOpen = app.isCustomizeGaugesModalOpen();
        boolean shiftOpen = app.isShiftModalOpen();
        boolean dragSetOpen = app.isDragSettingsModalOpen();
        boolean calOpen = app.isCalibrationModalOpen();
        int ethStage = app.getEthanolModalStage();
        boolean modalActive = (unitsOpen || custOpen || shiftOpen || dragSetOpen || calOpen || (ethStage > 0)
                || app.getSpellerSlot() >= 0 || app.getMapPresetSlot() >= 0 || framePostPullOpen);

        if (!modalActive && !app.isMapPopupOpen()) {
            if (tab == Ds1HwgApp.TAB_GAUGES) {
                drawGaugesDynamic(g, f, tracker, cfg, ctrl, live);
            } else if (tab == Ds1HwgApp.TAB_GRAPH) {
                drawGraphDynamic(g, f, cfg, live);
            } else if (tab == Ds1HwgApp.TAB_TOOLS) {
                drawToolsDynamic(g, f, tracker, cfg, ctrl, live);
            } else if (tab == Ds1HwgApp.TAB_SETTINGS) {
                if (app.getSettingsCat() == 0) drawSettingsWifiDynamic();
            }
        }

        if (ethStage > 0) {
            drawEthanolModalDynamic(ethStage);
        } else if (shiftOpen) {
            drawShiftModalDynamic(cfg);
        } else if (calOpen) {
            drawCalibrationModalDynamic(g, f, cfg);
        } else if (dragSetOpen) {
            drawDragSettingsModalDynamic(f, tracker, cfg);
        } else if (unitsOpen) {
            drawUnitsModalDynamic(cfg);
        } else if (custOpen) {
            drawCustomizeGaugesModalDynamic(cfg);
        } else if (framePostPullOpen && tracker.copyLatestPullSummary(pullSummaryScratch)) {
            drawPostPullSummaryDynamic(g, pullSummaryScratch, cfg, ctrl);
        } else if (app.isMapPopupOpen()) {
            for (int m = 0; m < 8; m++) {
                int cx = MAP_DIAL_XS[m % 4];
                int cy = MAP_DIAL_YS[m / 4];
                String lbl = cfg.mapLabels[m];
                if (lbl == null) lbl = "MAP " + m;
                boolean isCool = lbl.toLowerCase().indexOf("cool") >= 0;
                if (f.mapSlot == m) {
                    drawArcSegments(g, cx, cy, 52, 0.0, 2.0 * Math.PI, 32, isCool ? 0xFF0030DC : 0xFFC41423, 8.0f);
                }
                if (app.getMapPopupCursor() == m) {
                    drawCircleGaugeFrame(g, cx, cy, 67, 0, 0xFFDDE2EA, 2.0f);
                }
            }
        } else if (app.getMapPresetSlot() >= 0) {
            addText(114, 80, "Select MAP " + app.getMapPresetSlot() + " Label (Back=Cancel)", fontSm, COL_RED);
            String[] presets = Ds1HwgApp.getMapPresets();
            int cur = app.getMapPresetCursor();
            for (int p = 0; p < presets.length; p++) {
                int col = p % 3;
                int row = p / 3;
                int kx = 114 + col * 194;
                int ky = 118 + row * 43;
                boolean isCustom = (p == presets.length - 1);
                addCenteredText(kx + 92, ky + 9, presets[p], fontXs,
                        cur == p ? COL_WHITE : (isCustom ? 0xFFFCA5A5 : 0xFFE5E7EB));
            }
        } else if (app.getSpellerSlot() >= 0) {
            boolean lower = app.isSpellerLowercase();
            addText(114, 82, "Edit MAP " + app.getSpellerSlot() + " (" + (lower ? "lowercase" : "UPPERCASE") + ", Back=Presets)", fontSm, COL_RED);
            addText(128, 121, app.getSpellerText() + "_", fontMd, COL_WHITE);
            String chars = app.getActiveSpellerChars();
            int charLen = chars.length();
            int total = charLen + 4;
            int cur = app.getSpellerCursor();
            for (int k = 0; k < total; k++) {
                int col = k % 11;
                int row = k / 11;
                int kx = 112 + col * 53;
                int ky = 164 + row * 52;
                String lbl;
                if (k < charLen) {
                    char ch = chars.charAt(k);
                    lbl = (ch == ' ') ? "SPC" : String.valueOf(ch);
                } else if (k == charLen) {
                    lbl = lower ? "ABC" : "abc";
                } else if (k == charLen + 1) {
                    lbl = "CLR";
                } else if (k == charLen + 2) {
                    lbl = "DEL";
                } else {
                    lbl = "OK";
                }
                addCenteredText(kx + 23, ky + 12, lbl, fontXs,
                        cur == k ? COL_WHITE : (k == charLen ? 0xFF93C5FD : 0xFFE5E7EB));
            }
        }

        // Common Bottom Metallic Wing Status Bar (non-clickable indicator only; DS1 release lives in Settings -> DS1 & Logging)
        drawStatusBarDynamic(g, f, cfg, ds1St, live, ctrl);

        // Dual F1 sequential shift light bars (GPU sprite layer normal path; vector fallback only if sprites failed to alloc)
        if (frameShiftArmed && !shiftSpritesReady) {
            drawShiftLightsDynamic(g);
        }
        drawPerimeterBorders(g, f, ctrl);
    }

    private void drawStatusBarDynamic(Graphics2D g, Ds1Protocol.TelemetryFrame f, Ds1Config cfg, int ds1St, boolean live, SportGaugesController ctrl) {
        addRightText(52, 452, "air", fontXs, 0xFF787A80);
        addText(80, 451, ctrl.formatTemp(f.iatF), fontSm, 0xFFD0D4DC);

        if (findCustomMapGaugeIndex(cfg) < 0) {
            boolean mapHeaderFocused = (app.getActiveTab() == Ds1HwgApp.TAB_GAUGES)
                    && !app.isMapPopupOpen() && !app.isUnitsModalOpen()
                    && !app.isCustomizeGaugesModalOpen() && !app.isShiftModalOpen()
                    && !app.isCalibrationModalOpen() && !app.isEthanolModalOpen()
                    && !framePostPullOpen && app.getSpellerSlot() < 0
                    && app.getMapPresetSlot() < 0 && app.isFocusHighlightVisible()
                    && app.getFocusIdx() == 0;
            String mapNumStr = (live && f.mapSlot >= 0 && f.mapSlot <= 7) ? String.valueOf(f.mapSlot) : "--";
            if (mapHeaderFocused) {
                drawBox(g, 192, 447, 74, 28, 0xFF3A080C, COL_RED, 2.0f);
            }
            addText(200, 454, "MAP", fontXs, mapHeaderFocused ? 0xFFCBD2DC : 0xFF787A80);
            addText(240, 452, mapNumStr, fontSm, mapHeaderFocused ? 0xFFFFFFFF : 0xFFEEF0F4);
        } else {
            String daStr = (live && !Double.isNaN(f.densityAltFt)) ? (Math.round(f.densityAltFt) + "ft") : "--";
            addText(200, 454, "DA", fontXs, 0xFF787A80);
            addText(227, 452, daStr, fontSm, 0xFFD0D4DC);
        }

        refreshCachedClock(frameNowMs > 0L ? frameNowMs : System.currentTimeMillis());
        String clkStr = cachedClockStr;
        int clkSlot = textUsed;
        addCenteredText(400, 451, clkStr, fontSm, 0xFFEEF0F4);
        int clkW = getCachedTextWidth(clkSlot, clkStr.length() * 10);
        lastClkBoxW = clkW;

        // Small DS1 LED kept cleanly right of the centered clock string (excluded from clock centering)
        int ledX = 400 + (clkW / 2) + 12;
        boolean oilNotReadyNow = isOilNotReady(f, cfg, live);
        boolean ledConnected = live || (ds1St == Ds1State.STATE_CONNECTING
                && app.getDs1().isWsConnected() && app.getDs1().isEcuOpHoldingTelemetry());
        if (g == null) {
            updateStatusBarSpritesLocked(ledConnected, ds1St, ledX, oilNotReadyNow);
        } else {
            int dotCol = ledConnected ? COL_GREEN : (ds1St == Ds1State.STATE_CONNECTING ? COL_AMBER : COL_RED);
            if (ledConnected) {
                drawFilledCircle(g, ledX, 461, 7, 0xFF134E29);
            }
            drawFilledCircle(g, ledX, 461, 5, dotCol);
        }

        boolean ethHeaderFocused = (g != null) && (app.getActiveTab() == Ds1HwgApp.TAB_GAUGES)
                && !app.isMapPopupOpen() && !app.isUnitsModalOpen()
                && !app.isCustomizeGaugesModalOpen() && !app.isShiftModalOpen()
                && !app.isCalibrationModalOpen() && !app.isEthanolModalOpen()
                && !framePostPullOpen && app.getSpellerSlot() < 0
                && app.getMapPresetSlot() < 0 && app.isFocusHighlightVisible()
                && app.getFocusIdx() == app.getGaugesEthanolFocusIdx() && app.getDs1().isManualEthanolAdjustable();
        if (ethHeaderFocused) {
            drawBox(g, 532, 447, 82, 28, 0x553A080C, COL_RED, 2.0f);
        }
        String ethStr = (live && !Double.isNaN(f.ethanolPct)) ? (Math.round(f.ethanolPct) + "%") : "--";
        addText(562, 452, ethStr, fontSm, ethHeaderFocused ? 0xFFFFFFFF : 0xFFD0D4DC);

        if (oilNotReadyNow) {
            if (g != null) {
                drawCircleGaugeFrame(g, 652, 461, 14, 0xFF2E86C1, 0xFF7DD3FC, 1.2f);
                drawCircleGaugeFrame(g, 776, 461, 14, 0xFF2E86C1, 0xFF7DD3FC, 1.2f);
                fillRect(g, 652, 447, 124, 28, 0xFF2E86C1);
                fillRect(g, 652, 447, 124, 1, 0xFF7DD3FC);
                fillRect(g, 652, 474, 124, 1, 0xFF7DD3FC);
                drawGearThermometerIcon(g, 680, 450, 0xFFE8F4FF);
            }
            addRightText(677, 452, "gear", fontXs, 0xFFE8F4FF);
            addText(705, 451, ctrl.formatTemp(f.gearboxOilTempF), fontSm, 0xFFFFFFFF);
        } else {
            addRightText(677, 452, "gear", fontXs, 0xFF787A80);
            addText(705, 451, ctrl.formatTemp(f.gearboxOilTempF), fontSm, 0xFFD0D4DC);
        }
    }

    public static int findCustomMapGaugeIndex(Ds1Config cfg) {
        return findCustomGaugeMetricIndex(cfg, "map");
    }

    public static int findCustomLaunchGaugeIndex(Ds1Config cfg) {
        return findCustomGaugeMetricIndex(cfg, "launch");
    }

    private static int findCustomGaugeMetricIndex(Ds1Config cfg, String metric) {
        if (cfg == null || metric == null) return -1;
        int slotCount = Ds1Config.validGaugeCount(cfg.gaugeCount);
        String[] curSlots = cfg.getGaugeSlotsForCount(slotCount);
        String[] defSlots = Ds1Config.getDefaultGaugeSlotsForCount(slotCount);
        if (curSlots == null) return -1;
        for (int i = 0; i < slotCount && i < curSlots.length; i++) {
            if (metric.equals(Ds1Config.validGaugeMetric(curSlots[i], defSlots[i]))) {
                return i;
            }
        }
        return -1;
    }

    private void drawCustomGaugeFocusRing(Graphics2D g, int gc, int idx) {
        if (gc == 6) {
            drawCircleGaugeFrame(g, GAUGE_MINI6_XS[idx % 3], GAUGE_MINI6_YS[idx / 3], MINI_DIAL_R_6 + 2, 0, COL_RED, 3.0f);
        } else if (gc == 5) {
            if (idx < 3) {
                drawCircleGaugeFrame(g, GAUGE_MINI6_XS[idx], GAUGE_MINI6_YS[0], MINI_DIAL_R_6 + 2, 0, COL_RED, 3.0f);
            } else {
                drawCircleGaugeFrame(g, GAUGE_MINI5_BOT_XS[idx - 3], GAUGE_MINI5_BOT_Y, MINI_DIAL_R + 2, 0, COL_RED, 3.0f);
            }
        } else {
            drawCircleGaugeFrame(g, GAUGE_MINI_XS[idx], GAUGE_MINI_YS[idx], MINI_DIAL_R + 2, 0, COL_RED, 3.0f);
        }
    }

    private void drawGaugesDynamic(Graphics2D g, Ds1Protocol.TelemetryFrame f, Ds1DynoTracker tracker, Ds1Config cfg, SportGaugesController ctrl, boolean live) {
        int focus = app.getFocusIdx();
        boolean fv = app.isFocusHighlightVisible();
        int gc = Ds1Config.validGaugeCount(cfg.gaugeCount);
        boolean leftBoost = (gc == 5 || gc == 6);

        int mapIdx = findCustomMapGaugeIndex(cfg);
        if (g != null && fv && focus == 0 && mapIdx >= 0) {
            drawCustomGaugeFocusRing(g, gc, mapIdx);
        }
        int lcIdx = findCustomLaunchGaugeIndex(cfg);
        int lcFocusIdx = app.getGaugesLaunchFocusIdx();
        if (g != null && fv && lcIdx >= 0 && lcFocusIdx >= 0 && focus == lcFocusIdx) {
            drawCustomGaugeFocusRing(g, gc, lcIdx);
        }

        int cx = leftBoost ? BOOST_CX_6 : BOOST_CX;
        int cy = leftBoost ? BOOST_CY_6 : BOOST_CY;
        int r = BOOST_R;
        double maxPsi = Math.max(20.0, (double) cfg.maxBoostPsi);
        double curPsi = (live && !Double.isNaN(f.boostPsi)) ? f.boostPsi : 0.0;
        double needlePsi = (live && dispBoostInit) ? dispBoostPsi : curPsi;
        double peakPsi = tracker.getPeakBoostPsi();

        if (g == null) {
            updateBoostDynBmpLocked(cx, cy, r, needlePsi, peakPsi, f.targetBoostPsi, maxPsi, live);
        } else {
            drawBoostArcAndNeedle(g, cx, cy, r, needlePsi, peakPsi, f.targetBoostPsi, maxPsi, live);
        }
        String centerVal = "--";
        if (live && !Double.isNaN(f.boostPsi)) {
            if (curPsi < -0.05) {
                centerVal = fixed(curPsi * 2.03602, 1);
            } else {
                double posPsi = Math.max(0.0, curPsi);
                centerVal = "bar".equals(cfg.boostUnit) ? fixed(posPsi * 0.0689476, 2) : fixed(posPsi, 1);
            }
        }
        addCenteredText(cx, cy - 18, centerVal, fontLg, 0xFFE8EAEE);
        boolean hideBoostMaxForPopup = (g != null) && fv && (focus == 1);
        if (!hideBoostMaxForPopup) {
            String boostMaxSub = (peakPsi > 0.0)
                    ? ("max " + ("bar".equals(cfg.boostUnit) ? fixed(peakPsi * 0.0689476, 2) : fixed(peakPsi, 1)))
                    : "max --";
            addDecimalAlignedCenteredText(cx, cy + r + 8, boostMaxSub, fontXs, 0xFF8E939E);
        } else {
            int pillY = cy + r + 4;
            int pillW = 128;
            int pillX = Math.max(18, cx - (pillW / 2));
            drawBox(g, pillX, pillY, pillW, 24, 0xFF3A080C, COL_RED, 2.0f);
            addCenteredText(pillX + (pillW / 2), pillY + 4, "Reset Min/Max", fontXs, COL_WHITE);
        }

        if (leftBoost) {
            if (gc == 6) {
                for (int i = 0; i < 6; i++) {
                    String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots6[i], Ds1Config.DEFAULT_GAUGE_SLOTS_6[i]);
                    drawCustomGaugeSlotDynamic(g, i, GAUGE_MINI6_XS[i % 3], GAUGE_MINI6_YS[i / 3], MINI_DIAL_R_6,
                            true, m, f, tracker, cfg, ctrl, live);
                }
            } else {
                for (int i = 0; i < 3; i++) {
                    String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots5[i], Ds1Config.DEFAULT_GAUGE_SLOTS_5[i]);
                    drawCustomGaugeSlotDynamic(g, i, GAUGE_MINI6_XS[i], GAUGE_MINI6_YS[0], MINI_DIAL_R_6,
                            true, m, f, tracker, cfg, ctrl, live);
                }
                for (int i = 3; i < 5; i++) {
                    String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots5[i], Ds1Config.DEFAULT_GAUGE_SLOTS_5[i]);
                    drawCustomGaugeSlotDynamic(g, i, GAUGE_MINI5_BOT_XS[i - 3], GAUGE_MINI5_BOT_Y, MINI_DIAL_R,
                            false, m, f, tracker, cfg, ctrl, live);
                }
            }

            String expMsg = app.getLastExportMsg();
            if (expMsg != null && expMsg.length() > 50) expMsg = expMsg.substring(0, 50);
            int msgY6 = (frameShiftFullEdge || frameShiftBotCompact) ? 386 : 415;
            int msgX6 = (hideBoostMaxForPopup && (frameShiftFullEdge || frameShiftBotCompact)) ? 548 : 400;
            if (!live) {
                addCenteredText(msgX6, msgY6, app.getDs1().getStatusDetail(), fontXs, COL_AMBER);
            } else if (expMsg != null && expMsg.length() > 0) {
                addCenteredText(msgX6, msgY6, expMsg, fontXs, COL_AMBER);
            } else if (app.isDragBgArmed()) {
                int dSt6 = tracker.getDragUiState();
                String dTxt6 = (dSt6 == Ds1DynoTracker.DRAG_RUNNING) ? "Drag Timer: RUNNING"
                        : ((dSt6 == Ds1DynoTracker.DRAG_ARMED || dSt6 == Ds1DynoTracker.DRAG_ROLLING_1FT)
                                ? "Drag Timer: ARMED (1ft)" : "Drag Timer Armed");
                int dCol6 = (dSt6 == Ds1DynoTracker.DRAG_RUNNING) ? COL_GREEN
                        : ((dSt6 == Ds1DynoTracker.DRAG_ARMED || dSt6 == Ds1DynoTracker.DRAG_ROLLING_1FT) ? COL_AMBER : 0xFF38BDF8);
                addCenteredText(msgX6, msgY6, dTxt6, fontXs, dCol6);
            }
            return;
        }

        for (int i = 0; i < 4; i++) {
            String m = Ds1Config.validGaugeMetric(cfg.gaugeSlots4[i], Ds1Config.DEFAULT_GAUGE_SLOTS_4[i]);
            drawCustomGaugeSlotDynamic(g, i, GAUGE_MINI_XS[i], GAUGE_MINI_YS[i], MINI_DIAL_R,
                    false, m, f, tracker, cfg, ctrl, live);
        }

        String expMsg4 = app.getLastExportMsg();
        boolean topMsgGap = frameShiftFullEdge || frameShiftBotCompact;
        int maxMsgLen = topMsgGap ? 38 : 54;
        if (expMsg4 != null && expMsg4.length() > maxMsgLen) expMsg4 = expMsg4.substring(0, maxMsgLen);
        int msgY4 = topMsgGap ? 50 : 415;
        if (!live) {
            String stTxt = app.getDs1().getStatusDetail();
            if (topMsgGap && stTxt != null && stTxt.length() > maxMsgLen) stTxt = stTxt.substring(0, maxMsgLen);
            addCenteredText(400, msgY4, stTxt, fontXs, COL_AMBER);
        } else if (expMsg4 != null && expMsg4.length() > 0) {
            addCenteredText(400, msgY4, expMsg4, fontXs, COL_AMBER);
        } else if (app.isDragBgArmed()) {
            int dSt4 = tracker.getDragUiState();
            String dTxt4 = (dSt4 == Ds1DynoTracker.DRAG_RUNNING) ? "Drag Timer: RUNNING"
                    : ((dSt4 == Ds1DynoTracker.DRAG_ARMED || dSt4 == Ds1DynoTracker.DRAG_ROLLING_1FT)
                            ? "Drag Timer: ARMED (1ft)" : "Drag Timer Armed");
            int dCol4 = (dSt4 == Ds1DynoTracker.DRAG_RUNNING) ? COL_GREEN
                    : ((dSt4 == Ds1DynoTracker.DRAG_ARMED || dSt4 == Ds1DynoTracker.DRAG_ROLLING_1FT) ? COL_AMBER : 0xFF38BDF8);
            addCenteredText(400, msgY4, dTxt4, fontXs, dCol4);
        }
    }

    public static String formatActiveMapDisplay(int slot, Ds1Config cfg) {
        int ms = (slot >= 0 && slot <= 7) ? slot : 0;
        String lbl = (cfg != null && cfg.mapLabels != null && ms < cfg.mapLabels.length && cfg.mapLabels[ms] != null)
                ? cfg.mapLabels[ms].trim() : "";
        String base = "MAP " + ms;
        if (lbl.length() == 0 || base.equalsIgnoreCase(lbl)) return base;
        return base + " - " + lbl;
    }

    private String formatTempNum(double tempF, Ds1Config cfg) {
        if (Double.isNaN(tempF)) return "--";
        if (cfg != null && "C".equals(cfg.tempUnit)) return fixed((tempF - 32.0) / 1.8, 0);
        return fixed(tempF, 0);
    }

    private void drawCustomGaugeSlotDynamic(Graphics2D g, int slotIdx, int cx, int cy, int r, boolean sixGauge, String metric,
                                            Ds1Protocol.TelemetryFrame f, Ds1DynoTracker tracker, Ds1Config cfg,
                                            SportGaugesController ctrl, boolean live) {
        String m = Ds1Config.validGaugeMetric(metric, "lambda");
        String valTxt = "--";
        int valCol = COL_WHITE;
        String subTxt = "";
        double frac = 0.0;
        double peakFrac = 0.0;
        boolean alertFlash = false;

        if ("lambda".equals(m)) {
            boolean afrMode = "afr".equals(cfg.fuelUnit);
            valTxt = (live && !Double.isNaN(f.lambda)) ? (afrMode ? fixed(f.afr, 1) : fixed(f.lambda, 2)) : "--";
            if (tracker.getWotLamMax() > 0) {
                if (afrMode) {
                    double eth = (live && !Double.isNaN(f.ethanolPct)) ? f.ethanolPct : 0.0;
                    double stoich = 14.7 - (0.057 * eth);
                    subTxt = fixed(tracker.getWotLamMin() * stoich, 1) + "/" + fixed(tracker.getWotLamMax() * stoich, 1);
                } else {
                    subTxt = fixed(tracker.getWotLamMin(), 2) + "/" + fixed(tracker.getWotLamMax(), 2);
                }
            } else {
                subTxt = "-- / --";
            }
            frac = live && !Double.isNaN(f.lambda) ? (f.lambda / 2.0) : 0.0;
            peakFrac = tracker.getWotLamMax() > 0 ? (tracker.getWotLamMax() / 2.0) : 0.0;
        } else if ("knk".equals(m)) {
            boolean avgKnk = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(cfg.knockSource));
            double curKnk = avgKnk ? f.knockAvgDeg : f.knockWorstDeg;
            double maxKnk = avgKnk ? tracker.getWotKnkAvgMax() : tracker.getWotKnkMax();
            valTxt = (live && !Double.isNaN(curKnk)) ? fixed(Math.abs(curKnk), 1) : "--";
            subTxt = "max " + fixed(maxKnk, 1);
            frac = live && !Double.isNaN(curKnk) ? (Math.abs(curKnk) / 8.0) : 0.0;
            peakFrac = maxKnk > 0 ? (maxKnk / 8.0) : 0.0;
            alertFlash = live && cfg.warnKnockDeg > 0 && !Double.isNaN(curKnk) && Math.abs(curKnk) >= cfg.warnKnockDeg;
        } else if ("hpf".equals(m)) {
            valTxt = (live && !Double.isNaN(f.hpfpMpa))
                    ? ("psi".equals(cfg.fuelPressUnit) ? fixed(f.hpfpMpa * 145.037738, 0)
                        : ("bar".equals(cfg.fuelPressUnit) ? fixed(f.hpfpMpa * 10.0, 0) : fixed(f.hpfpMpa, 1)))
                    : "--";
            if (tracker.getWotHpfMax() > 0) {
                if ("psi".equals(cfg.fuelPressUnit)) {
                    subTxt = fixed(tracker.getWotHpfMin() * 145.037738, 0) + "/" + fixed(tracker.getWotHpfMax() * 145.037738, 0);
                } else if ("bar".equals(cfg.fuelPressUnit)) {
                    subTxt = fixed(tracker.getWotHpfMin() * 10.0, 0) + "/" + fixed(tracker.getWotHpfMax() * 10.0, 0);
                } else {
                    subTxt = fixed(tracker.getWotHpfMin(), 1) + "/" + fixed(tracker.getWotHpfMax(), 1);
                }
            } else {
                subTxt = "-- / --";
            }
            frac = live && !Double.isNaN(f.hpfpMpa) ? (f.hpfpMpa / 22.0) : 0.0;
            peakFrac = tracker.getWotHpfMax() > 0 ? (tracker.getWotHpfMax() / 22.0) : 0.0;
            alertFlash = live && cfg.warnHpfpMinMpa > 0 && !Double.isNaN(f.hpfpMpa) && f.hpfpMpa < cfg.warnHpfpMinMpa && f.boostPsi >= 5.0;
        } else if ("lpf".equals(m)) {
            valTxt = (live && !Double.isNaN(f.lpfpBar))
                    ? ("psi".equals(cfg.fuelPressUnit) ? fixed(f.lpfpBar * 14.5037738, 0) : fixed(f.lpfpBar, 1))
                    : "--";
            if (tracker.getWotLpfMax() > 0) {
                if ("psi".equals(cfg.fuelPressUnit)) {
                    subTxt = fixed(tracker.getWotLpfMin() * 14.5037738, 0) + "/" + fixed(tracker.getWotLpfMax() * 14.5037738, 0);
                } else {
                    subTxt = fixed(tracker.getWotLpfMin(), 1) + "/" + fixed(tracker.getWotLpfMax(), 1);
                }
            } else {
                subTxt = "-- / --";
            }
            frac = live && !Double.isNaN(f.lpfpBar) ? (f.lpfpBar / 8.0) : 0.0;
            peakFrac = tracker.getWotLpfMax() > 0 ? (tracker.getWotLpfMax() / 8.0) : 0.0;
            alertFlash = live && cfg.warnLpfpMinBar > 0 && !Double.isNaN(f.lpfpBar) && f.lpfpBar < cfg.warnLpfpMinBar;
        } else if ("wgd".equals(m)) {
            valTxt = (live && !Double.isNaN(f.wgdPct)) ? fixed(f.wgdPct, 0) : "--";
            subTxt = (tracker.getWotWgdMax() > 0) ? ("max " + fixed(tracker.getWotWgdMax(), 0)) : "max --";
            frac = live && !Double.isNaN(f.wgdPct) ? (f.wgdPct / 100.0) : 0.0;
            peakFrac = tracker.getWotWgdMax() > 0 ? (tracker.getWotWgdMax() / 100.0) : 0.0;
        } else if ("ign".equals(m)) {
            valTxt = (live && !Double.isNaN(f.ignTimingDeg)) ? fixed(f.ignTimingDeg, 1) : "--";
            subTxt = tracker.hasWotIgn() ? (fixed(tracker.getWotIgnMin(), 0) + "/" + fixed(tracker.getWotIgnMax(), 0)) : "-- / --";
            frac = live && !Double.isNaN(f.ignTimingDeg) ? Math.max(0.0, (f.ignTimingDeg + 15.0) / 60.0) : 0.0;
            peakFrac = tracker.hasWotIgn() ? Math.max(0.0, (tracker.getWotIgnMax() + 15.0) / 60.0) : 0.0;
        } else if ("iat".equals(m)) {
            valTxt = live ? formatTempNum(f.iatF, cfg) : "--";
            subTxt = !Double.isNaN(tracker.getWotIatMaxF()) ? ("max " + formatTempNum(tracker.getWotIatMaxF(), cfg)) : "max --";
            frac = live && !Double.isNaN(f.iatF) ? Math.max(0.0, (f.iatF - 32.0) / 180.0) : 0.0;
            peakFrac = !Double.isNaN(tracker.getWotIatMaxF()) ? Math.max(0.0, (tracker.getWotIatMaxF() - 32.0) / 180.0) : 0.0;
        } else if ("oil".equals(m)) {
            valTxt = live ? formatTempNum(f.oilTempF, cfg) : "--";
            subTxt = !Double.isNaN(tracker.getMaxOilTempF()) ? ("max " + formatTempNum(tracker.getMaxOilTempF(), cfg)) : "max --";
            frac = live && !Double.isNaN(f.oilTempF) ? Math.max(0.0, (f.oilTempF - 60.0) / 240.0) : 0.0;
            peakFrac = !Double.isNaN(tracker.getMaxOilTempF()) ? Math.max(0.0, (tracker.getMaxOilTempF() - 60.0) / 240.0) : 0.0;
        } else if ("cool".equals(m)) {
            valTxt = live ? formatTempNum(f.coolantTempF, cfg) : "--";
            subTxt = !Double.isNaN(tracker.getMaxCoolantTempF()) ? ("max " + formatTempNum(tracker.getMaxCoolantTempF(), cfg)) : "max --";
            frac = live && !Double.isNaN(f.coolantTempF) ? Math.max(0.0, (f.coolantTempF - 60.0) / 200.0) : 0.0;
            peakFrac = !Double.isNaN(tracker.getMaxCoolantTempF()) ? Math.max(0.0, (tracker.getMaxCoolantTempF() - 60.0) / 200.0) : 0.0;
        } else if ("gbox".equals(m)) {
            valTxt = live ? formatTempNum(f.gearboxOilTempF, cfg) : "--";
            subTxt = !Double.isNaN(tracker.getMaxGboxTempF()) ? ("max " + formatTempNum(tracker.getMaxGboxTempF(), cfg)) : "max --";
            frac = live && !Double.isNaN(f.gearboxOilTempF) ? Math.max(0.0, (f.gearboxOilTempF - 60.0) / 220.0) : 0.0;
            peakFrac = !Double.isNaN(tracker.getMaxGboxTempF()) ? Math.max(0.0, (tracker.getMaxGboxTempF() - 60.0) / 220.0) : 0.0;
        } else if ("stft".equals(m)) {
            boolean hasStft = live && (!Double.isNaN(f.stftB1Pct) || !Double.isNaN(f.stftB2Pct));
            double curStft = hasStft ? Math.max(
                    Double.isNaN(f.stftB1Pct) ? 0.0 : Math.abs(f.stftB1Pct),
                    Double.isNaN(f.stftB2Pct) ? 0.0 : Math.abs(f.stftB2Pct)) : 0.0;
            valTxt = hasStft ? fixed(curStft, 1) : "--";
            subTxt = (tracker.getWotStftMax() > 0) ? ("max " + fixed(tracker.getWotStftMax(), 1)) : "max --";
            frac = hasStft ? (curStft / 30.0) : 0.0;
            peakFrac = tracker.getWotStftMax() > 0 ? (tracker.getWotStftMax() / 30.0) : 0.0;
            alertFlash = hasStft && cfg.warnStftPct > 0 && curStft >= cfg.warnStftPct;
        } else if ("load".equals(m)) {
            valTxt = (live && !Double.isNaN(f.loadPct)) ? fixed(f.loadPct, 0) : "--";
            subTxt = (tracker.getWotLoadMax() > 0) ? ("max " + fixed(tracker.getWotLoadMax(), 0)) : "max --";
            frac = live && !Double.isNaN(f.loadPct) ? (f.loadPct / 250.0) : 0.0;
            peakFrac = tracker.getWotLoadMax() > 0 ? (tracker.getWotLoadMax() / 250.0) : 0.0;
        } else if ("batt".equals(m)) {
            valTxt = (live && !Double.isNaN(f.battVolts)) ? fixed(f.battVolts, 1) : "--";
            subTxt = !Double.isNaN(tracker.getMinBattV()) ? (fixed(tracker.getMinBattV(), 1) + "/" + fixed(tracker.getMaxBattV(), 1)) : "-- / --";
            frac = live && !Double.isNaN(f.battVolts) ? Math.max(0.0, (f.battVolts - 10.0) / 6.0) : 0.0;
            peakFrac = !Double.isNaN(tracker.getMaxBattV()) ? Math.max(0.0, (tracker.getMaxBattV() - 10.0) / 6.0) : 0.0;
        } else if ("tgt".equals(m)) {
            boolean barMode = "bar".equals(cfg.boostUnit);
            valTxt = (live && !Double.isNaN(f.targetBoostPsi)) ? (barMode ? fixed(f.targetBoostPsi * 0.0689476, 2) : fixed(f.targetBoostPsi, 1)) : "--";
            subTxt = (tracker.getMaxTargetBoostPsi() > 0)
                    ? ("max " + (barMode ? fixed(tracker.getMaxTargetBoostPsi() * 0.0689476, 2) : fixed(tracker.getMaxTargetBoostPsi(), 1)))
                    : "max --";
            double maxScale = Math.max(20.0, (double) cfg.maxBoostPsi);
            frac = live && !Double.isNaN(f.targetBoostPsi) ? Math.max(0.0, f.targetBoostPsi / maxScale) : 0.0;
            peakFrac = tracker.getMaxTargetBoostPsi() > 0 ? (tracker.getMaxTargetBoostPsi() / maxScale) : 0.0;
        } else if ("hp".equals(m)) {
            boolean kw = "kw".equals(cfg.powerUnit);
            valTxt = (live && !Double.isNaN(f.hp)) ? fixed(kw ? (f.hp * 0.7457) : f.hp, 0) : "--";
            subTxt = (tracker.getPeakHp() > 0) ? ("max " + fixed(kw ? (tracker.getPeakHp() * 0.7457) : tracker.getPeakHp(), 0)) : "max --";
            frac = live && !Double.isNaN(f.hp) ? Math.max(0.0, f.hp / 900.0) : 0.0;
            peakFrac = tracker.getPeakHp() > 0 ? (tracker.getPeakHp() / 900.0) : 0.0;
        } else if ("tq".equals(m)) {
            boolean nm = "Nm".equals(cfg.torqueUnit);
            valTxt = (live && !Double.isNaN(f.torqueLbFt)) ? fixed(nm ? (f.torqueLbFt * 1.3558) : f.torqueLbFt, 0) : "--";
            subTxt = (tracker.getPeakTq() > 0) ? ("max " + fixed(nm ? (tracker.getPeakTq() * 1.3558) : tracker.getPeakTq(), 0)) : "max --";
            frac = live && !Double.isNaN(f.torqueLbFt) ? Math.max(0.0, f.torqueLbFt / 900.0) : 0.0;
            peakFrac = tracker.getPeakTq() > 0 ? (tracker.getPeakTq() / 900.0) : 0.0;
        } else if ("launch".equals(m)) {
            Ds1State lcG = app.getDs1();
            long nowUiMs = System.currentTimeMillis();
            String actM = Ds1Config.validLaunchActivationMode(cfg.launchActivationMode);
            String shMode = Ds1Config.formatLaunchModeShort(cfg.launchUnlockNm, cfg.launchBoostNm);
            int tc = Ds1State.classifyLaunchGearOilTemp(f.gearboxOilTempF);
            String gearSub = (live && !Double.isNaN(f.gearboxOilTempF)) ? ("Gear - " + ctrl.formatTemp(f.gearboxOilTempF)) : shMode;
            boolean lcMapOk = (f.mapSlot >= 0 && f.mapSlot <= 3)
                    || (f.mapSlot < 0 && !lcG.hasMapSwitchChannel());
            boolean lcEngineOk = !Double.isNaN(f.rpm) && f.rpm >= 450.0;
            boolean lcSynced = lcG.isLaunchSynced(cfg.launchUnlockNm, cfg.launchBoostNm);
            boolean lcEffectOn = !(Ds1Config.clampLaunchUnlockNm(cfg.launchUnlockNm) == 0
                    && Ds1Config.clampLaunchBoostNm(cfg.launchBoostNm) == 0);
            if (lcG.isLaunchSyncingUi()) {
                valTxt = "SYNC";
                subTxt = shMode;
                frac = -1.0;
            } else if (lcG.isLaunchBank1Active()) {
                boolean inColdHystG = Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM)
                        && tc == Ds1State.LC_TEMP_COLD
                        && !Double.isNaN(f.gearboxOilTempF)
                        && f.gearboxOilTempF >= Ds1State.LC_GEAR_OIL_COLD_REVERT_F;
                if (Ds1Config.LAUNCH_ACT_OFF.equals(actM)) {
                    valTxt = "OFF";
                    subTxt = "Auto-Off";
                    frac = -1.0;
                } else if (lcG.isLaunchManualRevertPending()) {
                    if (lcG.isLaunchManualDoneBannerActiveWall(nowUiMs)) {
                        valTxt = "DONE";
                        subTxt = "Auto-Off";
                    } else {
                        valTxt = "OFF";
                        subTxt = shMode;
                    }
                    frac = -1.0;
                } else if (!lcSynced) {
                    if (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM)) {
                        valTxt = "AUTO";
                        subTxt = "Wait Idle";
                    } else {
                        valTxt = "On";
                        subTxt = "Update";
                    }
                    frac = -1.0;
                } else if (!live) {
                    valTxt = "OFF";
                    subTxt = shMode;
                    frac = -1.0;
                } else if (!lcG.isLaunchTelemetryReadyForUi(nowUiMs)) {
                    valTxt = (lcG.isEcuOpHoldingTelemetry() || lcG.isEthanolOpBusy()) ? "SYNC" : "WAIT";
                    subTxt = shMode;
                    frac = -1.0;
                } else if (lcG.hasGearboxOilTempChannel() && Double.isNaN(f.gearboxOilTempF)) {
                    valTxt = "WAIT";
                    subTxt = shMode;
                    frac = -1.0;
                } else if (tc == Ds1State.LC_TEMP_COLD && !inColdHystG) {
                    valTxt = "COLD";
                    valCol = 0xFF60A5FA;
                    subTxt = gearSub;
                    frac = -1.0;
                } else if (tc == Ds1State.LC_TEMP_HOT) {
                    valTxt = "HOT";
                    valCol = 0xFFFF453A;
                    subTxt = gearSub;
                    frac = -1.0;
                } else if (Ds1State.isLaunchFrameStopped(f) && lcEngineOk && lcMapOk && lcEffectOn) {
                    if (!Double.isNaN(f.brakeMpa) && f.brakeMpa >= Ds1State.LC_BOSCH_BRAKE_GATE_MPA
                            && !Double.isNaN(f.pedalPct) && f.pedalPct >= 50.0) {
                        valTxt = "HOLD";
                        subTxt = ctrl.formatBoost(f.boostPsi);
                    } else {
                        valTxt = "Ready";
                        subTxt = shMode;
                    }
                    frac = 1.0;
                } else {
                    valTxt = "On";
                    subTxt = shMode;
                    frac = -1.0;
                }
            } else if (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM)) {
                if (lcG.isLaunchAutoFailedThisSession()) {
                    valTxt = "ERR";
                    String lcErr = lcG.getLaunchLastError();
                    subTxt = (lcErr != null && lcErr.indexOf("timeout") >= 0) ? "Timeout"
                            : ((lcErr != null && lcErr.indexOf("RTperm") >= 0) ? "RTperm?" : "RT Err");
                    frac = -1.0;
                } else if (live && tc == Ds1State.LC_TEMP_COLD) {
                    valTxt = "COLD";
                    valCol = 0xFF60A5FA;
                    subTxt = gearSub;
                    frac = -1.0;
                } else if (live && tc == Ds1State.LC_TEMP_HOT) {
                    valTxt = "HOT";
                    valCol = 0xFFFF453A;
                    subTxt = gearSub;
                    frac = -1.0;
                } else if (live && lcG.isLaunchAutoHotCooldown()) {
                    valTxt = "COOL";
                    valCol = COL_AMBER;
                    subTxt = gearSub;
                    frac = -1.0;
                } else {
                    valTxt = "AUTO";
                    subTxt = "Wait Idle";
                    frac = -1.0;
                }
            } else {
                valTxt = "OFF";
                subTxt = Ds1Config.LAUNCH_ACT_MANUAL.equals(actM) ? shMode : "Off";
                frac = -1.0;
            }
        } else {
            int ms = (f.mapSlot >= 0 && f.mapSlot <= 7) ? f.mapSlot : 0;
            String mapSub = (cfg.mapLabels[ms] != null) ? cfg.mapLabels[ms].trim() : "";
            if (mapSub.length() > 10) mapSub = mapSub.substring(0, 10);
            valTxt = (live && f.mapSlot >= 0) ? String.valueOf(ms) : "0";
            subTxt = mapSub;
            frac = (ms + 1) / 8.0;
        }

        if (g == null) {
            updateMiniGaugeArcSpritesLocked(slotIdx, frac, peakFrac);
            if (sixGauge) {
                if (subTxt != null && subTxt.length() > 0) {
                    addCenteredText(cx, cy - 20, valTxt, fontMd, valCol);
                    addCenteredText(cx, cy + 10, subTxt, (fontSub != null) ? fontSub : fontXs, 0xFF969CA6);
                } else {
                    addCenteredText(cx, cy - 12, valTxt, fontMd, valCol);
                }
            } else {
                addCenteredText(cx, cy - 22, valTxt, fontMd, valCol);
                addCenteredText(cx, cy + 12, subTxt, (fontSub != null) ? fontSub : fontXs, 0xFF969CA6);
            }
        } else if (sixGauge) {
            drawMiniGauge6Dynamic(g, cx, cy, r, valTxt, frac, peakFrac, subTxt, false, alertFlash, valCol);
        } else {
            drawMiniGaugeDynamic(g, cx, cy, r, valTxt, frac, peakFrac, subTxt, false, alertFlash, valCol);
        }
    }

    private void drawMiniGaugeDynamic(Graphics2D g, int cx, int cy, int r, String valTxt,
                                      double frac, double peakFrac, String subTxt, boolean reverseFlip, boolean alertFlash, int valCol) {
        double aStart = 0.5 * Math.PI;
        double sign = reverseFlip ? -1.0 : 1.0;
        int rArcMid = (miniDialBmps[0] != null) ? 57 : (r - 6);
        float arcW = (miniDialBmps[0] != null) ? 9.0f : 4.5f;
        if (peakFrac > frac && peakFrac > 0.01) {
            double pf = Math.min(1.0, peakFrac);
            double psweep = sign * pf * (2.0 * Math.PI);
            int pSegs = Math.max(4, Math.min(16, (int) Math.ceil(pf * 16.0)));
            drawArcSegments(g, cx, cy, rArcMid, aStart, psweep, pSegs, 0xFF580501, arcW);
        }
        if (frac >= 0.0) {
            double p = Math.max(0.03, Math.min(1.0, frac));
            double sweep = sign * p * (2.0 * Math.PI);
            int aSegs = Math.max(4, Math.min(16, (int) Math.ceil(p * 16.0)));
            drawArcSegments(g, cx, cy, rArcMid, aStart, sweep, aSegs, alertFlash ? 0xFFFF1E1E : 0xFFC41423, arcW);
        }
        addCenteredText(cx, cy - 22, valTxt, fontMd, valCol);
        addCenteredText(cx, cy + 12, subTxt, (fontSub != null) ? fontSub : fontXs, 0xFF969CA6);
    }

    private void drawMiniGauge6Dynamic(Graphics2D g, int cx, int cy, int r, String valTxt,
                                       double frac, double peakFrac, String subTxt, boolean reverseFlip, boolean alertFlash, int valCol) {
        double aStart = 0.5 * Math.PI;
        double sign = reverseFlip ? -1.0 : 1.0;
        int rArcMid = (miniDial6Bmps[0] != null) ? 47 : (r - 6);
        float arcW = (miniDial6Bmps[0] != null) ? 8.0f : 4.5f;
        if (peakFrac > frac && peakFrac > 0.01) {
            double pf = Math.min(1.0, peakFrac);
            double psweep = sign * pf * (2.0 * Math.PI);
            int pSegs = Math.max(4, Math.min(16, (int) Math.ceil(pf * 16.0)));
            drawArcSegments(g, cx, cy, rArcMid, aStart, psweep, pSegs, 0xFF580501, arcW);
        }
        if (frac >= 0.0) {
            double p = Math.max(0.03, Math.min(1.0, frac));
            double sweep = sign * p * (2.0 * Math.PI);
            int aSegs = Math.max(4, Math.min(16, (int) Math.ceil(p * 16.0)));
            drawArcSegments(g, cx, cy, rArcMid, aStart, sweep, aSegs, alertFlash ? 0xFFFF1E1E : 0xFFC41423, arcW);
        }
        if (subTxt != null && subTxt.length() > 0) {
            addCenteredText(cx, cy - 20, valTxt, fontMd, valCol);
            addCenteredText(cx, cy + 10, subTxt, (fontSub != null) ? fontSub : fontXs, 0xFF969CA6);
        } else {
            addCenteredText(cx, cy - 12, valTxt, fontMd, valCol);
        }
    }

    private void drawGraphDynamic(Graphics2D g, Ds1Protocol.TelemetryFrame f, Ds1Config cfg, boolean live) {
        int focus = app.getFocusIdx();
        boolean fv = app.isFocusHighlightVisible();
        boolean expanded = app.isGraphChannelsExpanded();
        int cur = app.getGraphChannelCursor();

        if (fv && !expanded && focus == 0) {
            drawBox(g, 603, 63, 185, 246, 0, COL_RED, 2.0f);
        }
        for (int c = 0; c < Ds1HwgApp.GRAPH_CHANNEL_COUNT; c++) {
            int ry = 66 + c * 22;
            if (fv && expanded && cur == c) {
                drawBox(g, 606, ry - 1, 180, 20, 0xFF24080A, COL_RED, 1.5f);
            }
            boolean on = app.getGraphEnabled()[c];
            fillRect(g, 610, ry + 5, 9, 9, on ? Ds1HwgApp.GRAPH_COLORS[c] : 0xFF353942);
        }
        if (fv && !expanded) {
            if (focus == 1) drawBox(g, 606, 324, 86, 22, 0xFF3A080C, COL_RED, 2.0f);
            else if (focus == 2) drawBox(g, 698, 324, 86, 22, 0xFF3A080C, COL_RED, 2.0f);
            else if (focus == 3) drawBox(g, 606, 350, 178, 22, 0xFF3A080C, COL_RED, 2.0f);
        }
        addCenteredText(695, 353, "Save CSV (" + app.getLogger().getRows() + ")", fontXs, COL_WHITE);
        String expMsg = app.getLastExportMsg();
        if (expMsg != null && expMsg.length() > 0) {
            if (expMsg.length() > 54) expMsg = expMsg.substring(0, 54);
            addCenteredText(307, 374, expMsg, fontXs, COL_AMBER);
        }

        boolean scrubActive = !app.isGraphStarted() && app.isGraphScrubActive();
        if (fv && !expanded && !app.isGraphStarted() && !scrubActive && focus == 4) {
            drawBox(g, 16, 66, 582, 304, 0, COL_RED, 2.0f);
        } else if (scrubActive) {
            drawBox(g, 16, 66, 582, 304, 0, 0xFF94A3B8, 1.5f);
        }

        app.getGraphHeadAndCount(reuseGraphSnap);
        int head = reuseGraphSnap[0];
        int cnt = reuseGraphSnap[1];
        double[][] buf = app.getGraphBuf();
        int visCount = Math.min(cnt, Ds1HwgApp.GRAPH_WINDOW);
        int pan = app.isGraphStarted() ? 0 : Math.min(app.getGraphPanOffset(), Math.max(0, cnt - visCount));
        int startSample = Math.max(0, cnt - visCount - pan);
        int scrubPos = (cnt >= 2) ? Math.max(0, Math.min(visCount - 1, app.getGraphScrubPos())) : 0;

        if (!app.isGraphStarted()) {
            String pLbl;
            if (scrubActive && cnt >= 2) {
                int sampleAge = Math.max(0, (cnt - 1) - (startSample + scrubPos));
                pLbl = "-" + fixed(sampleAge * 0.1, 1) + "s";
            } else {
                pLbl = (pan > 0) ? ("PAUSED -" + fixed(pan * 0.1, 1) + "s") : "PAUSED";
            }
            int pillW = scrubActive ? 68 : (pan > 0 ? 132 : 76);
            fillRect(g, 307 - (pillW / 2), 70, pillW, 18, 0xCC050609);
            addCenteredText(307, 71, pLbl, fontXs, scrubActive ? COL_WHITE : COL_AMBER);
        }
        if (cnt < 2) {
            addCenteredText(307, 206, live ? "Collecting live samples..." : "Connect DS1 to stream live graph", fontSm, COL_MUTED);
            return;
        }
        // V6.80: Always plot full 1:1 sample resolution (200 pts @ 2 Hz) so odd-increment 500ms redraws never alias sharp WOT spikes
        int plotCount = visCount;
        float[] pts = reuseGraphCache[plotCount];
        if (pts == null) {
            pts = new float[plotCount * 2];
            reuseGraphCache[plotCount] = pts;
        }
        float xStep = 578.0f / (visCount - 1);
        int baseIdx = ((head - cnt + startSample) % Ds1HwgApp.GRAPH_CAPACITY + Ds1HwgApp.GRAPH_CAPACITY) % Ds1HwgApp.GRAPH_CAPACITY;
        for (int pIdx = 0; pIdx < plotCount; pIdx++) {
            pts[pIdx * 2] = 18.0f + (xStep * pIdx);
        }
        for (int ch = 0; ch < Ds1HwgApp.GRAPH_CHANNEL_COUNT; ch++) {
            if (!app.getGraphEnabled()[ch]) continue;
            Path p = polyPath(plotCount + 16, plotCount * 2 + 32);
            double[] chBuf = buf[ch];
            double minV = graphChannelMin(ch, cfg);
            double span = Math.max(0.0001, graphChannelMax(ch, cfg) - minV);
            float invSpan = (float) (296.0 / span);
            for (int pIdx = 0; pIdx < plotCount; pIdx++) {
                int idx = (baseIdx + pIdx) % Ds1HwgApp.GRAPH_CAPACITY;
                float yOff = (float) (chBuf[idx] - minV) * invSpan;
                if (yOff < 0.0f) yOff = 0.0f;
                else if (yOff > 296.0f) yOff = 296.0f;
                pts[pIdx * 2 + 1] = 366.0f - yOff;
            }
            p.appendPolygon(pts, false);
            g.setStroke(strokePaint(Ds1HwgApp.GRAPH_COLORS[ch]));
            g.setStrokeWidth(2.0f);
            g.strokePath(p);
        }

        if (scrubActive) {
            float barX = 18.0f + (xStep * scrubPos);
            drawLine(g, barX, 68.0f, barX, 368.0f, 0xFFE2E8F0, 2.0f);
            int bufIdx = (baseIdx + scrubPos) % Ds1HwgApp.GRAPH_CAPACITY;
            for (int ch = 0; ch < Ds1HwgApp.GRAPH_CHANNEL_COUNT; ch++) {
                if (!app.getGraphEnabled()[ch]) continue;
                double rawVal = buf[ch][bufIdx];
                double minV = graphChannelMin(ch, cfg);
                double span = Math.max(0.0001, graphChannelMax(ch, cfg) - minV);
                float yOff = (float) (rawVal - minV) * (float) (296.0 / span);
                if (yOff < 0.0f) yOff = 0.0f;
                else if (yOff > 296.0f) yOff = 296.0f;
                float yPt = 366.0f - yOff;
                drawBox(g, (int) (barX - 3), (int) (yPt - 3), 6, 6, Ds1HwgApp.GRAPH_COLORS[ch], COL_WHITE, 1.0f);
                addRightText(784, 66 + ch * 22 + 2, formatGraphChannelValue(ch, rawVal, cfg), fontXs, Ds1HwgApp.GRAPH_COLORS[ch]);
            }
        } else {
            int liveIdx = (head - 1 - pan + Ds1HwgApp.GRAPH_CAPACITY) % Ds1HwgApp.GRAPH_CAPACITY;
            for (int ch = 0; ch < Ds1HwgApp.GRAPH_CHANNEL_COUNT; ch++) {
                if (!app.getGraphEnabled()[ch]) continue;
                addRightText(784, 66 + ch * 22 + 2, formatGraphChannelValue(ch, buf[ch][liveIdx], cfg), fontXs, Ds1HwgApp.GRAPH_COLORS[ch]);
            }
        }
    }

    private static int computeGraphStaticKey(Ds1Config cfg) {
        int h = (cfg.graphLeftAxis != null ? cfg.graphLeftAxis.hashCode() : 0);
        h = (h * 31) ^ (cfg.graphRightAxis != null ? cfg.graphRightAxis.hashCode() : 0);
        h = (h * 31) ^ (cfg.graphGridLinesEnabled ? 1231 : 1237);
        h = (h * 31) ^ (cfg.graphKnockLineEnabled ? 1231 : 1237);
        h = (h * 31) ^ (int) Math.round(cfg.graphKnockLineDeg * 10.0);
        h = (h * 31) ^ (cfg.graphLamZoneEnabled ? 1231 : 1237);
        h = (h * 31) ^ (int) Math.round(cfg.graphLamMin * 100.0);
        h = (h * 31) ^ (int) Math.round(cfg.graphLamMax * 100.0);
        h = (h * 31) ^ (cfg.tempUnit != null ? cfg.tempUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.boostUnit != null ? cfg.boostUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.fuelUnit != null ? cfg.fuelUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.fuelPressUnit != null ? cfg.fuelPressUnit.hashCode() : 0);
        h = (h * 31) ^ (cfg.knockSource != null ? cfg.knockSource.hashCode() : 0);
        h = (h * 31) ^ (cfg.autoManualShiftEnabled ? 1231 : 1237);
        h = (h * 31) ^ (cfg.miniTopShiftEnabled ? 1231 : 1237);
        h = (h * 31) ^ (cfg.miniBottomShiftEnabled ? 1231 : 1237);
        return h;
    }

    private static int computeKnockLineY(Ds1Config cfg) {
        double norm = Math.max(0.0, Math.min(1.0, cfg.graphKnockLineDeg / 6.0));
        return Math.round(366.0f - (float) (norm * 296.0));
    }

    private static int computeKnockLabelY(int yKnk) {
        int y = (yKnk < 92) ? (yKnk + 4) : (yKnk - 20);
        if (y < 70) y = 70;
        if (y > 348) y = 348;
        return y;
    }

    private static int graphChannelIndexForAxis(String axisKey) {
        if ("rpm".equals(axisKey)) return 0;
        if ("boost".equals(axisKey)) return 1;
        if ("knock".equals(axisKey)) return 3;
        if ("lambda".equals(axisKey)) return 4;
        if ("iat".equals(axisKey)) return 5;
        if ("lpfp".equals(axisKey)) return 6;
        if ("hpfp".equals(axisKey)) return 7;
        if ("wgd".equals(axisKey)) return 8;
        if ("stft".equals(axisKey)) return 9;
        if ("pedal".equals(axisKey)) return 10;
        return -1;
    }

    private static double graphChannelMin(int ch, Ds1Config cfg) {
        if (ch == 4) return 0.60; // Lambda
        if (ch == 5) return 60.0; // IAT F (under Lambda)
        return 0.0;
    }

    private static double graphChannelMax(int ch, Ds1Config cfg) {
        if (ch == 0) return 7500.0; // RPM
        if (ch == 1 || ch == 2) return (cfg != null) ? Math.max(20.0, (double) cfg.maxBoostPsi) : 30.0; // Boost / Target
        if (ch == 3) return 6.0;    // Knock (shares 3:1/5:1 ratio cleanly with 30 psi Boost)
        if (ch == 4) return 1.20;   // Lambda
        if (ch == 5) return 180.0;  // IAT F
        if (ch == 6) return 7.5;    // LPFP bar
        if (ch == 7) return 21.0;   // HPFP MPa
        if (ch == 8 || ch == 10) return 100.0; // WGD / Pedal
        if (ch == 9) return 30.0;   // STFT %
        return 100.0;
    }

    private static String formatAxisTick(int ch, double v, Ds1Config cfg) {
        if (ch == 0) return fixed(v / 1000.0, 1) + "k";
        if (ch == 1 || ch == 2) {
            return (cfg != null && "bar".equals(cfg.boostUnit)) ? fixed(v * 0.0689476, 1) : fixed(v, 0);
        }
        if (ch == 3) return fixed(v, 0);
        if (ch == 4) {
            return (cfg != null && "afr".equals(cfg.fuelUnit)) ? fixed(v * 14.7, 1) : fixed(v, 1);
        }
        if (ch == 5) {
            return (cfg != null && "C".equals(cfg.tempUnit)) ? fixed((v - 32.0) / 1.8, 0) : fixed(v, 0);
        }
        if (ch == 6) {
            return (cfg != null && "psi".equals(cfg.fuelPressUnit)) ? fixed(v * 14.5037738, 0) : fixed(v, 1);
        }
        if (ch == 7) {
            if (cfg != null && "psi".equals(cfg.fuelPressUnit)) return fixed(v * 145.037738, 0);
            if (cfg != null && "bar".equals(cfg.fuelPressUnit)) return fixed(v * 10.0, 0);
            return fixed(v, 0);
        }
        if (ch == 8 || ch == 9 || ch == 10) return fixed(v, 0);
        return fixed(v, 1);
    }

    private static String formatGraphChannelValue(int ch, double v, Ds1Config cfg) {
        if (Double.isNaN(v)) return "--";
        if (ch == 0) return fixed(v, 0); // RPM
        if (ch == 1 || ch == 2) {
            return (cfg != null && "bar".equals(cfg.boostUnit)) ? fixed(v * 0.0689476, 2) : fixed(v, 1);
        }
        if (ch == 3) return fixed(v, 1); // Knock deg
        if (ch == 4) {
            return (cfg != null && "afr".equals(cfg.fuelUnit)) ? fixed(v * 14.7, 1) : fixed(v, 2);
        }
        if (ch == 5) { // IAT (moved directly under Lambda)
            return (cfg != null && "C".equals(cfg.tempUnit)) ? fixed((v - 32.0) / 1.8, 0) : fixed(v, 0);
        }
        if (ch == 6) { // LPFP
            return (cfg != null && "psi".equals(cfg.fuelPressUnit)) ? fixed(v * 14.5037738, 0) : fixed(v, 1);
        }
        if (ch == 7) { // HPFP
            if (cfg != null && "psi".equals(cfg.fuelPressUnit)) return fixed(v * 145.037738, 0);
            if (cfg != null && "bar".equals(cfg.fuelPressUnit)) return fixed(v * 10.0, 0);
            return fixed(v, 1);
        }
        if (ch == 8 || ch == 10) return fixed(v, 0) + "%"; // WGD / Pedal
        if (ch == 9) return fixed(v, 1) + "%"; // STFT
        return fixed(v, 1);
    }

    private static String shortPathLeaf(String p, int maxLen) {
        if (p == null) return "--";
        int s = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        String leaf = (s >= 0 && s + 1 < p.length()) ? p.substring(s + 1) : p;
        if (leaf.length() > maxLen) leaf = leaf.substring(0, maxLen);
        return leaf;
    }

    public static String shortTuneName(String p, int maxLen) {
        if (p == null || p.length() == 0) return "--";
        int s = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        String leaf = (s >= 0 && s + 1 < p.length()) ? p.substring(s + 1) : p;
        String low = leaf.toLowerCase();
        if ((low.startsWith("med17_1_1_") || low.startsWith("med17_1_1 ")) && leaf.length() > 16) {
            leaf = leaf.substring(10).trim();
        }
        if (leaf.length() <= maxLen || maxLen < 12) {
            return leaf.length() > maxLen ? leaf.substring(0, maxLen) : leaf;
        }
        int keepTail = Math.min(12, maxLen / 2);
        int keepHead = maxLen - keepTail - 2;
        if (keepHead < 4) return leaf.substring(0, maxLen);
        return leaf.substring(0, keepHead) + ".." + leaf.substring(leaf.length() - keepTail);
    }

    private static int parseDigits(String s, int from, int len) {
        if (s == null || from < 0 || len <= 0 || from + len > s.length()) return -1;
        int val = 0;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(from + i);
            if (c < '0' || c > '9') return -1;
            val = val * 10 + (c - '0');
        }
        return val;
    }

    private static String formatCompactStamp(int yr, int mo, int dy, int hr, int mn) {
        int h12 = hr % 12;
        if (h12 == 0) h12 = 12;
        int yy = yr % 100;
        return mo + "/" + dy + "/" + (yy < 10 ? "0" : "") + yy
                + " " + h12 + ":" + (mn < 10 ? "0" : "") + mn
                + (hr >= 12 ? "p" : "a");
    }

    /** Formats a saved dyno/drag timestamp as compact 12-hr M/D/YY h:mma/p (filename first, GMT epoch fallback). */
    public static String formatSavedRunStamp(String fileName, String dateStr) {
        if (fileName != null && fileName.length() > 0) {
            String clean = Ds1Logger.stripLeadingDot(fileName);
            int n = clean.length();
            for (int i = 0; i + 19 <= n; i++) {
                if (i > 0 && clean.charAt(i - 1) != '_') continue;
                if (clean.charAt(i + 4) != '-' || clean.charAt(i + 7) != '-' || clean.charAt(i + 10) != '_') continue;
                char sep = clean.charAt(i + 13);
                if ((sep != '-' && sep != '.') || clean.charAt(i + 16) != sep) continue;
                int yr = parseDigits(clean, i, 4);
                int mo = parseDigits(clean, i + 5, 2);
                int dy = parseDigits(clean, i + 8, 2);
                int hr = parseDigits(clean, i + 11, 2);
                int mn = parseDigits(clean, i + 14, 2);
                int sc = parseDigits(clean, i + 17, 2);
                if (yr >= 2020 && yr <= 2099 && mo >= 1 && mo <= 12 && dy >= 1 && dy <= 31
                        && hr >= 0 && hr <= 23 && mn >= 0 && mn <= 59 && sc >= 0 && sc <= 59) {
                    return formatCompactStamp(yr, mo, dy, hr, mn);
                }
            }
        }
        if (dateStr != null && dateStr.length() > 0) {
            try {
                long ms = Long.parseLong(dateStr.trim());
                if (ms >= 1577836800000L) {
                    Calendar cal = Calendar.getInstance(java.util.TimeZone.getTimeZone("GMT"));
                    cal.setTime(new java.util.Date(ms));
                    int yr = cal.get(Calendar.YEAR);
                    if (yr >= 2020 && yr <= 2099) {
                        return formatCompactStamp(yr,
                                cal.get(Calendar.MONTH) + 1,
                                cal.get(Calendar.DAY_OF_MONTH),
                                cal.get(Calendar.HOUR_OF_DAY),
                                cal.get(Calendar.MINUTE));
                    }
                }
            } catch (Throwable ignored) {}
        }
        return "";
    }

    /** Word-wraps text cleanly at spaces for fixed-width modal boxes (pure Java 1.4). */
    public static String[] wrapLines(String text, int maxChars, int maxLines) {
        if (text == null || maxChars <= 0 || maxLines <= 0) return new String[0];
        StringBuffer norm = new StringBuffer(text.length());
        boolean prevSpace = true;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch <= ' ') {
                if (!prevSpace) {
                    norm.append(' ');
                    prevSpace = true;
                }
            } else {
                norm.append(ch);
                prevSpace = false;
            }
        }
        String s = norm.toString().trim();
        if (s.length() == 0) return new String[0];
        Vector out = new Vector();
        int pos = 0;
        int n = s.length();
        while (pos < n && out.size() < maxLines) {
            while (pos < n && s.charAt(pos) == ' ') pos++;
            if (pos >= n) break;
            if (n - pos <= maxChars) {
                out.addElement(s.substring(pos));
                pos = n;
                break;
            }
            if (out.size() == maxLines - 1) {
                int cutMax = Math.max(1, maxChars - 3);
                int cut = cutMax;
                int sp = s.lastIndexOf(' ', pos + cutMax);
                if (sp > pos) cut = sp - pos;
                out.addElement(s.substring(pos, pos + cut).trim() + "...");
                pos = n;
                break;
            }
            int limit = pos + maxChars;
            int sp = s.lastIndexOf(' ', limit);
            if (sp > pos) {
                out.addElement(s.substring(pos, sp));
                pos = sp + 1;
            } else {
                out.addElement(s.substring(pos, limit));
                pos = limit;
            }
        }
        String[] res = new String[out.size()];
        for (int i = 0; i < out.size(); i++) res[i] = (String) out.elementAt(i);
        return res;
    }

    private void drawToolButtonBox(Graphics2D g, int x, int y, int w, int h, boolean focused, boolean active) {
        int bg = focused ? 0xFF2B090C : (active ? 0xFF1A1F2A : 0xFF0D0E12);
        int brd = focused ? COL_RED : (active ? 0xFF475569 : 0xFF282C34);
        drawBox(g, x, y, w, h, bg, brd, focused ? 2.0f : 1.0f);
    }

    private void drawToolsStaticShell(Graphics2D g, Ds1Config cfg) {
        int page = app.getActiveToolPage();
        if (page == Ds1HwgApp.TOOL_HUB) {
            int hubIdx = app.getToolsHubIdx();
            for (int i = 0; i < Ds1HwgApp.TOOL_COUNT; i++) {
                int y = 66 + i * 43;
                boolean f = (hubIdx == i);
                drawBox(g, 56, y, 296, 38, f ? 0xFF2B090C : 0xFF0D0E12, f ? COL_RED : 0xFF282C34, f ? 2.0f : 1.0f);
            }
            drawBox(g, 368, 66, 374, 296, 0xFF08090C, 0xFF22262E, 1.0f);
            drawLine(g, 384, 116, 726, 116, 0xFF262B35, 1.0f);
            return;
        }
        int fIdx = app.getToolFocusIdx();
        boolean listMode = app.isToolListMode();
        if (page == Ds1HwgApp.TOOL_LAUNCH) {
            drawBox(g, 56, 68, 336, 292, 0xFF08090C, 0xFF22262E, 1.0f);
            drawBox(g, 408, 68, 336, 292, 0xFF08090C, 0xFF22262E, 1.0f);
            boolean editing = app.isToolEditing();
            Ds1State lcDs1 = app.getDs1();
            boolean manualMode = Ds1Config.LAUNCH_ACT_MANUAL.equals(Ds1Config.validLaunchActivationMode(cfg.launchActivationMode));
            boolean btnBusy = lcDs1.isLaunchBusy()
                    || (lcDs1.isLaunchAwaitingDs2Resume() && !lcDs1.isLaunchDs2ResumeStuck(System.currentTimeMillis()));
            for (int b = 0; b < 5; b++) {
                int by = 78 + b * 56;
                if ((b == 2 || b == 3) && b == fIdx && editing) {
                    drawBox(g, 70, by, 308, 48, 0xFF3A2408, COL_AMBER, 2.0f);
                } else if (b == 4 && !manualMode) {
                    drawBox(g, 70, by, 308, 48, 0xFF0A0B0E, 0xFF1C2028, 1.0f);
                } else {
                    boolean active = (b == 4 && lcDs1.isLaunchBank1Active() && !btnBusy);
                    drawToolButtonBox(g, 70, by, 308, 48, fIdx == b, active);
                }
            }
            drawLine(g, 422, 102, 730, 102, 0xFF262B35, 1.0f);
            return;
        }
        if (page == Ds1HwgApp.TOOL_DYNO) {
            if (app.isDynoWeightModalOpen()) {
                drawBox(g, 110, 74, 580, 298, 0xFF0A0C10, COL_RED, 2.0f);
                drawBox(g, 270, 224, 260, 56, 0xFF3A2408, COL_AMBER, 2.0f);
                return;
            }
            if (app.isDynoPickerModalOpen()) {
                drawBox(g, 56, 74, 688, 298, 0xFF0A0C10, COL_RED, 2.0f);
                return;
            }
            boolean crankMode = Ds1Config.DYNO_MODE_CRANK.equals(Ds1Config.validDynoPowerMode(cfg.dynoPowerMode));
            boolean cmpActive = app.isDynoCompareActive();
            int savedViewIdx = app.getDynoSavedViewIdx();
            boolean unitKw = "kw".equals(cfg.powerUnit);
            boolean unitNm = "Nm".equals(cfg.torqueUnit);
            if (cmpActive) {
                drawBox(g, 78, 60, 188, 20, 0xFF10131C, 0xFF3A3F4B, 1.0f);
                fillRect(g, 84, 66, 8, 8, 0xFFFF3B30);
                fillRect(g, 94, 66, 8, 8, 0xFFD97E48);
                drawBox(g, 278, 60, 188, 20, 0xFF10131C, 0xFF3A3F4B, 1.0f);
                fillRect(g, 284, 66, 8, 8, 0xFF38BDF8);
                fillRect(g, 294, 66, 8, 8, 0xFF60A5FA);
            } else {
                drawBox(g, 116, 60, 116, 20, 0xFF10131C, 0xFF3A3F4B, 1.0f);
                fillRect(g, 122, 66, 8, 8, 0xFFFF3B30);
                drawBox(g, 242, 60, 122, 20, 0xFF10131C, 0xFF3A3F4B, 1.0f);
                fillRect(g, 248, 66, 8, 8, 0xFFD97E48);
                if (savedViewIdx >= 0) {
                    drawBox(g, 374, 60, 96, 20, 0xFF10131C, 0xFF38BDF8, 1.0f);
                }
            }
            boolean dScrub = app.isDynoScrubActive();
            drawBox(g, 50, 84, 454, 244, 0xFF050608, dScrub ? 0xFF94A3B8 : 0xFF22262F, dScrub ? 1.5f : 1.0f);
            if (!unitKw && !unitNm) {
                float x5252 = 58.0f + (float) ((5252 - 2500) * 438.0 / 5000.0);
                drawLine(g, x5252, 85.0f, x5252, 327.0f, 0xFF1F2430, 1.0f);
            }
            drawBox(g, 556, 72, 198, 296, 0xFF08090C, 0xFF22262E, 1.0f);
            for (int b = 0; b < 7; b++) {
                if (b == 2 && app.isToolEditing()) {
                    drawBox(g, 568, 130 + b * 30, 174, 26, 0xFF3A2408, COL_AMBER, 2.0f);
                } else {
                    boolean active = (b == 0 && app.isDynoScrubActive())
                            || (b == 1 && crankMode)
                            || (b == 4 && !cmpActive && savedViewIdx >= 0)
                            || (b == 5 && cmpActive);
                    drawToolButtonBox(g, 568, 130 + b * 30, 174, 26, !app.isDynoScrubActive() && fIdx == b, active);
                }
            }
        } else if (page == Ds1HwgApp.TOOL_DRAG) {
            if (app.isDragPickerModalOpen()) {
                drawBox(g, 56, 74, 688, 298, 0xFF0A0C10, COL_RED, 2.0f);
                return;
            }
            drawBox(g, 54, 72, 236, 300, 0xFF08090C, 0xFF22262E, 1.0f);
            for (int b = 0; b < 5; b++) {
                boolean activeBtn = (b == 0 && app.isDragBgArmed()) || (b == 2 && app.getDragRecallIdx() >= 0);
                drawToolButtonBox(g, 70, 176 + b * 34, 204, 28, fIdx == b, activeBtn);
            }
            drawBox(g, 306, 72, 440, 300, 0xFF08090C, 0xFF22262E, 1.0f);
            drawLine(g, 316, 104, 736, 104, 0xFF262B35, 1.2f);
            for (int r = 1; r <= 7; r++) {
                drawLine(g, 316, 104 + r * 33, 736, 104 + r * 33, 0xFF14171D, 1.0f);
            }
        } else if (page == Ds1HwgApp.TOOL_DTC) {
            if (app.getToolConfirmAction() == 5) {
                drawBox(g, 140, 118, 520, 210, 0xFF0A0C10, COL_RED, 2.0f);
                int cc = app.getToolConfirmCursor();
                drawBox(g, 206, 266, 176, 40, cc == 0 ? 0xFF2B090C : 0xFF12151C, cc == 0 ? COL_RED : 0xFF282C34, cc == 0 ? 2.0f : 1.0f);
                drawBox(g, 418, 266, 176, 40, cc == 1 ? 0xFF3A2408 : 0xFF12151C, cc == 1 ? COL_AMBER : 0xFF282C34, cc == 1 ? 2.0f : 1.0f);
            } else {
                drawBox(g, 56, 72, 688, 44, 0xFF08090C, 0xFF22262E, 1.0f);
                drawBox(g, 56, 124, 688, 196, 0xFF08090C, 0xFF22262E, 1.0f);
                drawLine(g, 66, 156, 734, 156, 0xFF262B35, 1.0f);
                for (int b = 0; b < 3; b++) {
                    drawToolButtonBox(g, 56 + b * 236, 330, 216, 36, fIdx == b, false);
                }
            }
        } else if (page == Ds1HwgApp.TOOL_TUNE_MGR) {
            int calSt = app.getDs1().getCalFlashStage();
            if (calSt != Ds1State.CAL_IDLE) {
                boolean ds1Conn = app.getDs1().isWsConnected();
                int calBorder = (calSt == Ds1State.CAL_ERROR) ? COL_RED
                        : ((calSt == Ds1State.CAL_DONE || calSt == Ds1State.CAL_WAIT_IGN_OFF
                                || (calSt == Ds1State.CAL_WAIT_CLEAR_DTCS && ds1Conn)) ? COL_GREEN : COL_AMBER);
                drawBox(g, 90, 96, 620, 262, 0xFF0A0C10, calBorder, 2.0f);
                if (calSt == Ds1State.CAL_PROMPT_CONFIRM || calSt == Ds1State.CAL_PROMPT_FAULTS || calSt == Ds1State.CAL_DONE) {
                    int cb = app.getToolCalModalBtn();
                    drawBox(g, 186, 294, 190, 40, cb == 0 ? 0xFF2B090C : 0xFF12151C, cb == 0 ? COL_RED : 0xFF282C34, cb == 0 ? 2.0f : 1.0f);
                    drawBox(g, 424, 294, 190, 40, cb == 1 ? 0xFF3A2408 : 0xFF12151C, cb == 1 ? COL_AMBER : 0xFF282C34, cb == 1 ? 2.0f : 1.0f);
                } else if (calSt == Ds1State.CAL_WAIT_IGN_OFF || calSt == Ds1State.CAL_ERROR) {
                    drawToolButtonBox(g, 240, 294, 320, 40, true, false);
                } else if (calSt == Ds1State.CAL_WAIT_CLEAR_DTCS) {
                    if (ds1Conn) {
                        drawToolButtonBox(g, 240, 294, 320, 40, true, false);
                    } else {
                        drawBox(g, 240, 294, 320, 40, 0xFF101216, 0xFF282C34, 1.0f);
                    }
                } else if (calSt == Ds1State.CAL_FLASHING) {
                    drawBox(g, 146, 224, 508, 22, 0xFF040507, 0xFF333946, 1.0f);
                    double pct = 0.0;
                    int tot = app.getDs1().getCalFlashTotalKb();
                    int cur = app.getDs1().getCalFlashCurKb();
                    if (tot > 0) pct = Math.max(0.0, Math.min(1.0, (double) cur / (double) tot));
                    int fw = (int) Math.round(pct * 504.0);
                    if (fw > 0) fillRect(g, 148, 226, fw, 18, COL_AMBER);
                }
            } else if (app.getToolConfirmAction() == 6) {
                drawBox(g, 120, 112, 560, 224, 0xFF0A0C10, COL_RED, 2.0f);
                int cc = app.getToolConfirmCursor();
                drawBox(g, 196, 272, 180, 40, cc == 0 ? 0xFF2B090C : 0xFF12151C, cc == 0 ? COL_RED : 0xFF282C34, cc == 0 ? 2.0f : 1.0f);
                drawBox(g, 424, 272, 180, 40, cc == 1 ? 0xFF3A2408 : 0xFF12151C, cc == 1 ? COL_AMBER : 0xFF282C34, cc == 1 ? 2.0f : 1.0f);
            } else {
                drawBox(g, 56, 70, 688, 48, 0xFF08090C, 0xFF22262E, 1.0f);
                drawBox(g, 56, 126, 444, 232, 0xFF08090C, listMode ? COL_RED : 0xFF22262E, listMode ? 2.0f : 1.0f);
                for (int b = 0; b < 4; b++) {
                    drawToolButtonBox(g, 514, 126 + b * 60, 230, 44, !listMode && fIdx == b, (b == 0 && listMode));
                }
            }
        } else if (page == Ds1HwgApp.TOOL_MAP_FAILOVER) {
            if (app.getToolConfirmAction() == 7) {
                drawBox(g, 140, 118, 520, 210, 0xFF0A0C10, COL_RED, 2.0f);
                int cc = app.getToolConfirmCursor();
                drawBox(g, 206, 266, 176, 40, cc == 0 ? 0xFF2B090C : 0xFF12151C, cc == 0 ? COL_RED : 0xFF282C34, cc == 0 ? 2.0f : 1.0f);
                drawBox(g, 418, 266, 176, 40, cc == 1 ? 0xFF3A2408 : 0xFF12151C, cc == 1 ? COL_AMBER : 0xFF282C34, cc == 1 ? 2.0f : 1.0f);
                return;
            }
            boolean editing = app.isToolEditing();
            drawBox(g, 56, 64, 688, 34, 0xFF08090C, 0xFF22262E, 1.0f);
            drawBox(g, 56, 104, 336, 262, 0xFF08090C, 0xFF22262E, 1.0f);
            drawBox(g, 408, 104, 336, 262, 0xFF08090C, 0xFF22262E, 1.0f);
            for (int r = 0; r < 8; r++) {
                int ry = 108 + r * 32;
                boolean focused = (fIdx == r);
                boolean ed = focused && editing;
                int bg = ed ? 0xFF3A2408 : (focused ? 0xFF2B090C : 0xFF0D0E12);
                int brd = ed ? COL_AMBER : (focused ? COL_RED : 0xFF282C34);
                drawBox(g, 64, ry, 320, 28, bg, brd, focused ? 2.0f : 1.0f);
            }
            for (int i = 0; i < 7; i++) {
                int rIdx = 8 + i;
                int vRow = (i == 6) ? 7 : i;
                int ry = 108 + vRow * 32;
                boolean focused = (fIdx == rIdx);
                boolean ed = focused && editing;
                int bg = ed ? 0xFF3A2408 : (focused ? 0xFF2B090C : 0xFF0D0E12);
                int brd = ed ? COL_AMBER : (focused ? COL_RED : 0xFF282C34);
                drawBox(g, 416, ry, 320, 28, bg, brd, focused ? 2.0f : 1.0f);
            }
        } else if (page == Ds1HwgApp.TOOL_FILE_MGR) {
            if (app.getToolConfirmAction() != 0) {
                drawBox(g, 160, 126, 480, 204, 0xFF0A0C10, COL_RED, 2.0f);
                int cc = app.getToolConfirmCursor();
                drawBox(g, 210, 258, 170, 40, cc == 0 ? 0xFF2B090C : 0xFF12151C, cc == 0 ? COL_RED : 0xFF282C34, cc == 0 ? 2.0f : 1.0f);
                drawBox(g, 420, 258, 170, 40, cc == 1 ? 0xFF3A2408 : 0xFF12151C, cc == 1 ? COL_AMBER : 0xFF282C34, cc == 1 ? 2.0f : 1.0f);
            } else {
                drawBox(g, 56, 70, 444, 38, 0xFF08090C, 0xFF22262E, 1.0f);
                drawBox(g, 56, 116, 444, 228, 0xFF08090C, listMode ? COL_RED : 0xFF22262E, listMode ? 2.0f : 1.0f);
                for (int b = 0; b < 5; b++) {
                    drawToolButtonBox(g, 514, 70 + b * 48, 230, 38, !listMode && fIdx == b, (b == 1 && listMode));
                }
            }
        }
    }

    private void addToolsStaticTexts(Ds1Config cfg) {
        int page = app.getActiveToolPage();
        if (page == Ds1HwgApp.TOOL_HUB) {
            int hubIdx = app.getToolsHubIdx();
            for (int i = 0; i < Ds1HwgApp.TOOL_COUNT; i++) {
                addText(74, 74 + i * 43, Ds1HwgApp.TOOL_NAMES[i], fontSm, hubIdx == i ? COL_WHITE : 0xFFB8BEC8);
            }
            addCenteredText(555, 82, Ds1HwgApp.TOOL_NAMES[hubIdx], fontMd, COL_WHITE);
            String badge;
            int badgeCol;
            String d1, d2, d3;
            if (hubIdx == Ds1HwgApp.TOOL_LAUNCH) {
                addText(388, 126, "HOW TO LAUNCH:", fontXs, COL_WHITE);
                addText(388, 146, "1. (Optional) Disable ESP", fontXs, 0xFFD0D5DF);
                addText(388, 164, "2. Come to a complete stop", fontXs, 0xFFD0D5DF);
                addText(388, 182, "3. Hold brake pedal firmly", fontXs, 0xFFD0D5DF);
                addText(388, 200, "4. Press throttle to 100%", fontXs, 0xFFD0D5DF);
                addText(388, 218, "5. Release brake to launch", fontXs, 0xFFD0D5DF);
                addText(388, 246, "Modes: Off, Manual (1-Run), or Auto", fontXs, 0xFF93C5FD);
                addText(388, 274, "C".equals(cfg.tempUnit)
                        ? "Disabled if trans oil < 54C or > 104C"
                        : "Disabled if trans oil < 130F or > 220F", fontXs, COL_AMBER);
                addText(388, 294, "C".equals(cfg.tempUnit)
                        ? "(Safe launch window: 54 - 104C)"
                        : "(Safe launch window: 130 - 220F)", fontXs, COL_MUTED);
                addCenteredText(555, 336, "Enter = Open Tool  |  Back = Gauges", fontXs, COL_MUTED);
                return;
            } else if (hubIdx == Ds1HwgApp.TOOL_DYNO) {
                badge = "READY"; badgeCol = COL_GREEN;
                d1 = "3rd-gear WOT HP/TQ curve plotter";
                d2 = "Save up to 12 runs + overlay compare";
                d3 = "Captures only when Virtual Dyno is open";
            } else if (hubIdx == Ds1HwgApp.TOOL_DRAG) {
                addCenteredText(555, 136, app.isDragBgArmed() ? "ARMED" : "READY", fontXs, app.isDragBgArmed() ? 0xFF38BDF8 : COL_GREEN);
                addText(388, 172, "60ft, 0-60, 0-100, 60-130, 1/8 & 1/4", fontXs, 0xFFD0D5DF);
                addText(388, 200, "Monitors slope for run validation", fontXs, 0xFFD0D5DF);
                addText(388, 228, "ECU data timers + auto tire calibration", fontXs, 0xFFD0D5DF);
                addText(388, 256, "Also supports external USB/Wi-Fi GPS", fontXs, 0xFFD0D5DF);
                addText(388, 286, "Arm Timer disarms after each run", fontXs, COL_MUTED);
                addCenteredText(555, 336, "Enter = Open Tool  |  Back = Gauges", fontXs, COL_MUTED);
                return;
            } else if (hubIdx == Ds1HwgApp.TOOL_MAP_FAILOVER) {
                if (app.getDs1().isFailoverLatched()) {
                    badge = "TRIPPED"; badgeCol = COL_RED;
                } else if (cfg.mapFailoverEnabled) {
                    badge = "ARMED -> MAP " + Ds1Config.clampMapSlot(cfg.mapFailoverTarget); badgeCol = COL_GREEN;
                } else {
                    badge = "OFF"; badgeCol = COL_MUTED;
                }
                d1 = "Auto WOT failover on Knock, LPFP or HPFP";
                d2 = "Instant + adjustable timed switch triggers";
                d3 = "Stays on failover map until manually changed";
            } else if (hubIdx == Ds1HwgApp.TOOL_TUNE_MGR) {
                badge = "READY"; badgeCol = COL_GREEN;
                d1 = "Cal flash .bin / .ben tunes (Engine OFF)";
                d2 = "Ign-off cycle + post-flash DTC clear";
                d3 = "Upload tunes via phone: /tunes";
            } else if (hubIdx == Ds1HwgApp.TOOL_DTC) {
                badge = "READY"; badgeCol = COL_GREEN;
                d1 = "Read, save & clear ECU fault codes";
                d2 = "Exports DTC_*.txt reports to /logs";
                d3 = "Works with Ignition ON or Engine running";
            } else {
                badge = "READY"; badgeCol = COL_GREEN;
                d1 = "Browse CSV logs, Dyno runs & Drag slips";
                d2 = "Delete individual files or all CSV logs";
                d3 = "Web portal: http://192.168.1.1:8080/MMI";
            }
            addCenteredText(555, 138, badge, fontXs, badgeCol);
            addText(388, 178, d1, fontXs, 0xFFD0D5DF);
            addText(388, 210, d2, fontXs, 0xFFD0D5DF);
            addText(388, 242, d3, fontXs, COL_MUTED);
            addCenteredText(555, 336, "Enter = Open Tool  |  Back = Gauges", fontXs, COL_MUTED);
            return;
        }
        if (page == Ds1HwgApp.TOOL_DYNO) {
            if (app.isDynoWeightModalOpen()) {
                boolean metricWt = Ds1Config.isMetricWeight(cfg);
                addCenteredText(400, 88, "VEHICLE WEIGHT SETUP", fontMd, COL_RED);
                addCenteredText(400, 132, metricWt
                        ? "Enter total weight WITH FULL TANK (90.1 L) + DRIVER"
                        : "Enter total weight WITH FULL TANK (23.8 gal) + DRIVER", fontXs, COL_WHITE);
                addCenteredText(400, 158, "Fuel burn weight reduction is calculated automatically", fontXs, COL_MUTED);
                addCenteredText(400, 338, "Rotate = Adjust Weight  |  Enter / Back = Save & Close", fontXs, COL_MUTED);
                return;
            }
            if (app.isDynoPickerModalOpen()) {
                int pMode = app.getDynoPickerMode();
                if (pMode == Ds1HwgApp.DYNO_PICKER_CMP_STEP1) {
                    addCenteredText(400, 86, "Compare Dyno (1/2): Select First Run", fontMd, COL_WHITE);
                    addCenteredText(400, 348, "Rotate = Select  |  Enter = Next  |  Back = Cancel", fontXs, COL_MUTED);
                } else if (pMode == Ds1HwgApp.DYNO_PICKER_CMP_STEP2) {
                    int p1 = app.getDynoComparePendingFirstIdx();
                    addCenteredText(400, 86, "Compare Dyno (2/2): Select Second Run", fontMd, COL_WHITE);
                    addCenteredText(400, 348, "Run 1: #" + (p1 + 1) + "  |  Enter = Compare  |  Back = Step 1", fontXs, COL_MUTED);
                } else {
                    addCenteredText(400, 86, "Select Saved Dyno Run", fontMd, COL_WHITE);
                    addCenteredText(400, 348, "Rotate = Select  |  Enter = Load  |  Back = Cancel", fontXs, COL_MUTED);
                }
                return;
            }
            boolean crankMode = Ds1Config.DYNO_MODE_CRANK.equals(Ds1Config.validDynoPowerMode(cfg.dynoPowerMode));
            boolean unitKw = "kw".equals(cfg.powerUnit);
            boolean unitNm = "Nm".equals(cfg.torqueUnit);
            String pwrUnitLbl = unitKw ? "kW" : (crankMode ? "HP" : "WHP");
            String tqUnitLbl = unitNm ? "Nm" : (crankMode ? "TQ" : "WTQ");
            addRightText(46, 66, pwrUnitLbl, fontSub, 0xFFFF7A72);
            addText(509, 66, tqUnitLbl, fontSub, 0xFFEEA572);

            boolean cmpActive = app.isDynoCompareActive();
            int cmpFirst = app.getDynoCompareFirstIdx();
            int cmpSecond = app.getDynoCompareSecondIdx();
            int savedViewIdx = app.getDynoSavedViewIdx();
            Ds1DynoTracker.SavedDynoRun[] sRuns = app.getCachedSavedDynoRuns();
            int nSaved = (sRuns != null) ? sRuns.length : 0;

            if (cmpActive) {
                String priLeg = (cmpSecond == Ds1HwgApp.DYNO_CMP_CURRENT ? "Live (" : ("#" + (cmpFirst + 1) + " (")) + pwrUnitLbl + "/" + tqUnitLbl + ")";
                int secNum = (cmpSecond == Ds1HwgApp.DYNO_CMP_CURRENT ? cmpFirst : cmpSecond) + 1;
                String secLeg = "#" + secNum + " (" + pwrUnitLbl + "/" + tqUnitLbl + ")";
                addText(106, 63, priLeg, fontXs, 0xFFFFC0B8);
                addText(306, 63, secLeg, fontXs, 0xFF38BDF8);
            } else {
                addText(134, 63, "Red: " + pwrUnitLbl, fontXs, 0xFFFF7A72);
                addText(260, 63, "Brn: " + tqUnitLbl, fontXs, 0xFFEEA572);
                if (savedViewIdx >= 0 && savedViewIdx < nSaved) {
                    addCenteredText(422, 63, "Saved #" + (savedViewIdx + 1), fontXs, 0xFF38BDF8);
                }
            }
            String[] rpms = new String[] { "2500", "3500", "4500", "5500", "6500", "7500" };
            for (int r = 0; r < rpms.length; r++) {
                addCenteredText(Math.round(58.0f + (r * 438.0f) / 5.0f), 333, rpms[r], fontXs, COL_MUTED);
            }
            addCenteredText(655, 134, app.isDynoScrubActive() ? "Exit Scrub" : "Scrub Curve", fontXs, COL_WHITE);
            addCenteredText(655, 164, crankMode ? "Mode: Crank" : "Mode: Wheel", fontXs, crankMode ? COL_AMBER : COL_WHITE);
            String wtLabel = Ds1Config.isMetricWeight(cfg)
                    ? (Math.round(cfg.dynoFullWeightLb * 0.45359237) + " kg")
                    : (cfg.dynoFullWeightLb + " lb");
            addCenteredText(655, 194, "Weight: " + wtLabel, fontXs, COL_WHITE);
            addCenteredText(655, 224, "Save Run", fontXs, COL_WHITE);
            String savedLbl = (!cmpActive && savedViewIdx >= 0 && savedViewIdx < nSaved) ? ("Saved #" + (savedViewIdx + 1) + " >") : "Saved Runs >";
            addCenteredText(655, 254, savedLbl, fontXs, (!cmpActive && savedViewIdx >= 0) ? 0xFF38BDF8 : COL_WHITE);
            String cmpLbl = "Compare Dyno >";
            if (cmpActive) {
                cmpLbl = (cmpSecond == Ds1HwgApp.DYNO_CMP_CURRENT)
                        ? ("Cmp #" + (cmpFirst + 1) + "/Live >")
                        : ("Cmp #" + (cmpFirst + 1) + "/#" + (cmpSecond + 1) + " >");
            }
            addCenteredText(655, 284, cmpLbl, fontXs, cmpActive ? 0xFF38BDF8 : COL_WHITE);
            addCenteredText(655, 314, "Reset Dyno", fontXs, COL_WHITE);
        } else if (page == Ds1HwgApp.TOOL_DRAG) {
            if (app.isDragPickerModalOpen()) {
                addCenteredText(400, 86, "Select Saved Drag Slip", fontMd, COL_WHITE);
                addCenteredText(400, 348, "Rotate = Select  |  Enter = Load  |  Back = Cancel", fontXs, COL_MUTED);
                return;
            }
            boolean bgArm = app.isDragBgArmed();
            addCenteredText(172, 182, bgArm ? "Timer Armed: ON" : "Arm Timer", fontXs, bgArm ? 0xFF38BDF8 : COL_WHITE);
            addCenteredText(172, 216, "Save Slip", fontXs, COL_WHITE);
            Ds1DynoTracker.SavedDragSlip[] slips = app.getCachedSavedDragSlips();
            int rIdx = app.getDragRecallIdx();
            String recLbl = (rIdx >= 0 && slips != null && rIdx < slips.length) ? ("Slip #" + (rIdx + 1) + " >") : "Saved Slips >";
            addCenteredText(172, 250, recLbl, fontXs, rIdx >= 0 ? 0xFF38BDF8 : COL_WHITE);
            addCenteredText(172, 284, "Reset Timer", fontXs, COL_WHITE);
            addCenteredText(172, 318, "GPS & Tire Setup >", fontXs, COL_AMBER);
            addText(320, 79, "METRIC", fontXs, COL_MUTED);
            addRightText(524, 79, "SLOPE", fontXs, COL_MUTED);
            addRightText(636, 79, rIdx >= 0 ? "RECALLED" : "CURRENT", fontXs, rIdx >= 0 ? 0xFF38BDF8 : COL_WHITE);
            addRightText(734, 79, "BEST", fontXs, COL_GREEN);
            String[] labels = new String[] { "60 ft", "0-60 mph", "0-100 mph", "60-130", "1/8 Mile", "1/8 Trap", "1/4 Mile", "1/4 Trap" };
            for (int r = 0; r < labels.length; r++) {
                addText(320, 111 + r * 33, labels[r], fontXs, 0xFF9AA0AC);
            }
        } else if (page == Ds1HwgApp.TOOL_DTC) {
            if (app.getToolConfirmAction() == 5) {
                int cc = app.getToolConfirmCursor();
                addCenteredText(400, 142, "CLEAR ECU FAULT CODES?", fontMd, COL_RED);
                addCenteredText(400, 190, "Works with Ignition ON or Engine running.", fontXs, COL_WHITE);
                addCenteredText(400, 216, "Resets stored VAG / OBD fault codes on MED17.1.1.", fontXs, COL_MUTED);
                addCenteredText(294, 276, "Cancel", fontSm, cc == 0 ? COL_WHITE : COL_MUTED);
                addCenteredText(506, 276, "Clear DTCs", fontSm, cc == 1 ? COL_AMBER : COL_MUTED);
            } else {
                addText(72, 132, "DTC / STATUS LINE", fontXs, COL_MUTED);
                addRightText(730, 132, app.getDs1().isWsConnected() ? "DS1 READY" : "OFFLINE", fontXs, app.getDs1().isWsConnected() ? COL_GREEN : COL_MUTED);
                addCenteredText(164, 340, "Read DTCs", fontXs, COL_WHITE);
                addCenteredText(400, 340, "Save Report", fontXs, COL_WHITE);
                addCenteredText(636, 340, "Clear DTCs", fontXs, 0xFFFCA5A5);
            }
        } else if (page == Ds1HwgApp.TOOL_TUNE_MGR) {
            int calSt = app.getDs1().getCalFlashStage();
            if (calSt != Ds1State.CAL_IDLE) {
                Ds1State dS = app.getDs1();
                String tLeaf = shortTuneName(dS.getCalPendingTunePath(), 40);
                if (calSt == Ds1State.CAL_PROMPT_CONFIRM || calSt == Ds1State.CAL_PROMPT_FAULTS) {
                    int cb = app.getToolCalModalBtn();
                    addCenteredText(400, 118, calSt == Ds1State.CAL_PROMPT_FAULTS ? "ECU HAS FAULTS - CONTINUE?" : "CONFIRM CALIBRATION FLASH", fontMd, COL_AMBER);
                    addCenteredText(400, 156, tLeaf, fontXs, COL_WHITE);
                    String[] prLines = wrapLines(dS.getCalPromptText(), 48, 3);
                    for (int li = 0; li < prLines.length; li++) {
                        addCenteredText(400, 186 + li * 20, prLines[li], fontXs, COL_AMBER);
                    }
                    String flts = dS.getCalFaultCodes();
                    if (flts.length() > 0) {
                        addCenteredText(400, 186 + prLines.length * 20 + 6,
                                "DTC: " + (flts.length() > 44 ? flts.substring(0, 44) : flts), fontXs, COL_RED);
                    }
                    addCenteredText(281, 304, "Cancel Flash", fontXs, cb == 0 ? COL_WHITE : COL_MUTED);
                    addCenteredText(519, 304, "Yes, Flash", fontXs, cb == 1 ? COL_AMBER : COL_MUTED);
                } else if (calSt == Ds1State.CAL_STOPPING_DS2 || calSt == Ds1State.CAL_STARTING || calSt == Ds1State.CAL_FLASHING) {
                    addCenteredText(400, 118, "FLASHING CALIBRATION", fontMd, COL_AMBER);
                    addCenteredText(400, 158, "DO NOT UNPLUG DS1 OR TURN OFF IGNITION", fontXs, COL_RED);
                    addCenteredText(400, 192, dS.getCalStatusDetail(), fontXs, COL_WHITE);
                    int curK = dS.getCalFlashCurKb();
                    int totK = dS.getCalFlashTotalKb();
                    addCenteredText(400, 260, (totK > 0) ? (curK + " / " + totK + " KB (" + ((curK * 100) / totK) + "%)") : tLeaf, fontXs, COL_WHITE);
                } else if (calSt == Ds1State.CAL_WAIT_IGN_OFF) {
                    addCenteredText(400, 116, "CALIBRATION FLASH COMPLETE!", fontMd, COL_GREEN);
                    addCenteredText(400, 154, "1. Press Start/Stop TWICE (Ign + MMI OFF).", fontXs, COL_WHITE);
                    addCenteredText(400, 178, "2. Wait 10+ sec, then press ONCE (Ign ON).", fontXs, COL_WHITE);
                    addCenteredText(400, 202, "3. When screen returns, press Enter below.", fontXs, COL_WHITE);
                    addCenteredText(400, 236, "(Keep foot OFF brake - Engine OFF for DTC clear)", fontXs, COL_MUTED);
                    addCenteredText(400, 304, "Wait 10s Complete >", fontXs, COL_AMBER);
                } else if (calSt == Ds1State.CAL_WAIT_CLEAR_DTCS) {
                    boolean ds1Conn = dS.isWsConnected();
                    if (ds1Conn) {
                        addCenteredText(400, 118, "READY TO CLEAR FAULT CODES", fontMd, COL_GREEN);
                        addCenteredText(400, 168, "DS1 connected - ready to clear fault codes.", fontXs, COL_WHITE);
                        addCenteredText(400, 198, "Press Enter to clear post-flash ECU DTCs.", fontXs, COL_MUTED);
                        addCenteredText(400, 304, "Clear Fault Codes", fontXs, COL_AMBER);
                    } else {
                        addCenteredText(400, 118, "RECONNECTING TO DS1...", fontMd, COL_AMBER);
                        addCenteredText(400, 168, "Waiting for DS1 to reconnect after ignition cycle.", fontXs, COL_AMBER);
                        addCenteredText(400, 198, "Keep Ignition ON (Engine OFF) - unlocks when ready.", fontXs, COL_MUTED);
                        addCenteredText(400, 304, "Clear Fault Codes", fontXs, 0xFF4B5563);
                    }
                } else if (calSt == Ds1State.CAL_CLEARING_DTCS) {
                    addCenteredText(400, 180, "CLEARING ECU FAULT CODES...", fontMd, COL_AMBER);
                    addCenteredText(400, 230, "Please wait for DS1 Reset completion.", fontXs, COL_WHITE);
                } else if (calSt == Ds1State.CAL_DONE) {
                    int cb = app.getToolCalModalBtn();
                    addCenteredText(400, 122, "FLASH & RESET COMPLETE", fontMd, COL_GREEN);
                    addCenteredText(400, 172, "Drive gently several minutes so O2/lambda sensors stabilize.", fontXs, COL_WHITE);
                    addCenteredText(400, 206, "Active Flash: " + shortPathLeaf(dS.getVerEcuTxt(), 34), fontXs, COL_MUTED);
                    addCenteredText(281, 304, "Read DTCs", fontXs, cb == 0 ? COL_WHITE : COL_MUTED);
                    addCenteredText(519, 304, "Finish & Resume", fontXs, cb == 1 ? COL_GREEN : COL_MUTED);
                } else {
                    addCenteredText(400, 126, "CALIBRATION FLASH STOPPED", fontMd, COL_RED);
                    addCenteredText(400, 186, dS.getCalStatusDetail(), fontXs, COL_WHITE);
                    addCenteredText(400, 304, "Close & Resume", fontXs, COL_WHITE);
                }
                if (calSt == Ds1State.CAL_WAIT_CLEAR_DTCS && app.getToolStatusMsg().length() > 0) {
                    String mSt = app.getToolStatusMsg();
                    addCenteredText(400, 338, mSt.length() > 54 ? mSt.substring(0, 54) : mSt, fontXs, COL_AMBER);
                }
            } else if (app.getToolConfirmAction() == 6) {
                int cc = app.getToolConfirmCursor();
                Ds1State.DirEntry[] entries = app.getFilteredTuneEntries();
                int sel = app.getToolListIdx();
                String tLeaf = (entries != null && sel >= 0 && sel < entries.length) ? shortTuneName(entries[sel].path, 40) : "--";
                addCenteredText(400, 134, "CALIBRATION FLASH ONLY?", fontMd, COL_RED);
                addCenteredText(400, 180, tLeaf, fontXs, COL_WHITE);
                addCenteredText(400, 210, "Ignition ON / Engine OFF | Battery >= 11.2V (12V+ rec)", fontXs, COL_AMBER);
                addCenteredText(400, 236, "(Full / Stock flash stays in DS1 web UI)", fontXs, COL_MUTED);
                addCenteredText(286, 282, "Cancel", fontSm, cc == 0 ? COL_WHITE : COL_MUTED);
                addCenteredText(514, 282, "Start Cal Flash", fontSm, cc == 1 ? COL_AMBER : COL_MUTED);
            } else {
                String[] bLabels = new String[] {
                    app.isToolListMode() ? "Done Scrolling" : "Browse Tunes",
                    "Refresh DIR",
                    "Cal Flash",
                    "Upload (/tunes)"
                };
                for (int b = 0; b < 4; b++) {
                    addCenteredText(629, 140 + b * 60, bLabels[b], fontXs, (b == 2) ? COL_AMBER : ((b == 3) ? COL_GREEN : COL_WHITE));
                }
            }
        } else if (page == Ds1HwgApp.TOOL_LAUNCH) {
            Ds1State lcDs1 = app.getDs1();
            boolean busy = lcDs1.isLaunchBusy()
                    || (lcDs1.isLaunchAwaitingDs2Resume() && !lcDs1.isLaunchDs2ResumeStuck(System.currentTimeMillis()));
            boolean synced = lcDs1.isLaunchSynced(cfg.launchUnlockNm, cfg.launchBoostNm);
            String actM = Ds1Config.validLaunchActivationMode(cfg.launchActivationMode);
            addText(82, 93, "Activation", fontXs, 0xFFD0D5DF);
            addText(82, 149, "Launch Mode", fontXs, 0xFFD0D5DF);
            addText(82, 205, "Launch Boost", fontXs, 0xFFD0D5DF);
            addText(82, 261, "Power Release", fontXs, 0xFFD0D5DF);
            String btnTxt;
            int btnCol;
            if (busy) {
                btnTxt = "Syncing...";
                btnCol = COL_AMBER;
            } else if (!Ds1Config.LAUNCH_ACT_MANUAL.equals(actM)) {
                btnTxt = "Enable / Disable (Manual Only)";
                btnCol = 0xFF4B5563;
            } else {
                if (synced && !lcDs1.isLaunchManualRevertPending()) { btnTxt = "Disable Launch"; btnCol = COL_GREEN; }
                else if (lcDs1.isLaunchBank1Active() && !lcDs1.isLaunchManualRevertPending()) { btnTxt = "Update Launch"; btnCol = COL_AMBER; }
                else { btnTxt = "Enable Launch"; btnCol = COL_WHITE; }
            }
            addCenteredText(224, 317, btnTxt, fontXs, btnCol);
            int fIdx = app.getToolFocusIdx();
            boolean editing = app.isToolEditing();
            if (fIdx == 2) {
                addText(422, 78, "LAUNCH BOOST", fontXs, editing ? COL_AMBER : COL_WHITE);
                addText(422, 112, "Controls how hard the turbos spool", fontXs, 0xFFD0D5DF);
                addText(422, 131, "up while you hold the brake and", fontXs, 0xFFD0D5DF);
                addText(422, 150, "full gas at a stop. Higher tq limit", fontXs, 0xFFD0D5DF);
                addText(422, 169, "values build more boost off the", fontXs, 0xFFD0D5DF);
                addText(422, 188, "line for stronger acceleration,", fontXs, 0xFFD0D5DF);
                addText(422, 207, "while lower values keep heat and", fontXs, 0xFFD0D5DF);
                addText(422, 226, "wheelspin down.", fontXs, 0xFFD0D5DF);
                addText(422, 260, "Tuned TCU recommended for", fontXs, COL_AMBER);
                addText(422, 279, "Quick/Instant - factory TCU line", fontXs, COL_AMBER);
                addText(422, 298, "pressure may slip clutches on hard", fontXs, COL_AMBER);
                addText(422, 317, "launches; avoid wheel hop.", fontXs, COL_AMBER);
            } else if (fIdx == 3) {
                addText(422, 78, "POWER RELEASE", fontXs, editing ? COL_AMBER : COL_WHITE);
                addText(422, 112, "Controls how soon full engine power", fontXs, 0xFFD0D5DF);
                addText(422, 131, "kicks in after you let off the", fontXs, 0xFFD0D5DF);
                addText(422, 150, "brake. Normally the TCU ramps up", fontXs, 0xFFD0D5DF);
                addText(422, 169, "power over ~1 second from the launch", fontXs, 0xFFD0D5DF);
                addText(422, 188, "torque limit at 50 Nm/0.1 second to", fontXs, 0xFFD0D5DF);
                addText(422, 207, "soften the hit. Lower Nm thresholds", fontXs, 0xFFD0D5DF);
                addText(422, 226, "unlock full power sooner.", fontXs, 0xFFD0D5DF);
                addText(422, 260, "Tuned TCU recommended for", fontXs, COL_AMBER);
                addText(422, 279, "Quick/Instant - factory TCU line", fontXs, COL_AMBER);
                addText(422, 298, "pressure may slip clutches on hard", fontXs, COL_AMBER);
                addText(422, 317, "launches; avoid wheel hop.", fontXs, COL_AMBER);
            } else {
                boolean launchOffIdle = Ds1Config.LAUNCH_ACT_OFF.equals(actM) && !lcDs1.isLaunchBank1Active() && !busy;
                int gateLblCol = launchOffIdle ? 0xFF4B5563 : 0xFFD0D5DF;
                addText(422, 78, "LAUNCH STATUS", fontXs, COL_MUTED);
                addText(422, 114, "Status", fontXs, 0xFFD0D5DF);
                addText(422, 150, "C".equals(cfg.tempUnit) ? "Gear Oil (54-104C)" : "Gear Oil (130-220F)", fontXs, gateLblCol);
                addText(422, 186, "Brake (>1.1 MPa)", fontXs, gateLblCol);
                addText(422, 222, "Speed / Map", fontXs, gateLblCol);
                addText(422, 258, "Bst / RPM / Ped", fontXs, gateLblCol);
                addText(422, 294, "TCU / ECU Limit", fontXs, gateLblCol);
            }
        } else if (page == Ds1HwgApp.TOOL_MAP_FAILOVER) {
            if (app.getToolConfirmAction() == 7) {
                int cc = app.getToolConfirmCursor();
                addCenteredText(400, 142, "RESET FAILOVER DEFAULTS?", fontMd, COL_RED);
                addCenteredText(400, 194, "Restores MAP 0, 135% Load / 3000 RPM gates,", fontXs, COL_WHITE);
                addCenteredText(400, 220, "default thresholds, and turns Failover OFF.", fontXs, COL_MUTED);
                addCenteredText(294, 276, "Cancel", fontSm, cc == 0 ? COL_WHITE : COL_MUTED);
                addCenteredText(506, 276, "Reset", fontSm, cc == 1 ? COL_AMBER : COL_MUTED);
                return;
            }
            boolean latched = app.getDs1().isFailoverLatched();
            String[] leftLabels = new String[] {
                "Failover Active",
                "Failover Map",
                "Load Gate",
                "RPM Gate",
                "Knock Source",
                "Knock Instant",
                "Knock Timed",
                "Knock Hold Time"
            };
            String[] rightLabels = new String[] {
                "LPFP Instant",
                "LPFP Timed",
                "LPFP Hold Time",
                "HPFP Drop Inst",
                "HPFP Drop Timed",
                "HPFP Hold Time",
                latched ? "Clear Latch" : "Reset Defaults"
            };
            for (int r = 0; r < 8; r++) {
                addText(76, 114 + r * 32, leftLabels[r], fontXs, 0xFFD0D5DF);
            }
            for (int r = 0; r < 6; r++) {
                addText(428, 114 + r * 32, rightLabels[r], fontXs, 0xFFD0D5DF);
            }
            addCenteredText(576, 114 + 6 * 32, "HPFP Drop arms >= 10 MPa tgt", fontXs, COL_MUTED);
            addText(428, 114 + 7 * 32, rightLabels[6], fontXs, latched ? COL_AMBER : COL_MUTED);
            addText(72, 73, "WOT>=88% | Fuel 450ms", fontXs, COL_MUTED);
        } else if (page == Ds1HwgApp.TOOL_FILE_MGR) {
            if (app.getToolConfirmAction() == 0) {
                String[] catNames = new String[] { "CSV Logs (DS1_logs)", "Dyno Runs (.dyno)", "Drag Slips (.drag)", "DTC Reports (DTC_*.txt)", "Self-Diag Logs (DIAG_*.txt)" };
                addText(72, 81, "Category: " + catNames[Math.max(0, Math.min(4, app.getToolSubTab()))], fontXs, COL_WHITE);
                String[] bLabels = new String[] {
                    "Switch Category",
                    app.isToolListMode() ? "Done Scrolling" : "Select File",
                    "Refresh List",
                    "Delete Selected",
                    "Delete All"
                };
                for (int b = 0; b < 5; b++) {
                    addCenteredText(629, 81 + b * 48, bLabels[b], fontXs, (b >= 3) ? 0xFFFCA5A5 : COL_WHITE);
                }
            }
            String urlStr = app.getHttpServer().getPrimaryPortalUrl();
            addText(58, 353, "Web Portal: " + urlStr, fontXs, app.getHttpServer().isRunning() ? COL_GREEN : COL_MUTED);
        }
    }

    private void drawToolsDynamic(Graphics2D g, Ds1Protocol.TelemetryFrame f, Ds1DynoTracker tracker,
                                  Ds1Config cfg, SportGaugesController ctrl, boolean live) {
        int page = app.getActiveToolPage();
        if (page == Ds1HwgApp.TOOL_HUB) return;

        if (page == Ds1HwgApp.TOOL_LAUNCH) {
            Ds1State lcDs1 = app.getDs1();
            boolean b1 = lcDs1.isLaunchBank1Active();
            boolean busy = lcDs1.isLaunchSyncingUi();
            int cfgUnl = Ds1Config.clampLaunchUnlockNm(cfg.launchUnlockNm);
            int cfgNm = Ds1Config.clampLaunchBoostNm(cfg.launchBoostNm);
            String actM = Ds1Config.validLaunchActivationMode(cfg.launchActivationMode);
            String actSh = Ds1Config.formatLaunchActivationShort(actM);

            boolean editing = app.isToolEditing();
            int fIdx = app.getToolFocusIdx();
            int actCol = Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM) ? COL_GREEN
                    : (Ds1Config.LAUNCH_ACT_OFF.equals(actM) ? COL_RED : COL_WHITE);
            addRightText(366, 93, Ds1Config.formatLaunchActivationMode(actM), fontXs, actCol);
            addRightText(366, 149, Ds1Config.formatLaunchModeName(cfgUnl, cfgNm), fontXs, 0xFF93C5FD);
            addRightText(366, 205, cfgNm + " Nm", fontXs, (editing && fIdx == 2) ? COL_AMBER : COL_WHITE);
            addRightText(366, 261, Ds1Config.formatLaunchUnlockNm(cfgUnl), fontXs, (editing && fIdx == 3) ? COL_AMBER : COL_WHITE);

            if (fIdx != 2 && fIdx != 3) {
                int tc = Ds1State.classifyLaunchGearOilTemp(f.gearboxOilTempF);
                boolean inColdHyst = b1 && Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM)
                        && tc == Ds1State.LC_TEMP_COLD
                        && !Double.isNaN(f.gearboxOilTempF)
                        && f.gearboxOilTempF >= Ds1State.LC_GEAR_OIL_COLD_REVERT_F;
                boolean cMode = "C".equals(cfg.tempUnit);
                String stTxt;
                int stCol;
                if (busy) {
                    stTxt = "SYNCING...";
                    stCol = COL_AMBER;
                } else if (b1) {
                    if (Ds1Config.LAUNCH_ACT_OFF.equals(actM)) {
                        stTxt = "OFF (WAIT STOP)";
                        stCol = COL_AMBER;
                    } else if (lcDs1.isLaunchManualRevertPending()) {
                        stTxt = lcDs1.isLaunchManualSilentDisarm() ? "OFF (DRIVE)" : "RUN DONE";
                        stCol = lcDs1.isLaunchManualSilentDisarm() ? COL_RED : COL_AMBER;
                    } else if (!lcDs1.isLaunchSynced(cfgUnl, cfgNm)) {
                        stTxt = "UNSYNCED";
                        stCol = COL_AMBER;
                    } else if (!lcDs1.isLaunchTelemetryReadyForUi(System.currentTimeMillis())) {
                        stTxt = "WAIT DS2";
                        stCol = COL_AMBER;
                    } else if (tc == Ds1State.LC_TEMP_COLD && !inColdHyst) {
                        stTxt = "COLD (" + actSh + ")";
                        stCol = 0xFF60A5FA;
                    } else if (tc == Ds1State.LC_TEMP_HOT) {
                        stTxt = "HOT (" + actSh + ")";
                        stCol = COL_RED;
                    } else {
                        stTxt = "ACTIVE (" + actSh + ")";
                        stCol = COL_GREEN;
                    }
                } else if (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM)) {
                    if (lcDs1.isLaunchAutoFailedThisSession()) {
                        stTxt = "AUTO FAILED";
                        stCol = COL_AMBER;
                    } else if (live && tc == Ds1State.LC_TEMP_COLD) {
                        stTxt = "COLD (AUTO)";
                        stCol = 0xFF60A5FA;
                    } else if (live && tc == Ds1State.LC_TEMP_HOT) {
                        stTxt = "HOT (AUTO)";
                        stCol = COL_RED;
                    } else if (live && lcDs1.isLaunchAutoHotCooldown()) {
                        stTxt = "COOLING";
                        stCol = COL_AMBER;
                    } else {
                        stTxt = "WAIT IDLE";
                        stCol = COL_AMBER;
                    }
                } else {
                    boolean isOffAct = Ds1Config.LAUNCH_ACT_OFF.equals(actM);
                    stTxt = isOffAct ? "OFF" : "STANDBY";
                    stCol = isOffAct ? COL_RED : COL_MUTED;
                }
                addRightText(730, 114, stTxt, fontXs, stCol);

                boolean launchOffIdle = Ds1Config.LAUNCH_ACT_OFF.equals(actM) && !b1 && !busy;
                String errLine = lcDs1.getLaunchLastError();
                if (!launchOffIdle) {
                    String gboxStr;
                    int gboxCol;
                    if (Double.isNaN(f.gearboxOilTempF)) {
                        gboxStr = "--";
                        gboxCol = COL_MUTED;
                    } else if (tc == Ds1State.LC_TEMP_COLD) {
                        gboxStr = ctrl.formatTemp(f.gearboxOilTempF) + " COLD";
                        gboxCol = 0xFF60A5FA;
                    } else if (tc == Ds1State.LC_TEMP_HOT) {
                        gboxStr = ctrl.formatTemp(f.gearboxOilTempF) + " HOT";
                        gboxCol = COL_RED;
                    } else {
                        gboxStr = ctrl.formatTemp(f.gearboxOilTempF) + " OK";
                        gboxCol = COL_GREEN;
                    }
                    addRightText(730, 150, gboxStr, fontXs, gboxCol);

                    String brkStr = Double.isNaN(f.brakeMpa) ? "-- MPa" : (fixed(f.brakeMpa, 2) + " MPa");
                    int brkCol = (!Double.isNaN(f.brakeMpa) && f.brakeMpa >= Ds1State.LC_BOSCH_BRAKE_GATE_MPA) ? COL_GREEN : COL_WHITE;
                    addRightText(730, 186, brkStr, fontXs, brkCol);

                    double spd = !Double.isNaN(f.calWheelAvgMph) ? f.calWheelAvgMph : (!Double.isNaN(f.rawWheelSpeedMph) ? f.rawWheelSpeedMph : f.speedMph);
                    String spdStr = Double.isNaN(spd) ? "--" : (fixed(spd, 1) + " mph");
                    String mapStr = (f.mapSlot >= 0) ? String.valueOf(f.mapSlot) : "--";
                    int smCol = ((!Double.isNaN(spd) && spd >= Ds1State.LC_BOSCH_SPEED_GATE_MPH) || f.mapSlot >= 4)
                            ? COL_AMBER
                            : ((!Double.isNaN(spd) && f.mapSlot >= 0 && f.mapSlot <= 3) ? COL_GREEN : COL_WHITE);
                    addRightText(730, 222, spdStr + " / MAP " + mapStr, fontXs, smCol);

                    String bCompact;
                    if (Double.isNaN(f.boostPsi)) {
                        bCompact = "--";
                    } else if ("bar".equals(cfg.boostUnit)) {
                        bCompact = fixed(f.boostPsi * 0.0689476, 2) + "b";
                    } else {
                        bCompact = (f.boostPsi >= 0.0 ? "+" : "") + fixed(f.boostPsi, 1);
                    }
                    String brpStr = bCompact
                            + " / " + (Double.isNaN(f.rpm) ? "--" : String.valueOf((int) Math.round(f.rpm)))
                            + " / " + (Double.isNaN(f.pedalPct) ? "--" : (Math.round(f.pedalPct) + "%"));
                    addRightText(730, 258, brpStr, fontXs, COL_WHITE);

                    String tcuStr = (Double.isNaN(f.tcuTrqLimNm) ? "--" : String.valueOf((int) Math.round(f.tcuTrqLimNm)))
                            + " / " + (Double.isNaN(f.ecuTrqInMaxNm) ? "--" : (Math.round(f.ecuTrqInMaxNm) + " Nm"));
                    int tcuCol = (!Double.isNaN(f.ecuTrqInMaxNm) && f.ecuTrqInMaxNm >= 1950.0) ? COL_GREEN : COL_WHITE;
                    addRightText(730, 294, tcuStr, fontXs, tcuCol);

                    if (tc == Ds1State.LC_TEMP_HOT) {
                        addCenteredText(576, 322, cMode ? "HOT (>104C): Cruise lightly 2-3m" : "HOT (>220F): Cruise lightly 2-3m", fontXs, COL_RED);
                        addCenteredText(576, 340, cMode ? "Cool <96-99C before launching" : "Cool <205-210F before launching", fontXs, COL_AMBER);
                    } else if (tc == Ds1State.LC_TEMP_COLD) {
                        if (inColdHyst) {
                            addCenteredText(576, 322, cMode ? "WARMING (52-54C): Held active" : "WARMING (125-130F): Held active", fontXs, 0xFF60A5FA);
                            addCenteredText(576, 340, cMode ? "Active (auto-pauses <52C idle)" : "Active (auto-pauses <125F idle)", fontXs, COL_MUTED);
                        } else {
                            addCenteredText(576, 322, cMode ? "COLD (<54C): Thick ATF / slow fill" : "COLD (<130F): Thick ATF / slow fill", fontXs, 0xFF60A5FA);
                            if (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM)) {
                                addCenteredText(576, 340, b1
                                        ? (cMode ? "Active (auto-pauses <52C idle)" : "Active (auto-pauses <125F idle)")
                                        : (cMode ? "Auto-enables at 54-104C idle" : "Auto-enables at 130-220F idle"), fontXs, COL_MUTED);
                            } else {
                                addCenteredText(576, 340, cMode ? "Warm gear oil to 54-104C first" : "Warm gear oil to 130-220F first", fontXs, COL_MUTED);
                            }
                        }
                    } else if (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM) && lcDs1.isLaunchAutoHotCooldown()) {
                        addCenteredText(576, 322, cMode ? "COOLING: Auto-paused from >104C" : "COOLING: Auto-paused from >220F", fontXs, COL_AMBER);
                        addCenteredText(576, 340, cMode ? "Auto-resumes <=99C at idle" : "Auto-resumes <=210F at idle", fontXs, COL_MUTED);
                    } else if (errLine != null && errLine.length() > 0) {
                        addCenteredText(576, 330, errLine.length() > 36 ? errLine.substring(0, 36) : errLine, fontXs, COL_AMBER);
                    } else if (b1 && lcDs1.isLaunchManualRevertPending()) {
                        addCenteredText(576, 330, lcDs1.isLaunchManualSilentDisarm()
                                ? "Drive-off: auto-off when stopped"
                                : "Launch done: auto-off when stopped", fontXs,
                                lcDs1.isLaunchManualSilentDisarm() ? COL_MUTED : COL_AMBER);
                    } else if (Ds1Config.LAUNCH_ACT_PERSISTENT.equals(actM)) {
                        addCenteredText(576, 322, "Auto: writes 1x/drive @ 2.5s idle", fontXs, COL_AMBER);
                        addCenteredText(576, 340, "~0.4s data pause; active til key off", fontXs, COL_MUTED);
                    } else if (Ds1Config.LAUNCH_ACT_MANUAL.equals(actM)) {
                        addCenteredText(576, 330, "Manual: auto-off after 1 launch", fontXs, COL_MUTED);
                    }
                } else if (errLine != null && errLine.length() > 0) {
                    addCenteredText(576, 330, errLine.length() > 36 ? errLine.substring(0, 36) : errLine, fontXs, COL_AMBER);
                }
            }

            String stMsg = app.getToolStatusMsg();
            if (stMsg.length() > 0) {
                addCenteredText(400, 374, stMsg.length() > 48 ? stMsg.substring(0, 48) : stMsg, fontXs, COL_AMBER);
            } else {
                addCenteredText(400, 374, editing ? "Rotate = Adjust | Enter/Back = Done" : "Enter = Select | Back = Tools", fontXs, COL_MUTED);
            }
            return;
        }

        if (page == Ds1HwgApp.TOOL_DYNO) {
            if (app.isDynoWeightModalOpen()) {
                boolean metricWt = Ds1Config.isMetricWeight(cfg);
                if (!Double.isNaN(f.fuelLevelL)) {
                    double effKg = Ds1DynoTracker.computeTotalWeightKg(cfg.dynoFullWeightLb, f.fuelLevelL, f.ethanolPct);
                    String liveStr = metricWt
                            ? ("Live Tank: " + fixed(f.fuelLevelL, 1) + " / 90.1 L  ->  Now: " + Math.round(effKg) + " kg")
                            : ("Live Tank: " + fixed(f.fuelLevelL / 3.785411784, 1) + " / 23.8 gal  ->  Now: " + Math.round(effKg / 0.45359237) + " lb");
                    addCenteredText(400, 188, liveStr, fontXs, COL_GREEN);
                } else {
                    addCenteredText(400, 188, "Live Tank: -- (Assumes Full Tank Until Streaming)", fontXs, COL_MUTED);
                }
                String valStr = metricWt
                        ? ("[ " + Math.round(cfg.dynoFullWeightLb * 0.45359237) + " kg ]")
                        : ("[ " + cfg.dynoFullWeightLb + " lb ]");
                addCenteredText(400, 240, valStr, fontMd, COL_AMBER);
                return;
            }
            boolean crankMode = Ds1Config.DYNO_MODE_CRANK.equals(Ds1Config.validDynoPowerMode(cfg.dynoPowerMode));
            boolean unitKw = "kw".equals(cfg.powerUnit);
            boolean unitNm = "Nm".equals(cfg.torqueUnit);
            double pwrMult = unitKw ? 0.7457 : 1.0;
            double tqMult = unitNm ? 1.3558 : 1.0;
            double selScale = Ds1DynoTracker.displayScaleForMode(cfg.dynoPowerMode, true);
            Ds1DynoTracker.SavedDynoRun[] sRuns = app.getCachedSavedDynoRuns();
            int nSaved = (sRuns != null) ? sRuns.length : 0;
            if (app.isDynoPickerModalOpen()) {
                int pMode = app.getDynoPickerMode();
                boolean isStep2 = (pMode == Ds1HwgApp.DYNO_PICKER_CMP_STEP2);
                int pending1 = app.getDynoComparePendingFirstIdx();
                int total = (isStep2 ? 1 : 0) + nSaved;
                int cur = app.getDynoPickerCursor();
                if (cur < 0) cur = 0;
                if (total > 0 && cur >= total) cur = total - 1;
                int vis = 6;
                int scroll = (cur >= vis) ? (cur - vis + 1) : 0;
                Ds1DynoTracker.DynoRun[] liveRuns = tracker.getRuns();
                boolean hasLiveRun = (liveRuns != null && liveRuns.length > 0);
                for (int r = 0; r < vis; r++) {
                    int rowIdx = scroll + r;
                    if (rowIdx >= total) break;
                    int ry = 122 + r * 35;
                    boolean rowSel = (rowIdx == cur);
                    drawBox(g, 70, ry, 660, 30, rowSel ? 0xFF2B090C : 0xFF12151C, rowSel ? COL_RED : 0xFF282C34, rowSel ? 1.5f : 1.0f);
                    if (isStep2 && rowIdx == 0) {
                        addText(80, ry + 5, "Compare to Current Run", fontXs, rowSel ? COL_WHITE : 0xFFD0D5DF);
                        addRightText(720, ry + 5, hasLiveRun ? "Live Pull" : "No Live Pull", fontXs, hasLiveRun ? COL_GREEN : COL_MUTED);
                    } else {
                        int sIdx = isStep2 ? (rowIdx - 1) : rowIdx;
                        Ds1DynoTracker.SavedDynoRun sr = (sIdx >= 0 && sIdx < nSaved) ? sRuns[sIdx] : null;
                        double srScale = (sr != null) ? Ds1DynoTracker.displayScaleForMode(cfg.dynoPowerMode, sr.isWheelBasis) : 1.0;
                        boolean srCrank = (sr != null) && (!sr.isWheelBasis || crankMode);
                        String left = (sr != null)
                                ? ("#" + (sIdx + 1) + "  " + ctrl.formatDynoPower(sr.peakHp * srScale, srCrank) + " / " + ctrl.formatTorque(sr.peakTq * srScale))
                                : ("#" + (sIdx + 1));
                        String stamp = (sr != null) ? formatSavedRunStamp(sr.fileName, sr.dateStr) : "";
                        boolean markFirst = (isStep2 && sIdx == pending1);
                        String right = (sr != null) ? (shortTuneName(sr.tuneName, markFirst ? 12 : 14) + " M" + sr.mapSlot) : "";
                        boolean actRow = false;
                        if (pMode == Ds1HwgApp.DYNO_PICKER_SAVED) {
                            actRow = (!app.isDynoCompareActive() && app.getDynoSavedViewIdx() == sIdx);
                        } else if (markFirst) {
                            right = right.length() > 0 ? (right + " (1st)") : "(1st)";
                            actRow = true;
                        } else if (pMode == Ds1HwgApp.DYNO_PICKER_CMP_STEP1) {
                            actRow = (app.isDynoCompareActive() && app.getDynoCompareFirstIdx() == sIdx);
                        }
                        addText(80, ry + 5, left, fontXs, rowSel ? COL_WHITE : (actRow ? 0xFF38BDF8 : 0xFFD0D5DF));
                        if (stamp.length() > 0) {
                            addCenteredText(412, ry + 7, stamp, fontSub, rowSel ? 0xFFE2E8F0 : (actRow ? 0xFF38BDF8 : 0xFF94A3B8));
                        }
                        if (right.length() > 0) addRightText(720, ry + 5, right, fontXs, actRow ? 0xFF38BDF8 : COL_MUTED);
                    }
                }
                return;
            }

            Ds1DynoTracker.DynoRun[] runs = tracker.getRuns();
            int selIdx = runs.length > 0 ? tracker.pickDefaultRunIndex() : 0;
            Ds1DynoTracker.DynoRun liveSel = (runs.length > 0 && selIdx >= 0 && selIdx < runs.length) ? runs[selIdx] : null;
            boolean cmpActive = app.isDynoCompareActive();
            int cmpFirst = app.getDynoCompareFirstIdx();
            int cmpSecond = app.getDynoCompareSecondIdx();
            int savedViewIdx = app.getDynoSavedViewIdx();

            // Resolve Primary (Red/Brown) and Secondary (Cyan/Blue) curve sources
            int[] priRpm = null; double[] priHp = null; double[] priTq = null;
            double priPeakHp = 0.0, priPeakTq = 0.0, priScale = 1.0;
            boolean priCrank = crankMode;
            String priHeader = crankMode ? "ACTIVE PEAK (CRANK)" : (unitKw ? "ACTIVE PEAK (WHEEL)" : "ACTIVE PEAK (WHP)");
            String priSub = "";
            boolean soloSavedView = false;
            String priStamp = "";

            int[] secRpm = null; double[] secHp = null; double[] secTq = null;
            double secPeakHp = 0.0, secPeakTq = 0.0, secScale = 1.0;
            boolean secCrank = crankMode;
            String secHeader = "";
            String secSub = "";

            Ds1DynoTracker.SavedDynoRun metaSaved = null;
            Ds1DynoTracker.DynoRun metaLive = null;

            if (cmpActive && cmpFirst >= 0 && cmpFirst < nSaved) {
                Ds1DynoTracker.SavedDynoRun sr1 = sRuns[cmpFirst];
                if (cmpSecond == Ds1HwgApp.DYNO_CMP_CURRENT) {
                    if (sr1 != null) {
                        secRpm = sr1.binRpm; secHp = sr1.binHp; secTq = sr1.binTq;
                        secPeakHp = sr1.peakHp; secPeakTq = sr1.peakTq;
                        secScale = Ds1DynoTracker.displayScaleForMode(cfg.dynoPowerMode, sr1.isWheelBasis);
                        secCrank = (!sr1.isWheelBasis || crankMode);
                        secHeader = secCrank ? ("SAVED #" + (cmpFirst + 1) + " (CRANK)") : (unitKw ? ("SAVED #" + (cmpFirst + 1) + " (WHEEL)") : ("SAVED #" + (cmpFirst + 1) + " (WHP)"));
                        secSub = shortTuneName(sr1.tuneName, 14) + " M" + sr1.mapSlot;
                        metaSaved = sr1;
                    }
                    if (liveSel != null) {
                        priRpm = liveSel.binRpm; priHp = liveSel.binHp; priTq = liveSel.binTq;
                        priPeakHp = liveSel.peakHp; priPeakTq = liveSel.peakTq;
                        priScale = selScale; priCrank = crankMode;
                        priHeader = unitKw ? ("LIVE VS #" + (cmpFirst + 1) + " (kW)") : (crankMode ? "LIVE VS #" + (cmpFirst + 1) + " (HP)" : "LIVE VS #" + (cmpFirst + 1) + " (WHP)");
                        metaLive = liveSel;
                    } else {
                        priHeader = "LIVE VS #" + (cmpFirst + 1);
                    }
                } else if (cmpSecond >= 0 && cmpSecond < nSaved) {
                    Ds1DynoTracker.SavedDynoRun sr2 = sRuns[cmpSecond];
                    if (sr1 != null) {
                        priRpm = sr1.binRpm; priHp = sr1.binHp; priTq = sr1.binTq;
                        priPeakHp = sr1.peakHp; priPeakTq = sr1.peakTq;
                        priScale = Ds1DynoTracker.displayScaleForMode(cfg.dynoPowerMode, sr1.isWheelBasis);
                        priCrank = (!sr1.isWheelBasis || crankMode);
                        priHeader = "#" + (cmpFirst + 1) + " VS #" + (cmpSecond + 1) + (unitKw ? " (kW)" : (priCrank ? " (HP)" : " (WHP)"));
                        priSub = shortTuneName(sr1.tuneName, 14) + " M" + sr1.mapSlot;
                        metaSaved = sr1;
                    }
                    if (sr2 != null) {
                        secRpm = sr2.binRpm; secHp = sr2.binHp; secTq = sr2.binTq;
                        secPeakHp = sr2.peakHp; secPeakTq = sr2.peakTq;
                        secScale = Ds1DynoTracker.displayScaleForMode(cfg.dynoPowerMode, sr2.isWheelBasis);
                        secCrank = (!sr2.isWheelBasis || crankMode);
                        secHeader = "SAVED #" + (cmpSecond + 1);
                        secSub = shortTuneName(sr2.tuneName, 14) + " M" + sr2.mapSlot;
                    }
                }
            } else if (savedViewIdx >= 0 && savedViewIdx < nSaved && sRuns[savedViewIdx] != null) {
                Ds1DynoTracker.SavedDynoRun sv = sRuns[savedViewIdx];
                priRpm = sv.binRpm; priHp = sv.binHp; priTq = sv.binTq;
                priPeakHp = sv.peakHp; priPeakTq = sv.peakTq;
                priScale = Ds1DynoTracker.displayScaleForMode(cfg.dynoPowerMode, sv.isWheelBasis);
                priCrank = (!sv.isWheelBasis || crankMode);
                priHeader = priCrank ? ("SAVED #" + (savedViewIdx + 1) + " (CRANK)") : (unitKw ? ("SAVED #" + (savedViewIdx + 1) + " (WHEEL)") : ("SAVED #" + (savedViewIdx + 1) + " (WHP)"));
                priSub = shortTuneName(sv.tuneName, 14) + " M" + sv.mapSlot;
                soloSavedView = true;
                priStamp = formatSavedRunStamp(sv.fileName, sv.dateStr);
                metaSaved = sv;
            } else if (liveSel != null) {
                priRpm = liveSel.binRpm; priHp = liveSel.binHp; priTq = liveSel.binTq;
                priPeakHp = liveSel.peakHp; priPeakTq = liveSel.peakTq;
                priScale = selScale; priCrank = crankMode;
                priHeader = crankMode ? "ACTIVE PEAK (CRANK)" : (unitKw ? "ACTIVE PEAK (WHEEL)" : "ACTIVE PEAK (WHP)");
                priSub = "Range " + liveSel.minRpm + "-" + liveSel.maxRpm;
                metaLive = liveSel;
            }

            boolean hasPri = (priRpm != null && priRpm.length >= 2 && priHp != null && priTq != null);
            boolean hasSec = (secRpm != null && secRpm.length >= 2 && secHp != null && secTq != null);

            reuseDynoRange[0] = Double.MAX_VALUE; reuseDynoRange[1] = 0.0;
            reuseDynoRange[2] = Double.MAX_VALUE; reuseDynoRange[3] = 0.0;
            if (hasSec) {
                scanCurveRange(secRpm, secHp, secScale * pwrMult, reuseDynoRange, 0);
                scanCurveRange(secRpm, secTq, secScale * tqMult, reuseDynoRange, 2);
            }
            if (hasPri) {
                scanCurveRange(priRpm, priHp, priScale * pwrMult, reuseDynoRange, 0);
                scanCurveRange(priRpm, priTq, priScale * tqMult, reuseDynoRange, 2);
            }
            boolean hasData = (hasPri || hasSec) && (reuseDynoRange[1] > 0.0 || reuseDynoRange[3] > 0.0);
            if (hasData && reuseDynoRange[0] == Double.MAX_VALUE) reuseDynoRange[0] = 0.0;
            if (hasData && reuseDynoRange[2] == Double.MAX_VALUE) reuseDynoRange[2] = 0.0;
            boolean sharedUnits = (!unitKw && !unitNm);
            DynoAxisScale ax = computeDynoAxisScale(reuseDynoRange[0], reuseDynoRange[1],
                    reuseDynoRange[2], reuseDynoRange[3], sharedUnits, unitKw, unitNm, hasData, reuseDynoAxis);

            // Dynamic horizontal grid lines + left/right HP(kW) / TQ(Nm) axis labels
            final float plotX = 58.0f;
            final float plotW = 438.0f;
            final float plotYBase = 318.0f;
            final float plotH = 224.0f;
            for (int gi = 0; gi <= ax.intervals; gi++) {
                float gy = plotYBase - (plotH * gi) / (float) ax.intervals;
                int gCol = (gi == 0 || gi == ax.intervals) ? 0xFF222834 : 0xFF1A1E26;
                drawLine(g, 51.0f, gy, 503.0f, gy, gCol, 1.0f);
                int ly = Math.round(gy) - 7;
                addRightText(46, ly, String.valueOf(ax.pwrMin + gi * ax.pwrStep), fontSub, 0xFFD48884);
                addText(509, ly, String.valueOf(ax.tqMin + gi * ax.tqStep), fontSub, 0xFFD4A884);
            }

            if (hasSec) {
                drawCurveInRect(g, secRpm, secTq, ax.tqMin, ax.tqMax, 0xFF60A5FA, plotX, plotW, plotYBase, plotH, secScale * tqMult);
                drawCurveInRect(g, secRpm, secHp, ax.pwrMin, ax.pwrMax, 0xFF38BDF8, plotX, plotW, plotYBase, plotH, secScale * pwrMult);
            }
            if (hasPri) {
                drawCurveInRect(g, priRpm, priTq, ax.tqMin, ax.tqMax, 0xFFD97E48, plotX, plotW, plotYBase, plotH, priScale * tqMult);
                drawCurveInRect(g, priRpm, priHp, ax.pwrMin, ax.pwrMax, 0xFFFF3B30, plotX, plotW, plotYBase, plotH, priScale * pwrMult);
            }

            if (hasPri) {
                if (soloSavedView) {
                    addText(568, 76, ctrl.formatDynoPower(priPeakHp * priScale, priCrank) + " / " + ctrl.formatTorque(priPeakTq * priScale), fontXs, COL_WHITE);
                    addText(568, 93, priStamp.length() > 0 ? priStamp : "--", fontXs, 0xFF38BDF8);
                    addText(568, 110, priSub, fontXs, COL_MUTED);
                } else {
                    addText(568, 76, priHeader, fontXs, priCrank ? COL_AMBER : COL_MUTED);
                    addText(568, 93, ctrl.formatDynoPower(priPeakHp * priScale, priCrank) + " / " + ctrl.formatTorque(priPeakTq * priScale), fontXs, COL_WHITE);
                    if (hasSec) {
                        int dHp = (int) Math.round((priPeakHp * priScale - secPeakHp * secScale) * pwrMult);
                        int dTq = (int) Math.round((priPeakTq * priScale - secPeakTq * secScale) * tqMult);
                        String dStr = "Delta " + (dHp >= 0 ? "+" : "") + dHp + " / " + (dTq >= 0 ? "+" : "") + dTq;
                        addText(568, 110, dStr, fontXs, dHp >= 0 ? COL_GREEN : COL_AMBER);
                    } else {
                        addText(568, 110, priSub, fontXs, COL_MUTED);
                    }
                }
                int cIdx = app.getActiveDynoCursorIdx(priRpm.length);
                if (cIdx >= 0) {
                    int rClamped = Math.max(2500, Math.min(7500, priRpm[cIdx]));
                    float cx = plotX + (float) ((rClamped - 2500) * plotW / 5000.0);
                    double pSpan = Math.max(1.0, ax.pwrMax - ax.pwrMin);
                    double tSpan = Math.max(1.0, ax.tqMax - ax.tqMin);
                    float yHp = plotYBase - (float) (Math.min(1.0, Math.max(0.0, ((priHp[cIdx] * priScale * pwrMult) - ax.pwrMin) / pSpan)) * plotH);
                    float yTq = plotYBase - (float) (Math.min(1.0, Math.max(0.0, ((priTq[cIdx] * priScale * tqMult) - ax.tqMin) / tSpan)) * plotH);
                    drawLine(g, cx, 86.0f, cx, 326.0f, 0xFFE2E8F0, 2.0f);
                    drawBox(g, (int) (cx - 4), (int) (yTq - 4), 8, 8, 0xFFD97E48, COL_WHITE, 1.0f);
                    drawBox(g, (int) (cx - 4), (int) (yHp - 4), 8, 8, 0xFFFF3B30, COL_WHITE, 1.0f);
                    int boxW = 264;
                    int boxX = (cx > 277.0f) ? 54 : (500 - boxW);
                    drawBox(g, boxX, 88, boxW, 22, 0xFF10131A, 0xFF64748B, 1.0f);
                    String curTxt = priRpm[cIdx] + " RPM  " + ctrl.formatDynoPower(priHp[cIdx] * priScale, priCrank) + " / " + ctrl.formatTorque(priTq[cIdx] * priScale);
                    addCenteredText(boxX + (boxW / 2), 92, curTxt, fontXs, COL_WHITE);
                }
            } else if (hasSec) {
                addText(568, 76, secHeader, fontXs, 0xFF38BDF8);
                addText(568, 93, ctrl.formatDynoPower(secPeakHp * secScale, secCrank) + " / " + ctrl.formatTorque(secPeakTq * secScale), fontXs, 0xFF38BDF8);
                addText(568, 110, (cmpActive && cmpSecond == Ds1HwgApp.DYNO_CMP_CURRENT) ? "Do pull to compare" : secSub, fontXs, COL_MUTED);
                int cIdx = app.getActiveDynoCursorIdx(secRpm.length);
                if (cIdx >= 0) {
                    int rClamped = Math.max(2500, Math.min(7500, secRpm[cIdx]));
                    float cx = plotX + (float) ((rClamped - 2500) * plotW / 5000.0);
                    double pSpan = Math.max(1.0, ax.pwrMax - ax.pwrMin);
                    double tSpan = Math.max(1.0, ax.tqMax - ax.tqMin);
                    float yHp = plotYBase - (float) (Math.min(1.0, Math.max(0.0, ((secHp[cIdx] * secScale * pwrMult) - ax.pwrMin) / pSpan)) * plotH);
                    float yTq = plotYBase - (float) (Math.min(1.0, Math.max(0.0, ((secTq[cIdx] * secScale * tqMult) - ax.tqMin) / tSpan)) * plotH);
                    drawLine(g, cx, 86.0f, cx, 326.0f, 0xFFE2E8F0, 2.0f);
                    drawBox(g, (int) (cx - 4), (int) (yTq - 4), 8, 8, 0xFF60A5FA, COL_WHITE, 1.0f);
                    drawBox(g, (int) (cx - 4), (int) (yHp - 4), 8, 8, 0xFF38BDF8, COL_WHITE, 1.0f);
                    int boxW = 264;
                    int boxX = (cx > 277.0f) ? 54 : (500 - boxW);
                    drawBox(g, boxX, 88, boxW, 22, 0xFF10131A, 0xFF64748B, 1.0f);
                    String curTxt = secRpm[cIdx] + " RPM  " + ctrl.formatDynoPower(secHp[cIdx] * secScale, secCrank) + " / " + ctrl.formatTorque(secTq[cIdx] * secScale);
                    addCenteredText(boxX + (boxW / 2), 92, curTxt, fontXs, 0xFF38BDF8);
                }
            } else {
                addCenteredText(277, 186, "Perform 3rd gear pull to capture dyno", fontSm, COL_MUTED);
                addCenteredText(277, 214, "Start < 4000 RPM to > 6000 RPM", fontXs, 0xFF6B7280);
                addText(568, 76, crankMode ? "ACTIVE PEAK (CRANK)" : (unitKw ? "ACTIVE PEAK (WHEEL)" : "ACTIVE PEAK (WHP)"), fontXs, crankMode ? COL_AMBER : COL_MUTED);
                addText(568, 93, "-- / --", fontXs, COL_MUTED);
            }
            String oatStr = (metaLive == null && metaSaved != null && !Double.isNaN(metaSaved.oatF))
                    ? ctrl.formatTemp(metaSaved.oatF)
                    : (live ? ctrl.formatTemp(f.outsideAirTempF) : "--");
            double dispFuelL = (metaLive != null && !Double.isNaN(metaLive.fuelLevelL)) ? metaLive.fuelLevelL
                    : ((metaSaved != null && !Double.isNaN(metaSaved.fuelLevelL)) ? metaSaved.fuelLevelL : (live ? f.fuelLevelL : Double.NaN));
            double dispWtLb = (metaLive != null && metaLive.weightLb > 0.0) ? metaLive.weightLb
                    : ((metaSaved != null && metaSaved.weightLb > 0.0) ? metaSaved.weightLb
                            : Ds1DynoTracker.computeTotalWeightLb(cfg.dynoFullWeightLb, dispFuelL, live ? f.ethanolPct : Double.NaN));
            boolean metricWtDyno = Ds1Config.isMetricWeight(cfg);
            String wtStr;
            if (metricWtDyno) {
                long wtKg = Math.round(dispWtLb * 0.45359237);
                wtStr = !Double.isNaN(dispFuelL) ? (wtKg + "kg(" + Math.round(dispFuelL) + "L)") : (wtKg + "kg");
            } else {
                wtStr = !Double.isNaN(dispFuelL) ? (Math.round(dispWtLb) + "lb(" + fixed(dispFuelL / 3.785411784, 1) + "gal)") : (Math.round(dispWtLb) + "lb");
            }
            double dispDaFt = (metaLive == null && metaSaved != null && !Double.isNaN(metaSaved.daFt))
                    ? metaSaved.daFt : ((live && !Double.isNaN(f.densityAltFt)) ? f.densityAltFt : Double.NaN);
            if (findCustomMapGaugeIndex(cfg) < 0) {
                String daStr = !Double.isNaN(dispDaFt) ? (Math.round(dispDaFt) + "ft") : "--";
                addText(48, 359, "DA", fontXs, 0xFF787A80);
                addText(76, 359, daStr, fontXs, 0xFFD0D4DC);
                addText(186, 359, "OA", fontXs, 0xFF787A80);
                addText(214, 359, oatStr, fontXs, 0xFFD0D4DC);
                addText(322, 359, "Wt", fontXs, 0xFF787A80);
                addText(350, 359, wtStr, fontXs, 0xFFD0D4DC);
            } else {
                addText(66, 359, "OA Temp", fontXs, 0xFF787A80);
                addText(142, 359, oatStr, fontXs, 0xFFD0D4DC);
                addText(306, 359, "Wt", fontXs, 0xFF787A80);
                addText(334, 359, wtStr, fontXs, 0xFFD0D4DC);
            }
            String stMsg = app.getToolStatusMsg();
            if (stMsg.length() > 0) addText(568, 344, stMsg.length() > 21 ? stMsg.substring(0, 21) : stMsg, fontXs, COL_AMBER);
        } else if (page == Ds1HwgApp.TOOL_DRAG) {
            Ds1DynoTracker.SavedDragSlip[] slips = app.getCachedSavedDragSlips();
            if (app.isDragPickerModalOpen()) {
                int total = 1 + (slips != null ? slips.length : 0);
                int cur = app.getDragPickerCursor();
                if (cur < 0) cur = 0;
                if (cur >= total) cur = total - 1;
                int vis = 6;
                int scroll = (cur >= vis) ? (cur - vis + 1) : 0;
                for (int r = 0; r < vis; r++) {
                    int rowIdx = scroll + r;
                    if (rowIdx >= total) break;
                    int ry = 122 + r * 35;
                    boolean rowSel = (rowIdx == cur);
                    drawBox(g, 70, ry, 660, 30, rowSel ? 0xFF2B090C : 0xFF12151C, rowSel ? COL_RED : 0xFF282C34, rowSel ? 1.5f : 1.0f);
                    if (rowIdx == 0) {
                        addText(80, ry + 5, "Live Session (Clear Recall)", fontXs, rowSel ? COL_WHITE : 0xFFD0D5DF);
                        if (app.getDragRecallIdx() < 0) addRightText(720, ry + 5, "Active", fontXs, COL_GREEN);
                    } else {
                        Ds1DynoTracker.SavedDragSlip ss = slips[rowIdx - 1];
                        String met = (ss == null) ? ""
                                : ((ss.t060 > 0.0) ? ("0-60 " + fixed(ss.t060, 2) + "s")
                                        : ((ss.t60ft > 0.0) ? ("60ft " + fixed(ss.t60ft, 2) + "s")
                                                : ("Max " + fixed(ss.maxMph, 1) + " mph")));
                        if (ss != null && ss.t14 > 0.0) met = met + " | 1/4 " + fixed(ss.t14, 2) + "s";
                        if (ss != null && ss.degraded) met = met + " DEG";
                        if (ss != null && !Double.isNaN(ss.slopePct)) {
                            met = met + " " + (ss.slopePct >= 0.0 ? "+" : "") + fixed(ss.slopePct, 1) + "%"
                                    + (Ds1DynoTracker.isDragSlopeValid(ss.slopePct) ? "" : " INV");
                        }
                        String left = "#" + rowIdx + "  " + met;
                        String stamp = (ss != null) ? formatSavedRunStamp(ss.fileName, ss.dateStr) : "";
                        String right = (ss != null) ? (shortTuneName(ss.tuneName, 14) + " M" + ss.mapSlot) : "";
                        boolean actRow = (app.getDragRecallIdx() == (rowIdx - 1));
                        boolean tightLeft = (left.length() > 32);
                        addText(80, tightLeft ? (ry + 7) : (ry + 5), left, tightLeft ? fontSub : fontXs, rowSel ? COL_WHITE : (actRow ? 0xFF38BDF8 : 0xFFD0D5DF));
                        if (stamp.length() > 0) {
                            addCenteredText(490, ry + 7, stamp, fontSub, rowSel ? 0xFFE2E8F0 : (actRow ? 0xFF38BDF8 : 0xFF94A3B8));
                        }
                        if (right.length() > 0) addRightText(720, ry + 5, right, fontXs, actRow ? 0xFF38BDF8 : COL_MUTED);
                    }
                }
                return;
            }
            int rIdx = app.getDragRecallIdx();
            Ds1DynoTracker.SavedDragSlip rec = (rIdx >= 0 && slips != null && rIdx < slips.length) ? slips[rIdx] : null;
            boolean usingGps = tracker.isUsingGpsNow(frameNowMs);
            boolean activePullGps = tracker.isPullUsingGps();
            int dUi = tracker.getDragUiState();
            int dispSpd = live ? formatDragDisplaySpeedMph(f, usingGps || activePullGps) : -1;
            String spdStr = (dispSpd >= 0) ? String.valueOf(dispSpd) : "--";
            addCenteredText(172, 76, spdStr, fontLg, COL_WHITE);
            addCenteredText(172, 112, "mph", fontXs, COL_MUTED);
            String modeTxt = null;
            int modeCol = COL_MUTED;
            if (rec != null) {
                modeTxt = "Recall: " + rec.speedSrc + (rec.degraded ? " DEG" : "");
                modeCol = rec.degraded ? COL_AMBER : 0xFF38BDF8;
            } else if (dUi == Ds1DynoTracker.DRAG_RUNNING) {
                modeTxt = "RUNNING (" + (activePullGps ? "GPS" : "ECU") + ")";
                modeCol = COL_GREEN;
            } else if (dUi == Ds1DynoTracker.DRAG_ARMED || dUi == Ds1DynoTracker.DRAG_ROLLING_1FT) {
                modeTxt = "STAGED (" + (activePullGps ? "GPS" : "ECU") + ")";
                modeCol = COL_AMBER;
            } else if (usingGps) {
                modeTxt = "External GPS";
                modeCol = COL_GREEN;
            } else if (frameDragSigShow) {
                if (Ds1Config.CHRONO_SRC_ECU.equals(cfg.chronoSpeedSource)) {
                    modeTxt = "ECU Wheel";
                    modeCol = COL_MUTED;
                } else {
                    modeTxt = "External GPS (ECU)";
                    modeCol = COL_AMBER;
                }
            }
            if (modeTxt != null) {
                addCenteredText(172, 132, modeTxt, fontXs, modeCol);
            }
            Ds1DynoTracker.DynoRun curChrono = tracker.copyChronoDisplayInto(liveDragScratch);
            double dispSlope = (rec != null) ? rec.slopePct : ((curChrono != null) ? curChrono.dragSlopePct : Double.NaN);
            String dispSlopeSrc = (rec != null) ? rec.slopeSrc : ((curChrono != null) ? curChrono.dragSlopeSrc : "");
            boolean hasDispSlope = !Double.isNaN(dispSlope);
            boolean dispSlopeOk = hasDispSlope && Ds1DynoTracker.isDragSlopeValid(dispSlope);
            String dispSlopeLine = null;
            if (hasDispSlope) {
                String sTag = (dispSlopeSrc != null && dispSlopeSrc.length() > 0) ? (" (" + dispSlopeSrc + ")") : "";
                dispSlopeLine = "Slope " + (dispSlope >= 0.0 ? "+" : "") + fixed(dispSlope, 1) + "% " + (dispSlopeOk ? "OK" : "INV") + sTag;
            }
            if (rec != null) {
                if (dispSlopeLine != null) {
                    addCenteredText(172, 150, dispSlopeLine, fontXs, dispSlopeOk ? COL_GREEN : COL_RED);
                } else {
                    addCenteredText(172, 150, "Slope: --", fontXs, COL_MUTED);
                }
            } else if (frameDragSigShow && frameDragSigText.length() > 0) {
                addCenteredText(172, 150, frameDragSigText, fontXs, frameDragSigColor);
            } else if (dispSlopeLine != null) {
                addCenteredText(172, 150, dispSlopeLine, fontXs, dispSlopeOk ? COL_GREEN : COL_RED);
            }
            reuseDragCur[0] = rec != null ? rec.t60ft : (curChrono != null ? curChrono.t60ft : 0.0);
            reuseDragCur[1] = rec != null ? rec.t060 : (curChrono != null ? curChrono.t060 : 0.0);
            reuseDragCur[2] = rec != null ? rec.t0100 : (curChrono != null ? curChrono.t0100 : 0.0);
            reuseDragCur[3] = rec != null ? rec.t60130 : (curChrono != null ? curChrono.t60130 : 0.0);
            reuseDragCur[4] = rec != null ? rec.t18 : (curChrono != null ? curChrono.t18 : 0.0);
            reuseDragCur[5] = rec != null ? rec.trap18 : (curChrono != null ? curChrono.trap18 : 0.0);
            reuseDragCur[6] = rec != null ? rec.t14 : (curChrono != null ? curChrono.t14 : 0.0);
            reuseDragCur[7] = rec != null ? rec.trap14 : (curChrono != null ? curChrono.trap14 : 0.0);
            reuseDragSlope[0] = Double.NaN;
            reuseDragSlope[1] = rec != null ? rec.slope060 : (curChrono != null ? curChrono.slope060 : Double.NaN);
            reuseDragSlope[2] = rec != null ? rec.slope0100 : (curChrono != null ? curChrono.slope0100 : Double.NaN);
            reuseDragSlope[3] = rec != null ? rec.slope60130 : (curChrono != null ? curChrono.slope60130 : Double.NaN);
            reuseDragSlope[4] = rec != null ? rec.slope18 : (curChrono != null ? curChrono.slope18 : Double.NaN);
            reuseDragSlope[5] = Double.NaN;
            reuseDragSlope[6] = rec != null ? rec.slope14 : (curChrono != null ? curChrono.slope14 : Double.NaN);
            reuseDragSlope[7] = Double.NaN;
            reuseDragBest[0] = tracker.getBest60ft();
            reuseDragBest[1] = tracker.getBest060();
            reuseDragBest[2] = tracker.getBest0100();
            reuseDragBest[3] = tracker.getBest60130();
            reuseDragBest[4] = tracker.getBest18();
            reuseDragBest[5] = tracker.getBestTrap18();
            reuseDragBest[6] = tracker.getBest14();
            reuseDragBest[7] = tracker.getBestTrap14();
            for (int r = 0; r < 8; r++) {
                int y = 111 + r * 33;
                boolean trap = (r == 5 || r == 7);
                String sStr = reuseDragCur[r] > 0.0 ? fixed(reuseDragCur[r], trap ? 1 : 2) : "--";
                String bStr = reuseDragBest[r] > 0.0 ? fixed(reuseDragBest[r], trap ? 1 : 2) : "--";
                int sCol = rec != null ? 0xFF38BDF8 : COL_WHITE;
                if (reuseDragCur[r] > 0.0 && !Double.isNaN(reuseDragSlope[r])) {
                    double rs = reuseDragSlope[r];
                    boolean rOk = Ds1DynoTracker.isDragSlopeValid(rs);
                    String rsStr = (rs >= 0.0 ? "+" : "") + fixed(rs, 1) + "% " + (rOk ? "OK" : "INV");
                    addRightText(524, y, rsStr, fontXs, rOk ? COL_GREEN : COL_RED);
                    if (!rOk) sCol = COL_AMBER;
                }
                addRightText(636, y, sStr, fontXs, sCol);
                addRightText(734, y, bStr, fontXs, COL_GREEN);
            }
            String stMsg = app.getToolStatusMsg();
            if (stMsg.length() > 0) {
                addCenteredText(172, 350, stMsg.length() > 26 ? stMsg.substring(0, 26) : stMsg, fontXs, COL_AMBER);
            } else if (rec != null) {
                String recStamp = formatSavedRunStamp(rec.fileName, rec.dateStr);
                if (recStamp.length() > 0) {
                    addCenteredText(172, 350, recStamp, fontXs, 0xFF38BDF8);
                }
            } else if (frameDragSigShow && dispSlopeLine != null) {
                addCenteredText(172, 350, dispSlopeLine, fontXs, dispSlopeOk ? COL_GREEN : COL_RED);
            }
            if (app.isDragBgArmed()) {
                String armTxt = (dUi == Ds1DynoTracker.DRAG_RUNNING) ? "Drag Timer: RUNNING"
                        : ((dUi == Ds1DynoTracker.DRAG_ARMED || dUi == Ds1DynoTracker.DRAG_ROLLING_1FT)
                                ? "Drag Timer: ARMED (1ft)" : "Timer Armed - you may change screens");
                int armCol = (dUi == Ds1DynoTracker.DRAG_RUNNING) ? COL_GREEN
                        : ((dUi == Ds1DynoTracker.DRAG_ARMED || dUi == Ds1DynoTracker.DRAG_ROLLING_1FT) ? COL_AMBER : 0xFF38BDF8);
                addCenteredText(400, 392, armTxt, fontXs, armCol);
            }
        } else if (page == Ds1HwgApp.TOOL_DTC) {
            if (app.getToolConfirmAction() != 5) {
                Ds1State dState = app.getDs1();
                String vin = dState.getVerVin();
                String flash = shortPathLeaf(dState.getVerEcuTxt(), 34);
                addText(72, 85, "VIN: " + (vin.length() > 0 ? vin : (live ? "--" : "Connect DS1")) + "   |   Flash: " + flash, fontXs, COL_WHITE);
                String[] lines = dState.getLastDtcLines();
                String summary = dState.getLastDtcSummary();
                if (lines == null || lines.length == 0) {
                    addCenteredText(400, 198, summary.length() > 0 ? summary : "Press Enter on Read DTCs (DS1 connected)", fontXs, summary.indexOf("Clean") >= 0 ? COL_GREEN : COL_AMBER);
                    String dtcRead = dState.getDiscoveredDtcReadPath();
                    if (dtcRead.length() > 0) {
                        addCenteredText(400, 234, "Script: " + dtcRead, fontXs, COL_MUTED);
                    }
                } else {
                    for (int i = 0; i < lines.length && i < 5; i++) {
                        String ln = lines[i];
                        if (ln.length() > 54) ln = ln.substring(0, 54);
                        int col = (ln.indexOf("0") >= 0 && ln.indexOf("Number of DTCs") >= 0) ? COL_WHITE : COL_AMBER;
                        addText(72, 168 + i * 28, ln, fontXs, col);
                    }
                }
                String stMsg = app.getToolStatusMsg();
                if (stMsg.length() > 0) addCenteredText(400, 304, stMsg.length() > 52 ? stMsg.substring(0, 52) : stMsg, fontXs, COL_AMBER);
            }
        } else if (page == Ds1HwgApp.TOOL_TUNE_MGR) {
            if (app.getDs1().getCalFlashStage() == Ds1State.CAL_IDLE && app.getToolConfirmAction() != 6) {
                Ds1State dState = app.getDs1();
                String activeBin = shortTuneName(dState.getVerEcuTxt(), 26);
                long fre = dState.getDirFreeBytes();
                long tot = dState.getDirTotalBytes();
                String spiStr = (fre >= 0L && tot > 0L) ? ((int) ((fre * 100L) / tot) + "% free") : "--";
                addText(70, 84, "Flash: " + activeBin + "  |  SPI: " + spiStr, fontXs, COL_WHITE);
                String rpmTxt;
                int rpmCol;
                if (!live || Double.isNaN(f.rpm)) {
                    rpmTxt = "RPM --";
                    rpmCol = COL_MUTED;
                } else if (f.rpm <= 100.0) {
                    rpmTxt = "0 RPM OK";
                    rpmCol = COL_GREEN;
                } else {
                    rpmTxt = "ENG RUN";
                    rpmCol = COL_RED;
                }
                addRightText(584, 84, rpmTxt, fontXs, rpmCol);
                String voltTxt;
                int voltCol;
                if (!live || Double.isNaN(f.battVolts) || f.battVolts <= 0.5) {
                    voltTxt = "BATT --";
                    voltCol = COL_MUTED;
                } else if (f.battVolts < 11.2) {
                    voltTxt = "LOW BATT";
                    voltCol = COL_RED;
                } else if (f.battVolts < 12.0) {
                    voltTxt = "BATT " + fixed(f.battVolts, 1) + "V";
                    voltCol = COL_AMBER;
                } else {
                    voltTxt = "BATT OK";
                    voltCol = COL_GREEN;
                }
                addRightText(728, 84, voltTxt, fontXs, voltCol);

                Ds1State.DirEntry[] entries = app.getFilteredTuneEntries();
                if (entries == null || entries.length == 0) {
                    addCenteredText(278, 224, live ? "No .bin / .ben tunes found in DS1 DIR" : "Connect DS1 to inspect .bin / .ben tunes", fontXs, COL_MUTED);
                } else {
                    int scroll = app.getToolListScroll();
                    int sel = app.getToolListIdx();
                    for (int r = 0; r < 6; r++) {
                        int idx = scroll + r;
                        if (idx >= entries.length) break;
                        int ry = 136 + r * 35;
                        boolean rowSel = (idx == sel);
                        if (rowSel) drawBox(g, 64, ry - 4, 428, 30, 0xFF2B090C, COL_RED, 1.5f);
                        String pStr = shortTuneName(entries[idx].path, 28);
                        String szStr = (entries[idx].size > 0L) ? (Math.max(1L, entries[idx].size / 1024L) + " KB") : "DIR";
                        addText(74, ry + 1, pStr, fontXs, rowSel ? COL_WHITE : 0xFFD0D5DF);
                        addRightText(482, ry + 1, szStr, fontXs, COL_MUTED);
                    }
                }
                String stMsg = app.getToolStatusMsg();
                if (stMsg.length() > 0) {
                    addText(58, 368, stMsg.length() > 46 ? stMsg.substring(0, 46) : stMsg, fontXs, COL_AMBER);
                } else if (entries != null && app.getToolListIdx() >= 0 && app.getToolListIdx() < entries.length) {
                    addText(58, 368, shortTuneName(entries[app.getToolListIdx()].path, 48), fontXs, COL_MUTED);
                }
            }
        } else if (page == Ds1HwgApp.TOOL_MAP_FAILOVER) {
            if (app.getToolConfirmAction() == 7) return;
            boolean editing = app.isToolEditing();
            int fIdx = app.getToolFocusIdx();
            boolean latched = app.getDs1().isFailoverLatched();
            int targetMap = Ds1Config.clampMapSlot(cfg.mapFailoverTarget);
            String stBadge = latched ? "TRIPPED" : (cfg.mapFailoverEnabled ? ("ARMED -> MAP " + targetMap) : "OFF");
            int stCol = latched ? COL_RED : (cfg.mapFailoverEnabled ? COL_GREEN : COL_MUTED);
            addCenteredText(400, 73, stBadge, fontXs, stCol);
            String lastReason = app.getDs1().getLastFailoverReason();
            String rightHdr = "Cyl 7.5/6.0 | Avg 5.5/4.0";
            boolean hasReason = (lastReason != null && lastReason.length() > 0);
            if (hasReason) {
                String compact = lastReason.startsWith("FAILOVER -> ") ? lastReason.substring(12) : lastReason;
                rightHdr = (compact.length() > 26) ? compact.substring(0, 26) : compact;
            }
            addRightText(728, 73, rightHdr, fontXs, hasReason ? COL_AMBER : COL_MUTED);

            String mapVal = formatActiveMapDisplay(targetMap, cfg);
            if (mapVal.length() > 16) mapVal = mapVal.substring(0, 16);
            boolean foUseAvg = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(cfg.failoverKnockSource));
            String[] lVals = new String[] {
                cfg.mapFailoverEnabled ? "ON" : "OFF",
                mapVal,
                Ds1Config.clampFailoverLoadMinPct(cfg.failoverLoadMinPct) + "%",
                Ds1Config.clampFailoverRpmMin(cfg.failoverRpmMin) + " RPM",
                foUseAvg ? "Avg" : "Highest Cyl",
                (cfg.failoverKnockInstantDeg > 0.0) ? (fixed(cfg.failoverKnockInstantDeg, 1) + " deg") : "Off",
                (cfg.failoverKnockTimedDeg > 0.0) ? (fixed(cfg.failoverKnockTimedDeg, 1) + " deg") : "Off",
                fixed(Ds1Config.clampFailoverTimeMs(cfg.failoverKnockTimeMs) / 1000.0, 1) + " s"
            };
            String[] rVals = new String[] {
                (cfg.failoverLpfpInstantBar > 0.0) ? ctrl.formatLpf(cfg.failoverLpfpInstantBar) : "Off",
                (cfg.failoverLpfpTimedBar > 0.0) ? ctrl.formatLpf(cfg.failoverLpfpTimedBar) : "Off",
                fixed(Ds1Config.clampFailoverTimeMs(cfg.failoverLpfpTimeMs) / 1000.0, 1) + " s",
                (cfg.failoverHpfpDeficitInstantMpa > 0.0) ? ("-" + ctrl.formatHpf(cfg.failoverHpfpDeficitInstantMpa)) : "Off",
                (cfg.failoverHpfpDeficitTimedMpa > 0.0) ? ("-" + ctrl.formatHpf(cfg.failoverHpfpDeficitTimedMpa)) : "Off",
                fixed(Ds1Config.clampFailoverTimeMs(cfg.failoverHpfpTimeMs) / 1000.0, 1) + " s",
                latched ? "Re-Arm" : "Restore"
            };
            for (int r = 0; r < 8; r++) {
                int ly = 114 + r * 32;
                boolean lEd = editing && (fIdx == r);
                int lCol = lEd ? COL_AMBER : ((r == 0 && cfg.mapFailoverEnabled) ? COL_GREEN : ((r == 4 && foUseAvg) ? COL_AMBER : ("Off".equals(lVals[r]) || "OFF".equals(lVals[r]) ? COL_MUTED : COL_WHITE)));
                addRightText(374, ly, lVals[r], fontXs, lCol);
            }
            for (int r = 0; r < 7; r++) {
                int vRow = (r == 6) ? 7 : r;
                int ly = 114 + vRow * 32;
                boolean rEd = editing && (fIdx == r + 8);
                int rCol = rEd ? COL_AMBER : ((r == 6 && latched) ? COL_AMBER : ("Off".equals(rVals[r]) ? COL_MUTED : COL_WHITE));
                addRightText(726, ly, rVals[r], fontXs, rCol);
            }
            String stMsg = app.getToolStatusMsg();
            if (stMsg.length() > 0) {
                addCenteredText(400, 374, stMsg.length() > 48 ? stMsg.substring(0, 48) : stMsg, fontXs, COL_AMBER);
            } else {
                addCenteredText(400, 374, editing ? "Rotate = Adjust  |  Enter / Back = Done" : "Enter = Toggle / Edit  |  Back = Tools", fontXs, COL_MUTED);
            }
        } else if (page == Ds1HwgApp.TOOL_FILE_MGR) {
            if (app.getToolConfirmAction() != 0) {
                int cc = app.getToolConfirmCursor();
                int sub = app.getToolSubTab();
                String title;
                if (app.getToolConfirmAction() == 2) {
                    if (sub == 1) title = "DELETE ALL DYNO RUNS?";
                    else if (sub == 2) title = "DELETE ALL DRAG SLIPS?";
                    else if (sub == 3) title = "DELETE ALL DTC REPORTS?";
                    else if (sub == 4) title = "DELETE ALL SELF-DIAG LOGS?";
                    else title = "DELETE ALL CSV LOGS?";
                } else {
                    title = "DELETE SELECTED FILE?";
                }
                addCenteredText(400, 148, title, fontMd, COL_RED);
                addCenteredText(400, 196, "This cannot be undone on SD / storage.", fontXs, COL_WHITE);
                addCenteredText(295, 270, "Cancel", fontSm, cc == 0 ? COL_WHITE : COL_MUTED);
                addCenteredText(505, 270, "Confirm", fontSm, cc == 1 ? COL_AMBER : COL_MUTED);
            } else {
                int sub = app.getToolSubTab();
                int sel = app.getToolListIdx();
                int scroll = app.getToolListScroll();
                String[] csvNames = app.getCachedCsvNames();
                long[] csvSizes = app.getCachedCsvSizes();
                String[] dtcNames = app.getCachedDtcNames();
                long[] dtcSizes = app.getCachedDtcSizes();
                String[] diagNames = app.getCachedDiagNames();
                long[] diagSizes = app.getCachedDiagSizes();
                Ds1DynoTracker.SavedDynoRun[] dynoArr = app.getCachedSavedDynoRuns();
                Ds1DynoTracker.SavedDragSlip[] dragArr = app.getCachedSavedDragSlips();
                int count;
                if (sub == 1) {
                    count = (dynoArr != null) ? dynoArr.length : 0;
                } else if (sub == 2) {
                    count = (dragArr != null) ? dragArr.length : 0;
                } else if (sub == 3) {
                    count = (dtcNames != null && dtcSizes != null) ? Math.min(dtcNames.length, dtcSizes.length) : 0;
                } else if (sub == 4) {
                    count = (diagNames != null && diagSizes != null) ? Math.min(diagNames.length, diagSizes.length) : 0;
                } else {
                    count = (csvNames != null && csvSizes != null) ? Math.min(csvNames.length, csvSizes.length) : 0;
                }
                addRightText(486, 81, count + " files", fontXs, COL_MUTED);
                if (count <= 0) {
                    addCenteredText(278, 220, "No saved files in this category", fontXs, COL_MUTED);
                } else {
                    for (int r = 0; r < 6; r++) {
                        int idx = scroll + r;
                        if (idx >= count) break;
                        int ry = 126 + r * 35;
                        boolean rowSel = (idx == sel);
                        if (rowSel) drawBox(g, 64, ry - 4, 428, 30, 0xFF2B090C, COL_RED, 1.5f);
                        String nm;
                        String meta;
                        if (sub == 0) {
                            nm = (csvNames[idx] != null) ? csvNames[idx] : "";
                            long sz = csvSizes[idx];
                            meta = Math.max(1L, sz / 1024L) + " KB";
                        } else if (sub == 1) {
                            Ds1DynoTracker.SavedDynoRun dr = dynoArr[idx];
                            nm = (dr != null && dr.fileName != null) ? dr.fileName : "";
                            meta = (dr != null) ? (Math.round(dr.peakHp) + "HP/" + Math.round(dr.peakTq) + "lb") : "--";
                        } else if (sub == 2) {
                            Ds1DynoTracker.SavedDragSlip ds = dragArr[idx];
                            nm = (ds != null && ds.fileName != null) ? ds.fileName : "";
                            meta = (ds != null) ? ((ds.t060 > 0.0) ? ("0-60 " + fixed(ds.t060, 2) + "s") : ("Max " + fixed(ds.maxMph, 1))) : "--";
                        } else if (sub == 3) {
                            nm = (dtcNames[idx] != null) ? dtcNames[idx] : "";
                            long sz = dtcSizes[idx];
                            meta = (sz < 1024L) ? (sz + " B") : (Math.max(1L, sz / 1024L) + " KB");
                        } else {
                            nm = (diagNames[idx] != null) ? diagNames[idx] : "";
                            long sz = diagSizes[idx];
                            meta = (sz < 1024L) ? (sz + " B") : (Math.max(1L, sz / 1024L) + " KB");
                        }
                        nm = Ds1Logger.stripLeadingDot(nm);
                        if (nm.length() > 26) nm = nm.substring(0, 26);
                        addText(74, ry + 1, nm, fontXs, rowSel ? COL_WHITE : 0xFFD0D5DF);
                        addRightText(484, ry + 1, meta, fontXs, COL_MUTED);
                    }
                }
            }
            String stMsg = app.getToolStatusMsg();
            if (stMsg.length() > 0) addText(514, 353, stMsg.length() > 26 ? stMsg.substring(0, 26) : stMsg, fontXs, COL_AMBER);
        }
    }

    public static int settingsRowStartY(int cat, int rows) {
        return (rows > 11 || (cat == 0 && rows >= 9)) ? 70 : ((rows > 10 || cat == 5 || cat == 0) ? 72 : 74);
    }

    public static int settingsRowStep(int cat, int rows) {
        return (rows > 11) ? 25 : ((rows > 10) ? 27 : ((cat == 5 || (cat == 0 && rows >= 9)) ? 26 : ((cat == 0) ? 28 : 30)));
    }

    public static int settingsRowHeight(int cat, int rows) {
        return (rows > 11 || (cat == 0 && rows >= 9)) ? 22 : ((rows > 10 || cat == 5 || cat == 0) ? 24 : 26);
    }

    public static int settingsRowTextY(int cat, int rows, int row) {
        int rowH = settingsRowHeight(cat, rows);
        int textInset = (rowH <= 22) ? 2 : ((rowH <= 24) ? 3 : 4);
        return settingsRowStartY(cat, rows) + textInset + row * settingsRowStep(cat, rows);
    }

    private void drawSettingsStaticTexts(Ds1Config cfg) {
        String[] cats = new String[] {
            "DS1 & Logging", "Gauges & UI", "Shift & Alerts", "Maps 0-7", "Graph Options"
        };
        for (int c = 0; c < cats.length; c++) {
            addText(74, 79 + c * 58, cats[c], fontSm, app.getSettingsCat() == c ? COL_WHITE : 0xFFB8BEC8);
        }
        addCenteredText(168, 360, app.isSettingsDrilledIn() ? "Back = Categories" : "Enter=Open | Back=Exit", fontXs, COL_MUTED);

        int cat = app.getSettingsCat();
        String[] k = null;
        String[] v = null;
        if (cat == 0) {
            String saveModeStr = Ds1Config.LOG_SAVE_AUTO_WOT.equals(cfg.logSaveMode) ? "Manual + Auto WOT" : "Manual Only";
            k = new String[] { "DS1 Connection", "DS1 IP / Scan", "Rolling Log Size", "Log Rate", "Log Save Mode", "SD Self-Diag Log", "SD CSV Folder", "Web Portal URL" };
            v = new String[] {
                null,
                null,
                cfg.logMinutes + " min",
                Ds1Config.formatLogRateLabel(cfg.logRateMode),
                saveModeStr,
                null,
                null,
                null
            };
        } else if (cat == 1) {
            int gc1 = Ds1Config.validGaugeCount(cfg.gaugeCount);
            String layoutStr = (gc1 == 6) ? "6 Gauges (Small)" : ((gc1 == 5) ? "5 Gauges (Mixed)" : "4 Gauges (Large)");
            String maxBoostStr = "bar".equals(cfg.boostUnit)
                    ? (fixed(cfg.maxBoostPsi * 0.0689476, 1) + " bar")
                    : (cfg.maxBoostPsi + " psi");
            String pillTempStr = "C".equals(cfg.tempUnit)
                    ? (fixed((cfg.oilReadyTempF - 32.0) / 1.8, 0) + " C")
                    : (cfg.oilReadyTempF + " F");
            String bootStr = cfg.isBootResumeEnabled() ? "Last Screen" : "Off (OEM)";
            k = new String[] {
                "Gauge Layout", "Customize Gauges", "Max Boost Range",
                "Gear Oil Temp Ready Indication", "Gear Oil Temp Ready",
                "Units Setup", "Knob Scroll", "INFO Button Shortcut", "Boot Resume"
            };
            v = new String[] {
                layoutStr,
                "Configure >",
                maxBoostStr,
                cfg.oilReadyPillEnabled ? "On" : "Off",
                pillTempStr,
                "Configure >",
                cfg.wheelInvert ? "Reverse" : "Normal",
                cfg.infoKeyShortcut ? "On" : "Off",
                bootStr
            };
        } else if (cat == 2) {
            k = new String[] {
                "Shift Indicator", "Post-Pull Report", "Post-Pull Duration",
                "Knock Source", "Knock Alert", "LPFP Min Alert", "HPFP Min Alert", "STFT Limit Alert", "Overboost Alert"
            };
            v = new String[] {
                Ds1Config.formatShiftSummary(cfg),
                cfg.postPullReportEnabled ? "On" : "Off",
                Ds1Config.validPostPullDurationSec(cfg.postPullDurationSec) + " s",
                Ds1Config.formatKnockSourceLabel(cfg.knockSource),
                cfg.warnKnockDeg <= 0.0 ? "OFF" : (fixed(cfg.warnKnockDeg, 1) + " deg"),
                cfg.warnLpfpMinBar <= 0.0 ? "OFF"
                        : ("psi".equals(cfg.fuelPressUnit) ? (fixed(cfg.warnLpfpMinBar * 14.5037738, 0) + " psi") : (fixed(cfg.warnLpfpMinBar, 2) + " bar")),
                cfg.warnHpfpMinMpa <= 0.0 ? "OFF"
                        : ("psi".equals(cfg.fuelPressUnit) ? (fixed(cfg.warnHpfpMinMpa * 145.037738, 0) + " psi")
                            : ("bar".equals(cfg.fuelPressUnit) ? (fixed(cfg.warnHpfpMinMpa * 10.0, 0) + " bar") : (fixed(cfg.warnHpfpMinMpa, 1) + " MPa"))),
                cfg.warnStftPct <= 0.0 ? "OFF" : (fixed(cfg.warnStftPct, 0) + "%"),
                "bar".equals(cfg.boostUnit) ? (fixed(cfg.warnOverboostPsi * 0.0689476, 2) + " bar") : (fixed(cfg.warnOverboostPsi, 0) + " psi")
            };
        } else if (cat == 3) {
            k = new String[8];
            v = new String[8];
            for (int m = 0; m < 8; m++) {
                k[m] = "Map Slot " + m;
                String ml = (cfg.mapLabels[m] != null) ? cfg.mapLabels[m].trim() : "";
                v[m] = (ml.length() == 0 ? "(No Label)" : ml) + " [Edit]";
            }
        } else if (cat == 4) {
            boolean afrMode = "afr".equals(cfg.fuelUnit);
            k = new String[] {
                "Left Axis", "Right Axis", "Horizontal Gridlines", "Knock Line", "Knock Line Value",
                "Lambda Band", "Lambda Min", "Lambda Max", "Auto-Resume on WOT"
            };
            v = new String[] {
                Ds1Config.formatGraphAxisLabel(cfg.graphLeftAxis),
                Ds1Config.formatGraphAxisLabel(cfg.graphRightAxis),
                cfg.graphGridLinesEnabled ? "On" : "Off",
                cfg.graphKnockLineEnabled ? "On" : "Off",
                fixed(cfg.graphKnockLineDeg, 1) + " deg",
                cfg.graphLamZoneEnabled ? "On" : "Off",
                afrMode ? (fixed(cfg.graphLamMin * 14.7, 1) + " AFR") : fixed(cfg.graphLamMin, 2),
                afrMode ? (fixed(cfg.graphLamMax * 14.7, 1) + " AFR") : fixed(cfg.graphLamMax, 2),
                cfg.autoResumeLogOnWot ? "On" : "Off"
            };
        }
        int rows = Math.min(k.length, 12);
        for (int r = 0; r < rows; r++) {
            int ry = settingsRowTextY(cat, rows, r);
            addText(314, ry, k[r], fontXs, COL_WHITE);
            if (v[r] != null) {
                boolean ro = (cat == 0 && r >= 6);
                addRightText(724, ry, v[r], fontXs, ro ? COL_MUTED : COL_RED);
            }
        }
    }

    private void drawUnitsModalDynamic(Ds1Config cfg) {
        addCenteredText(400, 82, "Units Setup (Back=Close)", fontMd, COL_RED);
        boolean metricWt = Ds1Config.isMetricWeight(cfg);
        String[] k = new String[] { "Temperature", "Boost Unit", "Power", "Torque", "Air/Fuel", "Fuel Pressure", "Weight / Fuel" };
        String[] v = new String[] { cfg.tempUnit, cfg.boostUnit, cfg.powerUnit, cfg.torqueUnit, cfg.fuelUnit, cfg.fuelPressUnit, metricWt ? "kg / L" : "lb / gal" };
        int uRow = app.getUnitsModalRow();
        for (int r = 0; r < k.length; r++) {
            int ty = 119 + r * 32;
            addText(190, ty, k[r], fontXs, COL_WHITE);
            addRightText(610, ty, v[r], fontXs, (uRow == r) ? COL_WHITE : COL_RED);
        }
        addCenteredText(400, 354, "Rotate = Select  |  Enter = Cycle  |  Back = Close", fontXs, COL_MUTED);
    }

    private void drawCustomizeGaugesModalDynamic(Ds1Config cfg) {
        int slots = Ds1Config.validGaugeCount(cfg.gaugeCount);
        String[] arr = cfg.getGaugeSlotsForCount(slots);
        String[] defArr = Ds1Config.getDefaultGaugeSlotsForCount(slots);
        String[] slotNames;
        if (slots == 6) {
            slotNames = new String[] { "Top Left", "Top Mid", "Top Right", "Bot Left", "Bot Mid", "Bot Right" };
        } else if (slots == 5) {
            slotNames = new String[] { "Top Left", "Top Mid", "Top Right", "Bot Left", "Bot Right" };
        } else {
            slotNames = new String[] { "Top Left", "Bot Left", "Top Right", "Bot Right" };
        }
        int modalTop = 70;
        addCenteredText(400, modalTop + 10, "Customize " + slots + "-Gauge Slots", fontMd, COL_RED);
        int cRow = app.getCustomizeGaugesRow();
        boolean cEd = app.isCustomizeGaugesEditing();
        int rowStart = modalTop + 42;
        int rowStep = (slots == 6) ? 34 : ((slots == 5) ? 35 : 36);
        int textInset = (slots == 6) ? 5 : 6;
        for (int r = 0; r < slots; r++) {
            int ty = rowStart + r * rowStep + textInset;
            String val = Ds1Config.formatGaugeMetricName(Ds1Config.validGaugeMetric(arr[r], defArr[r]));
            addText(160, ty, (r + 1) + ". " + slotNames[r], fontXs, COL_WHITE);
            addRightText(640, ty, val, fontXs, (cRow == r && cEd) ? COL_AMBER : ((cRow == r) ? COL_WHITE : COL_RED));
        }
        int resetY = rowStart + slots * rowStep + textInset;
        addCenteredText(400, resetY, "Reset Defaults", fontXs, (cRow == slots) ? COL_WHITE : COL_RED);
        int hintY = modalTop + ((slots == 6) ? 284 : ((slots == 5) ? 260 : 230));
        addCenteredText(400, hintY,
                cEd ? "Rotate = Change Metric  |  Enter / Back = Done" : "Enter = Edit Slot  |  Back = Close",
                fontXs, COL_MUTED);
    }

    private void drawPostPullSummaryDynamic(Graphics2D g, Ds1DynoTracker.PullSummary ps, Ds1Config cfg, SportGaugesController ctrl) {
        int bx = 90;
        int by = 92;
        int bw = 620;
        int bh = 268;
        String hdr = "POST-PULL REPORT (" + fixed(ps.durationSec, 1) + "s | " + ps.startRpm + "-" + ps.maxRpm + " RPM)";
        addCenteredText(400, by + 13, hdr, fontSm, COL_RED);

        String lamTxt = (ps.maxLambda > 0.0)
                ? ("afr".equals(cfg.fuelUnit) ? (fixed(ps.minLambda * 14.7, 1) + "-" + fixed(ps.maxLambda * 14.7, 1) + " AFR")
                    : (fixed(ps.minLambda, 2) + "-" + fixed(ps.maxLambda, 2)))
                : "--";
        boolean useAvgKnk = Ds1Config.KNOCK_SRC_AVG.equals(Ds1Config.validKnockSource(cfg.knockSource));
        String knkLbl = useAvgKnk ? "Avg Knock" : "Worst Knock";
        double knkVal = useAvgKnk ? ps.avgKnockDeg : ps.worstKnockDeg;
        String knkTxt = (knkVal > 0.0)
                ? (useAvgKnk ? (fixed(knkVal, 1) + " deg") : (fixed(knkVal, 1) + " deg (Cyl " + ps.worstKnockCyl + ")"))
                : "0.0 deg";
        int knkCol = (knkVal >= cfg.warnKnockDeg && cfg.warnKnockDeg > 0.0) ? COL_AMBER : COL_GREEN;

        String iatTxt = "--";
        if (!Double.isNaN(ps.iatStartF) && !Double.isNaN(ps.iatEndF)) {
            double sDisp = "C".equals(cfg.tempUnit) ? ((ps.iatStartF - 32.0) / 1.8) : ps.iatStartF;
            double eDisp = "C".equals(cfg.tempUnit) ? ((ps.iatEndF - 32.0) / 1.8) : ps.iatEndF;
            double dDisp = eDisp - sDisp;
            String u = "C".equals(cfg.tempUnit) ? "C" : "F";
            iatTxt = fixed(sDisp, 0) + "->" + fixed(eDisp, 0) + u + " (" + (dDisp >= 0 ? "+" : "") + fixed(dDisp, 0) + ")";
        }

        String splitTxt = "Max " + fixed(ps.maxMph, 1) + " mph";
        if (ps.t60130 > 0.0) splitTxt = "60-130: " + fixed(ps.t60130, 2) + "s";
        else if (ps.t060 > 0.0) splitTxt = "0-60: " + fixed(ps.t060, 2) + "s";

        int rx1 = bx + 22;
        int vx1 = bx + 294;
        int rx2 = bx + 324;
        int vx2 = bx + bw - 22;
        int y0 = by + 56;
        int stepY = 38;

        addText(rx1, y0, "Peak Boost", fontXs, COL_MUTED);
        addRightText(vx1, y0, ctrl.formatBoost(ps.peakBoostPsi), fontXs, COL_WHITE);
        addText(rx2, y0, knkLbl, fontXs, COL_MUTED);
        addRightText(vx2, y0, knkTxt, fontXs, knkCol);

        addText(rx1, y0 + stepY, "Lambda / AFR", fontXs, COL_MUTED);
        addRightText(vx1, y0 + stepY, lamTxt, fontXs, COL_WHITE);
        addText(rx2, y0 + stepY, "IAT Delta", fontXs, COL_MUTED);
        addRightText(vx2, y0 + stepY, iatTxt, fontXs, COL_WHITE);

        addText(rx1, y0 + stepY * 2, "Min LPFP", fontXs, COL_MUTED);
        addRightText(vx1, y0 + stepY * 2, ps.minLpfpBar > 0.0 ? ctrl.formatLpf(ps.minLpfpBar) : "--", fontXs,
                (ps.minLpfpBar > 0.0 && cfg.warnLpfpMinBar > 0.0 && ps.minLpfpBar < cfg.warnLpfpMinBar) ? COL_AMBER : COL_WHITE);
        addText(rx2, y0 + stepY * 2, "Min HPFP", fontXs, COL_MUTED);
        addRightText(vx2, y0 + stepY * 2, ps.minHpfpMpa > 0.0 ? ctrl.formatHpf(ps.minHpfpMpa) : "--", fontXs,
                (ps.minHpfpMpa > 0.0 && cfg.warnHpfpMinMpa > 0.0 && ps.minHpfpMpa < cfg.warnHpfpMinMpa) ? COL_AMBER : COL_WHITE);

        addDualLabelCentered(400, y0 + stepY * 3, "Drag / Spd", COL_MUTED, splitTxt, COL_GREEN, fontXs);

        long ageMs = Math.max(0L, frameNowMs - ps.completedAtMs);
        int remSec = (int) Math.max(1L, ((cfg.getPostPullDurationMs() - ageMs + 999L) / 1000L));
        addCenteredText(400, by + bh - 34, "Auto-closes in " + remSec + "s  |  Enter / Back = Dismiss", fontXs, COL_MUTED);
    }

    private void drawDragSettingsModalDynamic(Ds1Protocol.TelemetryFrame f, Ds1DynoTracker tracker, Ds1Config cfg) {
        addCenteredText(400, 74, "Drag Timer GPS & Tire Setup (Back=Close)", fontSm, COL_RED);
        ExternalGpsClient gps = app.getGpsClient();
        CarGpsMonitor carGps = app.getCarGps();
        String gSrc = cfg.getEffectiveGpsSource();
        String row1Val;
        boolean row1Inactive = false;
        if (Ds1Config.isGpsUsbSource(gSrc)) {
            row1Val = "Baud: " + Ds1Config.formatGpsUsbBaudLabel(cfg.gpsUsbBaud);
        } else if (Ds1Config.GPS_SRC_WIFI.equals(gSrc)) {
            row1Val = Ds1Config.GPS_PROTO_TCP.equals(cfg.gpsProtocol)
                    ? ("TCP :" + cfg.gpsPort) : ("UDP :" + cfg.gpsPort);
        } else {
            row1Val = "--";
            row1Inactive = true;
        }
        String srcStr = Ds1Config.CHRONO_SRC_ECU.equals(cfg.chronoSpeedSource)
                ? "ECU Wheel" : "Auto (GPS > ECU)";
        String[] k = new String[] {
            "External GPS Source", "External GPS Option", "Drag Speed Src", "Cal GPS Source",
            "Auto-Calibrate Tire", "Tire Factor", "Reset Tire Factor", "GPS Status"
        };
        boolean gpsFresh = gps.hasFreshFix(frameNowMs);
        String gpsSt = gps.getStatusText() + " | " + carGps.getStatusText(frameNowMs);
        String[] v = new String[] {
            Ds1Config.formatGpsSourceLabel(gSrc),
            row1Val,
            srcStr,
            Ds1Config.formatCalGpsSourceLabel(cfg.calGpsSource),
            "Start Wizard >",
            Ds1Config.formatTireFactor(cfg.tireCircFactor),
            "Reset (1.000)",
            gpsSt
        };
        int dRow = app.getDragSettingsRow();
        boolean dEd = app.isDragSettingsEditing();
        for (int r = 0; r < 8; r++) {
            int ty = 105 + r * 26;
            boolean ro = (r == 7);
            int valCol = ro
                    ? ((gpsFresh || carGps.hasFreshFix(frameNowMs)) ? COL_GREEN : (!cfg.isGpsEnabled() ? COL_MUTED : COL_AMBER))
                    : ((r == 1 && row1Inactive) ? COL_MUTED
                        : ((dRow == r && dEd && r == 5) ? COL_AMBER : ((dRow == r) ? COL_WHITE : COL_RED)));
            addText(124, ty, k[r], fontXs, COL_WHITE);
            addRightText(676, ty, v[r], fontXs, valCol);
        }

        boolean gpsSpdFresh = gps.hasFreshSpeed(frameNowMs);
        String extPart = gpsSpdFresh ? (fixed(gps.getSpeedMph(), 1) + "mph") : "--";
        String carPart = carGps.hasFreshSpeed(frameNowMs)
                ? (fixed(carGps.getAutoHaversineMph(), 1) + "mph (raw " + carGps.getRawSpeed() + ")")
                : ("raw " + carGps.getRawSpeed());
        String gpsInfo = "Ext: " + extPart + "  |  Car GPS: " + carPart;
        double rawWhl = !Double.isNaN(f.rawWheelSpeedMph) ? f.rawWheelSpeedMph : f.speedMph;
        double calWhl = !Double.isNaN(rawWhl) ? (rawWhl * Ds1Config.clampTireFactor(cfg.tireCircFactor)) : Double.NaN;
        String whlInfo = "Wheel: " + (Double.isNaN(rawWhl) ? "--" : fixed(rawWhl, 1))
                + " -> Cal " + (Double.isNaN(calWhl) ? "--" : fixed(calWhl, 1))
                + " mph (x" + Ds1Config.formatTireFactor(cfg.tireCircFactor) + ")";
        boolean gpsAutoBad = Ds1Config.CHRONO_SRC_AUTO.equals(cfg.chronoSpeedSource)
                && gps.hasFreshPacket(frameNowMs) && !gps.isSignalGoodForTiming(frameNowMs);
        String srcInfo = tracker.isUsingGpsNow(frameNowMs)
                ? "Drag: External GPS Active"
                : (gpsAutoBad ? "Drag: ECU Wheel (GPS Signal Bad)" : "Drag: Calibrated ECU Wheel");
        int srcCol = tracker.isUsingGpsNow(frameNowMs) ? COL_GREEN : (gpsAutoBad ? COL_AMBER : COL_MUTED);
        addText(118, 318, gpsInfo, fontXs, (gpsSpdFresh || carGps.hasFreshFix(frameNowMs)) ? COL_GREEN : COL_MUTED);
        addText(118, 338, whlInfo, fontXs, COL_MUTED);
        addText(118, 358, srcInfo, fontXs, srcCol);
    }

    private void drawEthanolModalDynamic(int stage) {
        int pct = app.getEthanolDraftPct();
        int cur = app.getEthanolCurrentPct();
        if (stage == 1) {
            addCenteredText(400, 122, "Set Manual Ethanol (No Sensor)", fontMd, COL_RED);
            String curTxt = (cur >= 0) ? ("Current ECU: E" + cur + "%") : "Current ECU: --";
            addCenteredText(400, 152, curTxt, fontXs, COL_MUTED);
            addCenteredText(304, 200, "<", fontMd, COL_MUTED);
            addCenteredText(400, 196, "E" + pct + "%", fontLg, COL_WHITE);
            addCenteredText(496, 200, ">", fontMd, COL_MUTED);
            addCenteredText(400, 268, "Adjustable 1% - 99% (Next = Confirm)", fontXs, COL_MUTED);
            addCenteredText(400, 304, "Rotate = Adjust  |  Enter = Next  |  Back = Cancel", fontXs, COL_MUTED);
        } else if (stage == 2) {
            int btn = app.getEthanolConfirmBtn();
            addCenteredText(400, 109, "CONFIRM MANUAL ETHANOL", fontMd, COL_AMBER);
            addCenteredText(400, 156, "Write E" + pct + "% to ECU?", fontMd, COL_WHITE);
            String deltaTxt = ((cur >= 0) ? ("Current: E" + cur + "%") : "Current: --") + "   ->   New: E" + pct + "%";
            addCenteredText(400, 194, deltaTxt, fontSm, COL_WHITE);
            addCenteredText(400, 226, "Verify ethanol content before saving to ECU!", fontXs, COL_AMBER);
            addCenteredText(266, 272, "Cancel", fontSm, btn == 0 ? COL_WHITE : COL_MUTED);
            addCenteredText(534, 272, "Confirm Save", fontSm, btn == 1 ? COL_AMBER : COL_MUTED);
            addCenteredText(400, 318, "Rotate = Select  |  Enter = Choose  |  Back = Edit", fontXs, COL_MUTED);
        }
    }

    private void drawShiftModalDynamic(Ds1Config cfg) {
        addCenteredText(400, 73, "Shift Indicator Setup", fontSm, COL_RED);
        int sRow = app.getShiftModalRow();
        boolean sEd = app.isShiftModalEditing();
        String[] k = new String[] {
            "Auto Manual Shift Light",
            "Mini Shift Light",
            "Shift Style",
            "Shift Light Direction",
            "Shift Start RPM",
            "Shift Point",
            "Shift Flash Lead",
            "Low-Gear Shift Offset"
        };
        String[] v = new String[] {
            cfg.autoManualShiftEnabled ? "On" : "Off",
            Ds1Config.formatMiniShiftModeLabel(cfg.miniTopShiftEnabled, cfg.miniBottomShiftEnabled),
            Ds1Config.formatShiftLightStyleLabel(cfg.shiftLightStyle),
            Ds1Config.formatShiftLightDirectionLabel(cfg.shiftLightDirection),
            cfg.shiftStartRpm + " RPM",
            cfg.shiftPointRpm + " RPM",
            Ds1Config.formatShiftLeadLabel(cfg.shiftLeadMs),
            Ds1Config.formatShiftGearOffsetLabel(cfg.shiftGearOffset)
        };
        for (int r = 0; r < k.length; r++) {
            int ty = 105 + r * 31;
            int valCol;
            if (sRow == r && sEd && (r >= 4 && r <= 6)) {
                valCol = COL_AMBER;
            } else if (sRow == r) {
                valCol = COL_WHITE;
            } else if ((r == 0 && cfg.autoManualShiftEnabled)
                    || (r == 1 && (cfg.miniTopShiftEnabled || cfg.miniBottomShiftEnabled))) {
                valCol = COL_GREEN;
            } else {
                valCol = COL_RED;
            }
            addText(160, ty, k[r], fontXs, COL_WHITE);
            addRightText(640, ty, v[r], fontXs, valCol);
        }
        addCenteredText(400, 352,
                sEd ? "Rotate = Adjust Value  |  Enter / Back = Done"
                    : "Rotate = Select  |  Enter = Toggle / Edit  |  Back = Close",
                fontXs, COL_MUTED);
    }

    private void drawCalibrationModalDynamic(Graphics2D g, Ds1Protocol.TelemetryFrame f, Ds1Config cfg) {
        WheelSpeedCalibrator cal = app.getCalibrator();
        ExternalGpsClient gps = app.getGpsClient();
        CarGpsMonitor carGps = CarGpsMonitor.getInstance();
        int cst = cal.getState();

        addCenteredText(400, 86, "Wheel Speed Calibration", fontMd, COL_RED);
        addCenteredText(400, 120, cal.getStepLabel(), fontSm,
                cst == WheelSpeedCalibrator.STATE_FAILED ? COL_AMBER
                        : (cst == WheelSpeedCalibrator.STATE_COMPLETE ? COL_GREEN : COL_WHITE));

        // 3-step stage pills across top of modal
        String[] stepNames = new String[] { "1. GPS & DS1", "2. Cruise 40-80", "3. Sample Ratio" };
        for (int s = 0; s < 3; s++) {
            int px = 118 + s * 192;
            boolean active = (cst == s + 1);
            boolean done = (cst == WheelSpeedCalibrator.STATE_COMPLETE) || (cst > s + 1 && cst <= 3);
            int bg = done ? 0xFF0D2818 : (active ? 0xFF3A080C : 0xFF151820);
            int brd = done ? COL_GREEN : (active ? COL_RED : 0xFF303542);
            drawBox(g, px, 152, 180, 28, bg, brd, active ? 2.0f : 1.0f);
            addCenteredText(px + 90, 158, stepNames[s], fontXs, done ? COL_GREEN : (active ? COL_WHITE : COL_MUTED));
        }

        // Live signal readouts (matches active source logic in Ds1HwgApp.pollCalibrationTick)
        String calSrc = Ds1Config.validCalGpsSource(cfg.calGpsSource);
        boolean useCar = Ds1Config.CAL_GPS_CAR.equals(calSrc)
                || (Ds1Config.CAL_GPS_AUTO.equals(calSrc) && !gps.hasFreshSpeed(frameNowMs) && carGps.hasFreshSpeed(frameNowMs));
        boolean gpsFresh = useCar ? carGps.hasFreshSpeed(frameNowMs) : gps.hasFreshSpeed(frameNowMs);
        double gpsMph = useCar ? carGps.getAutoHaversineMph() : gps.getSpeedMph();
        String gpsLabel = useCar ? "Car GPS: " : "Ext GPS: ";
        double rawWhl = !Double.isNaN(f.rawWheelSpeedMph) ? f.rawWheelSpeedMph : f.speedMph;
        String gpsVal = (gpsFresh && !Double.isNaN(gpsMph)) ? (fixed(gpsMph, 1) + " mph") : "--";
        String ecuVal = !Double.isNaN(rawWhl) ? (fixed(rawWhl, 1) + " mph") : "--";
        String facVal = "x" + Ds1Config.formatTireFactor(cfg.tireCircFactor);
        addCenteredText(212, 198, gpsLabel + gpsVal, fontXs, (gpsFresh && !Double.isNaN(gpsMph)) ? COL_GREEN : COL_AMBER);
        addCenteredText(418, 198, "ECU Wheel: " + ecuVal, fontXs, !Double.isNaN(rawWhl) ? COL_WHITE : COL_AMBER);
        addCenteredText(604, 198, "Factor: " + facVal, fontXs, 0xFF93C5FD);

        // Progress bar during steady cruise check & 5s sampling
        drawBox(g, 118, 232, 564, 22, 0xFF07080B, 0xFF353942, 1.0f);
        double prog = cal.getProgressFrac(frameNowMs);
        int fillW = (int) Math.round(Math.max(0.0, Math.min(1.0, prog)) * 560.0);
        if (fillW > 0) {
            int barCol = (cst == WheelSpeedCalibrator.STATE_COMPLETE || cst == WheelSpeedCalibrator.STATE_SAMPLING)
                    ? COL_GREEN : COL_RED;
            fillRect(g, 120, 234, fillW, 18, barCol);
        }

        if (cst == WheelSpeedCalibrator.STATE_COMPLETE) {
            String summary = "Old: " + Ds1Config.formatTireFactor(cal.getOldFactor())
                    + "  ->  New: " + Ds1Config.formatTireFactor(cal.getComputedFactor())
                    + " (" + cal.getSampleCount() + " pts)";
            addCenteredText(400, 272, summary, fontSm, COL_GREEN);
            addCenteredText(400, 304, "Avg GPS " + fixed(cal.getAvgGpsMph(), 1)
                    + " vs ECU " + fixed(cal.getAvgRawWheelMph(), 1) + " mph", fontXs, COL_WHITE);
            addCenteredText(400, 344, "Saved automatically  |  Enter / Back = Close", fontXs, COL_MUTED);
        } else if (cst == WheelSpeedCalibrator.STATE_FAILED) {
            addCenteredText(400, 278, cal.getFailReason(), fontSm, COL_AMBER);
            addCenteredText(400, 344, "Enter = Retry  |  Back = Cancel", fontXs, COL_WHITE);
        } else {
            addCenteredText(400, 278, cal.getLiveHint(), fontXs, COL_WHITE);
            addCenteredText(400, 344, "Keep Cruise steady 40-80 mph  |  Back = Cancel", fontXs, COL_MUTED);
        }
    }

    private void drawSettingsWifiDynamic() {
        int st = app.getDs1().getState();
        boolean rel = (st == Ds1State.STATE_PAUSED_RELEASED || !app.getConfig().autoConnect);
        boolean ds1Conn = (st == Ds1State.STATE_CONNECTED_STREAMING)
                || (st == Ds1State.STATE_CONNECTING && app.getDs1().isWsConnected() && app.getDs1().isEcuOpHoldingTelemetry());
        boolean ds1Silent = app.getDs1().isShutoffSilenceActive();
        String connVal = rel ? "RELEASED (Browser Ready)"
                : (ds1Conn ? "CONNECTED"
                : (ds1Silent ? "SLEEPING (Ign Off)"
                : ((st == Ds1State.STATE_CONNECTING || st == Ds1State.STATE_ERROR) ? "SCANNING (Enter=Rel)" : "AUTO-CONNECT")));
        addRightText(724, settingsRowTextY(0, 8, 0), connVal, fontXs, rel ? COL_AMBER : (ds1Conn ? COL_GREEN : COL_AMBER));

        String ep = app.getDs1().getActiveEndpoint();
        boolean hasEp = (ep != null && ep.length() > 0);
        String val = hasEp ? (ep + " [Rescan]") : "Scan Now [Enter]";
        addRightText(724, settingsRowTextY(0, 8, 1), val, fontXs, hasEp ? COL_GREEN : COL_AMBER);

        Ds1Config dCfg = app.getConfig();
        com.a8d4.ds1.Ds1DiagLog dLog = app.getDiagLog();
        int capMb = Math.max(1, Ds1Config.validDiagMaxKb(dCfg.diagMaxKb) / 1024);
        String diagRowVal;
        int diagRowCol;
        if (!dCfg.diagFileEnabled) {
            diagRowVal = "Off";
            diagRowCol = COL_RED;
        } else if (dLog.isRunning()) {
            long curKb = Math.max(0L, (dLog.getBytesWritten() + 1023L) / 1024L);
            diagRowVal = "On (" + capMb + "MB: " + curKb + "K)";
            diagRowCol = COL_GREEN;
        } else {
            String dErr = dLog.getLastError();
            String dLow = (dErr != null) ? dErr.toLowerCase() : "";
            boolean isSdFull = (dLow.indexOf("full") >= 0);
            boolean isWrErr = (dLow.indexOf("error") >= 0);
            diagRowVal = "On (" + capMb + "MB: " + (isSdFull ? "SD Full" : (isWrErr ? "Err" : "Wait SD")) + ")";
            diagRowCol = isSdFull ? COL_RED : COL_AMBER;
        }
        addRightText(724, settingsRowTextY(0, 8, 5), diagRowVal, fontXs, diagRowCol);
        addRightText(724, settingsRowTextY(0, 8, 6), app.getLogger().getResolvedDirSummary(), fontXs, COL_MUTED);

        String urlStr = app.getHttpServer().getPrimaryPortalUrl();
        addRightText(724, settingsRowTextY(0, 8, 7), urlStr, fontXs, app.getHttpServer().isRunning() ? COL_GREEN : COL_AMBER);

        String scanMsg = "Scan: " + app.getDs1().getStatusDetail();
        if (scanMsg.length() > 50) scanMsg = scanMsg.substring(0, 50);
        String stageKind = app.getLogger().getStagingModeSummary();
        long dropped = app.getLogger().getDroppedRows();
        String logMsg = "Log: " + (app.getLogger().hasSavedCsv()
                ? app.getLogger().getCurrentFile()
                : (stageKind + " | " + app.getLogger().getRows() + " rows"));
        if (dropped > 0L) logMsg = logMsg + " | drop=" + dropped;
        if (logMsg.length() > 50) logMsg = logMsg.substring(0, 50);
        addText(314, 310, scanMsg, fontXs, COL_MUTED);
        addText(314, 336, logMsg, fontXs, COL_MUTED);
    }

    private static String alertCategoryKey(String alert) {
        if (alert == null) return "";
        if (alert.startsWith("KNOCK")) return "KNOCK";
        if (alert.startsWith("STFT")) return "STFT";
        if (alert.startsWith("LOW LPFP")) return "LOW_LPFP";
        if (alert.startsWith("LPFP DROP")) return "LPFP_DROP";
        if (alert.startsWith("LOW HPFP")) return "LOW_HPFP";
        if (alert.startsWith("HIGH OIL")) return "HIGH_OIL";
        if (alert.startsWith("OVERBOOST")) return "OVERBOOST";
        return alert;
    }

    private int updateAndHashStickyWarnings(String[] alerts, long nowMs) {
        for (int i = 0; i < MAX_STICKY_WARNS; i++) {
            if (stickyWarnUntil[i] > 0L && nowMs >= stickyWarnUntil[i]) {
                stickyWarnKeys[i] = null;
                stickyWarnMsgs[i] = null;
                stickyWarnUntil[i] = 0L;
            }
        }
        if (alerts != null) {
            for (int a = 0; a < alerts.length; a++) {
                String msg = alerts[a];
                if (msg == null || msg.length() == 0) continue;
                String key = alertCategoryKey(msg);
                int slot = -1;
                int freeSlot = -1;
                for (int i = 0; i < MAX_STICKY_WARNS; i++) {
                    if (key.equals(stickyWarnKeys[i])) { slot = i; break; }
                    if (freeSlot < 0 && stickyWarnUntil[i] == 0L) freeSlot = i;
                }
                if (slot < 0) slot = (freeSlot >= 0) ? freeSlot : 0;
                stickyWarnKeys[slot] = key;
                stickyWarnMsgs[slot] = msg;
                stickyWarnUntil[slot] = nowMs + STICKY_WARN_MS;
            }
        }
        int sig = 0;
        for (int i = 0; i < MAX_STICKY_WARNS; i++) {
            if (stickyWarnUntil[i] > nowMs && stickyWarnMsgs[i] != null) {
                sig = (sig * 31) ^ stickyWarnMsgs[i].hashCode();
            }
        }
        return sig;
    }

    private int computeWarnCatSig(String[] alerts, long nowMs) {
        int sig = 0;
        if (alerts != null && alerts.length > 0) {
            for (int a = 0; a < alerts.length; a++) {
                String msg = alerts[a];
                if (msg == null || msg.length() == 0) continue;
                sig = (sig * 31) ^ alertCategoryKey(msg).hashCode();
            }
            sig = (sig * 31) + (alerts.length + 17);
        }
        int stickySig = 0;
        for (int i = 0; i < MAX_STICKY_WARNS; i++) {
            if (stickyWarnUntil[i] > nowMs && stickyWarnKeys[i] != null) {
                stickySig = (stickySig * 31) ^ stickyWarnKeys[i].hashCode();
            }
        }
        if (stickySig != 0) {
            sig = (sig * 31) ^ (stickySig ^ 0x5A3C);
        }
        return sig;
    }

    private static boolean isManifoldFaultAlert(String msg) {
        if (msg == null) return false;
        return msg.startsWith("KNOCK")
                || msg.startsWith("STFT")
                || msg.startsWith("LOW LPFP")
                || msg.startsWith("LPFP DROP")
                || msg.startsWith("LOW HPFP");
    }

    private void drawPerimeterBorders(Graphics2D g, Ds1Protocol.TelemetryFrame f, SportGaugesController ctrl) {
        boolean hasManifold = false;
        boolean hasBorderAlert = false;
        if (frameAlerts != null) {
            for (int i = 0; i < frameAlerts.length; i++) {
                if (isManifoldFaultAlert(frameAlerts[i])) hasManifold = true;
                else hasBorderAlert = true;
            }
        }

        if (hasBorderAlert) {
            if ((tickCount % 2) == 0) {
                drawBorderFrame(g, 6, 0xFFFF1E1E);
            }
        }

        boolean flashManifoldOn = hasManifold && (((tickCount / 2) & 1) == 0);
        if (flashManifoldOn) {
            ensureDangerManifoldPlateLocked();
        }
        if (dangerManifoldBmp != null) {
            dangerManifoldBmp.setOpacity(flashManifoldOn ? 1.0f : 0.0f);
        } else if (flashManifoldOn) {
            drawBox(g, 116, 90, 568, 300, 0xFFEA580C, 0xFF280402, 3.0f);
            addCenteredText(400, 178, "Warning!!!", fontLg, 0xFF060606);
            addCenteredText(400, 240, "Danger to Manifold", fontMd, 0xFF060606);
        }

        // Stacked WOT warning tags stay visible for ~6s even after lifting off throttle
        int row = 0;
        for (int i = 0; i < MAX_STICKY_WARNS; i++) {
            if (stickyWarnUntil[i] > frameNowMs && stickyWarnMsgs[i] != null) {
                int by = ((frameShiftFullEdge || frameShiftTopCompact) ? 44 : 12) + row * 24;
                drawBox(g, 190, by, 420, 22, 0xFFDC2626, 0xFFFF4444, 1.0f);
                String bannerTxt = stickyWarnMsgs[i].startsWith("FAILOVER") ? stickyWarnMsgs[i] : ("WOT ALERT: " + stickyWarnMsgs[i]);
                addCenteredText(400, by + 4, bannerTxt, fontXs, 0xFFFFFFFF);
                row++;
            }
        }
    }

    private void drawStripLayout(Graphics2D g, int code, int width, int xBase, int yBase,
                                 boolean fullEdge, boolean ltr, int litCount, boolean allRedFlash, boolean flashOn,
                                 boolean drawFallbackBg, boolean drawFallbackFg,
                                 int filterSide, int filterIdx, float xShift, float yShift, int[] outBounds) {
        if (code == 0) {
            drawSlantedShiftStripCore(g, xBase + (fullEdge ? 18 : 6), yBase + 3, width - (fullEdge ? 36 : 12), 22, 8,
                    fullEdge ? 0.65 : 0.61, fullEdge ? 3.0 : 2.4, 6, litCount, ltr, allRedFlash, flashOn,
                    drawFallbackBg, false, false, false, filterSide, filterIdx, xShift, yShift, outBounds);
        } else if (code == 1) {
            drawSlantedShiftStripCore(g, xBase + (fullEdge ? 20 : 6), yBase + 3, width - (fullEdge ? 40 : 12), 21, 8,
                    fullEdge ? 0.56 : 0.53, fullEdge ? 3.6 : 2.8, fullEdge ? 10 : 8, litCount, ltr, allRedFlash, flashOn,
                    drawFallbackBg, true, drawFallbackFg, false, filterSide, filterIdx, xShift, yShift, outBounds);
        } else if (code == 2) {
            drawWingShiftStripCore(g, xBase + (fullEdge ? 22 : 6), yBase + 14, width - (fullEdge ? 44 : 12),
                    fullEdge ? 15.0 : 13.0, fullEdge ? 24.0 : 22.0, 9,
                    fullEdge ? 0.62 : 0.57, fullEdge ? 3.0 : 2.2, fullEdge ? 10 : 8,
                    fullEdge ? 4.5 : 3.8, fullEdge ? 3.5 : 2.8, litCount, ltr, allRedFlash, flashOn,
                    drawFallbackBg, drawFallbackFg, filterSide, filterIdx, xShift, yShift, outBounds);
        } else {
            drawClassicF1StripCore(g, xBase + (fullEdge ? 18 : 4), yBase + 14, width - (fullEdge ? 36 : 8), 8,
                    fullEdge ? 12 : 10, fullEdge ? 18 : 14, fullEdge ? 10 : 8, litCount, ltr, allRedFlash, flashOn,
                    drawFallbackBg, filterSide, filterIdx, xShift, yShift, outBounds);
        }
    }

    private void drawShiftLightsDynamic(Graphics2D g) {
        int code = frameShiftStyleCode;
        boolean ltr = frameShiftLtr;
        boolean allRedFlash = (frameShift == SportGaugesController.SHIFT_RED_FLASH);
        boolean flashOn = !allRedFlash || (shiftFlashStartMs <= 0L)
                || (((Math.max(0L, frameNowMs - shiftFlashStartMs) / 75L) & 1L) == 0L);
        int lit = frameShiftLit;
        if (frameShiftFullEdge) {
            Bitmap[] bgTopArr = ltr ? shiftLtrBgTopBmps : shiftBgTopBmps;
            Bitmap[] bgBotArr = ltr ? shiftLtrBgBotBmps : shiftBgBotBmps;
            Bitmap[] fgTopArr = ltr ? shiftLtrFgTopBmps : shiftFgTopBmps;
            Bitmap[] fgBotArr = ltr ? shiftLtrFgBotBmps : shiftFgBotBmps;
            boolean needFallbackBg = (bgTopArr[code] == null || bgBotArr[code] == null);
            boolean needFallbackFg = (code == 1 || code == 2) && (fgTopArr[code] == null || fgBotArr[code] == null);
            drawStripLayout(g, code, W, 0, shiftRowBaseY(true, true, code), true, ltr, lit, allRedFlash, flashOn,
                    needFallbackBg, needFallbackFg, -1, -1, 0.0f, 0.0f, null);
            drawStripLayout(g, code, W, 0, shiftRowBaseY(false, true, code), true, ltr, lit, allRedFlash, flashOn,
                    needFallbackBg, needFallbackFg, -1, -1, 0.0f, 0.0f, null);
            return;
        }
        if (frameShiftTopCompact) {
            drawCompactShiftStripRow(g, code, true, lit, ltr, allRedFlash, flashOn);
        }
        if (frameShiftBotCompact) {
            drawBotWideShiftStripRow(g, code, lit, ltr, allRedFlash, flashOn);
        }
    }

    private void drawCompactShiftStripRow(Graphics2D g, int code, boolean isTop, int lit, boolean ltr, boolean allRedFlash, boolean flashOn) {
        drawMatchedCompactShiftStripRow(g, code, isTop, lit, ltr, allRedFlash, flashOn);
    }

    private void drawBotWideShiftStripRow(Graphics2D g, int code, int lit, boolean ltr, boolean allRedFlash, boolean flashOn) {
        drawMatchedCompactShiftStripRow(g, code, false, lit, ltr, allRedFlash, flashOn);
    }

    private void drawMatchedCompactShiftStripRow(Graphics2D g, int code, boolean isTop, int lit, boolean ltr, boolean allRedFlash, boolean flashOn) {
        Bitmap[] bgArr = ltr ? (isTop ? shiftCompactLtrBgTopBmps : shiftBotWideLtrBgBmps)
                             : (isTop ? shiftCompactBgTopBmps : shiftBotWideBgBmps);
        Bitmap[] fgArr = ltr ? (isTop ? shiftCompactLtrFgTopBmps : shiftBotWideLtrFgBmps)
                             : (isTop ? shiftCompactFgTopBmps : shiftBotWideFgBmps);
        boolean needFallbackBg = (bgArr[code] == null);
        boolean needFallbackFg = (code == 1 || code == 2) && (fgArr[code] == null);
        drawStripLayout(g, code, MATCHED_SHIFT_W, MATCHED_SHIFT_X, shiftRowBaseY(isTop, false, code), false, ltr, lit,
                allRedFlash, flashOn, needFallbackBg, needFallbackFg, -1, -1, 0.0f, 0.0f, null);
    }

    private static int shiftBandColor(int perSide, int idx) {
        if (perSide == 9) {
            if (idx == 0) return 0xFF258FFF;
            if (idx <= 4) return 0xFF52EC3E;
            if (idx <= 6) return 0xFFFFCE24;
            return 0xFFFF2822;
        }
        if (idx == 0) return 0xFF258FFF;
        if (idx <= 3) return 0xFF52EC3E;
        if (idx <= 5) return 0xFFFFCE24;
        return 0xFFFF2822;
    }

    private static int shiftBandColorLtr(int total, int pos) {
        if (total == 18) {
            if (pos <= 1) return 0xFF258FFF;
            if (pos <= 8) return 0xFF52EC3E;
            if (pos <= 13) return 0xFFFFCE24;
            return 0xFFFF2822;
        }
        if (pos <= 1) return 0xFF258FFF;
        if (pos <= 7) return 0xFF52EC3E;
        if (pos <= 11) return 0xFFFFCE24;
        return 0xFFFF2822;
    }

    private static void recordQuadXBounds(float[] pts, int[] outBounds) {
        float minX = pts[0];
        float maxX = pts[0];
        for (int i = 2; i < 8; i += 2) {
            if (pts[i] < minX) minX = pts[i];
            if (pts[i] > maxX) maxX = pts[i];
        }
        outBounds[0] = (int) Math.floor(minX) - 2;
        outBounds[1] = (int) Math.ceil(maxX) + 2;
    }

    private static void shiftQuadCoords(float[] pts, float xShift, float yShift) {
        if (xShift != 0.0f || yShift != 0.0f) {
            for (int i = 0; i < 8; i += 2) {
                pts[i] -= xShift;
                pts[i + 1] -= yShift;
            }
        }
    }

    private static int applyColorAlpha(int argb, float alpha) {
        if (alpha >= 0.99f) return argb;
        int a = Math.max(24, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * alpha)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private void drawSlantedShiftStripCore(Graphics2D g, int x, int y, int w, int h,
                                           int perSide, double skewRatio, double gapPx, int centerGapPx,
                                           int litCount, boolean leftToRight, boolean allRedFlash, boolean flashOn,
                                           boolean drawFallbackBg, boolean isSlineBevel, boolean drawFallbackBevel, boolean strongGlow,
                                           int filterSide, int filterIdx, float xShift, float yShift, int[] outBounds) {
        double bh = h;
        double skew = bh * skewRatio;
        double halfSkew = skew * 0.5;
        int totalSteps = perSide * 2;

        if (leftToRight) {
            double cellW = (w - skew - (totalSteps - 1) * gapPx) / (double) totalSteps;
            double pitch = cellW + gapPx;
            for (int stepIdx = 0; stepIdx < totalSteps; stepIdx++) {
                if (filterIdx >= 0 && stepIdx != filterIdx) continue;
                boolean isLit = (stepIdx < litCount) && (!allRedFlash || flashOn);
                if (outBounds == null && !isLit && !drawFallbackBg && !drawFallbackBevel) continue;

                float xL = (float) (x + halfSkew + stepIdx * pitch);
                float xR = (float) (xL + cellW);
                reuseQuadPts[0] = (float) (xL + halfSkew); reuseQuadPts[1] = y;
                reuseQuadPts[2] = (float) (xR + halfSkew); reuseQuadPts[3] = y;
                reuseQuadPts[4] = (float) (xR - halfSkew); reuseQuadPts[5] = y + (float) bh;
                reuseQuadPts[6] = (float) (xL - halfSkew); reuseQuadPts[7] = y + (float) bh;
                if (outBounds != null) {
                    recordQuadXBounds(reuseQuadPts, outBounds);
                    return;
                }
                shiftQuadCoords(reuseQuadPts, xShift, yShift);

                if (isLit) {
                    int col = allRedFlash ? 0xFFFF2822 : shiftBandColorLtr(totalSteps, stepIdx);
                    if (!allRedFlash && stepIdx == litCount - 1 && activeStripLeadAlpha < 0.99f) {
                        col = applyColorAlpha(col, activeStripLeadAlpha);
                    }
                    if (allRedFlash) {
                        fillAndStrokeQuad(g, reuseQuadPts, col, (col & 0x00FFFFFF) | 0x55000000, 3.5f);
                    } else {
                        fillQuad(g, reuseQuadPts, col);
                    }
                } else if (drawFallbackBg) {
                    fillAndStrokeQuad(g, reuseQuadPts, isSlineBevel ? 0xFF181C24 : 0xFF161920, isSlineBevel ? 0 : 0xFF232833, 1.0f);
                }
                if (drawFallbackBevel && isSlineBevel) {
                    strokeQuad(g, reuseQuadPts, 0xFFC0C6D2, 1.5f);
                }
            }
            return;
        }

        double availHalf = (w * 0.5) - (centerGapPx * 0.5) - skew;
        double cellW = (availHalf - (perSide - 1) * gapPx) / (double) perSide;
        double pitch = cellW + gapPx;

        for (int side = 0; side < 2; side++) {
            if (filterSide >= 0 && side != filterSide) continue;
            for (int idx = 0; idx < perSide; idx++) {
                if (filterIdx >= 0 && idx != filterIdx) continue;
                boolean isLit = (idx < litCount) && (!allRedFlash || flashOn);
                if (outBounds == null && !isLit && !drawFallbackBg && !drawFallbackBevel) continue;

                float xL, xR;
                if (side == 0) {
                    xL = (float) (x + halfSkew + idx * pitch);
                    xR = (float) (xL + cellW);
                    reuseQuadPts[0] = (float) (xL + halfSkew); reuseQuadPts[1] = y;
                    reuseQuadPts[2] = (float) (xR + halfSkew); reuseQuadPts[3] = y;
                    reuseQuadPts[4] = (float) (xR - halfSkew); reuseQuadPts[5] = y + (float) bh;
                    reuseQuadPts[6] = (float) (xL - halfSkew); reuseQuadPts[7] = y + (float) bh;
                } else {
                    xR = (float) ((x + w) - halfSkew - idx * pitch);
                    xL = (float) (xR - cellW);
                    reuseQuadPts[0] = (float) (xL - halfSkew); reuseQuadPts[1] = y;
                    reuseQuadPts[2] = (float) (xR - halfSkew); reuseQuadPts[3] = y;
                    reuseQuadPts[4] = (float) (xR + halfSkew); reuseQuadPts[5] = y + (float) bh;
                    reuseQuadPts[6] = (float) (xL + halfSkew); reuseQuadPts[7] = y + (float) bh;
                }
                if (outBounds != null) {
                    recordQuadXBounds(reuseQuadPts, outBounds);
                    return;
                }
                shiftQuadCoords(reuseQuadPts, xShift, yShift);

                if (isLit) {
                    int col = allRedFlash ? 0xFFFF2822 : shiftBandColor(perSide, idx);
                    if (!allRedFlash && idx == litCount - 1 && activeStripLeadAlpha < 0.99f) {
                        col = applyColorAlpha(col, activeStripLeadAlpha);
                    }
                    if (allRedFlash) {
                        fillAndStrokeQuad(g, reuseQuadPts, col, (col & 0x00FFFFFF) | 0x55000000, 3.5f);
                    } else {
                        fillQuad(g, reuseQuadPts, col);
                    }
                } else if (drawFallbackBg) {
                    fillAndStrokeQuad(g, reuseQuadPts, isSlineBevel ? 0xFF181C24 : 0xFF161920, isSlineBevel ? 0 : 0xFF232833, 1.0f);
                }
                if (drawFallbackBevel && isSlineBevel) {
                    strokeQuad(g, reuseQuadPts, 0xFFC0C6D2, 1.5f);
                }
            }
        }
    }

    private void drawWingShiftStripCore(Graphics2D g, int x, int cy, int w, double hOuter, double hCenter,
                                        int perSide, double skewRatio, double gapPx, int centerGapPx,
                                        double endBarW, double endGapPx, int litCount, boolean leftToRight, boolean allRedFlash,
                                        boolean flashOn, boolean drawFallbackBg, boolean drawFallbackApex,
                                        int filterSide, int filterIdx, float xShift, float yShift, int[] outBounds) {
        double outerReserve = endBarW + endGapPx;
        double xStrip = x + outerReserve;
        double wStrip = w - 2.0 * outerReserve;
        double skewMax = hCenter * skewRatio;
        double halfSkewMax = skewMax * 0.5;
        int totalSteps = perSide * 2;

        if (leftToRight) {
            double halfSkewOuter = 0.5 * hOuter * skewRatio;
            double cellW = (wStrip - halfSkewOuter - halfSkewMax - (totalSteps - 1) * gapPx) / (double) totalSteps;
            double pitch = cellW + gapPx;

            if (outBounds == null && filterIdx < 0 && drawFallbackBg) {
                float lxR = (float) ((xStrip + halfSkewOuter) - endGapPx);
                float lxL = (float) (lxR - endBarW);
                reuseQuadPts[0] = (float) (lxL + halfSkewOuter); reuseQuadPts[1] = (float) (cy - hOuter * 0.5);
                reuseQuadPts[2] = (float) (lxR + halfSkewOuter); reuseQuadPts[3] = (float) (cy - hOuter * 0.5);
                reuseQuadPts[4] = (float) (lxR - halfSkewOuter); reuseQuadPts[5] = (float) (cy + hOuter * 0.5);
                reuseQuadPts[6] = (float) (lxL - halfSkewOuter); reuseQuadPts[7] = (float) (cy + hOuter * 0.5);
                shiftQuadCoords(reuseQuadPts, xShift, yShift);
                fillAndStrokeQuad(g, reuseQuadPts, 0xFFB8BEC9, 0, 0.0f);

                double lastRight = xStrip + halfSkewOuter + (totalSteps - 1) * pitch + cellW;
                float rxL = (float) (lastRight + endGapPx);
                float rxR = (float) (rxL + endBarW);
                reuseQuadPts[0] = (float) (rxL + halfSkewMax); reuseQuadPts[1] = (float) (cy - hCenter * 0.5);
                reuseQuadPts[2] = (float) (rxR + halfSkewMax); reuseQuadPts[3] = (float) (cy - hCenter * 0.5);
                reuseQuadPts[4] = (float) (rxR - halfSkewMax); reuseQuadPts[5] = (float) (cy + hCenter * 0.5);
                reuseQuadPts[6] = (float) (rxL - halfSkewMax); reuseQuadPts[7] = (float) (cy + hCenter * 0.5);
                shiftQuadCoords(reuseQuadPts, xShift, yShift);
                fillAndStrokeQuad(g, reuseQuadPts, 0xFFB8BEC9, 0, 0.0f);
            }

            for (int stepIdx = 0; stepIdx < totalSteps; stepIdx++) {
                if (filterIdx >= 0 && stepIdx != filterIdx) continue;
                boolean isRightApex = (stepIdx == totalSteps - 1);
                boolean isLit = (stepIdx < litCount) && (!allRedFlash || flashOn);
                if (outBounds == null && !isLit && !drawFallbackBg && !(drawFallbackApex && isRightApex)) continue;

                double t = (totalSteps <= 1) ? 1.0 : stepIdx / (double) (totalSteps - 1);
                double bh = hOuter + t * (hCenter - hOuter);
                double halfSkew = 0.5 * bh * skewRatio;
                float xL = (float) (xStrip + halfSkewOuter + stepIdx * pitch);
                float xR = (float) (xL + cellW);
                reuseQuadPts[0] = (float) (xL + halfSkew); reuseQuadPts[1] = (float) (cy - bh * 0.5);
                reuseQuadPts[2] = (float) (xR + halfSkew); reuseQuadPts[3] = (float) (cy - bh * 0.5);
                reuseQuadPts[4] = (float) (xR - halfSkew); reuseQuadPts[5] = (float) (cy + bh * 0.5);
                reuseQuadPts[6] = (float) (xL - halfSkew); reuseQuadPts[7] = (float) (cy + bh * 0.5);
                if (outBounds != null) {
                    recordQuadXBounds(reuseQuadPts, outBounds);
                    return;
                }
                shiftQuadCoords(reuseQuadPts, xShift, yShift);

                if (isLit) {
                    int col = allRedFlash ? 0xFFFF2822 : shiftBandColorLtr(totalSteps, stepIdx);
                    if (!allRedFlash && stepIdx == litCount - 1 && activeStripLeadAlpha < 0.99f) {
                        col = applyColorAlpha(col, activeStripLeadAlpha);
                    }
                    if (allRedFlash) {
                        fillAndStrokeQuad(g, reuseQuadPts, col, (col & 0x00FFFFFF) | 0x55000000, 3.5f);
                    } else {
                        fillQuad(g, reuseQuadPts, col);
                    }
                } else if (drawFallbackBg) {
                    fillAndStrokeQuad(g, reuseQuadPts, 0xFF161920, isRightApex ? 0 : 0xFF232833, 0.9f);
                }
                if (drawFallbackApex && isRightApex) {
                    strokeQuad(g, reuseQuadPts, 0xFFC0C6D2, 1.8f);
                }
            }
            return;
        }

        double availHalf = (wStrip * 0.5) - (centerGapPx * 0.5) - skewMax;
        double cellW = (availHalf - (perSide - 1) * gapPx) / (double) perSide;
        double pitch = cellW + gapPx;

        if (outBounds == null && filterIdx < 0 && drawFallbackBg) {
            double halfSkewOuter = 0.5 * hOuter * skewRatio;
            for (int side = 0; side < 2; side++) {
                float bxL, bxR;
                if (side == 0) {
                    bxR = (float) ((xStrip + halfSkewMax) - endGapPx);
                    bxL = (float) (bxR - endBarW);
                    reuseQuadPts[0] = (float) (bxL + halfSkewOuter); reuseQuadPts[1] = (float) (cy - hOuter * 0.5);
                    reuseQuadPts[2] = (float) (bxR + halfSkewOuter); reuseQuadPts[3] = (float) (cy - hOuter * 0.5);
                    reuseQuadPts[4] = (float) (bxR - halfSkewOuter); reuseQuadPts[5] = (float) (cy + hOuter * 0.5);
                    reuseQuadPts[6] = (float) (bxL - halfSkewOuter); reuseQuadPts[7] = (float) (cy + hOuter * 0.5);
                } else {
                    bxL = (float) (((xStrip + wStrip) - halfSkewMax) + endGapPx);
                    bxR = (float) (bxL + endBarW);
                    reuseQuadPts[0] = (float) (bxL - halfSkewOuter); reuseQuadPts[1] = (float) (cy - hOuter * 0.5);
                    reuseQuadPts[2] = (float) (bxR - halfSkewOuter); reuseQuadPts[3] = (float) (cy - hOuter * 0.5);
                    reuseQuadPts[4] = (float) (bxR + halfSkewOuter); reuseQuadPts[5] = (float) (cy + hOuter * 0.5);
                    reuseQuadPts[6] = (float) (bxL + halfSkewOuter); reuseQuadPts[7] = (float) (cy + hOuter * 0.5);
                }
                shiftQuadCoords(reuseQuadPts, xShift, yShift);
                fillAndStrokeQuad(g, reuseQuadPts, 0xFFB8BEC9, 0, 0.0f);
            }
        }

        for (int side = 0; side < 2; side++) {
            if (filterSide >= 0 && side != filterSide) continue;
            for (int idx = 0; idx < perSide; idx++) {
                if (filterIdx >= 0 && idx != filterIdx) continue;
                boolean isCenterApex = (idx == perSide - 1);
                boolean isLit = (idx < litCount) && (!allRedFlash || flashOn);
                if (outBounds == null && !isLit && !drawFallbackBg && !(drawFallbackApex && isCenterApex)) continue;

                double t = (perSide <= 1) ? 1.0 : idx / (double) (perSide - 1);
                double bh = hOuter + t * (hCenter - hOuter);
                double halfSkew = 0.5 * bh * skewRatio;
                float xL, xR;
                if (side == 0) {
                    xL = (float) (xStrip + halfSkewMax + idx * pitch);
                    xR = (float) (xL + cellW);
                    reuseQuadPts[0] = (float) (xL + halfSkew); reuseQuadPts[1] = (float) (cy - bh * 0.5);
                    reuseQuadPts[2] = (float) (xR + halfSkew); reuseQuadPts[3] = (float) (cy - bh * 0.5);
                    reuseQuadPts[4] = (float) (xR - halfSkew); reuseQuadPts[5] = (float) (cy + bh * 0.5);
                    reuseQuadPts[6] = (float) (xL - halfSkew); reuseQuadPts[7] = (float) (cy + bh * 0.5);
                } else {
                    xR = (float) ((xStrip + wStrip) - halfSkewMax - idx * pitch);
                    xL = (float) (xR - cellW);
                    reuseQuadPts[0] = (float) (xL - halfSkew); reuseQuadPts[1] = (float) (cy - bh * 0.5);
                    reuseQuadPts[2] = (float) (xR - halfSkew); reuseQuadPts[3] = (float) (cy - bh * 0.5);
                    reuseQuadPts[4] = (float) (xR + halfSkew); reuseQuadPts[5] = (float) (cy + bh * 0.5);
                    reuseQuadPts[6] = (float) (xL + halfSkew); reuseQuadPts[7] = (float) (cy + bh * 0.5);
                }
                if (outBounds != null) {
                    recordQuadXBounds(reuseQuadPts, outBounds);
                    return;
                }
                shiftQuadCoords(reuseQuadPts, xShift, yShift);

                if (isLit) {
                    int col = allRedFlash ? 0xFFFF2822 : shiftBandColor(perSide, idx);
                    if (!allRedFlash && idx == litCount - 1 && activeStripLeadAlpha < 0.99f) {
                        col = applyColorAlpha(col, activeStripLeadAlpha);
                    }
                    if (allRedFlash) {
                        fillAndStrokeQuad(g, reuseQuadPts, col, (col & 0x00FFFFFF) | 0x55000000, 3.5f);
                    } else {
                        fillQuad(g, reuseQuadPts, col);
                    }
                } else if (drawFallbackBg) {
                    fillAndStrokeQuad(g, reuseQuadPts, 0xFF161920, isCenterApex ? 0 : 0xFF232833, 0.9f);
                }
                if (drawFallbackApex && isCenterApex) {
                    strokeQuad(g, reuseQuadPts, 0xFFC0C6D2, 1.8f);
                }
            }
        }
    }

    private void drawClassicF1StripCore(Graphics2D g, int x, int cy, int w, int perSide, int innerPad, int centerGap, int ledR,
                                        int litCount, boolean leftToRight, boolean allRedFlash, boolean flashOn, boolean drawFallbackBg,
                                        int filterSide, int filterIdx, float xShift, float yShift, int[] outBounds) {
        if (outBounds == null && filterIdx < 0 && drawFallbackBg) {
            drawBox(g, Math.round(x - xShift), Math.round(cy - 14 - yShift), w, 28, 0xFF0B0D12, 0xFF222630, 1.2f);
        }
        int coreR = (ledR >= 9) ? (ledR - 1) : Math.max(4, ledR - 1);
        int glowR = ledR + 1;
        int sheenR = Math.max(2, coreR / 3);
        int totalSteps = perSide * 2;

        if (leftToRight) {
            double span = w - innerPad * 2.0;
            double slotPitch = span / (double) totalSteps;
            double gap = Math.max(2.0, slotPitch * 0.22);
            double cellW = slotPitch - gap;
            for (int stepIdx = 0; stepIdx < totalSteps; stepIdx++) {
                if (filterIdx >= 0 && stepIdx != filterIdx) continue;
                boolean isLit = (stepIdx < litCount) && (!allRedFlash || flashOn);
                if (outBounds == null && !isLit && !drawFallbackBg) continue;
                int cx = (int) Math.round(x + innerPad + stepIdx * slotPitch + cellW * 0.5);
                if (outBounds != null) {
                    outBounds[0] = cx - glowR - 2;
                    outBounds[1] = cx + glowR + 2;
                    return;
                }
                int drawCx = Math.round(cx - xShift);
                int drawCy = Math.round(cy - yShift);
                if (isLit) {
                    int col = allRedFlash ? 0xFFFF2822 : shiftBandColorLtr(totalSteps, stepIdx);
                    if (!allRedFlash && stepIdx == litCount - 1 && activeStripLeadAlpha < 0.99f) {
                        col = applyColorAlpha(col, activeStripLeadAlpha);
                    }
                    int gCol = (col & 0x00FFFFFF) | ((Math.max(12, Math.min(72, Math.round(72.0f * (allRedFlash ? 1.0f : activeStripLeadAlpha)))) & 0xFF) << 24);
                    drawFilledCircle(g, drawCx, drawCy, glowR, gCol);
                    drawFilledCircle(g, drawCx, drawCy, coreR, col);
                    drawFilledCircle(g, drawCx - 2, drawCy - 2, sheenR, 0x88FFFFFF);
                } else if (drawFallbackBg) {
                    drawCircleGaugeFrame(g, drawCx, drawCy, ledR, 0xFF1C2028, 0xFF2A303C, 1.0f);
                }
            }
            return;
        }

        double halfW = (w - innerPad * 2 - centerGap) / 2.0;
        double slotPitch = halfW / (double) perSide;
        double gap = Math.max(2.0, slotPitch * 0.22);
        double cellW = slotPitch - gap;

        for (int side = 0; side < 2; side++) {
            if (filterSide >= 0 && side != filterSide) continue;
            for (int idx = 0; idx < perSide; idx++) {
                if (filterIdx >= 0 && idx != filterIdx) continue;
                boolean isLit = (idx < litCount) && (!allRedFlash || flashOn);
                if (outBounds == null && !isLit && !drawFallbackBg) continue;
                int cx = (side == 0)
                        ? (int) Math.round(x + innerPad + idx * slotPitch + cellW * 0.5)
                        : (int) Math.round((x + w) - innerPad - idx * slotPitch - cellW * 0.5);
                if (outBounds != null) {
                    outBounds[0] = cx - glowR - 2;
                    outBounds[1] = cx + glowR + 2;
                    return;
                }
                int drawCx = Math.round(cx - xShift);
                int drawCy = Math.round(cy - yShift);
                if (isLit) {
                    int col = allRedFlash ? 0xFFFF2822 : shiftBandColor(perSide, idx);
                    if (!allRedFlash && idx == litCount - 1 && activeStripLeadAlpha < 0.99f) {
                        col = applyColorAlpha(col, activeStripLeadAlpha);
                    }
                    int gCol = (col & 0x00FFFFFF) | ((Math.max(12, Math.min(72, Math.round(72.0f * (allRedFlash ? 1.0f : activeStripLeadAlpha)))) & 0xFF) << 24);
                    drawFilledCircle(g, drawCx, drawCy, glowR, gCol);
                    drawFilledCircle(g, drawCx, drawCy, coreR, col);
                    drawFilledCircle(g, drawCx - 2, drawCy - 2, sheenR, 0x88FFFFFF);
                } else if (drawFallbackBg) {
                    drawCircleGaugeFrame(g, drawCx, drawCy, ledR, 0xFF1C2028, 0xFF2A303C, 1.0f);
                }
            }
        }
    }

    private void fillQuad(Graphics2D g, float[] pts, int fillColor) {
        if (fillColor == 0) return;
        Path p = polyPath(8, 16);
        p.appendPolygon(pts, true);
        g.setFill(fillPaint(fillColor));
        g.fillPath(p);
    }

    private void fillAndStrokeQuad(Graphics2D g, float[] pts, int fillColor, int strokeColor, float strokeW) {
        Path p = polyPath(8, 16);
        p.appendPolygon(pts, true);
        if (strokeColor != 0 && strokeW > 0.0f) {
            g.setStroke(strokePaint(strokeColor));
            g.setStrokeWidth(strokeW);
            g.strokePath(p);
        }
        if (fillColor != 0) {
            g.setFill(fillPaint(fillColor));
            g.fillPath(p);
        }
    }

    private void strokeQuad(Graphics2D g, float[] pts, int strokeColor, float strokeW) {
        Path p = polyPath(8, 16);
        p.appendPolygon(pts, true);
        g.setStroke(strokePaint(strokeColor));
        g.setStrokeWidth(strokeW);
        g.strokePath(p);
    }

    private void drawBorderFrame(Graphics2D g, int t, int color) {
        int x0 = BORDER_INSET;
        int y0 = BORDER_INSET;
        int bw = W - (BORDER_INSET * 2);
        int bh = H - (BORDER_INSET * 2);
        fillRect(g, x0, y0, bw, t, color);
        fillRect(g, x0, y0 + bh - t, bw, t, color);
        fillRect(g, x0, y0, t, bh, color);
        fillRect(g, x0 + bw - t, y0, t, bh, color);
    }

    private void drawCurve(Graphics2D g, int[] rpms, double[] vals, double maxY, int color) {
        drawCurveInRect(g, rpms, vals, maxY, color, 58.0f, 436.0f, 338.0f, 246.0f);
    }

    public static final class DynoAxisScale {
        public int pwrMin;
        public int pwrMax;
        public int pwrStep;
        public int tqMin;
        public int tqMax;
        public int tqStep;
        public int intervals;
        public boolean shared;
    }

    private static void scanCurveRange(int[] rpms, double[] vals, double mult, double[] out, int offset) {
        if (rpms == null || vals == null) return;
        int n = Math.min(rpms.length, vals.length);
        for (int i = 0; i < n; i++) {
            if (rpms[i] < 2500) continue;
            double v = vals[i] * mult;
            if (Double.isNaN(v) || Double.isInfinite(v) || v <= 0.0 || v > 50000.0) continue;
            if (v < out[offset]) out[offset] = v;
            if (v > out[offset + 1]) out[offset + 1] = v;
        }
    }

    private static double sanitizeDynoAxisVal(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v) || v < 0.0) return 0.0;
        if (v > 50000.0) return 50000.0;
        return v;
    }

    public static DynoAxisScale computeDynoAxisScale(double minPwr, double maxPwr, double minTq, double maxTq,
                                                     boolean sharedUnits, boolean isKw, boolean isNm, boolean hasData) {
        return computeDynoAxisScale(minPwr, maxPwr, minTq, maxTq, sharedUnits, isKw, isNm, hasData, null);
    }

    public static DynoAxisScale computeDynoAxisScale(double minPwr, double maxPwr, double minTq, double maxTq,
                                                     boolean sharedUnits, boolean isKw, boolean isNm, boolean hasData,
                                                     DynoAxisScale out) {
        DynoAxisScale sc = (out != null) ? out : new DynoAxisScale();
        if (!hasData) {
            if (sharedUnits) {
                sc.pwrMin = 0; sc.pwrMax = 600; sc.pwrStep = 100;
                sc.tqMin = 0; sc.tqMax = 600; sc.tqStep = 100;
                sc.intervals = 6; sc.shared = true;
            } else {
                sc.pwrMin = 0; sc.pwrMax = isKw ? 500 : 600; sc.pwrStep = 100;
                sc.tqMin = 0; sc.tqMax = isNm ? 1000 : 600; sc.tqStep = isNm ? 200 : 100;
                sc.intervals = isKw && isNm ? 5 : 6;
                if (!isKw && isNm) {
                    sc.pwrMax = 600; sc.pwrStep = 100;
                    sc.tqMax = 1200; sc.tqStep = 200;
                    sc.intervals = 6;
                } else if (isKw && !isNm) {
                    sc.pwrMax = 500; sc.pwrStep = 100;
                    sc.tqMax = 500; sc.tqStep = 100;
                    sc.intervals = 5;
                }
                sc.shared = false;
            }
            return sc;
        }
        minPwr = sanitizeDynoAxisVal(minPwr);
        maxPwr = sanitizeDynoAxisVal(maxPwr);
        minTq = sanitizeDynoAxisVal(minTq);
        maxTq = sanitizeDynoAxisVal(maxTq);
        if (maxPwr < minPwr) maxPwr = minPwr;
        if (maxTq < minTq) maxTq = minTq;
        if (sharedUnits) {
            double lo = Math.min(minPwr, minTq);
            double hi = Math.max(maxPwr, maxTq);
            int minY = Math.max(0, ((int) Math.floor(lo / 100.0)) * 100);
            int maxY = ((int) Math.ceil(hi / 100.0)) * 100;
            if (maxY <= minY) maxY = minY + 100;
            int span = maxY - minY;
            int step = (span <= 200) ? 50 : ((span <= 700) ? 100 : 200);
            if (step == 200 && (span % 200) != 0) {
                maxY += 100;
                span = maxY - minY;
            }
            int intervals = span / step;
            while (intervals > 7) {
                step *= 2;
                int rem = (maxY - minY) % step;
                if (rem != 0) maxY += (step - rem);
                intervals = (maxY - minY) / step;
            }
            sc.pwrMin = minY; sc.pwrMax = maxY; sc.pwrStep = step;
            sc.tqMin = minY; sc.tqMax = maxY; sc.tqStep = step;
            sc.intervals = intervals;
            sc.shared = true;
            return sc;
        }
        int pMin = Math.max(0, ((int) Math.floor(minPwr / 100.0)) * 100);
        int pMax = ((int) Math.ceil(maxPwr / 100.0)) * 100;
        if (pMax <= pMin) pMax = pMin + 100;
        int pSpan = pMax - pMin;
        int pStep = (pSpan <= 200) ? 50 : ((pSpan <= 700) ? 100 : 200);
        if (pStep == 200 && (pSpan % 200) != 0) pMax += 100;
        int pN = (pMax - pMin) / pStep;
        while (pN > 7) {
            pStep *= 2;
            int rem = (pMax - pMin) % pStep;
            if (rem != 0) pMax += (pStep - rem);
            pN = (pMax - pMin) / pStep;
        }

        int tMin = Math.max(0, ((int) Math.floor(minTq / 100.0)) * 100);
        int tMax = ((int) Math.ceil(maxTq / 100.0)) * 100;
        if (tMax <= tMin) tMax = tMin + 100;
        int tSpan = tMax - tMin;
        int tStep = (tSpan <= 200) ? 50 : ((tSpan <= 700) ? 100 : 200);
        if (tStep == 200 && (tSpan % 200) != 0) tMax += 100;
        int tN = (tMax - tMin) / tStep;
        while (tN > 7) {
            tStep *= 2;
            int rem = (tMax - tMin) % tStep;
            if (rem != 0) tMax += (tStep - rem);
            tN = (tMax - tMin) / tStep;
        }

        int n = Math.max(2, Math.max(pN, tN));
        pMax = pMin + n * pStep;
        tMax = tMin + n * tStep;
        sc.pwrMin = pMin; sc.pwrMax = pMax; sc.pwrStep = pStep;
        sc.tqMin = tMin; sc.tqMax = tMax; sc.tqStep = tStep;
        sc.intervals = n;
        sc.shared = false;
        return sc;
    }

    private void drawCurveInRect(Graphics2D g, int[] rpms, double[] vals, double maxY, int color,
                                 float xStart, float xSpan, float yBase, float ySpan) {
        drawCurveInRect(g, rpms, vals, 0.0, maxY, color, xStart, xSpan, yBase, ySpan, 1.0);
    }

    private void drawCurveInRect(Graphics2D g, int[] rpms, double[] vals, double minY, double maxY, int color,
                                 float xStart, float xSpan, float yBase, float ySpan, double scale) {
        if (rpms == null || rpms.length < 2) return;
        int firstIdx = -1;
        for (int i = 0; i < rpms.length; i++) {
            if (rpms[i] >= 2500) { firstIdx = i; break; }
        }
        if (firstIdx < 0) return;
        int drawCount = rpms.length - firstIdx;
        if (drawCount < 2) return;
        double spanY = Math.max(1.0, maxY - minY);
        Path p = polyPath(drawCount + 16, drawCount * 2 + 32);
        float[] pts = (drawCount <= 64) ? reuseCurvePtsCache[drawCount] : null;
        if (pts == null) {
            pts = new float[drawCount * 2];
            if (drawCount <= 64) reuseCurvePtsCache[drawCount] = pts;
        }
        for (int i = 0; i < drawCount; i++) {
            int k = firstIdx + i;
            pts[i * 2] = xStart + (float) ((Math.max(2500, Math.min(7500, rpms[k])) - 2500) * xSpan / 5000.0);
            pts[i * 2 + 1] = yBase - (float) (Math.min(1.0, Math.max(0.0, ((vals[k] * scale) - minY) / spanY)) * ySpan);
        }
        p.appendPolygon(pts, false);
        g.setStroke(strokePaint(color));
        g.setStrokeWidth(2.4f);
        g.strokePath(p);
    }

    private Path polyPath(int cmdCap, int coordCap) {
        if (reusePolyPath == null) reusePolyPath = new Path(cmdCap, coordCap);
        else reusePolyPath.clear();
        return reusePolyPath;
    }

    private Path rectPath() {
        if (reuseRectPath == null) reuseRectPath = new Path(8, 16);
        else reuseRectPath.clear();
        return reuseRectPath;
    }

    private Path linePath() {
        if (reuseLinePath == null) reuseLinePath = new Path(4, 8);
        else reuseLinePath.clear();
        return reuseLinePath;
    }

    private void drawArcSegments(Graphics2D g, int cx, int cy, float r, double startRad, double sweepRad, int segs, int color, float width) {
        if (segs < 1) return;
        int clamped = segs > 60 ? 60 : segs;
        Path p = polyPath(64, 160);
        float[] buf = reuseArcCache[clamped];
        if (buf == null) {
            buf = new float[(clamped + 1) * 2];
            reuseArcCache[clamped] = buf;
        }
        double lutScale = ARC_LUT_N / (2.0 * Math.PI);
        for (int i = 0; i <= clamped; i++) {
            double a = startRad + (sweepRad * i / clamped);
            int lutIdx = ((int) Math.round(a * lutScale)) & (ARC_LUT_N - 1);
            buf[i * 2] = cx + ARC_COS_LUT[lutIdx] * r;
            buf[i * 2 + 1] = cy + ARC_SIN_LUT[lutIdx] * r;
        }
        p.appendPolygon(buf, false);
        g.setStroke(strokePaint(color));
        g.setStrokeWidth(Math.max(1.0f, width));
        g.strokePath(p);
    }

    private void drawCircleRingFloat(Graphics2D g, int cx, int cy, float r, int strokeColor, float strokeW) {
        Path p = polyPath(64, 160);
        for (int i = 0; i < 48; i++) {
            reuseCirclePts[i * 2] = cx + UNIT_COS_48[i] * r;
            reuseCirclePts[i * 2 + 1] = cy + UNIT_SIN_48[i] * r;
        }
        p.appendPolygon(reuseCirclePts, true);
        g.setStroke(strokePaint(strokeColor));
        g.setStrokeWidth(strokeW);
        g.strokePath(p);
    }

    /**
     * Renders a physical 5-band Option A Polished Audi RS Mirror Chrome bevel ring using precomputed
     * 72-segment directional SolidPaint passes (100% staticBmp cached, 0 ms per-frame cost, OTA safe).
     */
    private void drawChromeBevelRing(Graphics2D g, int cx, int cy, float rMid, float thickness) {
        chromeDrawCountForTest++;
        int prevCap = 5889;
        try { prevCap = g.getStrokeCapStyle(); } catch (Throwable ignored) {}
        try {
            try { g.setStrokeCapStyle(5888); } catch (Throwable ignored) {}
            drawCircleRingFloat(g, cx, cy, rMid + thickness * 0.5f + 0.55f, 0xFF090B0E, 1.2f);
            drawCircleRingFloat(g, cx, cy, rMid - thickness * 0.5f - 0.50f, 0xFF080A0E, 1.1f);
            float rOuterSlope = rMid + thickness * 0.28f;
            float rCrown = rMid;
            float rInnerSlope = rMid - thickness * 0.28f;
            float wOuterSlope = thickness * 0.36f;
            float wCrown = thickness * 0.44f;
            float wInnerSlope = thickness * 0.36f;
            for (int i = 0; i < CHROME_SEGS; i++) {
                float c0 = CHROME_COS0[i];
                float s0 = CHROME_SIN0[i];
                float c1 = CHROME_COS1[i];
                float s1 = CHROME_SIN1[i];
                drawLine(g, cx + c0 * rOuterSlope, cy + s0 * rOuterSlope, cx + c1 * rOuterSlope, cy + s1 * rOuterSlope, CHROME_COL_OUTER[i], wOuterSlope);
                drawLine(g, cx + c0 * rInnerSlope, cy + s0 * rInnerSlope, cx + c1 * rInnerSlope, cy + s1 * rInnerSlope, CHROME_COL_INNER[i], wInnerSlope);
                drawLine(g, cx + c0 * rCrown, cy + s0 * rCrown, cx + c1 * rCrown, cy + s1 * rCrown, CHROME_COL_CROWN[i], wCrown);
            }
        } finally {
            try { g.setStrokeCapStyle(prevCap); } catch (Throwable ignored) {}
        }
    }

    private void drawCircleGaugeFrame(Graphics2D g, int cx, int cy, int r, int fillColor, int strokeColor, float strokeW) {
        if (r <= 16) {
            Path p = polyPath(20, 48);
            for (int i = 0; i < 16; i++) {
                reuseSmallCirclePts[i * 2] = cx + UNIT_COS_16[i] * r;
                reuseSmallCirclePts[i * 2 + 1] = cy + UNIT_SIN_16[i] * r;
            }
            p.appendPolygon(reuseSmallCirclePts, true);
            if (fillColor != 0) {
                g.setFill(fillPaint(fillColor));
                g.fillPath(p);
            }
            if (strokeColor != 0 && strokeW > 0.0f) {
                g.setStroke(strokePaint(strokeColor));
                g.setStrokeWidth(strokeW);
                g.strokePath(p);
            }
            return;
        }
        Path p = polyPath(64, 160);
        for (int i = 0; i < 48; i++) {
            reuseCirclePts[i * 2] = cx + UNIT_COS_48[i] * r;
            reuseCirclePts[i * 2 + 1] = cy + UNIT_SIN_48[i] * r;
        }
        p.appendPolygon(reuseCirclePts, true);
        if (fillColor != 0) {
            g.setFill(fillPaint(fillColor));
            g.fillPath(p);
        }
        if (strokeColor != 0 && strokeW > 0.0f) {
            g.setStroke(strokePaint(strokeColor));
            g.setStrokeWidth(strokeW);
            g.strokePath(p);
        }
    }

    private void drawAirThermometerIcon(Graphics2D g, int x, int y) {
        int col = 0xFF7D828B;
        drawLine(g, x + 2, y + 3, x + 6, y + 3, col, 1.3f);
        drawLine(g, x + 1, y + 7, x + 5, y + 7, col, 1.3f);
        drawLine(g, x + 3, y + 11, x + 6, y + 11, col, 1.3f);
        drawLine(g, x + 9, y + 2, x + 9, y + 11, col, 1.8f);
        drawFilledCircle(g, x + 9, y + 13, 3, col);
        drawLine(g, x + 11, y + 4, x + 13, y + 4, col, 1.1f);
        drawLine(g, x + 11, y + 7, x + 13, y + 7, col, 1.1f);
        drawLine(g, x + 11, y + 10, x + 13, y + 10, col, 1.1f);
    }

    private void drawCornEthanolIcon(Graphics2D g, int x, int y) {
        // Golden corn kernel body + silver-green husk leaves matching status bar palette
        drawFilledCircle(g, x + 6, y + 5, 3, 0xFFD4A73A);
        drawFilledCircle(g, x + 6, y + 9, 3, 0xFFC8992D);
        drawLine(g, x + 3, y + 7, x + 9, y + 7, 0xFF7D828B, 1.1f);
        drawLine(g, x + 6, y + 2, x + 6, y + 12, 0xFF7D828B, 1.1f);
        drawLine(g, x + 2, y + 10, x + 5, y + 16, 0xFF7D828B, 1.6f);
        drawLine(g, x + 10, y + 10, x + 7, y + 16, 0xFF7D828B, 1.6f);
    }

    private void drawGearThermometerIcon(Graphics2D g, int x, int y, int col) {
        int gx = x + 6;
        int gy = y + 9;
        drawCircleGaugeFrame(g, gx, gy, 4, 0, col, 1.6f);
        for (int i = 0; i < 6; i++) {
            double a = (i * Math.PI) / 3.0;
            drawLine(g, gx + (float) (Math.cos(a) * 4.2), gy + (float) (Math.sin(a) * 4.2),
                    gx + (float) (Math.cos(a) * 6.5), gy + (float) (Math.sin(a) * 6.5), col, 1.6f);
        }
        drawLine(g, x + 15, y + 2, x + 15, y + 11, col, 1.8f);
        drawFilledCircle(g, x + 15, y + 13, 3, col);
    }

    /**
     * Resolves monotonic clock time when Audi MMI SysApp clock reports minute-quantized timestamps.
     * Keeps prevSyncMs anchored as long as polledDateMs is unchanged for < 59s so seconds advance
     * smoothly instead of resetting back to :00..:04 on every 5s poll.
     * Returns [newDateMs, newSyncMs, resolvedEpochMs].
     */
    public static long[] resolvePolledClockAnchor(long prevDateMs, long prevSyncMs, long polledDateMs, long nowMs) {
        if (prevDateMs == polledDateMs && prevSyncMs > 0L && nowMs >= prevSyncMs && (nowMs - prevSyncMs) < 70000L) {
            long elapsed = Math.min(59000L, nowMs - prevSyncMs);
            return new long[] { prevDateMs, prevSyncMs, prevDateMs + elapsed };
        }
        return new long[] { polledDateMs, nowMs, polledDateMs };
    }

    public static Calendar readMmiClock() {
        Calendar cal = Calendar.getInstance();
        String clockDiagMsg = null;
        synchronized (CLOCK_LOCK) {
            long now = System.currentTimeMillis();
            if (clockInitDone && lastClockPollMs > 0L && (now - lastClockPollMs) < 5000L && now >= lastClockPollMs
                    && lastClockDateMs > 0L && lastClockSyncMs > 0L) {
                long elapsed = Math.min(59000L, Math.max(0L, now - lastClockSyncMs));
                cal.setTime(new java.util.Date(lastClockDateMs + elapsed));
                return cal;
            }
            try {
                if (!clockInitDone) {
                    clockInitDone = true;
                    Class sysCls = Class.forName("de.audi.atip.sysapp.SysApp");
                    Object sys = null;
                    try { sys = sysCls.getMethod("getInstance", new Class[0]).invoke(null, new Object[0]); } catch (Throwable ignored) {}
                    if (sys != null) {
                        try {
                            Object clk = sysCls.getMethod("getClock", new Class[0]).invoke(sys, new Object[0]);
                            if (clk != null) {
                                try { cachedClockMetric = clk.getClass().getMethod("getMetric", new Class[0]).invoke(clk, new Object[0]); }
                                catch (Throwable ignored) {
                                    try { cachedClockMetric = clk.getClass().getMethod("getValue", new Class[0]).invoke(clk, new Object[0]); } catch (Throwable ignored2) {}
                                }
                                if (cachedClockMetric != null) {
                                    cachedGetDateMethod = cachedClockMetric.getClass().getMethod("getDate", new Class[0]);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                    if (cachedGetDateMethod == null) {
                        try { cachedGetCurTimeMethod = sysCls.getMethod("getCurrentTime", new Class[0]); } catch (Throwable ignored) {}
                    }
                }
                if (cachedClockMetric != null && cachedGetDateMethod != null) {
                    Object dt = cachedGetDateMethod.invoke(cachedClockMetric, new Object[0]);
                    if (dt instanceof java.util.Date) {
                        long dtMs = ((java.util.Date) dt).getTime();
                        long[] r = resolvePolledClockAnchor(lastClockDateMs, lastClockSyncMs, dtMs, now);
                        lastClockDateMs = r[0];
                        lastClockSyncMs = r[1];
                        lastClockPollMs = now;
                        cal.setTime(new java.util.Date(r[2]));
                        if (!clockSourceLogged) {
                            clockSourceLogged = true;
                            clockDiagMsg = "CLOCK SysApp.getClock=" + cal.getTime();
                        }
                    }
                } else if (cachedGetCurTimeMethod != null) {
                    Object ts = cachedGetCurTimeMethod.invoke(null, new Object[0]);
                    if (ts instanceof Long) {
                        long v = ((Long) ts).longValue();
                        if (v > 946684800000L) {
                            long[] r = resolvePolledClockAnchor(lastClockDateMs, lastClockSyncMs, v, now);
                            lastClockDateMs = r[0];
                            lastClockSyncMs = r[1];
                            lastClockPollMs = now;
                            cal.setTime(new java.util.Date(r[2]));
                            if (!clockSourceLogged) {
                                clockSourceLogged = true;
                                clockDiagMsg = "CLOCK SysApp.getCurrentTime(ms)=" + v;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (clockDiagMsg != null) diag(clockDiagMsg);
        return cal;
    }

    private void drawFilledCircle(Graphics2D g, int cx, int cy, int r, int fillColor) {
        drawCircleGaugeFrame(g, cx, cy, r, fillColor, 0, 0.0f);
    }

    private SolidPaint fillPaint(int color) {
        if (reuseFillPaint == null) reuseFillPaint = new SolidPaint(color);
        else reuseFillPaint.setColor(color);
        return reuseFillPaint;
    }

    private SolidPaint strokePaint(int color) {
        if (reuseStrokePaint == null) reuseStrokePaint = new SolidPaint(color);
        else reuseStrokePaint.setColor(color);
        return reuseStrokePaint;
    }

    private void fillRect(Graphics2D g, float x, float y, float w, float h, int color) {
        Path p = rectPath();
        p.appendRectangle(x, y, w, h);
        g.setFill(fillPaint(color));
        g.fillPath(p);
    }

    private void drawBox(Graphics2D g, float x, float y, float w, float h, int fillColor, int borderColor, float strokeW) {
        if (fillColor != 0) {
            fillRect(g, x, y, w, h, fillColor);
        }
        if (borderColor != 0 && strokeW > 0.0f) {
            float b = Math.max(1.0f, strokeW);
            fillRect(g, x, y, w, b, borderColor);
            fillRect(g, x, y + h - b, w, b, borderColor);
            fillRect(g, x, y, b, h, borderColor);
            fillRect(g, x + w - b, y, b, h, borderColor);
        }
    }

    private void drawLine(Graphics2D g, float x1, float y1, float x2, float y2, int color, float width) {
        Path p = linePath();
        p.appendLine(x1, y1, x2, y2);
        g.setStroke(strokePaint(color));
        g.setStrokeWidth(Math.max(0.75f, width));
        g.strokePath(p);
    }

    private void resetAllTexts() {
        if (textPool == null) return;
        for (int i = 0; i < textPool.length; i++) {
            if (textPool[i] != null && (textCacheVis == null || textCacheVis[i])) {
                textPool[i].setOpacity(0.0f);
            }
            if (textCacheVis != null) textCacheVis[i] = false;
        }
        textUsed = 0;
        staticTextUsed = 0;
        lastDynTextEnd = 0;
    }

    private void hideUnusedDynTexts() {
        if (textPool == null) return;
        for (int i = textUsed; i < lastDynTextEnd && i < textPool.length; i++) {
            if (textPool[i] != null && (textCacheVis == null || textCacheVis[i])) {
                textPool[i].setOpacity(0.0f);
            }
            if (textCacheVis != null) textCacheVis[i] = false;
        }
        lastDynTextEnd = textUsed;
    }

    private int baselineY(int yTop, Font font) {
        if (font == fontLg) return yTop + 28;
        if (font == fontMd) return yTop + 21;
        if (font == fontSm) return yTop + 18;
        if (font == fontSub) return yTop + 12;
        return yTop + 15;
    }

    private void applyCachedText(int slot, int x, int by, String str, Font font, int color, int alignMode) {
        TextElement te = textPool[slot];
        if (te == null) return;
        boolean fontChanged = (textCacheFont == null || textCacheFont[slot] != font);
        if (fontChanged) {
            if (font != null) te.setFont(font);
            if (textCacheFont != null) textCacheFont[slot] = font;
            if (textCacheStr != null) textCacheStr[slot] = null; // force width recalc on font change
            if (textCacheWidth != null) textCacheWidth[slot] = -1;
        }
        if (textCacheColor == null || textCacheColor[slot] != color) {
            te.setColor(color);
            if (textCacheColor != null) textCacheColor[slot] = color;
        }
        boolean strChanged = (textCacheStr == null || !str.equals(textCacheStr[slot]));
        if (strChanged) {
            te.setString(str);
            if (textCacheStr != null) textCacheStr[slot] = str;
            if (textCacheWidth != null) textCacheWidth[slot] = -1;
        }
        int px = x;
        if (alignMode != 0) {
            int w = getCachedTextWidth(slot, 0);
            px = (alignMode == 1) ? (x - (w / 2)) : (x - w);
        }
        if (strChanged || fontChanged || textCacheX == null || textCacheX[slot] != px || textCacheY[slot] != by) {
            te.setPosition(px, by);
            if (textCacheX != null) textCacheX[slot] = px;
            if (textCacheY != null) textCacheY[slot] = by;
        }
        if (textCacheVis == null || !textCacheVis[slot]) {
            te.setOpacity(1.0f);
            if (textCacheVis != null) textCacheVis[slot] = true;
        }
    }

    private int getCachedTextWidth(int slot, int fallback) {
        if (textPool == null || slot < 0 || slot >= textPool.length || textPool[slot] == null) return fallback;
        int w = (textCacheWidth != null) ? textCacheWidth[slot] : -1;
        if (w < 0) {
            w = textPool[slot].getWidth();
            if (textCacheWidth != null && w >= 0) textCacheWidth[slot] = w;
        }
        return (w > 0) ? w : fallback;
    }

    private void refreshCachedClock(long nowMs) {
        if (cachedClockMinute >= 0 && nowMs >= cachedClockCheckMs && (nowMs - cachedClockCheckMs) < 1000L) return;
        cachedClockCheckMs = nowMs;
        Calendar cal = readMmiClock();
        int hh = cal.get(Calendar.HOUR);
        if (hh == 0) hh = 12;
        int mm = cal.get(Calendar.MINUTE);
        String ampm = cal.get(Calendar.AM_PM) == Calendar.PM ? "PM" : "AM";
        cachedClockMinute = mm;
        cachedClockStr = hh + ":" + (mm < 10 ? "0" : "") + mm + " " + ampm;
    }

    private void addText(int x, int y, String str, Font font, int color) {
        if (textPool == null || textUsed >= textPool.length || str == null) return;
        applyCachedText(textUsed++, x, baselineY(y, font), str, font, color, 0);
    }

    private void drawCornerTabText(int q, String str, Font font, int color, boolean rightAlign) {
        if (textPool == null || textUsed >= textPool.length || str == null) return;
        int x = cachedCornerTextX[q];
        int by = baselineY(cachedCornerTextY[q], font);
        applyCachedText(textUsed++, x, by, str, font, color, rightAlign ? 2 : 0);
    }

    private void addCenteredText(int cx, int y, String str, Font font, int color) {
        if (textPool == null || textUsed >= textPool.length || str == null) return;
        applyCachedText(textUsed++, cx, baselineY(y, font), str, font, color, 1);
    }

    /** Snaps fractional digit after decimal point to an integer pixel boundary so ATIPFont doesn't double-hint/bold it. */
    private void addDecimalAlignedCenteredText(int cx, int y, String str, Font font, int color) {
        if (str == null) return;
        int dot = str.indexOf('.');
        if (dot <= 0 || dot >= str.length() - 1 || textPool == null || textUsed + 1 >= textPool.length) {
            addCenteredText(cx, y, str, font, color);
            return;
        }
        String left = str.substring(0, dot + 1);
        String right = str.substring(dot + 1);
        int by = baselineY(y, font);
        int s1 = textUsed++;
        int s2 = textUsed++;
        applyCachedText(s1, cx, by, left, font, color, 0);
        applyCachedText(s2, cx, by, right, font, color, 0);
        int w1 = getCachedTextWidth(s1, left.length() * 8);
        int w2 = getCachedTextWidth(s2, right.length() * 8);
        int x1 = cx - ((w1 + w2) / 2);
        int x2 = x1 + w1;
        TextElement te1 = textPool[s1];
        TextElement te2 = textPool[s2];
        if (te1 != null && (textCacheX == null || textCacheX[s1] != x1)) {
            te1.setPosition(x1, by);
            if (textCacheX != null) textCacheX[s1] = x1;
        }
        if (te2 != null && (textCacheX == null || textCacheX[s2] != x2)) {
            te2.setPosition(x2, by);
            if (textCacheX != null) textCacheX[s2] = x2;
        }
    }

    private void addDualLabelCentered(int cx, int y, String mainLbl, int mainCol, String unitLbl, int unitCol, Font font) {
        if (unitLbl == null || unitLbl.length() == 0) {
            addCenteredText(cx, y, mainLbl, font, mainCol);
            return;
        }
        if (textPool == null || textUsed + 1 >= textPool.length || mainLbl == null) return;
        int by = baselineY(y, font);
        int s1 = textUsed++;
        int s2 = textUsed++;
        applyCachedText(s1, cx, by, mainLbl, font, mainCol, 0);
        applyCachedText(s2, cx, by, unitLbl, font, unitCol, 0);
        TextElement te1 = textPool[s1];
        TextElement te2 = textPool[s2];
        int w1 = getCachedTextWidth(s1, mainLbl.length() * 10);
        int w2 = getCachedTextWidth(s2, unitLbl.length() * 8);
        int gap = 6;
        int x1 = cx - ((w1 + gap + w2) / 2);
        int x2 = x1 + w1 + gap;
        if (te1 != null && (textCacheX == null || textCacheX[s1] != x1)) {
            te1.setPosition(x1, by);
            if (textCacheX != null) textCacheX[s1] = x1;
        }
        if (te2 != null && (textCacheX == null || textCacheX[s2] != x2)) {
            te2.setPosition(x2, by);
            if (textCacheX != null) textCacheX[s2] = x2;
        }
    }

    private void addRightText(int rx, int y, String str, Font font, int color) {
        if (textPool == null || textUsed >= textPool.length || str == null) return;
        applyCachedText(textUsed++, rx, baselineY(y, font), str, font, color, 2);
    }

    public static int formatDragDisplaySpeedMph(Ds1Protocol.TelemetryFrame f, boolean usingGps) {
        if (f == null || Double.isNaN(f.speedMph) || Double.isInfinite(f.speedMph)) return -1;
        double v = f.speedMph;
        if (v < 0.0) return (v > -1.0) ? 0 : -1;
        if (usingGps) {
            double whl = !Double.isNaN(f.calWheelAvgMph) ? f.calWheelAvgMph : f.rawWheelSpeedMph;
            if (!Double.isNaN(whl) && whl < 0.3 && v < 1.0) {
                return 0;
            }
        }
        return (v < 0.5) ? 0 : (int) Math.round(v);
    }

    static String fixed(double v, int digits) {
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

    public String buildPerfSnapshotLine() {
        Runtime rt = Runtime.getRuntime();
        long freeKb = rt.freeMemory() / 1024L;
        long totKb = rt.totalMemory() / 1024L;
        String scr = safeCurrentFactoryName(terminal);
        if (scr == null) scr = "null";
        else {
            int dot = scr.lastIndexOf('.');
            if (dot >= 0) scr = scr.substring(dot + 1);
        }
        String logDir = app.getLogger().getActiveOrResolvedDirPath();
        if (logDir == null) logDir = "none";
        StringBuffer sb = new StringBuffer(192);
        long avgG2d = (renderCount > 0L) ? (totalG2dMs / renderCount) : 0L;
        long avgRep = (renderCount > 0L) ? (totalRepaintMs / renderCount) : 0L;
        sb.append("ren=").append(renderCount)
          .append(" fast=").append(fastRepaintCount)
          .append(" full=").append(fullRepaintCount)
          .append(" shiftOnly=").append(shiftOnlyRepaintCount)
          .append(" gFast=").append(gaugeFastRepaintCount)
          .append(" dFast=").append(dragFastRepaintCount)
          .append(" >33=").append(over33MsCount)
          .append(" >50=").append(over50MsCount)
          .append(" g2d=").append(lastG2dMs).append('/').append(maxG2dMs).append("(avg ").append(avgG2d).append(")ms")
          .append(" rep=").append(lastRepaintMs).append('/').append(maxRepaintMs).append("(avg ").append(avgRep).append(")ms")
          .append(" tot=").append(lastRenderMs).append('/').append(maxRenderMs).append("ms")
          .append(" tab=").append(app.getActiveTab())
          .append(" ds1=").append(app.getDs1().getState()).append('@').append(app.getDs1().getPacketsPerSec()).append("Hz")
          .append(" log=").append(logDir).append('(').append(app.getLogger().getLastWriteMs()).append('/').append(app.getLogger().getMaxWriteMs()).append("ms)")
          .append(" plates=").append(bigDialBmp != null ? '1' : '0')
          .append(miniDialBmps[0] != null ? '1' : '0')
          .append(bottomBarBmp != null ? '1' : '0')
          .append(cornerComps[0] != null ? '1' : '0')
          .append(cornerComps[1] != null ? '1' : '0')
          .append(cornerComps[2] != null ? '1' : '0')
          .append(cornerComps[3] != null ? '1' : '0')
          .append(" heap=").append(freeKb).append('/').append(totKb).append("KB")
          .append(" scr=").append(scr)
          .append(" gps=").append(app.getCarGps().getStatusText(System.currentTimeMillis()));
        return sb.toString();
    }

    public String buildTroubleshootingPerfSummary() {
        long avgG2d = (renderCount > 0L) ? (totalG2dMs / renderCount) : 0L;
        long avgRep = (renderCount > 0L) ? (totalRepaintMs / renderCount) : 0L;
        return "vis=" + visible + " cam=" + cameraSuspended
                + " ren=" + renderCount + " shiftOnly=" + shiftOnlyRepaintCount
                + " gFast=" + gaugeFastRepaintCount
                + " dFast=" + dragFastRepaintCount
                + " >33=" + over33MsCount + " >50=" + over50MsCount
                + " g2d=" + lastG2dMs + "/" + maxG2dMs + "(a" + avgG2d + ")"
                + " rep=" + lastRepaintMs + "/" + maxRepaintMs + "(a" + avgRep + ")"
                + " shift(armed=" + frameShiftArmed + ",st=" + frameShift
                + ",lit=" + frameShiftLit + ",rdy=" + shiftSpritesReady + ")";
    }

    public static synchronized String[] getPriorDiagLinesSnapshot() {
        int n = diagBootCount + diagRingCount;
        String[] out = new String[n];
        int k = 0;
        for (int i = 0; i < diagBootCount; i++) {
            out[k++] = diagBoot[i];
        }
        int start = (diagRingCount < DIAG_RING_SIZE) ? 0 : diagRingHead;
        for (int i = 0; i < diagRingCount; i++) {
            out[k++] = diagRing[(start + i) % DIAG_RING_SIZE];
        }
        return out;
    }

    public static synchronized String getDiagText() {
        long avgG2d = (renderCount > 0L) ? (totalG2dMs / renderCount) : 0L;
        long avgRep = (renderCount > 0L) ? (totalRepaintMs / renderCount) : 0L;
        StringBuffer sb = new StringBuffer();
        sb.append("PERF ").append(Ds1RuntimeHook.getPerfSummary())
          .append(" ren=").append(renderCount)
          .append(" fast/full=").append(fastRepaintCount).append('/').append(fullRepaintCount)
          .append(" shiftOnly=").append(shiftOnlyRepaintCount)
          .append(" gFast=").append(gaugeFastRepaintCount)
          .append(" dFast=").append(dragFastRepaintCount)
          .append(" >33=").append(over33MsCount)
          .append(" >50=").append(over50MsCount)
          .append(" g2d=").append(lastG2dMs).append('/').append(maxG2dMs).append("(a").append(avgG2d).append(")ms")
          .append(" rep=").append(lastRepaintMs).append('/').append(maxRepaintMs).append("(a").append(avgRep).append(")ms")
          .append(" tot=").append(lastRenderMs).append('/').append(maxRenderMs).append("ms")
          .append(" ds1=").append(lastDiagDs1State).append('@').append(lastDiagDs1Hz).append("Hz\n");
        if (diagBootCount <= 0 && diagRingCount <= 0) {
            sb.append("(no diag entries yet)\n");
            return sb.toString();
        }
        for (int i = 0; i < diagBootCount; i++) {
            if (diagBoot[i] != null) sb.append(diagBoot[i]).append('\n');
        }
        int start = (diagRingCount < DIAG_RING_SIZE) ? 0 : diagRingHead;
        for (int i = 0; i < diagRingCount; i++) {
            String entry = diagRing[(start + i) % DIAG_RING_SIZE];
            if (entry != null) {
                sb.append(entry).append('\n');
            }
        }
        return sb.toString();
    }

    public static String getLastDiagSummary() {
        return lastDiagSummary;
    }

    /** Records into pinned boot milestones + fixed 40-line RAM ring buffer (zero file/SD/flash I/O). */
    public static synchronized void diag(String msg) {
        if (msg == null) return;
        lastDiagSummary = msg.length() > 48 ? msg.substring(0, 48) : msg;
        String line = msg.length() > 160 ? msg.substring(0, 160) : msg;
        Ds1DiagLog.appendGlobalEvent(line);
        if (diagBootCount < DIAG_BOOT_PIN) {
            diagBoot[diagBootCount++] = line;
            return;
        }
        diagRing[diagRingHead] = line;
        diagRingHead = (diagRingHead + 1) % DIAG_RING_SIZE;
        if (diagRingCount < DIAG_RING_SIZE) diagRingCount++;
    }
}
