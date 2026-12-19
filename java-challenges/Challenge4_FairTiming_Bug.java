import java.util.List;

/**
 * =====================================================================================
 *  CHALLENGE 4 (BẢN LỖI): so sánh tốc độ KHÔNG công bằng
 * =====================================================================================
 *
 *  BỐI CẢNH CHO NGƯỜI NGOÀI NGÀNH
 *  ------------------------------
 *  Mục tiêu của đề tài là chứng minh: BVH (cây các hộp bao) trả lời nhanh hơn rất nhiều so với
 *  cách "vét cạn" (thử tất cả các hộp). Muốn chứng minh, ta phải ĐO THỜI GIAN của hai cách.
 *
 *  Nhưng để PHỤC VỤ VIỆC VẼ HÌNH, hàm pick() của BVH làm thêm một việc không liên quan đến thuật toán:
 *  nó GHI LẠI danh sách id các hộp đã kiểm tra và QUÉT TOÀN BỘ N hộp để lập danh sách "hộp bị bỏ qua"
 *  (xem BVHPicker.pick: vòng for duyệt allBoxes). Việc ghi sổ này tốn thời gian O(N),
 *  tức là NHƯ CHÍNH CÁCH VÉT CẠN mà ta định đánh bại.
 *
 *  Nếu vô tình đo hàm pick() (bản có ghi sổ) thì BVH trông chậm gần bằng vét cạn,
 *  và ta sẽ rút ra kết luận SAI rằng "BVH không nhanh hơn bao nhiêu".
 *
 *  FILE NÀY LÀM GÌ?
 *  ----------------
 *  Đo BVH bằng hàm pick() có ghi sổ (cách làm SAI) và so với vét cạn "sạch" (BruteForce_Fast).
 *  Không cần bản sao code vì lỗi nằm ở CÁCH ĐO, không nằm trong thuật toán.
 *  Xem bản đã sửa ở Challenge4_FairTiming_Fix.java.
 *
 *  CHÚ Ý: con số thời gian phụ thuộc vào máy bạn chạy. Hãy nhìn TỈ LỆ (speed-up), không nhìn số tuyệt đối.
 *
 *  Cách chạy (từ thư mục java-core):
 *      javac -encoding UTF-8 -d out *.java challenges/*.java
 *      java -cp out Challenge4_FairTiming_Bug
 */
public class Challenge4_FairTiming_Bug {

    public static void main(String[] args) {
        ChallengeUtil.banner("CHALLENGE 4 (BUG): timing the traced BVH.pick() against a clean brute force");

        final int warmUp = 150;      // số lần chạy "khởi động" để Java tối ưu mã (JIT) trước khi đo
        final int measured = 300;    // số lần chạy được tính thời gian
        final double tMax = 120.0;
        BruteForcePicker oracle = new BruteForcePicker();

        System.out.printf("%-10s | %-22s | %-24s | %-8s%n",
                "boxes", "brute force clean (ms)", "BVH traced pick() (ms)", "speed-up");
        System.out.println("-----------------------------------------------------------------------");

        for (int n : new int[]{1000, 10000, 100000}) {
            // Bước 1: tạo cảnh và tia (cùng công thức/seed như BenchmarkRunner).
            List<AABB> boxes = ChallengeUtil.clusteredScene(n, 2026L + n);
            Ray[] warmRays = ChallengeUtil.clusteredRays(warmUp, boxes, 7000L + n);
            Ray[] rays = ChallengeUtil.clusteredRays(measured, boxes, 9000L + n);
            BVHPicker bvh = new BVHPicker(boxes, 32);

            // Bước 2: khởi động (không tính giờ). Việc này tránh đo nhầm thời gian Java "làm nóng".
            for (Ray r : warmRays) {
                oracle.pickFast(boxes, r, tMax);
                bvh.pick(r, tMax, null);
            }

            // Bước 3: đo vét cạn SẠCH (không ghi sổ). Đây là đường cơ sở công bằng.
            double bruteMs = 0;
            for (Ray r : rays) {
                long t0 = System.nanoTime();
                oracle.pickFast(boxes, r, tMax);
                bruteMs += (System.nanoTime() - t0) / 1_000_000.0;
            }
            bruteMs /= measured;

            // Bước 4: đo BVH bằng pick() CÓ GHI SỔ  <-- ĐÂY LÀ LỖI: ghi sổ tốn O(N)
            double bvhMs = 0;
            for (Ray r : rays) {
                long t0 = System.nanoTime();
                bvh.pick(r, tMax, null);   // tham số null = không so với oracle, nhưng vẫn ghi sổ và quét N hộp
                bvhMs += (System.nanoTime() - t0) / 1_000_000.0;
            }
            bvhMs /= measured;

            System.out.printf("%-10d | %-22.4f | %-24.4f | %.1fx%n", n, bruteMs, bvhMs, bruteMs / bvhMs);
        }

        System.out.println();
        System.out.println("Read the table: the 'speed-up' is small and barely grows with N, because pick() still");
        System.out.println("walks over all N boxes to build the 'skipped' list. This would wrongly suggest the BVH is not much faster.");
    }
}
