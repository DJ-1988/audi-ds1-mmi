package fi.hybrid.a2dg;

public class SolidPaint implements Paint {
    private int color;
    public SolidPaint(int argb) { this.color = argb; }
    public int getColor() { return this.color; }
    public void setColor(int argb) { this.color = argb; }
    public void dispose() {}
}
