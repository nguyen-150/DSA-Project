public class AABB {
    public final String id;
    public final double minX, minY, minZ;
    public final double maxX, maxY, maxZ;

    public AABB(String id, double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ) {
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException("Invalid AABB bounds for id=" + id);
        }
        this.id = id;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    public double centerX() { return 0.5 * (minX + maxX); }
    public double centerY() { return 0.5 * (minY + maxY); }
    public double centerZ() { return 0.5 * (minZ + maxZ); }

    public double surfaceArea() {
        double sx = maxX - minX;
        double sy = maxY - minY;
        double sz = maxZ - minZ;
        return 2.0 * (sx * sy + sy * sz + sz * sx);
    }

    public static AABB union(String id, AABB a, AABB b) {
        return new AABB(
                id,
                Math.min(a.minX, b.minX),
                Math.min(a.minY, b.minY),
                Math.min(a.minZ, b.minZ),
                Math.max(a.maxX, b.maxX),
                Math.max(a.maxY, b.maxY),
                Math.max(a.maxZ, b.maxZ)
        );
    }

    private double slabAxis(double origin, double minB, double maxB, double dir, double invDir) {
        if (dir == 0.0) {
            return (origin >= minB && origin <= maxB) ? Double.NEGATIVE_INFINITY : Double.NaN;
        }
        double t1 = (minB - origin) * invDir;
        double t2 = (maxB - origin) * invDir;
        return Math.min(t1, t2);
    }

    private double slabFarAxis(double origin, double minB, double maxB, double dir, double invDir) {
        if (dir == 0.0) {
            return (origin >= minB && origin <= maxB) ? Double.POSITIVE_INFINITY : Double.NaN;
        }
        double t1 = (minB - origin) * invDir;
        double t2 = (maxB - origin) * invDir;
        return Math.max(t1, t2);
    }

    public Double intersectRay(Ray ray, double tMax) {
        if (tMax < 0.0) {
            return null;
        }

        double tx1 = slabAxis(ray.ox, minX, maxX, ray.dx, ray.invDx);
        double tx2 = slabFarAxis(ray.ox, minX, maxX, ray.dx, ray.invDx);
        if (Double.isNaN(tx1) || Double.isNaN(tx2)) {
            return null;
        }

        double ty1 = slabAxis(ray.oy, minY, maxY, ray.dy, ray.invDy);
        double ty2 = slabFarAxis(ray.oy, minY, maxY, ray.dy, ray.invDy);
        if (Double.isNaN(ty1) || Double.isNaN(ty2)) {
            return null;
        }

        double tz1 = slabAxis(ray.oz, minZ, maxZ, ray.dz, ray.invDz);
        double tz2 = slabFarAxis(ray.oz, minZ, maxZ, ray.dz, ray.invDz);
        if (Double.isNaN(tz1) || Double.isNaN(tz2)) {
            return null;
        }

        double tNear = Math.max(0.0, Math.max(tx1, Math.max(ty1, tz1)));
        double tFar = Math.min(tMax, Math.min(tx2, Math.min(ty2, tz2)));

        if (tNear <= tFar && tFar >= 0.0) {
            return tNear;
        }
        return null;
    }
}