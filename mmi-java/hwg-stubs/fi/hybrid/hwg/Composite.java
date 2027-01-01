package fi.hybrid.hwg;

public class Composite implements Drawable {
    public boolean addDrawable(Drawable d, int zOrder) { return true; }
    public boolean removeDrawable(Drawable d) { return true; }
    public void clearDrawables() {}
    public Drawable[] getAllDrawables() { return new Drawable[0]; }
    public void setPosition(int x, int y) {}
    public void setOpacity(float opacity) {}
    public void setModulateColor(int argb) {}
    public void setScale(float sx, float sy) {}
    public void setRotation(float angle, int rx, int ry) {}
    public void setMask(Bitmap mask) {}
    public void setGroupOpacityModeEnabled(boolean enabled) {}
    public int getWidth() { return 0; }
    public int getHeight() { return 0; }
    public int getPosX() { return 0; }
    public int getPosY() { return 0; }
}
