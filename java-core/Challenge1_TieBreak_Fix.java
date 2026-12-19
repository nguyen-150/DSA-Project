import java.util.List;

/**
 * =====================================================================================
 *  CHALLENGE 1 (BẢN ĐÃ SỬA): luật "hòa thì id nhỏ hơn thắng"
 * =====================================================================================
 *
 *  CÁCH ĐÃ SỬA (nằm trong code thật của dự án, không phải file riêng):
 *    1) BruteForcePicker.java : hằng số TIE_EPS = 1e-6 và nhánh
 *           "else if (Math.abs(hitT - bestT) <= EPS && box.id.compareTo(bestId) < 0)"
 *    2) BVHPicker.java        : dùng CHUNG hằng số đó và CÙNG nhánh else-if ở traverseFast / traverseTrace.
 *
 *  Hai ý quan trọng:
 *    - "Hòa" được định nghĩa bằng một DUNG SAI nhỏ (|t1 - t2| <= 1e-6) thay vì so sánh bằng nhau tuyệt đối,
 *      vì số thực trong máy tính luôn có sai số làm tròn rất nhỏ.
 *    - Cả oracle và BVH dùng CÙNG hằng số và CÙNG luật, nên hai thuật toán luôn chọn cùng một hộp.
 *
 *  FILE NÀY LÀM GÌ?
 *  ----------------
 *  Chạy CÙNG cảnh và CÙNG hai thứ tự thêm hộp như file Bug, nhưng dùng BVHPicker THẬT
 *  (cả hai cách chia nút MEDIAN và SAH). Kết quả phải luôn là box_A và khớp oracle.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge1_TieBreak_Fix
 */
public class Challenge1_TieBreak_Fix {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 1 (FIX): real BVHPicker with tie-break");

        // Bước 1: cùng cảnh và cùng tia như file Bug (để so sánh trực tiếp).
        AABB boxA = new AABB("box_A", 2, -1, -1, 3, 1, 1);
        AABB boxB = new AABB("box_B", 2, -0.5, -0.5, 4, 0.5, 0.5);
        Ray ray = new Ray(0, 0, 0, 1, 0, 0);
        double tMax = 50.0;

        List<List<AABB>> orderings = List.of(List.of(boxB, boxA), List.of(boxA, boxB));
        String[] names = {"order B,A", "order A,B"};

        BruteForcePicker oracle = new BruteForcePicker();
        int failures = 0;

        // Bước 2: thử mọi thứ tự x mọi cách chia nút của BVH thật.
        for (int i = 0; i < orderings.size(); i++) {
            for (BVHPicker.Strategy strategy : BVHPicker.Strategy.values()) {
                BVHPicker bvh = new BVHPicker(orderings.get(i), 10, strategy);
                PickingResult actual = bvh.pick(ray, tMax, oracle);

                boolean ok = actual.oracleMatch && "box_A".equals(actual.hitId);
                System.out.println(names[i] + ", " + strategy + " -> " + ChallengeUtil.describe(actual)
                        + "   oracle_match=" + actual.oracleMatch + (ok ? "   OK" : "   FAIL"));
                if (!ok) {
                    failures++;
                }
            }
        }

        // Bước 3: kết luận (tự tính).
        System.out.println();
        if (failures == 0) {
            System.out.println("FIXED: every ordering and both build strategies return box_A and match the oracle.");
        } else {
            System.out.println("NOT FIXED: " + failures + " case(s) failed.");
        }
    }
}
