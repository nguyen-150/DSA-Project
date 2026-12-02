
public class Ray {
    public final double ox, oy, oz;
    public final double dx, dy, dz;
    public final double invDx, invDy, invDz;

    public Ray(double ox, double oy, double oz, double dx, double dy, double dz) {
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;

        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len == 0.0) {
            throw new IllegalArgumentException("Ray direction cannot be the zero vector");
        }
        this.dx = dx / len;
        this.dy = dy / len;
        this.dz = dz / len;

        this.invDx = (this.dx == 0.0) ? Double.POSITIVE_INFINITY : 1.0 / this.dx;
        this.invDy = (this.dy == 0.0) ? Double.POSITIVE_INFINITY : 1.0 / this.dy;
        this.invDz = (this.dz == 0.0) ? Double.POSITIVE_INFINITY : 1.0 / this.dz;
    }
}