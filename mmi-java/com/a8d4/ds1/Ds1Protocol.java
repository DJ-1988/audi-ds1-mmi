package com.a8d4.ds1;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.Hashtable;
import java.util.Random;
import java.util.Vector;

/**
 * Dyno Spectrum DS1 (FW 1655+) RFC 6455 WebSocket + binary raster decoder.
 * Java 1.4 / IBM J9 2.3 compatible.
 */
public final class Ds1Protocol {
    public static final int OP_CONT = 0, OP_TEXT = 1, OP_BIN = 2, OP_CLOSE = 8, OP_PING = 9, OP_PONG = 10;
    public static final double PSI_PER_HPA = 0.0145037738;
    public static final double HP_PER_GPS = 1.25;

    public static final int OIL_COLD = 0;    // < 160 F
    public static final int OIL_WARMING = 1; // 160 - 180 F
    public static final int OIL_READY = 2;   // > 180 F

    private Ds1Protocol() {}

    public static final class Channel {
        public String var = "";
        public String name = "";
        public String unit = "";
        public int raster, offset, size, mask, shift, format;
        public boolean signed;
        public double scale = 1.0, add = 0.0;
    }

    public static final class TelemetryFrame {
        public long timestampMs;
        public long receivedAtMs;
        public double boostPsi = Double.NaN;
        public double targetBoostPsi = Double.NaN;
        public double hp = Double.NaN;
        public double torqueLbFt = Double.NaN;
        public double rpm = Double.NaN;
        public double rpmRatePerSec = 0.0;
        public int gear = 0;
        public int mapSlot = -1;
        public double ethanolPct = Double.NaN;
        public double oilTempF = Double.NaN;
        public double coolantTempF = Double.NaN;
        public double iatF = Double.NaN;
        public double outsideAirTempF = Double.NaN;
        public double gearboxOilTempF = Double.NaN;
        public double knockWorstDeg = Double.NaN;
        public double knockAvgDeg = Double.NaN;
        public int knockWorstCyl = 0;
        public final double[] knockCylDeg = new double[] {
            Double.NaN, Double.NaN, Double.NaN, Double.NaN,
            Double.NaN, Double.NaN, Double.NaN, Double.NaN
        };
        public double lambda = Double.NaN;
        public double lambdaB1 = Double.NaN;
        public double lambdaB2 = Double.NaN;
        public double afr = Double.NaN;
        public double hpfpMpa = Double.NaN;
        public double hpfpB1Mpa = Double.NaN;
        public double hpfpB2Mpa = Double.NaN;
        public double hpfpTargetMpa = Double.NaN;
        public double lpfpBar = Double.NaN;
        public double lpfpTargetBar = Double.NaN;
        public double stftB1Pct = Double.NaN;
        public double stftB2Pct = Double.NaN;
        public double wgdPct = Double.NaN;
        public double ignTimingDeg = Double.NaN;
        public double battVolts = Double.NaN;
        public double loadPct = Double.NaN;
        public double throttlePct = Double.NaN;
        public double rawWheelSpeedMph = Double.NaN;
        public double speedMph = Double.NaN;
        public double wheelAvgSpeedMph = Double.NaN;
        public double calWheelAvgMph = Double.NaN;
        public double wheelMin2SpeedMph = Double.NaN;
        public double calWheelMin2Mph = Double.NaN;
        public long wheelStampMs = 0L;
        public long imuStampMs = 0L;
        public boolean wheelFresh = true;
        public boolean imuFresh = true;
        public double accelLongMps2 = Double.NaN;
        public double brakeMpa = Double.NaN;
        public double wheelSlipKmh = Double.NaN;
        public double baroHpa = Double.NaN;
        public double fuelLevelL = Double.NaN;
        public double densityAltFt = Double.NaN;
        public int gearLever = -1;
        public boolean transManual = false;
        public boolean celFlash = false;
        public double pedalPct = Double.NaN;
        public double tcuTrqLimNm = Double.NaN;
        public double ecuTrqInMaxNm = Double.NaN;
        public double effTrqLimNm = Double.NaN;
        public double preThrottleBoostPsi = Double.NaN;
        public double loadTargetPct = Double.NaN;

        public int oilReadiness() {
            if (Double.isNaN(oilTempF)) return OIL_COLD;
            if (oilTempF < 160.0) return OIL_COLD;
            if (oilTempF <= 180.0) return OIL_WARMING;
            return OIL_READY;
        }
    }

    /** Pre-resolved Channel references eliminating ~38 Hashtable.get() lookups per telemetry packet. */
    public static final class ChannelRefs {
        public Channel pu_w, psrg_w, psr_w, psrs_w, pvds_w, nmot_w, msdkhfs_w;
        public Channel gangi, gbxStGearLvr, mapswitch, ethanolpercent;
        public Channel toel, tmot, tans, tumc;
        public final Channel[] wkrv = new Channel[8];
        public Channel wkrma;
        public Channel lamsoni_w, lamsoni2_w, prroh_w, prroh2_w, prsoll_w;
        public Channel pbkist_w, pbksoll_w, fra_w, fra2_w, tvldste_w, zwist, ubsq, ub_w, ubsq_w, ub, rl_w, wdkba;
        public Channel gbxTOilConv, vehVVWhlFrtL, vehVVWhlFrtR, vehVVWhlRrL, vehVVWhlRrR;
        public Channel comALng, comPBrk, slip, tfst, tfstvz;
        public Channel customresult15, customresult4, customresult13, dfesCtMil, canMil, wped_w;
        public Channel traTrqGbxPrtLim, traTrqInMax, traTrqPrtIn, pvdg1_w, rlsol_w;
    }

    public static void copyFrame(TelemetryFrame src, TelemetryFrame copy) {
        if (src == null || copy == null) return;
        copy.timestampMs = src.timestampMs;
        copy.receivedAtMs = src.receivedAtMs;
        copy.boostPsi = src.boostPsi;
        copy.targetBoostPsi = src.targetBoostPsi;
        copy.hp = src.hp;
        copy.torqueLbFt = src.torqueLbFt;
        copy.rpm = src.rpm;
        copy.rpmRatePerSec = src.rpmRatePerSec;
        copy.gear = src.gear;
        copy.mapSlot = src.mapSlot;
        copy.ethanolPct = src.ethanolPct;
        copy.oilTempF = src.oilTempF;
        copy.coolantTempF = src.coolantTempF;
        copy.iatF = src.iatF;
        copy.outsideAirTempF = src.outsideAirTempF;
        copy.gearboxOilTempF = src.gearboxOilTempF;
        copy.knockWorstDeg = src.knockWorstDeg;
        copy.knockAvgDeg = src.knockAvgDeg;
        copy.knockWorstCyl = src.knockWorstCyl;
        for (int kc = 0; kc < 8; kc++) {
            copy.knockCylDeg[kc] = src.knockCylDeg[kc];
        }
        copy.lambda = src.lambda;
        copy.lambdaB1 = src.lambdaB1;
        copy.lambdaB2 = src.lambdaB2;
        copy.afr = src.afr;
        copy.hpfpMpa = src.hpfpMpa;
        copy.hpfpB1Mpa = src.hpfpB1Mpa;
        copy.hpfpB2Mpa = src.hpfpB2Mpa;
        copy.hpfpTargetMpa = src.hpfpTargetMpa;
        copy.lpfpBar = src.lpfpBar;
        copy.lpfpTargetBar = src.lpfpTargetBar;
        copy.stftB1Pct = src.stftB1Pct;
        copy.stftB2Pct = src.stftB2Pct;
        copy.wgdPct = src.wgdPct;
        copy.ignTimingDeg = src.ignTimingDeg;
        copy.battVolts = src.battVolts;
        copy.loadPct = src.loadPct;
        copy.throttlePct = src.throttlePct;
        copy.rawWheelSpeedMph = src.rawWheelSpeedMph;
        copy.speedMph = src.speedMph;
        copy.wheelAvgSpeedMph = src.wheelAvgSpeedMph;
        copy.calWheelAvgMph = src.calWheelAvgMph;
        copy.wheelMin2SpeedMph = src.wheelMin2SpeedMph;
        copy.calWheelMin2Mph = src.calWheelMin2Mph;
        copy.wheelStampMs = src.wheelStampMs;
        copy.imuStampMs = src.imuStampMs;
        copy.wheelFresh = src.wheelFresh;
        copy.imuFresh = src.imuFresh;
        copy.accelLongMps2 = src.accelLongMps2;
        copy.brakeMpa = src.brakeMpa;
        copy.wheelSlipKmh = src.wheelSlipKmh;
        copy.baroHpa = src.baroHpa;
        copy.fuelLevelL = src.fuelLevelL;
        copy.densityAltFt = src.densityAltFt;
        copy.gearLever = src.gearLever;
        copy.transManual = src.transManual;
        copy.celFlash = src.celFlash;
        copy.pedalPct = src.pedalPct;
        copy.tcuTrqLimNm = src.tcuTrqLimNm;
        copy.ecuTrqInMaxNm = src.ecuTrqInMaxNm;
        copy.effTrqLimNm = src.effTrqLimNm;
        copy.preThrottleBoostPsi = src.preThrottleBoostPsi;
        copy.loadTargetPct = src.loadTargetPct;
    }

    /** Zero-allocation reset of a TelemetryFrame to initial defaults (disconnect / new channel layout). */
    public static void resetFrame(TelemetryFrame f) {
        if (f == null) return;
        f.timestampMs = 0L;
        f.receivedAtMs = 0L;
        f.boostPsi = Double.NaN;
        f.targetBoostPsi = Double.NaN;
        f.hp = Double.NaN;
        f.torqueLbFt = Double.NaN;
        f.rpm = Double.NaN;
        f.rpmRatePerSec = 0.0;
        f.gear = 0;
        f.mapSlot = -1;
        f.ethanolPct = Double.NaN;
        f.oilTempF = Double.NaN;
        f.coolantTempF = Double.NaN;
        f.iatF = Double.NaN;
        f.outsideAirTempF = Double.NaN;
        f.gearboxOilTempF = Double.NaN;
        f.knockWorstDeg = Double.NaN;
        f.knockAvgDeg = Double.NaN;
        f.knockWorstCyl = 0;
        for (int kc = 0; kc < 8; kc++) {
            f.knockCylDeg[kc] = Double.NaN;
        }
        f.lambda = Double.NaN;
        f.lambdaB1 = Double.NaN;
        f.lambdaB2 = Double.NaN;
        f.afr = Double.NaN;
        f.hpfpMpa = Double.NaN;
        f.hpfpB1Mpa = Double.NaN;
        f.hpfpB2Mpa = Double.NaN;
        f.hpfpTargetMpa = Double.NaN;
        f.lpfpBar = Double.NaN;
        f.lpfpTargetBar = Double.NaN;
        f.stftB1Pct = Double.NaN;
        f.stftB2Pct = Double.NaN;
        f.wgdPct = Double.NaN;
        f.ignTimingDeg = Double.NaN;
        f.battVolts = Double.NaN;
        f.loadPct = Double.NaN;
        f.throttlePct = Double.NaN;
        f.rawWheelSpeedMph = Double.NaN;
        f.speedMph = Double.NaN;
        f.wheelAvgSpeedMph = Double.NaN;
        f.calWheelAvgMph = Double.NaN;
        f.wheelMin2SpeedMph = Double.NaN;
        f.calWheelMin2Mph = Double.NaN;
        f.wheelStampMs = 0L;
        f.imuStampMs = 0L;
        f.wheelFresh = true;
        f.imuFresh = true;
        f.accelLongMps2 = Double.NaN;
        f.brakeMpa = Double.NaN;
        f.wheelSlipKmh = Double.NaN;
        f.baroHpa = Double.NaN;
        f.fuelLevelL = Double.NaN;
        f.densityAltFt = Double.NaN;
        f.gearLever = -1;
        f.transManual = false;
        f.celFlash = false;
        f.pedalPct = Double.NaN;
        f.tcuTrqLimNm = Double.NaN;
        f.ecuTrqInMaxNm = Double.NaN;
        f.effTrqLimNm = Double.NaN;
        f.preThrottleBoostPsi = Double.NaN;
        f.loadTargetPct = Double.NaN;
    }

    public interface IdleCallback {
        void onIdle() throws IOException;
    }

    public static String handshakeRequest(String host, int port, byte[] keyBytes) {
        String hostHdr = (port == 80) ? host : (host + ":" + port);
        return "GET / HTTP/1.1\r\n"
             + "Host: " + hostHdr + "\r\n"
             + "Upgrade: websocket\r\n"
             + "Connection: Upgrade\r\n"
             + "Sec-WebSocket-Key: " + base64(keyBytes) + "\r\n"
             + "Sec-WebSocket-Version: 13\r\n"
             + "Origin: http://" + host + "\r\n\r\n";
    }

    public static void sendFrame(OutputStream out, int opcode, byte[] payload, Random rnd) throws IOException {
        byte[] mask = new byte[4];
        rnd.nextBytes(mask);
        int n = payload.length;
        int head = n < 126 ? 2 : (n < 65536 ? 4 : 10);
        byte[] frame = new byte[head + 4 + n];
        frame[0] = (byte) (0x80 | opcode);
        if (n < 126) {
            frame[1] = (byte) (0x80 | n);
        } else if (n < 65536) {
            frame[1] = (byte) (0x80 | 126);
            frame[2] = (byte) (n >> 8);
            frame[3] = (byte) n;
        } else {
            frame[1] = (byte) (0x80 | 127);
            for (int i = 0; i < 8; i++) {
                frame[2 + i] = (byte) (i < 4 ? 0 : (n >> (8 * (7 - i))));
            }
        }
        System.arraycopy(mask, 0, frame, head, 4);
        for (int i = 0; i < n; i++) {
            frame[head + 4 + i] = (byte) (payload[i] ^ mask[i & 3]);
        }
        out.write(frame);
        out.flush();
    }

    public static String readHttpStatus(InputStream in, IdleCallback idle, long limitMs) throws IOException {
        StringBuffer sb = new StringBuffer();
        byte[] one = new byte[1];
        while (sb.length() < 8192) {
            readFully(in, one, 0, 1, idle, limitMs);
            sb.append((char) (one[0] & 0xff));
            int n = sb.length();
            if (n >= 4 && sb.charAt(n - 4) == '\r' && sb.charAt(n - 3) == '\n'
                    && sb.charAt(n - 2) == '\r' && sb.charAt(n - 1) == '\n') {
                break;
            }
        }
        String s = sb.toString();
        int cr = s.indexOf('\r');
        return cr < 0 ? s : s.substring(0, cr);
    }

    public static void readFully(InputStream in, byte[] buf, int off, int len, IdleCallback idle, long limitMs) throws IOException {
        long last = System.currentTimeMillis();
        while (len > 0) {
            int n;
            try {
                n = in.read(buf, off, len);
            } catch (InterruptedIOException e) {
                n = 0;
                if (idle != null) idle.onIdle();
                if (System.currentTimeMillis() - last > limitMs) {
                    throw new IOException("DS1 read timeout (" + (limitMs / 1000) + "s)");
                }
                continue;
            }
            if (n < 0) throw new IOException("DS1 closed connection");
            if (n > 0) {
                off += n;
                len -= n;
                last = System.currentTimeMillis();
            }
        }
    }

    public static final class FrameReader {
        private static final Integer OP_CONT_OBJ = new Integer(OP_CONT);
        private static final Integer OP_TEXT_OBJ = new Integer(OP_TEXT);
        private static final Integer OP_BIN_OBJ = new Integer(OP_BIN);
        private static final Integer OP_CLOSE_OBJ = new Integer(OP_CLOSE);
        private static final Integer OP_PING_OBJ = new Integer(OP_PING);
        private static final Integer OP_PONG_OBJ = new Integer(OP_PONG);

        private final InputStream in;
        private final boolean reuseBinaryBuffer;
        private ByteArrayOutputStream acc;
        private int firstOp = -1;
        private final byte[] hdr2 = new byte[2];
        private final byte[] ext2 = new byte[2];
        private final byte[] ext8 = new byte[8];
        private final byte[] mask4 = new byte[4];
        private final Object[] pair = new Object[2];
        private byte[] reuseBinBuf;
        private int lastPayloadLen = 0;

        public FrameReader(InputStream in) {
            this(in, false);
        }

        public FrameReader(InputStream in, boolean reuseBinaryBuffer) {
            this.in = in;
            this.reuseBinaryBuffer = reuseBinaryBuffer;
        }

        public int getLastPayloadLength() {
            return lastPayloadLen;
        }

        private static Integer boxedOp(int op) {
            switch (op) {
                case OP_CONT: return OP_CONT_OBJ;
                case OP_TEXT: return OP_TEXT_OBJ;
                case OP_BIN: return OP_BIN_OBJ;
                case OP_CLOSE: return OP_CLOSE_OBJ;
                case OP_PING: return OP_PING_OBJ;
                case OP_PONG: return OP_PONG_OBJ;
                default: return new Integer(op);
            }
        }

        public Object[] next(IdleCallback idle, long limitMs) throws IOException {
            byte[] h = hdr2;
            while (true) {
                readFully(in, h, 0, 2, idle, limitMs);
                boolean fin = (h[0] & 0x80) != 0;
                int op = h[0] & 0x0f;
                boolean masked = (h[1] & 0x80) != 0;
                long len = h[1] & 0x7f;
                if (len == 126) {
                    readFully(in, ext2, 0, 2, idle, limitMs);
                    len = ((ext2[0] & 0xff) << 8) | (ext2[1] & 0xff);
                } else if (len == 127) {
                    readFully(in, ext8, 0, 8, idle, limitMs);
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | (ext8[i] & 0xff);
                }
                if (len < 0 || len > 2 * 1024 * 1024) throw new IOException("Invalid frame size: " + len);
                byte[] mask = null;
                if (masked) {
                    mask = mask4;
                    readFully(in, mask, 0, 4, idle, limitMs);
                }
                int ilen = (int) len;
                if (reuseBinaryBuffer && op == OP_BIN && fin && acc == null) {
                    if (reuseBinBuf == null || reuseBinBuf.length < ilen) {
                        reuseBinBuf = new byte[Math.max(512, ilen)];
                    }
                    readFully(in, reuseBinBuf, 0, ilen, idle, limitMs);
                    if (mask != null) {
                        for (int i = 0; i < ilen; i++) reuseBinBuf[i] ^= mask[i & 3];
                    }
                    lastPayloadLen = ilen;
                    pair[0] = OP_BIN_OBJ;
                    pair[1] = reuseBinBuf;
                    return pair;
                }
                byte[] payload = new byte[ilen];
                readFully(in, payload, 0, ilen, idle, limitMs);
                if (mask != null) {
                    for (int i = 0; i < ilen; i++) payload[i] ^= mask[i & 3];
                }
                if (op >= 8) {
                    lastPayloadLen = ilen;
                    pair[0] = boxedOp(op);
                    pair[1] = payload;
                    return pair;
                }
                if (op != OP_CONT) { firstOp = op; acc = null; }
                if (fin && acc == null) {
                    lastPayloadLen = ilen;
                    pair[0] = boxedOp(op == OP_CONT ? firstOp : op);
                    pair[1] = payload;
                    return pair;
                }
                if (acc == null) acc = new ByteArrayOutputStream();
                if (acc.size() + ilen > 2 * 1024 * 1024) {
                    acc = null;
                    throw new IOException("Fragmented frame too large");
                }
                acc.write(payload, 0, ilen);
                if (fin) {
                    byte[] all = acc.toByteArray();
                    acc = null;
                    lastPayloadLen = all.length;
                    pair[0] = boxedOp(firstOp);
                    pair[1] = all;
                    return pair;
                }
            }
        }
    }

    public static double decodeChannel(Channel c, byte[] data) {
        if (c == null || data == null || c.size < 1 || c.size > 4 || c.offset < 0 || c.offset + c.size > data.length) {
            return Double.NaN;
        }
        int r = 0;
        for (int i = 0; i < c.size; i++) {
            r += (data[c.offset + i] & 0xff) << (i << 3);
        }
        r &= c.mask;
        r >>>= c.shift;
        if (c.signed) {
            if (c.size == 1 && r >= 128) r -= 256;
            else if (c.size == 2 && r >= 32768) r -= 65536;
        }
        return r * c.scale + c.add;
    }

    private static final String[] WKRV_VARS = new String[] {
        "wkrv", "wkrv_2", "wkrv_3", "wkrv_4", "wkrv_5", "wkrv_6", "wkrv_7", "wkrv_8"
    };

    public static ChannelRefs resolveChannelRefs(Hashtable index) {
        ChannelRefs r = new ChannelRefs();
        if (index == null) return r;
        r.pu_w = (Channel) index.get("pu_w");
        r.psrg_w = (Channel) index.get("psrg_w");
        r.psr_w = (Channel) index.get("psr_w");
        r.psrs_w = (Channel) index.get("psrs_w");
        r.pvds_w = (Channel) index.get("pvds_w");
        r.nmot_w = (Channel) index.get("nmot_w");
        r.msdkhfs_w = (Channel) index.get("msdkhfs_w");
        r.gangi = (Channel) index.get("gangi");
        r.gbxStGearLvr = (Channel) index.get("Gbx_stGearLvr");
        r.mapswitch = (Channel) index.get("mapswitch");
        r.ethanolpercent = (Channel) index.get("ethanolpercent");
        r.toel = (Channel) index.get("toel");
        r.tmot = (Channel) index.get("tmot");
        r.tans = (Channel) index.get("tans");
        r.tumc = (Channel) index.get("tumc");
        for (int i = 0; i < 8; i++) {
            r.wkrv[i] = (Channel) index.get(WKRV_VARS[i]);
        }
        r.wkrma = (Channel) index.get("wkrma");
        r.lamsoni_w = (Channel) index.get("lamsoni_w");
        r.lamsoni2_w = (Channel) index.get("lamsoni2_w");
        r.prroh_w = (Channel) index.get("prroh_w");
        r.prroh2_w = (Channel) index.get("prroh2_w");
        r.prsoll_w = (Channel) index.get("prsoll_w");
        r.pbkist_w = (Channel) index.get("pbkist_w");
        r.pbksoll_w = (Channel) index.get("pbksoll_w");
        r.fra_w = (Channel) index.get("fra_w");
        r.fra2_w = (Channel) index.get("fra2_w");
        r.tvldste_w = (Channel) index.get("tvldste_w");
        r.zwist = (Channel) index.get("zwist");
        r.ubsq = (Channel) index.get("ubsq");
        r.ub_w = (Channel) index.get("ub_w");
        r.ubsq_w = (Channel) index.get("ubsq_w");
        r.ub = (Channel) index.get("ub");
        r.rl_w = (Channel) index.get("rl_w");
        r.wdkba = (Channel) index.get("wdkba");
        r.gbxTOilConv = (Channel) index.get("Gbx_tOilConv");
        r.vehVVWhlFrtL = (Channel) index.get("VehV_vWhlFrtL");
        r.vehVVWhlFrtR = (Channel) index.get("VehV_vWhlFrtR");
        r.vehVVWhlRrL = (Channel) index.get("VehV_vWhlRrL");
        r.vehVVWhlRrR = (Channel) index.get("VehV_vWhlRrR");
        r.comALng = (Channel) index.get("Com_aLng");
        r.comPBrk = (Channel) index.get("Com_pBrk");
        r.slip = (Channel) index.get("slip");
        r.tfst = (Channel) index.get("tfst");
        r.tfstvz = (Channel) index.get("tfstvz");
        r.customresult15 = (Channel) index.get("customresult15");
        r.customresult4 = (Channel) index.get("customresult4");
        r.customresult13 = (Channel) index.get("customresult13");
        r.dfesCtMil = (Channel) index.get("DFES_ctMIL");
        r.canMil = (Channel) index.get("CAN_MIL");
        r.wped_w = (Channel) index.get("wped_w");
        r.traTrqGbxPrtLim = (Channel) index.get("Tra_trqGbxPrtLim_mp");
        r.traTrqInMax = (Channel) index.get("Tra_trqInMax_mp");
        r.traTrqPrtIn = (Channel) index.get("Tra_trqPrtIn_mp");
        r.pvdg1_w = (Channel) index.get("pvdg1_w");
        r.rlsol_w = (Channel) index.get("rlsol_w");
        return r;
    }

    public static void populateTelemetry(Hashtable index, byte[][] rasters, TelemetryFrame out) {
        populateTelemetry(resolveChannelRefs(index), rasters, out);
    }

    public static void populateTelemetry(ChannelRefs r, byte[][] rasters, TelemetryFrame out) {
        if (r == null || rasters == null || out == null) return;
        double atm = val(r.pu_w, rasters);
        out.baroHpa = atm;
        double map = val2(r.psrg_w, r.psr_w, rasters);
        // psrs_w = target manifold pressure (matches psrg_w); pvds_w = pre-throttle target fallback
        double tgt = val2(r.psrs_w, r.pvds_w, rasters);
        if (!Double.isNaN(map) && !Double.isNaN(atm)) out.boostPsi = (map - atm) * PSI_PER_HPA;
        if (!Double.isNaN(tgt) && !Double.isNaN(atm)) out.targetBoostPsi = (tgt - atm) * PSI_PER_HPA;

        out.rpm = val(r.nmot_w, rasters);
        double kgh = val(r.msdkhfs_w, rasters);
        if (!Double.isNaN(kgh) && !Double.isNaN(out.rpm)) {
            if (out.rpm < 1200.0 || kgh <= 0.0) {
                out.hp = 0.0;
                out.torqueLbFt = 0.0;
            } else {
                out.hp = (kgh / 3.6) * HP_PER_GPS;
                out.torqueLbFt = out.hp * 5252.0 / out.rpm;
            }
        }

        double g = val(r.gangi, rasters);
        if (!Double.isNaN(g)) out.gear = (int) Math.round(g);
        double glvr = val(r.gbxStGearLvr, rasters);
        if (!Double.isNaN(glvr)) {
            int lvr = (int) Math.round(glvr);
            out.gearLever = lvr;
            out.transManual = (lvr == 14); // 0x0E = Manual (Tiptronic M)
        }
        double m = val(r.mapswitch, rasters);
        if (!Double.isNaN(m)) out.mapSlot = (int) Math.round(m);

        out.ethanolPct = val(r.ethanolpercent, rasters);
        double oilC = val(r.toel, rasters);
        if (!Double.isNaN(oilC)) out.oilTempF = oilC * 1.8 + 32.0;
        double coolC = val(r.tmot, rasters);
        if (!Double.isNaN(coolC)) out.coolantTempF = coolC * 1.8 + 32.0;
        double iatC = val(r.tans, rasters);
        if (!Double.isNaN(iatC)) out.iatF = iatC * 1.8 + 32.0;
        double oatC = val(r.tumc, rasters);
        if (!Double.isNaN(oatC)) out.outsideAirTempF = oatC * 1.8 + 32.0;
        double ambC = !Double.isNaN(oatC) ? oatC : iatC;
        if (!Double.isNaN(atm) && !Double.isNaN(ambC)) {
            double pa = (1013.25 - atm) * 30.0;
            out.densityAltFt = pa + 120.0 * (ambC - (15.0 - 0.002 * pa));
        }

        // 8-cylinder knock retard (wkrv .. wkrv_8)
        double sum = 0.0, worst = Double.NaN;
        int cnt = 0, cyl = 0;
        for (int i = 0; i < 8; i++) {
            double k = val(r.wkrv[i], rasters);
            out.knockCylDeg[i] = Double.isNaN(k) ? Double.NaN : Math.abs(k);
            if (Double.isNaN(k)) continue;
            sum += k;
            cnt++;
            if (Double.isNaN(worst) || Math.abs(k) > Math.abs(worst)) {
                worst = k;
                cyl = i + 1;
            }
        }
        if (cnt > 0) {
            out.knockWorstDeg = worst;
            out.knockWorstCyl = cyl;
        }
        double kAvg = val(r.wkrma, rasters);
        if (!Double.isNaN(kAvg)) {
            out.knockAvgDeg = kAvg;
        } else if (cnt > 0) {
            out.knockAvgDeg = sum / cnt;
        }

        double l1 = val(r.lamsoni_w, rasters);
        double l2 = val(r.lamsoni2_w, rasters);
        if (!Double.isNaN(l1)) out.lambdaB1 = l1;
        if (!Double.isNaN(l2)) out.lambdaB2 = l2;
        double lam = Double.isNaN(l1) ? l2 : (Double.isNaN(l2) ? l1 : Math.max(l1, l2));
        if (!Double.isNaN(lam)) {
            out.lambda = Math.min(lam, 1.99);
            double eth = Double.isNaN(out.ethanolPct) ? 0.0 : out.ethanolPct;
            double stoich = 14.7 - (0.057 * eth);
            out.afr = out.lambda * stoich;
        }

        double h1 = val(r.prroh_w, rasters);
        double h2 = val(r.prroh2_w, rasters);
        if (!Double.isNaN(h1)) out.hpfpB1Mpa = h1;
        if (!Double.isNaN(h2)) out.hpfpB2Mpa = h2;
        out.hpfpMpa = Double.isNaN(h1) ? h2 : (Double.isNaN(h2) ? h1 : Math.min(h1, h2));
        out.hpfpTargetMpa = val(r.prsoll_w, rasters);
        double lpfKpa = val(r.pbkist_w, rasters);
        if (!Double.isNaN(lpfKpa)) out.lpfpBar = lpfKpa / 100.0;
        double lpfTgtKpa = val(r.pbksoll_w, rasters);
        if (!Double.isNaN(lpfTgtKpa)) out.lpfpTargetBar = lpfTgtKpa / 100.0;
        // fra_w / fra2_w on MED17_1_1 (4H0906014L__0005) are multiplicative fuel trims (~1.000 = 0%, 1.12 = +12%)
        double f1 = val(r.fra_w, rasters);
        if (!Double.isNaN(f1)) out.stftB1Pct = (Math.abs(f1) < 3.0) ? (f1 - 1.0) * 100.0 : f1;
        double f2 = val(r.fra2_w, rasters);
        if (!Double.isNaN(f2)) out.stftB2Pct = (Math.abs(f2) < 3.0) ? (f2 - 1.0) * 100.0 : f2;
        out.wgdPct = val(r.tvldste_w, rasters);
        out.ignTimingDeg = val(r.zwist, rasters);
        double bv = val2(r.ubsq, r.ub_w, rasters);
        if (Double.isNaN(bv)) bv = val2(r.ubsq_w, r.ub, rasters);
        out.battVolts = bv;
        out.loadPct = val(r.rl_w, rasters);
        out.throttlePct = val(r.wdkba, rasters);
        double gboxC = val(r.gbxTOilConv, rasters);
        if (!Double.isNaN(gboxC)) out.gearboxOilTempF = gboxC * 1.8 + 32.0;
        out.accelLongMps2 = val(r.comALng, rasters);
        out.brakeMpa = val(r.comPBrk, rasters);
        out.wheelSlipKmh = val(r.slip, rasters);
        out.fuelLevelL = val2(r.tfst, r.tfstvz, rasters);
        double wFl = val(r.vehVVWhlFrtL, rasters);
        double wFr = val(r.vehVVWhlFrtR, rasters);
        double wRl = val(r.vehVVWhlRrL, rasters);
        double wRr = val(r.vehVVWhlRrR, rasters);
        double wSum = 0.0;
        int wCnt = 0;
        double min1 = Double.MAX_VALUE;
        double min2 = Double.MAX_VALUE;
        if (!Double.isNaN(wFl) && wFl >= 0.0) {
            wSum += wFl; wCnt++;
            if (wFl < min1) { min2 = min1; min1 = wFl; } else if (wFl < min2) { min2 = wFl; }
        }
        if (!Double.isNaN(wFr) && wFr >= 0.0) {
            wSum += wFr; wCnt++;
            if (wFr < min1) { min2 = min1; min1 = wFr; } else if (wFr < min2) { min2 = wFr; }
        }
        if (!Double.isNaN(wRl) && wRl >= 0.0) {
            wSum += wRl; wCnt++;
            if (wRl < min1) { min2 = min1; min1 = wRl; } else if (wRl < min2) { min2 = wRl; }
        }
        if (!Double.isNaN(wRr) && wRr >= 0.0) {
            wSum += wRr; wCnt++;
            if (wRr < min1) { min2 = min1; min1 = wRr; } else if (wRr < min2) { min2 = wRr; }
        }
        if (wCnt > 0) {
            out.wheelAvgSpeedMph = (wSum / wCnt) * 0.621371;
            out.calWheelAvgMph = out.wheelAvgSpeedMph;
            out.wheelMin2SpeedMph = ((wCnt >= 2) ? (0.5 * (min1 + min2)) : min1) * 0.621371;
            out.calWheelMin2Mph = out.wheelMin2SpeedMph;
        }
        if (!Double.isNaN(wFl)) {
            out.rawWheelSpeedMph = wFl * 0.621371;
            out.speedMph = out.rawWheelSpeedMph;
        } else if (!Double.isNaN(out.wheelAvgSpeedMph)) {
            out.rawWheelSpeedMph = out.wheelAvgSpeedMph;
            out.speedMph = out.wheelAvgSpeedMph;
        }
        // Custom DS1 safety MIL triggers (customresult15 = MIL Cmd, customresult4/13 = Fuel/Knock Latch, DFES_ctMIL, CAN_MIL)
        double custMil = val(r.customresult15, rasters);
        double fuelLatch = val(r.customresult4, rasters);
        double knockLatch = val(r.customresult13, rasters);
        double dfesMil = val(r.dfesCtMil, rasters);
        double canMil = val(r.canMil, rasters);
        out.celFlash = (!Double.isNaN(custMil) && custMil > 0.5)
                    || (!Double.isNaN(fuelLatch) && fuelLatch > 0.5)
                    || (!Double.isNaN(knockLatch) && knockLatch > 0.5)
                    || (!Double.isNaN(dfesMil) && dfesMil > 0.5)
                    || (!Double.isNaN(canMil) && canMil > 0.5);
        out.pedalPct = val(r.wped_w, rasters);
        out.tcuTrqLimNm = val(r.traTrqGbxPrtLim, rasters);
        out.ecuTrqInMaxNm = val(r.traTrqInMax, rasters);
        out.effTrqLimNm = val(r.traTrqPrtIn, rasters);
        double pvd1 = val(r.pvdg1_w, rasters);
        if (!Double.isNaN(pvd1)) {
            double refAtm = !Double.isNaN(atm) ? atm : 1013.25;
            out.preThrottleBoostPsi = (pvd1 - refAtm) * PSI_PER_HPA;
        }
        out.loadTargetPct = val(r.rlsol_w, rasters);
        out.receivedAtMs = System.currentTimeMillis();
    }

    private static double val(Channel c, byte[][] rasters) {
        if (c == null || rasters == null || c.raster < 0 || c.raster >= rasters.length) return Double.NaN;
        return decodeChannel(c, rasters[c.raster]);
    }

    private static double val2(Channel a, Channel b, byte[][] rasters) {
        double v = val(a, rasters);
        return Double.isNaN(v) ? val(b, rasters) : v;
    }

    public static Hashtable indexChannels(Channel[] channels) {
        Hashtable h = new Hashtable();
        if (channels == null) return h;
        for (int i = channels.length - 1; i >= 0; i--) {
            if (channels[i].var != null && channels[i].var.length() > 0) {
                h.put(channels[i].var, channels[i]);
            }
        }
        return h;
    }

    /**
     * Streaming zero-DOM parser for DS1 channel layout arrays ([{...}, ...]) so
     * IBM J9's 13 MB heap never spikes allocating thousands of intermediate Hashtables.
     */
    public static Channel[] parseChannelLayout(String jsonText) {
        if (jsonText == null || jsonText.length() < 2) return null;
        int[] at = { 0 };
        skipWs(jsonText, at);
        if (at[0] >= jsonText.length() || jsonText.charAt(at[0]) != '[') return null;
        at[0]++;
        skipWs(jsonText, at);
        if (at[0] >= jsonText.length() || jsonText.charAt(at[0]) == ']') return null;

        Vector list = new Vector(256);
        boolean sawByteOffset = false;
        while (at[0] < jsonText.length()) {
            skipWs(jsonText, at);
            if (at[0] >= jsonText.length()) break;
            char ch = jsonText.charAt(at[0]);
            if (ch == ']') break;
            if (ch == ',') { at[0]++; continue; }
            if (ch != '{') {
                Object skipped = parseVal(jsonText, at);
                continue;
            }
            at[0]++;
            Channel c = new Channel();
            boolean hasByteOff = false;
            skipWs(jsonText, at);
            if (at[0] < jsonText.length() && jsonText.charAt(at[0]) == '}') {
                at[0]++;
            } else {
                while (at[0] < jsonText.length()) {
                    skipWs(jsonText, at);
                    if (at[0] >= jsonText.length()) break;
                    if (jsonText.charAt(at[0]) == '}') { at[0]++; break; }
                    String k = parseStr(jsonText, at);
                    skipWs(jsonText, at);
                    if (at[0] >= jsonText.length() || jsonText.charAt(at[0]++) != ':') {
                        throw new IllegalArgumentException(":");
                    }
                    Object val = parseVal(jsonText, at);
                    if ("var".equals(k)) c.var = asStr(val);
                    else if ("name".equals(k)) c.name = asStr(val);
                    else if ("metric_unit".equals(k)) c.unit = asStr(val).trim();
                    else if ("raster".equals(k)) c.raster = (int) asNum(val, 0);
                    else if ("byte_offset".equals(k)) { c.offset = (int) asNum(val, 0); hasByteOff = true; }
                    else if ("byte_size".equals(k)) c.size = (int) asNum(val, 1);
                    else if ("bit_mask".equals(k)) c.mask = (int) (long) asNum(val, 4294967295.0);
                    else if ("bit_offset".equals(k)) c.shift = (int) asNum(val, 0);
                    else if ("signed".equals(k)) c.signed = asNum(val, 0) != 0;
                    else if ("metric_scaler".equals(k)) c.scale = asNum(val, 1.0);
                    else if ("metric_offset".equals(k)) c.add = asNum(val, 0.0);
                    else if ("metric_format".equals(k)) c.format = (int) asNum(val, 0);
                    skipWs(jsonText, at);
                    if (at[0] < jsonText.length()) {
                        char d = jsonText.charAt(at[0]++);
                        if (d == '}') break;
                        if (d != ',') throw new IllegalArgumentException(",");
                    }
                }
            }
            if (hasByteOff) sawByteOffset = true;
            if (c.var.length() == 0) {
                int p = c.name.lastIndexOf('(');
                if (p > 0 && c.name.endsWith(")")) {
                    c.var = c.name.substring(p + 1, c.name.length() - 1);
                }
            }
            list.addElement(c);
        }
        if (!sawByteOffset || list.size() == 0) return null;
        Channel[] out = new Channel[list.size()];
        list.copyInto(out);
        return out;
    }

    // Minimal Java 1.4 JSON parser
    public static Object parseJson(String s) {
        int[] at = { 0 };
        return parseVal(s, at);
    }

    private static void skipWs(String s, int[] at) {
        while (at[0] < s.length() && s.charAt(at[0]) <= ' ') at[0]++;
    }

    private static Object parseVal(String s, int[] at) {
        skipWs(s, at);
        if (at[0] >= s.length()) throw new IllegalArgumentException("EOF");
        char c = s.charAt(at[0]);
        if (c == '{') {
            Hashtable h = new Hashtable();
            at[0]++;
            skipWs(s, at);
            if (s.charAt(at[0]) == '}') { at[0]++; return h; }
            while (true) {
                skipWs(s, at);
                String k = parseStr(s, at);
                skipWs(s, at);
                if (s.charAt(at[0]++) != ':') throw new IllegalArgumentException(":");
                h.put(k, parseVal(s, at));
                skipWs(s, at);
                char d = s.charAt(at[0]++);
                if (d == '}') return h;
                if (d != ',') throw new IllegalArgumentException(",");
            }
        }
        if (c == '[') {
            Vector v = new Vector();
            at[0]++;
            skipWs(s, at);
            if (s.charAt(at[0]) == ']') { at[0]++; return v; }
            while (true) {
                v.addElement(parseVal(s, at));
                skipWs(s, at);
                char d = s.charAt(at[0]++);
                if (d == ']') return v;
                if (d != ',') throw new IllegalArgumentException(",");
            }
        }
        if (c == '"') return parseStr(s, at);
        if (s.startsWith("true", at[0])) { at[0] += 4; return Boolean.TRUE; }
        if (s.startsWith("false", at[0])) { at[0] += 5; return Boolean.FALSE; }
        if (s.startsWith("null", at[0])) { at[0] += 4; return null; }
        if (s.startsWith("NaN", at[0])) { at[0] += 3; return new Double(Double.NaN); }
        int b = at[0];
        while (at[0] < s.length() && "+-0123456789.eE".indexOf(s.charAt(at[0])) >= 0) at[0]++;
        if (b == at[0]) { at[0]++; return null; }
        try {
            return new Double(Double.parseDouble(s.substring(b, at[0])));
        } catch (NumberFormatException nfe) {
            return new Double(0.0);
        }
    }

    private static String parseStr(String s, int[] at) {
        if (s.charAt(at[0]++) != '"') throw new IllegalArgumentException("\"");
        StringBuffer sb = new StringBuffer();
        while (true) {
            char c = s.charAt(at[0]++);
            if (c == '"') return sb.toString();
            if (c != '\\') { sb.append(c); continue; }
            char e = s.charAt(at[0]++);
            if (e == 'n') sb.append('\n');
            else if (e == 'r') sb.append('\r');
            else if (e == 't') sb.append('\t');
            else if (e == 'u') {
                sb.append((char) Integer.parseInt(s.substring(at[0], at[0] + 4), 16));
                at[0] += 4;
            } else sb.append(e);
        }
    }

    private static String asStr(Object o) { return (o instanceof String) ? (String) o : ""; }
    private static double asNum(Object o, double def) { return (o instanceof Double) ? ((Double) o).doubleValue() : def; }

    public static byte[] ascii(String s) {
        byte[] b = new byte[s.length()];
        for (int i = 0; i < b.length; i++) b[i] = (byte) s.charAt(i);
        return b;
    }

    public static String utf8(byte[] b, int off, int len) {
        try { return new String(b, off, len, "UTF-8"); } catch (Throwable t) { return new String(b, off, len); }
    }

    public static String base64(byte[] b) {
        String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuffer sb = new StringBuffer();
        for (int i = 0; i < b.length; i += 3) {
            int n = ((b[i] & 0xff) << 16)
                  | ((i + 1 < b.length) ? ((b[i + 1] & 0xff) << 8) : 0)
                  | ((i + 2 < b.length) ? (b[i + 2] & 0xff) : 0);
            sb.append(alpha.charAt((n >> 18) & 63));
            sb.append(alpha.charAt((n >> 12) & 63));
            sb.append(i + 1 < b.length ? alpha.charAt((n >> 6) & 63) : '=');
            sb.append(i + 2 < b.length ? alpha.charAt(n & 63) : '=');
        }
        return sb.toString();
    }
}
