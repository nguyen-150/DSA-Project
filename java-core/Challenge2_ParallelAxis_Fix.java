import java.util.List;
import java.util.Random;

/**
 * =====================================================================================
 *  CHALLENGE 2 (BẢN ĐÃ SỬA): xử lý riêng trục song song
 * =====================================================================================
 *
 *  CÁCH ĐÃ SỬA (nằm trong code thật của dự án):
 *    1) Ray.java      : nếu thành phần hướng bằng 0 thì invD = +Infinity (đánh dấu "trục song song").
 *    2) BVHPicker.intersectSlab : với mỗi trục, nếu Double.isInfinite(invD) thì KHÔNG nhân,
 *           mà chỉ kiểm tra "gốc tia có nằm trong [min, max] của trục đó không?"
 *           (biên ĐÓNG: nằm đúng trên mặt cũng tính là nằm trong). Nhờ vậy không bao giờ có 0 * Infinity.
 *    3) AABB.slabAxis / slabFarAxis : oracle xử lý y hệt (kiểm tra dir == 0.0 trước).
 *
 *  Chú ý: cả oracle và BVH cùng dùng quy tắc "biên đóng" nên luôn cho cùng đáp án.
 *
 *  Các bằng chứng khác trong dự án:  EdgeCaseTests (ca 4a-4d), Main.runFaceGrazingFuzz,
 *  scenario edge_axis_parallel (bước 2: tia y = 1 trúng box_A tại t = 2).
 *
 *  FILE NÀY LÀM GÌ? Chạy CÙNG các tia như file Bug, nhưng dùng BVHPicker THẬT.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge2_ParallelAxis_Fix
 */
public class Challenge2_ParallelAxis_Fix {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 2 (FIX): real BVHPicker with explicit parallel-axis check");

        // Phần B: cảnh nhỏ y hệt file Bug.
        System.out.println("[Part B] Small scene (like scenario edge_axis_parallel)");
        List<AABB> scene = List.of(
                new AABB("box_A", 2, -1, -1, 3, 1, 1),
                new AABB("box_B", 5, -1, -1, 6, 1, 1),
                new AABB("far_1", 0, 6, -1, 1, 7, 0),
                new AABB("far_2", 4, 6, 1, 5, 7.5, 2),
                new AABB("far_3", 8, -7, -1, 9, -6, 1));
        double tMax = 50.0;
        BruteForcePicker oracle = new BruteForcePicker();
        BVHPicker bvh = new BVHPicker(scene, 10);   // BVH THẬT

        Ray onTopFace = new Ray(0, 1.0, 0, 1, 0, 0);
        Ray onBottomEdge = new Ray(0, -1.0, -1.0, 1, 0, 0);
        Ray above = new Ray(0, 1.5, 0, 1, 0, 0);

        int wrong = 0;
        wrong += compare("ray exactly on the top face (y = 1)", onTopFace, tMax, oracle, bvh, scene);
        wrong += compare("ray exactly on the bottom edge (y=-1, z=-1)", onBottomEdge, tMax, oracle, bvh, scene);
        wrong += compare("control: ray 0.5 above the box (y = 1.5)", above, tMax, oracle, bvh, scene);

        // Phần C: 2000 tia lướt sát mặt, cùng seed như file Bug, thử cả hai cách chia nút.
        System.out.println();
        System.out.println("[Part C] 2000 random face-grazing rays on 300 boxes");
        Random rng = new Random(77);
        List<AABB> boxes = ChallengeUtil.randomBoxes(300, rng, 20.0);
        Ray[] rays = ChallengeUtil.faceGrazingRays(boxes, 2000, rng);
        int mismatches = 0;
        for (BVHPicker.Strategy strategy : BVHPicker.Strategy.values()) {
            BVHPicker bigBvh = new BVHPicker(boxes, 1000, strategy);
            int m = ChallengeUtil.countMismatches(boxes, rays, 40.0, (ray, tm) -> bigBvh.pickFast(ray, tm));
            System.out.println("   " + strategy + ": disagrees with the oracle on " + m + " / " + rays.length + " rays");
            mismatches += m;
        }

        System.out.println();
        if (wrong == 0 && mismatches == 0) {
            System.out.println("FIXED: the real BVH matches the oracle on every ray, including rays lying on faces and edges.");
        } else {
            System.out.println("NOT FIXED: " + (wrong + mismatches) + " disagreement(s).");
        }
    }

    private static int compare(String label, Ray ray, double tMax, BruteForcePicker oracle,
                               BVHPicker bvh, List<AABB> scene) {
        PickingResult expected = oracle.pick(scene, ray, tMax);
        PickingResult actual = bvh.pickFast(ray, tMax);
        boolean same = ChallengeUtil.sameHit(actual, expected);
        System.out.println("   " + label);
        System.out.println("      oracle   -> " + ChallengeUtil.describe(expected));
        System.out.println("      real BVH -> " + ChallengeUtil.describe(actual) + (same ? "   (same)" : "   <-- WRONG"));
        return same ? 0 : 1;
    }
}
