import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Harman MMI 3G / 3G+ copie_scr.sh symmetric PRNG XOR cipher (seed 0x001be3ac).
 * Usage:
 *   EncodeCopieScr --encode <inPlain.sh> <outCopieScr.sh>
 *   EncodeCopieScr --verify <inPlain.sh> <inCopieScr.sh>
 */
public final class EncodeCopieScr {
    private static final int SEED_INIT = 0x001be3ac;

    private int seed = SEED_INIT;

    private int nextRand() {
        int r0 = seed;
        int r1 = (seed >>> 1) | (seed << 31);
        int r3 = ((r1 >>> 16) & 0xFF) + r1;
        r1 = (((r3 >>> 8) & 0xFF) << 16);
        r3 = r3 - r1;
        seed = r3;
        return r0;
    }

    public byte[] transform(byte[] in) {
        seed = SEED_INIT;
        nextRand(); // First call discarded per MMI3G proc_scriptlauncher
        byte[] out = new byte[in.length];
        for (int i = 0; i < in.length; i++) {
            int k = nextRand() & 0xFF;
            out[i] = (byte) ((in[i] & 0xFF) ^ k);
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: EncodeCopieScr --encode|--verify <plain> <encoded>");
            System.exit(1);
        }
        byte[] plain = readBytes(new File(args[1]));
        EncodeCopieScr cipher = new EncodeCopieScr();
        if ("--encode".equals(args[0])) {
            byte[] enc = cipher.transform(plain);
            writeBytes(new File(args[2]), enc);
            byte[] check = new EncodeCopieScr().transform(enc);
            assertEqualBytes(plain, check, "encode round-trip");
            System.out.println("ENCODE_COPIE_SCR_OK bytes=" + enc.length);
            return;
        }
        if ("--verify".equals(args[0])) {
            byte[] enc = readBytes(new File(args[2]));
            byte[] dec = cipher.transform(enc);
            assertEqualBytes(plain, dec, "verify round-trip");
            System.out.println("VERIFY_COPIE_SCR_OK bytes=" + dec.length);
            return;
        }
        throw new IllegalArgumentException("Unknown mode: " + args[0]);
    }

    private static void assertEqualBytes(byte[] a, byte[] b, String tag) {
        if (a.length != b.length) {
            throw new IllegalStateException(tag + " length mismatch: " + a.length + " vs " + b.length);
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                throw new IllegalStateException(tag + " byte mismatch at " + i);
            }
        }
    }

    private static byte[] readBytes(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) >= 0) bos.write(buf, 0, r);
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeBytes(File f, byte[] data) throws IOException {
        File p = f.getParentFile();
        if (p != null && !p.exists()) p.mkdirs();
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }
}
