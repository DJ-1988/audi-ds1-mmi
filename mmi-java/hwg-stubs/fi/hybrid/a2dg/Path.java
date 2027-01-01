package fi.hybrid.a2dg;

public class Path {
    public Path(int cmdCap, int coordCap) {}
    public void clear() {}
    public void dispose() {}
    public void append(byte[] cmds, float[] coords) {}
    public void appendLine(float x1, float y1, float x2, float y2) {}
    public void appendRectangle(float x, float y, float w, float h) {}
    public void appendRoundedRectangle(float x, float y, float w, float h, float rx, float ry) {}
    public void appendEllipse(float cx, float cy, float rx, float ry) {}
    public void appendPolygon(float[] pts, boolean close) {}
    public void modify(int a, int b, float[] coords, int c) {}
    public float getLength() { return 0.0f; }
    public void getPointAndTangentOnPath(float d, float[] pt, float[] tan) {}
}
