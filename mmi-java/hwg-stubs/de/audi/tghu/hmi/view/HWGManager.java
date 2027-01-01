package de.audi.tghu.hmi.view;

import fi.hybrid.hwg.Bitmap;
import fi.hybrid.hwg.Composite;
import fi.hybrid.hwg.Drawable;
import fi.hybrid.hwg.Font;
import fi.hybrid.hwg.Graphics;
import fi.hybrid.hwg.TextElement;

public class HWGManager {
    private final Graphics gfx = new Graphics();
    public int drawCalls = 0;
    public int swapCalls = 0;
    public boolean painted = true;
    public Graphics getGraphicsHWG() { return gfx; }
    public Composite getComposite(int w, int h) { return new Composite(); }
    public Composite getContainerComposite(int id) { return new Composite(); }
    public void addDrawable(Drawable d, int z, int parentId) {}
    public void releaseDrawable(Drawable d) {}
    public void releaseDrawable(Drawable d, int parentId) {}
    public void destroyDrawable(Drawable d) {}
    public TextElement getTextElement(Font f, String text, int color) { return new TextElement(); }
    public TextElement createTextElementTruncateEllipsis(Font f, String text, int color, int maxW) { return new TextElement(); }
    public void setStringTruncateEllipsis(TextElement el, String text, int maxW) {}
    public Bitmap getBitmap(int a, int b, int c, boolean d, int e) { return new Bitmap(); }
    public boolean screenWasPainted() { return painted; }
    public void draw() { drawCalls++; }
    public void swapBuffers() { swapCalls++; }
}
