import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Bộ unit test 6 ca biên (không cần JUnit). Chạy: java -cp out EdgeCaseTests
 * Mỗi ca được kiểm tra với BruteForceOracle và BVH (traced + fast).
 * Kết quả mong đợi được ghi cứng (không chỉ so BVH với oracle) để kiểm chứng chính oracle.
 * Thoát với mã 1 nếu có ca sai.
 */
public class EdgeCaseTests {
    private static final double T_TOL = 1e-6;
    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        case1Miss();
        case2TieBreak();
        case3AxisParallelOutside();
        case4AxisParallelOnFace();
        case5OriginInsideOrOnSurface();
        case6TMaxAndBehindOrigin();
        System.out.println("EdgeCaseTests: " + passed + " passed, " + failed + " failed.");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // Ca 1: tia trượt hoàn toàn (hướng ra xa; hoặc lệch hộp) -> hitId = null, t = -1
    private static void case1Miss() {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_A", 2, -1, -1, 3, 1, 1));
        expectAll("1a. tia hướng ra xa hộp", boxes, new Ray(0, 0, 0, -1, 0, 0), 50, null, -1);
        expectAll("1b. tia lệch khỏi hộp", boxes, new Ray(0, 0, 0, 1, 1, 0), 50, null, -1);
        expectAll("1c. cảnh rỗng ngoài hộp lọc", new ArrayList<>(), new Ray(0, 0, 0, 1, 0, 0), 50, null, -1);
    }

    // Ca 2: hai hộp cùng t -> chọn id nhỏ hơn theo thứ tự từ điển, độc lập thứ tự chèn
    private static void case2TieBreak() {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_B", 2, -0.5, -0.5, 4, 0.5, 0.5));
        boxes.add(new AABB("box_A", 2, -1, -1, 3, 1, 1));
        Ray ray = new Ray(0, 0, 0, 1, 0, 0);
        expectAll("2a. cùng t=2, thứ tự B,A", boxes, ray, 50, "box_A", 2.0);
        Collections.reverse(boxes);
        expectAll("2b. cùng t=2, thứ tự A,B", boxes, ray, 50, "box_A", 2.0);

        // Lệch nhỏ hơn dung sai (5e-7 < 1e-6) vẫn coi là hòa -> id nhỏ hơn thắng
        List<AABB> near = new ArrayList<>();
        near.add(new AABB("box_Z", 2.0, -1, -1, 3, 1, 1));
        near.add(new AABB("box_A", 2.0 + 5e-7, -1, -1, 3, 1, 1));
        expectAll("2c. lệch 5e-7 (trong dung sai)", near, ray, 50, "box_A", 2.0);
    }

    // Ca 3: tia song song trục, nằm ngoài slab -> trượt
    private static void case3AxisParallelOutside() {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_A", 2, -1, -1, 3, 1, 1));
        expectAll("3a. song song X, y=2 (ngoài slab Y)", boxes, new Ray(0, 2, 0, 1, 0, 0), 50, null, -1);
        expectAll("3b. song song Y, x=0 (ngoài slab X)", boxes, new Ray(0, -5, 0, 0, 1, 0), 50, null, -1);
        expectAll("3c. song song Z, sát ngoài mặt (x=3.0001)", boxes, new Ray(3.0001, 0, -5, 0, 0, 1), 50, null, -1);
    }

    // Ca 4: tia song song trục nằm ĐÚNG trên mặt hộp (biên đóng) -> phải trúng.
    // Đây là ca từng làm BVH báo trượt (0 * Infinity = NaN) trong khi oracle báo trúng.
    private static void case4AxisParallelOnFace() {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_A", 2, -1, -1, 3, 1, 1));
        expectAll("4a. song song X, y == maxY", boxes, new Ray(0, 1, 0, 1, 0, 0), 50, "box_A", 2.0);
        expectAll("4b. song song X, y == minY, z == minZ (cạnh)", boxes, new Ray(0, -1, -1, 1, 0, 0), 50, "box_A", 2.0);
        expectAll("4c. song song Z, x == minX, y == maxY", boxes, new Ray(2, 1, -5, 0, 0, 1), 50, "box_A", 4.0);
        expectAll("4d. hướng -0.0 (âm không), y == maxY", boxes, new Ray(0, 1, 0, 1, -0.0, -0.0), 50, "box_A", 2.0);
    }

    // Ca 5: gốc tia trong hộp hoặc trên bề mặt -> t = 0
    private static void case5OriginInsideOrOnSurface() {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_A", -1, -1, -1, 1, 1, 1));
        boxes.add(new AABB("box_B", 3, -1, -1, 4, 1, 1));
        expectAll("5a. gốc tia ở tâm hộp", boxes, new Ray(0, 0, 0, 1, 0, 0), 50, "box_A", 0.0);
        expectAll("5b. gốc tia trên mặt hộp", boxes, new Ray(1, 0, 0, 1, 0, 0), 50, "box_A", 0.0);
        expectAll("5c. gốc tia trong hộp, hướng chéo", boxes, new Ray(0.5, 0.5, 0.5, 1, 2, -3), 50, "box_A", 0.0);
    }

    // Ca 6: tMax cắt và hộp nằm sau gốc tia
    private static void case6TMaxAndBehindOrigin() {
        List<AABB> boxes = new ArrayList<>();
        boxes.add(new AABB("box_A", 2, -1, -1, 3, 1, 1));
        Ray ray = new Ray(0, 0, 0, 1, 0, 0);
        expectAll("6a. tMax = 1.5 < t = 2", boxes, ray, 1.5, null, -1);
        expectAll("6b. tMax = 2.0 đúng bằng t (biên đóng)", boxes, ray, 2.0, "box_A", 2.0);
        expectAll("6c. hộp nằm sau gốc tia", boxes, new Ray(10, 0, 0, 1, 0, 0), 50, null, -1);
        expectAll("6d. tMax = 0 và gốc ngoài hộp", boxes, ray, 0.0, null, -1);
    }

    // ---------------------------------------------------------------- helpers

    /** Thêm các hộp lọc xa (y ~ 1000) để cây BVH có nhiều tầng mà không đổi kết quả mong đợi. */
    private static List<AABB> withFillers(List<AABB> boxes) {
        List<AABB> all = new ArrayList<>(boxes);
        for (int i = 0; i < 40; i++) {
            double x = (i % 8) * 3.0;
            double z = (i / 8) * 3.0;
            all.add(new AABB("filler_" + i, x, 1000, z, x + 1, 1001, z + 1));
        }
        return all;
    }

    private static void expectAll(String name, List<AABB> boxes, Ray ray, double tMax,
                                  String expectedId, double expectedT) {
        List<AABB> scene = withFillers(boxes);
        BruteForcePicker oracle = new BruteForcePicker();

        check(name + " [oracle]", oracle.pick(scene, ray, tMax), expectedId, expectedT);
        check(name + " [oracle fast]", oracle.pickFast(scene, ray, tMax), expectedId, expectedT);

        for (BVHPicker.Strategy s : BVHPicker.Strategy.values()) {
            BVHPicker bvh = new BVHPicker(scene, 100, s);
            check(name + " [BVH " + s + " traced]", bvh.pick(ray, tMax, oracle), expectedId, expectedT);
            check(name + " [BVH " + s + " fast]", bvh.pickFast(ray, tMax), expectedId, expectedT);
        }
    }

    private static void check(String label, PickingResult r, String expectedId, double expectedT) {
        boolean idOk = (expectedId == null) ? (r.hitId == null) : expectedId.equals(r.hitId);
        boolean tOk = (expectedId == null) || Math.abs(r.t - expectedT) <= T_TOL;
        if (idOk && tOk) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + label + ": got (" + r.hitId + ", " + r.t
                    + "), expected (" + expectedId + ", " + expectedT + ")");
        }
    }
}
