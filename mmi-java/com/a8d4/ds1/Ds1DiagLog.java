package com.a8d4.ds1;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Calendar;
import java.util.Vector;

/**
 * Toggleable background self-diagnostics recorder that writes troubleshooting
 * events and periodic health snapshots to SD (DIAG_YYYY-MM-DD_HH-MM-SS.txt)
 * until toggled off or a configured max file size cap is reached.
 * Zero UI/socket thread disk I/O; strictly Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1DiagLog {
    public interface SnapshotProvider {
        String buildHeaderBlock();
        String buildPeriodicSnapshotLine(boolean forceHeartbeat);
        void onAutoCapReached(String fileName, long bytesWritten);
    }

    public static final long MIN_DIAG_FREE_BYTES = 131072L;
    private static final int MAX_QUEUE_LINES = 512;
    private static final long FLUSH_INTERVAL_MS = 3000L;

    private static volatile Ds1DiagLog activeRecorder = null;

    private final Ds1Config config;
    private final Ds1Logger logger;
    private final Object queueLock = new Object();
    private final Object lifecycleLock = new Object();
    private final Vector pendingLines = new Vector();

    private volatile boolean running = false;
    private volatile String activeFileName = "";
    private volatile String activeFilePath = "";
    private volatile long bytesWritten = 0L;
    private volatile long maxBytes = 2048L * 1024L;
    private volatile String lastError = "";
    private volatile boolean stoppedByCap = false;
    private volatile int droppedLines = 0;

    private Thread workerThread = null;
    private SnapshotProvider snapshotProvider = null;

    public Ds1DiagLog(Ds1Config config, Ds1Logger logger) {
        this.config = config;
        this.logger = logger;
    }

    public static void appendGlobalEvent(String msg) {
        Ds1DiagLog inst = activeRecorder;
        if (inst != null && inst.running) {
            inst.recordEvent(msg);
        }
    }

    public void setSnapshotProvider(SnapshotProvider provider) {
        this.snapshotProvider = provider;
    }

    public void updateMaxKb(int kb) {
        this.maxBytes = (long) Ds1Config.validDiagMaxKb(kb) * 1024L;
    }

    public void setMaxBytesForTest(long bytes) {
        if (bytes > 0L) this.maxBytes = bytes;
    }

    public boolean isRunning() { return running; }
    public String getActiveFileName() { return activeFileName; }
    public String getActiveFilePath() { return activeFilePath; }
    public long getBytesWritten() { return bytesWritten; }
    public long getMaxBytes() { return maxBytes; }
    public String getLastError() { return lastError; }
    public boolean isStoppedByCap() { return stoppedByCap; }
    public int getDroppedLines() { return droppedLines; }

    public boolean isOnSdCard() {
        String p = activeFilePath;
        if (p == null || p.length() == 0) return false;
        return !p.startsWith("/mnt/mediadisk") && !p.startsWith("/mnt/efs-persist");
    }

    public String getStatusSummary() {
        if (running) {
            long curKb = Math.max(1L, (bytesWritten + 1023L) / 1024L);
            long capKb = Math.max(1L, maxBytes / 1024L);
            return "SD " + curKb + "/" + capKb + "K";
        }
        if (stoppedByCap) return "Cap Reached";
        if (lastError != null && lastError.length() > 0) return lastError;
        return "Off";
    }

    public void recordEvent(String msg) {
        if (!running || msg == null || msg.length() == 0) return;
        String clean = msg.replace('\r', ' ').replace('\n', ' ');
        if (clean.length() > 220) clean = clean.substring(0, 220);
        String line = formatStampNow() + " EVT  " + clean;
        synchronized (queueLock) {
            if (pendingLines.size() >= MAX_QUEUE_LINES) {
                pendingLines.removeElementAt(0);
                droppedLines++;
            }
            pendingLines.addElement(line);
        }
    }

    public boolean start(String[] priorDiagLines) {
        synchronized (lifecycleLock) {
            if (running) return true;
            String dirPath = logger.resolveWritableLogDir();
            if (dirPath == null || dirPath.length() == 0) {
                String lErr = logger.getLastError();
                lastError = (lErr != null && lErr.toLowerCase().indexOf("full") >= 0) ? lErr : "Insert SD card";
                return false;
            }
            File dir = new File(dirPath);
            if (!dir.isDirectory() && !dir.mkdirs()) {
                lastError = "Cannot create log folder";
                return false;
            }

            int capKb = (config != null) ? Ds1Config.validDiagMaxKb(config.diagMaxKb) : 2048;
            long desiredMax = (long) capKb * 1024L;
            long freeBytes = Ds1Logger.queryFreeBytes(dir);
            boolean cappedBySdFree = false;
            if (freeBytes >= 0L && freeBytes < MIN_DIAG_FREE_BYTES) {
                lastError = "SD card full (" + (freeBytes / 1024L) + " KB free)";
                return false;
            }
            if (freeBytes >= MIN_DIAG_FREE_BYTES && (freeBytes - MIN_DIAG_FREE_BYTES) < desiredMax) {
                desiredMax = Math.max(65536L, ((freeBytes - MIN_DIAG_FREE_BYTES) / 1024L) * 1024L);
                capKb = (int) (desiredMax / 1024L);
                cappedBySdFree = true;
            }
            this.maxBytes = desiredMax;
            this.bytesWritten = 0L;
            this.stoppedByCap = false;
            this.droppedLines = 0;
            this.lastError = "";

            Calendar cal = Ds1Logger.readCurrentCalendar();
            String stamp = cal.get(Calendar.YEAR) + "-" + twoDigits(cal.get(Calendar.MONTH) + 1)
                    + "-" + twoDigits(cal.get(Calendar.DAY_OF_MONTH))
                    + "_" + twoDigits(cal.get(Calendar.HOUR_OF_DAY))
                    + "-" + twoDigits(cal.get(Calendar.MINUTE))
                    + "-" + twoDigits(cal.get(Calendar.SECOND));
            File dst = new File(dir, "DIAG_" + stamp + ".txt");
            int uniq = 1;
            while (dst.exists() && uniq < 100) {
                dst = new File(dir, "DIAG_" + stamp + "_" + uniq + ".txt");
                uniq++;
            }

            this.activeFileName = dst.getName();
            this.activeFilePath = dst.getPath();

            synchronized (queueLock) {
                pendingLines.removeAllElements();
                StringBuffer hdr = new StringBuffer(512);
                hdr.append("# A8 D4 DS1 MMI Self-Diagnostics Log (").append(Ds1Config.APP_VERSION).append(")\n");
                hdr.append("# Started: ").append(cal.get(Calendar.YEAR)).append('-')
                   .append(twoDigits(cal.get(Calendar.MONTH) + 1)).append('-')
                   .append(twoDigits(cal.get(Calendar.DAY_OF_MONTH))).append(' ')
                   .append(twoDigits(cal.get(Calendar.HOUR_OF_DAY))).append(':')
                   .append(twoDigits(cal.get(Calendar.MINUTE))).append(':')
                   .append(twoDigits(cal.get(Calendar.SECOND)))
                   .append(" | MaxSize: ").append(capKb).append(cappedBySdFree ? " KB (SD free cap)\n" : " KB\n");
                hdr.append("# File: ").append(dst.getPath()).append('\n');
                hdr.append("# JVM: ").append(System.getProperty("java.version"))
                   .append(" / ").append(System.getProperty("java.vm.name"))
                   .append(" | OS: ").append(System.getProperty("os.name"))
                   .append(' ').append(System.getProperty("os.version"))
                   .append(" (").append(System.getProperty("os.arch")).append(")\n");
                if (snapshotProvider != null) {
                    try {
                        String extraHdr = snapshotProvider.buildHeaderBlock();
                        if (extraHdr != null && extraHdr.length() > 0) {
                            hdr.append(extraHdr);
                            if (!extraHdr.endsWith("\n")) hdr.append('\n');
                        }
                    } catch (Throwable hdrErr) {
                        hdr.append("# Header snapshot err: ").append(hdrErr.toString()).append('\n');
                    }
                }
                if (priorDiagLines != null && priorDiagLines.length > 0) {
                    hdr.append("# --- Prior RAM Ring / Boot Milestones ---\n");
                    for (int i = 0; i < priorDiagLines.length; i++) {
                        if (priorDiagLines[i] != null && priorDiagLines[i].length() > 0) {
                            hdr.append("#   ").append(priorDiagLines[i]).append('\n');
                        }
                    }
                }
                hdr.append("# --- Live Self-Diagnostics Stream ---\n");
                pendingLines.addElement(hdr.toString());
            }

            this.running = true;
            activeRecorder = this;

            final File targetFile = dst;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    runFlushLoop(targetFile);
                }
            }, "a8d4-diag-log");
            int prio = Thread.NORM_PRIORITY - 2;
            if (prio < Thread.MIN_PRIORITY) prio = Thread.MIN_PRIORITY;
            t.setPriority(prio);
            t.setDaemon(true);
            this.workerThread = t;
            t.start();
            return true;
        }
    }

    public void stop(String reason) {
        stop(reason, true);
    }

    public void stop(String reason, boolean waitForThread) {
        Thread joinTarget = null;
        synchronized (lifecycleLock) {
            if (!running && workerThread == null) return;
            running = false;
            if (activeRecorder == this) activeRecorder = null;
            if (reason != null && reason.length() > 0) {
                synchronized (queueLock) {
                    pendingLines.addElement("# " + formatStampNow() + " " + reason);
                }
            }
            joinTarget = workerThread;
        }
        synchronized (queueLock) {
            queueLock.notifyAll();
        }
        if (waitForThread && joinTarget != null && joinTarget != Thread.currentThread()) {
            try { joinTarget.join(400L); } catch (Throwable ignored) {}
        }
    }

    public void flushNowForTest() {
        if (!running) return;
        synchronized (queueLock) {
            queueLock.notifyAll();
        }
    }

    private static void writeAndSyncChunk(File dst, boolean append, byte[] data, int off, int len, byte[] footer)
            throws java.io.IOException {
        FileOutputStream fos = null;
        try {
            // Strictly JDK 1.1 / CDC 1.1 ctors: FileOutputStream(File, boolean) is @since 1.4 and missing on J9 CDC 1.1
            fos = append ? new FileOutputStream(dst.getPath(), true) : new FileOutputStream(dst);
            if (data != null && len > 0) {
                fos.write(data, off, len);
            }
            if (footer != null && footer.length > 0) {
                fos.write(footer);
            }
            fos.flush();
            try {
                fos.getFD().sync();
            } catch (Throwable ignored) {}
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private void runFlushLoop(File dst) {
        boolean fileCreated = false;
        String capReachedFile = null;
        long capReachedBytes = 0L;
        int tickCount = 0;
        String prevSnapBody = "";
        try {
            while (true) {
                boolean stillRunning = running;
                Vector batch = new Vector();
                synchronized (queueLock) {
                    drainQueueLocked(batch);
                }

                if (stillRunning && snapshotProvider != null) {
                    boolean heartbeat = ((tickCount % 5) == 0);
                    String snap = null;
                    try {
                        snap = snapshotProvider.buildPeriodicSnapshotLine(heartbeat);
                    } catch (Throwable snapErr) {
                        snap = "snapErr=" + snapErr.toString();
                    }
                    if (snap != null && snap.length() > 0) {
                        if (heartbeat || !snap.equals(prevSnapBody)) {
                            prevSnapBody = snap;
                            batch.addElement(formatStampNow() + " SNAP " + snap);
                        }
                    }
                    tickCount++;
                }

                if (batch.size() > 0) {
                    StringBuffer outBuf = new StringBuffer(batch.size() * 96);
                    for (int i = 0; i < batch.size(); i++) {
                        String ln = (String) batch.elementAt(i);
                        outBuf.append(ln);
                        if (!ln.endsWith("\n")) outBuf.append('\n');
                    }
                    byte[] raw = outBuf.toString().getBytes("ISO-8859-1");
                    long limit = maxBytes;
                    if (bytesWritten + raw.length >= limit) {
                        long allow = limit - bytesWritten;
                        int writeLen = (allow > 0L) ? (int) allow : 0;
                        byte[] foot = ("\n# Auto-stopped: reached max file size (" + (limit / 1024L) + " KB)\n").getBytes("ISO-8859-1");
                        writeAndSyncChunk(dst, fileCreated, raw, 0, writeLen, foot);
                        if (!fileCreated) {
                            fileCreated = true;
                            try { com.a8d4.mmi.Ds1HwgRenderer.diag("DIAG_OPEN_OK " + dst.getPath()); } catch (Throwable ignored) {}
                        }
                        bytesWritten += writeLen + foot.length;
                        stoppedByCap = true;
                        running = false;
                        if (activeRecorder == this) activeRecorder = null;
                        capReachedFile = dst.getName();
                        capReachedBytes = bytesWritten;
                        break;
                    }
                    writeAndSyncChunk(dst, fileCreated, raw, 0, raw.length, null);
                    if (!fileCreated) {
                        fileCreated = true;
                        try { com.a8d4.mmi.Ds1HwgRenderer.diag("DIAG_OPEN_OK " + dst.getPath()); } catch (Throwable ignored) {}
                    }
                    bytesWritten += raw.length;
                }

                if (!running) {
                    Vector tail = new Vector();
                    synchronized (queueLock) {
                        drainQueueLocked(tail);
                    }
                    if (tail.size() > 0) {
                        StringBuffer tailBuf = new StringBuffer();
                        for (int i = 0; i < tail.size(); i++) {
                            String ln = (String) tail.elementAt(i);
                            tailBuf.append(ln);
                            if (!ln.endsWith("\n")) tailBuf.append('\n');
                        }
                        byte[] raw = tailBuf.toString().getBytes("ISO-8859-1");
                        writeAndSyncChunk(dst, fileCreated, raw, 0, raw.length, null);
                        if (!fileCreated) {
                            fileCreated = true;
                            try { com.a8d4.mmi.Ds1HwgRenderer.diag("DIAG_OPEN_OK " + dst.getPath()); } catch (Throwable ignored) {}
                        }
                        bytesWritten += raw.length;
                    }
                    break;
                }

                synchronized (queueLock) {
                    if (running) {
                        try { queueLock.wait(FLUSH_INTERVAL_MS); } catch (InterruptedException ie) { break; }
                    }
                }
            }
        } catch (Throwable t) {
            lastError = Ds1Logger.isNoSpaceError(t) ? "SD card full" : ("Diag write error: " + t.getMessage());
            try { com.a8d4.mmi.Ds1HwgRenderer.diag("DIAG_WRITE_ERR " + t.toString()); } catch (Throwable ignored) {}
            if (!fileCreated) {
                try { if (dst.exists() && dst.length() == 0L) dst.delete(); } catch (Throwable ignored) {}
            }
            running = false;
            if (activeRecorder == this) activeRecorder = null;
        } finally {
            synchronized (lifecycleLock) {
                if (workerThread == Thread.currentThread()) {
                    workerThread = null;
                }
            }
            if (capReachedFile != null && snapshotProvider != null) {
                try {
                    snapshotProvider.onAutoCapReached(capReachedFile, capReachedBytes);
                } catch (Throwable ignored) {}
            }
        }
    }

    private void drainQueueLocked(Vector out) {
        for (int i = 0; i < pendingLines.size(); i++) {
            out.addElement(pendingLines.elementAt(i));
        }
        pendingLines.removeAllElements();
    }

    private static String twoDigits(int v) {
        return (v < 10) ? ("0" + v) : Integer.toString(v);
    }

    private static String threeDigits(int v) {
        if (v < 10) return "00" + v;
        if (v < 100) return "0" + v;
        return Integer.toString(v);
    }

    private static String formatStampNow() {
        Calendar c = Calendar.getInstance();
        return "[" + twoDigits(c.get(Calendar.HOUR_OF_DAY))
                + ":" + twoDigits(c.get(Calendar.MINUTE))
                + ":" + twoDigits(c.get(Calendar.SECOND))
                + "." + threeDigits(c.get(Calendar.MILLISECOND)) + "]";
    }
}
