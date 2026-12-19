/** Trạng thái robot trong mặt phẳng X-Z (y cố định). heading_deg: hướng = (cos a, 0, sin a). */
public class Robot {
    public double x, z;
    public double headingDeg;
    public final double y;
    public final double radius;

    public Robot(double x, double y, double z, double headingDeg, double radius) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.headingDeg = normalizeDeg(headingDeg);
        this.radius = radius;
    }

    public static double normalizeDeg(double a) {
        double r = a % 360.0;
        if (r < 0.0) r += 360.0;
        return r;
    }
}
