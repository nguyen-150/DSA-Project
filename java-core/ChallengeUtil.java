import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ChallengeUtil - các hàm phụ dùng chung cho mọi file Challenge*_Bug / Challenge*_Fix.
 *
 * Vì sao cần file này?
 *   Nhiều demo cần cùng một thứ: tạo cảnh ngẫu nhiên, tạo tia ngẫu nhiên, in kết quả cho đẹp...
 *   Thay vì chép lại ở mọi file, ta gom vào đây để mỗi file Challenge chỉ còn phần "kể chuyện"
 *   (chuyện gì xảy ra khi lỗi, chuyện gì xảy ra khi đã sửa).
 *
 * Lưu ý: các hàm tạo cảnh/tia ở đây được SAO Y từ Main.java và BenchmarkRunner.java
 * (cùng công thức, cùng seed) để con số ở demo so sánh được với số liệu trong báo cáo.
 */
public final class ChallengeUtil {

    private ChallengeUtil() {
        // Lớp tiện ích: không cho tạo đối tượng.
    }

    // =====================================================================================
    // 1. In kết quả
    // =====================================================================================

    /** In một dòng tiêu đề nổi bật để dễ tìm trong console. */
    public static void banner(String title) {
        System.out.println();
        System.out.println("==================================================================");
        System.out.println(" " + title);
        System.out.println("==================================================================");
    }

    /** Biến một PickingResult thành chuỗi ngắn: "box_A (t=2.000000)" hoặc "MISS". */
    public static String describe(PickingResult r) {
        if (r.hitId == null) {
            return "MISS (no box hit)";
        }
        return r.hitId + " (t=" + String.format(Locale.US, "%.6f", r.t) + ")";
    }

    /**
     * So hai kết quả: id phải GIỐNG HỆT, khoảng cách t cho phép lệch 1e-5.
     * (Cùng quy tắc với sameHit trong BenchmarkRunner.)
     */
    public static boolean sameHit(PickingResult a, PickingResult b) {
        boolean bothMiss = (a.hitId == null && b.hitId == null);
        boolean sameId = bothMiss || (a.hitId != null && a.hitId.equals(b.hitId));
        boolean sameT = bothMiss || (a.hitId != null && b.hitId != null && Math.abs(a.t - b.t) <= 1e-5);
        return sameId && sameT;
    }

    // =====================================================================================
    // 2. Cảnh "các hộp chạm mặt nhau" và tia "sát mặt" (dùng cho Challenge 2)
    // =====================================================================================

    /**
     * Tạo `count` hộp có tọa độ làm tròn đến 0.5 để NHIỀU MẶT HỘP TRÙNG NHAU.
     * Nhờ vậy dễ có tia đi đúng trên mặt/cạnh hộp (ca biên), đúng thứ ta muốn thử.
     * (Sao y từ Main.randomBoxes.)
     */
    public static List<AABB> randomBoxes(int count, Random rng, double spread) {
        List<AABB> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double cx = Math.round((rng.nextDouble() - 0.5) * spread * 2) / 2.0;
            double cy = Math.round((rng.nextDouble() - 0.5) * spread * 2) / 2.0;
            double cz = Math.round((rng.nextDouble() - 0.5) * spread * 2) / 2.0;
            double sx = 0.5 + Math.floor(rng.nextDouble() * 3) * 0.5;
            double sy = 0.5 + Math.floor(rng.nextDouble() * 3) * 0.5;
            double sz = 0.5 + Math.floor(rng.nextDouble() * 3) * 0.5;
            list.add(new AABB(String.format("b%04d", i), cx, cy, cz, cx + sx, cy + sy, cz + sz));
        }
        return list;
    }

    /**
     * Tạo các tia mà GỐC TIA nằm đúng trên mặt/cạnh/đỉnh của một hộp thật,
     * và hướng của tia SONG SONG với một trục (X, Y hoặc Z).
     * Đây chính là loại tia gây lỗi "0 * Infinity = NaN" ở Challenge 2.
     * (Sao y từ Main.runFaceGrazingFuzz.)
     */
    public static Ray[] faceGrazingRays(List<AABB> boxes, int count, Random rng) {
        Ray[] rays = new Ray[count];
        for (int i = 0; i < count; i++) {
            AABB b = boxes.get(rng.nextInt(boxes.size()));
            // Chọn ngẫu nhiên mỗi tọa độ là cạnh min hoặc cạnh max của hộp => điểm nằm trên đỉnh/cạnh/mặt.
            double ox = rng.nextBoolean() ? b.minX : b.maxX;
            double oy = rng.nextBoolean() ? b.minY : b.maxY;
            double oz = rng.nextBoolean() ? b.minZ : b.maxZ;
            double sign = rng.nextBoolean() ? 1.0 : -1.0;
            // Lùi gốc tia ra xa 8 đơn vị rồi bắn song song trục, để tia "lướt" dọc theo mặt hộp.
            switch (i % 3) {
                case 0 -> rays[i] = new Ray(ox - sign * 8.0, oy, oz, sign, 0.0, 0.0);
                case 1 -> rays[i] = new Ray(ox, oy - sign * 8.0, oz, 0.0, sign, 0.0);
                default -> rays[i] = new Ray(ox, oy, oz - sign * 8.0, 0.0, 0.0, sign);
            }
        }
        return rays;
    }

    /**
     * Đếm xem có bao nhiêu tia mà BVH trả lời KHÁC oracle (oracle luôn đúng).
     *
     * @param boxes    danh sách hộp của cảnh (đưa cho oracle quét vét cạn)
     * @param rays     các tia cần thử
     * @param tMax     khoảng cách tối đa
     * @param bvhQuery cách hỏi BVH (truyền vào dạng lambda để dùng được cho cả bản lỗi lẫn bản đúng)
     * @return số tia mà BVH trả lời sai
     */
    public static int countMismatches(List<AABB> boxes, Ray[] rays, double tMax,
                                      BiFunction<Ray, Double, PickingResult> bvhQuery) {
        BruteForcePicker oracle = new BruteForcePicker();
        int mismatches = 0;
        for (Ray ray : rays) {
            PickingResult expected = oracle.pick(boxes, ray, tMax);   // đáp án đúng
            PickingResult actual = bvhQuery.apply(ray, tMax);         // đáp án của BVH đang thử
            if (!sameHit(actual, expected)) {
                mismatches++;
            }
        }
        return mismatches;
    }

    // =====================================================================================
    // 3. Cảnh "các cụm hộp" và tia ngẫu nhiên (dùng cho Challenge 3 và 4)
    // =====================================================================================

    /**
     * Tạo cảnh gồm `count` hộp xếp thành các CỤM (mỗi cụm ~25 hộp), giống cảnh trong BenchmarkRunner.
     * Cảnh thật thường như vậy: đồ vật tụ lại thành nhóm chứ không rải đều.
     * (Sao y từ BenchmarkRunner.generateScene.)
     */
    public static List<AABB> clusteredScene(int count, long seed) {
        Random rng = new Random(seed);
        List<AABB> list = new ArrayList<>(count);
        int clusters = Math.max(1, count / 25);
        double[][] centers = new double[clusters][3];
        for (int c = 0; c < clusters; c++) {
            centers[c][0] = (rng.nextDouble() - 0.5) * 60.0;
            centers[c][1] = (rng.nextDouble() - 0.5) * 40.0;
            centers[c][2] = (rng.nextDouble() - 0.5) * 40.0;
        }
        for (int i = 0; i < count; i++) {
            double[] c = centers[i % clusters];
            double cx = c[0] + (rng.nextDouble() - 0.5) * 4.0;
            double cy = c[1] + (rng.nextDouble() - 0.5) * 4.0;
            double cz = c[2] + (rng.nextDouble() - 0.5) * 4.0;
            double sx = 0.5 + rng.nextDouble() * 1.5;
            double sy = 0.5 + rng.nextDouble() * 1.5;
            double sz = 0.5 + rng.nextDouble() * 1.5;
            list.add(new AABB("obj_" + i, cx - 0.5 * sx, cy - 0.5 * sy, cz - 0.5 * sz,
                    cx + 0.5 * sx, cy + 0.5 * sy, cz + 0.5 * sz));
        }
        return list;
    }

    /**
     * Tạo `count` tia ngẫu nhiên: gốc nằm trong vùng 80x50x50; cứ 3 tia thì có 1 tia nhắm vào
     * tâm một hộp ngẫu nhiên (để chắc chắn có tia trúng), các tia còn lại nhắm vào điểm ngẫu nhiên.
     * (Sao y từ BenchmarkRunner.generateRays.)
     */
    public static Ray[] clusteredRays(int count, List<AABB> boxes, long seed) {
        Random rng = new Random(seed);
        Ray[] rays = new Ray[count];
        for (int i = 0; i < count; i++) {
            double ox = (rng.nextDouble() - 0.5) * 80.0;
            double oy = (rng.nextDouble() - 0.5) * 50.0;
            double oz = (rng.nextDouble() - 0.5) * 50.0;

            double tx, ty, tz;
            if (i % 3 == 0 && !boxes.isEmpty()) {
                AABB target = boxes.get(rng.nextInt(boxes.size()));
                tx = target.centerX();
                ty = target.centerY();
                tz = target.centerZ();
            } else {
                tx = (rng.nextDouble() - 0.5) * 60.0;
                ty = (rng.nextDouble() - 0.5) * 40.0;
                tz = (rng.nextDouble() - 0.5) * 40.0;
            }
            double dx = tx - ox, dy = ty - oy, dz = tz - oz;
            if (dx == 0.0 && dy == 0.0 && dz == 0.0) {
                dx = 1.0;
            }
            rays[i] = new Ray(ox, oy, oz, dx, dy, dz);
        }
        return rays;
    }

    // =====================================================================================
    // 4. Thí nghiệm "cây xuống cấp" (Challenge 3)
    // =====================================================================================

    /**
     * Chạy thí nghiệm: dựng cây, rồi DI CHUYỂN NHIỀU HỘP đi xa, sau đó đo xem cây còn tốt không.
     * Bản lỗi và bản đúng của Challenge 3 gọi CÙNG hàm này, chỉ khác tham số inflationLimit:
     *     inflationLimit = vô cực  -> không bao giờ dựng lại cây khi hộp cha "phình" (bản lỗi)
     *     inflationLimit = 2.0     -> dựng lại cây khi một hộp cha to gấp đôi lúc mới dựng (bản đúng)
     *
     * @param label          tên hiển thị trong kết quả
     * @param inflationLimit ngưỡng "phình"; Double.POSITIVE_INFINITY = tắt cơ chế bảo vệ
     * @param maxShift       mỗi lần di chuyển, hộp dịch tối đa bao nhiêu đơn vị theo mỗi trục
     *                       (15 = dịch rất xa so với một cụm rộng ~4; 0.75 = dịch nhẹ, giống BenchmarkRunner)
     */
    public static void runDegradationExperiment(String label, double inflationLimit, double maxShift) {
        final int boxCount = 4000;     // số hộp trong cảnh
        final int moveOps = 2000;      // số lần di chuyển hộp
        final double tMax = 120.0;

        // Bước 1: tạo cảnh và các tia thử. Cùng seed => bản lỗi và bản đúng dùng ĐÚNG CÙNG dữ liệu.
        List<AABB> base = clusteredScene(boxCount, 2026L + boxCount);
        Ray[] rays = clusteredRays(300, base, 9000L + boxCount);
        BruteForcePicker oracle = new BruteForcePicker();

        // Bước 2: dựng cây. rebuildThreshold = Integer.MAX_VALUE nghĩa là
        //         "đừng bao giờ dựng lại chỉ vì đã cập nhật nhiều lần"; chỉ có inflationLimit mới quyết định.
        BVHPicker bvh = new BVHPicker(base, Integer.MAX_VALUE, BVHPicker.Strategy.MEDIAN, inflationLimit);
        double costBefore = bvh.treeCost();
        double primsBefore = averageTestedBoxes(bvh, rays, tMax);

        // Bước 3: di chuyển hộp. Mỗi lần chọn ngẫu nhiên một hộp rồi dịch nó đi xa.
        //         Cây chỉ "refit" (cập nhật hộp bao dọc đường lên gốc), KHÔNG đổi hộp nào thuộc lá nào.
        Random rng = new Random(888L + boxCount);
        for (int op = 0; op < moveOps; op++) {
            AABB target = base.get(rng.nextInt(boxCount));
            double dx = (rng.nextDouble() - 0.5) * 2.0 * maxShift;
            double dy = (rng.nextDouble() - 0.5) * 2.0 * maxShift;
            double dz = (rng.nextDouble() - 0.5) * 2.0 * maxShift;
            bvh.moveBox(target.id, target.minX + dx, target.minY + dy, target.minZ + dz,
                    target.maxX + dx, target.maxY + dy, target.maxZ + dz);
        }

        // Bước 4: đo lại sau khi di chuyển.
        double costAfter = bvh.treeCost();
        double primsAfter = averageTestedBoxes(bvh, rays, tMax);
        int rebuilds = bvh.getRebuildCount() - 1;   // trừ lần dựng đầu tiên

        // Bước 5: kiểm tra đáp án vẫn ĐÚNG (refit chỉ làm cây chậm đi, không làm sai kết quả).
        List<AABB> current = bvh.getBoxes();
        int wrong = 0;
        for (Ray ray : rays) {
            if (!sameHit(bvh.pickFast(ray, tMax), oracle.pick(current, ray, tMax))) {
                wrong++;
            }
        }

        // Bước 6: làm "mốc so sánh" = dựng cây MỚI hoàn toàn từ vị trí hiện tại (cây tốt nhất có thể).
        BVHPicker fresh = new BVHPicker(current, Integer.MAX_VALUE);
        double costFresh = fresh.treeCost();
        double primsFresh = averageTestedBoxes(fresh, rays, tMax);

        System.out.println(label);
        System.out.printf(Locale.US, "  boxes=%d, moves=%d (each up to +-%.2f per axis), rays=%d%n",
                boxCount, moveOps, maxShift, rays.length);
        System.out.printf(Locale.US, "  tree cost (lower = better)      : before=%.2f  after=%.2f  fresh rebuild=%.2f%n",
                costBefore, costAfter, costFresh);
        System.out.printf(Locale.US, "  avg boxes tested per ray        : before=%.2f  after=%.2f  fresh rebuild=%.2f%n",
                primsBefore, primsAfter, primsFresh);
        System.out.printf(Locale.US, "  rebuilds triggered during moves : %d%n", rebuilds);
        System.out.printf(Locale.US, "  wrong answers vs oracle         : %d / %d%n", wrong, rays.length);
    }

    /** Trung bình số hộp lá mà BVH phải kiểm tra cho mỗi tia (càng ít càng tốt). */
    private static double averageTestedBoxes(BVHPicker bvh, Ray[] rays, double tMax) {
        long total = 0;
        for (Ray ray : rays) {
            total += bvh.pickFast(ray, tMax).testedPrimitives;
        }
        return (double) total / rays.length;
    }

    // =====================================================================================
    // 5. Độ chính xác float32 (Challenge 5)
    // =====================================================================================

    /**
     * Làm tròn mọi tọa độ của một hộp xuống độ chính xác float32 (số thực 32 bit, như Godot dùng khi vẽ),
     * rồi đưa lại về double để dùng với các lớp Java hiện có.
     * Phép "(double)(float) x" chính là: ép x thành float (mất bớt chữ số) rồi phóng lại thành double.
     */
    public static AABB toFloat32(AABB b) {
        return new AABB(b.id,
                (double) (float) b.minX, (double) (float) b.minY, (double) (float) b.minZ,
                (double) (float) b.maxX, (double) (float) b.maxY, (double) (float) b.maxZ);
    }

    // =====================================================================================
    // 6. Giả lập cách Godot "đọc" JSON (Challenge 6)
    // =====================================================================================

    /**
     * Áp dụng đúng QUY TẮC mà viewer Godot dùng để quyết định "trúng hay trượt":
     *     (xem VisualizerHUD.show_result và Main.show_step)
     *     nếu hit_id != null VÀ t != null  -> hiển thị "<id>  t = <số>"   (coi là TRÚNG)
     *     ngược lại                        -> hiển thị "MISS (no box hit)"  (coi là TRƯỢT)
     * Ở đây ta đọc JSON bằng biểu thức chính quy (regex) cho gọn, chỉ để minh họa.
     * (Godot thật dùng bộ phân tích JSON đầy đủ.)
     */
    public static String describeLikeViewer(String json) {
        String hitId = readField(json, "hit_id");   // chuỗi, hoặc "null" nếu là null
        String t = readField(json, "t");
        boolean isHit = !hitId.equals("null") && !t.equals("null");
        if (!isHit) {
            return "MISS (no box hit)";
        }
        return hitId.replace("\"", "") + "   t = " + t;
    }

    /** Lấy giá trị thô (dạng chuỗi) của một khóa trong JSON phẳng, ví dụ  "t": -1.000000  ->  "-1.000000". */
    private static String readField(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(\"[^\"]*\"|[^,\\n}]+)").matcher(json);
        if (!m.find()) {
            return "<missing>";
        }
        return m.group(1).trim();
    }

    /** Các khóa bắt buộc trong ray_result.json (khớp với DataLoader.gd). */
    public static final String[] REQUIRED_RESULT_KEYS =
            {"hit_id", "t", "tested_box_ids", "skipped_box_ids"};

    /** Trả về danh sách khóa bắt buộc mà JSON còn THIẾU (giống kiểm tra trong DataLoader.load_all). */
    public static List<String> missingKeys(String json) {
        List<String> missing = new ArrayList<>();
        for (String key : REQUIRED_RESULT_KEYS) {
            if (!json.contains("\"" + key + "\"")) {
                missing.add(key);
            }
        }
        return missing;
    }
}
