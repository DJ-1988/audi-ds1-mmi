import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Exact POSIX.2 cksum utility (polynomial 0x04C11DB7, MSB-first, length octets appended)
 * used by QNX cksum in MMI 3G+ run.sh verify_manifest.
 */
public final class PosixCksum {
    private static final long[] TABLE = new long[256];

    static {
        for (int i = 0; i < 256; i++) {
            long crc = ((long) i) << 24;
            for (int j = 0; j < 8; j++) {
                if ((crc & 0x80000000L) != 0L) {
                    crc = ((crc << 1) ^ 0x04C11DB7L) & 0xFFFFFFFFL;
                } else {
                    crc = (crc << 1) & 0xFFFFFFFFL;
                }
            }
            TABLE[i] = crc;
        }
    }

    public static long[] cksumFile(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        long crc = 0L;
        long totalLen = 0L;
        byte[] buf = new byte[8192];
        try {
            int n;
            while ((n = in.read(buf)) >= 0) {
                totalLen += n;
                for (int i = 0; i < n; i++) {
                    int b = buf[i] & 0xFF;
                    crc = ((crc << 8) ^ TABLE[(int) (((crc >>> 24) ^ b) & 0xFFL)]) & 0xFFFFFFFFL;
                }
            }
        } finally {
            in.close();
        }
        long len = totalLen;
        while (len != 0L) {
            int b = (int) (len & 0xFFL);
            crc = ((crc << 8) ^ TABLE[(int) (((crc >>> 24) ^ b) & 0xFFL)]) & 0xFFFFFFFFL;
            len >>>= 8;
        }
        crc = (~crc) & 0xFFFFFFFFL;
        return new long[] { crc, totalLen };
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--verify".equals(args[0])) {
            long[] res = cksumFile(new File(args[1]));
            System.out.println(res[0] + " " + res[1]);
            return;
        }
        if (args.length == 3 && "--rebuild".equals(args[0])) {
            File payDir = new File(args[1]);
            File manifestOut = new File(args[2]);
            java.util.Vector entries = new java.util.Vector();
            collectFiles(payDir, "", entries);
            // Simple insertion sort for deterministic manifest order
            for (int i = 1; i < entries.size(); i++) {
                String cur = (String) entries.elementAt(i);
                int j = i - 1;
                while (j >= 0 && ((String) entries.elementAt(j)).compareTo(cur) > 0) {
                    entries.setElementAt(entries.elementAt(j), j + 1);
                    j--;
                }
                entries.setElementAt(cur, j + 1);
            }
            StringBuffer sb = new StringBuffer();
            for (int i = 0; i < entries.size(); i++) {
                String rel = (String) entries.elementAt(i);
                long[] sum = cksumFile(new File(payDir, rel));
                sb.append(sum[0]).append(' ').append(sum[1]).append(' ').append(rel).append('\n');
            }
            FileOutputStream out = new FileOutputStream(manifestOut);
            try {
                out.write(sb.toString().getBytes("ISO-8859-1"));
            } finally {
                out.close();
            }
            System.out.println("MANIFEST_REBUILT_ENTRIES=" + entries.size());
            return;
        }
        if (args.length != 3) {
            System.err.println("Usage: PosixCksum <manifest.txt> <relEntry> <targetFile>");
            System.exit(1);
        }
        File manifestFile = new File(args[0]);
        String relEntry = args[1];
        File targetFile = new File(args[2]);

        long[] sum = cksumFile(targetFile);
        String newLine = sum[0] + " " + sum[1] + " " + relEntry;

        String raw = readText(manifestFile);
        String[] lines = splitLines(raw);
        StringBuffer sb = new StringBuffer();
        boolean replaced = false;
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i];
            if (ln.length() == 0) continue;
            if (ln.endsWith(" " + relEntry)) {
                sb.append(newLine).append('\n');
                replaced = true;
            } else {
                sb.append(ln).append('\n');
            }
        }
        if (!replaced) {
            throw new IllegalStateException("Manifest entry not found: " + relEntry);
        }
        FileOutputStream out = new FileOutputStream(manifestFile);
        try {
            out.write(sb.toString().getBytes("ISO-8859-1"));
        } finally {
            out.close();
        }
        System.out.println("MANIFEST_UPDATED=" + newLine);
    }

    private static void collectFiles(File dir, String prefix, java.util.Vector out) {
        File[] list = dir.listFiles();
        if (list == null) return;
        for (int i = 0; i < list.length; i++) {
            File f = list[i];
            String rel = prefix.length() == 0 ? f.getName() : (prefix + "/" + f.getName());
            if (f.isDirectory()) {
                collectFiles(f, rel, out);
            } else if (!"manifest.txt".equals(rel)) {
                out.addElement(rel);
            }
        }
    }

    private static String readText(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "ISO-8859-1");
        } finally {
            in.close();
        }
    }

    private static String[] splitLines(String s) {
        java.util.Vector v = new java.util.Vector();
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\n' || ch == '\r') {
                if (i > start) v.addElement(s.substring(start, i));
                start = i + 1;
            }
        }
        if (start < s.length()) v.addElement(s.substring(start));
        String[] out = new String[v.size()];
        v.copyInto(out);
        return out;
    }
}
