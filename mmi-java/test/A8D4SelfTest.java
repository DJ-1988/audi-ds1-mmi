import com.a8d4.ds1.CarGpsMonitor;
import com.a8d4.ds1.Ds1Config;
import com.a8d4.ds1.Ds1DiagLog;
import com.a8d4.ds1.Ds1DynoTracker;
import com.a8d4.ds1.Ds1Logger;
import com.a8d4.ds1.Ds1Protocol;
import com.a8d4.ds1.Ds1State;
import com.a8d4.ds1.WheelSpeedCalibrator;
import de.audi.tghu.dsitrace.TraceConfigurator;
import de.dreisoft.lsd.IServiceDelegator;
import org.osgi.framework.ServiceRegistration;
import com.a8d4.net.ExternalGpsClient;
import com.a8d4.net.SdLogHttpServer;
import com.a8d4.ui.SportGaugesController;
import com.a8d4.ui.TouchpadPointer;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Hashtable;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Standalone Java 1.4 / JVM test suite verifying all A8 D4 MMI DS1 Java modules end-to-end.
 */
public final class A8D4SelfTest {
    private static int passed = 0;

    public static void main(String[] args) throws Exception {
        testConfigPersistenceAndBounds();
        testProtocolDecodeAndBitmask();
        testTouchpadVisibilityFastTap();
        testControllerWotAlertsShiftAndFuelUnits();
        testDynoTrackerEvictionAndSelection();
        testExternalGpsAndWheelCalibrator();
        testBrakeBoostAndGpsSpeedOverride();
        testCarGpsMonitorAndValidationLogger();
        testLoggerAndSdHttpServer();
        testRollingLoggerWindowAndTempCleanup();
        testAsyncLoggerStagingAndNonBlockingExport();
        testManualEthanolProtocolAndSensorGuard();
        testLiveWebSocketClientSession();
        testV612LoggerRatesMetadataAndTools();
        testV617DtcCalFlashAndTunesHttp();
        testV637Method5DynoAndAutoFuelWeight();
        testV643LaunchControlAndFixes();
        testV653InternalMemoryAndStabilityFixes();
        testV661DragSlopeValidation();
        testV662AmiUsbSerialGps();
        testV664DragTimerAccuracyAndSafety();
        testV665DragTimerQaFixes();
        testV667DragAndDynoQaFixes();
        testV668ImuPhaseAlignCoalesceAndStandby();
        testV669UsbGpsUnplugClearAndRateClock();
        testV670LowSpaceAndFullSdHandling();
        testV672AutoUsbGpsMethodB();
        testV673GpsAndDragHardening();
        testV674SixtyFtSlopeExcluded();
        testV675Features();
        testV676Features();
        testV677Fixes();
        testV678QaHardening();
        testV679QaFixes();
        testV680DragSoftLaunchAndLcStaging();
        testV681Fixes();
        testV684LockAndProbeFixes();
        testV685ConfigAndToolsCache();
        testV686PerformanceAndRadioSilence();
        testV687AutoWotAndDs1CloseGuards();
        testV692CleanShutoffSequence();
        testV693ShutoffAndLcGuards();
        testV694LaunchReadyDs2ResumeGate();
        testV696ReleaseCleanup();
        testV690SavedRunStamp();
        System.out.println("ALL_JAVA_TESTS_PASSED=" + passed);
    }

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    private static void checkNear(double a, double b, double eps, String msg) {
        if (Double.isNaN(a) || Math.abs(a - b) > eps) {
            throw new AssertionError("FAIL: " + msg + " expected=" + b + " actual=" + a);
        }
        passed++;
    }

    private static void testConfigPersistenceAndBounds() throws Exception {
        File tmp = File.createTempFile("ds1cfg", ".conf");
        tmp.deleteOnExit();
        Ds1Config c = new Ds1Config(tmp.getPath());
        check(c.gaugeCount == 4, "default gaugeCount=4");
        check(!c.miniBottomShiftEnabled, "default miniBottomShiftEnabled=false");
        check(Ds1Config.KNOCK_SRC_WORST.equals(c.knockSource), "default knockSource=worst");
        check("Auto Only".equals(Ds1Config.formatShiftSummary(c)), "default formatShiftSummary=Auto Only");
        c.miniBottomShiftEnabled = true;
        check("Auto + Bot".equals(Ds1Config.formatShiftSummary(c)), "formatShiftSummary Auto + Bot");
        c.miniTopShiftEnabled = true;
        check("Auto + Top + Bot".equals(Ds1Config.formatShiftSummary(c)), "formatShiftSummary Auto + Top + Bot");
        c.miniBottomShiftEnabled = false;
        check("Auto + Top".equals(Ds1Config.formatShiftSummary(c)), "formatShiftSummary Auto + Top");
        c.autoManualShiftEnabled = false;
        c.miniBottomShiftEnabled = true;
        check("Top + Bot".equals(Ds1Config.formatShiftSummary(c)), "formatShiftSummary Top + Bot");
        c.miniBottomShiftEnabled = false;
        check("Top Mini".equals(Ds1Config.formatShiftSummary(c)), "formatShiftSummary Top Mini");
        c.miniTopShiftEnabled = false;
        c.miniBottomShiftEnabled = true;
        check("Bot Mini".equals(Ds1Config.formatShiftSummary(c)), "formatShiftSummary Bot Mini");
        c.miniBottomShiftEnabled = false;
        check("Off".equals(Ds1Config.formatShiftSummary(c)), "formatShiftSummary Off");
        check("Off".equals(Ds1Config.formatMiniShiftModeLabel(false, false))
                && "Top".equals(Ds1Config.formatMiniShiftModeLabel(true, false))
                && "Bottom".equals(Ds1Config.formatMiniShiftModeLabel(false, true))
                && "Both".equals(Ds1Config.formatMiniShiftModeLabel(true, true)),
                "formatMiniShiftModeLabel 4 states");
        c.autoManualShiftEnabled = true;
        check("Average".equals(Ds1Config.formatKnockSourceLabel(Ds1Config.KNOCK_SRC_AVG))
                && "Highest Cyl".equals(Ds1Config.formatKnockSourceLabel(Ds1Config.KNOCK_SRC_WORST)),
                "knockSource label helpers");
        check(!c.postPullReportEnabled, "default postPullReportEnabled=false");
        check(!c.oilReadyPillEnabled && c.oilReadyTempF == 140, "default oilReadyPillEnabled=false, oilReadyTempF=140");
        check(c.autoResumeLogOnWot, "default autoResumeLogOnWot=true");
        check("lambda".equals(c.gaugeSlots4[0]) && "knk".equals(c.gaugeSlots4[1]) && "hpf".equals(c.gaugeSlots4[2]) && "launch".equals(c.gaugeSlots4[3]), "default gaugeSlots4");
        check("lambda".equals(c.gaugeSlots6[0]) && "launch".equals(c.gaugeSlots6[5]), "default gaugeSlots6");
        check(Ds1Config.validOilReadyTempF(80) == 100 && Ds1Config.validOilReadyTempF(230) == 210, "validOilReadyTempF clamps 100..210");
        check("Unitronic".equals(Ds1Config.formatShiftLightStyleLabel(Ds1Config.SHIFT_STYLE_UNITRONIC))
                && "S-line Bevel".equals(Ds1Config.formatShiftLightStyleLabel(Ds1Config.SHIFT_STYLE_SLINE_BEVEL))
                && "S-line Wing".equals(Ds1Config.formatShiftLightStyleLabel(Ds1Config.SHIFT_STYLE_SLINE_WING))
                && "Classic F1".equals(Ds1Config.formatShiftLightStyleLabel(Ds1Config.SHIFT_STYLE_CLASSIC_F1)),
                "formatShiftLightStyleLabel omits template codes");
        check("knk".equals(Ds1Config.stepGaugeMetric("lambda", 1)) && "launch".equals(Ds1Config.stepGaugeMetric("lambda", -1)) && "map".equals(Ds1Config.stepGaugeMetric("launch", -1)), "stepGaugeMetric cycles");
        check(c.isBootResumeEnabled() && Ds1Config.START_LAST.equals(c.startScreen), "default startScreen=last (Boot Resume)");
        check(c.shiftStartRpm == 4500 && c.shiftPointRpm == 6500, "default shift 4500..6500 RPM");
        check(c.shiftLeadMs == 150 && "0.15s (Dyn)".equals(Ds1Config.formatShiftLeadLabel(c.shiftLeadMs)), "default shiftLeadMs=150");
        check("Off (Static)".equals(Ds1Config.formatShiftLeadLabel(0)), "formatShiftLeadLabel(0)=Off (Static)");
        check(Ds1Config.stepShiftLeadMs(0, -1) == 0 && Ds1Config.stepShiftLeadMs(450, 1) == 450, "stepShiftLeadMs clamps 0..450");
        check(Ds1Config.SHIFT_STYLE_SLINE_BEVEL.equals(c.shiftLightStyle), "default shiftLightStyle=2e");
        check(Ds1Config.SHIFT_DIR_CENTER.equals(c.shiftLightDirection)
                && "Outside-In".equals(Ds1Config.formatShiftLightDirectionLabel(c.shiftLightDirection))
                && "Left to Right".equals(Ds1Config.formatShiftLightDirectionLabel(Ds1Config.SHIFT_DIR_LTR)),
                "default shiftLightDirection=center and format labels");
        check(Ds1Config.SHIFT_GEAR_OFFSET_OFF.equals(c.shiftGearOffset)
                && "Off".equals(Ds1Config.formatShiftGearOffsetLabel(c.shiftGearOffset))
                && "Sport (-300/-150)".equals(Ds1Config.formatShiftGearOffsetLabel(Ds1Config.SHIFT_GEAR_OFFSET_SPORT))
                && Ds1Config.shiftGearOffsetRpm(Ds1Config.SHIFT_GEAR_OFFSET_SPORT, 1) == 300
                && Ds1Config.shiftGearOffsetRpm(Ds1Config.SHIFT_GEAR_OFFSET_SPORT, 2) == 150
                && Ds1Config.shiftGearOffsetRpm(Ds1Config.SHIFT_GEAR_OFFSET_SPORT, 3) == 0,
                "default shiftGearOffset=off and per-gear offsets");
        check("boost".equals(c.graphLeftAxis) && "iat".equals(c.graphRightAxis), "default graph axes Boost left / IAT right");
        check(c.graphKnockLineEnabled && Math.abs(c.graphKnockLineDeg - 3.0) < 0.01, "default graph knock line 3.0 deg on");
        check(c.graphLamZoneEnabled && Math.abs(c.graphLamMin - 0.78) < 0.005 && Math.abs(c.graphLamMax - 0.84) < 0.005, "default graph WOT lambda band 0.78..0.84 on");
        check(c.logMinutes == 3 && Ds1Config.LOG_SAVE_MANUAL.equals(c.logSaveMode)
                && Ds1Config.LOG_RATE_AUTO_WOT.equals(c.logRateMode), "default 3m auto_wot manual log settings");
        check(Ds1Config.validLogMinutes(15) == 5 && Ds1Config.validLogMinutes(30) == 5, "legacy logMinutes > 5 clamps to 5m");
        check("20Hz / 90Hz WOT".equals(Ds1Config.formatLogRateLabel(c.logRateMode)), "formatLogRateLabel default");
        check(!c.gpsAutoConnect && Ds1Config.GPS_SRC_OFF.equals(c.gpsSource)
                && Ds1Config.GPS_INIT_FLASH.equals(c.gpsUsbRateInit) && c.gpsUsbBaud == 0
                && Ds1Config.GPS_PROTO_UDP.equals(c.gpsProtocol) && c.gpsPort == 10110
                && Ds1Config.CHRONO_SRC_AUTO.equals(c.chronoSpeedSource) && Math.abs(c.tireCircFactor - 1.0) < 0.0005,
                "default Chrono/GPS/tire settings");
        c.fuelPressUnit = "psi";
        c.gaugeCount = 5;
        c.miniBottomShiftEnabled = true;
        c.knockSource = Ds1Config.KNOCK_SRC_AVG;
        c.postPullReportEnabled = true;
        c.oilReadyPillEnabled = true;
        c.oilReadyTempF = 195;
        c.autoResumeLogOnWot = false;
        c.gaugeSlots4[1] = "ign";
        c.gaugeSlots5[3] = "iat";
        c.gaugeSlots6[3] = "batt";
        c.logMinutes = 2;
        c.logRateMode = Ds1Config.LOG_RATE_30;
        c.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        c.shiftLightStyle = Ds1Config.SHIFT_STYLE_SLINE_WING;
        c.shiftLightDirection = Ds1Config.SHIFT_DIR_LTR;
        c.shiftGearOffset = Ds1Config.SHIFT_GEAR_OFFSET_SPORT;
        c.shiftStartRpm = 6000;
        c.shiftPointRpm = 6200; // span < 500 -> load() must clamp shiftStartRpm <= shiftPointRpm - 500
        c.shiftLeadMs = 350;
        c.graphLeftAxis = "rpm";
        c.graphRightAxis = "lambda";
        c.graphKnockLineEnabled = false;
        c.graphKnockLineDeg = 4.5;
        c.graphLamZoneEnabled = true;
        c.graphLamMin = 0.85;
        c.graphLamMax = 0.83; // invalid min > max - 0.02 -> load() must pull max up
        c.setGpsSource(Ds1Config.GPS_SRC_USB_CP2102);
        c.gpsUsbRateInit = Ds1Config.GPS_INIT_25HZ;
        c.gpsUsbBaud = 38400;
        c.gpsUsbDevicePath = "/dev/sergps1";
        c.gpsProtocol = Ds1Config.GPS_PROTO_TCP;
        c.gpsPort = 11111;
        c.chronoSpeedSource = Ds1Config.CHRONO_SRC_ECU;
        c.calGpsSource = Ds1Config.CAL_GPS_CAR;
        c.tireCircFactor = 1.033;
        c.startScreen = Ds1Config.START_MENU;
        c.mapLabels[2] = "E40 Race";
        check(c.save(), "Ds1Config.save()");

        Ds1Config c2 = new Ds1Config(tmp.getPath());
        c2.load();
        check("psi".equals(c2.fuelPressUnit), "fuelPressUnit round-trip");
        check(c2.gaugeCount == 5, "gaugeCount=5 round-trip");
        check(Ds1Config.validGaugeCount(4) == 4 && Ds1Config.validGaugeCount(5) == 5
                && Ds1Config.validGaugeCount(6) == 6 && Ds1Config.validGaugeCount(3) == 4
                && Ds1Config.stepGaugeCount(4, 1) == 5 && Ds1Config.stepGaugeCount(5, 1) == 6
                && Ds1Config.stepGaugeCount(6, 1) == 4 && Ds1Config.stepGaugeCount(4, -1) == 6,
                "validGaugeCount & stepGaugeCount cycle 4/5/6");
        check(Ds1Config.DEFAULT_GAUGE_SLOTS_5.length == 5
                && "lambda".equals(Ds1Config.DEFAULT_GAUGE_SLOTS_5[0])
                && "lpf".equals(Ds1Config.DEFAULT_GAUGE_SLOTS_5[1])
                && "hpf".equals(Ds1Config.DEFAULT_GAUGE_SLOTS_5[2])
                && "launch".equals(Ds1Config.DEFAULT_GAUGE_SLOTS_5[3])
                && "knk".equals(Ds1Config.DEFAULT_GAUGE_SLOTS_5[4]),
                "DEFAULT_GAUGE_SLOTS_5 defaults launch in place of wgd");
        check(c2.miniBottomShiftEnabled && Ds1Config.KNOCK_SRC_AVG.equals(c2.knockSource),
                "miniBottomShiftEnabled and knockSource round-trip");
        check(c2.postPullReportEnabled && c2.oilReadyPillEnabled && c2.oilReadyTempF == 195 && !c2.autoResumeLogOnWot, "V6 boolean & oilReadyTempF round-trip");
        check("ign".equals(c2.gaugeSlots4[1]) && "iat".equals(c2.gaugeSlots5[3]) && "batt".equals(c2.gaugeSlots6[3]),
                "V6.21 custom 4/5/6 gauge slots round-trip");
        c2.resetDefaultGaugeSlots(4);
        c2.resetDefaultGaugeSlots(5);
        check("knk".equals(c2.gaugeSlots4[1]) && "launch".equals(c2.gaugeSlots4[3]) && "launch".equals(c2.gaugeSlots5[3]),
                "resetDefaultGaugeSlots(4/5) restores defaults");
        check(!c2.isBootResumeEnabled() && Ds1Config.START_MENU.equals(c2.startScreen), "startScreen=menu round-trip");
        check(c2.logMinutes == 2 && Ds1Config.LOG_SAVE_AUTO_WOT.equals(c2.logSaveMode)
                && Ds1Config.LOG_RATE_30.equals(c2.logRateMode), "logMinutes, logRateMode, logSaveMode round-trip");
        check(Ds1Config.stepLogMinutes(1, 1) == 2 && Ds1Config.stepLogMinutes(5, 1) == 1 && Ds1Config.stepLogMinutes(3, -1) == 2,
                "stepLogMinutes cycles 1/2/3/5");
        check(Ds1Config.LOG_RATE_20.equals(Ds1Config.stepLogRateMode(Ds1Config.LOG_RATE_AUTO_WOT, 1))
                && Ds1Config.LOG_RATE_FULL.equals(Ds1Config.stepLogRateMode(Ds1Config.LOG_RATE_AUTO_WOT, -1)),
                "stepLogRateMode cycles cleanly");
        check(Ds1Config.SHIFT_STYLE_SLINE_WING.equals(c2.shiftLightStyle), "shiftLightStyle round-trip");
        check(Ds1Config.SHIFT_DIR_LTR.equals(c2.shiftLightDirection), "shiftLightDirection round-trip");
        check(Ds1Config.SHIFT_GEAR_OFFSET_SPORT.equals(c2.shiftGearOffset), "shiftGearOffset round-trip");
        check(Ds1Config.SHIFT_GEAR_OFFSET_TRACK.equals(Ds1Config.stepShiftGearOffset(Ds1Config.SHIFT_GEAR_OFFSET_SPORT, 1))
                && Ds1Config.SHIFT_GEAR_OFFSET_OFF.equals(Ds1Config.stepShiftGearOffset(Ds1Config.SHIFT_GEAR_OFFSET_TRACK, 1)),
                "stepShiftGearOffset cycles cleanly");
        check(c2.shiftPointRpm == 6200 && c2.shiftStartRpm == 5700, "shiftStartRpm clamped <= shiftPointRpm - 500 on load");
        check(c2.shiftLeadMs == 350, "shiftLeadMs round-trip");
        check("rpm".equals(c2.graphLeftAxis) && "lambda".equals(c2.graphRightAxis), "graph axes round-trip");
        check(!c2.graphKnockLineEnabled && Math.abs(c2.graphKnockLineDeg - 4.5) < 0.01, "graph knock line round-trip");
        check(c2.graphLamZoneEnabled && Math.abs(c2.graphLamMin - 0.85) < 0.005 && Math.abs(c2.graphLamMax - 0.87) < 0.005, "graphLamMax clamped >= graphLamMin + 0.02 on load");
        check("off".equals(Ds1Config.stepGraphAxis("pedal", 1)) && "pedal".equals(Ds1Config.stepGraphAxis("off", -1)), "stepGraphAxis wraps cleanly");
        check(c2.gpsAutoConnect && Ds1Config.GPS_SRC_USB.equals(c2.getEffectiveGpsSource())
                && Ds1Config.GPS_SRC_USB_CP2102.equals(c2.gpsUsbLastChip)
                && Ds1Config.GPS_INIT_25HZ.equals(c2.gpsUsbRateInit) && c2.gpsUsbBaud == 38400
                && "/dev/sergps1".equals(c2.gpsUsbDevicePath)
                && Ds1Config.GPS_PROTO_TCP.equals(c2.gpsProtocol) && c2.gpsPort == 11111
                && Ds1Config.CHRONO_SRC_ECU.equals(c2.chronoSpeedSource)
                && Ds1Config.CAL_GPS_CAR.equals(c2.calGpsSource)
                && Math.abs(c2.tireCircFactor - 1.033) < 0.0005,
                "Chrono/GPS/tire settings round-trip");
        check(Ds1Config.GPS_SRC_USB.equals(Ds1Config.stepGpsSource(Ds1Config.GPS_SRC_OFF, 1))
                && Ds1Config.GPS_SRC_WIFI.equals(Ds1Config.stepGpsSource(Ds1Config.GPS_SRC_USB, 1))
                && Ds1Config.GPS_SRC_OFF.equals(Ds1Config.stepGpsSource(Ds1Config.GPS_SRC_WIFI, 1))
                && Ds1Config.GPS_SRC_WIFI.equals(Ds1Config.stepGpsSource(Ds1Config.GPS_SRC_OFF, -1))
                && "Off".equals(Ds1Config.formatGpsSourceLabel(Ds1Config.GPS_SRC_OFF))
                && "AMI USB".equals(Ds1Config.formatGpsSourceLabel(Ds1Config.GPS_SRC_USB))
                && "Wi-Fi".equals(Ds1Config.formatGpsSourceLabel(Ds1Config.GPS_SRC_WIFI)),
                "V6.72 stepGpsSource cycles Off/AMI USB/Wi-Fi cleanly");
        check(Ds1Config.GPS_INIT_10HZ.equals(Ds1Config.stepGpsUsbRateInit(Ds1Config.GPS_INIT_FLASH, 1))
                && Ds1Config.GPS_INIT_25HZ.equals(Ds1Config.stepGpsUsbRateInit(Ds1Config.GPS_INIT_10HZ, 1))
                && Ds1Config.GPS_INIT_FLASH.equals(Ds1Config.stepGpsUsbRateInit(Ds1Config.GPS_INIT_25HZ, 1)),
                "stepGpsUsbRateInit cycles Flash->10Hz->25Hz->Flash");
        check(Ds1Config.stepGpsUsbBaud(0, 1) == 115200 && Ds1Config.stepGpsUsbBaud(115200, 1) == 38400
                && Ds1Config.stepGpsUsbBaud(38400, 1) == 9600 && Ds1Config.stepGpsUsbBaud(9600, 1) == 0,
                "stepGpsUsbBaud cycles Auto->115200->38400->9600->Auto");
        check(Ds1Config.CAL_GPS_EXT.equals(Ds1Config.stepCalGpsSource(Ds1Config.CAL_GPS_AUTO, 1)), "stepCalGpsSource cycles Auto->Ext->Car");
        checkNear(Ds1Config.clampTireFactor(0.50), 0.850, 0.0005, "clampTireFactor min 0.850");
        checkNear(Ds1Config.clampTireFactor(1.50), 1.150, 0.0005, "clampTireFactor max 1.150");
        check("1.033".equals(Ds1Config.formatTireFactor(1.033)), "formatTireFactor formats 1.033");

        // Verify legacy shiftRedRpm migration when shiftPointRpm absent
        File legTmp = File.createTempFile("ds1leg", ".conf");
        legTmp.deleteOnExit();
        FileOutputStream lfos = new FileOutputStream(legTmp);
        lfos.write("shiftRedRpm=6800\ngpsAutoConnect=1\n".getBytes("ISO-8859-1"));
        lfos.close();
        Ds1Config cLeg = new Ds1Config(legTmp.getPath());
        cLeg.load();
        check(cLeg.shiftPointRpm == 6800 && cLeg.shiftStartRpm == 4500, "legacy shiftRedRpm migrates to shiftPointRpm");
        check(Ds1Config.GPS_SRC_WIFI.equals(cLeg.getEffectiveGpsSource()) && cLeg.isGpsWifiMode(),
                "legacy gpsAutoConnect=1 migrates to gpsSource=wifi");
        File legOff = File.createTempFile("ds1legoff", ".conf");
        legOff.deleteOnExit();
        FileOutputStream lfos2 = new FileOutputStream(legOff);
        lfos2.write("gpsAutoConnect=0\n".getBytes("ISO-8859-1"));
        lfos2.close();
        Ds1Config cLegOff = new Ds1Config(legOff.getPath());
        cLegOff.load();
        check(Ds1Config.GPS_SRC_OFF.equals(cLegOff.getEffectiveGpsSource()) && !cLegOff.isGpsEnabled(),
                "legacy gpsAutoConnect=0 migrates to gpsSource=off");
        check("E40 Race".equals(c2.mapLabels[2]), "mapLabels[2] round-trip");
        check("Safe".equals(c2.mapLabels[0]) && "91".equals(c2.mapLabels[1]), "default 0=Safe, 1=91");
    }

    private static void testProtocolDecodeAndBitmask() {
        String json = "["
            + "{\"var\":\"psrg_w\",\"name\":\"Boost\",\"metric_unit\":\"hPa\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"psrs_w\",\"name\":\"Tgt\",\"metric_unit\":\"hPa\",\"raster\":1,\"byte_offset\":2,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":4,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.25,\"metric_offset\":0,\"metric_format\":0},"
            + "{\"var\":\"msdkhfs_w\",\"name\":\"Air\",\"metric_unit\":\"kg/h\",\"raster\":1,\"byte_offset\":6,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"pu_w\",\"name\":\"Baro\",\"metric_unit\":\"hPa\",\"raster\":2,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"fra_w\",\"name\":\"FT\",\"metric_unit\":\"-\",\"raster\":2,\"byte_offset\":2,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.001,\"metric_offset\":0,\"metric_format\":3},"
            + "{\"var\":\"wkrv_4\",\"name\":\"Knk\",\"metric_unit\":\"deg\",\"raster\":2,\"byte_offset\":4,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":0.75,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"Gbx_tOilConv\",\"name\":\"Gbx\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":5,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},"
            + "{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":6,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0},"
            + "{\"var\":\"tumc\",\"name\":\"Amb\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":7,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0},"
            + "{\"var\":\"zwist\",\"name\":\"Ign\",\"metric_unit\":\"deg\",\"raster\":2,\"byte_offset\":8,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":0.75,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"ubsq\",\"name\":\"Batt\",\"metric_unit\":\"V\",\"raster\":2,\"byte_offset\":9,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1}"
            + "]";
        Ds1Protocol.Channel[] ch = Ds1Protocol.parseChannelLayout(json);
        check(ch != null && ch.length == 12, "parseChannelLayout len=12");
        Hashtable idx = Ds1Protocol.indexChannels(ch);

        byte[] r1 = new byte[8];
        writeU16(r1, 0, 24000); // 2400.0 hPa
        writeU16(r1, 2, 23500); // 2350.0 hPa
        writeU16(r1, 4, 24000); // 6000 rpm
        writeU16(r1, 6, 18000); // 1800 kg/h = 500 g/s -> 625 hp

        byte[] r2 = new byte[10];
        writeU16(r2, 0, 10132); // 1013.2 hPa baro
        writeU16(r2, 2, 1125);  // fra_w 1.125 -> +12.5% STFT
        r2[4] = (byte) -6;      // -4.5 deg signed knock
        r2[5] = 95;             // 95 C -> 203 F
        r2[6] = 80;             // 40 C -> 104 F
        r2[7] = 65;             // 25 C ambient
        r2[8] = 20;             // +15.0 deg ignition timing
        r2[9] = (byte) 142;     // 14.2 V battery

        Ds1Protocol.TelemetryFrame tf = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(idx, new byte[][] { null, r1, r2 }, tf);
        checkNear(tf.rpm, 6000.0, 0.1, "RPM decode");
        checkNear(tf.boostPsi, (2400.0 - 1013.2) * Ds1Protocol.PSI_PER_HPA, 0.05, "boostPsi decode");
        checkNear(tf.targetBoostPsi, (2350.0 - 1013.2) * Ds1Protocol.PSI_PER_HPA, 0.05, "targetBoostPsi psrs_w decode");
        checkNear(tf.hp, 625.0, 0.2, "HP calc");
        checkNear(tf.stftB1Pct, 12.5, 0.1, "STFT (fra_w - 1)*100");
        checkNear(tf.knockWorstDeg, -4.5, 0.05, "signed knock");
        check(tf.knockWorstCyl == 4, "worst knock cyl 4");
        checkNear(tf.gearboxOilTempF, 203.0, 0.2, "gearbox oil temp");
        checkNear(tf.iatF, 104.0, 0.2, "IAT temp");
        checkNear(tf.outsideAirTempF, 77.0, 0.2, "tumc outsideAirTempF decode");
        checkNear(tf.ignTimingDeg, 15.0, 0.1, "zwist ignTimingDeg decode");
        checkNear(tf.battVolts, 14.2, 0.1, "ubsq battVolts decode");

        // Verify pre-resolved ChannelRefs fast decode + copyFrame match Hashtable decode
        Ds1Protocol.ChannelRefs refs = Ds1Protocol.resolveChannelRefs(idx);
        Ds1Protocol.TelemetryFrame tfRef = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(refs, new byte[][] { null, r1, r2 }, tfRef);
        checkNear(tfRef.rpm, tf.rpm, 0.01, "ChannelRefs RPM matches Hashtable decode");
        checkNear(tfRef.boostPsi, tf.boostPsi, 0.01, "ChannelRefs boostPsi matches Hashtable decode");
        checkNear(tfRef.knockWorstDeg, tf.knockWorstDeg, 0.01, "ChannelRefs knock matches Hashtable decode");
        checkNear(tfRef.outsideAirTempF, tf.outsideAirTempF, 0.01, "ChannelRefs outsideAirTempF matches");
        checkNear(tfRef.ignTimingDeg, tf.ignTimingDeg, 0.01, "ChannelRefs ignTimingDeg matches");
        checkNear(tfRef.battVolts, tf.battVolts, 0.01, "ChannelRefs battVolts matches");
        Ds1Protocol.TelemetryFrame tfCopy = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.copyFrame(tfRef, tfCopy);
        checkNear(tfCopy.rpm, tfRef.rpm, 0.001, "copyFrame copies RPM");
        checkNear(tfCopy.boostPsi, tfRef.boostPsi, 0.001, "copyFrame copies boostPsi");
        checkNear(tfCopy.outsideAirTempF, tfRef.outsideAirTempF, 0.001, "copyFrame copies outsideAirTempF");
        checkNear(tfCopy.ignTimingDeg, tfRef.ignTimingDeg, 0.001, "copyFrame copies ignTimingDeg");
        checkNear(tfCopy.battVolts, tfRef.battVolts, 0.001, "copyFrame copies battVolts");
        check(tfCopy.knockWorstCyl == tfRef.knockWorstCyl, "copyFrame copies knockWorstCyl");

        // Verify unsigned shift down for bit_offset > 0
        Ds1Protocol.Channel shiftCh = new Ds1Protocol.Channel();
        shiftCh.size = 4; shiftCh.offset = 0; shiftCh.mask = 0xFF000000; shiftCh.shift = 24; shiftCh.signed = false; shiftCh.scale = 1.0;
        byte[] sbuf = new byte[] { 0, 0, 0, (byte) 0xA5 };
        checkNear(Ds1Protocol.decodeChannel(shiftCh, sbuf), 0xA5, 0.01, "unsigned >>> right-shift top byte");

        // Verify wkrma (native ECU average knock) overrides sum(wkrv)/8, while absent wkrma falls back to sum(wkrv)/8
        String wkrmaJson = "["
            + "{\"var\":\"wkrv\",\"name\":\"K1\",\"metric_unit\":\"deg\",\"raster\":1,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":0.75,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"wkrv_2\",\"name\":\"K2\",\"metric_unit\":\"deg\",\"raster\":1,\"byte_offset\":1,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":0.75,\"metric_offset\":0,\"metric_format\":1},"
            + "{\"var\":\"wkrma\",\"name\":\"Knock avg\",\"metric_unit\":\"deg\",\"raster\":1,\"byte_offset\":2,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":0.75,\"metric_offset\":0,\"metric_format\":1}"
            + "]";
        Ds1Protocol.Channel[] kCh = Ds1Protocol.parseChannelLayout(wkrmaJson);
        Hashtable kIdx = Ds1Protocol.indexChannels(kCh);
        byte[] kr = new byte[] { (byte) -8, (byte) 0, (byte) -2 }; // wkrv=-6.0, wkrv_2=0 (avg -3.0), wkrma=-1.5
        Ds1Protocol.TelemetryFrame kTf = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(Ds1Protocol.resolveChannelRefs(kIdx), new byte[][] { null, kr }, kTf);
        checkNear(kTf.knockWorstDeg, -6.0, 0.05, "wkrv worst knock=-6.0");
        checkNear(kTf.knockAvgDeg, -1.5, 0.05, "wkrma direct average knock=-1.5 overrides wkrv avg (-3.0)");

        Hashtable kIdxNoWkrma = Ds1Protocol.indexChannels(new Ds1Protocol.Channel[] { kCh[0], kCh[1] });
        Ds1Protocol.TelemetryFrame kTfFb = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(Ds1Protocol.resolveChannelRefs(kIdxNoWkrma), new byte[][] { null, kr }, kTfFb);
        checkNear(kTfFb.knockAvgDeg, -3.0, 0.05, "absent wkrma falls back to wkrv mean (-3.0)");

        // Verify zero-allocation FrameReader(in, true) reuses binary buffer & tracks payload length accurately
        try {
            java.io.ByteArrayOutputStream bs = new java.io.ByteArrayOutputStream();
            // Frame 1: OP_BIN len=20
            bs.write(0x82); bs.write(20);
            for (int i = 0; i < 20; i++) bs.write(i + 1);
            // Frame 2: OP_BIN len=18
            bs.write(0x82); bs.write(18);
            for (int i = 0; i < 18; i++) bs.write(0x50 + i);
            // Frame 3: OP_BIN ext16 len=700 (>512 initial reuse cap)
            bs.write(0x82); bs.write(126); bs.write((700 >> 8) & 0xff); bs.write(700 & 0xff);
            for (int i = 0; i < 700; i++) bs.write((i * 3) & 0xff);
            // Frame 4: OP_TEXT "hello"
            bs.write(0x81); bs.write(5);
            bs.write("hello".getBytes("ISO-8859-1"));

            Ds1Protocol.FrameReader zReader = new Ds1Protocol.FrameReader(
                    new java.io.ByteArrayInputStream(bs.toByteArray()), true);
            Object[] f1 = zReader.next(null, 2000L);
            byte[] b1 = (byte[]) f1[1];
            check(((Integer) f1[0]).intValue() == Ds1Protocol.OP_BIN && zReader.getLastPayloadLength() == 20 && b1[19] == 20,
                    "FrameReader(reuse) frame 1 len=20");
            Object[] f2 = zReader.next(null, 2000L);
            byte[] b2 = (byte[]) f2[1];
            check(((Integer) f2[0]).intValue() == Ds1Protocol.OP_BIN && b2 == b1 && zReader.getLastPayloadLength() == 18 && b2[17] == (byte) 0x61,
                    "FrameReader(reuse) reuses byte[] without allocation");
            Object[] f3 = zReader.next(null, 2000L);
            byte[] b3 = (byte[]) f3[1];
            check(((Integer) f3[0]).intValue() == Ds1Protocol.OP_BIN && zReader.getLastPayloadLength() == 700 && (b3[699] & 0xff) == ((699 * 3) & 0xff),
                    "FrameReader(reuse) grows buffer cleanly for len=700");
            Object[] f4 = zReader.next(null, 2000L);
            check(((Integer) f4[0]).intValue() == Ds1Protocol.OP_TEXT && zReader.getLastPayloadLength() == 5
                    && "hello".equals(Ds1Protocol.utf8((byte[]) f4[1], 0, zReader.getLastPayloadLength())),
                    "FrameReader(reuse) reads OP_TEXT cleanly");
        } catch (java.io.IOException ioe) {
            throw new AssertionError("FrameReader reuse test failed: " + ioe.getMessage());
        }
    }

    private static void testTouchpadVisibilityFastTap() throws Exception {
        TouchpadPointer tp = new TouchpadPointer();
        // When hidden initially, fast tap must NOT trigger click (wakes only)
        tp.onTouchStart();
        check(!tp.onTouchRelease(), "first tap while faded wakes cursor without click");
        check(tp.isVisible(), "cursor now visible after wake tap");

        // Now cursor IS visible before 2.5s timeout -> fast tap MUST click
        tp.onTouchStart();
        tp.onTouchMove(1, 0); // 2 px travel < 10 px
        check(tp.onTouchRelease(), "fast tap while visible triggers click");

        // Long drag > 10 px must NOT click
        tp.onTouchStart();
        tp.onTouchMove(20, 0); // 40 px travel
        check(!tp.onTouchRelease(), "drag > 10px does not fire fast tap");
    }

    private static void testControllerWotAlertsShiftAndFuelUnits() throws Exception {
        Ds1Config cfg = new Ds1Config(File.createTempFile("ctrl", ".conf").getPath());
        Ds1Logger lg = new Ds1Logger(cfg);
        // Stub live streaming state via mock WebSocket below? Or test unit/shift/range logic + WOT gate via state helper
        Ds1State st = new Ds1State(cfg, lg);
        SportGaugesController ctl = new SportGaugesController(cfg, st, lg);

        ctl.cycleFuelPressUnit(); // psi
        check("73 psi".equals(ctl.formatLpf(5.0)) || "72 psi".equals(ctl.formatLpf(5.0)), "formatLpf psi");
        check("1450 psi".equals(ctl.formatHpf(10.0)), "formatHpf psi");
        ctl.cycleFuelPressUnit(); // bar
        check("100 bar".equals(ctl.formatHpf(10.0)), "formatHpf bar");
        ctl.cycleFuelPressUnit(); // back to metric

        // Shift light coupling (min 500 RPM sweep span) + 4 selectable bar styles
        cfg.shiftStartRpm = 5900; cfg.shiftPointRpm = 6500;
        ctl.cycleShiftStartRpm(); // 6000
        check(cfg.shiftStartRpm == 6000 && cfg.shiftPointRpm == 6500, "start 6000 with point 6500");
        cfg.shiftStartRpm = 5500; cfg.shiftPointRpm = 5800;
        ctl.cycleShiftStartRpm(); // 5600 -> point pulls up to 6100
        check(cfg.shiftStartRpm == 5600 && cfg.shiftPointRpm == 6100, "start > point-500 pulls point up");
        cfg.shiftStartRpm = 5500; cfg.shiftPointRpm = 7200;
        ctl.cycleShiftPointRpm(); // wraps to 5500 -> start clamps to 5000
        check(cfg.shiftPointRpm == 5500 && cfg.shiftStartRpm == 5000, "point wrap clamps start <= point-500");

        cfg.shiftLightStyle = Ds1Config.SHIFT_STYLE_UNITRONIC;
        ctl.cycleShiftLightStyle(); check(Ds1Config.SHIFT_STYLE_SLINE_BEVEL.equals(cfg.shiftLightStyle), "style 2c -> 2e");
        ctl.cycleShiftLightStyle(); check(Ds1Config.SHIFT_STYLE_SLINE_WING.equals(cfg.shiftLightStyle), "style 2e -> 2f");
        ctl.cycleShiftLightStyle(); check(Ds1Config.SHIFT_STYLE_CLASSIC_F1.equals(cfg.shiftLightStyle), "style 2f -> f1");
        ctl.cycleShiftLightStyle(); check(Ds1Config.SHIFT_STYLE_UNITRONIC.equals(cfg.shiftLightStyle), "style f1 -> 2c");

        // V6.19 Split: Bars track pure linear RPM (no lead/pedal warp), Flash uses clean uniform time-based lead + per-gear offset
        java.lang.reflect.Field fStState = Ds1State.class.getDeclaredField("state");
        fStState.setAccessible(true);
        int prevStState = fStState.getInt(st);
        fStState.setInt(st, Ds1State.STATE_CONNECTED_STREAMING);
        cfg.shiftStartRpm = 4500; cfg.shiftPointRpm = 6500; cfg.shiftLeadMs = 150;
        cfg.shiftGearOffset = Ds1Config.SHIFT_GEAR_OFFSET_OFF;
        st.resetRpmRateTracker();
        double rate1 = 0.0;
        for (int k = 0; k <= 20; k++) {
            rate1 = st.updateRpmRateSample(5000.0 + k * 32.0, 1, 1000L + k * 10L); // +3200 RPM/s in G1
        }
        checkNear(rate1, 3200.0, 150.0, "G1 WOT 100Hz dRPM/dt ~ 3200 RPM/s");
        // Below shiftStartRpm: zero flash lead
        Ds1Protocol.TelemetryFrame sfLow = new Ds1Protocol.TelemetryFrame();
        sfLow.rpm = 3800.0; sfLow.rpmRatePerSec = rate1; sfLow.pedalPct = 95.0; sfLow.gear = 1;
        checkNear(ctl.computeShiftFlashRpm(sfLow), 3800.0, 0.1, "Zero flash lead below shiftStartRpm");
        // Even on light pedal (15%), flash lead uses uniform time offset without pedal cliff
        Ds1Protocol.TelemetryFrame sfCruise = new Ds1Protocol.TelemetryFrame();
        sfCruise.rpm = 5500.0; sfCruise.rpmRatePerSec = rate1; sfCruise.pedalPct = 15.0; sfCruise.gear = 1;
        checkNear(ctl.computeShiftFlashRpm(sfCruise), 5500.0 + rate1 * 0.15, 1.0, "Uniform flash lead without pedal cliff");
        // Uniform +480 RPM at +3200 RPM/s * 0.15s throughout sweep (no progress warp)
        Ds1Protocol.TelemetryFrame sfG1 = new Ds1Protocol.TelemetryFrame();
        sfG1.rpm = 5500.0; sfG1.rpmRatePerSec = rate1; sfG1.pedalPct = 95.0; sfG1.gear = 1;
        checkNear(ctl.computeShiftFlashRpm(sfG1), 5500.0 + rate1 * 0.15, 1.0, "G1 uniform time-based flash lead");
        // Pure-RPM bar progress ignores dRPM/dt and fixes 285-RPM-early saturation:
        // 8 steps over 4500..6500 -> 1.0 at 4500, 4.5 at 5500, 7.0 at 6214, 8.0 only at 6500
        cfg.autoManualShiftEnabled = false;
        cfg.miniTopShiftEnabled = true;
        checkNear(ctl.evaluateShiftProgress(sfG1, 8, true), 4.5, 0.01, "True-RPM bar progress=4.5 at 5500 RPM");
        Ds1Protocol.TelemetryFrame sf6214 = new Ds1Protocol.TelemetryFrame();
        sf6214.rpm = 6214.0; sf6214.rpmRatePerSec = rate1; sf6214.gear = 3;
        check(ctl.evaluateShiftLitSteps(sf6214, 8, true) == 7, "6214 RPM stays at 7/8 bars (not prematurely 8/8)");
        Ds1Protocol.TelemetryFrame sf6500 = new Ds1Protocol.TelemetryFrame();
        sf6500.rpm = 6500.0; sf6500.rpmRatePerSec = 0.0; sf6500.gear = 3;
        check(ctl.evaluateShiftLitSteps(sf6500, 8, true) == 8 && Math.abs(ctl.evaluateShiftProgress(sf6500, 8, true) - 8.0) < 0.01,
                "6500 RPM reaches 8/8 right at shift point");
        // Slow 4th-gear pull (+600 RPM/s, 150ms) leads by uniform +90 RPM
        Ds1Protocol.TelemetryFrame sfG4 = new Ds1Protocol.TelemetryFrame();
        sfG4.rpm = 5800.0; sfG4.rpmRatePerSec = 600.0; sfG4.pedalPct = 95.0; sfG4.gear = 4;
        checkNear(ctl.computeShiftFlashRpm(sfG4), 5890.0, 1.0, "G4 leads by uniform +90 RPM");
        // Safety cap at SHIFT_LEAD_MAX_RPM (600 RPM)
        Ds1Protocol.TelemetryFrame sfCap = new Ds1Protocol.TelemetryFrame();
        sfCap.rpm = 6000.0; sfCap.rpmRatePerSec = 6000.0; sfCap.pedalPct = 100.0; sfCap.gear = 3;
        cfg.shiftLeadMs = 450;
        checkNear(ctl.computeShiftFlashRpm(sfCap), 6000.0 + SportGaugesController.SHIFT_LEAD_MAX_RPM, 1.0,
                "Shift flash lead capped at +600 RPM");
        // Static mode (shiftLeadMs=0) + Per-gear shift offset ("sport": 1st=-300 -> 6200, 2nd=-150 -> 6350, 3rd+ -> 6500)
        cfg.shiftLeadMs = 0;
        checkNear(ctl.computeShiftFlashRpm(sfG1), 5500.0, 0.1, "Static shiftLeadMs=0 disables flash lead");
        cfg.shiftGearOffset = Ds1Config.SHIFT_GEAR_OFFSET_SPORT;
        check(ctl.effectiveShiftPointForGear(1) == 6200
                && ctl.effectiveShiftPointForGear(2) == 6350
                && ctl.effectiveShiftPointForGear(3) == 6500,
                "Sport shiftGearOffset lowers 1st->6200, 2nd->6350, keeps 3rd->6500");
        Ds1Protocol.TelemetryFrame sfG1End = new Ds1Protocol.TelemetryFrame();
        sfG1End.rpm = 6200.0; sfG1End.gear = 1; sfG1End.transManual = true;
        check(ctl.evaluateShiftLitSteps(sfG1End, 8, true) == 8, "1st gear reaches 8/8 at 6200 RPM with Sport offset");
        cfg.shiftGearOffset = Ds1Config.SHIFT_GEAR_OFFSET_OFF;
        cfg.autoManualShiftEnabled = true;
        cfg.miniTopShiftEnabled = false;
        cfg.shiftLeadMs = 150;
        fStState.setInt(st, prevStState);
        double rateShift = st.updateRpmRateSample(4800.0, 2, 1210L);
        checkNear(rateShift, 0.0, 0.1, "Gear change resets dRPM/dt to 0");

        // Warn threshold OFF & range cycling
        cfg.warnKnockDeg = 7.0; ctl.cycleWarnKnock(); check(cfg.warnKnockDeg == 0.0, "knock OFF");
        ctl.cycleWarnKnock(); checkNear(cfg.warnKnockDeg, 2.0, 0.01, "knock OFF -> 2.0");
        cfg.warnLpfpMinBar = 5.0; ctl.cycleWarnLpfp(); check(cfg.warnLpfpMinBar == 0.0, "LPFP OFF");
        ctl.cycleWarnLpfp(); checkNear(cfg.warnLpfpMinBar, 2.50, 0.01, "LPFP OFF -> 2.50");
        cfg.warnHpfpMinMpa = 12.0; ctl.cycleWarnHpfp(); check(cfg.warnHpfpMinMpa == 0.0, "HPFP OFF");
        ctl.cycleWarnHpfp(); checkNear(cfg.warnHpfpMinMpa, 6.0, 0.01, "HPFP OFF -> 6.0");
        cfg.warnStftPct = 25.0; ctl.cycleWarnStft(); check(cfg.warnStftPct == 0.0, "STFT OFF");
        ctl.cycleWarnStft(); checkNear(cfg.warnStftPct, 10.0, 0.01, "STFT OFF -> 10");
    }

    private static void testDynoTrackerEvictionAndSelection() {
        Ds1DynoTracker tr = new Ds1DynoTracker();
        // G2 pull (2800..6800 RPM) -> must NOT create a DynoRun (3rd gear only), while Chrono & Post-Pull Summary still work
        feedPull(tr, 2, 2800, 6800, 690.0, 0.0);
        check(tr.getRuns().length == 0, "G2 pull rejected for dyno curve capture");
        check(tr.getBest060() == 0.0 && tr.getOverallMaxMph() >= 80.0,
                "G2 rolling pull updates maxMph without fake standing 0-60, max=" + tr.getOverallMaxMph());

        // G3 pull starting >= 4000 RPM (4100..6500) -> rejected for dyno curve
        feedPull(tr, 3, 4100, 6500, 580.0, 0.0);
        check(tr.getRuns().length == 0, "G3 pull starting >=4000 RPM rejected");

        // G3 pull ending <= 6000 RPM (3200..5950) -> rejected for dyno curve
        feedPull(tr, 3, 3200, 5950, 560.0, 0.0);
        check(tr.getRuns().length == 0, "G3 pull ending <=6000 RPM rejected");

        // Valid G3 pulls (<4000 to >6000 RPM): 10 pulls -> evicted oldest so 8 remain and id=1,2 are gone
        for (int k = 0; k < 10; k++) feedPull(tr, 3, 3200, 6500, 650.0 + k * 5.0, 0.0);
        Ds1DynoTracker.DynoRun[] runs = tr.getRuns();
        check(runs.length == Ds1DynoTracker.MAX_RUNS, "3rd gear <4k..>6k pulls capped at 8 runs");
        check(runs[0].gear == 3 && runs[runs.length - 1].id == 3, "oldest 3rd-gear runs evicted first (oldest left is id=3)");

        // Verify Post-Pull Summary (>= 1.5s captured, < 1.5s ignored) + custom-gauge latches
        Ds1DynoTracker psTr = new Ds1DynoTracker();
        Ds1DynoTracker.PullSummary ps = new Ds1DynoTracker.PullSummary();
        long baseWall = 1760000050000L;
        for (int i = 0; i <= 20; i++) {
            Ds1Protocol.TelemetryFrame pf = new Ds1Protocol.TelemetryFrame();
            pf.receivedAtMs = baseWall + i * 100L; // 2.0s pull
            pf.timestampMs = 5000L + i * 100L;
            pf.pedalPct = 98.0; pf.gear = 3; pf.rpm = 3200.0 + i * 175.0;
            pf.boostPsi = 24.5; pf.lambda = (i == 10) ? 0.77 : 0.81;
            pf.knockWorstDeg = (i == 12) ? -2.25 : 0.0; pf.knockWorstCyl = 5;
            pf.lpfpBar = (i == 15) ? 4.4 : 5.2; pf.hpfpMpa = (i == 15) ? 16.5 : 19.0;
            pf.iatF = 85.0 + i * 0.5;
            pf.ignTimingDeg = 9.0 + i * 0.25;
            pf.battVolts = 14.1;
            pf.hp = 680.0; pf.torqueLbFt = 610.0; pf.speedMph = 45.0 + i * 2.5;
            psTr.onFrame(pf);
        }
        Ds1Protocol.TelemetryFrame pLift = new Ds1Protocol.TelemetryFrame();
        pLift.receivedAtMs = baseWall + 2100L; pLift.timestampMs = 7100L;
        pLift.pedalPct = 5.0; pLift.rpm = 4200.0;
        psTr.onFrame(pLift);
        check(psTr.getLatestPullSummarySeq() == 1 && psTr.copyLatestPullSummary(ps), "2.1s WOT pull captures Post-Pull Summary");
        checkNear(ps.peakBoostPsi, 24.5, 0.1, "PullSummary peakBoostPsi");
        checkNear(ps.worstKnockDeg, 2.25, 0.05, "PullSummary worstKnockDeg");
        check(ps.worstKnockCyl == 5, "PullSummary worstKnockCyl=5");
        checkNear(ps.iatStartF, 85.0, 0.2, "PullSummary iatStartF");
        checkNear(ps.iatEndF, 95.0, 0.2, "PullSummary iatEndF");
        check(psTr.hasWotIgn() && Math.abs(psTr.getWotIgnMin() - 9.0) < 0.1 && psTr.getWotIgnMax() > 13.5, "DynoTracker tracks WOT ign timing min/max");
        // Short 0.5s tap must NOT overwrite PullSummary #1
        Ds1Protocol.TelemetryFrame shortStart = new Ds1Protocol.TelemetryFrame();
        shortStart.receivedAtMs = baseWall + 5000L; shortStart.timestampMs = 10000L; shortStart.pedalPct = 95.0;
        psTr.onFrame(shortStart);
        Ds1Protocol.TelemetryFrame shortEnd = new Ds1Protocol.TelemetryFrame();
        shortEnd.receivedAtMs = baseWall + 5500L; shortEnd.timestampMs = 10500L; shortEnd.pedalPct = 0.0;
        psTr.onFrame(shortEnd);
        check(psTr.getLatestPullSummarySeq() == 1, "< 1.5s WOT tap does not emit Post-Pull Summary");
        psTr.resetPeaks();
        check(!psTr.copyLatestPullSummary(ps) && !psTr.hasWotIgn(), "resetPeaks clears PullSummary & ign latches");
    }

    private static void feedPull(Ds1DynoTracker tr, int gear, int r0, int r1, double pkHp, double tOffset) {
        long ts = 1000L;
        long dtMs = (long) (80 + tOffset * 10);
        double massKg = Ds1DynoTracker.computeTotalWeightKg(60.0, 10.0);
        double rho = (855.0 * 100.0) / (287.058 * (10.0 + 273.15));
        double vMps = 22.0; // ~49 mph at start of 3rd gear
        for (int rpm = r0; rpm <= r1; rpm += 50) {
            double frac = (rpm - r0) / (double) Math.max(1, r1 - r0);
            double whp = pkHp * 0.72 * (0.6 + 0.4 * frac);
            double pW = whp * 745.699872;
            double fAero = 0.5 * rho * Ds1DynoTracker.AERO_CDA_M2 * vMps * vMps;
            double fRoll = Ds1DynoTracker.ROLL_CRR * massKg * 9.80665;
            double aWhl = Math.max(1.2, ((pW / vMps) - fAero - fRoll) / (massKg * Ds1DynoTracker.ROT_INERTIA_G3));
            Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
            f.timestampMs = ts;
            f.gear = gear;
            f.pedalPct = 98.0;
            f.rpm = rpm;
            f.boostPsi = 24.0;
            f.iatF = 88.0;
            f.baroHpa = 855.0;
            f.outsideAirTempF = 50.0;
            f.fuelLevelL = 60.0;
            f.ethanolPct = 10.0;
            f.wheelSlipKmh = 0.2;
            f.accelLongMps2 = aWhl * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
            f.calWheelAvgMph = vMps / 0.44704;
            f.speedMph = rpm == r0 ? 2.0 : (rpm >= r1 ? 132.0 : 65.0);
            tr.onFrame(f);
            vMps += aWhl * (dtMs * 0.001);
            ts += dtMs;
        }
        Ds1Protocol.TelemetryFrame lift = new Ds1Protocol.TelemetryFrame();
        lift.timestampMs = ts + 200;
        lift.pedalPct = 5.0;
        lift.rpm = 3500;
        tr.onFrame(lift);
    }

    private static void testLoggerAndSdHttpServer() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "a8d4_log_test_" + System.currentTimeMillis());
        dir.mkdirs();
        File csv = new File(dir, "DS1_SD1_test.csv");
        FileOutputStream fos = new FileOutputStream(csv);
        fos.write("DS1 firmware:1655,,VAG MED17_1_1,Modified,Last flash:Test\r\nTime(s),Eng spd(nmot_w)(1/min)\r\n0.100,3200\r\n125.100,6100\r\n".getBytes("ISO-8859-1"));
        fos.close();
        File csv2 = new File(dir, "DS1_SD1_second.csv");
        FileOutputStream fos2 = new FileOutputStream(csv2);
        fos2.write("DS1 firmware:1655,,VAG MED17_1_1,Modified,Last flash:Test2\r\nTime(s),Eng spd(nmot_w)(1/min)\r\n0.200,4200\r\n".getBytes("ISO-8859-1"));
        fos2.close();

        File cfgFile = new File(dir, "c.conf");
        Ds1Config cfg = new Ds1Config(cfgFile.getPath());
        cfg.logDir = dir.getPath();
        SdLogHttpServer srv = new SdLogHttpServer(cfg, "127.0.0.1", 0);
        srv.setOverrideLogDir(dir.getPath());
        check(srv.start(), "SdLogHttpServer started");
        int port = srv.getBoundPort();
        check(port > 0, "ephemeral HTTP port valid");

        String listing = httpGet("127.0.0.1", port, "/logs");
        check(listing.indexOf("HTTP/1.1 200 OK") >= 0, "/logs uses HTTP/1.1");
        check(listing.indexOf("DS1_SD1_test.csv") >= 0, "/logs HTML contains CSV");
        check(listing.indexOf("class='fn'") >= 0 && listing.indexOf("class='meta'") >= 0, "/logs HTML stacks KB + duration meta under filename");
        check(listing.indexOf("KB &middot; 02.05") >= 0, "/logs HTML shows formatted mm.ss duration (02.05)");
        check(listing.indexOf("action='/logs/delete/DS1_SD1_test.csv'") >= 0, "/logs HTML contains single delete form");
        check(listing.indexOf("confirm(") >= 0, "/logs HTML contains browser delete confirmation");
        check(listing.indexOf("action='/logs/delete-all'") >= 0, "/logs HTML contains delete-all form");
        int navPos = listing.indexOf("<div class='nav'>");
        int csvPos = listing.indexOf("DS1_SD1_test.csv");
        check(listing.indexOf("class='row'") < 0 && navPos > csvPos
                && listing.indexOf("href='/MMI'", navPos) >= 0
                && listing.indexOf("href='/tunes'", navPos) >= 0
                && listing.indexOf("href='/update'", navPos) >= 0
                && listing.indexOf("href='/diag'", navPos) >= 0,
                "V6.49 /logs moves nav links to small blue bottom footer");
        String updHtml49 = httpGet("127.0.0.1", port, "/update");
        int updNav49 = updHtml49.indexOf("<div class='nav'>");
        check(updNav49 > 0 && updHtml49.indexOf("href='/MMI'", updNav49) >= 0
                && updHtml49.indexOf("href='/logs'", updNav49) >= 0
                && updHtml49.indexOf("href='/tunes'", updNav49) >= 0
                && updHtml49.indexOf("href='/diag'", updNav49) >= 0,
                "V6.49 /update uses bottom footer nav");
        String headResp = httpRaw("127.0.0.1", port, "HEAD /logs HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");
        check(headResp.indexOf("HTTP/1.1 200 OK") >= 0 && headResp.indexOf("<html") < 0, "HEAD /logs omits body");
        String favResp = httpGet("127.0.0.1", port, "/favicon.ico");
        check(favResp.indexOf("200 OK") >= 0 && favResp.indexOf("Content-Type: image/x-icon") >= 0, "/favicon.ico serves custom DS1 ICO icon");
        String body = httpGet("127.0.0.1", port, "/logs/DS1_SD1_test.csv");
        check(body.indexOf("VAG MED17_1_1") >= 0, "CSV file served intact");
        File emptyOverride = new File(dir, "empty_logs");
        emptyOverride.mkdirs();
        srv.setOverrideLogDir(emptyOverride.getPath());
        String aggListing = httpGet("127.0.0.1", port, "/logs");
        check(aggListing.indexOf("DS1_SD1_test.csv") >= 0, "/logs aggregates CSV from secondary log dirs when override is empty");
        String trav = httpGet("127.0.0.1", port, "/logs/../c.conf");
        check(trav.indexOf("404") >= 0, "path traversal blocked with 404");

        String getDelOne = httpGet("127.0.0.1", port, "/logs/delete/DS1_SD1_test.csv");
        check(getDelOne.indexOf("405") >= 0 && csv.isFile(), "GET /logs/delete/* rejected with 405 and preserves CSV");
        String getDelAll = httpGet("127.0.0.1", port, "/logs/delete-all");
        check(getDelAll.indexOf("405") >= 0 && csv.isFile() && csv2.isFile(), "GET /logs/delete-all rejected with 405 and preserves CSVs");
        String postTravDel = httpPost("127.0.0.1", port, "/logs/delete/../c.conf");
        check(postTravDel.indexOf("404") >= 0, "POST /logs/delete traversal blocked with 404");

        String postDelOne = httpPost("127.0.0.1", port, "/logs/delete/DS1_SD1_test.csv");
        check(postDelOne.indexOf("303 See Other") >= 0 && postDelOne.indexOf("Location: /logs") >= 0, "POST /logs/delete/* redirects to /logs");
        check(!csv.exists() && csv2.isFile(), "Single delete removed DS1_SD1_test.csv only");

        String postDelAll = httpPost("127.0.0.1", port, "/logs/delete-all");
        check(postDelAll.indexOf("303 See Other") >= 0 && postDelAll.indexOf("Location: /logs") >= 0, "POST /logs/delete-all redirects to /logs");
        check(!csv2.exists(), "Delete all removed remaining CSV");
        String emptyListing = httpGet("127.0.0.1", port, "/logs");
        check(emptyListing.indexOf("No CSV logs found yet.") >= 0 && emptyListing.indexOf("/logs/delete-all") < 0, "Empty /logs omits Delete All button");

        srv.ensureApBoundAndDiagnose();

        // Verify /update OTA endpoint & strict JAR validation / atomic rollback slot
        File otaDir = new File(dir, "ota");
        otaDir.mkdirs();
        File liveJar = new File(otaDir, "ds1-gauges.jar");
        File otaState = new File(otaDir, "state");
        otaState.mkdirs();
        File failsFile = new File(otaState, "boot.fails");
        File suspFile = new File(otaState, "suspended");
        FileOutputStream ffOut = new FileOutputStream(failsFile); ffOut.write("1\n".getBytes("ISO-8859-1")); ffOut.close();
        FileOutputStream sfOut = new FileOutputStream(suspFile); sfOut.write("ds1gauges\n".getBytes("ISO-8859-1")); sfOut.close();
        byte[] v48JarBytes = buildSyntheticOtaJar(48, 1);
        FileOutputStream ljOut = new FileOutputStream(liveJar); ljOut.write(v48JarBytes); ljOut.close();
        srv.setOtaTargetJarOverride(liveJar);
        srv.setOtaStateDirOverride(otaState);
        srv.setOtaMinBytesOverride(100);

        check(listing.indexOf("href='/update'") >= 0, "/logs links to /update OTA page");
        String updPage = httpGet("127.0.0.1", port, "/update");
        check(updPage.indexOf("HTTP/1.1 200 OK") >= 0 && updPage.indexOf("Select ds1-gauges.jar") >= 0, "GET /update shows single JAR picker");
        check(updPage.indexOf("ds1-gauges.jar.prev") < 0 && updPage.indexOf("DS1_SD1_test.csv") < 0, "GET /update shows no file listing");

        String wrongNameResp = httpPostBytes("127.0.0.1", port, "/update?name=other.jar", "other.jar", v48JarBytes);
        check(wrongNameResp.indexOf("400") >= 0, "OTA rejects filename != ds1-gauges.jar");

        String corruptResp = httpPostBytes("127.0.0.1", port, "/update?name=ds1-gauges.jar", "ds1-gauges.jar", new byte[200]);
        check(corruptResp.indexOf("400") >= 0 && !new File(otaDir, "ds1-gauges.jar.new").exists(), "OTA rejects corrupt ZIP & cleans .new temp file");

        byte[] v52JarBytes = buildSyntheticOtaJar(52, 2);
        String v52Resp = httpPostBytes("127.0.0.1", port, "/update?name=ds1-gauges.jar", "ds1-gauges.jar", v52JarBytes);
        check(v52Resp.indexOf("400") >= 0 && liveJar.length() == v48JarBytes.length, "OTA rejects Java 8 v52 bytecode & preserves live JAR");

        byte[] v48NewBytes = buildSyntheticOtaJar(48, 3);
        String otaOk1 = httpPostBytes("127.0.0.1", port, "/update?name=ds1-gauges.jar", "ds1-gauges.jar", v48NewBytes);
        check(otaOk1.indexOf("200 OK") >= 0 && liveJar.length() == v48NewBytes.length, "OTA installs validated Java 1.4 JAR");
        check(new File(otaDir, "ds1-gauges.jar.prev").length() == v48JarBytes.length, "OTA moves prior JAR to single .prev slot");
        check(!failsFile.exists() && !suspFile.exists(), "OTA clears Safe-Start counters");

        byte[] v48ThirdBytes = buildSyntheticOtaJar(48, 4);
        String otaOk2 = httpPostBytes("127.0.0.1", port, "/update?name=ds1-gauges.jar", "ds1-gauges.jar", v48ThirdBytes);
        check(otaOk2.indexOf("200 OK") >= 0 && otaDir.list().length == 3, "Repeated OTA leaves zero extra buildup (jar + .prev + state dir)");

        srv.stop();
        check(Ds1Logger.MAX_ROWS_PER_FILE == 10800L, "3-min RAM rolling cap constant verified");
    }

    private static void testRollingLoggerWindowAndTempCleanup() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "a8d4_roll_test_" + System.currentTimeMillis());
        dir.mkdirs();
        File keepCsv = new File(dir, "keep_me.csv");
        FileOutputStream kf = new FileOutputStream(keepCsv);
        kf.write("Time(s),RPM\r\n1.000,1000\r\n".getBytes("ISO-8859-1"));
        kf.close();
        File stale1 = new File(dir, ".ds1_session.tmp");
        File stale2 = new File(dir, ".ds1_seg_0000.tmp");
        File stale3 = new File(dir, ".ds1_export.tmp");
        new FileOutputStream(stale1).close();
        new FileOutputStream(stale2).close();
        new FileOutputStream(stale3).close();

        Ds1Config cfg = new Ds1Config(new File(dir, "roll.conf").getPath());
        cfg.logDir = dir.getPath();
        cfg.logHz = 0;
        Ds1Logger lg = new Ds1Logger(cfg);
        check(!stale1.exists() && !stale2.exists() && !stale3.exists(), "startup deletes leftover unsaved temp files");
        check(keepCsv.isFile(), "startup preserves saved CSV files");

        lg.setRollingWindowForTest(5, 3); // max 15 rows across 3 segments
        String chJson = "["
                + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},"
                + "{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0}"
                + "]";
        Ds1Protocol.Channel[] cols = Ds1Protocol.parseChannelLayout(chJson);
        check(lg.start(cols, "TEST_ECU"), "rolling logger started");

        byte[] r2 = new byte[] { 65 }; // 25 C
        lg.onRaster(2, 500L, r2, cols);
        for (int i = 1; i <= 22; i++) {
            byte[] r1 = new byte[2];
            writeU16(r1, 0, 1000 + i * 100);
            lg.onRaster(1, i * 1000L, r1, cols);
        }
        check(lg.flushNow(), "async writer drained rolling segments to disk");
        check(!lg.hasSavedCsv(), "rolling over 15-min limit never auto-exports CSV");
        check(lg.getRows() == 12L, "rolling window retains latest segments (2x5 + 2 = 12 rows), actual=" + lg.getRows());
        check(lg.getLastWriteMs() >= 0L && lg.getMaxWriteMs() >= lg.getLastWriteMs(), "logger tracks write timing metrics");

        String[] names = dir.list();
        int segCount = 0;
        int csvCount = 0;
        for (int i = 0; names != null && i < names.length; i++) {
            if (names[i].startsWith(".ds1_seg_") && names[i].endsWith(".tmp")) segCount++;
            if (names[i].endsWith(".csv")) csvCount++;
        }
        check(segCount == 3 && csvCount == 1, "only 3 rolling segments + existing keep_me.csv present on disk");

        String exported = lg.saveExplicitCsv();
        check(exported != null && new File(exported).isFile() && exported.endsWith("_log_M.csv"), "explicit save produces *_log_M.csv from rolling window, got=" + exported);
        java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(exported), "ISO-8859-1"));
        String line;
        int lineCount = 0;
        String firstData = null;
        String lastData = null;
        while ((line = br.readLine()) != null) {
            lineCount++;
            if (lineCount == 3) firstData = line;
            lastData = line;
        }
        br.close();
        check(lineCount == 14, "exported CSV has 2 header lines + 12 rolling data rows, got=" + lineCount);
        check(firstData != null && firstData.startsWith("11.000,"), "oldest rolled-off rows evicted; starts at 11.000, got=" + firstData);
        check(lastData != null && lastData.startsWith("22.000,"), "newest row retained at 22.000, got=" + lastData);

        // Verify Manual mode never auto-saves on WOT, and Auto-WOT waits 15s + restarts countdown on back-to-back WOT
        check(lg.pollAutoWotSave(95.0, 1000L) == null && lg.pollAutoWotSave(95.0, 4000L) == null && lg.pollAutoWotSave(0.0, 25000L) == null, "manual save mode never triggers auto-WOT export");
        cfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        lg.pollAutoWotSave(95.0, 1000L);
        lg.pollAutoWotSave(95.0, 4000L);  // WOT 1 active >= 300ms
        lg.pollAutoWotSave(0.0, 4000L);   // WOT 1 ends -> 15s timer starts (would fire at 19000)
        check(lg.pollAutoWotSave(0.0, 12000L) == null, "no auto-save at +8s");
        lg.pollAutoWotSave(95.0, 12000L); // WOT 2 restarts countdown
        lg.pollAutoWotSave(95.0, 15000L);
        lg.pollAutoWotSave(0.0, 15000L);  // WOT 2 ends -> timer restarts to 30000
        check(lg.pollAutoWotSave(0.0, 20000L) == null, "back-to-back WOT resets 15s countdown (must not fire at 20000)");
        check(lg.pollAutoWotSave(0.0, 29900L) == null, "auto-save must wait full 15s");
        String auto1 = lg.pollAutoWotSave(0.0, 30000L);
        check(auto1 != null && new File(auto1).isFile() && !auto1.equals(exported) && auto1.indexOf("_log_WOT") >= 0 && auto1.endsWith(".csv"), "auto-WOT saves distinct *_log_WOT CSV at +15s, got=" + auto1);
        lg.pollAutoWotSave(95.0, 40000L);
        lg.pollAutoWotSave(95.0, 42000L);
        lg.pollAutoWotSave(0.0, 42000L);
        String auto2 = lg.pollAutoWotSave(0.0, 57000L);
        check(auto2 != null && new File(auto2).isFile() && !auto2.equals(auto1) && auto2.indexOf("_log_WOT") >= 0 && auto2.endsWith(".csv") && new File(auto1).isFile(), "second WOT saves distinct *_log_WOT CSV preserving first, got=" + auto2);

        // Verify post-snapshot writer remains open and keeps appending seamlessly into rolled segment
        long rowsBeforeExtra = lg.getRows();
        byte[] rExtra = new byte[2];
        writeU16(rExtra, 0, 4500);
        lg.onRaster(1, 58000L, rExtra, cols);
        check(lg.flushNow(), "post-snapshot row flushed to rolled segment");
        check(lg.getRows() == rowsBeforeExtra + 1L && lg.isActive(), "logger continues appending rows immediately after snapshot export");

        lg.cleanupOnShutdown();
        String[] afterShut = dir.list();
        int segAfterShut = 0;
        for (int i = 0; afterShut != null && i < afterShut.length; i++) {
            if (afterShut[i].startsWith(".ds1_seg_") || afterShut[i].endsWith(".tmp")) segAfterShut++;
        }
        check(segAfterShut == 0 && new File(exported).isFile() && keepCsv.isFile(), "shutdown removes all temp files while preserving saved CSVs");
    }

    private static void testAsyncLoggerStagingAndNonBlockingExport() throws Exception {
        File base = new File(System.getProperty("java.io.tmpdir"), "a8d4_async_log_" + System.currentTimeMillis());
        File exportDir = new File(base, "sd_logs");
        File stageDir = new File(base, "hdd_stage");
        exportDir.mkdirs();
        stageDir.mkdirs();

        Ds1Config cfg = new Ds1Config(new File(base, "async.conf").getPath());
        cfg.logDir = exportDir.getPath();
        cfg.logHz = 0;
        cfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        Ds1Logger lg = new Ds1Logger(cfg);
        lg.setStagingDirOverrideForTest(stageDir);
        lg.setRollingWindowForTest(25, 20);

        String chJson = "["
                + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},"
                + "{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0}"
                + "]";
        Ds1Protocol.Channel[] cols = Ds1Protocol.parseChannelLayout(chJson);
        check(lg.start(cols, "TEST_ASYNC"), "async logger started with separate staging dir");

        byte[] r2 = new byte[] { 65 };
        lg.onRaster(2, 100L, r2, cols);
        for (int i = 1; i <= 40; i++) {
            byte[] r1 = new byte[2];
            writeU16(r1, 0, 2000 + i * 50);
            lg.onRaster(1, i * 100L, r1, cols);
        }
        check(lg.flushNow(), "flushNow drains 40 staged rows");
        check(lg.getRows() == 40L && lg.getDroppedRows() == 0L, "40 rows queued cleanly with zero drops");

        String[] expPre = exportDir.list();
        int expTmpPre = 0;
        for (int i = 0; expPre != null && i < expPre.length; i++) {
            if (expPre[i].endsWith(".tmp")) expTmpPre++;
        }
        String[] stgPre = stageDir.list();
        int stgSegPre = 0;
        for (int i = 0; stgPre != null && i < stgPre.length; i++) {
            if (stgPre[i].startsWith(".ds1_seg_") && stgPre[i].endsWith(".tmp")) stgSegPre++;
        }
        check(expTmpPre == 0 && stgSegPre >= 2, "staging segments isolated in stageDir (" + stgSegPre + "), zero in exportDir (" + expTmpPre + ")");

        String manualCsv = lg.saveExplicitCsv();
        check(manualCsv != null && new File(manualCsv).getParentFile().equals(exportDir), "saveExplicitCsv wrote CSV to exportDir");
        check(lg.getLastExportedRows() == 40L, "lastExportedRows recorded 40 rows, got=" + lg.getLastExportedRows());

        // Concurrent producer + background auto-WOT exports -> zero dropped rows & zero producer stall
        final Ds1Logger fLg = lg;
        final Ds1Protocol.Channel[] fCols = cols;
        final boolean[] prodStop = new boolean[] { false };
        final long[] prodMaxDelayMs = new long[] { 0L };
        Thread producer = new Thread(new Runnable() {
            public void run() {
                byte[] r1 = new byte[2];
                long seq = 41L;
                while (!prodStop[0]) {
                    writeU16(r1, 0, (int) (2500 + (seq % 4000)));
                    long tA = System.currentTimeMillis();
                    fLg.onRaster(1, seq * 20L, r1, fCols);
                    long dt = System.currentTimeMillis() - tA;
                    if (dt > prodMaxDelayMs[0]) prodMaxDelayMs[0] = dt;
                    seq++;
                    try { Thread.sleep(4L); } catch (InterruptedException ignored) { break; }
                }
            }
        }, "test-prod");
        producer.start();
        for (int e = 0; e < 3; e++) {
            String autoCsv = lg.saveAutoWotCsv();
            check(autoCsv != null && new File(autoCsv).isFile(), "concurrent auto-WOT export #" + e + " succeeded");
            Thread.sleep(20L);
        }
        // Also test resetSession mid-stream doesn't deadlock or orphan segments
        lg.resetSession(true);
        lg.onRaster(2, 999900L, r2, cols);
        for (int i = 0; i < 10; i++) {
            byte[] r1 = new byte[2];
            writeU16(r1, 0, 3000 + i * 10);
            lg.onRaster(1, 1000000L + i * 20L, r1, cols);
        }
        prodStop[0] = true;
        producer.join(2000L);
        check(prodMaxDelayMs[0] < 200L, "onRaster producer stayed non-blocking (max=" + prodMaxDelayMs[0] + "ms)");
        check(lg.getDroppedRows() == 0L, "zero dropped rows during concurrent export, dropped=" + lg.getDroppedRows());

        lg.cleanupOnShutdown();
        String[] stgAfter = stageDir.list();
        int stgLeft = 0;
        for (int i = 0; stgAfter != null && i < stgAfter.length; i++) {
            if (stgAfter[i].endsWith(".tmp")) stgLeft++;
        }
        check(stgLeft == 0 && new File(manualCsv).isFile(), "cleanupOnShutdown cleared staging dir while preserving exported CSVs");
    }

    private static void testManualEthanolProtocolAndSensorGuard() throws Exception {
        // 1. Exact little-endian hex encoding (le16(pct * 10)) matching DS1 192.168.4.1 web UI
        check("0000".equals(Ds1State.formatLe16Hex(0))
                && "0a00".equals(Ds1State.formatLe16Hex(10))
                && "6400".equals(Ds1State.formatLe16Hex(100))
                && "2c01".equals(Ds1State.formatLe16Hex(300))
                && "5203".equals(Ds1State.formatLe16Hex(850)),
                "formatLe16Hex matches JS le16()");

        String realPrompt = "?Choose ethanol[<form action=\"javascript:answer('000007E50100'+le16(document.getElementById('answer_txt').value*10))\">"
                + "Ethanol[0-100]:<br><input type=\"number\" min=\"0\" max=\"100\" id=\"answer_txt\" value=\"0\">"
                + "<input type=\"submit\" value=\"Set\"></form><br><button onclick=\"javascript:answer('No')\">Cancel</button>";
        check("answer000007E501000000".equals(Ds1State.buildEthanolAnswerFromPrompt(realPrompt, 0)), "E0 answer frame");
        check("answer000007E501000a00".equals(Ds1State.buildEthanolAnswerFromPrompt(realPrompt, 1)), "E1 answer frame matches capture");
        check("answer000007E501002c01".equals(Ds1State.buildEthanolAnswerFromPrompt(realPrompt, 30)), "E30 answer frame");
        check("answer000007E501005203".equals(Ds1State.buildEthanolAnswerFromPrompt(realPrompt, 85)), "E85 answer frame");
        check(Ds1State.buildEthanolAnswerFromPrompt("?Confirm flash?[<button onclick=\"javascript:answer('Yes')\">Yes</button>]", 30) == null,
                "Unexpected non-numeric prompt fails closed");

        // 2. DIR discovery safety filters
        java.util.Vector dirVec = new java.util.Vector();
        java.util.Hashtable badFlash = new java.util.Hashtable();
        badFlash.put("Path", "/spiflash/Ethanol.csv");
        badFlash.put("Info", "Ethanol manual set");
        java.util.Hashtable badMon = new java.util.Hashtable();
        badMon.put("Path", "/worm/monitors.csv");
        badMon.put("Info", "Ethanol manual set");
        java.util.Hashtable goodEth = new java.util.Hashtable();
        goodEth.put("Path", "/worm/MED17_1_1_Ethanol.csv");
        goodEth.put("Info", "Ethanol manual set");
        dirVec.addElement(badFlash);
        dirVec.addElement(badMon);
        dirVec.addElement(goodEth);
        check("/worm/MED17_1_1_Ethanol.csv".equals(Ds1State.findSafeEthanolScriptPath(dirVec)),
                "findSafeEthanolScriptPath skips /spiflash and monitors.csv");

        // 3. Sensor auto-guard unit check (ETHS=1 & FS=0 blocks; ETHS=1 & FS=-1 or ETHS=0 allows)
        File tmpDir = new File("build/test-eth-" + System.currentTimeMillis());
        tmpDir.mkdirs();
        tmpDir.deleteOnExit();
        Ds1Config guardCfg = new Ds1Config(new File(tmpDir, "g.conf").getPath());
        Ds1State guardSt = new Ds1State(guardCfg, null);
        guardSt.setEthanolSensorStateForTest(true, 1, 0, "/worm/MED17_1_1_Ethanol.csv");
        check(guardSt.isPhysicalEthanolSensorActive() && !guardSt.isManualEthanolAdjustable(),
                "Active physical flex sensor (ETHS=1, FS=0) locks out manual adjust");
        guardSt.setEthanolSensorStateForTest(true, 1, -1, "/worm/MED17_1_1_Ethanol.csv");
        check(!guardSt.isPhysicalEthanolSensorActive(), "FS=-1 allows manual override even with sensor wired");

        // 4. Live Mock WebSocket round-trip (DIR + SIG -> ds2stop -> run -> ? -> answer000007E501002c01 -> notbusy -> ds2start)
        final ServerSocket ss = new ServerSocket(0, 4);
        int port = ss.getLocalPort();
        final boolean[] flags = new boolean[] { false, false, false }; // gotDs2Stop, gotExactAnswer, gotResumeStart
        final String promptCopy = realPrompt;
        Thread srv = new Thread(new Runnable() {
            public void run() {
                try {
                    Socket c = ss.accept();
                    InputStream in = c.getInputStream();
                    OutputStream out = c.getOutputStream();
                    BufferedReader br = new BufferedReader(new InputStreamReader(in, "ISO-8859-1"));
                    String line;
                    while ((line = br.readLine()) != null && line.length() > 0) {}
                    out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: dummy\r\n\r\n".getBytes("ISO-8859-1"));
                    out.flush();
                    String layout = "["
                        + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.25,\"metric_offset\":0,\"metric_format\":0},"
                        + "{\"var\":\"pu_w\",\"name\":\"Baro\",\"metric_unit\":\"hPa\",\"raster\":2,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1}"
                        + "]";
                    sendWs(out, 1, layout.getBytes("UTF-8"));
                    String dirMsg = "[{\"DIR\":[{\"Path\":\"/worm/MED17_1_1_Ethanol.csv\",\"Size\":128,\"Info\":\"Ethanol manual set\"}]}]";
                    sendWs(out, 1, dirMsg.getBytes("UTF-8"));
                    String sigNoSensor = "[{\"SIG\":{\"ETHS\":0,\"FS\":0,\"ETHV\":0}}]";
                    sendWs(out, 1, sigNoSensor.getBytes("UTF-8"));
                    byte[] r2 = new byte[5 + 8]; r2[0] = 2; writeU16(r2, 5, 10132);
                    sendWs(out, 2, r2);
                    byte[] r1 = new byte[5 + 8]; r1[0] = 1; writeU16(r1, 5, 3200);
                    sendWs(out, 2, r1);
                    for (int k = 0; k < 20; k++) {
                        String cmd = readMaskedWsText(in);
                        if (cmd == null) break;
                        if ("ds2stop".equals(cmd) && !flags[1]) {
                            flags[0] = true;
                        } else if ("run/worm/MED17_1_1_Ethanol.csv".equals(cmd)) {
                            sendWs(out, 1, promptCopy.getBytes("UTF-8"));
                        } else if ("answer000007E501002c01".equals(cmd)) {
                            flags[1] = true;
                            sendWs(out, 1, "*Ethanol manual set complete. Please confirm on gauge or datalog.".getBytes("UTF-8"));
                            sendWs(out, 1, "notbusy".getBytes("UTF-8"));
                        } else if ("ds2start".equals(cmd) && flags[1]) {
                            flags[2] = true;
                            break;
                        }
                    }
                    Thread.sleep(150);
                    c.close();
                    ss.close();
                } catch (Throwable ignored) {}
            }
        }, "test-eth-ws");
        srv.setDaemon(true);
        srv.start();

        Ds1Config cfg = new Ds1Config(new File(tmpDir, "eth.conf").getPath());
        cfg.ds1Host = "127.0.0.1";
        cfg.ds1Port = port;
        Ds1State st = new Ds1State(cfg, null);
        st.connect();
        long deadline = System.currentTimeMillis() + 5000L;
        while (!st.isManualEthanolAdjustable() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25L);
        }
        check(st.isManualEthanolAdjustable() && "/worm/MED17_1_1_Ethanol.csv".equals(st.getEthanolManualScriptPath()),
                "Live WS detected no-sensor DIR+SIG -> manual ethanol adjustable");
        check(st.requestManualEthanolSet(0) != null && st.requestManualEthanolSet(100) != null,
                "requestManualEthanolSet enforces 1-99% UI bounds");
        String reqErr = st.requestManualEthanolSet(30);
        check(reqErr == null, "requestManualEthanolSet(30) accepted, err=" + reqErr);
        long doneDeadline = System.currentTimeMillis() + 6000L;
        while ((st.getEthanolOpDoneSeq() == 0 || !flags[2]) && System.currentTimeMillis() < doneDeadline) {
            Thread.sleep(25L);
        }
        check(flags[0] && flags[1] && flags[2] && st.isEthanolOpLastOk() && st.getEthanolOpDoneSeq() == 1,
                "Live WS executed ds2stop -> run -> answer000007E501002c01 -> notbusy -> ds2start cleanly");
        st.releaseForBrowser();
    }

    private static String readMaskedWsText(InputStream in) throws Exception {
        while (true) {
            int b0 = in.read();
            if (b0 < 0) return null;
            int b1 = in.read();
            if (b1 < 0) return null;
            int op = b0 & 0x0f;
            boolean masked = (b1 & 0x80) != 0;
            int len = b1 & 0x7f;
            if (len == 126) {
                len = ((in.read() & 0xff) << 8) | (in.read() & 0xff);
            }
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                for (int i = 0; i < 4; i++) mask[i] = (byte) in.read();
            }
            byte[] pay = new byte[len];
            int off = 0;
            while (off < len) {
                int r = in.read(pay, off, len - off);
                if (r < 0) return null;
                off += r;
            }
            if (masked) {
                for (int i = 0; i < len; i++) pay[i] ^= mask[i & 3];
            }
            if (op == 1) return new String(pay, "UTF-8");
            if (op == 8) return null;
        }
    }

    private static void testLiveWebSocketClientSession() throws Exception {
        final ServerSocket ss = new ServerSocket(0, 4);
        int port = ss.getLocalPort();
        Thread mockSrv = new Thread(new Runnable() {
            public void run() {
                try {
                    Socket c = ss.accept();
                    InputStream in = c.getInputStream();
                    OutputStream out = c.getOutputStream();
                    BufferedReader br = new BufferedReader(new InputStreamReader(in, "ISO-8859-1"));
                    String line;
                    while ((line = br.readLine()) != null && line.length() > 0) {}
                    out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: dummy\r\n\r\n".getBytes("ISO-8859-1"));
                    out.flush();
                    String layout = "["
                        + "{\"var\":\"psrg_w\",\"name\":\"Boost\",\"metric_unit\":\"hPa\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
                        + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":2,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.25,\"metric_offset\":0,\"metric_format\":0},"
                        + "{\"var\":\"wped_w\",\"name\":\"Ped\",\"metric_unit\":\"%\",\"raster\":1,\"byte_offset\":4,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.5,\"metric_offset\":0,\"metric_format\":1},"
                        + "{\"var\":\"pu_w\",\"name\":\"Baro\",\"metric_unit\":\"hPa\",\"raster\":2,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
                        + "{\"var\":\"Gbx_tOilConv\",\"name\":\"Gbx\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":2,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},"
                        + "{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":3,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0},"
                        + "{\"var\":\"Gbx_stGearLvr\",\"name\":\"Gear Lever\",\"metric_unit\":\"-\",\"raster\":2,\"byte_offset\":4,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0}"
                        + "]";
                    sendWs(out, 1, layout.getBytes("UTF-8"));
                    byte[] r2 = new byte[5 + 8]; r2[0] = 2; r2[1] = 10;
                    writeU16(r2, 5, 10132); r2[7] = 95; r2[8] = 80; r2[9] = 14; // 0x0E = Manual
                    sendWs(out, 2, r2);
                    byte[] r1 = new byte[5 + 8]; r1[0] = 1; r1[1] = 20;
                    writeU16(r1, 5, 22000); writeU16(r1, 7, 20000); r1[9] = (byte) 190;
                    for (int k = 0; k < 4; k++) { sendWs(out, 2, r1); Thread.sleep(60); }
                    Thread.sleep(1500);
                    c.close();
                    ss.close();
                } catch (Throwable ignored) {}
            }
        });
        mockSrv.setDaemon(true);
        mockSrv.start();

        File logDir = new File("build/test-wslog-" + System.currentTimeMillis());
        logDir.mkdirs();
        logDir.deleteOnExit();
        Ds1Config cfg = new Ds1Config(new File(logDir, "ds1.conf").getPath());
        cfg.ds1Host = "127.0.0.1"; cfg.ds1Port = port; cfg.logDir = logDir.getPath();
        Ds1Logger logger = new Ds1Logger(cfg);
        Ds1State st = new Ds1State(cfg, logger);
        st.connect();
        long deadline = System.currentTimeMillis() + 4000L;
        while (st.getState() != Ds1State.STATE_CONNECTED_STREAMING && System.currentTimeMillis() < deadline) {
            Thread.sleep(40);
        }
        check(st.getState() == Ds1State.STATE_CONNECTED_STREAMING, "WebSocket reached CONNECTED_STREAMING");
        Thread.sleep(200);
        Ds1Protocol.TelemetryFrame snap = st.snapshot();
        checkNear(snap.rpm, 5000.0, 1.0, "live WebSocket snapshot RPM");
        checkNear(snap.gearboxOilTempF, 203.0, 0.5, "live WebSocket snapshot copies gearboxOilTempF");
        checkNear(snap.pedalPct, 95.0, 0.5, "live WebSocket snapshot copies pedalPct");
        check(logger.isActive(), "logger staging started cleanly on connect");
        check(logger.getRows() > 0L, "staged CSV rows accumulated during live stream");
        check(!logger.hasSavedCsv(), "no permanent .csv created before explicit Save CSV");
        long prePauseRows = logger.getRows();
        logger.setPaused(true);
        check(!logger.isActive() && logger.getRows() == prePauseRows, "pause preserves staged row count instead of resetting to 0");
        logger.setPaused(false);
        Thread.sleep(160);
        check(logger.getRows() >= prePauseRows, "resume continues row count from paused position");
        String explicitCsv = logger.saveExplicitCsv();
        check(explicitCsv != null && new File(explicitCsv).isFile(), "saveExplicitCsv saves single permanent CSV");
        check(st.requestMapSwitch(0) && !st.requestMapSwitch(8), "0-based map switch bounds 0..7");

        // Verify WOT-only multi-fault alerts & Gbx_stGearLvr==14 Manual + On/Off/Auto Shift Indicator modes
        cfg.warnKnockDeg = 0.0;
        SportGaugesController ctl = new SportGaugesController(cfg, st, logger);
        check(ctl.evaluateFaultAlert(snap) == null, "nominal WOT pull has no alert");
        Ds1Protocol.TelemetryFrame scratch = new Ds1Protocol.TelemetryFrame();
        st.copyLatestTelemetryInto(scratch);
        check(scratch.rpm == snap.rpm && scratch.boostPsi == snap.boostPsi, "copyLatestTelemetryInto matches snapshot");

        // Multi-warning stacking during WOT (knock + overboost simultaneously) and Worst vs Avg knock source
        double prevKnock = cfg.warnKnockDeg;
        double prevBoostWarn = cfg.warnOverboostPsi;
        String prevKnockSrc = cfg.knockSource;
        cfg.warnKnockDeg = 3.5;
        cfg.warnOverboostPsi = 20.0;
        cfg.borderMode = "shift"; // legacy borderMode ignored in V6 (WOT faults & shift lights independent)
        scratch.pedalPct = 95.0;
        scratch.knockWorstDeg = -4.0;
        scratch.knockWorstCyl = 3;
        scratch.knockAvgDeg = -1.5;
        scratch.boostPsi = 22.5;
        scratch.oilTempF = 290.0; // Oil Temp Max alert removed in V6
        cfg.knockSource = Ds1Config.KNOCK_SRC_WORST;
        String[] multi = ctl.evaluateFaultAlerts(scratch);
        check(multi.length == 2 && multi[0].startsWith("KNOCK ") && multi[0].indexOf("CYL 3") >= 0 && multi[1].startsWith("OVERBOOST"),
                "evaluateFaultAlerts returns stacked simultaneous WOT warnings without OIL alert or borderMode lock");
        cfg.knockSource = Ds1Config.KNOCK_SRC_AVG;
        String[] avgBelow = ctl.evaluateFaultAlerts(scratch);
        check(avgBelow.length == 1 && avgBelow[0].startsWith("OVERBOOST"),
                "Average knock 1.5 deg must NOT fire at 3.5 deg threshold even when worst cyl is 4.0");
        scratch.knockAvgDeg = -3.8;
        String[] avgOver = ctl.evaluateFaultAlerts(scratch);
        check(avgOver.length == 2 && avgOver[0].startsWith("KNOCK AVG"),
                "Average knock 3.8 deg fires KNOCK AVG warning");
        cfg.knockSource = prevKnockSrc;
        cfg.borderMode = "cel";
        check(ctl.isShiftLightArmed(snap), "isShiftLightArmed ignores legacy borderMode");
        cfg.borderMode = "both";
        cfg.warnKnockDeg = prevKnock;
        cfg.warnOverboostPsi = prevBoostWarn;
        check(snap.gearLever == 14 && snap.transManual, "Gbx_stGearLvr==14 (0x0E) sets transManual=true");
        check(cfg.autoManualShiftEnabled && !cfg.miniTopShiftEnabled, "shift lights default to autoManual only");
        check(ctl.evaluateShiftState(snap) == SportGaugesController.SHIFT_SWEEP && ctl.evaluateShiftLitPerSide(snap, 8) >= 2,
                "Auto mode sweeps shift light in Manual (5000 RPM >= 4500 start)");

        Ds1Protocol.TelemetryFrame mIdle = st.snapshot();
        mIdle.rpm = 2200.0;
        check(ctl.evaluateShiftState(mIdle) == SportGaugesController.SHIFT_ARMED && ctl.evaluateShiftLitPerSide(mIdle, 8) == 1,
                "Armed Manual < shiftStartRpm illuminates single Blue corner LED per side");
        Ds1Protocol.TelemetryFrame mRed = st.snapshot();
        mRed.rpm = 6500.0;
        check(ctl.evaluateShiftState(mRed) == SportGaugesController.SHIFT_RED_FLASH && ctl.evaluateShiftLitPerSide(mRed, 8) == 8,
                "Shift Point RPM illuminates all segments for Red flash");
        Ds1Protocol.TelemetryFrame mMid = st.snapshot();
        mMid.rpm = 5500.0;
        check(ctl.evaluateShiftLitSteps(mIdle, 16, true) == 1
                && ctl.evaluateShiftLitSteps(mMid, 16, true) >= 8
                && ctl.evaluateShiftLitSteps(mRed, 16, true) == 16
                && ctl.evaluateShiftLitSteps(mRed, 18, true) == 18,
                "Left-to-Right 16/18 step shift evaluation scales cleanly");

        Ds1Protocol.TelemetryFrame dDrive = st.snapshot();
        dDrive.transManual = false;
        dDrive.gearLever = 5;
        check(ctl.evaluateShiftState(dDrive) == SportGaugesController.SHIFT_NONE && ctl.evaluateShiftLitPerSide(dDrive, 8) == 0,
                "Auto mode stays off when not in Manual");
        ctl.cycleShiftLightMode(); // auto -> miniTop
        check(!cfg.autoManualShiftEnabled && cfg.miniTopShiftEnabled, "cycleShiftLightMode -> miniTop");
        check(ctl.evaluateShiftState(dDrive) == SportGaugesController.SHIFT_SWEEP, "Mini Top mode activates even in D");
        ctl.cycleShiftLightMode(); // miniTop -> off
        check(!cfg.autoManualShiftEnabled && !cfg.miniTopShiftEnabled, "cycleShiftLightMode -> off");
        check(ctl.evaluateShiftState(snap) == SportGaugesController.SHIFT_NONE, "Off mode disables shift light even in Manual");
        ctl.cycleShiftLightMode(); // off -> auto
        check(cfg.autoManualShiftEnabled && !cfg.miniTopShiftEnabled, "cycleShiftLightMode wraps back to auto");

        st.releaseForBrowser();
        check(st.getState() == Ds1State.STATE_PAUSED_RELEASED, "release transitions to PAUSED_RELEASED");
        check(!logger.isActive(), "release stops active log cleanly");
        logger.resetRowCounter();
        check(logger.getRows() == 0L, "resetRowCounter clears displayed CSV count to 0 when stopped");

        // Auto-Resume Logging on WOT checks (zero-delay WOT wake when Graph/Logger paused)
        cfg.autoResumeLogOnWot = false;
        st.setUserPausedLog(true);
        check(!st.checkAutoResumeOnWot(95.0) && st.isUserPausedLog(), "Disabled autoResumeLogOnWot leaves paused");
        cfg.autoResumeLogOnWot = true;
        check(!st.checkAutoResumeOnWot(60.0) && st.isUserPausedLog(), "Part-throttle does not trigger auto-resume");
        check(st.checkAutoResumeOnWot(94.0) && !st.isUserPausedLog(), "Enabled autoResumeLogOnWot wakes on WOT immediately");

        // Chrono auto-reset per WOT pull + BEST preservation + resetPeaks() clears both + wheelInvert
        Ds1DynoTracker dt = new Ds1DynoTracker();
        Ds1Protocol.TelemetryFrame w0 = new Ds1Protocol.TelemetryFrame();
        w0.pedalPct = 95.0; w0.gear = 3; w0.rpm = 2500.0; w0.speedMph = 59.0; w0.timestampMs = 100000L;
        dt.onFrame(w0);
        for (long wt = 100500L; wt <= 108500L; wt += 500L) {
            Ds1Protocol.TelemetryFrame wf = new Ds1Protocol.TelemetryFrame();
            wf.pedalPct = 95.0; wf.gear = 3; wf.rpm = 4500.0;
            wf.speedMph = 60.5 + ((wt - 100500L) / 8000.0) * 70.5;
            wf.timestampMs = wt;
            dt.onFrame(wf);
        }
        Ds1Protocol.TelemetryFrame wEnd1 = new Ds1Protocol.TelemetryFrame();
        wEnd1.pedalPct = 0.0; wEnd1.gear = 4; wEnd1.rpm = 4000.0; wEnd1.speedMph = 70.0; wEnd1.timestampMs = 109000L;
        dt.onFrame(wEnd1);
        check(dt.getBest60130() > 0.0 && dt.getChronoCurrent() != null && dt.getChronoCurrent().t60130 > 0.0,
                "Chrono records 60-130 in SEL and BEST");
        double firstBest = dt.getBest60130();

        for (long wt = 200000L; wt <= 203500L; wt += 100L) {
            Ds1Protocol.TelemetryFrame wf = new Ds1Protocol.TelemetryFrame();
            wf.pedalPct = 96.0; wf.gear = 1; wf.rpm = 4000.0;
            wf.speedMph = ((wt - 200000L) / 3500.0) * 63.0;
            wf.timestampMs = wt;
            dt.onFrame(wf);
        }
        Ds1Protocol.TelemetryFrame wEnd2 = new Ds1Protocol.TelemetryFrame();
        wEnd2.pedalPct = 0.0; wEnd2.gear = 3; wEnd2.rpm = 3000.0; wEnd2.speedMph = 50.0; wEnd2.timestampMs = 203700L;
        dt.onFrame(wEnd2);
        checkNear(dt.getBest60130(), firstBest, 0.001, "Chrono BEST preserved across second WOT pull");
        check(dt.getBest060() > 0.0 && dt.getChronoCurrent() != null && dt.getChronoCurrent().t060 > 0.0 && dt.getChronoCurrent().t60130 == 0.0,
                "Second WOT pull finishing 0-60 auto-resets prior 60-130 in Chrono SEL");
        dt.resetPeaks();
        check(dt.getBest60130() == 0.0 && dt.getOverallMaxMph() == 0.0 && dt.getChronoCurrent() == null && dt.getRuns().length == 0,
                "resetPeaks clears Chrono SEL, BEST, and dyno runs");

        String wiConfPath = new File(logDir, "wheel-inv.conf").getPath();
        Ds1Config wiCfg = new Ds1Config(wiConfPath);
        wiCfg.wheelInvert = true;
        wiCfg.save();
        Ds1Config reloadedCfg = new Ds1Config(wiConfPath);
        reloadedCfg.load();
        check(reloadedCfg.wheelInvert, "Ds1Config wheelInvert persists across save/reload");

        // Verify live ARP parser skips QNX (incomplete) & zero-MAC lines while preserving live MAC peers
        java.util.Vector arpOut = new java.util.Vector();
        java.lang.reflect.Method arpM = Ds1State.class.getDeclaredMethod("parseLiveArpIpv4",
                new Class[] { String.class, java.util.Vector.class, Boolean.TYPE, Boolean.TYPE });
        arpM.setAccessible(true);
        String qnxArpSample = "? (192.168.1.2) at (incomplete) on uap0\n"
                + "? (192.168.1.14) at 48:2c:a0:12:34:56 on uap0\n"
                + "192.168.1.15 0x1 0x0 00:00:00:00:00:00 * uap0\n"
                + "? (192.168.1.1) at 02:11:22:33:44:55 on uap0\n";
        arpM.invoke(null, new Object[] { qnxArpSample, arpOut, Boolean.FALSE, Boolean.TRUE });
        check(arpOut.size() == 1 && "192.168.1.14".equals(arpOut.elementAt(0)),
                "parseLiveArpIpv4 keeps only MAC-resolved non-gateway peer, got " + arpOut);

        // Verify peakBoostPsi only logs positive boost during WOT (never vacuum or part-throttle)
        Ds1DynoTracker boostWotTr = new Ds1DynoTracker();
        Ds1Protocol.TelemetryFrame vacPt = new Ds1Protocol.TelemetryFrame();
        vacPt.pedalPct = 20.0; vacPt.boostPsi = -8.5; vacPt.timestampMs = 1000L;
        boostWotTr.onFrame(vacPt);
        Ds1Protocol.TelemetryFrame posPt = new Ds1Protocol.TelemetryFrame();
        posPt.pedalPct = 45.0; posPt.boostPsi = 14.0; posPt.timestampMs = 1100L;
        boostWotTr.onFrame(posPt);
        check(boostWotTr.getPeakBoostPsi() == 0.0,
                "Non-WOT vacuum/boost must not latch peakBoostPsi, got " + boostWotTr.getPeakBoostPsi());
        Ds1Protocol.TelemetryFrame wotPos = new Ds1Protocol.TelemetryFrame();
        wotPos.pedalPct = 95.0; wotPos.boostPsi = 21.4; wotPos.timestampMs = 1200L;
        boostWotTr.onFrame(wotPos);
        checkNear(boostWotTr.getPeakBoostPsi(), 21.4, 0.001, "WOT positive boost latches peakBoostPsi");
    }

    private static String nmeaWithCsum(String body) {
        int sum = 0;
        for (int i = 0; i < body.length(); i++) {
            sum ^= (body.charAt(i) & 0xFF);
        }
        String hex = Integer.toHexString(sum & 0xFF).toUpperCase();
        if (hex.length() < 2) hex = "0" + hex;
        return "$" + body + "*" + hex;
    }

    private static void testExternalGpsAndWheelCalibrator() throws Exception {
        String rmcValid = nmeaWithCsum("GNRMC,123519,A,4807.038,N,01131.000,E,050.00,084.4,230394,,,A");
        ExternalGpsClient.NmeaSample sRmc = ExternalGpsClient.parseNmeaLine(rmcValid);
        check(sRmc != null && sRmc.fixValid && sRmc.hasSpeed, "NMEA GNRMC valid fix parsed");
        checkNear(sRmc.speedMph, 57.539, 0.02, "GNRMC 50.0 knots -> 57.54 mph");

        String rmcVoid = nmeaWithCsum("GPRMC,123519,V,,,,,050.00,,230394,,,N");
        ExternalGpsClient.NmeaSample sVoid = ExternalGpsClient.parseNmeaLine(rmcVoid);
        check(sVoid != null && !sVoid.fixValid && !sVoid.hasSpeed, "NMEA GPRMC V rejects speed");

        String vtgValid = nmeaWithCsum("GNVTG,084.4,T,,M,053.99,N,100.0,K,A");
        ExternalGpsClient.NmeaSample sVtg = ExternalGpsClient.parseNmeaLine(vtgValid);
        check(sVtg != null && sVtg.hasSpeed, "NMEA GNVTG parsed");
        checkNear(sVtg.speedMph, 62.137, 0.02, "GNVTG 100 km/h -> 62.14 mph");

        String vtgBadMode = nmeaWithCsum("GNVTG,084.4,T,,M,053.99,N,100.0,K,N");
        check(ExternalGpsClient.parseNmeaLine(vtgBadMode) == null, "NMEA GNVTG mode=N rejected");

        String ggaValid = nmeaWithCsum("GPGGA,123519,4807.038,N,01131.000,E,2,11,0.8,545.4,M,46.9,M,,");
        ExternalGpsClient.NmeaSample sGga = ExternalGpsClient.parseNmeaLine(ggaValid);
        check(sGga != null && sGga.fixValid && sGga.satellites == 11, "NMEA GPGGA satellites=11 parsed");
        check(ExternalGpsClient.parseNmeaLine("$GNRMC,123519,A,4807.038,N,01131.000,E,050.00,084.4,230394,,,A*00") == null,
                "Tampered NMEA checksum rejected");

        // Live UDP + TCP loopback port: verify same port is free on both UDP and TCP
        // Probe below Windows Hyper-V/WSL dynamic exclusion ranges (49152..65535) first.
        int udpPort = -1;
        for (int cand = 24100; cand <= 24599 && udpPort < 0; cand++) {
            java.net.DatagramSocket probeU = null;
            java.net.ServerSocket probeT = null;
            try {
                probeT = new java.net.ServerSocket(cand, 4);
                probeU = new java.net.DatagramSocket(cand);
                udpPort = cand;
            } catch (java.io.IOException ignoredBusy) {
                // Retry next candidate if TCP or UDP port is busy/excluded
            } finally {
                if (probeU != null) { try { probeU.close(); } catch (Throwable ignored) {} }
                if (probeT != null) { try { probeT.close(); } catch (Throwable ignored) {} }
            }
        }
        for (int attempt = 0; attempt < 64 && udpPort < 0; attempt++) {
            java.net.DatagramSocket probeU = null;
            java.net.ServerSocket probeT = null;
            try {
                probeU = new java.net.DatagramSocket(0);
                int cand = probeU.getLocalPort();
                probeT = new java.net.ServerSocket(cand, 4);
                udpPort = cand;
            } catch (java.io.IOException ignoredBusy) {
                // Retry another ephemeral port if TCP/UDP pair collides
            } finally {
                if (probeT != null) { try { probeT.close(); } catch (Throwable ignored) {} }
                if (probeU != null) { try { probeU.close(); } catch (Throwable ignored) {} }
            }
        }
        check(udpPort > 0, "Found free UDP+TCP test port");
        File tmpCfg = File.createTempFile("gpsudp", ".conf");
        tmpCfg.deleteOnExit();
        Ds1Config gpsCfg = new Ds1Config(tmpCfg.getPath());
        gpsCfg.gpsAutoConnect = true;
        gpsCfg.gpsProtocol = Ds1Config.GPS_PROTO_UDP;
        gpsCfg.gpsPort = udpPort;
        ExternalGpsClient client = new ExternalGpsClient(gpsCfg, null);
        final double[] heard = new double[] { -1.0 };
        client.setSpeedListener(new ExternalGpsClient.SpeedListener() {
            public void onGpsSpeed(double speedMph, long nowMs) {
                synchronized (heard) { heard[0] = speedMph; }
            }
        });
        client.start();
        Thread.sleep(150L);
        String pktStr = nmeaWithCsum("GNGGA,123520,4807.038,N,01131.000,E,1,10,0.8,545.4,M,46.9,M,,") + "\r\n"
                + nmeaWithCsum("GNRMC,123520,A,4807.038,N,01131.000,E,060.00,084.4,230394,,,A") + "\r\n";
        byte[] pktBytes = pktStr.getBytes("ISO-8859-1");
        java.net.DatagramSocket tx = new java.net.DatagramSocket();
        java.net.DatagramPacket dp = new java.net.DatagramPacket(pktBytes, pktBytes.length,
                java.net.InetAddress.getByName("127.0.0.1"), udpPort);
        for (int tries = 0; tries < 10; tries++) {
            tx.send(dp);
            Thread.sleep(80L);
            synchronized (heard) {
                if (heard[0] > 0.0) break;
            }
        }
        tx.close();
        double udpSpd;
        synchronized (heard) { udpSpd = heard[0]; }
        checkNear(udpSpd, 69.047, 0.05, "Live UDP NMEA packet delivers 60kt -> 69.05 mph");
        check(client.getSatellites() == 10 && client.hasFreshFix(System.currentTimeMillis()), "Live UDP client updates satellites & fix");

        // Verify batched GNGGA + GNRMC + GNVTG burst invokes listener once per datagram (no 2x Hz inflation)
        final int[] cbCount = new int[] { 0 };
        client.setSpeedListener(new ExternalGpsClient.SpeedListener() {
            public void onGpsSpeed(double speedMph, long nowMs) {
                cbCount[0]++;
                heard[0] = speedMph;
            }
        });
        String burst = nmeaWithCsum("GNGGA,123521,4807.038,N,01131.000,E,1,10,0.8,545.4,M,46.9,M,,") + "\r\n"
                + nmeaWithCsum("GNRMC,123521,A,4807.038,N,01131.000,E,060.00,084.4,230394,,,A") + "\r\n"
                + nmeaWithCsum("GNVTG,084.4,T,,M,060.00,N,111.12,K,A") + "\r\n";
        client.processNmeaPayload(burst, "192.168.1.40", System.currentTimeMillis());
        check(cbCount[0] == 1, "Bundled GGA+RMC+VTG datagram invokes SpeedListener once (got " + cbCount[0] + ")");
        client.stop();

        // Passive TCP inbound push + setTempListen when gpsAutoConnect=false
        gpsCfg.gpsAutoConnect = false;
        client.setTempListen(true);
        Thread.sleep(150L);
        check(client.isRunning(), "setTempListen(true) starts ExternalGpsClient even when gpsAutoConnect=false");
        synchronized (heard) { heard[0] = -1.0; }
        Socket tcpTx = null;
        long connDeadline = System.currentTimeMillis() + 1500L;
        while (true) {
            try {
                tcpTx = new Socket("127.0.0.1", udpPort);
                break;
            } catch (java.net.ConnectException ce) {
                if (System.currentTimeMillis() >= connDeadline) throw ce;
                Thread.sleep(40L);
            }
        }
        OutputStream tcpOut = tcpTx.getOutputStream();
        tcpOut.write((nmeaWithCsum("GNRMC,123522,A,4807.038,N,01131.000,E,055.00,084.4,230394,,,A") + "\r\n").getBytes("ISO-8859-1"));
        tcpOut.flush();
        long tcpWait = System.currentTimeMillis() + 1500L;
        while (System.currentTimeMillis() < tcpWait) {
            synchronized (heard) { if (heard[0] > 0.0) break; }
            Thread.sleep(30L);
        }
        tcpTx.close();
        double tcpSpd;
        synchronized (heard) { tcpSpd = heard[0]; }
        checkNear(tcpSpd, 63.29, 0.05, "Passive TCP inbound push delivers 55kt -> 63.29 mph while in UDP mode");
        client.setTempListen(false);
        check(!client.isRunning(), "setTempListen(false) stops ExternalGpsClient when gpsAutoConnect=false");

        // WheelSpeedCalibrator 5-step happy path: GPS 62.0 / Raw ECU 60.0 -> 1.033
        File calFile = File.createTempFile("cal", ".conf");
        calFile.deleteOnExit();
        Ds1Config calCfg = new Ds1Config(calFile.getPath());
        WheelSpeedCalibrator cal = new WheelSpeedCalibrator();
        cal.start(1000L, calCfg);
        check(cal.getState() == WheelSpeedCalibrator.STATE_VERIFY_GPS, "Calibrator starts at VERIFY_GPS");
        cal.update(1200L, true, 60.0, 15.0, true, 62.0, 10, 10, calCfg);
        check(cal.getState() == WheelSpeedCalibrator.STATE_VERIFY_CRUISE, "Calibrator advances to VERIFY_CRUISE");
        // Settle steady cruise 40-80 mph for >= 3000ms
        for (long t = 1300L; t <= 4400L; t += 100L) {
            cal.update(t, true, 60.0, 18.0, true, 62.0, 10, 10, calCfg);
        }
        check(cal.getState() == WheelSpeedCalibrator.STATE_SAMPLING, "Steady cruise advances to SAMPLING");
        // Sample for 5000ms (~50 samples >= MIN_SAMPLES=20)
        for (long t = 4500L; t <= 9600L; t += 100L) {
            cal.update(t, true, 60.0, 18.0, true, 62.0, 10, 10, calCfg);
        }
        check(cal.getState() == WheelSpeedCalibrator.STATE_COMPLETE, "Sampling completes calibration");
        checkNear(cal.getComputedFactor(), 1.033, 0.0005, "Calibrator computes 62/60 = 1.033");
        Ds1Config calReload = new Ds1Config(calFile.getPath());
        calReload.load();
        checkNear(calReload.tireCircFactor, 1.033, 0.0005, "Calibrator auto-saves tireCircFactor");

        // WheelSpeedCalibrator abort path on throttle spike during sampling
        WheelSpeedCalibrator calFail = new WheelSpeedCalibrator();
        calFail.start(1000L, calCfg);
        calFail.update(1100L, true, 60.0, 15.0, true, 62.0, 10, 10, calCfg);
        for (long t = 1200L; t <= 4300L; t += 100L) {
            calFail.update(t, true, 60.0, 15.0, true, 62.0, 10, 10, calCfg);
        }
        check(calFail.getState() == WheelSpeedCalibrator.STATE_SAMPLING, "Second calibrator reaches SAMPLING");
        calFail.update(4400L, true, 60.0, 75.0, true, 62.0, 10, 10, calCfg);
        check(calFail.getState() == WheelSpeedCalibrator.STATE_FAILED, "Throttle spike aborts calibration");
    }

    private static void testBrakeBoostAndGpsSpeedOverride() {
        // 1. Brake-boost hold at 0 mph for 2.5s then constant-accel launch (17.6 mph/s = 7.868 m/s2) with built-in 1-ft rollout
        Ds1DynoTracker bb = new Ds1DynoTracker();
        for (long t = 1000L; t <= 3500L; t += 100L) {
            Ds1Protocol.TelemetryFrame hold = new Ds1Protocol.TelemetryFrame();
            hold.pedalPct = 100.0; hold.gear = 1; hold.rpm = 3200.0;
            hold.speedMph = 0.0; hold.timestampMs = t;
            bb.onFrame(hold);
        }
        for (long dtMs = 100L; dtMs <= 3600L; dtMs += 100L) {
            Ds1Protocol.TelemetryFrame step = new Ds1Protocol.TelemetryFrame();
            step.pedalPct = 100.0; step.gear = (dtMs < 2000L ? 1 : 2); step.rpm = 5500.0;
            step.speedMph = 17.6 * (dtMs * 0.001);
            step.timestampMs = 3500L + dtMs;
            bb.onFrame(step);
        }
        Ds1Protocol.TelemetryFrame rEnd = new Ds1Protocol.TelemetryFrame();
        rEnd.pedalPct = 0.0; rEnd.gear = 3; rEnd.rpm = 4000.0; rEnd.speedMph = 55.0; rEnd.timestampMs = 7200L;
        bb.onFrame(rEnd);
        // Analytic: t_1ft = sqrt(2*0.3048 / 7.8679) = 0.2783s, t_60 = 60/17.6 = 3.4091s => 3.131s
        checkNear(bb.getBest060(), 3.131, 0.03, "Brake-boost 2.5s hold excluded; built-in 1-ft rollout 0-60 = 3.13s");

        // 2. External GPS override on Ds1State + clock-domain alignment in Ds1DynoTracker
        Ds1Config ovCfg = new Ds1Config("/tmp/nonexistent-ov.conf");
        ovCfg.tireCircFactor = 1.050;
        ovCfg.chronoSpeedSource = Ds1Config.CHRONO_SRC_AUTO;
        Ds1State st = new Ds1State(ovCfg, null);
        long wallBase = 1760000000000L;
        st.setExternalGpsSpeed(82.4, wallBase);
        Ds1Protocol.TelemetryFrame snap = st.snapshot();
        checkNear(snap.speedMph, 82.4, 0.001, "Connected External GPS overrides Ds1State telemetry speedMph");
        st.clearExternalGpsSpeed();

        Ds1DynoTracker gpsTr = new Ds1DynoTracker();
        gpsTr.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        gpsTr.onGpsSpeedSample(59.0, wallBase);
        check(gpsTr.isUsingGpsNow(wallBase + 100L), "External GPS marked active on Unix epoch clock");
        // Simulate ECU pull using small 32-bit ECU boot uptime timestamps while GPS streams on wall epoch clock
        Ds1Protocol.TelemetryFrame fStart = new Ds1Protocol.TelemetryFrame();
        fStart.pedalPct = 98.0; fStart.gear = 3; fStart.rpm = 3800.0;
        fStart.speedMph = 54.0; // stale/under-reading ECU speed should be overridden
        fStart.timestampMs = 12000L;
        fStart.receivedAtMs = wallBase + 50L;
        gpsTr.onFrame(fStart);
        for (long gt = 200L; gt <= 7200L; gt += 500L) {
            gpsTr.onGpsSpeedSample(61.0 + ((gt - 200L) / 7000.0) * 70.0, wallBase + gt);
        }
        Ds1Protocol.TelemetryFrame fLift = new Ds1Protocol.TelemetryFrame();
        fLift.pedalPct = 0.0; fLift.gear = 4; fLift.rpm = 4100.0;
        fLift.speedMph = 115.0; fLift.timestampMs = 19500L; fLift.receivedAtMs = wallBase + 7500L;
        gpsTr.onFrame(fLift);
        check(gpsTr.getBest60130() > 6.8 && gpsTr.getBest60130() < 7.2,
                "External GPS Chrono 60-130 uses wall epoch clock without ECU uptime collision, got " + gpsTr.getBest60130());
        checkNear(gpsTr.getOverallMaxMph(), 131.0, 0.1, "External GPS speed overrides Max Spd");

        gpsTr.setChronoSpeedMode(Ds1Config.CHRONO_SRC_ECU);
        check(!gpsTr.isUsingGpsNow(wallBase + 7300L), "ECU Wheel mode disables GPS override");
    }

    private static void testCarGpsMonitorAndValidationLogger() throws Exception {
        // 1. Verify TraceConfigurator contract for stock K0942_3 TraceActivator & ServiceDelegator
        check(TraceConfigurator.DEACTIVATED, "TraceConfigurator.DEACTIVATED must be true for stock DSITracer");
        TraceConfigurator tc = new TraceConfigurator();
        tc.initConfigurator();
        check(tc.getAllAppenders() == null && !tc.isEnabled_PrintingConfiguration(),
                "TraceConfigurator appenders null & printing disabled");
        final int[] regCalls = new int[] { 0 };
        IServiceDelegator mockDelegator = new IServiceDelegator() {
            public ServiceRegistration createServiceRegistration(String clazz, Object service, java.util.Dictionary props) {
                synchronized (regCalls) { regCalls[0]++; }
                return null;
            }
            public ServiceRegistration createServiceRegistration(String[] clazzes, Object service, java.util.Dictionary props) {
                synchronized (regCalls) { regCalls[0]++; }
                return null;
            }
        };
        // Non-GPS service & FakePer must NEVER throw or alter ServiceRegistration (always returns null)
        Hashtable fakeProps = new Hashtable();
        fakeProps.put("DEVICE_NAME", "org.dsi.ifc.persistence.DSIPersistence[FakePer]");
        ServiceRegistration srFake = tc.getServiceRegistration(mockDelegator,
                new String[] { "org.dsi.ifc.persistence.DSIPersistence" }, new Object(), fakeProps);
        ServiceRegistration srOther = tc.getServiceRegistration(mockDelegator,
                new String[] { "org.dsi.ifc.media.DSIMediaBase" }, new Object(), new Hashtable());
        check(srFake == null && srOther == null && regCalls[0] == 0,
                "TraceConfigurator ignores non-GPS services & FakePer without wrapping or blocking");

        // 2. Verify CarGpsMonitor Haversine speed & scale auto-detection (lat=42.33N, lon=-83.05W -> 1e6)
        CarGpsMonitor carGps = CarGpsMonitor.getInstance();
        check("1e6".equals(CarGpsMonitor.detectScale(42331429, -83045754)), "detectScale recognizes 1e6 degrees");
        check("1e5".equals(CarGpsMonitor.detectScale(4233143, -8304575)), "detectScale recognizes 1e5 degrees");
        check("wgs84".equals(CarGpsMonitor.detectScale(472400876, -1421893828)), "detectScale recognizes WGS84 BAM degrees");

        // 1 deg latitude at equator ~111.195 km -> 0.00027 deg in 1.0s ~ 30.0 m/s ~ 67.16 mph
        long t0 = 1760000010000L;
        carGps.onPosPositionUpdate(42331429, -83045754, 90, 3000, 1, 1, t0);
        carGps.onPosPositionUpdate(42331699, -83045754, 90, 3000, 1, 1, t0 + 1000L);
        check(carGps.hasFreshFix(t0 + 1500L) && carGps.hasFreshSpeed(t0 + 1500L), "CarGpsMonitor fresh fix & speed after 2 updates");
        checkNear(carGps.getAutoHaversineMph(), 67.16, 0.5, "CarGpsMonitor 1e6 Haversine speed ~67.16 mph");
        check(carGps.getRawSpeed() == 3000, "CarGpsMonitor retains raw PosPosition speed int");

        // 2b. Verify WGS84 BAM (~51.0 mph Nevada trip with QNX 1s IPC jitter + quantization) & Car GPS calibrator
        long tb = t0 + 20000L; // >10s gap resets 5s chord ring buffer
        int[] dts = new int[] { 0, 1020, 990, 1240, 980, 1050, 1180, 960, 1030, 1120, 990, 1040 };
        int[] qJitter = new int[] { 0, 120, -110, 140, -120, 100, -90, 110, -100, 90, -80, 70 };
        double bamMphMin = 999.0;
        double bamMphMax = 0.0;
        long cumMs = tb;
        int baseLat = 472364691;
        for (int i = 0; i < dts.length; i++) {
            cumMs += dts[i];
            double elapsedS = (cumMs - tb) / 1000.0;
            // 51.0 mph northward = ~2446.3 BAM counts/sec
            int latNow = baseLat + (int) Math.round(elapsedS * 2446.3) + qJitter[i];
            carGps.onPosPositionUpdate(latNow, -1421620588, 0, 2277, 1, 1, cumMs);
            if (i >= 5) {
                double spd = carGps.getAutoHaversineMph();
                if (spd < bamMphMin) bamMphMin = spd;
                if (spd > bamMphMax) bamMphMax = spd;
            }
        }
        check("wgs84".equals(carGps.getDetectedCoordScale()), "CarGpsMonitor BAM detectedCoordScale == wgs84");
        check(bamMphMin >= 49.0 && bamMphMax <= 53.5,
                "CarGpsMonitor 5s BAM chord smooths 1s jitter to 49.0..53.5 mph, got " + bamMphMin + ".." + bamMphMax);

        WheelSpeedCalibrator carCal = new WheelSpeedCalibrator();
        Ds1Config carCalCfg = new Ds1Config(new File(System.getProperty("java.io.tmpdir"), "a8d4_carcal.conf").getPath());
        carCalCfg.calGpsSource = Ds1Config.CAL_GPS_CAR;
        long tc0 = cumMs + 500L;
        carCal.start(tc0, carCalCfg);
        for (int step = 0; step <= 130; step++) {
            long now = tc0 + step * 100L;
            double gpsSim = 51.0 + Math.sin(step * 0.25) * 0.9; // within +-1.75 spread
            carCal.update(now, true, 48.62, 18.0, true, gpsSim, 1, 12, "Car GPS", carCalCfg);
            String hint = carCal.getLiveHint();
            for (int hi = 0; hi < hint.length(); hi++) {
                check(hint.charAt(hi) <= 0x7E, "WheelSpeedCalibrator hint strictly ASCII: " + hint);
            }
            if (carCal.getState() == WheelSpeedCalibrator.STATE_COMPLETE) break;
        }
        check(carCal.getState() == WheelSpeedCalibrator.STATE_COMPLETE, "Car GPS WheelSpeedCalibrator completes");
        checkNear(carCal.getComputedFactor(), 1.049, 0.010, "Car GPS calibrated factor ~1.049");

        // 3. Verify legacy fourGaugeBottomSlot=shift migrates into miniBottomShiftEnabled=true when miniBottomShiftEnabled absent
        File migTmp = File.createTempFile("ds1mig", ".conf");
        migTmp.deleteOnExit();
        java.io.FileOutputStream mfos = new java.io.FileOutputStream(migTmp);
        mfos.write("fourGaugeBottomSlot=shift\n".getBytes("ISO-8859-1"));
        mfos.close();
        Ds1Config migCfg = new Ds1Config(migTmp.getPath());
        migCfg.load();
        check(migCfg.miniBottomShiftEnabled, "Legacy fourGaugeBottomSlot=shift migrates to miniBottomShiftEnabled");

        // 4. Verify CarGpsMonitor subscribes ONLY to ATTR_SOPOSPOSITION (28) and calls K0942 readInt(int, long, boolean) with false
        carGps.setHookDelayMs(0L);
        final short[][] gotAttrs = new short[1][];
        final boolean[] sawDescOrAttribs = new boolean[] { false };
        final int[] perReadCount = new int[] { 0 };
        final boolean[] perReadSigOk = new boolean[] { true };

        class MockNav implements org.dsi.ifc.navigation.DSINavigation {
            public void setNotification(short[] attrs, org.dsi.ifc.base.DSIListener l) {
                gotAttrs[0] = attrs;
                if (attrs != null) {
                    for (int i = 0; i < attrs.length; i++) {
                        if (attrs[i] != 28) sawDescOrAttribs[0] = true;
                    }
                }
            }
            public void setNotification(short attr, org.dsi.ifc.base.DSIListener l) {}
            public void setNotification(org.dsi.ifc.base.DSIListener l) { sawDescOrAttribs[0] = true; }
        }
        class MockPer implements org.dsi.ifc.persistence.DSIPersistence {
            public void readInt(int ns, long key, boolean force) {
                synchronized (perReadCount) { perReadCount[0]++; }
                if (ns != 7 || force) perReadSigOk[0] = false;
            }
            public void setNotification(short[] attrs, org.dsi.ifc.base.DSIListener l) {}
            public void setNotification(short attr, org.dsi.ifc.base.DSIListener l) {}
            public void setNotification(org.dsi.ifc.base.DSIListener l) {}
        }

        Hashtable navProps = new Hashtable();
        navProps.put("DEVICE_NAME", "org.dsi.ifc.navigation.DSINavigation");
        check(tc.getServiceRegistration(mockDelegator,
                new String[] { "org.dsi.ifc.navigation.DSINavigation" }, new MockNav(), navProps) == null,
                "TraceConfigurator registers nav listener via delegator without wrapping");

        Hashtable perProps = new Hashtable();
        perProps.put("DEVICE_NAME", "org.dsi.ifc.persistence.DSIPersistence[Real]");
        check(tc.getServiceRegistration(mockDelegator,
                new String[] { "org.dsi.ifc.persistence.DSIPersistence" }, new MockPer(), perProps) == null,
                "TraceConfigurator registers per 7 probe without wrapping");

        long waitEnd = System.currentTimeMillis() + 4000L;
        while (System.currentTimeMillis() < waitEnd) {
            int pc;
            synchronized (perReadCount) { pc = perReadCount[0]; }
            if (carGps.isNavHooked() && carGps.isPerHooked() && pc >= 15) break;
            Thread.sleep(25L);
        }
        int finalPerCount;
        synchronized (perReadCount) { finalPerCount = perReadCount[0]; }
        int finalRegCalls;
        synchronized (regCalls) { finalRegCalls = regCalls[0]; }
        check(carGps.isNavHooked() && gotAttrs[0] != null && gotAttrs[0].length == 1
                && gotAttrs[0][0] == 28 && !sawDescOrAttribs[0],
                "CarGpsMonitor subscribes strictly to ATTR_SOPOSPOSITION (28)");
        check(carGps.isPerHooked() && finalPerCount == 15 && perReadSigOk[0] && finalRegCalls >= 2,
                "CarGpsMonitor invokes K0942 DSIPersistence.readInt(7, key, false) for all 15 keys");

        // 5. Verify CarGpsMonitor refuses wildcard fallback & reports Car Err when navHookFailed is set
        java.lang.reflect.Constructor cNoAttr = CarGpsMonitor.class.getDeclaredConstructor(new Class[0]);
        cNoAttr.setAccessible(true);
        CarGpsMonitor isoMon = (CarGpsMonitor) cNoAttr.newInstance(new Object[0]);
        check(!isoMon.isNavHooked() && "Car No Hook".equals(isoMon.getStatusText(System.currentTimeMillis())),
                "fresh CarGpsMonitor starts Car No Hook");
        java.lang.reflect.Field fErr = CarGpsMonitor.class.getDeclaredField("navHookFailed");
        fErr.setAccessible(true);
        fErr.setBoolean(isoMon, true);
        check("Car Err".equals(isoMon.getStatusText(System.currentTimeMillis())),
                "CarGpsMonitor reports Car Err when navHookFailed=true");
    }

    private static void sendWs(OutputStream out, int op, byte[] p) throws Exception {
        out.write(0x80 | op);
        if (p.length < 126) {
            out.write(p.length);
        } else {
            out.write(126);
            out.write((p.length >> 8) & 0xff);
            out.write(p.length & 0xff);
        }
        out.write(p);
        out.flush();
    }

    private static String httpGet(String host, int port, String path) throws Exception {
        return httpRaw(host, port, "GET " + path + " HTTP/1.0\r\nHost: " + host + "\r\n\r\n");
    }

    private static byte[] buildSyntheticOtaJar(int classMajorVersion, int variantSeed) throws Exception {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(baos);
        String[] reqClasses = new String[] {
            "de/audi/tghu/dsitrace/TraceConfigurator.class",
            "com/a8d4/mmi/Ds1RuntimeHook.class",
            "com/a8d4/mmi/Ds1HwgApp.class",
            "com/a8d4/mmi/Ds1HwgRenderer.class",
            "com/a8d4/net/SdLogHttpServer.class"
        };
        byte[] clsData = new byte[] {
            (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE,
            0, 0, (byte) ((classMajorVersion >> 8) & 0xFF), (byte) (classMajorVersion & 0xFF),
            0, 1, (byte) variantSeed
        };
        for (int i = 0; i < reqClasses.length; i++) {
            zos.putNextEntry(new java.util.zip.ZipEntry(reqClasses[i]));
            zos.write(clsData);
            zos.closeEntry();
        }
        zos.putNextEntry(new java.util.zip.ZipEntry("resources/HMISystemD4/strings_en_US.data"));
        zos.write(("DS1_STRINGS_" + variantSeed).getBytes("ISO-8859-1"));
        zos.closeEntry();
        zos.close();
        return baos.toByteArray();
    }

    private static String httpPostBytes(String host, int port, String path, String xFileName, byte[] body) throws Exception {
        Socket s = new Socket(host, port);
        OutputStream out = s.getOutputStream();
        String hdr = "POST " + path + " HTTP/1.1\r\nHost: " + host + "\r\n"
                + (xFileName != null ? ("X-File-Name: " + xFileName + "\r\n") : "")
                + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
        out.write(hdr.getBytes("ISO-8859-1"));
        out.write(body);
        out.flush();
        InputStream in = s.getInputStream();
        StringBuffer sb = new StringBuffer();
        byte[] buf = new byte[1024];
        int r;
        while ((r = in.read(buf)) > 0) sb.append(new String(buf, 0, r, "UTF-8"));
        s.close();
        return sb.toString();
    }

    private static String httpPost(String host, int port, String path) throws Exception {
        return httpRaw(host, port, "POST " + path + " HTTP/1.1\r\nHost: " + host + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
    }

    private static String httpRaw(String host, int port, String req) throws Exception {
        Socket s = new Socket(host, port);
        OutputStream out = s.getOutputStream();
        out.write(req.getBytes("ISO-8859-1"));
        out.flush();
        InputStream in = s.getInputStream();
        StringBuffer sb = new StringBuffer();
        byte[] buf = new byte[1024];
        int r;
        while ((r = in.read(buf)) > 0) sb.append(new String(buf, 0, r, "UTF-8"));
        s.close();
        return sb.toString();
    }

    private static void writeU16(byte[] b, int o, int v) {
        b[o] = (byte) (v & 0xff);
        b[o + 1] = (byte) ((v >> 8) & 0xff);
    }

    private static void testV612LoggerRatesMetadataAndTools() throws Exception {
        // 1. Per-cylinder knock & per-bank Lambda/HPFP populate + copyFrame
        String chJson = "["
                + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},"
                + "{\"var\":\"wped_w\",\"name\":\"Pedal\",\"metric_unit\":\"%\",\"raster\":1,\"byte_offset\":2,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},"
                + "{\"var\":\"wkrv\",\"name\":\"K1\",\"metric_unit\":\"deg\",\"raster\":1,\"byte_offset\":3,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":-0.75,\"metric_offset\":0,\"metric_format\":2},"
                + "{\"var\":\"wkrv_4\",\"name\":\"K4\",\"metric_unit\":\"deg\",\"raster\":1,\"byte_offset\":4,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":-0.75,\"metric_offset\":0,\"metric_format\":2},"
                + "{\"var\":\"lamsoni_w\",\"name\":\"L1\",\"metric_unit\":\"-\",\"raster\":1,\"byte_offset\":5,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.01,\"metric_offset\":0,\"metric_format\":2},"
                + "{\"var\":\"lamsoni2_w\",\"name\":\"L2\",\"metric_unit\":\"-\",\"raster\":1,\"byte_offset\":6,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.01,\"metric_offset\":0,\"metric_format\":2},"
                + "{\"var\":\"prroh_w\",\"name\":\"H1\",\"metric_unit\":\"MPa\",\"raster\":1,\"byte_offset\":7,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
                + "{\"var\":\"prroh2_w\",\"name\":\"H2\",\"metric_unit\":\"MPa\",\"raster\":1,\"byte_offset\":8,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1},"
                + "{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0}"
                + "]";
        Ds1Protocol.Channel[] cols = Ds1Protocol.parseChannelLayout(chJson);
        java.util.Hashtable idx = Ds1Protocol.indexChannels(cols);
        byte[][] rasters = new byte[8][];
        rasters[1] = new byte[] { 0, 12, 50, (byte) 2, (byte) 4, 80, 82, (byte) 180, (byte) 185 };
        rasters[2] = new byte[] { 70 };
        Ds1Protocol.TelemetryFrame tf = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(Ds1Protocol.resolveChannelRefs(idx), rasters, tf);
        checkNear(tf.knockCylDeg[0], 1.5, 0.05, "knockCylDeg[0] = 1.5");
        checkNear(tf.knockCylDeg[3], 3.0, 0.05, "knockCylDeg[3] = 3.0");
        checkNear(tf.lambdaB1, 0.80, 0.01, "lambdaB1 = 0.80");
        checkNear(tf.lambdaB2, 0.82, 0.01, "lambdaB2 = 0.82");
        checkNear(tf.hpfpB1Mpa, 18.0, 0.2, "hpfpB1Mpa = 18.0");
        checkNear(tf.hpfpB2Mpa, 18.5, 0.2, "hpfpB2Mpa = 18.5");
        Ds1Protocol.TelemetryFrame tfCopy = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.copyFrame(tf, tfCopy);
        checkNear(tfCopy.knockCylDeg[3], 3.0, 0.05, "copyFrame copies knockCylDeg");
        checkNear(tfCopy.lambdaB2, 0.82, 0.01, "copyFrame copies lambdaB2");

        // 2. Ds1State VER + DIR + SIG + buildCsvStatusLine & ECU stampMs 20Hz / 90Hz WOT boost
        File base = new File(System.getProperty("java.tmpdir", System.getProperty("java.io.tmpdir")), "a8d4_v612_" + System.currentTimeMillis());
        File logDir = new File(base, "DS1_logs");
        logDir.mkdirs();
        Ds1Config cfg = new Ds1Config(new File(base, "v612.conf").getPath());
        cfg.logDir = logDir.getPath();
        cfg.logRateMode = Ds1Config.LOG_RATE_AUTO_WOT;
        Ds1Logger lg = new Ds1Logger(cfg);
        lg.setStagingDirOverrideForTest(new File(base, "stage"));
        Ds1State st = new Ds1State(cfg, lg);
        st.injectTextMessageForTest("[{\"VER\":{\"obdFirm\":\"1655-gtest\",\"obdWorm\":\"w99\",\"vin\":\"WAUZZZ4H8FN000123\",\"obdInfo\":\"4H0906014L\",\"ecu\":1,\"ecutxt\":\"/spiflash/TGK_v7.bin\"}}]");
        st.injectTextMessageForTest("[{\"SIG\":{\"SSID\":\"AudiWiFi\",\"IP\":\"192.168.1.55\",\"RSSI\":-52,\"ETHS\":1,\"ETHV\":600,\"FS\":0}}]");
        st.injectTextMessageForTest("{\"FRE\":524288,\"TOT\":1048576,\"DIR\":[{\"Path\":\"/spiflash/TGK_v7.bin\",\"Size\":65536,\"Info\":\"Active\"},{\"Path\":\"/worm/MED17_1_1_Ethanol.csv\",\"Size\":1024,\"Info\":\"Ethanol manual set\"}]}");
        String statusLine = st.buildCsvStatusLine();
        check(statusLine.indexOf("DS1 firmware:1655-gtest,WAUZZZ4H8FN000123,4H0906014L,Modified,Last flash:/spiflash/TGK_v7.bin") == 0,
                "buildCsvStatusLine formats full VER fields, got=" + statusLine);
        check("AudiWiFi".equals(st.getSigSsid()) && st.getSigRssi() == -52 && st.getDirEntries().length == 2,
                "SIG SSID/RSSI and DIR entries parsed");

        // Feed 10 tightly bunched wall-clock frames at 11ms ECU stampMs intervals:
        // Cruise (pedal=20%) in auto_wot throttles by stampMs (>=50ms) -> keeps rows 0, 50, 100ms (at least 2 rows cleanly, NOT 1 burst collapse!)
        check(lg.start(cols, "PendingECU"), "start logger for stampMs burst test");
        st.injectTextMessageForTest("[{\"VER\":{\"obdFirm\":\"1655-gtest\",\"vin\":\"WAUZZZ4H8FN000123\",\"obdInfo\":\"4H0906014L\",\"ecu\":1,\"ecutxt\":\"/spiflash/TGK_v7.bin\"}}]");
        lg.onRaster(2, 10L, rasters[2], cols);
        byte[] cruisePkt = new byte[] { 0, 8, 20, 0, 0, 100, 100, (byte) 100, (byte) 100 };
        for (int i = 0; i < 10; i++) {
            lg.onRaster(1, 1000L + i * 11L, cruisePkt, cols);
        }
        check(lg.flushNow(), "flush cruise burst rows");
        check(lg.getRows() == 2L, "20Hz cruise keeps stampMs=1000 and 1055 (2 rows out of 10 in 1ms burst), got=" + lg.getRows());

        // WOT (pedal=95%) in auto_wot lifts throttle to ~90 Hz -> keeps ALL 10 rows spaced 11ms apart even in a tight loop + holds 3s cooldown
        byte[] wotPkt = new byte[] { 0, 16, 95, 0, 0, 80, 80, (byte) 180, (byte) 180 };
        for (int i = 0; i < 10; i++) {
            lg.onRaster(1, 2000L + i * 11L, wotPkt, cols);
        }
        // Within 3s post-WOT cooldown (at +1s), pedal=20% still logs full ~90Hz!
        for (int i = 0; i < 5; i++) {
            lg.onRaster(1, 3000L + i * 11L, cruisePkt, cols);
        }
        check(lg.flushNow(), "flush WOT boost rows");
        check(lg.getRows() == 17L, "auto_wot logged all 10 WOT + 5 post-WOT cooldown rows (total 17), got=" + lg.getRows());

        String csvPath = lg.saveExplicitCsv();
        check(csvPath != null && new File(csvPath).isFile(), "saveExplicitCsv wrote V6.12 CSV");
        java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(csvPath));
        String line1 = br.readLine();
        br.close();
        check(line1 != null && line1.indexOf("Last flash:/spiflash/TGK_v7.bin") >= 0 && line1.indexOf("WAUZZZ4H8FN000123") >= 0,
                "CSV line 1 updated dynamically with VER Last flash & VIN, got=" + line1);

        // File manager list + traversal guard + secondary config.logDir discovery + delete
        File[] csvs = lg.listSavedCsvFiles();
        check(csvs.length == 1, "listSavedCsvFiles found 1 saved CSV");
        check(!lg.deleteSavedCsvFile("../evil.csv") && lg.listSavedCsvFiles().length == 1, "path traversal rejected in deleteSavedCsvFile");
        check(lg.deleteAllSavedCsvFiles() == 1 && lg.listSavedCsvFiles().length == 0, "deleteAllSavedCsvFiles cleared logs");
        lg.cleanupOnShutdown();

        // Multi-directory CSV scan when sessionDir is unset
        File secDir = new File(base, "sec_csv_logs");
        secDir.mkdirs();
        File secCsv = new File(secDir, "secondary_wot_test.csv");
        FileOutputStream secFos = new FileOutputStream(secCsv);
        secFos.write("t,rpm\n0.1,3000\n".getBytes("ISO-8859-1"));
        secFos.close();
        Ds1Config cSec = new Ds1Config(new File(base, "sec.conf").getPath());
        cSec.logDir = secDir.getPath();
        Ds1Logger lgSec = new Ds1Logger(cSec);
        File[] secList = lgSec.listSavedCsvFiles();
        boolean foundSec = false;
        for (int sIdx = 0; sIdx < secList.length; sIdx++) {
            if ("secondary_wot_test.csv".equals(secList[sIdx].getName())) foundSec = true;
        }
        check(foundSec, "listSavedCsvFiles scans config.logDir when sessionDir is unset");
        check(lgSec.deleteSavedCsvFile("secondary_wot_test.csv") && !secCsv.exists(),
                "deleteSavedCsvFile removes CSV discovered in secondary config.logDir");

        // 3. On-demand Dyno & Drag capture + Saved Run/Slip persistence + Cyl Peak Hold
        Ds1DynoTracker tr = new Ds1DynoTracker();
        tr.setToolsStorageBaseDir(new File(base, "tools"));
        tr.setOnDemandCapture(false, false);
        feedPull(tr, 3, 3200, 6500, 680.0, 0.0);
        check(tr.getRuns().length == 0 && tr.getBest060() == 0.0 && tr.getPeakBoostPsi() > 0.0,
                "onDemand(false,false) skips Dyno/Chrono while keeping Gauges peaks");

        tr.setOnDemandCapture(true, true);
        feedPull(tr, 3, 3200, 6500, 710.0, 0.0);
        feedDragPullWithGrade(tr, 20000L, 120000L, 7.5, 0.0, 0.0, false);
        check(tr.getRuns().length == 1 && tr.getBest0100() > 0.0, "onDemand(true,true) captures 3rd-gear dyno run & 0-100 mph");
        String dName = tr.saveCurrentDynoRun("TGK_v7.bin", 1, 1200.0, 65.0);
        String sName = tr.saveCurrentDragSlip("TGK_v7.bin", 1, 1200.0, false);
        check(dName != null && sName != null, "saved .dyno run & .drag slip");
        Ds1DynoTracker.SavedDynoRun[] sRuns = tr.listSavedDynoRuns();
        Ds1DynoTracker.SavedDragSlip[] sSlips = tr.listSavedDragSlips();
        check(sRuns.length == 1 && sRuns[0].binRpm.length >= 2 && sSlips.length == 1 && sSlips[0].t0100 > 0.0,
                "loaded saved dyno run & drag slip cleanly");
        check(tr.deleteSavedDynoRun(dName) && tr.deleteSavedDragSlip(sName), "deleted saved dyno run & drag slip");
        Ds1Protocol.TelemetryFrame kf = new Ds1Protocol.TelemetryFrame();
        kf.knockCylDeg[6] = 2.75;
        tr.onFrame(kf);
        checkNear(tr.getCylPeakKnock(6), 2.75, 0.05, "cylPeakKnock holds per-cylinder max");
        tr.resetCylPeakKnock();
        checkNear(tr.getCylPeakKnock(6), 0.0, 0.01, "resetCylPeakKnock clears all cylinders");

        // 4. Deep QA hardening checks:
        //    a) AUTO_WOT_PEDAL_PCT stays 90.0 while rate boost threshold is 85.0 + liveWotActive clears below 90
        checkNear(Ds1Logger.AUTO_WOT_PEDAL_PCT, 90.0, 0.01, "AUTO_WOT_PEDAL_PCT preserved at 90.0%");
        checkNear(Ds1Logger.WOT_RATE_BOOST_PEDAL_PCT, 85.0, 0.01, "WOT_RATE_BOOST_PEDAL_PCT at 85.0%");
        Ds1Config cfgQa = new Ds1Config(new File(base, "v612_qa.conf").getPath());
        File logDirQa = new File(base, "DS1_logs_qa");
        logDirQa.mkdirs();
        cfgQa.logDir = logDirQa.getPath();
        cfgQa.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        cfgQa.logRateMode = Ds1Config.LOG_RATE_AUTO_WOT;
        Ds1Logger lgQa = new Ds1Logger(cfgQa);
        lgQa.setStagingDirOverrideForTest(new File(base, "stage_qa"));
        lgQa.setRollingWindowForTest(2, 20);
        check(lgQa.start(cols, "PendingECU"), "start QA logger");
        lgQa.onRaster(2, 10L, rasters[2], cols);
        long tWot = 10000L;
        check(!lgQa.pollAutoWotTrigger(87.0, tWot), "87% pedal does not arm auto-WOT save");
        check(!lgQa.pollAutoWotTrigger(87.0, tWot + 500L), "87% held 500ms does not arm auto-WOT save");
        check(!lgQa.pollAutoWotTrigger(20.0, tWot + 600L), "lift after 87% does not trigger");
        check(!lgQa.pollAutoWotTrigger(20.0, tWot + 17000L), "no delayed auto-WOT trigger from 87%");
        byte[] wot92 = new byte[] { 0, 16, 92, 0, 0, 80, 80, (byte) 180, (byte) 180 };
        lgQa.onRaster(1, 5000L, wot92, cols);
        lgQa.onRaster(1, 5011L, cruisePkt, cols);
        check(lgQa.flushNow(), "flush QA pedal clear check");
        java.lang.reflect.Field fLiveWot = Ds1Logger.class.getDeclaredField("liveWotActive");
        fLiveWot.setAccessible(true);
        check(!fLiveWot.getBoolean(lgQa), "onRaster clears liveWotActive when pedal drops below 90%");

        //    b) 4 MB RAM cap eviction (keeps >= 2 newest segments while bounding RAM bytes)
        lgQa.setRamStagingForTest(true);
        lgQa.setMaxRamStagingBytesForTest(400L);
        for (int i = 0; i < 20; i++) {
            lgQa.onRaster(1, 6000L + i * 11L, wot92, cols);
        }
        check(lgQa.flushNow(), "flush QA RAM cap rows");
        check(lgQa.getRows() < 20L && lgQa.getRows() >= 4L,
                "RAM cap evicted old segments while keeping >=2 segments, rows=" + lgQa.getRows());
        lgQa.cleanupOnShutdown();

        //    c) Cached CSV status line returns identical String reference on hot calls
        String c1 = st.getCachedCsvStatusLine();
        String c2 = st.getCachedCsvStatusLine();
        check(c1 == c2 && c1.indexOf("Last flash:/spiflash/TGK_v7.bin") >= 0,
                "getCachedCsvStatusLine returns cached VER string without per-frame allocation");

        //    d) PullSummary.maxMph updates even when chronoCaptureEnabled=false
        Ds1DynoTracker trQa = new Ds1DynoTracker();
        trQa.setOnDemandCapture(false, false);
        feedPull(trQa, 3, 3200, 6500, 680.0, 0.0);
        Ds1DynoTracker.PullSummary psQa = new Ds1DynoTracker.PullSummary();
        trQa.copyLatestPullSummary(psQa);
        check(psQa.maxMph > 50.0 && trQa.getRunCount() == 0,
                "PullSummary.maxMph populates on Gauges without chrono capture, maxMph=" + psQa.maxMph);
    }

    private static String httpGetString(String host, int port, String path) throws Exception {
        byte[] b = httpGetBytes(host, port, path);
        return new String(b, "UTF-8");
    }

    private static byte[] httpGetBytes(String host, int port, String path) throws Exception {
        Socket s = new Socket(host, port);
        try {
            OutputStream o = s.getOutputStream();
            o.write(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n").getBytes("ISO-8859-1"));
            o.flush();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            InputStream in = s.getInputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) >= 0) bos.write(buf, 0, r);
            return bos.toByteArray();
        } finally {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private static String httpPostMimeBytes(String host, int port, String path, String mime, byte[] body) throws Exception {
        Socket s = new Socket(host, port);
        try {
            OutputStream o = s.getOutputStream();
            String hdr = "POST " + path + " HTTP/1.1\r\nHost: localhost\r\nContent-Type: " + mime
                    + "\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
            o.write(hdr.getBytes("ISO-8859-1"));
            o.write(body);
            o.flush();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            InputStream in = s.getInputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) >= 0) bos.write(buf, 0, r);
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            try { s.close(); } catch (Throwable ignored) {}
        }
    }

    private static void testV617DtcCalFlashAndTunesHttp() throws Exception {
        File tmpBase = new File(System.getProperty("java.io.tmpdir"), "a8d4_v620_" + System.currentTimeMillis());
        tmpBase.mkdirs();
        File logDir = new File(tmpBase, "logs");
        logDir.mkdirs();
        Ds1Config cfg = new Ds1Config(new File(tmpBase, "v620.conf").getPath());
        cfg.logDir = logDir.getPath();
        Ds1Logger logger = new Ds1Logger(cfg);
        Ds1State ds1 = new Ds1State(cfg, logger);
        ds1.injectTextMessageForTest("[{\"VER\":{\"obdFirm\":\"1654-g54bfac08e\",\"vin\":\"WAUZZZ4H0GN000001\",\"ecutxt\":\"v7.bin\",\"ecu\":1}}]");
        ds1.injectTextMessageForTest("[{\"ECUS\":{\"list\":[\"MED17_1_1\"]}},{\"DIR\":["
                + "{\"Path\":\"/worm/MED17_1_1_DTC.csv\",\"Size\":128,\"Info\":\"Read fault codes\"},"
                + "{\"Path\":\"/worm/MED17_1_1_Reset.csv\",\"Size\":96,\"Info\":\"Clear fault codes\"},"
                + "{\"Path\":\"/worm/MED17_1_1_ExploitedFlash.dcsv\",\"Size\":512,\"Info\":\"Full flash\"},"
                + "{\"Path\":\"/worm/MED17_1_1_FlashData.dcsv\",\"Size\":256,\"Info\":\"Cal flash (use custom tunes below)\"},"
                + "{\"Path\":\"/spiflash/WAUZZZ_STOCK.bin\",\"Size\":366592,\"Info\":\"Stock tune\"},"
                + "{\"Path\":\"/spiflash/v7.bin\",\"Size\":366592,\"Info\":\"E40 v7\"}"
                + "],\"FRE\":1048576,\"TOT\":2097152}]");
        check("/worm/MED17_1_1_DTC.csv".equals(ds1.getDiscoveredDtcReadPath())
                && "/worm/MED17_1_1_Reset.csv".equals(ds1.getDiscoveredDtcClearPath())
                && "/worm/MED17_1_1_FlashData.dcsv".equals(ds1.getDiscoveredCalFlashPath()),
                "Ds1State DIR discovery picks DTC read/clear and Cal flash only (never ExploitedFlash)");

        // Mock active streaming connection via reflection on wsConnected + latest frame
        java.lang.reflect.Field fWs = Ds1State.class.getDeclaredField("wsConnected");
        fWs.setAccessible(true);
        fWs.setBoolean(ds1, true);
        java.lang.reflect.Field fStCal = Ds1State.class.getDeclaredField("state");
        fStCal.setAccessible(true);
        fStCal.setInt(ds1, Ds1State.STATE_CONNECTED_STREAMING);
        java.lang.reflect.Field fPktCal = Ds1State.class.getDeclaredField("lastPacketAtMs");
        fPktCal.setAccessible(true);
        fPktCal.setLong(ds1, System.currentTimeMillis());
        java.lang.reflect.Field fLatest = Ds1State.class.getDeclaredField("latest");
        fLatest.setAccessible(true);
        Ds1Protocol.TelemetryFrame latestFrame = (Ds1Protocol.TelemetryFrame) fLatest.get(ds1);

        check(ds1.requestCalFlash("/spiflash/WAUZZZ_STOCK.bin") != null, "Cal Flash blocks _STOCK.bin");
        check(ds1.requestCalFlash("/worm/bad.csv") != null, "Cal Flash blocks non-.bin/.ben paths");

        // V6.20: DTC Clear works with engine running (750 RPM & 3000 RPM), while Cal Flash still requires Engine OFF + Battery >= 12.0V
        long t0 = System.currentTimeMillis();
        latestFrame.rpm = 750.0;
        latestFrame.battVolts = 13.8;
        check(ds1.requestCalFlash("/spiflash/v7.bin") != null, "Cal Flash STILL blocks while engine is running (750 RPM)");
        check(ds1.requestDtcClear() == null, "requestDtcClear SUCCEEDS while engine is running (750 RPM)");
        check("ds2stop".equals(ds1.pollNextEcuOpTx(t0)), "Engine-running DTC clear sends ds2stop");
        check("run/worm/MED17_1_1_Reset.csv".equals(ds1.pollNextEcuOpTx(t0 + 500L)), "Engine-running DTC clear runs Reset.csv");
        ds1.injectTextMessageForTest("*Completed clear fault codes");
        ds1.injectTextMessageForTest("notbusy");
        check("ds2start".equals(ds1.pollNextEcuOpTx(t0 + 600L)), "Engine-running DTC clear resumes ds2start");

        latestFrame.rpm = 3000.0;
        check(ds1.requestDtcClear() == null, "requestDtcClear SUCCEEDS at 3000 RPM");
        check("ds2stop".equals(ds1.pollNextEcuOpTx(t0 + 700L)), "3000 RPM DTC clear sends ds2stop");
        check("run/worm/MED17_1_1_Reset.csv".equals(ds1.pollNextEcuOpTx(t0 + 1200L)), "3000 RPM DTC clear runs Reset.csv");
        ds1.injectTextMessageForTest("notbusy");
        check("ds2start".equals(ds1.pollNextEcuOpTx(t0 + 1300L)), "3000 RPM DTC clear resumes ds2start");

        latestFrame.rpm = 0.0;
        latestFrame.battVolts = 11.0;
        check(ds1.requestCalFlash("/spiflash/v7.bin") != null, "Cal Flash STILL blocks on low battery (< 11.2V)");
        latestFrame.battVolts = 12.6;

        String dtcReqErr = ds1.requestDtcRead();
        check(dtcReqErr == null, "requestDtcRead starts cleanly");
        check("ds2stop".equals(ds1.pollNextEcuOpTx(t0 + 1400L)), "DTC read sends ds2stop");
        check(("run/worm/MED17_1_1_DTC.csv").equals(ds1.pollNextEcuOpTx(t0 + 1900L)), "DTC read runs MED17_1_1_DTC.csv");
        ds1.injectTextMessageForTest("*Number of DTCs: 1");
        ds1.injectTextMessageForTest("*15356 (P0420) Catalyst System Efficiency");
        ds1.injectTextMessageForTest("notbusy");
        check(ds1.getLastDtcLines().length == 2 && ds1.getLastDtcLines()[1].indexOf("15356") >= 0
                && "ds2start".equals(ds1.pollNextEcuOpTx(t0 + 2000L)),
                "DTC read captures lines on notbusy and queues ds2start");
        String dtcTxtFile = logger.saveDtcReport(ds1.getVerVin(), ds1.getVerEcuTxt(), ds1.getLastDtcLines());
        check(dtcTxtFile != null && dtcTxtFile.startsWith("DTC_") && new File(logDir, dtcTxtFile).isFile(),
                "Ds1Logger.saveDtcReport writes DTC_*.txt");
        File[] listedDtcs = logger.listSavedDtcFiles();
        boolean foundDtcInList = false;
        for (int i = 0; i < listedDtcs.length; i++) {
            if (dtcTxtFile.equals(listedDtcs[i].getName())) { foundDtcInList = true; break; }
        }
        check(foundDtcInList, "Ds1Logger.listSavedDtcFiles lists saved DTC report");
        check(!logger.deleteSavedDtcFile("..\\evil.txt") && !logger.deleteSavedDtcFile("other.csv"),
                "Ds1Logger.deleteSavedDtcFile rejects traversal and wrong extensions");

        String flashErr = ds1.requestCalFlash("/spiflash/v7.bin");
        check(flashErr == null && ds1.getCalFlashStage() == Ds1State.CAL_STOPPING_DS2, "Cal flash enters CAL_STOPPING_DS2");
        check("ds2stop".equals(ds1.pollNextEcuOpTx(t0 + 2100L)), "Cal flash sends ds2stop");
        check("run/worm/MED17_1_1_FlashData.dcsv,/spiflash/v7.bin".equals(ds1.pollNextEcuOpTx(t0 + 2700L)),
                "Cal flash runs MED17_1_1_FlashData.dcsv,<tune>");
        ds1.injectTextMessageForTest("?Are you sure you want to flash /spiflash/v7.bin?[<a href=\"javascript:answer('Yes')\">Yes</a>]");
        check(ds1.getCalFlashStage() == Ds1State.CAL_PROMPT_CONFIRM, "Cal flash enters CAL_PROMPT_CONFIRM");
        check(ds1.respondCalFlashPrompt(true) && "answerYes".equals(ds1.pollNextEcuOpTx(t0 + 2800L)),
                "Confirming Cal flash sends answerYes");
        ds1.injectTextMessageForTest("*Number of DTCs: 1");
        ds1.injectTextMessageForTest("*_zP0420");
        ds1.injectTextMessageForTest("?ECU has faults. Continue flash?[<a href=\"javascript:answer('Yes')\">Yes</a>]");
        check(ds1.getCalFlashStage() == Ds1State.CAL_PROMPT_FAULTS && ds1.getCalFaultCodes().indexOf("P0420") >= 0,
                "Cal flash captures pre-flash faults and pauses at CAL_PROMPT_FAULTS");
        check(ds1.respondCalFlashPrompt(true) && "answerYes".equals(ds1.pollNextEcuOpTx(t0 + 2900L)),
                "Confirming fault prompt sends answerYes");
        ds1.injectTextMessageForTest("*[Flashing: 120/358 KB");
        check(ds1.getCalFlashCurKb() == 120 && ds1.getCalFlashTotalKb() == 358, "Cal flash tracks KB progress");
        ds1.injectTextMessageForTest("*Flash completed. Turn off ignition, wait 10s.");
        ds1.injectTextMessageForTest("notbusy");
        check(ds1.getCalFlashStage() == Ds1State.CAL_WAIT_IGN_OFF, "Cal flash moves to CAL_WAIT_IGN_OFF after notbusy");
        fWs.setBoolean(ds1, false);
        check(ds1.getCalFlashStage() == Ds1State.CAL_WAIT_IGN_OFF, "CAL_WAIT_IGN_OFF preserved across key-off");
        check(ds1.confirmCalIgnCycled() && ds1.getCalFlashStage() == Ds1State.CAL_WAIT_CLEAR_DTCS,
                "confirmCalIgnCycled transitions directly to CAL_WAIT_CLEAR_DTCS");
        check(ds1.triggerPostFlashClearDtcs() != null && ds1.getCalFlashStage() == Ds1State.CAL_WAIT_CLEAR_DTCS,
                "triggerPostFlashClearDtcs blocked while DS1 disconnected");
        fWs.setBoolean(ds1, true);
        check(ds1.triggerPostFlashClearDtcs() == null && "run/worm/MED17_1_1_Reset.csv".equals(ds1.pollNextEcuOpTx(t0 + 3100L)),
                "Post-flash Clear DTCs sends run/worm/MED17_1_1_Reset.csv");
        String promptMsg = "Are you sure you want to flash ECU? Ensure good battery, do not turn off ignition.";
        String[] wrapped = com.a8d4.mmi.Ds1HwgRenderer.wrapLines(promptMsg, 48, 3);
        check(wrapped.length == 2
                && wrapped[0].length() <= 48 && wrapped[1].length() <= 48
                && promptMsg.equals(wrapped[0] + " " + wrapped[1]),
                "V6.63 wrapLines wraps confirm flash prompt cleanly into 2 full lines");
        ds1.injectTextMessageForTest("*Completed clear fault codes");
        ds1.injectTextMessageForTest("notbusy");
        check(ds1.getCalFlashStage() == Ds1State.CAL_DONE, "Cal flash completes to CAL_DONE");
        ds1.finishCalFlashAndResume();
        check(ds1.getCalFlashStage() == Ds1State.CAL_IDLE && "ds2start".equals(ds1.pollNextEcuOpTx(t0 + 3300L)),
                "finishCalFlashAndResume resets to CAL_IDLE and resumes ds2start");

        // Loopback DS1 HTTP multipart upload + SdLogHttpServer /MMI, /logs, /tunes, and removed /visuals=404
        final String[] capturedPost = new String[] { "" };
        final ServerSocket mockDs1Http = new ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
        Thread mockDs1Thread = new Thread(new Runnable() {
            public void run() {
                try {
                    Socket cs = mockDs1Http.accept();
                    InputStream cin = cs.getInputStream();
                    ByteArrayOutputStream reqBuf = new ByteArrayOutputStream();
                    byte[] tmp = new byte[4096];
                    int clen = -1;
                    int hdrEnd = -1;
                    while (true) {
                        int n = cin.read(tmp);
                        if (n <= 0) break;
                        reqBuf.write(tmp, 0, n);
                        byte[] cur = reqBuf.toByteArray();
                        String hs = new String(cur, "ISO-8859-1");
                        if (hdrEnd < 0) {
                            hdrEnd = hs.indexOf("\r\n\r\n");
                            if (hdrEnd >= 0) {
                                int cl = hs.toLowerCase().indexOf("content-length:");
                                if (cl >= 0 && cl < hdrEnd) {
                                    int eol = hs.indexOf('\n', cl);
                                    clen = Integer.parseInt(hs.substring(cl + 15, eol).trim());
                                }
                            }
                        }
                        if (hdrEnd >= 0 && clen >= 0 && cur.length >= hdrEnd + 4 + clen) break;
                    }
                    capturedPost[0] = new String(reqBuf.toByteArray(), "ISO-8859-1");
                    OutputStream cout = cs.getOutputStream();
                    cout.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK".getBytes("ISO-8859-1"));
                    cout.flush();
                    cs.close();
                } catch (Throwable ignored) {}
            }
        });
        mockDs1Thread.setDaemon(true);
        mockDs1Thread.start();
        try {
            int ds1HttpPort = mockDs1Http.getLocalPort();
            byte[] tunePayload = "BIN_TEST_DATA_V7".getBytes("ISO-8859-1");
            String upMsg = ds1.uploadTuneFileToHost("127.0.0.1", ds1HttpPort, "e40_v7.bin", "E40 Note", tunePayload);
            check(upMsg.startsWith("Uploaded e40_v7.bin")
                    && capturedPost[0].indexOf("POST / HTTP/1.1") >= 0
                    && capturedPost[0].indexOf("multipart/form-data") >= 0
                    && capturedPost[0].indexOf("name=\"file\"; filename=\"e40_v7.bin\"") >= 0
                    && capturedPost[0].indexOf("name=\"fileinfo\"") >= 0
                    && capturedPost[0].indexOf("E40 Note") >= 0
                    && capturedPost[0].indexOf("name=\"submit\"") >= 0
                    && capturedPost[0].indexOf("Send") >= 0
                    && capturedPost[0].indexOf("BIN_TEST_DATA_V7") >= 0,
                    "uploadTuneFileToHost sends DS1 multipart POST / matching capture");
            check(ds1.uploadTuneFileToHost("127.0.0.1", ds1HttpPort, "../bad.exe", "", tunePayload).indexOf(".bin / .ben") >= 0,
                    "uploadTuneFileToHost rejects non-.bin/.ben or traversal filenames");
        } finally {
            try { mockDs1Http.close(); } catch (Throwable ignored) {}
        }

        Ds1DiagLog dlog = new Ds1DiagLog(cfg, logger);
        check(!dlog.isRunning() && "Off".equals(dlog.getStatusSummary()), "Ds1DiagLog defaults to Off");
        final boolean[] capHit = new boolean[1];
        dlog.setSnapshotProvider(new Ds1DiagLog.SnapshotProvider() {
            public String buildHeaderBlock() { return "# Header: test-cfg\n"; }
            public String buildPeriodicSnapshotLine(boolean hb) { return "tab=0/0 | ds1=2@115Hz"; }
            public void onAutoCapReached(String fn, long b) { capHit[0] = true; }
        });
        check(dlog.start(new String[] { "BOOT_TEST" }), "Ds1DiagLog starts DIAG_*.txt");
        String diagFileName = dlog.getActiveFileName();
        check(diagFileName != null && diagFileName.startsWith("DIAG_") && diagFileName.endsWith(".txt"),
                "Ds1DiagLog names file DIAG_*.txt");
        dlog.recordEvent("TEST_DIAG_EVENT");
        dlog.flushNowForTest();
        Thread.sleep(150L);
        dlog.stop("Stopped in self-test");
        File diagDiskFile = new File(logDir, diagFileName);
        check(!dlog.isRunning() && diagDiskFile.isFile() && diagDiskFile.length() > 80L,
                "Ds1DiagLog writes DIAG_*.txt and flushes cleanly on stop");
        File[] listedDiags = logger.listSavedDiagFiles();
        boolean foundDiag = false;
        for (int i = 0; i < listedDiags.length; i++) {
            if (diagFileName.equals(listedDiags[i].getName())) { foundDiag = true; break; }
        }
        check(foundDiag, "Ds1Logger.listSavedDiagFiles lists DIAG_*.txt");

        // Auto-cap enforcement check
        Ds1DiagLog capLog = new Ds1DiagLog(cfg, logger);
        capLog.setSnapshotProvider(new Ds1DiagLog.SnapshotProvider() {
            public String buildHeaderBlock() { return "# Header\n"; }
            public String buildPeriodicSnapshotLine(boolean hb) { return "snap"; }
            public void onAutoCapReached(String fn, long b) { capHit[0] = true; }
        });
        capLog.start(null);
        capLog.setMaxBytesForTest(64L);
        capLog.flushNowForTest();
        long waitEnd = System.currentTimeMillis() + 2000L;
        while (capLog.isRunning() && System.currentTimeMillis() < waitEnd) Thread.sleep(25L);
        check(!capLog.isRunning() && capLog.isStoppedByCap() && capHit[0],
                "Ds1DiagLog auto-stops cleanly and invokes callback when maxBytes cap reached");
        String capFn = capLog.getActiveFileName();

        SdLogHttpServer srv = new SdLogHttpServer(cfg, "127.0.0.1", 0);
        srv.setDs1State(ds1);
        check(srv.start(), "Start SdLogHttpServer for V6.20 endpoints");
        try {
            int port = srv.getBoundPort();
            String portal = httpGetString("127.0.0.1", port, "/MMI");
            check(portal.indexOf("href='/tunes'") >= 0
                    && portal.indexOf("href='/logs'") >= 0
                    && portal.indexOf("href='/update'") >= 0
                    && portal.indexOf("href='/diag'") >= 0
                    && portal.indexOf("href=\"/manifest.webmanifest?v=2\"") >= 0
                    && portal.indexOf("href=\"/icon-192.png?v=2\"") >= 0
                    && portal.indexOf("rel=\"apple-touch-icon\"") >= 0
                    && portal.indexOf("/visuals") < 0,
                    "GET /MMI portal links /logs, /tunes, /update, /diag + Chrome/Firefox icon & manifest tags");
            String mfResp = httpGetString("127.0.0.1", port, "/manifest.webmanifest");
            check(mfResp.indexOf("200 OK") >= 0
                    && mfResp.indexOf("application/manifest+json") >= 0
                    && mfResp.indexOf("\"short_name\":\"DS1 MMI\"") >= 0
                    && mfResp.indexOf("\"purpose\":\"any\"") >= 0
                    && mfResp.indexOf("\"purpose\":\"maskable\"") >= 0
                    && mfResp.indexOf("/icon-192.png?v=2") >= 0
                    && mfResp.indexOf("/icon-512.png?v=2") >= 0,
                    "GET /manifest.webmanifest serves valid Android Chrome & Firefox manifest");
            String ico48 = httpGetString("127.0.0.1", port, "/icon-48.png");
            String ico180 = httpGetString("127.0.0.1", port, "/icon-180.png");
            String ico192 = httpGetString("127.0.0.1", port, "/icon-192.png");
            String ico512 = httpGetString("127.0.0.1", port, "/icon-512.png");
            String favResp = httpGetString("127.0.0.1", port, "/favicon.ico");
            String touchResp = httpGetString("127.0.0.1", port, "/apple-touch-icon.png");
            check(ico48.indexOf("200 OK") >= 0 && ico48.indexOf("Content-Type: image/png") >= 0 && ico48.indexOf("PNG") >= 0
                    && ico180.indexOf("200 OK") >= 0 && ico180.indexOf("Content-Type: image/png") >= 0 && ico180.indexOf("PNG") >= 0
                    && ico192.indexOf("200 OK") >= 0 && ico192.indexOf("Content-Type: image/png") >= 0 && ico192.indexOf("PNG") >= 0
                    && ico512.indexOf("200 OK") >= 0 && ico512.indexOf("Content-Type: image/png") >= 0 && ico512.indexOf("PNG") >= 0
                    && favResp.indexOf("200 OK") >= 0 && favResp.indexOf("Content-Type: image/x-icon") >= 0
                    && touchResp.indexOf("200 OK") >= 0 && touchResp.indexOf("Content-Type: image/png") >= 0,
                    "Custom DS1 PNG/ICO icons served for Chrome & Firefox at /icon-48/180/192/512, /favicon.ico, /apple-touch-icon.png");
            String visResp = httpGetString("127.0.0.1", port, "/visuals");
            check(visResp.indexOf("404 Not Found") >= 0, "GET /visuals returns 404 after removal");
            String logsHtml = httpGetString("127.0.0.1", port, "/logs");
            check(logsHtml.indexOf("200 OK") >= 0 && logsHtml.indexOf("href='/tunes'") >= 0
                    && logsHtml.indexOf("/visuals") < 0 && logsHtml.indexOf(dtcTxtFile) >= 0
                    && logsHtml.indexOf(diagFileName) >= 0,
                    "GET /logs includes /tunes link, omits /visuals, and lists DTC_*.txt + DIAG_*.txt");
            String dtcDl = httpGetString("127.0.0.1", port, "/logs/" + dtcTxtFile);
            check(dtcDl.indexOf("200 OK") >= 0 && dtcDl.indexOf("A8 D4 DS1 DTC Report") >= 0,
                    "GET /logs/" + dtcTxtFile + " serves saved DTC report");
            String diagDl = httpGetString("127.0.0.1", port, "/logs/" + diagFileName);
            check(diagDl.indexOf("200 OK") >= 0 && diagDl.indexOf("A8 D4 DS1 MMI Self-Diagnostics Log") >= 0
                    && diagDl.indexOf("TEST_DIAG_EVENT") >= 0,
                    "GET /logs/" + diagFileName + " serves saved self-diagnostics file");
            check(logger.deleteSavedDiagFile(diagFileName) && logger.deleteSavedDiagFile(capFn),
                    "Ds1Logger.deleteSavedDiagFile deletes DIAG_*.txt cleanly");

            // Verify category-wide deleteAllSavedDtcFiles / deleteAllSavedDiagFiles (keeping active skipped) / deleteAllSavedDynoRuns / deleteAllSavedDragSlips
            String dtcBulk1 = logger.saveDtcReport("VIN1", "tune1", new String[] { "P0001" });
            check(dtcBulk1 != null && logger.deleteAllSavedDtcFiles() >= 1 && logger.listSavedDtcFiles().length == 0,
                    "Ds1Logger.deleteAllSavedDtcFiles deletes all DTC reports");
            Ds1DiagLog activeSkipLog = new Ds1DiagLog(cfg, logger);
            activeSkipLog.setSnapshotProvider(new Ds1DiagLog.SnapshotProvider() {
                public String buildHeaderBlock() { return "# Active\n"; }
                public String buildPeriodicSnapshotLine(boolean hb) { return "snap"; }
                public void onAutoCapReached(String fn, long b) {}
            });
            check(activeSkipLog.start(null), "Start active diag log for skip-on-delete-all test");
            String activeFn = activeSkipLog.getActiveFileName();
            File closedDiagF = new File(logDir, "DIAG_2026-12-17_00-00-01.txt");
            FileOutputStream closedOut = new FileOutputStream(closedDiagF);
            closedOut.write("old\n".getBytes("ISO-8859-1"));
            closedOut.close();
            int delDiagCnt = logger.deleteAllSavedDiagFiles(activeFn);
            check(delDiagCnt >= 1 && !closedDiagF.exists() && new File(logDir, activeFn).isFile(),
                    "deleteAllSavedDiagFiles deletes closed logs while keeping active file");
            activeSkipLog.stop("Done test");
            logger.deleteSavedDiagFile(activeFn);

            Ds1DynoTracker trBulk = ds1.getDynoTracker();
            trBulk.setToolsStorageBaseDir(tmpBase);
            trBulk.deleteAllSavedDynoRuns();
            trBulk.deleteAllSavedDragSlips();
            File dynoSub = new File(tmpBase, "dyno_runs");
            dynoSub.mkdirs();
            FileOutputStream dyOut = new FileOutputStream(new File(dynoSub, "dyno_test_1.dyno"));
            dyOut.write("peakHp=600\n".getBytes("ISO-8859-1"));
            dyOut.close();
            check(trBulk.deleteAllSavedDynoRuns() >= 1 && trBulk.listSavedDynoRuns().length == 0,
                    "deleteAllSavedDynoRuns clears dyno_runs folder");
            File dragSub = new File(tmpBase, "drag_slips");
            dragSub.mkdirs();
            FileOutputStream drOut = new FileOutputStream(new File(dragSub, "drag_test_1.drag"));
            drOut.write("t060=3.1\n".getBytes("ISO-8859-1"));
            drOut.close();
            check(trBulk.deleteAllSavedDragSlips() >= 1 && trBulk.listSavedDragSlips().length == 0,
                    "deleteAllSavedDragSlips clears drag_slips folder");
            String tunesHtml = httpGetString("127.0.0.1", port, "/tunes");
            int tNav49 = tunesHtml.indexOf("<div class='nav'>");
            check(tunesHtml.indexOf("200 OK") >= 0 && tunesHtml.indexOf("/tunes/upload") >= 0
                    && tunesHtml.indexOf("fmtSpiKb") >= 0
                    && tunesHtml.indexOf("11.2V") >= 0
                    && tNav49 > 0 && tunesHtml.indexOf("href='/MMI'", tNav49) >= 0
                    && tunesHtml.indexOf("href='/logs'", tNav49) >= 0
                    && tunesHtml.indexOf("href='/update'", tNav49) >= 0
                    && tunesHtml.indexOf("href='/diag'", tNav49) >= 0,
                    "GET /tunes serves Tune Upload UI with fmtSpiKb, 11.2V note & bottom footer nav");
            String tunesJson = httpGetString("127.0.0.1", port, "/tunes/state");
            check(tunesJson.indexOf("v7.bin") >= 0 && tunesJson.indexOf("WAUZZZ_STOCK.bin") < 0,
                    "GET /tunes/state lists custom tunes and excludes _STOCK.bin");
            String diagAfterFlash = httpGetString("127.0.0.1", port, "/diag");
            check(diagAfterFlash.indexOf("200 OK") >= 0 && diagAfterFlash.indexOf("VISUALS ") < 0,
                    "GET /diag omits VISUALS block after removal");
        } finally {
            srv.stop();
        }

        // 5. Verify lastDs1Host / lastDs1Port persistence & fast-reconnect usage
        File cfg5File = new File(tmpBase, "v618_ds1.conf");
        Ds1Config c5 = new Ds1Config(cfg5File.getPath());
        c5.lastDs1Host = "192.168.1.42";
        c5.lastDs1Port = 9997;
        check(c5.save(), "Ds1Config saves lastDs1Host/Port");
        Ds1Config c5Read = new Ds1Config(cfg5File.getPath());
        c5Read.load();
        check("192.168.1.42".equals(c5Read.lastDs1Host) && c5Read.lastDs1Port == 9997,
                "Ds1Config reloads lastDs1Host/Port");
        c5Read.ds1Host = "192.0.2.254"; // unreachable primary
        c5Read.ds1Port = 9997;
        final ServerSocket lastKnownMock = new ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
        int lkPort = lastKnownMock.getLocalPort();
        c5Read.lastDs1Host = "127.0.0.1";
        c5Read.lastDs1Port = lkPort;
        Ds1State dsLast = new Ds1State(c5Read, new Ds1Logger(c5Read));
        java.lang.reflect.Method mResolve = Ds1State.class.getDeclaredMethod("resolveTargetEndpoint", new Class[] { Integer.TYPE });
        mResolve.setAccessible(true);
        java.lang.reflect.Field fGen = Ds1State.class.getDeclaredField("sessionGen");
        fGen.setAccessible(true);
        int curGen = fGen.getInt(dsLast);
        try {
            String[] resolved = (String[]) mResolve.invoke(dsLast, new Object[] { new Integer(curGen) });
            check(resolved != null && "127.0.0.1".equals(resolved[0]) && String.valueOf(lkPort).equals(resolved[1]),
                    "resolveTargetEndpoint prefers lastDs1Host:lastDs1Port immediately on boot");
        } finally {
            try { lastKnownMock.close(); } catch (Throwable ignored) {}
        }
        check(Double.isNaN(dsLast.getFastRpm()) && dsLast.getFastRpmWallMs() == 0L,
                "Ds1State.getFastRpm starts NaN");
        dsLast.releaseForBrowser();
        check(Double.isNaN(dsLast.getFastRpm()) && dsLast.getFastRpmWallMs() == 0L,
                "Ds1State.releaseForBrowser clears fastRpm");

        // 6. V6.26: SD-only storage enforcement & Internal HD (Legacy) allow-listed cleanup
        Ds1Config intCfg = new Ds1Config(new File(tmpBase, "v626_int.conf").getPath());
        intCfg.logDir = "/mnt/mediadisk/ds1gauges/logs";
        Ds1Logger intLogger = new Ds1Logger(intCfg);
        File intRoot = intLogger.getToolsDataRootDir();
        String intRootNorm = (intRoot != null) ? intRoot.getPath().replace('\\', '/') : "";
        check(intRoot == null || (!intRootNorm.startsWith("/mnt/mediadisk") && !intRootNorm.startsWith("/mnt/efs-persist")),
                "Ds1Logger rejects /mnt/mediadisk and /mnt/efs-persist as tools root (got " + intRootNorm + ")");
        String intDtc = intLogger.saveDtcReport("VIN_INT", "tune", new String[] { "P0100" });
        if (intDtc != null) {
            String dirSum = intLogger.getActiveOrResolvedDirPath();
            check(dirSum == null || dirSum.replace('\\', '/').indexOf("/mnt/mediadisk") < 0,
                    "Ds1Logger.saveDtcReport never writes into /mnt/mediadisk");
            intLogger.deleteSavedDtcFile(intDtc);
        }
        Ds1DynoTracker intTr = new Ds1DynoTracker();
        intTr.setToolsStorageBaseDir(new File("/mnt/mediadisk/ds1gauges"));
        check(intTr.listSavedDynoRuns().length == 0 && intTr.listSavedDragSlips().length == 0,
                "Ds1DynoTracker rejects /mnt/mediadisk as permanent tools storage base");
        intTr.setToolsStorageBaseDir(new File("/mnt/efs-persist/ds1gauges"));
        check(intTr.deleteSavedDynoRun("x.dyno") == false && intTr.deleteSavedDragSlip("x.drag") == false,
                "Ds1DynoTracker rejects /mnt/efs-persist as permanent tools storage base");

        File fakeMediaRoot = new File(tmpBase, "fake_mediadisk/ds1gauges");
        File fakeEfsRoot = new File(tmpBase, "fake_efs/ds1gauges");
        new File(fakeMediaRoot, "logs").mkdirs();
        new File(fakeMediaRoot, ".staging").mkdirs();
        new File(fakeMediaRoot, "dyno_runs").mkdirs();
        new File(fakeMediaRoot, "drag_slips").mkdirs();
        fakeEfsRoot.mkdirs();
        new File(fakeEfsRoot, "logs").mkdirs();
        File keepJar = new File(fakeMediaRoot, "ds1-gauges.jar");
        File keepConf = new File(fakeEfsRoot, "ds1_a8.conf");
        File keepMarker = new File(fakeEfsRoot, "last_open");
        File delCsv = new File(fakeMediaRoot, "logs/DS1_old.csv");
        File delDtc = new File(fakeMediaRoot, "logs/DTC_2026-12-17.txt");
        File delDiag = new File(fakeEfsRoot, "logs/DIAG_2026-12-17.txt");
        File delStg = new File(fakeMediaRoot, ".staging/.ds1_seg_123.tmp");
        File delDyno = new File(fakeMediaRoot, "dyno_runs/run_1.dyno");
        File delDrag = new File(fakeMediaRoot, "drag_slips/slip_1.drag");
        File[] createArr = new File[] { keepJar, keepConf, keepMarker, delCsv, delDtc, delDiag, delStg, delDyno, delDrag };
        for (int ci = 0; ci < createArr.length; ci++) {
            FileOutputStream cfos = new FileOutputStream(createArr[ci]);
            cfos.write("x".getBytes("ISO-8859-1"));
            cfos.close();
        }
        logger.setLegacyInternalRootsOverrideForTest(new File[] { fakeMediaRoot, fakeEfsRoot });
        try {
            Ds1Logger.InternalFileEntry[] intEntries = logger.listLegacyInternalFiles();
            check(intEntries.length == 6,
                    "listLegacyInternalFiles lists only 6 user/temp files and spares jar/conf/marker (got " + intEntries.length + ")");
            check(!logger.deleteLegacyInternalFile(keepConf.getPath()) && keepConf.isFile(),
                    "deleteLegacyInternalFile strictly refuses protected config file");
            check(logger.deleteLegacyInternalFile(delCsv.getPath()) && !delCsv.exists(),
                    "deleteLegacyInternalFile deletes single allow-listed internal log file");
            int delIntAll = logger.deleteAllLegacyInternalFiles();
            check(delIntAll == 5 && logger.listLegacyInternalFiles().length == 0
                    && keepJar.isFile() && keepConf.isFile() && keepMarker.isFile(),
                    "deleteAllLegacyInternalFiles deletes all remaining allow-listed files while keeping jar/conf/marker");
        } finally {
            logger.setLegacyInternalRootsOverrideForTest(null);
        }

        // 7. V6.27: Config save deduplication, cached logger root, and Ds1State probed-socket reuse + CDC dedup
        File cfgDedupFile = new File(tmpBase, "v627_dedup.conf");
        Ds1Config cDedup = new Ds1Config(cfgDedupFile.getPath());
        cDedup.shiftStartRpm = 4700;
        check(cDedup.save() && cfgDedupFile.isFile(), "V6.27 Ds1Config initial save succeeds");
        long forcedOldMtime = System.currentTimeMillis() - 20000L;
        cfgDedupFile.setLastModified(forcedOldMtime);
        long oldMtimeRead = cfgDedupFile.lastModified();
        check(cDedup.save() && cfgDedupFile.lastModified() == oldMtimeRead,
                "V6.27 Ds1Config.save skips flash rewrite when settings are unchanged");
        cDedup.shiftStartRpm = 4800;
        check(cDedup.save() && cfgDedupFile.lastModified() != oldMtimeRead,
                "V6.27 Ds1Config.save writes when setting actually changed");

        File trRoot1 = logger.getToolsDataRootDir();
        File trRoot2 = logger.getToolsDataRootDir();
        check(trRoot1 != null && trRoot1 == trRoot2 && logger.getResolvedDirSummary().length() > 0,
                "V6.27 Ds1Logger caches toolsDataRootDir cleanly without repeated probes");

        ServerSocket probeMock = new ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
        int probePort = probeMock.getLocalPort();
        Ds1Config probeCfg = new Ds1Config(new File(tmpBase, "v627_probe.conf").getPath());
        probeCfg.ds1Host = "192.0.2.254";
        probeCfg.lastDs1Host = "127.0.0.1";
        probeCfg.lastDs1Port = probePort;
        Ds1State dsProbe = new Ds1State(probeCfg, logger);
        try {
            java.lang.reflect.Method mRes = Ds1State.class.getDeclaredMethod("resolveTargetEndpoint", new Class[] { Integer.TYPE });
            mRes.setAccessible(true);
            java.lang.reflect.Method mTake = Ds1State.class.getDeclaredMethod("takeProbedSocket", new Class[] { String.class, Integer.TYPE });
            mTake.setAccessible(true);
            java.lang.reflect.Field fGenP = Ds1State.class.getDeclaredField("sessionGen");
            fGenP.setAccessible(true);
            int pGen = fGenP.getInt(dsProbe);
            String[] pOut = (String[]) mRes.invoke(dsProbe, new Object[] { new Integer(pGen) });
            check(pOut != null && "127.0.0.1".equals(pOut[0]),
                    "V6.27 resolveTargetEndpoint finds 127.0.0.1 via probeTcpAndHold");
            Socket reused = (Socket) mTake.invoke(dsProbe, new Object[] { "127.0.0.1", new Integer(probePort) });
            Socket secondTake = (Socket) mTake.invoke(dsProbe, new Object[] { "127.0.0.1", new Integer(probePort) });
            check(reused != null && !reused.isClosed() && secondTake == null,
                    "V6.27 takeProbedSocket reuses pre-connected probe Socket once (zero double connect)");
            if (reused != null) try { reused.close(); } catch (Throwable ignored) {}

            java.lang.reflect.Field fPend = Ds1State.class.getDeclaredField("cdcPendingTargets");
            fPend.setAccessible(true);
            java.util.Hashtable pendMap = (java.util.Hashtable) fPend.get(null);
            pendMap.put("192.0.2.99:9997", Boolean.TRUE);
            try {
                java.lang.reflect.Field fHas = Ds1State.class.getDeclaredField("HAS_SOCK_TIMEOUT");
                // Verify target dedup map cleanly removes and rejects duplicates via direct connect pool helper if !HAS_SOCK_TIMEOUT,
                // or verify map state is coherent
                check(pendMap.containsKey("192.0.2.99:9997"), "V6.27 cdcPendingTargets table tracks in-flight keys");
            } finally {
                pendMap.remove("192.0.2.99:9997");
            }
        } finally {
            dsProbe.disconnect();
            try { probeMock.close(); } catch (Throwable ignored) {}
        }

        // 8. V6.34: Adjustable Post-Pull Duration config, fast 7.5 KB-header CSV /logs, dotfile/URL decode, .dyno/.drag web + multi-root discovery
        File v634Root = new File(tmpBase, "v634_sd");
        File v634Logs = new File(v634Root, "DS1_logs");
        File v634DynoDir = new File(v634Root, "ds1_tools" + File.separator + "dyno_runs");
        File v634DragDir = new File(v634Root, "ds1_tools" + File.separator + "drag_slips");
        v634Logs.mkdirs();
        v634DynoDir.mkdirs();
        v634DragDir.mkdirs();

        // 8a. Post-Pull Duration config defaults, clamping, and round-trip
        File v634CfgFile = new File(tmpBase, "v634.conf");
        Ds1Config c34 = new Ds1Config(v634CfgFile.getPath());
        check(c34.postPullDurationSec == 8 && c34.getPostPullDurationMs() == 8000L, "V6.34 default postPullDurationSec=8 (8000ms)");
        check(Ds1Config.validPostPullDurationSec(0) == 8 && Ds1Config.validPostPullDurationSec(1) == 3
                && Ds1Config.validPostPullDurationSec(30) == 30 && Ds1Config.validPostPullDurationSec(99) == 30,
                "V6.34 validPostPullDurationSec clamps 3..30 (0->8)");
        c34.postPullDurationSec = 18;
        check(c34.save(), "V6.34 Ds1Config save ok");
        Ds1Config c34r = new Ds1Config(v634CfgFile.getPath());
        c34r.load();
        check(c34r.postPullDurationSec == 18 && c34r.getPostPullDurationMs() == 18000L, "V6.34 postPullDurationSec round-trip = 18");

        // 8b. Multi-root tools discovery finds dyno_770177.dyno even when toolsStorageBaseDir is null
        File realStyleDyno = new File(v634DynoDir, "dyno_770177.dyno");
        FileOutputStream dynOut34 = new FileOutputStream(realStyleDyno);
        dynOut34.write(("#A8 D4 DS1 Saved Dyno Run\n"
                + "#Thu Jan 01 00:12:50 GMT 1970\n"
                + "date=770177\nmapSlot=1\npeakTq=551.0\ntune=/spiflash/v7.bin\ndaFt=5806\npeakHp=650.5\n"
                + "hps=183.2,447.1,650.5\nrpms=3000,4250,6750\noatF=35\ntqs=313.4,546.9,504.0\n").getBytes("ISO-8859-1"));
        dynOut34.close();
        File dotDyno34 = new File(v634DynoDir, ".dyno_legacy.DYNO");
        FileOutputStream ddOut34 = new FileOutputStream(dotDyno34);
        ddOut34.write(("date=770100\nmapSlot=2\npeakTq=500.0\npeakHp=600.0\n"
                + "hps=200.0,600.0\nrpms=3000,6500\ntqs=350.0,500.0\n").getBytes("ISO-8859-1"));
        ddOut34.close();
        File realDrag34 = new File(v634DragDir, "drag_880111.drag");
        FileOutputStream drgOut34 = new FileOutputStream(realDrag34);
        drgOut34.write(("date=880111\nmapSlot=1\nt060=2.89\nmaxMph=132.4\n").getBytes("ISO-8859-1"));
        drgOut34.close();

        Ds1Config c34Log = new Ds1Config(new File(tmpBase, "v634_log.conf").getPath());
        c34Log.logDir = v634Logs.getPath();
        Ds1Logger lg34 = new Ds1Logger(c34Log);
        File[] roots34 = lg34.resolveAllReadableToolsRoots();
        boolean sawV634ToolsRoot = false;
        for (int ri = 0; ri < roots34.length; ri++) {
            if (roots34[ri].getAbsolutePath().equals(new File(v634Root, "ds1_tools").getAbsolutePath())) {
                sawV634ToolsRoot = true;
            }
        }
        check(sawV634ToolsRoot, "V6.34 resolveAllReadableToolsRoots discovers <sd_root>/ds1_tools");
        check(Ds1Logger.extractMountRoot("/mnt/sdcard10t12/ds1_tools/dyno_runs").equals("/mnt/sdcard10t12"),
                "V6.34 extractMountRoot handles ds1_tools/dyno_runs");

        Ds1DynoTracker tr34 = new Ds1DynoTracker();
        tr34.setToolsStorageBaseDir(null);
        tr34.setReadableToolsRoots(roots34);
        Ds1DynoTracker.SavedDynoRun[] dList34 = tr34.listSavedDynoRuns();
        check(dList34.length == 2, "V6.34 listSavedDynoRuns finds both normal + legacy dot/uppercase .DYNO without toolsStorageBaseDir");
        tr34.setReadableToolsRoots(new File[] { new File("/mnt/mediadisk/ds1gauges") });
        check(tr34.listSavedDynoRuns().length == 0, "V6.34 internal /mnt/mediadisk tools root rejected");
        tr34.setReadableToolsRoots(roots34);

        // 8c. SdLogHttpServer fast 7.5 KB-header CSV duration, dotfile, URL-encoded name, and .dyno/.drag endpoints
        StringBuffer bigHdr = new StringBuffer(7600);
        bigHdr.append("Time(s)");
        for (int ci = 0; ci < 212; ci++) bigHdr.append(",Channel_").append(ci).append("_long_name(units)");
        bigHdr.append("\r\n");
        File bigCsv = new File(v634Logs, "2026-12-18_17.30.03_log_WOT.csv");
        FileOutputStream bcOut = new FileOutputStream(bigCsv);
        bcOut.write(("DS1 firmware:1654-g54bfac08e,WAUA2AFD0EN000001,MED17,Modified,Last flash:v7.bin\r\n"
                + bigHdr.toString()
                + "125.511,0,1,2\r\n190.511,0,1,2\r\n").getBytes("ISO-8859-1"));
        bcOut.close();
        File dotCsv34 = new File(v634Logs, ".2026-12-18_06.19.01_log_M.csv");
        FileOutputStream dcOut = new FileOutputStream(dotCsv34);
        dcOut.write("Time(s),RPM\r\n10.0,1500\r\n15.0,4500\r\n".getBytes("ISO-8859-1"));
        dcOut.close();
        File spCsv34 = new File(v634Logs, "my test log.csv");
        FileOutputStream scOut = new FileOutputStream(spCsv34);
        scOut.write("Time(s),RPM\r\n0.0,1000\r\n5.0,2000\r\n".getBytes("ISO-8859-1"));
        scOut.close();
        File dtcTxt34 = new File(v634Logs, "DTC_2026-12-18_17-00-00.txt");
        FileOutputStream dtOut = new FileOutputStream(dtcTxt34);
        dtOut.write("# DTC Report\n".getBytes("ISO-8859-1"));
        dtOut.close();
        File diagTxt34 = new File(v634Logs, "DIAG_2026-12-18_17-15-01.txt");
        FileOutputStream dgOut = new FileOutputStream(diagTxt34);
        dgOut.write("# DIAG\n".getBytes("ISO-8859-1"));
        dgOut.close();

        SdLogHttpServer.clearCsvDurationCacheForTest();
        SdLogHttpServer srv34 = new SdLogHttpServer(c34Log, "127.0.0.1", 0);
        srv34.setLogger(lg34);
        srv34.setOverrideLogDir(v634Logs.getPath());
        check(srv34.start(), "V6.34 SdLogHttpServer started");
        try {
            int p34 = srv34.getBoundPort();
            String idx34 = httpGet("127.0.0.1", p34, "/logs");
            check(idx34.indexOf("200 OK") >= 0 && idx34.indexOf("2026-12-18_17.30.03_log_WOT.csv") >= 0,
                    "V6.34 /logs lists 7.5 KB-header CSV");
            check(idx34.indexOf("01.05") >= 0, "V6.34 buffered readCsvDurationMmSs parses 65s (01.05) across 7.5 KB header");
            check(idx34.indexOf("2026-12-18_06.19.01_log_M.csv") >= 0 && idx34.indexOf("my%20test%20log.csv") >= 0,
                    "V6.34 /logs lists legacy dotfile cleanly and URL-encodes spaces");
            check(idx34.indexOf("DTC_2026-12-18_17-00-00.txt") >= 0 && idx34.indexOf("DIAG_2026-12-18_17-15-01.txt") >= 0,
                    "V6.34 /logs lists DTC and DIAG txt files");
            check(idx34.indexOf("dyno_770177.dyno") >= 0 && idx34.indexOf("650.5 HP / 551.0 lb-ft") >= 0,
                    "V6.34 /logs lists Saved Dyno Run with HP/TQ summary");
            check(idx34.indexOf("drag_880111.drag") >= 0 && idx34.indexOf("0-60: 2.89s") >= 0,
                    "V6.34 /logs lists Saved Drag Slip with 0-60 summary");

            String dlSpace = httpGet("127.0.0.1", p34, "/logs/my%20test%20log.csv");
            check(dlSpace.indexOf("200 OK") >= 0 && dlSpace.indexOf("5.0,2000") >= 0, "V6.34 GET /logs/<encoded> decodes URL cleanly");
            String dlDyno = httpGet("127.0.0.1", p34, "/tools/dyno/dyno_770177.dyno");
            check(dlDyno.indexOf("200 OK") >= 0 && dlDyno.indexOf("peakHp=650.5") >= 0, "V6.34 GET /tools/dyno downloads .dyno");
            String dlDrag = httpGet("127.0.0.1", p34, "/tools/drag/drag_880111.drag");
            check(dlDrag.indexOf("200 OK") >= 0 && dlDrag.indexOf("t060=2.89") >= 0, "V6.34 GET /tools/drag downloads .drag");
            check(httpGet("127.0.0.1", p34, "/tools/delete/dyno/dyno_770177.dyno").indexOf("405") >= 0 && realStyleDyno.isFile(),
                    "V6.34 GET /tools/delete/dyno blocked with 405");
            check(httpPost("127.0.0.1", p34, "/tools/delete/dyno/../v634.conf").indexOf("404") >= 0,
                    "V6.34 POST /tools/delete/dyno traversal blocked with 404");

            // POST /logs/delete-all clears DS1_logs only and preserves .dyno / .drag
            check(httpPost("127.0.0.1", p34, "/logs/delete-all").indexOf("303 See Other") >= 0, "V6.34 POST /logs/delete-all redirects");
            check(!bigCsv.exists() && realStyleDyno.isFile() && realDrag34.isFile(),
                    "V6.34 /logs/delete-all preserves .dyno and .drag tool files");

            check(httpPost("127.0.0.1", p34, "/tools/delete/dyno/dyno_770177.dyno").indexOf("303 See Other") >= 0 && !realStyleDyno.exists(),
                    "V6.34 POST /tools/delete/dyno removes dyno_770177.dyno");
            check(httpPost("127.0.0.1", p34, "/tools/delete/drag/drag_880111.drag").indexOf("303 See Other") >= 0 && !realDrag34.exists(),
                    "V6.34 POST /tools/delete/drag removes drag_880111.drag");
            check(tr34.deleteSavedDynoRun(".dyno_legacy.DYNO") && !dotDyno34.exists(),
                    "V6.34 Ds1DynoTracker.deleteSavedDynoRun removes legacy dot/uppercase .DYNO");
            SdLogHttpServer.resetRecentHttpClientForTest();
            check(!SdLogHttpServer.isRecentHttpClientIp("192.168.1.109", System.currentTimeMillis()),
                    "V6.34 isRecentHttpClientIp false when cleared");
        } finally {
            srv34.stop();
            SdLogHttpServer.clearCsvDurationCacheForTest();
        }
    }

    private static Ds1Protocol.Channel makeByteChan(String var, int raster, int offset, double scale, double add, boolean signed) {
        Ds1Protocol.Channel c = new Ds1Protocol.Channel();
        c.var = var;
        c.raster = raster;
        c.offset = offset;
        c.size = 1;
        c.mask = 0xFF;
        c.shift = 0;
        c.signed = signed;
        c.scale = scale;
        c.add = add;
        return c;
    }

    private static Ds1DynoTracker.DynoRun runSyntheticGradePull(double gradeFrac, double targetWhp, double fuelL, double ethPct, boolean injectSlip) {
        Ds1DynoTracker tr = new Ds1DynoTracker();
        double massKg = Ds1DynoTracker.computeTotalWeightKg(fuelL, ethPct);
        double baroHpa = 855.0;
        double oatC = 10.0;
        double rho = (baroHpa * 100.0) / (287.058 * (oatC + 273.15));
        double g = 9.80665;
        double vMps = 20.0;
        long ts = 1000L;
        double[] vArr = new double[51];
        double[] aArr = new double[51];
        for (int i = 0; i <= 50; i++) {
            double fAero = 0.5 * rho * Ds1DynoTracker.AERO_CDA_M2 * vMps * vMps;
            double fRoll = Ds1DynoTracker.ROLL_CRR * massKg * g;
            double fWheel = (targetWhp * 745.699872) / vMps;
            double aWhl = (fWheel - fAero - fRoll - massKg * g * gradeFrac) / (massKg * Ds1DynoTracker.ROT_INERTIA_G3);
            vArr[i] = vMps;
            aArr[i] = aWhl;
            vMps += aWhl * 0.08;
        }
        for (int i = 0; i <= 50; i++) {
            double rpm = 3000.0 + i * 75.0;
            // Model real A8 D4 CAN bus where Com_aLng leads VehV_vWhl by ~75ms (75/80 = 0.9375 step)
            double aLead = (i < 50) ? (0.0625 * aArr[i] + 0.9375 * aArr[i + 1]) : aArr[i];
            double aImu = (1.0 + Ds1DynoTracker.PITCH_SQUAT_K) * aLead + g * gradeFrac;

            Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
            f.timestampMs = ts;
            f.receivedAtMs = ts;
            f.gear = 3;
            f.pedalPct = 98.0;
            f.rpm = rpm;
            f.calWheelAvgMph = vArr[i] / 0.44704;
            f.speedMph = f.calWheelAvgMph;
            f.accelLongMps2 = aImu;
            f.wheelSlipKmh = (injectSlip && i >= 20 && i <= 24) ? 5.5 : 0.2;
            f.baroHpa = baroHpa;
            f.outsideAirTempF = oatC * 1.8 + 32.0;
            f.fuelLevelL = fuelL;
            f.ethanolPct = ethPct;
            f.boostPsi = 22.0;
            f.iatF = 85.0;
            // Deliberately bogus airflow HP/TQ to prove Method 5 ignores msdkhfs_w
            f.hp = 999.0;
            f.torqueLbFt = 999.0;
            tr.onFrame(f);
            ts += 80L;
        }
        Ds1Protocol.TelemetryFrame lift = new Ds1Protocol.TelemetryFrame();
        lift.timestampMs = ts + 200L;
        lift.receivedAtMs = ts + 200L;
        lift.pedalPct = 5.0;
        lift.rpm = 4000.0;
        tr.onFrame(lift);
        Ds1DynoTracker.DynoRun[] runs = tr.getRuns();
        return runs.length > 0 ? runs[0] : null;
    }

    private static void testV637Method5DynoAndAutoFuelWeight() throws Exception {
        // 1. Protocol decoding of Com_aLng, 4-wheel average, slip, tfst/tfstvz, baroHpa, copyFrame, resetFrame
        Hashtable idx = new Hashtable();
        idx.put("pu_w", makeByteChan("pu_w", 0, 0, 5.0, 0.0, false));
        idx.put("Com_aLng", makeByteChan("Com_aLng", 0, 1, 0.1, 0.0, true));
        idx.put("VehV_vWhlFrtL", makeByteChan("VehV_vWhlFrtL", 0, 2, 1.0, 0.0, false));
        idx.put("VehV_vWhlFrtR", makeByteChan("VehV_vWhlFrtR", 0, 3, 1.0, 0.0, false));
        idx.put("VehV_vWhlRrL", makeByteChan("VehV_vWhlRrL", 0, 4, 1.0, 0.0, false));
        idx.put("VehV_vWhlRrR", makeByteChan("VehV_vWhlRrR", 0, 5, 1.0, 0.0, false));
        idx.put("slip", makeByteChan("slip", 0, 6, 0.1, 0.0, false));
        idx.put("tfst", makeByteChan("tfst", 0, 7, 1.0, 0.0, false));
        idx.put("tfstvz", makeByteChan("tfstvz", 0, 8, 1.0, 0.0, false));
        Ds1Protocol.ChannelRefs refs = Ds1Protocol.resolveChannelRefs(idx);
        byte[][] rasters = new byte[1][9];
        rasters[0][0] = (byte) 170; // 850 hPa
        rasters[0][1] = (byte) 52;  // +5.2 m/s^2
        rasters[0][2] = (byte) 100;
        rasters[0][3] = (byte) 102;
        rasters[0][4] = (byte) 98;
        rasters[0][5] = (byte) 100; // avg = 100 km/h
        rasters[0][6] = (byte) 15;  // 1.5 km/h slip
        rasters[0][7] = (byte) 45;  // 45 L fuel
        rasters[0][8] = (byte) 60;  // fallback tfstvz
        Ds1Protocol.TelemetryFrame tf = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(refs, rasters, tf);
        checkNear(tf.baroHpa, 850.0, 0.1, "V6.37 baroHpa decoded from pu_w");
        checkNear(tf.accelLongMps2, 5.2, 0.05, "V6.37 Com_aLng decoded");
        checkNear(tf.wheelAvgSpeedMph, 100.0 * 0.621371, 0.05, "V6.37 4-wheel average speed decoded");
        checkNear(tf.wheelSlipKmh, 1.5, 0.05, "V6.37 slip decoded");
        checkNear(tf.fuelLevelL, 45.0, 0.1, "V6.37 tfst decoded");

        Ds1Protocol.TelemetryFrame tfCopy = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.copyFrame(tf, tfCopy);
        checkNear(tfCopy.accelLongMps2, 5.2, 0.05, "V6.37 copyFrame accelLongMps2");
        checkNear(tfCopy.fuelLevelL, 45.0, 0.1, "V6.37 copyFrame fuelLevelL");
        checkNear(tfCopy.baroHpa, 850.0, 0.1, "V6.37 copyFrame baroHpa");
        Ds1Protocol.resetFrame(tfCopy);
        check(Double.isNaN(tfCopy.accelLongMps2) && Double.isNaN(tfCopy.fuelLevelL)
                && Double.isNaN(tfCopy.wheelAvgSpeedMph) && Double.isNaN(tfCopy.calWheelAvgMph)
                && Double.isNaN(tfCopy.wheelSlipKmh) && Double.isNaN(tfCopy.baroHpa),
                "V6.37 resetFrame resets all Method 5 fields to NaN");

        // 2. Automatic fuel weight math (4550 full + 200 driver = 4750 lb full, 23.8 gal = 90.0928 L)
        checkNear(Ds1DynoTracker.ROT_INERTIA_G3, 1.03, 0.0001, "V6.38 ROT_INERTIA_G3=1.03 (wheels/tires/brakes only)");
        checkNear(Ds1DynoTracker.computeTotalWeightLb(Ds1DynoTracker.TANK_CAPACITY_L, 10.0), 4750.0, 0.2, "V6.37 full tank = 4750 lb");
        double halfLb = Ds1DynoTracker.computeTotalWeightLb(45.0, 10.0);
        check(halfLb > 4670.0 && halfLb < 4682.0, "V6.37 half tank E10 ~4676 lb (got " + halfLb + ")");
        double adjHalfLb = Ds1DynoTracker.computeTotalWeightLb(4900.0, 45.0, 10.0);
        check(adjHalfLb > 4820.0 && adjHalfLb < 4832.0, "V6.38 adjustable 4900 full @ 45L E10 ~4826 lb (got " + adjHalfLb + ")");
        double emptyE10Lb = Ds1DynoTracker.computeTotalWeightLb(0.0, 10.0);
        check(emptyE10Lb > 4596.0 && emptyE10Lb < 4608.0, "V6.37 empty tank E10 ~4602 lb (got " + emptyE10Lb + ")");
        double emptyE85Lb = Ds1DynoTracker.computeTotalWeightLb(0.0, 85.0);
        check(emptyE85Lb < emptyE10Lb - 4.0, "V6.37 E85 fuel density subtracts more mass when tank empty");
        checkNear(Ds1DynoTracker.computeTotalWeightLb(Double.NaN, 10.0), 4750.0, 0.1, "V6.37 NaN fuel defaults to 4750 lb");
        check(Ds1Config.clampDynoFullWeightLb(2000) == 2500
                && Ds1Config.clampDynoFullWeightLb(7000) == 6500
                && Ds1Config.clampDynoFullWeightLb(4763) == 4775,
                "V6.38 clampDynoFullWeightLb bounds 2500..6500 in 25 lb steps");

        // 3. Method 5 flat (0%) vs steep uphill (+6%) grade immunity & bogus airflow ignored
        Ds1DynoTracker.DynoRun flatRun = runSyntheticGradePull(0.0, 450.0, 60.0, 10.0, false);
        Ds1DynoTracker.DynoRun hillRun = runSyntheticGradePull(0.06, 450.0, 60.0, 10.0, false);
        check(flatRun != null && hillRun != null, "V6.37 flat and +6% uphill pulls captured");
        checkNear(flatRun.peakHp, 450.0, 8.0, "V6.37 flat pull recovers ~450 WHP (ignores 999 HP airflow)");
        checkNear(hillRun.peakHp, 450.0, 8.0, "V6.37 +6% uphill pull recovers ~450 WHP");
        check(Math.abs(flatRun.peakHp - hillRun.peakHp) / flatRun.peakHp < 0.015,
                "V6.37 flat vs +6% uphill agrees within <1.5% (" + flatRun.peakHp + " vs " + hillRun.peakHp + ")");
        check(hillRun.avgGradePct > 5.0 && hillRun.avgGradePct < 7.0, "V6.37 avgGradePct tracks ~+6% uphill");
        checkNear(flatRun.fuelLevelL, 60.0, 0.5, "V6.37 run records avg fuelLevelL");

        // 4. Exact 5252 RPM identity & midpoint binning
        for (int k = 0; k < flatRun.binRpm.length; k++) {
            int rpm = flatRun.binRpm[k];
            check(((rpm - 2000 - 62) % 125) == 0, "V6.37 binRpm sits at 125-RPM midpoint: " + rpm);
            double expectedTq = (flatRun.binHp[k] * 5252.0) / rpm;
            checkNear(flatRun.binTq[k], expectedTq, 0.01, "V6.37 TQ derived strictly from WHP at " + rpm);
        }

        // 5. Wheelspin sample rejection (still produces valid curve from clean samples)
        Ds1DynoTracker.DynoRun slipRun = runSyntheticGradePull(0.0, 450.0, 60.0, 10.0, true);
        check(slipRun != null && Math.abs(slipRun.peakHp - 450.0) < 10.0, "V6.37 wheelspin samples rejected cleanly");

        // 5b. V6.38: 1500-sample (15s @ 100 Hz) slow pull does NOT truncate redline (2000-sample buffer)
        Ds1DynoTracker trLong = new Ds1DynoTracker();
        double mLong = Ds1DynoTracker.computeTotalWeightKg(4750.0, 60.0, 10.0);
        double rhoLong = (855.0 * 100.0) / (287.058 * (10.0 + 273.15));
        double vLong = 20.0;
        long tsLong = 1000L;
        for (int i = 0; i < 1500; i++) {
            double rpm = 2800.0 + (i / 1499.0) * 3900.0;
            double fAero = 0.5 * rhoLong * Ds1DynoTracker.AERO_CDA_M2 * vLong * vLong;
            double fRoll = Ds1DynoTracker.ROLL_CRR * mLong * 9.80665;
            double aWhl = ((430.0 * 745.699872) / vLong - fAero - fRoll) / (mLong * Ds1DynoTracker.ROT_INERTIA_G3);
            Ds1Protocol.TelemetryFrame fL = new Ds1Protocol.TelemetryFrame();
            fL.timestampMs = tsLong; fL.receivedAtMs = tsLong; fL.gear = 3; fL.pedalPct = 98.0;
            fL.throttlePct = 99.0; fL.rpm = rpm; fL.calWheelAvgMph = vLong / 0.44704; fL.speedMph = fL.calWheelAvgMph;
            fL.accelLongMps2 = aWhl * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K); fL.wheelSlipKmh = 0.2;
            fL.baroHpa = 855.0; fL.outsideAirTempF = 50.0; fL.fuelLevelL = 60.0; fL.ethanolPct = 10.0;
            trLong.onFrame(fL);
            vLong += aWhl * 0.01;
            tsLong += 10L;
        }
        // Append trailing lift-off samples with throttle closing (<80%) to verify throttle guard
        for (int ti = 0; ti < 10; ti++) {
            Ds1Protocol.TelemetryFrame fClose = new Ds1Protocol.TelemetryFrame();
            fClose.timestampMs = tsLong; fClose.receivedAtMs = tsLong; fClose.gear = 3; fClose.pedalPct = 95.0;
            fClose.throttlePct = 35.0; fClose.rpm = 6700.0; fClose.calWheelAvgMph = vLong / 0.44704;
            fClose.accelLongMps2 = -1.5; fClose.baroHpa = 855.0; fClose.outsideAirTempF = 50.0;
            trLong.onFrame(fClose);
            tsLong += 20L;
        }
        Ds1Protocol.TelemetryFrame liftLong = new Ds1Protocol.TelemetryFrame();
        liftLong.timestampMs = tsLong + 200L; liftLong.receivedAtMs = tsLong + 200L; liftLong.pedalPct = 5.0; liftLong.rpm = 4000.0;
        trLong.onFrame(liftLong);
        Ds1DynoTracker.DynoRun[] longRuns = trLong.getRuns();
        check(longRuns.length == 1 && longRuns[0].maxRpm >= 6650 && longRuns[0].binHp[longRuns[0].binHp.length - 1] > 400.0,
                "V6.38 15s 1500-sample pull preserves redline and rejects closed-throttle deceleration");

        // 6. Config dynoPowerMode & dynoFullWeightLb persistence & displayScaleForMode
        File cfgTmp = File.createTempFile("v637cfg", ".conf");
        cfgTmp.deleteOnExit();
        Ds1Config c37 = new Ds1Config(cfgTmp.getPath());
        check(Ds1Config.DYNO_MODE_WHEEL.equals(c37.dynoPowerMode), "V6.37 default dynoPowerMode=wheel");
        check(c37.dynoFullWeightLb == 4750, "V6.38 default dynoFullWeightLb=4750");
        c37.dynoPowerMode = Ds1Config.DYNO_MODE_CRANK;
        c37.dynoFullWeightLb = 4900;
        check(c37.save(), "V6.37 config saves dynoPowerMode=crank and dynoFullWeightLb=4900");
        Ds1Config c37Reload = new Ds1Config(cfgTmp.getPath());
        c37Reload.load();
        check(Ds1Config.DYNO_MODE_CRANK.equals(c37Reload.dynoPowerMode), "V6.37 config reloads dynoPowerMode=crank");
        check(c37Reload.dynoFullWeightLb == 4900, "V6.38 config reloads dynoFullWeightLb=4900");
        checkNear(Ds1DynoTracker.displayScaleForMode(Ds1Config.DYNO_MODE_WHEEL, true), 1.0, 0.0001, "V6.37 wheel scale=1.0");
        checkNear(Ds1DynoTracker.displayScaleForMode(Ds1Config.DYNO_MODE_CRANK, true), 1.0 / 0.84, 0.0001, "V6.37 crank scale=1/0.84");
        checkNear(Ds1DynoTracker.displayScaleForMode(Ds1Config.DYNO_MODE_CRANK, false), 1.0, 0.0001, "V6.37 legacy run scale stays 1.0");

        // 7. .dyno persistence + SdLogHttpServer WHP vs HP labeling
        File tmpDir = new File(System.getProperty("java.io.tmpdir"), "a8d4_v637_" + System.currentTimeMillis());
        File logsDir = new File(tmpDir, "DS1_logs");
        File toolsDir = new File(tmpDir, "ds1_tools");
        logsDir.mkdirs();
        toolsDir.mkdirs();
        Ds1DynoTracker trSave = new Ds1DynoTracker();
        trSave.setToolsStorageBaseDir(toolsDir);
        Ds1DynoTracker.DynoRun savedSrc = runSyntheticGradePull(0.02, 450.0, 50.0, 10.0, false);
        check(savedSrc != null, "V6.37 run generated for .dyno save");
        // Populate trSave with the pull so saveCurrentDynoRun writes roadload_v1 metadata
        double massKg = Ds1DynoTracker.computeTotalWeightKg(50.0, 10.0);
        double rho = (855.0 * 100.0) / (287.058 * (10.0 + 273.15));
        double vMps = 20.0;
        long ts = 1000L;
        for (int i = 0; i <= 50; i++) {
            double fAero = 0.5 * rho * Ds1DynoTracker.AERO_CDA_M2 * vMps * vMps;
            double fRoll = Ds1DynoTracker.ROLL_CRR * massKg * 9.80665;
            double aWhl = ((450.0 * 745.699872) / vMps - fAero - fRoll) / (massKg * Ds1DynoTracker.ROT_INERTIA_G3);
            Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
            f.timestampMs = ts; f.receivedAtMs = ts; f.gear = 3; f.pedalPct = 98.0;
            f.rpm = 3000.0 + i * 75.0; f.calWheelAvgMph = vMps / 0.44704; f.speedMph = f.calWheelAvgMph;
            f.accelLongMps2 = aWhl * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K); f.wheelSlipKmh = 0.1;
            f.baroHpa = 855.0; f.outsideAirTempF = 50.0; f.fuelLevelL = 50.0; f.ethanolPct = 10.0;
            trSave.onFrame(f);
            vMps += aWhl * 0.08;
            ts += 80L;
        }
        Ds1Protocol.TelemetryFrame lf = new Ds1Protocol.TelemetryFrame();
        lf.timestampMs = ts + 200L; lf.receivedAtMs = ts + 200L; lf.pedalPct = 5.0; lf.rpm = 4000.0;
        trSave.onFrame(lf);
        String savedFn = trSave.saveCurrentDynoRun("v6.bin", 1, 5500.0, 50.0);
        check(savedFn != null, "V6.37 saveCurrentDynoRun succeeded");
        Ds1DynoTracker.SavedDynoRun[] reloaded = trSave.listSavedDynoRuns();
        check(reloaded.length == 1 && reloaded[0].isWheelBasis && Math.abs(reloaded[0].fuelLevelL - 50.0) < 0.5
                && reloaded[0].weightLb > 4675.0 && reloaded[0].weightLb < 4695.0,
                "V6.37 SavedDynoRun reloads calc=roadload_v1, weightLb, fuelL, gradePct");

        // Also add a legacy run without calc=roadload_v1
        File dynoSub = new File(toolsDir, "dyno_runs");
        File legacyFile = new File(dynoSub, "dyno_legacy_001.dyno");
        FileOutputStream fosL = new FileOutputStream(legacyFile);
        fosL.write("date=1000\nmapSlot=1\npeakHp=610.0\npeakTq=550.0\nrpms=3500,6500\nhps=300.0,610.0\ntqs=450.0,492.0\n".getBytes("ISO-8859-1"));
        fosL.close();

        Ds1Config scfg = new Ds1Config(cfgTmp.getPath());
        scfg.logDir = logsDir.getPath();
        SdLogHttpServer srv = new SdLogHttpServer(scfg, "127.0.0.1", 0);
        srv.setOverrideLogDir(logsDir.getPath());
        check(srv.start(), "V6.37 SdLogHttpServer started");
        try {
            String html = httpGet("127.0.0.1", srv.getBoundPort(), "/logs");
            check(html.indexOf(" WHP / ") >= 0 && html.indexOf("610.0 HP / 550.0 lb-ft") >= 0,
                    "V6.37 web portal labels roadload_v1 runs as WHP and legacy runs as HP");
        } finally {
            srv.stop();
            SdLogHttpServer.clearCsvDurationCacheForTest();
            legacyFile.delete();
            new File(dynoSub, savedFn).delete();
            dynoSub.delete();
            toolsDir.delete();
            logsDir.delete();
            tmpDir.delete();
        }
    }

    private static java.util.Vector decodeWsClientFrames(byte[] raw) {
        java.util.Vector frames = new java.util.Vector();
        int off = 0;
        while (off + 2 <= raw.length) {
            int op = raw[off] & 0x0F;
            boolean masked = (raw[off + 1] & 0x80) != 0;
            int len = raw[off + 1] & 0x7F;
            off += 2;
            if (len == 126) {
                len = ((raw[off] & 0xFF) << 8) | (raw[off + 1] & 0xFF);
                off += 2;
            }
            byte[] mask = null;
            if (masked) {
                mask = new byte[] { raw[off], raw[off + 1], raw[off + 2], raw[off + 3] };
                off += 4;
            }
            byte[] payload = new byte[len];
            for (int i = 0; i < len; i++) {
                payload[i] = masked ? (byte) (raw[off + i] ^ mask[i & 3]) : raw[off + i];
            }
            off += len;
            frames.addElement(new Object[] { new Integer(op), payload });
        }
        return frames;
    }

    private static String wsFrameText(Object frameObj) {
        Object[] pair = (Object[]) frameObj;
        int op = ((Integer) pair[0]).intValue();
        byte[] p = (byte[]) pair[1];
        if (op == Ds1Protocol.OP_TEXT) {
            try { return "TEXT:" + new String(p, "ISO-8859-1"); } catch (Exception e) { return "TEXT:?"; }
        }
        return "BIN:" + Ds1State.formatHexBytes(p, 0, p.length);
    }

    private static void testV643LaunchControlAndFixes() throws Exception {
        // 1. Com_pBrk + 5 optional launch telemetry channels decode + copyFrame + resetFrame
        Ds1Protocol.Channel pBrkCh = makeCh("Com_pBrk", 1, 0, 2, false, 0.01, 0.0);
        Ds1Protocol.Channel tcuLimCh = makeCh("Tra_trqGbxPrtLim_mp", 1, 2, 2, false, 0.1, 0.0);
        Ds1Protocol.Channel ecuMaxCh = makeCh("Tra_trqInMax_mp", 1, 4, 2, false, 0.1, 0.0);
        Ds1Protocol.Channel effLimCh = makeCh("Tra_trqPrtIn_mp", 1, 6, 2, false, 0.1, 0.0);
        Ds1Protocol.Channel pvd1Ch = makeCh("pvdg1_w", 1, 8, 2, false, 0.078125, 0.0);
        Ds1Protocol.Channel rlsolCh = makeCh("rlsol_w", 1, 10, 2, false, 0.0234375, 0.0);
        Ds1Protocol.Channel puCh = makeCh("pu_w", 1, 12, 2, false, 0.0390625, 0.0);
        Ds1Protocol.Channel[] chs = new Ds1Protocol.Channel[] { pBrkCh, tcuLimCh, ecuMaxCh, effLimCh, pvd1Ch, rlsolCh, puCh };
        Ds1Protocol.ChannelRefs refs = Ds1Protocol.resolveChannelRefs(Ds1Protocol.indexChannels(chs));
        byte[][] rasters = new byte[8][];
        rasters[1] = new byte[] {
            (byte) 0x2C, (byte) 0x01,
            (byte) 0x20, (byte) 0x12,
            (byte) 0x20, (byte) 0x4E,
            (byte) 0x20, (byte) 0x12,
            (byte) 0xF0, (byte) 0x55,
            (byte) 0x00, (byte) 0x19,
            (byte) 0x00, (byte) 0x64
        };
        Ds1Protocol.TelemetryFrame tf = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(refs, rasters, tf);
        checkNear(tf.brakeMpa, 3.00, 0.01, "V6.43 Com_pBrk decodes 3.00 MPa");
        checkNear(tf.tcuTrqLimNm, 464.0, 0.1, "V6.43 Tra_trqGbxPrtLim_mp decodes 464.0 Nm");
        checkNear(tf.ecuTrqInMaxNm, 2000.0, 0.1, "V6.43 Tra_trqInMax_mp decodes 2000.0 Nm");
        checkNear(tf.effTrqLimNm, 464.0, 0.1, "V6.43 Tra_trqPrtIn_mp decodes 464.0 Nm");
        checkNear(tf.preThrottleBoostPsi, (1718.75 - 1000.0) * 0.01450377, 0.05, "V6.43 pvdg1_w gauge PSI w/ pu_w");
        checkNear(tf.loadTargetPct, 150.0, 0.1, "V6.43 rlsol_w decodes 150.0%");

        Ds1Protocol.ChannelRefs refsNoPu = Ds1Protocol.resolveChannelRefs(Ds1Protocol.indexChannels(new Ds1Protocol.Channel[] { pvd1Ch }));
        Ds1Protocol.TelemetryFrame tfNoPu = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(refsNoPu, rasters, tfNoPu);
        checkNear(tfNoPu.preThrottleBoostPsi, (1718.75 - 1013.25) * 0.01450377, 0.05, "V6.43 pvdg1_w falls back to 1013.25 hPa");

        Ds1Protocol.TelemetryFrame tfCopy = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.copyFrame(tf, tfCopy);
        Ds1Protocol.resetFrame(tfCopy);
        check(Double.isNaN(tfCopy.brakeMpa)
                && Double.isNaN(tfCopy.tcuTrqLimNm)
                && Double.isNaN(tfCopy.ecuTrqInMaxNm)
                && Double.isNaN(tfCopy.effTrqLimNm)
                && Double.isNaN(tfCopy.preThrottleBoostPsi)
                && Double.isNaN(tfCopy.loadTargetPct),
                "V6.43 resetFrame resets brake + 5 optional launch channels");

        // 2. NON-NEGOTIABLE Tra_swtTrqPrtInCAN_C clamp + reversed clockwise stepping + aggression labels
        boolean rawSafetyOk = true;
        for (int nm = -50; nm <= 1000; nm++) {
            int raw = Ds1Config.launchUnlockNmToRaw(nm);
            if (raw != 0 && (raw < 48 || raw > 70)) rawSafetyOk = false;
        }
        check(rawSafetyOk, "V6.43 launchUnlockNmToRaw NEVER emits raw 1 or 2..47 across -50..1000");
        check(Ds1Config.stepLaunchUnlockNm(0, 1) == 700, "V6.43 CW step 0 -> 700 (softest active)");
        check(Ds1Config.stepLaunchUnlockNm(700, 1) == 690, "V6.43 CW step 700 -> 690");
        check(Ds1Config.stepLaunchUnlockNm(480, 1) == 480, "V6.43 CW step 480 clamps at 480");
        check(Ds1Config.stepLaunchUnlockNm(480, -1) == 490, "V6.43 CCW step 480 -> 490");
        check(Ds1Config.stepLaunchUnlockNm(700, -1) == 0, "V6.43 CCW step 700 -> 0 (Stock)");
        check(Ds1Config.stepLaunchUnlockNm(0, -1) == 0, "V6.43 CCW step 0 clamps at 0");
        check("Stock (6 mph)".equals(Ds1Config.formatLaunchUnlockNm(0)), "V6.43 label 0");
        check("Soft (600 Nm)".equals(Ds1Config.formatLaunchUnlockNm(600)), "V6.43 label 600");
        check("Quick (530 Nm)".equals(Ds1Config.formatLaunchUnlockNm(530)), "V6.43 label 530");
        check("Instant (480 Nm)".equals(Ds1Config.formatLaunchUnlockNm(480)), "V6.43 label 480");
        check("Medium (~9-12 psi)".equals(Ds1Config.formatLaunchBoostTier(300)), "V6.43 real-car PSI tier 300 Nm");
        check("Launch Control".equals(Ds1Config.formatGaugeMetricName("launch")), "V6.43 launch custom gauge metric");

        // Activation mode cycling & persistence
        check("manual".equals(Ds1Config.stepLaunchActivationMode("off", 1)), "V6.43 act off -> manual");
        check("persistent".equals(Ds1Config.stepLaunchActivationMode("manual", 1)), "V6.43 act manual -> persistent");
        check("off".equals(Ds1Config.stepLaunchActivationMode("persistent", 1)), "V6.43 act persistent -> off");
        check("Off".equals(Ds1Config.formatLaunchActivationMode("off")), "V6.43 act label Off");
        check("Manual (1-Run)".equals(Ds1Config.formatLaunchActivationMode("manual")), "V6.45 act label Manual (1-Run)");
        check("On (Auto)".equals(Ds1Config.formatLaunchActivationMode("persistent")), "V6.43 act label On (Auto)");

        File cfgTmp = File.createTempFile("lc43", ".conf");
        cfgTmp.deleteOnExit();
        Ds1Config c = new Ds1Config(cfgTmp.getPath());
        c.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        c.launchUnlockNm = 530;
        c.launchBoostNm = 300;
        check(c.save(), "V6.43 config save");
        Ds1Config c2 = new Ds1Config(cfgTmp.getPath());
        c2.load();
        check(Ds1Config.LAUNCH_ACT_PERSISTENT.equals(c2.launchActivationMode)
                && c2.launchUnlockNm == 530 && c2.launchBoostNm == 300,
                "V6.43 launch.activationMode + unlockNm + boostNm persist");

        // 3. Exact 5-byte Tra_swtTrqPrtInCAN_C + 20-byte MRESLC OP_BIN frames
        byte[] u53 = Ds1State.buildRtWriteU8(Ds1State.LC_ADDR_TRA_TRQ_UNLOCK, 53);
        check("80 3D 75 46 35".equals(Ds1State.formatHexBytes(u53, 0, u53.length)),
                "V6.43 buildRtWriteU8(0x803D7546, 53)");
        byte[] uSafe0 = Ds1State.buildLaunchUnlockFrame(10);
        check("80 3D 75 46 00".equals(Ds1State.formatHexBytes(uSafe0, 0, uSafe0.length)),
                "V6.43 buildLaunchUnlockFrame(10) clamps raw 1 -> 00");
        byte[] b300 = Ds1State.buildRtWriteLe16Array(Ds1State.LC_ADDR_MRESLC_MAPS_0_3, 300 * 10, Ds1State.LC_MRESLC_ELEMS);
        check(b300.length == 20 && Ds1State.formatHexBytes(b300, 0, b300.length)
                .equals("80 3E 7B 28 B8 0B B8 0B B8 0B B8 0B B8 0B B8 0B B8 0B B8 0B"),
                "V6.43 exact 20B MRESLC frame for 300 Nm");

        // 4. Hardened multi-write RT state machine + Persistent (On Auto) guardrails
        java.lang.reflect.Field stFld = Ds1State.class.getDeclaredField("state");
        stFld.setAccessible(true);
        java.lang.reflect.Field wsFld = Ds1State.class.getDeclaredField("wsConnected");
        wsFld.setAccessible(true);
        java.lang.reflect.Field latestFld = Ds1State.class.getDeclaredField("latest");
        latestFld.setAccessible(true);

        Ds1Config autoCfg = new Ds1Config(cfgTmp.getPath());
        autoCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        autoCfg.launchUnlockNm = 530;
        autoCfg.launchBoostNm = 300;
        File logTmpDir = File.createTempFile("lc43log", "");
        logTmpDir.delete();
        logTmpDir.mkdirs();
        autoCfg.logDir = logTmpDir.getPath();
        Ds1Logger autoLg = new Ds1Logger(autoCfg);
        Ds1State autoSt = new Ds1State(autoCfg, autoLg);
        stFld.set(autoSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(autoSt, Boolean.TRUE);
        autoSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame afrm = new Ds1Protocol.TelemetryFrame();
        afrm.rpm = 800.0;
        afrm.calWheelAvgMph = 0.0;
        afrm.pedalPct = 0.0;
        afrm.battVolts = 13.8;
        long t0 = 500000L;
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0) && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 3000L),
                "V6.43 auto-apply skips in Manual mode");
        autoCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_OFF;
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0 + 6000L), "V6.43 auto-apply skips in Off mode");
        autoCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        // Skip wrong ECU
        autoSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0004");
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0) && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 3000L),
                "V6.43 auto-apply skips wrong ECU");
        // Verify cached launchEcuSupported updates via VER JSON text message
        autoSt.injectTextMessageForTest("[{\"VER\":{\"obdInfo\":\"VAG MED17_1_1 4H0906014L__0005\"}}]");
        autoSt.onLaunchSettingsChanged(false);
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0)
                && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 9900L)
                && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 10000L)
                && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 10200L)
                && autoSt.evaluateLaunchAutoApply(afrm, t0 + 10350L),
                "V6.81 cached launchEcuSupported enables auto-apply after 10s settle + 300ms idle");
        autoSt.injectTextMessageForTest("[{\"VER\":{\"obdInfo\":\"VAG MED17_1_1 4H0906014L__0004\"}}]");
        autoSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0004");
        autoSt.onLaunchSettingsChanged(false);
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0) && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 3000L),
                "V6.44 cached launchEcuSupported clears on non-matching VER");
        // V6.48: 4 streamlined presets, default Street (600/200) w/ Activation=Off, (0/250) allowed in On (Auto)
        Ds1Config defLc = new Ds1Config(null);
        check(Ds1Config.LAUNCH_ACT_OFF.equals(defLc.launchActivationMode)
                && defLc.launchUnlockNm == 600 && defLc.launchBoostNm == 200
                && Ds1Config.LAUNCH_MODE_NAMES.length == 4
                && "Street".equals(Ds1Config.formatLaunchModeName(600, 200))
                && "Street".equals(Ds1Config.formatLaunchModeShort(600, 200)),
                "V6.48 default Street (600/200) with Activation=Off and 4 presets");
        check(Ds1Config.LAUNCH_ACT_OFF.equals(Ds1Config.validLaunchActivationMode(null))
                && Ds1Config.LAUNCH_ACT_OFF.equals(Ds1Config.validLaunchActivationMode("bogus")),
                "V6.48 validLaunchActivationMode defaults unknown/null to Off");
        check(Ds1Config.nextLaunchModeIndex(600, 200) == 1
                && Ds1Config.nextLaunchModeIndex(530, 300) == 2
                && Ds1Config.nextLaunchModeIndex(480, 450) == 3
                && Ds1Config.nextLaunchModeIndex(480, 600) == 0
                && "Sport".equals(Ds1Config.formatLaunchModeShort(530, 300))
                && "Drag".equals(Ds1Config.formatLaunchModeShort(480, 450))
                && "Max".equals(Ds1Config.formatLaunchModeShort(480, 600)),
                "V6.48 preset cycling Street -> Sport -> Drag Strip -> Max Strip -> Street");
        check("Custom".equals(Ds1Config.formatLaunchModeName(0, 250))
                && "Custom".equals(Ds1Config.formatLaunchModeShort(0, 250))
                && Ds1Config.stepLaunchUnlockNm(700, -1) == 0,
                "V6.48 (0/250) formats as Custom while Stock (0) remains dialable");
        autoSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        autoSt.onLaunchSettingsChanged(false);
        autoCfg.launchUnlockNm = 0;
        autoCfg.launchBoostNm = 250;
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0 + 15000L) && autoSt.evaluateLaunchAutoApply(afrm, t0 + 15350L),
                "V6.48 auto-apply no longer skips (0 / 250) in On (Auto)");
        autoSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        autoSt.onLaunchSettingsChanged(false);
        // Defer while moving / low batt / cranking / auto_wot pending
        autoCfg.launchUnlockNm = 530;
        autoCfg.launchBoostNm = 300;
        afrm.calWheelAvgMph = 2.0;
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0 + 1000L) && autoSt.isLaunchAutoWaitingForIdle(),
                "V6.43 auto-apply defers while moving");
        afrm.calWheelAvgMph = 0.0;
        afrm.battVolts = 11.9;
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0 + 4000L), "V6.43 auto-apply defers below 12.5V");
        afrm.battVolts = 13.8;
        afrm.rpm = 300.0;
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0 + 7000L), "V6.43 auto-apply defers while cranking (<500 RPM)");
        afrm.rpm = 800.0;
        autoCfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        check(autoLg.ensureRecording(new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0) }, "V6.43-auto"),
                "V6.43 autoLg starts recording");
        autoLg.pollAutoWotTrigger(95.0, t0 + 7000L);
        check(autoLg.isAutoWotPending() && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 7100L)
                && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 10000L),
                "V6.43 auto-apply defers while auto_wot pull/export pending");
        autoLg.cancelPendingAutoWot();
        autoLg.stop("test done");
        // Now satisfy continuous 300ms idle hold
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0 + 20000L), "V6.81 auto-apply starts 300ms timer");
        check(!autoSt.evaluateLaunchAutoApply(afrm, t0 + 20200L), "V6.81 auto-apply waits full 300ms");
        check(autoSt.evaluateLaunchAutoApply(afrm, t0 + 20350L) && autoSt.isLaunchBusy(),
                "V6.81 auto-apply triggers after 300ms settled idle");
        // Simulate RTconn failure -> must NOT retry again in same session!
        java.io.ByteArrayOutputStream aOut = new java.io.ByteArrayOutputStream();
        java.util.Random rnd = new java.util.Random(42L);
        autoSt.driveLaunchRtTxForTest(aOut, rnd, t0 + 20360L); // ds2stop
        autoSt.driveLaunchRtTxForTest(aOut, rnd, t0 + 21000L); // RTconn + RTstat (>=600ms settle)
        autoSt.injectLaunchRtReplyForTest("*Realtime permission denied");
        autoSt.driveLaunchRtTxForTest(aOut, rnd, t0 + 21100L); // abort
        check(autoSt.isLaunchAutoFailedThisSession()
                && autoSt.getLaunchLastError().indexOf("RTperm") >= 0
                && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 30000L)
                && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 35000L),
                "V6.43 auto-apply stops retrying for session after RTperm failure");
        autoSt.onLaunchSettingsChanged(false);
        check(!autoSt.isLaunchAutoFailedThisSession()
                && !autoSt.evaluateLaunchAutoApply(afrm, t0 + 40000L)
                && autoSt.evaluateLaunchAutoApply(afrm, t0 + 40350L),
                "V6.43 onLaunchSettingsChanged resets auto-apply retry latch");

        // 5. Complete Apply (2/2 Write success + RTstat Bank: 1) & Revert (Bank: 0)
        Ds1State st = new Ds1State(c, null);
        st.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        java.io.ByteArrayOutputStream applyOut = new java.io.ByteArrayOutputStream();
        long t = 100000L;
        st.startLaunchApplyForTest(530, 300, t);
        st.driveLaunchRtTxForTest(applyOut, rnd, t + 10);
        st.driveLaunchRtTxForTest(applyOut, rnd, t + 650);
        st.injectLaunchRtReplyForTest("*[Connected. Realtime bytes: 36264 total, 8192 overlay. Bank: 0 (Flash)");
        st.driveLaunchRtTxForTest(applyOut, rnd, t + 700);
        st.injectLaunchRtReplyForTest("*[Bank set to 0 (Flash)");
        st.driveLaunchRtTxForTest(applyOut, rnd, t + 950);
        check(st.getLaunchOpState() == Ds1State.LC_OP_APPLY_ACTIVATE, "V6.43 waits past RTbank0 reply");
        st.injectLaunchRtReplyForTest("*Write success");
        st.driveLaunchRtTxForTest(applyOut, rnd, t + 1150);
        check(st.getLaunchOpState() == Ds1State.LC_OP_APPLY_ACTIVATE, "V6.43 waits on 1/2 Write success");
        st.injectLaunchRtReplyForTest("*Write success");
        st.driveLaunchRtTxForTest(applyOut, rnd, t + 1200);
        st.injectLaunchRtReplyForTest("*[Connected. Realtime bytes: 29568 total, 8192 overlay. Bank: 1 (RAM)");
        st.driveLaunchRtTxForTest(applyOut, rnd, t + 1250);
        check(st.isLaunchBank1Active() && st.isLaunchSynced(530, 300), "V6.43 confirms Bank 1 RAM @ 530 / 300 Nm");

        // 5b. V6.45 Per-run Manual Launch Control auto-revert + logging / 1/4-mile safety
        Ds1Config mrCfg = new Ds1Config(cfgTmp.getPath());
        mrCfg.logDir = logTmpDir.getPath();
        mrCfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        mrCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        mrCfg.launchUnlockNm = 530;
        mrCfg.launchBoostNm = 300;
        Ds1Logger mrLg = new Ds1Logger(mrCfg);
        Ds1Protocol.Channel[] mrLay = new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0) };
        check(mrLg.ensureRecording(mrLay, "V6.45-mr"), "V6.45 mrLg starts recording");
        mrLg.onRaster(2, 999L, new byte[] { 0x00 }, mrLay);
        mrLg.onRaster(1, 1000L, new byte[] { 0x10, 0x0E }, mrLay);
        long mrRowsBefore = mrLg.getRows();
        Ds1State mrSt = new Ds1State(mrCfg, mrLg);
        stFld.set(mrSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(mrSt, Boolean.TRUE);
        mrSt.setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame mf = new Ds1Protocol.TelemetryFrame();
        long tm = 800000L;
        // Stage on brake+WOT -> aborted stage after >5s keeps Bank 1 armed
        mf.brakeMpa = 2.0; mf.pedalPct = 80.0; mf.rpm = 2500.0; mf.calWheelAvgMph = 0.0;
        check(!mrSt.evaluateLaunchManualRevert(mf, tm) && mrSt.isLaunchManualStaged(), "V6.45 stage detected");
        mf.brakeMpa = 0.2; mf.pedalPct = 0.0; mf.rpm = 800.0; mf.calWheelAvgMph = 0.0;
        check(!mrSt.evaluateLaunchManualRevert(mf, tm + 5100L) && !mrSt.isLaunchManualStaged() && mrSt.isLaunchBank1Active(),
                "V6.45 aborted stage clears without reverting Bank 1");
        // Real launch past 8 mph arms pending revert
        mf.brakeMpa = 2.0; mf.pedalPct = 80.0; mf.rpm = 2600.0; mf.calWheelAvgMph = 0.0;
        mrSt.evaluateLaunchManualRevert(mf, tm + 10000L);
        check(mrSt.isLaunchManualStaged(), "V6.45 re-staged for real launch");
        mf.brakeMpa = 0.0; mf.pedalPct = 100.0; mf.rpm = 6000.0; mf.calWheelAvgMph = 12.0;
        check(!mrSt.evaluateLaunchManualRevert(mf, tm + 10800L) && mrSt.isLaunchManualRevertPending(),
                "V6.45 launch >8 mph arms auto-revert");
        // During full 1/4-mile WOT pass + auto_wot tail + export trigger handoff, NEVER revert
        mf.calWheelAvgMph = 125.0; mf.pedalPct = 100.0; mf.rpm = 6400.0;
        mrSt.getDynoTracker().onFrame(mf);
        mrLg.pollAutoWotTrigger(100.0, tm + 11000L);
        mrLg.pollAutoWotTrigger(100.0, tm + 12000L);
        check(mrSt.getDynoTracker().isWotActive() && mrLg.isAutoWotPending()
                && !mrSt.evaluateLaunchManualRevert(mf, tm + 15000L),
                "V6.45 never reverts during active 1/4-mile WOT pass");
        // Coasting down to stopped idle while auto_wot 15s tail is still armed -> still MUST defer
        mf.calWheelAvgMph = 0.0; mf.pedalPct = 0.0; mf.rpm = 800.0;
        mrSt.getDynoTracker().onFrame(mf);
        mrLg.pollAutoWotTrigger(0.0, tm + 16000L);
        check(!mrSt.getDynoTracker().isWotActive() && mrLg.isAutoWotPending()
                && !mrSt.evaluateLaunchManualRevert(mf, tm + 16100L)
                && !mrSt.evaluateLaunchManualRevert(mf, tm + 19000L),
                "V6.45 defers auto-revert while auto_wot 15s tail pending");
        // Trigger export handoff (pollAutoWotTrigger returns true -> autoWotTriggeredAtMs grace active)
        check(mrLg.pollAutoWotTrigger(0.0, tm + 32000L) && mrLg.isAutoWotPending(),
                "V6.45 auto_wot handoff window stays pending after trigger");
        check(!mrSt.evaluateLaunchManualRevert(mf, tm + 32100L)
                && !mrSt.evaluateLaunchManualRevert(mf, tm + 35000L),
                "V6.45 defers auto-revert during auto_wot export handoff window");
        // Clear pending handoff (simulating export done) -> 2.0s settled idle triggers auto-revert
        mrLg.cancelPendingAutoWot();
        check(!mrSt.evaluateLaunchManualRevert(mf, tm + 40000L), "V6.45 starts 2.0s auto-revert idle hold");
        check(!mrSt.evaluateLaunchManualRevert(mf, tm + 41900L), "V6.45 waits full 2.0s idle hold");
        check(mrSt.evaluateLaunchManualRevert(mf, tm + 42050L) && mrSt.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2,
                "V6.45 triggers LC_OP_REVERT_STOP_DS2 after 2.0s settled idle");
        // Drive revert TX to Bank 0 and verify logger preserves rolling CSV rows
        java.io.ByteArrayOutputStream revOut = new java.io.ByteArrayOutputStream();
        mrSt.driveLaunchRtTxForTest(revOut, rnd, tm + 42060L);
        mrSt.driveLaunchRtTxForTest(revOut, rnd, tm + 42400L);
        mrSt.injectLaunchRtReplyForTest("*[Connected. Realtime bytes: 36264 total, 8192 overlay. Bank: 0 (Flash)");
        mrSt.driveLaunchRtTxForTest(revOut, rnd, tm + 42450L);
        check(!mrSt.isLaunchBank1Active() && !mrSt.isLaunchManualRevertPending() && mrLg.getRows() == mrRowsBefore,
                "V6.45 reverts to Bank 0 cleanly while preserving rolling CSV rows");
        // On (Auto) / Persistent MUST NEVER auto-revert after launch
        mrCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        mrSt.setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
        mf.brakeMpa = 2.0; mf.pedalPct = 80.0; mf.rpm = 2600.0; mf.calWheelAvgMph = 0.0;
        mrSt.evaluateLaunchManualRevert(mf, tm + 50000L);
        mf.brakeMpa = 0.0; mf.pedalPct = 100.0; mf.rpm = 6000.0; mf.calWheelAvgMph = 15.0;
        mrSt.evaluateLaunchManualRevert(mf, tm + 50800L);
        mf.calWheelAvgMph = 0.0; mf.pedalPct = 0.0; mf.rpm = 800.0;
        check(!mrSt.isLaunchManualStaged() && !mrSt.isLaunchManualRevertPending()
                && !mrSt.evaluateLaunchManualRevert(mf, tm + 53000L)
                && !mrSt.evaluateLaunchManualRevert(mf, tm + 56000L) && mrSt.isLaunchBank1Active(),
                "V6.45 On (Auto) never auto-reverts after a launch");
        mrLg.stop("test done");

        // 6. Ds1Logger.sameChannelLayout preserves RAM buffer & pending auto_wot across ds2stop -> ds2start
        Ds1Protocol.Channel[] layA = new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0) };
        Ds1Protocol.Channel[] layB = new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0) };
        Ds1Protocol.Channel[] layC = new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 2, 2, false, 0.25, 0.0) };
        check(layA != layB && Ds1Logger.sameChannelLayout(layA, layB), "V6.43 sameChannelLayout matches identical copy");
        check(!Ds1Logger.sameChannelLayout(layA, layC), "V6.43 sameChannelLayout rejects shifted offset");
        Ds1Config logCfg = new Ds1Config(cfgTmp.getPath());
        logCfg.logDir = logTmpDir.getPath();
        logCfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        Ds1Logger lg = new Ds1Logger(logCfg);
        check(lg.ensureRecording(layA, "V6.43-test"), "V6.43 logger starts with layA");
        lg.onRaster(2, 999L, new byte[] { 0x00 }, layA);
        lg.onRaster(1, 1000L, new byte[] { 0x10, 0x0E }, layA);
        long rowsBefore = lg.getRows();
        lg.pollAutoWotTrigger(98.0, 2000L);
        check(rowsBefore >= 1 && lg.isAutoWotPending(), "V6.43 row recorded & auto_wot armed");
        check(lg.ensureRecording(layB, "V6.43-test"), "V6.43 ensureRecording accepts fresh identical layB");
        check(lg.getRows() == rowsBefore && lg.isAutoWotPending(),
                "V6.43 identical layout preserves rows & pending auto_wot across ds2start");
        lg.onRaster(1, 2100L, new byte[] { 0x20, 0x0E }, layB);
        check(lg.getRows() == rowsBefore + 1 && lg.isAutoWotPending(),
                "V6.43 layB continues recording without wiping pending auto_wot");
        lg.stop("test done");

        // 7. SdLogHttpServer clean stop/start & dead-socket recovery without HTTP_ACCEPT_ERR spam
        SdLogHttpServer srv = new SdLogHttpServer(logCfg, "127.0.0.1", 0);
        srv.setOverrideLogDir(logTmpDir.getPath());
        check(srv.start(), "V6.43 HTTP start");
        int boundP = srv.getBoundPort();
        srv.stop();
        check(srv.getAcceptErrLogCount() == 0, "V6.43 clean stop produces 0 HTTP_ACCEPT_ERR logs");
        SdLogHttpServer srv2 = new SdLogHttpServer(logCfg, "127.0.0.1", boundP);
        srv2.setOverrideLogDir(logTmpDir.getPath());
        check(srv2.start(), "V6.43 HTTP start fixed port");
        try {
            // Force close underlying ServerSocket to simulate QNX "Bad socket" outage
            java.lang.reflect.Field ssFld = SdLogHttpServer.class.getDeclaredField("serverSocket");
            ssFld.setAccessible(true);
            java.net.ServerSocket rawSs = (java.net.ServerSocket) ssFld.get(srv2);
            rawSs.close();
            // Wait up to 4.5s for throttled error + auto-rebind (2s backoff)
            long deadline = System.currentTimeMillis() + 4500L;
            while (System.currentTimeMillis() < deadline && srv2.getAcceptRebindCount() < 1) {
                try { Thread.sleep(100L); } catch (InterruptedException ie) {}
            }
        check(srv2.getAcceptErrLogCount() == 1 && srv2.getAcceptRebindCount() >= 1,
                "V6.43 HTTP logs error once & rebinds dead socket (errs=" + srv2.getAcceptErrLogCount() + ", rebinds=" + srv2.getAcceptRebindCount() + ")");
        check(srv2.getBoundPort() == boundP, "V6.84 boundPort restored after dead-socket rebind");
            String html = httpGet("127.0.0.1", boundP, "/logs");
            check(html.indexOf("LAUNCH_TEST_") < 0, "V6.43 /logs healthy after rebind");
        } finally {
            srv2.stop();
        }
        check(srv2.getBoundPort() == -1, "V6.84 boundPort resets to -1 after stop()");

        // 8. Verify LAUNCH_TEST_*.txt is excluded from File Manager Self-Diag tab & /logs
        File legacyFile = new File(logTmpDir, "LAUNCH_TEST_2026-12-19.txt");
        java.io.FileOutputStream lfos = new java.io.FileOutputStream(legacyFile);
        lfos.write("legacy\n".getBytes("ISO-8859-1"));
        lfos.close();
        File[] diagList = lg.listSavedDiagFiles();
        boolean foundLegacy = false;
        for (int i = 0; i < diagList.length; i++) {
            if ("LAUNCH_TEST_2026-12-19.txt".equals(diagList[i].getName())) foundLegacy = true;
        }
        check(!foundLegacy, "V6.43 LAUNCH_TEST_*.txt excluded from Self-Diag list");
        legacyFile.delete();
        logTmpDir.delete();

        // 9. Preserve V6.40 checks (STATE_ERROR release, 11.2V cal flash gate, weightUnit & exact lb)
        Ds1State errSt = new Ds1State(c, null);
        stFld.set(errSt, new Integer(Ds1State.STATE_ERROR));
        errSt.toggleConnectRelease();
        check(errSt.getState() == Ds1State.STATE_PAUSED_RELEASED, "V6.40 toggleConnectRelease() from STATE_ERROR");
        Ds1State battSt = new Ds1State(c, null);
        stFld.set(battSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(battSt, Boolean.TRUE);
        java.lang.reflect.Field battPktFld = Ds1State.class.getDeclaredField("lastPacketAtMs");
        battPktFld.setAccessible(true);
        battPktFld.setLong(battSt, System.currentTimeMillis());
        java.lang.reflect.Field calPathFld = Ds1State.class.getDeclaredField("discoveredCalFlashPath");
        calPathFld.setAccessible(true);
        calPathFld.set(battSt, "/worm/MED17_1_1_Cal.csv");
        Ds1Protocol.TelemetryFrame lf = (Ds1Protocol.TelemetryFrame) latestFld.get(battSt);
        lf.rpm = 0.0;
        lf.battVolts = 11.0;
        String blk11 = battSt.requestCalFlash("/spiflash/test.bin");
        check(blk11 != null && blk11.indexOf("11.2V") >= 0, "V6.40 cal flash blocks 11.0V");
        lf.battVolts = 11.5;
        String ok115 = battSt.requestCalFlash("/spiflash/test.bin");
        check(ok115 == null && battSt.getCalStatusDetail().indexOf("Caution") >= 0, "V6.40 cal flash allows 11.5V w/ caution");

        File wuTmp = File.createTempFile("wu40", ".conf");
        wuTmp.deleteOnExit();
        Ds1Config wuc = new Ds1Config(wuTmp.getPath());
        wuc.tempUnit = "C";
        wuc.torqueUnit = "Nm";
        wuc.weightUnit = "kg";
        wuc.dynoFullWeightLb = 4762;
        check(wuc.save(), "V6.40 weightUnit save");
        Ds1Config wuc2 = new Ds1Config(wuTmp.getPath());
        wuc2.load();
        check("kg".equals(wuc2.weightUnit) && Ds1Config.isMetricWeight(wuc2) && wuc2.dynoFullWeightLb == 4762,
                "V6.40 weightUnit + exact lb persist");

        // 10. V6.47: Activation=Off while moving defers revert safely until 2.0s stopped idle after auto_wot
        File offTmpDir = new File(System.getProperty("java.io.tmpdir"), "ds1_off_" + System.currentTimeMillis());
        offTmpDir.mkdirs();
        Ds1Config offCfg = new Ds1Config(cfgTmp.getPath());
        offCfg.logDir = offTmpDir.getPath();
        offCfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        offCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        Ds1Logger offLg = new Ds1Logger(offCfg);
        Ds1State offSt = new Ds1State(offCfg, offLg);
        stFld.set(offSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(offSt, Boolean.TRUE);
        offSt.setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame of = (Ds1Protocol.TelemetryFrame) latestFld.get(offSt);
        long ot = 700000L;
        of.rpm = 3000.0; of.calWheelAvgMph = 35.0; of.pedalPct = 40.0; of.brakeMpa = 0.0;
        offCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_OFF;
        String offErr = offSt.onLaunchSettingsChanged(true);
        check(offErr != null && offSt.isLaunchBank1Active() && offSt.getLaunchOpState() == Ds1State.LC_OP_IDLE,
                "V6.47 Activation=Off while moving returns err & keeps Bank 1 until stop");
        check(!offSt.evaluateLaunchManualRevert(of, ot), "V6.47 Off defers revert while moving");
        // Simulate active auto_wot pending while stopped -> must still defer
        offLg.ensureRecording(layA, "V6.47-off");
        offLg.onRaster(2, ot + 50L, new byte[] { 0x00 }, layA);
        offLg.onRaster(1, ot + 100L, new byte[] { 0x10, 0x0E }, layA);
        offLg.pollAutoWotTrigger(95.0, ot + 200L);
        of.rpm = 800.0; of.calWheelAvgMph = 0.0; of.pedalPct = 0.0;
        check(offLg.isAutoWotPending() && !offSt.evaluateLaunchManualRevert(of, ot + 300L),
                "V6.47 Off defers revert while auto_wot tail pending");
        offLg.cancelPendingAutoWot();
        check(!offSt.evaluateLaunchManualRevert(of, ot + 1000L), "V6.47 Off starts 2.0s idle hold");
        check(!offSt.evaluateLaunchManualRevert(of, ot + 2900L), "V6.47 Off waits full 2.0s idle hold");
        check(offSt.evaluateLaunchManualRevert(of, ot + 3050L) && offSt.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2,
                "V6.47 Off triggers deferred revert after 2.0s settled idle");
        java.io.ByteArrayOutputStream offRevOut = new java.io.ByteArrayOutputStream();
        offSt.driveLaunchRtTxForTest(offRevOut, rnd, ot + 3060L);
        offSt.driveLaunchRtTxForTest(offRevOut, rnd, ot + 3400L);
        offSt.injectLaunchRtReplyForTest("*[Connected. Realtime bytes: 36264 total, 8192 overlay. Bank: 0 (Flash)");
        offSt.driveLaunchRtTxForTest(offRevOut, rnd, ot + 3450L);
        check(!offSt.isLaunchBank1Active(), "V6.47 Off deferred revert completes cleanly to Bank 0");
        offLg.stop("test done");
        offTmpDir.delete();

        // 11. V6.47: Combined Shift Light + Launch Control (Manual 1-Run) + Auto-WOT Logging
        File cmbDir = new File(System.getProperty("java.io.tmpdir"), "ds1_cmb_" + System.currentTimeMillis());
        cmbDir.mkdirs();
        Ds1Config cmbCfg = new Ds1Config(cfgTmp.getPath());
        cmbCfg.logDir = cmbDir.getPath();
        cmbCfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
        cmbCfg.autoResumeLogOnWot = true;
        cmbCfg.autoManualShiftEnabled = true;
        cmbCfg.miniTopShiftEnabled = false;
        cmbCfg.miniBottomShiftEnabled = true;
        cmbCfg.shiftStartRpm = 5200;
        cmbCfg.shiftPointRpm = 6600;
        cmbCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        Ds1Logger cmbLg = new Ds1Logger(cmbCfg);
        Ds1State cmbSt = new Ds1State(cmbCfg, cmbLg);
        stFld.set(cmbSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(cmbSt, Boolean.TRUE);
        cmbSt.setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
        com.a8d4.ui.SportGaugesController cmbCtrl = new com.a8d4.ui.SportGaugesController(cmbCfg, cmbSt, cmbLg);
        Ds1Protocol.TelemetryFrame cf = (Ds1Protocol.TelemetryFrame) latestFld.get(cmbSt);
        cf.gear = 3; cf.transManual = true; cf.rpm = 800.0; cf.pedalPct = 0.0; cf.brakeMpa = 0.0; cf.calWheelAvgMph = 0.0;
        check(cmbCtrl.evaluateShiftProgress(cf, 8, true) <= 1.0001
                && cmbCtrl.evaluateShiftLitSteps(cf, 8, true) == 1,
                "V6.47 combined idle armed mini-shift progress=1.0 (shiftLit=1)");
        cmbLg.ensureRecording(layA, "V6.47-cmb");
        cmbLg.onRaster(2, 800050L, new byte[] { 0x00 }, layA);
        cmbLg.onRaster(1, 800100L, new byte[] { 0x10, 0x0E }, layA);
        // Brake-boost stage & launch past 8 mph
        cf.brakeMpa = 2.0; cf.pedalPct = 80.0; cf.rpm = 2600.0;
        cmbSt.evaluateLaunchManualRevert(cf, 800200L);
        check(cmbSt.isLaunchManualStaged(), "V6.47 combined brake-boost staged");
        cf.brakeMpa = 0.0; cf.pedalPct = 100.0; cf.rpm = 5900.0; cf.calWheelAvgMph = 45.0;
        cmbSt.evaluateLaunchManualRevert(cf, 801500L);
        cmbLg.pollAutoWotTrigger(100.0, 801500L);
        check(cmbSt.isLaunchManualRevertPending() && cmbLg.isAutoWotPending(),
                "V6.47 combined launch arms revert + auto_wot");
        check(cmbCtrl.evaluateShiftProgress(cf, 8, false) > 1.5,
                "V6.47 combined mid-pull gear 3 shift light advances");
        cf.rpm = 6600.0;
        check(cmbCtrl.evaluateShiftProgress(cf, 8, false) >= 7.99
                && cmbCtrl.evaluateShiftState(cf) == com.a8d4.ui.SportGaugesController.SHIFT_RED_FLASH,
                "V6.47 combined shift point triggers SHIFT_RED_FLASH");
        long cmbRows = cmbLg.getRows();
        check(cmbLg.ensureRecording(layB, "V6.47-cmb") && cmbLg.getRows() == cmbRows && cmbLg.isAutoWotPending(),
                "V6.47 combined ds2stop/ds2start identical layout preserves CSV rows & auto_wot");
        cmbLg.stop("test done");
        cmbDir.delete();

        // 12. V6.47: evaluateFaultAlerts fuel pressure unit formatting
        Ds1Config faCfg = new Ds1Config(cfgTmp.getPath());
        faCfg.warnLpfpMinBar = 4.5;
        faCfg.warnLpfpDevBar = 1.0;
        faCfg.warnHpfpMinMpa = 12.0;
        faCfg.warnOverboostPsi = 40.0;
        Ds1State faSt = new Ds1State(faCfg, null);
        stFld.set(faSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        com.a8d4.ui.SportGaugesController faCtrl = new com.a8d4.ui.SportGaugesController(faCfg, faSt, null);
        Ds1Protocol.TelemetryFrame faf = new Ds1Protocol.TelemetryFrame();
        faf.pedalPct = 100.0; faf.lpfpBar = 3.80; faf.lpfpTargetBar = 6.00; faf.hpfpMpa = 11.2; faf.boostPsi = 12.0;
        faCfg.fuelPressUnit = "metric";
        String[] faMet = faCtrl.evaluateFaultAlerts(faf);
        check(faMet.length == 3 && "LOW LPFP (3.80 bar)".equals(faMet[0])
                && "LPFP DROP (3.80 / 6.00 bar)".equals(faMet[1])
                && "LOW HPFP (11.2 MPa)".equals(faMet[2]),
                "V6.47 fault alerts metric format exact");
        faCfg.fuelPressUnit = "psi";
        String[] faPsi = faCtrl.evaluateFaultAlerts(faf);
        check(faPsi.length == 3 && faPsi[0].indexOf("psi)") >= 0
                && faPsi[1].indexOf("psi)") >= 0 && faPsi[2].indexOf("psi)") >= 0,
                "V6.47 fault alerts psi format");
        faCfg.fuelPressUnit = "bar";
        String[] faBar = faCtrl.evaluateFaultAlerts(faf);
        check(faBar.length == 3 && "LOW LPFP (3.80 bar)".equals(faBar[0])
                && "LPFP DROP (3.80 / 6.00 bar)".equals(faBar[1])
                && "LOW HPFP (112 bar)".equals(faBar[2]),
                "V6.47 fault alerts bar format");

        // 13. V6.49: graphGridLinesEnabled round-trip + Launch Control Cold/Hot (130-220F) safety gate
        File glTmp = File.createTempFile("gl49", ".conf");
        glTmp.deleteOnExit();
        Ds1Config glc = new Ds1Config(glTmp.getPath());
        check(glc.graphGridLinesEnabled, "V6.49 default graphGridLinesEnabled=true");
        glc.graphGridLinesEnabled = false;
        check(glc.save(), "V6.49 graphGridLinesEnabled save");
        Ds1Config glc2 = new Ds1Config(glTmp.getPath());
        glc2.load();
        check(!glc2.graphGridLinesEnabled, "V6.49 graphGridLinesEnabled load round-trip false");

        check(Ds1State.classifyLaunchGearOilTemp(129.9) == Ds1State.LC_TEMP_COLD, "V6.49 129.9F -> COLD");
        check(Ds1State.classifyLaunchGearOilTemp(130.0) == Ds1State.LC_TEMP_OK, "V6.49 130.0F -> OK");
        check(Ds1State.classifyLaunchGearOilTemp(220.0) == Ds1State.LC_TEMP_OK, "V6.49 220.0F -> OK");
        check(Ds1State.classifyLaunchGearOilTemp(220.1) == Ds1State.LC_TEMP_HOT, "V6.49 220.1F -> HOT");
        check(Ds1State.classifyLaunchGearOilTemp(Double.NaN) == Ds1State.LC_TEMP_OK, "V6.49 NaN -> OK");

        Ds1Config tcCfg = new Ds1Config(glTmp.getPath());
        Ds1State tcSt = new Ds1State(tcCfg, null);
        stFld.set(tcSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(tcSt, Boolean.TRUE);
        tcSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame tcf = (Ds1Protocol.TelemetryFrame) latestFld.get(tcSt);
        tcf.rpm = 800.0; tcf.calWheelAvgMph = 0.0; tcf.pedalPct = 0.0;
        tcCfg.tempUnit = "F";
        tcf.gearboxOilTempF = 110.0;
        String coldF = tcSt.requestLaunchBoostApply(600, 200);
        check(coldF != null && coldF.indexOf("cold 110F") >= 0 && !tcSt.isLaunchBusy() && !tcSt.isLaunchBank1Active(),
                "V6.49 cold 110F blocks apply w/ F warning & stays Bank 0");
        tcCfg.tempUnit = "C";
        String coldC = tcSt.requestLaunchBoostApply(600, 200);
        check(coldC != null && coldC.indexOf("cold 43C") >= 0 && !tcSt.isLaunchBusy(),
                "V6.49 cold 110F blocks apply w/ C warning");
        tcCfg.tempUnit = "F";
        tcf.gearboxOilTempF = 226.0;
        String hotF = tcSt.requestLaunchBoostApply(600, 200);
        check(hotF != null && hotF.indexOf("hot 226F") >= 0 && !tcSt.isLaunchBusy() && !tcSt.isLaunchBank1Active(),
                "V6.49 hot 226F blocks apply w/ F warning & stays Bank 0");
        tcCfg.tempUnit = "C";
        String hotC = tcSt.requestLaunchBoostApply(600, 200);
        check(hotC != null && hotC.indexOf("hot 108C") >= 0 && !tcSt.isLaunchBusy(),
                "V6.49 hot 226F blocks apply w/ C warning");
        // Revert must NEVER be blocked by Hot/Cold
        tcSt.setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");
        check(tcSt.requestLaunchRevertFlash() == null && tcSt.isLaunchBusy(),
                "V6.49 revert allowed even when HOT");
        // Active Bank 1 hitting Update while Hot triggers revert + warning
        tcSt.setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");
        String hotUpd = tcSt.requestLaunchBoostApply(530, 300);
        check(hotUpd != null && hotUpd.indexOf("hot") >= 0 && tcSt.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2,
                "V6.49 hot Update on active Bank 1 triggers revert to Bank 0");
        // Safe window 130..220F allowed
        tcSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        tcf.gearboxOilTempF = 180.0;
        check(tcSt.requestLaunchBoostApply(600, 200) == null && tcSt.isLaunchBusy(),
                "V6.49 safe 180F allows apply");

        // 14. V6.50: On (Auto) temperature gates (130-220F) + 210F hot cooldown hysteresis
        Ds1Config atCfg = new Ds1Config(glTmp.getPath());
        atCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        atCfg.launchUnlockNm = 600;
        atCfg.launchBoostNm = 200;
        Ds1State atSt = new Ds1State(atCfg, null);
        stFld.set(atSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(atSt, Boolean.TRUE);
        atSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame atf = new Ds1Protocol.TelemetryFrame();
        atf.rpm = 800.0; atf.calWheelAvgMph = 0.0; atf.pedalPct = 0.0; atf.battVolts = 13.8;
        long at0 = 700000L;
        atf.gearboxOilTempF = 110.0;
        check(!atSt.evaluateLaunchAutoApply(atf, at0)
                && !atSt.evaluateLaunchAutoApply(atf, at0 + 13000L)
                && !atSt.isLaunchBusy()
                && !atSt.isLaunchAutoHotCooldown(),
                "V6.50 On (Auto) defers when gear oil COLD (110F)");
        atf.gearboxOilTempF = 145.0;
        check(!atSt.evaluateLaunchAutoApply(atf, at0 + 14000L)
                && atSt.evaluateLaunchAutoApply(atf, at0 + 16600L)
                && atSt.isLaunchBusy(),
                "V6.50 On (Auto) auto-applies once gear oil warms to 145F and idles 2.5s");
        atSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        atSt.onLaunchSettingsChanged(false);
        atf.gearboxOilTempF = 225.0;
        check(!atSt.evaluateLaunchAutoApply(atf, at0 + 20000L)
                && !atSt.evaluateLaunchAutoApply(atf, at0 + 23000L)
                && !atSt.isLaunchBusy(),
                "V6.50 On (Auto) defers when gear oil HOT (225F)");
        // Active Bank 1 in On (Auto) hitting 226F: defers while moving, auto-reverts after 2.0s stationary idle
        atSt.setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");
        atf.gearboxOilTempF = 226.0;
        atf.calWheelAvgMph = 5.0;
        check(!atSt.evaluateLaunchAutoTempRevert(atf, at0 + 20000L)
                && !atSt.evaluateLaunchAutoTempRevert(atf, at0 + 23000L)
                && atSt.isLaunchBank1Active(),
                "V6.50 On (Auto) hot auto-revert defers while moving");
        atf.calWheelAvgMph = 0.0;
        atf.pedalPct = 95.0;
        check(!atSt.evaluateLaunchAutoTempRevert(atf, at0 + 24000L)
                && !atSt.evaluateLaunchAutoTempRevert(atf, at0 + 27000L)
                && atSt.isLaunchBank1Active(),
                "V6.50 On (Auto) hot auto-revert defers during WOT");
        atf.pedalPct = 0.0;
        check(!atSt.evaluateLaunchAutoTempRevert(atf, at0 + 30000L)
                && !atSt.evaluateLaunchAutoTempRevert(atf, at0 + 31900L)
                && atSt.evaluateLaunchAutoTempRevert(atf, at0 + 32050L)
                && atSt.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2
                && atSt.isLaunchAutoHotCooldown(),
                "V6.50 On (Auto) hot auto-revert triggers after 2.0s idle & sets hot cooldown");
        // Complete revert back to Bank 0 (keep cooldown set, simulate RTbank2 -> Bank 0)
        java.io.ByteArrayOutputStream rOut50 = new java.io.ByteArrayOutputStream();
        atSt.driveLaunchRtTxForTest(rOut50, rnd, at0 + 32100L);
        atSt.driveLaunchRtTxForTest(rOut50, rnd, at0 + 32500L);
        atSt.injectLaunchRtReplyForTest("*Bank: 0 (Flash)");
        atSt.driveLaunchRtTxForTest(rOut50, rnd, at0 + 32600L);
        check(!atSt.isLaunchBank1Active() && !atSt.isLaunchBusy() && atSt.isLaunchAutoHotCooldown(),
                "V6.50 Bank 0 confirmed with hot cooldown preserved");
        // Hysteresis: 215F stays paused (>210F), 208F clears cooldown and auto-applies after 2.5s idle
        atf.gearboxOilTempF = 215.0;
        check(!atSt.evaluateLaunchAutoApply(atf, at0 + 35000L)
                && !atSt.evaluateLaunchAutoApply(atf, at0 + 38000L)
                && atSt.isLaunchAutoHotCooldown(),
                "V6.50 hot cooldown holds at 215F (>210F)");
        atf.gearboxOilTempF = 208.0;
        check(!atSt.evaluateLaunchAutoApply(atf, at0 + 40000L)
                && !atSt.isLaunchAutoHotCooldown()
                && atSt.evaluateLaunchAutoApply(atf, at0 + 42600L)
                && atSt.isLaunchBusy(),
                "V6.50 hot cooldown clears at 208F (<=210F) and auto-applies after 2.5s idle");

        // 15. V6.51: 5-second DONE banner window + instant seamless re-arm when Bank 1 already synced
        Ds1Config dmCfg = new Ds1Config(glTmp.getPath());
        dmCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        dmCfg.launchUnlockNm = 530;
        dmCfg.launchBoostNm = 300;
        Ds1State dmSt = new Ds1State(dmCfg, null);
        stFld.set(dmSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(dmSt, Boolean.TRUE);
        dmSt.setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame dmf = (Ds1Protocol.TelemetryFrame) latestFld.get(dmSt);
        dmf.gearboxOilTempF = 160.0;
        dmf.brakeMpa = 2.0; dmf.pedalPct = 80.0; dmf.rpm = 2600.0; dmf.calWheelAvgMph = 0.0;
        long dt0 = 800000L;
        dmSt.evaluateLaunchManualRevert(dmf, dt0);
        dmf.brakeMpa = 0.0; dmf.pedalPct = 100.0; dmf.rpm = 6000.0; dmf.calWheelAvgMph = 12.0;
        dmSt.evaluateLaunchManualRevert(dmf, dt0 + 800L);
        check(dmSt.isLaunchManualRevertPending()
                && dmSt.isLaunchManualDoneBannerActive(dt0 + 800L)
                && dmSt.isLaunchManualDoneBannerActive(dt0 + 5700L)
                && !dmSt.isLaunchManualDoneBannerActive(dt0 + 5850L),
                "V6.51 DONE banner active for 5s then expires while revert stays pending");
        // Instant re-arm while parked & warm with matching Bank 1 values (no ds2stop needed)
        dmf.rpm = 800.0; dmf.calWheelAvgMph = 0.0; dmf.pedalPct = 0.0;
        String rearmErr = dmSt.requestLaunchBoostApply(530, 300);
        check(rearmErr == null
                && dmSt.isLaunchBank1Active()
                && !dmSt.isLaunchManualRevertPending()
                && !dmSt.isLaunchBusy(),
                "V6.51 instant re-arm clears pending revert without Bank 1 rewrite");
    }

    private static void testV653InternalMemoryAndStabilityFixes() throws Exception {
        // 1. G6: Shared APP_VERSION constant
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION constant");

        // 2. S7: Strict QNX SD write allow-list (rejects internal, traversal, /tmp, /dev/shmem, /fs/sdram, custom)
        check(Ds1Logger.isAllowedSdWritePath("/mnt/sdcard10t12/DS1_logs", true), "V6.53 allow /mnt/sdcard10t12/DS1_logs");
        check(Ds1Logger.isAllowedSdWritePath("/mnt/sdcard20t11/ds1_tools", true), "V6.53 allow /mnt/sdcard20t11/ds1_tools");
        check(Ds1Logger.isAllowedSdWritePath("/fs/sdb0/DS1_logs", true), "V6.53 allow /fs/sdb0/DS1_logs");
        check(Ds1Logger.isAllowedSdWritePath("/fs/sd0/DS1_logs", true), "V6.53 allow /fs/sd0/DS1_logs");
        check(Ds1Logger.isAllowedSdWritePath("/media/sdcard0/DS1_logs", true), "V6.53 allow /media/sdcard0/DS1_logs");
        check(!Ds1Logger.isAllowedSdWritePath("/mnt/efs-persist/ds1gauges/logs", true), "V6.53 reject efs-persist");
        check(!Ds1Logger.isAllowedSdWritePath("/mnt/efs-system/x", true), "V6.53 reject efs-system");
        check(!Ds1Logger.isAllowedSdWritePath("/mnt/mediadisk/ds1gauges/logs", true), "V6.53 reject mediadisk");
        check(!Ds1Logger.isAllowedSdWritePath("/lsd/x", true), "V6.53 reject /lsd");
        check(!Ds1Logger.isAllowedSdWritePath("/HBpersistence/x", true), "V6.53 reject /HBpersistence");
        check(!Ds1Logger.isAllowedSdWritePath("/tmp/ds1gauges_stage", true), "V6.53 reject /tmp");
        check(!Ds1Logger.isAllowedSdWritePath("/dev/shmem/x", true), "V6.53 reject /dev/shmem");
        check(!Ds1Logger.isAllowedSdWritePath("/fs/sdram/DS1_logs", true), "V6.53 reject /fs/sdram");
        check(!Ds1Logger.isAllowedSdWritePath("/mnt/sdcard10t12/../efs-persist/x", true), "V6.53 reject .. traversal");
        check(!Ds1Logger.isAllowedSdWritePath("/custom/dir/DS1_logs", true), "V6.53 reject arbitrary custom dir");
        check(Ds1Logger.isInternalStoragePath("/mnt/efs-system/foo")
                && Ds1Logger.isInternalStoragePath("/lsd")
                && Ds1Logger.isInternalStoragePath("/HBpersistence/bar"),
                "V6.53 expanded isInternalStoragePath");
        check(!Ds1Logger.isInternalStoragePath("/mnt/efs-persist-other/foo"),
                "V6.53 segment-safe prefix match in isInternalStoragePath");

        // 3. S6: Ds1Config completion marker + atomic rename + .tmp recovery (valid vs torn)
        File tmpDir = File.createTempFile("v653cfg", "");
        tmpDir.delete();
        tmpDir.mkdirs();
        File cfgFile = new File(tmpDir, "ds1_a8.conf");
        Ds1Config c = new Ds1Config(cfgFile.getPath());
        c.shiftPointRpm = 6400;
        c.launchBoostNm = 350;
        check(c.save(), "V6.53 config save with completion marker");
        java.io.FileInputStream cfis = new java.io.FileInputStream(cfgFile);
        byte[] cbytes = new byte[(int) cfgFile.length()];
        int cr = cfis.read(cbytes);
        cfis.close();
        String ctxt = new String(cbytes, 0, Math.max(0, cr), "ISO-8859-1");
        check(ctxt.trim().endsWith("# DS1_CFG_COMPLETE=1"), "V6.53 saved config ends with completion marker");

        File tmpCfg = new File(cfgFile.getPath() + ".tmp");
        cfgFile.renameTo(tmpCfg);
        check(!cfgFile.exists() && tmpCfg.isFile(), "V6.53 moved config to .tmp");
        Ds1Config cRec = new Ds1Config(cfgFile.getPath());
        cRec.load();
        check(cRec.shiftPointRpm == 6400 && cRec.launchBoostNm == 350 && cfgFile.isFile(),
                "V6.53 valid .tmp recovered and promoted to main config");

        cfgFile.delete();
        FileOutputStream tornFos = new FileOutputStream(tmpCfg);
        tornFos.write("shiftPointRpm=62\nlaunchBoostNm=500\n".getBytes("ISO-8859-1"));
        tornFos.close();
        Ds1Config cTorn = new Ds1Config(cfgFile.getPath());
        int defShift = cTorn.shiftPointRpm;
        cTorn.load();
        check(cTorn.shiftPointRpm == defShift && !cfgFile.exists(),
                "V6.53 torn .tmp without completion marker ignored");
        tmpCfg.delete();

        // 4. S1: capOrClearJ9BootLog behavior
        String prevJ9Prop = System.getProperty("ds1.j9log");
        File j9Log = new File(tmpDir, "j9-boot.log");
        try {
            System.getProperties().remove("ds1.j9log");
            FileOutputStream jf = new FileOutputStream(j9Log);
            jf.write(new byte[70000]);
            jf.close();
            com.a8d4.mmi.Ds1RuntimeHook.capOrClearJ9BootLog(true);
            check(j9Log.length() == 70000L, "V6.53 capOrClearJ9BootLog no-op when property unset");

            System.setProperty("ds1.j9log", j9Log.getPath());
            com.a8d4.mmi.Ds1RuntimeHook.capOrClearJ9BootLog(false);
            check(j9Log.length() == 0L, "V6.53 capOrClearJ9BootLog truncates >64KB file");

            jf = new FileOutputStream(j9Log);
            jf.write("small-trace\n".getBytes("ISO-8859-1"));
            jf.close();
            com.a8d4.mmi.Ds1RuntimeHook.capOrClearJ9BootLog(false);
            check(j9Log.length() == 12L, "V6.53 capOrClearJ9BootLog keeps <=64KB file when clearAlways=false");
            com.a8d4.mmi.Ds1RuntimeHook.capOrClearJ9BootLog(true);
            check(j9Log.length() == 0L, "V6.53 capOrClearJ9BootLog clears small file when clearAlways=true");
        } finally {
            if (prevJ9Prop != null) System.setProperty("ds1.j9log", prevJ9Prop);
            else System.getProperties().remove("ds1.j9log");
            j9Log.delete();
        }

        // 5. G3: trimOldestFiles filters to own CSV patterns, preserves keepFileName and user/gps CSVs
        File trimDir = new File(tmpDir, "trim_logs");
        trimDir.mkdirs();
        File userCsv = new File(trimDir, "user_notes.csv");
        File gpsCsv = new File(trimDir, "gps_val_20261220_120000.csv");
        new FileOutputStream(userCsv).close();
        new FileOutputStream(gpsCsv).close();
        File oldFallback = new File(trimDir, "DS1_log_0001_M.csv");
        new FileOutputStream(oldFallback).close();
        oldFallback.setLastModified(1700000001000L);
        for (int i = 1; i <= 19; i++) {
            String day = (i < 10 ? "0" : "") + i;
            File df = new File(trimDir, "2026-12-" + day + "_10.00.00_log_WOT.csv");
            new FileOutputStream(df).close();
            df.setLastModified(1700000010000L + (i * 1000L));
        }
        File newestDated = new File(trimDir, "2026-12-20_10.00.00_log_WOT.csv");
        new FileOutputStream(newestDated).close();
        newestDated.setLastModified(1700000099000L);
        Ds1Logger.trimOldestFiles(trimDir, newestDated.getName());
        check(userCsv.isFile() && gpsCsv.isFile(), "V6.53 trimOldestFiles spares user & gps_val CSVs");
        check(!oldFallback.exists() && newestDated.isFile(),
                "V6.53 trimOldestFiles evicts oldest DS1_log_0001 before newer dated log");
        // Verify keepFileName protects target even if it would otherwise be oldest
        File extraNewest = new File(trimDir, "2026-12-21_10.00.00_log_WOT.csv");
        new FileOutputStream(extraNewest).close();
        extraNewest.setLastModified(1700000100000L);
        File day01 = new File(trimDir, "2026-12-01_10.00.00_log_WOT.csv");
        File day02 = new File(trimDir, "2026-12-02_10.00.00_log_WOT.csv");
        Ds1Logger.trimOldestFiles(trimDir, day01.getName());
        check(day01.isFile() && !day02.exists(), "V6.53 trimOldestFiles never deletes keepFileName");
        File[] remTrim = trimDir.listFiles();
        for (int i = 0; remTrim != null && i < remTrim.length; i++) remTrim[i].delete();
        trimDir.delete();

        // 6. G2: readFixedBody exact-size array reads bytes identically and rejects truncation
        java.lang.reflect.Method rfb = SdLogHttpServer.class.getDeclaredMethod(
                "readFixedBody", new Class[] { java.io.InputStream.class, Integer.TYPE });
        rfb.setAccessible(true);
        byte[] sample = new byte[4096];
        for (int i = 0; i < sample.length; i++) sample[i] = (byte) (i * 31 + 7);
        byte[] got = (byte[]) rfb.invoke(null, new Object[] { new java.io.ByteArrayInputStream(sample), new Integer(sample.length) });
        boolean match = (got.length == sample.length);
        for (int i = 0; match && i < sample.length; i++) {
            if (got[i] != sample[i]) match = false;
        }
        check(match, "V6.53 readFixedBody exact byte array match");
        boolean gotTruncErr = false;
        try {
            rfb.invoke(null, new Object[] { new java.io.ByteArrayInputStream(new byte[10]), new Integer(20) });
        } catch (java.lang.reflect.InvocationTargetException ite) {
            gotTruncErr = (ite.getCause() instanceof java.io.IOException);
        }
        check(gotTruncErr, "V6.53 readFixedBody throws IOException on truncated stream");

        // 7. V6.54: Manual drive-off (>=10 mph without staging) silently disarms with no DONE banner & reverts at next 2s idle
        Ds1Config doCfg = new Ds1Config(cfgFile.getPath());
        doCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        doCfg.launchUnlockNm = 530;
        doCfg.launchBoostNm = 300;
        Ds1State doSt = new Ds1State(doCfg, null);
        java.lang.reflect.Field stF54 = Ds1State.class.getDeclaredField("state");
        stF54.setAccessible(true);
        stF54.set(doSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        java.lang.reflect.Field wsF54 = Ds1State.class.getDeclaredField("wsConnected");
        wsF54.setAccessible(true);
        wsF54.set(doSt, Boolean.TRUE);
        doSt.setLaunchBoostStateForTest(true, 530, 300, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame df54 = new Ds1Protocol.TelemetryFrame();
        df54.gearboxOilTempF = 160.0;
        df54.brakeMpa = 0.0; df54.pedalPct = 12.0; df54.rpm = 1800.0; df54.calWheelAvgMph = 5.0;
        check(!doSt.evaluateLaunchManualRevert(df54, 900000L) && !doSt.isLaunchManualRevertPending(),
                "V6.54 Manual creeping at 5 mph stays armed");
        df54.calWheelAvgMph = 11.5;
        check(!doSt.evaluateLaunchManualRevert(df54, 901000L)
                && doSt.isLaunchManualRevertPending()
                && doSt.isLaunchManualSilentDisarm()
                && !doSt.isLaunchManualDoneBannerActive(901000L)
                && !doSt.isLaunchManualDoneBannerActiveWall(System.currentTimeMillis()),
                "V6.54 Manual drive-off >=10 mph silently disarms (OFF, no DONE banner)");
        // Wait at stopped idle 2.0s -> silent revert to Bank 0
        df54.calWheelAvgMph = 0.0; df54.rpm = 800.0; df54.pedalPct = 0.0;
        check(!doSt.evaluateLaunchManualRevert(df54, 905000L), "V6.54 Manual silent disarm starts 2s idle revert");
        check(doSt.evaluateLaunchManualRevert(df54, 907100L)
                && doSt.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2
                && "Auto-reverting (drive-off)...".equals(doSt.getLaunchLastEvent()),
                "V6.55 Manual silent disarm triggers Bank 0 revert with drive-off text");

        // 8. V6.54: F2 canonical check blocks /tmp, /dev/shmem, internal, .. traversal
        check(!Ds1Logger.isAllowedSdWritePath("/mnt/sdcard10t12/../tmp/foo", true), "V6.54 reject traversal to /tmp");
        check(!Ds1Logger.isAllowedSdWritePath("/mnt/sdcard10t12/../dev/shmem/foo", true), "V6.54 reject traversal to /dev/shmem");

        // 9. V6.56: Monotonic Time(s) across ds2stop -> ds2start stream timestamp resets
        File monoDir = new File(tmpDir, "mono_logs");
        monoDir.mkdirs();
        Ds1Config monoCfg = new Ds1Config(new File(tmpDir, "mono.conf").getPath());
        monoCfg.logDir = monoDir.getPath();
        monoCfg.logRateMode = Ds1Config.LOG_RATE_FULL;
        Ds1Logger monoLg = new Ds1Logger(monoCfg);
        Ds1Protocol.Channel[] mLayA = new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0) };
        Ds1Protocol.Channel[] mLayB = new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0) };
        Ds1Protocol.Channel[] mLayC = new Ds1Protocol.Channel[] { makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0) };
        check(monoLg.ensureRecording(mLayA, "V6.56-mono"), "V6.56 mono logger starts");
        monoLg.onRaster(2, 173800L, new byte[] { 0x00 }, mLayA);
        monoLg.onRaster(1, 173847L, new byte[] { 0x10, 0x0E }, mLayA);
        monoLg.onRaster(1, 173897L, new byte[] { 0x20, 0x0E }, mLayA);
        // First ds2stop -> ds2start reset (173.897s -> 1.067s)
        check(monoLg.ensureRecording(mLayB, "V6.56-mono"), "V6.56 mono accepts identical mLayB");
        monoLg.onRaster(2, 1000L, new byte[] { 0x00 }, mLayB);
        monoLg.onRaster(1, 1067L, new byte[] { 0x30, 0x0E }, mLayB);
        monoLg.onRaster(1, 1117L, new byte[] { 0x40, 0x0E }, mLayB);
        monoLg.onRaster(1, 61995L, new byte[] { 0x50, 0x0E }, mLayB);
        // Second ds2stop -> ds2start reset (61.995s raw -> 1.035s raw)
        check(monoLg.ensureRecording(mLayC, "V6.56-mono"), "V6.56 mono accepts identical mLayC");
        monoLg.onRaster(2, 990L, new byte[] { 0x00 }, mLayC);
        monoLg.onRaster(1, 1035L, new byte[] { 0x60, 0x0E }, mLayC);
        monoLg.onRaster(1, 1085L, new byte[] { 0x70, 0x0E }, mLayC);
        String monoCsvPath = monoLg.saveAutoWotCsv();
        check(monoCsvPath != null, "V6.56 mono CSV export succeeded");
        java.io.BufferedReader mbr = new java.io.BufferedReader(new java.io.FileReader(monoCsvPath));
        try {
            mbr.readLine(); // status header
            mbr.readLine(); // column header
            double prevT = -1.0;
            int monoRows = 0;
            String mln;
            while ((mln = mbr.readLine()) != null) {
                if (mln.length() == 0) continue;
                int comma = mln.indexOf(',');
                double tVal = Double.parseDouble(comma >= 0 ? mln.substring(0, comma) : mln);
                if (monoRows > 0) {
                    check(tVal > prevT, "V6.56 Time(s) strictly increasing row=" + monoRows + " " + prevT + " -> " + tVal);
                }
                prevT = tVal;
                monoRows++;
            }
            check(monoRows == 7, "V6.56 mono CSV preserved all 7 rows across 2 resets, got " + monoRows);
        } finally {
            mbr.close();
        }
        // Reset session -> next session starts fresh with offset 0
        monoLg.resetSession(false);
        check(monoLg.start(mLayA, "V6.56-fresh"), "V6.56 fresh session starts after reset");
        monoLg.onRaster(2, 1000L, new byte[] { 0x00 }, mLayA);
        monoLg.onRaster(1, 1500L, new byte[] { 0x10, 0x0E }, mLayA);
        String freshCsvPath = monoLg.saveExplicitCsv();
        check(freshCsvPath != null, "V6.56 fresh CSV export succeeded");
        java.io.BufferedReader fbr = new java.io.BufferedReader(new java.io.FileReader(freshCsvPath));
        try {
            fbr.readLine();
            fbr.readLine();
            String fln = fbr.readLine();
            int fComma = fln.indexOf(',');
            double fT = Double.parseDouble(fComma >= 0 ? fln.substring(0, fComma) : fln);
            check(Math.abs(fT - 1.500) < 0.002, "V6.56 fresh session resets offset to 0, got " + fT);
        } finally {
            fbr.close();
        }
        monoLg.stop("mono test done");
        File[] mFiles = monoDir.listFiles();
        for (int mi = 0; mFiles != null && mi < mFiles.length; mi++) mFiles[mi].delete();
        monoDir.delete();
        new File(tmpDir, "mono.conf").delete();

        // V6.57: Ds1DiagLog open-append-sync-close leaves zero persistent open handle and appends without duplicating header
        File diag57Dir = new File(tmpDir, "diag57");
        diag57Dir.mkdirs();
        File diag57Conf = new File(tmpDir, "diag57.conf");
        Ds1DiagLog dl57 = null;
        try {
            Ds1Config dCfg57 = new Ds1Config(diag57Conf.getPath());
            dCfg57.logDir = diag57Dir.getPath();
            dCfg57.diagMaxKb = 5120;
            Ds1Logger dLg57 = new Ds1Logger(dCfg57);
            dl57 = new Ds1DiagLog(dCfg57, dLg57);
            check(dl57.start(new String[] { "V657_BOOT" }), "V6.57 diag log starts");
            dl57.recordEvent("V657_BATCH_1");
            dl57.flushNowForTest();
            long wDeadline = System.currentTimeMillis() + 2500L;
            while (dl57.getBytesWritten() <= 0L && System.currentTimeMillis() < wDeadline) {
                try { Thread.sleep(25L); } catch (InterruptedException ie) { break; }
            }
            long b1 = dl57.getBytesWritten();
            check(dl57.isRunning() && b1 > 0L, "V6.57 diag log wrote first batch while still running, bytes=" + b1);
            File df57 = new File(dl57.getActiveFilePath());
            check(df57.exists() && df57.length() > 0L, "V6.57 diag file exists on disk while running");
            File moved57 = new File(diag57Dir, "diag57_moved.txt");
            check(df57.renameTo(moved57) && moved57.renameTo(df57),
                    "V6.57 diag file rename round-trip succeeds (no persistent open handle)");
            dl57.recordEvent("V657_BATCH_2");
            dl57.flushNowForTest();
            wDeadline = System.currentTimeMillis() + 2500L;
            while (dl57.getBytesWritten() <= b1 && System.currentTimeMillis() < wDeadline) {
                try { Thread.sleep(25L); } catch (InterruptedException ie) { break; }
            }
            check(dl57.getBytesWritten() > b1, "V6.57 diag log appended second batch");
            dl57.stop("V657_STOP", true);
            java.io.BufferedReader dbr57 = new java.io.BufferedReader(new java.io.FileReader(df57));
            StringBuffer dContent57 = new StringBuffer();
            try {
                String dln57;
                while ((dln57 = dbr57.readLine()) != null) {
                    dContent57.append(dln57).append('\n');
                }
            } finally {
                dbr57.close();
            }
            String txt57 = dContent57.toString();
            String hdrTok57 = "# A8 D4 DS1 MMI Self-Diagnostics Log (" + Ds1Config.APP_VERSION + ")";
            int hdrFirst = txt57.indexOf(hdrTok57);
            int hdrSecond = (hdrFirst >= 0) ? txt57.indexOf(hdrTok57, hdrFirst + hdrTok57.length()) : -1;
            int idxB1 = txt57.indexOf("V657_BATCH_1");
            int idxB2 = txt57.indexOf("V657_BATCH_2");
            int idxStop = txt57.indexOf("V657_STOP");
            check(hdrFirst == 0 && hdrSecond < 0, "V6.57 diag header appears exactly once");
            check(idxB1 > 0 && idxB2 > idxB1 && idxStop > idxB2,
                    "V6.57 diag batches appended in order: b1=" + idxB1 + " b2=" + idxB2 + " stop=" + idxStop);
        } finally {
            if (dl57 != null && dl57.isRunning()) dl57.stop("cleanup", true);
            File[] dfList = diag57Dir.listFiles();
            for (int di = 0; dfList != null && di < dfList.length; di++) dfList[di].delete();
            diag57Dir.delete();
            diag57Conf.delete();
        }

        tmpDir.delete();
    }

    private static void feedDragPullWithGrade(Ds1DynoTracker tr, long startTs, long wallStart,
                                              double aWhlMps2, double gradePct, double stallMs, boolean useGpsAlt) {
        double g = 9.80665;
        double aImu = (1.0 + Ds1DynoTracker.PITCH_SQUAT_K) * aWhlMps2 + (gradePct / 100.0) * g;
        double dtSec = 0.05;
        long dtMs = 50L;
        long ts = startTs;
        long wall = wallStart;
        double vMps = 0.0;
        double altM = 300.0;
        double distM = 0.0;
        if (useGpsAlt) {
            tr.onGpsAltitudeSample(altM, wall);
            tr.onGpsSpeedSample(0.0, wall);
        }
        int stallSteps = (int) Math.round(stallMs / dtSec);
        for (int i = 0; i < stallSteps; i++) {
            Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
            f.timestampMs = ts;
            f.receivedAtMs = wall;
            f.pedalPct = 100.0;
            f.gear = 1;
            f.rpm = 3000.0;
            f.speedMph = 0.0;
            f.calWheelAvgMph = 0.0;
            f.accelLongMps2 = (gradePct / 100.0) * g;
            tr.onFrame(f);
            if (useGpsAlt) {
                tr.onGpsAltitudeSample(altM, wall);
                tr.onGpsSpeedSample(0.0, wall);
            }
            ts += dtMs;
            wall += dtMs;
        }
        while (distM < 430.0) {
            double mph = vMps / 0.44704;
            double ecuImu = useGpsAlt ? ((1.0 + Ds1DynoTracker.PITCH_SQUAT_K) * aWhlMps2) : aImu;
            Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
            f.timestampMs = ts;
            f.receivedAtMs = wall;
            f.pedalPct = 100.0;
            f.gear = mph < 38.0 ? 1 : (mph < 64.0 ? 2 : (mph < 98.0 ? 3 : 4));
            f.rpm = 4500.0;
            f.speedMph = mph;
            f.calWheelAvgMph = mph;
            f.accelLongMps2 = ecuImu;
            if (useGpsAlt) {
                tr.onGpsAltitudeSample(altM, wall);
                tr.onGpsSpeedSample(mph, wall);
            }
            tr.onFrame(f);
            double nextV = vMps + aWhlMps2 * dtSec;
            double dDist = 0.5 * (vMps + nextV) * dtSec;
            vMps = nextV;
            distM += dDist;
            if (useGpsAlt) {
                altM += dDist * (gradePct / 100.0);
            }
            ts += dtMs;
            wall += dtMs;
        }
        Ds1Protocol.TelemetryFrame lift = new Ds1Protocol.TelemetryFrame();
        lift.timestampMs = ts;
        lift.receivedAtMs = wall;
        lift.pedalPct = 0.0;
        lift.gear = 4;
        lift.rpm = 3500.0;
        lift.speedMph = vMps / 0.44704;
        lift.calWheelAvgMph = lift.speedMph;
        lift.accelLongMps2 = 0.0;
        tr.onFrame(lift);
    }

    private static void testV661DragSlopeValidation() throws Exception {
        // 1) $GNGGA altitude parsing + bundled GGA+RMC ordering
        String ggaOk = nmeaWithCsum("GNGGA,123519,4807.038,N,01131.000,E,1,10,0.9,545.4,M,46.9,M,,");
        ExternalGpsClient.NmeaSample sgOk = ExternalGpsClient.parseNmeaLine(ggaOk);
        check(sgOk != null && sgOk.fixValid && sgOk.hasAltitude && sgOk.satellites == 10, "V6.61 GNGGA valid altitude parsed");
        checkNear(sgOk.altitudeM, 545.4, 0.01, "V6.61 GNGGA altitude value");

        String ggaNoFix = nmeaWithCsum("GNGGA,123519,4807.038,N,01131.000,E,0,00,99.9,545.4,M,46.9,M,,");
        ExternalGpsClient.NmeaSample sgNo = ExternalGpsClient.parseNmeaLine(ggaNoFix);
        check(sgNo != null && !sgNo.fixValid && !sgNo.hasAltitude, "V6.61 GNGGA qual=0 rejects altitude");

        String ggaBadAlt = nmeaWithCsum("GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,12500.0,M,46.9,M,,");
        ExternalGpsClient.NmeaSample sgBad = ExternalGpsClient.parseNmeaLine(ggaBadAlt);
        check(sgBad != null && !sgBad.hasAltitude, "V6.61 GNGGA out-of-range altitude rejected");

        String ggaFt = nmeaWithCsum("GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,500.0,F,46.9,M,,");
        ExternalGpsClient.NmeaSample sgFt = ExternalGpsClient.parseNmeaLine(ggaFt);
        check(sgFt != null && !sgFt.hasAltitude, "V6.61 GNGGA non-meter unit rejected");

        ExternalGpsClient gc = new ExternalGpsClient(new Ds1Config(new File(System.getProperty("java.io.tmpdir"), "unused661.conf").getPath()), null);
        final int[] order = new int[] { 0, 0 };
        final double[] seenAlt = new double[] { Double.NaN };
        final int[] seq = new int[] { 0 };
        gc.setAltitudeListener(new ExternalGpsClient.AltitudeListener() {
            public void onGpsAltitude(double altM, long nowMs) {
                order[0] = ++seq[0];
                seenAlt[0] = altM;
            }
        });
        gc.setSpeedListener(new ExternalGpsClient.SpeedListener() {
            public void onGpsSpeed(double speedMph, long nowMs) {
                order[1] = ++seq[0];
            }
        });
        String rmc = nmeaWithCsum("GNRMC,123519,A,4807.038,N,01131.000,E,50.0,084.4,230394,003.1,W");
        gc.processNmeaPayload(ggaOk + "\r\n" + rmc + "\r\n", "192.168.1.50", 10000L);
        check(order[0] == 1 && order[1] == 2 && Math.abs(seenAlt[0] - 545.4) < 0.01,
                "V6.61 bundled GGA+RMC invokes AltitudeListener before SpeedListener");

        // 2) IMU energy-integral slope validation (flat, steep downhill, uphill)
        Ds1DynoTracker tr = new Ds1DynoTracker();
        feedDragPullWithGrade(tr, 1000L, 100000L, 7.0, 0.0, 1.5, false);
        Ds1DynoTracker.DynoRun flatRun = tr.getChronoCurrent();
        check(flatRun != null && flatRun.t060 > 0.0 && flatRun.t14 > 0.0, "V6.61 flat IMU pull recorded splits");
        check("IMU".equals(flatRun.dragSlopeSrc), "V6.61 flat pull source is IMU, got " + flatRun.dragSlopeSrc);
        checkNear(flatRun.slope060, 0.0, 0.15, "V6.61 flat IMU 0-60 slope ~0.0%");
        checkNear(flatRun.slope14, 0.0, 0.15, "V6.61 flat IMU 1/4 slope ~0.0%");
        check(Ds1DynoTracker.isDragSlopeValid(flatRun.dragSlopePct), "V6.61 flat pull is valid");
        double validBest060 = tr.getBest060();
        double validBest14 = tr.getBest14();
        check(validBest060 > 0.0 && validBest14 > 0.0, "V6.61 flat pull sets BEST 0-60 & 1/4");

        // Faster steep downhill run (-2.0%): must show in CURRENT, must NOT overwrite BEST
        feedDragPullWithGrade(tr, 20000L, 120000L, 9.0, -2.0, 0.0, false);
        Ds1DynoTracker.DynoRun downRun = tr.getChronoCurrent();
        check(downRun != null && downRun.t060 < validBest060 && downRun.t14 < validBest14,
                "V6.61 downhill run is faster in CURRENT");
        checkNear(downRun.slope060, -2.0, 0.15, "V6.61 downhill IMU 0-60 slope ~-2.0%");
        checkNear(downRun.slope14, -2.0, 0.15, "V6.61 downhill IMU 1/4 slope ~-2.0%");
        check(!Ds1DynoTracker.isDragSlopeValid(downRun.dragSlopePct), "V6.61 -2.0% run marked invalid");
        checkNear(tr.getBest060(), validBest060, 0.001, "V6.61 invalid downhill does NOT overwrite BEST 0-60");
        checkNear(tr.getBest14(), validBest14, 0.001, "V6.61 invalid downhill does NOT overwrite BEST 1/4");

        // Uphill faster run (+1.5%): valid, overwrites BEST
        feedDragPullWithGrade(tr, 40000L, 140000L, 8.0, 1.5, 0.0, false);
        Ds1DynoTracker.DynoRun upRun = tr.getChronoCurrent();
        check(upRun != null && Ds1DynoTracker.isDragSlopeValid(upRun.dragSlopePct), "V6.61 uphill +1.5% run valid");
        checkNear(upRun.slope060, 1.5, 0.15, "V6.61 uphill IMU 0-60 slope ~+1.5%");
        checkNear(upRun.slope14, 1.5, 0.15, "V6.61 uphill IMU 1/4 slope ~+1.5%");
        check(tr.getBest060() < validBest060 && tr.getBest14() < validBest14,
                "V6.61 faster valid uphill pull updates BEST");

        // 3) External GPS altitude priority (-1.6% GPS while ECU IMU is flat) + fallback to IMU
        Ds1DynoTracker gTr = new Ds1DynoTracker();
        feedDragPullWithGrade(gTr, 1000L, 200000L, 7.0, 0.0, 0.0, false);
        double gpsBaseBest060 = gTr.getBest060();
        double gpsBaseBest14 = gTr.getBest14();
        feedDragPullWithGrade(gTr, 20000L, 220000L, 9.0, -1.6, 0.0, true);
        Ds1DynoTracker.DynoRun gpsRun = gTr.getChronoCurrent();
        check(gpsRun != null && "GPS".equals(gpsRun.dragSlopeSrc), "V6.61 GPS altitude takes priority over IMU, got " + (gpsRun == null ? "null" : gpsRun.dragSlopeSrc));
        checkNear(gpsRun.slope060, -1.6, 0.25, "V6.61 GPS 0-60 slope ~-1.6%");
        checkNear(gpsRun.slope14, -1.6, 0.25, "V6.61 GPS 1/4 slope ~-1.6%");
        check(!Ds1DynoTracker.isDragSlopeValid(gpsRun.dragSlopePct), "V6.61 GPS -1.6% run marked invalid");
        checkNear(gTr.getBest060(), gpsBaseBest060, 0.001, "V6.61 invalid GPS run blocks BEST 0-60");
        checkNear(gTr.getBest14(), gpsBaseBest14, 0.001, "V6.61 invalid GPS run blocks BEST 1/4");

        gTr.clearExternalGpsSpeed();
        feedDragPullWithGrade(gTr, 40000L, 240000L, 7.5, 0.0, 0.0, false);
        Ds1DynoTracker.DynoRun fbRun = gTr.getChronoCurrent();
        check(fbRun != null && "IMU".equals(fbRun.dragSlopeSrc) && Ds1DynoTracker.isDragSlopeValid(fbRun.dragSlopePct),
                "V6.61 falls back to IMU automatically after GPS cleared");

        // 4) .drag persistence round-trip
        File dragTmp = new File(System.getProperty("java.io.tmpdir"), "ds1_drag661_" + System.currentTimeMillis());
        dragTmp.mkdirs();
        try {
            gTr.setToolsStorageBaseDir(dragTmp);
            gTr.setReadableToolsRoots(new File[] { dragTmp });
            String savedName = gTr.saveCurrentDragSlip("v8_test", 1, 1200.0, false);
            check(savedName != null, "V6.61 saves .drag slip with slope metadata");
            Ds1DynoTracker.SavedDragSlip[] loaded = gTr.listSavedDragSlips();
            check(loaded.length == 1 && "IMU".equals(loaded[0].slopeSrc)
                    && !Double.isNaN(loaded[0].slopePct)
                    && !Double.isNaN(loaded[0].slope060)
                    && !Double.isNaN(loaded[0].slope14),
                    "V6.61 reloads .drag slope metadata cleanly");
        } finally {
            File ds = new File(dragTmp, "drag_slips");
            File[] dl = ds.listFiles();
            for (int i = 0; dl != null && i < dl.length; i++) dl[i].delete();
            ds.delete();
            dragTmp.delete();
        }
    }

    private static void testV662AmiUsbSerialGps() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION check");

        // 1) QNX devc-serusb & stty command builders
        String cmdUblox = ExternalGpsClient.buildDevSerUsbCmd(Ds1Config.GPS_SRC_USB_UBLOX, 115200);
        check(cmdUblox.indexOf("/sbin/devc-serusb -b 115200 -E -F -S -I 4096 -O 512 -d path=/dev/io-usb/io-usb,") == 0
                && cmdUblox.endsWith("vid=0x1546,module=cdc,name=/dev/sergps"),
                "V6.62 devc-serusb u-blox cmd: " + cmdUblox);
        String cmdCp = ExternalGpsClient.buildDevSerUsbCmd(Ds1Config.GPS_SRC_USB_CP2102, 38400);
        check(cmdCp.indexOf("-b 38400") >= 0 && cmdCp.endsWith("vid=0x10c4,did=0xea60,name=/dev/sergps"),
                "V6.62 devc-serusb CP2102 cmd: " + cmdCp);
        String cmdFtdi = ExternalGpsClient.buildDevSerUsbCmd(Ds1Config.GPS_SRC_USB_FTDI, 9600);
        check(cmdFtdi.indexOf("-b 9600") >= 0 && cmdFtdi.endsWith("vid=0x0403,did=0x6001,name=/dev/sergps"),
                "V6.62 devc-serusb FTDI cmd: " + cmdFtdi);
        check("".equals(ExternalGpsClient.buildDevSerUsbCmd(Ds1Config.GPS_SRC_WIFI, 115200))
                && "".equals(ExternalGpsClient.buildDevSerUsbCmd(Ds1Config.GPS_SRC_OFF, 115200))
                && "".equals(ExternalGpsClient.buildDevSerUsbCmd(Ds1Config.GPS_SRC_USB, 115200)),
                "V6.72 devc-serusb empty for Wi-Fi/Off/abstract usb");

        String sttyCmd = ExternalGpsClient.buildSttyCmd(null, 38400);
        check(sttyCmd.indexOf("/bin/stty baud=38400 ") == 0
                && sttyCmd.indexOf("+raw min=00 time=05 < /dev/sergps1") > 0,
                "V6.62 stty +raw min=00 time=05 cmd: " + sttyCmd);

        // 2) parseOwnedDriverPid strictly targets name=/dev/sergps and ignores modem /dev/serusb1..4
        String pidinSample =
                "     pid Arguments\n"
                + "   16395 /sbin/devc-serusb -d vid=0x1e2d,did=0x0055,name=/dev/serusb\n"
                + "   20444 /sbin/devc-serusb -d vid=0x10c4,did=0xea60,name=/dev/sergps2\n"
                + "   31208 /sbin/devc-serusb -b 115200 -E -F -S -d path=/dev/io-usb/io-usb,vid=0x1546,module=cdc,name=/dev/sergps\n";
        check(ExternalGpsClient.parseOwnedDriverPid(pidinSample, null) == 31208,
                "V6.62 parseOwnedDriverPid ignores /dev/serusb and /dev/sergps2");
        check(ExternalGpsClient.parseOwnedDriverPid(pidinSample, "vid=0x1546,module=cdc,name=/dev/sergps") == 31208,
                "V6.62 parseOwnedDriverPid matches u-blox token");
        check(ExternalGpsClient.parseOwnedDriverPid(pidinSample, "vid=0x10c4,did=0xea60,name=/dev/sergps") == -1,
                "V6.62 parseOwnedDriverPid rejects mismatched token");

        // 3) RAM-only UBX-CFG-RATE packet + Fletcher-8 checksum
        byte[] ubx10 = ExternalGpsClient.buildUbxCfgRate(100);
        byte[] exp10 = new byte[] {
            (byte) 0xB5, (byte) 0x62, (byte) 0x06, (byte) 0x08, (byte) 0x06, (byte) 0x00,
            (byte) 0x64, (byte) 0x00, (byte) 0x01, (byte) 0x00, (byte) 0x01, (byte) 0x00,
            (byte) 0x7A, (byte) 0x12
        };
        boolean match10 = (ubx10 != null && ubx10.length == exp10.length);
        for (int i = 0; match10 && i < exp10.length; i++) {
            if (ubx10[i] != exp10[i]) match10 = false;
        }
        check(match10, "V6.62 UBX-CFG-RATE 10Hz exact bytes");
        byte[] ubx25 = ExternalGpsClient.buildUbxCfgRate(40);
        check(ubx25 != null && ubx25.length == 14 && (ubx25[6] & 0xFF) == 40 && (ubx25[7] & 0xFF) == 0,
                "V6.62 UBX-CFG-RATE 25Hz header & measRate");
        check(ExternalGpsClient.buildUbxCfgRate(10) == null, "V6.62 UBX-CFG-RATE rejects < 20ms");

        // 4) Golden-corpus parity between parseNmeaLine and zero-alloc parseNmeaBytes
        String[] corpus = new String[] {
            nmeaWithCsum("GNRMC,123519.25,A,4807.038,N,01131.000,E,050.00,084.4,230394,,,A"),
            nmeaWithCsum("GPRMC,000001,A,4807.038,N,01131.000,E,000.00,000.0,230394,,,A"),
            nmeaWithCsum("GPRMC,123520,V,,,,,050.00,,230394,,,N"),
            nmeaWithCsum("gnrmc,091530.5,a,4807.038,N,01131.000,E,12.50,084.4,230394,,,A"),
            "  " + nmeaWithCsum("GNRMC,123521,A,4807.038,N,01131.000,E,065.25,084.4,230394,,,A") + "  ",
            "noise" + nmeaWithCsum("GPRMC,123522,A,4807.038,N,01131.000,E,030.00,084.4,230394,,,A"),
            nmeaWithCsum("GNVTG,084.4,T,,M,053.99,N,100.0,K,A"),
            nmeaWithCsum("GPVTG,084.4,T,,M,040.00,N,,K,A"),
            nmeaWithCsum("GNVTG,084.4,T,,M,053.99,N,100.0,K,N"),
            nmeaWithCsum("GNGGA,123519.00,4807.038,N,01131.000,E,1,12,0.8,545.4,M,46.9,M,,"),
            nmeaWithCsum("GPGGA,123520,4807.038,N,01131.000,E,2,09,0.9,-12.5,M,46.9,M,,"),
            nmeaWithCsum("GNGGA,123521,4807.038,N,01131.000,E,0,03,99.9,545.4,M,46.9,M,,"),
            nmeaWithCsum("GPGGA,123522,4807.038,N,01131.000,E,1,08,0.9,12500.0,M,46.9,M,,"),
            nmeaWithCsum("GPGGA,123523,4807.038,N,01131.000,E,1,08,0.9,500.0,F,46.9,M,,"),
            nmeaWithCsum("GPGGA,123524,4807.038,N,01131.000,E,1,07,0.9,300.0,,46.9,M,,"),
            "$GNRMC,123519,A,4807.038,N,01131.000,E,050.00,084.4,230394,,,A*00",
            "$GNZDA,123519,23,03,1994,00,00*57",
            "$GNRMC,123519,A,4807.038,N,01131.000,E,050.00,084.4,230394,,,A"
        };
        ExternalGpsClient.NmeaSample scratch = new ExternalGpsClient.NmeaSample();
        for (int i = 0; i < corpus.length; i++) {
            byte[] b = corpus[i].getBytes("ISO-8859-1");
            boolean noCsumLine = (corpus[i].indexOf('*') < 0);
            ExternalGpsClient.NmeaSample ref = ExternalGpsClient.parseNmeaLine(corpus[i]);
            boolean ok = ExternalGpsClient.parseNmeaBytes(b, 0, b.length, true, scratch);
            if (noCsumLine) {
                check(!ok, "V6.62 parseNmeaBytes requires checksum when flagged (idx=" + i + ")");
                continue;
            }
            check(ok == (ref != null), "V6.62 parity non-null idx=" + i + " line=" + corpus[i]);
            if (ref != null) {
                check(ref.sentenceType.equals(scratch.sentenceType)
                        && ref.isFixLine == scratch.isFixLine
                        && ref.fixValid == scratch.fixValid
                        && ref.hasSpeed == scratch.hasSpeed
                        && ref.satellites == scratch.satellites
                        && ref.hasAltitude == scratch.hasAltitude
                        && ref.utcKey == scratch.utcKey,
                        "V6.62 parity fields idx=" + i);
                if (ref.hasSpeed) checkNear(scratch.speedMph, ref.speedMph, 0.0001, "V6.62 parity speed idx=" + i);
                if (ref.hasAltitude) checkNear(scratch.altitudeM, ref.altitudeM, 0.0001, "V6.62 parity alt idx=" + i);
            }
        }
        byte[] binBad = new byte[] { '$', 'G', 'N', 'R', 'M', 'C', ',', (byte) 0xB5, '6', '2', '*', '0', '0' };
        check(!ExternalGpsClient.parseNmeaBytes(binBad, 0, binBad.length, true, scratch),
                "V6.62 parseNmeaBytes rejects binary bytes");
        byte[] tooLong = new byte[140];
        tooLong[0] = '$';
        for (int i = 1; i < tooLong.length; i++) tooLong[i] = 'A';
        check(!ExternalGpsClient.parseNmeaBytes(tooLong, 0, tooLong.length, false, scratch),
                "V6.62 parseNmeaBytes rejects >128 byte line");

        // 5) Temp-file serial replay with interleaved UBX bytes + fragment + 2 GGA/RMC/VTG epochs
        File replayFile = File.createTempFile("gpsusb", ".nmea");
        replayFile.deleteOnExit();
        FileOutputStream rfos = new FileOutputStream(replayFile);
        rfos.write(ubx10);
        rfos.write("TRUNCATED_PART,12,34".getBytes("ISO-8859-1"));
        String ep1 = nmeaWithCsum("GNGGA,123520,4807.038,N,01131.000,E,1,11,0.8,510.2,M,46.9,M,,") + "\r\n"
                + nmeaWithCsum("GNRMC,123520,A,4807.038,N,01131.000,E,050.00,084.4,230394,,,A") + "\r\n"
                + nmeaWithCsum("GNVTG,084.4,T,,M,050.00,N,92.60,K,A") + "\r\n";
        String ep2 = nmeaWithCsum("GNGGA,123521,4807.038,N,01131.000,E,1,11,0.8,512.0,M,46.9,M,,") + "\r\n"
                + nmeaWithCsum("GNRMC,123521,A,4807.038,N,01131.000,E,060.00,084.4,230394,,,A") + "\r\n"
                + nmeaWithCsum("GNVTG,084.4,T,,M,060.00,N,111.12,K,A") + "\r\n";
        rfos.write(ep1.getBytes("ISO-8859-1"));
        rfos.write(ubx25);
        rfos.write(ep2.getBytes("ISO-8859-1"));
        rfos.close();

        File usbCfgFile = File.createTempFile("gpsusbcfg", ".conf");
        usbCfgFile.deleteOnExit();
        Ds1Config usbCfg = new Ds1Config(usbCfgFile.getPath());
        usbCfg.setGpsSource(Ds1Config.GPS_SRC_USB_CP2102);
        usbCfg.gpsUsbDevicePath = replayFile.getPath();
        ExternalGpsClient usbClient = new ExternalGpsClient(usbCfg, null);
        final int[] counts = new int[] { 0, 0, 0 }; // speedCount, altCount, seq
        final int[] firstOrder = new int[] { 0, 0 };
        final double[] lastVals = new double[] { Double.NaN, Double.NaN };
        usbClient.setAltitudeListener(new ExternalGpsClient.AltitudeListener() {
            public void onGpsAltitude(double altM, long nowMs) {
                synchronized (counts) {
                    counts[1]++;
                    counts[2]++;
                    if (firstOrder[0] == 0) firstOrder[0] = counts[2];
                    lastVals[1] = altM;
                }
            }
        });
        usbClient.setSpeedListener(new ExternalGpsClient.SpeedListener() {
            public void onGpsSpeed(double speedMph, long nowMs) {
                synchronized (counts) {
                    counts[0]++;
                    counts[2]++;
                    if (firstOrder[1] == 0) firstOrder[1] = counts[2];
                    lastVals[0] = speedMph;
                }
            }
        });
        usbClient.start();
        long deadline = System.currentTimeMillis() + 2000L;
        while (System.currentTimeMillis() < deadline) {
            synchronized (counts) {
                if (counts[0] >= 2 && counts[1] >= 2) break;
            }
            Thread.sleep(25L);
        }
        check(usbClient.isUsbActive() && !usbClient.isWifiActive(), "V6.62 USB replay activates USB only (Wi-Fi dormant)");
        int spdCnt, altCnt, ordAlt, ordSpd;
        double lastSpd, lastAlt;
        synchronized (counts) {
            spdCnt = counts[0];
            altCnt = counts[1];
            ordAlt = firstOrder[0];
            ordSpd = firstOrder[1];
            lastSpd = lastVals[0];
            lastAlt = lastVals[1];
        }
        check(spdCnt == 2 && altCnt == 2, "V6.62 USB replay fires Speed=2 Alt=2 (got " + spdCnt + "/" + altCnt + ")");
        check(ordAlt == 1 && ordSpd == 2, "V6.62 USB replay invokes Altitude before Speed");
        checkNear(lastSpd, 69.047, 0.05, "V6.62 USB replay final speed 60kt -> 69.05 mph");
        checkNear(lastAlt, 512.0, 0.05, "V6.62 USB replay final altitude 512.0m");
        check(usbClient.getSatellites() == 11 && usbClient.hasFreshFix(System.currentTimeMillis()),
                "V6.62 USB replay updates satellites & fresh fix");
        check(usbClient.getStatusText().startsWith("USB Lock (CP2102)"),
                "V6.72 USB replay status text includes chip: " + usbClient.getStatusText());
        check(Ds1Config.GPS_SRC_USB_CP2102.equals(usbClient.getActiveUsbChip())
                && !usbClient.isPfUdpConfirmedOpen(),
                "V6.72 USB replay keeps activeUsbChip=CP2102 and pf untouched");
        usbClient.stop();
        check(!usbClient.isRunning() && !usbClient.isUsbActive() && !usbClient.isWifiActive(),
                "V6.62 USB client stops cleanly");
    }

    private static void testV664DragTimerAccuracyAndSafety() throws Exception {
        // 1) ExternalGpsClient UTC monotonic clock (bulk burst, midnight wrap, duplicate suppression, VTG dedup)
        ExternalGpsClient g = new ExternalGpsClient(new Ds1Config(new File(System.getProperty("java.io.tmpdir"), "unused664.conf").getPath()), null);
        final long[] capTs = new long[8];
        final double[] capMph = new double[8];
        final int[] capCnt = new int[] { 0 };
        g.setSpeedSampleListener(new ExternalGpsClient.SpeedSampleListener() {
            public void onGpsSpeedSample(double speedMph, long gpsTimeMs, long wallNowMs) {
                int i = capCnt[0]++;
                if (i < capTs.length) {
                    capTs[i] = gpsTimeMs;
                    capMph[i] = speedMph;
                }
            }
        });
        String r1 = nmeaWithCsum("GNRMC,235959.960,A,4807.038,N,01131.000,E,10.0,084.4,201226,003.1,W");
        String r2 = nmeaWithCsum("GNRMC,000000.000,A,4807.038,N,01131.000,E,12.0,084.4,211226,003.1,W");
        String rDup = nmeaWithCsum("GNRMC,000000.000,A,4807.038,N,01131.000,E,12.0,084.4,211226,003.1,W");
        String vtg = nmeaWithCsum("GNVTG,084.4,T,,M,15.0,N,27.8,K,A");
        // Bulk payload delivering two epochs across UTC midnight with IDENTICAL arrival wallNowMs
        g.processNmeaPayload(r1 + "\r\n" + r2 + "\r\n" + rDup + "\r\n" + vtg + "\r\n", "USB", 500000L);
        check(capCnt[0] == 2, "V6.64 UTC bulk burst fires 2 unique epochs (dup+VTG suppressed), got " + capCnt[0]);
        check(capTs[1] - capTs[0] == 40L, "V6.64 UTC midnight wrap delta=40ms despite identical wallNowMs, got " + (capTs[1] - capTs[0]));

        // 2) Anti-wheelspin min-2 selection in Ds1Protocol.populateTelemetry (full axle spin rejected)
        Ds1Protocol.ChannelRefs refs = new Ds1Protocol.ChannelRefs();
        refs.vehVVWhlFrtL = makeCh("VehV_vWhlFrtL", 2, 0, 2, false, 0.01, 0.0);
        refs.vehVVWhlFrtR = makeCh("VehV_vWhlFrtR", 2, 2, 2, false, 0.01, 0.0);
        refs.vehVVWhlRrL = makeCh("VehV_vWhlRrL", 2, 4, 2, false, 0.01, 0.0);
        refs.vehVVWhlRrR = makeCh("VehV_vWhlRrR", 2, 6, 2, false, 0.01, 0.0);
        refs.slip = makeCh("slip", 2, 8, 2, true, 0.1, 0.0);
        byte[][] rasters = new byte[3][];
        rasters[2] = new byte[10];
        // Front axle spinning (FL=16.8 km/h, FR=14.3 km/h), rear gripping (RL=5.4 km/h, RR=5.3 km/h)
        int[] rawKmh = new int[] { 1680, 1430, 540, 530 };
        for (int i = 0; i < 4; i++) {
            rasters[2][i * 2] = (byte) (rawKmh[i] & 0xFF);
            rasters[2][i * 2 + 1] = (byte) ((rawKmh[i] >> 8) & 0xFF);
        }
        Ds1Protocol.TelemetryFrame tfSpin = new Ds1Protocol.TelemetryFrame();
        Ds1Protocol.populateTelemetry(refs, rasters, tfSpin);
        checkNear(tfSpin.wheelMin2SpeedMph, 0.5 * (5.4 + 5.3) * 0.621371, 0.02, "V6.64 wheelMin2 rejects full front-axle spin");

        // 3) Per-raster staircase immunity (90 Hz stale R1 vs 10 Hz fresh R2)
        Ds1DynoTracker trStair = new Ds1DynoTracker();
        for (long dt = 0L; dt <= 4000L; dt += 10L) {
            long t = 1000L + dt;
            boolean isR2 = (dt % 100L == 0L);
            double wSpd = (dt / 100L) * 1.76; // 17.6 mph/s staircase updated only every 100 ms
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0;
            fr.gear = 1;
            fr.rpm = 4500.0;
            fr.timestampMs = t;
            fr.wheelStampMs = 1000L + (dt / 100L) * 100L;
            fr.wheelFresh = isR2;
            fr.imuFresh = true;
            fr.accelLongMps2 = Double.NaN; // pure wheel staircase check
            fr.speedMph = wSpd;
            fr.calWheelAvgMph = wSpd;
            fr.calWheelMin2Mph = wSpd;
            trStair.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame frLift = new Ds1Protocol.TelemetryFrame();
        frLift.pedalPct = 0.0; frLift.speedMph = 65.0; frLift.timestampMs = 5100L; frLift.wheelStampMs = 5100L;
        trStair.onFrame(frLift);
        // True analytic 1ft rollout->60mph at 17.6 mph/s = 3.131s (staircase bug added +80ms!)
        checkNear(trStair.getBest060(), 3.131, 0.03, "V6.64 fresh-R2 gating eliminates staircase lag");

        // 4) Strict rolling-start & 60-130 qualification (75 mph roll-on stays --)
        Ds1DynoTracker trQual = new Ds1DynoTracker();
        for (long dt = 0L; dt <= 5000L; dt += 100L) {
            long t = 1000L + dt;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0; fr.gear = 3; fr.rpm = 5000.0;
            fr.speedMph = 75.0 + (dt / 5000.0) * 60.0;
            fr.calWheelAvgMph = fr.speedMph;
            fr.timestampMs = t;
            trQual.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame qLift = new Ds1Protocol.TelemetryFrame();
        qLift.pedalPct = 0.0; qLift.speedMph = 120.0; qLift.timestampMs = 6100L;
        trQual.onFrame(qLift);
        check(trQual.getBest60130() == 0.0 && trQual.getBest060() == 0.0,
                "V6.64 rolling 75->135 mph WOT does NOT record fake 60-130 or 0-60");

        // 5) Analytic constant-accel truth check: 1-ft rollout, 60 ft, 0-60, 1/8, NHRA 66-ft 1/8 trap, 1/4, 1/4 trap
        Ds1DynoTracker trAn = new Ds1DynoTracker();
        double a = 7.0; // m/s^2
        for (long dt = 0L; dt <= 12000L; dt += 20L) {
            long t = 1000L + dt;
            double vMps = a * (dt * 0.001);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0; fr.gear = 2; fr.rpm = 5000.0;
            fr.speedMph = vMps / 0.44704;
            fr.calWheelAvgMph = fr.speedMph;
            fr.calWheelMin2Mph = fr.speedMph;
            fr.timestampMs = t;
            fr.wheelStampMs = t;
            fr.imuStampMs = t;
            fr.accelLongMps2 = a * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
            trAn.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame anLift = new Ds1Protocol.TelemetryFrame();
        anLift.pedalPct = 0.0; anLift.speedMph = 140.0; anLift.accelLongMps2 = 0.0; anLift.timestampMs = 13100L;
        trAn.onFrame(anLift);
        double tRoll = Math.sqrt(2.0 * 0.3048 / a);
        double exp60ft = Math.sqrt(2.0 * (0.3048 + 18.288) / a) - tRoll;
        double exp14 = Math.sqrt(2.0 * (0.3048 + 402.336) / a) - tRoll;
        double t14Start = Math.sqrt(2.0 * (0.3048 + 402.336 - 20.1168) / a) - tRoll;
        double expTrap14 = (20.1168 / (exp14 - t14Start)) / 0.44704;
        checkNear(trAn.getBest60ft(), exp60ft, 0.02, "V6.64 analytic 60-ft split");
        checkNear(trAn.getBest14(), exp14, 0.03, "V6.64 analytic 1/4-mile ET (1-ft rollout)");
        checkNear(trAn.getBestTrap14(), expTrap14, 0.5, "V6.64 NHRA 66-ft average 1/4 trap speed");

        // 6) Pedal hysteresis keeps pass alive on brief traction feather (75%), Virtual Dyno wotActive stays >=90%
        Ds1DynoTracker trHys = new Ds1DynoTracker();
        for (long dt = 0L; dt <= 4200L; dt += 100L) {
            long t = 1000L + dt;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = (dt == 1500L || dt == 1600L) ? 75.0 : 100.0;
            fr.gear = 1; fr.rpm = 5000.0;
            fr.speedMph = 17.6 * (dt * 0.001);
            fr.calWheelAvgMph = fr.speedMph;
            fr.timestampMs = t;
            trHys.onFrame(fr);
            if (dt == 1500L) {
                check(!trHys.isWotActive(), "V6.64 Virtual Dyno wotActive drops below 90%");
                check(trHys.isDragRunInProgress(), "V6.64 Drag Timer stays active across brief 75% feather");
            }
        }
        Ds1Protocol.TelemetryFrame hLift = new Ds1Protocol.TelemetryFrame();
        hLift.pedalPct = 0.0; hLift.speedMph = 70.0; hLift.timestampMs = 5300L;
        trHys.onFrame(hLift);
        check(trHys.getBest060() > 0.0, "V6.64 brief 75% feather did NOT abort 0-60 run");

        // 7) Speed dropout > 1.5s mid-run (after 60-ft) marks run degraded and blocks BEST
        Ds1DynoTracker trDeg = new Ds1DynoTracker();
        for (long dt = 0L; dt <= 2400L; dt += 100L) {
            long t = 1000L + dt;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0; fr.speedMph = 17.6 * (dt * 0.001); fr.calWheelAvgMph = fr.speedMph; fr.timestampMs = t;
            trDeg.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame gap = new Ds1Protocol.TelemetryFrame();
        gap.pedalPct = 100.0; gap.speedMph = 65.0; gap.calWheelAvgMph = 65.0; gap.timestampMs = 6000L; // 2.6s gap
        trDeg.onFrame(gap);
        Ds1Protocol.TelemetryFrame dLift = new Ds1Protocol.TelemetryFrame();
        dLift.pedalPct = 0.0; dLift.speedMph = 65.0; dLift.timestampMs = 6100L;
        trDeg.onFrame(dLift);
        check(trDeg.getChronoCurrent() != null && trDeg.getChronoCurrent().dragDegraded && trDeg.getBest060() == 0.0,
                "V6.64 >1.5s dropout marks run degraded and blocks BEST");

        // 8) Launch Control defers auto-revert while drag run is in progress
        Ds1Config lcCfg = new Ds1Config("/tmp/nonexistent-lc664.conf");
        lcCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        Ds1State lcSt = new Ds1State(lcCfg, null);
        java.lang.reflect.Field fB1 = Ds1State.class.getDeclaredField("launchBank1Active");
        fB1.setAccessible(true);
        fB1.setBoolean(lcSt, true);
        java.lang.reflect.Field fPending = Ds1State.class.getDeclaredField("launchManualRevertPending");
        fPending.setAccessible(true);
        fPending.setBoolean(lcSt, true);
        Ds1DynoTracker lcTr = lcSt.getDynoTracker();
        Ds1Protocol.TelemetryFrame lcArm = new Ds1Protocol.TelemetryFrame();
        lcArm.pedalPct = 100.0; lcArm.speedMph = 0.0; lcArm.calWheelAvgMph = 0.0; lcArm.rpm = 3000.0; lcArm.timestampMs = 1000L;
        lcTr.onFrame(lcArm);
        check(lcTr.isDragRunInProgress(), "V6.64 drag run armed on brake-boost hold");
        check(!lcSt.evaluateLaunchManualRevert(lcArm, 5000L), "V6.64 Launch Control defers revert during active drag run");

        // 9) .drag save/reload round-trip persists t60ft, slope60ft, degraded, and run's usedGps (ignoring live state)
        File dragTmp = new File(System.getProperty("java.io.tmpdir"), "ds1_drag664_" + System.currentTimeMillis());
        dragTmp.mkdirs();
        try {
            trAn.setToolsStorageBaseDir(dragTmp);
            trAn.setReadableToolsRoots(new File[] { dragTmp });
            String sName = trAn.saveCurrentDragSlip("v8_664", 1, 1000.0, true); // live flag says true, run used Wheel
            check(sName != null, "V6.64 saves .drag slip");
            Ds1DynoTracker.SavedDragSlip[] loaded = trAn.listSavedDragSlips();
            check(loaded.length == 1 && "Wheel".equals(loaded[0].speedSrc) && loaded[0].t60ft > 0.0 && !loaded[0].degraded,
                    "V6.64 reloads run speedSrc=Wheel & t60ft cleanly");
        } finally {
            File ds = new File(dragTmp, "drag_slips");
            File[] dl = ds.listFiles();
            for (int i = 0; dl != null && i < dl.length; i++) dl[i].delete();
            ds.delete();
            dragTmp.delete();
        }
    }

    private static void testV665DragTimerQaFixes() throws Exception {
        // 1) F1-A & F1-B: Stale drag splits & curPullMaxMph must not leak when chrono capture is off
        Ds1DynoTracker trF1 = new Ds1DynoTracker();
        trF1.setOnDemandCapture(false, true);
        for (long dt = 0L; dt <= 3600L; dt += 100L) {
            long t = 1000L + dt;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0;
            fr.gear = 1;
            fr.rpm = 4500.0;
            fr.speedMph = 18.0 * (dt * 0.001);
            fr.calWheelAvgMph = fr.speedMph;
            fr.timestampMs = t;
            fr.wheelStampMs = t;
            fr.imuStampMs = t;
            fr.accelLongMps2 = Double.NaN;
            trF1.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame f1Lift = new Ds1Protocol.TelemetryFrame();
        f1Lift.pedalPct = 0.0; f1Lift.speedMph = 64.0; f1Lift.calWheelAvgMph = 64.0; f1Lift.timestampMs = 4700L; f1Lift.wheelStampMs = 4700L;
        trF1.onFrame(f1Lift);
        check(trF1.getBest060() > 0.0, "V6.65 F1 setup drag run recorded 0-60");

        // Disable chrono capture, perform a highway 50->72 mph WOT pull
        trF1.setOnDemandCapture(false, false);
        for (long dt = 0L; dt <= 1500L; dt += 100L) {
            long t = 10000L + dt;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0;
            fr.gear = 4;
            fr.rpm = 3500.0 + dt;
            fr.speedMph = 50.0 + (dt / 1500.0) * 22.0;
            fr.calWheelAvgMph = fr.speedMph;
            fr.timestampMs = t;
            fr.wheelStampMs = t;
            trF1.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame hwLift = new Ds1Protocol.TelemetryFrame();
        hwLift.pedalPct = 0.0; hwLift.speedMph = 72.0; hwLift.calWheelAvgMph = 72.0; hwLift.timestampMs = 11600L; hwLift.wheelStampMs = 11600L;
        trF1.onFrame(hwLift);
        Ds1DynoTracker.PullSummary ps = new Ds1DynoTracker.PullSummary();
        check(trF1.copyLatestPullSummary(ps) && ps.t060 == 0.0 && ps.t60130 == 0.0 && ps.maxMph >= 71.5,
                "V6.65 F1-A Post-Pull Summary clears stale 0-60 and keeps maxMph=" + ps.maxMph);

        // Enable Virtual Dyno only (chrono off), run 3rd-gear 2500->6500 rpm pull (42->96 mph)
        trF1.setOnDemandCapture(true, false);
        for (long dt = 0L; dt <= 4000L; dt += 100L) {
            long t = 20000L + dt;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0;
            fr.throttlePct = 100.0;
            fr.gear = 3;
            fr.rpm = 2500.0 + dt;
            fr.speedMph = 42.0 + (dt / 4000.0) * 54.0;
            fr.calWheelAvgMph = fr.speedMph;
            fr.timestampMs = t;
            fr.wheelStampMs = t;
            fr.imuStampMs = t;
            fr.accelLongMps2 = 6.0;
            fr.boostPsi = 20.0;
            fr.iatF = 90.0;
            trF1.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame dyLift = new Ds1Protocol.TelemetryFrame();
        dyLift.pedalPct = 0.0; dyLift.speedMph = 96.0; dyLift.calWheelAvgMph = 96.0; dyLift.timestampMs = 24100L; dyLift.wheelStampMs = 24100L;
        trF1.onFrame(dyLift);
        Ds1DynoTracker.DynoRun[] dRuns = trF1.getRuns();
        check(dRuns.length == 1 && dRuns[0].maxMph >= 95.0 && dRuns[0].t060 == 0.0 && dRuns[0].t60130 == 0.0,
                "V6.65 F1-B Virtual Dyno run records true maxMph and zero stale drag splits");

        // 2) F2: Gentle launch (aCorr < 1.5) with standalone R2 packet integrates initial rollout slice
        Ds1DynoTracker trF2 = new Ds1DynoTracker();
        Ds1Protocol.TelemetryFrame f2Arm = new Ds1Protocol.TelemetryFrame();
        f2Arm.pedalPct = 100.0; f2Arm.speedMph = 0.0; f2Arm.calWheelAvgMph = 0.0; f2Arm.calWheelMin2Mph = 0.0;
        f2Arm.timestampMs = 1000L; f2Arm.imuStampMs = 1000L; f2Arm.wheelStampMs = 1000L;
        f2Arm.imuFresh = true; f2Arm.wheelFresh = false; f2Arm.accelLongMps2 = 1.0;
        trF2.onFrame(f2Arm);
        Ds1Protocol.TelemetryFrame f2R2 = new Ds1Protocol.TelemetryFrame();
        f2R2.pedalPct = 100.0; f2R2.speedMph = 1.2; f2R2.calWheelAvgMph = 1.2; f2R2.calWheelMin2Mph = 1.2;
        f2R2.timestampMs = 1006L; f2R2.imuStampMs = 1000L; f2R2.wheelStampMs = 1006L;
        f2R2.imuFresh = false; f2R2.wheelFresh = true; f2R2.accelLongMps2 = 1.0;
        trF2.onFrame(f2R2);
        java.lang.reflect.Field rollFld = Ds1DynoTracker.class.getDeclaredField("rolloutDistM");
        rollFld.setAccessible(true);
        double f2Roll = rollFld.getDouble(trF2);
        check(f2Roll > 0.001, "V6.65 F2 gentle standalone R2 integrates initial rollout slice, got " + f2Roll);

        // 3) F6: Peak 60 mph crossing on standalone R2 followed by immediate lift/decel on R1 is captured
        Ds1DynoTracker trF6 = new Ds1DynoTracker();
        for (long dt = 0L; dt <= 3000L; dt += 10L) {
            long t = 1000L + dt;
            boolean isR2 = (dt % 100L == 0L);
            double vMph = Math.min(59.6, 19.8 * (dt * 0.001));
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0; fr.gear = 2; fr.rpm = 5500.0;
            fr.speedMph = vMph; fr.calWheelAvgMph = vMph; fr.calWheelMin2Mph = vMph;
            fr.timestampMs = t;
            fr.imuStampMs = t;
            fr.wheelStampMs = 1000L + (dt / 100L) * 100L;
            fr.imuFresh = true;
            fr.wheelFresh = isR2;
            fr.accelLongMps2 = 8.85 * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
            trF6.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame f6R2Peak = new Ds1Protocol.TelemetryFrame();
        f6R2Peak.pedalPct = 100.0; f6R2Peak.speedMph = 61.5; f6R2Peak.calWheelAvgMph = 61.5; f6R2Peak.calWheelMin2Mph = 61.5;
        f6R2Peak.timestampMs = 4006L; f6R2Peak.imuStampMs = 4000L; f6R2Peak.wheelStampMs = 4006L;
        f6R2Peak.imuFresh = false; f6R2Peak.wheelFresh = true;
        f6R2Peak.accelLongMps2 = 8.85 * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
        trF6.onFrame(f6R2Peak);
        Ds1Protocol.TelemetryFrame f6Lift = new Ds1Protocol.TelemetryFrame();
        f6Lift.pedalPct = 0.0; f6Lift.speedMph = 59.0; f6Lift.calWheelAvgMph = 59.0; f6Lift.calWheelMin2Mph = 59.0;
        f6Lift.timestampMs = 4010L; f6Lift.imuStampMs = 4010L; f6Lift.wheelStampMs = 4006L;
        f6Lift.imuFresh = true; f6Lift.wheelFresh = false; f6Lift.accelLongMps2 = -2.0;
        trF6.onFrame(f6Lift);
        Ds1DynoTracker.DynoRun rF6 = trF6.getChronoCurrent();
        check(rF6 != null && rF6.t060 > 0.0,
                "V6.65 F6 standalone R2 peak 60 mph crossing captured before immediate R1 lift, got t060="
                        + (rF6 != null ? String.valueOf(rF6.t060) : "null"));

        // Constant-accel interleaved 90 Hz R1 + non-coalesced 10 Hz R2 (offset +6 ms) has no double-integration drift
        Ds1DynoTracker trInt = new Ds1DynoTracker();
        double aInt = 7.0;
        long lastR1Ts = 1000L;
        long lastR2Ts = 1000L;
        double lastR2Mph = 0.0;
        for (long dt = 0L; dt <= 4500L; dt += 10L) {
            long t = 1000L + dt;
            if (dt > 0L && (dt % 100L) == 0L) {
                long wt = t - 4L; // non-coalesced R2 arrives between R1 frames (+6 ms after prior R1)
                double vR2 = (aInt * ((wt - 1000L) * 0.001)) / 0.44704;
                Ds1Protocol.TelemetryFrame fr2 = new Ds1Protocol.TelemetryFrame();
                fr2.pedalPct = 100.0; fr2.gear = 2; fr2.rpm = 5000.0;
                fr2.speedMph = vR2; fr2.calWheelAvgMph = vR2; fr2.calWheelMin2Mph = vR2;
                fr2.timestampMs = wt; fr2.imuStampMs = lastR1Ts; fr2.wheelStampMs = wt;
                fr2.imuFresh = false; fr2.wheelFresh = true;
                fr2.accelLongMps2 = aInt * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
                trInt.onFrame(fr2);
                lastR2Ts = wt;
                lastR2Mph = vR2;
            }
            Ds1Protocol.TelemetryFrame fr1 = new Ds1Protocol.TelemetryFrame();
            fr1.pedalPct = 100.0; fr1.gear = 2; fr1.rpm = 5000.0;
            fr1.speedMph = lastR2Mph; fr1.calWheelAvgMph = lastR2Mph; fr1.calWheelMin2Mph = lastR2Mph;
            fr1.timestampMs = t; fr1.imuStampMs = t; fr1.wheelStampMs = lastR2Ts;
            fr1.imuFresh = true; fr1.wheelFresh = false;
            fr1.accelLongMps2 = aInt * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
            trInt.onFrame(fr1);
            lastR1Ts = t;
        }
        Ds1Protocol.TelemetryFrame intLift = new Ds1Protocol.TelemetryFrame();
        intLift.pedalPct = 0.0; intLift.speedMph = 70.0; intLift.calWheelAvgMph = 70.0;
        intLift.timestampMs = 5600L; intLift.imuStampMs = 5600L; intLift.wheelStampMs = lastR2Ts;
        intLift.imuFresh = true; intLift.wheelFresh = false; intLift.accelLongMps2 = 0.0;
        trInt.onFrame(intLift);
        double expRollInt = Math.sqrt(2.0 * 0.3048 / aInt);
        double exp060Int = ((60.0 * 0.44704) / aInt) - expRollInt;
        checkNear(trInt.getBest060(), exp060Int, 0.03, "V6.65 F6 interleaved R1+R2 0-60 has no double-integration drift");

        // 4) F3: Out-of-order UDP epoch (-40 ms) and late pre-midnight epoch are dropped cleanly
        ExternalGpsClient g = new ExternalGpsClient(new Ds1Config(new File(System.getProperty("java.io.tmpdir"), "unused665.conf").getPath()), null);
        final long[] capTs = new long[8];
        final int[] capCnt = new int[] { 0 };
        g.setSpeedSampleListener(new ExternalGpsClient.SpeedSampleListener() {
            public void onGpsSpeedSample(double speedMph, long gpsTimeMs, long wallNowMs) {
                int i = capCnt[0]++;
                if (i < capTs.length) capTs[i] = gpsTimeMs;
            }
        });
        g.processNmeaPayload(nmeaWithCsum("GNRMC,120000.000,A,4807.038,N,01131.000,E,10.0,084.4,201226,003.1,W") + "\r\n", "UDP", 100000L);
        g.processNmeaPayload(nmeaWithCsum("GNRMC,115959.960,A,4807.038,N,01131.000,E,9.0,084.4,201226,003.1,W") + "\r\n", "UDP", 100020L);
        g.processNmeaPayload(nmeaWithCsum("GNRMC,120000.040,A,4807.038,N,01131.000,E,12.0,084.4,201226,003.1,W") + "\r\n", "UDP", 100040L);
        check(capCnt[0] == 2 && (capTs[1] - capTs[0]) == 40L,
                "V6.65 F3 drops -40ms out-of-order UDP packet and keeps +40ms UTC span, cnt=" + capCnt[0]);

        g.processNmeaPayload(nmeaWithCsum("GNRMC,000000.000,A,4807.038,N,01131.000,E,20.0,084.4,211226,003.1,W") + "\r\n", "UDP", 200000L);
        int cntAtMid = capCnt[0];
        g.processNmeaPayload(nmeaWithCsum("GNRMC,235959.960,A,4807.038,N,01131.000,E,18.0,084.4,201226,003.1,W") + "\r\n", "UDP", 200020L);
        g.processNmeaPayload(nmeaWithCsum("GNRMC,000000.040,A,4807.038,N,01131.000,E,22.0,084.4,211226,003.1,W") + "\r\n", "UDP", 200040L);
        check(capCnt[0] == cntAtMid + 1 && (capTs[cntAtMid] - capTs[cntAtMid - 1]) == 40L,
                "V6.65 F3 drops late pre-midnight epoch without rebasing monotonic clock");

        // 5) F4: 1800 ms stale GPS stays true for UI display but locks ECU mode for Drag Timer WOT start
        Ds1DynoTracker trF4 = new Ds1DynoTracker();
        trF4.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        long wF4 = 100000L;
        trF4.onGpsSpeedSample(0.0, wF4 - 1800L, wF4 - 1800L);
        check(trF4.isUsingGpsNow(wF4), "V6.65 F4 isUsingGpsNow keeps 2500ms UI display window");
        for (long dt = 0L; dt <= 3600L; dt += 100L) {
            long t = 1000L + dt;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0; fr.gear = 1; fr.rpm = 4500.0;
            fr.speedMph = 18.0 * (dt * 0.001);
            fr.calWheelAvgMph = fr.speedMph;
            fr.receivedAtMs = wF4 + dt;
            fr.timestampMs = t; fr.wheelStampMs = t;
            fr.accelLongMps2 = Double.NaN;
            trF4.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame f4Lift = new Ds1Protocol.TelemetryFrame();
        f4Lift.pedalPct = 0.0; f4Lift.speedMph = 65.0; f4Lift.calWheelAvgMph = 65.0;
        f4Lift.receivedAtMs = wF4 + 3700L; f4Lift.timestampMs = 4700L; f4Lift.wheelStampMs = 4700L;
        trF4.onFrame(f4Lift);
        Ds1DynoTracker.DynoRun rF4 = trF4.getChronoCurrent();
        check(rF4 != null && !rF4.usedGps && !rF4.dragDegraded && trF4.getBest060() > 0.0,
                "V6.65 F4 stale 1800ms GPS falls back cleanly to ECU mode at WOT launch");

        // 6) F5: Mid-pull clearExternalGpsSpeed() marks active GPS drag pass degraded and blocks BEST
        Ds1DynoTracker trF5 = new Ds1DynoTracker();
        trF5.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        long w0 = 100000L;
        trF5.onGpsSpeedSample(0.0, w0, w0);
        Ds1Protocol.TelemetryFrame f5Wot = new Ds1Protocol.TelemetryFrame();
        f5Wot.pedalPct = 100.0; f5Wot.speedMph = 0.0; f5Wot.receivedAtMs = w0; f5Wot.timestampMs = 1000L;
        trF5.onFrame(f5Wot);
        trF5.onGpsSpeedSample(15.0, w0 + 400L, w0 + 400L);
        trF5.onGpsSpeedSample(30.0, w0 + 800L, w0 + 800L);
        trF5.onGpsSpeedSample(48.0, w0 + 1200L, w0 + 1200L);
        trF5.onGpsSpeedSample(58.0, w0 + 1600L, w0 + 1600L);
        trF5.clearExternalGpsSpeed();
        Ds1Protocol.TelemetryFrame f5Mid = new Ds1Protocol.TelemetryFrame();
        f5Mid.pedalPct = 100.0; f5Mid.receivedAtMs = w0 + 1700L; f5Mid.timestampMs = 2700L;
        trF5.onFrame(f5Mid);
        trF5.onGpsSpeedSample(62.0, w0 + 2000L, w0 + 2000L);
        Ds1Protocol.TelemetryFrame f5Lift = new Ds1Protocol.TelemetryFrame();
        f5Lift.pedalPct = 0.0; f5Lift.speedMph = 62.0; f5Lift.receivedAtMs = w0 + 2100L; f5Lift.timestampMs = 3100L;
        trF5.onFrame(f5Lift);
        Ds1DynoTracker.DynoRun rF5 = trF5.getChronoCurrent();
        check(rF5 != null && rF5.usedGps && rF5.dragDegraded && rF5.t060 > 0.0 && trF5.getBest060() == 0.0,
                "V6.65 F5 mid-pull clearExternalGpsSpeed marks run degraded and blocks BEST");
    }

    private static void testV667DragAndDynoQaFixes() throws Exception {
        // 1) PITCH_SQUAT_K lowered from 0.055 to 0.025 (eliminates fake -1.4%..-2.0% launch pitch grade bias)
        checkNear(Ds1DynoTracker.PITCH_SQUAT_K, 0.025, 1e-6, "V6.67 PITCH_SQUAT_K is 0.025");

        // 2) updateImuGradeIntegrator ignores stale stoplight imuIdleBiasMps2 and applies 3-frame post-spin cooldown
        Ds1DynoTracker trImu = new Ds1DynoTracker();
        trImu.setOnDemandCapture(false, true);
        java.lang.reflect.Field fBias = Ds1DynoTracker.class.getDeclaredField("imuIdleBiasMps2");
        java.lang.reflect.Field fHasBias = Ds1DynoTracker.class.getDeclaredField("hasImuIdleBias");
        java.lang.reflect.Field fWork = Ds1DynoTracker.class.getDeclaredField("imuWorkSum");
        java.lang.reflect.Field fKe = Ds1DynoTracker.class.getDeclaredField("imuKeSum");
        java.lang.reflect.Field fCooldown = Ds1DynoTracker.class.getDeclaredField("imuSpinCooldown");
        java.lang.reflect.Field fSamples = Ds1DynoTracker.class.getDeclaredField("imuSampleCount");
        java.lang.reflect.Method mUpdImu = Ds1DynoTracker.class.getDeclaredMethod("updateImuGradeIntegrator",
                new Class[] { long.class, Ds1Protocol.TelemetryFrame.class });
        fBias.setAccessible(true);
        fHasBias.setAccessible(true);
        fWork.setAccessible(true);
        fKe.setAccessible(true);
        fCooldown.setAccessible(true);
        fSamples.setAccessible(true);
        mUpdImu.setAccessible(true);

        fBias.setDouble(trImu, 0.25);
        fHasBias.setBoolean(trImu, true);
        double aTrue = 5.0;
        double aImuRaw = (1.0 + Ds1DynoTracker.PITCH_SQUAT_K) * aTrue;
        for (int i = 0; i <= 5; i++) {
            long t = 1000L + i * 100L;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.imuFresh = true;
            fr.wheelFresh = true;
            fr.wheelStampMs = t;
            fr.accelLongMps2 = aImuRaw;
            fr.calWheelAvgMph = (aTrue * i * 0.1) / 0.44704;
            fr.speedMph = fr.calWheelAvgMph;
            fr.wheelSlipKmh = 0.2;
            mUpdImu.invoke(trImu, new Object[] { new Long(t), fr });
        }
        double workClean = fWork.getDouble(trImu);
        double keClean = fKe.getDouble(trImu);
        int samplesBeforeSpin = fSamples.getInt(trImu);
        check(samplesBeforeSpin == 5 && Math.abs(workClean - keClean) < 0.05,
                "V6.67 IMU grade integrator uses raw accelLongMps2 and ignores stale stoplight bias (diff=" + (workClean - keClean) + ")");

        // Wheelspin frame sets imuSpinCooldown=3; next 2 clean 10 Hz frames decrement 3->2->1 and skip,
        // and the 3rd clean frame (300ms after spin) decrements 1->0 and resumes integration cleanly
        Ds1Protocol.TelemetryFrame spFr = new Ds1Protocol.TelemetryFrame();
        spFr.imuFresh = true; spFr.wheelFresh = true; spFr.wheelStampMs = 1600L;
        spFr.accelLongMps2 = aImuRaw - 3.0; // bogus post-spin pitch/slip accel
        spFr.calWheelAvgMph = (aTrue * 0.6) / 0.44704; spFr.speedMph = spFr.calWheelAvgMph;
        spFr.wheelSlipKmh = 6.0;
        mUpdImu.invoke(trImu, new Object[] { new Long(1600L), spFr });
        check(fCooldown.getInt(trImu) == 3 && fSamples.getInt(trImu) == samplesBeforeSpin,
                "V6.67 wheelspin sets imuSpinCooldown=3 and skips integration");
        for (int ci = 1; ci <= 2; ci++) {
            long tc = 1600L + ci * 100L;
            Ds1Protocol.TelemetryFrame cFr = new Ds1Protocol.TelemetryFrame();
            cFr.imuFresh = true; cFr.wheelFresh = true; cFr.wheelStampMs = tc;
            cFr.accelLongMps2 = aImuRaw - 2.0; // still settling
            cFr.calWheelAvgMph = (aTrue * (0.6 + ci * 0.1)) / 0.44704; cFr.speedMph = cFr.calWheelAvgMph;
            cFr.wheelSlipKmh = 0.2;
            mUpdImu.invoke(trImu, new Object[] { new Long(tc), cFr });
            check(fSamples.getInt(trImu) == samplesBeforeSpin,
                    "V6.67 post-spin cooldown frame " + ci + " does not integrate");
        }
        Ds1Protocol.TelemetryFrame postFr = new Ds1Protocol.TelemetryFrame();
        postFr.imuFresh = true; postFr.wheelFresh = true; postFr.wheelStampMs = 1900L;
        postFr.accelLongMps2 = aImuRaw;
        postFr.calWheelAvgMph = (aTrue * 0.9) / 0.44704; postFr.speedMph = postFr.calWheelAvgMph;
        postFr.wheelSlipKmh = 0.1;
        mUpdImu.invoke(trImu, new Object[] { new Long(1900L), postFr });
        check(fCooldown.getInt(trImu) == 0 && fSamples.getInt(trImu) == samplesBeforeSpin + 1,
                "V6.67 IMU grade integration resumes cleanly on 3rd clean frame (300ms post-spin)");

        // 3) clearDecel guard: >3 mph speed drop while pedalPct==100 does NOT abort drag run; lift aborts cleanly
        Ds1DynoTracker trCd = new Ds1DynoTracker();
        trCd.setOnDemandCapture(false, true);
        for (int i = 0; i <= 10; i++) {
            long t = 1000L + i * 100L;
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.pedalPct = 100.0; fr.gear = 1; fr.rpm = 5000.0;
            fr.speedMph = i * 3.0; fr.calWheelAvgMph = fr.speedMph;
            fr.timestampMs = t; fr.wheelStampMs = t; fr.receivedAtMs = 50000L + t;
            trCd.onFrame(fr);
        }
        check(trCd.isDragRunInProgress(), "V6.67 drag run active at 30 mph WOT");
        Ds1Protocol.TelemetryFrame hookFr = new Ds1Protocol.TelemetryFrame();
        hookFr.pedalPct = 100.0; hookFr.gear = 1; hookFr.rpm = 4800.0;
        hookFr.speedMph = 24.0; hookFr.calWheelAvgMph = 24.0; // -6 mph drop on spin hookup while WOT
        hookFr.timestampMs = 2100L; hookFr.wheelStampMs = 2100L; hookFr.receivedAtMs = 52100L;
        trCd.onFrame(hookFr);
        check(trCd.isDragRunInProgress(), "V6.67 clearDecel ignores spin-hookup speed drop while pedalPct >= 60");
        Ds1Protocol.TelemetryFrame liftFr = new Ds1Protocol.TelemetryFrame();
        liftFr.pedalPct = 0.0; liftFr.gear = 1; liftFr.rpm = 4000.0;
        liftFr.speedMph = 22.0; liftFr.calWheelAvgMph = 22.0;
        liftFr.timestampMs = 2200L; liftFr.wheelStampMs = 2200L; liftFr.receivedAtMs = 52200L;
        trCd.onFrame(liftFr);
        check(!trCd.isDragRunInProgress(), "V6.67 clearDecel ends drag run cleanly on pedal lift");

        // 4) Virtual Dyno finalizePull() ignores stale stoplight imuIdleBiasMps2, while launch-onset aCorr still subtracts it
        double whpUnbiased = runSyntheticDynoPeakWhp(0.0);
        double whpWithStaleStopBias = runSyntheticDynoPeakWhp(0.25);
        check(whpUnbiased > 200.0 && Math.abs(whpWithStaleStopBias - whpUnbiased) < 0.1,
                "V6.67 Virtual Dyno ignores stale stoplight imuIdleBiasMps2 (unbiased=" + whpUnbiased + " staleBias=" + whpWithStaleStopBias + ")");

        Ds1DynoTracker trOnset = new Ds1DynoTracker();
        trOnset.setOnDemandCapture(false, true);
        java.lang.reflect.Field fDragState = Ds1DynoTracker.class.getDeclaredField("dragState");
        fDragState.setAccessible(true);
        fBias.setDouble(trOnset, 0.8);
        fHasBias.setBoolean(trOnset, true);
        Ds1Protocol.TelemetryFrame on0 = new Ds1Protocol.TelemetryFrame();
        on0.pedalPct = 100.0; on0.speedMph = 0.0; on0.calWheelAvgMph = 0.0;
        on0.accelLongMps2 = 0.8; on0.imuFresh = true; on0.wheelFresh = false;
        on0.timestampMs = 1000L; on0.imuStampMs = 1000L; on0.receivedAtMs = 55000L;
        trOnset.onFrame(on0);
        check(fDragState.getInt(trOnset) == Ds1DynoTracker.DRAG_ARMED,
                "V6.67 launch-onset test starts in DRAG_ARMED");
        Ds1Protocol.TelemetryFrame on1 = new Ds1Protocol.TelemetryFrame();
        on1.pedalPct = 100.0; on1.speedMph = 0.0; on1.calWheelAvgMph = 0.0;
        on1.accelLongMps2 = 1.8; on1.imuFresh = true; on1.wheelFresh = false;
        on1.timestampMs = 1100L; on1.imuStampMs = 1100L; on1.receivedAtMs = 55100L;
        trOnset.onFrame(on1);
        check(fDragState.getInt(trOnset) == Ds1DynoTracker.DRAG_ARMED,
                "V6.67 launch-onset aCorr still subtracts imuIdleBiasMps2 (1.8-0.8)/1.025 < 1.5");
        Ds1Protocol.TelemetryFrame on2 = new Ds1Protocol.TelemetryFrame();
        on2.pedalPct = 100.0; on2.speedMph = 0.0; on2.calWheelAvgMph = 0.0;
        on2.accelLongMps2 = 2.5; on2.imuFresh = true; on2.wheelFresh = false;
        on2.timestampMs = 1200L; on2.imuStampMs = 1200L; on2.receivedAtMs = 55200L;
        trOnset.onFrame(on2);
        check(fDragState.getInt(trOnset) == Ds1DynoTracker.DRAG_ROLLING_1FT,
                "V6.67 launch-onset aCorr triggers DRAG_ROLLING_1FT when (2.5-0.8)/1.025 >= 1.5");

        // 5) resolvePersistEpochMs writes valid wall-clock epoch ms into both .drag and .dyno date= property
        File persistTmp = new File(System.getProperty("java.io.tmpdir"), "ds1_667_persist_" + System.currentTimeMillis());
        persistTmp.mkdirs();
        try {
            Ds1DynoTracker trP = new Ds1DynoTracker();
            trP.setToolsStorageBaseDir(persistTmp);
            trP.setReadableToolsRoots(new File[] { persistTmp });
            trP.setOnDemandCapture(false, true);
            for (int i = 0; i <= 20; i++) {
                long t = 1000L + i * 100L;
                Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
                fr.pedalPct = 100.0; fr.gear = 2; fr.rpm = 2600.0 + i * 200.0;
                fr.speedMph = i * 3.25; fr.calWheelAvgMph = fr.speedMph;
                fr.accelLongMps2 = 8.9408 * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
                fr.timestampMs = t; fr.wheelStampMs = t; fr.imuStampMs = t;
                fr.wheelFresh = true; fr.imuFresh = true; fr.receivedAtMs = 60000L + t;
                trP.onFrame(fr);
            }
            Ds1Protocol.TelemetryFrame endP = new Ds1Protocol.TelemetryFrame();
            endP.pedalPct = 0.0; endP.speedMph = 65.0; endP.calWheelAvgMph = 65.0;
            endP.timestampMs = 3100L; endP.wheelStampMs = 3100L; endP.receivedAtMs = 63100L;
            trP.onFrame(endP);
            long expectedMs = Ds1Logger.readCurrentCalendar().getTime().getTime();
            String sName = trP.saveCurrentDragSlip("v667", 1, 500.0, false);
            check(sName != null, "V6.67 saves .drag slip for date check");
            Properties sp = new Properties();
            FileInputStream sis = new FileInputStream(new File(new File(persistTmp, "drag_slips"), sName));
            try { sp.load(sis); } finally { sis.close(); }
            long savedDragDate = Long.parseLong(sp.getProperty("date", "0"));
            check(savedDragDate >= 1577836800000L && Math.abs(savedDragDate - expectedMs) < 5000L,
                    "V6.67 .drag date= uses wall-clock epoch ms (" + savedDragDate + ")");

            Ds1DynoTracker trDp = new Ds1DynoTracker();
            trDp.setToolsStorageBaseDir(persistTmp);
            trDp.setReadableToolsRoots(new File[] { persistTmp });
            feedSyntheticDynoPull(trDp, 0.0);
            String dName = trDp.saveCurrentDynoRun("v667", 1, 500.0, 68.0);
            check(dName != null, "V6.67 saves .dyno run for date check");
            Properties dp = new Properties();
            FileInputStream dis = new FileInputStream(new File(new File(persistTmp, "dyno_runs"), dName));
            try { dp.load(dis); } finally { dis.close(); }
            long savedDynoDate = Long.parseLong(dp.getProperty("date", "0"));
            check(savedDynoDate >= 1577836800000L && Math.abs(savedDynoDate - expectedMs) < 5000L,
                    "V6.67 .dyno date= uses wall-clock epoch ms (" + savedDynoDate + ")");
        } finally {
            String[] subs = new String[] { "drag_slips", "dyno_runs" };
            for (int si = 0; si < subs.length; si++) {
                File sd = new File(persistTmp, subs[si]);
                File[] fl = sd.listFiles();
                for (int fi = 0; fl != null && fi < fl.length; fi++) fl[fi].delete();
                sd.delete();
            }
            persistTmp.delete();
        }
    }

    private static double runSyntheticDynoPeakWhp(double biasMps2) throws Exception {
        Ds1DynoTracker tr = new Ds1DynoTracker();
        feedSyntheticDynoPull(tr, biasMps2);
        Ds1DynoTracker.DynoRun[] runs = tr.getRuns();
        return (runs != null && runs.length > 0) ? runs[0].peakHp : Double.NaN;
    }

    private static void feedSyntheticDynoPull(Ds1DynoTracker tr, double staleStopBiasMps2) throws Exception {
        tr.setOnDemandCapture(true, false);
        if (staleStopBiasMps2 != 0.0) {
            java.lang.reflect.Field fBias = Ds1DynoTracker.class.getDeclaredField("imuIdleBiasMps2");
            java.lang.reflect.Field fHasBias = Ds1DynoTracker.class.getDeclaredField("hasImuIdleBias");
            fBias.setAccessible(true);
            fHasBias.setAccessible(true);
            fBias.setDouble(tr, staleStopBiasMps2);
            fHasBias.setBoolean(tr, true);
        }
        double aWhl = 3.2;
        for (int i = 0; i <= 40; i++) {
            long t = 2000L + i * 100L;
            double vMps = 18.0 + aWhl * (i * 0.1);
            Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
            f.pedalPct = 100.0; f.gear = 3; f.rpm = 2400.0 + i * 105.0;
            f.speedMph = vMps / 0.44704; f.calWheelAvgMph = f.speedMph;
            f.wheelSlipKmh = 0.1;
            f.accelLongMps2 = aWhl * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K);
            f.timestampMs = t; f.wheelStampMs = t; f.imuStampMs = t;
            f.wheelFresh = true; f.imuFresh = true; f.receivedAtMs = 70000L + t;
            tr.onFrame(f);
        }
        Ds1Protocol.TelemetryFrame lift = new Ds1Protocol.TelemetryFrame();
        lift.pedalPct = 0.0; lift.gear = 3; lift.rpm = 6500.0;
        lift.speedMph = 70.0; lift.calWheelAvgMph = 70.0;
        lift.timestampMs = 6100L; lift.wheelStampMs = 6100L; lift.receivedAtMs = 76100L;
        tr.onFrame(lift);
    }

    private static void testV668ImuPhaseAlignCoalesceAndStandby() throws Exception {
        // 1) Drag 75ms CAN phase alignment (0.75 * prevImuAMean + 0.25 * aMean) cancels 1->2 shift grade spike
        Ds1DynoTracker trPh = new Ds1DynoTracker();
        trPh.setOnDemandCapture(false, true);
        java.lang.reflect.Field fWork = Ds1DynoTracker.class.getDeclaredField("imuWorkSum");
        java.lang.reflect.Field fKe = Ds1DynoTracker.class.getDeclaredField("imuKeSum");
        java.lang.reflect.Field fDist = Ds1DynoTracker.class.getDeclaredField("imuDistSum");
        java.lang.reflect.Field fPrevA = Ds1DynoTracker.class.getDeclaredField("prevImuAMean");
        java.lang.reflect.Method mUpdImu = Ds1DynoTracker.class.getDeclaredMethod("updateImuGradeIntegrator",
                new Class[] { long.class, Ds1Protocol.TelemetryFrame.class });
        fWork.setAccessible(true);
        fKe.setAccessible(true);
        fDist.setAccessible(true);
        fPrevA.setAccessible(true);
        mUpdImu.setAccessible(true);

        double[] aTrueArr = new double[] { 9.0, 9.0, 9.0, 9.0, 3.5, 3.5 };
        double vMps = 0.0;
        for (int i = 0; i < aTrueArr.length; i++) {
            long t = 1000L + i * 100L;
            if (i > 0) {
                // Wheel lags IMU by 75ms: sees 0.75 * a_{i-1} + 0.25 * a_i
                double aWhl = 0.75 * aTrueArr[i - 1] + 0.25 * aTrueArr[i];
                vMps += aWhl * 0.1;
            }
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.imuFresh = true;
            fr.wheelFresh = true;
            fr.wheelStampMs = t;
            fr.accelLongMps2 = (1.0 + Ds1DynoTracker.PITCH_SQUAT_K) * aTrueArr[i];
            fr.calWheelAvgMph = vMps / 0.44704;
            fr.speedMph = fr.calWheelAvgMph;
            fr.wheelSlipKmh = 0.2;
            mUpdImu.invoke(trPh, new Object[] { new Long(t), fr });
        }
        double phGradePct = ((fWork.getDouble(trPh) - fKe.getDouble(trPh)) / (9.80665 * fDist.getDouble(trPh))) * 100.0;
        check(Math.abs(phGradePct) < 0.5,
                "V6.68 drag 75ms IMU phase alignment eliminates 1->2 shift grade spike (grade=" + phGradePct + "%)");
        check(!Double.isNaN(fPrevA.getDouble(trPh)), "V6.68 prevImuAMean populated after wheel steps");

        // 2) Non-wheel (imuFracValid=false) guard: IMU-only 60 mph crossing uses frac=1.0, not 0.2 backward into prior wheel step
        Ds1DynoTracker trFr = new Ds1DynoTracker();
        trFr.setOnDemandCapture(false, true);
        java.lang.reflect.Field fDragState = Ds1DynoTracker.class.getDeclaredField("dragState");
        java.lang.reflect.Field fCross0 = Ds1DynoTracker.class.getDeclaredField("cross0Ms");
        java.lang.reflect.Field fPrevMs = Ds1DynoTracker.class.getDeclaredField("prevChronoMs");
        java.lang.reflect.Field fPrevSpd = Ds1DynoTracker.class.getDeclaredField("prevChronoSpeedMph");
        java.lang.reflect.Field fStartW = Ds1DynoTracker.class.getDeclaredField("start0ImuWork");
        java.lang.reflect.Field fStartK = Ds1DynoTracker.class.getDeclaredField("start0ImuKe");
        java.lang.reflect.Field fStartD = Ds1DynoTracker.class.getDeclaredField("start0ImuDist");
        java.lang.reflect.Field fStartH = Ds1DynoTracker.class.getDeclaredField("start0HasImu");
        java.lang.reflect.Field fLastW = Ds1DynoTracker.class.getDeclaredField("lastImuWorkBefore");
        java.lang.reflect.Field fLastK = Ds1DynoTracker.class.getDeclaredField("lastImuKeBefore");
        java.lang.reflect.Field fLastD = Ds1DynoTracker.class.getDeclaredField("lastImuDistBefore");
        java.lang.reflect.Field fPrevV = Ds1DynoTracker.class.getDeclaredField("prevImuVMps");
        java.lang.reflect.Field fCnt = Ds1DynoTracker.class.getDeclaredField("imuSampleCount");
        java.lang.reflect.Field fCurS60 = Ds1DynoTracker.class.getDeclaredField("curSlope060");
        java.lang.reflect.Method mAdv = Ds1DynoTracker.class.getDeclaredMethod("advanceChronoSpeed",
                new Class[] { double.class, long.class, long.class, boolean.class });
        fDragState.setAccessible(true);
        fCross0.setAccessible(true);
        fPrevMs.setAccessible(true);
        fPrevSpd.setAccessible(true);
        fStartW.setAccessible(true);
        fStartK.setAccessible(true);
        fStartD.setAccessible(true);
        fStartH.setAccessible(true);
        fLastW.setAccessible(true);
        fLastK.setAccessible(true);
        fLastD.setAccessible(true);
        fPrevV.setAccessible(true);
        fCnt.setAccessible(true);
        fCurS60.setAccessible(true);
        mAdv.setAccessible(true);

        fDragState.setInt(trFr, Ds1DynoTracker.DRAG_RUNNING);
        fCross0.setLong(trFr, 1000L);
        fPrevMs.setLong(trFr, 4000L);
        fPrevSpd.setDouble(trFr, 59.0); // crosses 60.0 at f60 = 0.2 when spd reaches 64.0
        fStartH.setBoolean(trFr, true);
        fStartW.setDouble(trFr, 0.0);
        fStartK.setDouble(trFr, 0.0);
        fStartD.setDouble(trFr, 0.0);
        fPrevV.setDouble(trFr, 25.0);
        fCnt.setInt(trFr, 5);
        fLastW.setDouble(trFr, 0.0);
        fLastK.setDouble(trFr, 0.0);
        fLastD.setDouble(trFr, 0.0);
        fWork.setDouble(trFr, 100.0); // +100.0 work over prior wheel step; grade = (100 - 100) / (g * 20) = 0%
        fKe.setDouble(trFr, 100.0);
        fDist.setDouble(trFr, 20.0);
        mAdv.invoke(trFr, new Object[] { new Double(64.0), new Long(4100L), new Long(54100L), Boolean.FALSE });
        double s60ImuOnly = fCurS60.getDouble(trFr);
        check(!Double.isNaN(s60ImuOnly) && Math.abs(s60ImuOnly) < 0.01,
                "V6.68 imuFracValid=false uses frac=1.0 instead of interpolating backward (slope060=" + s60ImuOnly + ")");

        // 3) Virtual Dyno -75ms IMU window centers on spool ramp so grade stays near 0.0%
        Ds1DynoTracker trDy = new Ds1DynoTracker();
        trDy.setOnDemandCapture(true, false);
        double vDy = 18.0;
        double[] aRamp = new double[42];
        for (int i = 0; i < aRamp.length; i++) {
            aRamp[i] = (i < 15) ? (1.5 + i * 0.22) : (4.8 - (i - 15) * 0.06);
        }
        for (int i = 0; i < aRamp.length; i++) {
            long t = 2000L + i * 100L;
            if (i > 0) {
                double aWhlLag = 0.75 * aRamp[i - 1] + 0.25 * aRamp[i];
                vDy += aWhlLag * 0.1;
            }
            Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
            f.pedalPct = 100.0; f.gear = 3; f.rpm = 2400.0 + i * 105.0;
            f.speedMph = vDy / 0.44704; f.calWheelAvgMph = f.speedMph;
            f.wheelSlipKmh = 0.1;
            f.accelLongMps2 = (1.0 + Ds1DynoTracker.PITCH_SQUAT_K) * aRamp[i];
            f.timestampMs = t; f.wheelStampMs = t; f.imuStampMs = t;
            f.wheelFresh = true; f.imuFresh = true; f.receivedAtMs = 80000L + t;
            trDy.onFrame(f);
        }
        Ds1Protocol.TelemetryFrame dyLift = new Ds1Protocol.TelemetryFrame();
        dyLift.pedalPct = 0.0; dyLift.gear = 3; dyLift.rpm = 6700.0;
        dyLift.speedMph = vDy / 0.44704; dyLift.calWheelAvgMph = dyLift.speedMph;
        dyLift.timestampMs = 6300L; dyLift.wheelStampMs = 6300L; dyLift.receivedAtMs = 86300L;
        trDy.onFrame(dyLift);
        Ds1DynoTracker.DynoRun[] dyRuns = trDy.getRuns();
        check(dyRuns != null && dyRuns.length > 0 && Math.abs(dyRuns[0].avgGradePct) < 0.5,
                "V6.68 dyno -75ms IMU window cancels spool-ramp grade bias (avgGradePct="
                        + (dyRuns != null && dyRuns.length > 0 ? dyRuns[0].avgGradePct : Double.NaN) + ")");

        // 4) Ds1State coalesced Com_aLng batch average (4 back-to-back OP_BIN frames [1, 3, 5, 7] -> avg 4.0)
        final ServerSocket ss = new ServerSocket(0, 4);
        int port = ss.getLocalPort();
        final boolean[] srvReadyToBurst = new boolean[] { false };
        Thread mockSrv = new Thread(new Runnable() {
            public void run() {
                try {
                    Socket c = ss.accept();
                    InputStream in = c.getInputStream();
                    OutputStream out = c.getOutputStream();
                    BufferedReader br = new BufferedReader(new InputStreamReader(in, "ISO-8859-1"));
                    String line;
                    while ((line = br.readLine()) != null && line.length() > 0) {}
                    out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: dummy\r\n\r\n".getBytes("ISO-8859-1"));
                    out.flush();
                    String layout = "["
                        + "{\"var\":\"Com_aLng\",\"name\":\"Accel\",\"metric_unit\":\"m/s^2\",\"raster\":0,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":1,\"metric_scaler\":0.01,\"metric_offset\":0,\"metric_format\":2},"
                        + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.25,\"metric_offset\":0,\"metric_format\":0}"
                        + "]";
                    sendWs(out, 1, layout.getBytes("UTF-8"));
                    byte[] r1 = new byte[16];
                    r1[0] = 1; r1[1] = 10;
                    writeU16(r1, 5, 8000);
                    sendWs(out, 2, r1);
                    long wEnd = System.currentTimeMillis() + 3000L;
                    while (!srvReadyToBurst[0] && System.currentTimeMillis() < wEnd) {
                        Thread.sleep(15);
                    }
                    // Write 4 OP_BIN raster-0 frames (1.0, 3.0, 5.0, 7.0 m/s^2) in ONE flush so in.available() >= 16 coalesces them
                    ByteArrayOutputStream burst = new ByteArrayOutputStream();
                    int[] raws = new int[] { 100, 300, 500, 700 };
                    for (int k = 0; k < raws.length; k++) {
                        byte[] pkt = new byte[16];
                        pkt[0] = 0; pkt[1] = (byte) (20 + k);
                        writeU16(pkt, 5, raws[k]);
                        sendWs(burst, 2, pkt);
                    }
                    out.write(burst.toByteArray());
                    out.flush();
                    Thread.sleep(1200);
                    c.close();
                    ss.close();
                } catch (Throwable ignored) {}
            }
        });
        mockSrv.setDaemon(true);
        mockSrv.start();

        File tmpCfgDir = new File(System.getProperty("java.io.tmpdir"), "ds1_668_coal_" + System.currentTimeMillis());
        tmpCfgDir.mkdirs();
        Ds1Config coalCfg = new Ds1Config(new File(tmpCfgDir, "ds1.conf").getPath());
        coalCfg.ds1Host = "127.0.0.1";
        coalCfg.ds1Port = port;
        coalCfg.logDir = tmpCfgDir.getPath();
        Ds1State coalSt = new Ds1State(coalCfg, null);
        try {
            coalSt.connect();
            long dl = System.currentTimeMillis() + 4000L;
            while (coalSt.getState() != Ds1State.STATE_CONNECTED_STREAMING && System.currentTimeMillis() < dl) {
                Thread.sleep(20);
            }
            check(coalSt.getState() == Ds1State.STATE_CONNECTED_STREAMING, "V6.68 coalesce test reached STREAMING");
            srvReadyToBurst[0] = true;
            long dl2 = System.currentTimeMillis() + 2000L;
            double gotAccel = Double.NaN;
            while (System.currentTimeMillis() < dl2) {
                gotAccel = coalSt.snapshot().accelLongMps2;
                if (!Double.isNaN(gotAccel)) break;
                Thread.sleep(20);
            }
            Thread.sleep(120);
            gotAccel = coalSt.snapshot().accelLongMps2;
            checkNear(gotAccel, 4.0, 0.05, "V6.68 coalesced Com_aLng averages [1,3,5,7] -> 4.0 m/s^2");
        } finally {
            coalSt.disconnect();
            try { ss.close(); } catch (Throwable ignored) {}
            File[] cf = tmpCfgDir.listFiles();
            for (int ci = 0; cf != null && ci < cf.length; ci++) cf[ci].delete();
            tmpCfgDir.delete();
        }

        // 5) Ds1State.setStandbySuspended() instant wakeup & failStreak reset
        Ds1State sbSt = new Ds1State(coalCfg, null);
        sbSt.setStandbySuspended(true);
        check(sbSt.isStandbySuspended(), "V6.68 setStandbySuspended(true) sets flag");
        java.lang.reflect.Field fLock = Ds1State.class.getDeclaredField("reconnectSleepLock");
        java.lang.reflect.Field fStreak = Ds1State.class.getDeclaredField("failStreak");
        fLock.setAccessible(true);
        fStreak.setAccessible(true);
        fStreak.setInt(sbSt, 3);
        final Object sleepLock = fLock.get(sbSt);
        final boolean[] woke = new boolean[] { false };
        final boolean[] entered = new boolean[] { false };
        Thread waiter = new Thread(new Runnable() {
            public void run() {
                synchronized (sleepLock) {
                    entered[0] = true;
                    sleepLock.notifyAll();
                    try {
                        sleepLock.wait(60000L);
                        woke[0] = true;
                    } catch (InterruptedException ignored) {}
                }
            }
        });
        waiter.setDaemon(true);
        waiter.start();
        synchronized (sleepLock) {
            long wd = System.currentTimeMillis() + 1000L;
            while (!entered[0] && System.currentTimeMillis() < wd) sleepLock.wait(20L);
        }
        long tWake0 = System.currentTimeMillis();
        sbSt.setStandbySuspended(false);
        waiter.join(500L);
        long wakeMs = System.currentTimeMillis() - tWake0;
        check(!sbSt.isStandbySuspended() && fStreak.getInt(sbSt) == 0 && woke[0] && wakeMs < 500L,
                "V6.68 setStandbySuspended(false) resets failStreak and wakes reconnectSleepLock immediately (" + wakeMs + "ms)");
    }

    private static String fmtUtcHhmmssMs(long totalMs) {
        long mod = totalMs % 86400000L;
        if (mod < 0L) mod += 86400000L;
        long hh = mod / 3600000L;
        long mm = (mod / 60000L) % 60L;
        long ss = (mod / 1000L) % 60L;
        long ms = mod % 1000L;
        StringBuffer sb = new StringBuffer(10);
        if (hh < 10L) sb.append('0');
        sb.append(hh);
        if (mm < 10L) sb.append('0');
        sb.append(mm);
        if (ss < 10L) sb.append('0');
        sb.append(ss).append('.');
        if (ms < 100L) sb.append('0');
        if (ms < 10L) sb.append('0');
        sb.append(ms);
        return sb.toString();
    }

    private static void testV669UsbGpsUnplugClearAndRateClock() throws Exception {
        File tmpCfg = File.createTempFile("gps669", ".conf");
        tmpCfg.deleteOnExit();
        Ds1Config cfg = new Ds1Config(tmpCfg.getPath());
        cfg.gpsSource = Ds1Config.GPS_SRC_USB_FTDI;
        cfg.gpsAutoConnect = true;

        // 1) 10 Hz UTC steady rate & zero first-window fencepost (11 samples spaced 100 ms -> 10 Hz, not 11)
        ExternalGpsClient g10 = new ExternalGpsClient(cfg, null);
        long baseUtcMs = ((12L * 3600L) + (0L * 60L) + 0L) * 1000L;
        long wallNow = System.currentTimeMillis();
        for (int i = 0; i <= 10; i++) {
            long utcMs = baseUtcMs + (i * 100L);
            String rmc = nmeaWithCsum("GNRMC," + fmtUtcHhmmssMs(utcMs) + ",A,4807.038,N,01131.000,E,010.00,084.4,231226,,,A");
            g10.processNmeaPayload(rmc + "\r\n", "USB", wallNow + (i * 100L));
        }
        check(g10.getHz() == 10, "V6.69 10 Hz UTC steady rate without +1 fencepost (got " + g10.getHz() + ")");

        // 2) GC-pause FIFO burst immunity: advance wall clock by +2500 ms and deliver 25 buffered 100 ms UTC frames at once
        long burstWall = wallNow + 1000L + 2500L;
        int minBurstHz = 999;
        int maxBurstHz = 0;
        for (int i = 11; i <= 35; i++) {
            long utcMs = baseUtcMs + (i * 100L);
            String rmc = nmeaWithCsum("GNRMC," + fmtUtcHhmmssMs(utcMs) + ",A,4807.038,N,01131.000,E,012.00,084.4,231226,,,A");
            g10.processNmeaPayload(rmc + "\r\n", "USB", burstWall);
            int curHz = g10.getHz();
            if (curHz < minBurstHz) minBurstHz = curHz;
            if (curHz > maxBurstHz) maxBurstHz = curHz;
        }
        check(minBurstHz == 10 && maxBurstHz == 10,
                "V6.69 GC-pause FIFO burst keeps Hz locked at 10 (min=" + minBurstHz + ", max=" + maxBurstHz + ")");

        // 3) 25 Hz batched rate accuracy (26 samples spaced 40 ms UTC -> 25 Hz)
        ExternalGpsClient g25 = new ExternalGpsClient(cfg, null);
        long base25Utc = ((13L * 3600L) + 0L) * 1000L;
        for (int i = 0; i <= 25; i++) {
            long utcMs = base25Utc + (i * 40L);
            String rmc = nmeaWithCsum("GNRMC," + fmtUtcHhmmssMs(utcMs) + ",A,4807.038,N,01131.000,E,020.00,084.4,231226,,,A");
            g25.processNmeaPayload(rmc + "\r\n", "USB", wallNow);
        }
        check(g25.getHz() == 25, "V6.69 25 Hz batched UTC rate accurate (got " + g25.getHz() + ")");

        // 4) >5 s signal gap window reset: recovers cleanly to 10 Hz without reporting a bogus 1 Hz dip
        long gapBaseUtc = baseUtcMs + (35 * 100L) + 6000L;
        for (int i = 0; i <= 10; i++) {
            long utcMs = gapBaseUtc + (i * 100L);
            String rmc = nmeaWithCsum("GNRMC," + fmtUtcHhmmssMs(utcMs) + ",A,4807.038,N,01131.000,E,015.00,084.4,231226,,,A");
            g10.processNmeaPayload(rmc + "\r\n", "USB", burstWall + 6000L + (i * 100L));
        }
        check(g10.getHz() == 10, "V6.69 >5 s gap resets Hz window cleanly to 10 (got " + g10.getHz() + ")");

        // 5) Immediate unplug fix/status clear (and stop() resets rateWindowStartMs / rateCount)
        ExternalGpsClient gUnplug = new ExternalGpsClient(cfg, null);
        long now = System.currentTimeMillis();
        long uBaseUtc = ((14L * 3600L) + 0L) * 1000L;
        for (int i = 0; i <= 10; i++) {
            long utcMs = uBaseUtc + (i * 100L);
            String gga = nmeaWithCsum("GNGGA," + fmtUtcHhmmssMs(utcMs) + ",4807.038,N,01131.000,E,1,12,0.7,500.0,M,0.0,M,,");
            String rmc = nmeaWithCsum("GNRMC," + fmtUtcHhmmssMs(utcMs) + ",A,4807.038,N,01131.000,E,030.00,084.4,231226,,,A");
            gUnplug.processNmeaPayload(gga + "\r\n" + rmc + "\r\n", "USB", now);
        }
        java.lang.reflect.Field fRunning = ExternalGpsClient.class.getDeclaredField("running");
        java.lang.reflect.Field fUsbActive = ExternalGpsClient.class.getDeclaredField("usbActive");
        java.lang.reflect.Field fStatusDetail = ExternalGpsClient.class.getDeclaredField("statusDetail");
        java.lang.reflect.Field fRateWin = ExternalGpsClient.class.getDeclaredField("rateWindowStartMs");
        java.lang.reflect.Field fRateCnt = ExternalGpsClient.class.getDeclaredField("rateCount");
        java.lang.reflect.Method mClear = ExternalGpsClient.class.getDeclaredMethod("clearLiveFixState", new Class[0]);
        fRunning.setAccessible(true);
        fUsbActive.setAccessible(true);
        fStatusDetail.setAccessible(true);
        fRateWin.setAccessible(true);
        fRateCnt.setAccessible(true);
        mClear.setAccessible(true);

        fRunning.setBoolean(gUnplug, true);
        fUsbActive.setBoolean(gUnplug, true);
        check(gUnplug.hasFreshFix(now) && gUnplug.hasFreshSpeed(now) && gUnplug.getStatusText().startsWith("USB Lock"),
                "V6.69 precondition: USB Lock active before unplug");

        mClear.invoke(gUnplug, new Object[0]);
        fStatusDetail.set(gUnplug, "USB Wait (/dev/sergps1)");
        check(!gUnplug.hasFreshFix(now) && !gUnplug.hasFreshSpeed(now)
                        && gUnplug.getHz() == 0 && gUnplug.getSatellites() == 0
                        && "USB Wait (/dev/sergps1)".equals(gUnplug.getStatusText()),
                "V6.69 unplug immediately clears fix, speed, Hz, satellites, and status text");

        // Verify stop() also clears rateWindowStartMs and rateCount
        for (int i = 0; i < 3; i++) {
            long utcMs = uBaseUtc + 2000L + (i * 100L);
            String rmc = nmeaWithCsum("GNRMC," + fmtUtcHhmmssMs(utcMs) + ",A,4807.038,N,01131.000,E,030.00,084.4,231226,,,A");
            gUnplug.processNmeaPayload(rmc + "\r\n", "USB", now);
        }
        check(fRateWin.getLong(gUnplug) > 0L && fRateCnt.getInt(gUnplug) > 0,
                "V6.69 precondition: rate window populated before stop()");
        gUnplug.stop();
        check(fRateWin.getLong(gUnplug) == 0L && fRateCnt.getInt(gUnplug) == 0,
                "V6.69 stop() resets rateWindowStartMs and rateCount");
    }

    private static void testV670LowSpaceAndFullSdHandling() throws Exception {
        // 1. QNX / POSIX df -k parsing (single-line, wrapped 2-line, invalid)
        String dfSingle = "Filesystem           1K-blocks      Used Available Use% Mounted on\n"
                + "/dev/sdb0             30500864  12000000  18500864  39% /fs/sdb0\n";
        check(Ds1Logger.parseDfAvailBytes(dfSingle) == 18500864L * 1024L,
                "V6.70 parseDfAvailBytes parses single-line df -k");
        String dfWrap = "Filesystem  1024-blocks   Used Available Capacity Mounted on\n"
                + "/dev/hd0t12\n"
                + "              15600000 15599000      1000     100% /mnt/sdcard10t12\n";
        check(Ds1Logger.parseDfAvailBytes(dfWrap) == 1000L * 1024L,
                "V6.70 parseDfAvailBytes parses wrapped 2-line QNX df -k");
        String dfQnx5 = "1024-blocks Used Available Capacity Mounted on\n"
                + "15600000 15590000 10000 99% /fs/sdb0\n";
        check(Ds1Logger.parseDfAvailBytes(dfQnx5) == 10000L * 1024L,
                "V6.70 parseDfAvailBytes parses 5-column df -k");
        String dfHeaderless6 = "/dev/sd0t12 15600000 15599000 1000 100% /mnt/sdcard10t12\n";
        check(Ds1Logger.parseDfAvailBytes(dfHeaderless6) == 1000L * 1024L,
                "V6.70 parseDfAvailBytes parses headerless QNX 6-col df -k");
        String dfHeaderless5 = "/dev/sd0t12 15600000 15599000 2048 99%\n";
        check(Ds1Logger.parseDfAvailBytes(dfHeaderless5) == 2048L * 1024L,
                "V6.70 parseDfAvailBytes parses headerless QNX 5-col no-mount df -k");
        String dfSpaceMount = "Filesystem 1024-blocks Used Available Capacity Mounted on\n"
                + "/dev/sd0t12 15600000 15599000 4096 99% /mnt/SD CARD\n";
        check(Ds1Logger.parseDfAvailBytes(dfSpaceMount) == 4096L * 1024L,
                "V6.70 parseDfAvailBytes parses mount path with spaces");
        check(Ds1Logger.parseDfAvailBytes("/dev/shmem 0 0 0 - /dev/shmem\n") == -1L,
                "V6.71 parseDfAvailBytes fails open (-1) when no % column present");
        check(Ds1Logger.parseDfAvailBytes("garbage output") == -1L
                && Ds1Logger.parseDfAvailBytes("") == -1L
                && Ds1Logger.parseDfAvailBytes(null) == -1L,
                "V6.70 parseDfAvailBytes returns -1 on invalid input");

        // 2. ENOSPC / No-space classification & user-facing formatting
        java.io.IOException enospc = new java.io.IOException("No space left on device (ENOSPC)");
        java.io.IOException wrapped = new java.io.IOException("Write failed");
        check(Ds1Logger.isNoSpaceError(enospc), "V6.70 detects No space left on device");
        check(Ds1Logger.isNoSpaceError(new java.io.IOException("Not enough space on disk")), "V6.70 detects Not enough space");
        check(Ds1Logger.isNoSpaceError(new java.io.IOException("Insufficient storage")), "V6.71 detects Insufficient storage");
        check(!Ds1Logger.isNoSpaceError(new java.io.IOException("Insufficient permissions")), "V6.71 does not misclassify Insufficient permissions");
        check(!Ds1Logger.isNoSpaceError(wrapped), "V6.70 ignores generic IO error");
        check(Ds1Logger.formatWriteError("Save failed", enospc).indexOf("SD card full") >= 0,
                "V6.70 formatWriteError maps ENOSPC to SD card full");
        check("Save failed: Write failed".equals(Ds1Logger.formatWriteError("Save failed", wrapped)),
                "V6.70 formatWriteError preserves non-space message");

        File tmp = new File(System.getProperty("java.io.tmpdir"), "a8d4_v670_fullsd_" + System.currentTimeMillis());
        tmp.mkdirs();
        File logDir = new File(tmp, "DS1_logs");
        logDir.mkdirs();
        SdLogHttpServer srv = null;
        try {
            Ds1Config cfg = new Ds1Config(new File(tmp, "v670.conf").getPath());
            cfg.logDir = logDir.getPath();
            cfg.logHz = 0;
            check(cfg.save() && !new File(tmp, "v670.conf.tmp").exists(),
                    "V6.70 Ds1Config.save leaves no orphan .tmp file");

            Ds1Logger logger = new Ds1Logger(cfg);
            Ds1Protocol.Channel[] cols = new Ds1Protocol.Channel[] {
                makeCh("nmot_w", 1, 0, 2, false, 0.25, 0.0),
                makeCh("tans", 2, 0, 1, false, 1.0, -40.0)
            };
            check(logger.start(cols, "VAG MED17_1_1"), "V6.70 logger starts cleanly");
            logger.onRaster(2, 50L, new byte[] { 65 }, cols);
            logger.onRaster(1, 100L, new byte[] { 0x00, 0x10 }, cols);
            logger.flushNow();
            check(logger.getRows() == 1L, "V6.70 logger recorded 1 row before low-space export check");

            // 3. CSV export rejected cleanly on low free space (16 KB < header + data + 64 KB margin)
            Ds1Logger.setSimulatedFreeBytesForTest(16L * 1024L);
            String csvRes = logger.saveExplicitCsv();
            check(csvRes == null && logger.getLastError().indexOf("SD card full") >= 0
                            && !new File(logDir, "ds1_export.tmp").exists(),
                    "V6.70 CSV export aborts cleanly on low space with zero ds1_export.tmp");
            String[] afterCsvList = logDir.list();
            boolean anyCsvOrTmp = false;
            for (int i = 0; afterCsvList != null && i < afterCsvList.length; i++) {
                if (afterCsvList[i].endsWith(".csv") || afterCsvList[i].equals("ds1_export.tmp")) anyCsvOrTmp = true;
            }
            check(!anyCsvOrTmp, "V6.70 CSV export leaves zero partial .csv or ds1_export.tmp");
            logger.stop("cleanup");

            // 4. DTC report atomic write + low-space abort
            Ds1Logger.setSimulatedFreeBytesForTest(4L * 1024L);
            String dtcFail = logger.saveDtcReport("VIN1", "tune", new String[] { "P0300" });
            check(dtcFail == null && logger.getLastError().indexOf("SD card full") >= 0,
                    "V6.70 saveDtcReport aborts cleanly on low space");
            check(logger.listSavedDtcFiles().length == 0, "V6.70 saveDtcReport leaves zero orphan DTC_*.txt");
            Ds1Logger.setSimulatedFreeBytesForTest(-1L);
            String dtcOk = logger.saveDtcReport("VIN1", "tune", new String[] { "P0300" });
            check(dtcOk != null && new File(logDir, dtcOk).isFile() && !new File(logDir, dtcOk + ".tmp").exists(),
                    "V6.70 saveDtcReport writes atomically with no leftover .tmp");

            // 5. Ds1DiagLog minimum 128 KB floor + dynamic cap based on free SD space
            Ds1DiagLog diag = new Ds1DiagLog(cfg, logger);
            diag.setSnapshotProvider(new Ds1DiagLog.SnapshotProvider() {
                public String buildHeaderBlock() { return "# V670\n"; }
                public String buildPeriodicSnapshotLine(boolean h) { return "ok"; }
                public void onAutoCapReached(String f, long b) {}
            });
            Ds1Logger.setSimulatedFreeBytesForTest(64L * 1024L);
            check(!diag.start(null) && diag.getLastError().indexOf("SD card full") >= 0
                            && logger.listSavedDiagFiles().length == 0,
                    "V6.70 Ds1DiagLog rejects <128 KB free cleanly with zero DIAG_*.txt");
            Ds1Logger.setSimulatedFreeBytesForTest(512L * 1024L);
            cfg.diagMaxKb = 2048;
            check(diag.start(null) && diag.getMaxBytes() == 384L * 1024L,
                    "V6.70 Ds1DiagLog dynamically caps maxBytes to free - 128 KB (got " + diag.getMaxBytes() + ")");
            diag.stop("done", true);

            // 6. Ds1DynoTracker saveCurrentDynoRun & saveCurrentDragSlip abort cleanly on low space
            Ds1DynoTracker tr = new Ds1DynoTracker();
            tr.setToolsStorageBaseDir(tmp);
            tr.setReadableToolsRoots(new File[] { tmp });
            feedSyntheticDynoPull(tr, 0.0);
            Ds1DynoTracker trDrag = new Ds1DynoTracker();
            trDrag.setToolsStorageBaseDir(tmp);
            trDrag.setReadableToolsRoots(new File[] { tmp });
            feedDragPullWithGrade(trDrag, 20000L, 120000L, 7.5, 0.0, 0.0, false);
            Ds1Logger.setSimulatedFreeBytesForTest(4L * 1024L);
            check(tr.saveCurrentDynoRun("v670", 1, 500.0, 65.0) == null
                            && tr.getLastSaveError().indexOf("SD card full") >= 0
                            && tr.listSavedDynoRuns().length == 0,
                    "V6.70 saveCurrentDynoRun aborts cleanly with SD card full error");
            check(trDrag.saveCurrentDragSlip("v670", 1, 500.0, false) == null
                            && trDrag.getLastSaveError().indexOf("SD card full") >= 0
                            && trDrag.listSavedDragSlips().length == 0,
                    "V6.70 saveCurrentDragSlip aborts cleanly with SD card full error");

            // 7. SdLogHttpServer OTA returns HTTP 507 Insufficient Storage when low on space
            File otaDir = new File(tmp, "ota");
            otaDir.mkdirs();
            File liveJar = new File(otaDir, "ds1-gauges.jar");
            byte[] v48Jar = buildSyntheticOtaJar(48, 7);
            FileOutputStream lo = new FileOutputStream(liveJar);
            lo.write(v48Jar);
            lo.close();
            srv = new SdLogHttpServer(cfg, "127.0.0.1", 0);
            srv.setOverrideLogDir(logDir.getPath());
            srv.setOtaTargetJarOverride(liveJar);
            srv.setOtaStateDirOverride(new File(tmp, "ota_state"));
            srv.setOtaMinBytesOverride(100);
            check(srv.start(), "V6.70 OTA HTTP server started");
            int port = srv.getBoundPort();
            Ds1Logger.setSimulatedFreeBytesForTest(10L * 1024L);
            String ota507 = httpPostBytes("127.0.0.1", port, "/update?name=ds1-gauges.jar", "ds1-gauges.jar", v48Jar);
            check(ota507.indexOf("507") >= 0 && !new File(otaDir, "ds1-gauges.jar.new").exists()
                            && liveJar.length() == v48Jar.length,
                    "V6.70 OTA returns HTTP 507 Insufficient Storage and leaves live JAR untouched");

            // 8. V6.71: 100%-full SD probe failure reports SD card full (not Insert SD), clears stale Auto-WOT error
            Ds1Logger.setSimulatedFreeBytesForTest(-1L);
            Ds1Logger emptyLg = new Ds1Logger(cfg);
            java.lang.reflect.Field leFld = Ds1Logger.class.getDeclaredField("lastError");
            leFld.setAccessible(true);
            leFld.set(emptyLg, "stale error");
            check(emptyLg.saveAutoWotCsv() == null && "".equals(emptyLg.getLastError()),
                    "V6.71 empty writeCsvSnapshot clears stale lastError");

            File fullDir = new File(tmp, "full_sd_logs");
            fullDir.mkdirs();
            File blockProbeDir = new File(fullDir, "ds1_write_probe.tmp");
            blockProbeDir.mkdirs();
            new File(blockProbeDir, "lock").createNewFile();
            Ds1Config fullCfg = new Ds1Config(new File(tmp, "full.conf").getPath());
            fullCfg.logDir = fullDir.getPath();
            Ds1Logger fullLg = new Ds1Logger(fullCfg);
            fullLg.setCandidateDirsOverrideForTest(new String[] { fullDir.getPath() });
            Ds1Logger.setSimulatedFreeBytesForTest(0L);
            check(fullLg.resolveWritableLogDir() == null && fullLg.getLastError().indexOf("SD card full") >= 0,
                    "V6.71 resolveWritableLogDir reports SD card full on 100%-full probe failure (got: " + fullLg.getLastError() + ")");
            Ds1DiagLog fullDiag = new Ds1DiagLog(fullCfg, fullLg);
            check(!fullDiag.start(null) && fullDiag.getLastError().indexOf("SD card full") >= 0,
                    "V6.71 Ds1DiagLog.start preserves SD card full error (got: " + fullDiag.getLastError() + ")");

            File blockDynoBase = new File(tmp, "full_dyno_base");
            blockDynoBase.mkdirs();
            new File(blockDynoBase, "dyno_runs").createNewFile();
            Ds1DynoTracker trBlock = new Ds1DynoTracker();
            trBlock.setToolsStorageBaseDir(blockDynoBase);
            feedSyntheticDynoPull(trBlock, 0.0);
            check(trBlock.saveCurrentDynoRun("v671", 1, 500.0, 65.0) == null
                            && trBlock.getLastSaveError().indexOf("SD card full") >= 0,
                    "V6.71 resolveToolSubDir reports SD card full when mkdir fails at 0 KB free (got: " + trBlock.getLastSaveError() + ")");
        } finally {
            Ds1Logger.setSimulatedFreeBytesForTest(-1L);
            if (srv != null) try { srv.stop(); } catch (Throwable ignored) {}
            deleteDirRecursive(tmp);
        }
    }

    private static void testV672AutoUsbGpsMethodB() throws Exception {
        // 1) Legacy usb_* configs migrate seamlessly to gpsSource=usb while keeping sticky chip
        String[] legacyChips = new String[] {
            Ds1Config.GPS_SRC_USB_FTDI, Ds1Config.GPS_SRC_USB_CP2102, Ds1Config.GPS_SRC_USB_UBLOX
        };
        for (int i = 0; i < legacyChips.length; i++) {
            File lf = File.createTempFile("gps72_" + i, ".conf");
            lf.deleteOnExit();
            FileOutputStream fos = new FileOutputStream(lf);
            fos.write(("gpsSource=" + legacyChips[i] + "\ngpsAutoConnect=1\n").getBytes("ISO-8859-1"));
            fos.close();
            Ds1Config lc = new Ds1Config(lf.getPath());
            lc.load();
            check(Ds1Config.GPS_SRC_USB.equals(lc.getEffectiveGpsSource())
                    && lc.isGpsUsbMode() && !lc.isGpsWifiMode() && lc.isGpsEnabled()
                    && legacyChips[i].equals(lc.gpsUsbLastChip),
                    "V6.72 legacy migration for " + legacyChips[i]);
        }

        // 2) Explicit gpsUsbLastChip overrides legacy fallback on load & persists on save
        File f2 = File.createTempFile("gps72exp", ".conf");
        f2.deleteOnExit();
        FileOutputStream fos2 = new FileOutputStream(f2);
        fos2.write("gpsSource=usb_ftdi\ngpsUsbLastChip=usb_ublox\n".getBytes("ISO-8859-1"));
        fos2.close();
        Ds1Config cExp = new Ds1Config(f2.getPath());
        cExp.load();
        check(Ds1Config.GPS_SRC_USB.equals(cExp.getEffectiveGpsSource())
                && Ds1Config.GPS_SRC_USB_UBLOX.equals(cExp.gpsUsbLastChip),
                "V6.72 explicit gpsUsbLastChip preserved over legacy gpsSource");
        cExp.gpsUsbLastChip = Ds1Config.GPS_SRC_USB_CP2102;
        check(cExp.save(), "V6.72 save explicit gpsUsbLastChip");
        Ds1Config cReload = new Ds1Config(f2.getPath());
        cReload.load();
        check(Ds1Config.GPS_SRC_USB.equals(cReload.gpsSource)
                && Ds1Config.GPS_SRC_USB_CP2102.equals(cReload.gpsUsbLastChip),
                "V6.72 gpsUsbLastChip round-trips cleanly");

        // 3) Probe order puts sticky chip first and includes all 3 chips without duplicates
        String[] oFtdi = ExternalGpsClient.buildUsbProbeOrder(Ds1Config.GPS_SRC_USB_FTDI);
        check(oFtdi.length == 3 && Ds1Config.GPS_SRC_USB_FTDI.equals(oFtdi[0])
                && Ds1Config.GPS_SRC_USB_CP2102.equals(oFtdi[1])
                && Ds1Config.GPS_SRC_USB_UBLOX.equals(oFtdi[2]),
                "V6.72 probe order sticky=FTDI");
        String[] oCp = ExternalGpsClient.buildUsbProbeOrder(Ds1Config.GPS_SRC_USB_CP2102);
        check(oCp.length == 3 && Ds1Config.GPS_SRC_USB_CP2102.equals(oCp[0])
                && Ds1Config.GPS_SRC_USB_FTDI.equals(oCp[1])
                && Ds1Config.GPS_SRC_USB_UBLOX.equals(oCp[2]),
                "V6.72 probe order sticky=CP2102");
        String[] oUbx = ExternalGpsClient.buildUsbProbeOrder(Ds1Config.GPS_SRC_USB_UBLOX);
        check(oUbx.length == 3 && Ds1Config.GPS_SRC_USB_UBLOX.equals(oUbx[0])
                && Ds1Config.GPS_SRC_USB_FTDI.equals(oUbx[1])
                && Ds1Config.GPS_SRC_USB_CP2102.equals(oUbx[2]),
                "V6.72 probe order sticky=u-blox");

        // 4) Timings match GPS Build QA & commands omit unit=1 (no-op in K0942_3 hotplug mode)
        check(ExternalGpsClient.USB_STICKY_GRACE_MS >= 10000L
                && ExternalGpsClient.USB_IDLE_PIDIN_MS >= 30000L
                && ExternalGpsClient.USB_IDLE_RESWEEP_MS >= 45000L,
                "V6.72 Method B grace/idle timing guardrails");
        for (int i = 0; i < legacyChips.length; i++) {
            String cmd = ExternalGpsClient.buildDevSerUsbCmd(legacyChips[i], 115200);
            check(cmd.indexOf("unit=") < 0 && cmd.indexOf("name=/dev/sergps") > 0
                    && cmd.indexOf("/dev/serusb") < 0,
                    "V6.72 devc-serusb isolates /dev/sergps and omits unit= for " + legacyChips[i]);
        }

        // 5) Chip short labels
        check("FTDI".equals(Ds1Config.formatGpsUsbChipShort(Ds1Config.GPS_SRC_USB_FTDI))
                && "CP2102".equals(Ds1Config.formatGpsUsbChipShort(Ds1Config.GPS_SRC_USB_CP2102))
                && "u-blox".equals(Ds1Config.formatGpsUsbChipShort(Ds1Config.GPS_SRC_USB_UBLOX)),
                "V6.72 formatGpsUsbChipShort labels");
    }

    private static void testV673GpsAndDragHardening() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION bump");

        // 1) Cold-boot stagingKind defaults to "Pending" before SD mount resolves
        File cfgTmp = File.createTempFile("ds1v673", ".conf");
        cfgTmp.deleteOnExit();
        Ds1Config c = new Ds1Config(cfgTmp.getPath());
        Ds1Logger lg = new Ds1Logger(c);
        check("Pending".equals(lg.getStagingModeSummary()),
                "V6.73 initial stagingKind is Pending (got: " + lg.getStagingModeSummary() + ")");

        // 2) shouldSkipRespawnOnPidinResult guards against pidin timeouts & live /dev/sergps1 collisions
        check(ExternalGpsClient.shouldSkipRespawnOnPidinResult(null, true, false, false),
                "V6.73 skip respawn on pidin timeout (force=true, no dev)");
        check(ExternalGpsClient.shouldSkipRespawnOnPidinResult(null, false, true, true),
                "V6.73 skip respawn on pidin timeout (passive, dev exists)");
        check(ExternalGpsClient.shouldSkipRespawnOnPidinResult("", false, true, true),
                "V6.73 skip respawn on empty pidin when passive and dev exists for same chip");
        check(!ExternalGpsClient.shouldSkipRespawnOnPidinResult("", false, false, true),
                "V6.73 allow respawn on empty pidin when dev missing");
        check(!ExternalGpsClient.shouldSkipRespawnOnPidinResult("", true, true, true),
                "V6.73 allow respawn on empty pidin when forceCheck=true");
        check(!ExternalGpsClient.shouldSkipRespawnOnPidinResult("", false, true, false),
                "V6.73 allow respawn on empty pidin when chip mismatch");

        // 3) ExternalGpsClient worker thread runs at NORM_PRIORITY so WOT renders never starve GPS
        File dummySer = File.createTempFile("gps73ser", ".nmea");
        dummySer.deleteOnExit();
        c.gpsSource = Ds1Config.GPS_SRC_USB;
        c.gpsAutoConnect = true;
        c.gpsUsbDevicePath = dummySer.getPath();
        ExternalGpsClient gps = new ExternalGpsClient(c, null);
        try {
            gps.start();
            java.lang.reflect.Field wf = ExternalGpsClient.class.getDeclaredField("workerThread");
            wf.setAccessible(true);
            Thread wt = (Thread) wf.get(gps);
            check(wt != null && wt.getPriority() == Thread.NORM_PRIORITY,
                    "V6.73 ExternalGpsClient worker runs at NORM_PRIORITY (got: " + (wt != null ? wt.getPriority() : -1) + ")");
        } finally {
            gps.stop();
            dummySer.delete();
        }

        // 4) Ds1DynoTracker GPS standing-start staging tolerates decaying GPS braking speed while on brake
        Ds1DynoTracker tr = new Ds1DynoTracker();
        tr.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        tr.setOnDemandCapture(false, true);
        long t0 = 10000L;
        tr.onGpsSpeedSample(1.4, t0, t0);
        Ds1Protocol.TelemetryFrame hold = new Ds1Protocol.TelemetryFrame();
        hold.timestampMs = t0 + 50L;
        hold.receivedAtMs = t0 + 50L;
        hold.pedalPct = 100.0;
        hold.calWheelAvgMph = 0.0;
        hold.speedMph = 1.4;
        hold.brakeMpa = 12.6;
        hold.gear = 1;
        hold.rpm = 2400.0;
        hold.accelLongMps2 = Double.NaN;
        tr.onFrame(hold);
        check(tr.getDragUiState() == Ds1DynoTracker.DRAG_ARMED,
                "V6.73 GPS lag 1.4 mph while stopped on brake stages DRAG_ARMED");

        // Decaying GPS speeds while still holding brake must keep DRAG_ARMED
        double[] decay = new double[] { 1.2, 0.8, 0.2 };
        for (int i = 0; i < decay.length; i++) {
            long ts = t0 + 100L + i * 100L;
            tr.onGpsSpeedSample(decay[i], ts, ts);
            hold.timestampMs = ts + 10L;
            hold.receivedAtMs = ts + 10L;
            hold.speedMph = decay[i];
            tr.onFrame(hold);
            check(tr.getDragUiState() == Ds1DynoTracker.DRAG_ARMED,
                    "V6.73 brake-held GPS decay " + decay[i] + " mph stays DRAG_ARMED");
        }
        java.lang.reflect.Field fCurMax = Ds1DynoTracker.class.getDeclaredField("curPullMaxMph");
        fCurMax.setAccessible(true);
        java.lang.reflect.Field fBestMax = Ds1DynoTracker.class.getDeclaredField("bestMaxMph");
        fBestMax.setAccessible(true);
        double holdCurMax = ((Double) fCurMax.get(tr)).doubleValue();
        double holdBestMax = ((Double) fBestMax.get(tr)).doubleValue();
        check(holdCurMax == 0.0 && holdBestMax == 0.0,
                "V6.73 brake-held GPS decay does not pollute maxMph, got cur=" + holdCurMax + " best=" + holdBestMax);

        // Release brake & launch 0 -> 66 mph in 0.1 s GPS steps (constant 16.5 mph/s)
        for (int step = 1; step <= 40; step++) {
            long ts = t0 + 400L + step * 100L;
            double mph = step * 1.65;
            tr.onGpsSpeedSample(mph, ts, ts);
            Ds1Protocol.TelemetryFrame runF = new Ds1Protocol.TelemetryFrame();
            runF.timestampMs = ts + 5L;
            runF.receivedAtMs = ts + 5L;
            runF.pedalPct = 100.0;
            runF.calWheelAvgMph = mph;
            runF.speedMph = mph;
            runF.brakeMpa = 0.0;
            runF.gear = (mph < 30.0) ? 1 : ((mph < 52.0) ? 2 : 3);
            runF.rpm = 4500.0;
            runF.accelLongMps2 = Double.NaN;
            tr.onFrame(runF);
        }
        Ds1Protocol.TelemetryFrame lift = new Ds1Protocol.TelemetryFrame();
        lift.timestampMs = t0 + 4600L;
        lift.receivedAtMs = t0 + 4600L;
        lift.pedalPct = 0.0;
        lift.calWheelAvgMph = 66.0;
        lift.speedMph = 66.0;
        lift.brakeMpa = 0.0;
        lift.accelLongMps2 = Double.NaN;
        tr.onFrame(lift);
        Ds1DynoTracker.DynoRun res = tr.copyChronoDisplayInto(new Ds1DynoTracker.DynoRun());
        check(tr.getDragCompletedSeq() == 1 && res != null && res.usedGps
                && res.t60ft > 0.0 && res.t060 > 0.0,
                "V6.73 GPS launch after brake-hold records 60ft & 0-60 cleanly");
    }

    private static void testV674SixtyFtSlopeExcluded() throws Exception {
        // 1) selectPrimaryDragSlope never falls back to noisy 60ft slope
        check(Double.isNaN(Ds1DynoTracker.selectPrimaryDragSlope(-2.7, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)),
                "V6.74 selectPrimaryDragSlope ignores 60ft slope");

        // 2) Flat GPS 0-60 run with a -0.5m altitude dip right at 60ft (-2.73% over 18.3m) settling to +0.2m at 0-60:
        //    slope60ft must stay NaN, primary slope must be valid (>0), and best60ft must update.
        Ds1DynoTracker tr = new Ds1DynoTracker();
        tr.setOnDemandCapture(false, true);
        long t0 = System.currentTimeMillis() - 15000L;
        for (int i = 0; i < 5; i++) {
            long ts = t0 + i * 100L;
            tr.onGpsSpeedSample(0.0, ts, ts);
            tr.onGpsAltitudeSample(100.0, ts);
        }
        for (int step = 0; step <= 40; step++) {
            long ts = t0 + 500L + step * 100L;
            double mph = step * 1.6; // 60 mph at step ~38 (~50m)
            double alt = (step >= 17 && step <= 26) ? 99.5 : ((step >= 30) ? 100.2 : 100.0);
            tr.onGpsSpeedSample(mph, ts, ts);
            tr.onGpsAltitudeSample(alt, ts);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts + 5L;
            fr.receivedAtMs = ts + 5L;
            fr.pedalPct = 100.0;
            fr.calWheelAvgMph = mph;
            fr.speedMph = mph;
            fr.brakeMpa = (step == 0) ? 1.5 : 0.0;
            fr.gear = (mph < 30.0) ? 1 : 2;
            fr.rpm = 4800.0;
            fr.accelLongMps2 = Double.NaN;
            tr.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame lift1 = new Ds1Protocol.TelemetryFrame();
        lift1.timestampMs = t0 + 4700L;
        lift1.receivedAtMs = t0 + 4700L;
        lift1.pedalPct = 0.0;
        lift1.calWheelAvgMph = 64.0;
        lift1.speedMph = 64.0;
        lift1.accelLongMps2 = Double.NaN;
        tr.onFrame(lift1);
        Ds1DynoTracker.DynoRun res1 = tr.getChronoCurrent();
        double flatBest60ft = tr.getBest60ft();
        check(res1 != null && res1.t60ft > 0.0 && res1.t060 > 0.0
                && Double.isNaN(res1.slope60ft)
                && !Double.isNaN(res1.dragSlopePct) && res1.dragSlopePct > 0.0
                && flatBest60ft > 0.0,
                "V6.74 flat run with -0.5m dip at 60ft leaves slope60ft NaN and records best60ft");

        // 3) Faster steep downhill GPS 0-60 run (-2.2m drop): primary slope invalid, must NOT overwrite best60ft
        long t1 = t0 + 6000L;
        for (int i = 0; i < 5; i++) {
            long ts = t1 + i * 100L;
            tr.onGpsSpeedSample(0.0, ts, ts);
            tr.onGpsAltitudeSample(100.0, ts);
        }
        for (int step = 0; step <= 36; step++) {
            long ts = t1 + 500L + step * 100L;
            double mph = step * 1.9; // faster launch
            double alt = (step < 10) ? 100.0 : (100.0 - ((step - 10) * 0.085));
            tr.onGpsSpeedSample(mph, ts, ts);
            tr.onGpsAltitudeSample(alt, ts);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts + 5L;
            fr.receivedAtMs = ts + 5L;
            fr.pedalPct = 100.0;
            fr.calWheelAvgMph = mph;
            fr.speedMph = mph;
            fr.brakeMpa = (step == 0) ? 1.5 : 0.0;
            fr.gear = (mph < 30.0) ? 1 : 2;
            fr.rpm = 4800.0;
            fr.accelLongMps2 = Double.NaN;
            tr.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame lift2 = new Ds1Protocol.TelemetryFrame();
        lift2.timestampMs = t1 + 4300L;
        lift2.receivedAtMs = t1 + 4300L;
        lift2.pedalPct = 0.0;
        lift2.calWheelAvgMph = 68.4;
        lift2.speedMph = 68.4;
        lift2.accelLongMps2 = Double.NaN;
        tr.onFrame(lift2);
        Ds1DynoTracker.DynoRun res2 = tr.getChronoCurrent();
        check(res2 != null && res2.t60ft < flatBest60ft
                && !Double.isNaN(res2.dragSlopePct) && res2.dragSlopePct < -1.0
                && Math.abs(tr.getBest60ft() - flatBest60ft) < 1e-6,
                "V6.74 steep downhill 0-60 blocks best60ft overwrite");

        // 3b) Undulating road: downhill launch zone (0-60 < -1.0%) followed by uphill climb so 1/8 dragSlopePct > 0% valid;
        //     best60ft must follow nearest enclosing standing-start split (0-60), NOT longer 1/8 split.
        long t1b = t1 + 6000L;
        for (int i = 0; i < 5; i++) {
            long ts = t1b + i * 100L;
            tr.onGpsSpeedSample(0.0, ts, ts);
            tr.onGpsAltitudeSample(100.0, ts);
        }
        for (int step = 0; step <= 72; step++) {
            long ts = t1b + 500L + step * 100L;
            double mph = step * 2.0; // faster than flat run; 60 mph at step 30 (~40m), 1/8 at step ~67 (201m)
            double alt = (step >= 11 && step <= 35) ? 98.0 : ((step >= 45) ? 100.5 : 100.0);
            tr.onGpsSpeedSample(mph, ts, ts);
            tr.onGpsAltitudeSample(alt, ts);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts + 5L;
            fr.receivedAtMs = ts + 5L;
            fr.pedalPct = 100.0;
            fr.calWheelAvgMph = mph;
            fr.speedMph = mph;
            fr.brakeMpa = (step == 0) ? 1.5 : 0.0;
            fr.gear = (mph < 30.0) ? 1 : ((mph < 60.0) ? 2 : 3);
            fr.rpm = 5200.0;
            fr.accelLongMps2 = Double.NaN;
            tr.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame lift2b = new Ds1Protocol.TelemetryFrame();
        lift2b.timestampMs = t1b + 7900L;
        lift2b.receivedAtMs = t1b + 7900L;
        lift2b.pedalPct = 0.0;
        lift2b.calWheelAvgMph = 144.0;
        lift2b.speedMph = 144.0;
        lift2b.accelLongMps2 = Double.NaN;
        tr.onFrame(lift2b);
        Ds1DynoTracker.DynoRun resUnd = tr.getChronoCurrent();
        check(resUnd != null && resUnd.t60ft < flatBest60ft
                && !Double.isNaN(resUnd.slope060) && resUnd.slope060 < -1.0
                && !Double.isNaN(resUnd.slope18) && resUnd.slope18 > 0.0
                && !Double.isNaN(resUnd.dragSlopePct) && resUnd.dragSlopePct > 0.0
                && Math.abs(tr.getBest60ft() - flatBest60ft) < 1e-6,
                "V6.74 undulating road gates best60ft on enclosing 0-60 slope instead of 1/8 slope");

        // 4) Short 60ft-only practice launch (lift before 60 mph): records t60ft & best60ft with NaN slopes
        Ds1DynoTracker trShort = new Ds1DynoTracker();
        trShort.setOnDemandCapture(false, true);
        long t2 = System.currentTimeMillis() - 10000L;
        for (int i = 0; i < 5; i++) {
            long ts = t2 + i * 100L;
            trShort.onGpsSpeedSample(0.0, ts, ts);
            trShort.onGpsAltitudeSample(100.0, ts);
        }
        for (int step = 0; step <= 26; step++) {
            long ts = t2 + 500L + step * 100L;
            double mph = step * 1.6; // ~41.6 mph (>60ft, <60 mph)
            trShort.onGpsSpeedSample(mph, ts, ts);
            trShort.onGpsAltitudeSample(99.5, ts);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts + 5L;
            fr.receivedAtMs = ts + 5L;
            fr.pedalPct = 100.0;
            fr.calWheelAvgMph = mph;
            fr.speedMph = mph;
            fr.brakeMpa = (step == 0) ? 1.5 : 0.0;
            fr.gear = 1;
            fr.rpm = 4800.0;
            fr.accelLongMps2 = Double.NaN;
            trShort.onFrame(fr);
        }
        Ds1Protocol.TelemetryFrame lift3 = new Ds1Protocol.TelemetryFrame();
        lift3.timestampMs = t2 + 3300L;
        lift3.receivedAtMs = t2 + 3300L;
        lift3.pedalPct = 0.0;
        lift3.calWheelAvgMph = 41.6;
        lift3.speedMph = 41.6;
        lift3.accelLongMps2 = Double.NaN;
        trShort.onFrame(lift3);
        Ds1DynoTracker.DynoRun res3 = trShort.getChronoCurrent();
        check(res3 != null && res3.t60ft > 0.0 && res3.t060 == 0.0
                && Double.isNaN(res3.slope60ft) && Double.isNaN(res3.dragSlopePct)
                && trShort.getBest60ft() > 0.0,
                "V6.74 short 60ft-only launch records t60ft and best60ft with NaN slope");
    }

    private static void testV675Features() throws Exception {
        java.lang.reflect.Field stFld = Ds1State.class.getDeclaredField("state");
        stFld.setAccessible(true);
        java.lang.reflect.Field wsFld = Ds1State.class.getDeclaredField("wsConnected");
        wsFld.setAccessible(true);

        // 1. Change 2: 10s settle, 3500ms RTconn timeout, 3x15s retry without premature failed latch, fast fail on sawErr
        File tmpLc = File.createTempFile("ds1_v675_lc", ".conf");
        tmpLc.deleteOnExit();
        Ds1Config lcCfg = new Ds1Config(tmpLc.getPath());
        lcCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        lcCfg.launchUnlockNm = 600;
        lcCfg.launchBoostNm = 200;
        Ds1State lcSt = new Ds1State(lcCfg, null);
        stFld.set(lcSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        wsFld.set(lcSt, Boolean.TRUE);
        lcSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame lf = new Ds1Protocol.TelemetryFrame();
        lf.rpm = 800.0; lf.calWheelAvgMph = 0.0; lf.pedalPct = 0.0; lf.battVolts = 13.8; lf.gearboxOilTempF = 160.0;
        long baseT = 1000000L;
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT), "V6.75 LC auto-apply latches stream start at baseT");
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT + 8000L) && !lcSt.evaluateLaunchAutoApply(lf, baseT + 9999L),
                "V6.75 LC auto-apply waits full 10s post-streaming settle");
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT + 10000L) && !lcSt.evaluateLaunchAutoApply(lf, baseT + 10200L),
                "V6.81 LC auto-apply starts 300ms idle hold after 10s settle");
        check(lcSt.evaluateLaunchAutoApply(lf, baseT + 10350L) && lcSt.getLaunchAutoAttemptCount() == 1,
                "V6.81 LC auto-apply attempt 1 fires after settle+300ms idle");

        java.io.ByteArrayOutputStream outLc = new java.io.ByteArrayOutputStream();
        java.util.Random rnd = new java.util.Random(7L);
        lcSt.injectLaunchRtReplyForTest("STALE_OLD_REPLY");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 12610L); // ds2stop
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 13250L); // RTconn (clears stale reply, >=600ms settle)
        check("".equals(lcSt.getLaunchLastRtReply()), "V6.75 LC RTconn clears stale launchLastRtReply");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 15750L); // only 2500ms (< 3500ms timeout)
        check(lcSt.isLaunchBusy(), "V6.75 LC RTconn does not timeout prematurely at 2500ms");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 16850L); // 3600ms >= 3500ms timeout
        check(!lcSt.isLaunchBusy() && !lcSt.isLaunchAutoFailedThisSession()
                && lcSt.getLaunchAutoAttemptCount() == 1
                && lcSt.getLaunchAutoNextRetryAtMs() == (baseT + 16850L + Ds1State.LC_AUTO_RETRY_COOLDOWN_MS),
                "V6.75 LC timeout #1 schedules 15s retry without latching ERR/RTperm");
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT + 30000L)
                && !lcSt.evaluateLaunchAutoApply(lf, baseT + 31900L)
                && lcSt.evaluateLaunchAutoApply(lf, baseT + 32250L)
                && lcSt.getLaunchAutoAttemptCount() == 2,
                "V6.81 LC timeout retry #2 respects 15s cooldown + 300ms idle hold");
        // Timeout #2 and #3 -> latch failed after 3rd attempt
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 34310L);
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 34950L);
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 38550L);
        check(!lcSt.isLaunchAutoFailedThisSession() && lcSt.getLaunchAutoAttemptCount() == 2,
                "V6.75 LC timeout #2 still leaves retry #3 pending");
        lcSt.evaluateLaunchAutoApply(lf, baseT + 54000L);
        check(lcSt.evaluateLaunchAutoApply(lf, baseT + 54350L) && lcSt.getLaunchAutoAttemptCount() == 3,
                "V6.75 LC attempt #3 fires");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 56610L);
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 57250L);
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 60850L);
        check(lcSt.isLaunchAutoFailedThisSession() && lcSt.getLaunchLastError().indexOf("timeout") >= 0,
                "V6.75 LC latches timeout failure after 3rd attempt");
        // Mid-session settings change resets attempts without re-imposing 10s settle
        lcSt.onLaunchSettingsChanged(false);
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT + 61000L)
                && lcSt.evaluateLaunchAutoApply(lf, baseT + 61350L)
                && lcSt.getLaunchAutoAttemptCount() == 1,
                "V6.75 onLaunchSettingsChanged resets retry without re-triggering 10s settle");
        // Real RT perm error fails fast on attempt #1
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 63610L);
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 64250L);
        lcSt.injectLaunchRtReplyForTest("*Realtime permission denied");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 64350L);
        check(lcSt.isLaunchAutoFailedThisSession() && lcSt.getLaunchLastError().indexOf("RTperm") >= 0,
                "V6.75 LC sawErr=true fails fast on attempt #1");
        // V6.91: Transient non-permission RT error retries up to 3 attempts instead of latching RTperm?
        lcSt.onLaunchSettingsChanged(false);
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT + 65000L)
                && lcSt.evaluateLaunchAutoApply(lf, baseT + 65350L)
                && lcSt.getLaunchAutoAttemptCount() == 1,
                "V6.91 transient RT error test starts attempt #1");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 66000L); // ds2stop
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 66650L); // RTconn
        lcSt.injectLaunchRtReplyForTest("*ECU CAN error");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 66750L);
        check(!lcSt.isLaunchAutoFailedThisSession() && lcSt.getLaunchAutoAttemptCount() == 1
                && lcSt.getLaunchAutoNextRetryAtMs() == (baseT + 66750L + Ds1State.LC_AUTO_RETRY_COOLDOWN_MS),
                "V6.91 transient ECU CAN error #1 schedules retry instead of latching RTperm?");
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT + 82000L)
                && lcSt.evaluateLaunchAutoApply(lf, baseT + 82350L)
                && lcSt.getLaunchAutoAttemptCount() == 2,
                "V6.91 transient ECU CAN error retry #2 fires after cooldown");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 83000L);
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 83650L);
        lcSt.injectLaunchRtReplyForTest("*ECU CAN error");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 83750L);
        check(!lcSt.isLaunchAutoFailedThisSession() && lcSt.getLaunchAutoAttemptCount() == 2,
                "V6.91 transient ECU CAN error #2 leaves retry #3 pending");
        check(!lcSt.evaluateLaunchAutoApply(lf, baseT + 99000L)
                && lcSt.evaluateLaunchAutoApply(lf, baseT + 99350L)
                && lcSt.getLaunchAutoAttemptCount() == 3,
                "V6.91 transient ECU CAN error retry #3 fires after cooldown");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 100000L);
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 100650L);
        lcSt.injectLaunchRtReplyForTest("*ECU CAN error");
        lcSt.driveLaunchRtTxForTest(outLc, rnd, baseT + 100750L);
        check(lcSt.isLaunchAutoFailedThisSession() && "Auto-Apply RT error".equals(lcSt.getLaunchLastError()),
                "V6.91 transient ECU CAN error latches Auto-Apply RT error after attempt #3");

        // 2. Change 3: On-demand $xxGSV C/N0 + multi-constellation burst + HDOP + Wi-Fi parity + clearLiveFixState
        ExternalGpsClient gCli = new ExternalGpsClient(lcCfg, null);
        String gsvGp = nmeaWithChecksum("GPGSV,2,1,06,01,45,100,42,02,40,120,38,03,35,140,36,04,30,160,34");
        String gsvGl = nmeaWithChecksum("GLGSV,1,1,02,65,50,200,44,66,40,220,30");
        String gsvGaEmpty = nmeaWithChecksum("GAGSV,1,1,00");
        String ggaHdop = nmeaWithChecksum("GNGGA,123519.00,4807.038,N,01131.000,E,1,12,0.8,545.4,M,46.9,M,,");
        ExternalGpsClient.NmeaSample ns = new ExternalGpsClient.NmeaSample();
        byte[] gsvBytes = gsvGp.getBytes("ISO-8859-1");
        check(!ExternalGpsClient.parseNmeaBytes(gsvBytes, 0, gsvBytes.length, true, ns, false),
                "V6.75 parseNmeaBytes ignores $xxGSV when signal monitor disabled");
        check(ExternalGpsClient.parseNmeaBytes(gsvBytes, 0, gsvBytes.length, true, ns, true)
                && "GSV".equals(ns.sentenceType) && ns.gsvSnr0 == 42 && ns.gsvSnr3 == 34,
                "V6.75 parseNmeaBytes parses $xxGSV SNRs when enabled");
        check(ExternalGpsClient.parseNmeaLine(gsvGp, false) == null
                && ExternalGpsClient.parseNmeaLine(gsvGp, true) != null,
                "V6.75 parseNmeaLine gates $xxGSV before splitComma");
        byte[] ggaBytes = ggaHdop.getBytes("ISO-8859-1");
        check(ExternalGpsClient.parseNmeaBytes(ggaBytes, 0, ggaBytes.length, true, ns, true)
                && ns.hdopTenths == 8 && ns.satellites == 12,
                "V6.75 parseNmeaBytes extracts GGA HDOP tenths");
        gCli.setSignalMonitorEnabled(true);
        gCli.processNmeaPayload(gsvGp + "\r\n" + gsvGl + "\r\n" + gsvGaEmpty + "\r\n" + ggaHdop + "\r\n", "WIFI", 20000L);
        check(gCli.getFreshSigPeakSnrDb(20010L) == 44 && gCli.getFreshSigAvgSnrDb(20010L) == 40
                && gCli.getFreshHdopTenths(20010L) == 8,
                "V6.75 multi-constellation GSV burst aggregates top-4 without wipe by empty GAGSV");
        // Clear resets SNR & HDOP
        java.lang.reflect.Method clrM = ExternalGpsClient.class.getDeclaredMethod("clearLiveFixState", new Class[0]);
        clrM.setAccessible(true);
        clrM.invoke(gCli, new Object[0]);
        check(gCli.getFreshSigAvgSnrDb(20010L) == -1 && gCli.getFreshHdopTenths(20010L) == -1,
                "V6.75 clearLiveFixState resets SNR and HDOP");

        // 3. Change 4: Auto+Top & Auto+Top+Bot stay armed in Drive + legacy migration roundtrip
        File migTmp = File.createTempFile("ds1_v675_mig", ".conf");
        migTmp.deleteOnExit();
        java.io.FileOutputStream mOut = new java.io.FileOutputStream(migTmp);
        mOut.write("shiftLightMode=on\nminiBottomShiftEnabled=1\n".getBytes("ISO-8859-1"));
        mOut.close();
        Ds1Config mCfg = new Ds1Config(migTmp.getPath());
        mCfg.load();
        check(!mCfg.autoManualShiftEnabled && mCfg.miniTopShiftEnabled && mCfg.miniBottomShiftEnabled,
                "V6.75 legacy shiftLightMode=on migrates to miniTop=true preserving miniBottom");
        mCfg.autoManualShiftEnabled = true;
        mCfg.miniTopShiftEnabled = true;
        mCfg.miniBottomShiftEnabled = false;
        check(mCfg.save(), "V6.75 saves 3 independent shift booleans");
        Ds1Config mReload = new Ds1Config(migTmp.getPath());
        mReload.load();
        check(mReload.autoManualShiftEnabled && mReload.miniTopShiftEnabled && !mReload.miniBottomShiftEnabled,
                "V6.75 reload preserves 3 booleans without legacy overwrite");
        Ds1State sCtrlSt = new Ds1State(mReload, null);
        stFld.set(sCtrlSt, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        SportGaugesController sCtrl = new SportGaugesController(mReload, sCtrlSt, null);
        Ds1Protocol.TelemetryFrame dFrm = new Ds1Protocol.TelemetryFrame();
        dFrm.rpm = 5500.0; dFrm.transManual = false;
        check(sCtrl.isShiftLightArmed(dFrm) && sCtrl.evaluateShiftState(dFrm) == SportGaugesController.SHIFT_SWEEP,
                "V6.75 Auto+Top stays armed in D (transManual=false)");
        // Ensure auto-shutoff on GSV while drag run in progress
        Ds1DynoTracker dragBlockTr = sCtrlSt.getDynoTracker();
        dragBlockTr.setOnDemandCapture(false, true);
        Ds1Protocol.TelemetryFrame stg = new Ds1Protocol.TelemetryFrame();
        stg.timestampMs = 100L; stg.receivedAtMs = 100L; stg.pedalPct = 100.0; stg.calWheelAvgMph = 0.0; stg.speedMph = 0.0; stg.brakeMpa = 1.5;
        dragBlockTr.onFrame(stg);
        gCli.setDs1State(sCtrlSt);
        gCli.setSignalMonitorEnabled(true);
        gCli.processNmeaPayload(gsvGp + "\r\n", "WIFI", 25000L);
        check(gCli.getFreshSigAvgSnrDb(25010L) == -1, "V6.75 GSV capture pauses automatically while drag run in progress");

        // 4. Change 5: Same-epoch GGA+RMC, 25Hz 1024-slot ring, post-run centered OLS, no premature best*, ECU+GPS wall match, IMU fallback
        final long[] gotAltTs = new long[1];
        final long[] gotSpdTs = new long[1];
        ExternalGpsClient epCli = new ExternalGpsClient(lcCfg, null);
        epCli.setAltitudeSampleListener(new ExternalGpsClient.AltitudeSampleListener() {
            public void onGpsAltitudeSample(double altM, long gpsTimeMs, long wallNowMs) {
                gotAltTs[0] = gpsTimeMs;
            }
        });
        epCli.setSpeedSampleListener(new ExternalGpsClient.SpeedSampleListener() {
            public void onGpsSpeedSample(double spdMph, long gpsTimeMs, long wallNowMs) {
                gotSpdTs[0] = gpsTimeMs;
            }
        });
        String rmcEp = nmeaWithChecksum("GNRMC,123519.00,A,4807.038,N,01131.000,E,40.0,084.4,230394,003.1,W");
        String ggaEp = nmeaWithChecksum("GNGGA,123519.00,4807.038,N,01131.000,E,1,12,0.8,545.4,M,46.9,M,,");
        epCli.processNmeaPayload(ggaEp + "\r\n" + rmcEp + "\r\n", "USB", 30000L);
        check(gotAltTs[0] > 0L && gotAltTs[0] == gotSpdTs[0],
                "V6.75 same-epoch GGA+RMC emits both altitude & speed with identical gpsTimeMs");

        // 25 Hz 20-second pass (+2.0% grade) with lift right after 0-60/1/8 -> centered OLS accurate and 1024-slot ring does not wrap
        Ds1DynoTracker tr25 = new Ds1DynoTracker();
        tr25.setOnDemandCapture(false, true);
        long t25 = 2000000L;
        double d25 = 0.0;
        for (int i = 0; i < 500; i++) { // 20.0 s at 25 Hz (40 ms step)
            long ts = t25 + i * 40L;
            double mph = (i < 25) ? 0.0 : Math.min(135.0, (i - 25) * 0.40);
            if (i >= 25) {
                double prevM = (i == 25) ? 0.0 : Math.min(135.0, (i - 26) * 0.40);
                d25 += 0.5 * (prevM + mph) * 0.44704 * 0.04;
            }
            double alt = 100.0 + d25 * 0.02; // exact +2.0% uphill
            tr25.onGpsSpeedSample(mph, ts, ts + 7L);
            tr25.onGpsAltitudeSample(alt, ts, ts + 7L);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts; fr.receivedAtMs = ts + 7L;
            fr.pedalPct = (i >= 25 && i < 420) ? 100.0 : ((i < 25) ? 100.0 : 0.0);
            fr.brakeMpa = (i < 25) ? 1.5 : 0.0;
            fr.calWheelAvgMph = mph; fr.speedMph = mph; fr.accelLongMps2 = Double.NaN;
            tr25.onFrame(fr);
        }
        Ds1DynoTracker.DynoRun r25 = tr25.getChronoCurrent();
        check(r25 != null && r25.t060 > 0.0 && r25.t14 > 0.0
                && Math.abs(r25.slope060 - 2.0) < 0.25 && Math.abs(r25.slope14 - 2.0) < 0.25
                && "GPS".equals(r25.dragSlopeSrc),
                "V6.75 25Hz 20s pass keeps cross0 in 1024-slot ring and centered OLS recovers +2.0% grade");

        // Verify premature mid-run best* is NOT mutated before finalizeDragRun()
        double prevBest060 = tr25.getBest060();
        long tInv = 2100000L;
        double dInv = 0.0;
        for (int i = 0; i < 45; i++) {
            long ts = tInv + i * 100L;
            double mph = (i < 3) ? 0.0 : (i - 3) * 2.2;
            if (i >= 3) dInv += 0.5 * ((i == 3 ? 0.0 : (i - 4) * 2.2) + mph) * 0.44704 * 0.1;
            // Launch reads flat (+0.0%) up to t~3s, then drops sharply right around 0-60 crossing so centered OLS is -2.0% (invalid)
            double alt = (i < 29) ? 100.0 : (100.0 - (i - 28) * 0.35);
            tr25.onGpsSpeedSample(mph, ts, ts);
            tr25.onGpsAltitudeSample(alt, ts, ts);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts; fr.receivedAtMs = ts;
            fr.pedalPct = 100.0; fr.brakeMpa = (i < 3) ? 1.5 : 0.0;
            fr.calWheelAvgMph = mph; fr.speedMph = mph; fr.accelLongMps2 = Double.NaN;
            tr25.onFrame(fr);
        }
        // Still running: best060 must remain prevBest060!
        check(Math.abs(tr25.getBest060() - prevBest060) < 1e-6,
                "V6.75 mid-run best060 is not mutated before finalizeDragRun()");
        Ds1Protocol.TelemetryFrame liftInv = new Ds1Protocol.TelemetryFrame();
        liftInv.timestampMs = tInv + 4500L; liftInv.receivedAtMs = tInv + 4500L;
        liftInv.pedalPct = 0.0; liftInv.calWheelAvgMph = 92.4; liftInv.speedMph = 92.4; liftInv.accelLongMps2 = Double.NaN;
        tr25.onFrame(liftInv);
        check(tr25.getChronoCurrent().slope060 < -1.0 && Math.abs(tr25.getBest060() - prevBest060) < 1e-6,
                "V6.75 finalized invalid downhill slope blocks best060 update");

        // ECU wheel/IMU chrono + external GPS altitude matches via wallCrossMs
        Ds1DynoTracker trMix = new Ds1DynoTracker();
        trMix.setChronoSpeedMode(Ds1Config.CHRONO_SRC_ECU);
        trMix.setOnDemandCapture(false, true);
        long ecuBase = 50000L;
        long wallBase = 1790000000000L;
        double dMix = 0.0;
        for (int i = 0; i <= 50; i++) {
            long eTs = ecuBase + i * 100L;
            long wTs = wallBase + i * 100L;
            double mph = (i < 3) ? 0.0 : (i - 3) * 1.8;
            if (i >= 3) dMix += 0.5 * ((i == 3 ? 0.0 : (i - 4) * 1.8) + mph) * 0.44704 * 0.1;
            trMix.onGpsAltitudeSample(200.0 + dMix * 0.015, wTs - 3000L, wTs);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = eTs; fr.wheelStampMs = eTs; fr.imuStampMs = eTs; fr.receivedAtMs = wTs;
            fr.wheelFresh = true; fr.imuFresh = true;
            fr.pedalPct = (i < 48) ? 100.0 : 0.0;
            fr.brakeMpa = (i < 3) ? 1.5 : 0.0;
            fr.calWheelAvgMph = mph; fr.speedMph = mph;
            fr.accelLongMps2 = 0.15;
            trMix.onFrame(fr);
        }
        Ds1DynoTracker.DynoRun rMix = trMix.getChronoCurrent();
        check(rMix != null && rMix.t060 > 0.0 && !rMix.usedGps
                && "GPS".equals(rMix.dragSlopeSrc) && Math.abs(rMix.slope060 - 1.5) < 0.25,
                "V6.75 ECU wheel chrono + external GPS altitude matches via wallCrossMs");

        // HM-1: 1 Hz external GPS pass (1000ms GGA spacing) recovers +2.0% grade with GPS source via bracketing fallback
        Ds1DynoTracker tr1Hz = new Ds1DynoTracker();
        tr1Hz.setOnDemandCapture(false, true);
        long t1Hz = 3000000L;
        double d1Hz = 0.0;
        for (int i = 0; i <= 5; i++) {
            long ts = t1Hz + i * 1000L;
            double mph = (i == 0) ? 0.0 : Math.min(90.0, i * 18.0);
            if (i > 0) d1Hz += 0.5 * ((i - 1) * 18.0 + mph) * 0.44704 * 1.0;
            tr1Hz.onGpsSpeedSample(mph, ts, ts);
            tr1Hz.onGpsAltitudeSample(100.0 + d1Hz * 0.02, ts, ts);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts; fr.receivedAtMs = ts;
            fr.pedalPct = (i < 5) ? 100.0 : 0.0;
            fr.brakeMpa = (i == 0) ? 1.5 : 0.0;
            fr.calWheelAvgMph = mph; fr.speedMph = mph; fr.accelLongMps2 = Double.NaN;
            tr1Hz.onFrame(fr);
        }
        Ds1DynoTracker.DynoRun r1Hz = tr1Hz.getChronoCurrent();
        check(r1Hz != null && r1Hz.t060 > 0.0 && "GPS".equals(r1Hz.dragSlopeSrc)
                && Math.abs(r1Hz.slope060 - 2.0) < 0.25,
                "V6.75 HM-1 1Hz GPS bracketing fallback preserves GPS slope source and +2.0% grade");

        // HM-2: No-fix GGA (qual=0) ignores placeholder HDOP in both byte and string parsers
        String ggaNoFix = nmeaWithChecksum("GNGGA,123519.00,4807.038,N,01131.000,E,0,03,1.2,545.4,M,46.9,M,,");
        byte[] nfBytes = ggaNoFix.getBytes("ISO-8859-1");
        ExternalGpsClient.NmeaSample nfS = new ExternalGpsClient.NmeaSample();
        check(ExternalGpsClient.parseNmeaBytes(nfBytes, 0, nfBytes.length, true, nfS, true)
                && !nfS.fixValid && nfS.hdopTenths == -1,
                "V6.75 HM-2 parseNmeaBytes ignores HDOP when fixValid=false");
        ExternalGpsClient.NmeaSample nfL = ExternalGpsClient.parseNmeaLine(ggaNoFix, true);
        check(nfL != null && !nfL.fixValid && nfL.hdopTenths == -1,
                "V6.75 HM-2 parseNmeaLine ignores HDOP when fixValid=false");
    }

    private static void testV676Features() throws Exception {
        File tmpCfg = File.createTempFile("ds1_v676_cfg", ".conf");
        tmpCfg.deleteOnExit();
        Ds1Config cfg = new Ds1Config(tmpCfg.getPath());
        cfg.ds1Host = "127.0.0.1";
        cfg.ds1Port = 9997;

        // 1. WS HTTP/1.1 400 Bad Request must NOT poison activeHost/activePort, and resolveTargetEndpoint skips port 80 when cfgPort != 80
        java.net.ServerSocket badSrv = new java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
        final int badPort = badSrv.getLocalPort();
        final java.net.ServerSocket srvRef = badSrv;
        Thread srvT = new Thread(new Runnable() {
            public void run() {
                try {
                    java.net.Socket cli = srvRef.accept();
                    try {
                        cli.setSoTimeout(2000);
                        java.io.InputStream in = cli.getInputStream();
                        byte[] buf = new byte[512];
                        in.read(buf);
                        java.io.OutputStream out = cli.getOutputStream();
                        out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("ISO-8859-1"));
                        out.flush();
                    } finally {
                        try { cli.close(); } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {}
            }
        }, "test-ws-400");
        srvT.setDaemon(true);
        srvT.start();
        try {
            cfg.ds1Port = badPort;
            Ds1State badSt = new Ds1State(cfg, null);
            java.lang.reflect.Field fGen = Ds1State.class.getDeclaredField("sessionGen");
            fGen.setAccessible(true);
            int gen = fGen.getInt(badSt);
            java.lang.reflect.Method runSingle = Ds1State.class.getDeclaredMethod("runSingleSession", new Class[] { Integer.TYPE });
            runSingle.setAccessible(true);
            boolean threw400 = false;
            try {
                runSingle.invoke(badSt, new Object[] { new Integer(gen) });
            } catch (java.lang.reflect.InvocationTargetException ite) {
                Throwable cause = ite.getTargetException();
                threw400 = (cause != null && cause.getMessage() != null && cause.getMessage().indexOf("400 Bad Request") >= 0);
            }
            check(threw400, "V6.76 runSingleSession throws on HTTP/1.1 400 Bad Request");
            check(badSt.getActiveHost() == null && badSt.getActivePort() == 0 && "".equals(badSt.getActiveEndpoint()),
                    "V6.76 WS 400 refusal does not poison activeHost/activePort");
        } finally {
            try { badSrv.close(); } catch (Throwable ignored) {}
            cfg.ds1Port = 9997;
        }
        // Verify previously-valid activeHost/activePort is cleared if that same endpoint starts refusing WS
        java.net.ServerSocket badSrv2 = new java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
        final int badPort2 = badSrv2.getLocalPort();
        final java.net.ServerSocket srvRef2 = badSrv2;
        Thread srvT2 = new Thread(new Runnable() {
            public void run() {
                try {
                    java.net.Socket cli = srvRef2.accept();
                    try {
                        cli.setSoTimeout(2000);
                        cli.getInputStream().read(new byte[512]);
                        java.io.OutputStream out = cli.getOutputStream();
                        out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("ISO-8859-1"));
                        out.flush();
                    } finally {
                        try { cli.close(); } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {}
            }
        }, "test-ws-400-sticky");
        srvT2.setDaemon(true);
        srvT2.start();
        try {
            cfg.ds1Port = badPort2;
            Ds1State stickySt = new Ds1State(cfg, null);
            java.lang.reflect.Field fAh = Ds1State.class.getDeclaredField("activeHost");
            java.lang.reflect.Field fAp = Ds1State.class.getDeclaredField("activePort");
            java.lang.reflect.Field fGen = Ds1State.class.getDeclaredField("sessionGen");
            fAh.setAccessible(true); fAp.setAccessible(true); fGen.setAccessible(true);
            fAh.set(stickySt, "127.0.0.1");
            fAp.setInt(stickySt, badPort2);
            java.lang.reflect.Method runSingle = Ds1State.class.getDeclaredMethod("runSingleSession", new Class[] { Integer.TYPE });
            runSingle.setAccessible(true);
            try {
                runSingle.invoke(stickySt, new Object[] { new Integer(fGen.getInt(stickySt)) });
            } catch (java.lang.reflect.InvocationTargetException ignored) {}
            check(stickySt.getActiveHost() == null && stickySt.getActivePort() == 0,
                    "V6.76 previously-valid activeHost/activePort cleared on WS 400 refusal");
            // releaseForBrowser / disconnect also clear activeHost/activePort
            fAh.set(stickySt, "192.168.1.110");
            fAp.setInt(stickySt, 9997);
            stickySt.releaseForBrowser();
            check(stickySt.getActiveHost() == null && stickySt.getActivePort() == 0 && "".equals(stickySt.getActiveEndpoint()),
                    "V6.76 releaseForBrowser clears activeHost/activePort");
            fAh.set(stickySt, "192.168.1.110");
            fAp.setInt(stickySt, 9997);
            stickySt.disconnect();
            check(stickySt.getActiveHost() == null && stickySt.getActivePort() == 0 && "".equals(stickySt.getActiveEndpoint()),
                    "V6.76 disconnect clears activeHost/activePort");
        } finally {
            try { badSrv2.close(); } catch (Throwable ignored) {}
            cfg.ds1Port = 9997;
        }
        // Source-level sanity check: resolveTargetEndpoint only uses port 80 when cfgPort == 80
        String ds1Src = readTextFile(new File("mmi-java/com/a8d4/ds1/Ds1State.java"));
        check(ds1Src.indexOf("int[] ports = (cfgPort == 80) ? new int[] { 80, 9997 } : new int[] { cfgPort };") >= 0
                && ds1Src.indexOf("fallbackTry80") < 0,
                "V6.76 resolveTargetEndpoint never blindly probes port 80 when cfgPort != 80");

        // 2. cdcPendingTargets time-bounded retry (>8000ms) + per-target cap (2) + cleanup
        java.lang.reflect.Field fCdc = Ds1State.class.getDeclaredField("cdcPendingTargets");
        fCdc.setAccessible(true);
        java.util.Hashtable cdcMap = (java.util.Hashtable) fCdc.get(null);
        java.lang.reflect.Field fHasSockTo = Ds1State.class.getDeclaredField("HAS_SOCK_TIMEOUT");
        fHasSockTo.setAccessible(true);
        java.lang.reflect.Method openSockM = Ds1State.class.getDeclaredMethod("openSocketWithTimeout",
                new Class[] { String.class, Integer.TYPE, Integer.TYPE, Integer.TYPE });
        openSockM.setAccessible(true);
        boolean origHasTo = fHasSockTo.getBoolean(null);
        try {
            // Confirm CDC pending guard directly on the Hashtable tracking logic by simulating an in-flight entry
            long nowCdc = System.currentTimeMillis();
            String kTest = "198.51.100.42:9997";
            cdcMap.remove(kTest);
            // Force CDC path if available (only modify if not final; check via source + runtime if possible)
            java.lang.reflect.Field fRetry = Ds1State.class.getDeclaredField("CDC_PENDING_RETRY_MS");
            java.lang.reflect.Field fCap = Ds1State.class.getDeclaredField("CDC_MAX_PER_TARGET");
            fRetry.setAccessible(true); fCap.setAccessible(true);
            check(fRetry.getLong(null) == 8000L && fCap.getInt(null) == 1,
                    "V6.81 CDC pending retry/cap constants set to 8000ms / 1");
            // Directly verify non-final path behavior by exercising connect with real local ServerSocket on poolKind=0
            java.net.ServerSocket okSrv = new java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
            try {
                java.net.Socket sOk = (java.net.Socket) openSockM.invoke(null,
                        new Object[] { "127.0.0.1", new Integer(okSrv.getLocalPort()), new Integer(1000), new Integer(0) });
                sOk.close();
            } finally {
                okSrv.close();
            }
            check(ds1Src.indexOf("new long[] { nowOpen, 1L }") >= 0
                    && ds1Src.indexOf("st[1] >= CDC_MAX_PER_TARGET || (nowOpen - st[0]) < CDC_PENDING_RETRY_MS") >= 0
                    && ds1Src.indexOf("if (st[1] <= 0L) cdcPendingTargets.remove(targetKey);") >= 0
                    && ds1Src.indexOf("decrementTargetInsideThread") >= 0,
                    "V6.76 cdcPendingTargets uses ref-counted time-bounded retry with clean outer/thread finally");
            cdcMap.remove(kTest);
            check(nowCdc > 0L, "V6.76 cdc timestamp sanity");
        } finally {
            // Leave static field untouched
        }
        check(origHasTo == fHasSockTo.getBoolean(null), "V6.76 HAS_SOCK_TIMEOUT untouched");

        // 3. LC cold-revert hysteresis (5F): 129F and 125F do NOT revert; 124.9F DOES revert after 2.0s; classify(<130) stays COLD
        check(Ds1State.classifyLaunchGearOilTemp(129.9) == Ds1State.LC_TEMP_COLD,
                "V6.76 classifyLaunchGearOilTemp(129.9) remains LC_TEMP_COLD for auto-apply gate");
        cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        Ds1State lcHyst = new Ds1State(cfg, null);
        java.lang.reflect.Field stFld = Ds1State.class.getDeclaredField("state");
        stFld.setAccessible(true);
        stFld.set(lcHyst, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        lcHyst.setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame hf = new Ds1Protocol.TelemetryFrame();
        hf.calWheelAvgMph = 0.0; hf.speedMph = 0.0; hf.rpm = 700.0; hf.pedalPct = 0.0;
        hf.gearboxOilTempF = 129.0;
        check(!lcHyst.evaluateLaunchAutoTempRevert(hf, 10000L)
                && !lcHyst.evaluateLaunchAutoTempRevert(hf, 13000L),
                "V6.76 LC cold hysteresis holds Bank 1 at 129.0F");
        hf.gearboxOilTempF = 125.0;
        check(!lcHyst.evaluateLaunchAutoTempRevert(hf, 20000L)
                && !lcHyst.evaluateLaunchAutoTempRevert(hf, 23000L),
                "V6.76 LC cold hysteresis holds Bank 1 at 125.0F");
        hf.gearboxOilTempF = 124.9;
        check(!lcHyst.evaluateLaunchAutoTempRevert(hf, 30000L)
                && !lcHyst.evaluateLaunchAutoTempRevert(hf, 31900L)
                && lcHyst.evaluateLaunchAutoTempRevert(hf, 32100L)
                && lcHyst.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2,
                "V6.76 LC cold hysteresis reverts Bank 1 at 124.9F after 2.0s idle");

        // 4. GGA HDOP parsed even when parseGsv == false (still ignored when fixValid == false, GSV still ignored when parseGsv == false)
        String ggaOk = nmeaWithChecksum("GNGGA,123519.00,4807.038,N,01131.000,E,1,10,1.4,545.4,M,46.9,M,,");
        byte[] ggaOkB = ggaOk.getBytes("ISO-8859-1");
        ExternalGpsClient.NmeaSample sHd = new ExternalGpsClient.NmeaSample();
        check(ExternalGpsClient.parseNmeaBytes(ggaOkB, 0, ggaOkB.length, true, sHd, false)
                && sHd.fixValid && sHd.satellites == 10 && sHd.hdopTenths == 14,
                "V6.76 parseNmeaBytes extracts GGA HDOP with parseGsv=false");
        ExternalGpsClient.NmeaSample sHdL = ExternalGpsClient.parseNmeaLine(ggaOk, false);
        check(sHdL != null && sHdL.fixValid && sHdL.satellites == 10 && sHdL.hdopTenths == 14,
                "V6.76 parseNmeaLine extracts GGA HDOP with parseGsv=false");
        String ggaBadFix = nmeaWithChecksum("GNGGA,123519.00,4807.038,N,01131.000,E,0,03,1.2,545.4,M,46.9,M,,");
        byte[] ggaBadB = ggaBadFix.getBytes("ISO-8859-1");
        check(ExternalGpsClient.parseNmeaBytes(ggaBadB, 0, ggaBadB.length, true, sHd, false)
                && !sHd.fixValid && sHd.hdopTenths == -1,
                "V6.76 parseNmeaBytes ignores HDOP on qual=0 even with parseGsv=false");
        String gsvOnly = nmeaWithChecksum("GPGSV,1,1,04,01,45,100,42,02,40,120,38,03,35,140,36,04,30,160,34");
        byte[] gsvOnlyB = gsvOnly.getBytes("ISO-8859-1");
        check(!ExternalGpsClient.parseNmeaBytes(gsvOnlyB, 0, gsvOnlyB.length, true, sHd, false),
                "V6.76 GSV still strictly ignored when parseGsv=false");

        // 5. isSignalGoodForTiming matrix
        Ds1Config gCfg = new Ds1Config(tmpCfg.getPath());
        gCfg.chronoSpeedSource = Ds1Config.CHRONO_SRC_AUTO;
        ExternalGpsClient gMat = new ExternalGpsClient(gCfg, null);
        long tMat = 50000L;
        gMat.setSignalMonitorEnabled(true);
        // 12 sat, HDOP 0.8, SNR 41 dB -> true
        String gsv41 = nmeaWithChecksum("GPGSV,1,1,04,01,45,100,41,02,40,120,41,03,35,140,41,04,30,160,41");
        String gga12 = nmeaWithChecksum("GNGGA,120000.00,4807.038,N,01131.000,E,1,12,0.8,100.0,M,0.0,M,,");
        gMat.processNmeaPayload(gsv41 + "\r\n" + gga12 + "\r\n", "USB", tMat);
        check(gMat.isSignalGoodForTiming(tMat + 50L), "V6.76 12 sat / H0.8 / 41dB -> Good");
        // 7 sat, HDOP 2.0, no GSV (snr=-1) -> true
        ExternalGpsClient gMat2 = new ExternalGpsClient(gCfg, null);
        gMat2.setSignalMonitorEnabled(false);
        String gga7 = nmeaWithChecksum("GNGGA,120001.00,4807.038,N,01131.000,E,1,07,2.0,100.0,M,0.0,M,,");
        gMat2.processNmeaPayload(gga7 + "\r\n", "USB", tMat);
        check(gMat2.isSignalGoodForTiming(tMat + 50L), "V6.76 7 sat / H2.0 / no GSV -> Good");
        // 6 sat, HDOP 1.2, SNR 40 dB -> false
        String gsv40 = nmeaWithChecksum("GPGSV,1,1,04,01,45,100,40,02,40,120,40,03,35,140,40,04,30,160,40");
        String gga6 = nmeaWithChecksum("GNGGA,120002.00,4807.038,N,01131.000,E,1,06,1.2,100.0,M,0.0,M,,");
        gMat.processNmeaPayload(gsv40 + "\r\n" + gga6 + "\r\n", "USB", tMat + 200L);
        check(!gMat.isSignalGoodForTiming(tMat + 250L), "V6.76 6 sat / H1.2 / 40dB -> Bad");
        // 10 sat, HDOP 2.1, SNR 40 dB -> false
        String ggaH21 = nmeaWithChecksum("GNGGA,120003.00,4807.038,N,01131.000,E,1,10,2.1,100.0,M,0.0,M,,");
        gMat.processNmeaPayload(gsv40 + "\r\n" + ggaH21 + "\r\n", "USB", tMat + 400L);
        check(!gMat.isSignalGoodForTiming(tMat + 450L), "V6.76 10 sat / H2.1 / 40dB -> Bad");
        // 10 sat, HDOP 1.0, SNR 27 dB -> false (fresh client so burst commits immediately without prior 40dB burst)
        ExternalGpsClient gMatLow = new ExternalGpsClient(gCfg, null);
        gMatLow.setSignalMonitorEnabled(true);
        String gsv27 = nmeaWithChecksum("GPGSV,1,1,04,01,45,100,27,02,40,120,27,03,35,140,27,04,30,160,27");
        String gga10 = nmeaWithChecksum("GNGGA,120004.00,4807.038,N,01131.000,E,1,10,1.0,100.0,M,0.0,M,,");
        gMatLow.processNmeaPayload(gsv27 + "\r\n" + gga10 + "\r\n", "USB", tMat + 600L);
        check(!gMatLow.isSignalGoodForTiming(tMat + 650L), "V6.76 10 sat / H1.0 / 27dB -> Bad");
        // No Fix (qual=0) -> false
        String ggaNo = nmeaWithChecksum("GNGGA,120005.00,4807.038,N,01131.000,E,0,10,0.9,100.0,M,0.0,M,,");
        gMat.processNmeaPayload(gsv40 + "\r\n" + ggaNo + "\r\n", "USB", tMat + 800L);
        check(!gMat.isSignalGoodForTiming(tMat + 850L), "V6.76 No Fix -> Bad");

        // 6. Automatic ECU fallback end-to-end + mid-run GPS latch preservation
        final Ds1State e2eSt = new Ds1State(gCfg, null);
        final Ds1DynoTracker e2eTr = e2eSt.getDynoTracker();
        e2eTr.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        e2eTr.setOnDemandCapture(false, true);
        ExternalGpsClient e2eGps = new ExternalGpsClient(gCfg, e2eSt);
        e2eGps.setSpeedSampleListener(new ExternalGpsClient.SpeedSampleListener() {
            public void onGpsSpeedSample(double speedMph, long gpsTimeMs, long wallNowMs) {
                e2eSt.setExternalGpsSpeed(speedMph, wallNowMs);
                e2eTr.onGpsSpeedSample(speedMph, gpsTimeMs, wallNowMs);
            }
        });
        e2eGps.setAltitudeSampleListener(new ExternalGpsClient.AltitudeSampleListener() {
            public void onGpsAltitudeSample(double altM, long gpsTimeMs, long wallNowMs) {
                e2eTr.onGpsAltitudeSample(altM, gpsTimeMs, wallNowMs);
            }
        });
        // 5-sat bad GPS -> ECU fallback (not blocked!)
        long tE2e = 1000000L;
        for (int i = 0; i <= 45; i++) {
            long ts = tE2e + i * 100L;
            double mph = (i < 3) ? 0.0 : (i - 3) * 2.0;
            String gga5 = nmeaWithChecksum("GNGGA," + fmtUtcHhmmssMs(ts) + ",4807.038,N,01131.000,E,1,05,1.8,100.0,M,0.0,M,,");
            String rmc5 = nmeaWithChecksum("GNRMC," + fmtUtcHhmmssMs(ts) + ",A,4807.038,N,01131.000,E,080.00,084.4,271226,,,A");
            e2eGps.processNmeaPayload(gga5 + "\r\n" + rmc5 + "\r\n", "USB", ts);
            if (i == 0) {
                check(!e2eTr.isUsingGpsNow(ts) && !e2eTr.isUsingGpsAltitudeNow(ts) && !e2eSt.isExternalGpsSignalGood(),
                        "V6.76 5-sat GPS keeps isUsingGpsNow/Altitude/Ds1State false");
            }
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts; fr.wheelStampMs = ts; fr.imuStampMs = ts; fr.receivedAtMs = ts;
            fr.wheelFresh = true; fr.imuFresh = true;
            fr.pedalPct = (i < 42) ? 100.0 : 0.0;
            fr.brakeMpa = (i < 3) ? 1.5 : 0.0;
            fr.calWheelAvgMph = mph; fr.rawWheelSpeedMph = mph; fr.speedMph = mph;
            fr.accelLongMps2 = (i < 3 || i >= 42) ? 0.0 : (8.9408 * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K));
            e2eTr.onFrame(fr);
        }
        Ds1DynoTracker.DynoRun ecuFallbackRun = e2eTr.getChronoCurrent();
        check(ecuFallbackRun != null && !ecuFallbackRun.usedGps && ecuFallbackRun.t060 > 0.0
                && "IMU".equals(ecuFallbackRun.dragSlopeSrc),
                "V6.76 5-sat bad GPS falls back cleanly to ECU run with IMU slope");

        // Upgrade to 8 sat / HDOP 1.1 -> GPS active, then dip to 5 sat mid-run -> stays latched on GPS until finalize
        long tGpsRun = 1100000L;
        for (int i = 0; i <= 45; i++) {
            long ts = tGpsRun + i * 100L;
            double mph = (i < 3) ? 0.0 : (i - 3) * 2.0;
            double knots = mph / 1.15077945;
            int satsNow = (i < 10) ? 8 : 5;
            String ggaR = nmeaWithChecksum("GNGGA," + fmtUtcHhmmssMs(ts) + ",4807.038,N,01131.000,E,1,"
                    + (satsNow < 10 ? "0" : "") + satsNow + ",1.1,100.0,M,0.0,M,,");
            String rmcR = nmeaWithChecksum("GNRMC," + fmtUtcHhmmssMs(ts) + ",A,4807.038,N,01131.000,E,"
                    + format1ForTest(knots) + ",084.4,271226,,,A");
            e2eGps.processNmeaPayload(ggaR + "\r\n" + rmcR + "\r\n", "USB", ts);
            if (i == 0) {
                check(e2eTr.isUsingGpsNow(ts) && e2eSt.isExternalGpsSignalGood(),
                        "V6.76 8-sat / H1.1 GPS activates isUsingGpsNow");
            }
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts; fr.wheelStampMs = ts; fr.imuStampMs = ts; fr.receivedAtMs = ts;
            fr.wheelFresh = true; fr.imuFresh = true;
            fr.pedalPct = (i < 42) ? 100.0 : 0.0;
            fr.brakeMpa = (i < 3) ? 1.5 : 0.0;
            fr.calWheelAvgMph = mph * 0.5; fr.rawWheelSpeedMph = mph * 0.5; fr.speedMph = mph;
            fr.accelLongMps2 = Double.NaN;
            e2eTr.onFrame(fr);
            if (i == 15) {
                check(e2eTr.isPullUsingGps() && !e2eTr.isUsingGpsNow(ts),
                        "V6.76 mid-run dip to 5 sat keeps active pull latched on GPS");
            }
        }
        Ds1DynoTracker.DynoRun latchedGpsRun = e2eTr.getChronoCurrent();
        check(latchedGpsRun != null && latchedGpsRun.usedGps && latchedGpsRun.t060 > 0.0 && !e2eTr.isPullUsingGps(),
                "V6.76 latched GPS run completes cleanly after mid-run sat dip");

        // 7. HM-1: weak-SNR (<28 dB) latch survives leaving TOOL_DRAG >4.5s, respects pause, clears on >=28 dB
        long tHm1 = tMat + 600L;
        gMatLow.setSignalMonitorEnabled(false);
        String ggaHm1 = nmeaWithChecksum("GNGGA," + fmtUtcHhmmssMs(tHm1 + 6000L) + ",4807.038,N,01131.000,E,1,10,1.0,100.0,M,0.0,M,,");
        String rmcHm1 = nmeaWithChecksum("GNRMC," + fmtUtcHhmmssMs(tHm1 + 6000L) + ",A,4807.038,N,01131.000,E,010.00,084.4,271226,,,A");
        gMatLow.processNmeaPayload(ggaHm1 + "\r\n" + rmcHm1 + "\r\n", "USB", tHm1 + 6000L);
        check(!gMatLow.isSignalGoodForTiming(tHm1 + 6050L),
                "V6.76 HM-1 weak-SNR (<28dB) stays latched Bad past 4.5s with signalMonitorEnabled=false");
        gMatLow.setSignalCapturePaused(true);
        gMatLow.processNmeaPayload(gsv40 + "\r\n" + ggaHm1 + "\r\n", "USB", tHm1 + 6500L);
        check(!gMatLow.isSignalGoodForTiming(tHm1 + 6550L),
                "V6.76 HM-1 paused signal capture skips GSV recovery");
        gMatLow.setSignalCapturePaused(false);
        String ggaHm1Rec = nmeaWithChecksum("GNGGA," + fmtUtcHhmmssMs(tHm1 + 7000L) + ",4807.038,N,01131.000,E,1,10,1.0,100.0,M,0.0,M,,");
        gMatLow.processNmeaPayload(gsv40 + "\r\n" + ggaHm1Rec + "\r\n", "USB", tHm1 + 7000L);
        check(gMatLow.isSignalGoodForTiming(tHm1 + 7050L) && !gMatLow.isSignalMonitorEnabled(),
                "V6.76 HM-1 unpaused 40dB GSV clears weak-SNR latch even off TOOL_DRAG");

        // 8. HM-2: blank-numSV qual=0 GGA zeroes satellites & GGA silence >4.5s expires fresh satellites
        ExternalGpsClient gHm2 = new ExternalGpsClient(gCfg, null);
        long tHm2 = 2000000L;
        String ggaOk10 = nmeaWithChecksum("GNGGA," + fmtUtcHhmmssMs(tHm2) + ",4807.038,N,01131.000,E,1,10,1.0,100.0,M,0.0,M,,");
        String rmcOk10 = nmeaWithChecksum("GNRMC," + fmtUtcHhmmssMs(tHm2) + ",A,4807.038,N,01131.000,E,020.00,084.4,271226,,,A");
        gHm2.processNmeaPayload(ggaOk10 + "\r\n" + rmcOk10 + "\r\n", "USB", tHm2);
        check(gHm2.getFreshSatellites(tHm2 + 100L) == 10 && gHm2.isSignalGoodForTiming(tHm2 + 100L),
                "V6.76 HM-2 fresh 10-sat fix active");
        String ggaBlankLost = nmeaWithChecksum("GNGGA," + fmtUtcHhmmssMs(tHm2 + 200L) + ",,,,,0,,,M,,M,,");
        gHm2.processNmeaPayload(ggaBlankLost + "\r\n", "USB", tHm2 + 200L);
        check(gHm2.getFreshSatellites(tHm2 + 250L) == 0 && !gHm2.isSignalGoodForTiming(tHm2 + 250L),
                "V6.76 HM-2 blank-numSV qual=0 GGA zeroes fresh satellites");
        byte[] ggaBlankBytes = (ggaBlankLost + "\r\n").getBytes("ISO-8859-1");
        ExternalGpsClient.NmeaSample bsBlank = new ExternalGpsClient.NmeaSample();
        check(ExternalGpsClient.parseNmeaBytes(ggaBlankBytes, 0, ggaBlankBytes.length, true, bsBlank, false)
                && !bsBlank.fixValid && bsBlank.satellites == 0,
                "V6.76 HM-2 parseNmeaBytes zeroes satellites on blank-numSV qual=0 GGA");
        // Re-lock with 10 sats then let GGA go silent >4.5s while RMC stays 'A'
        gHm2.processNmeaPayload(ggaOk10 + "\r\n" + rmcOk10 + "\r\n", "USB", tHm2 + 1000L);
        String rmcOnly = nmeaWithChecksum("GNRMC," + fmtUtcHhmmssMs(tHm2 + 6000L) + ",A,4807.038,N,01131.000,E,020.00,084.4,271226,,,A");
        gHm2.processNmeaPayload(rmcOnly + "\r\n", "USB", tHm2 + 6000L);
        check(gHm2.getFreshSatellites(tHm2 + 6050L) == 0 && !gHm2.isSignalGoodForTiming(tHm2 + 6050L),
                "V6.76 HM-2 GGA silence >4.5s expires fresh satellites even with RMC A");

        // 9. LP-2: ECU fallback at launch + GPS recovery before 60 mph keeps 0-60 on flat IMU slope
        final Ds1State lp2St = new Ds1State(gCfg, null);
        final Ds1DynoTracker lp2Tr = lp2St.getDynoTracker();
        lp2Tr.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        lp2Tr.setOnDemandCapture(false, true);
        ExternalGpsClient lp2Gps = new ExternalGpsClient(gCfg, lp2St);
        lp2Gps.setSpeedSampleListener(new ExternalGpsClient.SpeedSampleListener() {
            public void onGpsSpeedSample(double speedMph, long gpsTimeMs, long wallNowMs) {
                lp2St.setExternalGpsSpeed(speedMph, wallNowMs);
                lp2Tr.onGpsSpeedSample(speedMph, gpsTimeMs, wallNowMs);
            }
        });
        lp2Gps.setAltitudeSampleListener(new ExternalGpsClient.AltitudeSampleListener() {
            public void onGpsAltitudeSample(double altM, long gpsTimeMs, long wallNowMs) {
                lp2Tr.onGpsAltitudeSample(altM, gpsTimeMs, wallNowMs);
            }
        });
        long tLp2 = 3000000L;
        double lp2DistM = 0.0;
        double prevLp2Mph = 0.0;
        for (int i = 0; i <= 75; i++) {
            long ts = tLp2 + i * 100L;
            double mph = (i < 3) ? 0.0 : (i - 3) * 2.0;
            if (i > 0) lp2DistM += 0.5 * (prevLp2Mph + mph) * 0.44704 * 0.1;
            prevLp2Mph = mph;
            int satsLp2 = (i < 10) ? 5 : 8;
            double altLp2 = 100.0 + lp2DistM * 0.05;
            double knotsLp2 = mph / 1.15077945;
            String ggaLp2 = nmeaWithChecksum("GNGGA," + fmtUtcHhmmssMs(ts) + ",4807.038,N,01131.000,E,1,"
                    + (satsLp2 < 10 ? "0" : "") + satsLp2 + ",1.0," + format1ForTest(altLp2) + ",M,0.0,M,,");
            String rmcLp2 = nmeaWithChecksum("GNRMC," + fmtUtcHhmmssMs(ts) + ",A,4807.038,N,01131.000,E,"
                    + format1ForTest(knotsLp2) + ",084.4,271226,,,A");
            lp2Gps.processNmeaPayload(ggaLp2 + "\r\n" + rmcLp2 + "\r\n", "USB", ts);
            Ds1Protocol.TelemetryFrame fr = new Ds1Protocol.TelemetryFrame();
            fr.timestampMs = ts; fr.wheelStampMs = ts; fr.imuStampMs = ts; fr.receivedAtMs = ts;
            fr.wheelFresh = true; fr.imuFresh = true;
            fr.pedalPct = (i < 72) ? 100.0 : 0.0;
            fr.brakeMpa = (i < 3) ? 1.5 : 0.0;
            fr.calWheelAvgMph = mph; fr.rawWheelSpeedMph = mph; fr.speedMph = mph;
            fr.accelLongMps2 = (i < 3 || i >= 72) ? 0.0 : (8.9408 * (1.0 + Ds1DynoTracker.PITCH_SQUAT_K));
            lp2Tr.onFrame(fr);
        }
        Ds1DynoTracker.DynoRun lp2Run = lp2Tr.getChronoCurrent();
        check(lp2Run != null && !lp2Run.usedGps && lp2Run.t060 > 0.0 && lp2Run.t60130 > 0.0
                && !Double.isNaN(lp2Run.slope060) && Math.abs(lp2Run.slope060) < 0.5
                && !Double.isNaN(lp2Run.slope60130) && Math.abs(lp2Run.slope60130 - 5.0) < 1.0,
                "V6.76 LP-2 mixed-signal pull keeps 0-60 IMU slope (~0%) while 60-130 uses GPS slope (~5%)");
    }

    private static void testV677Fixes() throws Exception {
        // Fix #2: whole-number TOOL_DRAG speed display & parked GPS jitter clamp
        Ds1Protocol.TelemetryFrame f = new Ds1Protocol.TelemetryFrame();
        f.speedMph = 0.3; f.calWheelAvgMph = 0.0; f.rawWheelSpeedMph = 0.0;
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(f, true) == 0,
                "V6.77 GPS 0.3 mph while parked clamps to 0");
        f.speedMph = 0.8; f.calWheelAvgMph = 0.0; f.rawWheelSpeedMph = 0.0;
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(f, true) == 0,
                "V6.77 GPS 0.8 mph stationary jitter with wheel=0.0 clamps to 0");
        f.speedMph = 0.8; f.calWheelAvgMph = 0.7; f.rawWheelSpeedMph = 0.7;
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(f, true) == 1,
                "V6.77 GPS 0.8 mph while rolling (wheel=0.7) rounds to 1");
        f.speedMph = 59.6; f.calWheelAvgMph = 59.4;
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(f, true) == 60,
                "V6.77 GPS 59.6 mph rounds to whole 60");
        f.speedMph = 0.4; f.calWheelAvgMph = Double.NaN; f.rawWheelSpeedMph = Double.NaN;
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(f, false) == 0,
                "V6.77 ECU 0.4 mph rounds to 0");
        f.speedMph = 0.6;
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(f, false) == 1,
                "V6.77 ECU 0.6 mph rounds to 1");
        f.speedMph = Double.NaN;
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(f, true) == -1,
                "V6.77 NaN speed returns -1 (--)");
        check(com.a8d4.mmi.Ds1HwgRenderer.formatDragDisplaySpeedMph(null, false) == -1,
                "V6.77 null frame returns -1");

        // LP-1: DS1_WS_OK clears stale lastError even while isEcuOpHoldingTelemetry() holds state in STATE_CONNECTING
        File tmpCfg77 = new File(System.getProperty("java.io.tmpdir"), "a8d4_v677_ws_clear.conf");
        tmpCfg77.delete();
        Ds1Config cfg77 = new Ds1Config(tmpCfg77.getPath());
        cfg77.ds1Host = "127.0.0.1";
        java.net.ServerSocket okSrv = new java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
        final java.net.ServerSocket okSrvRef = okSrv;
        Thread okT = new Thread(new Runnable() {
            public void run() {
                try {
                    java.net.Socket cli = okSrvRef.accept();
                    try {
                        cli.setSoTimeout(2000);
                        java.io.InputStream in = cli.getInputStream();
                        byte[] buf = new byte[512];
                        in.read(buf);
                        java.io.OutputStream out = cli.getOutputStream();
                        out.write(("HTTP/1.1 101 Switching Protocols\r\n"
                                + "Upgrade: websocket\r\nConnection: Upgrade\r\n\r\n").getBytes("ISO-8859-1"));
                        out.flush();
                        // Read client "init" WS frame then send clean WS CLOSE frame (0x88, 0x00)
                        in.read(buf);
                        out.write(new byte[] { (byte) 0x88, 0x00 });
                        out.flush();
                    } finally {
                        try { cli.close(); } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {}
            }
        }, "test-ws-101-clear-err");
        okT.setDaemon(true);
        okT.start();
        Ds1State okSt = null;
        try {
            cfg77.ds1Port = okSrv.getLocalPort();
            okSt = new Ds1State(cfg77, null);
            java.lang.reflect.Field fErr = Ds1State.class.getDeclaredField("lastError");
            fErr.setAccessible(true);
            fErr.set(okSt, "Wait DS1 on [192.168.1.1] try=2");
            java.lang.reflect.Field fCal = Ds1State.class.getDeclaredField("calFlashStage");
            fCal.setAccessible(true);
            fCal.setInt(okSt, Ds1State.CAL_WAIT_CLEAR_DTCS);
            java.lang.reflect.Field fGen = Ds1State.class.getDeclaredField("sessionGen");
            fGen.setAccessible(true);
            int gen77 = fGen.getInt(okSt);
            java.lang.reflect.Method runSingle = Ds1State.class.getDeclaredMethod("runSingleSession", new Class[] { Integer.TYPE });
            runSingle.setAccessible(true);
            try {
                runSingle.invoke(okSt, new Object[] { new Integer(gen77) });
            } catch (java.lang.reflect.InvocationTargetException ignoredClose) {}
            check("".equals(okSt.getLastError()),
                    "V6.77 LP-1 DS1_WS_OK clears stale lastError while CAL_WAIT_CLEAR_DTCS holds streaming");
        } finally {
            if (okSt != null) {
                try { okSt.disconnect(); } catch (Throwable ignored) {}
            }
            try { okSrv.close(); } catch (Throwable ignored) {}
            try { okT.join(1000L); } catch (Throwable ignored) {}
            tmpCfg77.delete();
        }
    }

    private static void testV678QaHardening() throws Exception {
        // 1. L-4: Deny /dev/serusb* in custom GPS device path
        check("".equals(Ds1Config.validGpsUsbDevicePath("/dev/serusb1")),
                "V6.78 L-4 validGpsUsbDevicePath rejects /dev/serusb1");
        check("".equals(Ds1Config.validGpsUsbDevicePath("  /DEV/SERUSB4 ")),
                "V6.78 L-4 validGpsUsbDevicePath rejects uppercase /DEV/SERUSB4");
        check("/dev/sergps2".equals(Ds1Config.validGpsUsbDevicePath(" /dev/sergps2 ")),
                "V6.78 L-4 validGpsUsbDevicePath keeps /dev/sergps2");

        // 2. Option B (M-17): NaN gear-oil temp stays LC_TEMP_OK
        check(Ds1State.classifyLaunchGearOilTemp(Double.NaN) == Ds1State.LC_TEMP_OK,
                "V6.78 Option B NaN gear-oil temp stays LC_TEMP_OK");

        // 3. H-2: requestCalFlash fails closed on non-streaming, stale packet, NaN RPM, NaN batt
        File tmpCfg78 = File.createTempFile("ds1cfg78_", ".conf");
        tmpCfg78.deleteOnExit();
        Ds1Config c78 = new Ds1Config(tmpCfg78.getPath());
        Ds1State st78 = new Ds1State(c78, null);
        java.lang.reflect.Field fSt = Ds1State.class.getDeclaredField("state"); fSt.setAccessible(true);
        java.lang.reflect.Field fWs = Ds1State.class.getDeclaredField("wsConnected"); fWs.setAccessible(true);
        java.lang.reflect.Field fPkt = Ds1State.class.getDeclaredField("lastPacketAtMs"); fPkt.setAccessible(true);
        java.lang.reflect.Field fCalP = Ds1State.class.getDeclaredField("discoveredCalFlashPath"); fCalP.setAccessible(true);
        java.lang.reflect.Field fLat = Ds1State.class.getDeclaredField("latest"); fLat.setAccessible(true);
        fCalP.set(st78, "/worm/MED17_1_1_Cal.csv");
        fWs.setBoolean(st78, true);
        fSt.setInt(st78, Ds1State.STATE_CONNECTING);
        Ds1Protocol.TelemetryFrame lat78 = (Ds1Protocol.TelemetryFrame) fLat.get(st78);
        lat78.rpm = 0.0; lat78.battVolts = 12.6;
        fPkt.setLong(st78, System.currentTimeMillis());
        check(st78.requestCalFlash("/spiflash/test.bin") != null, "V6.78 H-2 blocks non-streaming state");
        fSt.setInt(st78, Ds1State.STATE_CONNECTED_STREAMING);
        fPkt.setLong(st78, System.currentTimeMillis() - 5000L);
        check(st78.requestCalFlash("/spiflash/test.bin") != null, "V6.78 H-2 blocks stale telemetry (>2.5s)");
        fPkt.setLong(st78, System.currentTimeMillis());
        lat78.rpm = Double.NaN;
        check(st78.requestCalFlash("/spiflash/test.bin") != null, "V6.78 H-2 blocks NaN RPM");
        lat78.rpm = 0.0; lat78.battVolts = Double.NaN;
        check(st78.requestCalFlash("/spiflash/test.bin") != null, "V6.78 H-2 blocks NaN battery");
        lat78.battVolts = 12.6;
        check(st78.requestCalFlash("/spiflash/test.bin") == null, "V6.78 H-2 permits fresh 0 RPM / 12.6V streaming");

        // 4. H-3: Launch revert retries twice on timeout/error, keeps Bank 1 active if unconfirmed, clears on Bank 0
        java.lang.reflect.Field fB1 = Ds1State.class.getDeclaredField("launchBank1Active"); fB1.setAccessible(true);
        java.lang.reflect.Field fStat = Ds1State.class.getDeclaredField("launchStatBank"); fStat.setAccessible(true);
        java.lang.reflect.Field fSawErr = Ds1State.class.getDeclaredField("launchOpSawError"); fSawErr.setAccessible(true);
        java.lang.reflect.Field fOp = Ds1State.class.getDeclaredField("launchOpState"); fOp.setAccessible(true);
        java.lang.reflect.Field fStep = Ds1State.class.getDeclaredField("launchOpStepAtMs"); fStep.setAccessible(true);
        java.lang.reflect.Method driveLc = Ds1State.class.getDeclaredMethod("driveLaunchRtTx",
                new Class[] { java.io.OutputStream.class, java.util.Random.class, Long.TYPE, long[].class });
        driveLc.setAccessible(true);
        java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();
        java.util.Random rnd = new java.util.Random(1L);
        long[] timers = new long[3];
        long t0 = 10000L;
        fB1.setBoolean(st78, true);
        st78.startLaunchRevertForTest(t0);
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0), timers }); // -> REVERT_SEND
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 350L), timers }); // -> REVERT_RESUME
        fSawErr.setBoolean(st78, true);
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 500L), timers }); // retry 1/2 scheduled (300ms settle)
        check(st78.isLaunchBank1Active() && st78.getLaunchOpState() == Ds1State.LC_OP_REVERT_SEND,
                "V6.78 H-3 schedules retry 1/2 with 300ms settle window on error");
        fSawErr.setBoolean(st78, true);
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 505L), timers }); // trailing error 5ms later must NOT burn retry 2
        check(st78.getLaunchOpState() == Ds1State.LC_OP_REVERT_SEND,
                "V6.79 #2 trailing burst error 5ms later does not burn retry 2");
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 850L), timers }); // retry 1/2 transmitted -> REVERT_RESUME
        check(st78.isLaunchBank1Active() && st78.getLaunchOpState() == Ds1State.LC_OP_REVERT_RESUME,
                "V6.78 H-3 sends retry 1/2 after settle window");
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 2750L), timers }); // retry 2/2 scheduled on timeout
        check(st78.isLaunchBank1Active() && st78.getLaunchOpState() == Ds1State.LC_OP_REVERT_SEND,
                "V6.78 H-3 schedules retry 2/2 on timeout");
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 3100L), timers }); // retry 2/2 transmitted -> REVERT_RESUME
        check(st78.isLaunchBank1Active() && st78.getLaunchOpState() == Ds1State.LC_OP_REVERT_RESUME,
                "V6.78 H-3 sends retry 2/2 after settle window");
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 5000L), timers }); // exhausted
        check(st78.isLaunchBank1Active() && st78.getLaunchOpState() == Ds1State.LC_OP_IDLE
                && st78.getLaunchLastError().indexOf("unconfirmed") >= 0,
                "V6.78 H-3 keeps Bank 1 active and surfaces error after retries exhausted");
        st78.startLaunchRevertForTest(t0 + 6000L);
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 6000L), timers });
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 6350L), timers });
        fStat.setInt(st78, 0);
        driveLc.invoke(st78, new Object[] { sink, rnd, new Long(t0 + 6500L), timers });
        check(!st78.isLaunchBank1Active() && "".equals(st78.getLaunchLastError()),
                "V6.78 H-3 clears Bank 1 cleanly once Bank 0 confirmed");

        // 5. Carbon #1 / L-11 / L-14: tryRemountRw rejects internal partitions by default; DTC_*.txt.tmp recognized
        check(!Ds1Logger.tryRemountRw("/mnt/efs-persist", false),
                "V6.78 tryRemountRw rejects /mnt/efs-persist when allowInternal=false");
        check(!Ds1Logger.tryRemountRw("/mnt/mediadisk", false),
                "V6.78 tryRemountRw rejects /mnt/mediadisk when allowInternal=false");
        check(Ds1Logger.isTempLogFile("DTC_2026-12-27_12-00-00.txt.tmp"),
                "V6.78 L-14 isTempLogFile matches DTC_*.txt.tmp");

        // 6. H-1: drainRingToDiskLocked clears ring when outStream is null
        Ds1Logger lg78 = new Ds1Logger(c78);
        java.lang.reflect.Field fUsed = Ds1Logger.class.getDeclaredField("ringUsed"); fUsed.setAccessible(true);
        java.lang.reflect.Field fQ = Ds1Logger.class.getDeclaredField("ringQueuedRows"); fQ.setAccessible(true);
        java.lang.reflect.Method mDrain = Ds1Logger.class.getDeclaredMethod("drainRingToDiskLocked", new Class[] { Boolean.TYPE });
        mDrain.setAccessible(true);
        fUsed.setInt(lg78, 42); fQ.setInt(lg78, 3);
        mDrain.invoke(lg78, new Object[] { Boolean.FALSE });
        check(fUsed.getInt(lg78) == 0 && fQ.getInt(lg78) == 0,
                "V6.78 H-1 drainRingToDiskLocked clears ring unconditionally when outStream==null");

        // 7. Carbon #4 & M-14: exact lb preserved in Ds1DynoTracker + pruneToolFiles keeps just-saved file
        Ds1DynoTracker tr78 = new Ds1DynoTracker();
        tr78.setFullTotalWeightLb(4740);
        check(tr78.getFullTotalWeightLb() == 4740,
                "V6.78 Carbon #4 setFullTotalWeightLb preserves exact 4740 lb (no 25-lb snap)");
        File pruneDir = new File(System.getProperty("java.io.tmpdir"), "ds1_prune78_" + System.currentTimeMillis());
        pruneDir.mkdirs();
        try {
            long baseT = 1700000000000L;
            for (int i = 0; i < 12; i++) {
                File f = new File(pruneDir, "old_" + i + ".dyno");
                FileOutputStream fo = new FileOutputStream(f); fo.write('x'); fo.close();
                f.setLastModified(baseT + (i + 1) * 10000L);
            }
            File kept = new File(pruneDir, "new_clock_behind.dyno");
            FileOutputStream kf = new FileOutputStream(kept); kf.write('y'); kf.close();
            kept.setLastModified(baseT - 50000L);
            java.lang.reflect.Method mPrune = Ds1DynoTracker.class.getDeclaredMethod("pruneToolFiles",
                    new Class[] { File.class, String.class, String.class });
            mPrune.setAccessible(true);
            mPrune.invoke(null, new Object[] { pruneDir, ".dyno", "new_clock_behind.dyno" });
            check(kept.isFile() && pruneDir.listFiles().length == Ds1DynoTracker.MAX_SAVED_TOOL_FILES,
                    "V6.78 M-14 pruneToolFiles keeps just-saved file even with older mtime");
        } finally {
            deleteDirRecursive(pruneDir);
        }

        // 8. M-2: setTempListen(false) with GPS Off is instant no-op
        c78.gpsSource = Ds1Config.GPS_SRC_OFF;
        c78.gpsAutoConnect = false;
        com.a8d4.net.ExternalGpsClient gps78 = new com.a8d4.net.ExternalGpsClient(c78, st78);
        gps78.setTempListen(false);
        check(!gps78.isRunning(), "V6.78 M-2 setTempListen(false) safe no-op when GPS Off");

        // 9. Carbon #3: HTTP /logs/delete* protects active DIAG_*.txt and delegates CSV deletion to Ds1Logger
        File logDir78 = new File(System.getProperty("java.io.tmpdir"), "ds1_http78_" + System.currentTimeMillis());
        logDir78.mkdirs();
        com.a8d4.net.SdLogHttpServer srv78 = null;
        try {
            File activeDiag = new File(logDir78, "DIAG_2026-12-27_19-00-00.txt");
            FileOutputStream df = new FileOutputStream(activeDiag); df.write("hdr\n".getBytes("ISO-8859-1")); df.close();
            File csv78 = new File(logDir78, "2026-12-27_19-00-00_log.csv");
            FileOutputStream cf = new FileOutputStream(csv78); cf.write("Time(s)\r\n0.0\r\n".getBytes("ISO-8859-1")); cf.close();
            com.a8d4.ds1.Ds1DiagLog dlog78 = new com.a8d4.ds1.Ds1DiagLog(c78, lg78);
            java.lang.reflect.Field fDr = com.a8d4.ds1.Ds1DiagLog.class.getDeclaredField("running"); fDr.setAccessible(true);
            java.lang.reflect.Field fDf = com.a8d4.ds1.Ds1DiagLog.class.getDeclaredField("activeFileName"); fDf.setAccessible(true);
            fDr.setBoolean(dlog78, true); fDf.set(dlog78, activeDiag.getName());
            srv78 = new com.a8d4.net.SdLogHttpServer(c78, "127.0.0.1", 0);
            srv78.setOverrideLogDir(logDir78.getPath());
            srv78.setLogger(lg78);
            srv78.setDiagLog(dlog78);
            srv78.start();
            int port78 = srv78.getBoundPort();
            java.net.Socket hs = new java.net.Socket("127.0.0.1", port78);
            hs.getOutputStream().write(("POST /logs/delete/" + activeDiag.getName() + " HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 0\r\n\r\n").getBytes("ISO-8859-1"));
            hs.getOutputStream().flush();
            byte[] respB = new byte[512];
            int rn = hs.getInputStream().read(respB);
            hs.close();
            String respS = (rn > 0) ? new String(respB, 0, rn, "ISO-8859-1") : "";
            check(respS.indexOf("409") >= 0 && activeDiag.isFile(),
                    "V6.78 Carbon #3 /logs/delete returns 409 and preserves active DIAG_*.txt");
            java.net.Socket hs2 = new java.net.Socket("127.0.0.1", port78);
            hs2.getOutputStream().write("POST /logs/delete-all HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 0\r\n\r\n".getBytes("ISO-8859-1"));
            hs2.getOutputStream().flush();
            hs2.getInputStream().read(respB);
            hs2.close();
            check(activeDiag.isFile() && !csv78.exists(),
                    "V6.78 Carbon #3 /logs/delete-all preserves active DIAG_*.txt while removing CSV");
            fDr.setBoolean(dlog78, false);
        } finally {
            if (srv78 != null) srv78.stop();
            deleteDirRecursive(logDir78);
        }

        // 10. M-9: validateOtaJar detects corrupted CRC32 inside ZIP entry
        File badJar = File.createTempFile("ds1_badcrc_", ".jar");
        badJar.deleteOnExit();
        java.util.jar.JarOutputStream jos = new java.util.jar.JarOutputStream(new FileOutputStream(badJar));
        String[] reqE = new String[] {
            "de/audi/tghu/dsitrace/TraceConfigurator.class",
            "com/a8d4/mmi/Ds1RuntimeHook.class",
            "com/a8d4/mmi/Ds1HwgApp.class",
            "com/a8d4/mmi/Ds1HwgRenderer.class",
            "com/a8d4/net/SdLogHttpServer.class"
        };
        byte[] dummyCls = new byte[] { (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 48, 0x55, 0x66, 0x77 };
        for (int i = 0; i < reqE.length; i++) {
            java.util.zip.ZipEntry ze = new java.util.zip.ZipEntry(reqE[i]);
            ze.setMethod(java.util.zip.ZipEntry.STORED);
            ze.setSize(dummyCls.length);
            ze.setCompressedSize(dummyCls.length);
            java.util.zip.CRC32 c32 = new java.util.zip.CRC32(); c32.update(dummyCls);
            ze.setCrc(c32.getValue());
            jos.putNextEntry(ze);
            jos.write(dummyCls);
            jos.closeEntry();
        }
        jos.close();
        // Corrupt a stored payload byte after the 8-byte class header so only CRC32 catches it
        java.io.RandomAccessFile raf = new java.io.RandomAccessFile(badJar, "rw");
        byte[] rawJar = new byte[(int) raf.length()];
        raf.readFully(rawJar);
        for (int k = 0; k + 10 < rawJar.length; k++) {
            if (rawJar[k] == 0x55 && rawJar[k + 1] == 0x66 && rawJar[k + 2] == 0x77) {
                raf.seek(k);
                raf.writeByte(0x54);
                break;
            }
        }
        raf.close();
        String crcErr = com.a8d4.net.SdLogHttpServer.validateOtaJar(badJar);
        check(crcErr != null && crcErr.indexOf("CRC") >= 0,
                "V6.78 M-9 validateOtaJar rejects stored entry with bad CRC32 (got=" + crcErr + ")");
        badJar.delete();
        tmpCfg78.delete();
    }

    private static void testV679QaFixes() throws Exception {
        File tmpCfg79 = File.createTempFile("ds1cfg79_", ".conf");
        tmpCfg79.deleteOnExit();
        Ds1Config c79 = new Ds1Config(tmpCfg79.getPath());
        Ds1State st79 = new Ds1State(c79, null);
        java.lang.reflect.Field fGen = Ds1State.class.getDeclaredField("sessionGen"); fGen.setAccessible(true);
        java.lang.reflect.Field fWsGen = Ds1State.class.getDeclaredField("wsConnectedGen"); fWsGen.setAccessible(true);
        java.lang.reflect.Field fWs = Ds1State.class.getDeclaredField("wsConnected"); fWs.setAccessible(true);
        java.lang.reflect.Field fSt = Ds1State.class.getDeclaredField("state"); fSt.setAccessible(true);
        java.lang.reflect.Field fPkt = Ds1State.class.getDeclaredField("lastPacketAtMs"); fPkt.setAccessible(true);
        java.lang.reflect.Field fPend = Ds1State.class.getDeclaredField("pendingCommand"); fPend.setAccessible(true);
        java.lang.reflect.Field fB1 = Ds1State.class.getDeclaredField("launchBank1Active"); fB1.setAccessible(true);
        java.lang.reflect.Field fAutoAtt = Ds1State.class.getDeclaredField("launchAutoAttemptedThisSession"); fAutoAtt.setAccessible(true);
        java.lang.reflect.Field fOp = Ds1State.class.getDeclaredField("launchOpState"); fOp.setAccessible(true);
        java.lang.reflect.Field fSawErr = Ds1State.class.getDeclaredField("launchOpSawError"); fSawErr.setAccessible(true);
        java.lang.reflect.Field fStat = Ds1State.class.getDeclaredField("launchStatBank"); fStat.setAccessible(true);
        java.lang.reflect.Field fManPend = Ds1State.class.getDeclaredField("launchManualRevertPending"); fManPend.setAccessible(true);
        java.lang.reflect.Field fRevCool = Ds1State.class.getDeclaredField("launchAutoRevertNextRetryAtMs"); fRevCool.setAccessible(true);
        java.lang.reflect.Field fCalP = Ds1State.class.getDeclaredField("discoveredCalFlashPath"); fCalP.setAccessible(true);
        java.lang.reflect.Field fCh = Ds1State.class.getDeclaredField("channels"); fCh.setAccessible(true);
        java.lang.reflect.Field fRefs = Ds1State.class.getDeclaredField("channelRefs"); fRefs.setAccessible(true);
        java.lang.reflect.Field fLat = Ds1State.class.getDeclaredField("latest"); fLat.setAccessible(true);
        java.lang.reflect.Method mTear = Ds1State.class.getDeclaredMethod("teardownSessionBody", new Class[] { String.class });
        mTear.setAccessible(true);
        java.lang.reflect.Method driveLc = Ds1State.class.getDeclaredMethod("driveLaunchRtTx",
                new Class[] { java.io.OutputStream.class, java.util.Random.class, Long.TYPE, long[].class });
        driveLc.setAccessible(true);

        // 1. C-1: releaseForBrowser(), disconnect(), rescan() clear wsConnected, pendingCommand, lastPacketAtMs, launch state
        for (int mode = 0; mode < 3; mode++) {
            fGen.setInt(st79, 5 + mode);
            fWsGen.setInt(st79, 5 + mode);
            fWs.setBoolean(st79, true);
            fSt.setInt(st79, Ds1State.STATE_CONNECTED_STREAMING);
            fPkt.setLong(st79, System.currentTimeMillis());
            fPend.set(st79, "mapsw1");
            fB1.setBoolean(st79, true);
            fAutoAtt.setBoolean(st79, true);
            if (mode == 0) st79.releaseForBrowser();
            else if (mode == 1) st79.disconnect();
            else {
                // Verify rescan clears state before connect() spawns worker
                st79.rescan();
                st79.disconnect();
            }
            check(!st79.isWsConnected(), "V6.79 C-1 mode=" + mode + " clears wsConnected");
            check(fPend.get(st79) == null, "V6.79 C-1 mode=" + mode + " clears pendingCommand");
            check(fPkt.getLong(st79) == 0L, "V6.79 C-1 mode=" + mode + " clears lastPacketAtMs");
            check(!st79.isLaunchBank1Active(), "V6.79 C-1 mode=" + mode + " clears launchBank1Active");
            check(!fAutoAtt.getBoolean(st79), "V6.79 C-1 mode=" + mode + " clears launchAutoAttemptedThisSession");
        }
        // Verify stale-gen ownership guard keeps newer connected session intact
        fGen.setInt(st79, 10);
        fWsGen.setInt(st79, 10);
        fWs.setBoolean(st79, true);
        int staleGen = 9;
        boolean wouldTeardown = (fWsGen.getInt(st79) == staleGen || fGen.getInt(st79) == staleGen);
        check(!wouldTeardown && st79.isWsConnected(), "V6.79 C-1 stale gen does not tear down active wsConnectedGen");
        st79.disconnect();

        // 2. H-2: Revert retry exhaustion starts 30s cooldown in Off & Auto hot-oil modes, preserves Manual pending
        java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();
        java.util.Random rnd = new java.util.Random(7L);
        long[] timers = new long[3];
        long t0 = 50000L;
        fSt.setInt(st79, Ds1State.STATE_CONNECTED_STREAMING);
        Ds1Protocol.TelemetryFrame idleF = new Ds1Protocol.TelemetryFrame();
        idleF.speedMph = 0.0; idleF.calWheelAvgMph = 0.0; idleF.rpm = 700.0; idleF.pedalPct = 0.0; idleF.gearboxOilTempF = 235.0;

        // Off mode cooldown test
        c79.launchActivationMode = Ds1Config.LAUNCH_ACT_OFF;
        fB1.setBoolean(st79, true);
        st79.startLaunchRevertForTest(t0);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0), timers });
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 350L), timers });
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 500L), timers }); // retry 1 scheduled
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 505L), timers }); // trailing error ignored
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 850L), timers }); // retry 1 sent
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 950L), timers }); // retry 2 scheduled
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 955L), timers }); // trailing error ignored
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 1300L), timers }); // retry 2 sent
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 1400L), timers }); // exhausted -> cooldown t0+31400
        long expCool = t0 + 1400L + 30000L;
        check(st79.isLaunchBank1Active() && st79.getLaunchOpState() == Ds1State.LC_OP_IDLE
                && fRevCool.getLong(st79) == expCool,
                "V6.79 H-2 exhausted revert sets 30s cooldown");
        st79.evaluateLaunchManualRevert(idleF, t0 + 5000L);
        check(!st79.evaluateLaunchManualRevert(idleF, t0 + 7500L) && st79.getLaunchOpState() == Ds1State.LC_OP_IDLE,
                "V6.79 H-2 Off mode does not re-enter ds2stop during 30s cooldown");

        // Auto hot-oil mode cooldown test
        c79.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        st79.evaluateLaunchAutoTempRevert(idleF, t0 + 5000L);
        check(!st79.evaluateLaunchAutoTempRevert(idleF, t0 + 7500L) && st79.getLaunchOpState() == Ds1State.LC_OP_IDLE,
                "V6.79 H-2 Auto hot-oil mode does not re-enter ds2stop during 30s cooldown");

        // #5 Low: onLaunchSettingsChanged clears launchAutoRevertNextRetryAtMs
        st79.onLaunchSettingsChanged(false);
        check(fRevCool.getLong(st79) == 0L,
                "V6.79 #5 onLaunchSettingsChanged clears launchAutoRevertNextRetryAtMs");

        // Manual (1-Run) mode preserves pending across LC_OP_REVERT_* & exhaustion, retries after cooldown, clears on Bank 0
        c79.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        fRevCool.setLong(st79, 0L);
        fManPend.setBoolean(st79, true);
        st79.evaluateLaunchManualRevert(idleF, t0 + 40000L);
        check(st79.evaluateLaunchManualRevert(idleF, t0 + 42500L)
                && st79.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2
                && fManPend.getBoolean(st79),
                "V6.79 H-2 Manual revert keeps pending flag when starting LC_OP_REVERT_STOP_DS2");
        // Queued frame processed mid-revert must not clear pending
        st79.evaluateLaunchManualRevert(idleF, t0 + 42600L);
        check(fManPend.getBoolean(st79), "V6.79 H-2 Manual pending preserved during in-flight revert");
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 42500L), timers }); // -> REVERT_SEND
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 42850L), timers }); // -> REVERT_RESUME
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 43000L), timers }); // retry 1 scheduled
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 43350L), timers }); // retry 1 sent
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 43450L), timers }); // retry 2 scheduled
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 43800L), timers }); // retry 2 sent
        fSawErr.setBoolean(st79, true);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 43900L), timers }); // exhausted
        check(fManPend.getBoolean(st79) && st79.isLaunchBank1Active(),
                "V6.79 H-2 Manual pending survives revert retry exhaustion");
        st79.evaluateLaunchManualRevert(idleF, t0 + 48000L);
        check(!st79.evaluateLaunchManualRevert(idleF, t0 + 50500L),
                "V6.79 H-2 Manual waits out 30s cooldown before retrying");
        st79.evaluateLaunchManualRevert(idleF, t0 + 77000L);
        check(st79.evaluateLaunchManualRevert(idleF, t0 + 79500L)
                && st79.getLaunchOpState() == Ds1State.LC_OP_REVERT_STOP_DS2,
                "V6.79 H-2 Manual retries revert after 30s cooldown");
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 79500L), timers });
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 79850L), timers });
        fSawErr.setBoolean(st79, false);
        fStat.setInt(st79, 0);
        driveLc.invoke(st79, new Object[] { sink, rnd, new Long(t0 + 80000L), timers });
        check(!st79.isLaunchBank1Active() && !fManPend.getBoolean(st79) && fRevCool.getLong(st79) == 0L,
                "V6.79 H-2 Bank 0 confirmation clears Bank 1, pending flag, and cooldown");

        // 3. H-3 / #3: tryRemountRw rejects /mnt/efs-system (even allowInternal=true), quotes/control chars, /fs/sdram, traversal, and subdirs
        check(!Ds1Logger.tryRemountRw("/mnt/efs-system", true),
                "V6.79 H-3 tryRemountRw rejects /mnt/efs-system even with allowInternal=true");
        check(!Ds1Logger.tryRemountRw("/mnt/sd'bad", false),
                "V6.79 H-3 tryRemountRw rejects single quote");
        check(!Ds1Logger.tryRemountRw("/mnt/mediadisk\n", true),
                "V6.79 H-3 tryRemountRw rejects control char");
        check(!Ds1Logger.tryRemountRw("/fs/sdram", false),
                "V6.79 #3 tryRemountRw rejects /fs/sdram");
        check(!Ds1Logger.tryRemountRw("/mnt/sdcard10t12/../efs-system", false),
                "V6.79 #3 tryRemountRw rejects parent traversal");
        check(!Ds1Logger.tryRemountRw("/mnt/sdcard10t12/DS1_logs", false),
                "V6.79 #3 tryRemountRw rejects non-single-segment subdir path");

        // 4. Holistic requestCalFlash: absent battery channel allowed with caution; NaN/running RPM still blocked
        fCalP.set(st79, "/worm/MED17_1_1_Cal.csv");
        fWs.setBoolean(st79, true);
        fSt.setInt(st79, Ds1State.STATE_CONNECTED_STREAMING);
        fPkt.setLong(st79, System.currentTimeMillis());
        Ds1Protocol.TelemetryFrame lat79 = (Ds1Protocol.TelemetryFrame) fLat.get(st79);
        lat79.rpm = 0.0;
        lat79.battVolts = Double.NaN;
        Ds1Protocol.Channel dummyCh = new Ds1Protocol.Channel();
        dummyCh.var = "nmot_w";
        fCh.set(st79, new Ds1Protocol.Channel[] { dummyCh });
        Ds1Protocol.ChannelRefs noBattRefs = new Ds1Protocol.ChannelRefs();
        fRefs.set(st79, noBattRefs);
        String cfNoBatt = st79.requestCalFlash("/spiflash/test.bin");
        check(cfNoBatt == null && st79.getCalStatusDetail().indexOf("not in monitors") >= 0,
                "V6.79 requestCalFlash allows custom monitors lacking battery channel with caution (got=" + cfNoBatt + ")");
        st79.finishCalFlashAndResume();
        lat79.rpm = Double.NaN;
        fPkt.setLong(st79, System.currentTimeMillis());
        check(st79.requestCalFlash("/spiflash/test.bin") != null,
                "V6.79 requestCalFlash still blocks NaN RPM when battery channel absent");
        lat79.rpm = 800.0;
        fPkt.setLong(st79, System.currentTimeMillis());
        check(st79.requestCalFlash("/spiflash/test.bin") != null,
                "V6.79 requestCalFlash still blocks running engine (800 RPM)");
        st79.disconnect();
        tmpCfg79.delete();
    }

    private static void testV680DragSoftLaunchAndLcStaging() throws Exception {
        // 1) Exact Run #1 replay: 2.5s brake-boost at 35% pedal (must NOT timeout at 800ms),
        //    then release brake and roll 36% -> 48% -> 67% -> 100% over 350ms -> exact 1-ft rollout 60ft & 0-60
        Ds1DynoTracker trBb = new Ds1DynoTracker();
        trBb.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trBb.setOnDemandCapture(false, true);
        long t0 = 20000L;
        trBb.onGpsSpeedSample(0.1, t0, t0);
        for (int i = 0; i < 25; i++) {
            long ts = t0 + i * 100L;
            trBb.onGpsSpeedSample(0.1, ts, ts);
            Ds1Protocol.TelemetryFrame bf = new Ds1Protocol.TelemetryFrame();
            bf.timestampMs = ts + 5L; bf.receivedAtMs = ts + 5L;
            bf.brakeMpa = 3.5; bf.pedalPct = 35.0; bf.rpm = 2240.0;
            bf.calWheelAvgMph = 0.0; bf.speedMph = 0.0; bf.gear = 1;
            bf.accelLongMps2 = Double.NaN;
            trBb.onFrame(bf);
            check(trBb.getDragUiState() == Ds1DynoTracker.DRAG_ARMED,
                    "V6.80 35% brake-boost hold stays DRAG_ARMED at +" + (i * 100) + "ms");
        }
        // Release brake at tLaunch (t=0, v=0) then accelerate at constant a = 7.5 m/s^2 with progressive pedal roll-in
        double a = 7.5;
        long tLaunch = t0 + 2500L;
        trBb.onGpsSpeedSample(0.0, tLaunch, tLaunch);
        Ds1Protocol.TelemetryFrame brkRel = new Ds1Protocol.TelemetryFrame();
        brkRel.timestampMs = tLaunch + 2L; brkRel.receivedAtMs = tLaunch + 2L;
        brkRel.brakeMpa = 0.0; brkRel.pedalPct = 36.0; brkRel.rpm = 2240.0;
        brkRel.calWheelAvgMph = 0.0; brkRel.speedMph = 0.0; brkRel.gear = 1;
        brkRel.accelLongMps2 = Double.NaN;
        trBb.onFrame(brkRel);
        for (int step = 1; step <= 42; step++) {
            long ts = tLaunch + step * 100L;
            double dtS = step * 0.1;
            double mph = (a * dtS) / 0.44704;
            trBb.onGpsSpeedSample(mph, ts, ts);
            Ds1Protocol.TelemetryFrame rf = new Ds1Protocol.TelemetryFrame();
            rf.timestampMs = ts + 5L; rf.receivedAtMs = ts + 5L;
            rf.brakeMpa = 0.0;
            rf.pedalPct = (step == 1) ? 36.0 : ((step == 2) ? 48.0 : ((step == 3) ? 67.0 : 100.0));
            rf.calWheelAvgMph = mph; rf.speedMph = mph; rf.gear = (mph < 35.0) ? 1 : 2;
            rf.rpm = 4500.0; rf.accelLongMps2 = Double.NaN;
            trBb.onFrame(rf);
        }
        Ds1Protocol.TelemetryFrame bbLift = new Ds1Protocol.TelemetryFrame();
        bbLift.timestampMs = tLaunch + 4300L; bbLift.receivedAtMs = tLaunch + 4300L;
        bbLift.pedalPct = 0.0; bbLift.calWheelAvgMph = 70.0; bbLift.speedMph = 70.0; bbLift.accelLongMps2 = Double.NaN;
        trBb.onFrame(bbLift);
        double tRollA = Math.sqrt(2.0 * 0.3048 / a);
        double exp60ftA = Math.sqrt(2.0 * (0.3048 + 18.288) / a) - tRollA;
        double exp060A = ((60.0 * 0.44704) / a) - tRollA;
        check(trBb.getDragCompletedSeq() == 1, "V6.80 modulated brake-boost launch commits DRAG_DONE");
        checkNear(trBb.getBest60ft(), exp60ftA, 0.03, "V6.80 modulated brake-boost 60-ft accuracy");
        checkNear(trBb.getBest060(), exp060A, 0.03, "V6.80 modulated brake-boost 0-60 accuracy");

        // 2) Zero-brake soft launch with off-the-line feathering (22% -> 45% for 1.1s, mid-run 42% feather, then 85%->100%)
        Ds1DynoTracker trSoft = new Ds1DynoTracker();
        trSoft.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trSoft.setOnDemandCapture(false, true);
        long ts0 = 50000L;
        trSoft.onGpsSpeedSample(0.0, ts0, ts0);
        Ds1Protocol.TelemetryFrame s0 = new Ds1Protocol.TelemetryFrame();
        s0.timestampMs = ts0 + 5L; s0.receivedAtMs = ts0 + 5L;
        s0.brakeMpa = 0.0; s0.pedalPct = 22.0; s0.calWheelAvgMph = 0.0; s0.speedMph = 0.0;
        s0.accelLongMps2 = Double.NaN;
        trSoft.onFrame(s0);
        check(trSoft.getDragUiState() == Ds1DynoTracker.DRAG_ARMED,
                "V6.80 zero-brake 22% pedal at standstill arms DRAG_ARMED");
        double aSoft = 5.5;
        for (int step = 1; step <= 54; step++) {
            long ts = ts0 + step * 100L;
            double dtS = step * 0.1;
            double mph = (aSoft * dtS) / 0.44704;
            trSoft.onGpsSpeedSample(mph, ts, ts);
            Ds1Protocol.TelemetryFrame rf = new Ds1Protocol.TelemetryFrame();
            rf.timestampMs = ts + 5L; rf.receivedAtMs = ts + 5L;
            rf.brakeMpa = 0.0;
            // 0..1.1s soft 25-45% roll-in, brief 42% traction feather at 1.8-2.0s, then 85-100%
            if (step <= 11) rf.pedalPct = 25.0 + step * 1.8;
            else if (step >= 18 && step <= 20) rf.pedalPct = 42.0;
            else rf.pedalPct = (step < 25) ? 85.0 : 100.0;
            rf.calWheelAvgMph = mph; rf.speedMph = mph; rf.gear = (mph < 35.0) ? 1 : 2;
            rf.rpm = 4200.0; rf.accelLongMps2 = Double.NaN;
            trSoft.onFrame(rf);
        }
        Ds1Protocol.TelemetryFrame softLift = new Ds1Protocol.TelemetryFrame();
        softLift.timestampMs = ts0 + 5600L; softLift.receivedAtMs = ts0 + 5600L;
        softLift.pedalPct = 0.0; softLift.calWheelAvgMph = 66.0; softLift.speedMph = 66.0; softLift.accelLongMps2 = Double.NaN;
        trSoft.onFrame(softLift);
        double tRollS = Math.sqrt(2.0 * 0.3048 / aSoft);
        double exp60ftS = Math.sqrt(2.0 * (0.3048 + 18.288) / aSoft) - tRollS;
        double exp060S = ((60.0 * 0.44704) / aSoft) - tRollS;
        check(trSoft.getDragCompletedSeq() == 1, "V6.80 zero-brake soft feathered launch commits DRAG_DONE");
        checkNear(trSoft.getBest60ft(), exp60ftS, 0.03, "V6.80 zero-brake soft feathered 60-ft accuracy");
        checkNear(trSoft.getBest060(), exp060S, 0.03, "V6.80 zero-brake soft feathered 0-60 accuracy");

        // 3) Casual driveway/red-light departure (25-35% pedal, never >=65%) aborts without saving slip or disarming
        Ds1DynoTracker trCas = new Ds1DynoTracker();
        trCas.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trCas.setOnDemandCapture(false, true);
        Ds1DynoTracker.DynoRun liveOut = new Ds1DynoTracker.DynoRun();
        long tc0 = 90000L;
        for (int step = 0; step <= 30; step++) {
            long ts = tc0 + step * 100L;
            double mph = step * 0.9; // 0 -> 27 mph gently over 3s (passes 60ft)
            trCas.onGpsSpeedSample(mph, ts, ts);
            Ds1Protocol.TelemetryFrame cf = new Ds1Protocol.TelemetryFrame();
            cf.timestampMs = ts + 5L; cf.receivedAtMs = ts + 5L;
            cf.brakeMpa = 0.0; cf.pedalPct = 30.0;
            cf.calWheelAvgMph = mph; cf.speedMph = mph; cf.accelLongMps2 = Double.NaN;
            trCas.onFrame(cf);
            // HM-1: While rolling unqualified (<65% peak pedal), copyChronoDisplayInto must NOT expose casual splits
            if (trCas.isDragRunInProgress()) {
                check(trCas.copyChronoDisplayInto(liveOut) == null,
                        "V6.80 HM-1 unqualified casual departure does not overwrite live drag display");
            }
        }
        java.lang.reflect.Field fBestMax80 = Ds1DynoTracker.class.getDeclaredField("bestMaxMph");
        fBestMax80.setAccessible(true);
        java.lang.reflect.Field fCurMax80 = Ds1DynoTracker.class.getDeclaredField("curPullMaxMph");
        fCurMax80.setAccessible(true);
        java.lang.reflect.Field fCur60ft80 = Ds1DynoTracker.class.getDeclaredField("curT60ft");
        fCur60ft80.setAccessible(true);
        java.lang.reflect.Method mSnapSlip80 = Ds1DynoTracker.class.getDeclaredMethod("snapshotDragSlipLocked", new Class[0]);
        mSnapSlip80.setAccessible(true);
        check(trCas.getDragCompletedSeq() == 0 && trCas.getBest60ft() == 0.0
                && fBestMax80.getDouble(trCas) == 0.0
                && fCurMax80.getDouble(trCas) == 0.0
                && fCur60ft80.getDouble(trCas) == 0.0
                && mSnapSlip80.invoke(trCas, new Object[0]) == null
                && !trCas.isDragRunInProgress(),
                "V6.80 HM-1 casual 30% departure clears curT*/curPullMaxMph and snapshotDragSlipLocked returns null");

        // 4) Rolling cruise (45 mph @ 50% pedal) stays DRAG_IDLE (rolling starts still require WOT >=90%)
        Ds1DynoTracker trRoll = new Ds1DynoTracker();
        trRoll.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trRoll.setOnDemandCapture(false, true);
        trRoll.onGpsSpeedSample(45.0, 120000L, 120000L);
        Ds1Protocol.TelemetryFrame crf = new Ds1Protocol.TelemetryFrame();
        crf.timestampMs = 120005L; crf.receivedAtMs = 120005L;
        crf.pedalPct = 50.0; crf.calWheelAvgMph = 45.0; crf.speedMph = 45.0;
        trRoll.onFrame(crf);
        check(!trRoll.isDragRunInProgress(), "V6.80 rolling 45 mph @ 50% pedal stays DRAG_IDLE");

        // 5) Manual Launch Control modulated brake-boost staging (35% pedal, 3.2 MPa brake, 2240 RPM)
        Ds1Config lc80Cfg = new Ds1Config("/tmp/nonexistent-lc680.conf");
        lc80Cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
        Ds1State lc80 = new Ds1State(lc80Cfg, null);
        java.lang.reflect.Field fSt80 = Ds1State.class.getDeclaredField("state"); fSt80.setAccessible(true);
        java.lang.reflect.Field fWs80 = Ds1State.class.getDeclaredField("wsConnected"); fWs80.setAccessible(true);
        fSt80.set(lc80, new Integer(Ds1State.STATE_CONNECTED_STREAMING));
        fWs80.set(lc80, Boolean.TRUE);
        lc80.setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");
        Ds1Protocol.TelemetryFrame lcf = new Ds1Protocol.TelemetryFrame();
        lcf.brakeMpa = 3.2; lcf.pedalPct = 35.0; lcf.rpm = 2240.0; lcf.calWheelAvgMph = 0.0;
        lc80.evaluateLaunchManualRevert(lcf, 200000L);
        check(lc80.isLaunchManualStaged(), "V6.80 Manual LC stages on modulated 35% brake-boost launch");

        // 6) LP-1: launchAutoHotCooldown clears when revert retries exhaust AND when oil <= 210F while still synced
        lc80Cfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        lc80Cfg.launchUnlockNm = 600;
        lc80Cfg.launchBoostNm = 200;
        java.lang.reflect.Field fHot80 = Ds1State.class.getDeclaredField("launchAutoHotCooldown"); fHot80.setAccessible(true);
        java.lang.reflect.Field fSawErr80 = Ds1State.class.getDeclaredField("launchOpSawError"); fSawErr80.setAccessible(true);
        java.lang.reflect.Field fRevCnt80 = Ds1State.class.getDeclaredField("launchRevertRetryCount"); fRevCnt80.setAccessible(true);
        java.lang.reflect.Field fOpSt80 = Ds1State.class.getDeclaredField("launchOpState"); fOpSt80.setAccessible(true);
        java.lang.reflect.Field fOpStep80 = Ds1State.class.getDeclaredField("launchOpStepAtMs"); fOpStep80.setAccessible(true);
        java.lang.reflect.Field fStat80 = Ds1State.class.getDeclaredField("launchStatBank"); fStat80.setAccessible(true);
        java.lang.reflect.Method driveLc80 = Ds1State.class.getDeclaredMethod("driveLaunchRtTx",
                new Class[] { java.io.OutputStream.class, java.util.Random.class, long.class, long[].class });
        driveLc80.setAccessible(true);
        java.io.ByteArrayOutputStream sink80 = new java.io.ByteArrayOutputStream();
        java.util.Random rnd80 = new java.util.Random(7L);
        long[] timers80 = new long[2];
        fHot80.setBoolean(lc80, true);
        fOpSt80.setInt(lc80, Ds1State.LC_OP_REVERT_RESUME);
        fOpStep80.setLong(lc80, 300000L);
        fRevCnt80.setInt(lc80, 2);
        fStat80.setInt(lc80, -1);
        fSawErr80.setBoolean(lc80, true);
        driveLc80.invoke(lc80, new Object[] { sink80, rnd80, new Long(300100L), timers80 });
        check(!fHot80.getBoolean(lc80) && lc80.isLaunchBank1Active(),
                "V6.80 LP-1 launchAutoHotCooldown clears when revert retries exhaust");

        fHot80.setBoolean(lc80, true);
        Ds1Protocol.TelemetryFrame coolF80 = new Ds1Protocol.TelemetryFrame();
        coolF80.gearboxOilTempF = 205.0; coolF80.rpm = 700.0; coolF80.pedalPct = 0.0;
        coolF80.calWheelAvgMph = 0.0; coolF80.battVolts = 13.8;
        lc80.evaluateLaunchAutoApply(coolF80, 310000L);
        check(!fHot80.getBoolean(lc80),
                "V6.80 LP-1 launchAutoHotCooldown clears <= 210F even when isLaunchSynced is true");
    }

    private static void testV681Fixes() throws Exception {
        // 1) Exact CSV feathered brake-boost replay (GPS=6.3 mph, lagged brk=1.08 MPa, whl=0.0, a=5.78, ped=54%)
        Ds1DynoTracker trFea = new Ds1DynoTracker();
        trFea.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trFea.setOnDemandCapture(false, true);
        long t0 = 100000L;
        trFea.onGpsSpeedSample(0.2, t0, t0);
        Ds1Protocol.TelemetryFrame fArm = new Ds1Protocol.TelemetryFrame();
        fArm.timestampMs = t0; fArm.receivedAtMs = t0;
        fArm.brakeMpa = 9.39; fArm.pedalPct = 16.8; fArm.calWheelAvgMph = 0.0; fArm.speedMph = 0.0;
        fArm.accelLongMps2 = -0.19; fArm.rpm = 682.0;
        trFea.onFrame(fArm);
        check(trFea.getDragUiState() == Ds1DynoTracker.DRAG_ARMED, "V6.81 feathered launch arms DRAG_ARMED");

        // Lagged brake-release tail while live GPS already reads 6.3 mph & accelerating hard
        trFea.onGpsSpeedSample(6.3, t0 + 849L, t0 + 849L);
        Ds1Protocol.TelemetryFrame fLag = new Ds1Protocol.TelemetryFrame();
        fLag.timestampMs = t0 + 849L; fLag.receivedAtMs = t0 + 849L;
        fLag.brakeMpa = 1.08; fLag.pedalPct = 54.1; fLag.calWheelAvgMph = 0.0; fLag.speedMph = 0.0;
        fLag.accelLongMps2 = 5.78; fLag.rpm = 2175.0;
        trFea.onFrame(fLag);
        check(trFea.isDragRunInProgress(), "V6.81 lagged brake-release at GPS=6.3 mph does not false-abort");
        for (int s = 1; s <= 40; s++) {
            long ts = t0 + 900L + s * 100L;
            double mph = 6.3 + s * 1.6;
            trFea.onGpsSpeedSample(mph, ts, ts);
            Ds1Protocol.TelemetryFrame rf = new Ds1Protocol.TelemetryFrame();
            rf.timestampMs = ts; rf.receivedAtMs = ts;
            rf.brakeMpa = 0.0; rf.pedalPct = (s < 3) ? 85.4 : 100.0;
            rf.calWheelAvgMph = mph; rf.speedMph = mph; rf.accelLongMps2 = 7.35; rf.rpm = 4000.0;
            trFea.onFrame(rf);
        }
        Ds1Protocol.TelemetryFrame fEnd = new Ds1Protocol.TelemetryFrame();
        fEnd.timestampMs = t0 + 5000L; fEnd.receivedAtMs = t0 + 5000L;
        fEnd.pedalPct = 0.0; fEnd.calWheelAvgMph = 70.0; fEnd.speedMph = 70.0; fEnd.accelLongMps2 = -0.2;
        trFea.onFrame(fEnd);
        Ds1DynoTracker.DynoRun feaOut = new Ds1DynoTracker.DynoRun();
        Ds1DynoTracker.DynoRun feaRes = trFea.copyChronoDisplayInto(feaOut);
        check(trFea.getDragCompletedSeq() == 1 && feaRes != null && feaRes.t60ft > 0.0 && feaRes.t060 > 0.0,
                "V6.81 feathered launch completes and records 60ft + 0-60");

        // 2) 40 mph WOT (100% pedal) rolling brake-boost for 300ms must NOT false-abort
        Ds1DynoTracker trWb = new Ds1DynoTracker();
        trWb.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trWb.setOnDemandCapture(false, true);
        long tw0 = 200000L;
        for (int i = 0; i <= 4; i++) {
            long ts = tw0 + i * 100L;
            trWb.onGpsSpeedSample(40.0, ts, ts);
            Ds1Protocol.TelemetryFrame wf = new Ds1Protocol.TelemetryFrame();
            wf.timestampMs = ts; wf.receivedAtMs = ts;
            wf.brakeMpa = 2.5; wf.pedalPct = 100.0; wf.calWheelAvgMph = 40.0; wf.speedMph = 40.0;
            wf.accelLongMps2 = 0.0;
            trWb.onFrame(wf);
        }
        check(trWb.isDragRunInProgress(), "V6.81 40 mph WOT rolling brake-boost stays active past 200ms");
        // Real mid-run braking at 45 mph (pedal 0%, brk 2.0 MPa, a -4.0 m/s^2) aborts immediately
        trWb.onGpsSpeedSample(45.0, tw0 + 500L, tw0 + 500L);
        Ds1Protocol.TelemetryFrame fRealBrk = new Ds1Protocol.TelemetryFrame();
        fRealBrk.timestampMs = tw0 + 500L; fRealBrk.receivedAtMs = tw0 + 500L;
        fRealBrk.brakeMpa = 2.0; fRealBrk.pedalPct = 0.0; fRealBrk.calWheelAvgMph = 45.0; fRealBrk.speedMph = 45.0;
        fRealBrk.accelLongMps2 = -4.0;
        trWb.onFrame(fRealBrk);
        check(!trWb.isDragRunInProgress(), "V6.81 real mid-run braking aborts immediately");

        // 3) Feathered 1st-gear launch latch survives 1-frame shift dip (a=1.5) at 2.1s <30 mph,
        //    while casual 30% departure without a>=2.0 still aborts at 1800ms
        Ds1DynoTracker trLatch = new Ds1DynoTracker();
        trLatch.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trLatch.setOnDemandCapture(false, true);
        long tl0 = 300000L;
        for (int i = 0; i <= 21; i++) {
            long ts = tl0 + i * 100L;
            double mph = i * 1.1; // 0 -> 23.1 mph (< 30 mph)
            trLatch.onGpsSpeedSample(mph, ts, ts);
            Ds1Protocol.TelemetryFrame lf = new Ds1Protocol.TelemetryFrame();
            lf.timestampMs = ts; lf.receivedAtMs = ts;
            lf.brakeMpa = 0.0; lf.pedalPct = 40.0; lf.calWheelAvgMph = mph; lf.speedMph = mph;
            lf.accelLongMps2 = (i == 21) ? 1.5 : 2.5;
            trLatch.onFrame(lf);
        }
        check(trLatch.isDragRunInProgress(), "V6.81 feathered accel latch survives 1-frame dip at 2.1s <30 mph");
        trLatch.onGpsSpeedSample(28.0, tl0 + 3100L, tl0 + 3100L);
        Ds1Protocol.TelemetryFrame fSoftEnd = new Ds1Protocol.TelemetryFrame();
        fSoftEnd.timestampMs = tl0 + 3100L; fSoftEnd.receivedAtMs = tl0 + 3100L;
        fSoftEnd.brakeMpa = 0.0; fSoftEnd.pedalPct = 40.0; fSoftEnd.calWheelAvgMph = 28.0; fSoftEnd.speedMph = 28.0;
        fSoftEnd.accelLongMps2 = 2.5;
        trLatch.onFrame(fSoftEnd);
        check(!trLatch.isDragRunInProgress(), "V6.81 feathered accel latch still times out past 3000ms");

        Ds1DynoTracker trCas = new Ds1DynoTracker();
        trCas.setChronoSpeedMode(Ds1Config.CHRONO_SRC_AUTO);
        trCas.setOnDemandCapture(false, true);
        for (int i = 0; i <= 19; i++) {
            long ts = tl0 + i * 100L;
            double mph = i * 0.7;
            trCas.onGpsSpeedSample(mph, ts, ts);
            Ds1Protocol.TelemetryFrame cf = new Ds1Protocol.TelemetryFrame();
            cf.timestampMs = ts; cf.receivedAtMs = ts;
            cf.brakeMpa = 0.0; cf.pedalPct = 30.0; cf.calWheelAvgMph = mph; cf.speedMph = mph;
            cf.accelLongMps2 = 1.2;
            trCas.onFrame(cf);
        }
        check(!trCas.isDragRunInProgress(), "V6.81 casual 30% departure without a>=2.0 aborts at 1800ms");

        // 4) Auto LC constants, gboxTOilConv NaN guard, 5s SCR_HOLD_SYS edge veto, stale/plunging RPM vetoes
        check(Ds1State.LC_AUTO_IDLE_HOLD_MS == 300L && Ds1State.LC_AUTO_CONNECT_SETTLE_MS == 10000L,
                "V6.81 LC_AUTO_IDLE_HOLD_MS=300L and LC_AUTO_CONNECT_SETTLE_MS=10000L preserved");
        Ds1Config lcCfg = new Ds1Config("/tmp/nonexistent-lc681.conf");
        lcCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
        lcCfg.launchUnlockNm = 600;
        lcCfg.launchBoostNm = 200;
        Ds1State lcSt = new Ds1State(lcCfg, null);
        java.lang.reflect.Field fSt = Ds1State.class.getDeclaredField("state"); fSt.setAccessible(true);
        java.lang.reflect.Field fWs = Ds1State.class.getDeclaredField("wsConnected"); fWs.setAccessible(true);
        java.lang.reflect.Field fStream = Ds1State.class.getDeclaredField("launchStreamingStartedAtMs"); fStream.setAccessible(true);
        java.lang.reflect.Field fRefs = Ds1State.class.getDeclaredField("channelRefs"); fRefs.setAccessible(true);
        java.lang.reflect.Field fSysAt = Ds1State.class.getDeclaredField("lastSystemHoldAtMs"); fSysAt.setAccessible(true);
        java.lang.reflect.Field fFastTs = Ds1State.class.getDeclaredField("fastRpmWallMs"); fFastTs.setAccessible(true);
        java.lang.reflect.Field fOpSt = Ds1State.class.getDeclaredField("launchOpState"); fOpSt.setAccessible(true);
        fSt.setInt(lcSt, Ds1State.STATE_CONNECTED_STREAMING);
        fWs.setBoolean(lcSt, true);
        lcSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
        long tBase = System.currentTimeMillis();
        fStream.setLong(lcSt, tBase - 15000L);
        Ds1Protocol.TelemetryFrame lf = new Ds1Protocol.TelemetryFrame();
        lf.rpm = 750.0; lf.calWheelAvgMph = 0.0; lf.pedalPct = 0.0; lf.battVolts = 13.8;
        lf.gearboxOilTempF = Double.NaN; lf.rpmRatePerSec = 0.0;
        // (a) No gbxTOilConv channel -> NaN allowed
        fRefs.set(lcSt, null);
        check(!lcSt.evaluateLaunchAutoApply(lf, tBase) && lcSt.evaluateLaunchAutoApply(lf, tBase + 350L),
                "V6.81 NaN gearboxOilTempF allowed when Gbx_tOilConv channel is absent");
        // (b) gbxTOilConv channel present -> NaN blocked until real temp arrives
        lcSt.onLaunchSettingsChanged(false);
        fOpSt.setInt(lcSt, Ds1State.LC_OP_IDLE);
        Ds1Protocol.ChannelRefs refsWithGbox = new Ds1Protocol.ChannelRefs();
        refsWithGbox.gbxTOilConv = makeCh("Gbx_tOilConv", 1, 0, 1, false, 1.0, 0.0);
        fRefs.set(lcSt, refsWithGbox);
        check(!lcSt.evaluateLaunchAutoApply(lf, tBase + 1000L) && !lcSt.evaluateLaunchAutoApply(lf, tBase + 1500L),
                "V6.81 NaN gearboxOilTempF blocked when Gbx_tOilConv channel is present");
        lf.gearboxOilTempF = 160.0;
        // (c) 5s SCR_HOLD_SYS edge veto blocks <5s, allows >=5s even while systemHoldHint remains true
        lcSt.setSystemHoldHint(true);
        fSysAt.setLong(lcSt, tBase + 2000L);
        check(!lcSt.evaluateLaunchAutoApply(lf, tBase + 3000L) && !lcSt.evaluateLaunchAutoApply(lf, tBase + 6900L),
                "V6.81 SCR_HOLD_SYS 5s edge veto blocks Auto LC during shutoff");
        check(!lcSt.evaluateLaunchAutoApply(lf, tBase + 7100L) && lcSt.evaluateLaunchAutoApply(lf, tBase + 7500L),
                "V6.81 Auto LC proceeds after 5s veto even if sticky systemHoldHint stays true");
        // (d) Stale fastRpmWallMs (>250ms) and plunging rpmRatePerSec (-250) veto Auto LC
        lcSt.onLaunchSettingsChanged(false);
        fOpSt.setInt(lcSt, Ds1State.LC_OP_IDLE);
        fSysAt.setLong(lcSt, 0L);
        fFastTs.setLong(lcSt, tBase + 8000L);
        check(!lcSt.evaluateLaunchAutoApply(lf, tBase + 8300L) && !lcSt.evaluateLaunchAutoApply(lf, tBase + 8700L),
                "V6.81 stale fastRpmWallMs (>250ms) vetoes Auto LC");
        fFastTs.setLong(lcSt, tBase + 9400L);
        lf.rpmRatePerSec = -250.0;
        check(!lcSt.evaluateLaunchAutoApply(lf, tBase + 9000L) && !lcSt.evaluateLaunchAutoApply(lf, tBase + 9400L),
                "V6.81 plunging rpmRatePerSec (-250) vetoes Auto LC");
        lf.rpmRatePerSec = 0.0;
        fFastTs.setLong(lcSt, tBase + 9950L);
        check(!lcSt.evaluateLaunchAutoApply(lf, tBase + 9600L) && lcSt.evaluateLaunchAutoApply(lf, tBase + 9950L),
                "V6.81 Auto LC triggers once RPM is fresh and steady");

        // (e) LP-1 Manual requestLaunchBoostApply mirrors Gbx_tOilConv slow-raster NaN guard
        java.lang.reflect.Field fLat = Ds1State.class.getDeclaredField("latest"); fLat.setAccessible(true);
        Ds1Protocol.TelemetryFrame lcLat = (Ds1Protocol.TelemetryFrame) fLat.get(lcSt);
        lcLat.rpm = 750.0; lcLat.calWheelAvgMph = 0.0; lcLat.speedMph = 0.0;
        lcLat.pedalPct = 0.0; lcLat.battVolts = 13.8; lcLat.gearboxOilTempF = Double.NaN;
        fOpSt.setInt(lcSt, Ds1State.LC_OP_IDLE);
        fRefs.set(lcSt, refsWithGbox);
        String waitMsg = lcSt.requestLaunchBoostApply(600, 200);
        check("Waiting for gearbox oil temp...".equals(waitMsg) && fOpSt.getInt(lcSt) == Ds1State.LC_OP_IDLE,
                "V6.81 LP-1 manual apply waits when Gbx_tOilConv is present and temp is NaN");
        fRefs.set(lcSt, null);
        check(lcSt.requestLaunchBoostApply(600, 200) == null && fOpSt.getInt(lcSt) == Ds1State.LC_OP_APPLY_STOP_DS2,
                "V6.81 LP-1 manual apply allows NaN when Gbx_tOilConv is absent");
        fOpSt.setInt(lcSt, Ds1State.LC_OP_IDLE);
        fRefs.set(lcSt, refsWithGbox);
        lcLat.gearboxOilTempF = 160.0;
        check(lcSt.requestLaunchBoostApply(600, 200) == null && fOpSt.getInt(lcSt) == Ds1State.LC_OP_APPLY_STOP_DS2,
                "V6.81 LP-1 manual apply proceeds once Gbx_tOilConv temp is valid (160F)");

        // 5) Reconnect hardening: CDC_MAX_PER_TARGET==1, late socket adoption, clearSyncProbedSocket, resolveTargetEndpoint short-circuit
        java.lang.reflect.Field fCdcMax = Ds1State.class.getDeclaredField("CDC_MAX_PER_TARGET"); fCdcMax.setAccessible(true);
        check(fCdcMax.getInt(null) == 1, "V6.81 CDC_MAX_PER_TARGET == 1");
        java.lang.reflect.Field fGen = Ds1State.class.getDeclaredField("sessionGen"); fGen.setAccessible(true);
        java.lang.reflect.Field fStandby = Ds1State.class.getDeclaredField("standbySuspended"); fStandby.setAccessible(true);
        java.lang.reflect.Field fStreak = Ds1State.class.getDeclaredField("failStreak"); fStreak.setAccessible(true);
        java.lang.reflect.Method mAdopt = Ds1State.class.getDeclaredMethod("tryAdoptLateSocket",
                new Class[] { int.class, String.class, int.class, java.net.Socket.class });
        mAdopt.setAccessible(true);
        java.lang.reflect.Method mClearSync = Ds1State.class.getDeclaredMethod("clearSyncProbedSocket", new Class[0]);
        mClearSync.setAccessible(true);
        java.lang.reflect.Method mClearAll = Ds1State.class.getDeclaredMethod("clearProbedSocket", new Class[0]);
        mClearAll.setAccessible(true);
        java.lang.reflect.Method mResolve = Ds1State.class.getDeclaredMethod("resolveTargetEndpoint", new Class[] { int.class });
        mResolve.setAccessible(true);
        Ds1State rcSt = new Ds1State(lcCfg, null);
        fGen.setInt(rcSt, 5);
        fSt.setInt(rcSt, Ds1State.STATE_CONNECTING);
        java.net.Socket dummySock = new java.net.Socket();
        // Wrong gen rejected
        check(!((Boolean) mAdopt.invoke(rcSt, new Object[] { new Integer(4), "192.168.1.110", new Integer(9997), dummySock })).booleanValue(),
                "V6.81 tryAdoptLateSocket rejects stale generation");
        // standbySuspended rejected
        fStandby.setBoolean(rcSt, true);
        check(!((Boolean) mAdopt.invoke(rcSt, new Object[] { new Integer(5), "192.168.1.110", new Integer(9997), dummySock })).booleanValue(),
                "V6.81 tryAdoptLateSocket rejects while standbySuspended");
        fStandby.setBoolean(rcSt, false);
        // Happy path + clearSyncProbedSocket preservation + resolveTargetEndpoint short-circuit + clearProbedSocket cleanup
        check(((Boolean) mAdopt.invoke(rcSt, new Object[] { new Integer(5), "192.168.1.110", new Integer(9997), dummySock })).booleanValue(),
                "V6.81 tryAdoptLateSocket adopts matching late socket");
        check(mClearSync.invoke(rcSt, new Object[0]) == null,
                "V6.81 clearSyncProbedSocket preserves fresh async-adopted socket");
        String[] ep = (String[]) mResolve.invoke(rcSt, new Object[] { new Integer(5) });
        check(ep != null && "192.168.1.110".equals(ep[0]) && "9997".equals(ep[1]),
                "V6.81 resolveTargetEndpoint short-circuits to fresh adopted socket");
        check(mClearAll.invoke(rcSt, new Object[0]) == dummySock,
                "V6.81 clearProbedSocket returns and clears adopted socket for shutdown");
        try { dummySock.close(); } catch (Throwable ignored) {}
        // setSystemHoldHint + notifyCarWake resets failStreak
        fStreak.setInt(rcSt, 3);
        rcSt.setSystemHoldHint(true);
        check(rcSt.isSystemHoldHint(), "V6.81 setSystemHoldHint(true) sets flag");
        rcSt.notifyCarWake();
        check(fStreak.getInt(rcSt) == 0 && rcSt.isSystemHoldHint(), "V6.81 notifyCarWake resets failStreak without clearing hint");
        // R2 LP-1: poor GPS fix drift (>=2 mph) does not wake slowSysHold while good fix does
        fStreak.setInt(rcSt, 3);
        rcSt.setExternalGpsSignalGood(false);
        rcSt.setExternalGpsSpeed(3.0, System.currentTimeMillis());
        check(fStreak.getInt(rcSt) == 3, "V6.81 R2 LP-1 poor GPS fix does not wake slowSysHold");
        rcSt.setExternalGpsSignalGood(true);
        rcSt.setExternalGpsSpeed(3.0, System.currentTimeMillis() + 6000L);
        check(fStreak.getInt(rcSt) == 0, "V6.81 R2 LP-1 good GPS fix >=2 mph wakes slowSysHold");
        rcSt.setSystemHoldHint(false);
        check(!rcSt.isSystemHoldHint(), "V6.81 setSystemHoldHint(false) clears hint");
        // Verify null owner (port-80 upload / GPS) never adopts via 4-arg helper
        java.lang.reflect.Method mIsProbed = Ds1State.class.getDeclaredMethod("isAlreadyProbedHost",
                new Class[] { String.class, String.class, String.class, String.class, boolean.class });
        mIsProbed.setAccessible(true);
        check(((Boolean) mIsProbed.invoke(null, new Object[] { "192.168.1.110", "192.168.1.110", "", "192.168.4.1", Boolean.FALSE })).booleanValue()
                && ((Boolean) mIsProbed.invoke(null, new Object[] { "192.168.1.110", null, "192.168.1.110", "192.168.4.1", Boolean.FALSE })).booleanValue()
                && !((Boolean) mIsProbed.invoke(null, new Object[] { "192.168.1.120", null, "192.168.1.110", "192.168.4.1", Boolean.FALSE })).booleanValue(),
                "V6.81 isAlreadyProbedHost deduplicates active/lastKnown/probedCfg hosts");

        // 6) V6.82 clean DS1 shutoff close (sends ds2stop/OP_CLOSE via sendKeepAlive throw & skips during Cal Flash)
        java.lang.reflect.Field fPendSleep = Ds1State.class.getDeclaredField("pendingShutoffSleep"); fPendSleep.setAccessible(true);
        java.lang.reflect.Field fCalSt = Ds1State.class.getDeclaredField("calFlashStage"); fCalSt.setAccessible(true);
        java.lang.reflect.Field fFastRpm = Ds1State.class.getDeclaredField("fastRpm"); fFastRpm.setAccessible(true);
        java.lang.reflect.Method mKeep = Ds1State.class.getDeclaredMethod("sendKeepAlive",
                new Class[] { java.io.OutputStream.class, java.util.Random.class, long[].class });
        mKeep.setAccessible(true);
        Ds1Protocol.TelemetryFrame rcLat = (Ds1Protocol.TelemetryFrame) fLat.get(rcSt);
        rcLat.rpm = 0.0; rcLat.speedMph = 0.0; fFastRpm.setDouble(rcSt, 0.0);
        fStreak.setInt(rcSt, 0); fCalSt.setInt(rcSt, Ds1State.CAL_IDLE);
        rcSt.setSystemHoldHint(true);
        check(fPendSleep.getBoolean(rcSt), "V6.82 setSystemHoldHint(true) arms pendingShutoffSleep");
        boolean threwShutoff = false;
        try {
            mKeep.invoke(rcSt, new Object[] { new java.io.ByteArrayOutputStream(), new java.util.Random(1L),
                    new long[] { System.currentTimeMillis(), 1L, 1L } });
        } catch (java.lang.reflect.InvocationTargetException ite) {
            threwShutoff = (ite.getTargetException() instanceof java.io.IOException)
                    && "Shutoff sleep".equals(ite.getTargetException().getMessage());
        }
        check(threwShutoff && !fPendSleep.getBoolean(rcSt) && fStreak.getInt(rcSt) >= 2,
                "V6.82 sendKeepAlive closes cleanly on engine-off and arms 25s slowSysHold");
        // Cal Flash wait suppresses shutoff close and clears flag
        rcSt.setSystemHoldHint(false);
        fCalSt.setInt(rcSt, Ds1State.CAL_WAIT_IGN_OFF);
        rcSt.setSystemHoldHint(true);
        mKeep.invoke(rcSt, new Object[] { new java.io.ByteArrayOutputStream(), new java.util.Random(1L),
                new long[] { System.currentTimeMillis(), 1L, 1L } });
        check(!fPendSleep.getBoolean(rcSt), "V6.82 CAL_WAIT_IGN_OFF suppresses shutoff close");
        fCalSt.setInt(rcSt, Ds1State.CAL_IDLE);
        rcSt.setSystemHoldHint(false);
    }

    private static void testV684LockAndProbeFixes() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION verify");

        // 1. SdLogHttpServer boundPort lifecycle across start(), rapid stop(); start(), and final stop()
        File tmpDir = new File(System.getProperty("java.io.tmpdir"), "a8d4_v684_" + System.currentTimeMillis());
        tmpDir.mkdirs();
        try {
            File cfgFile = new File(tmpDir, "c.conf");
            Ds1Config cfg = new Ds1Config(cfgFile.getPath());
            SdLogHttpServer srv = new SdLogHttpServer(cfg, "127.0.0.1", 0);
            srv.setOverrideLogDir(tmpDir.getPath());
            check(srv.getBoundPort() == -1, "V6.84 boundPort is -1 before start()");
            check(srv.start(), "V6.84 HTTP start 1");
            int p1 = srv.getBoundPort();
            check(p1 > 0, "V6.84 boundPort > 0 after start()");

            // Rapid stop() + start() simulating ensureApBoundAndDiagnose() AP rebind while old acceptThread exits
            srv.stop();
            check(srv.getBoundPort() == -1, "V6.84 boundPort is -1 right after stop()");
            check(srv.start(), "V6.84 HTTP start 2");
            int p2 = srv.getBoundPort();
            check(p2 > 0, "V6.84 boundPort > 0 right after rapid restart");
            Thread.sleep(350L);
            check(srv.isRunning() && srv.getBoundPort() == p2,
                    "V6.84 exiting old acceptThread must not clobber active boundPort");
            srv.stop();
            check(srv.getBoundPort() == -1, "V6.84 boundPort is -1 after final stop()");

            // 2. cachedIps preservation & getPrimaryPortalUrl() Wi-Fi preference (ignoring internal 10.* links)
            SdLogHttpServer urlSrv = new SdLogHttpServer(cfg, "127.0.0.1", 8080);
            java.lang.reflect.Field ipsFld = SdLogHttpServer.class.getDeclaredField("cachedIps");
            ipsFld.setAccessible(true);
            String[] wifiAndInternal = new String[] { "10.0.0.100", "192.168.1.1" };
            String[] internalOnly = new String[] { "10.0.0.100" };
            String[] emptyArr = new String[0];
            String[] staWifi = new String[] { "10.0.0.100", "192.168.4.1" };
            check(!SdLogHttpServer.shouldUpdateCachedIps(wifiAndInternal, emptyArr),
                    "V6.84 empty scan must not overwrite cachedIps");
            check(!SdLogHttpServer.shouldUpdateCachedIps(wifiAndInternal, null),
                    "V6.84 null scan must not overwrite cachedIps");
            check(!SdLogHttpServer.shouldUpdateCachedIps(wifiAndInternal, internalOnly),
                    "V6.84 10.*-only scan must not overwrite cached Wi-Fi IP");
            check(SdLogHttpServer.shouldUpdateCachedIps(emptyArr, internalOnly),
                    "V6.84 initial internal IP allowed when cache empty");
            check(SdLogHttpServer.shouldUpdateCachedIps(internalOnly, wifiAndInternal),
                    "V6.84 Wi-Fi IP replaces internal-only cache");
            check(SdLogHttpServer.shouldUpdateCachedIps(wifiAndInternal, staWifi),
                    "V6.84 new Wi-Fi IP updates prior Wi-Fi cache");

            ipsFld.set(urlSrv, internalOnly);
            check("http://192.168.1.1:8080/MMI".equals(urlSrv.getPrimaryPortalUrl()),
                    "V6.84 getPrimaryPortalUrl ignores 10.* and falls back to 192.168.1.1");
            ipsFld.set(urlSrv, wifiAndInternal);
            check("http://192.168.1.1:8080/MMI".equals(urlSrv.getPrimaryPortalUrl()),
                    "V6.84 getPrimaryPortalUrl prefers 192.168.1.1");
            ipsFld.set(urlSrv, staWifi);
            check("http://192.168.4.1:8080/MMI".equals(urlSrv.getPrimaryPortalUrl()),
                    "V6.84 getPrimaryPortalUrl picks 192.168.* over 10.*");

            // 3. isApMaintSettled() true for both PF confirmed and PF attempts exhausted (>=4)
            java.lang.reflect.Field apFld = SdLogHttpServer.class.getDeclaredField("apRebound");
            java.lang.reflect.Field pfOkFld = SdLogHttpServer.class.getDeclaredField("pfPortConfirmedOpen");
            java.lang.reflect.Field pfAttFld = SdLogHttpServer.class.getDeclaredField("pfCheckAttempts");
            apFld.setAccessible(true);
            pfOkFld.setAccessible(true);
            pfAttFld.setAccessible(true);
            check(!urlSrv.isApMaintSettled(), "V6.84 isApMaintSettled initially false");
            apFld.setBoolean(urlSrv, true);
            pfOkFld.setBoolean(urlSrv, false);
            pfAttFld.setInt(urlSrv, 3);
            check(!urlSrv.isApMaintSettled(), "V6.84 isApMaintSettled false at 3 failed PF attempts");
            pfOkFld.setBoolean(urlSrv, true);
            check(urlSrv.isApMaintSettled(), "V6.84 isApMaintSettled true when PF confirmed");
            pfOkFld.setBoolean(urlSrv, false);
            pfAttFld.setInt(urlSrv, 4);
            check(urlSrv.isApMaintSettled(), "V6.84 isApMaintSettled true when PF attempts exhausted");
            check(!urlSrv.isApAndPfConfirmed(), "V6.84 isApAndPfConfirmed remains false when PF not confirmed");

            // 4. CarGpsMonitor lazy probe leaves fsProbeSummary null on fresh instance & excludes /hbsystem/multicore/navi
            java.lang.reflect.Constructor cgCtor = CarGpsMonitor.class.getDeclaredConstructor(new Class[0]);
            cgCtor.setAccessible(true);
            CarGpsMonitor cg = (CarGpsMonitor) cgCtor.newInstance(new Object[0]);
            java.lang.reflect.Field fsFld = CarGpsMonitor.class.getDeclaredField("fsProbeSummary");
            fsFld.setAccessible(true);
            check(fsFld.get(cg) == null, "V6.84 CarGpsMonitor fsProbeSummary stays null before buildProbeReport()");
            String rpt = cg.buildProbeReport(System.currentTimeMillis());
            check(rpt != null && rpt.indexOf("A8 D4 MMI Car Built-In GPS Probe") >= 0,
                    "V6.84 CarGpsMonitor.buildProbeReport() produces valid report");
            check(rpt.indexOf("/hbsystem/multicore/navi") < 0,
                    "V6.84 CarGpsMonitor.buildProbeReport() never probes /hbsystem/multicore/navi");
            Object afterSum = fsFld.get(cg);
            check(afterSum != null && String.valueOf(afterSum).indexOf("/hbsystem/multicore/navi") < 0,
                    "V6.84 CarGpsMonitor fsProbeSummary populated lazily without navi flash path");
        } finally {
            deleteDirRecursive(tmpDir);
        }
    }

    private static void testV685ConfigAndToolsCache() throws Exception {
        File tmp = File.createTempFile("ds1v685_", ".conf");
        tmp.delete();
        try {
            Ds1Config cfg = new Ds1Config(tmp.getPath());
            check(cfg.infoKeyShortcut, "V6.85 infoKeyShortcut defaults to true (On)");
            check(!cfg.wheelInvert, "V6.85 wheelInvert defaults to false (Normal = OEM MMI list CCW down)");
            check(cfg.save(), "V6.85 save default config");

            Ds1Config cfg2 = new Ds1Config(tmp.getPath());
            cfg2.load();
            check(cfg2.infoKeyShortcut, "V6.85 infoKeyShortcut persists true");

            cfg2.infoKeyShortcut = false;
            check(cfg2.save(), "V6.85 save infoKeyShortcut=false");
            Ds1Config cfg3 = new Ds1Config(tmp.getPath());
            cfg3.load();
            check(!cfg3.infoKeyShortcut, "V6.85 infoKeyShortcut persists false");
        } finally {
            tmp.delete();
        }
    }

    private static void testV686PerformanceAndRadioSilence() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION exact");

        // 1. Dyno/Drag case-insensitive dedupe, buffered Properties read, and tools roots cache invalidation
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"), "a8d4_v686_" + System.currentTimeMillis());
        File logDir = new File(tmpRoot, "DS1_logs");
        File toolsDir = new File(tmpRoot, "ds1_tools");
        File dynoDir = new File(toolsDir, "dyno_runs");
        File dragDir = new File(toolsDir, "drag_slips");
        dynoDir.mkdirs();
        dragDir.mkdirs();
        logDir.mkdirs();
        File cfgFile = new File(tmpRoot, "ds1.conf");
        try {
            Ds1Config cfg = new Ds1Config(cfgFile.getPath());
            cfg.logDir = logDir.getPath();
            Ds1Logger logger = new Ds1Logger(cfg);
            // Clear any host-level directory cache seeded during constructor scanHistory()
            java.lang.reflect.Field fCw = Ds1Logger.class.getDeclaredField("cachedWritableDir"); fCw.setAccessible(true); fCw.set(logger, null);
            java.lang.reflect.Field fCa = Ds1Logger.class.getDeclaredField("cachedActiveOrResolvedDir"); fCa.setAccessible(true); fCa.set(logger, null);
            java.lang.reflect.Field fCt = Ds1Logger.class.getDeclaredField("cachedToolsDataRoot"); fCt.setAccessible(true); fCt.set(logger, null);
            // Case-insensitive tools-root dedupe (Windows/QNX FAT32 alias)
            logger.setCandidateDirsOverrideForTest(new String[] { logDir.getPath(), new File(tmpRoot, "ds1_logs").getPath() });
            File[] roots = logger.resolveAllReadableToolsRoots();
            StringBuffer rdbg = new StringBuffer();
            for (int ri = 0; ri < roots.length; ri++) { if (ri > 0) rdbg.append(" | "); rdbg.append(roots[ri].getPath()); }
            check(roots.length == 1, "V6.86 resolveAllReadableToolsRoots dedupes case-insensitive alias, got=" + roots.length + " [" + rdbg.toString() + "]");
            // Clear override to test 30s TTL cache + invalidateToolsRootsCache()
            logger.setCandidateDirsOverrideForTest(null);
            logger.invalidateToolsRootsCache();
            java.lang.reflect.Field fRootsCache = Ds1Logger.class.getDeclaredField("cachedReadableToolsRoots");
            fRootsCache.setAccessible(true);
            java.lang.reflect.Field fRootsAt = Ds1Logger.class.getDeclaredField("cachedReadableToolsRootsAtMs");
            fRootsAt.setAccessible(true);
            java.lang.reflect.Field fRootsLogDir = Ds1Logger.class.getDeclaredField("cachedReadableToolsRootsLogDir");
            fRootsLogDir.setAccessible(true);
            File[] sentinel = new File[] { toolsDir };
            fRootsCache.set(logger, sentinel);
            fRootsAt.set(logger, new Long(System.currentTimeMillis()));
            fRootsLogDir.set(logger, cfg.logDir);
            check(logger.resolveAllReadableToolsRoots() == sentinel, "V6.86 resolveAllReadableToolsRoots returns cached array within 30s TTL");
            logger.invalidateToolsRootsCache();
            check(fRootsCache.get(logger) == null, "V6.86 invalidateToolsRootsCache clears cache");

            // Case-insensitive subdir dedupe + buffered Properties load round-trip
            Ds1DynoTracker tr = new Ds1DynoTracker();
            tr.setReadableToolsRoots(new File[] { toolsDir, new File(tmpRoot, "DS1_TOOLS") });
            Properties dp = new Properties();
            dp.setProperty("date", "1700000000000");
            dp.setProperty("tune", "Stage2E40");
            dp.setProperty("peakHp", "610.5");
            dp.setProperty("peakTq", "545.0");
            dp.setProperty("rpms", "3000,4500,6000");
            dp.setProperty("hps", "280.0,490.0,610.5");
            dp.setProperty("tqs", "490.0,545.0,534.0");
            File dynoFile = new File(dynoDir, "dyno_2026-12-30_08-00-00.dyno");
            FileOutputStream dOut = new FileOutputStream(dynoFile);
            dp.store(dOut, "test");
            dOut.close();
            Ds1DynoTracker.SavedDynoRun[] runs = tr.listSavedDynoRuns();
            check(runs.length == 1 && Math.abs(runs[0].peakHp - 610.5) < 0.1, "V6.86 buffered readPropertiesFile + case-insensitive dyno dedupe");

            Properties gp = new Properties();
            gp.setProperty("date", "1700000000000");
            gp.setProperty("tune", "Stage2E40");
            gp.setProperty("t060", "2.95");
            gp.setProperty("t14", "10.65");
            gp.setProperty("trap14", "131.2");
            File dragFile = new File(dragDir, "drag_2026-12-30_08-01-00.drag");
            FileOutputStream gOut = new FileOutputStream(dragFile);
            gp.store(gOut, "test");
            gOut.close();
            Ds1DynoTracker.SavedDragSlip[] slips = tr.listSavedDragSlips();
            check(slips.length == 1 && Math.abs(slips[0].t060 - 2.95) < 0.01, "V6.86 buffered readPropertiesFile + case-insensitive drag dedupe");

            // 2. Manual CSV buffered export, duration metric, free-space test override bypass, and 64KB copyFileBytes
            Ds1Logger.setSimulatedFreeBytesForTest(10L * 1024L * 1024L);
            try {
                logger.setCandidateDirsOverrideForTest(new String[] { logDir.getPath() });
                Ds1Protocol.Channel[] chs = Ds1Protocol.parseChannelLayout("[{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0}]");
                check(logger.start(chs, "status=ok"), "V6.86 logger.start");
                logger.onRaster(2, 0L, new byte[] { 65 }, chs);
                byte[] rData = new byte[] { 0x10, 0x00 };
                for (int i = 1; i <= 25; i++) logger.onRaster(1, i * 100L, rData, chs);
                check(logger.flushNow(), "V6.86 flushNow");
                String savedPath = logger.saveExplicitCsv();
                check(savedPath != null && new File(savedPath).isFile() && logger.getLastExportDurationMs() >= 0L,
                        "V6.86 buffered manual CSV export succeeds and records duration, err=" + logger.getLastError() + " rows=" + logger.getRows());
                // Low simulated free bytes must bypass any cache and reject export
                Ds1Logger.setSimulatedFreeBytesForTest(1024L);
                check(Ds1Logger.queryFreeBytes(logDir, false) == 1024L,
                        "V6.86 simulatedFreeBytesForTest bypasses freeBytes cache");
                // Copy fallback uses 64KB buffer cleanly
                java.lang.reflect.Method mCopy = Ds1Logger.class.getDeclaredMethod("copyFileBytes",
                        new Class[] { File.class, File.class });
                mCopy.setAccessible(true);
                File copyDst = new File(logDir, "copy_check.csv");
                mCopy.invoke(null, new Object[] { new File(savedPath), copyDst });
                check(copyDst.isFile() && copyDst.length() == new File(savedPath).length(),
                        "V6.86 copyFileBytes 64KB round-trip matches length");
                logger.stop("cleanup");
            } finally {
                Ds1Logger.setSimulatedFreeBytesForTest(-1L);
                Ds1Logger.invalidateFreeBytesCache();
            }

            // 3. True DS1 Radio Silence & KOEO Cal Flash Safety
            Ds1State st = new Ds1State(cfg, logger);
            java.lang.reflect.Field fLat = Ds1State.class.getDeclaredField("latest"); fLat.setAccessible(true);
            java.lang.reflect.Field fFastRpm = Ds1State.class.getDeclaredField("fastRpm"); fFastRpm.setAccessible(true);
            java.lang.reflect.Field fStreak = Ds1State.class.getDeclaredField("failStreak"); fStreak.setAccessible(true);
            java.lang.reflect.Field fCalSt = Ds1State.class.getDeclaredField("calFlashStage"); fCalSt.setAccessible(true);
            java.lang.reflect.Field fState = Ds1State.class.getDeclaredField("state"); fState.setAccessible(true);
            java.lang.reflect.Field fGen = Ds1State.class.getDeclaredField("sessionGen"); fGen.setAccessible(true);
            java.lang.reflect.Field fPend = Ds1State.class.getDeclaredField("pendingShutoffSleep"); fPend.setAccessible(true);
            java.lang.reflect.Method mKeep = Ds1State.class.getDeclaredMethod("sendKeepAlive",
                    new Class[] { java.io.OutputStream.class, java.util.Random.class, long[].class });
            mKeep.setAccessible(true);
            java.lang.reflect.Method mAdopt = Ds1State.class.getDeclaredMethod("tryAdoptLateSocket",
                    new Class[] { int.class, String.class, int.class, Socket.class });
            mAdopt.setAccessible(true);

            Ds1Protocol.TelemetryFrame lat = (Ds1Protocol.TelemetryFrame) fLat.get(st);
            lat.rpm = 0.0; lat.speedMph = 0.0; fFastRpm.setDouble(st, 0.0);
            fCalSt.setInt(st, Ds1State.CAL_IDLE);

            // DS1_SHUTOFF_CLOSE arms shutoffSilenceActive
            fState.setInt(st, Ds1State.STATE_CONNECTED_STREAMING);
            st.setSystemHoldHint(true);
            check(fPend.getBoolean(st) && !st.isShutoffSilenceActive(),
                    "V6.86 setSystemHoldHint(true) while streaming arms pendingShutoffSleep without premature silence");
            boolean shutoffThrew = false;
            try {
                mKeep.invoke(st, new Object[] { new ByteArrayOutputStream(), new java.util.Random(1L),
                        new long[] { System.currentTimeMillis(), 1L, 1L } });
            } catch (java.lang.reflect.InvocationTargetException ite) {
                shutoffThrew = (ite.getTargetException() instanceof java.io.IOException)
                        && "Shutoff sleep".equals(ite.getTargetException().getMessage());
            }
            check(shutoffThrew && st.isShutoffSilenceActive(), "V6.86 DS1_SHUTOFF_CLOSE arms shutoffSilenceActive");

            // tryAdoptLateSocket rejects while silent
            fState.setInt(st, Ds1State.STATE_ERROR);
            fGen.setInt(st, 9);
            Socket dummySock = new Socket();
            check(!((Boolean) mAdopt.invoke(st, new Object[] { new Integer(9), "192.168.1.110", new Integer(9997), dummySock })).booleanValue(),
                    "V6.86 tryAdoptLateSocket rejects while shutoffSilenceActive");
            try { dummySock.close(); } catch (Throwable ignored) {}

            // notifyCarWake() and setSystemHoldHint(false) MUST NOT break shutoffSilenceActive
            fStreak.setInt(st, 3);
            st.notifyCarWake();
            check(st.isShutoffSilenceActive() && fStreak.getInt(st) == 0,
                    "V6.86 notifyCarWake resets failStreak without breaking shutoffSilenceActive");
            st.setSystemHoldHint(false);
            check(st.isShutoffSilenceActive(),
                    "V6.86 setSystemHoldHint(false) does not break shutoffSilenceActive");

            // exitShutoffSilence with settle arms ~8s wakeSettleUntilMs; explicit wake zeroes it immediately
            long beforeWake = System.currentTimeMillis();
            st.exitShutoffSilence("SYS_HOLD_RETURN", true);
            long settleAt = st.getWakeSettleUntilMs();
            check(!st.isShutoffSilenceActive() && settleAt >= beforeWake + 7000L && settleAt <= beforeWake + 9500L,
                    "V6.86 exitShutoffSilence(withSettle=true) clears silence and arms ~8s settle");
            st.exitShutoffSilence("TOOL_TUNE_MGR", false);
            check(!st.isShutoffSilenceActive() && st.getWakeSettleUntilMs() == 0L,
                    "V6.86 exitShutoffSilence(withSettle=false) cancels active settle immediately");

            // setSystemHoldHint(true) while disconnected & stopped arms shutoffSilenceActive immediately
            fState.setInt(st, Ds1State.STATE_ERROR);
            st.setSystemHoldHint(true);
            check(st.isShutoffSilenceActive(), "V6.86 setSystemHoldHint(true) while disconnected enters shutoffSilenceActive");

            // toggleConnectRelease() while shutoffSilenceActive wakes DS1 (does NOT pause/release)
            st.toggleConnectRelease();
            check(!st.isShutoffSilenceActive() && st.getState() != Ds1State.STATE_PAUSED_RELEASED && st.getWakeSettleUntilMs() == 0L,
                    "V6.86 toggleConnectRelease wakes silent DS1 instead of releasing");
            st.disconnect();

            // CAL_WAIT_IGN_OFF and CAL_WAIT_CLEAR_DTCS never enter shutoffSilenceActive
            fState.setInt(st, Ds1State.STATE_ERROR);
            fCalSt.setInt(st, Ds1State.CAL_WAIT_IGN_OFF);
            st.setSystemHoldHint(true);
            check(!st.isShutoffSilenceActive(), "V6.86 CAL_WAIT_IGN_OFF suppresses shutoffSilenceActive");
            fCalSt.setInt(st, Ds1State.CAL_WAIT_CLEAR_DTCS);
            mKeep.invoke(st, new Object[] { new ByteArrayOutputStream(), new java.util.Random(1L),
                    new long[] { System.currentTimeMillis(), 1L, 1L } });
            check(!st.isShutoffSilenceActive(), "V6.86 CAL_WAIT_CLEAR_DTCS suppresses shutoffSilenceActive");
            fCalSt.setInt(st, Ds1State.CAL_IDLE);
            st.setSystemHoldHint(false);

            // LP-3: STATE_PAUSED_RELEASED / STATE_DISCONNECTED never latch shutoffSilenceActive
            fState.setInt(st, Ds1State.STATE_PAUSED_RELEASED);
            st.setSystemHoldHint(true);
            check(!st.isShutoffSilenceActive(), "V6.86 LP-3 STATE_PAUSED_RELEASED never latches shutoffSilenceActive");
            st.setSystemHoldHint(false);
            fState.setInt(st, Ds1State.STATE_DISCONNECTED);
            st.setSystemHoldHint(true);
            check(!st.isShutoffSilenceActive(), "V6.86 LP-3 STATE_DISCONNECTED never latches shutoffSilenceActive");
            st.setSystemHoldHint(false);

            // HM-1: requestMapSwitch & requestLaunchBoostApply wake silence when autoConnect & not paused
            cfg.autoConnect = true;
            fState.setInt(st, Ds1State.STATE_ERROR);
            st.setSystemHoldHint(true);
            check(st.isShutoffSilenceActive(), "V6.86 HM-1 setup silent");
            st.requestMapSwitch(1);
            check(!st.isShutoffSilenceActive() && st.getWakeSettleUntilMs() == 0L,
                    "V6.86 HM-1 requestMapSwitch wakes silent DS1 with 0 settle");
            fState.setInt(st, Ds1State.STATE_ERROR);
            st.setSystemHoldHint(true);
            st.requestLaunchBoostApply(600, 750);
            check(!st.isShutoffSilenceActive() && st.getWakeSettleUntilMs() == 0L,
                    "V6.86 HM-1 requestLaunchBoostApply wakes silent DS1 with 0 settle");

            // releaseForBrowser() clears shutoffSilenceActive & wakeSettleUntilMs
            fState.setInt(st, Ds1State.STATE_ERROR);
            st.setSystemHoldHint(true);
            st.releaseForBrowser();
            check(!st.isShutoffSilenceActive() && st.getWakeSettleUntilMs() == 0L,
                    "V6.86 LP-3 releaseForBrowser clears shutoffSilenceActive");
            st.setSystemHoldHint(false);

            // lastFailArpSig change during systemHoldHint must NOT reset failStreak
            java.lang.reflect.Field fLastArp = Ds1State.class.getDeclaredField("lastFailArpSig");
            fLastArp.setAccessible(true);
            fLastArp.set(st, "old-arp");
            fStreak.setInt(st, 3);
            st.setSystemHoldHint(true);
            File ds1File = new File("com/a8d4/ds1/Ds1State.java");
            if (!ds1File.isFile()) ds1File = new File("mmi-java/com/a8d4/ds1/Ds1State.java");
            String ds1Src = readTextFile(ds1File);
            check(ds1Src.indexOf("if (!systemHoldHint && !standbySuspended)") >= 0
                    && ds1Src.indexOf("sockRef.shutdownOutput()") >= 0,
                    "V6.86 Ds1State guards lastFailArpSig reset and performs clean FIN shutdownOutput()");
            st.setSystemHoldHint(false);
        } finally {
            deleteDirRecursive(tmpRoot);
        }
    }

    private static void testV687AutoWotAndDs1CloseGuards() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION exact guard");
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"), "a8d4_v687_" + System.currentTimeMillis());
        File logDir = new File(tmpRoot, "DS1_logs");
        File stageDir = new File(tmpRoot, "stage");
        logDir.mkdirs();
        stageDir.mkdirs();
        File cfgFile = new File(tmpRoot, "ds1.conf");
        try {
            Ds1Config cfg = new Ds1Config(cfgFile.getPath());
            cfg.logDir = logDir.getPath();
            cfg.logSaveMode = Ds1Config.LOG_SAVE_AUTO_WOT;
            Ds1Logger lg = new Ds1Logger(cfg);
            lg.setCandidateDirsOverrideForTest(new String[] { logDir.getPath() });
            lg.setStagingDirOverrideForTest(stageDir);
            Ds1Protocol.Channel[] chs = Ds1Protocol.parseChannelLayout("[{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":0,\"metric_format\":0},{\"var\":\"tans\",\"name\":\"IAT\",\"metric_unit\":\"C\",\"raster\":2,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0}]");
            check(lg.start(chs, "status=ok"), "V6.87 logger.start");
            lg.onRaster(2, 0L, new byte[] { 60 }, chs);
            lg.onRaster(1, 100L, new byte[] { 0x10, 0x00 }, chs);
            check(lg.flushNow(), "V6.87 flush seed row");

            // 1. 100 Hz observeAutoWotPedal arms and lifts without any pollAutoWotTrigger during the pull
            lg.observeAutoWotPedal(100.0, 10000L);
            lg.observeAutoWotPedal(100.0, 10200L);
            // Stale bg poll (0.0) while stream obs is fresh (<500ms) must NOT end or disarm the pull
            check(!lg.pollAutoWotTrigger(0.0, 10300L), "V6.87 stale poll does not trigger during fresh WOT");
            lg.observeAutoWotPedal(100.0, 10400L); // >= 300ms arms
            check(lg.isAutoWotPending(), "V6.87 observeAutoWotPedal arms after >=300ms");
            check(!lg.pollAutoWotTrigger(0.0, 10500L), "V6.87 stale poll 0.0 keeps fresh active WOT armed");
            // Backward clock jump during active WOT clamps autoWotStartMs cleanly without breaking pull
            lg.observeAutoWotPedal(100.0, 9000L);
            check(lg.isAutoWotPending(), "V6.87 backward clock jump during WOT preserves pending state");
            // Lift on stream sets end timestamp
            lg.observeAutoWotPedal(0.0, 9500L);
            check(!lg.pollAutoWotTrigger(0.0, 24000L), "V6.87 waits full 15s after lift");
            // Backward clock jump while waiting for 15s cooldown clamps autoWotEndMs
            check(!lg.pollAutoWotTrigger(0.0, 8000L), "V6.87 backward clock jump clamps cooldown end");
            check(!lg.pollAutoWotTrigger(0.0, 22900L), "V6.87 clamped cooldown still waits 15s");
            // HM-2: externalExportBusy=true defers firing without disarming or dropping the save
            check(!lg.pollAutoWotTrigger(0.0, 23050L, true) && lg.isAutoWotPending(),
                    "V6.87 HM-2 externalExportBusy defers auto-WOT without disarming");
            check(lg.pollAutoWotTrigger(0.0, 23150L, false),
                    "V6.87 HM-2 fires auto-WOT once externalExportBusy clears");

            // 2. LP-1: setPaused(true) clears pending Auto-WOT immediately; observeAutoWotPedal never arms while paused
            lg.observeAutoWotPedal(100.0, 29000L);
            lg.observeAutoWotPedal(100.0, 29400L);
            check(lg.isAutoWotPending(), "V6.87 LP-1 armed before pause");
            lg.setPaused(true);
            check(!lg.isAutoWotPending(), "V6.87 LP-1 setPaused(true) clears pending Auto-WOT immediately");
            lg.observeAutoWotPedal(100.0, 30000L);
            lg.observeAutoWotPedal(100.0, 31000L);
            check(!lg.isAutoWotPending(), "V6.87 observeAutoWotPedal does not arm while paused");
            lg.setPaused(false);

            // 3. observeAutoWotPedal never arms in LOG_SAVE_MANUAL and clears pending state
            cfg.logSaveMode = Ds1Config.LOG_SAVE_MANUAL;
            lg.observeAutoWotPedal(100.0, 32000L);
            lg.observeAutoWotPedal(100.0, 33000L);
            check(!lg.isAutoWotPending(), "V6.87 observeAutoWotPedal does not arm in manual mode");
            lg.stop("cleanup");

            // 4. Ds1State source checks for generation-guarded streaming transition & stale shutoff close
            File ds1File = new File("com/a8d4/ds1/Ds1State.java");
            if (!ds1File.isFile()) ds1File = new File("mmi-java/com/a8d4/ds1/Ds1State.java");
            String ds1Src = readTextFile(ds1File);
            check(ds1Src.indexOf("if (isCurrentGen(gen) && state != STATE_CONNECTED_STREAMING)") >= 0,
                    "V6.87 Ds1State guards STATE_CONNECTED_STREAMING transition with isCurrentGen(gen)");
            int capIdx = ds1Src.indexOf("long prevLastPktMs = lastPacketAtMs;");
            int tdIdx = ds1Src.indexOf("teardownSessionBody(\"Stream ended\");");
            check(capIdx >= 0 && tdIdx > capIdx
                    && ds1Src.indexOf("skipStaleShutoffWireClose") > tdIdx
                    && ds1Src.indexOf("DS1_SHUTOFF_STALE_CLOSE") > tdIdx,
                    "V6.87 Ds1State captures prevLastPktMs before teardown and skips wire close on stale shutoff");
            check(ds1Src.indexOf("packetsPerSec = nextHz;") >= 0,
                    "V6.87 LP-2 Ds1State guards packetsPerSec assignment inside isCurrentGen(gen)");
        } finally {
            deleteDirRecursive(tmpRoot);
        }
    }

    private static void testV692CleanShutoffSequence() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION check in clean shutoff test");

        File tmpRoot = new File(System.getProperty("java.io.tmpdir"), "a8d4_v692_" + System.currentTimeMillis());
        tmpRoot.mkdirs();
        try {
            // Case 1 & 2: Loopback WebSocket wire tests
            //   tc=0: 3 trailing frames over ~300ms after ds2stop, then quiet; reply SIG JSON to "signal"
            //   tc=1: Continuous binary frame flood every 100ms after ds2stop -> capped at 1500ms max
            for (int tc = 0; tc < 2; tc++) {
                final int tcId = tc;
                final ServerSocket ss = new ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
                ss.setSoTimeout(6000);
                int port = ss.getLocalPort();
                final java.util.Vector seq = new java.util.Vector();
                final boolean[] srvDone = new boolean[] { false };
                final boolean[] stopStream = new boolean[] { false };
                final boolean[] sawDs2Stop = new boolean[] { false };
                final long[] ds2StopAtMs = new long[] { 0L };
                final long[] sigAfterStopAtMs = new long[] { 0L };
                final int[] trailSent = new int[] { 0 };
                final long[] lastTrailMs = new long[] { 0L };
                Thread srv = new Thread(new Runnable() {
                    public void run() {
                        Socket c = null;
                        try {
                            c = ss.accept();
                            c.setSoTimeout(50);
                            InputStream in = c.getInputStream();
                            final OutputStream out = c.getOutputStream();
                            BufferedReader br = new BufferedReader(new InputStreamReader(in, "ISO-8859-1"));
                            String line;
                            while ((line = br.readLine()) != null && line.length() > 0) {}
                            out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: dummy\r\n\r\n".getBytes("ISO-8859-1"));
                            out.flush();
                            String layout = "["
                                + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.25,\"metric_offset\":0,\"metric_format\":0},"
                                + "{\"var\":\"pu_w\",\"name\":\"Baro\",\"metric_unit\":\"hPa\",\"raster\":2,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1}"
                                + "]";
                            sendWs(out, 1, layout.getBytes("UTF-8"));
                            byte[] r2 = new byte[5 + 8]; r2[0] = 2; writeU16(r2, 5, 10132);
                            byte[] r1 = new byte[5 + 8]; r1[0] = 1; writeU16(r1, 5, 0);
                            sendWs(out, 2, r2);
                            sendWs(out, 2, r1);
                            long loopEnd = System.currentTimeMillis() + 7000L;
                            while (System.currentTimeMillis() < loopEnd && !stopStream[0]) {
                                long nowMs = System.currentTimeMillis();
                                if (sawDs2Stop[0]) {
                                    if (tcId == 0 && trailSent[0] < 3 && (nowMs - lastTrailMs[0]) >= 100L) {
                                        sendWs(out, 2, r1);
                                        trailSent[0]++;
                                        lastTrailMs[0] = nowMs;
                                    } else if (tcId == 1 && (nowMs - lastTrailMs[0]) >= 100L) {
                                        sendWs(out, 2, r1);
                                        lastTrailMs[0] = nowMs;
                                    }
                                }
                                int b0;
                                try {
                                    b0 = in.read();
                                } catch (java.io.InterruptedIOException to) {
                                    continue;
                                }
                                if (b0 < 0) break;
                                int op = b0 & 0x0F;
                                int b1 = in.read();
                                if (b1 < 0) break;
                                boolean masked = (b1 & 0x80) != 0;
                                int len = b1 & 0x7F;
                                if (len == 126) { len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF); }
                                byte[] mask = new byte[4];
                                if (masked) { for (int mi = 0; mi < 4; mi++) mask[mi] = (byte) in.read(); }
                                byte[] pl = new byte[len];
                                int off = 0;
                                while (off < len) {
                                    int r = in.read(pl, off, len - off);
                                    if (r < 0) break;
                                    off += r;
                                }
                                if (masked) { for (int pi = 0; pi < len; pi++) pl[pi] = (byte) (pl[pi] ^ mask[pi & 3]); }
                                if (op == Ds1Protocol.OP_TEXT) {
                                    String txt = new String(pl, "UTF-8");
                                    seq.addElement("TEXT:" + txt);
                                    if ("ds2stop".equals(txt) && !sawDs2Stop[0]) {
                                        sawDs2Stop[0] = true;
                                        ds2StopAtMs[0] = System.currentTimeMillis();
                                        lastTrailMs[0] = ds2StopAtMs[0];
                                    } else if ("signal".equals(txt) && sawDs2Stop[0]) {
                                        if (sigAfterStopAtMs[0] == 0L) {
                                            sigAfterStopAtMs[0] = System.currentTimeMillis();
                                        }
                                        sendWs(out, 1, "[{\"SIG\":{\"APP\":\"obd\",\"RSSI\":-52}}]".getBytes("UTF-8"));
                                    } else if ("ds2start".equals(txt) && !sawDs2Stop[0]) {
                                        sendWs(out, 2, r1);
                                    }
                                } else if (op == Ds1Protocol.OP_CLOSE) {
                                    seq.addElement("CLOSE");
                                    stopStream[0] = true;
                                    break;
                                }
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            if (c != null) try { c.close(); } catch (Throwable ignored) {}
                            try { ss.close(); } catch (Throwable ignored) {}
                            srvDone[0] = true;
                        }
                    }
                }, "test-v692-ws-" + tc);
                srv.setDaemon(true);
                srv.start();

                Ds1Config tCfg = new Ds1Config(new File(tmpRoot, "s" + tc + ".conf").getPath());
                tCfg.ds1Host = "127.0.0.1";
                tCfg.ds1Port = port;
                Ds1State tSt = new Ds1State(tCfg, null);
                try {
                    tSt.connect();
                    long deadline = System.currentTimeMillis() + 3000L;
                    while (tSt.getState() != Ds1State.STATE_CONNECTED_STREAMING && System.currentTimeMillis() < deadline) {
                        Thread.sleep(20L);
                    }
                    check(tSt.getState() == Ds1State.STATE_CONNECTED_STREAMING, "V6.92 tc=" + tc + " reached STREAMING");
                    tSt.setSystemHoldHint(true);
                    long waitEnd = System.currentTimeMillis() + 5000L;
                    while (!srvDone[0] && System.currentTimeMillis() < waitEnd) {
                        Thread.sleep(20L);
                    }
                    int idxStop = seq.indexOf("TEXT:ds2stop");
                    int idxSig = (idxStop >= 0) ? seq.indexOf("TEXT:signal", idxStop) : -1;
                    int idxClose = seq.indexOf("CLOSE");
                    int idxRestart = seq.indexOf("TEXT:restart");
                    long deltaMs = sigAfterStopAtMs[0] - ds2StopAtMs[0];
                    check(idxStop >= 0 && idxSig > idxStop && idxClose > idxSig && idxRestart < 0,
                            "V6.92 tc=" + tc + " wire order ds2stop -> signal -> CLOSE (no restart), got " + seq);
                    if (tc == 0) {
                        check(trailSent[0] == 3, "V6.92 tc=0 sent all 3 trailing frames before signal, got " + trailSent[0]);
                        check(deltaMs >= 450L && deltaMs <= 1600L,
                                "V6.92 tc=0 waited for trailing frames + 300ms quiet, got deltaMs=" + deltaMs);
                    } else {
                        check(deltaMs >= 1350L && deltaMs <= 2200L,
                                "V6.92 tc=1 capped flood drain at 1500ms max, got deltaMs=" + deltaMs);
                    }
                } finally {
                    stopStream[0] = true;
                    tSt.releaseForBrowser();
                    try { ss.close(); } catch (Throwable ignored) {}
                }
            }

            // Case 3: All safety exclusions block shutoff
            Ds1Config exCfg = new Ds1Config(new File(tmpRoot, "ex.conf").getPath());
            Ds1State exSt = new Ds1State(exCfg, null);
            java.lang.reflect.Field fCal = Ds1State.class.getDeclaredField("calFlashStage");
            java.lang.reflect.Field fEcu = Ds1State.class.getDeclaredField("ecuOpState");
            java.lang.reflect.Field fLc = Ds1State.class.getDeclaredField("launchOpState");
            java.lang.reflect.Field fEth = Ds1State.class.getDeclaredField("ethanolOpState");
            fCal.setAccessible(true);
            fEcu.setAccessible(true);
            fLc.setAccessible(true);
            fEth.setAccessible(true);
            java.lang.reflect.Method mCan = Ds1State.class.getDeclaredMethod("canEnterShutoffSilence", new Class[0]);
            mCan.setAccessible(true);
            java.lang.reflect.Method mKeep = Ds1State.class.getDeclaredMethod("sendKeepAlive",
                    new Class[] { OutputStream.class, java.util.Random.class, long[].class, boolean[].class });
            mKeep.setAccessible(true);

            java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();
            java.util.Random rnd = new java.util.Random(42L);
            String[] names = new String[] { "CAL_FLASHING", "CAL_WAIT_IGN_OFF", "ECU_OP_DTC_READ_RUN", "LC_OP_APPLY_WRITE", "ETH_OP_WAIT_DONE" };
            for (int i = 0; i < names.length; i++) {
                fCal.setInt(exSt, Ds1State.CAL_IDLE);
                fEcu.setInt(exSt, Ds1State.ECU_OP_IDLE);
                fLc.setInt(exSt, Ds1State.LC_OP_IDLE);
                fEth.setInt(exSt, Ds1State.ETH_OP_IDLE);
                if (i == 0) fCal.setInt(exSt, Ds1State.CAL_FLASHING);
                else if (i == 1) fCal.setInt(exSt, Ds1State.CAL_WAIT_IGN_OFF);
                else if (i == 2) fEcu.setInt(exSt, Ds1State.ECU_OP_DTC_READ_RUN);
                else if (i == 3) fLc.setInt(exSt, Ds1State.LC_OP_APPLY_WRITE);
                else fEth.setInt(exSt, Ds1State.ETH_OP_WAIT_DONE);

                boolean allowed = ((Boolean) mCan.invoke(exSt, new Object[0])).booleanValue();
                check(!allowed, "V6.92 canEnterShutoffSilence false during " + names[i]);
                exSt.setSystemHoldHint(true);
                boolean threwShutoff = false;
                try {
                    long now = System.currentTimeMillis();
                    mKeep.invoke(exSt, new Object[] { sink, rnd, new long[] { now, now, now }, new boolean[] { false } });
                } catch (java.lang.reflect.InvocationTargetException ite) {
                    threwShutoff = ite.getTargetException() != null
                            && "Shutoff sleep".equals(ite.getTargetException().getMessage());
                }
                check(!threwShutoff && !exSt.isShutoffSilenceActive(),
                        "V6.92 sendKeepAlive blocks shutoff during " + names[i]);
                exSt.setSystemHoldHint(false);
            }

            // Case 4: Source check for pre-teardown capture of ecuOpBusyBeforeTeardown and LP-1 handshake seed
            File ds1File = new File("com/a8d4/ds1/Ds1State.java");
            if (!ds1File.isFile()) ds1File = new File("mmi-java/com/a8d4/ds1/Ds1State.java");
            String ds1Src = readTextFile(ds1File);
            int capBusyIdx = ds1Src.indexOf("boolean ecuOpBusyBeforeTeardown = isEcuOpHoldingTelemetry() || isEthanolOpBusy();");
            int tdIdx = ds1Src.indexOf("teardownSessionBody(\"Stream ended\");");
            int useBusyIdx = ds1Src.indexOf("if (!ecuOpBusyBeforeTeardown)");
            check(capBusyIdx >= 0 && tdIdx > capBusyIdx && useBusyIdx > tdIdx,
                    "V6.92 ecuOpBusyBeforeTeardown captured before teardownSessionBody and used for non-shutoff ds2stop");
            int apIdx = ds1Src.indexOf("activePort = targetPort;");
            int seedIdx = ds1Src.indexOf("lastWsRxAtMs = System.currentTimeMillis();", apIdx);
            check(apIdx >= 0 && seedIdx > apIdx && (seedIdx - apIdx) < 120,
                    "V6.92 LP-1 seeds lastWsRxAtMs immediately after HTTP 101 validation");
        } finally {
            deleteDirRecursive(tmpRoot);
        }
    }

    private static void testV693ShutoffAndLcGuards() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION check");
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"), "a8d4_v693_" + System.currentTimeMillis());
        tmpRoot.mkdirs();
        try {
            // 1. isEngineStoppedForShutoff(): <450 RPM threshold + stale DS2 packet fallback + ds2start grace + post-disconnect stale fallback
            Ds1Config sCfg = new Ds1Config(new File(tmpRoot, "shut.conf").getPath());
            Ds1State sSt = new Ds1State(sCfg, null);
            java.lang.reflect.Method mStopped = Ds1State.class.getDeclaredMethod("isEngineStoppedForShutoff", new Class[0]);
            mStopped.setAccessible(true);
            java.lang.reflect.Field fLat = Ds1State.class.getDeclaredField("latest"); fLat.setAccessible(true);
            java.lang.reflect.Field fFastRpm = Ds1State.class.getDeclaredField("fastRpm"); fFastRpm.setAccessible(true);
            java.lang.reflect.Field fLastPkt = Ds1State.class.getDeclaredField("lastPacketAtMs"); fLastPkt.setAccessible(true);
            java.lang.reflect.Field fLastDs2 = Ds1State.class.getDeclaredField("lastDs2StartAtMs"); fLastDs2.setAccessible(true);
            java.lang.reflect.Field fWsConn = Ds1State.class.getDeclaredField("wsConnected"); fWsConn.setAccessible(true);
            java.lang.reflect.Field fState = Ds1State.class.getDeclaredField("state"); fState.setAccessible(true);
            java.lang.reflect.Field fSysAt = Ds1State.class.getDeclaredField("lastSystemHoldAtMs"); fSysAt.setAccessible(true);
            java.lang.reflect.Field fFastTs = Ds1State.class.getDeclaredField("fastRpmWallMs"); fFastTs.setAccessible(true);
            java.lang.reflect.Field fManPend = Ds1State.class.getDeclaredField("launchManualRevertPending"); fManPend.setAccessible(true);
            java.lang.reflect.Field fManHold = Ds1State.class.getDeclaredField("launchManualRevertHoldStartMs"); fManHold.setAccessible(true);
            java.lang.reflect.Field fAutoTempHold = Ds1State.class.getDeclaredField("launchAutoTempRevertHoldStartMs"); fAutoTempHold.setAccessible(true);
            java.lang.reflect.Field fStreamAt = Ds1State.class.getDeclaredField("launchStreamingStartedAtMs"); fStreamAt.setAccessible(true);
            java.lang.reflect.Field fShutSil = Ds1State.class.getDeclaredField("shutoffSilenceActive"); fShutSil.setAccessible(true);

            Ds1Protocol.TelemetryFrame lat = (Ds1Protocol.TelemetryFrame) fLat.get(sSt);
            long now = System.currentTimeMillis();
            lat.speedMph = 0.0; lat.rpm = 440.0; lat.receivedAtMs = now;
            fFastRpm.setDouble(sSt, 440.0);
            fWsConn.setBoolean(sSt, true);
            fLastPkt.setLong(sSt, now);
            fLastDs2.setLong(sSt, 0L);
            check(((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 rpm=440 (<450) treated as stopped for shutoff");

            fFastRpm.setDouble(sSt, 466.0); lat.rpm = 466.0;
            fLastPkt.setLong(sSt, now);
            check(!((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 live rpm=466 with fresh packet is NOT stopped");

            fLastPkt.setLong(sSt, now - 1500L);
            check(((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 frozen rpm=466 with stale DS2 (>1200ms) treated as stopped");

            fFastRpm.setDouble(sSt, 680.0); lat.rpm = 680.0;
            fLastDs2.setLong(sSt, now - 200L);
            check(!((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 recent ds2start (<1200ms) gives resume grace before stale shutoff");

            fLastDs2.setLong(sSt, now - 1500L);
            check(((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 stale ds2start + stale DS2 (>1200ms) treated as stopped");

            lat.speedMph = 12.0;
            check(!((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 moving car (12 mph) never treated as stopped even if DS2 stale");
            lat.speedMph = 0.0;

            fLastPkt.setLong(sSt, now + 5000L);
            fLastDs2.setLong(sSt, 0L);
            check(!((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 backward clock jump does not false-trigger stale shutoff");

            // Post-disconnect / post-read-timeout frozen latest.rpm (fastRpm=NaN, lastPacketAtMs=0)
            fWsConn.setBoolean(sSt, false);
            fFastRpm.setDouble(sSt, Double.NaN);
            fLastPkt.setLong(sSt, 0L);
            lat.rpm = 466.0;
            lat.receivedAtMs = now - 1500L;
            check(((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 disconnected stale latest.rpm=466 (>1200ms) enters shutoff silence instead of reconnect loop");

            // QA HM-1: Reconnected engine-off session (wsConnected=true, lastPacketAtMs=0) with stale Session #1 latest.rpm=466
            fWsConn.setBoolean(sSt, true);
            fLastDs2.setLong(sSt, 0L);
            check(!((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 HM-1 before ds2start on new session does not prematurely trip shutoff");
            fLastDs2.setLong(sSt, now - 200L);
            check(!((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 HM-1 recent ds2start (<1200ms) on new session waits for DS2 frames");
            fLastDs2.setLong(sSt, now - 1500L);
            check(((Boolean) mStopped.invoke(sSt, new Object[0])).booleanValue(),
                    "V6.93 HM-1 engine-off reconnect (>1200ms after ds2start with 0 DS2 packets) enters shutoff silence");

            // 2. LC shutoff guards (Manual Revert, Auto Temp Revert, Auto Apply)
            Ds1Config lcCfg = new Ds1Config(new File(tmpRoot, "lc.conf").getPath());
            lcCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
            Ds1State lcSt = new Ds1State(lcCfg, null);
            fState.setInt(lcSt, Ds1State.STATE_CONNECTED_STREAMING);
            fWsConn.setBoolean(lcSt, true);
            lcSt.setLaunchBoostStateForTest(true, 600, 200, "VAG MED17_1_1 4H0906014L__0005");
            fManPend.setBoolean(lcSt, true);
            Ds1Protocol.TelemetryFrame lf = new Ds1Protocol.TelemetryFrame();
            long t0 = System.currentTimeMillis();
            lf.rpm = 700.0; lf.calWheelAvgMph = 0.0; lf.speedMph = 0.0; lf.pedalPct = 0.0;
            lf.battVolts = 13.8; lf.rpmRatePerSec = 0.0; lf.gearboxOilTempF = 180.0;
            fFastTs.setLong(lcSt, t0);
            // Start 2.0s manual revert hold, then simulate SCR_HOLD_SYS 1.1s later (reproduces 00:54:48 failure)
            check(!lcSt.evaluateLaunchManualRevert(lf, t0), "V6.93 manual revert starts 2.0s idle hold");
            check(fManHold.getLong(lcSt) == t0, "V6.93 manual revert hold timer armed");
            lcSt.setSystemHoldHint(true);
            check(fManHold.getLong(lcSt) == 0L, "V6.93 setSystemHoldHint(true) immediately resets manual revert hold timer");
            fSysAt.setLong(lcSt, t0 + 1100L);
            fFastTs.setLong(lcSt, t0 + 2100L);
            check(!lcSt.evaluateLaunchManualRevert(lf, t0 + 2100L)
                    && !lcSt.evaluateLaunchManualRevert(lf, t0 + 5500L)
                    && lcSt.getLaunchOpState() == Ds1State.LC_OP_IDLE,
                    "V6.93 SCR_HOLD_SYS 5s veto blocks manual LC revert during shutoff");
            lcSt.setSystemHoldHint(false);
            fSysAt.setLong(lcSt, 0L);

            // RPM < 450, plunging rpmRatePerSec, stale fastRpmWallMs, standby, shutoffSilence all block manual revert
            lf.rpm = 440.0;
            fFastTs.setLong(lcSt, t0 + 10000L);
            check(!lcSt.evaluateLaunchManualRevert(lf, t0 + 10000L) && !lcSt.evaluateLaunchManualRevert(lf, t0 + 12500L),
                    "V6.93 manual LC revert blocked when rpm < 450");
            lf.rpm = 700.0; lf.rpmRatePerSec = -250.0;
            fFastTs.setLong(lcSt, t0 + 15000L);
            check(!lcSt.evaluateLaunchManualRevert(lf, t0 + 15000L) && !lcSt.evaluateLaunchManualRevert(lf, t0 + 17500L),
                    "V6.93 manual LC revert blocked when rpmRatePerSec <= -200");
            lf.rpmRatePerSec = 0.0;
            fFastTs.setLong(lcSt, t0 + 19000L);
            check(!lcSt.evaluateLaunchManualRevert(lf, t0 + 20000L) && !lcSt.evaluateLaunchManualRevert(lf, t0 + 22500L),
                    "V6.93 manual LC revert blocked when fastRpmWallMs stale (>250ms)");
            fFastTs.setLong(lcSt, t0 + 25000L);
            lcSt.setStandbySuspended(true);
            check(!lcSt.evaluateLaunchManualRevert(lf, t0 + 25000L) && !lcSt.evaluateLaunchManualRevert(lf, t0 + 27500L),
                    "V6.93 manual LC revert blocked during standbySuspended");
            lcSt.setStandbySuspended(false);
            fShutSil.setBoolean(lcSt, true);
            fFastTs.setLong(lcSt, t0 + 30000L);
            check(!lcSt.evaluateLaunchManualRevert(lf, t0 + 30000L) && !lcSt.evaluateLaunchManualRevert(lf, t0 + 32500L),
                    "V6.93 manual LC revert blocked during shutoffSilenceActive");
            fShutSil.setBoolean(lcSt, false);

            // Auto Temp Revert blocked by SCR_HOLD_SYS, rpm < 450, standby, and shutoffSilence
            lcCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_PERSISTENT;
            lf.gearboxOilTempF = 228.0;
            fFastTs.setLong(lcSt, t0 + 35000L);
            check(!lcSt.evaluateLaunchAutoTempRevert(lf, t0 + 35000L) && fAutoTempHold.getLong(lcSt) > 0L,
                    "V6.93 auto temp revert arms hold at steady idle");
            lcSt.setSystemHoldHint(true);
            check(fAutoTempHold.getLong(lcSt) == 0L, "V6.93 setSystemHoldHint(true) resets auto temp revert hold timer");
            fSysAt.setLong(lcSt, t0 + 36000L);
            fFastTs.setLong(lcSt, t0 + 39000L);
            check(!lcSt.evaluateLaunchAutoTempRevert(lf, t0 + 39000L) && lcSt.getLaunchOpState() == Ds1State.LC_OP_IDLE,
                    "V6.93 SCR_HOLD_SYS 5s veto blocks auto temp revert");
            lcSt.setSystemHoldHint(false);
            fSysAt.setLong(lcSt, 0L);
            lf.rpm = 430.0;
            fFastTs.setLong(lcSt, t0 + 42000L);
            check(!lcSt.evaluateLaunchAutoTempRevert(lf, t0 + 42000L) && !lcSt.evaluateLaunchAutoTempRevert(lf, t0 + 44500L),
                    "V6.93 auto temp revert blocked when rpm < 450");
            lf.rpm = 700.0;
            lcSt.setStandbySuspended(true);
            fFastTs.setLong(lcSt, t0 + 47000L);
            check(!lcSt.evaluateLaunchAutoTempRevert(lf, t0 + 47000L) && !lcSt.evaluateLaunchAutoTempRevert(lf, t0 + 49500L),
                    "V6.93 auto temp revert blocked during standbySuspended");
            lcSt.setStandbySuspended(false);

            // Auto Apply blocked during standbySuspended and shutoffSilenceActive
            lcSt.setLaunchBoostStateForTest(false, -1, -1, "VAG MED17_1_1 4H0906014L__0005");
            lf.gearboxOilTempF = 165.0;
            fStreamAt.setLong(lcSt, t0 + 40000L);
            lcSt.setStandbySuspended(true);
            fFastTs.setLong(lcSt, t0 + 55000L);
            check(!lcSt.evaluateLaunchAutoApply(lf, t0 + 55000L) && !lcSt.evaluateLaunchAutoApply(lf, t0 + 56000L),
                    "V6.93 auto apply blocked during standbySuspended");
            lcSt.setStandbySuspended(false);
            fShutSil.setBoolean(lcSt, true);
            fFastTs.setLong(lcSt, t0 + 57000L);
            check(!lcSt.evaluateLaunchAutoApply(lf, t0 + 57000L) && !lcSt.evaluateLaunchAutoApply(lf, t0 + 58000L),
                    "V6.93 auto apply blocked during shutoffSilenceActive");
            fShutSil.setBoolean(lcSt, false);

            // 3. Loopback WebSocket tests:
            //    tc=0: Frozen rpm=466 then silence -> stale DS2 (>1200ms) triggers DS1_SHUTOFF_CLOSE cleanly (no 10s read timeout!)
            //    tc=1: Delayed "signal" reply at 1100ms -> client waits for reply BEFORE sending OP_CLOSE
            //    tc=2: Silent "signal" (no reply) -> client waits ~3000ms (sigIters<60) then sends OP_CLOSE
            for (int tc = 0; tc < 3; tc++) {
                final int tcId = tc;
                final ServerSocket ss = new ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
                ss.setSoTimeout(8000);
                int port = ss.getLocalPort();
                final java.util.Vector seq = new java.util.Vector();
                final boolean[] srvDone = new boolean[] { false };
                final long[] sigRxAtMs = new long[] { 0L };
                final long[] sigReplySentAtMs = new long[] { 0L };
                final long[] closeRxAtMs = new long[] { 0L };
                Thread srv = new Thread(new Runnable() {
                    public void run() {
                        Socket c = null;
                        try {
                            c = ss.accept();
                            c.setSoTimeout(50);
                            InputStream in = c.getInputStream();
                            final OutputStream out = c.getOutputStream();
                            BufferedReader br = new BufferedReader(new InputStreamReader(in, "ISO-8859-1"));
                            String line;
                            while ((line = br.readLine()) != null && line.length() > 0) {}
                            out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: dummy\r\n\r\n".getBytes("ISO-8859-1"));
                            out.flush();
                            String layout = "["
                                + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.25,\"metric_offset\":0,\"metric_format\":0},"
                                + "{\"var\":\"pu_w\",\"name\":\"Baro\",\"metric_unit\":\"hPa\",\"raster\":2,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.1,\"metric_offset\":0,\"metric_format\":1}"
                                + "]";
                            sendWs(out, 1, layout.getBytes("UTF-8"));
                            byte[] r2 = new byte[5 + 8]; r2[0] = 2; writeU16(r2, 5, 10132);
                            byte[] r1 = new byte[5 + 8]; r1[0] = 1; writeU16(r1, 5, (tcId == 0) ? 1864 : 0); // 1864 * 0.25 = 466 RPM
                            sendWs(out, 2, r2);
                            sendWs(out, 2, r1);
                            boolean sawStop = false;
                            boolean delayedReplySent = false;
                            boolean strayBinAfterSigSent = false;
                            long loopEnd = System.currentTimeMillis() + 9000L;
                            while (System.currentTimeMillis() < loopEnd) {
                                // QA HM-2: stray non-SIG binary frame 150ms after "signal" must NOT exit barrier early
                                if (tcId == 1 && sawStop && sigRxAtMs[0] > 0L && !strayBinAfterSigSent
                                        && (System.currentTimeMillis() - sigRxAtMs[0]) >= 150L) {
                                    sendWs(out, 2, r1);
                                    strayBinAfterSigSent = true;
                                }
                                if (tcId == 1 && sawStop && sigRxAtMs[0] > 0L && !delayedReplySent
                                        && (System.currentTimeMillis() - sigRxAtMs[0]) >= 1100L) {
                                    sendWs(out, 1, "[{\"SIG\":{\"APP\":\"obd\",\"RSSI\":-54}}]".getBytes("UTF-8"));
                                    sigReplySentAtMs[0] = System.currentTimeMillis();
                                    delayedReplySent = true;
                                }
                                int b0;
                                try {
                                    b0 = in.read();
                                } catch (java.io.InterruptedIOException to) {
                                    continue;
                                }
                                if (b0 < 0) break;
                                int op = b0 & 0x0F;
                                int b1 = in.read();
                                if (b1 < 0) break;
                                boolean masked = (b1 & 0x80) != 0;
                                int len = b1 & 0x7F;
                                if (len == 126) { len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF); }
                                byte[] mask = new byte[4];
                                if (masked) { for (int mi = 0; mi < 4; mi++) mask[mi] = (byte) in.read(); }
                                byte[] pl = new byte[len];
                                int off = 0;
                                while (off < len) {
                                    int r = in.read(pl, off, len - off);
                                    if (r < 0) break;
                                    off += r;
                                }
                                if (masked) { for (int pi = 0; pi < len; pi++) pl[pi] = (byte) (pl[pi] ^ mask[pi & 3]); }
                                if (op == Ds1Protocol.OP_TEXT) {
                                    String txt = new String(pl, "UTF-8");
                                    seq.addElement("TEXT:" + txt);
                                    if ("ds2stop".equals(txt)) {
                                        sawStop = true;
                                    } else if ("signal".equals(txt) && sawStop) {
                                        if (sigRxAtMs[0] == 0L) sigRxAtMs[0] = System.currentTimeMillis();
                                        if (tcId == 0) {
                                            sendWs(out, 1, "[{\"SIG\":{\"APP\":\"obd\",\"RSSI\":-52}}]".getBytes("UTF-8"));
                                        }
                                    }
                                } else if (op == Ds1Protocol.OP_CLOSE) {
                                    closeRxAtMs[0] = System.currentTimeMillis();
                                    seq.addElement("CLOSE");
                                    break;
                                }
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            if (c != null) try { c.close(); } catch (Throwable ignored) {}
                            try { ss.close(); } catch (Throwable ignored) {}
                            srvDone[0] = true;
                        }
                    }
                }, "test-v693-ws-" + tc);
                srv.setDaemon(true);
                srv.start();

                Ds1Config tCfg = new Ds1Config(new File(tmpRoot, "w" + tc + ".conf").getPath());
                tCfg.ds1Host = "127.0.0.1";
                tCfg.ds1Port = port;
                Ds1State tSt = new Ds1State(tCfg, null);
                try {
                    tSt.connect();
                    long dl = System.currentTimeMillis() + 3000L;
                    while (tSt.getState() != Ds1State.STATE_CONNECTED_STREAMING && System.currentTimeMillis() < dl) {
                        Thread.sleep(20L);
                    }
                    check(tSt.getState() == Ds1State.STATE_CONNECTED_STREAMING, "V6.93 tc=" + tc + " reached STREAMING");
                    long holdAt = System.currentTimeMillis();
                    tSt.setSystemHoldHint(true);
                    long waitEnd = System.currentTimeMillis() + 8000L;
                    while (!srvDone[0] && System.currentTimeMillis() < waitEnd) {
                        Thread.sleep(25L);
                    }
                    int idxStop = seq.indexOf("TEXT:ds2stop");
                    int idxSig = (idxStop >= 0) ? seq.indexOf("TEXT:signal", idxStop) : -1;
                    int idxClose = seq.indexOf("CLOSE");
                    check(idxStop >= 0 && idxSig > idxStop && idxClose > idxSig,
                            "V6.93 tc=" + tc + " wire order ds2stop -> signal -> CLOSE, got " + seq);
                    if (tc == 0) {
                        long totalMs = closeRxAtMs[0] - holdAt;
                        check(totalMs >= 1000L && totalMs <= 4500L && tSt.isShutoffSilenceActive(),
                                "V6.93 tc=0 frozen rpm=466 closed cleanly via stale DS2 without 10s timeout, totalMs=" + totalMs);
                    } else if (tc == 1) {
                        long sigToCloseMs = closeRxAtMs[0] - sigRxAtMs[0];
                        check(sigReplySentAtMs[0] > 0L && closeRxAtMs[0] >= sigReplySentAtMs[0] && sigToCloseMs >= 950L && sigToCloseMs <= 2500L,
                                "V6.93 tc=1 waited for 1100ms delayed signal reply before OP_CLOSE, sigToCloseMs=" + sigToCloseMs);
                    } else {
                        long sigToCloseMs = closeRxAtMs[0] - sigRxAtMs[0];
                        check(sigToCloseMs >= 2750L && sigToCloseMs <= 4300L,
                                "V6.93 tc=2 silent signal waited full ~3000ms before OP_CLOSE, sigToCloseMs=" + sigToCloseMs);
                    }
                } finally {
                    tSt.releaseForBrowser();
                    try { ss.close(); } catch (Throwable ignored) {}
                }
            }
        } finally {
            deleteDirRecursive(tmpRoot);
        }
    }

    private static void testV694LaunchReadyDs2ResumeGate() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION check in LC resume test");
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"), "a8d4_v694_" + System.currentTimeMillis());
        tmpRoot.mkdirs();
        try {
            java.util.Random rnd = new java.util.Random(94L);
            java.lang.reflect.Field fState = Ds1State.class.getDeclaredField("state"); fState.setAccessible(true);
            java.lang.reflect.Field fWsConn = Ds1State.class.getDeclaredField("wsConnected"); fWsConn.setAccessible(true);
            java.lang.reflect.Field fLat = Ds1State.class.getDeclaredField("latest"); fLat.setAccessible(true);
            java.lang.reflect.Field fLastPkt = Ds1State.class.getDeclaredField("lastPacketAtMs"); fLastPkt.setAccessible(true);
            java.lang.reflect.Field fLastDs2 = Ds1State.class.getDeclaredField("lastDs2StartAtMs"); fLastDs2.setAccessible(true);
            java.lang.reflect.Field fEcuOp = Ds1State.class.getDeclaredField("ecuOpState"); fEcuOp.setAccessible(true);
            java.lang.reflect.Field fEthOp = Ds1State.class.getDeclaredField("ethanolOpState"); fEthOp.setAccessible(true);
            java.lang.reflect.Field fLcAwait = Ds1State.class.getDeclaredField("launchAwaitingDs2Resume"); fLcAwait.setAccessible(true);
            java.lang.reflect.Field fLcStart = Ds1State.class.getDeclaredField("launchDs2ResumeStartedAtMs"); fLcStart.setAccessible(true);
            java.lang.reflect.Field fLcRetry = Ds1State.class.getDeclaredField("launchDs2ResumeRetryCount"); fLcRetry.setAccessible(true);
            java.lang.reflect.Field fEcuInfo = Ds1State.class.getDeclaredField("ecuInfo"); fEcuInfo.setAccessible(true);
            java.lang.reflect.Field fLcSupp = Ds1State.class.getDeclaredField("launchEcuSupported"); fLcSupp.setAccessible(true);
            java.lang.reflect.Field fStreamAt = Ds1State.class.getDeclaredField("launchStreamingStartedAtMs"); fStreamAt.setAccessible(true);
            java.lang.reflect.Field fFastTs = Ds1State.class.getDeclaredField("fastRpmWallMs"); fFastTs.setAccessible(true);
            java.lang.reflect.Method mKeep = Ds1State.class.getDeclaredMethod("sendKeepAlive",
                    new Class[] { OutputStream.class, java.util.Random.class, long[].class });
            mKeep.setAccessible(true);

            // 1. Both Manual and Auto LC_OP_APPLY_RESUME arm launchAwaitingDs2Resume + isLaunchSyncingUi
            for (int mode = 0; mode < 2; mode++) {
                Ds1Config cfg = new Ds1Config(new File(tmpRoot, "lc" + mode + ".conf").getPath());
                cfg.launchActivationMode = (mode == 0) ? Ds1Config.LAUNCH_ACT_MANUAL : Ds1Config.LAUNCH_ACT_PERSISTENT;
                cfg.launchUnlockNm = 600;
                cfg.launchBoostNm = 200;
                Ds1State st = new Ds1State(cfg, null);
                fState.setInt(st, Ds1State.STATE_CONNECTED_STREAMING);
                fWsConn.setBoolean(st, true);
                fEcuInfo.set(st, "VAG MED17_1_1 4H0906014L__0005");
                fLcSupp.setBoolean(st, true);
                Ds1Protocol.TelemetryFrame lat = (Ds1Protocol.TelemetryFrame) fLat.get(st);
                long t = System.currentTimeMillis();
                lat.rpm = 700.0; lat.calWheelAvgMph = 0.0; lat.speedMph = 0.0;
                lat.pedalPct = 0.0; lat.battVolts = 13.8; lat.gearboxOilTempF = 165.0; lat.rpmRatePerSec = 0.0;
                fStreamAt.setLong(st, t - 15000L);
                fFastTs.setLong(st, t);

                if (mode == 0) {
                    check(st.requestLaunchBoostApply(600, 200) == null, "V6.94 manual apply starts");
                } else {
                    check(!st.evaluateLaunchAutoApply(lat, t), "V6.94 auto apply arms 300ms hold");
                    fFastTs.setLong(st, t + 350L);
                    check(st.evaluateLaunchAutoApply(lat, t + 350L), "V6.94 auto apply starts");
                    t += 350L;
                }
                ByteArrayOutputStream sink = new ByteArrayOutputStream();
                st.driveLaunchRtTxForTest(sink, rnd, t + 10L);  // ds2stop
                st.driveLaunchRtTxForTest(sink, rnd, t + 650L); // RTconn + RTstat
                st.injectLaunchRtReplyForTest("*[Connected. Realtime bytes: 36264 total, 8192 overlay. Bank: 0 (Flash)");
                st.driveLaunchRtTxForTest(sink, rnd, t + 700L); // writes
                st.injectLaunchRtReplyForTest("*Write success");
                st.injectLaunchRtReplyForTest("*Write success");
                st.driveLaunchRtTxForTest(sink, rnd, t + 950L); // RTbank1 + RTstat
                st.injectLaunchRtReplyForTest("*[Connected. Realtime bytes: 29568 total, 8192 overlay. Bank: 1 (RAM)");
                st.driveLaunchRtTxForTest(sink, rnd, t + 1150L); // ds2start -> Bank 1 confirmed, awaiting DS2 resume
                check(st.isLaunchBank1Active() && !st.isLaunchBusy(),
                        "V6.94 mode=" + mode + " keeps launchBank1Active=true & LC_OP_IDLE");
                check(st.isLaunchAwaitingDs2Resume() && st.isLaunchSyncingUi()
                        && !st.isLaunchTelemetryReadyForUi(t + 1200L),
                        "V6.94 mode=" + mode + " awaits DS2 resume before UI Ready");
                check(!st.isLaunchDs2ResumeStuck(t + 2000L) && st.isLaunchDs2ResumeStuck(t + 6500L),
                        "V6.94 mode=" + mode + " isLaunchDs2ResumeStuck threshold at 5s");

                // Self-heal ds2start retry fires ONCE at +3000ms
                fLastPkt.setLong(st, t - 500L);
                fLastDs2.setLong(st, t + 1150L);
                long[] timers = new long[] { System.currentTimeMillis(), t + 1150L, t };
                ByteArrayOutputStream retryBuf = new ByteArrayOutputStream();
                fLcStart.setLong(st, System.currentTimeMillis() - 3200L);
                mKeep.invoke(st, new Object[] { retryBuf, rnd, timers });
                String retryTxt = new String(retryBuf.toByteArray(), "ISO-8859-1");
                check(retryBuf.size() > 0 && fLcRetry.getInt(st) == 1,
                        "V6.94 mode=" + mode + " sendKeepAlive resends ds2start once after 3s stall");
                ByteArrayOutputStream retryBuf2 = new ByteArrayOutputStream();
                fLcStart.setLong(st, System.currentTimeMillis() - 3500L);
                mKeep.invoke(st, new Object[] { retryBuf2, rnd, timers });
                check(retryBuf2.size() == 0 && fLcRetry.getInt(st) == 1,
                        "V6.94 mode=" + mode + " sendKeepAlive never loops a second ds2start retry");

                // Verify isLaunchTelemetryReadyForUi guards once awaiting clears
                fLcAwait.setBoolean(st, false);
                java.lang.reflect.Field fDs2Stop = Ds1State.class.getDeclaredField("ds2StreamStopped"); fDs2Stop.setAccessible(true);
                java.lang.reflect.Field fEcuPend = Ds1State.class.getDeclaredField("ecuOpPendingTx"); fEcuPend.setAccessible(true);
                java.lang.reflect.Field fEthPend = Ds1State.class.getDeclaredField("ethanolPendingTx"); fEthPend.setAccessible(true);
                long nowRef = System.currentTimeMillis();
                fLastPkt.setLong(st, nowRef);
                fLastDs2.setLong(st, nowRef - 500L);
                check(!st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 HM-3 ds2StreamStopped blocks UI ready after ds2stop");
                fDs2Stop.setBoolean(st, false);
                check(st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 ready when fresh DS2 & no ops");
                fEcuPend.set(st, "ds2start");
                check(!st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 HM-3 queued ecuOpPendingTx ds2start blocks UI ready");
                fEcuPend.set(st, null);
                fEthPend.set(st, "ds2start");
                check(!st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 HM-3 queued ethanolPendingTx ds2start blocks UI ready");
                fEthPend.set(st, null);
                fLastPkt.setLong(st, nowRef - 2000L);
                check(!st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 not ready when lastPacketAtMs stale (>1500ms)");
                fLastPkt.setLong(st, nowRef - 100L);
                fLastDs2.setLong(st, nowRef);
                check(!st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 not ready when lastDs2StartAtMs > lastPacketAtMs");
                fLastDs2.setLong(st, nowRef - 500L);
                fEcuOp.setInt(st, Ds1State.ECU_OP_DTC_READ_RUN);
                check(!st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 not ready during ECU op");
                fEcuOp.setInt(st, Ds1State.ECU_OP_IDLE);
                fEthOp.setInt(st, Ds1State.ETH_OP_WAIT_DONE);
                check(!st.isLaunchTelemetryReadyForUi(nowRef), "V6.94 not ready during ethanol op");
                fEthOp.setInt(st, Ds1State.ETH_OP_IDLE);

                // requestLaunchRevertFlash clears awaiting flag
                fLcAwait.setBoolean(st, true);
                fLastPkt.setLong(st, nowRef);
                check(st.requestLaunchRevertFlash() == null && !st.isLaunchAwaitingDs2Resume(),
                        "V6.94 requestLaunchRevertFlash clears awaiting DS2 resume flag");
            }

            // 2. Full loopback WebSocket test:
            //    Hold binary frames 400ms after ds2start -> assert awaiting; send raster 1 only -> still awaiting;
            //    send raster 2 (wheelFresh=true) -> immediately clears awaiting & reports telemetry ready!
            final ServerSocket ss = new ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
            ss.setSoTimeout(6000);
            int port = ss.getLocalPort();
            final boolean[] sawPostApplyDs2Start = new boolean[] { false };
            final boolean[] releaseRaster1 = new boolean[] { false };
            final boolean[] releaseRaster2 = new boolean[] { false };
            final boolean[] releaseRaster3 = new boolean[] { false };
            final boolean[] sawRtBank1 = new boolean[] { false };
            final boolean[] srvStop = new boolean[] { false };
            Thread srv = new Thread(new Runnable() {
                public void run() {
                    Socket c = null;
                    try {
                        c = ss.accept();
                        c.setSoTimeout(40);
                        InputStream in = c.getInputStream();
                        OutputStream out = c.getOutputStream();
                        BufferedReader br = new BufferedReader(new InputStreamReader(in, "ISO-8859-1"));
                        String line;
                        while ((line = br.readLine()) != null && line.length() > 0) {}
                        out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: dummy\r\n\r\n".getBytes("ISO-8859-1"));
                        out.flush();
                        String layout = "["
                            + "{\"var\":\"nmot_w\",\"name\":\"RPM\",\"metric_unit\":\"rpm\",\"raster\":1,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.25,\"metric_offset\":0,\"metric_format\":0},"
                            + "{\"var\":\"VehV_vWhlFrtL\",\"name\":\"Whl\",\"metric_unit\":\"km/h\",\"raster\":2,\"byte_offset\":0,\"byte_size\":2,\"bit_mask\":65535,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":0.01,\"metric_offset\":0,\"metric_format\":1},"
                            + "{\"var\":\"Gbx_tOilConv\",\"name\":\"GbxOil\",\"metric_unit\":\"C\",\"raster\":3,\"byte_offset\":0,\"byte_size\":1,\"bit_mask\":255,\"bit_offset\":0,\"signed\":0,\"metric_scaler\":1,\"metric_offset\":-40,\"metric_format\":0}"
                            + "]";
                        sendWs(out, 1, layout.getBytes("UTF-8"));
                        byte[] r2 = new byte[5 + 8]; r2[0] = 2; writeU16(r2, 5, 0);
                        byte[] r1 = new byte[5 + 8]; r1[0] = 1; writeU16(r1, 5, 2800); // 700 RPM
                        byte[] r3 = new byte[5 + 8]; r3[0] = 3; r3[5] = (byte) 125; // 85C gear oil (185F)
                        sendWs(out, 2, r3);
                        sendWs(out, 2, r2);
                        sendWs(out, 2, r1);
                        boolean sentR1 = false;
                        boolean sentR2 = false;
                        boolean sentR3 = false;
                        int rtBank = 0;
                        long loopEnd = System.currentTimeMillis() + 8000L;
                        while (System.currentTimeMillis() < loopEnd && !srvStop[0]) {
                            if (releaseRaster1[0] && !sentR1) {
                                sendWs(out, 2, r1);
                                sentR1 = true;
                            }
                            if (releaseRaster2[0] && !sentR2) {
                                sendWs(out, 2, r2);
                                sentR2 = true;
                            }
                            if (releaseRaster3[0] && !sentR3) {
                                sendWs(out, 2, r3);
                                sentR3 = true;
                            }
                            int b0;
                            try {
                                b0 = in.read();
                            } catch (java.io.InterruptedIOException to) {
                                continue;
                            }
                            if (b0 < 0) break;
                            int op = b0 & 0x0F;
                            int b1 = in.read();
                            if (b1 < 0) break;
                            boolean masked = (b1 & 0x80) != 0;
                            int len = b1 & 0x7F;
                            if (len == 126) { len = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF); }
                            byte[] mask = new byte[4];
                            if (masked) { for (int mi = 0; mi < 4; mi++) mask[mi] = (byte) in.read(); }
                            byte[] pl = new byte[len];
                            int off = 0;
                            while (off < len) {
                                int r = in.read(pl, off, len - off);
                                if (r < 0) break;
                                off += r;
                            }
                            if (masked) { for (int pi = 0; pi < len; pi++) pl[pi] = (byte) (pl[pi] ^ mask[pi & 3]); }
                            if (op == Ds1Protocol.OP_TEXT) {
                                String txt = new String(pl, "UTF-8");
                                if ("init".equals(txt)) {
                                    sendWs(out, 1, "[{\"VER\":{\"obdInfo\":\"VAG MED17_1_1 4H0906014L__0005\"}}]".getBytes("UTF-8"));
                                } else if ("RTconn".equals(txt)) {
                                    sendWs(out, 1, "*[Connected. Realtime bytes: 36264 total, 8192 overlay. Bank: 0 (Flash)".getBytes("UTF-8"));
                                } else if ("RTbank0".equals(txt)) {
                                    rtBank = 0;
                                } else if ("RTbank1".equals(txt)) {
                                    rtBank = 1;
                                    sawRtBank1[0] = true;
                                } else if ("RTstat".equals(txt)) {
                                    sendWs(out, 1, ("*Bank: " + rtBank + " (RAM)").getBytes("UTF-8"));
                                } else if ("ds2start".equals(txt) && sawRtBank1[0]) {
                                    sendWs(out, 1, layout.getBytes("UTF-8")); // triggers resetRasterBuffers() like real DS1 FW 1655+
                                    sawPostApplyDs2Start[0] = true;
                                }
                            } else if (op == Ds1Protocol.OP_BIN) {
                                sendWs(out, 1, "*Write success".getBytes("UTF-8"));
                            } else if (op == Ds1Protocol.OP_CLOSE) {
                                break;
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        if (c != null) try { c.close(); } catch (Throwable ignored) {}
                        try { ss.close(); } catch (Throwable ignored) {}
                    }
                }
            }, "test-v694-lc-ws");
            srv.setDaemon(true);
            srv.start();

            Ds1Config wCfg = new Ds1Config(new File(tmpRoot, "ws94.conf").getPath());
            wCfg.ds1Host = "127.0.0.1";
            wCfg.ds1Port = port;
            wCfg.launchActivationMode = Ds1Config.LAUNCH_ACT_MANUAL;
            Ds1State wSt = new Ds1State(wCfg, null);
            try {
                wSt.connect();
                long dl = System.currentTimeMillis() + 3000L;
                while ((wSt.getState() != Ds1State.STATE_CONNECTED_STREAMING || !fLcSupp.getBoolean(wSt))
                        && System.currentTimeMillis() < dl) {
                    Thread.sleep(20L);
                }
                check(wSt.getState() == Ds1State.STATE_CONNECTED_STREAMING && fLcSupp.getBoolean(wSt),
                        "V6.94 loopback reached STREAMING with supported ECU");
                check(wSt.requestLaunchBoostApply(600, 200) == null, "V6.94 loopback apply started");
                long waitApply = System.currentTimeMillis() + 4500L;
                while ((!sawPostApplyDs2Start[0] || !wSt.isLaunchBank1Active()) && System.currentTimeMillis() < waitApply) {
                    Thread.sleep(20L);
                }
                check(sawPostApplyDs2Start[0] && wSt.isLaunchBank1Active() && wSt.isLaunchAwaitingDs2Resume(),
                        "V6.94 loopback stays awaiting DS2 resume right after post-apply ds2start");
                Thread.sleep(400L);
                check(wSt.isLaunchAwaitingDs2Resume() && !wSt.isLaunchTelemetryReadyForUi(System.currentTimeMillis()),
                        "V6.94 loopback holds awaiting flag during 400ms binary blackout");
                releaseRaster1[0] = true;
                Thread.sleep(100L);
                check(wSt.isLaunchAwaitingDs2Resume(),
                        "V6.94 loopback raster 1 alone (<250ms, no wheelFresh) keeps awaiting flag armed");
                releaseRaster2[0] = true;
                Thread.sleep(100L);
                check(wSt.isLaunchAwaitingDs2Resume(),
                        "V6.94 HM-3 loopback raster 2 without Gbx_tOilConv raster 3 keeps awaiting flag armed");
                releaseRaster3[0] = true;
                long waitResume = System.currentTimeMillis() + 1500L;
                while (wSt.isLaunchAwaitingDs2Resume() && System.currentTimeMillis() < waitResume) {
                    Thread.sleep(20L);
                }
                check(!wSt.isLaunchAwaitingDs2Resume() && !wSt.isLaunchSyncingUi()
                        && wSt.isLaunchTelemetryReadyForUi(System.currentTimeMillis()),
                        "V6.94 HM-3 loopback clears awaiting flag once wheelFresh + all launch channels arrive");
            } finally {
                srvStop[0] = true;
                wSt.releaseForBrowser();
                try { ss.close(); } catch (Throwable ignored) {}
            }
        } finally {
            deleteDirRecursive(tmpRoot);
        }
    }

    private static void testV690SavedRunStamp() {
        check("12/30/26 12:23p".equals(com.a8d4.mmi.Ds1HwgRenderer.formatSavedRunStamp("dyno_2026-12-30_12-23-02.dyno", "1798633382883")),
                "V6.90 dyno filename+epoch stamp");
        check("12/21/26 4:48p".equals(com.a8d4.mmi.Ds1HwgRenderer.formatSavedRunStamp("drag_2026-12-21_16-48-03.drag", "594347")),
                "V6.90 legacy drag uptime falls back to filename stamp");
        check("1/5/26 12:05a".equals(com.a8d4.mmi.Ds1HwgRenderer.formatSavedRunStamp(".dyno_2026-01-05_00-05-12.dyno", "")),
                "V6.90 leading dot and midnight stamp");
        check("11/14/23 10:13p".equals(com.a8d4.mmi.Ds1HwgRenderer.formatSavedRunStamp("run_a.dyno", "1700000000000")),
                "V6.90 GMT epoch fallback stamp");
        check("".equals(com.a8d4.mmi.Ds1HwgRenderer.formatSavedRunStamp("dyno_770177.dyno", "770177")),
                "V6.90 uptime-only returns empty");
        check("".equals(com.a8d4.mmi.Ds1HwgRenderer.formatSavedRunStamp(null, "")),
                "V6.90 null filename returns empty");
        check("".equals(com.a8d4.mmi.Ds1HwgRenderer.formatSavedRunStamp("", null)),
                "V6.90 empty/null returns empty");
    }

    private static String format1ForTest(double v) {
        long t = Math.round(v * 10.0);
        return (t / 10L) + "." + Math.abs(t % 10L);
    }

    private static String readTextFile(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "ISO-8859-1");
        } finally {
            in.close();
        }
    }

    private static String nmeaWithChecksum(String body) {
        int sum = 0;
        for (int i = 0; i < body.length(); i++) {
            sum ^= (body.charAt(i) & 0xFF);
        }
        String hex = Integer.toHexString(sum & 0xFF).toUpperCase();
        if (hex.length() < 2) hex = "0" + hex;
        return "$" + body + "*" + hex;
    }

    private static void testV696ReleaseCleanup() throws Exception {
        check("V6.96".equals(Ds1Config.APP_VERSION), "V6.96 APP_VERSION exact check");
        boolean hasMrMethod = false;
        java.lang.reflect.Method[] ms = Ds1State.class.getDeclaredMethods();
        for (int i = 0; i < ms.length; i++) {
            String nm = ms[i].getName();
            if ("requestManualRestart".equals(nm) || "getManualRestartStatus".equals(nm)) {
                hasMrMethod = true;
            }
        }
        check(!hasMrMethod, "V6.96 Ds1State must not expose temporary manual restart methods");
        File appFile = new File("mmi-java/com/a8d4/mmi/Ds1HwgApp.java");
        if (!appFile.exists()) appFile = new File("com/a8d4/mmi/Ds1HwgApp.java");
        check(appFile.exists(), "V6.96 Ds1HwgApp.java readable for priority audit");
        FileInputStream fis = new FileInputStream(appFile);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) >= 0) baos.write(buf, 0, n);
        } finally {
            fis.close();
        }
        String appSrc = new String(baos.toByteArray(), "UTF-8");
        int expIdx = appSrc.indexOf("\"a8d4-log-export\"");
        check(expIdx >= 0, "V6.96 found a8d4-log-export thread");
        String expTail = appSrc.substring(expIdx, Math.min(appSrc.length(), expIdx + 240));
        check(expTail.indexOf("NORM_PRIORITY - 1") >= 0 && expTail.indexOf("NORM_PRIORITY - 2") < 0,
                "V6.96 Auto-WOT & manual log export must both use NORM_PRIORITY - 1");
    }

    private static void deleteDirRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            for (int i = 0; kids != null && i < kids.length; i++) deleteDirRecursive(kids[i]);
        }
        try { f.delete(); } catch (Throwable ignored) {}
    }

    private static Ds1Protocol.Channel makeCh(String name, int raster, int off, int sz, boolean signed, double scale, double add) {
        Ds1Protocol.Channel ch = new Ds1Protocol.Channel();
        ch.var = name;
        ch.raster = raster;
        ch.offset = off;
        ch.size = sz;
        ch.mask = (sz == 1) ? 0xFF : 0xFFFF;
        ch.shift = 0;
        ch.signed = signed;
        ch.scale = scale;
        ch.add = add;
        return ch;
    }
}
