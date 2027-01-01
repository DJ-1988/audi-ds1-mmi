import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Generates clean 800x480 "DS1 Gauges Installer" PNG screens for dist/SD1/lib & dist/SD2/lib,
 * OEM Main Menu gauge icons (HMISystemD4/9088..9090.png), and 1:1 DS1 .har metallic dial
 * & bottom bar assets (shared/images/a8d4/*.png).
 */
public final class GenerateInstallerScreens {
    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--menu-icons".equals(args[0])) {
            File iconDir = new File(args[1]);
            if (!iconDir.exists()) iconDir.mkdirs();
            renderMenuGaugeIcon(new File(iconDir, "9088.png"), false, false);
            renderMenuGaugeIcon(new File(iconDir, "9089.png"), false, true);
            renderMenuGaugeIcon(new File(iconDir, "9090.png"), true, false);
            System.out.println("GENERATED_MENU_GAUGE_ICONS_OK");
            return;
        }
        if (args.length == 2 && "--web-icons".equals(args[0])) {
            File webDir = new File(args[1]);
            if (!webDir.exists()) webDir.mkdirs();
            renderWebAppIcon(new File(webDir, "ds1-icon-48.png"), 48);
            renderWebAppIcon(new File(webDir, "ds1-icon-180.png"), 180);
            renderWebAppIcon(new File(webDir, "ds1-icon-192.png"), 192);
            renderWebAppIcon(new File(webDir, "ds1-icon-512.png"), 512);
            System.out.println("GENERATED_WEB_APP_ICONS_OK");
            return;
        }
        if (args.length == 2 && "--sd2-step2".equals(args[0])) {
            File outDir = new File(args[1]);
            if (!outDir.exists()) outDir.mkdirs();
            render(new File(outDir, "step2.png"), "DS1 Gauges Rescue Card",
                    "Rescue Rollback Complete",
                    "Remove SD2 rescue card, then 3-finger reboot:",
                    "Hold TONE + Center Knob + Top-Right Softkey, then release.",
                    new Color(0x10, 0xB9, 0x81));
            System.out.println("GENERATED_SD2_STEP2_OK");
            return;
        }
        if (args.length == 3 && "--ds1-assets".equals(args[0])) {
            File srcAssetsDir = new File(args[1]);
            File outDir = new File(args[2]);
            if (!outDir.exists()) outDir.mkdirs();
            renderDs1UiAssets(srcAssetsDir, outDir);
            System.out.println("GENERATED_DS1_UI_ASSETS_OK");
            return;
        }
        if (args.length != 1) {
            System.err.println("Usage: GenerateInstallerScreens <libDir> | --menu-icons <HMISystemD4Dir> | --ds1-assets <srcDir> <outDir>");
            System.exit(1);
        }
        File dir = new File(args[0]);
        if (!dir.exists()) dir.mkdirs();

        render(new File(dir, "step1.png"), "DS1 Gauges Installer",
                "Installing DS1 Gauges...",
                "Copying files in background - wait for Complete screen.",
                "Do not remove SD card or turn off ignition.",
                new Color(0x38, 0xBD, 0xF8));

        render(new File(dir, "step2.png"), "DS1 Gauges Installer",
                "Operation Complete",
                "Remove install SD; insert blank SD for logs when ready.",
                "3-finger reboot: TONE + Center Knob + Top-Right Softkey",
                new Color(0x10, 0xB9, 0x81));

        render(new File(dir, "already.png"), "DS1 Gauges Installer",
                "Already Installed & Up To Date",
                "No changes were needed on this MMI.",
                "Install SD safe to remove; use blank SD for logs.",
                new Color(0x38, 0xBD, 0xF8));

        render(new File(dir, "failed.png"), "DS1 Gauges Installer",
                "Installer Stopped Safely",
                "Factory MMI remains untouched.",
                "Check install-log.txt or rescue-log.txt on this SD card.",
                new Color(0xEF, 0x44, 0x44));

        render(new File(dir, "wrong_hw.png"), "DS1 Gauges Installer",
                "Incompatible Vehicle / MMI",
                "Requires Audi D4/C7 MMI 3G+ (US or EU/RoW).",
                "Factory MMI untouched. Check install-log.txt on SD.",
                new Color(0xDC, 0x26, 0x26));

        render(new File(dir, "wrong_fw.png"), "DS1 Gauges Installer",
                "MMI Firmware Update Required",
                "Unsupported MMI 3G+ firmware train detected.",
                "Requires US K0942_3 or EU/RoW K0942_4 firmware.",
                new Color(0xF5, 0x9E, 0x0B));

        System.out.println("GENERATED_INSTALLER_PNGS_OK");
    }

    private static void render(File out, String title, String headline, String line1, String line2, Color accent) throws Exception {
        int w = 800, h = 480;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            g.setColor(new Color(0x0A, 0x0D, 0x12));
            g.fillRect(0, 0, w, h);

            // Top accent bar
            g.setColor(accent);
            g.fillRect(0, 0, w, 6);

            // Center card
            g.setColor(new Color(0x13, 0x19, 0x22));
            g.fillRoundRect(70, 90, 660, 300, 18, 18);
            g.setColor(new Color(0x28, 0x32, 0x44));
            g.drawRoundRect(70, 90, 660, 300, 18, 18);

            // Title badge
            drawCentered(g, title, new Font("SansSerif", Font.BOLD, 24), new Color(0xEF, 0x44, 0x44), w, 145);
            // Divider
            g.setColor(new Color(0x28, 0x32, 0x44));
            g.fillRect(140, 165, 520, 2);

            drawCentered(g, headline, new Font("SansSerif", Font.BOLD, 34), new Color(0xF1, 0xF5, 0xF9), w, 232);
            drawCentered(g, line1, new Font("SansSerif", Font.PLAIN, 20), new Color(0xCB, 0xD5, 0xE1), w, 290);
            drawCentered(g, line2, new Font("SansSerif", Font.BOLD, 19), accent, w, 336);
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", out);
    }

    private static void drawCentered(Graphics2D g, String text, Font font, Color c, int w, int y) {
        g.setFont(font);
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics();
        int x = (w - fm.stringWidth(text)) / 2;
        g.drawString(text, x, y);
    }

    /**
     * Generates 69x65 RGBA32 PNGs matching factory Gen-2 HMISystemD4/{9088,9089,9090}.png
     * (normal, dim/unfocused, and highlighted states of the OEM Main Menu carousel slot).
     */
    private static void renderMenuGaugeIcon(File out, boolean highlighted, boolean dimState) throws Exception {
        int w = 69, h = 65;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setComposite(java.awt.AlphaComposite.Clear);
            g.fillRect(0, 0, w, h);
            g.setComposite(java.awt.AlphaComposite.SrcOver);

            float cx = w * 0.5f;
            float cy = h * 0.5f + 1.0f;
            float rOuter = 27.0f;
            float rBezel = 24.5f;
            float rArc = 20.0f;

            // [MENU_ICON_RED_FILL] Dial backing: glowing crimson interior on 9090.png (highlighted), dark dial otherwise
            if (highlighted) {
                java.awt.RadialGradientPaint redGlow = new java.awt.RadialGradientPaint(
                        new java.awt.geom.Point2D.Float(cx, cy), rOuter,
                        new float[] { 0.0f, 0.72f, 1.0f },
                        new Color[] { new Color(224, 34, 30, 245), new Color(175, 16, 18, 245), new Color(96, 8, 12, 240) });
                g.setPaint(redGlow);
            } else {
                g.setColor(new Color(12, 15, 22, 235));
            }
            g.fillOval(Math.round(cx - rOuter), Math.round(cy - rOuter), Math.round(rOuter * 2), Math.round(rOuter * 2));

            // Keep white/silver gauge outline ring & tick lines crisp white even when highlighted
            Color rimColor = highlighted
                    ? new Color(246, 248, 252, 255)
                    : (dimState ? new Color(190, 198, 210, 235) : new Color(242, 246, 250, 255));
            g.setColor(rimColor);
            g.setStroke(new java.awt.BasicStroke(highlighted ? 2.8f : 2.6f));
            g.drawOval(Math.round(cx - rBezel), Math.round(cy - rBezel), Math.round(rBezel * 2), Math.round(rBezel * 2));

            // Inner boost sweep arc (crisp white-silver on highlighted red fill so it stays readable; Audi Red on 9088/9089)
            Color arcColor = highlighted ? new Color(255, 215, 212, 245) : new Color(224, 34, 30, 240);
            g.setColor(arcColor);
            g.setStroke(new java.awt.BasicStroke(2.6f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g.drawArc(Math.round(cx - rArc), Math.round(cy - rArc), Math.round(rArc * 2), Math.round(rArc * 2), 20, 200);

            // Clean radial tick marks around top half (all white on highlighted icon)
            g.setStroke(new java.awt.BasicStroke(1.6f));
            for (int i = 0; i <= 6; i++) {
                double ang = (0.78 * Math.PI) + (i / 6.0) * (1.44 * Math.PI);
                g.setColor((i >= 5 && !highlighted) ? arcColor : rimColor);
                float r1 = rBezel - 2.2f;
                float r2 = rBezel - 5.8f;
                g.drawLine(Math.round(cx + (float) (Math.cos(ang) * r1)), Math.round(cy + (float) (Math.sin(ang) * r1)),
                        Math.round(cx + (float) (Math.cos(ang) * r2)), Math.round(cy + (float) (Math.sin(ang) * r2)));
            }

            // Needle pointing into boost (~2 o'clock) + center cap (white needle on red interior, red needle on dark interior)
            double na = -0.35;
            g.setColor(highlighted ? new Color(255, 255, 255, 255) : new Color(235, 36, 32, 255));
            g.setStroke(new java.awt.BasicStroke(2.6f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g.drawLine(Math.round(cx - (float) (Math.cos(na) * 4.0)), Math.round(cy - (float) (Math.sin(na) * 4.0)),
                    Math.round(cx + (float) (Math.cos(na) * (rArc - 2.0f))), Math.round(cy + (float) (Math.sin(na) * (rArc - 2.0f))));
            g.setColor(rimColor);
            g.fillOval(Math.round(cx - 3.5f), Math.round(cy - 3.5f), 7, 7);
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", out);
    }

    /** Generates baked 1:1 DS1 .har metallic dial plates & shrunk 38px bottom bar PNGs. */
    private static void renderDs1UiAssets(File srcDir, File outDir) throws Exception {
        BufferedImage thermIcon = ImageIO.read(new File(srcDir, "iat_gol.png"));
        BufferedImage ethIcon = ImageIO.read(new File(srcDir, "eth.png"));

        // 1. DS1 Bottom Bar (800x38) with baked air/eth/gear icons
        BufferedImage bar = new BufferedImage(800, 38, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gb = bar.createGraphics();
        try {
            gb.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            gb.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            gb.setPaint(new LinearGradientPaint(0, 0, 800, 0,
                    new float[] { 0f, 0.222f, 0.5f, 0.782f, 1f },
                    new Color[] { new Color(0x1A, 0x1A, 0x1A), new Color(0x2D, 0x2D, 0x2D),
                                  new Color(0x50, 0x50, 0x50), new Color(0x2D, 0x2D, 0x2D), new Color(0x1A, 0x1A, 0x1A) }));
            gb.fillRect(0, 0, 800, 38);
            gb.setColor(new Color(0x22, 0x22, 0x22));
            gb.fillRect(0, 0, 800, 1);

            float sy = 38.0f / 50.0f;
            Path2D.Float trap = new Path2D.Float();
            trap.moveTo(187.014f, 11.9842f * sy);
            trap.curveTo(190.813f, 7.55124f * sy, 196.36f, 5f * sy, 202.199f, 5f * sy);
            trap.lineTo(597.801f, 5f * sy);
            trap.curveTo(603.64f, 5f * sy, 609.187f, 7.55125f * sy, 612.986f, 11.9842f * sy);
            trap.lineTo(637f, 38f);
            trap.lineTo(163f, 38f);
            trap.closePath();
            gb.setPaint(new LinearGradientPaint(637f, 5f * sy, 163f, 38f,
                    new float[] { 0f, 0.495f, 1f },
                    new Color[] { new Color(0x06, 0x06, 0x06), new Color(0x1B, 0x1B, 0x1B), new Color(0x06, 0x06, 0x06) }));
            gb.fill(trap);

            BufferedImage thermSilver = tintGreyIcon(thermIcon, 170);
            BufferedImage ethSilver = tintEthIcon(ethIcon);
            gb.drawImage(thermSilver, 55, 8, 22, 22, null);   // air therm (#log-iat left:55)
            gb.drawImage(ethSilver, 536, 9, 21, 21, null);     // ethanol corn symmetrical to DA
            gb.drawImage(thermSilver, 680, 8, 22, 22, null);  // gear therm (#log-gol left:680)
        } finally {
            gb.dispose();
        }
        ImageIO.write(bar, "png", new File(outDir, "bottom_bar_ds1.png"));

        // 2. Main Boost Big Dial plate (300x300, r=147 with fixed rWell=83 on #000000)
        renderBigDialPlate(new File(outDir, "big_dial_ds1.png"), 300, 147, 83);

        // 3. Mini Gauge Dial plates: 4-gauge (140x140, r=68, rTrack=64, rCenter=50) & matching-style 6-gauge (116x116, r=56, rTrack=52, rCenter=41)
        renderMiniDialPlate(new File(outDir, "mini_dial_ds1.png"), 140, 68, 1.0f, 64, 50);
        renderMiniDialPlate(new File(outDir, "mini_dial_6_ds1.png"), 116, 56, 1.0f, 52, 41);

        // 4. MAP Select Circular Dial plates (134x134, r=65 on #000000: bright & dimmed inactive)
        renderMiniDialPlate(new File(outDir, "map_dial_ds1.png"), 134, 65, 1.0f, -1, -1);
        renderMiniDialPlate(new File(outDir, "map_dial_dim_ds1.png"), 134, 65, 0.72f, -1, -1);

        // 5. Fast & Furious centered "Warning!!! / Danger to Manifold" overlay (568x300, ~50% screen)
        renderDangerManifoldPopup(new File(outDir, "danger_manifold_ds1.png"), 568, 300);

        // 6. Dual sequential shift-light pre-baked 800x28 plates (2C, 2E bg+fg, 2F bg+fg, Classic F1)
        renderShiftLightPlates(outDir);
    }

    private static void renderShiftLightPlates(File outDir) throws Exception {
        final int w = 800;
        final int h = 28;

        // Style 2C: Unitronic 16-blade unlit dark sockets (x=18, y=3, w=764, h=22, perSide=8, skew=0.65, gap=3.0, centerGap=6)
        BufferedImage img2c = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2c = img2c.createGraphics();
        try {
            setupShiftGraphics(g2c, w, h);
            drawSlantedStripPlate(g2c, 18, 3, 764, 22, 8, 0.65, 3.0, 6, false, false);
        } finally {
            g2c.dispose();
        }
        ImageIO.write(img2c, "png", new File(outDir, "shift_2c_bg_ds1.png"));

        // Style 2E: Audi S-line 16-rhombus dark gunmetal inlay background & brushed-silver bevel foreground overlay
        BufferedImage img2eBg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2eb = img2eBg.createGraphics();
        try {
            setupShiftGraphics(g2eb, w, h);
            drawSlantedStripPlate(g2eb, 20, 3, 760, 21, 8, 0.56, 3.6, 10, true, false);
        } finally {
            g2eb.dispose();
        }
        ImageIO.write(img2eBg, "png", new File(outDir, "shift_2e_bg_ds1.png"));

        BufferedImage img2eFg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2ef = img2eFg.createGraphics();
        try {
            setupShiftGraphics(g2ef, w, h);
            drawSlantedStripPlate(g2ef, 20, 3, 760, 21, 8, 0.56, 3.6, 10, false, true);
        } finally {
            g2ef.dispose();
        }
        ImageIO.write(img2eFg, "png", new File(outDir, "shift_2e_fg_ds1.png"));

        // Style 2F: Audi S-line tapered 18-blade wing bg (with silver outer carrier end-bars) & center silver apex frames
        BufferedImage img2fBg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2fb = img2fBg.createGraphics();
        try {
            setupShiftGraphics(g2fb, w, h);
            drawWingStripPlate(g2fb, 22, 14, 756, 15.0, 24.0, 9, 0.62, 3.0, 10, 4.5, 3.5, false);
        } finally {
            g2fb.dispose();
        }
        ImageIO.write(img2fBg, "png", new File(outDir, "shift_2f_bg_ds1.png"));

        BufferedImage img2fFg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2ff = img2fFg.createGraphics();
        try {
            setupShiftGraphics(g2ff, w, h);
            drawWingStripPlate(g2ff, 22, 14, 756, 15.0, 24.0, 9, 0.62, 3.0, 10, 4.5, 3.5, true);
        } finally {
            g2ff.dispose();
        }
        ImageIO.write(img2fFg, "png", new File(outDir, "shift_2f_fg_ds1.png"));

        // Style Classic F1: Rounded dark housing + 16 recessed circular LED sockets (cy=14, r=9.5)
        BufferedImage imgF1 = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gf1 = imgF1.createGraphics();
        try {
            setupShiftGraphics(gf1, w, h);
            int sx = 18, sw = 764;
            gf1.setColor(new Color(0x0B, 0x0D, 0x12));
            gf1.fillRoundRect(sx, 0, sw, h, 8, 8);
            gf1.setColor(new Color(0x22, 0x26, 0x30));
            gf1.setStroke(new BasicStroke(1.2f));
            gf1.drawRoundRect(sx, 0, sw - 1, h - 1, 8, 8);

            int perSide = 8;
            int innerPad = 12;
            int centerGap = 18;
            double halfW = (sw - innerPad * 2 - centerGap) / 2.0;
            double slotPitch = halfW / (double) perSide;
            double gap = Math.max(2.5, slotPitch * 0.22);
            double cellW = slotPitch - gap;
            for (int side = 0; side < 2; side++) {
                for (int idx = 0; idx < perSide; idx++) {
                    double cx = (side == 0)
                            ? (sx + innerPad + idx * slotPitch + cellW * 0.5)
                            : ((sx + sw) - innerPad - idx * slotPitch - cellW * 0.5);
                    int rPx = 10;
                    gf1.setColor(new Color(0x1C, 0x20, 0x28));
                    gf1.fillOval((int) Math.round(cx - rPx), 14 - rPx, rPx * 2, rPx * 2);
                    gf1.setColor(new Color(0x2A, 0x30, 0x3C));
                    gf1.setStroke(new BasicStroke(1.0f));
                    gf1.drawOval((int) Math.round(cx - rPx), 14 - rPx, rPx * 2, rPx * 2);
                }
            }
        } finally {
            gf1.dispose();
        }
        ImageIO.write(imgF1, "png", new File(outDir, "shift_f1_bg_ds1.png"));

        // Matched 484x28 top/bottom compact & permanent shift plates (x=158..642 clear of Gauges/Settings/Graph/Dyno)
        final int cw = 484;

        BufferedImage imgC2c = new BufferedImage(cw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gc2c = imgC2c.createGraphics();
        try {
            setupShiftGraphics(gc2c, cw, h);
            drawSlantedStripPlate(gc2c, 6, 3, 472, 22, 8, 0.61, 2.4, 6, false, false);
        } finally {
            gc2c.dispose();
        }
        ImageIO.write(imgC2c, "png", new File(outDir, "shift_c_2c_bg_ds1.png"));

        BufferedImage imgC2eBg = new BufferedImage(cw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gc2eb = imgC2eBg.createGraphics();
        try {
            setupShiftGraphics(gc2eb, cw, h);
            drawSlantedStripPlate(gc2eb, 6, 3, 472, 21, 8, 0.53, 2.8, 8, true, false);
        } finally {
            gc2eb.dispose();
        }
        ImageIO.write(imgC2eBg, "png", new File(outDir, "shift_c_2e_bg_ds1.png"));

        BufferedImage imgC2eFg = new BufferedImage(cw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gc2ef = imgC2eFg.createGraphics();
        try {
            setupShiftGraphics(gc2ef, cw, h);
            drawSlantedStripPlate(gc2ef, 6, 3, 472, 21, 8, 0.53, 2.8, 8, false, true);
        } finally {
            gc2ef.dispose();
        }
        ImageIO.write(imgC2eFg, "png", new File(outDir, "shift_c_2e_fg_ds1.png"));

        BufferedImage imgC2fBg = new BufferedImage(cw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gc2fb = imgC2fBg.createGraphics();
        try {
            setupShiftGraphics(gc2fb, cw, h);
            drawWingStripPlate(gc2fb, 6, 14, 472, 13.0, 22.0, 9, 0.57, 2.2, 8, 3.8, 2.8, false);
        } finally {
            gc2fb.dispose();
        }
        ImageIO.write(imgC2fBg, "png", new File(outDir, "shift_c_2f_bg_ds1.png"));

        BufferedImage imgC2fFg = new BufferedImage(cw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gc2ff = imgC2fFg.createGraphics();
        try {
            setupShiftGraphics(gc2ff, cw, h);
            drawWingStripPlate(gc2ff, 6, 14, 472, 13.0, 22.0, 9, 0.57, 2.2, 8, 3.8, 2.8, true);
        } finally {
            gc2ff.dispose();
        }
        ImageIO.write(imgC2fFg, "png", new File(outDir, "shift_c_2f_fg_ds1.png"));

        BufferedImage imgCF1 = new BufferedImage(cw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gcf1 = imgCF1.createGraphics();
        try {
            setupShiftGraphics(gcf1, cw, h);
            int sx = 4, sw = 476;
            gcf1.setColor(new Color(0x0B, 0x0D, 0x12));
            gcf1.fillRoundRect(sx, 0, sw, h, 8, 8);
            gcf1.setColor(new Color(0x22, 0x26, 0x30));
            gcf1.setStroke(new BasicStroke(1.2f));
            gcf1.drawRoundRect(sx, 0, sw - 1, h - 1, 8, 8);

            int perSide = 8;
            int innerPad = 10;
            int centerGap = 14;
            double halfW = (sw - innerPad * 2 - centerGap) / 2.0;
            double slotPitch = halfW / (double) perSide;
            double gap = Math.max(2.0, slotPitch * 0.22);
            double cellW = slotPitch - gap;
            for (int side = 0; side < 2; side++) {
                for (int idx = 0; idx < perSide; idx++) {
                    double cx = (side == 0)
                            ? (sx + innerPad + idx * slotPitch + cellW * 0.5)
                            : ((sx + sw) - innerPad - idx * slotPitch - cellW * 0.5);
                    int rPx = 8;
                    gcf1.setColor(new Color(0x1C, 0x20, 0x28));
                    gcf1.fillOval((int) Math.round(cx - rPx), 14 - rPx, rPx * 2, rPx * 2);
                    gcf1.setColor(new Color(0x2A, 0x30, 0x3C));
                    gcf1.setStroke(new BasicStroke(1.0f));
                    gcf1.drawOval((int) Math.round(cx - rPx), 14 - rPx, rPx * 2, rPx * 2);
                }
            }
        } finally {
            gcf1.dispose();
        }
        ImageIO.write(imgCF1, "png", new File(outDir, "shift_c_f1_bg_ds1.png"));

        // Permanent bottom 484x28 plates matched 1:1 to top manual shift plates
        final int bw = 484;

        BufferedImage imgB2c = new BufferedImage(bw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gb2c = imgB2c.createGraphics();
        try {
            setupShiftGraphics(gb2c, bw, h);
            drawSlantedStripPlate(gb2c, 6, 3, 472, 22, 8, 0.61, 2.4, 6, false, false);
        } finally {
            gb2c.dispose();
        }
        ImageIO.write(imgB2c, "png", new File(outDir, "shift_b_2c_bg_ds1.png"));

        BufferedImage imgB2eBg = new BufferedImage(bw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gb2eb = imgB2eBg.createGraphics();
        try {
            setupShiftGraphics(gb2eb, bw, h);
            drawSlantedStripPlate(gb2eb, 6, 3, 472, 21, 8, 0.53, 2.8, 8, true, false);
        } finally {
            gb2eb.dispose();
        }
        ImageIO.write(imgB2eBg, "png", new File(outDir, "shift_b_2e_bg_ds1.png"));

        BufferedImage imgB2eFg = new BufferedImage(bw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gb2ef = imgB2eFg.createGraphics();
        try {
            setupShiftGraphics(gb2ef, bw, h);
            drawSlantedStripPlate(gb2ef, 6, 3, 472, 21, 8, 0.53, 2.8, 8, false, true);
        } finally {
            gb2ef.dispose();
        }
        ImageIO.write(imgB2eFg, "png", new File(outDir, "shift_b_2e_fg_ds1.png"));

        BufferedImage imgB2fBg = new BufferedImage(bw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gb2fb = imgB2fBg.createGraphics();
        try {
            setupShiftGraphics(gb2fb, bw, h);
            drawWingStripPlate(gb2fb, 6, 14, 472, 13.0, 22.0, 9, 0.57, 2.2, 8, 3.8, 2.8, false);
        } finally {
            gb2fb.dispose();
        }
        ImageIO.write(imgB2fBg, "png", new File(outDir, "shift_b_2f_bg_ds1.png"));

        BufferedImage imgB2fFg = new BufferedImage(bw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gb2ff = imgB2fFg.createGraphics();
        try {
            setupShiftGraphics(gb2ff, bw, h);
            drawWingStripPlate(gb2ff, 6, 14, 472, 13.0, 22.0, 9, 0.57, 2.2, 8, 3.8, 2.8, true);
        } finally {
            gb2ff.dispose();
        }
        ImageIO.write(imgB2fFg, "png", new File(outDir, "shift_b_2f_fg_ds1.png"));

        BufferedImage imgBF1 = new BufferedImage(bw, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D gbf1 = imgBF1.createGraphics();
        try {
            setupShiftGraphics(gbf1, bw, h);
            int sx = 4, sw = 476;
            gbf1.setColor(new Color(0x0B, 0x0D, 0x12));
            gbf1.fillRoundRect(sx, 0, sw, h, 8, 8);
            gbf1.setColor(new Color(0x22, 0x26, 0x30));
            gbf1.setStroke(new BasicStroke(1.2f));
            gbf1.drawRoundRect(sx, 0, sw - 1, h - 1, 8, 8);

            int perSide = 8;
            int innerPad = 10;
            int centerGap = 14;
            double halfW = (sw - innerPad * 2 - centerGap) / 2.0;
            double slotPitch = halfW / (double) perSide;
            double gap = Math.max(2.0, slotPitch * 0.22);
            double cellW = slotPitch - gap;
            for (int side = 0; side < 2; side++) {
                for (int idx = 0; idx < perSide; idx++) {
                    double cx = (side == 0)
                            ? (sx + innerPad + idx * slotPitch + cellW * 0.5)
                            : ((sx + sw) - innerPad - idx * slotPitch - cellW * 0.5);
                    int rPx = 8;
                    gbf1.setColor(new Color(0x1C, 0x20, 0x28));
                    gbf1.fillOval((int) Math.round(cx - rPx), 14 - rPx, rPx * 2, rPx * 2);
                    gbf1.setColor(new Color(0x2A, 0x30, 0x3C));
                    gbf1.setStroke(new BasicStroke(1.0f));
                    gbf1.drawOval((int) Math.round(cx - rPx), 14 - rPx, rPx * 2, rPx * 2);
                }
            }
        } finally {
            gbf1.dispose();
        }
        ImageIO.write(imgBF1, "png", new File(outDir, "shift_b_f1_bg_ds1.png"));
    }

    private static void setupShiftGraphics(Graphics2D g, int w, int h) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setComposite(AlphaComposite.Clear);
        g.fillRect(0, 0, w, h);
        g.setComposite(AlphaComposite.SrcOver);
    }

    private static void drawSlantedStripPlate(Graphics2D g, int x, int y, int w, int h,
                                              int perSide, double skewRatio, double gapPx, int centerGapPx,
                                              boolean slineGunmetalBg, boolean slineSilverFgOnly) {
        double bh = h;
        double skew = bh * skewRatio;
        double halfSkew = skew * 0.5;
        double availHalf = (w * 0.5) - (centerGapPx * 0.5) - skew;
        double cellW = (availHalf - (perSide - 1) * gapPx) / (double) perSide;
        double pitch = cellW + gapPx;

        for (int side = 0; side < 2; side++) {
            for (int idx = 0; idx < perSide; idx++) {
                double xL, xR;
                Path2D.Float p = new Path2D.Float();
                if (side == 0) {
                    xL = x + halfSkew + idx * pitch;
                    xR = xL + cellW;
                    p.moveTo(xL + halfSkew, y);
                    p.lineTo(xR + halfSkew, y);
                    p.lineTo(xR - halfSkew, y + bh);
                    p.lineTo(xL - halfSkew, y + bh);
                } else {
                    xR = (x + w) - halfSkew - idx * pitch;
                    xL = xR - cellW;
                    p.moveTo(xL - halfSkew, y);
                    p.lineTo(xR - halfSkew, y);
                    p.lineTo(xR + halfSkew, y + bh);
                    p.lineTo(xL + halfSkew, y + bh);
                }
                p.closePath();

                if (slineSilverFgOnly) {
                    // Transparent center + upper-left enamel specular sheen + inner recessed lip + outer brushed silver bevel
                    Shape oldClip = g.getClip();
                    g.setClip(p);
                    g.setPaint(new GradientPaint((float) xL, y, new Color(255, 255, 255, 45),
                            (float) xL, (float) (y + bh * 0.55), new Color(255, 255, 255, 0)));
                    g.fillRect((int) Math.floor(xL - halfSkew - 2), y, (int) Math.ceil(cellW + skew + 4), (int) Math.ceil(bh * 0.55));
                    g.setClip(oldClip);

                    g.setColor(new Color(0x08, 0x0A, 0x0E));
                    g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER));
                    g.draw(p);
                    g.setPaint(new LinearGradientPaint(
                            (float) (xL - halfSkew), y, (float) (xR + halfSkew), y + (float) bh,
                            new float[] { 0.0f, 0.5f, 1.0f },
                            new Color[] { new Color(0xEC, 0xEF, 0xF5), new Color(0xA4, 0xAA, 0xB6), new Color(0x6A, 0x70, 0x7C) }));
                    g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER));
                    g.draw(p);
                } else if (slineGunmetalBg) {
                    g.setPaint(new GradientPaint((float) xL, y, new Color(0x14, 0x17, 0x1E),
                            (float) xR, y + (float) bh, new Color(0x1E, 0x22, 0x2C)));
                    g.fill(p);
                } else {
                    g.setColor(new Color(0x16, 0x19, 0x20));
                    g.fill(p);
                    g.setColor(new Color(0x23, 0x28, 0x33));
                    g.setStroke(new BasicStroke(0.9f));
                    g.draw(p);
                }
            }
        }
    }

    private static void drawWingStripPlate(Graphics2D g, int x, int cy, int w, double hOuter, double hCenter,
                                           int perSide, double skewRatio, double gapPx, int centerGapPx,
                                           double endBarW, double endGapPx, boolean silverCenterFrameOnly) {
        double outerReserve = endBarW + endGapPx;
        double xStrip = x + outerReserve;
        double wStrip = w - 2.0 * outerReserve;
        double skewMax = hCenter * skewRatio;
        double halfSkewMax = skewMax * 0.5;
        double availHalf = (wStrip * 0.5) - (centerGapPx * 0.5) - skewMax;
        double cellW = (availHalf - (perSide - 1) * gapPx) / (double) perSide;
        double pitch = cellW + gapPx;

        if (!silverCenterFrameOnly) {
            double halfSkewOuter = 0.5 * hOuter * skewRatio;
            for (int side = 0; side < 2; side++) {
                Path2D.Float endBar = new Path2D.Float();
                double bxL, bxR;
                if (side == 0) {
                    double firstXL = xStrip + halfSkewMax;
                    bxR = firstXL - endGapPx;
                    bxL = bxR - endBarW;
                    endBar.moveTo(bxL + halfSkewOuter, cy - hOuter * 0.5);
                    endBar.lineTo(bxR + halfSkewOuter, cy - hOuter * 0.5);
                    endBar.lineTo(bxR - halfSkewOuter, cy + hOuter * 0.5);
                    endBar.lineTo(bxL - halfSkewOuter, cy + hOuter * 0.5);
                } else {
                    double firstXR = (xStrip + wStrip) - halfSkewMax;
                    bxL = firstXR + endGapPx;
                    bxR = bxL + endBarW;
                    endBar.moveTo(bxL - halfSkewOuter, cy - hOuter * 0.5);
                    endBar.lineTo(bxR - halfSkewOuter, cy - hOuter * 0.5);
                    endBar.lineTo(bxR + halfSkewOuter, cy + hOuter * 0.5);
                    endBar.lineTo(bxL + halfSkewOuter, cy + hOuter * 0.5);
                }
                endBar.closePath();
                g.setPaint(new LinearGradientPaint(
                        (float) bxL, (float) (cy - hOuter * 0.5), (float) bxR, (float) (cy + hOuter * 0.5),
                        new float[] { 0.0f, 0.5f, 1.0f },
                        new Color[] { new Color(0xF2, 0xF4, 0xF8), new Color(0xB2, 0xB8, 0xC4), new Color(0x6D, 0x73, 0x80) }));
                g.fill(endBar);
            }
        }

        for (int side = 0; side < 2; side++) {
            for (int idx = 0; idx < perSide; idx++) {
                boolean isCenterApex = (idx == perSide - 1);
                if (silverCenterFrameOnly && !isCenterApex) continue;
                double t = (perSide <= 1) ? 1.0 : idx / (double) (perSide - 1);
                double bh = hOuter + t * (hCenter - hOuter);
                double halfSkew = 0.5 * bh * skewRatio;
                double xL, xR;
                Path2D.Float p = new Path2D.Float();
                if (side == 0) {
                    xL = xStrip + halfSkewMax + idx * pitch;
                    xR = xL + cellW;
                    p.moveTo(xL + halfSkew, cy - bh * 0.5);
                    p.lineTo(xR + halfSkew, cy - bh * 0.5);
                    p.lineTo(xR - halfSkew, cy + bh * 0.5);
                    p.lineTo(xL - halfSkew, cy + bh * 0.5);
                } else {
                    xR = (xStrip + wStrip) - halfSkewMax - idx * pitch;
                    xL = xR - cellW;
                    p.moveTo(xL - halfSkew, cy - bh * 0.5);
                    p.lineTo(xR - halfSkew, cy - bh * 0.5);
                    p.lineTo(xR + halfSkew, cy + bh * 0.5);
                    p.lineTo(xL + halfSkew, cy + bh * 0.5);
                }
                p.closePath();

                if (silverCenterFrameOnly) {
                    g.setPaint(new LinearGradientPaint(
                            (float) (xL - halfSkew), (float) (cy - bh * 0.5),
                            (float) (xR + halfSkew), (float) (cy + bh * 0.5),
                            new float[] { 0.0f, 0.5f, 1.0f },
                            new Color[] { new Color(0xF0, 0xF3, 0xF8), new Color(0xB4, 0xBA, 0xC6), new Color(0x76, 0x7D, 0x8A) }));
                    g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER));
                    g.draw(p);
                } else {
                    g.setColor(new Color(0x16, 0x19, 0x20));
                    g.fill(p);
                    if (!isCenterApex) {
                        g.setColor(new Color(0x23, 0x28, 0x33));
                        g.setStroke(new BasicStroke(0.9f));
                        g.draw(p);
                    }
                }
            }
        }
    }

    private static void renderDangerManifoldPopup(File out, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setPaint(new LinearGradientPaint(0, 0, 0, h,
                    new float[] { 0.0f, 0.48f, 1.0f },
                    new Color[] { new Color(0xF2, 0xB4, 0x29), new Color(0xEC, 0x62, 0x17), new Color(0xDC, 0x22, 0x16) }));
            g.fillRect(0, 0, w, h);

            g.setColor(new Color(0x28, 0x04, 0x02));
            g.setStroke(new BasicStroke(4.0f));
            g.drawRect(2, 2, w - 4, h - 4);
            g.setColor(new Color(0xFF, 0xC8, 0x57, 160));
            g.setStroke(new BasicStroke(1.5f));
            g.drawRect(5, 5, w - 10, h - 10);

            g.setColor(new Color(0x06, 0x06, 0x06));
            Font fTop = new Font(Font.SANS_SERIF, Font.BOLD, 68);
            Font fSub = new Font(Font.SANS_SERIF, Font.BOLD, 46);
            FontMetrics fmTop = g.getFontMetrics(fTop);
            FontMetrics fmSub = g.getFontMetrics(fSub);

            String line1 = "Warning!!!";
            String line2 = "Danger to Manifold";
            g.setFont(fTop);
            g.drawString(line1, (w - fmTop.stringWidth(line1)) / 2, 128);
            g.setFont(fSub);
            g.drawString(line2, (w - fmSub.stringWidth(line2)) / 2, 224);
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", out);
    }

    private static void renderBigDialPlate(File out, int size, int r, int rWell) throws Exception {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, size, size);
            int cx = size / 2, cy = size / 2;
            g.setPaint(new LinearGradientPaint(cx - r * 0.7f, cy - r * 0.9f, cx + r, cy + r,
                    new float[] { 0f, 1f }, new Color[] { new Color(0x23, 0x23, 0x23), new Color(0x43, 0x43, 0x43) }));
            g.fillOval(cx - r, cy - r, r * 2, r * 2);
            g.setPaint(new RadialGradientPaint(cx - r * 0.45f, cy - r * 0.55f, r * 2.2f,
                    new float[] { 0f, 0.5f, 1f },
                    new Color[] { new Color(0xC7, 0xC7, 0xC7), new Color(0x67, 0x67, 0x67), new Color(0xB1, 0xB1, 0xB1) }));
            g.setStroke(new BasicStroke(2.2f));
            g.drawOval(cx - r, cy - r, r * 2, r * 2);

            int rPlate = (int) Math.round(r * 133.0 / 139.0);
            g.setPaint(new RadialGradientPaint(cx, cy - r * 0.08f, rPlate,
                    new float[] { 0.4f, 1f }, new Color[] { new Color(0x52, 0x52, 0x55), new Color(0x22, 0x22, 0x25) }));
            g.fillOval(cx - rPlate, cy - rPlate, rPlate * 2, rPlate * 2);
            g.setColor(new Color(0x30, 0x30, 0x33));
            g.setStroke(new BasicStroke(1.6f));
            g.drawOval(cx - rPlate, cy - rPlate, rPlate * 2, rPlate * 2);

            g.setColor(new Color(0x17, 0x18, 0x19));
            g.fillOval(cx - rWell, cy - rWell, rWell * 2, rWell * 2);
            g.setPaint(new GradientPaint(cx - rWell, cy - rWell, new Color(0x46, 0x46, 0x46),
                    cx + rWell, cy + rWell, new Color(0x56, 0x56, 0x56)));
            g.setStroke(new BasicStroke(1.8f));
            g.drawOval(cx - rWell, cy - rWell, rWell * 2, rWell * 2);
            drawBakedChromeBevelRing(g, cx, cy, 144.8f, 4.5f);
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", out);
    }

    private static int bakedChromeArgb(double normLum, int rBias, int gBias, int bBias) {
        double v = Math.max(0.08, Math.min(1.0, normLum));
        double shaped = Math.pow(v, 1.05);
        int base = (int) Math.round(28.0 + shaped * 218.0);
        int r = Math.max(0, Math.min(255, base + rBias));
        int gr = Math.max(0, Math.min(255, base + gBias));
        int b = Math.max(0, Math.min(255, base + bBias));
        return (r << 16) | (gr << 8) | b;
    }

    private static void drawBakedChromeBevelRing(Graphics2D g, int cx, int cy, float rMid, float thickness) {
        java.awt.Stroke prevStroke = g.getStroke();
        Color prevColor = g.getColor();
        try {
            float rOuterEdge = rMid + thickness * 0.5f + 0.55f;
            float rInnerEdge = rMid - thickness * 0.5f - 0.50f;
            g.setColor(new Color(0x09, 0x0B, 0x0E));
            g.setStroke(new BasicStroke(1.2f));
            g.draw(new Ellipse2D.Float(cx - rOuterEdge, cy - rOuterEdge, rOuterEdge * 2f, rOuterEdge * 2f));
            g.setColor(new Color(0x08, 0x0A, 0x0E));
            g.setStroke(new BasicStroke(1.1f));
            g.draw(new Ellipse2D.Float(cx - rInnerEdge, cy - rInnerEdge, rInnerEdge * 2f, rInnerEdge * 2f));

            float rOuterSlope = rMid + thickness * 0.28f;
            float rCrown = rMid;
            float rInnerSlope = rMid - thickness * 0.28f;
            BasicStroke stOuter = new BasicStroke(thickness * 0.36f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            BasicStroke stCrown = new BasicStroke(thickness * 0.44f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
            BasicStroke stInner = new BasicStroke(thickness * 0.36f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);

            int segs = 72;
            double stepRad = (2.0 * Math.PI) / segs;
            double overlap = 0.015;
            double lightAng = -2.3561945; // 10:30 o'clock studio key light
            for (int i = 0; i < segs; i++) {
                double aStart = i * stepRad - overlap;
                double aEnd = (i + 1) * stepRad + overlap;
                double aMid = (i + 0.5) * stepRad;
                double d = aMid - lightAng;
                double dir = Math.cos(d);
                double aniso = Math.cos(2.0 * d);
                double spec = Math.pow(Math.max(0.0, dir), 6.0);
                double bounce = Math.pow(Math.max(0.0, -dir), 4.0);
                float c0 = (float) Math.cos(aStart);
                float s0 = (float) Math.sin(aStart);
                float c1 = (float) Math.cos(aEnd);
                float s1 = (float) Math.sin(aEnd);

                int cOut = bakedChromeArgb(0.46 + 0.34 * dir + 0.18 * aniso + 0.22 * spec, 2, 5, 12);
                int cCrn = bakedChromeArgb(0.56 + 0.14 * dir + 0.30 * aniso + 0.26 * spec + 0.14 * bounce, 3, 6, 14);
                int cInn = bakedChromeArgb(0.44 - 0.34 * dir + 0.16 * aniso + 0.20 * bounce, 2, 5, 12);

                g.setStroke(stOuter);
                g.setColor(new Color(cOut));
                g.draw(new Line2D.Float(cx + c0 * rOuterSlope, cy + s0 * rOuterSlope, cx + c1 * rOuterSlope, cy + s1 * rOuterSlope));

                g.setStroke(stInner);
                g.setColor(new Color(cInn));
                g.draw(new Line2D.Float(cx + c0 * rInnerSlope, cy + s0 * rInnerSlope, cx + c1 * rInnerSlope, cy + s1 * rInnerSlope));

                g.setStroke(stCrown);
                g.setColor(new Color(cCrn));
                g.draw(new Line2D.Float(cx + c0 * rCrown, cy + s0 * rCrown, cx + c1 * rCrown, cy + s1 * rCrown));
            }
        } finally {
            g.setStroke(prevStroke);
            g.setColor(prevColor);
        }
    }

    private static void renderMiniDialPlate(File out, int size, int r, float dim, int rTrackOverride, int rCenterOverride) throws Exception {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, size, size);
            if (dim < 0.99f) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, dim));
            int cx = size / 2, cy = size / 2;

            g.setPaint(new GradientPaint(cx - r, cy - r, new Color(0x48, 0x48, 0x48), cx + r, cy + r, new Color(0x20, 0x20, 0x20)));
            g.fillOval(cx - r, cy - r, r * 2, r * 2);

            int rTrack = (rTrackOverride > 0) ? rTrackOverride : (int) Math.round(r * 213.0 / 230.0);
            g.setPaint(new RadialGradientPaint(cx, cy, rTrack, new float[] { 0f, 1f },
                    new Color[] { new Color(0x25, 0x25, 0x25), new Color(0x14, 0x14, 0x14) }));
            g.fillOval(cx - rTrack, cy - rTrack, rTrack * 2, rTrack * 2);
            g.setColor(new Color(0x3E, 0x3E, 0x40));
            g.setStroke(new BasicStroke(1.2f));
            g.drawOval(cx - rTrack, cy - rTrack, rTrack * 2, rTrack * 2);

            int rCenter = (rCenterOverride > 0) ? rCenterOverride : (int) Math.round(r * 155.0 / 230.0);
            g.setPaint(new GradientPaint(cx - rCenter * 0.6f, cy - rCenter, new Color(0x34, 0x34, 0x34),
                    cx + rCenter * 0.6f, cy + rCenter, new Color(0x18, 0x18, 0x18)));
            g.fillOval(cx - rCenter, cy - rCenter, rCenter * 2, rCenter * 2);
            g.setPaint(new GradientPaint(cx - rCenter, cy - rCenter, new Color(0x65, 0x65, 0x65),
                    cx + rCenter, cy + rCenter, new Color(0x26, 0x26, 0x26)));
            g.setStroke(new BasicStroke(1.5f));
            g.drawOval(cx - rCenter, cy - rCenter, rCenter * 2, rCenter * 2);
            if (rTrackOverride > 0) {
                if (r == 68) {
                    drawBakedChromeBevelRing(g, cx, cy, 66.0f, 4.5f);
                } else if (r == 56) {
                    drawBakedChromeBevelRing(g, cx, cy, 54.0f, 4.3f);
                }
            }
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", out);
    }

    private static BufferedImage tintGreyIcon(BufferedImage src, int brightness) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                int argb = src.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a > 0) {
                    int na = (int) (a * 0.68);
                    out.setRGB(x, y, (na << 24) | (brightness << 16) | (brightness << 8) | brightness);
                }
            }
        }
        return out;
    }

    private static BufferedImage tintEthIcon(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                int argb = src.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                if (a > 0) {
                    int r = (argb >> 16) & 0xFF, gr = (argb >> 8) & 0xFF, b = argb & 0xFF;
                    int lum = (r + gr + b) / 3;
                    int inv = Math.min(220, Math.max(95, (int) (lum * 0.3 + 110)));
                    out.setRGB(x, y, (a << 24) | (inv << 16) | (inv << 8) | (inv + 4));
                }
            }
        }
        return out;
    }

    private static void renderWebAppIcon(File out, int size) throws Exception {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            float cx = size * 0.5f;
            float cy = size * 0.5f;
            float s = size / 512.0f;

            // Full-bleed carbon-dark metallic backdrop (adaptive-icon maskable safe with zero white edges)
            g.setPaint(new RadialGradientPaint(cx, cy * 0.85f, size * 0.72f,
                    new float[] { 0.0f, 0.55f, 1.0f },
                    new Color[] { new Color(0x1E, 0x24, 0x30), new Color(0x0E, 0x11, 0x17), new Color(0x06, 0x07, 0x0A) }));
            g.fillRect(0, 0, size, size);

            // Subtle red ambient glow behind upper dial
            g.setPaint(new RadialGradientPaint(cx, cy * 0.88f, size * 0.44f,
                    new float[] { 0.0f, 0.65f, 1.0f },
                    new Color[] { new Color(0xE6, 0x20, 0x1C, 56), new Color(0x99, 0x12, 0x10, 18), new Color(0x00, 0x00, 0x00, 0) }));
            g.fillOval((int) (cx - size * 0.44f), (int) (cy * 0.88f - size * 0.44f),
                    (int) (size * 0.88f), (int) (size * 0.88f));

            // Gauge geometry kept comfortably inside Android adaptive icon 80% safe circle
            float rOuter = 180.0f * s;
            float rFace = 164.0f * s;
            float rArc = 144.0f * s;

            // Dark metallic dial face
            g.setPaint(new RadialGradientPaint(cx, cy - 20.0f * s, rFace * 1.1f,
                    new float[] { 0.0f, 0.75f, 1.0f },
                    new Color[] { new Color(0x23, 0x28, 0x33), new Color(0x11, 0x14, 0x1B), new Color(0x09, 0x0B, 0x0F) }));
            g.fill(new Ellipse2D.Float(cx - rFace, cy - rFace, rFace * 2f, rFace * 2f));

            // Swept boost arc track (225 deg to -45 deg = 270 deg span)
            float arcW = 18.0f * s;
            java.awt.geom.Arc2D.Float bgTrack = new java.awt.geom.Arc2D.Float(
                    cx - rArc, cy - rArc, rArc * 2f, rArc * 2f, -45.0f, 270.0f, java.awt.geom.Arc2D.OPEN);
            g.setColor(new Color(0x2A, 0x30, 0x3C));
            g.setStroke(new BasicStroke(arcW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(bgTrack);

            // Active Audi Sport red boost arc (72% swept clockwise from 225 deg)
            java.awt.geom.Arc2D.Float activeArc = new java.awt.geom.Arc2D.Float(
                    cx - rArc, cy - rArc, rArc * 2f, rArc * 2f, 225.0f, -205.0f, java.awt.geom.Arc2D.OPEN);
            g.setPaint(new LinearGradientPaint(cx - rArc, cy, cx + rArc, cy - rArc * 0.5f,
                    new float[] { 0.0f, 0.55f, 1.0f },
                    new Color[] { new Color(0x9A, 0x0E, 0x12), new Color(0xE6, 0x20, 0x1C), new Color(0xFF, 0x45, 0x3A) }));
            g.setStroke(new BasicStroke(arcW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(activeArc);

            // Subtle scale ticks around the inner rim
            for (int i = 0; i <= 12; i++) {
                double deg = 225.0 - (i * (270.0 / 12.0));
                double rad = Math.toRadians(deg);
                boolean major = (i % 3 == 0);
                float r1 = rArc - (major ? 22.0f : 17.0f) * s;
                float r2 = rArc - 10.5f * s;
                g.setColor(i >= 10 ? new Color(0xFF, 0x45, 0x3A, 220) : new Color(0xC8, 0xD0, 0xDC, major ? 190 : 105));
                g.setStroke(new BasicStroke((major ? 3.2f : 1.8f) * s, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Float(
                        (float) (cx + Math.cos(rad) * r1), (float) (cy - Math.sin(rad) * r1),
                        (float) (cx + Math.cos(rad) * r2), (float) (cy - Math.sin(rad) * r2)));
            }

            // Smooth high-res brushed chrome bevel bezel ring (zero polygon facets at 512px)
            float bw = 13.0f * s;
            g.setPaint(new LinearGradientPaint(cx - rOuter, cy - rOuter, cx + rOuter, cy + rOuter,
                    new float[] { 0.0f, 0.25f, 0.50f, 0.75f, 1.0f },
                    new Color[] {
                        new Color(0xF6, 0xF8, 0xFC),
                        new Color(0x9A, 0xA2, 0xAE),
                        new Color(0x3B, 0x41, 0x4C),
                        new Color(0xB8, 0xC0, 0xCC),
                        new Color(0x5A, 0x62, 0x70)
                    }));
            g.setStroke(new BasicStroke(bw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Ellipse2D.Float(cx - rOuter, cy - rOuter, rOuter * 2f, rOuter * 2f));
            // Crisp specular highlight lip & dark inner chamfer
            float rHi = rOuter + bw * 0.36f;
            g.setPaint(new LinearGradientPaint(cx - rHi, cy - rHi, cx + rHi, cy + rHi,
                    new float[] { 0.0f, 0.45f, 1.0f },
                    new Color[] { new Color(0xFF, 0xFF, 0xFF, 220), new Color(0x8A, 0x92, 0xA0, 120), new Color(0x28, 0x2C, 0x34, 180) }));
            g.setStroke(new BasicStroke(2.2f * s));
            g.draw(new Ellipse2D.Float(cx - rHi, cy - rHi, rHi * 2f, rHi * 2f));
            float rIn = rOuter - bw * 0.44f;
            g.setColor(new Color(0x14, 0x17, 0x1E, 230));
            g.setStroke(new BasicStroke(2.4f * s));
            g.draw(new Ellipse2D.Float(cx - rIn, cy - rIn, rIn * 2f, rIn * 2f));

            // Center "DS1" bold italic metallic emblem
            Font dsFont = new Font("SansSerif", Font.BOLD | Font.ITALIC, Math.max(24, Math.round(112.0f * s)));
            g.setFont(dsFont);
            FontMetrics fmDs = g.getFontMetrics();
            String dsTxt = "DS1";
            float dsX = cx - fmDs.stringWidth(dsTxt) * 0.5f - (3.0f * s);
            float dsY = cy + (fmDs.getAscent() * 0.30f);

            // Soft drop shadow for legibility on mobile launcher
            g.setColor(new Color(0, 0, 0, 185));
            g.drawString(dsTxt, dsX + 2.5f * s, dsY + 4.0f * s);

            // Bright silver-white gradient text
            g.setPaint(new LinearGradientPaint(cx, dsY - fmDs.getAscent(), cx, dsY + 6.0f * s,
                    new float[] { 0.0f, 0.52f, 1.0f },
                    new Color[] { Color.WHITE, new Color(0xE8, 0xEC, 0xF4), new Color(0xB8, 0xC2, 0xD0) }));
            g.drawString(dsTxt, dsX, dsY);

            // Audi Sport crimson slash accent bar under DS1
            float barW = 112.0f * s;
            float barH = 10.0f * s;
            float barY = cy + 44.0f * s;
            float slant = 9.0f * s;
            Path2D.Float slash = new Path2D.Float();
            slash.moveTo(cx - barW * 0.5f + slant, barY);
            slash.lineTo(cx + barW * 0.5f + slant, barY);
            slash.lineTo(cx + barW * 0.5f - slant, barY + barH);
            slash.lineTo(cx - barW * 0.5f - slant, barY + barH);
            slash.closePath();
            g.setPaint(new LinearGradientPaint(cx - barW * 0.5f, barY, cx + barW * 0.5f, barY,
                    new float[] { 0.0f, 0.5f, 1.0f },
                    new Color[] { new Color(0xB9, 0x1C, 0x1C), new Color(0xFF, 0x2E, 0x2E), new Color(0xDC, 0x26, 0x26) }));
            g.fill(slash);

            // Crisp "MMI" subtitle below the red slash
            Font subFont = new Font("SansSerif", Font.BOLD, Math.max(11, Math.round(36.0f * s)));
            g.setFont(subFont);
            FontMetrics fmSub = g.getFontMetrics();
            String subTxt = "MMI";
            float subX = cx - fmSub.stringWidth(subTxt) * 0.5f;
            float subY = cy + 94.0f * s;
            g.setColor(new Color(0xD4, 0xDA, 0xE6));
            g.drawString(subTxt, subX, subY);
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", out);
    }
}
