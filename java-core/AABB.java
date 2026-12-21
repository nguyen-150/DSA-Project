public class AABB {
     // dữ liệu: id,min(x,y,z), max (x,y,z)
    public final String id;
    public final double minX, minY, minZ;
    public final double maxX, maxY, maxZ;
    // constructor kiểm tra min <= max ở mọi trục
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
// tâm hộp, BVH dùng tâm để quyết định chia nút
    public double centerX() { return 0.5 * (minX + maxX); }
    public double centerY() { return 0.5 * (minY + maxY); }
    public double centerZ() { return 0.5 * (minZ + maxZ); }
// diện tích bề mặt. SAH và cơ chế phát hiện hộp "phình"
    public double surfaceArea() {
        double sx = maxX - minX;
        double sy = maxY - minY;
        double sz = maxZ - minZ;
        return 2.0 * (sx * sy + sy * sz + sz * sx);
    }
//union(id,a,b): hộp nhỏ nhất chứa cả a và b. dùng khi refit 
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
    // CORE: phương pháp slab  (cố lõi project)
    // coi hộp là giao của 3 tấm slab, mỗi tấm là vùng giữa hai mặt phẳng song song vuông góc một trục
    private double slabAxis(double origin, double minB, double maxB, double dir, double invDir) {
        if (dir == 0.0) {
            return (origin >= minB && origin <= maxB) ? Double.NEGATIVE_INFINITY : Double.NaN;
        }
        double t1 = (minB - origin) * invDir; // tia chạm mặt min
        double t2 = (maxB - origin) * invDir; // tia chạm mặt max
        return Math.min(t1, t2); // tia đi vào tấm
    }

    private double slabFarAxis(double origin, double minB, double maxB, double dir, double invDir) {
        if (dir == 0.0) {
            return (origin >= minB && origin <= maxB) ? Double.POSITIVE_INFINITY : Double.NaN;
        }
        double t1 = (minB - origin) * invDir; // tia chạm mặt min
        double t2 = (maxB - origin) * invDir; // tia chạm mặt max
        return Math.max(t1, t2); // tia đi ra khỏi tấm
    }
//tia nằm trong hộp
// xử lý trục song song, nếu dir==0 thì kiểm tra trực tiếp xem gốc có nằm trong [min,max], bên trong thì cho khoảng (-+INF)còn nếu không thì trả NaN nghĩa là trượt
// không bao giờ nhân với infinity
// trả về double hoặc null nếu trượt
// O(1)mỗi lần thử( trừ, nhân, so sánh)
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
// tnear có số 0 là để cho loại hộp nằm sau gốc tia và để gốc nằm trong hộp sẽ cho t = 0
// tMax trong tFar là giới hạn tầm với của tia
        double tNear = Math.max(0.0, Math.max(tx1, Math.max(ty1, tz1))); // đi vào hộp khi vào xong cả 3 tấm
        double tFar = Math.min(tMax, Math.min(tx2, Math.min(ty2, tz2))); // rời hộp ngay khi ra khỏi một tấm bất kỳ
// trúng khi tnear<= tfar
        if (tNear <= tFar && tFar >= 0.0) {
            return tNear;
        }
        return null;
    }
}
// khoảng cách trúng = tnear
