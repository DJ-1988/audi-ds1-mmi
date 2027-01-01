package com.a8d4.ds1;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;

/**
 * Persistent in-car configuration for A8 (D4) MMI 3G+ DS1 application.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1Config {
    public static final String APP_VERSION = "V6.96";
    public static final String DEFAULT_PATH = "/mnt/efs-persist/ds1gauges/ds1_a8.conf";
    private static final String CFG_COMPLETE_MARKER = "# DS1_CFG_COMPLETE=1";

    public static final String LAYOUT_LEDGER = "ledger";
    public static final String LAYOUT_INSTRUMENT = "instrument";
    public static final String LAYOUT_CENTRELINE = "centreline";
    public static final String LAYOUT_GLANCE = "glance";

    public static final String ARCH_DEFAULT = "default";
    public static final String ARCH_MIB3 = "mib3_tiles";
    public static final String ARCH_LIVE_CARDS = "live_cards";
    public static final String ARCH_OEM = "oem";

    public static final String GUARDIAN_STANDARD = "standard";
    public static final String GUARDIAN_STRICT = "strict_track";
    public static final String GUARDIAN_OFF = "off";

    public static final String THEME_AUDI_RED = "audi_red";
    public static final String THEME_ICE_BLUE = "ice_blue";
    public static final String THEME_STEALTH = "stealth";
    public static final String THEME_OEM_AMBER = "oem_amber";

    public static final String START_LAST = "last";
    public static final String START_MENU = "menu";

    public String layout = LAYOUT_LEDGER;
    public String uiArchitecture = ARCH_DEFAULT;
    public String safetyGuardian = GUARDIAN_STANDARD;
    public String themeAccent = THEME_AUDI_RED;
    public String uiMode = "custom"; // "custom" | "oem"
    public String startScreen = START_LAST; // "last" (boot auto-resume) | "menu" (stay OEM)
    public String volumeOverlayStyle = "stock"; // "custom" | "stock"

    // Units
    public String tempUnit = "F";       // F | C
    public String boostUnit = "psi";    // psi | bar
    public int maxBoostPsi = 30;        // adjustable 20..50 psi (default 30)
    public static final String DYNO_MODE_WHEEL = "wheel";
    public static final String DYNO_MODE_CRANK = "crank";
    public static final int DEFAULT_DYNO_FULL_WEIGHT_LB = 4750;
    public static final int MIN_DYNO_FULL_WEIGHT_LB = 2500;
    public static final int MAX_DYNO_FULL_WEIGHT_LB = 6500;
    public String dynoPowerMode = DYNO_MODE_WHEEL;
    public int dynoFullWeightLb = DEFAULT_DYNO_FULL_WEIGHT_LB;

    public String powerUnit = "hp";     // hp | kw
    public static final String WEIGHT_UNIT_LB = "lb";
    public static final String WEIGHT_UNIT_KG = "kg";
    public String torqueUnit = "lb-ft"; // lb-ft | Nm
    public String weightUnit = WEIGHT_UNIT_LB; // lb | kg (also selects gal vs L for fuel tank)
    public String fuelUnit = "lambda";  // lambda | afr
    public String fuelPressUnit = "metric"; // metric (bar/MPa) | psi (psi/psi) | bar (bar/bar)
    public int gaugeCount = 4;          // 4 (centered Boost + 4 large) | 5 (left Boost + 3 upper small + 2 lower large) | 6 (left Boost + 6 compact 3x2)
    public boolean postPullReportEnabled = false; // V6: Post-Pull Summary popup (default Off)
    public int postPullDurationSec = 8;           // V6.34: Adjustable Post-Pull Summary duration (3..30 s, default 8)
    public boolean oilReadyPillEnabled = false;   // V6: Light-blue Gear Oil Temp Ready pill on bottom bar (default Off)
    public int oilReadyTempF = 140;               // V6.1: Gear Oil Temp Ready threshold (100..210 F, default 140)
    public boolean autoResumeLogOnWot = true;     // V6: Auto-resume paused Graph/DS1 logging immediately on WOT (default On)

    public static final String[] GAUGE_METRICS = new String[] {
        "lambda", "knk", "hpf", "lpf", "wgd", "ign", "iat", "oil",
        "cool", "gbox", "stft", "load", "batt", "tgt", "hp", "tq", "map", "launch"
    };
    public static final String[] DEFAULT_GAUGE_SLOTS_4 = new String[] { "lambda", "knk", "hpf", "launch" };
    public static final String[] DEFAULT_GAUGE_SLOTS_5 = new String[] { "lambda", "lpf", "hpf", "launch", "knk" };
    public static final String[] DEFAULT_GAUGE_SLOTS_6 = new String[] { "lambda", "lpf", "hpf", "wgd", "knk", "launch" };
    public String[] gaugeSlots4 = new String[] { "lambda", "knk", "hpf", "launch" };
    public String[] gaugeSlots5 = new String[] { "lambda", "lpf", "hpf", "launch", "knk" };
    public String[] gaugeSlots6 = new String[] { "lambda", "lpf", "hpf", "wgd", "knk", "launch" };

    // DS1 connection
    public String ds1Host = "192.168.4.1";
    public int ds1Port = 9997;
    public String lastDs1Host = "";
    public int lastDs1Port = 0;
    public boolean autoConnect = true; // connects automatically on open; Release DS1 pauses for browser flashing
    public int reconnectDelayMs = 3000;
    public boolean wheelInvert = false;
    public boolean infoKeyShortcut = true; // V6.85: INFO hardkey opens/returns directly to Gauges tab (default On)

    // Logging
    public static final int[] LOG_MINUTE_OPTIONS = new int[] { 1, 2, 3, 5 };
    public static final String LOG_SAVE_MANUAL = "manual";
    public static final String LOG_SAVE_AUTO_WOT = "auto_wot";
    public static final String LOG_RATE_AUTO_WOT = "auto_wot";
    public static final String LOG_RATE_20 = "20";
    public static final String LOG_RATE_30 = "30";
    public static final String LOG_RATE_FULL = "full";
    public static final String[] LOG_RATE_OPTIONS = new String[] {
        LOG_RATE_AUTO_WOT, LOG_RATE_20, LOG_RATE_30, LOG_RATE_FULL
    };
    public String logDir = "/fs/sdb0/DS1_logs";
    public int logHz = 20;
    public int logMinutes = 3;
    public String logSaveMode = LOG_SAVE_MANUAL;
    public String logRateMode = LOG_RATE_AUTO_WOT;
    public boolean diagFileEnabled = false;
    public static final int[] DIAG_MAX_KB_OPTIONS = new int[] { 1024, 2048, 5120 };
    public int diagMaxKb = 2048;

    // Shift light activation mode: "auto" (runs in Manual Gbx_stGearLvr==14) | "on" (always) | "off" (disabled)
    public static final String SHIFT_MODE_AUTO = "auto";
    public static final String SHIFT_MODE_ON = "on";
    public static final String SHIFT_MODE_OFF = "off";

    // Shift light bar styles: Unitronic (2C), S-line Bevel (2E), S-line Wing (2F), Classic F1 Round LEDs (f1)
    public static final String SHIFT_STYLE_UNITRONIC = "2c";
    public static final String SHIFT_STYLE_SLINE_BEVEL = "2e";
    public static final String SHIFT_STYLE_SLINE_WING = "2f";
    public static final String SHIFT_STYLE_CLASSIC_F1 = "f1";
    public static final String[] SHIFT_STYLE_OPTIONS = new String[] {
        SHIFT_STYLE_UNITRONIC, SHIFT_STYLE_SLINE_BEVEL, SHIFT_STYLE_SLINE_WING, SHIFT_STYLE_CLASSIC_F1
    };

    // Border alert mode: "both" | "cel" | "shift"
    public static final String SHIFT_DIR_CENTER = "center";
    public static final String SHIFT_DIR_LTR = "ltr";

    public static final String SHIFT_GEAR_OFFSET_OFF = "off";
    public static final String SHIFT_GEAR_OFFSET_MILD = "mild";
    public static final String SHIFT_GEAR_OFFSET_SPORT = "sport";
    public static final String SHIFT_GEAR_OFFSET_TRACK = "track";
    public static final String[] SHIFT_GEAR_OFFSET_OPTIONS = new String[] {
        SHIFT_GEAR_OFFSET_OFF, SHIFT_GEAR_OFFSET_MILD, SHIFT_GEAR_OFFSET_SPORT, SHIFT_GEAR_OFFSET_TRACK
    };

    public String borderMode = "both";
    public boolean autoManualShiftEnabled = true;
    public boolean miniTopShiftEnabled = false;
    public boolean miniBottomShiftEnabled = false;
    public String shiftLightStyle = SHIFT_STYLE_SLINE_BEVEL;
    public String shiftLightDirection = SHIFT_DIR_CENTER;
    public String shiftGearOffset = SHIFT_GEAR_OFFSET_OFF;
    public int shiftStartRpm = 4500;
    public int shiftPointRpm = 6500;
    public static final int[] SHIFT_LEAD_MS_OPTIONS = new int[] { 0, 100, 150, 200, 250, 300, 350, 400, 450 };
    public int shiftLeadMs = 150;

    public static final String KNOCK_SRC_WORST = "worst";
    public static final String KNOCK_SRC_AVG = "avg";
    public String knockSource = KNOCK_SRC_WORST; // "worst" (Highest Cyl) | "avg" (Average)

    // Alert & CEL-flash thresholds (internal canonical: F, deg, %, bar, MPa, psi)
    public double warnOilTempF = 250.0;
    public double warnKnockDeg = 3.5;
    public double warnStftPct = 12.0;
    public double warnLpfpMinBar = 4.0;
    public double warnLpfpDevBar = 1.2;
    public double warnHpfpMinMpa = 10.0;
    public double warnOverboostPsi = 26.0;

    // Graph options (Option 7: color-matched selectable L/R axes, adjustable Knock line & WOT Lambda band)
    public static final String[] GRAPH_AXIS_OPTIONS = new String[] {
        "off", "boost", "iat", "rpm", "knock", "lambda", "lpfp", "hpfp", "wgd", "stft", "pedal"
    };
    public String graphLeftAxis = "boost";
    public String graphRightAxis = "iat";
    public boolean graphGridLinesEnabled = true;
    public boolean graphKnockLineEnabled = true;
    public double graphKnockLineDeg = 3.0;    // adjustable 1.0..6.0 in 0.5 deg steps
    public boolean graphLamZoneEnabled = true;
    public double graphLamMin = 0.78;         // adjustable 0.65..1.03 in 0.01 steps (WOT rich edge)
    public double graphLamMax = 0.84;         // adjustable 0.67..1.05 in 0.01 steps (WOT lean edge)

    // Chrono & External GPS (AMI USB Serial w/ Auto Chip Detect + Dormant Wi-Fi Fallback) / Tire Speed Calibration
    public static final String GPS_SRC_OFF = "off";
    public static final String GPS_SRC_USB = "usb";
    public static final String GPS_SRC_USB_UBLOX = "usb_ublox";
    public static final String GPS_SRC_USB_CP2102 = "usb_cp2102";
    public static final String GPS_SRC_USB_FTDI = "usb_ftdi";
    public static final String GPS_SRC_WIFI = "wifi";
    public static final String[] GPS_USB_CHIPS = new String[] {
        GPS_SRC_USB_FTDI, GPS_SRC_USB_CP2102, GPS_SRC_USB_UBLOX
    };
    public static final String[] GPS_SOURCE_OPTIONS = new String[] {
        GPS_SRC_OFF, GPS_SRC_USB, GPS_SRC_WIFI
    };
    public static final String GPS_INIT_FLASH = "flash";
    public static final String GPS_INIT_10HZ = "10hz";
    public static final String GPS_INIT_25HZ = "25hz";
    public static final String[] GPS_INIT_OPTIONS = new String[] {
        GPS_INIT_FLASH, GPS_INIT_10HZ, GPS_INIT_25HZ
    };
    public static final int[] GPS_USB_BAUD_OPTIONS = new int[] { 0, 115200, 38400, 9600 };
    public static final String GPS_PROTO_UDP = "udp";
    public static final String GPS_PROTO_TCP = "tcp";
    public static final String CHRONO_SRC_AUTO = "auto";
    public static final String CHRONO_SRC_ECU = "ecu";
    public static final String CAL_GPS_AUTO = "auto";
    public static final String CAL_GPS_EXT = "ext";
    public static final String CAL_GPS_CAR = "car";
    public static final double TIRE_FACTOR_MIN = 0.850;
    public static final double TIRE_FACTOR_MAX = 1.150;
    public String gpsSource = GPS_SRC_OFF;
    public String gpsUsbLastChip = GPS_SRC_USB_FTDI; // Sticky chip for Method B USB auto-detect
    public String gpsUsbRateInit = GPS_INIT_FLASH;
    public int gpsUsbBaud = 0; // 0 = Auto (CP2102/FTDI: 115200 -> 38400 -> 9600)
    public String gpsUsbDevicePath = ""; // empty = default /dev/sergps1
    public boolean gpsAutoConnect = false;
    public String gpsProtocol = GPS_PROTO_UDP;
    public int gpsPort = 10110;
    public String chronoSpeedSource = CHRONO_SRC_AUTO;
    public String calGpsSource = CAL_GPS_AUTO;
    public double tireCircFactor = 1.000;

    // Adjustable 0-based DS1 map labels (defaults: 0=Safe, 1=91, 2=Meth, 3..7 DS1 standard)
    public String[] mapLabels = new String[] {
        "Safe", "91", "Meth", "104", "Stock", "Valet", "Max Cool", "No Start"
    };

    // Automatic WOT DS1 MAP Failover (master OFF by default, target MAP 0; universal Load/RPM/Pedal gate)
    public boolean mapFailoverEnabled = false;
    public int mapFailoverTarget = 0;
    public int failoverLoadMinPct = 135;                // 100..160 step 5
    public int failoverRpmMin = 3000;                   // 2000..3500 step 100
    public String failoverKnockSource = KNOCK_SRC_WORST; // Independent of gauge knockSource
    public double failoverKnockInstantDeg = 7.5;        // 0.0 = Off; 2.0..12.0 step 0.5
    public double failoverKnockTimedDeg = 6.0;          // 0.0 = Off; 1.5..10.0 step 0.5
    public int failoverKnockTimeMs = 1000;              // 100..3000 step 100
    public double failoverLpfpInstantBar = 3.8;         // 0.0 = Off; 1.5..6.0 step 0.1
    public double failoverLpfpTimedBar = 4.2;           // 0.0 = Off; 1.5..6.5 step 0.1
    public int failoverLpfpTimeMs = 1000;               // 100..3000 step 100 (1.0 s public safe default)
    public double failoverHpfpDeficitInstantMpa = 3.5;  // 0.0 = Off; 1.0..8.0 step 0.5 (below target)
    public double failoverHpfpDeficitTimedMpa = 2.5;    // 0.0 = Off; 1.0..6.0 step 0.5 (below target)
    public int failoverHpfpTimeMs = 700;                // 100..3000 step 100

    // Launch Control Activation mode ("off" | "manual" | "persistent"; default "off" for safety)
    public static final String LAUNCH_ACT_OFF = "off";
    public static final String LAUNCH_ACT_MANUAL = "manual";
    public static final String LAUNCH_ACT_PERSISTENT = "persistent";
    public String launchActivationMode = LAUNCH_ACT_OFF;

    // TCU Torque-Limit Release threshold (Tra_swtTrqPrtInCAN_C @ 0x803D7546, raw = Nm / 10).
    // NON-NEGOTIABLE SAFETY CLAMP: ONLY 0 (Off / Flash) or 480..700 Nm (raw 48..70) permitted.
    // Raw 1 (TCU flash mode) and 2..47 (bypasses 460-464 Nm brake-stall converter limit) are STRICTLY FORBIDDEN.
    public static final int DEFAULT_LAUNCH_UNLOCK_NM = 600;
    public static final int MIN_LAUNCH_UNLOCK_NM = 480;
    public static final int MAX_LAUNCH_UNLOCK_NM = 700;
    public static final int STEP_LAUNCH_UNLOCK_NM = 10;
    public static final String[] LAUNCH_MODE_NAMES = new String[] {
        "Street", "Sport", "Drag Strip", "Max Strip"
    };
    public static final int[] LAUNCH_MODE_UNLOCK_NM = new int[] { 600, 530, 480, 480 };
    public static final int[] LAUNCH_MODE_BOOST_NM = new int[] { 200, 300, 450, 600 };
    public int launchUnlockNm = DEFAULT_LAUNCH_UNLOCK_NM;

    // ECU-native Bosch MRESLC Launch Boost Torque Reserve (0..600 Nm, step 25 Nm; Bank 1 RAM is NEVER auto-applied on boot)
    public static final int DEFAULT_LAUNCH_BOOST_NM = 200;
    public static final int MIN_LAUNCH_BOOST_NM = 0;
    public static final int MAX_LAUNCH_BOOST_NM = 600;
    public static final int STEP_LAUNCH_BOOST_NM = 25;
    public static final int[] LAUNCH_BOOST_PRESETS = new int[] { 0, 150, 250, 450, 600 };
    public int launchBoostNm = DEFAULT_LAUNCH_BOOST_NM;

    private final String filePath;
    private File lastOpenMarkerOverride = null;
    private byte[] lastSavedBody = null;

    private static byte[] stripCommentHeaderLines(byte[] raw) {
        if (raw == null || raw.length == 0) return raw;
        int pos = 0;
        while (pos < raw.length && raw[pos] == '#') {
            while (pos < raw.length && raw[pos] != '\n') pos++;
            if (pos < raw.length && raw[pos] == '\n') pos++;
        }
        int len = raw.length - pos;
        byte[] out = new byte[len];
        System.arraycopy(raw, pos, out, 0, len);
        return out;
    }

    private static boolean bytesEqual(byte[] a, byte[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    public Ds1Config(String path) {
        this.filePath = (path != null && path.length() > 0) ? path : DEFAULT_PATH;
    }

    public String getFilePath() {
        return filePath;
    }

    public boolean isBootResumeEnabled() {
        return !START_MENU.equalsIgnoreCase(startScreen);
    }

    public void setLastOpenMarkerOverride(File markerFile) {
        this.lastOpenMarkerOverride = markerFile;
    }

    public File getLastOpenMarkerFile() {
        if (lastOpenMarkerOverride != null) return lastOpenMarkerOverride;
        File cfgFile = new File(filePath);
        File parent = cfgFile.getParentFile();
        if (parent == null) {
            parent = new File(DEFAULT_PATH).getParentFile();
        }
        return (parent != null) ? new File(parent, "last_open") : null;
    }

    private static boolean isCompleteConfigTmp(File tmp) {
        if (tmp == null || !tmp.isFile()) return false;
        long len = tmp.length();
        if (len <= 0L || len > 65536L) return false;
        java.io.FileInputStream tin = null;
        try {
            byte[] data = new byte[(int) len];
            tin = new java.io.FileInputStream(tmp);
            int off = 0;
            while (off < data.length) {
                int r = tin.read(data, off, data.length - off);
                if (r < 0) break;
                off += r;
            }
            int end = off;
            while (end > 0) {
                byte b = data[end - 1];
                if (b == '\n' || b == '\r' || b == ' ' || b == '\t') end--;
                else break;
            }
            byte[] marker = CFG_COMPLETE_MARKER.getBytes("ISO-8859-1");
            if (end < marker.length) return false;
            int start = end - marker.length;
            for (int i = 0; i < marker.length; i++) {
                if (data[start + i] != marker[i]) return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (tin != null) try { tin.close(); } catch (Throwable ignored) {}
        }
    }

    public synchronized void load() {
        File f = new File(filePath);
        File src = f;
        boolean recoveredFromTmp = false;
        if (!f.isFile()) {
            File tmp = new File(filePath + ".tmp");
            if (isCompleteConfigTmp(tmp)) {
                src = tmp;
                recoveredFromTmp = true;
            } else {
                return;
            }
        }
        FileInputStream in = null;
        boolean loadOk = false;
        try {
            in = new FileInputStream(src);
            Properties p = new Properties();
            p.load(in);
            layout = validLayout(p.getProperty("layout", layout));
            themeAccent = p.getProperty("themeAccent", themeAccent);
            uiMode = "oem".equals(p.getProperty("uiMode", uiMode)) ? "oem" : "custom";
            startScreen = validStartScreen(p.getProperty("startScreen", startScreen));
            volumeOverlayStyle = "stock".equals(p.getProperty("volumeStyle", volumeOverlayStyle)) ? "stock" : "custom";
            tempUnit = "C".equalsIgnoreCase(p.getProperty("tempUnit", tempUnit)) ? "C" : "F";
            boostUnit = "bar".equalsIgnoreCase(p.getProperty("boostUnit", boostUnit)) ? "bar" : "psi";
            maxBoostPsi = parseInt(p.getProperty("maxBoostPsi"), maxBoostPsi, 20, 50);
            powerUnit = "kw".equalsIgnoreCase(p.getProperty("powerUnit", powerUnit)) ? "kw" : "hp";
            dynoPowerMode = validDynoPowerMode(p.getProperty("dynoPowerMode", dynoPowerMode));
            dynoFullWeightLb = clampDynoWeightLbExact(parseInt(p.getProperty("dynoFullWeightLb"), dynoFullWeightLb, MIN_DYNO_FULL_WEIGHT_LB, MAX_DYNO_FULL_WEIGHT_LB));
            torqueUnit = "Nm".equalsIgnoreCase(p.getProperty("torqueUnit", torqueUnit)) ? "Nm" : "lb-ft";
            String wuProp = p.getProperty("weightUnit");
            if (wuProp != null) {
                weightUnit = validWeightUnit(wuProp);
            } else {
                weightUnit = ("C".equalsIgnoreCase(tempUnit) && "Nm".equalsIgnoreCase(torqueUnit)) ? WEIGHT_UNIT_KG : WEIGHT_UNIT_LB;
            }
            fuelUnit = "afr".equalsIgnoreCase(p.getProperty("fuelUnit", fuelUnit)) ? "afr" : "lambda";
            String fpu = p.getProperty("fuelPressUnit", fuelPressUnit);
            fuelPressUnit = ("psi".equalsIgnoreCase(fpu) || "bar".equalsIgnoreCase(fpu)) ? fpu.toLowerCase() : "metric";
            int gc = parseInt(p.getProperty("gaugeCount"), gaugeCount, 4, 6);
            gaugeCount = validGaugeCount(gc);
            postPullReportEnabled = "1".equals(p.getProperty("postPullReportEnabled", postPullReportEnabled ? "1" : "0"));
            postPullDurationSec = validPostPullDurationSec(parseInt(p.getProperty("postPullDurationSec"), postPullDurationSec, 3, 30));
            oilReadyPillEnabled = "1".equals(p.getProperty("oilReadyPillEnabled", oilReadyPillEnabled ? "1" : "0"));
            oilReadyTempF = validOilReadyTempF(parseInt(p.getProperty("oilReadyTempF"), oilReadyTempF, 100, 210));
            autoResumeLogOnWot = !"0".equals(p.getProperty("autoResumeLogOnWot", autoResumeLogOnWot ? "1" : "0"));
            for (int i = 0; i < 4; i++) {
                gaugeSlots4[i] = validGaugeMetric(p.getProperty("gaugeSlot4_" + i, gaugeSlots4[i]), DEFAULT_GAUGE_SLOTS_4[i]);
            }
            for (int i = 0; i < 5; i++) {
                gaugeSlots5[i] = validGaugeMetric(p.getProperty("gaugeSlot5_" + i, gaugeSlots5[i]), DEFAULT_GAUGE_SLOTS_5[i]);
            }
            for (int i = 0; i < 6; i++) {
                gaugeSlots6[i] = validGaugeMetric(p.getProperty("gaugeSlot6_" + i, gaugeSlots6[i]), DEFAULT_GAUGE_SLOTS_6[i]);
            }
            ds1Host = p.getProperty("ds1Host", ds1Host).trim();
            ds1Port = parseInt(p.getProperty("ds1Port"), ds1Port, 1, 65535);
            String ldh = p.getProperty("lastDs1Host", lastDs1Host).trim();
            if (ldh.length() > 0 && ldh.length() <= 64 && ldh.indexOf(' ') < 0 && ldh.indexOf('/') < 0 && ldh.indexOf('\\') < 0) {
                lastDs1Host = ldh;
            }
            lastDs1Port = parseInt(p.getProperty("lastDs1Port"), lastDs1Port, 0, 65535);
            autoConnect = "1".equals(p.getProperty("autoConnect", autoConnect ? "1" : "0"));
            wheelInvert = "1".equals(p.getProperty("wheelInvert", wheelInvert ? "1" : "0"));
            infoKeyShortcut = !"0".equals(p.getProperty("infoKeyShortcut", infoKeyShortcut ? "1" : "0"));
            logDir = p.getProperty("logDir", logDir).trim();
            logHz = parseInt(p.getProperty("logHz"), logHz, 1, 100);
            logMinutes = validLogMinutes(parseInt(p.getProperty("logMinutes"), logMinutes, 1, 30));
            logSaveMode = validLogSaveMode(p.getProperty("logSaveMode", logSaveMode));
            logRateMode = validLogRateMode(p.getProperty("logRateMode", logRateMode));
            diagFileEnabled = "1".equals(p.getProperty("diagFileEnabled", diagFileEnabled ? "1" : "0"));
            diagMaxKb = validDiagMaxKb(parseInt(p.getProperty("diagMaxKb"), diagMaxKb, 1024, 5120));
            warnOilTempF = parseDouble(p.getProperty("warnOilTempF"), warnOilTempF);
            warnKnockDeg = parseDouble(p.getProperty("warnKnockDeg"), warnKnockDeg);
            warnStftPct = parseDouble(p.getProperty("warnStftPct"), warnStftPct);
            warnLpfpMinBar = parseDouble(p.getProperty("warnLpfpMinBar"), warnLpfpMinBar);
            warnHpfpMinMpa = parseDouble(p.getProperty("warnHpfpMinMpa"), warnHpfpMinMpa);
            warnOverboostPsi = parseDouble(p.getProperty("warnOverboostPsi"), warnOverboostPsi);
            borderMode = p.getProperty("borderMode", borderMode);
            String autoShiftRaw = p.getProperty("autoManualShiftEnabled");
            String miniTopRaw = p.getProperty("miniTopShiftEnabled");
            if (autoShiftRaw != null || miniTopRaw != null) {
                autoManualShiftEnabled = (autoShiftRaw != null) ? "1".equals(autoShiftRaw) : autoManualShiftEnabled;
                miniTopShiftEnabled = (miniTopRaw != null) ? "1".equals(miniTopRaw) : miniTopShiftEnabled;
            } else {
                String legacyShiftMode = p.getProperty("shiftLightMode");
                if (legacyShiftMode != null) {
                    String vm = validShiftLightMode(legacyShiftMode);
                    if (SHIFT_MODE_ON.equals(vm)) {
                        autoManualShiftEnabled = false;
                        miniTopShiftEnabled = true;
                    } else if (SHIFT_MODE_OFF.equals(vm)) {
                        autoManualShiftEnabled = false;
                        miniTopShiftEnabled = false;
                    } else {
                        autoManualShiftEnabled = true;
                        miniTopShiftEnabled = false;
                    }
                }
            }
            String miniRaw = p.getProperty("miniBottomShiftEnabled");
            if (miniRaw != null) {
                miniBottomShiftEnabled = "1".equals(miniRaw);
            } else if ("shift".equalsIgnoreCase(p.getProperty("fourGaugeBottomSlot", ""))) {
                miniBottomShiftEnabled = true;
            }
            shiftLightStyle = validShiftLightStyle(p.getProperty("shiftLightStyle", shiftLightStyle));
            shiftLightDirection = validShiftLightDirection(p.getProperty("shiftLightDirection", shiftLightDirection));
            shiftGearOffset = validShiftGearOffset(p.getProperty("shiftGearOffset", shiftGearOffset));
            shiftStartRpm = parseInt(p.getProperty("shiftStartRpm"), shiftStartRpm, 3000, 6000);
            String spProp = p.getProperty("shiftPointRpm");
            if (spProp == null) spProp = p.getProperty("shiftRedRpm");
            shiftPointRpm = parseInt(spProp, shiftPointRpm, 5500, 7200);
            if (shiftStartRpm > shiftPointRpm - 500) {
                shiftStartRpm = Math.max(3000, shiftPointRpm - 500);
            }
            shiftLeadMs = validShiftLeadMs(parseInt(p.getProperty("shiftLeadMs"), shiftLeadMs, 0, 450));
            knockSource = validKnockSource(p.getProperty("knockSource", knockSource));
            graphLeftAxis = validGraphAxis(p.getProperty("graphLeftAxis", graphLeftAxis));
            graphRightAxis = validGraphAxis(p.getProperty("graphRightAxis", graphRightAxis));
            graphGridLinesEnabled = !"0".equals(p.getProperty("graphGridLinesEnabled", graphGridLinesEnabled ? "1" : "0"));
            graphKnockLineEnabled = !"0".equals(p.getProperty("graphKnockLineEnabled", graphKnockLineEnabled ? "1" : "0"));
            graphKnockLineDeg = clampDouble(parseDouble(p.getProperty("graphKnockLineDeg"), graphKnockLineDeg), 1.0, 6.0);
            graphLamZoneEnabled = !"0".equals(p.getProperty("graphLamZoneEnabled", graphLamZoneEnabled ? "1" : "0"));
            graphLamMin = clampDouble(parseDouble(p.getProperty("graphLamMin"), graphLamMin), 0.65, 1.03);
            graphLamMax = clampDouble(parseDouble(p.getProperty("graphLamMax"), graphLamMax), 0.67, 1.05);
            if (graphLamMin > graphLamMax - 0.02) {
                graphLamMax = Math.min(1.05, Math.round((graphLamMin + 0.02) * 100.0) / 100.0);
            }
            String rawGpsSrc = p.getProperty("gpsSource");
            String rawLastChip = p.getProperty("gpsUsbLastChip");
            if (rawLastChip != null && rawLastChip.trim().length() > 0) {
                gpsUsbLastChip = validGpsUsbChip(rawLastChip);
            }
            gpsAutoConnect = !"0".equals(p.getProperty("gpsAutoConnect", gpsAutoConnect ? "1" : "0"));
            if (rawGpsSrc != null && rawGpsSrc.trim().length() > 0) {
                if (isLegacyGpsUsbChip(rawGpsSrc) && (rawLastChip == null || rawLastChip.trim().length() == 0)) {
                    gpsUsbLastChip = validGpsUsbChip(rawGpsSrc);
                }
                gpsSource = validGpsSource(rawGpsSrc);
                gpsAutoConnect = !GPS_SRC_OFF.equals(gpsSource);
            } else {
                // Migrate legacy V6.61 config lacking gpsSource
                gpsSource = gpsAutoConnect ? GPS_SRC_WIFI : GPS_SRC_OFF;
            }
            gpsUsbRateInit = validGpsUsbRateInit(p.getProperty("gpsUsbRateInit", gpsUsbRateInit));
            gpsUsbBaud = validGpsUsbBaud(parseInt(p.getProperty("gpsUsbBaud"), gpsUsbBaud, 0, 115200));
            String rawGpsDev = p.getProperty("gpsUsbDevicePath");
            gpsUsbDevicePath = validGpsUsbDevicePath(rawGpsDev);
            gpsProtocol = validGpsProtocol(p.getProperty("gpsProtocol", gpsProtocol));
            gpsPort = parseInt(p.getProperty("gpsPort"), gpsPort, 1, 65535);
            chronoSpeedSource = validChronoSpeedSource(p.getProperty("chronoSpeedSource", chronoSpeedSource));
            calGpsSource = validCalGpsSource(p.getProperty("calGpsSource", calGpsSource));
            tireCircFactor = clampTireFactor(parseDouble(p.getProperty("tireCircFactor"), tireCircFactor));
            for (int m = 0; m < mapLabels.length; m++) {
                String lbl = p.getProperty("mapLabel" + m);
                if (lbl != null) mapLabels[m] = lbl.trim();
            }
            mapFailoverEnabled = "1".equals(p.getProperty("mapFailoverEnabled", mapFailoverEnabled ? "1" : "0"));
            mapFailoverTarget = clampMapSlot(parseInt(p.getProperty("mapFailoverTarget"), mapFailoverTarget, 0, 7));
            failoverLoadMinPct = clampFailoverLoadMinPct(parseInt(p.getProperty("failoverLoadMinPct"), failoverLoadMinPct, 100, 160));
            failoverRpmMin = clampFailoverRpmMin(parseInt(p.getProperty("failoverRpmMin"), failoverRpmMin, 2000, 3500));
            failoverKnockSource = validKnockSource(p.getProperty("failoverKnockSource", failoverKnockSource));
            failoverKnockInstantDeg = clampFailoverThreshold(parseDouble(p.getProperty("failoverKnockInstantDeg"), failoverKnockInstantDeg), 2.0, 12.0);
            failoverKnockTimedDeg = clampFailoverThreshold(parseDouble(p.getProperty("failoverKnockTimedDeg"), failoverKnockTimedDeg), 1.5, 10.0);
            failoverKnockTimeMs = clampFailoverTimeMs(parseInt(p.getProperty("failoverKnockTimeMs"), failoverKnockTimeMs, 100, 3000));
            failoverLpfpInstantBar = clampFailoverThreshold(parseDouble(p.getProperty("failoverLpfpInstantBar"), failoverLpfpInstantBar), 1.5, 6.0);
            failoverLpfpTimedBar = clampFailoverThreshold(parseDouble(p.getProperty("failoverLpfpTimedBar"), failoverLpfpTimedBar), 1.5, 6.5);
            failoverLpfpTimeMs = clampFailoverTimeMs(parseInt(p.getProperty("failoverLpfpTimeMs"), failoverLpfpTimeMs, 100, 3000));
            // V6.35: intentionally ignore legacy absolute keys failoverHpfpInstantMpa / failoverHpfpTimedMpa
            failoverHpfpDeficitInstantMpa = clampFailoverThreshold(parseDouble(p.getProperty("failoverHpfpDeficitInstantMpa"), failoverHpfpDeficitInstantMpa), 1.0, 8.0);
            failoverHpfpDeficitTimedMpa = clampFailoverThreshold(parseDouble(p.getProperty("failoverHpfpDeficitTimedMpa"), failoverHpfpDeficitTimedMpa), 1.0, 6.0);
            failoverHpfpTimeMs = clampFailoverTimeMs(parseInt(p.getProperty("failoverHpfpTimeMs"), failoverHpfpTimeMs, 100, 3000));
            launchActivationMode = validLaunchActivationMode(p.getProperty("launch.activationMode", launchActivationMode));
            launchUnlockNm = clampLaunchUnlockNm(parseInt(p.getProperty("launch.unlockNm"), launchUnlockNm, 0, MAX_LAUNCH_UNLOCK_NM));
            launchBoostNm = clampLaunchBoostNm(parseInt(p.getProperty("launch.boostNm"), launchBoostNm, MIN_LAUNCH_BOOST_NM, MAX_LAUNCH_BOOST_NM));
            loadOk = true;
        } catch (Throwable t) {
            // Keep safe defaults
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
        }
        if (recoveredFromTmp && loadOk) {
            try {
                if (!src.renameTo(f)) {
                    if (f.exists()) f.delete();
                    src.renameTo(f);
                }
            } catch (Throwable ignored) {}
        }
    }

    public synchronized boolean save() {
        Properties p = new Properties();
        p.setProperty("layout", layout);
        p.setProperty("themeAccent", themeAccent);
        p.setProperty("uiMode", uiMode);
        p.setProperty("startScreen", validStartScreen(startScreen));
        p.setProperty("volumeStyle", volumeOverlayStyle);
        p.setProperty("tempUnit", tempUnit);
        p.setProperty("boostUnit", boostUnit);
        p.setProperty("maxBoostPsi", String.valueOf(maxBoostPsi));
        p.setProperty("powerUnit", powerUnit);
        p.setProperty("dynoPowerMode", validDynoPowerMode(dynoPowerMode));
        p.setProperty("dynoFullWeightLb", String.valueOf(clampDynoWeightLbExact(dynoFullWeightLb)));
        p.setProperty("torqueUnit", torqueUnit);
        p.setProperty("weightUnit", validWeightUnit(weightUnit));
        p.setProperty("fuelUnit", fuelUnit);
        p.setProperty("fuelPressUnit", fuelPressUnit);
        p.setProperty("gaugeCount", String.valueOf(validGaugeCount(gaugeCount)));
        p.setProperty("postPullReportEnabled", postPullReportEnabled ? "1" : "0");
        p.setProperty("postPullDurationSec", String.valueOf(validPostPullDurationSec(postPullDurationSec)));
        p.setProperty("oilReadyPillEnabled", oilReadyPillEnabled ? "1" : "0");
        p.setProperty("oilReadyTempF", String.valueOf(validOilReadyTempF(oilReadyTempF)));
        p.setProperty("autoResumeLogOnWot", autoResumeLogOnWot ? "1" : "0");
        for (int i = 0; i < 4; i++) {
            p.setProperty("gaugeSlot4_" + i, validGaugeMetric(gaugeSlots4[i], DEFAULT_GAUGE_SLOTS_4[i]));
        }
        for (int i = 0; i < 5; i++) {
            p.setProperty("gaugeSlot5_" + i, validGaugeMetric(gaugeSlots5[i], DEFAULT_GAUGE_SLOTS_5[i]));
        }
        for (int i = 0; i < 6; i++) {
            p.setProperty("gaugeSlot6_" + i, validGaugeMetric(gaugeSlots6[i], DEFAULT_GAUGE_SLOTS_6[i]));
        }
        p.setProperty("ds1Host", ds1Host);
        p.setProperty("ds1Port", String.valueOf(ds1Port));
        p.setProperty("lastDs1Host", lastDs1Host != null ? lastDs1Host : "");
        p.setProperty("lastDs1Port", String.valueOf(lastDs1Port));
        p.setProperty("autoConnect", autoConnect ? "1" : "0");
        p.setProperty("wheelInvert", wheelInvert ? "1" : "0");
        p.setProperty("infoKeyShortcut", infoKeyShortcut ? "1" : "0");
        p.setProperty("logDir", logDir);
        p.setProperty("logHz", String.valueOf(logHz));
        p.setProperty("logMinutes", String.valueOf(validLogMinutes(logMinutes)));
        p.setProperty("logSaveMode", validLogSaveMode(logSaveMode));
        p.setProperty("logRateMode", validLogRateMode(logRateMode));
        p.setProperty("diagFileEnabled", diagFileEnabled ? "1" : "0");
        p.setProperty("diagMaxKb", String.valueOf(validDiagMaxKb(diagMaxKb)));
        p.setProperty("warnOilTempF", String.valueOf(warnOilTempF));
        p.setProperty("warnKnockDeg", String.valueOf(warnKnockDeg));
        p.setProperty("warnStftPct", String.valueOf(warnStftPct));
        p.setProperty("warnLpfpMinBar", String.valueOf(warnLpfpMinBar));
        p.setProperty("warnHpfpMinMpa", String.valueOf(warnHpfpMinMpa));
        p.setProperty("warnOverboostPsi", String.valueOf(warnOverboostPsi));
        p.setProperty("borderMode", borderMode);
        p.setProperty("autoManualShiftEnabled", autoManualShiftEnabled ? "1" : "0");
        p.setProperty("miniTopShiftEnabled", miniTopShiftEnabled ? "1" : "0");
        p.setProperty("miniBottomShiftEnabled", miniBottomShiftEnabled ? "1" : "0");
        p.setProperty("shiftLightStyle", validShiftLightStyle(shiftLightStyle));
        p.setProperty("shiftLightDirection", validShiftLightDirection(shiftLightDirection));
        p.setProperty("shiftGearOffset", validShiftGearOffset(shiftGearOffset));
        p.setProperty("shiftStartRpm", String.valueOf(shiftStartRpm));
        p.setProperty("shiftPointRpm", String.valueOf(shiftPointRpm));
        p.setProperty("shiftLeadMs", String.valueOf(validShiftLeadMs(shiftLeadMs)));
        p.setProperty("knockSource", validKnockSource(knockSource));
        p.setProperty("graphLeftAxis", validGraphAxis(graphLeftAxis));
        p.setProperty("graphRightAxis", validGraphAxis(graphRightAxis));
        p.setProperty("graphGridLinesEnabled", graphGridLinesEnabled ? "1" : "0");
        p.setProperty("graphKnockLineEnabled", graphKnockLineEnabled ? "1" : "0");
        p.setProperty("graphKnockLineDeg", String.valueOf(graphKnockLineDeg));
        p.setProperty("graphLamZoneEnabled", graphLamZoneEnabled ? "1" : "0");
        p.setProperty("graphLamMin", String.valueOf(graphLamMin));
        p.setProperty("graphLamMax", String.valueOf(graphLamMax));
        String effGpsSrc = getEffectiveGpsSource();
        p.setProperty("gpsSource", effGpsSrc);
        p.setProperty("gpsUsbLastChip", validGpsUsbChip(gpsUsbLastChip));
        p.setProperty("gpsAutoConnect", GPS_SRC_OFF.equals(effGpsSrc) ? "0" : "1");
        p.setProperty("gpsUsbRateInit", validGpsUsbRateInit(gpsUsbRateInit));
        p.setProperty("gpsUsbBaud", String.valueOf(validGpsUsbBaud(gpsUsbBaud)));
        String safeGpsDev = validGpsUsbDevicePath(gpsUsbDevicePath);
        if (safeGpsDev.length() > 0) {
            p.setProperty("gpsUsbDevicePath", safeGpsDev);
        }
        p.setProperty("gpsProtocol", validGpsProtocol(gpsProtocol));
        p.setProperty("gpsPort", String.valueOf(gpsPort));
        p.setProperty("chronoSpeedSource", validChronoSpeedSource(chronoSpeedSource));
        p.setProperty("calGpsSource", validCalGpsSource(calGpsSource));
        p.setProperty("tireCircFactor", formatTireFactor(tireCircFactor));
        for (int m = 0; m < mapLabels.length; m++) {
            p.setProperty("mapLabel" + m, mapLabels[m]);
        }
        p.setProperty("mapFailoverEnabled", mapFailoverEnabled ? "1" : "0");
        p.setProperty("mapFailoverTarget", String.valueOf(clampMapSlot(mapFailoverTarget)));
        p.setProperty("failoverLoadMinPct", String.valueOf(clampFailoverLoadMinPct(failoverLoadMinPct)));
        p.setProperty("failoverRpmMin", String.valueOf(clampFailoverRpmMin(failoverRpmMin)));
        p.setProperty("failoverKnockSource", validKnockSource(failoverKnockSource));
        p.setProperty("failoverKnockInstantDeg", String.valueOf(clampFailoverThreshold(failoverKnockInstantDeg, 2.0, 12.0)));
        p.setProperty("failoverKnockTimedDeg", String.valueOf(clampFailoverThreshold(failoverKnockTimedDeg, 1.5, 10.0)));
        p.setProperty("failoverKnockTimeMs", String.valueOf(clampFailoverTimeMs(failoverKnockTimeMs)));
        p.setProperty("failoverLpfpInstantBar", String.valueOf(clampFailoverThreshold(failoverLpfpInstantBar, 1.5, 6.0)));
        p.setProperty("failoverLpfpTimedBar", String.valueOf(clampFailoverThreshold(failoverLpfpTimedBar, 1.5, 6.5)));
        p.setProperty("failoverLpfpTimeMs", String.valueOf(clampFailoverTimeMs(failoverLpfpTimeMs)));
        p.setProperty("failoverHpfpDeficitInstantMpa", String.valueOf(clampFailoverThreshold(failoverHpfpDeficitInstantMpa, 1.0, 8.0)));
        p.setProperty("failoverHpfpDeficitTimedMpa", String.valueOf(clampFailoverThreshold(failoverHpfpDeficitTimedMpa, 1.0, 6.0)));
        p.setProperty("failoverHpfpTimeMs", String.valueOf(clampFailoverTimeMs(failoverHpfpTimeMs)));
        p.setProperty("launch.activationMode", validLaunchActivationMode(launchActivationMode));
        p.setProperty("launch.unlockNm", String.valueOf(clampLaunchUnlockNm(launchUnlockNm)));
        p.setProperty("launch.boostNm", String.valueOf(clampLaunchBoostNm(launchBoostNm)));

        File dst = new File(filePath);
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(filePath + ".tmp");
        FileOutputStream out = null;
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            p.store(buf, "A8 D4 MMI 3G+ DS1 Settings");
            buf.write(("\n" + CFG_COMPLETE_MARKER + "\n").getBytes("ISO-8859-1"));
            byte[] fullBytes = buf.toByteArray();
            byte[] body = stripCommentHeaderLines(fullBytes);
            if (dst.isFile() && lastSavedBody != null && bytesEqual(body, lastSavedBody)) {
                return true;
            }
            out = new FileOutputStream(tmp);
            out.write(fullBytes);
            out.flush();
            try { out.getFD().sync(); } catch (Throwable ignored) {}
            out.close();
            out = null;
            boolean ok = tmp.renameTo(dst);
            if (!ok) {
                if (dst.exists()) dst.delete();
                ok = tmp.renameTo(dst);
            }
            if (ok) lastSavedBody = body;
            return ok;
        } catch (Throwable t) {
            return false;
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
            if (tmp.exists() && dst.isFile()) try { tmp.delete(); } catch (Throwable ignored) {}
        }
    }

    public String cycleLayout() {
        if (LAYOUT_LEDGER.equals(layout)) layout = LAYOUT_INSTRUMENT;
        else if (LAYOUT_INSTRUMENT.equals(layout)) layout = LAYOUT_CENTRELINE;
        else layout = LAYOUT_LEDGER;
        return layout;
    }

    private static String validLayout(String s) {
        if (LAYOUT_INSTRUMENT.equals(s) || LAYOUT_CENTRELINE.equals(s)) return s;
        return LAYOUT_LEDGER;
    }

    public static String validStartScreen(String s) {
        if (START_MENU.equalsIgnoreCase(s)) return START_MENU;
        return START_LAST;
    }

    public static String validShiftLightMode(String s) {
        if (SHIFT_MODE_ON.equalsIgnoreCase(s)) return SHIFT_MODE_ON;
        if (SHIFT_MODE_OFF.equalsIgnoreCase(s)) return SHIFT_MODE_OFF;
        return SHIFT_MODE_AUTO;
    }

    public static String validShiftLightStyle(String s) {
        if (s != null) {
            for (int i = 0; i < SHIFT_STYLE_OPTIONS.length; i++) {
                if (SHIFT_STYLE_OPTIONS[i].equalsIgnoreCase(s.trim())) {
                    return SHIFT_STYLE_OPTIONS[i];
                }
            }
        }
        return SHIFT_STYLE_SLINE_BEVEL;
    }

    public static String stepShiftLightStyle(String cur, int step) {
        String valid = validShiftLightStyle(cur);
        int idx = 1; // default index of 2e
        for (int i = 0; i < SHIFT_STYLE_OPTIONS.length; i++) {
            if (SHIFT_STYLE_OPTIONS[i].equals(valid)) { idx = i; break; }
        }
        int n = SHIFT_STYLE_OPTIONS.length;
        int next = (idx + step) % n;
        if (next < 0) next += n;
        return SHIFT_STYLE_OPTIONS[next];
    }

    public static String formatShiftLightStyleLabel(String s) {
        String valid = validShiftLightStyle(s);
        if (SHIFT_STYLE_UNITRONIC.equals(valid)) return "Unitronic";
        if (SHIFT_STYLE_SLINE_WING.equals(valid)) return "S-line Wing";
        if (SHIFT_STYLE_CLASSIC_F1.equals(valid)) return "Classic F1";
        return "S-line Bevel";
    }

    public static int validShiftLeadMs(int ms) {
        if (ms <= 0) return 0;
        int best = SHIFT_LEAD_MS_OPTIONS[1];
        int bestDiff = Math.abs(ms - best);
        for (int i = 2; i < SHIFT_LEAD_MS_OPTIONS.length; i++) {
            int d = Math.abs(ms - SHIFT_LEAD_MS_OPTIONS[i]);
            if (d < bestDiff) {
                bestDiff = d;
                best = SHIFT_LEAD_MS_OPTIONS[i];
            }
        }
        return best;
    }

    public static int stepShiftLeadMs(int cur, int step) {
        int valid = validShiftLeadMs(cur);
        int idx = 2; // default index of 150ms
        for (int i = 0; i < SHIFT_LEAD_MS_OPTIONS.length; i++) {
            if (SHIFT_LEAD_MS_OPTIONS[i] == valid) { idx = i; break; }
        }
        int next = idx + step;
        if (next < 0) next = 0;
        if (next >= SHIFT_LEAD_MS_OPTIONS.length) next = SHIFT_LEAD_MS_OPTIONS.length - 1;
        return SHIFT_LEAD_MS_OPTIONS[next];
    }

    public static String validShiftLightDirection(String d) {
        if (SHIFT_DIR_LTR.equalsIgnoreCase(d)) return SHIFT_DIR_LTR;
        return SHIFT_DIR_CENTER;
    }

    public static String formatShiftLightDirectionLabel(String d) {
        return SHIFT_DIR_LTR.equals(validShiftLightDirection(d)) ? "Left to Right" : "Outside-In";
    }

    public static String validShiftGearOffset(String s) {
        if (s != null) {
            String t = s.trim();
            for (int i = 0; i < SHIFT_GEAR_OFFSET_OPTIONS.length; i++) {
                if (SHIFT_GEAR_OFFSET_OPTIONS[i].equalsIgnoreCase(t)) {
                    return SHIFT_GEAR_OFFSET_OPTIONS[i];
                }
            }
        }
        return SHIFT_GEAR_OFFSET_OFF;
    }

    public static String stepShiftGearOffset(String cur, int step) {
        String valid = validShiftGearOffset(cur);
        int idx = 0;
        for (int i = 0; i < SHIFT_GEAR_OFFSET_OPTIONS.length; i++) {
            if (SHIFT_GEAR_OFFSET_OPTIONS[i].equals(valid)) { idx = i; break; }
        }
        int n = SHIFT_GEAR_OFFSET_OPTIONS.length;
        int next = (idx + step) % n;
        if (next < 0) next += n;
        return SHIFT_GEAR_OFFSET_OPTIONS[next];
    }

    public static String formatShiftGearOffsetLabel(String s) {
        String valid = validShiftGearOffset(s);
        if (SHIFT_GEAR_OFFSET_MILD.equals(valid)) return "Mild (-200/-100)";
        if (SHIFT_GEAR_OFFSET_SPORT.equals(valid)) return "Sport (-300/-150)";
        if (SHIFT_GEAR_OFFSET_TRACK.equals(valid)) return "Track (-400/-200)";
        return "Off";
    }

    public static int shiftGearOffsetRpm(String preset, int gear) {
        if (gear <= 0 || gear >= 3) return 0;
        String valid = validShiftGearOffset(preset);
        if (SHIFT_GEAR_OFFSET_MILD.equals(valid)) return (gear == 1) ? 200 : 100;
        if (SHIFT_GEAR_OFFSET_SPORT.equals(valid)) return (gear == 1) ? 300 : 150;
        if (SHIFT_GEAR_OFFSET_TRACK.equals(valid)) return (gear == 1) ? 400 : 200;
        return 0;
    }

    public static String formatShiftLeadLabel(int ms) {
        int v = validShiftLeadMs(ms);
        if (v <= 0) return "Off (Static)";
        return "0." + (v / 10) + "s (Dyn)";
    }

    public static int validLogMinutes(int m) {
        if (m > 5) return 5;
        for (int i = 0; i < LOG_MINUTE_OPTIONS.length; i++) {
            if (LOG_MINUTE_OPTIONS[i] == m) return m;
        }
        return 3;
    }

    public static int stepLogMinutes(int cur, int step) {
        int valid = validLogMinutes(cur);
        int idx = 2; // default index of 3 min
        for (int i = 0; i < LOG_MINUTE_OPTIONS.length; i++) {
            if (LOG_MINUTE_OPTIONS[i] == valid) { idx = i; break; }
        }
        int n = LOG_MINUTE_OPTIONS.length;
        int next = (idx + step) % n;
        if (next < 0) next += n;
        return LOG_MINUTE_OPTIONS[next];
    }

    public static String validLogRateMode(String s) {
        if (LOG_RATE_20.equalsIgnoreCase(s)) return LOG_RATE_20;
        if (LOG_RATE_30.equalsIgnoreCase(s)) return LOG_RATE_30;
        if (LOG_RATE_FULL.equalsIgnoreCase(s)) return LOG_RATE_FULL;
        return LOG_RATE_AUTO_WOT;
    }

    public static String stepLogRateMode(String cur, int step) {
        String valid = validLogRateMode(cur);
        int idx = 0;
        for (int i = 0; i < LOG_RATE_OPTIONS.length; i++) {
            if (LOG_RATE_OPTIONS[i].equals(valid)) { idx = i; break; }
        }
        int n = LOG_RATE_OPTIONS.length;
        int next = (idx + step) % n;
        if (next < 0) next += n;
        return LOG_RATE_OPTIONS[next];
    }

    public static String formatLogRateLabel(String s) {
        String valid = validLogRateMode(s);
        if (LOG_RATE_20.equals(valid)) return "20 Hz";
        if (LOG_RATE_30.equals(valid)) return "30 Hz";
        if (LOG_RATE_FULL.equals(valid)) return "Full (~90 Hz)";
        return "20Hz / 90Hz WOT";
    }

    public static String validLogSaveMode(String s) {
        if (LOG_SAVE_AUTO_WOT.equalsIgnoreCase(s)) return LOG_SAVE_AUTO_WOT;
        return LOG_SAVE_MANUAL;
    }

    public static int validDiagMaxKb(int kb) {
        if (kb <= 1024) return 1024;
        if (kb >= 5120) return 5120;
        return 2048;
    }

    public static String formatDiagSettingLabel(boolean enabled, int maxKb) {
        if (!enabled) return "Off";
        int mb = Math.max(1, validDiagMaxKb(maxKb) / 1024);
        return "On (" + mb + " MB)";
    }

    public static void stepDiagSetting(Ds1Config cfg, int step) {
        if (cfg == null) return;
        int curState = 0; // 0=Off, 1=1MB, 2=2MB, 3=5MB
        if (cfg.diagFileEnabled) {
            int v = validDiagMaxKb(cfg.diagMaxKb);
            curState = (v == 1024) ? 1 : (v == 5120 ? 3 : 2);
        }
        int next = (curState + (step < 0 ? -1 : 1)) % 4;
        if (next < 0) next += 4;
        if (next == 0) {
            cfg.diagFileEnabled = false;
        } else {
            cfg.diagFileEnabled = true;
            cfg.diagMaxKb = DIAG_MAX_KB_OPTIONS[next - 1];
        }
    }

    public static String validGraphAxis(String s) {
        if (s != null) {
            String t = s.trim();
            for (int i = 0; i < GRAPH_AXIS_OPTIONS.length; i++) {
                if (GRAPH_AXIS_OPTIONS[i].equalsIgnoreCase(t)) {
                    return GRAPH_AXIS_OPTIONS[i];
                }
            }
        }
        return "off";
    }

    public static String stepGraphAxis(String cur, int step) {
        String valid = validGraphAxis(cur);
        int idx = 0;
        for (int i = 0; i < GRAPH_AXIS_OPTIONS.length; i++) {
            if (GRAPH_AXIS_OPTIONS[i].equals(valid)) { idx = i; break; }
        }
        int n = GRAPH_AXIS_OPTIONS.length;
        int next = (idx + step) % n;
        if (next < 0) next += n;
        return GRAPH_AXIS_OPTIONS[next];
    }

    public static String formatGraphAxisLabel(String s) {
        String valid = validGraphAxis(s);
        if ("boost".equals(valid)) return "Boost";
        if ("iat".equals(valid)) return "IAT";
        if ("rpm".equals(valid)) return "RPM";
        if ("knock".equals(valid)) return "Knock";
        if ("lambda".equals(valid)) return "Lambda";
        if ("lpfp".equals(valid)) return "LPFP";
        if ("hpfp".equals(valid)) return "HPFP";
        if ("wgd".equals(valid)) return "WGD";
        if ("stft".equals(valid)) return "STFT";
        if ("pedal".equals(valid)) return "Pedal";
        return "Off";
    }

    public static String validDynoPowerMode(String v) {
        return DYNO_MODE_CRANK.equalsIgnoreCase(v) ? DYNO_MODE_CRANK : DYNO_MODE_WHEEL;
    }

    public static String validWeightUnit(String v) {
        return WEIGHT_UNIT_KG.equalsIgnoreCase(v) ? WEIGHT_UNIT_KG : WEIGHT_UNIT_LB;
    }

    public static boolean isMetricWeight(Ds1Config cfg) {
        return cfg != null && WEIGHT_UNIT_KG.equals(validWeightUnit(cfg.weightUnit));
    }

    public static int clampDynoWeightLbExact(int lb) {
        if (lb < MIN_DYNO_FULL_WEIGHT_LB) return MIN_DYNO_FULL_WEIGHT_LB;
        if (lb > MAX_DYNO_FULL_WEIGHT_LB) return MAX_DYNO_FULL_WEIGHT_LB;
        return lb;
    }

    public static int clampDynoFullWeightLb(int lb) {
        if (lb < MIN_DYNO_FULL_WEIGHT_LB) return MIN_DYNO_FULL_WEIGHT_LB;
        if (lb > MAX_DYNO_FULL_WEIGHT_LB) return MAX_DYNO_FULL_WEIGHT_LB;
        return ((lb + 12) / 25) * 25;
    }

    public static String validGpsProtocol(String s) {
        if (GPS_PROTO_TCP.equalsIgnoreCase(s)) return GPS_PROTO_TCP;
        return GPS_PROTO_UDP;
    }

    public synchronized void setGpsSource(String s) {
        if (isLegacyGpsUsbChip(s)) {
            gpsUsbLastChip = validGpsUsbChip(s);
        }
        String valid = validGpsSource(s);
        gpsSource = valid;
        gpsAutoConnect = !GPS_SRC_OFF.equals(valid);
    }

    public String getEffectiveGpsSource() {
        if (GPS_SRC_OFF.equals(gpsSource)) {
            return gpsAutoConnect ? GPS_SRC_WIFI : GPS_SRC_OFF;
        }
        return validGpsSource(gpsSource);
    }

    public boolean isGpsEnabled() {
        return !GPS_SRC_OFF.equals(getEffectiveGpsSource());
    }

    public boolean isGpsUsbMode() {
        return isGpsUsbSource(getEffectiveGpsSource());
    }

    public boolean isGpsWifiMode() {
        return GPS_SRC_WIFI.equals(getEffectiveGpsSource());
    }

    public static boolean isLegacyGpsUsbChip(String s) {
        if (s == null) return false;
        String t = s.trim();
        return GPS_SRC_USB_FTDI.equalsIgnoreCase(t)
                || GPS_SRC_USB_CP2102.equalsIgnoreCase(t)
                || GPS_SRC_USB_UBLOX.equalsIgnoreCase(t);
    }

    public static String validGpsUsbDevicePath(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.length() == 0) return "";
        String low = t.toLowerCase();
        // Never allow redirecting GPS driver/reader onto internal Cinterion modem (/dev/serusb1..4)
        if (low.startsWith("/dev/serusb")) return "";
        return t;
    }

    public static String validGpsUsbChip(String s) {
        if (s == null) return GPS_SRC_USB_FTDI;
        String t = s.trim();
        if (GPS_SRC_USB_CP2102.equalsIgnoreCase(t)) return GPS_SRC_USB_CP2102;
        if (GPS_SRC_USB_UBLOX.equalsIgnoreCase(t)) return GPS_SRC_USB_UBLOX;
        return GPS_SRC_USB_FTDI;
    }

    public static String formatGpsUsbChipShort(String chip) {
        String v = validGpsUsbChip(chip);
        if (GPS_SRC_USB_CP2102.equals(v)) return "CP2102";
        if (GPS_SRC_USB_UBLOX.equals(v)) return "u-blox";
        return "FTDI";
    }

    public static String validGpsSource(String s) {
        if (s == null) return GPS_SRC_OFF;
        String t = s.trim();
        if (GPS_SRC_USB.equalsIgnoreCase(t) || isLegacyGpsUsbChip(t)) return GPS_SRC_USB;
        if (GPS_SRC_WIFI.equalsIgnoreCase(t)) return GPS_SRC_WIFI;
        return GPS_SRC_OFF;
    }

    public static boolean isGpsUsbSource(String s) {
        return GPS_SRC_USB.equals(validGpsSource(s));
    }

    public static String stepGpsSource(String cur, int step) {
        String valid = validGpsSource(cur);
        int idx = 0;
        for (int i = 0; i < GPS_SOURCE_OPTIONS.length; i++) {
            if (GPS_SOURCE_OPTIONS[i].equals(valid)) { idx = i; break; }
        }
        int next = (idx + step) % GPS_SOURCE_OPTIONS.length;
        if (next < 0) next += GPS_SOURCE_OPTIONS.length;
        return GPS_SOURCE_OPTIONS[next];
    }

    public static String formatGpsSourceLabel(String s) {
        String v = validGpsSource(s);
        if (GPS_SRC_USB.equals(v)) return "AMI USB";
        if (GPS_SRC_WIFI.equals(v)) return "Wi-Fi";
        return "Off";
    }

    public static String validGpsUsbRateInit(String s) {
        if (s == null) return GPS_INIT_FLASH;
        String t = s.trim();
        if (GPS_INIT_10HZ.equalsIgnoreCase(t)) return GPS_INIT_10HZ;
        if (GPS_INIT_25HZ.equalsIgnoreCase(t)) return GPS_INIT_25HZ;
        return GPS_INIT_FLASH;
    }

    public static String stepGpsUsbRateInit(String cur, int step) {
        String valid = validGpsUsbRateInit(cur);
        int idx = 0;
        for (int i = 0; i < GPS_INIT_OPTIONS.length; i++) {
            if (GPS_INIT_OPTIONS[i].equals(valid)) { idx = i; break; }
        }
        int next = (idx + step) % GPS_INIT_OPTIONS.length;
        if (next < 0) next += GPS_INIT_OPTIONS.length;
        return GPS_INIT_OPTIONS[next];
    }

    public static String formatGpsUsbRateInitLabel(String s) {
        String v = validGpsUsbRateInit(s);
        if (GPS_INIT_10HZ.equals(v)) return "10 Hz (RAM)";
        if (GPS_INIT_25HZ.equals(v)) return "25 Hz (RAM)";
        return "Use Flash (RO)";
    }

    public static int validGpsUsbBaud(int baud) {
        for (int i = 0; i < GPS_USB_BAUD_OPTIONS.length; i++) {
            if (GPS_USB_BAUD_OPTIONS[i] == baud) return baud;
        }
        return 0;
    }

    public static int stepGpsUsbBaud(int cur, int step) {
        int valid = validGpsUsbBaud(cur);
        int idx = 0;
        for (int i = 0; i < GPS_USB_BAUD_OPTIONS.length; i++) {
            if (GPS_USB_BAUD_OPTIONS[i] == valid) { idx = i; break; }
        }
        int next = (idx + step) % GPS_USB_BAUD_OPTIONS.length;
        if (next < 0) next += GPS_USB_BAUD_OPTIONS.length;
        return GPS_USB_BAUD_OPTIONS[next];
    }

    public static String formatGpsUsbBaudLabel(int baud) {
        int v = validGpsUsbBaud(baud);
        if (v == 0) return "Auto";
        return String.valueOf(v);
    }

    public static int validPostPullDurationSec(int sec) {
        if (sec <= 0) return 8;
        if (sec < 3) return 3;
        if (sec > 30) return 30;
        return sec;
    }

    public long getPostPullDurationMs() {
        return (long) validPostPullDurationSec(postPullDurationSec) * 1000L;
    }

    public static int validOilReadyTempF(int tempF) {
        if (tempF < 100) return 100;
        if (tempF > 210) return 210;
        return ((tempF + 2) / 5) * 5;
    }

    public static String formatShiftLightModeLabel(String s) {
        String valid = validShiftLightMode(s);
        if (SHIFT_MODE_ON.equals(valid)) return "On (Top Center)";
        if (SHIFT_MODE_OFF.equals(valid)) return "Off";
        return "Auto (M-Detection)";
    }

    public static String formatMiniShiftModeLabel(boolean top, boolean bot) {
        if (top && bot) return "Both";
        if (top) return "Top";
        if (bot) return "Bottom";
        return "Off";
    }

    public static String formatShiftSummary(Ds1Config cfg) {
        if (cfg == null) return "Auto Only";
        boolean a = cfg.autoManualShiftEnabled;
        boolean t = cfg.miniTopShiftEnabled;
        boolean b = cfg.miniBottomShiftEnabled;
        if (a && t && b) return "Auto + Top + Bot";
        if (a && t) return "Auto + Top";
        if (a && b) return "Auto + Bot";
        if (a) return "Auto Only";
        if (t && b) return "Top + Bot";
        if (t) return "Top Mini";
        if (b) return "Bot Mini";
        return "Off";
    }

    public static String validKnockSource(String s) {
        if (KNOCK_SRC_AVG.equalsIgnoreCase(s)) return KNOCK_SRC_AVG;
        return KNOCK_SRC_WORST;
    }

    public static String formatKnockSourceLabel(String s) {
        return KNOCK_SRC_AVG.equals(validKnockSource(s)) ? "Average" : "Highest Cyl";
    }

    public static String validGaugeMetric(String s, String def) {
        if (s != null) {
            String t = s.trim().toLowerCase();
            for (int i = 0; i < GAUGE_METRICS.length; i++) {
                if (GAUGE_METRICS[i].equals(t)) return GAUGE_METRICS[i];
            }
        }
        return (def != null) ? def : GAUGE_METRICS[0];
    }

    public static String stepGaugeMetric(String cur, int step) {
        String valid = validGaugeMetric(cur, GAUGE_METRICS[0]);
        int idx = 0;
        for (int i = 0; i < GAUGE_METRICS.length; i++) {
            if (GAUGE_METRICS[i].equals(valid)) { idx = i; break; }
        }
        int n = GAUGE_METRICS.length;
        int next = (idx + step) % n;
        if (next < 0) next += n;
        return GAUGE_METRICS[next];
    }

    public static String formatGaugeMetricName(String s) {
        String m = validGaugeMetric(s, GAUGE_METRICS[0]);
        if ("lambda".equals(m)) return "Lambda / AFR";
        if ("knk".equals(m)) return "Knock Retard";
        if ("hpf".equals(m)) return "HPFP Fuel Press";
        if ("lpf".equals(m)) return "LPFP Fuel Press";
        if ("wgd".equals(m)) return "Wastegate Duty";
        if ("ign".equals(m)) return "Ignition Timing";
        if ("iat".equals(m)) return "Charge Air (IAT)";
        if ("oil".equals(m)) return "Engine Oil Temp";
        if ("cool".equals(m)) return "Coolant Temp";
        if ("gbox".equals(m)) return "Gearbox Oil Temp";
        if ("stft".equals(m)) return "STFT Trim (Max)";
        if ("load".equals(m)) return "Engine Load";
        if ("batt".equals(m)) return "Battery Voltage";
        if ("tgt".equals(m)) return "Target Boost";
        if ("hp".equals(m)) return "Est. Horsepower";
        if ("tq".equals(m)) return "Est. Torque";
        if ("map".equals(m)) return "MAP Slot";
        if ("launch".equals(m)) return "Launch Control";
        return "Lambda / AFR";
    }

    public static int validGaugeCount(int gc) {
        return (gc == 5 || gc == 6) ? gc : 4;
    }

    public static int stepGaugeCount(int cur, int step) {
        int[] opts = new int[] { 4, 5, 6 };
        int v = validGaugeCount(cur);
        int idx = 0;
        for (int i = 0; i < opts.length; i++) {
            if (opts[i] == v) { idx = i; break; }
        }
        int next = (idx + step) % opts.length;
        if (next < 0) next += opts.length;
        return opts[next];
    }

    public String[] getGaugeSlotsForCount(int count) {
        int vc = validGaugeCount(count);
        if (vc == 6) return gaugeSlots6;
        if (vc == 5) return gaugeSlots5;
        return gaugeSlots4;
    }

    public static String[] getDefaultGaugeSlotsForCount(int count) {
        int vc = validGaugeCount(count);
        if (vc == 6) return DEFAULT_GAUGE_SLOTS_6;
        if (vc == 5) return DEFAULT_GAUGE_SLOTS_5;
        return DEFAULT_GAUGE_SLOTS_4;
    }

    public void resetDefaultGaugeSlots(int count) {
        if (count == 6) {
            for (int i = 0; i < 6; i++) gaugeSlots6[i] = DEFAULT_GAUGE_SLOTS_6[i];
        } else if (count == 5) {
            for (int i = 0; i < 5; i++) gaugeSlots5[i] = DEFAULT_GAUGE_SLOTS_5[i];
        } else {
            for (int i = 0; i < 4; i++) gaugeSlots4[i] = DEFAULT_GAUGE_SLOTS_4[i];
        }
    }

    public static String validChronoSpeedSource(String s) {
        if (CHRONO_SRC_ECU.equalsIgnoreCase(s)) return CHRONO_SRC_ECU;
        return CHRONO_SRC_AUTO;
    }

    public static String validCalGpsSource(String s) {
        if (CAL_GPS_EXT.equalsIgnoreCase(s)) return CAL_GPS_EXT;
        if (CAL_GPS_CAR.equalsIgnoreCase(s)) return CAL_GPS_CAR;
        return CAL_GPS_AUTO;
    }

    public static String stepCalGpsSource(String cur, int step) {
        String[] opts = new String[] { CAL_GPS_AUTO, CAL_GPS_EXT, CAL_GPS_CAR };
        String valid = validCalGpsSource(cur);
        int idx = 0;
        for (int i = 0; i < opts.length; i++) {
            if (opts[i].equals(valid)) { idx = i; break; }
        }
        int next = (idx + step) % opts.length;
        if (next < 0) next += opts.length;
        return opts[next];
    }

    public static String formatCalGpsSourceLabel(String s) {
        String valid = validCalGpsSource(s);
        if (CAL_GPS_EXT.equals(valid)) return "External GPS";
        if (CAL_GPS_CAR.equals(valid)) return "Car GPS";
        return "Auto (Ext>Car)";
    }

    public static double clampTireFactor(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return 1.000;
        double c = clampDouble(v, TIRE_FACTOR_MIN, TIRE_FACTOR_MAX);
        return Math.round(c * 1000.0) / 1000.0;
    }

    public static String formatTireFactor(double v) {
        int m = (int) Math.round(clampTireFactor(v) * 1000.0);
        int whole = m / 1000;
        int frac = m % 1000;
        if (frac < 10) return whole + ".00" + frac;
        if (frac < 100) return whole + ".0" + frac;
        return whole + "." + frac;
    }

    public static int clampLaunchUnlockNm(int nm) {
        if (nm < MIN_LAUNCH_UNLOCK_NM) return 0;
        if (nm >= MAX_LAUNCH_UNLOCK_NM) return MAX_LAUNCH_UNLOCK_NM;
        int rounded = ((nm + (STEP_LAUNCH_UNLOCK_NM / 2)) / STEP_LAUNCH_UNLOCK_NM) * STEP_LAUNCH_UNLOCK_NM;
        if (rounded < MIN_LAUNCH_UNLOCK_NM) return 0;
        if (rounded > MAX_LAUNCH_UNLOCK_NM) return MAX_LAUNCH_UNLOCK_NM;
        return rounded;
    }

    public static int launchUnlockNmToRaw(int nm) {
        int safe = clampLaunchUnlockNm(nm);
        int raw = (safe == 0) ? 0 : (safe / 10);
        if (raw != 0 && (raw < 48 || raw > 70)) return 0;
        return raw;
    }

    public static int launchUnlockSlot(int nm) {
        int safe = clampLaunchUnlockNm(nm);
        return (safe == 0) ? 0 : (1 + ((safe - MIN_LAUNCH_UNLOCK_NM) / STEP_LAUNCH_UNLOCK_NM));
    }

    public static String validLaunchActivationMode(String s) {
        if (s != null) {
            String t = s.trim().toLowerCase();
            if (LAUNCH_ACT_MANUAL.equals(t)) return LAUNCH_ACT_MANUAL;
            if (LAUNCH_ACT_PERSISTENT.equals(t)) return LAUNCH_ACT_PERSISTENT;
        }
        return LAUNCH_ACT_OFF;
    }

    public static String stepLaunchActivationMode(String cur, int step) {
        String[] modes = new String[] { LAUNCH_ACT_OFF, LAUNCH_ACT_MANUAL, LAUNCH_ACT_PERSISTENT };
        String v = validLaunchActivationMode(cur);
        int idx = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(v)) { idx = i; break; }
        }
        int next = (idx + step) % modes.length;
        if (next < 0) next += modes.length;
        return modes[next];
    }

    public static String formatLaunchActivationMode(String s) {
        String v = validLaunchActivationMode(s);
        if (LAUNCH_ACT_OFF.equals(v)) return "Off";
        if (LAUNCH_ACT_PERSISTENT.equals(v)) return "On (Auto)";
        return "Manual (1-Run)";
    }

    public static String formatLaunchActivationShort(String s) {
        String v = validLaunchActivationMode(s);
        if (LAUNCH_ACT_OFF.equals(v)) return "OFF";
        if (LAUNCH_ACT_PERSISTENT.equals(v)) return "AUTO";
        return "MAN";
    }

    public static int stepLaunchUnlockNm(int curNm, int delta) {
        int v = clampLaunchUnlockNm(curNm);
        int steps = Math.abs(delta);
        for (int i = 0; i < steps; i++) {
            if (delta > 0) {
                if (v == 0) {
                    v = MAX_LAUNCH_UNLOCK_NM; // 700 Nm (Softest active)
                } else {
                    v -= STEP_LAUNCH_UNLOCK_NM;
                    if (v < MIN_LAUNCH_UNLOCK_NM) v = MIN_LAUNCH_UNLOCK_NM; // 480 Nm (Most aggressive)
                }
            } else {
                if (v == 0) {
                    v = 0;
                } else if (v >= MAX_LAUNCH_UNLOCK_NM) {
                    v = 0; // Back to Stock (6 mph)
                } else {
                    v += STEP_LAUNCH_UNLOCK_NM;
                }
            }
        }
        return clampLaunchUnlockNm(v);
    }

    public static String formatLaunchUnlockNm(int nm) {
        int safe = clampLaunchUnlockNm(nm);
        if (safe == 0) return "Stock (6 mph)";
        if (safe >= 600) return "Soft (" + safe + " Nm)";
        if (safe >= 510) return "Quick (" + safe + " Nm)";
        return "Instant (" + safe + " Nm)";
    }

    public static String formatLaunchModeShort(int unlockNm, int boostNm) {
        int idx = matchLaunchModeIndex(unlockNm, boostNm);
        if (idx == 0) return "Street";
        if (idx == 1) return "Sport";
        if (idx == 2) return "Drag";
        if (idx == 3) return "Max";
        return "Custom";
    }

    public static int matchLaunchModeIndex(int unlockNm, int boostNm) {
        int u = clampLaunchUnlockNm(unlockNm);
        int b = clampLaunchBoostNm(boostNm);
        for (int i = 0; i < LAUNCH_MODE_NAMES.length; i++) {
            if (LAUNCH_MODE_UNLOCK_NM[i] == u && LAUNCH_MODE_BOOST_NM[i] == b) {
                return i;
            }
        }
        return -1;
    }

    public static String formatLaunchModeName(int unlockNm, int boostNm) {
        int idx = matchLaunchModeIndex(unlockNm, boostNm);
        return (idx >= 0) ? LAUNCH_MODE_NAMES[idx] : "Custom";
    }

    public static int nextLaunchModeIndex(int unlockNm, int boostNm) {
        int idx = matchLaunchModeIndex(unlockNm, boostNm);
        return (idx >= 0) ? ((idx + 1) % LAUNCH_MODE_NAMES.length) : 0;
    }

    public static int clampLaunchBoostNm(int nm) {
        if (nm <= MIN_LAUNCH_BOOST_NM) return MIN_LAUNCH_BOOST_NM;
        if (nm >= MAX_LAUNCH_BOOST_NM) return MAX_LAUNCH_BOOST_NM;
        int rounded = ((nm + (STEP_LAUNCH_BOOST_NM / 2)) / STEP_LAUNCH_BOOST_NM) * STEP_LAUNCH_BOOST_NM;
        if (rounded < MIN_LAUNCH_BOOST_NM) return MIN_LAUNCH_BOOST_NM;
        if (rounded > MAX_LAUNCH_BOOST_NM) return MAX_LAUNCH_BOOST_NM;
        return rounded;
    }

    public static int nextLaunchBoostPreset(int curNm) {
        int c = clampLaunchBoostNm(curNm);
        for (int i = 0; i < LAUNCH_BOOST_PRESETS.length; i++) {
            if (LAUNCH_BOOST_PRESETS[i] > c) return LAUNCH_BOOST_PRESETS[i];
        }
        return LAUNCH_BOOST_PRESETS[0];
    }

    public static String formatLaunchBoostTier(int nm) {
        int c = clampLaunchBoostNm(nm);
        if (c == 0) return "Off (0 Nm)";
        if (c <= 175) return "Soft (~3-6 psi)";
        if (c <= 325) return "Medium (~9-12 psi)";
        if (c <= 500) return "Strip (~14-18 psi)";
        return "Max (600 Nm)";
    }

    public static int clampMapSlot(int s) {
        if (s < 0) return 0;
        if (s > 7) return 7;
        return s;
    }

    public static int clampFailoverLoadMinPct(int pct) {
        int rounded = ((pct + 2) / 5) * 5;
        if (rounded < 100) return 100;
        if (rounded > 160) return 160;
        return rounded;
    }

    public static int clampFailoverRpmMin(int rpm) {
        int rounded = ((rpm + 50) / 100) * 100;
        if (rounded < 2000) return 2000;
        if (rounded > 3500) return 3500;
        return rounded;
    }

    public static int clampFailoverTimeMs(int ms) {
        int rounded = ((ms + 50) / 100) * 100;
        if (rounded < 100) return 100;
        if (rounded > 3000) return 3000;
        return rounded;
    }

    public static double clampFailoverThreshold(double v, double minOn, double maxOn) {
        if (Double.isNaN(v) || Double.isInfinite(v) || v <= 0.0) return 0.0;
        if (v < minOn) return minOn;
        if (v > maxOn) return maxOn;
        return Math.round(v * 10.0) / 10.0;
    }

    public static double stepOptionalThreshold(double cur, int delta, double minOn, double maxOn, double step) {
        if (delta == 0) return clampFailoverThreshold(cur, minOn, maxOn);
        double v = clampFailoverThreshold(cur, minOn, maxOn);
        if (delta > 0) {
            if (v <= 0.0) return Math.round(minOn * 10.0) / 10.0;
            double next = v + (delta * step);
            if (next > maxOn) next = maxOn;
            return Math.round(next * 10.0) / 10.0;
        }
        if (v <= 0.0) return 0.0;
        double next = v + (delta * step);
        if (next < minOn - 0.001) return 0.0;
        return Math.round(next * 10.0) / 10.0;
    }

    public void resetMapFailoverDefaults() {
        mapFailoverEnabled = false;
        mapFailoverTarget = 0;
        failoverLoadMinPct = 135;
        failoverRpmMin = 3000;
        failoverKnockSource = KNOCK_SRC_WORST;
        failoverKnockInstantDeg = 7.5;
        failoverKnockTimedDeg = 6.0;
        failoverKnockTimeMs = 1000;
        failoverLpfpInstantBar = 3.8;
        failoverLpfpTimedBar = 4.2;
        failoverLpfpTimeMs = 1000;
        failoverHpfpDeficitInstantMpa = 3.5;
        failoverHpfpDeficitTimedMpa = 2.5;
        failoverHpfpTimeMs = 700;
    }

    private static double clampDouble(double v, double min, double max) {
        if (Double.isNaN(v)) return min;
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }

    private static int parseInt(String s, int def, int min, int max) {
        if (s == null) return def;
        try {
            int v = Integer.parseInt(s.trim());
            return (v < min || v > max) ? def : v;
        } catch (Throwable t) {
            return def;
        }
    }

    private static double parseDouble(String s, double def) {
        if (s == null) return def;
        try {
            return Double.parseDouble(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }
}
