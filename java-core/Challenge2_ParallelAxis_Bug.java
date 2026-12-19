import java.util.List;
import java.util.Random;

/**
 * =====================================================================================
 *  CHALLENGE 2 (BẢN LỖI): tia song song với một trục và nằm ĐÚNG trên mặt hộp
 * =====================================================================================
 *
 *  ĐÂY LÀ CHALLENGE NGHIÊM TRỌNG NHẤT. Lý do: lỗi này im lặng, trả đáp án SAI mà không báo gì,
 *  và 1000 tia ngẫu nhiên gần như không bao giờ gặp nó.
 *
 *  BỐI CẢNH CHO NGƯỜI NGOÀI NGÀNH
 *  ------------------------------
 *  Để biết một tia có chạm một cái hộp không, ta dùng "phương pháp slab": coi hộp là phần giao
 *  của 3 "tấm" (mỗi tấm là vùng giữa hai mặt phẳng song song). Với mỗi tấm, ta tính tia đi vào
 *  lúc nào (t1) và đi ra lúc nào (t2). Công thức:
 *        t1 = (mặt_gần - gốc_tia) / hướng_tia
 *  Máy tính tránh phép chia chậm nên tính trước  invD = 1 / hướng  rồi nhân:
 *        t1 = (mặt_gần - gốc_tia) * invD
 *
 *  Nếu tia chạy SONG SONG với tấm (hướng = 0) thì 1/0 = Vô cực (Infinity) theo chuẩn số thực IEEE 754.
 *  Chưa sao cả. Nhưng nếu tia lại nằm ĐÚNG trên mặt hộp thì  (mặt - gốc) = 0, và
 *        0 * Infinity = NaN      ("Not a Number" - "không phải một con số")
 *  NaN rất đặc biệt: mọi phép so sánh với nó đều ra "sai", và Math.max / Math.min của Java
 *  LAN TRUYỀN NaN ra kết quả. Cuối cùng chương trình hiểu nhầm là "tia trượt".
 *
 *  HẬU QUẢ: BVH báo "trượt" trong khi oracle (đã xử lý riêng trường hợp này) báo "trúng".
 *
 *  FILE NÀY LÀM GÌ?
 *  ----------------
 *    Phần A: minh họa thẳng phép tính 0 * Infinity bằng vài dòng Java.
 *    Phần B: cảnh nhỏ (giống scenario edge_axis_parallel) với 3 tia: trên mặt trên, trên cạnh dưới,
 *            và một tia ở cao hơn 0.5 (đối chứng: tia này thật sự trượt nên đáp án trượt là ĐÚNG).
 *    Phần C: 2000 tia "lướt sát mặt hộp" trên 300 hộp, đếm số lần BVH lỗi trả lời khác oracle.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge2_ParallelAxis_Bug
 */
public class Challenge2_ParallelAxis_Bug {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 2 (BUG): parallel-axis check removed from the BVH");

        // =================================================================================
        // PHẦN A: Nhìn tận mắt "0 * Infinity" cho ra gì
        // =================================================================================
        System.out.println("[Part A] What the floating-point arithmetic does");
        double direction = 0.0;                            // tia chạy song song trục Y => thành phần hướng Y = 0
        double invDirection = 1.0 / direction;             // 1 / 0 = +Infinity (không báo lỗi!)
        double distanceToFace = 1.0 - 1.0;                 // gốc tia y = 1 nằm đúng trên mặt trên y = 1 => khoảng cách = 0
        double t = distanceToFace * invDirection;          // 0 * Infinity
        System.out.println("   1.0 / 0.0            = " + invDirection);
        System.out.println("   0.0 * Infinity       = " + t + "   <-- NaN");
        System.out.println("   Math.max(0.0, NaN)   = " + Math.max(0.0, t) + "   <-- NaN spreads through Math.max");
        System.out.println("   NaN < 1.0 ? " + (t < 1.0) + "   NaN > 1.0 ? " + (t > 1.0) + "   (every comparison is false)");

        // =================================================================================
        // PHẦN B: Cảnh nhỏ giống scenario edge_axis_parallel
        // =================================================================================
        System.out.println();
        System.out.println("[Part B] Small scene (like scenario edge_axis_parallel)");
        // box_A, box_B nằm trên trục X; far_1..far_3 là vài hộp ở xa để cây BVH có nhiều tầng.
        List<AABB> scene = List.of(
                new AABB("box_A", 2, -1, -1, 3, 1, 1),
                new AABB("box_B", 5, -1, -1, 6, 1, 1),
                new AABB("far_1", 0, 6, -1, 1, 7, 0),
                new AABB("far_2", 4, 6, 1, 5, 7.5, 2),
                new AABB("far_3", 8, -7, -1, 9, -6, 1));
        double tMax = 50.0;
        BruteForcePicker oracle = new BruteForcePicker();
        BVHPicker_Bug2 bvh = new BVHPicker_Bug2(scene, 10);   // BVH LỖI

        // Ba tia, tất cả đều song song trục X (hướng 1,0,0):
        Ray onTopFace = new Ray(0, 1.0, 0, 1, 0, 0);       // y = 1  : ĐÚNG trên mặt trên của box_A  -> phải TRÚNG
        Ray onBottomEdge = new Ray(0, -1.0, -1.0, 1, 0, 0);// y=-1,z=-1 : ĐÚNG trên cạnh dưới        -> phải TRÚNG
        Ray above = new Ray(0, 1.5, 0, 1, 0, 0);           // y = 1.5: cao hơn hộp 0.5               -> phải TRƯỢT (đối chứng)

        int wrong = 0;
        wrong += compare("ray exactly on the top face (y = 1)", onTopFace, tMax, oracle, bvh, scene);
        wrong += compare("ray exactly on the bottom edge (y=-1, z=-1)", onBottomEdge, tMax, oracle, bvh, scene);
        wrong += compare("control: ray 0.5 above the box (y = 1.5)", above, tMax, oracle, bvh, scene);

        // =================================================================================
        // PHẦN C: 2000 tia lướt sát mặt hộp trên 300 hộp
        // =================================================================================
        System.out.println();
        System.out.println("[Part C] 2000 random face-grazing rays on 300 boxes");
        Random rng = new Random(77);   // cùng seed với Main.runFaceGrazingFuzz
        List<AABB> boxes = ChallengeUtil.randomBoxes(300, rng, 20.0);
        Ray[] rays = ChallengeUtil.faceGrazingRays(boxes, 2000, rng);
        BVHPicker_Bug2 bigBvh = new BVHPicker_Bug2(boxes, 1000);
        int mismatches = ChallengeUtil.countMismatches(boxes, rays, 40.0, (ray, tm) -> bigBvh.pickFast(ray, tm));
        System.out.println("   buggy BVH disagrees with the oracle on " + mismatches + " / " + rays.length + " rays");

        // Kết luận (tự tính).
        System.out.println();
        if (wrong > 0 || mismatches > 0) {
            System.out.println("BUG REPRODUCED: the BVH reports MISS where the oracle reports a HIT (silent wrong answer).");
        } else {
            System.out.println("Bug NOT reproduced (unexpected).");
        }
    }

    /** In đáp án của oracle và BVH lỗi cho một tia. Trả về 1 nếu BVH lỗi trả lời sai, 0 nếu đúng. */
    private static int compare(String label, Ray ray, double tMax, BruteForcePicker oracle,
                               BVHPicker_Bug2 bvh, List<AABB> scene) {
        PickingResult expected = oracle.pick(scene, ray, tMax);   // đáp án đúng
        PickingResult actual = bvh.pickFast(ray, tMax);           // đáp án của BVH lỗi
        boolean same = ChallengeUtil.sameHit(actual, expected);
        System.out.println("   " + label);
        System.out.println("      oracle    -> " + ChallengeUtil.describe(expected));
        System.out.println("      buggy BVH -> " + ChallengeUtil.describe(actual) + (same ? "   (same)" : "   <-- WRONG"));
        return same ? 0 : 1;
    }
}
