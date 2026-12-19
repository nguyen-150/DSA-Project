import java.util.ArrayList;
import java.util.List;

/**
 * Quét lidar 2D trong mặt phẳng X-Z: RAYS tia cách đều 360/RAYS độ, bắt đầu từ heading,
 * tia thứ i có góc a = heading + i * 360/RAYS, hướng (cos a, 0, sin a), độ cao y = RAY_Y.
 */
public class LidarScanner {
    public static final int RAYS = 72;
    public static final double RAY_Y = 0.5;
    public static final double T_MAX = 10.0;
    private static final double EPS = 1e-5;

    /** Đưa giá trị lượng giác sát 0 về đúng 0 để tia song song trục được xử lý như tia song song trục thật. */
    private static double snap(double v) {
        return Math.abs(v) < 1e-12 ? 0.0 : v;
    }

    private static Ray makeRay(double ox, double oz, double headingDeg, int i) {
        double a = Math.toRadians(headingDeg + i * 360.0 / RAYS);
        return new Ray(ox, RAY_Y, oz, snap(Math.cos(a)), 0.0, snap(Math.sin(a)));
    }

    /**
     * Bản có ghi vết (dùng pick) cho khung hình xuất ra.
     * @param oracle nếu khác null: so từng tia với brute-force, kết quả ghi trong scan.oracleMatch.
     */
    public static LidarScan scan(BVHPicker bvh, double ox, double oz, double headingDeg,
                                 double tMax, BruteForcePicker oracle) {
        long start = System.nanoTime();
        LidarScan s = new LidarScan(RAYS, tMax, ox, RAY_Y, oz);
        List<AABB> boxes = bvh.getBoxes();
        double bestT = Double.POSITIVE_INFINITY;

        for (int i = 0; i < RAYS; i++) {
            Ray ray = makeRay(ox, oz, headingDeg, i);
            s.dirX[i] = ray.dx;
            s.dirZ[i] = ray.dz;

            PickingResult r = bvh.pick(ray, tMax, null);
            s.hitId[i] = r.hitId;
            s.t[i] = (r.hitId == null) ? -1.0 : r.t;
            s.dist[i] = (r.hitId == null) ? tMax : r.t;
            s.testedNodes[i] = r.testedNodes;
            s.testedPrimitives[i] = r.testedPrimitives;
            s.totalTestedNodes += r.testedNodes;
            s.totalTestedPrimitives += r.testedPrimitives;
            s.testedBoxIds.addAll(r.testedBoxIds);

            if (r.hitId != null && r.t < bestT) {
                bestT = r.t;
                s.nearest = i;
            }

            if (oracle != null) {
                PickingResult ref = oracle.pick(boxes, ray, tMax);
                boolean sameId = (r.hitId == null && ref.hitId == null)
                        || (r.hitId != null && r.hitId.equals(ref.hitId));
                boolean sameT = (r.hitId == null && ref.hitId == null)
                        || (r.hitId != null && ref.hitId != null && Math.abs(r.t - ref.t) <= EPS);
                if (!sameId || !sameT) {
                    s.oracleMatch = false;
                    s.mismatchCount++;
                    if (s.firstMismatch == null) {
                        s.firstMismatch = "ray " + i + " (" + (headingDeg + i * 360.0 / RAYS) + " deg) origin=("
                                + ox + "," + oz + "): BVH=(" + r.hitId + ", " + r.t + ") vs Oracle=("
                                + ref.hitId + ", " + ref.t + ")";
                    }
                }
            }
        }

        List<String> skipped = new ArrayList<>();
        for (AABB b : boxes) {
            if (!s.testedBoxIds.contains(b.id)) skipped.add(b.id);
        }
        s.skippedBoxIds = skipped;
        s.totalCulled = skipped.size();   // = số hộp - |tập đã kiểm tra|
        s.queryTimeMs = (System.nanoTime() - start) / 1_000_000.0;
        return s;
    }

    /** Bản nhanh (pickFast), chỉ ghi khoảng cách vào out[RAYS] (tMax nếu trượt). Dùng cho benchmark J6. */
    public static void scanFast(BVHPicker bvh, double ox, double oz, double headingDeg,
                                double tMax, double[] out) {
        for (int i = 0; i < RAYS; i++) {
            PickingResult r = bvh.pickFast(makeRay(ox, oz, headingDeg, i), tMax);
            out[i] = (r.hitId == null) ? tMax : r.t;
        }
    }

    /** Bản brute-force nhanh (pickFast), cùng giao diện với scanFast, làm đường cơ sở cho J6. */
    public static void scanFastBrute(BruteForcePicker bf, List<AABB> boxes, double ox, double oz,
                                     double headingDeg, double tMax, double[] out) {
        for (int i = 0; i < RAYS; i++) {
            PickingResult r = bf.pickFast(boxes, makeRay(ox, oz, headingDeg, i), tMax);
            out[i] = (r.hitId == null) ? tMax : r.t;
        }
    }
}
