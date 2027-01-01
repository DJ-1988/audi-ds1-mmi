package com.a8d4.ds1;

import de.dreisoft.lsd.IServiceDelegator;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Dictionary;
import java.util.Vector;
import org.dsi.ifc.base.DSIBase;
import org.dsi.ifc.base.DSIListener;

/**
 * Non-intrusive built-in Audi MMI 1 Hz GPS monitor via K0942_3 DSINavigation &
 * DSIPersistence (per 7), without compile-time dependency on navigation/persistence stubs.
 * Computes candidate Haversine speeds alongside raw PosPosition ints so the validation test
 * can confirm exact units and whether PosPosition.speed is unfused GPS speed.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class CarGpsMonitor {
    private static final double EARTH_RADIUS_METERS = 6371000.0;
    private static final double MPS_TO_MPH = 2.2369362920544;
    /** Harman Becker MMI 3G/3G+ 32-bit WGS84 BAM scale: 2^32 / 360 = 11930464.711111111 counts/deg. */
    private static final double WGS84_BAM_COUNTS_PER_DEG = 4294967296.0 / 360.0;
    private static final int FIX_HIST_SIZE = 10;
    private static final int[] PER7_PROBE_KEYS = new int[] {
        0x000200ae, 0x000200af, 0x000200b0, 0x000200b1, 0x000200b2,
        0x000200b3, 0x000200b4, 0x000200b5, 0x000200b6, 0x000200b7,
        0x000200b8, 0x000200b9, 0x000200ba, 0x000200bb, 0x000200bc
    };
    private static final CarGpsMonitor INSTANCE = new CarGpsMonitor();

    private volatile long hookDelayMs = 5000L;
    private boolean navHookStarted = false;
    private boolean navHooked = false;
    private boolean navHookFailed = false;
    private boolean perHookStarted = false;
    private boolean perHooked = false;
    private String hookStatus = "Waiting for DSINavigation";

    private long lastPosUpdateMs = 0L;
    private long posUpdateCount = 0L;
    private final long[] rateStamps = new long[8];
    private int rateHead = 0;
    private int hz = 0;

    private int rawLat = 0;
    private int rawLon = 0;
    private int rawHeading = 0;
    private int rawSpeed = 0;
    private int rawReliability = 0;
    private int rawValidFlag = 0;

    private int prevRawLat = 0;
    private int prevRawLon = 0;
    private long prevPosMs = 0L;

    private double haversineMph1e6 = Double.NaN;
    private double haversineMph1e5 = Double.NaN;
    private double haversineMph1e7 = Double.NaN;
    private double autoHaversineMph = Double.NaN;
    private double autoLatDeg = Double.NaN;
    private double autoLonDeg = Double.NaN;
    private String detectedCoordScale = "unknown";
    private final double[] histLatDeg = new double[FIX_HIST_SIZE];
    private final double[] histLonDeg = new double[FIX_HIST_SIZE];
    private final long[] histTimeMs = new long[FIX_HIST_SIZE];
    private int histHead = 0;
    private int histCount = 0;

    private int satsUsed = -1;
    private int satsVisible = -1;

    private final int[] per7Values = new int[PER7_PROBE_KEYS.length];
    private final boolean[] per7HasVal = new boolean[PER7_PROBE_KEYS.length];
    private final Vector probeLines = new Vector();
    private volatile String fsProbeSummary = null;
    private final Object fsProbeLock = new Object();

    private CarGpsMonitor() {
    }

    public static CarGpsMonitor getInstance() {
        return INSTANCE;
    }

    public void setHookDelayMs(long delayMs) {
        this.hookDelayMs = Math.max(0L, delayMs);
    }

    public void onDsiServiceRegistered(final IServiceDelegator delegator, String ifaceName,
                                       final Object service, final Dictionary props) {
        try {
            if (delegator == null || ifaceName == null || service == null) return;
            if ("org.dsi.ifc.navigation.DSINavigation".equals(ifaceName)) {
                synchronized (this) {
                    if (navHookStarted) return;
                    navHookStarted = true;
                    hookStatus = "DSINavigation detected (scheduling hook)";
                }
                addProbeLine("DISCOVER DSINavigation cls=" + service.getClass().getName());
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        attachNavAsync(delegator, service);
                    }
                }, "a8d4-cargps-nav");
                t.setPriority(Thread.MIN_PRIORITY);
                t.setDaemon(true);
                t.start();
            } else if ("org.dsi.ifc.persistence.DSIPersistence".equals(ifaceName)) {
                String devName = (props != null) ? String.valueOf(props.get("DEVICE_NAME")) : "";
                if (devName != null && devName.indexOf("FakePer") >= 0) {
                    addProbeLine("SKIP DSIPersistence FakePer (" + devName + ")");
                    return;
                }
                synchronized (this) {
                    if (perHookStarted) return;
                    perHookStarted = true;
                }
                addProbeLine("DISCOVER DSIPersistence cls=" + service.getClass().getName() + " dev=" + devName);
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        attachPersistenceAsync(delegator, service);
                    }
                }, "a8d4-cargps-per");
                t.setPriority(Thread.MIN_PRIORITY);
                t.setDaemon(true);
                t.start();
            }
        } catch (Throwable ignored) {
        }
    }

    private void attachNavAsync(IServiceDelegator delegator, Object service) {
        try {
            long d = hookDelayMs;
            if (d > 0L) Thread.sleep(d);

            ClassLoader cl = service.getClass().getClassLoader();
            if (cl == null) cl = CarGpsMonitor.class.getClassLoader();
            Class navIface = Class.forName("org.dsi.ifc.navigation.DSINavigation", true, cl);
            Class navListenerCls = Class.forName("org.dsi.ifc.navigation.DSINavigationListener", true, cl);
            Class dsiListenerCls = DSIListener.class;

            InvocationHandler handler = new InvocationHandler() {
                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                    String mName = (method != null) ? method.getName() : "";
                    if ("toString".equals(mName)) return "A8D4CarGpsNavListener";
                    if ("hashCode".equals(mName)) return new Integer(System.identityHashCode(proxy));
                    if ("equals".equals(mName)) return (args != null && args.length == 1 && args[0] == proxy) ? Boolean.TRUE : Boolean.FALSE;
                    handleNavCallback(mName, args);
                    return null;
                }
            };
            Object proxy = Proxy.newProxyInstance(cl, new Class[] { navListenerCls, dsiListenerCls }, handler);

            java.util.Hashtable regProps = new java.util.Hashtable();
            regProps.put("DEVICE_NAME", "org.dsi.ifc.navigation.DSINavigationListener");
            regProps.put("DEVICE_INSTANCE", new Integer(0));
            delegator.createServiceRegistration("org.dsi.ifc.base.DSIListener", proxy, regProps);

            Vector attrsVec = new Vector();
            Field[] fields = navIface.getFields();
            for (int i = 0; fields != null && i < fields.length; i++) {
                String fn = fields[i].getName();
                if (!fn.startsWith("ATTR_")) continue;
                try {
                    short av = ((Number) fields[i].get(null)).shortValue();
                    if ("ATTR_SOPOSPOSITION".equals(fn) || "ATTR_SOSATELLITES".equals(fn)) {
                        attrsVec.addElement(new Short(av));
                        addProbeLine("NAV_ATTR " + fn + "=" + av);
                    }
                } catch (Throwable ignored) {}
            }

            if (attrsVec.size() == 0) {
                synchronized (this) {
                    navHookFailed = true;
                    hookStatus = "No GPS attrs";
                }
                addProbeLine("NAV_NO_MATCHING_ATTRS");
                try { com.a8d4.mmi.Ds1HwgRenderer.diag("CAR_GPS_HOOK err=no_attrs"); } catch (Throwable ignored) {}
                return;
            }
            short[] arr = new short[attrsVec.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = ((Short) attrsVec.elementAt(i)).shortValue();
            subscribeService(service, proxy, arr, false);

            synchronized (this) {
                navHooked = true;
                navHookFailed = false;
                hookStatus = "DSINavigation hooked (" + attrsVec.size() + " attrs)";
            }
            addProbeLine("NAV_HOOK_OK attrs=" + attrsVec.size());
            try { com.a8d4.mmi.Ds1HwgRenderer.diag("CAR_GPS_HOOK ok attrs=" + attrsVec.size()); } catch (Throwable ignored) {}
        } catch (Throwable t) {
            synchronized (this) {
                navHookFailed = true;
                hookStatus = "Nav hook err: " + t.getClass().getName();
            }
            addProbeLine("NAV_HOOK_ERR " + t.toString());
            try { com.a8d4.mmi.Ds1HwgRenderer.diag("CAR_GPS_HOOK err=" + t.getClass().getName()); } catch (Throwable ignored) {}
        }
    }

    private static void subscribeService(Object service, Object proxy, short[] attrs, boolean subscribeAllFallback) {
        if (service instanceof DSIBase && proxy instanceof DSIListener) {
            DSIBase base = (DSIBase) service;
            if (!subscribeAllFallback && attrs.length > 0) {
                try {
                    base.setNotification(attrs, (DSIListener) proxy);
                    return;
                } catch (Throwable ignored) {}
                for (int i = 0; i < attrs.length; i++) {
                    try { base.setNotification(attrs[i], (DSIListener) proxy); } catch (Throwable ignored) {}
                }
                return;
            }
        }
        try {
            Method m = service.getClass().getMethod("setNotification", new Class[] { short[].class, DSIListener.class });
            m.invoke(service, new Object[] { attrs, proxy });
        } catch (Throwable ignored) {
            try {
                Method m1 = service.getClass().getMethod("setNotification", new Class[] { DSIListener.class });
                m1.invoke(service, new Object[] { proxy });
            } catch (Throwable ignored2) {}
        }
    }

    private void attachPersistenceAsync(IServiceDelegator delegator, Object service) {
        try {
            long d = hookDelayMs > 0L ? (hookDelayMs + 1000L) : 0L;
            if (d > 0L) Thread.sleep(d);

            ClassLoader cl = service.getClass().getClassLoader();
            if (cl == null) cl = CarGpsMonitor.class.getClassLoader();
            Class perIface = null;
            try { perIface = Class.forName("org.dsi.ifc.persistence.DSIPersistence", true, cl); } catch (Throwable ignored) {}
            Class perListenerCls = Class.forName("org.dsi.ifc.persistence.DSIPersistenceListener", true, cl);

            InvocationHandler handler = new InvocationHandler() {
                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                    String mName = (method != null) ? method.getName() : "";
                    if ("toString".equals(mName)) return "A8D4CarGpsPerListener";
                    if ("hashCode".equals(mName)) return new Integer(System.identityHashCode(proxy));
                    if ("equals".equals(mName)) return (args != null && args.length == 1 && args[0] == proxy) ? Boolean.TRUE : Boolean.FALSE;
                    handlePersistenceCallback(mName, args);
                    return null;
                }
            };
            Object proxy = Proxy.newProxyInstance(cl, new Class[] { perListenerCls, DSIListener.class }, handler);

            java.util.Hashtable regProps = new java.util.Hashtable();
            regProps.put("DEVICE_NAME", "org.dsi.ifc.persistence.DSIPersistenceListener");
            regProps.put("DEVICE_INSTANCE", new Integer(0));
            delegator.createServiceRegistration("org.dsi.ifc.base.DSIListener", proxy, regProps);

            Method readIntM = null;
            Method[] ms = (perIface != null) ? perIface.getMethods() : null;
            for (int i = 0; ms != null && i < ms.length; i++) {
                if ("readInt".equals(ms[i].getName())) {
                    Class[] pt = ms[i].getParameterTypes();
                    if (pt != null && pt.length >= 2) {
                        readIntM = ms[i];
                        break;
                    }
                }
            }
            if (readIntM == null) {
                ms = service.getClass().getMethods();
                for (int i = 0; ms != null && i < ms.length; i++) {
                    if ("readInt".equals(ms[i].getName())) {
                        Class[] pt = ms[i].getParameterTypes();
                        if (pt != null && pt.length >= 2) {
                            readIntM = ms[i];
                            break;
                        }
                    }
                }
            }
            if (readIntM != null) {
                try { readIntM.setAccessible(true); } catch (Throwable ignored) {}
                for (int k = 0; k < PER7_PROBE_KEYS.length; k++) {
                    try {
                        Class[] pt = readIntM.getParameterTypes();
                        if (pt.length == 2) {
                            readIntM.invoke(service, new Object[] { new Integer(7), new Integer(PER7_PROBE_KEYS[k]) });
                        } else if (pt.length == 3 && pt[1] == Long.TYPE && pt[2] == Boolean.TYPE) {
                            readIntM.invoke(service, new Object[] { new Integer(7), new Long(PER7_PROBE_KEYS[k]), Boolean.FALSE });
                        } else if (pt.length == 3 && pt[1] == Long.TYPE) {
                            readIntM.invoke(service, new Object[] { new Integer(7), new Long(PER7_PROBE_KEYS[k]), new Integer(0) });
                        } else if (pt.length == 3) {
                            readIntM.invoke(service, new Object[] { new Integer(7), new Integer(PER7_PROBE_KEYS[k]), new Integer(0) });
                        }
                    } catch (Throwable ignored) {}
                }
            }
            synchronized (this) {
                perHooked = true;
            }
            addProbeLine("PER7_PROBE_SENT readInt=" + (readIntM != null));
        } catch (Throwable t) {
            addProbeLine("PER7_HOOK_ERR " + t.toString());
        }
    }

    private void handleNavCallback(String mName, Object[] args) {
        try {
            long nowMs = System.currentTimeMillis();
            if ("updateSoPosPosition".equals(mName) && args != null && args.length >= 1 && args[0] != null) {
                Object pos = args[0];
                int vf = (args.length >= 2 && args[1] instanceof Number) ? ((Number) args[1]).intValue() : 1;
                if (posUpdateCount == 0L) {
                    dumpObjectShapeOnce("PosPosition", pos);
                }
                int lat = readIntMember(pos, "getLatitude", "latitude", 0);
                int lon = readIntMember(pos, "getLongitude", "longitude", 0);
                int hdg = readIntMember(pos, "getHeading", "heading", 0);
                int spd = readIntMember(pos, "getSpeed", "speed", 0);
                int rel = readIntMember(pos, "getReliability", "reliability", 0);
                onPosPositionUpdate(lat, lon, hdg, spd, rel, vf, nowMs);
            } else if ("soSatellites".equals(mName) && args != null && args.length >= 2) {
                int used = (args[0] instanceof Number) ? ((Number) args[0]).intValue() : -1;
                int vis = (args[1] instanceof Number) ? ((Number) args[1]).intValue() : -1;
                synchronized (this) {
                    satsUsed = used;
                    satsVisible = vis;
                }
            } else if (mName != null && (mName.startsWith("update") || mName.startsWith("so"))) {
                addProbeLine("NAV_CB " + mName);
            }
        } catch (Throwable ignored) {}
    }

    private void handlePersistenceCallback(String mName, Object[] args) {
        try {
            if (args == null || args.length < 3) return;
            if ("readInt".equals(mName) || "updateInt".equals(mName)) {
                int ns = (args[0] instanceof Number) ? ((Number) args[0]).intValue() : -1;
                long key = (args[1] instanceof Number) ? ((Number) args[1]).longValue() : -1L;
                int val = (args[2] instanceof Number) ? ((Number) args[2]).intValue() : 0;
                if (ns == 7) {
                    synchronized (this) {
                        for (int i = 0; i < PER7_PROBE_KEYS.length; i++) {
                            if ((PER7_PROBE_KEYS[i] & 0xFFFFFFFFL) == (key & 0xFFFFFFFFL)) {
                                per7Values[i] = val;
                                per7HasVal[i] = true;
                                break;
                            }
                        }
                        if (key == 0x000200bbL && val >= 0 && satsUsed < 0) satsUsed = val;
                        if (key == 0x000200bcL && val >= 0 && satsVisible < 0) satsVisible = val;
                    }
                    addProbeLine("PER7 key=0x" + Long.toHexString(key) + " val=" + val);
                }
            }
        } catch (Throwable ignored) {}
    }

    public synchronized void onPosPositionUpdate(int lat, int lon, int heading, int speed,
                                                 int reliability, int validFlag, long nowMs) {
        posUpdateCount++;
        lastPosUpdateMs = nowMs;
        rawLat = lat;
        rawLon = lon;
        rawHeading = heading;
        rawSpeed = speed;
        rawReliability = reliability;
        rawValidFlag = validFlag;

        rateStamps[rateHead] = nowMs;
        rateHead = (rateHead + 1) % rateStamps.length;
        int recent = 0;
        long cutoff = nowMs - 2500L;
        for (int i = 0; i < rateStamps.length; i++) {
            if (rateStamps[i] >= cutoff) recent++;
        }
        hz = Math.max(1, (recent + 1) / 2);

        String scale = detectScale(lat, lon);
        detectedCoordScale = scale;
        double divisor = divisorForScale(scale);
        autoLatDeg = lat / divisor;
        autoLonDeg = lon / divisor;

        if (prevPosMs > 0L && nowMs > prevPosMs && (lat != 0 || lon != 0) && (prevRawLat != 0 || prevRawLon != 0)) {
            double dtSec = (nowMs - prevPosMs) / 1000.0;
            if (dtSec >= 0.2 && dtSec <= 5.0) {
                double m1e6 = computeHaversineMph(prevRawLat / 1000000.0, prevRawLon / 1000000.0,
                        lat / 1000000.0, lon / 1000000.0, dtSec);
                double m1e5 = computeHaversineMph(prevRawLat / 100000.0, prevRawLon / 100000.0,
                        lat / 100000.0, lon / 100000.0, dtSec);
                double m1e7 = computeHaversineMph(prevRawLat / 10000000.0, prevRawLon / 10000000.0,
                        lat / 10000000.0, lon / 10000000.0, dtSec);
                haversineMph1e6 = (m1e6 >= 0.0 && m1e6 <= 230.0) ? m1e6 : Double.NaN;
                haversineMph1e5 = (m1e5 >= 0.0 && m1e5 <= 230.0) ? m1e5 : Double.NaN;
                haversineMph1e7 = (m1e7 >= 0.0 && m1e7 <= 230.0) ? m1e7 : Double.NaN;
            }
        }

        if (lat == 0 && lon == 0) {
            histCount = 0;
            histHead = 0;
            autoHaversineMph = Double.NaN;
        } else {
            if (prevPosMs > 0L && (nowMs <= prevPosMs || (nowMs - prevPosMs) > 10000L)) {
                histCount = 0;
                histHead = 0;
                autoHaversineMph = Double.NaN;
            }
            int bestIdx = -1;
            double bestErr = 1e9;
            int fallbackIdx = -1;
            double fallbackBestDt = -1.0;
            for (int i = 0; i < histCount; i++) {
                int idx = (histHead - 1 - i + FIX_HIST_SIZE) % FIX_HIST_SIZE;
                double dt = (nowMs - histTimeMs[idx]) / 1000.0;
                if (dt >= 3.5 && dt <= 7.5) {
                    double err = Math.abs(dt - 5.0);
                    if (err < bestErr) {
                        bestErr = err;
                        bestIdx = idx;
                    }
                } else if (dt >= 0.5 && dt < 3.5 && dt > fallbackBestDt) {
                    fallbackBestDt = dt;
                    fallbackIdx = idx;
                }
            }
            int chosenIdx = (bestIdx >= 0) ? bestIdx : fallbackIdx;
            if (chosenIdx >= 0) {
                double chordDt = (nowMs - histTimeMs[chosenIdx]) / 1000.0;
                double mAuto = computeHaversineMph(
                        histLatDeg[chosenIdx], histLonDeg[chosenIdx],
                        autoLatDeg, autoLonDeg, chordDt);
                autoHaversineMph = (mAuto >= 0.0 && mAuto <= 230.0) ? mAuto : Double.NaN;
            } else {
                autoHaversineMph = Double.NaN;
            }
            histLatDeg[histHead] = autoLatDeg;
            histLonDeg[histHead] = autoLonDeg;
            histTimeMs[histHead] = nowMs;
            histHead = (histHead + 1) % FIX_HIST_SIZE;
            if (histCount < FIX_HIST_SIZE) {
                histCount++;
            }
        }
        prevRawLat = lat;
        prevRawLon = lon;
        prevPosMs = nowMs;
    }

    public static double computeHaversineMph(double lat1Deg, double lon1Deg,
                                             double lat2Deg, double lon2Deg, double dtSec) {
        if (dtSec <= 0.0) return Double.NaN;
        if (Math.abs(lat1Deg) > 90.0 || Math.abs(lat2Deg) > 90.0
                || Math.abs(lon1Deg) > 180.0 || Math.abs(lon2Deg) > 180.0) {
            return Double.NaN;
        }
        double dLat = Math.toRadians(lat2Deg - lat1Deg);
        double dLon = Math.toRadians(lon2Deg - lon1Deg);
        double rLat1 = Math.toRadians(lat1Deg);
        double rLat2 = Math.toRadians(lat2Deg);
        double sinDLat = Math.sin(dLat * 0.5);
        double sinDLon = Math.sin(dLon * 0.5);
        double a = sinDLat * sinDLat + Math.cos(rLat1) * Math.cos(rLat2) * sinDLon * sinDLon;
        if (a < 0.0) a = 0.0;
        if (a > 1.0) a = 1.0;
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        double meters = EARTH_RADIUS_METERS * c;
        return (meters / dtSec) * MPS_TO_MPH;
    }

    public static String detectScale(int lat, int lon) {
        if (lat == 0 && lon == 0) return "unknown";
        int al = Math.abs(lat);
        int ao = Math.abs(lon);
        // Any coordinate outside +-90e6 lat or +-180e6 lon is 32-bit WGS84 BAM (4294967296 / 360)
        if (al > 90000000 || ao > 180000000) return "wgs84";
        // US/Canada/EU coordinates: ~15..75 deg lat, ~2..179 deg lon
        if (al >= 15000000 && al <= 75000000 && ao >= 50000000 && ao <= 179000000) return "1e6";
        if (al >= 1500000 && al <= 7500000 && ao >= 5000000 && ao <= 17900000) return "1e5";
        return "wgs84";
    }

    private static double divisorForScale(String scale) {
        if ("1e5".equals(scale)) return 100000.0;
        if ("1e6".equals(scale)) return 1000000.0;
        if ("1e7".equals(scale)) return 10000000.0;
        return WGS84_BAM_COUNTS_PER_DEG;
    }

    public synchronized boolean isNavHooked() { return navHooked; }
    public synchronized boolean isPerHooked() { return perHooked; }
    public synchronized String getHookStatus() { return hookStatus; }
    public synchronized long getLastPosUpdateMs() { return lastPosUpdateMs; }
    public synchronized long getPosUpdateCount() { return posUpdateCount; }
    public synchronized int getHz() { return hz; }
    public synchronized int getRawLat() { return rawLat; }
    public synchronized int getRawLon() { return rawLon; }
    public synchronized int getRawHeading() { return rawHeading; }
    public synchronized int getRawSpeed() { return rawSpeed; }
    public synchronized int getRawReliability() { return rawReliability; }
    public synchronized int getRawValidFlag() { return rawValidFlag; }
    public synchronized int getSatsUsed() { return satsUsed; }
    public synchronized int getSatsVisible() { return satsVisible; }
    public synchronized double getHaversineMph1e6() { return haversineMph1e6; }
    public synchronized double getHaversineMph1e5() { return haversineMph1e5; }
    public synchronized double getHaversineMph1e7() { return haversineMph1e7; }
    public synchronized double getAutoHaversineMph() { return autoHaversineMph; }
    public synchronized double getAutoLatDeg() { return autoLatDeg; }
    public synchronized double getAutoLonDeg() { return autoLonDeg; }
    public synchronized String getDetectedCoordScale() { return detectedCoordScale; }

    public synchronized boolean hasFreshFix(long nowMs) {
        return lastPosUpdateMs > 0L && (nowMs - lastPosUpdateMs) <= 4500L && (rawLat != 0 || rawLon != 0);
    }

    public synchronized boolean hasFreshSpeed(long nowMs) {
        return hasFreshFix(nowMs) && !Double.isNaN(autoHaversineMph);
    }

    public synchronized String getStatusText(long nowMs) {
        if (hasFreshFix(nowMs)) {
            String satPart = (satsUsed >= 0) ? (" " + satsUsed + "sat") : "";
            return "Car " + Math.max(1, hz) + "Hz" + satPart;
        }
        if (navHookFailed) return "Car Err";
        if (navHooked) return "Car Waiting";
        return navHookStarted ? "Car Hooking" : "Car No Hook";
    }

    public String buildProbeReport(long nowMs) {
        probeNaviFilesystemOnce();
        String fsSum = fsProbeSummary;
        synchronized (this) {
            StringBuffer sb = new StringBuffer();
            sb.append("=== A8 D4 MMI Car Built-In GPS Probe ===\n");
            sb.append("timeMs=").append(nowMs).append("\n");
            sb.append("navHooked=").append(navHooked).append(" perHooked=").append(perHooked).append("\n");
            sb.append("hookStatus=").append(hookStatus).append("\n");
            sb.append("posUpdates=").append(posUpdateCount).append(" fresh=").append(hasFreshFix(nowMs)).append(" hz=").append(hz).append("\n");
            sb.append("rawLat=").append(rawLat).append(" rawLon=").append(rawLon)
              .append(" scale=").append(detectedCoordScale).append("\n");
            sb.append("rawSpeed=").append(rawSpeed).append(" rawHeading=").append(rawHeading)
              .append(" rawRel=").append(rawReliability).append(" validFlag=").append(rawValidFlag).append("\n");
            sb.append("satsUsed=").append(satsUsed).append(" satsVisible=").append(satsVisible).append("\n");
            sb.append("haversineMph: auto=").append(autoHaversineMph)
              .append(" 1e6=").append(haversineMph1e6)
              .append(" 1e5=").append(haversineMph1e5)
              .append(" 1e7=").append(haversineMph1e7).append("\n");
            if (fsSum != null && fsSum.length() > 0) {
                sb.append("fsProbe=").append(fsSum).append("\n");
            }
            sb.append("--- PER7 Keys (0x000200ae..0x000200bc) ---\n");
            for (int i = 0; i < PER7_PROBE_KEYS.length; i++) {
                sb.append("0x").append(Integer.toHexString(PER7_PROBE_KEYS[i])).append('=');
                sb.append(per7HasVal[i] ? String.valueOf(per7Values[i]) : "<unseen>").append('\n');
            }
            sb.append("--- Probe Events ---\n");
            for (int i = 0; i < probeLines.size(); i++) {
                sb.append(String.valueOf(probeLines.elementAt(i))).append('\n');
            }
            return sb.toString();
        }
    }

    private void addProbeLine(String msg) {
        if (msg == null) return;
        synchronized (probeLines) {
            if (probeLines.size() < 64 && !probeLines.contains(msg)) {
                probeLines.addElement(msg);
            }
        }
    }

    private void dumpObjectShapeOnce(String tag, Object obj) {
        if (obj == null) return;
        try {
            StringBuffer sb = new StringBuffer(tag);
            sb.append(" cls=").append(obj.getClass().getName()).append(" fields=[");
            Field[] fs = obj.getClass().getFields();
            for (int i = 0; fs != null && i < fs.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(fs[i].getName());
            }
            sb.append(']');
            addProbeLine(sb.toString());
        } catch (Throwable ignored) {}
    }

    private void probeNaviFilesystemOnce() {
        if (fsProbeSummary != null) return;
        synchronized (fsProbeLock) {
            if (fsProbeSummary != null) return;
            StringBuffer sb = new StringBuffer();
            String[] dirs = new String[] { "/dev" };
            for (int d = 0; d < dirs.length; d++) {
                try {
                    File f = new File(dirs[d]);
                    if (!f.isDirectory()) continue;
                    String[] names = f.list();
                    if (names == null) continue;
                    sb.append(dirs[d]).append(':');
                    int shown = 0;
                    for (int i = 0; i < names.length && shown < 16; i++) {
                        String low = names[i].toLowerCase();
                        if (low.indexOf("ser") >= 0 || low.indexOf("ndr") >= 0 || low.indexOf("gps") >= 0) {
                            if (shown > 0) sb.append(',');
                            sb.append(names[i]);
                            shown++;
                        }
                    }
                    sb.append("; ");
                } catch (Throwable ignored) {}
            }
            fsProbeSummary = sb.toString();
        }
    }

    private static final Object POS_MISSING = new Object();
    private static final java.util.Hashtable POS_MEMBER_CACHE = new java.util.Hashtable();

    private static int readIntMember(Object target, String getter, String field, int defVal) {
        if (target == null) return defVal;
        Class tCls = target.getClass();
        String key = tCls.getName() + "#" + getter + "#" + field;
        Object cached = POS_MEMBER_CACHE.get(key);
        if (cached == POS_MISSING) return defVal;
        try {
            if (cached instanceof Method) {
                Object v = ((Method) cached).invoke(target, new Object[0]);
                return (v instanceof Number) ? ((Number) v).intValue() : defVal;
            }
            if (cached instanceof Field) {
                Object v = ((Field) cached).get(target);
                return (v instanceof Number) ? ((Number) v).intValue() : defVal;
            }
        } catch (Throwable ignored) {}

        try {
            Method m = tCls.getMethod(getter, new Class[0]);
            try { m.setAccessible(true); } catch (Throwable ignoredAcc) {}
            POS_MEMBER_CACHE.put(key, m);
            Object v = m.invoke(target, new Object[0]);
            if (v instanceof Number) return ((Number) v).intValue();
        } catch (Throwable ignored) {}
        try {
            Field f = tCls.getField(field);
            try { f.setAccessible(true); } catch (Throwable ignoredAcc) {}
            POS_MEMBER_CACHE.put(key, f);
            Object v = f.get(target);
            if (v instanceof Number) return ((Number) v).intValue();
        } catch (Throwable ignored) {}
        Class c = tCls;
        while (c != null) {
            try {
                Field f = c.getDeclaredField(field);
                f.setAccessible(true);
                POS_MEMBER_CACHE.put(key, f);
                Object v = f.get(target);
                if (v instanceof Number) return ((Number) v).intValue();
            } catch (Throwable ignored) {}
            c = c.getSuperclass();
        }
        POS_MEMBER_CACHE.put(key, POS_MISSING);
        return defVal;
    }
}
