package fi.hybrid.a2dg;

import fi.hybrid.hwg.Bitmap;

public class Graphics2D {
    private static final Graphics2D INSTANCE = new Graphics2D();
    private final Transform transform = new Transform();

    public static Graphics2D getInstance() { return INSTANCE; }
    public void bindTarget(Bitmap bmp) {}
    public void releaseTarget() {}
    public void clear(int argb) {}
    public void setFill(Paint p) {}
    public void setStroke(Paint p) {}
    public void setStrokeWidth(float w) {}
    public float getStrokeWidth() { return 1.0f; }
    public void setStrokeCapStyle(int s) {}
    public int getStrokeCapStyle() { return 0; }
    public void setStrokeLineJoinStyle(int s) {}
    public int getStrokeLineJoinStyle() { return 0; }
    public void fillPath(Path p) {}
    public void strokePath(Path p) {}
    public void fillAndStrokePath(Path p) {}
    public Transform getTransform() { return transform; }
}
