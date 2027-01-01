import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Patches genuine stock K0942_3 / K0942_4 HMISystemD4 strings_*.data tables so ONLY exact
 * "Audi connect" becomes "DS1 Gauges", recalculating u32 BE offsets cleanly and
 * verifying every other string in the 414-entry table remains byte-identical.
 */
public final class PatchStringsData {
    private static final int EXPECTED_ENTRY_COUNT = 414;
    private static final int MAIN_MENU_SLOT_INDEX = 126;

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("Usage: PatchStringsData <stockDir> <stageRootDir>");
            System.exit(1);
        }
        File stockDir = new File(args[0]);
        if (!stockDir.isDirectory()) {
            throw new IllegalStateException("Stock strings directory not found: " + stockDir.getPath());
        }
        File[] allFiles = stockDir.listFiles();
        ArrayList matched = new ArrayList();
        if (allFiles != null) {
            for (int i = 0; i < allFiles.length; i++) {
                File f = allFiles[i];
                if (!f.isFile()) continue;
                String name = f.getName();
                if (name.startsWith("strings_") && name.endsWith(".data")) {
                    matched.add(name);
                }
            }
        }
        if (matched.isEmpty()) {
            throw new IllegalStateException("No strings_*.data files found in " + stockDir.getPath());
        }
        String[] localeFiles = (String[]) matched.toArray(new String[matched.size()]);
        Arrays.sort(localeFiles);

        File outDir = new File(new File(args[1], "resources"), "HMISystemD4");
        if (!outDir.exists()) outDir.mkdirs();

        for (int i = 0; i < localeFiles.length; i++) {
            File src = new File(stockDir, localeFiles[i]);
            File dst = new File(outDir, localeFiles[i]);
            patchAndVerifyOne(src, dst);
        }
        System.out.println("PATCH_STRINGS_DATA_OK files=" + localeFiles.length);
    }

    private static void patchAndVerifyOne(File src, File dst) throws IOException {
        byte[] origBytes = readAll(src);
        byte[][] origEntries = parseTable(origBytes);
        if (origEntries.length != EXPECTED_ENTRY_COUNT) {
            throw new IllegalStateException("Expected " + EXPECTED_ENTRY_COUNT + " entries in "
                    + src.getName() + ", found " + origEntries.length);
        }
        byte[] needle = "Audi connect".getBytes("UTF-8");
        byte[] repl = "DS1 Gauges".getBytes("UTF-8");

        if (!bytesEqual(origEntries[MAIN_MENU_SLOT_INDEX], needle)) {
            throw new IllegalStateException("Expected 'Audi connect' at index " + MAIN_MENU_SLOT_INDEX
                    + " in " + src.getName());
        }

        byte[][] nextEntries = new byte[origEntries.length][];
        System.arraycopy(origEntries, 0, nextEntries, 0, origEntries.length);
        nextEntries[MAIN_MENU_SLOT_INDEX] = repl;

        byte[] outBytes = encodeTable(nextEntries);
        FileOutputStream fos = new FileOutputStream(dst);
        try {
            fos.write(outBytes);
        } finally {
            fos.close();
        }

        byte[][] checkEntries = parseTable(readAll(dst));
        if (checkEntries.length != origEntries.length) {
            throw new IllegalStateException("Entry count mismatch in " + dst.getName());
        }
        int diffs = 0;
        for (int i = 0; i < checkEntries.length; i++) {
            if (!bytesEqual(checkEntries[i], origEntries[i])) {
                diffs++;
                if (i != MAIN_MENU_SLOT_INDEX || !bytesEqual(checkEntries[i], repl)) {
                    throw new IllegalStateException("Unexpected string change at index " + i + " in " + dst.getName());
                }
            }
        }
        if (diffs != 1) {
            throw new IllegalStateException("Expected exactly 1 changed string in " + dst.getName() + ", got " + diffs);
        }
    }

    public static byte[][] parseTable(byte[] data) throws IOException {
        if (data.length < 8) throw new IOException("String table too short: " + data.length);
        DataInputStream din = new DataInputStream(new java.io.ByteArrayInputStream(data));
        int count = din.readInt();
        if (count <= 0 || count > 20000) throw new IOException("Bad string count: " + count);
        int base = 4 + 4 * (count + 1);
        if (data.length < base) throw new IOException("Truncated offset table");
        int[] offs = new int[count + 1];
        for (int i = 0; i <= count; i++) {
            offs[i] = din.readInt();
        }
        if (offs[0] != 0 || base + offs[count] != data.length) {
            throw new IOException("Invalid offset table bounds: offs[0]=" + offs[0]
                    + " total=" + (base + offs[count]) + " len=" + data.length);
        }
        byte[][] out = new byte[count][];
        for (int i = 0; i < count; i++) {
            int s = offs[i];
            int e = offs[i + 1];
            if (e < s || base + e > data.length) throw new IOException("Corrupt offset at " + i);
            byte[] item = new byte[e - s];
            System.arraycopy(data, base + s, item, 0, item.length);
            out[i] = item;
        }
        return out;
    }

    private static byte[] encodeTable(byte[][] entries) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(bos);
        dos.writeInt(entries.length);
        int off = 0;
        for (int i = 0; i < entries.length; i++) {
            dos.writeInt(off);
            off += entries[i].length;
        }
        dos.writeInt(off);
        for (int i = 0; i < entries.length; i++) {
            dos.write(entries[i]);
        }
        dos.flush();
        return bos.toByteArray();
    }

    private static boolean bytesEqual(byte[] a, byte[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    private static byte[] readAll(File f) throws IOException {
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
}
